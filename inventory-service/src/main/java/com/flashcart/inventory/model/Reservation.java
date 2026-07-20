package com.flashcart.inventory.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "reservations")
public class Reservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "order_id", nullable = false, length = 36)
    private String orderId;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", updatable = false, insertable = false)
    private Instant createdAt;

    public Reservation() {
    }

    public Reservation(Long productId, String orderId, int quantity, Instant expiresAt) {
        this.productId = productId;
        this.orderId = orderId;
        this.quantity = quantity;
        this.expiresAt = expiresAt;
    }

    public Long getId() { return id; }
    public Long getProductId() { return productId; }
    public String getOrderId() { return orderId; }
    public int getQuantity() { return quantity; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
}
