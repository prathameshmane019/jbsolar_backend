package com.prathamesh.jbsolar.api.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.prathamesh.jbsolar.domain.PaymentStatus;

public record PaymentResponse(String paymentNumber, String policyNumber, String gateway,
        String gatewayOrderId, String gatewayPaymentId, String paymentMethod,
        BigDecimal amount, PaymentStatus status,
        Instant createdAt, Instant updatedAt) {
}
