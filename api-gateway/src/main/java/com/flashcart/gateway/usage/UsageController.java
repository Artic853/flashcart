package com.flashcart.gateway.usage;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Map;

/**
 * The three usage endpoints from the shared spec, with the same JSON shape:
 * {"unique_visitors": n, "total_visits": n, "since": "...", "events": {...}}.
 *
 * <p>JDBC is blocking, so every call is pushed onto the bounded-elastic
 * scheduler instead of running on a Netty event loop thread.
 */
@RestController
@RequestMapping("/api/usage")
public class UsageController {

    private static final int MAX_FIELD = 64;

    private final UsageStore store;

    public UsageController(UsageStore store) {
        this.store = store;
    }

    @GetMapping({"", "/"})
    public Mono<Map<String, Object>> usage() {
        return offload(() -> store.stats());
    }

    @PostMapping("/visit")
    public Mono<Map<String, Object>> visit(@RequestBody(required = false) Map<String, Object> body) {
        final String visitorId = required(body, "visitor_id");
        return offload(() -> store.recordVisit(visitorId));
    }

    @PostMapping("/event")
    public Mono<Map<String, Object>> event(@RequestBody(required = false) Map<String, Object> body) {
        final String name = required(body, "name");
        final String visitorId = optional(body, "visitor_id");
        return offload(() -> store.recordEvent(name, visitorId));
    }

    private interface StoreCall {
        Map<String, Object> run() throws Exception;
    }

    private Mono<Map<String, Object>> offload(StoreCall call) {
        return Mono.fromCallable(call::run).subscribeOn(Schedulers.boundedElastic());
    }

    private String required(Map<String, Object> body, String key) {
        String value = optional(body, key);
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, key + " is required");
        }
        return value;
    }

    private String optional(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) {
            return null;
        }
        String value = String.valueOf(body.get(key)).trim();
        if (value.isEmpty()) {
            return null;
        }
        return value.length() > MAX_FIELD ? value.substring(0, MAX_FIELD) : value;
    }
}
