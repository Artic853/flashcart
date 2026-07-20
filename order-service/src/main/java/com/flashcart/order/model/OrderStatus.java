package com.flashcart.order.model;

// Saga state machine: CREATED -> RESERVED -> PAID/CANCELLED -> SHIPPED -> DELIVERED
public enum OrderStatus {
    CREATED,
    RESERVED,
    PAID,
    CANCELLED,
    SHIPPED,
    DELIVERED
}
