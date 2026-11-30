# CloudForge Architecture

## Architecture Style

CloudForge uses a modular monolith Control Plane with
independently deployed Node Agents.

## Implemented Components

### Common Module

- Shared Java library.
- NodeStatus enum.
- Status-based scheduling eligibility.

### Control Plane

- Spring Boot 3.5.16.
- Java 21.
- Embedded Tomcat HTTP server.
- Package-by-feature architecture.
- YAML-based externalized configuration.
- Graceful application shutdown.
- Custom health endpoint.
- Spring Boot Actuator health endpoint.
- PostgreSQL persistent storage infrastructure.
- Spring Data JPA and Hibernate.
- HikariCP connection pooling.
- Flyway schema management infrastructure.

## Planned Components

- Node registration and heartbeat management.
- Authentication and enrollment.
- Application database schema, entities and repositories.
- Durable command management.
- Workload scheduling.
- Container orchestration.
- Gateway and message broker.

## Communication

Node Agents will communicate with the Control Plane
using REST APIs and agent-initiated polling.

The planned reporting model uses lightweight heartbeats,
separate workload status updates and periodic full
inventory reconciliation.

## Current Limitations

The Control Plane currently provides health endpoints only.
Database infrastructure is operational. Application schema and agent communication are pending.

## PostgreSQL Persistence Architecture - D1.07

Status: Implemented and locally verified.

The Control Plane communicates with PostgreSQL through
Spring Data JPA, Hibernate, HikariCP and the PostgreSQL
JDBC driver.

### Persistence Stack

    Control Plane
        |
    Service Layer (planned)
        |
    Repository Layer (planned)
        |
    Spring Data JPA
        |
    Hibernate ORM
        |
    HikariCP
        |
    PostgreSQL JDBC Driver
        |
    PostgreSQL 17
        |
    Persistent Docker Volume

### Local Infrastructure

- Control Plane runs natively on Windows using Java 21.
- PostgreSQL runs inside Docker Engine on Ubuntu WSL2.
- Control Plane HTTP endpoint: 127.0.0.1:8080.
- PostgreSQL JDBC endpoint: 127.0.0.1:5433.
- Database container: cloudforge-postgres.
- Persistent volume: cloudforge_postgres_data.
- Development database: cloudforge.
- Automated test database: cloudforge_test.

### Schema Management

Flyway manages database schema evolution.

Hibernate validates entity mappings against the schema
instead of automatically modifying database tables.

Application schema migrations, entities and repositories
will be implemented in D1.08.

### Time Management

The application JVM and Maven test JVM use UTC.

This ensures consistent internal timestamp handling
across the Control Plane, database and future Node Agents.

### Automated Verification

Eight automated tests currently pass locally:

- Three health endpoint tests.
- Five PostgreSQL integration tests.

GitHub Actions has been configured with an ephemeral
PostgreSQL service container.

Remote CI verification passed on 2026-11-27.

### Current Infrastructure Limitations

- Local development and testing share one database server.
- Database roles are not yet restricted to least privilege.
- Database backups and recovery are not implemented.
- High availability and replication are not implemented.

See DATABASE_DESIGN.md for additional details.

## Core Persistence Architecture - D1.08

Status: Implemented and locally verified.
Verification date: 2026-11-28.

### Persistence Components

The Control Plane implements four core JPA entities:

| Entity | Responsibility |
|---|---|
| Node | Node identity, capacity, lifecycle and latest heartbeat state |
| NodeMetric | Historical resource utilization samples |
| EnrollmentToken | Single-use node enrollment authorization |
| NodeCredential | Revocable node authentication credentials |

### Repository Layer

| Repository | Custom methods |
|---|---:|
| NodeRepository | 9 |
| NodeMetricRepository | 8 |
| EnrollmentTokenRepository | 10 |
| NodeCredentialRepository | 12 |
| Total | 39 |

Repositories use Spring Data JPA with Hibernate.

The persistence layer supports derived queries, JPQL,
native PostgreSQL queries, pagination, pessimistic
locking and conditional bulk updates.

### Persistence Flow

```mermaid
flowchart TD
    S[Business Services - Planned]
    S --> NR[NodeRepository]
    S --> MR[NodeMetricRepository]
    S --> TR[EnrollmentTokenRepository]
    S --> CR[NodeCredentialRepository]

    NR --> JPA[Spring Data JPA and Hibernate]
    MR --> JPA
    TR --> JPA
    CR --> JPA

    JPA --> H[HikariCP]
    H --> PG[(PostgreSQL)]
    F[Flyway] --> PG
```

### Concurrency Control

- Node entities use optimistic versioning.
- Pessimistic write locks protect enrollment token consumption.
- Credential rotation locks the node before its credential.
- Credential revocation is flushed before replacement insertion.
- Credential usage timestamps use conditional atomic updates.
- Registration-related writes must execute atomically.
- Failed credential replacement must roll back revocation.

These persistence protocols have been verified using
independent PostgreSQL transactions.

Production service orchestration remains pending.

### Scheduling Eligibility

Only READY nodes are eligible for scheduling.

The repository layer additionally supports filtering out
nodes that require workload inventory reconciliation.

The scheduling engine has not yet been implemented.

### Historical Metrics

The latest accepted resource utilization values are stored
on the Node entity.

Historical samples are stored separately in node_metrics.

The repository supports chronological retrieval, half-open
time ranges, heartbeat identity lookup and bounded deletion.

Periodic metric sampling and retention scheduling remain
pending until the corresponding services are implemented.

### Verification

- Four JPA entities initialized successfully.
- Four Spring Data JPA repositories initialized successfully.
- 119 automated tests passed in a single clean Maven build.
- Eight transaction and concurrency tests passed.
- Twenty-four direct database constraint tests passed.
- Test fixtures were successfully rolled back or removed.
- Development and test migration checksums match.

Remote CI verification for D1.08 remains pending.

---

## Security Utility Architecture

### Implementation Status

Implemented and locally verified on 2026-11-28.

### Production Components

| Component | Responsibility |
|---|---|
| SecretGenerator | Cryptographically secure opaque secret generation |
| SecretHasher | Strict format validation and SHA-256 hashing |

Both components reside in:

`com.cloudforge.controlplane.security`

Both are Spring-managed singleton components and support constructor dependency injection.

### Secret Generation Contract

- Generate 32 bytes using Java SecureRandom.
- Encode using URL-safe Base64 without padding.
- Return exactly 43 ASCII characters.
- Use a reusable SecureRandom instance.
- Allocate independent temporary buffers for each invocation.
- Perform best-effort cleanup of temporary byte arrays.
- Never log raw generated secrets.

### Secret Validation Contract

Incoming secrets must satisfy all of the following:

1. Non-null input.
2. Exactly 43 characters.
3. Base64URL alphabet only.
4. Exactly 32 decoded bytes.
5. Canonical unpadded Base64URL representation.

Format validation does not establish credential authenticity or authorization.

### Hashing Contract

- Algorithm: SHA-256.
- Input: UTF-8 bytes of the canonical encoded secret.
- Output: 64 lowercase hexadecimal characters.
- Create an independent MessageDigest instance for each operation.
- Reject invalid inputs using generic exception messages.
- Never log raw secrets or their hashes.

### Component Consumers

Planned consumers:

- EnrollmentTokenService
- NodeCredentialService
- NodeAuthenticationService

The security utilities do not access repositories, manage transactions, issue persistent credentials or authorize requests.

### Security Boundaries

Temporary array cleanup is best-effort memory hygiene. Java String values cannot be reliably erased from JVM memory.

Credential authorization, expiration, revocation, rotation, transactional consistency and HTTP transport security remain responsibilities of subsequent implementation layers.

## Enrollment Token Service Architecture

The EnrollmentTokenService is responsible for issuing, validating,
locking, consuming and revoking persistent enrollment tokens.

### Component dependencies

- EnrollmentTokenRepository: persistence and pessimistic row locking.
- SecretGenerator: cryptographically secure random token generation.
- SecretHasher: canonical token validation and SHA-256 hashing.
- SecurityProperties: validated enrollment policy.
- Clock: injectable UTC time source.
- EntityManager: managed entity and lock verification, entity refresh.

### Transaction boundaries

| Operation | Propagation |
|---|---|
| issueToken | REQUIRED |
| lockUsableToken | MANDATORY |
| consumeLockedToken | MANDATORY |
| revokeToken | REQUIRED |

Token validation acquires a pessimistic write lock, refreshes the
managed entity and then reads the current time.

Consumption requires a managed token holding a pessimistic write
lock and a managed persistent node. Token expiry is checked again
immediately before consumption.

Revocation acquires the token lock and refreshes the current state.
Consumed tokens cannot be revoked. Repeated revocation preserves
the original revocation timestamp.

Expired but unused tokens may be revoked.

### Registration transaction contract

The future node registration transaction must:

1. Lock and validate the enrollment token.
2. Persist the new node.
3. Issue the initial node credential.
4. Consume the enrollment token.
5. Commit all database changes atomically.

A failure must roll back all registration-related changes.

This complete registration flow is not yet implemented.

Raw token and credential values must not be delivered externally
before the encompassing transaction successfully commits.

### Persistence-context freshness

Explicit entity refresh prevents lifecycle decisions from relying
on previously loaded stale managed entity state.

Callers must not independently modify enrollment token entities
before invoking locking or revocation operations.

The extra database read is an accepted correctness trade-off for
security-sensitive enrollment operations.

### Security boundaries

Enrollment token issuance and revocation are internal service
operations. Administrative authorization must be established
before exposing them through external interfaces.

Production transaction timeout policy and sensitive database
error sanitization remain outstanding.

## Node Credential Lifecycle Service

The NodeCredentialService manages the initial issuance, rotation and permanent revocation of Node Agent authentication credentials.

### Initial issuance

- Requires an existing registration transaction.
- Requires a persisted and managed node in REGISTERING status.
- Rejects nodes with existing credential history.
- Generates a cryptographically secure 256-bit opaque credential.
- Persists only the SHA-256 credential hash.
- Returns the raw credential for delivery after successful transaction commit.

### Credential rotation

- Executes within a single database transaction.
- Acquires the node lock before the active credential lock.
- Revokes and flushes the original credential before inserting its replacement.
- Preserves historical credential records.
- Rejects disabled and removed nodes.
- Restores the original active credential if replacement persistence fails.

### Credential revocation

- Supports every node lifecycle status.
- Requires a validated revocation reason.
- Preserves historical records and usage timestamps.
- Performs a successful no-op when no active credential exists.
- Does not generate a replacement credential.

### Concurrency and persistence freshness

Node lifecycle state is loaded through an ordinary repository lookup followed by an explicit EntityManager refresh using PESSIMISTIC_WRITE.

This approach resolves optimistic version conflicts caused by attempting to acquire a pessimistic lock on a stale managed Node entity before refreshing it.

Credential lifecycle operations consistently acquire node locks before credential locks. PostgreSQL partial unique indexes independently enforce the maximum of one active credential per node.

### Current limitations

Administrative authorization, credential recovery, request-level idempotency and Node Agent authentication enforcement remain pending.


## Node Agent Authentication Architecture

### Authentication service

NodeAuthenticationService is responsible for authenticating
Node Agents using opaque, revocable credentials.

Dependencies:

- NodeCredentialRepository
- SecretHasher
- SecurityProperties
- Clock
- EntityManager

### Authentication execution flow

1. Validate requested node identity.
2. Validate credential presence.
3. Validate canonical credential format.
4. Calculate the SHA-256 credential hash.
5. Retrieve an active credential and its associated node.
6. Refresh credential state from PostgreSQL.
7. Verify that the credential remains active.
8. Verify credential ownership.
9. Refresh node lifecycle state from PostgreSQL.
10. Validate node authentication eligibility.
11. Conditionally update the credential usage timestamp.
12. Return an immutable AuthenticatedNode identity.

### Authentication eligibility

Allowed states:

- REGISTERING
- READY
- SUSPECT
- UNREACHABLE
- DRAINING

Denied states:

- DISABLED
- REMOVED

Authentication eligibility is independent of workload
scheduling eligibility.

### Credential usage tracking

Credential usage updates are throttled using the configured
minimum update interval.

Default interval: 60 seconds.

The implementation uses two levels of protection:

1. Application-level timestamp eligibility evaluation.
2. Atomic conditional PostgreSQL update.

The database independently verifies that the credential
remains active, the operation timestamp is valid, and the
minimum usage update interval has elapsed.

All persisted usage timestamps use microsecond precision.

Bulk JPQL usage updates are followed by an entity refresh.

### Transaction semantics

Authentication uses REQUIRED transaction propagation.

A standalone authentication creates its own transaction.

When invoked inside an existing transaction, authentication
participates in the caller's transaction.

Usage timestamp changes commit or roll back with that
transaction.

Persistence freshness behavior has been verified under
READ COMMITTED isolation.

### Authorization consistency

AuthenticatedNode represents an identity snapshot observed
during authentication.

Authentication does not guarantee that a credential or node
will remain authorized indefinitely.

Protected state-changing operations must enforce consistent
node-first lock ordering and authorization revalidation.

Callers must not independently modify managed credential
or node entities before invoking authentication when those
changes could be discarded by an entity refresh.

HTTP authentication integration and protected operation
transaction boundaries will be implemented in subsequent
development milestones.


## Centralized HTTP Exception Handling

The Control Plane uses Spring MVC controller advice to
translate application exceptions into standardized HTTP
responses.

Production components:

- exception/ApiErrorResponse.java
- exception/GlobalExceptionHandler.java

### Error handling flow

1. A controller or service throws an exception.
2. Spring MVC resolves the matching exception handler.
3. The handler classifies the failure.
4. A predefined HTTP status, error code and safe message
   are selected.
5. A UTC timestamp is obtained from the existing Clock bean.
6. The server-defined matched route template is resolved.
7. An immutable ApiErrorResponse is constructed.
8. Response headers and the JSON body are returned.

### Security controls

Raw exception messages, rejected input values, credentials,
credential hashes and stack traces are not copied into
public error responses.

Raw request URLs are not reflected in error responses.

Missing, unsafe, wildcard or oversized matched route
patterns fall back to "/".

Error responses generated by the handler use
Cache-Control: no-store.

Node authentication failures include a Bearer challenge.

Enrollment token authentication failures use the
CloudForgeEnrollment challenge identifier, whose client
semantics must be documented during registration integration.

### Content negotiation

HttpMediaTypeNotAcceptableException has a dedicated handler.

It returns HTTP 406 with an empty response body, preventing
a second serialization failure when JSON is unacceptable.

### Integration boundaries

Controller advice handles exceptions resolved through
Spring MVC.

Servlet filters, container-level errors and other exceptions
outside MVC require separate integration where applicable.

Safe HTTP responses do not guarantee sanitization of logs
generated independently by database or framework components.
