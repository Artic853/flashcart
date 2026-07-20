package com.flashcart.order.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;

@Component
public class CatalogClient {

    private final RestClient restClient;

    public CatalogClient(@Value("${flashcart.catalog-uri}") String catalogUri) {
        this.restClient = RestClient.builder().baseUrl(catalogUri).build();
    }

    public ProductDto getProduct(Long productId) {
        try {
            return restClient.get()
                    .uri("/products/{id}", productId)
                    .retrieve()
                    .body(ProductDto.class);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown product: " + productId);
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Catalog service error", e);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProductDto(Long id, String name, BigDecimal price) {
    }
}
