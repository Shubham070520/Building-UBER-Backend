# Uber Backend

A ride-hailing backend (Uber-style) built with **Spring Boot 3.3**, **PostgreSQL + PostGIS**, **Spring Security (JWT)** and the **Strategy design pattern**. Riders request rides, nearby drivers are matched, rides are started with an OTP, and payment is settled through a wallet or cash.

> The Spring Boot project lives in [`uber/`](uber). All paths below are relative to it.
> Diagrams are written in [Mermaid](https://mermaid.js.org/) and render natively on GitHub.

---

## Table of contents

1. [Tech stack](#1-tech-stack)
2. [High-level design](#2-high-level-design)
3. [Layered architecture & package layout](#3-layered-architecture--package-layout)
4. [Domain model (ER diagram)](#4-domain-model-er-diagram)
5. [Ride lifecycle (state machines)](#5-ride-lifecycle-state-machines)
6. [API reference](#6-api-reference)
7. [API flows (sequence diagrams)](#7-api-flows-sequence-diagrams)
8. [Security design](#8-security-design)
9. [Design patterns & business rules](#9-design-patterns--business-rules)
10. [Response & error format](#10-response--error-format)
11. [Configuration](#11-configuration)
12. [Running locally](#12-running-locally)
13. [Testing](#13-testing)
14. [CI/CD](#14-cicd)
15. [Known limitations / improvement backlog](#15-known-limitations--improvement-backlog)

---

## 1. Tech stack

| Concern | Technology |
|---|---|
| Language / runtime | Java 21 |
| Framework | Spring Boot 3.3.5 (Web, Data JPA, Security, Mail, Actuator, WebFlux `RestClient`) |
| Database | PostgreSQL with **PostGIS** (geospatial columns via `hibernate-spatial` 6.6.3) |
| Auth | Stateless JWT (jjwt 0.12.6) — access + refresh tokens |
| Mapping | ModelMapper 3.2.0 (entity ⇄ DTO) |
| Routing / distance | [OSRM public API](https://router.project-osrm.org) |
| Email | Spring Mail (Gmail SMTP) |
| API docs | springdoc-openapi (Swagger UI) 2.2.0 |
| Testing | JUnit 5, Spring Security Test, Testcontainers (PostgreSQL) |
| Build / CI | Maven wrapper, AWS CodeBuild (`buildspec.yml`) |

---

## 2. High-level design

```mermaid
flowchart LR
    RA["Rider app / client"]
    DA["Driver app / client"]
    AD["Admin"]

    subgraph BE["Uber Backend (Spring Boot, port 9090)"]
        direction TB
        SEC["Security filter chain<br/>JwtAuthFilter (stateless)"]
        CTRL["Controllers<br/>/auth · /riders · /drivers"]
        SVC["Services<br/>Auth · Rider · Driver · Ride · RideRequest<br/>Payment · Wallet · Rating · Distance · Email"]
        STRAT["Strategies<br/>driver matching · fare calculation · payment"]
        REPO["Spring Data JPA repositories"]
        ADV["Advices<br/>GlobalResponseHandler · GlobalExceptionHandler"]
        SEC --> CTRL --> SVC
        SVC --> STRAT
        SVC --> REPO
        CTRL -.-> ADV
    end

    DB[("PostgreSQL + PostGIS")]
    OSRM["OSRM routing API"]
    SMTP["SMTP (Gmail)"]

    RA --> SEC
    DA --> SEC
    AD --> SEC
    REPO --> DB
    STRAT -- "distance (km)" --> OSRM
    SVC -- "emails" --> SMTP
```

**Request path:** every request passes through `JwtAuthFilter`, which validates the `Authorization: Bearer <accessToken>` header and loads the user into the `SecurityContext`. Role checks are enforced with `@Secured` on controllers. Services contain the business logic, strategies hold the swappable algorithms, and repositories talk to PostgreSQL. All successful responses are wrapped in a common `ApiResponse` envelope and all errors are normalised by `GlobalExceptionHandler`.

---

## 3. Layered architecture & package layout

Base package: `com.shubh.uber.backend.project.uber`

```mermaid
flowchart TB
    subgraph Web
        C["controllers<br/>AuthController · RiderController · DriverController"]
        A["advices<br/>ApiResponse · ApiError<br/>GlobalExceptionHandler · GlobalResponseHandler"]
        S["security<br/>JWTService · JwtAuthFilter"]
        CF["configs<br/>WebSecurityConfig · SecurityConfig · MapperConfig"]
    end
    subgraph Business
        SV["services (interfaces)"]
        SI["services.Implementations"]
        ST["strategies + strategies.implementations"]
    end
    subgraph Persistence
        R["repositories"]
        E["entities + entities.enums"]
    end
    D["dto"]
    U["utils.GeometryUtil"]
    X["exceptions<br/>ResourceNotFoundException · RuntimeConflictException"]

    C --> SV
    C --> D
    SV --> SI
    SI --> ST
    SI --> R
    ST --> R
    R --> E
    SI --> D
    SI --> X
```

| Package | Responsibility |
|---|---|
| `controllers` | REST endpoints and role-based access (`@Secured`) |
| `services` / `services.Implementations` | Business logic (one interface + one implementation each) |
| `strategies` / `strategies.implementations` | Strategy pattern: driver matching, fare calculation, payment |
| `entities` / `entities.enums` | JPA entities and enums |
| `repositories` | Spring Data JPA repositories (incl. native PostGIS queries) |
| `dto` | Request/response objects (entities are never exposed directly) |
| `security` | JWT creation/validation and the authentication filter |
| `configs` | Security filter chain, authentication manager/encoder, ModelMapper |
| `advices` | Uniform response wrapping and global exception handling |
| `exceptions` | Domain exceptions mapped to HTTP codes |
| `utils` | Geometry helpers (DTO point ⇄ JTS `Point`, SRID 4326) |

---

## 4. Domain model (ER diagram)

```mermaid
erDiagram
    APP_USER ||--o| RIDER : "is"
    APP_USER ||--o| DRIVER : "is (after onboarding)"
    APP_USER ||--|| WALLET : owns
    RIDER ||--o{ RIDE_REQUEST : creates
    RIDER ||--o{ RIDE : takes
    DRIVER ||--o{ RIDE : drives
    RIDE_REQUEST ||--o| RIDE : "accepted as"
    RIDE ||--o| PAYMENT : "settled by"
    RIDE ||--o| RATING : "rated in"
    WALLET ||--o{ WALLET_TRANSACTION : records
    RIDE ||--o{ WALLET_TRANSACTION : "caused by"

    APP_USER {
        long id PK
        string name
        string email UK
        string password "BCrypt hash"
        set roles "ADMIN | DRIVER | RIDER"
    }
    RIDER {
        long id PK
        long user_id FK
        double rating
    }
    DRIVER {
        long id PK
        long user_id FK
        double rating
        boolean available
        string vehicleId
        point currentLocation "PostGIS Point 4326"
    }
    RIDE_REQUEST {
        long id PK
        point pickupLocation
        point dropOffLocation
        datetime requestedTime
        long rider_id FK
        enum paymentMethod "CASH | WALLET"
        enum rideRequestStatus "PENDING | CONFIRMED | CANCELLED"
        double fare
    }
    RIDE {
        long id PK
        point pickupLocation
        point dropOffLocation
        datetime createdTime
        long rider_id FK
        long driver_id FK
        enum paymentMethod
        enum rideStatus "CONFIRMED | ONGOING | ENDED | CANCELLED"
        double fare
        string otp "4 digits"
        datetime startedAt
        datetime endedAt
    }
    PAYMENT {
        long id PK
        long ride_id FK
        enum paymentMethod
        double amount
        enum paymentStatus "PENDING | CONFIRMED | REFUNDED"
        datetime paymentTime
    }
    RATING {
        long id PK
        long ride_id FK
        long rider_id FK
        long driver_id FK
        int driverRating
        int riderRating
    }
    WALLET {
        long id PK
        long user_id FK
        double balance
    }
    WALLET_TRANSACTION {
        long id PK
        long wallet_id FK
        long ride_id FK
        double amount
        enum transactionType "CREDIT | DEBIT"
        enum transactionMethod "BANKING | RIDE"
        string transactionId
        datetime timeStamp
    }
```

Indexes are declared on `app_user.email`, `driver.vehicleId`, `ride(rider_id, driver_id)`, `ride_request.rider_id`, `rating(rider_id, driver_id)` and `wallet_transaction(wallet_id, ride_id)`.

---

## 5. Ride lifecycle (state machines)

### Ride request

```mermaid
stateDiagram-v2
    [*] --> PENDING : rider calls requestRide
    PENDING --> CONFIRMED : driver calls acceptRide
    PENDING --> CANCELLED
    CONFIRMED --> [*]
    CANCELLED --> [*]
```

### Ride

```mermaid
stateDiagram-v2
    [*] --> CONFIRMED : driver accepts (OTP generated, driver.available = false)
    CONFIRMED --> ONGOING : driver startRide with correct OTP
    CONFIRMED --> CANCELLED : rider or driver cancelRide (driver.available = true)
    ONGOING --> ENDED : driver endRide (payment processed, driver.available = true)
    ENDED --> [*] : both parties may rate once
    CANCELLED --> [*]
```

### Payment

```mermaid
stateDiagram-v2
    [*] --> PENDING : created on startRide
    PENDING --> CONFIRMED : processed on endRide
    CONFIRMED --> REFUNDED
```

---

## 6. API reference

Base URL: `http://localhost:9090`. Interactive docs are available at `/swagger-ui/index.html` (springdoc) and health at `/actuator/health`.

All routes except `/auth/**` require `Authorization: Bearer <accessToken>`.

### Auth — `/auth` (public, except onboarding)

| Method | Path | Role | Body | Description |
|---|---|---|---|---|
| POST | `/auth/signup` | public | `SignupDto {name, email, password}` | Registers a user as **RIDER**, creates the Rider profile and a Wallet. `201` |
| POST | `/auth/login` | public | `LoginRequestDto {email, password}` | Returns `{accessToken}` in the body and sets the refresh token in an HttpOnly cookie |
| POST | `/auth/refresh` | public | – (cookie) | Issues a new access token from the refresh-token cookie |
| POST | `/auth/onBoardNewDriver/{userId}` | `ADMIN` | `OnboardDriverDto {vehicleId}` | Adds the `DRIVER` role and creates a Driver profile. `201` |

### Rider — `/riders` (role `RIDER`)

| Method | Path | Body / params | Description |
|---|---|---|---|
| POST | `/riders/requestRide` | `RideRequestDto {pickupLocation, dropOffLocation, paymentMethod}` | Calculates the fare, saves a `PENDING` ride request and finds nearby drivers |
| POST | `/riders/cancelRide/{rideId}` | – | Cancels a `CONFIRMED` ride and frees the driver |
| POST | `/riders/rateDriver` | `RatingDto {rideId, rating}` | Rates the driver of an `ENDED` ride (once) |
| GET | `/riders/getMyProfile` | – | Current rider profile |
| GET | `/riders/getMyRides` | `pageOffset=0`, `pageSize=10` | Paginated ride history, newest first |

### Driver — `/drivers` (role `DRIVER`)

| Method | Path | Body / params | Description |
|---|---|---|---|
| POST | `/drivers/acceptRide/{rideRequestId}` | – | Accepts a `PENDING` request → creates a `CONFIRMED` ride with an OTP |
| POST | `/drivers/startRide/{rideId}` | `RideStartDto {otp}` | Starts the ride if the OTP matches → `ONGOING`; creates Payment and Rating rows |
| POST | `/drivers/endRide/{rideId}` | – | Ends an `ONGOING` ride, frees the driver, settles payment |
| POST | `/drivers/cancelRide/{rideId}` | – | Cancels a `CONFIRMED` ride |
| POST | `/drivers/rateRider` | `RatingDto {rideId, rating}` | Rates the rider of an `ENDED` ride (once) |
| GET | `/drivers/getMyProfile` | – | Current driver profile |
| GET | `/drivers/getMyRides` | `pageOffset=0`, `pageSize=10` | Paginated ride history, newest first |

### Example payloads

```jsonc
// POST /riders/requestRide
{
  "pickupLocation":  { "type": "Point", "coordinates": [77.2090, 28.6139] },   // [longitude, latitude]
  "dropOffLocation": { "type": "Point", "coordinates": [77.2295, 28.6129] },
  "paymentMethod": "WALLET"                                                   // or "CASH"
}

// Successful response (wrapped by GlobalResponseHandler)
{
  "timeStamp": "2025-01-01T10:15:30",
  "data": { "id": 1, "fare": 25.4, "rideRequestStatus": "PENDING", "...": "..." },
  "error": null
}
```

---

## 7. API flows (sequence diagrams)

### 7.1 Signup → login → authenticated call → refresh

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant AC as AuthController
    participant AS as AuthService
    participant DB as PostgreSQL
    participant J as JWTService
    participant F as JwtAuthFilter

    U->>AC: POST /auth/signup {name, email, password}
    AC->>AS: signup()
    AS->>DB: findByEmail (409 if it exists)
    AS->>DB: save User (role RIDER, BCrypt password)
    AS->>DB: create Rider (rating 0) + Wallet (balance 0)
    AC-->>U: 201 UserDto

    U->>AC: POST /auth/login {email, password}
    AC->>AS: login()
    AS->>AS: AuthenticationManager.authenticate
    AS->>J: generateAccessToken (10 min) and generateRefreshToken (about 180 days)
    AC-->>U: 200 {accessToken} + Set-Cookie (HttpOnly refresh token)

    U->>F: GET /riders/getMyProfile (Bearer accessToken)
    F->>J: getUserIdFromToken
    F->>DB: load User, set SecurityContext
    F-->>U: request continues to the controller

    U->>AC: POST /auth/refresh (cookie)
    AC->>AS: refreshToken()
    AS->>J: generateAccessToken
    AC-->>U: 200 {new accessToken}
```

### 7.2 Driver onboarding (admin)

```mermaid
sequenceDiagram
    autonumber
    actor A as Admin
    participant AC as AuthController
    participant AS as AuthServiceImpl
    participant DB as PostgreSQL

    A->>AC: POST /auth/onBoardNewDriver/{userId} {vehicleId}
    Note over AC: @Secured ROLE_ADMIN
    AC->>AS: onboardNewDriver(userId, vehicleId)
    AS->>DB: find User (404 if missing)
    AS->>AS: 409 if the user is already a DRIVER
    AS->>DB: add DRIVER role to user
    AS->>DB: save Driver (rating 0, available true, vehicleId)
    AC-->>A: 201 DriverDto
```

### 7.3 Requesting a ride (fare + driver matching)

```mermaid
sequenceDiagram
    autonumber
    actor R as Rider
    participant RC as RiderController
    participant RS as RiderServiceImpl
    participant SM as RideStrategyManager
    participant FS as FareStrategy
    participant DS as DistanceServiceOSRM
    participant OSRM as OSRM API
    participant MS as DriverMatchingStrategy
    participant DB as PostgreSQL/PostGIS

    R->>RC: POST /riders/requestRide
    RC->>RS: requestRide(dto)
    RS->>RS: getCurrentRider() from SecurityContext
    RS->>SM: rideFareCalculationStrategy()
    alt 18:00 to 21:00 server time
        SM-->>RS: SurgePricing (x2)
    else otherwise
        SM-->>RS: DefaultFare
    end
    RS->>FS: calculateFare(request)
    FS->>DS: calculateDistance(pickup, dropOff)
    DS->>OSRM: GET /route/v1/driving/lon,lat;lon,lat
    OSRM-->>DS: distance in metres
    DS-->>FS: km
    FS-->>RS: fare = km x 10 (x 2 on surge)
    RS->>DB: save RideRequest (PENDING)
    RS->>SM: driverMatchingStrategy(rider.rating)
    alt rider rating >= 4.8
        SM-->>RS: HighestRated (top 10 by rating within 15 km)
    else otherwise
        SM-->>RS: Nearest (10 closest within 10 km)
    end
    RS->>MS: findMatchingDriver(request)
    MS->>DB: native PostGIS query (ST_DWithin / ST_Distance)
    RC-->>R: 200 RideRequestDto (PENDING, fare)
```

### 7.4 Full ride lifecycle (accept → start → end → pay → rate)

```mermaid
sequenceDiagram
    autonumber
    actor D as Driver
    actor R as Rider
    participant DC as DriverController
    participant DS as DriverServiceImpl
    participant RS as RideServiceImpl
    participant PS as PaymentServiceImpl
    participant PM as PaymentStrategyManager
    participant W as WalletService
    participant RT as RatingServiceImpl
    participant DB as PostgreSQL

    D->>DC: POST /drivers/acceptRide/{rideRequestId}
    DC->>DS: acceptRide()
    DS->>DB: request must be PENDING, driver must be available
    DS->>DB: driver.available = false
    DS->>RS: createNewRide(request, driver)
    RS->>DB: request to CONFIRMED, save Ride (CONFIRMED, 4-digit OTP)
    DC-->>D: RideDto (includes otp)
    Note over D,R: Rider shares the OTP with the driver at pickup

    D->>DC: POST /drivers/startRide/{id} {otp}
    DC->>DS: startRide()
    DS->>DS: driver owns ride, status is CONFIRMED, OTP matches
    DS->>DB: ride ONGOING, startedAt = now
    DS->>PS: createNewPayment(ride) (PENDING)
    DS->>RT: createNewRating(ride)
    DC-->>D: RideDto

    D->>DC: POST /drivers/endRide/{rideId}
    DC->>DS: endRide()
    DS->>DB: ride ENDED, endedAt = now, driver.available = true
    DS->>PS: processPayment(ride)
    PS->>PM: paymentStrategy(paymentMethod)
    alt WALLET
        PM->>W: debit rider wallet (full fare)
        PM->>W: credit driver wallet (70% of fare)
    else CASH
        PM->>W: debit driver wallet (30% commission)
    end
    PS->>DB: payment CONFIRMED
    DC-->>D: RideDto

    R->>DC: POST /riders/rateDriver {rideId, rating}
    D->>DC: POST /drivers/rateRider {rideId, rating}
    Note over RT: each side can rate once (409 otherwise).<br/>Average of all ratings is stored on the profile
```

### 7.5 Cancellation

```mermaid
sequenceDiagram
    autonumber
    actor X as Rider or Driver
    participant C as Controller
    participant S as Rider/DriverService
    participant RS as RideService
    participant DB as PostgreSQL

    X->>C: POST /riders|drivers/cancelRide/{rideId}
    C->>S: cancelRide(rideId)
    S->>RS: getRideById (404 if missing)
    S->>S: caller must own the ride
    S->>S: ride must be CONFIRMED
    S->>RS: updateRideStatus(CANCELLED)
    S->>DB: driver.available = true
    C-->>X: RideDto (CANCELLED)
```

---

## 8. Security design

```mermaid
flowchart LR
    REQ["HTTP request"] --> PUB{"path matches /auth/**?"}
    PUB -- yes --> OPEN["permitAll"]
    PUB -- no --> HDR{"Authorization: Bearer ...?"}
    HDR -- no --> DENY["401 / 403"]
    HDR -- yes --> VAL["JWTService validates signature and expiry"]
    VAL -- invalid --> EX["HandlerExceptionResolver to 401 (JwtException)"]
    VAL -- ok --> LOAD["load User, set SecurityContext"]
    LOAD --> ROLE{"@Secured role matches?"}
    ROLE -- no --> F403["403 Forbidden"]
    ROLE -- yes --> CTRL["Controller"]
```

- **Stateless** sessions, CSRF disabled (token-based API).
- **Access token:** 10 minutes. Claims: `sub` = user id, `email`, `roles`. **Refresh token:** about 180 days, `sub` only. Both are HMAC-signed with `jwt.secretKey`.
- **Roles:** `RIDER` (default at signup), `DRIVER` (granted by an admin through onboarding), `ADMIN`. Authorities are `ROLE_<name>`; method security is enabled with `@EnableMethodSecurity(securedEnabled = true)`.
- Passwords are stored as BCrypt hashes.
- Exceptions thrown inside the filter are delegated to `handlerExceptionResolver`, so JWT errors still return the standard `ApiResponse` error body.

---

## 9. Design patterns & business rules

### Strategy pattern

```mermaid
classDiagram
    class RideStrategyManager {
        +driverMatchingStrategy(riderRating) DriverMatchingStrategy
        +rideFareCalculationStrategy() RideFareCalculationStrategy
    }
    class DriverMatchingStrategy {
        <<interface>>
        +findMatchingDriver(RideRequest) List~Driver~
    }
    class RideFareCalculationStrategy {
        <<interface>>
        +calculateFare(RideRequest) double
    }
    class PaymentStrategyManager {
        +paymentStrategy(PaymentMethod) PaymentStrategy
    }
    class PaymentStrategy {
        <<interface>>
        +processPayment(Payment)
    }
    DriverMatchingStrategy <|.. DriverMatchingNearestDriverStrategy
    DriverMatchingStrategy <|.. DriverMatchingHighestRatedDriverStrategy
    RideFareCalculationStrategy <|.. RideFareDefaultFareCalculationStrategy
    RideFareCalculationStrategy <|.. RiderFareSurgePricingFareCalculationStrategy
    PaymentStrategy <|.. WalletPaymentStrategy
    PaymentStrategy <|.. CashPaymentStrategy
    RideStrategyManager --> DriverMatchingStrategy
    RideStrategyManager --> RideFareCalculationStrategy
    PaymentStrategyManager --> PaymentStrategy
```

| Decision | Rule |
|---|---|
| Driver matching | Rider rating **>= 4.8** → highest-rated drivers (top 10, within 15 km). Otherwise → nearest drivers (10 closest, within 10 km). Only `available = true` drivers. |
| Fare | `distance_km x 10`. Between **18:00 and 21:00** (server time) the **surge factor x2** applies. Distance comes from OSRM. |
| Wallet payment | Rider wallet is debited the full fare; driver wallet is credited **70%**. |
| Cash payment | Driver wallet is debited the **30% platform commission**. |
| OTP | 4 digits (`0000`–`9999`), generated when the driver accepts, verified at start. |
| Ratings | One rating per side per ride; the profile rating is the average of all ratings received. |
| Driver availability | `false` after accepting a ride; back to `true` on cancel or end. |

### Other patterns

- **DTO + ModelMapper** — entities are never returned from controllers.
- **Controller advice** — `GlobalResponseHandler` (response envelope) and `GlobalExceptionHandler` (error mapping).
- **Spring Data repositories** with native PostGIS queries for geospatial search.

---

## 10. Response & error format

Every response is wrapped by `GlobalResponseHandler` (Swagger `/v3/api-docs` and `/actuator` are excluded):

```json
{ "timeStamp": "2025-01-01T10:15:30", "data": { }, "error": null }
```

| Exception | HTTP status |
|---|---|
| `ResourceNotFoundException` | 404 |
| `RuntimeConflictException` (duplicate email, already rated, already a driver) | 409 |
| `AuthenticationException`, `JwtException` | 401 |
| `AccessDeniedException` | 403 |
| `MethodArgumentNotValidException` | 400 (with `subErrors`) |
| any other `Exception` (including the plain `RuntimeException`s thrown for invalid ride state or OTP) | 500 |

```json
{ "timeStamp": "...", "data": null,
  "error": { "status": "NOT_FOUND", "message": "Ride not found with id: 42", "subErrors": null } }
```

---

## 11. Configuration

`uber/src/main/resources/`

| File | Purpose |
|---|---|
| `application.properties` | Base config: port `9090`, datasource, JPA (`ddl-auto=create`, SQL logging, UTC), SMTP, `jwt.secretKey` |
| `application-dev.properties` | Dev profile (reads DB settings and JWT secret from environment variables) |
| `application-prod.properties` | Prod profile (local-style datasource, `data.sql` seeding) |
| `data.sql` | Seed data: users, riders and drivers with PostGIS locations |

Environment variables used by the environment-driven profile: `DB_HOST_URL`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET_KEY`.

> **Do not commit real secrets.** DB password, SMTP app-password and the JWT key should come from environment variables or a secret manager (see [limitations](#15-known-limitations--improvement-backlog)).

---

## 12. Running locally

**Prerequisites:** JDK 21, PostgreSQL with the PostGIS extension, Docker (only for the Testcontainers tests).

```powershell
# 1. Create the database and enable PostGIS
psql -U postgres -c "CREATE EXTENSION IF NOT EXISTS postgis;"

# 2. Set the DB credentials, mail account and jwt.secretKey in application.properties (or use env vars)

# 3. Run the app
cd uber
.\mvnw.cmd spring-boot:run
```

Then open `http://localhost:9090/swagger-ui/index.html` (Swagger UI and `/v3/api-docs` are public; every other route except `/auth/**` needs a token).

**Seeded demo data:** start with `--spring.profiles.active=prod` to load `data.sql` into a fresh schema. Every seeded user logs in with the password `password`. User 1 (`aarav@gmail.com`) is the ADMIN and a rider; users 2–40 are riders and drivers around Delhi. Every seeded user has a wallet. Because this profile seeds a known admin password, don't deploy it anywhere public.

**Typical manual test flow**

1. `POST /auth/signup` → create a rider.
2. `POST /auth/login` → copy the `accessToken`.
3. Promote a user to driver with an admin token: `POST /auth/onBoardNewDriver/{userId}`.
4. Rider: `POST /riders/requestRide`.
5. Driver: `acceptRide` → `startRide` (OTP from the ride) → `endRide`.
6. Both: rate each other.

---

## 13. Testing

```powershell
cd uber
.\mvnw.cmd test
```

| Test | Scope |
|---|---|
| `UberApplicationTests` | Spring context loads |
| `TestContainerConfiguration` | PostgreSQL Testcontainer for integration tests |
| `AuthControllerTest` | Auth controller behaviour |
| `AuthServiceImplTest` | Auth service logic |
| `RatingServiceImplTest` | Rating averages skip rides that are not rated yet |
| `RiderServiceImplTest` | Wallet rides are refused when the balance can't cover the fare |
| `DriverRepositoryTest` | Driver matching respects the 10 km / 15 km radius (PostGIS Testcontainer) |
| `SwaggerAccessTest` | Swagger UI and API docs are public, rider routes still need a token |

The Spring context tests start a PostGIS Testcontainer, so Docker must be running. Testcontainers 1.19.x speaks Docker API 1.32, which Docker Engine 25+ refuses; on a newer Docker, put `api.version=1.44` in `~/.docker-java.properties` or upgrade Testcontainers.

---

## 14. CI/CD

`buildspec.yml` (AWS CodeBuild): Java Corretto 21 → Docker Hub login (`DOCKER_USERNAME` / `DOCKER_PASSWORD` env vars) → `cd uber && mvn -B package` → publishes `uber/target/*.jar`. The tests use Testcontainers, so the CodeBuild project needs privileged mode (Docker) enabled as the build artifact, with the Maven cache enabled.

```mermaid
flowchart LR
    G["Git push"] --> CB["AWS CodeBuild"]
    CB --> I["install: Corretto 21"] --> P["pre_build: docker login"] --> B["build: mvn package (+tests)"] --> A["artifact: target/*.jar"]
```

---

## 15. Known limitations / improvement backlog

Observed while documenting the code — useful next steps (the refresh-cookie name mismatch and the `startRide` path variable were found here and have since been fixed):

1. **Matched drivers are never notified.** `requestRide` computes the list of matching drivers but does not use it (no push or email), so drivers cannot discover requests.
2. **Secrets in properties files.** DB password, SMTP app-password and the JWT secret are in committed config; move them to env vars or a secret manager and rotate them.
3. **`ddl-auto=create`** drops and recreates the schema on every start — use `update`/Flyway outside local development.
4. **Plain `RuntimeException`s** for invalid ride state or OTP surface as `500`; dedicated exceptions mapped to 400/409 would be clearer.
5. **No driver location updates.** `Driver.currentLocation` is only seeded from `data.sql`; there is no endpoint to update it.
6. **`EmailSenderServiceImpl`** sends the bulk email's `To:` line to a hard-coded address; and no flow calls the email service yet.
7. **Surge window uses server-local time** (18:00–21:00) and `Random` for OTPs (`SecureRandom` is preferable).
8. **Wallet balance updates** are not guarded against negative balance or concurrent updates (no optimistic lock); `withdrawAllMyMoneyFromWallet` is an empty stub.
9. **Request validation** is absent on DTOs (no `@Valid` / constraints), although a validation error handler exists.
