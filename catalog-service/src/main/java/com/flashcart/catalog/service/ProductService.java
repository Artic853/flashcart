package com.flashcart.catalog.service;

import com.flashcart.catalog.model.Product;
import com.flashcart.catalog.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.List;

@Service
public class ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);
    private static final String KEY_PREFIX = "product:";

    private final ProductRepository productRepository;
    private final RedisTemplate<String, Product> redisTemplate;
    private final Duration cacheTtl;

    public ProductService(ProductRepository productRepository,
                          RedisTemplate<String, Product> redisTemplate,
                          @Value("${flashcart.cache.product-ttl-minutes}") long ttlMinutes) {
        this.productRepository = productRepository;
        this.redisTemplate = redisTemplate;
        this.cacheTtl = Duration.ofMinutes(ttlMinutes);
    }

    public Page<Product> listProducts(Pageable pageable) {
        return productRepository.findAll(pageable);
    }

    // Cache-aside: Redis hit -> return; miss -> Postgres -> populate Redis with TTL.
    public Product getProduct(Long id) {
        String key = KEY_PREFIX + id;
        Product cached = redisTemplate.opsForValue().get(key);
        if (cached != null) {
            return cached;
        }
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found: " + id));
        redisTemplate.opsForValue().set(key, product, cacheTtl);
        return product;
    }

    public List<Product> search(String query) {
        return productRepository.fullTextSearch(query);
    }

    public Product createProduct(Product product) {
        if (product.getName() == null || product.getPrice() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name and price are required");
        }
        return productRepository.save(product);
    }

    public void evictFromCache(Long productId) {
        Boolean deleted = redisTemplate.delete(KEY_PREFIX + productId);
        if (Boolean.TRUE.equals(deleted)) {
            log.info("Evicted product {} from cache after inventory update", productId);
        }
    }
}
