package com.flashcart.gateway.demo;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory stand-ins for catalog / inventory / order, active only under the
 * "demo" profile, so the storefront can be hosted as a single JVM with no
 * Postgres, Redis or Kafka behind it.
 *
 * <p>This is NOT the real system: there is no Kafka saga, no Redis cache and no
 * rate limiter here (gateway global filters only run for routed requests, and
 * these are handled inside the gateway). The payment outcome is a coin flip in
 * this class rather than the payment service's simulated gateway. /api/mode
 * reports demo=true and the UI badges every affected panel, so nothing on
 * screen claims to be something it is not.
 *
 * <p>Controllers take precedence over gateway routes (RequestMappingHandlerMapping
 * is order 0, RoutePredicateHandlerMapping is order 1), so with this profile
 * inactive the same paths are proxied to the real services exactly as before.
 */
@RestController
@Profile("demo")
public class DemoStubController {

    private static final double SUCCESS_RATE = 0.9;

    private final Object lock = new Object();
    private final List<Map<String, Object>> products = new ArrayList<>();
    private final Map<Long, int[]> stock = new LinkedHashMap<>();
    private final Map<String, DemoOrder> orders = new ConcurrentHashMap<>();
    private final Random random = new Random();

    public DemoStubController() {
        // Same five rows as init-db.sql, so the demo and the real deployment
        // show the same catalog.
        addProduct(1L, "iPhone 16", "Apple iPhone 16, 128GB, A18 chip", "79900.00", "Electronics", 100);
        addProduct(2L, "Galaxy S25", "Samsung Galaxy S25, 256GB, Snapdragon 8 Gen 4", "74999.00", "Electronics", 100);
        addProduct(3L, "MacBook Air M3", "Apple MacBook Air 13-inch, M3, 16GB RAM", "114900.00", "Computers", 50);
        addProduct(4L, "AirPods Pro 2", "Apple AirPods Pro 2nd gen with USB-C", "24900.00", "Audio", 200);
        addProduct(5L, "PlayStation 5", "Sony PS5 console, disc edition", "54990.00", "Gaming", 30);
    }

    private void addProduct(Long id, String name, String description, String price, String category, int quantity) {
        Map<String, Object> product = new LinkedHashMap<>();
        product.put("id", id);
        product.put("name", name);
        product.put("description", description);
        product.put("price", new BigDecimal(price));
        product.put("category", category);
        product.put("createdAt", null);
        products.add(product);
        stock.put(id, new int[]{quantity, 0});
    }

    // ---------------------------------------------------------------- catalog

    @GetMapping("/products")
    public Map<String, Object> list(@RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        int pageSize = Math.max(1, Math.min(size, 100));
        int from = Math.min(page * pageSize, products.size());
        int to = Math.min(from + pageSize, products.size());
        List<Map<String, Object>> content = new ArrayList<>(products.subList(from, to));

        // Same envelope Spring Data's Page serializes to, minus the fields the
        // storefront does not read.
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("content", content);
        body.put("number", page);
        body.put("size", pageSize);
        body.put("numberOfElements", content.size());
        body.put("totalElements", products.size());
        body.put("totalPages", (int) Math.ceil((double) products.size() / pageSize));
        body.put("first", page == 0);
        body.put("last", to >= products.size());
        body.put("empty", content.isEmpty());
        return body;
    }

    @GetMapping("/products/search")
    public List<Map<String, Object>> search(@RequestParam String q) {
        String needle = q.toLowerCase(Locale.ROOT).trim();
        List<Map<String, Object>> hits = new ArrayList<>();
        for (Map<String, Object> product : products) {
            String haystack = (product.get("name") + " " + product.get("description")).toLowerCase(Locale.ROOT);
            if (needle.isEmpty() || haystack.contains(needle)) {
                hits.add(product);
            }
        }
        return hits;
    }

    @GetMapping("/products/{id}")
    public Map<String, Object> product(@PathVariable Long id) {
        for (Map<String, Object> product : products) {
            if (product.get("id").equals(id)) {
                return product;
            }
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found: " + id);
    }

    // -------------------------------------------------------------- inventory

    @GetMapping("/inventory/{productId}")
    public Map<String, Object> inventory(@PathVariable Long productId) {
        synchronized (lock) {
            int[] level = stock.get(productId);
            if (level == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No inventory for product " + productId);
            }
            return stockResponse(productId, level);
        }
    }

    private Map<String, Object> stockResponse(Long productId, int[] level) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("productId", productId);
        body.put("quantity", level[0]);
        body.put("reserved", level[1]);
        body.put("available", level[0] - level[1]);
        return body;
    }

    // ----------------------------------------------------------------- orders

    @SuppressWarnings("unchecked")
    @PostMapping("/orders")
    public ResponseEntity<Map<String, Object>> createOrder(@RequestBody Map<String, Object> body) {
        Object rawItems = body == null ? null : body.get("items");
        Object rawUser = body == null ? null : body.get("userId");
        if (!(rawItems instanceof List) || ((List<Object>) rawItems).isEmpty() || !(rawUser instanceof Number)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId and items are required");
        }
        long userId = ((Number) rawUser).longValue();

        List<Map<String, Object>> requested = new ArrayList<>();
        for (Object raw : (List<Object>) rawItems) {
            Map<String, Object> item = (Map<String, Object>) raw;
            long productId = ((Number) item.get("productId")).longValue();
            int quantity = ((Number) item.get("quantity")).intValue();
            if (quantity <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "quantity must be positive");
            }
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("productId", productId);
            line.put("quantity", quantity);
            requested.add(line);
        }

        synchronized (lock) {
            BigDecimal total = BigDecimal.ZERO;
            List<Map<String, Object>> items = new ArrayList<>();
            long itemId = 1L;
            for (Map<String, Object> line : requested) {
                Long productId = (Long) line.get("productId");
                int quantity = (Integer) line.get("quantity");
                Map<String, Object> product = product(productId);
                int[] level = stock.get(productId);
                if (level == null || level[0] - level[1] < quantity) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Could not reserve stock: insufficient stock for product " + productId);
                }
                BigDecimal price = (BigDecimal) product.get("price");
                total = total.add(price.multiply(BigDecimal.valueOf(quantity)));

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", itemId++);
                item.put("productId", productId);
                item.put("quantity", quantity);
                item.put("price", price);
                items.add(item);
            }
            // Reserve only once every line has been validated.
            for (Map<String, Object> item : items) {
                int[] level = stock.get((Long) item.get("productId"));
                level[1] = level[1] + (Integer) item.get("quantity");
            }

            DemoOrder order = new DemoOrder();
            order.id = UUID.randomUUID().toString();
            order.userId = userId;
            order.status = "RESERVED";
            order.totalAmount = total;
            order.items = items;
            order.createdAt = Instant.now().toString();
            order.updatedAt = order.createdAt;
            // Stands in for the Kafka round-trip order.created -> payment -> payment.*
            order.settleAtMillis = System.currentTimeMillis() + 1200L + random.nextInt(800);
            orders.put(order.id, order);
            return ResponseEntity.status(HttpStatus.CREATED).body(order.toJson());
        }
    }

    @GetMapping("/orders/{id}")
    public Map<String, Object> order(@PathVariable String id) {
        DemoOrder order = orders.get(id);
        if (order == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found: " + id);
        }
        synchronized (lock) {
            settle(order);
            return order.toJson();
        }
    }

    /** Lazily resolves the simulated payment when its deadline has passed. */
    private void settle(DemoOrder order) {
        if (!"RESERVED".equals(order.status) || System.currentTimeMillis() < order.settleAtMillis) {
            return;
        }
        boolean paid = random.nextDouble() < SUCCESS_RATE;
        for (Map<String, Object> item : order.items) {
            int[] level = stock.get((Long) item.get("productId"));
            int quantity = (Integer) item.get("quantity");
            if (level == null) {
                continue;
            }
            level[1] = Math.max(0, level[1] - quantity);
            if (paid) {
                level[0] = level[0] - quantity;
            }
        }
        order.status = paid ? "PAID" : "CANCELLED";
        order.updatedAt = Instant.now().toString();
    }

    private static final class DemoOrder {
        private String id;
        private Long userId;
        private String status;
        private BigDecimal totalAmount;
        private String createdAt;
        private String updatedAt;
        private List<Map<String, Object>> items;
        private long settleAtMillis;

        private Map<String, Object> toJson() {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("id", id);
            body.put("userId", userId);
            body.put("status", status);
            body.put("totalAmount", totalAmount);
            body.put("createdAt", createdAt);
            body.put("updatedAt", updatedAt);
            body.put("items", items);
            return body;
        }
    }
}
