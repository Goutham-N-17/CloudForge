# CloudForge Architecture Decisions

## ADR-001: Modular Monolith

Status: Accepted

The Control Plane will use a modular monolith architecture
to reduce infrastructure complexity while maintaining
clear functional boundaries.

## ADR-002: Java and Spring Boot

Status: Accepted

Java 21 LTS and Spring Boot 3.5.16 provide a consistent
backend development environment.

## ADR-003: Maven Monorepo

Status: Accepted

Related CloudForge components will reside in one repository.
Maven Wrapper pins the build environment to Maven 3.9.16.

## ADR-004: Agent-Initiated Polling

Status: Accepted

Node Agents will initiate communication with the Control
Plane through REST APIs.

## ADR-005: Hybrid Workload Reporting

Status: Accepted

Use lightweight heartbeats, separate workload status
updates and periodic full inventory reconciliation.

## ADR-006: Package by Feature

Status: Implemented

Organize Control Plane source code by functional domain.

## ADR-007: Local Development Network

Status: Implemented

Bind the initial HTTP server to localhost.
Expose only the health endpoint among Spring Boot Actuator endpoints.

## ADR-008: Continuous Integration

Status: Implemented and remotely verified

Use GitHub Actions, Ubuntu runners, Microsoft Java 21
and Maven Wrapper to build and test the application.

## ADR-009: Automated API Testing

Status: Implemented

Use JUnit 5, Spring Boot Test and MockMvc for initial
application context and REST endpoint testing.

## ADR-010 - PostgreSQL as the Control Plane Database

Status: Accepted

Decision:
Use PostgreSQL as the primary relational database.

Rationale:
Relational constraints, transactions, indexing and
structured infrastructure metadata management.

Consequences:
A running PostgreSQL instance is required for database
integration tests.

## ADR-011 - Docker-Based Local Database Infrastructure

Status: Accepted

Decision:
Run PostgreSQL through Docker Compose inside Ubuntu WSL2.

Rationale:
Reproducible infrastructure, persistent storage and
compatibility with the existing Windows environment.

Consequences:
Docker and WSL must be available during local development.

## ADR-012 - Flyway-Owned Database Schema

Status: Accepted

Decision:
Manage schema changes through versioned Flyway migrations
and configure Hibernate with ddl-auto=validate.

Rationale:
Predictable, reviewable and reproducible database changes.

Consequences:
Entity changes requiring schema modifications must be
accompanied by appropriate SQL migrations.

## ADR-013 - HikariCP Connection Pooling

Status: Accepted

Decision:
Use HikariCP for reusable JDBC database connections.

Rationale:
Avoid establishing a new physical database connection
for every database operation.

Consequences:
Pool sizes and timeouts require future performance tuning.

## ADR-014 - UTC Internal Time Handling

Status: Accepted

Decision:
Use UTC for the application JVM, Maven test JVM and
Hibernate JDBC timestamp handling.

Rationale:
Consistent timestamps across distributed components.
Also resolves the locally observed PostgreSQL JDBC
Asia/Calcutta timezone compatibility issue.

Consequences:
User-facing timezone conversion should occur at
presentation boundaries.

## ADR-015 - Real PostgreSQL Integration Testing

Status: Accepted

Decision:
Use a separate PostgreSQL test database instead of an
in-memory replacement database.

Rationale:
Detect database-specific SQL, migration and persistence
compatibility issues.

Consequences:
Integration tests require PostgreSQL infrastructure.
Local testing currently shares the database server and
administrative credentials with development.

## ADR-016 - Ephemeral PostgreSQL in Continuous Integration

Status: Accepted

Decision:
Provision a temporary PostgreSQL service container
for GitHub Actions build and test jobs.

Rationale:
Reproducible CI execution without depending on a
developer's local database.

Consequences:
CI database state is temporary.
Disposable CI credentials must not be reused elsewhere.

Remote workflow execution verified successfully.

## ADR-017 - Immutable Versioned Core Schema

Status: Accepted and implemented.

Decision:
Use an immutable Flyway V1 migration for the initial
CloudForge Core persistence schema.

Rationale:
Versioned migrations provide predictable database creation,
schema evolution and checksum validation across environments.

Consequence:
Applied migrations must not be edited. Future schema changes
require additional migration files.


## ADR-018 - Node Identity and Lifecycle Persistence

Status: Accepted and implemented at the persistence layer.

Decision:
Use UUID node identifiers, globally unique node names,
explicit lifecycle states and logical removal.

Rationale:
Stable identifiers and retained historical records support
distributed node management and operational auditing.

Consequence:
Physical deletion of referenced nodes is restricted.
Lifecycle transition services remain pending.


## ADR-019 - Hybrid Resource Metrics Storage

Status: Accepted; persistence implemented.

Decision:
Store latest resource utilization on the Node record
and historical samples in a separate node_metrics table.

Rationale:
Current-state queries remain efficient while historical
samples support monitoring and capacity analysis.

Consequence:
Historical samples require periodic collection and bounded
retention cleanup. Automatic execution remains pending.


## ADR-020 - Hashed Enrollment Tokens

Status: Accepted; persistence implemented.

Decision:
Use short-lived, single-use enrollment tokens and store
only their SHA-256 hashes.

Rationale:
Database disclosure should not directly expose reusable
enrollment secrets.

Consequence:
Token consumption requires transactional locking and
expiration validation. Secure issuance remains pending.


## ADR-021 - Revocable Per-Node Credentials

Status: Accepted; persistence implemented.

Decision:
Use opaque per-node credentials with hash-only persistence
and at most one unrevoked credential per node.

Rationale:
Independent credential revocation provides better node
isolation and controlled credential replacement.

Consequence:
Credential history is retained. Rotation must revoke
and flush the existing credential before inserting its
replacement. Request authentication remains pending.


## ADR-022 - Transactional Concurrency Control

Status: Accepted and locally verified.

Decision:
Use optimistic versioning for Node entities, pessimistic
write locking for token consumption and credential
management, and conditional updates for usage timestamps.

Rationale:
Concurrent requests must not cause lost updates, duplicate
enrollment or inconsistent credential state.

Consequence:
Services must maintain appropriate transaction boundaries,
fresh entity state and consistent locking order.

Repository-level concurrency protocols have passed eight
automated transaction and concurrency tests.


## ADR-023 - Database-Enforced Integrity

Status: Accepted and implemented.

Decision:
Enforce essential data integrity rules through primary keys,
foreign keys, unique constraints, check constraints and
partial unique indexes.

Rationale:
Database integrity must not depend exclusively on Java
constructors or application-level validation.

Consequence:
Invalid writes may raise database integrity exceptions.
Services must handle these exceptions without exposing
sensitive database details.

Twenty-four direct database constraint tests have passed.


## ADR-024 - Deterministic Persistence Verification

Status: Accepted and locally verified.

Decision:
Use real PostgreSQL integration tests, deterministic
timestamps, transaction rollback, independently committed
concurrency tests and targeted fixture cleanup.

Rationale:
In-memory substitutes cannot fully reproduce PostgreSQL
locking, native SQL and partial unique index behaviour.

Consequence:
The test suite requires an isolated PostgreSQL database.
Concurrency tests must use independent transactions and
bounded execution timeouts.

All 119 automated tests passed in a single clean Maven
verification build on 2026-11-28.

Remote CI verification for D1.08 remains pending.

---

## ADR-025: Opaque 256-bit Security Secrets

**Status:** Accepted and implemented

**Date:** 2026-11-28

### Decision

Generate enrollment tokens and node credentials using 32 random bytes from Java SecureRandom.

Encode generated bytes using URL-safe Base64 without padding, producing a 43-character opaque secret.

### Rationale

High-entropy opaque credentials support server-side revocation and indexed hash lookup without embedding application claims inside the credential.

### Consequences

Credential validity depends on Control Plane state. The generation component does not guarantee uniqueness independently of database constraints.

---

## ADR-026: Strict Canonical Base64URL Validation

**Status:** Accepted and implemented

**Date:** 2026-11-28

### Decision

Validate secret length, alphabet, decoded byte length and canonical re-encoding before hashing.

### Rationale

Length and regular expression checks alone cannot reject every non-canonical Base64URL representation.

### Consequences

Malformed inputs are rejected before repository access. Format validity must not be confused with credential authenticity.

---

## ADR-027: SHA-256 Hashing of Encoded Secrets

**Status:** Accepted and implemented

**Date:** 2026-11-28

### Decision

Hash the UTF-8 representation of the canonical encoded secret using SHA-256.

Represent the resulting digest as exactly 64 lowercase hexadecimal characters.

### Rationale

Cryptographically generated high-entropy secrets support efficient deterministic hashing and indexed database lookup.

The original binary random bytes are not used as the direct hashing input.

### Consequences

Issuance and authentication must use the same encoding and hashing contract.

This decision applies to high-entropy generated credentials, not human-selected passwords.

---

## ADR-028: Thread-Safe Singleton Security Utilities

**Status:** Accepted and implemented

**Date:** 2026-11-28

### Decision

Register SecretGenerator and SecretHasher as singleton Spring components.

Reuse SecureRandom and immutable or thread-safe encoding utilities. Allocate MessageDigest instances and temporary byte arrays per operation.

### Rationale

Centralized security utilities prevent duplicated implementation and support concurrent service requests.

### Verification

Concurrent generation and hashing regression tests passed using eight worker threads and 1,000 operations per test.

These tests provide practical regression coverage, not formal verification of thread safety.

---

## ADR-029: Sensitive Information Handling

**Status:** Accepted; utility-level implementation completed

**Date:** 2026-11-28

### Decision

Never include submitted or generated secrets in ordinary application logs or validation exception messages.

Overwrite temporary byte arrays where practical.

Return raw credentials only through explicitly designed issuance responses.

### Consequences

Java String instances cannot be reliably erased from JVM memory.

Redacted DTO representations, HTTP response handling, database error sanitization and request logging controls require subsequent implementation and verification.

## ADR-030: Validated Security Configuration

Status: Accepted

Use typed SecurityProperties records with validated enrollment
lifetime bounds and credential usage update intervals.

Inject a UTC Clock to make time-dependent business logic testable.

## ADR-031: Transactional Enrollment Service Boundaries

Status: Accepted

Token issuance and revocation use REQUIRED propagation.

Token locking and consumption use MANDATORY propagation so that
the future registration service owns the encompassing transaction.

Database flush does not represent a successful transaction commit.

## ADR-032: Explicit Enrollment Entity Refresh

Status: Accepted

Refresh enrollment token entities after pessimistic lock acquisition
before evaluating lifecycle state.

This introduces an additional database read but protects against
stale managed entity state in existing persistence contexts.

Callers must avoid independent unflushed token modifications.

## ADR-033: Idempotent Enrollment Token Revocation

Status: Accepted

Retain enrollment token records and persist revocation timestamps.

Repeated revocation preserves the original timestamp.
Expired unused tokens may be revoked.
Consumed tokens cannot be revoked.

## ADR-034: PostgreSQL Timestamp Precision

Status: Accepted

Persist enrollment issuance, consumption and revocation timestamps
at microsecond precision.

Validate actual expiration using the current application time,
including revalidation immediately before consumption.

## ADR-035: Layered Enrollment Service Verification

Status: Accepted

Combine isolated service unit tests, actual PostgreSQL persistence
tests, commit and rollback verification, coordinated concurrent
transactions and stale persistence-context regression tests.

Use bounded waiting and explicit database blocking observation
for concurrent integration tests.

Preserve the original Flyway V1 migration.

## ADR-036 — Atomic credential lifecycle management

**Status:** Accepted and implemented

Initial credential issuance participates in the surrounding registration transaction. Rotation and revocation use transactional service boundaries.

Failed replacement insertion must roll back the original credential revocation.

## ADR-037 — Node-first credential locking

**Status:** Accepted and implemented

Credential lifecycle operations acquire the node lock before the active credential lock to serialize competing operations.

The database partial unique index independently enforces the single-active-credential invariant.

## ADR-038 — Refresh versioned entities before lifecycle validation

**Status:** Accepted, implemented and verified

Cross-transaction freshness testing identified an optimistic locking failure when acquiring a pessimistic lock on an outdated managed Node entity.

The locking implementation was corrected to use an ordinary entity lookup followed by an explicit pessimistically locked refresh.

All six freshness tests and six concurrency tests passed after the correction. The original optimistic version field and database constraints were preserved.

## ADR-039 — Preserve credential history

**Status:** Accepted and implemented

Credential revocation and rotation preserve historical records rather than physically deleting credentials.

Initial issuance cannot bypass revocation by issuing another credential to a node with existing credential history.

Credential recovery requires a separately authorized future operation.

## ADR-040 — Layered credential service verification

**Status:** Accepted and verified

The credential service is verified through unit, PostgreSQL integration, transaction, concurrency and cross-transaction freshness tests.

Concurrency tests observe actual PostgreSQL blocking relationships and use bounded transaction timeouts.

The full local regression suite passed with 381 test cases across 29 test classes.


## ADR-041: Database-backed Node Agent Authentication

Status: Accepted

Decision:

Authenticate Node Agents using canonical opaque credentials,
SHA-256 hashing and active credential lookups in PostgreSQL.

Do not introduce an authentication credential cache in v1.

Rationale:

Database-backed validation supports credential revocation
without requiring distributed cache invalidation.

Consequences:

Authentication requires database availability and incurs
database read operations on each valid-format request.


## ADR-042: Separate Authentication and Scheduling Eligibility

Status: Accepted

Decision:

Allow authentication for REGISTERING, READY, SUSPECT,
UNREACHABLE and DRAINING nodes.

Deny authentication for DISABLED and REMOVED nodes.

Keep workload scheduling eligibility separate.

Rationale:

Nodes undergoing registration, recovery or draining may
need to communicate with the Control Plane without being
eligible for new workload placement.

Consequences:

Successful authentication alone must never authorize
workload scheduling.


## ADR-043: Conditional Credential Usage Throttling

Status: Accepted

Decision:

Record credential usage using a configurable minimum
update interval, defaulting to 60 seconds.

Combine application-level eligibility checks with an
atomic conditional database update.

Rationale:

Avoid unnecessary database writes while preserving
credential usage information and handling concurrent
authentication requests safely.

Consequences:

The stored last_used_at value is a throttled usage
observation rather than an exhaustive authentication
audit record.


## ADR-044: Authentication Persistence and Transaction Semantics

Status: Accepted

Decision:

Use REQUIRED transaction propagation and explicit entity
refresh when authenticating Node Agents.

Validate persistence freshness under READ COMMITTED
isolation.

Rationale:

Authentication must not rely solely on previously cached
entity state when credential and node lifecycle information
may have changed independently.

Consequences:

Authentication usage changes participate in the caller's
transaction.

Entity refresh may discard independent unflushed changes.

The returned identity is a snapshot, not a permanent
authorization guarantee.

Protected state-changing operations require consistent
lock ordering and authorization revalidation.


## ADR-045: Layered Authentication Verification

Status: Accepted

Decision:

Verify authentication through DTO tests, exception tests,
unit tests, PostgreSQL integration tests, independent
transaction tests, concurrency tests and persistence
freshness tests.

Verify real database blocking relationships using
pg_blocking_pids() and independent PostgreSQL session IDs.

Rationale:

Mocked tests alone cannot establish actual PostgreSQL
transaction behavior or persistence freshness.

Consequences:

The authentication milestone contains 103 distinct tests
across eight test classes.

The complete CloudForge regression baseline contains
484 tests across 37 test classes.

These tests establish verified behavior for the covered
scenarios, not the absence of all possible security or
concurrency defects.


## ADR-046: Standardized API Error Responses

Status: Accepted

Decision:

Use an immutable five-field ApiErrorResponse record for
standard JSON error responses.

Rationale:

A consistent response format simplifies client integration,
automated testing and error classification.

Consequences:

REST clients can use stable error codes rather than parsing
human-readable messages.

The response constructor validates structural correctness
but does not independently identify sensitive information.


## ADR-047: Centralized MVC Exception Handling

Status: Accepted

Decision:

Use RestControllerAdvice and explicit exception mappings
to translate service failures into HTTP responses.

Rationale:

Business services should remain independent of HTTP
response construction.

Consequences:

Security and application exceptions are mapped centrally.

Exceptions outside Spring MVC require separate handling.


## ADR-048: Safe Error Messages and Route Templates

Status: Accepted

Decision:

Use predefined public error messages and server-defined
matched route templates.

Do not reflect raw request URLs, internal exception
messages or rejected input values.

Rationale:

Client-controlled input and internal exception details
may contain sensitive information.

Consequences:

Unknown or unsuitable route patterns use "/" as a safe
fallback.

The returned path is not necessarily the original URL.


## ADR-049: Error Response Headers and Content Negotiation

Status: Accepted

Decision:

Apply Cache-Control: no-store to handled error responses.

Provide authentication challenges and recognized protocol
headers where appropriate.

Handle HttpMediaTypeNotAcceptableException using a bodyless
HTTP 406 response.

Rationale:

Attempting JSON serialization after content negotiation
has rejected JSON can trigger a secondary handler failure.

Consequences:

HTTP 406 content negotiation failures are an intentional
exception to the standard JSON response contract.

Other content negotiation edge cases remain subject to
future integration verification.


## ADR-050: Layered HTTP Error Verification

Status: Accepted

Decision:

Verify API error handling through record validation tests,
standalone MockMvc tests, application compatibility tests
and packaged application HTTP requests.

Rationale:

Unit tests alone cannot establish actual HTTP server
behavior.

Consequences:

The error-handling milestone introduces 89 automated tests
across two test classes.

The complete local regression baseline contains 573 tests
across 39 test classes.

Sensitive database logging and comprehensive security
scanning remain separate hardening responsibilities.
