# FlashCart — E-Commerce Microservices

[![CI](https://github.com/Artic853/flashcart/actions/workflows/ci.yml/badge.svg)](https://github.com/Artic853/flashcart/actions/workflows/ci.yml)

A 5-service e-commerce backend modeled on Flipkart-style architecture: product catalog, inventory with reservations, saga-orchestrated orders, idempotent payments, and an API gateway — built with Java 21, Spring Boot 3, Kafka, Redis, and PostgreSQL.

## Live demo

The API gateway also serves a storefront UI as a static resource, so the page
and the API share an origin. Start the stack and open
**<http://localhost:8080/>**:

```bash
docker-compose up --build     # then http://localhost:8080/
```

![FlashCart storefront: catalog, a settled saga, and a cold-vs-warm cache measurement](docs/demo.png)

From the page you can browse the seeded catalog with full-text search, see live
stock, place an order and **watch the saga settle** through
created → reserved → payment → `PAID` or `CANCELLED` (with the compensating
release spelled out), read the `X-Request-Id` the gateway assigned so you can
grep it out of the service logs, measure a cold vs warm catalog read, and trip
the per-IP rate limiter on purpose to see the 429s.

Every number on the page is measured live in the browser — latencies from
`performance.now()`, cache hit/miss from the catalog service's `X-Cache`
response header, stock and order state from the API responses, and the visitor
badge from a real counter (`/api/usage`) that starts at zero and dedupes on
(visitor, UTC day). The only simulated thing is the payment gateway itself,
which is labelled as simulated on screen.

*(The screenshot above was captured against a stub of the gateway's JSON API
during development, because the machine it was taken on had no Docker daemon.
The layout and copy are the real page; the numbers in it are that stub's.)*

No hosted demo link: five JVM services plus Kafka, Postgres and Redis do not
fit a free tier. **[DEPLOY.md](DEPLOY.md)** covers the compose path, a Render
blueprint with honest costs, and a single-JVM `demo` profile
(`docker compose --profile demo up api-gateway-demo`) that serves the
storefront against in-memory stubs and badges itself as such.

Endpoints added alongside the UI: `GET /healthz`, `GET /api/mode`,
`GET|POST /api/usage*`, an `X-Cache: HIT|MISS` header on `GET /products/{id}`,
and `DELETE /products/{id}/cache` for the cold-vs-warm demonstration.

## Architecture

```mermaid
flowchart LR
    Client([Client]) --> GW[API Gateway :8080<br/>rate limit + circuit breaker]
    GW --> CAT[Catalog :8081]
    GW --> INV[Inventory :8082]
    GW --> ORD[Order :8083]
    GW --> PAY[Payment :8084]

    CAT --- REDIS[(Redis<br/>product cache)]
    CAT --- PG[(PostgreSQL)]
    INV --- PG
    ORD --- PG
    PAY --- PG

    ORD -- REST: validate --> CAT
    ORD -- REST: reserve/deduct/release --> INV

    ORD -- order.created --> K{{Kafka}}
    K -- order.created --> PAY
    PAY -- payment.success / payment.failed --> K
    K -- payment.* --> ORD
    INV -- inventory.updated --> K
    K -- inventory.updated --> CAT
```

## Services

| Service | Port | Tech | Responsibility |
|---------|------|------|----------------|
| API Gateway | 8080 | Spring Cloud Gateway, Resilience4j, Redis | Routing, per-IP rate limiting, circuit breaker, request-ID tracing |
| Catalog | 8081 | Spring Boot, Redis, PostgreSQL | Products, full-text search, cache-aside caching |
| Inventory | 8082 | Spring Boot, PostgreSQL | Stock, 15-minute reservations, pessimistic locking |
| Order | 8083 | Spring Boot, Kafka, PostgreSQL | Order lifecycle, saga orchestration |
| Payment | 8084 | Spring Boot, Kafka, PostgreSQL | Simulated payments, idempotency keys |

## Quick Start

Requires Docker Desktop. Everything (including Maven builds) runs in containers — no local JDK needed.

```bash
docker-compose up --build
```

First build downloads Maven dependencies for all five services (~5–10 min); later builds are cached. The database is seeded with 5 products and stock.

### Try it

```bash
# Browse the catalog (cached in Redis after first hit, TTL 5 min)
curl "http://localhost:8080/products?page=0&size=20"
curl "http://localhost:8080/products/1"
curl "http://localhost:8080/products/search?q=iphone"

# Check stock
curl "http://localhost:8080/inventory/1"

# Place an order (starts the saga)
curl -X POST http://localhost:8080/orders \
  -H "Content-Type: application/json" \
  -d '{"userId":1,"items":[{"productId":1,"quantity":2}]}'

# Poll the order — status settles to PAID (90%) or CANCELLED (10%)
curl "http://localhost:8080/orders/<order-id>"

# Direct payment with idempotency key (same key -> same stored response)
curl -X POST http://localhost:8080/payments \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: abc-123" \
  -d '{"orderId":"<order-id>","amount":159800.00}'
```

## Saga Flow (order lifecycle)

```
CREATED → RESERVED → PAID / CANCELLED → SHIPPED → DELIVERED
```

1. `POST /orders` validates each product against the Catalog (prices come from the catalog, never from the client).
2. Order Service reserves stock via REST (`/inventory/reserve`). Reservations hold stock for **15 minutes**.
3. Order is persisted as `RESERVED`; `order.created` is published to Kafka.
4. Payment Service consumes it and simulates a gateway (90% success), using `order-<id>` as the idempotency key so redelivered events never double-charge.
5. On `payment.success`: Order Service deducts inventory, order → `PAID`.
   On `payment.failed`: reservations are released, order → `CANCELLED`.

**Compensation paths**
- Reservation fails mid-order → already-made reservations for that order are released; no order row is written.
- Release call fails → the reservation-expiry job (runs every minute) returns the stock automatically after the TTL.
- Duplicate Kafka delivery → order-status guards and the payment idempotency key make both consumers no-ops on replay.

## Key Design Decisions

- **Pessimistic locking for stock** (`SELECT ... FOR UPDATE`): overselling is a correctness bug, and per-row lock contention on hot products is acceptable at this scale. The `version` column is also there if you want to benchmark optimistic locking against it.
- **Cache-aside, not write-through**, in Catalog: reads dominate; a 5-minute TTL bounds staleness and `inventory.updated` events evict entries eagerly.
- **Idempotency via unique constraint**, not a check-then-insert: the DB unique index on `idempotency_key` closes the race where two identical requests arrive concurrently — the loser's insert fails and it re-reads the stored result.
- **Fixed-window rate limiting** in the gateway (Redis `INCR` per IP per minute): atomic, works across multiple gateway replicas, and fails open if Redis is down (availability over strict limiting).
- **Orchestration-style saga** (Order Service drives the flow) rather than choreography — easier to trace and to reason about compensation.
- **After-commit event publishing** in Inventory: `inventory.updated` is sent via a transaction synchronization hook, so a rolled-back stock change never emits an event claiming it happened.
- **Dead-letter topics**: each Kafka consumer retries a failing record 3 times (1s apart), then parks it on `<topic>.dlt` instead of blocking the partition forever.
- **End-to-end request tracing**: the gateway assigns `X-Request-Id`, every service puts it into the logging MDC (`[rid:...]` in each log line), and Order Service forwards it on its REST calls to Catalog and Inventory — one grep across service logs reconstructs a request's full path.
- Single Postgres instance with per-service table ownership (services never touch each other's tables) to keep the local footprint small; per-service databases would be the production split.

## Kafka Topics

| Topic | Producer | Consumer | Purpose |
|-------|----------|----------|---------|
| `order.created` | Order | Payment | Trigger payment |
| `payment.success` | Payment | Order | Deduct stock, mark PAID |
| `payment.failed` | Payment | Order | Release stock, mark CANCELLED |
| `inventory.updated` | Inventory | Catalog | Evict product cache |
| `order.shipped` | Order | (notification mock) | Notify user |

## Testing

```bash
# Inside any service directory (needs JDK 21 + Maven; integration tests also need Docker
# and skip themselves automatically when Docker is absent)
mvn test
```

- **Unit tests** — payment idempotency (replay returns the stored result, no double publish) and inventory reservation invariants (reserved stock counts against availability, insufficient stock → 409).
- **Integration tests (TestContainers)** — run against a real PostgreSQL with the production schema. The key one fires 10 concurrent reservation attempts at 5 units of stock and asserts exactly 5 succeed: pessimistic locking can only be proven with real database locks, not mocks.
- **CI** — GitHub Actions builds and tests all five services on every push (see badge above).

### Load testing

```bash
k6 run k6/load-test.js            # against the gateway on :8080
BASE_URL=http://localhost:8080 k6 run k6/load-test.js
```

The script ramps 0 → 100 → 1,000 VUs with a ~90/10 browse/checkout mix and asserts p99 < 500 ms, error rate < 5%.

> **Measure before you claim.** Throughput and latency numbers belong on a resume only after you've run k6 on your own hardware and recorded the results (k6 prints p95/p99 and req/s at the end of a run). Record: sustained req/s, p99 for cached vs uncached catalog reads, and order success rate under load.

## Local Development (without Docker for the services)

Start only the infrastructure, then run services from your IDE:

```bash
docker-compose up postgres redis zookeeper kafka
# Kafka is reachable from the host at localhost:29092 (default in every application.yml)
```

Each service defaults to `localhost` infrastructure and its own port via the gateway's default URIs.

## Tech Stack

Java 21 · Spring Boot 3.2 · Spring Cloud Gateway · Spring Data JPA · Spring Kafka · Resilience4j · PostgreSQL 15 · Redis 7 · Kafka 3.6 (Confluent 7.5) · Docker Compose · JUnit 5 + Mockito · k6
