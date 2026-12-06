package com.prathamesh.jbsolar.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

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
import com.prathamesh.jbsolar.api.dto.PaymentResponse;
import com.prathamesh.jbsolar.api.dto.PhonePeOrderResponse;
import com.prathamesh.jbsolar.domain.Payment;
import com.prathamesh.jbsolar.domain.PaymentStatus;
import com.prathamesh.jbsolar.domain.Policy;
import com.prathamesh.jbsolar.domain.PolicyStatus;
import com.prathamesh.jbsolar.domain.UserRole;
import com.prathamesh.jbsolar.repository.PaymentRepository;
import com.prathamesh.jbsolar.repository.PolicyRepository;
import com.prathamesh.jbsolar.security.UserPrincipal;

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

        var existingPayment = payments.findFirstByPolicyIdAndGatewayAndStatusOrderByCreatedAtDesc(
                policyId, "PHONEPE", PaymentStatus.PENDING);
        if (existingPayment.isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "payment_in_progress",
                    "A payment is already in progress for this policy; check its status before retrying");
        }

        long amountPaise = toPaise(policy.getTotalAmount());
        String merchantOrderId = UUID.randomUUID().toString();
        CreateSdkOrderResponse response;
        try {
            CreateSdkOrderRequest request = CreateSdkOrderRequest.StandardCheckoutBuilder()
                    .merchantOrderId(merchantOrderId)
                    .amount(amountPaise)
                    .redirectUrl(redirectUrl)
                    .build();
            response = phonePeClient.createSdkOrder(request);
        } catch (PhonePeException exception) {
            throw phonePeUnavailable();
        }
        if (response == null || isBlank(response.getOrderId()) || isBlank(response.getToken())) {
            throw phonePeUnavailable();
        }

        Payment payment = new Payment();
        payment.setPolicy(policy);
        payment.setGateway("PHONEPE");
        payment.setGatewayOrderId(merchantOrderId);
        payment.setAmount(policy.getTotalAmount());
        payment.setStatus(PaymentStatus.PENDING);
        payments.save(payment);

        return new PhonePeOrderResponse(payment.getId(), merchantId, response.getOrderId(), response.getToken());
    }

    public PaymentResponse syncPhonePeStatus(UUID paymentId, UserPrincipal principal) {
        Payment payment = payments.findById(paymentId).orElseThrow(this::paymentNotFound);
        requirePhonePePayment(payment);
        Policy policy = policies.findByIdForUpdate(payment.getPolicy().getId())
                .filter(row -> row.getDeletedAt() == null && canAccess(row.getVendor().getId(), principal))
                .orElseThrow(this::policyNotFound);
        Payment lockedPayment = payments.findByIdForUpdate(paymentId).orElseThrow(this::paymentNotFound);
        return toPaymentResponse(syncStatus(lockedPayment, policy));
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
        payments.findByGatewayOrderId(merchantOrderId)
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
            status = phonePeClient.getOrderStatus(payment.getGatewayOrderId());
        } catch (PhonePeException exception) {
            throw phonePeUnavailable();
        }
        if (status == null) {
            throw phonePeUnavailable();
        }

        logger.info("PhonePe order status for payment {} is {}", payment.getId(), status.getState());
        if (isCompleted(status.getState())) {
            if ((!isBlank(status.getMerchantOrderId())
                    && !payment.getGatewayOrderId().equals(status.getMerchantOrderId()))
                    || status.getAmount() != toPaise(payment.getAmount())) {
                throw new ApiException(HttpStatus.CONFLICT, "payment_amount_mismatch",
                        "PhonePe order details do not match the policy payment");
            }
            completePayment(payment, policy, status);
            return payments.saveAndFlush(payment);
        } else if (isState(status.getState(), "FAILED")) {
            payment.setStatus(PaymentStatus.FAILED);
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
        return new PaymentResponse(payment.getId(), payment.getPaymentNumber(), payment.getPolicy().getId(),
                payment.getGateway(), payment.getGatewayOrderId(), payment.getAmount(), payment.getStatus(),
                invoices.findIdByPolicyId(payment.getPolicy().getId()));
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
