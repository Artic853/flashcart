package com.flashcart.inventory.service;

import com.flashcart.inventory.dto.DeductRequest;
import com.flashcart.inventory.dto.ReserveRequest;
import com.flashcart.inventory.dto.StockResponse;
import com.flashcart.inventory.event.InventoryUpdatedEvent;
import com.flashcart.inventory.model.Inventory;
import com.flashcart.inventory.model.Reservation;
import com.flashcart.inventory.repository.InventoryRepository;
import com.flashcart.inventory.repository.ReservationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
public class InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryService.class);
    private static final String TOPIC = "inventory.updated";

    private final InventoryRepository inventoryRepository;
    private final ReservationRepository reservationRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final Duration reservationTtl;

    public InventoryService(InventoryRepository inventoryRepository,
                            ReservationRepository reservationRepository,
                            KafkaTemplate<String, Object> kafkaTemplate,
                            @Value("${flashcart.reservation.ttl-minutes}") long ttlMinutes) {
        this.inventoryRepository = inventoryRepository;
        this.reservationRepository = reservationRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.reservationTtl = Duration.ofMinutes(ttlMinutes);
    }

    @Transactional(readOnly = true)
    public StockResponse getStock(Long productId) {
        Inventory inv = inventoryRepository.findById(productId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No inventory for product " + productId));
        return toResponse(inv);
    }

    @Transactional
    public StockResponse setStock(Long productId, int quantity) {
        Inventory inv = inventoryRepository.findForUpdate(productId)
                .orElseGet(() -> new Inventory(productId, 0));
        inv.setQuantity(quantity);
        inventoryRepository.save(inv);
        publishUpdate(inv);
        return toResponse(inv);
    }

    @Transactional
    public StockResponse reserve(ReserveRequest request) {
        if (request.quantity() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "quantity must be positive");
        }
        Inventory inv = inventoryRepository.findForUpdate(request.productId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No inventory for product " + request.productId()));
        if (inv.available() < request.quantity()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Insufficient stock for product " + request.productId()
                            + ": available=" + inv.available() + ", requested=" + request.quantity());
        }
        inv.setReserved(inv.getReserved() + request.quantity());
        reservationRepository.save(new Reservation(
                request.productId(), request.orderId(), request.quantity(),
                Instant.now().plus(reservationTtl)));
        publishUpdate(inv);
        return toResponse(inv);
    }

    @Transactional
    public void releaseByOrder(String orderId) {
        List<Reservation> reservations = reservationRepository.findByOrderId(orderId);
        for (Reservation reservation : reservations) {
            release(reservation);
        }
    }

    @Transactional
    public StockResponse deduct(DeductRequest request) {
        Reservation reservation = reservationRepository
                .findByOrderIdAndProductId(request.orderId(), request.productId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "No active reservation for order " + request.orderId()
                                + ", product " + request.productId()));
        Inventory inv = inventoryRepository.findForUpdate(request.productId()).orElseThrow();
        inv.setQuantity(inv.getQuantity() - reservation.getQuantity());
        inv.setReserved(Math.max(0, inv.getReserved() - reservation.getQuantity()));
        reservationRepository.delete(reservation);
        publishUpdate(inv);
        return toResponse(inv);
    }

    // Safety net: reservations not confirmed or released within the TTL are returned to stock.
    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public void expireReservations() {
        List<Reservation> expired = reservationRepository.findByExpiresAtBefore(Instant.now());
        for (Reservation reservation : expired) {
            log.info("Expiring reservation {} (order {}, product {}, qty {})",
                    reservation.getId(), reservation.getOrderId(),
                    reservation.getProductId(), reservation.getQuantity());
            release(reservation);
        }
    }

    private void release(Reservation reservation) {
        Inventory inv = inventoryRepository.findForUpdate(reservation.getProductId()).orElseThrow();
        inv.setReserved(Math.max(0, inv.getReserved() - reservation.getQuantity()));
        reservationRepository.delete(reservation);
        publishUpdate(inv);
    }

    // Publish only after the transaction commits: if the stock change rolls
    // back, no event announcing it must ever reach consumers.
    private void publishUpdate(Inventory inv) {
        InventoryUpdatedEvent event = new InventoryUpdatedEvent(inv.getProductId(), inv.available());
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    kafkaTemplate.send(TOPIC, String.valueOf(event.productId()), event);
                }
            });
        } else {
            kafkaTemplate.send(TOPIC, String.valueOf(event.productId()), event);
        }
    }

    private StockResponse toResponse(Inventory inv) {
        return new StockResponse(inv.getProductId(), inv.getQuantity(), inv.getReserved(), inv.available());
    }
}
