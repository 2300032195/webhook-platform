# Run, test and deploy guide

## 0. What you do NOT need to install by hand

| Thing | How you get it |
|---|---|
| Spring Boot, Spring Security, JDBC, Swagger | Maven downloads them (see `app/pom.xml`) |
| **Flyway** | One dependency in `pom.xml`. It runs the SQL files in `app/src/main/resources/db/migration` automatically when the app starts and creates all tables. You never run it yourself. To change the database later, add `V2__something.sql` (never edit V1 after it has run). |
| **JUnit 5 and Mockito** | Bundled in `spring-boot-starter-test` (already in the pom). Maven downloads them. Eclipse runs JUnit 5 natively. |
| MySQL | Runs inside Docker. No installer, nothing on your machine. |
| Maven | Eclipse has Maven built in (m2e). |

What the test tools are, in one line each: **JUnit** runs your test methods (`@Test`) and reports pass/fail.
**Mockito** creates fake objects (`@Mock`) so you can test the worker without a real database or network.

## 1. Install the tools

1. **JDK 21**: Eclipse Temurin 21 from https://adoptium.net . Check: `java -version`.
2. **Eclipse**: you already have "Eclipse IDE for Enterprise Java and Web Developers". It must be version 2023-12 or newer to understand Java 21. If not, update it or install the latest from eclipse.org.
   Then: *Window > Preferences > Java > Installed JREs > Add > Standard VM*, choose the JDK 21 folder, tick it as default.
3. **Docker Desktop** (re-install):
   * Windows: download "Docker Desktop for Windows" from https://www.docker.com/products/docker-desktop/ , run the installer, keep **"Use WSL 2"** ticked, restart the PC when asked, then start Docker Desktop and wait until it says "Engine running".
     If it complains about WSL: open PowerShell as Administrator, run `wsl --install`, restart, try again.
   * Mac / Linux: same download page (Mac) or the Docker Engine instructions at docs.docker.com (Linux).
   * Check in a terminal: `docker --version` and `docker compose version`.
   * You do **not** need a Docker Hub account or login to run this project (all images are public). Signing in is optional.
4. **Git** (git-scm.com) and a GitHub account (for CI later).
5. Optional: **DBeaver Community** (to look inside MySQL), **Postman** (Swagger UI is enough).

## 2. Import into Eclipse

1. *File > Import > Maven > Existing Maven Projects*, Root Directory = the `webhook-platform` folder.
2. Tick **both** `app/pom.xml` and `mock-receiver/pom.xml`, Finish. Wait for the bottom-right progress bar (Maven is downloading libraries; the first time takes a few minutes).
3. If you see "Java 21 not supported": update Eclipse (step 1.2). If a project shows a red X: right-click it > *Maven > Update Project*, tick *Force Update*.

## 3. Run everything locally (development mode)

**3.1 Start MySQL only**

```
docker compose -f docker-compose.dev.yml up -d
```

**3.2 Start the app (Eclipse)**

Right-click `WebhooksApplication.java` > *Run As > Java Application*. It will fail once because the profile is missing:
then *Run > Run Configurations > Java Application > WebhooksApplication > Arguments tab > Program arguments*:

```
--spring.profiles.active=dev
```

Apply, Run. The `dev` profile turns the SSRF guard off (so localhost works) and sets demo passwords. In the console you should see Flyway
"Successfully applied 1 migration" and "DEV seed ready: X-Api-Key = dev-api-key-change-me".

(Alternative without Eclipse: `cd app` then `mvn spring-boot:run -Dspring-boot.run.profiles=dev`, needs Maven installed.)

**3.3 Start the mock receiver (Eclipse)**

Right-click `MockReceiverApplication.java` > *Run As > Java Application*. It listens on port 9090 and fails 40% of requests on purpose.

**3.4 Try it** at http://localhost:8080/swagger-ui.html

1. Click **Authorize**, under *apiKey* enter `dev-api-key-change-me`.
2. `POST /events`: Idempotency-Key `order-1`, body `{"type":"order.paid","payload":{"orderId":1}}`. You get 202 and an `eventId`.
3. Send the **same** key again: `duplicate: true`, same eventId, no new rows.
4. Admin: `POST /admin/login` with `admin` / `admin123`, copy the token, *Authorize > bearer*. Then `GET /deliveries`, `GET /deliveries/{id}` (shows every attempt).
5. http://localhost:9090/stats shows what the receiver got, including duplicates.
6. Look inside MySQL with DBeaver: host localhost, port 3306, db/user/password all `webhooks`.

Replay a DEAD delivery: `POST /deliveries/{id}/replay`. Resume a paused endpoint: `POST /endpoints/{id}/resume`.

## 4. Run the tests

* Eclipse: right-click the `app` project > *Run As > JUnit Test* (Java 21 + JUnit 5 are picked up automatically). Same for `mock-receiver`.
* Command line (needs Maven): `mvn test --file app/pom.xml`.

Tests included: backoff (bounds, cap, growth, jitter), signature (matches an `openssl` value), SSRF guard, token-bucket limiter,
and the delivery processor with Mockito (2xx = SUCCEEDED, 500 = RETRYING with future time, last attempt = DEAD, timeout recorded, SSRF block, signed headers).
Stretch goal not included: a Testcontainers test proving SKIP LOCKED with two workers.

## 5. Run everything in Docker (what a stranger would do)

```
docker compose up --build
```

First build takes several minutes. Then follow the Quick start in README.md (admin login `admin` / `change-me-now`, create a client, create an
endpoint pointing to `http://mock-receiver:9090/hook` with secret `dev-secret`, send events). Stop with `docker compose down` (add `-v` to wipe the database).

## 6. Test the protections

* **Auto-pause**: restart the receiver with `RECEIVER_FAILURE_RATE=1`. After 20 consecutive failures the endpoint shows `PAUSED` in `GET /endpoints`. Set the rate back, then `POST /endpoints/{id}/resume`.
  (Eclipse: *Run Configurations > mock receiver > Environment tab > New*.) With 40% failures this never triggers, so it will not disturb your load test.
* **SSRF** (run the app WITHOUT the dev profile, or set `WEBHOOKS_SSRF_ENABLED=true`): `POST /endpoints` with `http://127.0.0.1:3306` or `http://169.254.169.254/` returns 400.
* **Rate limit**: lower `WEBHOOKS_RATE_LIMIT_CAPACITY` and hammer `POST /events`: you get 429.
* **Bad auth**: no `X-Api-Key` gives 401; a producer key on `/deliveries` gives 401.

## 7. Load test (Phase 8)

1. In `docker-compose.yml` uncomment the four load-test settings (big rate limit, base 1s, cap 30s), then `docker compose up --build -d`.
2. Create a client and **three** endpoints, all `http://mock-receiver:9090/hook`, secret `dev-secret`, event type `order.paid` (via Swagger UI). Note the API key.
3. Reset receiver counters: `POST http://localhost:9090/stats/reset`.
4. `java load-test/LoadGenerator.java <apiKey> http://localhost:8080 10000 32 order.paid` (single-file Java, no build).
5. Wait until deliveries finish (watch `GET /deliveries?status=RETRYING`). Then in DBeaver (or `docker compose exec mysql mysql -uwebhooks -pwebhooks webhooks`):

```sql
SELECT status, COUNT(*) FROM delivery GROUP BY status;
SELECT COUNT(*) FROM delivery_attempt;                  -- retries = attempts - deliveries
SELECT MAX(attempt_count), AVG(attempt_count) FROM delivery;
```

6. Duplicates: `GET http://localhost:9090/stats`. Expect roughly 99.9% SUCCEEDED (0.4^8 is about 0.07% DEAD). Very different numbers mean a bug worth finding.

**Kill test**: while about half the deliveries are done, run `docker compose kill app` (SIGKILL), then `docker compose start app`.
Set `WEBHOOKS_WORKER_REAPER_INTERVAL_MS=5000` and `WEBHOOKS_WORKER_LOCK_SECONDS=15` for a quicker demo. After the lock expires every delivery should reach SUCCEEDED or DEAD and the totals should still equal 30,000. Write down what you see.

## 8. Push to GitHub and CI

```
git init && git add . && git commit -m "webhook platform"
git branch -M main && git remote add origin https://github.com/<you>/webhook-platform.git && git push -u origin main
```

`.github/workflows/ci.yml` runs both test suites on every push. Add the badge to the README:
`![CI](https://github.com/<you>/webhook-platform/actions/workflows/ci.yml/badge.svg)`

## 9. Deploy (free options; check each provider's current terms first)

**Best: Oracle Cloud "Always Free" VM (runs the whole stack with Docker Compose).**

1. Create the account (a card is needed for verification), create an Ubuntu VM (Always Free shape). Capacity varies by region.
2. In the VM's network security list open inbound TCP **8080** (and 22 for SSH). Do **not** open 3306.
3. SSH in, install Docker: `curl -fsSL https://get.docker.com | sudo sh`, then `sudo usermod -aG docker $USER` and log in again.
4. `git clone` your repo, then edit `docker-compose.yml`:
   * change `ADMIN_PASSWORD` and `JWT_SECRET` to strong values (the file says where),
   * remove the `ports: "3306:3306"` lines,
   * set `WEBHOOKS_SSRF_ENABLED: "true"`,
   * optionally add `SPRINGDOC_SWAGGER_UI_ENABLED: "false"` to hide Swagger.
5. `docker compose up -d --build`. Open `http://<vm-public-ip>:8080/swagger-ui.html`.
6. With SSRF **on**, the private mock receiver is blocked by design. For a public demo register real public URLs (for example a https://webhook.site address) as endpoints and check the deliveries arrive. Keep the mock receiver for local load and kill tests.
7. Never commit real secrets. Use a `.env` file (already git-ignored) and `${VAR}` in compose if you prefer.

**Platform hosts (Render, Railway, Fly.io)** can run the Spring Boot container but rarely offer free MySQL 8; you would need a separate MySQL 8 provider.

**Fallback**: run locally with Docker Compose, record a 2-minute video of the load test and kill test, link it in the README.

## 10. Redis (optional, skipped)

The in-memory token bucket is implemented. Redis would only matter with several app instances. Mention it as your "what I would change at 100x" point,
or do it last: `docker run -p 6379:6379 redis:7` and replace `TokenBucketRateLimiter` with a Redis counter/Lua script.

## 11. Troubleshooting

| Symptom | Fix |
|---|---|
| `JWT secret missing or too short` / `Admin password not configured` at startup | You started without the dev profile. Add `--spring.profiles.active=dev`, or set `JWT_SECRET` and `ADMIN_PASSWORD`. |
| `Communications link failure` / connection refused | MySQL is not up yet. `docker compose -f docker-compose.dev.yml ps`, wait until healthy, restart the app. |
| Port 3306 already in use | Another MySQL is running. Stop it, or change the left side of `3306:3306`. |
| Port 8080 or 9090 in use | Stop the other program or set `server.port`. |
| Flyway "checksum mismatch" after editing V1 | Never edit an applied migration. Wipe the dev DB: `docker compose -f docker-compose.dev.yml down -v`, start again. |
| Docker: "error during connect" on Windows | Docker Desktop is not running yet. Start it and wait for "Engine running". |
| 401 on `/events` | Missing or wrong `X-Api-Key`. 429 = rate limit. 400 = missing `Idempotency-Key` header or bad body. |
| Deliveries stay PENDING | App not running, or endpoint is PAUSED, or no endpoint subscribed to that `type` when the event was sent (deliveries are created at ingest time). |
| Everything RETRYING with `SSRF blocked` | SSRF guard is on and the target is private. Use the dev profile locally. |
