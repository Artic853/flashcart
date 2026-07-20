package com.flashcart.payment.service;

import com.flashcart.payment.event.OrderCreatedEvent;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class OrderEventListener {

    private final PaymentService paymentService;

    public OrderEventListener(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    // The orderId doubles as the idempotency key, so redelivered order.created
    // events never charge an order twice.
    @KafkaListener(topics = "order.created")
    public void onOrderCreated(OrderCreatedEvent event) {
        if (event == null || event.orderId() == null) {
            return;
        }
        paymentService.processPayment(event.orderId(), event.totalAmount(), "order-" + event.orderId());
    }
}
