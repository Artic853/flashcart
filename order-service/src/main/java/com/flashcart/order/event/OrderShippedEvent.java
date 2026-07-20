package com.flashcart.order.event;

public record OrderShippedEvent(String orderId, Long userId) {
}
