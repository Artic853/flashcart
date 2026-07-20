package com.flashcart.payment.event;

public record PaymentResultEvent(String orderId, String paymentId, String status) {
}
