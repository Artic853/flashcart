package com.flashcart.catalog.service;

import com.flashcart.catalog.event.InventoryUpdatedEvent;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class InventoryEventListener {

    private final ProductService productService;

    public InventoryEventListener(ProductService productService) {
        this.productService = productService;
    }

    @KafkaListener(topics = "inventory.updated")
    public void onInventoryUpdated(InventoryUpdatedEvent event) {
        if (event != null && event.productId() != null) {
            productService.evictFromCache(event.productId());
        }
    }
}
