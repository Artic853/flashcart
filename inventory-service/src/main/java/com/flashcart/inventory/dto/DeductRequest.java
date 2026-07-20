package com.flashcart.inventory.dto;

public record DeductRequest(Long productId, String orderId, int quantity) {
}
