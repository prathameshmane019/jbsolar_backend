package com.prathamesh.jbsolar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import com.phonepe.sdk.pg.common.models.response.OrderStatusResponse;
import com.phonepe.sdk.pg.payments.v2.StandardCheckoutClient;
import com.phonepe.sdk.pg.payments.v2.models.request.CreateSdkOrderRequest;
import com.phonepe.sdk.pg.payments.v2.models.response.CreateSdkOrderResponse;
import com.prathamesh.jbsolar.api.dto.InvoiceResponse;
import com.prathamesh.jbsolar.api.dto.PaymentResponse;
import com.prathamesh.jbsolar.api.dto.PaymentStatusInvoiceResponse;
import com.prathamesh.jbsolar.api.dto.DataQuery;
import com.prathamesh.jbsolar.api.dto.PageResponse;
import com.prathamesh.jbsolar.api.dto.PhonePeOrderResponse;
import com.prathamesh.jbsolar.domain.Payment;
import com.prathamesh.jbsolar.domain.PaymentStatus;
import com.prathamesh.jbsolar.domain.Policy;
import com.prathamesh.jbsolar.domain.PolicyStatus;
import com.prathamesh.jbsolar.domain.UserRole;
import com.prathamesh.jbsolar.domain.Vendor;
import com.prathamesh.jbsolar.repository.PaymentRepository;
import com.prathamesh.jbsolar.repository.PolicyRepository;
import com.prathamesh.jbsolar.security.UserPrincipal;
import com.prathamesh.jbsolar.service.InvoiceService;
import com.prathamesh.jbsolar.service.PaymentService;

class PaymentServiceTests {

    @Test
    void storesPhonePeOrderIdWhenCreatingPayment() throws Exception {
        UUID policyId = UUID.randomUUID();
        UUID vendorId = UUID.randomUUID();
        PolicyRepository policies = mock(PolicyRepository.class);
        PaymentRepository payments = mock(PaymentRepository.class);
        InvoiceService invoices = mock(InvoiceService.class);
        StandardCheckoutClient phonePeClient = mock(StandardCheckoutClient.class);

        Vendor vendor = new Vendor();
        vendor.setId(vendorId);
        Policy policy = new Policy();
        policy.setId(policyId);
        policy.setVendor(vendor);
        policy.setStatus(PolicyStatus.PENDING);
        policy.setTotalAmount(new BigDecimal("100.00"));
        when(policies.findByIdForUpdate(policyId)).thenReturn(Optional.of(policy));
        when(payments.findFirstByPolicyIdAndGatewayAndStatusOrderByCreatedAtDesc(
                policyId, "PHONEPE", PaymentStatus.PENDING)).thenReturn(Optional.empty());

        CreateSdkOrderResponse phonePeOrder = new CreateSdkOrderResponse();
        phonePeOrder.setOrderId("OMO2607251627593576260751");
        phonePeOrder.setToken("checkout-token");
        when(phonePeClient.createSdkOrder(any(CreateSdkOrderRequest.class))).thenReturn(phonePeOrder);
        when(payments.saveAndFlush(any(Payment.class))).thenAnswer(invocation -> {
            Payment savedPayment = invocation.getArgument(0);
            savedPayment.setPaymentNumber("PAY-2026-000001");
            return savedPayment;
        });

        PaymentService service = new PaymentService(policies, payments, invoices, phonePeClient,
                "merchant", "https://example.test/redirect", "webhook-user", "webhook-password");
        UserPrincipal principal = new UserPrincipal(UUID.randomUUID(), null, vendorId,
                "+919000000000", UserRole.ADMIN);

        PhonePeOrderResponse response = service.createPhonePeOrder(policyId, principal);

        assertEquals("PAY-2026-000001", response.paymentNumber());
        assertEquals("OMO2607251627593576260751", response.orderId());
        ArgumentCaptor<Payment> savedPayment = ArgumentCaptor.forClass(Payment.class);
        verify(payments).saveAndFlush(savedPayment.capture());
        assertEquals("OMO2607251627593576260751", savedPayment.getValue().getGatewayOrderId());
        assertEquals("PHONEPE", savedPayment.getValue().getGateway());
        assertEquals("checkout-token", savedPayment.getValue().getCheckoutToken());
    }

    @Test
    void reusesExistingPendingPhonePeOrderAndToken() {
        UUID policyId = UUID.randomUUID();
        UUID vendorId = UUID.randomUUID();
        PolicyRepository policies = mock(PolicyRepository.class);
        PaymentRepository payments = mock(PaymentRepository.class);
        StandardCheckoutClient phonePeClient = mock(StandardCheckoutClient.class);

        Vendor vendor = new Vendor();
        vendor.setId(vendorId);
        Policy policy = new Policy();
        policy.setId(policyId);
        policy.setVendor(vendor);
        policy.setStatus(PolicyStatus.PENDING);
        policy.setTotalAmount(new BigDecimal("100.00"));
        when(policies.findByIdForUpdate(policyId)).thenReturn(Optional.of(policy));

        Payment pendingPayment = pendingPhonePePayment(policy, "checkout-token");
        when(payments.findFirstByPolicyIdAndGatewayAndStatusOrderByCreatedAtDesc(
                policyId, "PHONEPE", PaymentStatus.PENDING)).thenReturn(Optional.of(pendingPayment));

        PaymentService service = new PaymentService(policies, payments, mock(InvoiceService.class), phonePeClient,
                "merchant", "https://example.test/redirect", "webhook-user", "webhook-password");
        UserPrincipal principal = new UserPrincipal(UUID.randomUUID(), null, vendorId,
                "+919000000000", UserRole.ADMIN);

        PhonePeOrderResponse response = service.createPhonePeOrder(policyId, principal);

        assertEquals(pendingPayment.getPaymentNumber(), response.paymentNumber());
        assertEquals(pendingPayment.getGatewayOrderId(), response.orderId());
        assertEquals("checkout-token", response.token());
        verify(phonePeClient, never()).createSdkOrder(any(CreateSdkOrderRequest.class));
        verify(payments, never()).saveAndFlush(any(Payment.class));
    }

    @Test
    void refreshesMissingTokenOnExistingPendingPhonePeOrder() {
        UUID policyId = UUID.randomUUID();
        UUID vendorId = UUID.randomUUID();
        PolicyRepository policies = mock(PolicyRepository.class);
        PaymentRepository payments = mock(PaymentRepository.class);
        StandardCheckoutClient phonePeClient = mock(StandardCheckoutClient.class);

        Vendor vendor = new Vendor();
        vendor.setId(vendorId);
        Policy policy = new Policy();
        policy.setId(policyId);
        policy.setVendor(vendor);
        policy.setStatus(PolicyStatus.PENDING);
        policy.setTotalAmount(new BigDecimal("100.00"));
        when(policies.findByIdForUpdate(policyId)).thenReturn(Optional.of(policy));

        Payment pendingPayment = pendingPhonePePayment(policy, null);
        when(payments.findFirstByPolicyIdAndGatewayAndStatusOrderByCreatedAtDesc(
                policyId, "PHONEPE", PaymentStatus.PENDING)).thenReturn(Optional.of(pendingPayment));
        CreateSdkOrderResponse phonePeOrder = new CreateSdkOrderResponse();
        phonePeOrder.setOrderId("OMO2607251627593576260999");
        phonePeOrder.setToken("refreshed-checkout-token");
        when(phonePeClient.createSdkOrder(any(CreateSdkOrderRequest.class))).thenReturn(phonePeOrder);
        when(payments.saveAndFlush(pendingPayment)).thenReturn(pendingPayment);

        PaymentService service = new PaymentService(policies, payments, mock(InvoiceService.class), phonePeClient,
                "merchant", "https://example.test/redirect", "webhook-user", "webhook-password");
        UserPrincipal principal = new UserPrincipal(UUID.randomUUID(), null, vendorId,
                "+919000000000", UserRole.ADMIN);

        PhonePeOrderResponse response = service.createPhonePeOrder(policyId, principal);

        assertEquals(pendingPayment.getPaymentNumber(), response.paymentNumber());
        assertEquals("OMO2607251627593576260999", response.orderId());
        assertEquals("OMO2607251627593576260999", pendingPayment.getGatewayOrderId());
        assertEquals("refreshed-checkout-token", response.token());
        assertEquals("refreshed-checkout-token", pendingPayment.getCheckoutToken());
        verify(payments).saveAndFlush(pendingPayment);
    }

    @Test
    void listsPaymentsUsingReadableIdentifiers() {
        UUID vendorId = UUID.randomUUID();
        PaymentRepository payments = mock(PaymentRepository.class);
        PolicyRepository policies = mock(PolicyRepository.class);
        InvoiceService invoices = mock(InvoiceService.class);
        StandardCheckoutClient phonePeClient = mock(StandardCheckoutClient.class);

        Vendor vendor = new Vendor();
        vendor.setId(vendorId);
        Policy policy = new Policy();
        policy.setPolicyNumber("PLC-2026-000001");
        policy.setVendor(vendor);

        Payment payment = new Payment();
        payment.setPaymentNumber("PAY-2026-000001");
        payment.setPolicy(policy);
        payment.setGateway("PHONEPE");
        payment.setGatewayOrderId("OMO2607251627593576260751");
        payment.setGatewayPaymentId("TXN-123");
        payment.setPaymentMethod("UPI_INTENT");
        payment.setAmount(new BigDecimal("100.00"));
        payment.setStatus(PaymentStatus.SUCCESS);
        payment.setCreatedAt(Instant.parse("2026-12-06T00:00:00Z"));
        payment.setUpdatedAt(payment.getCreatedAt());

        when(payments.findAll(ArgumentMatchers.<Specification<Payment>>any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(payment), PageRequest.of(0, 10), 1));

        PaymentService service = new PaymentService(policies, payments, invoices, phonePeClient,
                "merchant", "https://example.test/redirect", "webhook-user", "webhook-password");
        UserPrincipal principal = new UserPrincipal(UUID.randomUUID(), null, vendorId,
                "+919000000000", UserRole.ADMIN);

        PageResponse<PaymentResponse> response = service.search(
                new DataQuery(0, 10, null, null, null, null, null, null, null), principal);

        assertEquals(1, response.totalElements());
        assertEquals("PAY-2026-000001", response.content().getFirst().paymentNumber());
        assertEquals("PLC-2026-000001", response.content().getFirst().policyNumber());
        assertEquals("OMO2607251627593576260751", response.content().getFirst().gatewayOrderId());
        assertEquals("UPI_INTENT", response.content().getFirst().paymentMethod());
    }

    private Payment pendingPhonePePayment(Policy policy, String checkoutToken) {
        Payment payment = new Payment();
        payment.setPaymentNumber("PAY-2026-000019");
        payment.setPolicy(policy);
        payment.setGateway("PHONEPE");
        payment.setMerchantOrderId("merchant-order-19");
        payment.setGatewayOrderId("OMO2607251627593576260751");
        payment.setCheckoutToken(checkoutToken);
        payment.setAmount(new BigDecimal("100.00"));
        payment.setStatus(PaymentStatus.PENDING);
        return payment;
    }

    @Test
    void completesPaymentWhenPhonePeReportsSuccess() {
        UUID paymentId = UUID.randomUUID();
        UUID policyId = UUID.randomUUID();
        UUID vendorId = UUID.randomUUID();
        String merchantOrderId = UUID.randomUUID().toString();

        PaymentRepository payments = mock(PaymentRepository.class);
        PolicyRepository policies = mock(PolicyRepository.class);
        InvoiceService invoices = mock(InvoiceService.class);
        StandardCheckoutClient phonePeClient = mock(StandardCheckoutClient.class);

        Vendor vendor = new Vendor();
        vendor.setId(vendorId);
        Policy policy = new Policy();
        policy.setId(policyId);
        policy.setPolicyNumber("PLC-2026-000001");
        policy.setVendor(vendor);

        Payment payment = new Payment();
        payment.setId(paymentId);
        payment.setPaymentNumber("PAY-2026-000001");
        payment.setPolicy(policy);
        payment.setGateway("PHONEPE");
        payment.setMerchantOrderId(merchantOrderId);
        payment.setAmount(new BigDecimal("100.00"));
        payment.setStatus(PaymentStatus.PENDING);

        when(payments.findByPaymentNumber("PAY-2026-000001")).thenReturn(Optional.of(payment));
        when(policies.findByIdForUpdate(policyId)).thenReturn(Optional.of(policy));
        when(payments.findByPaymentNumberForUpdate("PAY-2026-000001")).thenReturn(Optional.of(payment));
        when(payments.saveAndFlush(payment)).thenReturn(payment);

        OrderStatusResponse phonePeStatus = new OrderStatusResponse();
        phonePeStatus.setState("COMPLETED");
        phonePeStatus.setOrderId("OMO2607251627593576260751");
        phonePeStatus.setAmount(10000);
        when(phonePeClient.getOrderStatus(merchantOrderId)).thenReturn(phonePeStatus);

        PaymentService service = new PaymentService(policies, payments, invoices, phonePeClient,
                "merchant", "https://example.test/redirect", "webhook-user", "webhook-password");
        UserPrincipal principal = new UserPrincipal(UUID.randomUUID(), null, vendorId,
                "+919000000000", UserRole.ADMIN);

        InvoiceResponse invoice = mock(InvoiceResponse.class);
        when(invoices.getForPolicy(policyId, principal)).thenReturn(invoice);

        PaymentStatusInvoiceResponse response =
                service.syncPhonePeStatusWithInvoice("PAY-2026-000001", principal);

        assertEquals(PaymentStatus.SUCCESS, response.status());
        assertEquals(invoice, response.invoice());
        assertEquals(PolicyStatus.ACTIVE, policy.getStatus());
        verify(invoices).createForPayment(policy, payment);
        verify(payments).saveAndFlush(payment);
    }
}
