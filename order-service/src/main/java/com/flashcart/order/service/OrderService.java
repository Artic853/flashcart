package com.flashcart.order.service;

import com.flashcart.order.client.CatalogClient;
import com.flashcart.order.client.InventoryClient;
import com.flashcart.order.dto.CreateOrderRequest;
import com.flashcart.order.event.OrderCreatedEvent;
import com.flashcart.order.event.OrderShippedEvent;
import com.flashcart.order.model.Order;
import com.flashcart.order.model.OrderItem;
import com.flashcart.order.model.OrderStatus;
import com.flashcart.order.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final CatalogClient catalogClient;
    private final InventoryClient inventoryClient;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    public OrderService(OrderRepository orderRepository,
                        CatalogClient catalogClient,
                        InventoryClient inventoryClient,
                        KafkaTemplate<String, Object> kafkaTemplate) {
        this.orderRepository = orderRepository;
        this.catalogClient = catalogClient;
        this.inventoryClient = inventoryClient;
        this.kafkaTemplate = kafkaTemplate;
    }

    /**
     * Saga entry point.
     * 1. Validate every product against the catalog (price is taken from the catalog,
     *    never from the client).
     * 2. Reserve stock for each line item; on partial failure, release what was
     *    already reserved (compensation) and abort — no order row is written.
     * 3. Persist the order as RESERVED and publish order.created; the payment
     *    service picks it up asynchronously.
     */
    public Order createOrder(CreateOrderRequest request) {
        if (request.userId() == null || request.items() == null || request.items().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId and items are required");
        }

        String orderId = UUID.randomUUID().toString();
        BigDecimal total = BigDecimal.ZERO;
        List<OrderItem> items = new ArrayList<>();
        for (CreateOrderRequest.ItemRequest item : request.items()) {
            CatalogClient.ProductDto product = catalogClient.getProduct(item.productId());
            total = total.add(product.price().multiply(BigDecimal.valueOf(item.quantity())));
            items.add(new OrderItem(item.productId(), item.quantity(), product.price()));
        }

        try {
            for (CreateOrderRequest.ItemRequest item : request.items()) {
                inventoryClient.reserve(item.productId(), orderId, item.quantity());
            }
        } catch (RestClientResponseException e) {
            // Compensation: release any reservations made before the failure.
            safeRelease(orderId);
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Could not reserve stock: " + e.getResponseBodyAsString());
        }

        Order order = new Order(orderId, request.userId(), OrderStatus.RESERVED, total);
        items.forEach(order::addItem);
        try {
            orderRepository.save(order);
        } catch (RuntimeException e) {
            safeRelease(orderId);
            throw e;
        }

        List<OrderCreatedEvent.Item> eventItems = items.stream()
                .map(i -> new OrderCreatedEvent.Item(i.getProductId(), i.getQuantity()))
                .toList();
        kafkaTemplate.send("order.created", orderId,
                new OrderCreatedEvent(orderId, request.userId(), total, eventItems));
        log.info("Order {} created and reserved, total {}", orderId, total);
        return order;
    }

    @Transactional(readOnly = true)
    public Order getOrder(String id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found: " + id));
    }

    @Transactional(readOnly = true)
    public List<Order> getOrdersForUser(Long userId) {
        return orderRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    @Transactional
    public void onPaymentSuccess(String orderId) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.RESERVED) {
            log.warn("Ignoring payment.success for order {} (status={})",
                    orderId, order == null ? "missing" : order.getStatus());
            return;
        }
        for (OrderItem item : order.getItems()) {
            inventoryClient.deduct(item.getProductId(), orderId, item.getQuantity());
        }
        order.setStatus(OrderStatus.PAID);
        log.info("Order {} PAID", orderId);
    }

    @Transactional
    public void onPaymentFailure(String orderId) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.RESERVED) {
            log.warn("Ignoring payment.failed for order {} (status={})",
                    orderId, order == null ? "missing" : order.getStatus());
            return;
        }
        safeRelease(orderId);
        order.setStatus(OrderStatus.CANCELLED);
        log.info("Order {} CANCELLED after payment failure", orderId);
    }

    @Transactional
    public Order ship(String orderId) {
        Order order = getOrder(orderId);
        if (order.getStatus() != OrderStatus.PAID) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Only PAID orders can be shipped; current status: " + order.getStatus());
        }
        order.setStatus(OrderStatus.SHIPPED);
        kafkaTemplate.send("order.shipped", orderId, new OrderShippedEvent(orderId, order.getUserId()));
        return order;
    }

    private void safeRelease(String orderId) {
        try {
            inventoryClient.release(orderId);
        } catch (RuntimeException e) {
            // Reservation TTL is the fallback: unreleased stock returns automatically.
            log.error("Failed to release reservations for order {}; TTL expiry will reclaim them", orderId, e);
        }
    }
}
