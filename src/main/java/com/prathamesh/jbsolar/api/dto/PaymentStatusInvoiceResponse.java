package com.prathamesh.jbsolar.api.dto;

import com.prathamesh.jbsolar.domain.PaymentStatus;

public record PaymentStatusInvoiceResponse(PaymentStatus status, InvoiceResponse invoice) {
}
