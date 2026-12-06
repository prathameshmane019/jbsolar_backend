package com.prathamesh.jbsolar.api;

import java.net.URI;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.prathamesh.jbsolar.api.dto.DataQuery;
import com.prathamesh.jbsolar.api.dto.PageResponse;
import com.prathamesh.jbsolar.api.dto.PaymentResponse;
import com.prathamesh.jbsolar.api.dto.PaymentStatusInvoiceResponse;
import com.prathamesh.jbsolar.api.dto.PhonePeOrderResponse;
import com.prathamesh.jbsolar.security.UserPrincipal;
import com.prathamesh.jbsolar.service.PaymentService;

@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasAnyRole('ADMIN', 'VENDOR_AGENT')")
public class PaymentController {
    private final PaymentService payments;

    public PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    @GetMapping("/payments")
    public PageResponse<PaymentResponse> listPayments(@ModelAttribute DataQuery query,
            @AuthenticationPrincipal UserPrincipal principal) {
        return payments.search(query, principal);
    }

    @PostMapping("/policies/{policyId}/payments/phonepe-order")
    public ResponseEntity<PhonePeOrderResponse> createPhonePeOrder(@PathVariable UUID policyId,
            @AuthenticationPrincipal UserPrincipal principal) {
        PhonePeOrderResponse payment = payments.createPhonePeOrder(policyId, principal);
        return ResponseEntity.created(URI.create("/api/v1/payments/" + payment.paymentNumber() + "/status"))
                .body(payment);
    }

    @GetMapping("/payments/{paymentNumber}/status")
    public PaymentResponse getPaymentStatus(@PathVariable String paymentNumber,
            @AuthenticationPrincipal UserPrincipal principal) {
        return payments.syncPhonePeStatus(paymentNumber, principal);
    }

    @GetMapping("/payments/{paymentNumber}/status-with-invoice")
    public PaymentStatusInvoiceResponse getPaymentStatusWithInvoice(@PathVariable String paymentNumber,
            @AuthenticationPrincipal UserPrincipal principal) {
        return payments.syncPhonePeStatusWithInvoice(paymentNumber, principal);
    }

}
