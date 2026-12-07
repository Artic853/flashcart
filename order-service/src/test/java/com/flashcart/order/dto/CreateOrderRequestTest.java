package com.flashcart.order.dto;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import com.flashcart.order.dto.CreateOrderRequest.ItemRequest;

class CreateOrderRequestTest {
    @Test void validatesAllLinesBeforeReserving() {
        var item = new ItemRequest(3L, 2);
        assertTrue(new CreateOrderRequest(1L, List.of(item)).isValid());
        assertFalse(new CreateOrderRequest(1L, List.of(item, item)).isValid());
        assertFalse(new CreateOrderRequest(0L, List.of(item)).isValid());
        assertFalse(new CreateOrderRequest(1L, Arrays.asList(item, null)).isValid());
        assertFalse(new CreateOrderRequest(1L, null).isValid());
        assertFalse(new CreateOrderRequest(1L, List.of(new ItemRequest(null, 1))).isValid());
        assertFalse(new CreateOrderRequest(1L, List.of(new ItemRequest(2L, -1))).isValid());
        assertFalse(new CreateOrderRequest(1L, List.of(new ItemRequest(2L, 0))).isValid());
    }
}
