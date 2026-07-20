package com.flashcart.order.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record PaymentResultEvent(String orderId, String paymentId, String status) {
}
