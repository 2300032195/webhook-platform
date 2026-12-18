# Webhook Delivery Platform

A small version of what Stripe and GitHub run. A producer app sends an event ("order.paid") to this
platform. The platform delivers it to every customer URL subscribed to that event type, retries with
exponential backoff and jitter when a customer server is down, signs every request with HMAC-SHA256, parks
hopeless deliveries as DEAD so a human can replay them, and never silently loses an accepted event.

Stack: Java 21, Spring Boot 3.4, MySQL 8.4 (Flyway migrations), Spring Security (API key + JWT), Docker.

## Architecture

```mermaid
flowchart LR
  P[Producer app] -- "POST /events (X-Api-Key, Idempotency-Key)" --> API[Spring Boot API]
  API -- "1 transaction: event + delivery rows" --> DB[(MySQL 8)]
  W[Worker: claim with FOR UPDATE SKIP LOCKED] <--> DB
  W -- "signed POST (HMAC, timestamp)" --> C[Customer endpoint]
  R[Stale-lock reaper] --> DB
  A[Admin: JWT] -- "list / replay DEAD" --> API
```

## Quick start

```bash
docker compose up --build        # MySQL + app (:8080) + mock receiver (:9090)
```

Open Swagger UI at http://localhost:8080/swagger-ui.html, then:

1. `POST /admin/login` with `admin` / `change-me-now` (demo values in docker-compose.yml). Click **Authorize** and paste the token under *bearer*.
2. `POST /admin/clients` `{"name":"my-shop"}`. Copy the `apiKey` (shown once). Click **Authorize** and paste it under *apiKey*.
3. `POST /endpoints` `{"url":"http://mock-receiver:9090/hook","secret":"dev-secret","eventTypes":["order.paid"]}`
4. `POST /events` with header `Idempotency-Key: order-1001` and body `{"type":"order.paid","payload":{"orderId":1001}}`
5. `GET /deliveries` (admin) and http://localhost:9090/stats to watch it happen.

See RUN_GUIDE.md for running from Eclipse, tests, the load test, the kill test and deployment.

## Guarantees

* **At-least-once delivery.** An event may arrive twice, never zero times. Receivers dedupe on `X-Delivery-Id`
  (one per event + endpoint) or on `X-Event-Id` per endpoint.
* **Idempotent ingestion.** Same `Idempotency-Key` from the same client returns the original event and creates nothing new, even when two identical requests race.
* **No global ordering.** Retries and parallel workers reorder events. Do not rely on order.
* **Authenticity.** `X-Signature` = HMAC-SHA256(secret, `X-Timestamp` + "." + body). Receivers should reject old timestamps.

## Design decisions

* **FOR UPDATE SKIP LOCKED**: workers claim different rows without blocking or double-processing each other.
* **No transaction around the HTTP call**: a slow customer must not pin database locks and connections. Claim in a short transaction, deliver outside any transaction.
* **Jitter**: spreads retries so a recovering customer server is not hit by every failed delivery at the same instant.
* **Timestamp inside the signature**: stops an attacker from replaying a captured request later.
* **Event + deliveries in one transaction**: all or nothing.
* **Final-state updates only touch rows still IN_PROGRESS**: a slow worker cannot overwrite a row the reaper already handed back.
* **Paused endpoints keep receiving queued deliveries** (they wait, then flow after `/resume`), so pausing never loses events.
* **SSRF guard** on endpoint creation and again before each send; redirects are never followed.
* **Plain JDBC instead of JPA**: the hot path is a handful of precise SQL statements (SKIP LOCKED, conditional updates), so explicit SQL is simpler and easier to reason about than an ORM.

## Measured results

Fill this in from your own run (see RUN_GUIDE.md, load test). Only publish numbers you measured.

| Item | Value |
|---|---|
| Hardware / settings | |
| Events ingested / time / events per second | |
| Deliveries (3 endpoints x events) | |
| Success rate / DEAD count | |
| Total attempts / retries | |
| Duplicate rate (receiver /stats) | |
| Kill test result | |

## What I would change at 100x scale

* Kafka or SQS instead of polling MySQL.
* Redis (or another shared store) for rate limits that work across several app instances.
* Partition the delivery tables by time and archive finished rows.
* Per-endpoint concurrency limits so one slow customer cannot occupy every worker thread.
* Pin the resolved IP for the connection to close the DNS-rebinding gap in the SSRF check.
