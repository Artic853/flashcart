package com.flashcart.order.event;

import java.math.BigDecimal;
import java.util.List;

public record OrderCreatedEvent(String orderId, Long userId, BigDecimal totalAmount, List<Item> items) {

    public record Item(Long productId, int quantity) {
    }
}
