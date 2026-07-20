package com.flashcart.inventory.event;

public record InventoryUpdatedEvent(Long productId, int available) {
}
