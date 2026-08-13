package com.flashcart.catalog.controller;

import com.flashcart.catalog.model.Product;
import com.flashcart.catalog.service.ProductService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/products")
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    public Page<Product> list(@RequestParam(defaultValue = "0") int page,
                              @RequestParam(defaultValue = "20") int size) {
        return productService.listProducts(PageRequest.of(page, Math.min(size, 100)));
    }

    /**
     * The body is unchanged; the X-Cache header additionally reports whether
     * this read was served from Redis (HIT) or from Postgres (MISS), which is
     * what lets the storefront show a measured cache story rather than an
     * inferred one.
     */
    @GetMapping("/{id}")
    public ResponseEntity<Product> get(@PathVariable Long id) {
        ProductService.CacheLookup lookup = productService.getProductCached(id);
        return ResponseEntity.ok()
                .header("X-Cache", lookup.isCacheHit() ? "HIT" : "MISS")
                .body(lookup.getProduct());
    }

    /**
     * Drops one product's cache entry so the next read is a genuine miss.
     * Used by the storefront's cold-vs-warm demonstration; the same eviction
     * happens automatically on every inventory.updated event.
     */
    @DeleteMapping("/{id}/cache")
    public Map<String, Object> evictCache(@PathVariable Long id) {
        boolean evicted = productService.evictFromCache(id);
        return Map.of("productId", id, "evicted", evicted);
    }

    @GetMapping("/search")
    public List<Product> search(@RequestParam String q) {
        return productService.search(q);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Product create(@RequestBody Product product) {
        return productService.createProduct(product);
    }
}
