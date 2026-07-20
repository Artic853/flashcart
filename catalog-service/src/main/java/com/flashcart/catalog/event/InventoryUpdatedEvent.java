package com.flashcart.catalog.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record InventoryUpdatedEvent(Long productId, int available) {
}
