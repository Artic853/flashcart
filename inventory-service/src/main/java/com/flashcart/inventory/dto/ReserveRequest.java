package com.flashcart.inventory.dto;

public record ReserveRequest(Long productId, String orderId, int quantity) {
}
