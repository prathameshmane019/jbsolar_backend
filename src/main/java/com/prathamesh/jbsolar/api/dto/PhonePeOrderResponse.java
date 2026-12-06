package com.prathamesh.jbsolar.api.dto;

public record PhonePeOrderResponse(String paymentNumber, String merchantId, String orderId, String token) {
}
