package com.prathamesh.jbsolar.api;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.phonepe.sdk.pg.common.exception.PhonePeException;
import com.prathamesh.jbsolar.service.PaymentService;

@RestController
public class PhonePeWebhookController {
    private final PaymentService payments;

    public PhonePeWebhookController(PaymentService payments) {
        this.payments = payments;
    }

    @PostMapping("/api/v1/payments/phonepe/webhook")
    public ResponseEntity<Void> webhook(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestBody String body) {
        if (authorization == null || authorization.isBlank() || body.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        try {
            payments.handlePhonePeWebhook(authorization, body);
            return ResponseEntity.ok().build();
        } catch (PhonePeException exception) {
            return ResponseEntity.badRequest().build();
        }
    }
}
