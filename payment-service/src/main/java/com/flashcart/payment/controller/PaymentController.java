package com.flashcart.payment.controller;

import com.flashcart.payment.model.Payment;
import com.flashcart.payment.service.PaymentService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/payments")
public class PaymentController {

    private final PaymentService paymentService;
    private final com.flashcart.payment.repository.PaymentRepository paymentRepository;

    public PaymentController(PaymentService paymentService,
                             com.flashcart.payment.repository.PaymentRepository paymentRepository) {
        this.paymentService = paymentService;
        this.paymentRepository = paymentRepository;
    }

    public record PaymentRequest(String orderId, BigDecimal amount) {
    }

    @PostMapping
    public Payment process(@RequestHeader("Idempotency-Key") String idempotencyKey,
                           @RequestBody PaymentRequest request) {
        if (request.orderId() == null || request.amount() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "orderId and amount are required");
        }
        return paymentService.processPayment(request.orderId(), request.amount(), idempotencyKey);
    }

    @GetMapping("/order/{orderId}")
    public List<Payment> byOrder(@PathVariable String orderId) {
        return paymentRepository.findByOrderId(orderId);
    }
}
