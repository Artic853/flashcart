package com.flashcart.order.dto;

import java.util.List;

public record CreateOrderRequest(Long userId, List<ItemRequest> items) {

    public record ItemRequest(Long productId, int quantity) {
    }
}
