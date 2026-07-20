package com.flashcart.inventory.repository;

import com.flashcart.inventory.model.Reservation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    List<Reservation> findByOrderId(String orderId);

    Optional<Reservation> findByOrderIdAndProductId(String orderId, Long productId);

    List<Reservation> findByExpiresAtBefore(Instant cutoff);
}
