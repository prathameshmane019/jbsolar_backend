package com.prathamesh.jbsolar.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import com.prathamesh.jbsolar.domain.PaymentStatus;

public record InvoiceResponse(
        String invoiceNumber, LocalDate invoiceDate, Instant createdAt,
        BigDecimal amount, BigDecimal gstAmount, BigDecimal totalAmount, BigDecimal gstPercentage,
        String policyNumber, LocalDate policyStartDate, LocalDate policyEndDate,
        BigDecimal pumpPowerHp, BigDecimal motorHeadMeters,
        String planName, String planCode, Integer durationMonths,
        String farmerName, String farmerCode, String farmerMobile, String farmerAddress,
        String vendorName, String vendorCode, String vendorMobile, String vendorEmail,
        String paymentNumber, PaymentStatus paymentStatus, String paymentMethod, String gateway,
        String gatewayOrderId, String gatewayPaymentId, Instant paidAt) {
}
