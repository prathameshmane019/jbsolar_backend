package com.prathamesh.jbsolar.api.dto;

import java.util.UUID;

public record PhonePeOrderResponse(UUID paymentId, String merchantId, String orderId, String token) {
}
