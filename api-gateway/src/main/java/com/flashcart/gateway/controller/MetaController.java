package com.flashcart.gateway.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Liveness probe plus the capability descriptor the storefront uses to decide
 * what it is allowed to claim.
 *
 * <p>The storefront must never show a panel that cannot actually do what it
 * says, so it asks the gateway what this deployment really supports: with the
 * "demo" profile active the requests are answered by in-memory stubs inside
 * this JVM — no Kafka saga, no Redis cache, no rate limiter — and the UI
 * badges itself accordingly.
 */
@RestController
public class MetaController {

    private final boolean demo;
    private final long rateLimitPerMinute;

    public MetaController(Environment environment,
                          @Value("${flashcart.rate-limit.requests-per-minute:0}") long rateLimitPerMinute) {
        this.demo = Arrays.asList(environment.getActiveProfiles()).contains("demo");
        this.rateLimitPerMinute = rateLimitPerMinute;
    }

    @GetMapping("/healthz")
    public Map<String, String> healthz() {
        return Map.of("status", "ok");
    }

    @GetMapping("/api/mode")
    public Map<String, Object> mode() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("demo", demo);
        // In demo mode the stub controller answers /products and /orders inside
        // this JVM, so the gateway's global filters (rate limiting) never run
        // and there is no Redis cache to measure.
        out.put("kafkaSaga", !demo);
        out.put("cacheMetrics", !demo);
        out.put("rateLimit", !demo);
        out.put("rateLimitPerMinute", rateLimitPerMinute);
        return out;
    }
}
