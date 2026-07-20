package com.flashcart.catalog.repository;

import com.flashcart.catalog.model.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Long> {

    @Query(value = """
            SELECT * FROM products
            WHERE to_tsvector('english', name || ' ' || coalesce(description, ''))
                  @@ plainto_tsquery('english', :query)
            ORDER BY id
            LIMIT 50
            """, nativeQuery = true)
    List<Product> fullTextSearch(@Param("query") String query);
}
