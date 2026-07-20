package com.flashcart.payment.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public record OrderCreatedEvent(String orderId, Long userId, BigDecimal totalAmount) {
}
