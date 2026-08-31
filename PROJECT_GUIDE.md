# Project Guide — Understanding Every Piece

This is the companion to the README. The README tells someone how to *run* the project.
This document explains, in plain language, **what each part does and why it is there**, so
you can talk about any file with confidence.

Read it in order once. After that, section 8 is the one to revise.

---

## Contents

1. [What this project actually is](#1-what-this-project-actually-is)
2. [The journey of a single request](#2-the-journey-of-a-single-request)
3. [The vocabulary, explained simply](#3-the-vocabulary-explained-simply)
4. [Every folder, file by file](#4-every-folder-file-by-file)
5. [How authentication works, step by step](#5-how-authentication-works-step-by-step)
6. [The database, explained](#6-the-database-explained)
7. [How the tests work](#7-how-the-tests-work)
8. [Questions you will be asked, and how to answer](#8-questions-you-will-be-asked-and-how-to-answer)
9. [Honest weaknesses and what comes next](#9-honest-weaknesses-and-what-comes-next)
10. [A five-minute live demo script](#10-a-five-minute-live-demo-script)

---

## 1. What this project actually is

Imagine a shop's stock system.

- A **product** is a kind of thing the shop sells — "Mechanical Keyboard".
- An **item** is a batch of that thing in stock — "25 units".
- One product can have many items. Every item belongs to exactly one product.

The project is a **backend API**. It has no screens. It is a program that listens on a port
and answers requests from other programs (a website, a mobile app, Postman) in JSON.

It does four things:

1. **CRUD on products** — Create, Read, Update, Delete.
2. **Manages items** under each product.
3. **Controls who can do what** — anyone logged in can look; only an administrator can change.
4. **Documents itself** — Swagger UI gives a clickable page listing every endpoint.

**One-sentence summary to say out loud:**

> "It's a Spring Boot REST API for a product catalogue, with JWT authentication and
> rotating refresh tokens, MySQL with Flyway-versioned migrations, and it runs as a
> two-container Docker Compose stack."

---

## 2. The journey of a single request

Follow one request all the way through. This single story explains most of the codebase.

**Someone sends:** `POST /api/v1/products` with `{"productName": "Keyboard"}` and a token.

```
   HTTP request arrives
          │
   ┌──────▼───────────────────────────────────────────────┐
   │ 1. JwtAuthenticationFilter                           │
   │    Reads the "Authorization: Bearer xxx" header.     │
   │    Checks the token's signature.                     │
   │    Says: "this is user 'admin', role ADMIN".         │
   └──────┬───────────────────────────────────────────────┘
          │
   ┌──────▼───────────────────────────────────────────────┐
   │ 2. Spring Security rules (SecurityConfig)            │
   │    "POST on /api/v1/products needs role ADMIN."      │
   │    Not an admin? Stop here → 403.                    │
   └──────┬───────────────────────────────────────────────┘
          │
   ┌──────▼───────────────────────────────────────────────┐
   │ 3. ProductController                                 │
   │    Turns the JSON into a ProductRequest object.      │
   │    @Valid checks the name is not blank.              │
   │    Bad? Stop here → 400 with the field listed.       │
   └──────┬───────────────────────────────────────────────┘
          │
   ┌──────▼───────────────────────────────────────────────┐
   │ 4. ProductService     ← the business rules live here │
   │    Opens a database transaction.                     │
   │    "Does a product with this name already exist?"    │
   │    Yes? → 409 Conflict.                              │
   │    No?  → build a Product and save it.               │
   └──────┬───────────────────────────────────────────────┘
          │
   ┌──────▼───────────────────────────────────────────────┐
   │ 5. ProductRepository → Hibernate → MySQL             │
   │    INSERT INTO product (...) VALUES (...)            │
   │    JPA auditing fills created_by='admin' and         │
   │    created_on=now automatically.                     │
   └──────┬───────────────────────────────────────────────┘
          │
   ┌──────▼───────────────────────────────────────────────┐
   │ 6. Transaction commits                               │
   │    THEN, on a background thread, the audit event     │
   │    is logged. The caller does not wait for it.       │
   └──────┬───────────────────────────────────────────────┘
          │
   ┌──────▼───────────────────────────────────────────────┐
   │ 7. Response: 201 Created                             │
   │    Location: /api/v1/products/1                      │
   │    Body: the created product as JSON                 │
   └──────────────────────────────────────────────────────┘
```

If *anything* throws an exception at any step, `GlobalExceptionHandler` catches it and
converts it into the one standard error shape. There is no other error format in the app.

---

## 3. The vocabulary, explained simply

These are the words an interviewer will use. Here is what each one actually means.

| Term | Plain meaning |
|---|---|
| **REST API** | A way of exposing data over HTTP where the URL names a *thing* (`/products/1`) and the HTTP verb names the *action* (GET = read, POST = create, PUT = update, DELETE = remove). |
| **Endpoint** | One URL + verb combination the server answers. |
| **JSON** | The text format used for requests and responses. |
| **DTO** (Data Transfer Object) | A small object used only to carry data in or out over HTTP. Kept separate from the database object on purpose. |
| **Entity** | A Java class that maps to a database table. `Product` ⇄ the `product` table. |
| **JPA / Hibernate** | The layer that turns Java objects into SQL. JPA is the standard (the rulebook); Hibernate is the implementation (the actual worker). |
| **Repository** | An interface where you *declare* the queries you want. Spring writes the implementation for you at startup. |
| **Service** | Where business rules live. "Names must be unique" is a rule, so it belongs here — not in the controller, not in the database layer. |
| **Controller** | The HTTP doorman. Reads the request, hands it to a service, turns the result into a response. No business logic. |
| **Dependency Injection** | You never write `new ProductService(...)`. You declare what you need in the constructor and Spring supplies it. Makes testing easy — a test can supply a fake. |
| **Transaction** | A group of database operations that all succeed together or all get undone together. |
| **JWT** (JSON Web Token) | A signed string that carries facts about the user. The server can trust it without looking anything up, because tampering breaks the signature. |
| **Refresh token** | A second, longer-lived credential used only to obtain a new access token. |
| **BCrypt** | A deliberately slow password-hashing algorithm. Slow is the feature: it makes brute-forcing expensive. |
| **Flyway** | Version control for the database. Numbered `.sql` files run in order, exactly once each. |
| **Migration** | One of those numbered SQL files. |
| **Index** | A lookup structure on a column so the database can jump straight to matching rows instead of reading every row. |
| **Pagination** | Returning results 20 at a time instead of all 50,000 at once. |
| **CORS** | The browser rule about which websites are allowed to call this API. |
| **Docker image / container** | The image is the recipe; the container is the running dish. |
| **Docker Compose** | Starts several containers together (here: the API and MySQL) and wires them up. |

---

## 4. Every folder, file by file

### `pom.xml`

Maven's project file. It states the Java version (17), the parent (`spring-boot-starter-parent`
3.5.3, which pins compatible versions of everything), and the dependency list.

*Why each dependency:*

| Dependency | Reason |
|---|---|
| `spring-boot-starter-web` | The web server and REST support |
| `spring-boot-starter-data-jpa` | Database access via Hibernate |
| `spring-boot-starter-security` | Authentication and authorization |
| `spring-boot-starter-validation` | `@NotBlank`, `@Min` and friends |
| `spring-boot-starter-actuator` | The `/actuator/health` endpoint Docker checks |
| `flyway-core`, `flyway-mysql` | Versioned database migrations |
| `mysql-connector-j` | The MySQL driver |
| `jjwt-api/impl/jackson` | Creating and verifying JWTs |
| `springdoc-openapi` | Generates Swagger UI from the code |
| `h2` (test scope) | In-memory database for tests. `test` scope means it is *not* in the shipped jar |
| `jacoco` plugin | Measures test coverage |

---

### `src/main/java/com/jay/productservice/`

#### `ProductServiceApplication.java`
The entry point — the `main` method. `@SpringBootApplication` tells Spring to scan this
package and everything under it for components. `@ConfigurationPropertiesScan` picks up the
typed settings classes.

#### `common/` — shared plumbing

| File | What it does | Why it exists |
|---|---|---|
| `ApiError.java` | The shape of every error response: timestamp, status, error, message, path, fieldErrors | One error format means a client writes one parser, not seven |
| `PageResponse.java` | The shape of every paginated response | Explained below — an important talking point |
| `ResourceNotFoundException.java` | Thrown when an id does not exist | Lets the service say "not found" without knowing about HTTP |
| `DuplicateResourceException.java` | Thrown on a duplicate name | Same idea, maps to 409 |
| `GlobalExceptionHandler.java` | Catches every exception and turns it into an `ApiError` | Without it, controllers would be full of try/catch |

**Why `PageResponse` instead of returning Spring's `Page` directly?**
If you return `Page`, Spring serialises its internals — `pageable`, sort descriptors,
`numberOfElements` — into your public API. That JSON shape has changed between Spring
versions, so a framework upgrade would break every client. `PageResponse` has seven fields
you chose, and they only change when you decide to change them.

#### `user/` — who can log in

- `User.java` — the account: username, password **hash**, role, enabled flag.
- `Role.java` — an enum with `USER` and `ADMIN`. An enum, not a string, so a typo is a
  compile error rather than a silent security hole.
- `UserRepository.java` — `findByUsername`, `existsByUsername`. You write the method name;
  Spring Data writes the SQL.

Note `passwordHash`, never `password`. The field name itself documents that plaintext is
never stored.

#### `product/` — the main feature

| File | What it does |
|---|---|
| `Product.java` | The entity. Maps to the `product` table. Holds the audit columns and the list of items |
| `ProductRepository.java` | `findByProductNameContainingIgnoreCase` (search), `existsByProductNameIgnoreCase` (duplicate check) |
| `ProductService.java` | The business rules: uniqueness, trimming, publishing change events |
| `ProductController.java` | The seven HTTP endpoints |
| `ProductChangedEvent.java` | A small record describing "product 5 was updated by admin" |
| `ProductChangeListener.java` | Receives that event asynchronously and writes the audit line |
| `dto/ProductRequest.java` | What a client sends. Only `productName` — a client must not be able to set `id` or `createdBy` |
| `dto/ProductResponse.java` | What a client receives |

**Why `ProductRequest` has only one field.** If the controller accepted a `Product` entity
directly, a malicious client could POST `{"id": 1, "createdBy": "someone-else"}` and
overwrite fields they have no business touching. This is called *mass assignment*, and
separate DTOs prevent it by construction.

#### `item/` — stock under a product

Mirrors `product/`: `Item.java`, `ItemRepository.java`, `ItemService.java`, and two DTOs.
There is no `ItemController`, because items are never addressed on their own — they are
always reached through their product (`/products/{id}/items`). That is what makes this a
proper **sub-resource** rather than a second top-level resource.

`ItemService.findByProduct` deliberately checks the product exists first, so asking for the
items of product 9999 returns **404** rather than an empty page. An empty page would wrongly
suggest "this product exists and has no stock".

#### `auth/` — logging in

| File | What it does |
|---|---|
| `AuthController.java` | Four endpoints: register, login, refresh, logout |
| `AuthService.java` | Orchestrates: check credentials, issue tokens |
| `RefreshToken.java` | The entity storing issued refresh tokens (as hashes) |
| `RefreshTokenRepository.java` | Lookup by hash, bulk revoke, purge expired |
| `RefreshTokenService.java` | Issues, rotates and revokes refresh tokens. **The most interesting class in the project** |
| `InvalidRefreshTokenException.java` | Maps to 401 |
| `dto/` | Register / Login / Refresh requests, Token and User responses |

#### `security/` — the guard on the door

| File | What it does |
|---|---|
| `JwtService.java` | Creates and verifies JWTs. Refuses to start if the secret is under 32 characters |
| `JwtAuthenticationFilter.java` | Runs on every request: reads the header, verifies, tells Spring Security who this is |
| `AppUserDetailsService.java` | Loads a user from the database for the login check |
| `JwtAuthenticationEntryPoint.java` | Produces the 401 body |
| `RestAccessDeniedHandler.java` | Produces the 403 body |
| `ApiErrorWriter.java` | Shared helper both of the above use |

**Why `ApiErrorWriter` exists.** Security failures happen inside the *filter chain*, which
runs **before** any controller. `@RestControllerAdvice` never sees them. Without this class,
a 401 would return Spring's default HTML-ish error while a 404 returned your JSON — two
formats. This class makes the 401 and 403 look exactly like every other error.

#### `config/` — the settings

| File | What it does |
|---|---|
| `SecurityConfig.java` | The rule table: which URLs are public, which need which role |
| `JwtProperties.java` | Typed settings for the secret, issuer and token lifetimes, validated at startup |
| `CorsProperties.java` | Allowed origins, methods, headers |
| `SecurityProperties.java` | The `require-https` switch |
| `BootstrapProperties.java` | Settings for seeding the first admin |
| `JpaAuditingConfig.java` | Teaches JPA who the current user is, so it can fill `created_by` |
| `AsyncConfig.java` | The background thread pool |
| `OpenApiConfig.java` | Swagger metadata and the "Authorize" button |
| `AdminBootstrap.java` | Creates the first admin account on startup if configured |

**Why typed properties instead of `@Value("${app.jwt.secret}")`?** A typo in a `@Value`
string fails at runtime, maybe weeks later. A typed `record` with validation fails at
**startup**, in front of you, with a message naming the property.

**Why `AdminBootstrap` rather than an `INSERT` in a migration?** Because a password hash
committed to git is a password everyone has, forever, in every environment. Here the
password comes from an environment variable, and the seeding is off by default.

---

### `src/main/resources/`

- **`application.yml`** — all configuration. Note the `${VARIABLE:default}` pattern: read
  the environment variable, fall back to a development default. This is how the same jar
  runs on a laptop and in production without a rebuild.
- **`db/migration/V1__create_schema.sql`** — the Flyway migration that creates all four
  tables and the indexes. Flyway records that V1 has run, so it never runs twice.

---

### Root files

- **`Dockerfile`** — a two-stage build. Stage one has Maven and the JDK and produces the
  jar. Stage two copies *only the jar* into a slim JRE image. The final image does not
  contain Maven, the source code, or the build cache. It also creates a non-root user.
- **`docker-compose.yml`** — starts MySQL and the API together, with `condition:
  service_healthy` so the API waits for the database to be genuinely ready.
- **`.dockerignore`** — keeps `target/` and `.git/` out of the build context.
- **`.env.example`** — a template of the environment variables. The real `.env` is
  git-ignored so secrets never get committed.

---

## 5. How authentication works, step by step

### Registering and logging in

```
POST /api/v1/auth/register  {"username":"alice","password":"Secret@12345"}
   → password is BCrypt-hashed, user saved with role USER
   → 201 {"id":1,"username":"alice","role":"USER"}

POST /api/v1/auth/login     {"username":"alice","password":"Secret@12345"}
   → 200 {
        "accessToken":  "eyJhbGci...",   ← a JWT, valid 15 minutes
        "refreshToken": "kQ8fZ2...",     ← random string, valid 7 days
        "tokenType": "Bearer",
        "expiresInSeconds": 900
     }
```

Then every protected call carries `Authorization: Bearer eyJhbGci...`.

### Why two tokens instead of one?

They solve opposite problems, so they are built differently:

- The **access token** is sent on every single request. Checking it must be fast, so it is
  a JWT: the signature proves the contents, and no database lookup is needed. The cost is
  that it cannot be cancelled early — so it only lives 15 minutes.
- The **refresh token** is sent rarely (once every 15 minutes). It must be *cancellable*
  the instant it is used, so it is **not** a JWT — it is an opaque random string stored in
  the database. A JWT would stay valid until expiry no matter what the server wanted.

### Refresh token rotation — the important bit

Every time a refresh token is used, it is destroyed and a brand new one issued.

```
login       → token A
refresh(A)  → A is revoked, token B issued
refresh(B)  → B is revoked, token C issued
```

Now suppose an attacker steals token B. Two people hold B. Whoever uses it second gets
caught, because B is already revoked. When the service sees an already-revoked token
presented again, it treats it as theft and revokes **every** token that user holds:

```
refresh(B)  → attacker gets C, B revoked
refresh(B)  → the real user replays B → REUSE DETECTED
              → everything revoked, both parties forced to log in again → 401
```

The attacker is locked out and the real user notices something is wrong. Without rotation,
a stolen refresh token is a silent, permanent session hijack.

**Also:** refresh tokens are stored as SHA-256 **hashes**, not plaintext. If someone dumps
the database, they get hashes they cannot send to the API.

### Why hash refresh tokens with SHA-256 but passwords with BCrypt?

A fair question, and there is a real answer. BCrypt is deliberately slow to defeat
brute-forcing of *low-entropy human-chosen passwords*. A refresh token is 64 bytes of
cryptographic randomness — it cannot be brute-forced at any speed, so slowness buys
nothing, while adding ~100ms to every refresh call would be a real cost.

---

## 6. The database, explained

### The tables

```
app_user                    refresh_token
├── id                      ├── id
├── username (unique)       ├── token_hash (unique)
├── password_hash           ├── user_id ──────────→ app_user.id
├── role                    ├── expires_at
├── enabled                 ├── revoked_at
└── created_on              └── created_at

product                     item
├── id                      ├── id
├── product_name            ├── product_id ───────→ product.id
├── created_by              └── quantity
├── created_on
├── modified_by
└── modified_on
```

### Why Flyway, and why `ddl-auto: validate`

Hibernate can create tables for you (`ddl-auto: update`). It is convenient and it is a
trap: nobody reviews the SQL, it cannot be rolled back, and it behaves differently across
versions. Instead:

- **Flyway owns the schema.** The SQL is a file in git that a human reviewed.
- **Hibernate is set to `validate`.** At startup it compares the entities against the real
  tables and *fails to start* if they disagree. You find the mismatch on deploy, not when a
  customer hits the one endpoint that uses the missing column.

### The audit columns

`created_by`, `created_on`, `modified_by`, `modified_on` on `product` are filled
automatically. `JpaAuditingConfig` provides an `AuditorAware` that reads the logged-in
username out of the security context, and Hibernate applies it on insert and update. No
service method can forget to set them, because no service method sets them at all.

### Indexes and why each one is there

An index is like the index at the back of a book: without it, finding "keyboard" means
reading every page. Each index in this project is justified by an actual query:

| Index | Query that needs it |
|---|---|
| `app_user.username` (unique) | Every login: "find the user named alice" |
| `refresh_token.token_hash` (unique) | Every refresh: "find the token with this hash" |
| `refresh_token.user_id` | Reuse detection: "revoke every token belonging to this user" |
| `refresh_token.expires_at` | The nightly cleanup job |
| `product.product_name` | The duplicate-name check, and sorting by name |
| `item.product_id` | `GET /products/{id}/items` — on every single call |

**Be honest about the limitation.** The `?search=` feature uses `LIKE '%keyboard%'`. A
leading `%` means the database cannot use a B-tree index — it must scan. It is fine at this
size; the real fix at scale is a `FULLTEXT` index, then a dedicated search engine. Saying
this unprompted is a strong signal in an interview.

### Other performance choices

- **`open-in-view: false`** — Spring Boot's default keeps the database session open while
  the response renders, which lets lazy-loading fire surprise queries from inside the view
  layer. Turning it off forces every query to happen deliberately, in the service.
- **All `@ManyToOne` are `LAZY`** — loading an `Item` does not drag its `Product` along
  unless you ask.
- **Batch size 25** — Hibernate groups inserts and updates into batches instead of one
  round trip each.
- **HikariCP capped at 10 connections** — a connection pool reuses connections; opening one
  per request would be far slower.

---

## 7. How the tests work

**65 tests. Three kinds, for three different jobs.**

### Unit tests — fast, isolated

`ProductServiceTest`, `RefreshTokenServiceTest`, `JwtServiceTest`, `AdminBootstrapTest`.

No Spring, no database. Dependencies are replaced by **Mockito mocks** — fake objects you
program: "when `findById(7)` is called, return this product". Then you assert what the code
did. Each runs in milliseconds.

```java
when(productRepository.existsByProductNameIgnoreCase("Webcam")).thenReturn(true);

assertThatThrownBy(() -> productService.create(new ProductRequest("Webcam")))
        .isInstanceOf(DuplicateResourceException.class);

verify(productRepository, never()).save(any());   // and nothing was written
```

That last line matters: it proves the code did not just throw *after* saving.

### Slice test — the web layer only

`ProductControllerTest` uses `@WebMvcTest`, which starts *only* the web layer with the
services mocked. It checks routing, status codes, the `Location` header, and the exact JSON
of validation errors — without the cost of a database.

### Integration tests — the whole thing, for real

`ProductApiIntegrationTest` and `AuthFlowIntegrationTest` use `@SpringBootTest`: the real
application, real security filters, real Hibernate, real HTTP handling, against an
**H2 in-memory database running in MySQL compatibility mode**.

**The point worth making:** H2 runs *the same Flyway migration files that production runs*.
If the migration is broken, the tests fail. Had the tests used a Hibernate-generated schema
instead, they would be testing a schema that never ships.

Most test methods run inside a transaction that is **rolled back** afterwards, so tests
cannot pollute each other and can run in any order.

### The one test that must not be transactional

`RefreshTokenReuseIntegrationTest` has no `@Transactional`, on purpose.

Reuse detection revokes the token family and then throws to fail the request. Those two
actions are in tension: the exception rolls back the transaction that performed the
revocation, unless the revocation commits in a transaction of its own
(`Propagation.REQUIRES_NEW`).

A test-managed transaction makes that impossible to see. Nothing commits and nothing rolls
back until the test ends, so the revoked rows are visible in the persistence context and
the assertion passes either way. **The test passes for the wrong reason.**

This is a genuinely useful lesson to be able to state: `@Transactional` on a test is a
convenience for isolation, but it changes the transactional behaviour of the code under
test. Anything whose correctness *depends* on commit or rollback semantics has to be tested
without it.

### Coverage

`mvn verify` produces a JaCoCo report at `target/site/jacoco/index.html`.
Current: **92.1% of instructions, 69.1% of branches.**

If asked about the branch figure: the uncovered branches are mostly defensive paths in
configuration classes and the generic exception handler. Coverage is a smoke detector, not
a goal — 100% coverage of trivial getters proves nothing, and a well-chosen 90% that
includes the security paths proves a lot.

---

## 8. Questions you will be asked, and how to answer

**"Walk me through the architecture."**
> Three layers — controller, service, repository — organised by feature rather than by
> layer, so everything about products sits in one package. Controllers only do HTTP:
> routing, validation, status codes. Services hold the business rules and own the
> transaction boundaries. Repositories are Spring Data interfaces with no logic. Entities
> never leave the service layer — controllers speak in DTOs.

**"Why DTOs? Why not just return the entity?"**
> Three reasons. It stops mass assignment — a client can't POST an `id` or a `createdBy`
> and overwrite fields. It stops accidental leaks — `passwordHash` can't appear in a
> response if the response type doesn't have that field. And it decouples: renaming a
> database column doesn't silently change my public API.

**"Why not an interface for every service?"**
> An interface with one implementation adds a file and indirection while hiding nothing.
> Spring proxies concrete classes fine and Mockito mocks them fine. I'd add an interface
> when there's a second implementation or a real seam worth defending — not by default.

**"How does JWT authentication work here?"**
> On login I verify credentials through Spring Security's `AuthenticationManager`, then
> issue two tokens. The access token is a JWT signed with HMAC-SHA256, valid 15 minutes,
> carrying the username and role. On each request `JwtAuthenticationFilter` reads the
> bearer header, verifies the signature and issuer, and populates the SecurityContext —
> no database hit on the hot path. The refresh token is separate.

**"Why is the refresh token not a JWT?"**
> Because it has to be revocable the moment it's used, and a JWT stays valid until it
> expires regardless of what the server wants. So it's an opaque 64-byte random string
> stored server-side — and stored as a SHA-256 hash, so a database leak can't be replayed.

**"What is refresh token rotation?"**
> Every refresh returns a new refresh token and revokes the one presented. If an
> already-rotated token shows up again, two parties hold it, which means it was stolen —
> so I revoke every token that user has and force a fresh login. It converts a silent
> permanent hijack into a loud one-shot failure. There's an integration test for exactly
> that sequence.

**"How do you handle errors?"**
> One `@RestControllerAdvice` maps every exception type to the same `ApiError` shape:
> timestamp, status, error, message, path, and field errors for validation. Security
> failures happen in the filter chain before the advice can see them, so there's a small
> writer class that emits the identical shape for 401 and 403. Unexpected exceptions are
> logged in full and returned as a bare "unexpected error" — stack traces and SQL are
> useful to an attacker and useless to a client.

**"How is pagination implemented?"**
> Spring Data `Pageable` on the controller with `@PageableDefault`, capped at 100 per page
> in config so nobody can request a million rows. I wrap the result in my own
> `PageResponse` rather than returning Spring's `Page` — serialising `Page` leaks
> framework internals into the API contract and its shape has changed between versions.

**"Where is async used, and why there?"**
> Product changes publish an application event. The listener is
> `@TransactionalEventListener(AFTER_COMMIT)` plus `@Async`, so the audit write happens
> after the transaction commits and off the request thread. That means a slow or failing
> audit sink can't roll back a good write or add latency for the client. The executor uses
> `CallerRunsPolicy`, so under overload it slows down rather than dropping audit records.

**"How would you scale this?"**
> It's already stateless — no sessions — so you can run N instances behind a load balancer
> with no sticky sessions. The database is the bottleneck first: read replicas for the
> `GET`s, then a cache in front of product reads. For search specifically, `LIKE '%x%'`
> can't use an index, so that's the first query I'd move to a FULLTEXT index or a search
> service.

**"Tell me about a bug you hit and how you found it."** *(Your strongest answer. Learn this one.)*
> Reuse detection looked correct and the tests were green, but when I ran it against a real
> MySQL instance the family revocation didn't stick. The replayed token was rejected, yet
> the *other* token in the family still worked.
>
> The cause: `rotate()` is `@Transactional`. On detecting reuse it revoked the whole family
> and then threw, to fail the request — and the throw rolled back the transaction that had
> just done the revoking. The security control was undoing itself. The rejection was real,
> but the revocation never reached the database.
>
> What made it worse is *why* my test missed it. The integration test was `@Transactional`
> too, so everything ran in one test-managed transaction that rolls back at the end. Inside
> it, the revoked rows were visible in the persistence context, so the assertion passed. The
> test was passing for the wrong reason.
>
> Two fixes. The revocation moved into its own bean with
> `@Transactional(propagation = REQUIRES_NEW)`, so it commits independently and survives the
> exception — its own bean because Spring's proxy doesn't intercept self-invocation, so
> calling a `REQUIRES_NEW` method on `this` would silently have run in the caller's
> transaction and changed nothing. And I wrote a **non-transactional** integration test that
> commits for real. I verified it fails against the old code with exactly the symptom I saw
> live — a 200 where a 401 belonged — before fixing it.

**"What's your testing strategy?"**
> A pyramid. Fast unit tests with Mockito for business rules, a `@WebMvcTest` slice for the
> web layer, and full `@SpringBootTest` integration tests for the paths where the pieces
> interacting *is* the risk — security rules, the auth flow, cascade deletes. Integration
> tests run on H2 executing the same Flyway migrations as production, so I'm testing the
> schema that actually ships.

**"Why MySQL over PostgreSQL?"** *(if asked)*
> Either would work here — nothing in this schema needs Postgres-specific features. The
> brief allowed both. The code is portable: Flyway owns the DDL and there's no vendor SQL
> in the application.

**"What happens if two people create the same product name at the same time?"**
> Good catch — the service-level `exists` check has a race window. It's mitigated but not
> eliminated. The proper fix is a unique constraint on `product_name` in the database and
> catching the constraint violation. I'd add that as the next change; right now the index
> exists but isn't unique.

---

## 9. Honest weaknesses and what comes next

Naming these yourself is a strength, not an admission. Every interviewer knows no project
is finished.

1. **The duplicate-name check has a race condition.** Two simultaneous creates could both
   pass the `exists` check. The fix is a `UNIQUE` constraint on `product.product_name` plus
   handling `DataIntegrityViolationException`. Currently the index is non-unique.
2. **No rate limiting on login.** Nothing stops an attacker trying thousands of passwords.
   BCrypt makes each attempt slow, but a bucket-based limiter or lockout after N failures
   is the real answer.
3. **Updates have no optimistic locking.** Two concurrent `PUT`s and the last write wins
   silently. A `@Version` column would turn that into a 409.
4. **`PUT` is really a partial update.** It only carries `productName`, so it behaves more
   like `PATCH`. With one editable field it doesn't bite, but it isn't strictly correct.
5. **The audit trail only goes to logs.** Fine for now; a real system would write to a
   table or publish to a broker. The event listener is deliberately the place to change.
6. **No refresh-token binding to a device or IP.** Rotation catches reuse *after* the fact;
   binding would make theft harder up front.

---

## 10. A five-minute live demo script

If asked to show it working:

```bash
# 1. Start everything — one command, no local Java or MySQL needed
docker compose up --build

# 2. Show the self-documenting API
open http://localhost:8080/swagger-ui.html

# 3. Log in as the seeded admin
TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@12345"}' | jq -r .accessToken)

# 4. Show that security actually blocks — no token
curl -i http://localhost:8080/api/v1/products          # → 401, standard error body

# 5. Create, read, update, delete
curl -i -X POST http://localhost:8080/api/v1/products \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"productName":"Mechanical Keyboard"}'           # → 201 + Location header

curl -s "http://localhost:8080/api/v1/products?page=0&size=10" \
  -H "Authorization: Bearer $TOKEN" | jq              # → paginated envelope

# 6. Show validation
curl -s -X POST http://localhost:8080/api/v1/products \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"productName":""}' | jq                        # → 400 with fieldErrors

# 7. Show role enforcement — register a plain USER and try to write
curl -s -X POST http://localhost:8080/api/v1/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"username":"bob","password":"Secret@12345"}'

BOB=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"bob","password":"Secret@12345"}' | jq -r .accessToken)

curl -i -X POST http://localhost:8080/api/v1/products \
  -H "Authorization: Bearer $BOB" -H 'Content-Type: application/json' \
  -d '{"productName":"Hacked"}'                        # → 403

# 8. The showpiece: refresh token rotation and reuse detection
R=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"bob","password":"Secret@12345"}' | jq -r .refreshToken)

curl -s -X POST http://localhost:8080/api/v1/auth/refresh \
  -H 'Content-Type: application/json' -d "{\"refreshToken\":\"$R\"}" | jq

# Replay the same token — this is the theft scenario
curl -s -X POST http://localhost:8080/api/v1/auth/refresh \
  -H 'Content-Type: application/json' -d "{\"refreshToken\":\"$R\"}" | jq
#   → 401 "Refresh token has already been used" — and every token for bob is now revoked

# 9. Show the tests and coverage
mvn verify && open target/site/jacoco/index.html
```

**Close with the honest bit.** Mention one item from section 9 — the race condition on
duplicate names is the best one. Volunteering a known limitation, with the fix, reads as
engineering judgement. Claiming a project has no weaknesses reads as not having looked.
