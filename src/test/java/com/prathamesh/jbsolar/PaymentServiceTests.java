package com.prathamesh.jbsolar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.phonepe.sdk.pg.common.models.response.OrderStatusResponse;
import com.phonepe.sdk.pg.payments.v2.StandardCheckoutClient;
import com.prathamesh.jbsolar.api.dto.PaymentResponse;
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
        policy.setVendor(vendor);

        Payment payment = new Payment();
        payment.setId(paymentId);
        payment.setPolicy(policy);
        payment.setGateway("PHONEPE");
        payment.setGatewayOrderId(merchantOrderId);
        payment.setAmount(new BigDecimal("100.00"));
        payment.setStatus(PaymentStatus.PENDING);

        when(payments.findById(paymentId)).thenReturn(Optional.of(payment));
        when(policies.findByIdForUpdate(policyId)).thenReturn(Optional.of(policy));
        when(payments.findByIdForUpdate(paymentId)).thenReturn(Optional.of(payment));
        when(payments.saveAndFlush(payment)).thenReturn(payment);

        OrderStatusResponse phonePeStatus = new OrderStatusResponse();
        phonePeStatus.setState("COMPLETED");
        phonePeStatus.setAmount(10000);
        when(phonePeClient.getOrderStatus(merchantOrderId)).thenReturn(phonePeStatus);

        PaymentService service = new PaymentService(policies, payments, invoices, phonePeClient,
                "merchant", "https://example.test/redirect", "webhook-user", "webhook-password");
        UserPrincipal principal = new UserPrincipal(UUID.randomUUID(), null, vendorId,
                "+919000000000", UserRole.ADMIN);

        PaymentResponse response = service.syncPhonePeStatus(paymentId, principal);

        assertEquals(PaymentStatus.SUCCESS, response.status());
        assertEquals(PolicyStatus.ACTIVE, policy.getStatus());
        verify(invoices).createForPayment(policy, payment);
        verify(payments).saveAndFlush(payment);
    }
}
