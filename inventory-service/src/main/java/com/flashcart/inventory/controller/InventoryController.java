package com.flashcart.inventory.controller;

import com.flashcart.inventory.dto.DeductRequest;
import com.flashcart.inventory.dto.ReleaseRequest;
import com.flashcart.inventory.dto.ReserveRequest;
import com.flashcart.inventory.dto.StockResponse;
import com.flashcart.inventory.service.InventoryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/inventory")
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @GetMapping("/{productId}")
    public StockResponse getStock(@PathVariable Long productId) {
        return inventoryService.getStock(productId);
    }

    @PutMapping("/{productId}")
    public StockResponse setStock(@PathVariable Long productId, @RequestBody Map<String, Integer> body) {
        return inventoryService.setStock(productId, body.getOrDefault("quantity", 0));
    }

    @PostMapping("/reserve")
    public StockResponse reserve(@RequestBody ReserveRequest request) {
        return inventoryService.reserve(request);
    }

    @PostMapping("/release")
    public Map<String, String> release(@RequestBody ReleaseRequest request) {
        inventoryService.releaseByOrder(request.orderId());
        return Map.of("status", "released", "orderId", request.orderId());
    }

    @PostMapping("/deduct")
    public StockResponse deduct(@RequestBody DeductRequest request) {
        return inventoryService.deduct(request);
    }
}
