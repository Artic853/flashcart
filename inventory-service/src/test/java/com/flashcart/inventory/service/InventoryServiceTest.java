package com.flashcart.inventory.service;

import com.flashcart.inventory.dto.ReserveRequest;
import com.flashcart.inventory.dto.StockResponse;
import com.flashcart.inventory.model.Inventory;
import com.flashcart.inventory.model.Reservation;
import com.flashcart.inventory.repository.InventoryRepository;
import com.flashcart.inventory.repository.ReservationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryServiceTest {

    private InventoryRepository inventoryRepository;
    private ReservationRepository reservationRepository;
    private KafkaTemplate<String, Object> kafkaTemplate;
    private InventoryService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        inventoryRepository = mock(InventoryRepository.class);
        reservationRepository = mock(ReservationRepository.class);
        kafkaTemplate = mock(KafkaTemplate.class);
        service = new InventoryService(inventoryRepository, reservationRepository, kafkaTemplate, 15);
    }

    @Test
    void reserveSucceedsWhenStockAvailable() {
        Inventory inv = new Inventory(1L, 10);
        when(inventoryRepository.findForUpdate(1L)).thenReturn(Optional.of(inv));

        StockResponse response = service.reserve(new ReserveRequest(1L, "order-1", 3));

        assertEquals(3, response.reserved());
        assertEquals(7, response.available());
        verify(reservationRepository).save(any(Reservation.class));
    }

    @Test
    void reserveFailsWith409WhenInsufficientStock() {
        Inventory inv = new Inventory(1L, 2);
        when(inventoryRepository.findForUpdate(1L)).thenReturn(Optional.of(inv));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.reserve(new ReserveRequest(1L, "order-1", 5)));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(reservationRepository, never()).save(any());
        assertEquals(0, inv.getReserved());
    }

    @Test
    void reservedStockCountsAgainstAvailability() {
        Inventory inv = new Inventory(1L, 10);
        inv.setReserved(8);
        when(inventoryRepository.findForUpdate(1L)).thenReturn(Optional.of(inv));

        assertThrows(ResponseStatusException.class,
                () -> service.reserve(new ReserveRequest(1L, "order-2", 3)));
    }
}
