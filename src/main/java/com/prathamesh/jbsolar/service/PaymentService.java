package com.prathamesh.jbsolar.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.jpa.domain.Specification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.phonepe.sdk.pg.common.exception.PhonePeException;
import com.phonepe.sdk.pg.common.models.response.CallbackResponse;
import com.phonepe.sdk.pg.common.models.response.CallbackType;
import com.phonepe.sdk.pg.common.models.response.OrderStatusResponse;
import com.phonepe.sdk.pg.common.models.response.PaymentDetail;
import com.phonepe.sdk.pg.payments.v2.StandardCheckoutClient;
import com.phonepe.sdk.pg.payments.v2.models.request.CreateSdkOrderRequest;
import com.phonepe.sdk.pg.payments.v2.models.response.CreateSdkOrderResponse;
import com.prathamesh.jbsolar.api.ApiException;
import com.prathamesh.jbsolar.api.dto.DataQuery;
import com.prathamesh.jbsolar.api.dto.InvoiceResponse;
import com.prathamesh.jbsolar.api.dto.PageResponse;
import com.prathamesh.jbsolar.api.dto.PaymentResponse;
import com.prathamesh.jbsolar.api.dto.PaymentStatusInvoiceResponse;
import com.prathamesh.jbsolar.api.dto.PhonePeOrderResponse;
import com.prathamesh.jbsolar.domain.Payment;
import com.prathamesh.jbsolar.domain.PaymentStatus;
import com.prathamesh.jbsolar.domain.Policy;
import com.prathamesh.jbsolar.domain.PolicyStatus;
import com.prathamesh.jbsolar.domain.UserRole;
import com.prathamesh.jbsolar.repository.PaymentRepository;
import com.prathamesh.jbsolar.repository.PolicyRepository;
import com.prathamesh.jbsolar.security.UserPrincipal;

import jakarta.persistence.criteria.Predicate;

@Service
@Transactional
public class PaymentService {
    private static final Logger logger = LoggerFactory.getLogger(PaymentService.class);

    private final PolicyRepository policies;
    private final PaymentRepository payments;
    private final InvoiceService invoices;
    private final StandardCheckoutClient phonePeClient;
    private final String merchantId;
    private final String redirectUrl;
    private final String webhookUsername;
    private final String webhookPassword;

    public PaymentService(PolicyRepository policies, PaymentRepository payments, InvoiceService invoices,
            StandardCheckoutClient phonePeClient,
            @Value("${phonepe.merchant-id}") String merchantId,
            @Value("${phonepe.redirect-url}") String redirectUrl,
            @Value("${phonepe.webhook.username}") String webhookUsername,
            @Value("${phonepe.webhook.password}") String webhookPassword) {
        this.policies = policies;
        this.payments = payments;
        this.invoices = invoices;
        this.phonePeClient = phonePeClient;
        this.merchantId = merchantId;
        this.redirectUrl = redirectUrl;
        this.webhookUsername = webhookUsername;
        this.webhookPassword = webhookPassword;
    }

    public PhonePeOrderResponse createPhonePeOrder(UUID policyId, UserPrincipal principal) {
        Policy policy = policies.findByIdForUpdate(policyId)
                .filter(row -> row.getDeletedAt() == null && canAccess(row.getVendor().getId(), principal))
                .orElseThrow(this::policyNotFound);
        if (policy.getStatus() != PolicyStatus.PENDING) {
            throw new ApiException(HttpStatus.CONFLICT, "policy_not_payable",
                    "Only pending policies can start a payment");
        }

        long amountPaise = toPaise(policy.getTotalAmount());
        var existingPayment = payments.findFirstByPolicyIdAndGatewayAndStatusOrderByCreatedAtDesc(
                policyId, "PHONEPE", PaymentStatus.PENDING);
        if (existingPayment.isPresent()) {
            Payment payment = existingPayment.get();
            if (payment.getAmount().compareTo(policy.getTotalAmount()) != 0) {
                throw new ApiException(HttpStatus.CONFLICT, "payment_amount_mismatch",
                        "The pending payment amount differs from the policy; check its status before retrying");
            }
            if (isBlank(payment.getCheckoutToken())) {
                CreateSdkOrderResponse response = requestPhonePeOrder(payment.getMerchantOrderId(), amountPaise);
                if (!isValidOrderResponse(response)) {
                    throw phonePeUnavailable();
                }
                payment.setGatewayOrderId(response.getOrderId());
                payment.setCheckoutToken(response.getToken());
                payments.saveAndFlush(payment);
            }
            return toPhonePeOrderResponse(payment);
        }

        String merchantOrderId = UUID.randomUUID().toString();
        CreateSdkOrderResponse response = requestPhonePeOrder(merchantOrderId, amountPaise);
        if (!isValidOrderResponse(response)) {
            throw phonePeUnavailable();
        }

        Payment payment = new Payment();
        payment.setPolicy(policy);
        payment.setGateway("PHONEPE");
        payment.setMerchantOrderId(merchantOrderId);
        payment.setGatewayOrderId(response.getOrderId());
        payment.setCheckoutToken(response.getToken());
        payment.setAmount(policy.getTotalAmount());
        payment.setStatus(PaymentStatus.PENDING);
        payments.saveAndFlush(payment);

        return toPhonePeOrderResponse(payment);
    }

    public PaymentResponse syncPhonePeStatus(String paymentNumber, UserPrincipal principal) {
        return toPaymentResponse(syncPhonePePayment(paymentNumber, principal));
    }

    public PaymentStatusInvoiceResponse syncPhonePeStatusWithInvoice(
            String paymentNumber, UserPrincipal principal) {
        Payment payment = syncPhonePePayment(paymentNumber, principal);
        InvoiceResponse invoice = payment.getStatus() == PaymentStatus.SUCCESS
                ? invoices.getForPolicy(payment.getPolicy().getId(), principal)
                : null;
        return new PaymentStatusInvoiceResponse(payment.getStatus(), invoice);
    }

    private Payment syncPhonePePayment(String paymentNumber, UserPrincipal principal) {
        Payment payment = payments.findByPaymentNumber(paymentNumber).orElseThrow(this::paymentNotFound);
        requirePhonePePayment(payment);
        Policy policy = policies.findByIdForUpdate(payment.getPolicy().getId())
                .filter(row -> row.getDeletedAt() == null && canAccess(row.getVendor().getId(), principal))
                .orElseThrow(this::policyNotFound);
        Payment lockedPayment = payments.findByPaymentNumberForUpdate(paymentNumber)
                .orElseThrow(this::paymentNotFound);
        return syncStatus(lockedPayment, policy);
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentResponse> search(DataQuery query, UserPrincipal principal) {
        if (query.createdFrom() != null && query.createdTo() != null
                && query.createdFrom().isAfter(query.createdTo())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "invalid_date_range",
                    "createdFrom must be on or before createdTo");
        }

        UUID vendorId = principal.role() == UserRole.ADMIN ? query.vendorId() : principal.vendorId();
        Specification<Payment> specification = (root, criteria, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            var policy = root.join("policy");

            if (query.search() != null && !query.search().isBlank()) {
                var farmer = policy.join("farmer");
                var vendor = policy.join("vendor");
                String term = "%" + query.search().trim().toLowerCase(Locale.ROOT)
                        .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                predicates.add(builder.or(
                        builder.like(builder.lower(root.get("paymentNumber")), term, '\\'),
                        builder.like(builder.lower(root.get("gateway")), term, '\\'),
                        builder.like(builder.lower(root.get("gatewayOrderId")), term, '\\'),
                        builder.like(builder.lower(root.get("gatewayPaymentId")), term, '\\'),
                        builder.like(builder.lower(root.get("paymentMethod")), term, '\\'),
                        builder.like(builder.lower(policy.get("policyNumber")), term, '\\'),
                        builder.like(builder.lower(farmer.get("fullName")), term, '\\'),
                        builder.like(builder.lower(farmer.get("customerCode")), term, '\\'),
                        builder.like(builder.lower(vendor.get("name")), term, '\\'),
                        builder.like(builder.lower(vendor.get("vendorCode")), term, '\\')));
            }
            if (query.status() != null && !query.status().isBlank()) {
                PaymentStatus status;
                try {
                    status = PaymentStatus.valueOf(query.status().trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException exception) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "invalid_status",
                            "Unsupported payment status: " + query.status());
                }
                predicates.add(builder.equal(root.get("status"), status));
            }
            if (query.createdFrom() != null) {
                predicates.add(builder.greaterThanOrEqualTo(root.get("createdAt"),
                        query.createdFrom().atStartOfDay().toInstant(ZoneOffset.UTC)));
            }
            if (query.createdTo() != null) {
                predicates.add(builder.lessThan(root.get("createdAt"),
                        query.createdTo().plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)));
            }
            if (vendorId != null) {
                predicates.add(builder.equal(policy.get("vendor").get("id"), vendorId));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
        var page = payments.findAll(specification,
                DataQuerySupport.pageable(query,
                        Set.of("paymentNumber", "gateway", "amount", "status", "createdAt", "updatedAt")));
        return PageResponse.from(page.map(this::toPaymentResponse));
    }

    public void handlePhonePeWebhook(String authorization, String body) throws PhonePeException {
        CallbackResponse callback = phonePeClient.validateCallback(webhookUsername, webhookPassword,
                authorization, body);
        if (callback == null || callback.getPayload() == null || !isOrderCallback(callback.getType())) {
            return;
        }

        String merchantOrderId = callback.getPayload().getMerchantOrderId();
        if (isBlank(merchantOrderId)) {
            return;
        }
        payments.findByMerchantOrderId(merchantOrderId)
                .filter(payment -> "PHONEPE".equals(payment.getGateway()))
                .ifPresent(payment -> {
                    Policy policy = policies.findByIdForUpdate(payment.getPolicy().getId())
                            .orElseThrow(this::policyNotFound);
                    Payment lockedPayment = payments.findByIdForUpdate(payment.getId())
                            .orElseThrow(this::paymentNotFound);
                    syncStatus(lockedPayment, policy);
                });
    }

    private Payment syncStatus(Payment payment, Policy policy) {
        if (payment.getStatus() != PaymentStatus.PENDING) {
            return payment;
        }

        OrderStatusResponse status;
        try {
            status = phonePeClient.getOrderStatus(payment.getMerchantOrderId());
        } catch (PhonePeException exception) {
            throw phonePeUnavailable();
        }
        if (status == null) {
            throw phonePeUnavailable();
        }

        logger.info("PhonePe order status for payment {} is {}", payment.getId(), status.getState());
        boolean gatewayOrderIdWasMissing = isBlank(payment.getGatewayOrderId());
        if (!isBlank(status.getOrderId())) {
            if (!isBlank(payment.getGatewayOrderId())
                    && !payment.getGatewayOrderId().equals(status.getOrderId())) {
                throw new ApiException(HttpStatus.CONFLICT, "payment_order_mismatch",
                        "PhonePe order details do not match the payment");
            }
            payment.setGatewayOrderId(status.getOrderId());
        }
        if (isCompleted(status.getState())) {
            if ((!isBlank(status.getMerchantOrderId())
                    && !payment.getMerchantOrderId().equals(status.getMerchantOrderId()))
                    || status.getAmount() != toPaise(payment.getAmount())) {
                throw new ApiException(HttpStatus.CONFLICT, "payment_amount_mismatch",
                        "PhonePe order details do not match the policy payment");
            }
            completePayment(payment, policy, status);
            return payments.saveAndFlush(payment);
        } else if (isState(status.getState(), "FAILED")) {
            payment.setStatus(PaymentStatus.FAILED);
            payment.setCheckoutToken(null);
            return payments.saveAndFlush(payment);
        }
        if (gatewayOrderIdWasMissing && !isBlank(status.getOrderId())) {
            return payments.saveAndFlush(payment);
        }
        return payment;
    }

    private void completePayment(Payment payment, Policy policy, OrderStatusResponse status) {
        PaymentDetail completedDetail = status.getPaymentDetails() == null ? null
                : status.getPaymentDetails().stream()
                        .filter(detail -> detail != null && isCompleted(detail.getState()))
                        .findFirst()
                        .orElse(null);
        payment.setStatus(PaymentStatus.SUCCESS);
        payment.setCheckoutToken(null);
        if (completedDetail != null) {
            payment.setGatewayPaymentId(completedDetail.getTransactionId());
            if (completedDetail.getPaymentMode() != null) {
                payment.setPaymentMethod(completedDetail.getPaymentMode().name());
            }
        }
        Instant purchasedAt = Instant.now();
        if (policy.getStatus() == PolicyStatus.PENDING) {
            policy.setStatus(PolicyStatus.ACTIVE);
            policy.setPurchasedAt(purchasedAt);
        }
        invoices.createForPayment(policy, payment);
    }

    private boolean isOrderCallback(CallbackType type) {
        return type == CallbackType.PG_ORDER_COMPLETED
                || type == CallbackType.PG_ORDER_FAILED
                || type == CallbackType.PG_TRANSACTION_ATTEMPT_FAILED
                || type == CallbackType.CHECKOUT_ORDER_COMPLETED
                || type == CallbackType.CHECKOUT_ORDER_FAILED
                || type == CallbackType.CHECKOUT_TRANSACTION_ATTEMPT_FAILED;
    }

    private boolean isCompleted(String state) {
        return isState(state, "COMPLETED") || isState(state, "SUCCESS");
    }

    private boolean isState(String actual, String expected) {
        return actual != null && expected.equalsIgnoreCase(actual.trim());
    }

    private long toPaise(BigDecimal amount) {
        try {
            long paise = amount.movePointRight(2).longValueExact();
            if (paise <= 0) {
                throw new ArithmeticException("amount must be positive");
            }
            return paise;
        } catch (ArithmeticException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "invalid_payment_amount",
                    "Payment amount must be a positive value with at most two decimal places");
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private CreateSdkOrderResponse requestPhonePeOrder(String merchantOrderId, long amountPaise) {
        try {
            CreateSdkOrderRequest request = CreateSdkOrderRequest.StandardCheckoutBuilder()
                    .merchantOrderId(merchantOrderId)
                    .amount(amountPaise)
                    .redirectUrl(redirectUrl)
                    .build();
            return phonePeClient.createSdkOrder(request);
        } catch (PhonePeException exception) {
            throw phonePeUnavailable();
        }
    }

    private boolean isValidOrderResponse(CreateSdkOrderResponse response) {
        return response != null && !isBlank(response.getOrderId()) && !isBlank(response.getToken());
    }

    private PhonePeOrderResponse toPhonePeOrderResponse(Payment payment) {
        return new PhonePeOrderResponse(payment.getPaymentNumber(), merchantId,
                payment.getGatewayOrderId(), payment.getCheckoutToken());
    }

    private void requirePhonePePayment(Payment payment) {
        if (!"PHONEPE".equals(payment.getGateway())) {
            throw new ApiException(HttpStatus.CONFLICT, "unsupported_payment_gateway",
                    "This payment was not created through PhonePe");
        }
    }

    private boolean canAccess(UUID vendorId, UserPrincipal principal) {
        return principal.role() == UserRole.ADMIN || vendorId.equals(principal.vendorId());
    }

    private PaymentResponse toPaymentResponse(Payment payment) {
        return new PaymentResponse(payment.getPaymentNumber(), payment.getPolicy().getPolicyNumber(),
                payment.getGateway(), payment.getGatewayOrderId(), payment.getGatewayPaymentId(),
                payment.getPaymentMethod(),
                payment.getAmount(), payment.getStatus(), payment.getCreatedAt(), payment.getUpdatedAt());
    }

    private ApiException phonePeUnavailable() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "phonepe_unavailable",
                "PhonePe could not process the payment request");
    }

    private ApiException policyNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "policy_not_found", "Policy was not found");
    }

    private ApiException paymentNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "payment_not_found", "Payment was not found");
    }
}
