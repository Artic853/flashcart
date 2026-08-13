# Deploying FlashCart

Short version: **`docker-compose up --build` is the supported way to run this.**
Five JVM services plus Kafka, PostgreSQL and Redis do not fit on anyone's free
tier, and this document does not pretend otherwise.

---

## 1. Local / self-hosted with Docker Compose (primary path)

```bash
git clone https://github.com/Artic853/flashcart.git
cd flashcart
docker-compose up --build          # first build ~5–10 min (Maven downloads)
```

Then open **<http://localhost:8080/>** — the API gateway serves the storefront
UI as a static resource, so the page and the API share an origin and no CORS
configuration exists anywhere in the repo.

| URL | What it is |
|-----|------------|
| `http://localhost:8080/` | storefront UI |
| `http://localhost:8080/healthz` | gateway liveness, `{"status":"ok"}` |
| `http://localhost:8080/api/mode` | what this deployment can actually do (the UI reads it) |
| `http://localhost:8080/api/usage` | visitor counter |
| `http://localhost:8080/products`, `/inventory/{id}`, `/orders` | routed to the services |
| `:8081 :8082 :8083 :8084` | catalog / inventory / order / payment, direct |

What runs: postgres (seeded from `init-db.sql`), redis, zookeeper, kafka, and
the five services. Rough resident footprint on a laptop: five JVMs at roughly
300–450 MB each plus Kafka and Postgres — **budget 4 GB of RAM for Docker**,
6 GB if you also want to run k6 against it.

Environment variables the gateway understands:

| Var | Default | Effect |
|-----|---------|--------|
| `PORT` | `8080` | HTTP port (Render/Fly inject this) |
| `USAGE_DB` | `./usage` | path prefix of the visitor-counter H2 file; compose mounts a volume at `/data` |
| `SPRING_REDIS_HOST` | `localhost` | rate-limiter counters |
| `CATALOG_URI` / `INVENTORY_URI` / `ORDER_URI` / `PAYMENT_URI` | `localhost:808x` | route targets |
| `SPRING_PROFILES_ACTIVE=demo` | unset | in-memory stub mode, see §3 |

### The visitor counter

`GET /api/usage`, `POST /api/usage/visit`, `POST /api/usage/event` live in the
gateway (`com.flashcart.gateway.usage`). Storage is an **embedded H2 file**,
not the shared Postgres, deliberately:

* the gateway has no datasource today and no business tables — giving it a
  Postgres dependency to count page views would be the wrong coupling, and it
  would make the gateway unable to start when the database is down;
* H2's version is managed by the Spring Boot BOM, so no new pinned dependency;
* semantics match the shared spec's SQLite implementation exactly: one row per
  `(visitor_id, UTC day)`, unique index does the dedupe, nothing is seeded and
  there is no baseline offset.

**On an ephemeral filesystem the file is lost on redeploy and the count
restarts at zero.** Compose mounts the `gateway_usage` volume so it survives
`docker-compose restart`; the Render blueprint attaches a 1 GB disk for the
same reason. If you deploy somewhere without a disk, the number you see is
"visitors since the last deploy" — say that where you show it rather than
faking persistence.

---

## 2. Render blueprint (`render.yaml`) — paid tiers only

`render.yaml` describes the full topology: managed Postgres, managed Redis
(Key Value), a Kafka broker as a private service with a disk, four private
services for catalog/inventory/order/payment, and the gateway as the single
public web service with `healthCheckPath: /healthz`.

### What it costs, honestly

Six always-on instances (five services + the Kafka broker) plus a managed
database and a managed key-value store. At Render's published Starter-tier
pricing at the time of writing (~$7 per instance-month, with the smallest paid
Postgres and Key Value plans on top of that), that lands in the region of
**$50–80 per month**, and the Kafka broker realistically wants a larger
instance than Starter. Prices move — check
<https://render.com/pricing> before you believe this paragraph.

### Why there is no free deploy

* Render's free tier covers **web services only** — no private services, no
  disks, no free Redis. Four of the five services here are private services.
* A free web service sleeps after inactivity and gets 512 MB. A Spring Boot
  service with JPA and a Kafka consumer idles near that, and five of them
  cold-starting in sequence is not a demo anyone will wait for.
* Free Postgres on Render expires after 30 days.
* **There is no managed Kafka on Render at any price.** The blueprint's
  single-broker private service is a demo crutch; for anything real point
  `SPRING_KAFKA_BOOTSTRAP_SERVERS` at Confluent Cloud, Redpanda Cloud, Aiven
  or MSK.

### Known rough edges in the blueprint (read before clicking)

1. `fromDatabase: property: connectionString` yields a libpq URL
   (`postgres://…`); Spring needs `jdbc:postgresql://…` plus
   `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD`. Set those per
   service in the dashboard after the first apply.
2. `init-db.sql` is **not** applied automatically outside compose. Run it once
   against the managed database (`psql "$CONNECTION_STRING" -f init-db.sql`),
   otherwise every service starts and immediately fails on missing tables.
3. Render's blueprint schema changes (`runtime:` vs the older `env:`, plan
   names). Validate the file against current docs rather than trusting it.
4. This blueprint has never been applied — it has not been run against a real
   Render account. Treat it as a starting point, not a tested artifact.

---

## 3. Demo mode: the storefront alone, one JVM

For a cheap public demo of the *UI* (not the system), the gateway has a `demo`
Spring profile. With it active, `DemoStubController` answers `/products`,
`/inventory` and `/orders` from in-memory objects inside the gateway JVM:

```bash
# Docker
docker compose --profile demo up api-gateway-demo   # -> http://localhost:8090/

# or without Docker (JDK 21 + Maven)
cd api-gateway && mvn spring-boot:run -Dspring-boot.run.profiles=demo
```

That is **one 512 MB container, no Postgres, no Redis, no Kafka**, which does
fit a small paid instance and gets close to fitting a free one.

What it is not: the UI shows a permanent banner reading *"Demo mode: in-memory
stubs, no Kafka saga"*, `/api/mode` reports `demo: true`, the cache and
rate-limiter panels are switched off with an explanation instead of showing
numbers they cannot measure, and the saga panel says in as many words that the
settlement is a stub timing rather than a Kafka round trip. The payment outcome
is a 90/10 coin flip in the stub, matching the real payment service's
configured rate, so the CANCELLED path is still visible.

Nothing in the real code path changes: the stub controller is annotated
`@Profile("demo")` and is absent from the context in every other profile, and
Spring's `RequestMappingHandlerMapping` (order 0) takes precedence over the
gateway's `RoutePredicateHandlerMapping` (order 1), which is the same mechanism
the existing `/fallback` controller relies on.

### Minimum viable subset (if you want the real saga on a small budget)

The saga needs, at minimum: Postgres + Kafka + order + payment + inventory +
catalog. You can drop:

* **Redis** — the catalog falls back to hitting Postgres on every read (the
  storefront's cache panel then reports `X-Cache: MISS` every time, which is
  the truth) and the rate limiter fails open by design.
* **the gateway** — talk to services directly on 8081–8084; you lose the UI,
  request-id tracing and rate limiting.

That is still four JVMs, Kafka and Postgres. There is no configuration of this
system that runs meaningfully on a free host.

---

## 4. Other platforms

* **Fly.io / Railway / a $10 VPS** — the compose file is the deployment.
  A single 4 GB VPS running `docker-compose up -d` behind a TLS terminator is
  by far the cheapest honest way to host the whole thing.
* **Kubernetes** — nothing here is stateful except Postgres, Kafka and the
  gateway's counter file; the services are twelve-factor enough to translate
  directly, but no manifests are committed and none have been tested.

## 5. Health and probes

* `GET /healthz` on the gateway returns `{"status":"ok"}` with HTTP 200 and is
  what `render.yaml` uses.
* Spring Boot Actuator is on the classpath in the gateway
  (`/actuator/health`); the other services expose whatever their own configs
  expose.
* The UI's status strip surfaces `/healthz` and the current `X-Request-Id`, so
  a visitor can correlate a click with `[rid:…]` in the service logs:

  ```bash
  docker-compose logs | grep '<request-id>'
  ```
