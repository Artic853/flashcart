package com.flashcart.inventory;

import com.flashcart.inventory.dto.DeductRequest;
import com.flashcart.inventory.dto.ReserveRequest;
import com.flashcart.inventory.dto.StockResponse;
import com.flashcart.inventory.service.InventoryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs against a real PostgreSQL (via TestContainers) using the same schema as
 * production, because the point of pessimistic locking can only be proven with
 * real database locks — a mock cannot exercise SELECT ... FOR UPDATE.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class InventoryIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("flashcart")
            .withUsername("flashcart")
            .withPassword("flashcart")
            .withCopyFileToContainer(MountableFile.forHostPath("../init-db.sql"),
                    "/docker-entrypoint-initdb.d/init.sql");

    // Kafka is not part of this test; sends are swallowed by the mock.
    @MockBean
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Autowired
    private InventoryService inventoryService;

    @Test
    void reserveThenDeductAdjustsStockAndClearsReservation() {
        inventoryService.setStock(1L, 10);

        inventoryService.reserve(new ReserveRequest(1L, "it-order-1", 4));
        StockResponse afterReserve = inventoryService.getStock(1L);
        assertEquals(10, afterReserve.quantity());
        assertEquals(4, afterReserve.reserved());
        assertEquals(6, afterReserve.available());

        StockResponse afterDeduct = inventoryService.deduct(new DeductRequest(1L, "it-order-1", 4));
        assertEquals(6, afterDeduct.quantity());
        assertEquals(0, afterDeduct.reserved());
    }

    @Test
    void concurrentReservationsNeverOversell() throws Exception {
        final int stock = 5;
        final int contenders = 10;
        inventoryService.setStock(2L, stock);

        ExecutorService pool = Executors.newFixedThreadPool(contenders);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        for (int i = 0; i < contenders; i++) {
            final int n = i;
            pool.submit(() -> {
                start.await();
                try {
                    inventoryService.reserve(new ReserveRequest(2L, "it-concurrent-" + n, 1));
                    successes.incrementAndGet();
                } catch (ResponseStatusException expectedForLosers) {
                    // 409 CONFLICT once stock runs out
                }
                return null;
            });
        }
        start.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS), "reservation threads did not finish");

        assertEquals(stock, successes.get(), "exactly `stock` reservations must win");
        assertEquals(0, inventoryService.getStock(2L).available());
    }
}
