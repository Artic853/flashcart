package com.flashcart.payment.service;

import com.flashcart.payment.model.Payment;
import com.flashcart.payment.repository.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentServiceTest {

    private PaymentRepository repository;
    private KafkaTemplate<String, Object> kafkaTemplate;
    private PaymentService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        repository = mock(PaymentRepository.class);
        kafkaTemplate = mock(KafkaTemplate.class);
        service = new PaymentService(repository, kafkaTemplate, 1.0);
    }

    @Test
    void replayWithSameIdempotencyKeyReturnsStoredPaymentWithoutRecharging() {
        Payment stored = new Payment("pay-1", "order-1", new BigDecimal("100.00"),
                Payment.STATUS_SUCCESS, "key-1");
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(stored));

        Payment result = service.processPayment("order-1", new BigDecimal("100.00"), "key-1");

        assertSame(stored, result);
        verify(repository, never()).saveAndFlush(any());
        verify(kafkaTemplate, never()).send(anyString(), anyString(), any());
    }

    @Test
    void newKeyProcessesPaymentAndPublishesResult() {
        when(repository.findByIdempotencyKey("key-2")).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

        Payment result = service.processPayment("order-2", new BigDecimal("50.00"), "key-2");

        // successRate = 1.0 in this test, so the outcome is deterministic
        assertEquals(Payment.STATUS_SUCCESS, result.getStatus());
        verify(kafkaTemplate).send(eq("payment.success"), anyString(), any());
    }
}
