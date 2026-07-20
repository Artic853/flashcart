package com.flashcart.order.service;

import com.flashcart.order.event.PaymentResultEvent;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class PaymentEventListener {

    private final OrderService orderService;

    public PaymentEventListener(OrderService orderService) {
        this.orderService = orderService;
    }

    @KafkaListener(topics = "payment.success")
    public void onPaymentSuccess(PaymentResultEvent event) {
        if (event != null && event.orderId() != null) {
            orderService.onPaymentSuccess(event.orderId());
        }
    }

    @KafkaListener(topics = "payment.failed")
    public void onPaymentFailed(PaymentResultEvent event) {
        if (event != null && event.orderId() != null) {
            orderService.onPaymentFailure(event.orderId());
        }
    }
}
