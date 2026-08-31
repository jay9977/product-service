# Product Service API

A RESTful service for managing a product catalogue and the stock items belonging to each
product, built with Java 17 and Spring Boot 3.5. Authentication is stateless JWT with
rotating refresh tokens, the schema is versioned with Flyway, and the whole stack runs from
a single `docker compose up`.

---

## Contents

- [Quick start](#quick-start)
- [API reference](#api-reference)
- [Architecture](#architecture)
- [Security model](#security-model)
- [Database](#database)
- [Testing](#testing)
- [Configuration](#configuration)
- [Design decisions](#design-decisions)

---

## Quick start

### With Docker (recommended)

Requires Docker and Docker Compose. Nothing else — no local JDK, no local MySQL.

```bash
git clone https://github.com/jay9977/product-service.git
cd product-service
cp .env.example .env        # optional: adjust ports and passwords
docker compose up --build
```

The API starts on <http://localhost:8080>. Compose waits for the MySQL health check
before starting the API, so the first run works without retries.

- Swagger UI — <http://localhost:8080/swagger-ui.html>
- OpenAPI JSON — <http://localhost:8080/v3/api-docs>
- Health — <http://localhost:8080/actuator/health>

A first administrator is seeded on startup, because self-registration only ever grants the
`USER` role:

| Username | Password      |
|----------|---------------|
| `admin`  | `Admin@12345` |

Change `BOOTSTRAP_ADMIN_PASSWORD` in `.env` before running this anywhere but your laptop.

To stop and wipe the database volume:

```bash
docker compose down -v
```

### Running locally without Docker

Requires JDK 17+, Maven 3.9+, and a MySQL 8 instance.

```sql
CREATE DATABASE productdb;
CREATE USER 'productuser'@'%' IDENTIFIED BY 'productpass';
GRANT ALL PRIVILEGES ON productdb.* TO 'productuser'@'%';
```

```bash
export JWT_SECRET="a-secret-of-at-least-32-characters-long"
export BOOTSTRAP_ADMIN_ENABLED=true
export BOOTSTRAP_ADMIN_PASSWORD='Admin@12345'
mvn spring-boot:run
```

Flyway creates the tables on first start. The application refuses to start if `JWT_SECRET`
is shorter than 32 characters, rather than silently signing with a weak key.

### Running with no database at all

For a quick look at the API without provisioning MySQL, the `dev` profile runs it against
an in-memory H2 database:

```bash
mvn spring-boot:run -Pdev -Dspring-boot.run.profiles=dev
```

That starts on port 8080 with an `admin` / `Admin@12345` account already seeded, and
applies the same Flyway migrations MySQL gets, so the schema is identical. Data is
discarded when the process stops.

`-Pdev` is a Maven profile that puts H2 on the runtime classpath; `-Dspring-boot.run.profiles=dev`
selects the Spring profile that points at it. Keeping H2 behind a Maven profile rather than
in the main dependency list means an in-memory database can never end up in a production build.

---

## API reference

All endpoints are versioned under `/api/v1` and speak JSON.

### Authentication

| Method | Endpoint                | Auth   | Description                                       |
|--------|-------------------------|--------|---------------------------------------------------|
| POST   | `/api/v1/auth/register` | Public | Create an account (always `USER` role)            |
| POST   | `/api/v1/auth/login`    | Public | Exchange credentials for an access + refresh pair  |
| POST   | `/api/v1/auth/refresh`  | Public | Rotate a refresh token for a new pair              |
| POST   | `/api/v1/auth/logout`   | Public | Revoke a refresh token                             |

`refresh` and `logout` are public because possession of the refresh token *is* the
credential; requiring a live access token would make it impossible to refresh after the
access token expires, which is the one moment refreshing exists for.

### Products

| Method | Endpoint                       | Role         | Description                     |
|--------|--------------------------------|--------------|---------------------------------|
| GET    | `/api/v1/products`             | USER / ADMIN | Paginated list, optional search |
| GET    | `/api/v1/products/{id}`        | USER / ADMIN | Fetch one product               |
| POST   | `/api/v1/products`             | ADMIN        | Create a product                |
| PUT    | `/api/v1/products/{id}`        | ADMIN        | Update a product                |
| DELETE | `/api/v1/products/{id}`        | ADMIN        | Delete a product and its items  |
| GET    | `/api/v1/products/{id}/items`  | USER / ADMIN | Paginated items of a product    |
| POST   | `/api/v1/products/{id}/items`  | ADMIN        | Add an item to a product        |

Collection endpoints accept `page`, `size` (max 100) and `sort`, for example
`?page=0&size=20&sort=productName,asc`. The product list also accepts `?search=` to filter
by a case-insensitive name fragment.

### Worked example

```bash
# 1. Log in as the seeded administrator
TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@12345"}' | jq -r .accessToken)

# 2. Create a product
curl -i -X POST http://localhost:8080/api/v1/products \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"productName":"Mechanical Keyboard"}'

# 3. Add stock, then read it back
curl -s -X POST http://localhost:8080/api/v1/products/1/items \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"quantity":25}'

curl -s "http://localhost:8080/api/v1/products/1/items" -H "Authorization: Bearer $TOKEN"
```

### Response shapes

A paginated collection:

```json
{
  "content": [
    {
      "id": 1,
      "productName": "Mechanical Keyboard",
      "createdBy": "admin",
      "createdOn": "2026-08-31T10:15:30.123456Z",
      "modifiedBy": "admin",
      "modifiedOn": "2026-08-31T10:15:30.123456Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1,
  "first": true,
  "last": true
}
```

Every failure — validation, authentication, authorization, not-found, conflict, or an
unexpected server error — returns the same envelope:

```json
{
  "timestamp": "2026-08-31T10:15:30.123456Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Request validation failed",
  "path": "/api/v1/products",
  "fieldErrors": [
    { "field": "productName", "message": "productName is required" }
  ]
}
```

`fieldErrors` is present only for validation failures.

| Status | When                                                          |
|--------|---------------------------------------------------------------|
| 400    | Bean validation failed, malformed JSON, or a bad path variable |
| 401    | Missing, malformed, expired or replayed token; bad credentials |
| 403    | Authenticated, but the role is not allowed to do this          |
| 404    | The product or item does not exist                             |
| 409    | A product with that name already exists                        |
| 500    | Unexpected — details are logged, never returned to the client  |

---

## Architecture

The code is organised **by feature**, not by technical layer. Everything about products
lives in one package rather than being scattered across `controllers/`, `services/` and
`repositories/`; a change to how products work touches one directory.

```
com.jay.productservice
├── product/          Product entity, repository, service, controller, change events
│   └── dto/          ProductRequest, ProductResponse
├── item/             Item entity, repository, service
│   └── dto/          ItemRequest, ItemResponse
├── auth/             Registration, login, refresh-token rotation
│   └── dto/          Login / Register / Refresh / Token payloads
├── user/             User entity, Role enum, repository
├── security/         JwtService, JWT filter, UserDetailsService, 401/403 writers
├── config/           Security, CORS, OpenAPI, async, JPA auditing, typed properties
└── common/           ApiError, PageResponse, exceptions, global exception handler
```

Within each feature the request flows through three layers, each with one job:

```
HTTP request
     │
     ▼
JwtAuthenticationFilter ──▶ verifies the bearer token, populates the SecurityContext
     │
     ▼
Controller  ──▶ HTTP only: routing, status codes, validation, DTO in / DTO out
     │
     ▼
Service     ──▶ business rules and transaction boundaries
     │
     ▼
Repository  ──▶ Spring Data JPA; no business logic
     │
     ▼
MySQL (schema owned by Flyway)
```

Two rules keep the layers honest:

1. **Entities never cross the HTTP boundary.** Controllers accept and return DTOs
   (Java `record`s). A rename of a database column cannot silently change the public API,
   and `passwordHash` cannot leak into a response by accident.
2. **Transactions start in the service layer.** `@Transactional(readOnly = true)` on the
   class, overridden to a write transaction on the methods that mutate. Read-only
   transactions let Hibernate skip dirty-checking on every query.

### The audit trail is asynchronous

Mutating a product publishes a `ProductChangedEvent`. The listener is annotated
`@TransactionalEventListener(AFTER_COMMIT)` and `@Async`, so it runs **after** the
transaction commits and **off** the request thread. A slow or failing audit sink can
therefore neither roll back a successful write nor add latency to the client's response.
Today it writes to the log; the same hook is where a message broker would attach.

---

## Security model

### Two token types, deliberately different

| | Access token | Refresh token |
|---|---|---|
| Format | JWT, HS256 | Opaque random 64 bytes |
| Lifetime | 15 minutes | 7 days |
| Stored server-side | No | Yes — SHA-256 hash only |
| Revocable | No (short life instead) | Yes, immediately |

The access token is a JWT so that verifying a request needs no database round trip: the
signature proves the claims. That also means it *cannot* be revoked before it expires,
which is exactly why it lives 15 minutes.

The refresh token is **not** a JWT. It is an opaque random string, because it must be
revocable the instant it is used — and a JWT stays valid until its expiry no matter what
the server thinks.

### Refresh token rotation with reuse detection

Every refresh returns a *new* refresh token and revokes the one presented. If a token that
has already been rotated away is presented again, that means two parties hold it — the
legitimate client and a thief. The service revokes **every** token for that user, forcing a
fresh login:

```
login          ──▶ token A issued
refresh(A)     ──▶ A revoked, token B issued
refresh(A)     ──▶ replay detected: A, B and everything else for this user revoked  → 401
refresh(B)     ──▶ 401, the theft has already invalidated it
```

This turns a silent, indefinite session hijack into a visible, one-shot failure.

### Other measures

- **Passwords** are hashed with BCrypt. The plaintext is never stored or logged, and the
  hash never appears in a response.
- **Refresh tokens** are stored as SHA-256 hashes. A leaked database dump cannot be
  replayed against the API.
- **Username enumeration** is blocked: a wrong password and an unknown user return the
  identical `"Invalid username or password"` message — asserted by a test.
- **Role-based authorization** at the URL level: `GET` needs `USER` or `ADMIN`; every
  write needs `ADMIN`. Self-registration only ever grants `USER`, so nobody can promote
  themselves.
- **Input validation** with Jakarta Validation on every request DTO, reported per field.
- **Internal detail never leaks**: unexpected exceptions are logged in full and returned
  as a bare `"An unexpected error occurred"`.
- **CSRF is disabled** deliberately — there is no cookie and no session, so there is no
  CSRF vector to defend. Disabling it without that reasoning would be a bug.
- **CORS** is an explicit origin allow-list from configuration, never `*`.
- **HTTPS** can be enforced with `REQUIRE_HTTPS=true`, which redirects any plaintext
  request. HSTS is always sent. `forward-headers-strategy: framework` makes the app read
  `X-Forwarded-Proto` correctly behind a load balancer or ingress.

---

## Database

Schema ownership belongs to **Flyway**, not Hibernate. `spring.jpa.hibernate.ddl-auto` is
`validate`: Hibernate checks that the entities and the migrated tables agree and fails
startup if they have drifted, but it never alters a table itself. Auto-generated DDL is
convenient in a tutorial and unreviewable in production.

```
app_user 1 ──── * refresh_token
product  1 ──── * item
```

`created_by` / `created_on` / `modified_by` / `modified_on` on `product` are filled by
Spring Data JPA auditing from the authenticated principal, so no service method can forget
to set them.

### Indexing strategy

| Index | Column(s) | Why |
|---|---|---|
| `uk_app_user_username` | `app_user.username` | Every login looks a user up by name; unique enforces the rule in the database, not just in the service |
| `uk_refresh_token_hash` | `refresh_token.token_hash` | Every refresh is a lookup by hash |
| `idx_refresh_token_user` | `refresh_token.user_id` | Family revocation updates by user |
| `idx_refresh_token_expires_at` | `refresh_token.expires_at` | The nightly purge scans by expiry |
| `idx_product_name` | `product.product_name` | Serves the duplicate-name check and ordering by name |
| `idx_item_product` | `item.product_id` | `GET /products/{id}/items` filters on it on every call |

One honest limitation: `?search=` uses `LIKE '%fragment%'`, and a leading wildcard cannot
use a B-tree index. It is fine at this scale; if free-text search became a hot path the
next step would be a `FULLTEXT` index on `product_name`, and after that a dedicated search
index.

Other performance choices: `open-in-view` is **off**, so lazy loading cannot silently fire
queries while the view renders; all `@ManyToOne` associations are `LAZY`; Hibernate batches
inserts and updates 25 at a time; HikariCP is capped at 10 connections.

---

## Testing

```bash
mvn test                  # unit + integration
mvn verify                # adds the JaCoCo coverage report
```

Last full run: **65 tests, 0 failures — 92.1% instruction coverage, 69.1% branch coverage**.
The HTML report lands at `target/site/jacoco/index.html`.

| Suite | Type | What it proves |
|---|---|---|
| `ProductServiceTest` | Unit, Mockito | Business rules in isolation: duplicate names, trimming, events published, nothing saved on a rejected write |
| `RefreshTokenServiceTest` | Unit, Mockito | Rotation, reuse detection, expiry, hash-not-plaintext storage |
| `JwtServiceTest` | Unit | Claims, expiry, foreign signatures rejected, short secret refused |
| `AdminBootstrapTest` | Unit, Mockito | Seeding runs only when enabled, configured and absent |
| `ProductControllerTest` | Slice, `@WebMvcTest` | Routing, status codes, `Location` header, validation bodies, no internal detail in a 500 |
| `ProductApiIntegrationTest` | Integration, `@SpringBootTest` | Full CRUD over real HTTP + a real database, role boundaries, pagination totals, cascade delete |
| `AuthFlowIntegrationTest` | Integration, `@SpringBootTest` | Register → login → refresh → logout, end to end |
| `RefreshTokenReuseIntegrationTest` | Integration, **non-transactional** | Reuse detection against real commits: the family revocation must survive the exception that reports it |

Integration tests run against **H2 in MySQL compatibility mode**, executing *the same
Flyway migrations that production runs*. Testing against a Hibernate-generated schema would
mean testing a schema that never ships. Most tests run in a transaction that is rolled back
afterwards, so they cannot see each other's data and can run in any order.

`RefreshTokenReuseIntegrationTest` is deliberately the exception. Reuse detection has to
revoke the token family *and then throw*, and those two things fight: the exception rolls
back the transaction that did the revoking unless the revocation commits separately. A
test-managed transaction hides that completely — everything looks revoked because nothing
has committed or rolled back yet. So that test runs against real commits and cleans up
afterwards. It is the test that caught the bug described in `PROJECT_GUIDE.md`.

---

## Configuration

Every setting is an environment variable with a development default, so nothing secret has
to be committed.

| Variable | Default | Purpose |
|---|---|---|
| `DB_URL` | `jdbc:mysql://localhost:3306/productdb` | JDBC URL |
| `DB_USERNAME` / `DB_PASSWORD` | `productuser` / `productpass` | Database credentials |
| `JWT_SECRET` | dev-only placeholder | HMAC signing key; **must be ≥ 32 characters** |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:3000,http://localhost:5173` | Comma-separated allow-list |
| `REQUIRE_HTTPS` | `false` | Redirect plaintext requests when `true` |
| `BOOTSTRAP_ADMIN_ENABLED` | `false` (`true` in compose) | Seed the first admin |
| `BOOTSTRAP_ADMIN_USERNAME` / `_PASSWORD` | `admin` / *(none)* | Seeded credentials |
| `SERVER_PORT` | `8080` | HTTP port |

Token lifetimes live in `application.yml` as `app.jwt.access-token-ttl` (15m) and
`app.jwt.refresh-token-ttl` (7d). They are bound to a validated `record`, so a nonsensical
value — negative, or a refresh window shorter than the access window — fails at startup
rather than at 3am.

---

## Design decisions

Choices a reviewer might reasonably ask about, and the reasoning behind them.

**No `ServiceImpl` classes.** An interface with exactly one implementation adds a file and
a layer of indirection while hiding nothing. Spring proxies concrete classes fine, and the
tests mock them fine. An interface goes in when there is a second implementation or a
genuine seam to defend.

**Records for DTOs.** Immutable, no Lombok annotation processor in the build, no accidental
mutation halfway through a request, and validation annotations sit directly on the
components.

**A `PageResponse` wrapper instead of returning Spring's `Page`.** Serialising `Page`
directly leaks internals (`pageable`, sort descriptors) into the public contract and its
JSON shape has changed between Spring versions. Seven explicit fields are a contract.

**`BIGINT` ids, where the brief's DDL says `INT`.** A signed `INT` runs out at 2.1 billion
rows, and widening a primary key later means rewriting the table and every foreign key
pointing at it. Eight bytes now is cheaper than that migration.

**A separate `app_user` table rather than `user`.** `USER` is a reserved word in several
databases; naming the table `user` guarantees a quoting problem the first time the schema
is ported.

**Bulk `UPDATE` for family revocation.** Revoking every token a user holds via
`repository.findAll()` then a loop would load rows into memory to write them straight back.
One `@Modifying` statement does it in the database; `clearAutomatically` then drops the
stale copies so nothing can read a revoked token as still valid.

**`@TransactionalEventListener` rather than calling the audit code inline.** Inline, a
failure in the audit path would roll back a perfectly good product creation. After commit
and off-thread, it cannot.

---

## Tech stack

Java 17 · Spring Boot 3.5.3 · Spring Data JPA (Hibernate 6) · Spring Security 6 ·
MySQL 8 · Flyway · JJWT 0.12.6 · springdoc-openapi 2.8.6 · JUnit 5 · Mockito · AssertJ ·
H2 (tests) · JaCoCo · Docker & Docker Compose
