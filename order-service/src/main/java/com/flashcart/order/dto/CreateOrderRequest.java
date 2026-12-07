package com.flashcart.order.dto;

import java.util.HashSet;
import java.util.List;

public record CreateOrderRequest(Long userId, List<ItemRequest> items) {

    /** Reject the entire request before catalog I/O or stock reservation. */
    public boolean isValid() {
        if (userId == null || userId < 1 || items == null || items.isEmpty()) return false;
        var ids = new HashSet<Long>();
        for (ItemRequest item : items) {
            if (item == null || item.productId() == null || item.productId() < 1
                    || item.quantity() < 1 || !ids.add(item.productId())) return false;
        }
        return true;
    }

    public record ItemRequest(Long productId, int quantity) {
    }
}
