package com.prathamesh.jbsolar.api;

import java.net.URI;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.prathamesh.jbsolar.api.dto.InvoiceResponse;
import com.prathamesh.jbsolar.api.dto.PaymentResponse;
import com.prathamesh.jbsolar.api.dto.PhonePeOrderResponse;
import com.prathamesh.jbsolar.security.UserPrincipal;
import com.prathamesh.jbsolar.service.InvoiceService;
import com.prathamesh.jbsolar.service.PaymentService;

@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasAnyRole('ADMIN', 'VENDOR_AGENT')")
public class PaymentController {
    private final PaymentService payments;
    private final InvoiceService invoices;

    public PaymentController(PaymentService payments, InvoiceService invoices) {
        this.payments = payments;
        this.invoices = invoices;
    }

    @PostMapping("/policies/{policyId}/payments/phonepe-order")
    public ResponseEntity<PhonePeOrderResponse> createPhonePeOrder(@PathVariable UUID policyId,
            @AuthenticationPrincipal UserPrincipal principal) {
        PhonePeOrderResponse payment = payments.createPhonePeOrder(policyId, principal);
        return ResponseEntity.created(URI.create("/api/v1/payments/" + payment.paymentId() + "/status"))
                .body(payment);
    }

    @GetMapping("/payments/{paymentId}/status")
    public PaymentResponse getPaymentStatus(@PathVariable UUID paymentId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return payments.syncPhonePeStatus(paymentId, principal);
    }

    @GetMapping("/policies/{policyId}/invoice")
    public InvoiceResponse getInvoiceForPolicy(@PathVariable UUID policyId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return invoices.getForPolicy(policyId, principal);
    }

}
