package com.flashcart.payment.service;

import com.flashcart.payment.event.PaymentResultEvent;
import com.flashcart.payment.model.Payment;
import com.flashcart.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final double successRate;
    private final Random random = new Random();

    public PaymentService(PaymentRepository paymentRepository,
                          KafkaTemplate<String, Object> kafkaTemplate,
                          @Value("${flashcart.gateway.success-rate}") double successRate) {
        this.paymentRepository = paymentRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.successRate = successRate;
    }

    /**
     * Idempotent payment processing: the idempotency key has a unique constraint,
     * so a retry with the same key returns the stored result instead of charging
     * twice. The unique index also closes the race where two requests with the
     * same key arrive concurrently — the second insert fails and re-reads.
     */
    public Payment processPayment(String orderId, BigDecimal amount, String idempotencyKey) {
        Optional<Payment> existing = paymentRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            log.info("Idempotent replay for key {}: returning stored payment {}",
                    idempotencyKey, existing.get().getId());
            return existing.get();
        }

        // Simulated payment gateway: configurable success rate (default 90%).
        boolean success = random.nextDouble() < successRate;
        Payment payment = new Payment(UUID.randomUUID().toString(), orderId, amount,
                success ? Payment.STATUS_SUCCESS : Payment.STATUS_FAILED, idempotencyKey);
        try {
            payment = paymentRepository.saveAndFlush(payment);
        } catch (DataIntegrityViolationException e) {
            return paymentRepository.findByIdempotencyKey(idempotencyKey).orElseThrow();
        }

        String topic = success ? "payment.success" : "payment.failed";
        kafkaTemplate.send(topic, orderId,
                new PaymentResultEvent(orderId, payment.getId(), payment.getStatus()));
        log.info("Payment {} for order {}: {}", payment.getId(), orderId, payment.getStatus());
        return payment;
    }
}
