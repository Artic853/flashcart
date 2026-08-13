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
        return getProductCached(id).getProduct();
    }

    /**
     * Same cache-aside read, but reports whether the value came from Redis so
     * callers (and the storefront, via the X-Cache response header) can show a
     * measured hit/miss instead of guessing at one.
     */
    public CacheLookup getProductCached(Long id) {
        String key = KEY_PREFIX + id;
        Product cached = redisTemplate.opsForValue().get(key);
        if (cached != null) {
            return new CacheLookup(cached, true);
        }
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found: " + id));
        redisTemplate.opsForValue().set(key, product, cacheTtl);
        return new CacheLookup(product, false);
    }

    /** A product read plus where it actually came from. */
    public static final class CacheLookup {
        private final Product product;
        private final boolean cacheHit;

        CacheLookup(Product product, boolean cacheHit) {
            this.product = product;
            this.cacheHit = cacheHit;
        }

        public Product getProduct() {
            return product;
        }

        public boolean isCacheHit() {
            return cacheHit;
        }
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

    public boolean evictFromCache(Long productId) {
        Boolean deleted = redisTemplate.delete(KEY_PREFIX + productId);
        if (Boolean.TRUE.equals(deleted)) {
            log.info("Evicted product {} from cache after inventory update", productId);
        }
        return Boolean.TRUE.equals(deleted);
    }
}
