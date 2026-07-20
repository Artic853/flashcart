package com.flashcart.order.client;

import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Component
public class InventoryClient {

    private final RestClient restClient;

    public InventoryClient(@Value("${flashcart.inventory-uri}") String inventoryUri) {
        this.restClient = RestClient.builder()
                .baseUrl(inventoryUri)
                // Propagate the request id so the trace continues downstream.
                .requestInterceptor((request, body, execution) -> {
                    String requestId = MDC.get("requestId");
                    if (requestId != null) {
                        request.getHeaders().set("X-Request-Id", requestId);
                    }
                    return execution.execute(request, body);
                })
                .build();
    }

    public void reserve(Long productId, String orderId, int quantity) {
        restClient.post()
                .uri("/inventory/reserve")
                .body(Map.of("productId", productId, "orderId", orderId, "quantity", quantity))
                .retrieve()
                .toBodilessEntity();
    }

    public void release(String orderId) {
        restClient.post()
                .uri("/inventory/release")
                .body(Map.of("orderId", orderId))
                .retrieve()
                .toBodilessEntity();
    }

    public void deduct(Long productId, String orderId, int quantity) {
        restClient.post()
                .uri("/inventory/deduct")
                .body(Map.of("productId", productId, "orderId", orderId, "quantity", quantity))
                .retrieve()
                .toBodilessEntity();
    }
}
