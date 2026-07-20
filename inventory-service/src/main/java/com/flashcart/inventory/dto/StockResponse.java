package com.flashcart.inventory.dto;

public record StockResponse(Long productId, int quantity, int reserved, int available) {
}
