# FinFlow — Digital Banking Backend

FinFlow is a secure, scalable, and production-grade digital banking backend built with **Java 21**, **Spring Boot 3.4**, **Spring Security (JWT)**, **Spring Data JPA / Hibernate**, **MySQL 8**, and **Redis**.

It implements ACID-compliant financial transactions, pessimistic row locking (`SELECT ... FOR UPDATE`), deadlock-safe lock ordering, idempotency keys, Redis read-through caching with post-commit eviction, login rate limiting, and role-based access control (`CUSTOMER`, `ADMIN`).

---

## Key Features

- **Authentication & Authorization**:
  - Customer registration, login, JWT access tokens, rotating refresh tokens, and token-blacklisted logout.
  - BCrypt password hashing (`strength = 12`) and stateless Spring Security filter chain.
  - Role-based access control (`CUSTOMER` vs `ADMIN`) plus strict account ownership checks.
- **Bank Account Management**:
  - Automatic 14-digit unique account number generation (`40XXXXXXXXXXXX`).
  - Support for `SAVINGS` and `CURRENT` accounts with `ACTIVE`, `BLOCKED`, and `CLOSED` statuses.
- **Financial Transactions**:
  - Deposits, withdrawals (with sufficient-balance validation), and atomic inter-account transfers.
  - All monetary values use `BigDecimal(19, 4)` — never `float` or `double`.
  - Pessimistic locking (`SELECT ... FOR UPDATE`) with deterministic lexicographical lock ordering to prevent deadlocks and double spending.
  - Idempotency key support for duplicate request prevention.
- **Redis Integration**:
  - Read-through caching for account details and balance enquiries with configurable TTLs.
  - Post-commit cache eviction via `TransactionSynchronizationManager`.
  - Login brute-force rate limiting and JWT revocation blacklist.
  - MySQL 8 remains the sole authoritative source of truth for all transactions.
- **Observability & Developer Experience**:
  - OpenAPI / Swagger UI at `/swagger-ui.html`.
  - Structured financial audit logging (`com.finflow.audit`).
  - Docker & Docker Compose one-command startup (`docker compose up --build`).
  - Postman collection in [docs/FinFlow.postman_collection.json](docs/FinFlow.postman_collection.json).
  - Architecture & ER Diagram in [docs/architecture.md](docs/architecture.md).

---

## Project Structure

```text
src/main/java/com/finflow
├── config          # Security, Redis, OpenAPI, JPA Auditing, Admin bootstrap
├── controller      # REST endpoints (Auth, Account, Transaction, Admin)
├── dto             # Validated Request & Response DTOs
├── entity          # JPA entities (User, BankAccount, Transaction, Transfer, RefreshToken)
├── enums           # Domain enums (Role, AccountType, AccountStatus, TransactionType, ...)
├── exception       # Custom domain exceptions & @RestControllerAdvice handler
├── repository      # Spring Data JPA repositories with PESSIMISTIC_WRITE locks
├── security        # JWT service, filter, UserDetails, entry points
├── service         # Transactional business logic, Redis cache, rate limit, audit
├── util            # AccountNumberGenerator, ReferenceIdGenerator
└── validation      # Custom Bean Validation (@PositiveAmount, @ValidCurrency)
```

---

## Quick Start (Docker Compose)

1. Copy the environment template:
   ```powershell
   Copy-Item .env.example .env
   ```
2. Start MySQL 8, Redis 7, and the FinFlow backend:
   ```powershell
   docker compose up --build
   ```
3. Open Swagger UI:
   - `http://localhost:8080/swagger-ui.html`
   - Health check: `http://localhost:8080/actuator/health`

---

## Local Development Setup (Windows PowerShell)

### Prerequisites
- **Java 21** (`JAVA_HOME` pointing to JDK 21)
- **Maven 3.9+**
- **MySQL 8** and **Redis 7** (or run `docker compose up -d mysql redis`)

### Run Tests
The test suite uses an isolated `test` profile (H2 in MySQL compatibility mode) so all unit, integration, and concurrency tests run without external dependencies:
```powershell
mvn test
```

### Run Application Locally
```powershell
mvn spring-boot:run
```

---

## REST API Endpoints

### Authentication
| Method | Endpoint | Access | Description |
|---|---|---|---|
| `POST` | `/api/auth/register` | Public | Register a new customer |
| `POST` | `/api/auth/login` | Public | Authenticate & receive JWT + refresh token |
| `POST` | `/api/auth/refresh` | Public | Rotate refresh token & issue new access token |
| `POST` | `/api/auth/logout` | Authenticated | Revoke refresh tokens & blacklist access token |

### Bank Accounts
| Method | Endpoint | Access | Description |
|---|---|---|---|
| `POST` | `/api/accounts` | Customer / Admin | Create a new bank account |
| `GET` | `/api/accounts` | Customer / Admin | List accounts owned by caller |
| `GET` | `/api/accounts/{accountId}` | Owner / Admin | Get account details (Redis-cached) |
| `GET` | `/api/accounts/{accountId}/balance` | Owner / Admin | Get account balance (Redis-cached) |

### Transactions
| Method | Endpoint | Access | Description |
|---|---|---|---|
| `POST` | `/api/transactions/deposit` | Owner / Admin | Deposit funds into active account |
| `POST` | `/api/transactions/withdraw` | Owner / Admin | Withdraw funds with balance validation |
| `POST` | `/api/transactions/transfer` | Owner / Admin | Atomic inter-account transfer with idempotency key |
| `GET` | `/api/transactions/history` | Customer / Admin | Paginated transaction history (`accountId`, `type`, `status`) |
| `GET` | `/api/transactions/{transactionId}` | Owner / Admin | Get single transaction details |

### Administration
| Method | Endpoint | Access | Description |
|---|---|---|---|
| `GET` | `/api/admin/users` | `ADMIN` | List all registered users |
| `GET` | `/api/admin/accounts` | `ADMIN` | List all bank accounts |
| `PATCH` | `/api/admin/accounts/{accountId}/status` | `ADMIN` | Update account status (`ACTIVE`, `BLOCKED`, `CLOSED`) |

---

## Sample API Requests & Responses

### 1. Register Customer
`POST /api/auth/register`
```json
{
  "username": "alice",
  "email": "alice@finflow.local",
  "password": "StrongPass123!",
  "fullName": "Alice Johnson"
}
```
Response (`201 Created`):
```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
  "refreshToken": "f4c1a8c2-...",
  "tokenType": "Bearer",
  "expiresInSeconds": 900,
  "user": {
    "id": 2,
    "username": "alice",
    "email": "alice@finflow.local",
    "fullName": "Alice Johnson",
    "role": "CUSTOMER",
    "enabled": true
  }
}
```

### 2. Inter-Account Money Transfer
`POST /api/transactions/transfer`
```json
{
  "fromAccountNumber": "40123456789012",
  "toAccountNumber": "40987654321098",
  "amount": 250.00,
  "idempotencyKey": "trf-20261215-001",
  "description": "Invoice #1042"
}
```
Response (`200 OK`):
```json
{
  "transferReference": "TRF-20261215-A1B2C3D4E5F6",
  "idempotencyKey": "trf-20261215-001",
  "fromAccountNumber": "40123456789012",
  "toAccountNumber": "40987654321098",
  "amount": 250.00,
  "currency": "USD",
  "senderBalanceAfter": 750.0000,
  "status": "COMPLETED",
  "description": "Invoice #1042",
  "idempotentReplay": false,
  "timestamp": "2026-12-15T05:30:00Z"
}
```

> **Default Bootstrapped Admin** (for local/Docker testing, configurable via `.env`):
> Username: `admin` | Password: `Admin@12345`
