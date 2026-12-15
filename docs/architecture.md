# FinFlow System Architecture

## 1. High-Level Architecture

FinFlow follows a strict layered architecture (`Controller -> Service -> Repository -> Database`) with stateless JWT authentication, pessimistic database locking for financial integrity, and Redis caching for high-throughput read operations.

```mermaid
flowchart LR
    Client["Client / Postman / Swagger UI"] -->|"HTTPS / REST + JWT"| SecFilter["JwtAuthenticationFilter"]
    SecFilter -->|"Token Blacklist Check"| Redis[("Redis 7\nCache, Rate Limit, Blacklist")]
    SecFilter --> Controllers["REST Controllers\nAuth / Account / Transaction / Admin"]
    Controllers --> Services["Service Layer\n@Transactional + Business Rules"]
    Services -->|"Read Cache / Evict After Commit"| Redis
    Services -->|"SELECT ... FOR UPDATE (ACID)"| MySQL[("MySQL 8\nAuthoritative Ledger")]
    Services -->|"Structured Events"| Audit["Audit Logger"]
```

## 2. Database Entity-Relationship Diagram

```mermaid
erDiagram
    USERS ||--o{ BANK_ACCOUNTS : owns
    USERS ||--o{ REFRESH_TOKENS : holds
    BANK_ACCOUNTS ||--o{ TRANSACTIONS : records
    BANK_ACCOUNTS ||--o{ TRANSFERS : sends
    BANK_ACCOUNTS ||--o{ TRANSFERS : receives
    TRANSFERS ||--o{ TRANSACTIONS : generates

    USERS {
        bigint id PK
        varchar username UK
        varchar email UK
        varchar password
        varchar full_name
        varchar role
        boolean enabled
        timestamp created_at
        timestamp updated_at
    }

    BANK_ACCOUNTS {
        bigint id PK
        varchar account_number UK
        bigint user_id FK
        varchar account_type
        varchar status
        decimal balance
        varchar currency
        bigint version
        timestamp created_at
        timestamp updated_at
    }

    TRANSFERS {
        bigint id PK
        varchar transfer_reference UK
        varchar idempotency_key UK
        bigint from_account_id FK
        bigint to_account_id FK
        decimal amount
        varchar status
        varchar description
        varchar failure_reason
        timestamp created_at
        timestamp updated_at
    }

    TRANSACTIONS {
        bigint id PK
        varchar reference_id UK
        bigint account_id FK
        varchar type
        decimal amount
        decimal balance_after
        varchar status
        varchar description
        varchar idempotency_key
        bigint transfer_id FK
        timestamp created_at
        timestamp updated_at
    }

    REFRESH_TOKENS {
        bigint id PK
        varchar token UK
        bigint user_id FK
        timestamp expiry_date
        boolean revoked
        timestamp created_at
        timestamp updated_at
    }
```

## 3. Concurrency & Consistency Design

1. **Authoritative Source of Truth**: MySQL 8 is always the authoritative ledger. Redis is strictly a read-through cache for account details and balances.
2. **Pessimistic Locking (`SELECT ... FOR UPDATE`)**: Deposits, withdrawals, and transfers acquire row-level write locks in MySQL before reading or mutating balances.
3. **Deadlock Prevention**: Inter-account transfers sort `fromAccountNumber` and `toAccountNumber` lexicographically before acquiring `FOR UPDATE` locks, eliminating circular wait deadlocks when concurrent transfers occur in opposite directions.
4. **Idempotency Keys**: Transfers require an `idempotencyKey`. Replaying the same key with the same payload returns the original completed receipt (`idempotentReplay: true`) without re-debiting; reusing a key with different parameters returns `409 Conflict`.
5. **Post-Commit Cache Eviction**: `TransactionSynchronizationManager` evicts Redis keys only after the MySQL transaction commits, preventing stale reads during in-flight transactions.
