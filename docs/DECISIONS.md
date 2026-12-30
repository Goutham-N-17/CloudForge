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


## ADR-051: Atomic Node Registration

Date: 2026-11-30

Status: Accepted

### Decision

Node registration will execute within a single database
transaction containing enrollment token validation,
node creation, token consumption and initial credential
issuance.

The initial node status is REGISTERING, registration
epoch is 1 and heartbeat sequence is 0.

### Rationale

Prevents partially registered nodes and enrollment
tokens being consumed without successful credential
issuance.

### Implementation status

API contract and DTO implementation completed.
Transactional service implementation pending.


## ADR-052: Explicit API Data Transfer Objects

Date: 2026-11-30

Status: Accepted

### Decision

Use immutable Java records for node registration,
heartbeat and query contracts.

Do not expose JPA entities directly through HTTP APIs.

Required numeric request properties use wrapper types
to distinguish missing values from zero.

### Security considerations

Enrollment tokens are write-only JSON properties.
Secret-bearing records override toString() to redact
credentials.

Registration responses intentionally serialize newly
issued node credentials.

### Implementation status

Implemented and tested.


## ADR-053: Strict JSON Deserialization

Date: 2026-11-30

Status: Accepted

### Decision

Customize the Spring Boot-managed Jackson mapper to
reject unknown properties, duplicate properties,
trailing tokens and unsupported type coercion.

Use a dedicated StrictDoubleDeserializer for heartbeat
CPU utilization to reject nonnumeric JSON tokens and
non-finite floating-point values.

Retain Bean Validation for domain-level input bounds.

### Implementation status

Implemented and verified through 51 JSON boundary tests.

The complete 697-test regression passed.

### Limitations

HTTP integration, request-size limits and handling of
explicitly ignored JSON properties require additional
verification.


## ADR-054: Heartbeat Ordering and Metric Sampling

Date: 2026-11-30

Status: Accepted

### Decision

Heartbeat acceptance requires a matching registration
epoch and a sequence strictly greater than the last
accepted sequence.

Sequence gaps are permitted.

Duplicate and stale heartbeats are rejected.

Registered resource capacities remain fixed in v1.

Latest resource metrics are updated on every accepted
heartbeat.

Historical metrics are sampled on the first heartbeat
and subsequently at intervals of at least 60 seconds.

Node-first locking is required for authenticated
state-changing operations.

### Implementation status

Request and response contracts implemented.
Heartbeat processing and persistence pending.


## ADR-055: Protected Node Queries and Scheduling Eligibility

Date: 2026-11-30

Status: Accepted

### Decision

Use explicit node query DTOs and zero-based pagination.

Preserve unknown resource metrics as null.

A node is eligible for scheduling only when its status
is READY and workload reconciliation is not required.

Administrative node query endpoints must not be exposed
without administrator authentication.

### Implementation status

Node query and pagination DTOs implemented and tested.

Query services, pagination limits and administrative
authorization remain pending.


## ADR-056: Validated Node Lifecycle Configuration

Date: 2026-12-01

Status: Accepted and implemented.

NodeProperties centralizes heartbeat intervals and
node lifecycle timeout configuration.

Default values:

- Heartbeat interval: 10 seconds.
- Suspect timeout: 30 seconds.
- Unreachable timeout: 60 seconds.

All values must be positive and satisfy:

heartbeat interval < suspect timeout < unreachable timeout.

Invalid configuration prevents application startup.

Verification: 18 configuration tests passed.


## ADR-057: Transactional Registration Orchestration

Date: 2026-12-01

Status: Accepted and implemented.

NodeRegistrationService coordinates request validation,
enrollment token locking, node persistence, token
consumption and initial credential issuance within
a single transaction.

Registration uses REQUIRED transaction propagation.

Token locking, consumption and initial credential
issuance retain MANDATORY transaction propagation.

Registration timestamps use UTC with microsecond
precision.

Any unchecked registration failure rolls back
the incomplete operation.


## ADR-058: Database-Enforced Node Name Uniqueness

Date: 2026-12-01

Status: Accepted and implemented.

Node names are normalized before uniqueness lookup.

The preliminary existence check is not sufficient
to guarantee uniqueness under concurrent execution.

PostgreSQL constraint uq_nodes_node_name remains
the authoritative uniqueness mechanism.

SQLState 23505 is translated into NODE_NAME_CONFLICT
only when the violated constraint matches the
node name constraint.

Unrelated persistence exceptions propagate unchanged.


## ADR-059: Registration Atomicity Verification

Date: 2026-12-01

Status: Accepted and implemented.

Registration transaction testing uses real PostgreSQL
transactions without an enclosing test transaction.

A test-only BeanPostProcessor and MethodInterceptor
inject controlled failures into security operations.

This avoids Mockito stubbing conflicts with Spring
transactional proxies.

Independent JDBC queries verify database state before
and after rollback.

Seven rollback tests passed.


## ADR-060: Deterministic Registration Contention Testing

Date: 2026-12-01

Status: Accepted and implemented.

Concurrent registration tests use independent worker
threads and synchronized start signals.

A deterministic contention test holds an uncommitted
node insertion while another transaction attempts
to insert the same node name.

PostgreSQL pg_blocking_pids and refreshed activity
snapshots verify actual database contention.

The rejected registration must preserve its
unused enrollment token.

Seven registration concurrency tests passed.

The complete 784-test regression passed.


## ADR-061: Strict Bearer Credential Extraction

Date: 2026-12-01

Status: Accepted and implemented.

BearerCredentialExtractor is responsible for extracting
node credentials from HTTP Authorization headers.

### Validation policy

- Exactly one Authorization header is permitted.
- The Bearer scheme is case-insensitive.
- One or more ASCII spaces separate the scheme
  and credential.
- Credentials must contain exactly 43 canonical
  Base64URL characters without padding.
- Maximum accepted header length: 256 characters.
- Duplicate and comma-separated headers are rejected.
- Credentials from query parameters and alternative
  headers are not accepted.

### Security

Existing SecretHasher validation is reused.

Authentication exceptions do not expose credentials.

Credential extraction does not perform database
authentication.

### Verification

72 focused security tests passed.

Complete 856-test regression passed.

Actual HTTP server integration remains pending.


## ADR-062: Validated Heartbeat Entity Mutation

Date: 2026-12-01

Status: Accepted and implemented.

Node.acceptHeartbeat() centralizes heartbeat
validation and latest resource utilization updates.

All validation must complete before entity mutation.

Validation includes:

- Node lifecycle eligibility.
- Positive registration epoch and sequence.
- Matching registration epoch.
- Strictly increasing heartbeat sequence.
- Finite CPU utilization between 0 and 100 percent.
- Memory utilization within registered capacity.
- Nonnegative disk free space.
- Disk free space within known capacity.
- Nonnegative running workload count.
- Nondecreasing server timestamps.

Sequence gaps and equal timestamps are permitted.

Rejected heartbeats preserve existing entity state.

Heartbeat operations do not modify resource
capacities, registration epoch, lifecycle status
or workload reconciliation state.

Lifecycle transitions remain assigned to D1.11.


## ADR-063: Reconciliation-Aware Scheduling Eligibility

Date: 2026-12-01

Status: Accepted and implemented.

A node is schedulable only when:

- Node status is READY.
- Workload reconciliation is not required.

Node.isSchedulable() enforces both requirements.

Receiving a heartbeat does not automatically
complete workload reconciliation.

All seven lifecycle statuses were tested with
both reconciliation flag values.


## ADR-064: Transactional Heartbeat Persistence

Date: 2026-12-01

Status: Accepted and implemented at entity level.

Heartbeat mutations on managed Node entities are
persisted through Hibernate dirty checking.

Explicit repository save operations are unnecessary
for managed entities inside a transaction.

The existing optimistic locking version increases
after successful heartbeat updates.

Flushed but uncommitted heartbeat changes remain
subject to transaction rollback.

Historical metric creation remains a service-layer
responsibility.

The authenticated heartbeat service will acquire
node-level pessimistic locks before mutation.

Verification:

- 76 entity unit tests passed.
- 14 PostgreSQL integration tests passed.
- Complete 946-test regression passed.


## ADR-065: Configurable Historical Metric Sampling

Date: 2026-12-01
Status: Accepted and implemented.

Every accepted heartbeat updates the latest node state.

Historical resource metrics are stored:

- On the first accepted heartbeat.
- When the configured sampling interval has elapsed.
- When a newer registration epoch is encountered.

The default sampling interval is 60 seconds.

MetricSamplingPolicy independently evaluates sampling
eligibility without performing database operations.

Backward timestamps and inconsistent stored epochs
are rejected.

Missed historical samples are not backfilled.


## ADR-066: Atomic Authenticated Heartbeat Processing

Date: 2026-12-01
Status: Accepted and implemented.

NodeHeartbeatService processes heartbeat requests
within a single REQUIRED transaction.

The transaction includes:

- Node locking.
- Credential authentication.
- Credential usage timestamp updates.
- Latest node state mutation.
- Historical metric insertion when due.

Server timestamps are obtained after authentication
and truncated to microsecond precision.

Unknown nodes produce authentication failures rather
than resource-not-found responses.

Failed operations must not commit partial updates.


## ADR-067: Node-First Pessimistic Locking

Date: 2026-12-01
Status: Accepted and implemented.

Heartbeat processing acquires a pessimistic write
lock on the node before credential authentication.

Credential rotation and revocation follow the same
node-first lock ordering.

Managed node state is refreshed when acquiring the
lock to avoid processing outdated entity state.

Concurrent heartbeats must preserve the highest
accepted sequence and prevent duplicate sampling.

Eight concurrency scenarios passed across six
separate test runs.

Deterministic database contention verification
remains scheduled for D1.10.8.


## ADR-068: Database Failure Injection Testing

Date: 2026-12-01
Status: Accepted and implemented in tests.

PostgreSQL triggers are used to simulate genuine
database failures during heartbeat persistence.

Failure injection is restricted to cloudforge_test.

Temporary database functions and triggers are
created inside transactions that roll back.

Tests verify SQLSTATE P0001, the expected failure
marker and preservation of previously committed
database state.

Six rollback tests passed.

No temporary test database objects remained.


## ADR-069: Thin Agent REST Controllers

Date: 2026-12-01
Status: Accepted and implemented.

AgentController exposes registration and heartbeat
operations through JSON-based HTTP endpoints.

Controllers are responsible for:

- Request deserialization.
- Bean Validation.
- Bearer credential extraction.
- Delegation to transactional services.
- HTTP response construction.

Business logic and database transactions remain
inside the service layer.

Successful responses use Cache-Control: no-store.

Request body validation may occur before Bearer
credential extraction.


## ADR-070: Domain-Specific HTTP Exception Mapping

Date: 2026-12-01
Status: Accepted and implemented.

GlobalExceptionHandler translates registration
and heartbeat exceptions into consistent HTTP
error responses.

All eight domain exception reasons are covered
using exhaustive Java switch expressions.

Existing response-building helpers are reused.

Internal timestamp failures return sanitized
HTTP 500 responses.

Public responses must not expose credentials,
database exception details or stack traces.

All eight new mappings passed HTTP-level tests.


## ADR-071: Internal Node Query Service

Date: 2026-12-01
Status: Accepted and implemented.

NodeQueryService provides internal read-only
node retrieval and paginated listing operations.

Pagination defaults:

- Page index: 0.
- Page size: 20.
- Maximum page size: 100.

Sorting:

- createdAt descending.
- id ascending.

Removed nodes are excluded from unfiltered lists
but remain available through explicit status
filters and individual node retrieval.

Invalid pagination and integer-overflowing
offsets are rejected before repository access.

Query results use dedicated DTOs rather than
exposing persistence entities.

Administrative HTTP endpoints remain unavailable
until administrative authentication is implemented.


## ADR-072: Layered HTTP and Query Verification

Date: 2026-12-01
Status: Accepted and implemented.

Controller tests use Spring WebMvcTest and MockMvc
with mocked business services and real JSON,
credential extraction and exception handling.

Node query unit tests use mocked repositories.

Node query integration tests use real PostgreSQL
repositories and transactional services.

SQL-based lifecycle fixtures are permitted in
the isolated test database before the production
lifecycle transition service is implemented.

All 82 newly introduced tests passed.

Full regression: 1136 tests passed across
60 test classes.

Full HTTP-to-database verification remains
assigned to D1.10.8.


## ADR-073: Full Application API Integration Testing

Date: 2026-12-02.
Status: Accepted and verified.

Full application API integration tests use:

- SpringBootTest.
- AutoConfigureMockMvc.
- Real production controllers.
- Real transactional business services.
- Real JPA repositories.
- PostgreSQL test database.
- Independent JDBC state verification.

Business services and repositories are not mocked.

Enrollment tokens are issued through the internal
EnrollmentTokenService during test preparation.

Heartbeat integration tests authenticate using
credentials obtained from the registration API.

Test-controlled clocks provide deterministic
verification of time-dependent behavior.

The tests do not own an outer business transaction.

Registration API integration: 18 tests passed.
Heartbeat API integration: 24 tests passed.

Actual network socket communication remains
assigned to D1.10.9.


## ADR-074: Concurrent API Request Verification

Date: 2026-12-02.
Status: Accepted and verified.

Concurrent API requests are generated using
ExecutorService, Callable, Future and
CountDownLatch.

Verified invariants:

- An enrollment token can be consumed only once.
- Duplicate node names cannot create multiple nodes.
- Rejected duplicate-name registrations preserve
  their unused enrollment tokens.
- Independent registrations can succeed concurrently.
- Duplicate heartbeat sequences cannot be accepted twice.
- Lower sequences cannot overwrite higher sequences.
- Independent nodes can process heartbeats concurrently.
- Concurrent heartbeats cannot create extra samples
  within the same sampling interval.

Eight distinct concurrency scenarios passed.

Four successful repeated suite executions are
explicitly confirmed by the supplied logs.

Repeated execution increases confidence but does
not constitute exhaustive concurrency verification.


## ADR-075: Deterministic Database Lock Contention

Date: 2026-12-02.
Status: Accepted and verified.

PostgreSQL row locks are deliberately held using
SELECT FOR UPDATE inside test-controlled transactions.

Blocked transactions are observed using:

- pg_stat_activity.
- pg_blocking_pids().
- pg_stat_clear_snapshot().

The tests verify that heartbeat processing:

- Waits for a conflicting node lock.
- Respects a newer committed heartbeat sequence.
- Respects committed credential revocation.
- Allows independent node processing.

All four deterministic contention tests passed.

Four database contention verification markers
were confirmed during the full regression.


## ADR-076: Service-Owned Transaction Failure Testing

Date: 2026-12-02.
Status: Accepted and verified.

Committed PostgreSQL failure-injection triggers
are used exclusively in the isolated test database.

The test does not own an outer transaction.

Failure injection targets:

- Historical metric insertion.
- Latest node state update.
- Registration credential insertion.

The PostgreSQL SQLSTATE P0001 failure and its
expected marker are verified through the Java
exception cause chain.

HTTP responses must be sanitized.

Independent JDBC assertions verify rollback of
node state, credentials, token consumption and
historical metrics as applicable.

Retries are verified after failure removal.

All four tests passed.

Five intended database failure markers were
confirmed during the full regression.

Failure triggers and functions were removed
successfully.

Database integration suites sharing these tables
must not execute concurrently with failure
injection tests.


## ADR-077: Local Operator Enrollment Command

Date: 2026-12-02.
Status: Accepted, implemented and verified.

Enrollment tokens can be issued through a dedicated
Spring Boot ApplicationRunner.

The operator command requires explicit command-line
activation and non-web application mode.

The existing EnrollmentTokenService is reused for
secure token generation and persistence.

Supported options:

- cloudforge.operator.command
- cloudforge.operator.description
- cloudforge.operator.lifetime-minutes
- spring.main.web-application-type

Token lifetime remains restricted to the configured
enrollment policy.

Raw tokens are displayed once through operator output.

Operating-system access and database access define
the current operator trust boundary.

No unauthenticated enrollment issuance endpoint
is exposed.

Verification:

- 32 command unit tests.
- 12 command integration tests.
- Successful packaged operator execution.
- Graceful application shutdown.


## ADR-078: Real HTTP Runtime Verification

Date: 2026-12-02.
Status: Accepted and verified.

PowerShell acts as a simulated node agent during
Day 1 runtime verification.

The packaged control plane runs with embedded
Tomcat bound to 127.0.0.1:8080.

Verified operations:

- Enrollment token issuance.
- Node registration over HTTP.
- Credential authentication.
- Two accepted heartbeat sequences.
- Duplicate heartbeat rejection with HTTP 409.
- Missing authentication rejection with HTTP 401.
- Latest resource utilization persistence.
- Historical metric sampling.
- Credential usage timestamp throttling.

The original runtime registration HTTP 401 was
resolved by restarting the server and issuing
a fresh enrollment token.

Its precise cause remains unconfirmed.

The original token was observed to be unexpired
during subsequent database inspection.


## ADR-079: Disposable Runtime Fixture Cleanup

Date: 2026-12-02.
Status: Accepted and verified.

Runtime verification records are temporary
development fixtures.

Cleanup targets only explicitly identified
runtime node and enrollment token records.

Dependent records are removed before deleting
the associated node.

Cleanup executes inside one database transaction.

Temporary PowerShell secret variables are removed
after verification.

Both development and test databases were verified
empty after cleanup.

Flyway migration version and checksum remained
unchanged.

Direct database deletion is not the production
node removal mechanism.

## ADR-080 — Automatic Node Lifecycle Management

**Status:** Accepted

Use explicit entity lifecycle operations and a separate health evaluation policy.

Apply inclusive 30-second suspect and 60-second unreachable timeout boundaries.

Administrative lifecycle states are excluded from automatic transitions.

**Rationale:** Centralize lifecycle invariants and provide deterministic health evaluation.

## ADR-081 — Reconciliation Protection During Recovery

**Status:** Accepted

An unreachable transition establishes a workload inventory reconciliation requirement.

Heartbeat recovery preserves this requirement, including recovery when the background monitor has not yet detected the timeout.

**Rationale:** Communication recovery does not prove that the node's workload inventory is consistent.

## ADR-082 — Bounded Health Candidate Discovery

**Status:** Accepted

Use UUID keyset pagination and bounded candidate batches.

Preserve the cursor across batch-limited executions and reset it after completing the scan.

**Rationale:** Avoid offset-related candidate skipping and reduce starvation during sustained monitoring backlogs.

## ADR-083 — Transactional Node Health Evaluation

**Status:** Accepted

Evaluate each candidate in an independent transaction.

Acquire a pessimistic node row lock, refresh persisted entity state and reevaluate timeout conditions before applying transitions.

**Rationale:** Prevent stale candidate discovery from overwriting recently accepted heartbeat information.

## ADR-084 — Time-Aware Scheduling Eligibility

**Status:** Accepted

Require READY status, completed reconciliation, a valid accepted heartbeat and heartbeat freshness below the suspect timeout.

Invalid timestamp information fails closed.

**Rationale:** Background health monitoring may be delayed and must not be the sole scheduling safety mechanism.

## ADR-085 — Bounded Historical Metric Retention

**Status:** Accepted

Retain historical metrics for seven days by default.

Delete only metrics strictly older than a fixed execution cutoff.

Use independent deletion transactions with configurable batch and execution limits.

Stop the current cleanup execution after a failed batch.

**Rationale:** Bound database maintenance work while preserving committed progress and preventing deletion of recent metrics.

## ADR-086 — Dedicated Background Scheduler Isolation

**Status:** Accepted

Use independent single-threaded schedulers for health monitoring and metric retention.

Disable scheduled jobs independently and exclude dedicated schedulers from non-web execution.

**Rationale:** Prevent lengthy metric retention operations from directly occupying the health monitoring executor.

**Trade-off:** Additional threads are required, and database contention remains possible.

## ADR-087 — Deterministic Lifecycle and Retention Verification

**Status:** Accepted

Use controlled clocks, bounded concurrency coordination, PostgreSQL integration tests and temporary test-only failure triggers.

Run database integration suites sequentially against the dedicated cloudforge_test database.

**Rationale:** Verify lifecycle boundaries, transactional rollback and concurrency behavior without relying exclusively on wall-clock timing.

## ADR-088 — Deferred Distributed Maintenance Coordination

**Status:** Accepted

Keep automatic maintenance coordination local to each control plane process for the current development scope.

Distributed scheduler ownership, explicit database lock timeouts, advanced retention optimization and production maintenance observability are deferred.

**Rationale:** Deliver the core PaaS control plane before introducing multi-instance coordination complexity.
## ADR-089 - Independent Plain Java Node Agent

**Status:** Accepted

Implement the Node Agent as a separate Java 21
application in the node-agent Maven module.

Depend on common but not on control-plane.

Do not introduce Spring Boot web infrastructure,
JPA or direct database access into the Agent.

**Rationale:** Preserve distributed component boundaries
and minimize runtime dependencies.

## ADR-090 - Immutable Agent Configuration

**Status:** Accepted

Represent Agent configuration using an immutable
Java record with constructor validation.

Read environment-based settings through a testable
configuration factory.

**Rationale:** Provide predictable configuration and
deterministic unit testing without framework overhead.

## ADR-091 - Agent HTTP and JSON Communication

**Status:** Accepted

Use the built-in Java HTTP client and Jackson.

Reuse the HTTP client, disable redirects and enforce
positive connection and request timeouts.

Enable duplicate JSON key and trailing token rejection,
typed unknown-property rejection and ISO-8601 time
serialization.

Avoid logging raw HTTP response bodies.

**Rationale:** Establish a lightweight and testable
communication foundation for authenticated Agent APIs.

## ADR-092 - Preserve Control Plane DTO Contracts

**Status:** Accepted

Keep existing registration and heartbeat server
DTOs and validation components unchanged.

Introduce compatible client-side wire DTOs where
server-specific annotations prevent direct reuse.

Continue sharing appropriate types through common.

**Rationale:** Preserve verified Day 01 behavior and
avoid unnecessary coupling between distributed modules.

## ADR-093 - Standalone Executable Agent Artifact

**Status:** Accepted

Package the Agent using Maven Shade Plugin 3.6.1.

Bundle required runtime dependencies, merge service
provider declarations and configure the Main-Class
manifest entry.

Override inherited transformer configuration to
prevent Spring Boot parent configuration conflicts.

Exclude test dependencies from the runtime artifact.

**Trade-off:** Shaded module descriptors and overlapping
license and notice metadata require review before
distributing a release.

## ADR-094 - WSL-Local Runtime Deployment

**Status:** Accepted

Run the Control Plane and Node Agent as separate
Java processes inside the same WSL distribution
for the local development environment.

Keep PostgreSQL inside the existing Docker container.

Retain loopback-bound application and database ports.

**Rationale:** WSL NAT networking separates Windows
and Linux loopback interfaces. A shared Linux runtime
avoids unnecessary firewall changes, public bindings
and WSL networking reconfiguration.

**Trade-off:** This local deployment does not establish
multi-host networking or production TLS readiness.

## ADR-095 - Deferred Enrollment Token Access

**Status:** Accepted

Read enrollment tokens only for permitted first enrollment.
Keep bootstrap secrets outside general Agent configuration.

## ADR-096 - Restricted Registration Transport

**Status:** Accepted

Support HTTPS and numeric loopback-only HTTP.
Disable redirects and default proxy routing.
Bound HTTP responses and execution deadlines.

## ADR-097 - Strict Registration Validation

**Status:** Accepted

Validate DTOs, canonical secrets, UTF-8, JSON structure
and response identity. Classify failures explicitly.

## ADR-098 - Protected Local Agent Identity

**Status:** Accepted

Use private Linux POSIX identity storage.
Bind identity reuse to configured server and node name.

Credentials are not encrypted at rest.

## ADR-099 - Exclusive Ownership and Atomic Persistence

**Status:** Accepted

Use a retained OS lock file, same-JVM coordination,
private temporary files, file synchronization,
atomic publication and directory synchronization.

## ADR-100 - Conservative Enrollment Recovery

**Status:** Accepted

Persist a nonsecret marker before registration.
Retain it following failure or ambiguous outcomes.
Finalize only when a valid matching identity exists.

Operator-assisted recovery is deferred.

## ADR-101 - Testable Enrollment Orchestration

**Status:** Accepted

Inject registration communication, request construction
and deferred enrollment input into the enrollment service.

Keep filesystem and locking responsibilities separate.

## ADR-102 - Provisional Capacity Collection

**Status:** Accepted

Collect mandatory registration metadata from Linux and
Java runtime APIs. Defer comprehensive resource detection
to D2.03.

## ADR-103 - Real Enrollment and Restart Acceptance

**Status:** Accepted

Require automated regression, packaging verification,
real enrollment, secure persistence, restart reuse
and credential hash consistency.

Treat missing-heartbeat lifecycle transitions independently
of successful enrollment.

## ADR-104 - Dedicated Resource Collection Abstraction

**Status:** Accepted

Separate Linux resource measurement from enrollment
and heartbeat communication using ResourceCollector.

## ADR-105 - Linux Resource Measurement Semantics

**Status:** Accepted

Use aggregate CPU counter differences, available-memory
accounting and filesystem-reported disk measurements.

Defer advanced cgroup accounting and physical storage
provisioning guarantees.

## ADR-106 - Optional Disk Resource Information

**Status:** Accepted

Represent unavailable disk information as null.
Do not fabricate capacity or utilization values.

## ADR-107 - Durable Heartbeat Sequence Reservation

**Status:** Accepted

Persist each heartbeat sequence before transmission
using atomic file replacement and directory synchronization.

Never automatically recreate missing sequence state
during normal Agent startup.

## ADR-108 - Sequential Heartbeat Execution

**Status:** Accepted

Use fixed-delay execution with server-directed heartbeat
intervals and no overlapping heartbeat requests.

## ADR-109 - Bounded Heartbeat Retry Policy

**Status:** Accepted

Retry transient failures using exponential backoff
from 2 seconds to a maximum of 30 seconds.

Stop on terminal authentication, identity and protocol
failures. Do not automatically re-enroll.

Randomized jitter and Retry-After support are deferred.

## ADR-110 - Cooperative Agent Shutdown

**Status:** Accepted

Interrupt the Agent execution thread during JVM shutdown
and allow up to 15 seconds for cooperative cleanup.

Retain durable state and release the exclusive instance
lock through try-with-resources.

## ADR-111 - Legacy Heartbeat Sequence Initialization

**Status:** Accepted

Require explicit operator verification before initializing
sequence state for an existing legacy identity.

Integrate sequence initialization into fresh enrollment
before clearing the pending enrollment marker.

## ADR-112 - Separate Logical Commands and Execution Attempts

**Status:** Accepted

Persist logical commands and individual execution attempts
in separate relational tables.

Retain historical attempts independently of the current
logical command status.

Use restrictive foreign keys to preserve execution history.

## ADR-113 - Durable Command Idempotency

**Status:** Accepted

Assign a globally unique UUID idempotency key to each
logical command.

Enforce uniqueness at the database level.

Transactional duplicate-request resolution and incompatible
request detection will be implemented in D2.07.

## ADR-114 - Single Active Execution Attempt

**Status:** Accepted

Use a partial unique index on command_attempts.command_id
where status equals CLAIMED.

Allow multiple historical attempts while preventing more
than one active attempt record for a logical command.

This does not guarantee exactly-once execution.

## ADR-115 - Hashed Execution Lease Tokens

**Status:** Accepted

Use 32-byte opaque execution lease tokens.

Persist only the canonical lowercase hexadecimal
SHA-256 hash of each token.

Bind execution attempts to the Agent registration epoch.

Raw token generation, transmission and verification
will be implemented in subsequent command milestones.

## ADR-116 - Priority-Based Command Selection

**Status:** Accepted

Select eligible pending commands using:

- Priority descending.
- Creation timestamp ascending.
- Command UUID ascending.

Use PostgreSQL FOR UPDATE SKIP LOCKED for non-blocking
selection of eligible unlocked rows.

Perform selection and attempt allocation within the same
future claiming transaction.

Strict global priority and starvation prevention are
not guaranteed under concurrent execution.

## ADR-117 - Command Concurrency and Lock Ordering

**Status:** Accepted

Use optimistic version columns for both command entities.

Use pessimistic row locks for transactional command
processing.

When multiple entity locks are required, acquire them
in this order:

1. Node.
2. Command.
3. Command attempt.

Revalidate candidate state after acquiring locks.

## ADR-118 - Command Timestamp and JSON Persistence

**Status:** Accepted

Normalize command and attempt timestamps to microsecond
precision before validation.

Treat availability and claim timestamps as inclusive,
and expiration timestamps as exclusive.

Store payloads and execution results as PostgreSQL JSONB
objects.

Use defensive copying to protect mutable JSON content.

Restrict the initial command contract to NO_OP and
payload version 1.

## ADR-119 - Versioned Command Schema Verification

**Status:** Accepted

Introduce command persistence through Flyway V2 without
modifying the existing V1 migration.

Validate migrations against an isolated PostgreSQL
test database before development database deployment.

Require database constraint tests, repository integration
tests, concurrency tests and full regression verification.

## ADR-120 - Explicit Command Lifecycle Transitions

**Status:** Accepted

Expose explicit domain methods for command lifecycle
transitions instead of unrestricted status setters.

Reject illegal transitions before modifying entity state.

Terminal command states cannot be reopened.

## ADR-121 - Independent Execution Attempt Lifecycle

**Status:** Accepted

Maintain execution attempt states independently
of logical command states.

Every retry allocates a new execution attempt.

Terminal execution attempts cannot be reopened.

Preserve historical execution results and failures.

## ADR-122 - Monotonic Lifecycle Timestamps

**Status:** Accepted

Normalize lifecycle timestamps to microsecond precision.

Reject transitions preceding the entity's last update.

Treat availability and lease start as inclusive and
expiration deadlines as exclusive.

## ADR-123 - Command Lifecycle Coordinator

**Status:** Accepted

Coordinate logical command and execution attempt changes
through a framework-independent domain component.

Validate command ownership, current attempt numbering,
state compatibility and timestamp consistency.

Require future transactional services to enforce
authentication, locking and persistence boundaries.

## ADR-124 - Execution Lease Deadline Capping

**Status:** Accepted

Limit execution lease expiration to the earlier of:

- Requested lease expiration.
- Logical command expiration.

Reject execution result reporting at or after the
effective lease expiration.

## ADR-125 - Conservative Uncertain Execution Handling

**Status:** Accepted

Move commands with expired execution leases into
RECONCILING.

Do not interpret lease expiration as proof that
remote execution has stopped.

Require trusted server-side policy for retry decisions.

Resolve uncertain outcomes only using appropriate
reconciliation evidence and command-specific policy.

## ADR-126 - Transactional Lifecycle Verification

**Status:** Accepted

Verify coordinated entity changes against PostgreSQL
using explicit transaction boundaries.

Test successful commits and rollback after SQL flushing.

Verify optimistic locking versions, historical attempt
preservation and rejection without persistent mutation.

Use explicit JPA persist operations for new entities
and dirty checking for managed entity updates.

## ADR-127 - Trusted Internal Command Creation Boundary

**Status:** Accepted

**Date:** 2026-12-10

### Context

CloudForge requires a reliable mechanism for creating durable
logical commands before implementing distributed command claiming
and execution.

### Decision

Introduce CommandCreationService as the trusted internal command
creation entry point.

The service accepts immutable creation requests and returns immutable
command result snapshots.

New commands are initially persisted in the PENDING state with zero
allocated execution attempts.

No public administrative command creation endpoint is introduced
during this milestone.

### Consequences

- Command creation is independent of HTTP transport.
- Future authorized platform services can reuse the creation boundary.
- Agent execution remains independent of command submission.
- Public command creation authorization remains future work.

---

## ADR-128 - Versioned and Bounded Command Payload Validation

**Status:** Accepted

**Date:** 2026-12-10

### Decision

Command creation enforces the following constraints:

- Supported command type: NO_OP.
- Supported payload version: 1.
- Payload representation: JSON object.
- Maximum serialized payload size: 16 KiB.
- Optional NO_OP message: non-blank string.
- Maximum message length: 1024 UTF-16 code units.
- Unknown payload fields are rejected.
- Invalid Unicode surrogate sequences and ISO control characters
  are rejected.
- Priority range: 0 to 100.
- Maximum attempts range: 1 to 10.

Creation requests defensively copy their JSON payloads.

### Consequences

Command-specific validation occurs before transactional creation.

Payload validation does not replace future transport-level request
size limits or execution-side validation.

New command types require explicit payload and eligibility policies.

---

## ADR-129 - Immutable Original Command Scheduling Parameters

**Status:** Accepted

**Date:** 2026-12-10

### Context

Retry scheduling modifies the current command availability timestamp.

Using current availability for idempotency comparison would incorrectly
reject compatible requests after execution retries.

### Decision

Introduce Flyway migration V3 to preserve the original command
availability through the initial_available_at column.

Original availability is immutable through the JPA entity mapping.

Current availability remains mutable through validated lifecycle
transitions.

The database enforces:

- Original availability cannot precede creation.
- Original availability must precede expiration.
- Current availability cannot precede original availability.

Scheduling parameters use microsecond precision.

Initial delay must be between zero and one hour.

Validity duration must be between one second and 24 hours.

Initial delay must be strictly shorter than validity duration.

Default initial delay is zero.

Default command validity is five minutes.

### Migration safety

V3 acquires an exclusive commands table lock during migration.

Existing commands without allocated attempts are backfilled using
their current availability.

The migration deliberately rejects databases containing commands
with allocated execution attempts because original availability
cannot be reliably reconstructed.

Historical data requiring migration must receive an explicit,
verified migration strategy.

### Consequences

Exact original scheduling parameters remain available for
idempotency comparison throughout the command lifecycle.

The JPA immutability mapping does not independently prevent
arbitrary external SQL modifications.

---

## ADR-130 - Heartbeat-Aware Command Creation Eligibility

**Status:** Accepted

**Date:** 2026-12-10

### Decision

New NO_OP commands require a target node that:

- Exists in persistent storage.
- Is currently READY.
- Has an accepted heartbeat.
- Has not reached the configured suspect timeout.
- Has timestamps consistent with authoritative server time.

The existing NodeHealthPolicy determines heartbeat freshness.

The node is pessimistically locked before eligibility evaluation.

Authoritative server time is obtained after acquiring the node lock.

NO_OP creation does not require workload scheduling eligibility.

The command creation policy does not modify node lifecycle state.

### Consequences

New commands cannot be created for stale or ineligible nodes.

Existing compatible idempotent requests remain replayable even if
the target node subsequently becomes ineligible.

Node eligibility must be evaluated again during command claiming.

---

## ADR-131 - Lifecycle-Independent Idempotency Compatibility

**Status:** Accepted

**Date:** 2026-12-10

### Decision

Command idempotency keys are globally unique.

An existing command is compatible with a repeated creation request
only when all original creation parameters match:

- Idempotency key.
- Target node ID.
- Command type.
- Payload version.
- Structural JSON payload.
- Priority.
- Maximum attempts.
- Original initial delay.
- Original validity duration.

Mutable execution state is excluded from compatibility comparison.

Compatible requests return the current persisted command snapshot
with newlyCreated set to false.

Incompatible requests are rejected with IDEMPOTENCY_CONFLICT.

### Consequences

Replaying a creation request does not allocate a new command,
reset lifecycle state, or consume another execution attempt.

Command creation idempotency does not guarantee exactly-once
remote execution.

---

## ADR-132 - Independent Transactional Creation and Conflict Recovery

**Status:** Accepted

**Date:** 2026-12-10

### Decision

Separate command creation orchestration from transactional persistence.

CommandCreationService uses transaction propagation NEVER.

CommandCreationTransaction uses REQUIRES_NEW with READ_COMMITTED
isolation.

The transactional creation operation:

1. Looks up the idempotency key.
2. Acquires the target node row lock when creation is necessary.
3. Rechecks the idempotency key.
4. Obtains authoritative server time.
5. Validates node eligibility.
6. Constructs a PENDING command.
7. Persists and flushes the new entity.
8. Returns an immutable result snapshot.

PostgreSQL enforces global idempotency uniqueness.

Concurrent insertion failures are classified using Hibernate
constraint metadata.

Recovery requires both SQLSTATE 23505 and the exact constraint
name uq_commands_idempotency_key.

Recovery executes only after the failed creation transaction
has rolled back.

The recovery operation uses an independent read-only transaction.

Compatible winning commands are returned as idempotent replays.

Incompatible winning commands produce IDEMPOTENCY_CONFLICT.

If no winning command is found, the original persistence
exception is propagated.

Unrelated persistence failures are not treated as idempotency
collisions.

### Consequences

Each service invocation performs at most one creation transaction
and one recovery transaction.

There are no automatic insertion retries.

The public service cannot participate in an existing caller
transaction.

Database uniqueness remains the final protection against
cross-node concurrent idempotency collisions.

---

## ADR-133 - Deterministic Command Creation Verification

**Status:** Accepted

**Date:** 2026-12-10

### Decision

Verify command creation through isolated unit tests and real
PostgreSQL integration tests.

Use committed node fixtures and independent worker threads for
concurrent transaction verification.

Use test-only synchronization barriers to deliberately exercise
cross-node idempotency uniqueness collisions.

Verify actual transaction rollback, collision classification,
conflict recovery and subsequent service operation.

Preserve existing command lifecycle and database constraint
regression coverage.

### Verification

- 351 additional automated tests.
- 551 focused command engine regression tests passed.
- 4547 full project regression tests passed.
- 139 automated test suites passed.
- Zero failures, errors or skipped tests.
- All creation test fixtures removed.
- Maven clean verify completed successfully.

### Limitations

Deterministic concurrency verification does not establish
production throughput or comprehensive stress-test performance.

Command execution, authenticated claiming, lease ownership
verification and automatic retry orchestration remain subsequent
development milestones.

## ADR-134: Authenticated Command Claiming Contract

Status: Accepted

Date: 2026-12-11

### Context

Registered Node Agents require a secure mechanism to retrieve
durable commands assigned to their node.

Command claiming must preserve command ownership, registration
epoch boundaries, execution attempt identity and lease deadlines.

### Decision

Introduce immutable CommandClaimRequest and CommandClaimResponse
contracts.

The request contains the current positive registration epoch.

The response contains:

- Command identity.
- Execution attempt identity.
- Target node identity.
- Registration epoch.
- Command type and payload version.
- Command payload.
- Current attempt number and maximum attempts.
- Raw execution lease token.
- Claim timestamp.
- Lease expiration timestamp.
- Command expiration timestamp.

Command payloads are defensively copied.

Execution lease tokens and command payloads are redacted from
the response object's diagnostic string representation.

### Consequences

Command allocation returns an immutable execution assignment.

The response does not expose the persisted execution lease hash.

The allocation contract does not guarantee exactly-once remote
execution.


## ADR-135: Secure Execution Lease Token Generation

Status: Accepted

Date: 2026-12-11

### Context

Execution attempts require independent proof of lease ownership.

Persisting raw execution lease tokens would expose reusable
credentials through database access.

### Decision

Generate execution lease tokens using 32 cryptographically
secure random bytes.

Encode tokens using canonical unpadded Base64URL encoding.

Persist only the lowercase SHA-256 hexadecimal token hash.

Use constant-time digest comparison for valid token and hash
verification operations.

Reject malformed or noncanonical tokens.

Redact raw tokens and hashes from diagnostic string
representations.

Reuse the existing SecretGenerator and SecretHasher components.

### Consequences

Raw execution lease tokens are returned to authorized Agents
but are not persisted in command_attempts.

Database access alone does not reveal the original lease token.

Lease token verification does not independently establish node
authorization, registration epoch validity or lease freshness.

Authenticated result processing will enforce these conditions
in subsequent milestones.


## ADR-136: Node-First Locking and Claim Eligibility

Status: Accepted

Date: 2026-12-11

### Context

Command claiming can race with node lifecycle operations and
credential rotation or revocation.

Authentication based on an outdated node snapshot could permit
allocation using invalid credentials.

### Decision

Acquire the target node's pessimistic write lock before
performing authoritative command claim authentication.

Validate:

- Node credential authenticity.
- Credential ownership.
- Node registration epoch.
- Node lifecycle status.
- Accepted heartbeat availability.
- Heartbeat freshness.

Reuse the existing node authentication and health policies.

Require an eligible READY node for NO_OP allocation.

Revalidate eligibility before committing command allocation.

Preserve the node-first locking order used by credential
management operations.

### Consequences

Command claiming and credential lifecycle operations serialize
through the target node row lock.

Committed credential revocation prevents subsequent claims
using that credential.

Credential operations that roll back do not permanently
invalidate the original credential.

Already committed execution assignments are not automatically
cancelled by credential rotation or revocation.


## ADR-137: Atomic Command Allocation

Status: Accepted

Date: 2026-12-11

### Context

Concurrent Agent polls must not allocate the same pending
command more than once.

Command status updates and execution attempt insertion must
succeed or fail together.

### Decision

Separate the public claiming service from the transactional
claiming implementation.

Use Propagation.NEVER on the claiming service boundary.

Use Propagation.REQUIRES_NEW with READ_COMMITTED isolation
for the allocation transaction.

Select eligible commands using PostgreSQL:

    FOR UPDATE SKIP LOCKED

Apply candidate ordering by:

1. Descending priority.
2. Ascending creation timestamp.
3. Ascending command identity.

Allocate at most one command per claim request.

Use the existing command lifecycle coordinator to transition
the command from PENDING to CLAIMED.

Increment the execution attempt count and persist the new
execution attempt within the same transaction.

Cap the execution lease deadline at the command expiration
deadline.

Use a default execution lease duration of 30 seconds.

Flush the managed command and execution attempt before
constructing the successful response.

Return the response through the service boundary only after
the allocation transaction commits.

### Consequences

A failed transaction rolls back both the command transition
and execution attempt insertion.

Concurrent polls cannot create duplicate active attempts for
the same command through the verified allocation path.

Locked candidates can be skipped in favor of another eligible
command.

An empty result does not necessarily mean the queue contains
no commands.

It means no command was allocated during that poll.

A repeated polling request can allocate a different command.

Exactly-once remote execution is not guaranteed.


## ADR-138: Strict Agent Command Claiming HTTP Contract

Status: Accepted

Date: 2026-12-11

### Context

Node Agents require an authenticated HTTP interface for
retrieving command execution assignments.

The endpoint must reject ambiguous or incorrectly typed
request values.

### Decision

Introduce the endpoint:

    POST /api/v1/agents/{nodeId}/commands/claim

Require canonical Bearer node credentials.

Use a dedicated CommandClaimController.

Preserve the existing registration and heartbeat controller
interfaces.

Accept a JSON object containing exactly one registrationEpoch
field.

Require the registration epoch to be a positive signed
64-bit integer.

Reject duplicate fields, unknown fields, trailing JSON tokens,
incorrect scalar types and numeric overflow.

Use an endpoint-specific ObjectReader rather than modifying
the shared application ObjectMapper.

Return HTTP 200 with a command assignment when allocation
succeeds.

Return HTTP 204 with an empty response body when no command
is allocated.

Apply Cache-Control: no-store to successful responses.

Reuse the global sanitized API error response infrastructure.

### Consequences

Malformed requests cannot reach the allocation service.

Existing registration and heartbeat JSON behavior remains
unchanged by the endpoint-specific parser configuration.

Sensitive execution assignment responses are marked as
non-cacheable.


## ADR-139: Deterministic Concurrency and Credential Race Testing

Status: Accepted

Date: 2026-12-11

### Context

Successful sequential tests cannot establish correctness
under competing database transactions.

Command allocation must remain consistent during concurrent
polling and credential lifecycle changes.

### Decision

Use real PostgreSQL integration tests with independent
worker transactions.

Use CyclicBarrier for coordinated competing claim requests.

Hold command row locks explicitly to verify SKIP LOCKED
behavior.

Use CountDownLatch and PostgreSQL blocking inspection to
verify credential lifecycle contention.

Test both commit and rollback outcomes.

Use a test-only synchronization spy during lease token
generation without replacing the real cryptographic operation.

Verify committed command states, attempt counts, credential
states and fixture cleanup.

### Consequences

The tested concurrency scenarios verify atomic allocation,
credential serialization and transaction rollback behavior.

The tests do not establish production throughput limits,
exhaustive transaction interleavings or exactly-once
remote execution.

Concurrency tests must run against the dedicated test
database without unrelated competing activity.


## ADR-140: Bounded Command Claim Request Reading

Status: Accepted

Date: 2026-12-11

### Context

Buffering an unrestricted HTTP request body before validation
can consume unnecessary application memory.

The command claim request requires only a small JSON object.

### Decision

Limit command claim request bodies to 1024 bytes.

Validate the authentication header before reading the request
body inside the controller.

Reject declared Content-Length values exceeding the limit.

Read at most 1025 bytes from the servlet input stream.

Reject actual request bodies exceeding 1024 bytes, including
requests with an unknown declared length.

Return HTTP 413 with the PAYLOAD_TOO_LARGE error code for
oversized authenticated requests.

Preserve sanitized error responses and cache prevention.

### Consequences

Application-level command claim request reading is bounded.

Exactly 1024 bytes is permitted when the request is otherwise
valid.

Invalid or missing authentication headers are rejected before
application-level body reading.

Server-level connection limits, network request timeouts,
rate limiting and actual chunked transport verification
remain separate infrastructure concerns.

## ADR-141 - Extensible Agent Command Execution

**Status:** Accepted

**Decision:** Introduce a command executor abstraction, dispatcher and structured execution outcomes. Initially support NO_OP only.

**Rationale:** New infrastructure operations can be introduced without coupling execution logic directly to the HTTP client or polling loop.

**Consequence:** Each additional command type requires explicit payload validation and an executor implementation.

## ADR-142 - Transactional and Idempotent Result Reporting

**Status:** Accepted

**Decision:** Validate authenticated command results and update command and attempt state within one database transaction. Accept matching authorized terminal result replays without repeating state transitions.

**Rationale:** Prevent partial completion and preserve durable result consistency.

**Consequence:** Result acknowledgement is idempotent, but external command side effects are not automatically exactly-once.

## ADR-143 - Independent Runtime Workers

**Status:** Accepted

**Decision:** Run heartbeat processing and sequential command polling as independent workers under AgentRuntimeSupervisor.

**Rationale:** Command processing should not prevent ongoing node health communication.

**Consequence:** Worker failures require coordinated shutdown and explicit recovery handling.

## ADR-144 - Heartbeat-Based Command Readiness

**Status:** Accepted

**Decision:** Release the command processing readiness gate only after an authenticated heartbeat confirms READY status.

**Rationale:** Prevent command processing before the Agent establishes operational communication with the Control Plane.

**Consequence:** The initial readiness gate is not a continuous health authorization mechanism. The Control Plane continues to enforce command claiming eligibility.

## ADR-145 - Conservative Handling of Uncertain Outcomes

**Status:** Accepted

**Decision:** Do not automatically retry uncertain command claim or result submission outcomes in D2.09.

**Rationale:** A lost response does not prove that the server transaction failed. Blind retries can introduce incorrect execution behavior.

**Consequence:** Bounded retries, lease expiration and recovery require dedicated handling in subsequent milestones.

**Amended by:** ADR-173, which repeats the submission of a result, but not its execution.

## ADR-146 - Two-Stage Automated Integration Verification

**Status:** Accepted

**Decision:** Execute the standard Maven regression and package the Agent before running the explicitly enabled real end-to-end suite.

**Rationale:** The Control Plane Maven module is built before the Node Agent. Integration orchestration must not introduce an artificial production dependency between the modules.

**Consequence:** The CI workflow requires a second verification stage using the freshly packaged Agent executable. The end-to-end test count is explicitly enforced.

## ADR-147 - Explicit Command Retry Safety Classification

**Status:** Accepted

**Date:** 2026-12-13

**Decision:** Automatically retry only command types explicitly
classified as safe to retry. Initially, NO_OP is the only
supported retry-safe command type.

**Rationale:** An expired execution lease does not establish
whether an external operation occurred.

**Consequence:** Unsafe or unknown command types require
reconciliation rather than blind execution retry.

## ADR-148 - Bounded Exponential Retry Backoff

**Status:** Accepted

**Date:** 2026-12-13

**Decision:** Calculate retry delays using an initial delay of two
seconds, a multiplier of two and a maximum delay of sixty seconds.
Enforce the existing command attempt budget and exclusive command
expiration deadline.

**Rationale:** Prevent unlimited retries and repeated immediate
execution attempts.

**Consequence:** A retry is scheduled only when its calculated
availability timestamp is strictly before command expiration.
Retry jitter remains future work.

## ADR-149 - Atomic Lease Recovery Transactions

**Status:** Accepted

**Date:** 2026-12-13

**Decision:** Recover each expired execution lease in an independent
READ_COMMITTED transaction using node, command and attempt lock
ordering. Revalidate ownership, current state and expiration after
locking. Commit attempt expiration and the resulting command state
atomically.

**Rationale:** Prevent partial recovery and conflicting state
transitions during concurrent claim, result and recovery operations.

**Consequence:** Failed recovery transactions preserve the previously
committed execution state. Duplicate recovery candidates are safely
revalidated.

## ADR-150 - Independent Pending Command Expiration

**Status:** Accepted

**Date:** 2026-12-13

**Decision:** Process overdue PENDING commands independently from
expired execution leases. Expire pending commands transactionally
without modifying previously completed attempt history.

**Rationale:** Pending commands may expire without ever receiving
an execution assignment, including commands awaiting retry.

**Consequence:** Expired pending commands cannot subsequently be
allocated through normal command claiming.

## ADR-151 - Bounded Deterministic Recovery Scanning

**Status:** Accepted

**Date:** 2026-12-13

**Decision:** Discover recovery candidates through deterministic
deadline and UUID keyset pagination. Retain independent scan
cutoffs and cursors across bounded recovery cycles.

**Rationale:** Avoid repeatedly processing only the first candidate
page and improve progress across larger recovery workloads.

**Consequence:** Candidate processing is bounded per cycle.
Pagination cursors are in-memory and may restart from the beginning
after a Control Plane restart.

## ADR-152 - Dedicated Autonomous Recovery Scheduler

**Status:** Accepted

**Date:** 2026-12-13

**Decision:** Execute recovery cycles through a dedicated
single-threaded scheduler using configurable fixed-delay execution.
Disable autonomous recovery in the standard test profile unless
explicitly enabled by a test.

**Rationale:** Separate recovery processing from node health
monitoring and metric retention while preserving deterministic
integration test behavior.

**Consequence:** Individual candidate failures are isolated.
Local scheduler execution is serialized. Distributed scheduler
leader election remains future work.

## ADR-153 - Single-Clock Integration Test Fixtures

**Status:** Accepted

**Date:** 2026-12-13

**Decision:** Use the application clock for database fixture
timestamps whenever subsequent domain operations depend on
application-generated timestamps.

**Rationale:** Independently generated PostgreSQL and Java
timestamps can cause invalid lifecycle ordering.

**Consequence:** Six existing command creation and claiming test
fixtures use explicit JDBC timestamp parameters. Production
timestamp validation remains unchanged.

Direct SQL constraint fixtures that do not depend on these
application-clock lifecycle operations may retain database-generated
timestamps.


## ADR-154 - Same-Directory Agent Restart Verification

**Status:** Accepted

**Date:** 2026-12-13

**Decision:** Verify Agent recovery by terminating an independent
packaged Node Agent process and starting a replacement process
using its original persisted Agent directory.

Preserve the existing identity and heartbeat sequence files.
Use a separate runtime output file for each process execution.

**Rationale:** Copying persisted state into a new directory
does not fully represent the normal process restart lifecycle.

Same-directory restart exercises the original persisted state,
process ownership boundary and heartbeat continuity behavior.

**Consequence:** Recovery tests verify node identity, registration
epoch, enrollment token usage and continued command processing.

Automatic operating-system process restart and recovery from
arbitrary persisted-state corruption remain outside this decision.

## ADR-155 - Deterministic Distributed Communication Fault Injection

**Status:** Accepted

**Date:** 2026-12-13

**Decision:** Introduce a test-only loopback HTTP proxy that can
intercept the first command result request before upstream
forwarding or intercept its successful upstream response.

Use bounded synchronization and isolated test resources.
Execute the real packaged Node Agent against the actual
Control Plane HTTP API and PostgreSQL database.

**Rationale:** A communication interruption can occur before
a server transaction commits or after it commits but before
the acknowledgement reaches the client.

These cases require different durable recovery outcomes and
must be verified independently.

Deterministic interception avoids relying exclusively on
arbitrary timing delays or production testing hooks.

**Consequence:** Distributed recovery tests can distinguish
abandoned execution attempts from successfully committed
results with lost acknowledgements.

The proxy is excluded from production runtime components.

Independent proxy tests and real distributed E2E tests remain
separate verification layers.

Exactly-once external execution and complete network partition
recovery are not established by this verification strategy.


## ADR-156 - Standalone Node Agent Packaging Integrity

**Status:** Accepted

**Date:** 2026-12-14

**Context:** The Node Agent is distributed locally as a
standalone shaded Java executable.

The initial shaded archive contained dependency module
descriptors and overlapping license and notice resources.

Some dependency attribution content was not preserved
in the resulting executable. Version-specific classes
were present without the Multi-Release manifest attribute.

**Decision:** Retain Maven Shade Plugin 3.6.1 for standalone
Node Agent packaging and apply the following configuration:

- Exclude root-level module-info.class entries.
- Exclude versioned module-info.class entries.
- Preserve existing signature metadata exclusions.
- Merge dependency META-INF/LICENSE resources.
- Merge dependency META-INF/NOTICE resources.
- Preserve service provider registrations using
  ServicesResourceTransformer.
- Preserve the Node Agent Main-Class manifest entry.
- Enable Multi-Release in the executable manifest.
- Retain ordinary version-specific dependency classes.

**Rationale:** The Node Agent runs as a standalone
classpath-based Java executable rather than a combined
named Java module.

Dependency module descriptors must not incorrectly
describe the complete shaded executable.

Required dependency attribution content and service
provider registrations must remain available.

The Multi-Release manifest attribute preserves the
intended Java version-specific class selection behavior.

**Alternatives considered:**

- Retain the original shaded packaging configuration.
- Discard overlapping dependency metadata.
- Suppress Maven Shade warnings without correcting
  the underlying packaging issues.
- Replace standalone packaging with separately
  distributed dependency JARs.

The original configuration and warning suppression
were rejected because they do not resolve the identified
metadata and manifest concerns.

Separate dependency distribution was not required for
the current standalone deployment model.

**Consequence:** The Node Agent remains a standalone
executable with its existing application entry point.

The corrected archive preserves the reviewed dependency
license and attribution content.

The remaining manifest overlap warning is accepted
within the inspected packaging configuration.

Module-path deployment is not supported by this
standalone shaded executable.

Dependency upgrades must trigger renewed packaging
integrity and metadata verification.

**Verification:**

- Packaging acceptance checks: 27/27 passed.
- Executable archive integrity: Passed.
- Duplicate archive entries: None detected.
- Module descriptors in shaded archive: 0.
- Multi-Release manifest attribute: true.
- Reviewed dependency LICENSE preservation: Passed.
- Reviewed dependency NOTICE preservation: Passed.
- Additional dependency license resources: 3/3 preserved.
- Service provider declarations: 3/3 preserved.
- Version-specific ordinary classes: 7/7 preserved.
- Standalone Node Agent runtime acceptance: Passed.

This decision does not establish comprehensive
third-party license compliance certification.

Detailed measurements are recorded in BENCHMARKS.md.


## ADR-157 - Explicit Mockito Java Agent Instrumentation

**Status:** Accepted

**Date:** 2026-12-14

**Context:** Mockito inline instrumentation previously
relied on dynamic Java agent attachment during test
execution.

Java 21 reported warnings concerning dynamic agent
loading and Mockito self-attachment.

Depending on dynamic attachment introduces avoidable
compatibility concerns for future Java runtime versions.

**Decision:** Configure explicit Mockito Java agent
loading for the Control Plane and Node Agent test JVMs.

Use Maven Dependency Plugin's properties goal during
the initialize lifecycle phase to resolve the existing
Mockito dependency JAR location.

Configure Maven Surefire with:

    <argLine>-javaagent:"${org.mockito:mockito-core:jar}"</argLine>

Preserve the existing Control Plane test JVM timezone
configuration.

Do not introduce Mockito instrumentation into the
Common module, which does not use Mockito.

Retain the existing Java, Mockito and dependency versions.

**Rationale:** Explicit startup instrumentation removes
the dependency on Mockito dynamically attaching an
agent after the test JVM has started.

Resolving the dependency location through Maven avoids
hardcoded machine-specific filesystem paths.

The correction remains isolated to automated test
execution and does not require production Java
source modifications.

**Alternatives considered:**

- Continue using dynamic Mockito self-attachment.
- Explicitly enable dynamic agent loading.
- Suppress instrumentation-related warnings.
- Replace the existing Mockito-based tests.
- Load Mockito explicitly during test JVM startup.

Explicit startup instrumentation was selected to
address the underlying compatibility concern without
unnecessary test rewrites.

**Consequence:** Control Plane and Node Agent tests
load Mockito as a Java agent when their Surefire
test JVMs start.

Production executable startup does not require
Mockito instrumentation.

The JVM class-data-sharing warning observed during
instrumented testing is accepted.

Class-data sharing is not deliberately disabled
to suppress this warning.

Future code-coverage instrumentation, including
JaCoCo integration, must compose its Java agent
arguments with the existing Surefire configuration.

**Verification:**

Targeted regression with dynamic agent loading disabled:

| Test suite | Tests passed |
|---|---:|
| CommandClaimServiceTest | 8 |
| CommandPollingLoopTest | 68 |
| Total | 76 |

Failures: 0.

Errors: 0.

Skipped tests: 0.

No Mockito self-attachment or dynamic agent-loading
warnings were observed in the supplied targeted
verification output.

The complete Linux regression also passed with
dynamic Java agent loading disabled.

| Module | Tests passed | Test suites |
|---|---:|---:|
| Common | 189 | 3 |
| Control Plane | 3793 | 155 |
| Node Agent | 5056 | 69 |
| Total | 9038 | 227 |

Distributed E2E acceptance: 20/20.

The distributed scenarios and targeted instrumentation
tests are included within the complete regression
inventory and are not additional test cases.

Complete warning output was not retained for every
final verification invocation.

The observed regression duration reduction is not
attributed exclusively to the instrumentation change
without controlled repeated measurements.

Detailed measurements are recorded in BENCHMARKS.md.


## ADR-158 - Workload Runtime Abstraction

**Status:** Accepted

**Date:** 2026-12-14

**Context:** The Node Agent must manage containers without
coupling command execution to one container engine.

**Decision:** Introduce the WorkloadRuntime interface in the
com.cloudforge.agent.workload package of the node-agent
module, with start, stop, restart and inspect operations.

Container names, labels, arguments and response formats
remain inside the runtime implementation.

Represent a workload request using WorkloadSpec, which can
express only an identity, an image, resource limits and
published ports.

Require every image reference to carry a tag or digest.

**Rationale:** Privileged mode, mounts, entrypoints and raw
runtime arguments have no representation in the contract,
so a remote payload cannot request them.

**Consequence:** Supporting a new container option requires
an explicit, reviewed contract change.


## ADR-159 - Explicit Uncertain Runtime Outcomes

**Status:** Accepted

**Date:** 2026-12-14

**Context:** A container operation can take effect even when
the Agent does not receive its response.

**Decision:** Return runtime results as a sealed
WorkloadOutcome with Succeeded, Failed and Uncertain cases.

Use Failed only when the operation definitively did not
succeed. Use Uncertain for timeouts, lost connections and
unverifiable responses.

Require the caller to supply a positive time budget for
every operation. Implementations do not retry.

The Agent must not report an uncertain outcome as a failed
command. The execution lease expires instead and recovery
inspects the actual container.

**Rationale:** Reporting an uncertain start as failed could
release resources that a running container still uses.

**Consequence:** An uncertain operation must be inspected
before it is repeated. Recovery of container commands in
the RECONCILING state belongs to D3.10.


## ADR-160 - Docker CLI Integration

**Status:** Accepted

**Date:** 2026-12-14

**Context:** The Agent requires access to the local Docker
Engine. The Java 21 HTTP client does not support Unix domain
sockets, so using the Docker API requires an additional
dependency.

**Decision:** Execute the Docker CLI through ProcessBuilder
using a fixed executable and a validated argument list.

Do not use a shell. Do not add a Docker client library.

**Consequence:** The adapter must bound execution time and
output, drain both output streams and classify exit codes.


## ADR-161 - Workload Identity and Container Ownership

**Status:** Accepted

**Date:** 2026-12-14

**Context:** The development Docker host also runs containers
that do not belong to CloudForge.

**Decision:** Identify a workload by node ID, workload ID and
generation, independently of command and attempt IDs.

Name containers cloudforge-<workloadId> so that the Docker
name constraint prevents duplicates.

Record node, workload, generation and specification
fingerprint as container labels.

Change a container only when its labels match. Report any
other container using the same name as WORKLOAD_CONFLICT.

**Consequence:** Foreign or incompatible containers are never
adopted, replaced or deleted automatically.


## ADR-162 - Docker Outcomes Based on Observed State

**Status:** Accepted

**Date:** 2026-12-14

**Context:** The Docker CLI returned exit code 1 for every
error examined: an absent container, a name conflict, a port
conflict, a missing image and an unreachable daemon. It can
also report success for a container that exits immediately.

**Decision:** After every create, start, stop or restart
request, inspect the container and derive the outcome from
its observed state.

Use error text only to select the reason of a failure that
the observed state has already established, and to recognize
an absent container.

Report a failed inspection as RUNTIME_UNAVAILABLE before any
change was requested, and as CONNECTION_LOST afterwards.

Accept a start or restart only if the container is running,
its start time changed and every requested port is in effect.

Reconnect a container that lost its network before starting
it. Docker 29.4.1 detaches a container permanently when its
start fails because of a port conflict. It then reports later
starts as successful, although no port is reachable.

Report paused, restarting, removing and dead containers, and
incomplete or truncated inspection output, as
UNVERIFIABLE_RESPONSE.

**Rationale:** A container that started despite a lost
response is reported as running instead of failed.

**Consequence:** Each operation needs between one and eight
Docker commands, which share a single time budget.

A container that exits after its final inspection is still
reported as started. Detecting this belongs to D3.09.


## ADR-163 - Fixed Container Safety Options

**Status:** Accepted

**Date:** 2026-12-14

**Context:** Remote requests must not influence how strongly
a container is isolated from the node.

**Decision:** Create every container with constant options:

- CPU and memory limits from the specification, no
  additional swap and at most 256 processes.
- The no-new-privileges security option.
- Published ports bound to 127.0.0.1 only.
- No Docker restart policy.
- Container logs limited to three files of 10 MB.

Run the Docker CLI with a fixed daemon address and pass on
only the HOME and PATH environment variables.

Never remove a container automatically.

**Rationale:** A Docker restart policy would start containers
without a decision by the Control Plane.

**Consequence:** Workloads are reachable only from their own
node. External access requires the planned gateway.

Stopped containers keep using disk space until a removal
operation is designed.


## ADR-164 - Concurrent and Repeated Workload Operations

**Status:** Accepted

**Date:** 2026-12-14

**Context:** A Docker request can continue after its client
was stopped. A replacement execution attempt can therefore
overlap with an abandoned one, even in another process.

**Decision:** Keep no workload state in Agent memory. Rely on
the unique container name as the only creation lock, because
it also covers requests that the Agent can no longer control.

After a name conflict, continue with the existing container
if its identity and specification match.

After a name conflict without a visible container, repeat the
creation until the other creation is complete or abandoned.
The time budget of the operation is the limit.

**Rationale:** A lock inside the Agent would not protect
against an abandoned request or an Agent restart.

Docker can reserve a name before the container is visible.
With six competing requests, an immediate inspection missed
the container after 200 of 200 conflicts on Docker 29.4.1 and
after 0 of 60 on Docker 29.10.0.

**Consequence:** Repeating a start is safe after any lost
response. Conflicting operations on one workload, such as
start and stop, are not ordered here. The Control Plane must
allow only one active command for each workload.


## ADR-165 - Workload Persistence Model

**Status:** Accepted

**Date:** 2026-12-14

**Context:** A deployment must survive restarts of the Control
Plane, and a repeated request must not create a second
container.

**Decision:** Store projects, applications, immutable
releases, deployments and workloads in separate tables. One
deployment creates exactly one workload on one node.

Every accepted deploy request creates a new release. A
changed image, limit or port is therefore never applied to an
existing container.

Keep the desired state of the Control Plane and the observed
state of the Agent in separate columns. The observed state is
empty until the first report.

Store the idempotency key and a SHA-256 fingerprint of the
request with the deployment.

**Rationale:** A single status column could not distinguish a
requested stop from a crash, or a missing report from a
failure.

**Consequence:** Replicas, updates of a running workload and
moving a workload to another node are not supported. They
require additional workload generations and placement rules.


## ADR-166 - Database-Enforced Workload Rules

**Status:** Accepted

**Date:** 2026-12-14

**Context:** Several Control Plane transactions may act on one
workload or node at the same time.

**Decision:** Use partial unique indexes to allow one active
reservation and one unfinished command per workload, and one
active reservation per node and host port.

Use composite foreign keys on workload and node, so a command
or reservation cannot refer to a different node than its
workload.

Keep released reservations and state events as history.

**Rationale:** These rules hold even if application code misses
a lock. A conflicting transaction fails instead of storing an
invalid state.

**Consequence:** Node capacity is a sum over several rows and
still requires the node row lock. History tables grow without
a retention rule, which must be added before long-term use.


## ADR-167 - Resource Units and Capacity Model

**Status:** Accepted

**Date:** 2026-12-14

**Context:** The Control Plane promises resources and Docker
enforces them. Both must use the same numbers.

**Decision:** Use CPU millicores and memory MiB everywhere, as
node registration already does. Keep the validated image,
limit and port types in the common module, so both
applications apply one set of rules.

| Value | Minimum | Maximum |
|---|---:|---:|
| CPU | 10 millicores | 1,024,000 millicores |
| Memory | 6 MiB | 16,777,216 MiB |

The minimums are the smallest values Docker accepts. The
maximums only reject implausible input. There are no default
limits, so every request states its resources.

Convert exactly, without floating point: one millicore is
1,000,000 Docker nano CPUs and one MiB is 1,048,576 bytes.

Compare the limits reported by Docker with the specification
before a container is accepted or started. A container with
different limits is a WORKLOAD_CONFLICT.

Capacity is calculated as follows:

    allocatable = registered capacity - host headroom
    available   = allocatable - active reservations

Reported utilization is never used for placement, because an
idle container may use its full limit later. A stopped
workload holds no reservation. A workload with an unknown
state keeps its reservation.

**Rationale:** A limit changed with docker update leaves the
fingerprint label unchanged, so the label alone cannot prove
that the requested limits apply.

**Consequence:** A restart command carries no specification
and does not compare limits. Two Agents on one host register
its capacity twice, so this setup is suitable for tests only.


## ADR-168 - Atomic Deployment Creation

**Status:** Accepted

**Date:** 2026-12-14

**Context:** A deployment consists of a release, a deployment,
a workload, a resource reservation and a start command. A part
of it alone would be a leaked reservation or a container that
nobody requested.

**Decision:** Create all five records in one transaction for
one candidate node. Every transaction uses this lock order:

    application -> node -> command -> attempt
                -> workload -> reservation

The application lock orders release numbers and repeated
requests. The node lock makes the sum of active reservations
stable, so capacity is checked and reserved without a gap.

Read the clock after the node lock was granted and check the
node again. A node that was disabled or became suspect during
the wait is rejected.

The reservation service joins an existing transaction only and
refuses a node that is not locked.

Use the idempotency key of the request for the start command
as well. The same key with different content is a conflict.

**Rationale:** Correctness does not depend on a single
scheduler thread, so several deployments can run in parallel.
The partial unique indexes of ADR-166 remain as a second
barrier.

**Consequence:** Deployments on one node are serialized for the
duration of a short transaction without network calls. A
rejected request stores nothing, including no pending
deployment.


## ADR-169 - Capacity-Aware Node Selection

**Status:** Accepted

**Date:** 2026-12-14

**Context:** The Control Plane must choose a node for each
workload while other deployments, heartbeats and failures
change the same nodes.

**Decision:** Separate the proposal from the decision.

The node selector reads all nodes without locks. It removes
nodes that are not ready, not reconciled, without a fresh
heartbeat, without enough free resources or with the requested
host port in use. The remaining nodes are ordered by the share
that stays free after the placement:

    share = min(free CPU / total CPU, free memory / total memory)

The largest share comes first and the node ID decides between
equal nodes, so the same input gives the same order.

The deployment transaction then locks one node after the other,
checks it again and commits on the first one that still fits.
Every node is tried once.

**Rationale:** Balancing by the scarcer resource avoids nodes
that have free memory but no free CPU. Locking only the chosen
node keeps deployments on other nodes independent.

**Consequence:** Concurrent requests may prefer the same node
and continue with the next one after a rejection. A request is
rejected immediately if no node fits. There is no queue,
priority, affinity or movement of running workloads.


## ADR-170 - Operator Access to the Deployment API

**Status:** Accepted

**Date:** 2026-12-14

**Context:** Whoever can create a deployment runs software on
every node. Node credentials must not allow that, and a user
management is outside the scope of Day 03.

**Decision:** Protect every deployment path with one operator
token of 32 random bytes. The Control Plane knows only its
SHA-256 hash, taken from CLOUDFORGE_OPERATOR_TOKEN_HASH. The
comparison takes constant time and happens before the request
body is read.

Without a configured hash the Control Plane refuses all
deployment requests and writes a warning at startup.

A test lists all registered paths and fails if a new path is
neither an Agent nor a health path and is not protected.

**Rationale:** A refused request is the safe default for a
missing setting. The hash in the configuration does not allow
anybody to call the API.

**Consequence:** There is one shared operator identity without
roles. Changing the token requires a restart. Plain HTTP stays
limited to the local host by the server address.


## ADR-171 - Deployment Operations and Release of Resources

**Status:** Accepted

**Date:** 2026-12-14

**Context:** Operators must be able to stop and restart a
deployment. The reserved resources must not become available
while the container may still be running.

**Decision:** Store the requested state and one command in the
same transaction, with the node locked. A workload can have one
unfinished command. Another request is rejected until then.

Release the resources only in the transaction that accepts a
successful stop result. The result must contain the state that
the Agent read from Docker, and RUNNING is not accepted.
A failed start, a failed stop and an expired lease release
nothing.

A restart sends WORKLOAD_RESTART only if the resources are
reserved and the last command succeeded. In all other cases it
sends WORKLOAD_START, which also creates a missing container.
A stopped deployment must reserve its resources again and can
be rejected.

**Rationale:** Reserving too long only wastes capacity.
Releasing too early would allow more containers than the node
can run.

**Consequence:** A deployment whose start failed occupies its
resources until it is stopped. Stopped containers are kept on
the node and are never deleted automatically.


## ADR-172 - Execution of Workload Commands by the Agent

**Status:** Accepted

**Date:** 2026-12-14

**Context:** Pulling an image can take minutes, but a command
lease lasted 30 seconds. The result of a container operation
can also be unknown, for example after a timeout.

**Decision:** Give workload commands a lease of five minutes.
The Agent uses the remaining time minus 20 seconds for the
container operation and keeps the rest for the result.

Report a definitive failure as FAILED with its reason name.
Do not report an unknown outcome. Its lease expires and the
Control Plane decides:

| Command | After an expired lease |
|---|---|
| WORKLOAD_START | Repeated, finds an existing container |
| WORKLOAD_STOP | Repeated, has no effect on a stopped container |
| WORKLOAD_RESTART | Kept as RECONCILING, because repeating it would interrupt a healthy container |

Allocate WORKLOAD_START and WORKLOAD_RESTART only to a
reconciled node. WORKLOAD_STOP is allowed before, because it
cannot create a second container.

**Rationale:** The start operation of ADR-162 finds the
container of an earlier attempt, so repeating it is safe.

**Consequence:** A RECONCILING restart blocks other operations
of its deployment until the inventory of D3.10 resolves it. An
Agent executes one command at a time, so a slow image delays
the commands that follow.


## ADR-173 - Agent Continues After Temporary Failures

**Status:** Accepted, amends ADR-145

**Date:** 2026-12-14

**Context:** One lost HTTP response ended the Agent process.
The containers kept running, but nothing could stop them or
report their state until somebody started the Agent again.

**Decision:** Submit a result again after a temporary failure
until its lease ends. The Control Plane answers a repeated
result with the stored acknowledgement. Never execute the
command again for this purpose.

Continue polling after temporary claim failures, a conflicting
result, an assignment that arrived too late and an unknown
outcome. Wait 2 to 30 seconds between failures.

Rejected credentials, a different registration, invalid
responses and unexpected errors still end the Agent.

**Rationale:** Repeating a submission has no side effects,
because attempt, lease token and content identify it.

**Consequence:** An Agent whose clock is behind the Control
Plane rejects its assignments and logs the reason. Clocks must
be synchronized.


## ADR-174 - Workload Status Reports

**Status:** Accepted

**Date:** 2026-12-15

**Context:** The Control Plane knows the desired state of each
workload, but a command result describes one moment only. A
container can stop, restart or disappear later without any
command.

**Decision:** The Agent reports container states in a separate
request, POST /api/v1/agents/{nodeId}/workloads/status, from
its own thread. It reports every 15 seconds and soon after each
start, stop or restart. One report names up to 100 workloads;
more workloads use several reports.

A report takes its sequence from the persisted counter of the
heartbeats, so all messages of a node carry one increasing
sequence. The Control Plane accepts a report only for the
current registration epoch and with a sequence above the last
accepted report. A failed report is not sent again: the next
one reads the runtime again and uses a new sequence.

The Control Plane answers each workload with RECORDED,
UNCHANGED, STALE_GENERATION or UNKNOWN_WORKLOAD. A workload of
another node gets the same answer as an unknown one. Only a
changed state, container ID or exit code writes a workload
event. The observation time is the time the Control Plane
received the report.

The observed state comes only from these reports, never from
command results.

**Rationale:** A separate request keeps heartbeats small and
independent of Docker. Sharing the heartbeat counter needs no
new file on the node, and one reporting thread keeps readings
in order.

**Consequence:** While the Agent and Docker respond, an
observation is about 15 seconds old at most. Containers that
disappeared while the Agent was not running are not reported
as absent; the inventory of D3.10 finds them.


## ADR-175 - Reading Workload State on the Node

**Status:** Accepted

**Date:** 2026-12-15

**Context:** Docker also shows containers that are paused,
restarting, being removed or dead, and the list can change
while the Agent reads it. A wrong ABSENT could later lead to a
second container for the same workload.

**Decision:** List only containers with the CloudForge label
and the label of this node, inspect each one and take the
workload identity from its labels. Report created, running and
exited containers.

A container in another state, or several containers for one
workload, leave the workload undetermined: it is not reported
and keeps its last observation.

Report ABSENT only for a workload that an earlier report of the
same Agent process contained and whose container a complete
listing no longer finds. If Docker cannot be reached, does not
answer in time or returns a container that cannot be read, send
no report.

**Rationale:** Reporting nothing is safe, because the last
observation remains and its time shows its age.

**Consequence:** A paused container keeps its last reported
state until it runs again or disappears.


## ADR-176 - Workload Inventories

**Status:** Accepted

**Date:** 2026-12-15

**Context:** A status report names only containers that the
Agent sees, and ABSENT only for those the same Agent process saw
before. After a registration, an Agent restart or a time as
UNREACHABLE, the Control Plane cannot tell which containers
exist on the node.

**Decision:** The Agent sends its complete listing as an
inventory, POST /api/v1/agents/{nodeId}/workloads/inventory.
It names every container with a state, every workload whose
container has no reportable state, and the number of
containers with the labels of the node but without a valid
workload identity. A workload of the node that the inventory
does not name has no container.

The Agent sends an inventory at start, every five minutes and
when a heartbeat answer says that the node requires
reconciliation, but not more than every 30 seconds. The
inventory replaces the regular report of that cycle. One
inventory names up to 500 containers and is never split.

Inventories follow the epoch and sequence rules of ADR-174 and
share last_report_sequence with status reports.

**Rationale:** Only a complete listing proves that a container
is absent. A shared sequence keeps reports and inventories in
the order in which the Agent read the runtime.

**Consequence:** A node with more than 500 CloudForge
containers sends no inventory; the Agent logs
TOO_MANY_CONTAINERS and the node stays unreconciled.


## ADR-177 - Comparing an Inventory with the Desired State

**Status:** Accepted

**Date:** 2026-12-15

**Context:** An inventory can show a missing container, a
stopped container that should run, an older generation or a
container that belongs to no workload.

**Decision:** The Control Plane compares each workload of the
node with the inventory and counts it as matching, missing,
mismatched or uncertain. A container of no workload of this
node is counted as unexpected.

It records the observations, ABSENT for a missing container,
and writes a workload event for each change. It creates no
container, stops none and removes none. A missing workload
keeps its reservation. A container of another generation is
counted, not recorded. A workload without a reportable state
keeps its last observation.

**Rationale:** An automatic start could create a second
container for a workload whose state is unknown, and an
automatic removal could destroy containers that CloudForge does
not own.

**Consequence:** A missing or mismatched workload stays so
until the operator restarts or stops it.


## ADR-178 - Completing Reconciliation

**Status:** Accepted

**Date:** 2026-12-15

**Context:** A node requires reconciliation after registration
and after it was unreachable, and receives no new start while
it does. A restart without result stays RECONCILING and blocks
further operations on its deployment.

**Decision:** An accepted inventory completes reconciliation
when it finds no untracked container: no running or
undetermined container without an active reservation, and no
container without a valid workload identity.

An inventory never requires reconciliation again. Only
registration and a recovery from UNREACHABLE do.

Every WORKLOAD_RESTART of the node in RECONCILING becomes
FAILED with an accepted inventory. The inventory shows the
state that the restart left behind, and the deployment accepts
a new operation.

**Rationale:** An untracked container uses resources that no
reservation accounts for, so new workloads could overload the
node. An inventory that required reconciliation again could
race with a stop result committed after the listing was read.

**Consequence:** A container that appears after reconciliation
is counted in the next inventories but does not stop new
starts on the node.


## ADR-179 - Real Workload Lifecycle Verification

**Status:** Accepted

**Date:** 2026-12-15

**Context:** The workload commands, status reports and
inventories were verified separately against PostgreSQL, a
scripted Docker command runner and a real Docker engine. None
of these tests showed that an operator request reaches a real
container through a packaged Agent.

**Decision:** The distributed E2E gate also deploys nginx
containers through the operator API to packaged Agents that run
as separate processes and use the Docker engine of the host.
It checks the HTTP answer of the container, a restart, a stop
that releases the reservation, a container removed outside
CloudForge, placement on two nodes, the reconciliation of a
node that was unreachable, and that unauthorized, oversized,
repeated and concurrent requests create no extra container.

The tests shorten the heartbeat interval and the node timeouts
to 2, 8 and 12 seconds. They remove only the containers that
carry the label of one of their nodes, and only their own
database rows.

The gate runs in the existing E2E step and requires 25 passed
tests: 20 command tests and 5 workload tests.

**Rationale:** Only the complete path shows that the parts
agree: API, scheduler, command lease, Agent, Docker, status
report and inventory.

**Consequence:** The E2E step needs a reachable Docker engine
and pulls nginx:alpine when it is missing. Both Agents of a
test share one Docker engine and register its capacity twice,
which ADR-167 allows for tests only. The Control Plane runs
inside the test process, so a restart of the Control Plane
process is not part of these tests.

## ADR-180 - Day 03 Final Acceptance

**Status:** Accepted

**Date:** 2026-12-15

**Context:** The Day 03 completion gate requires that real
container deployment works through the API, that tests show
no duplicate containers or over-allocation, and that state
survives a restart. The E2E tests run the Control Plane inside
the test process, so they cannot restart it. The development
database holds data that must not be changed by a test.

**Decision:** The final acceptance runs the complete regression
with the E2E and Docker tests enabled. It migrates a pg_dump
copy of the development database in a temporary PostgreSQL
container instead of the database itself.

scripts/demo-workload-lifecycle.sh stops the packaged Control
Plane while a deployment runs and starts it again. It requires
the deployment to be RUNNING, an accepted Agent heartbeat and
exactly one container for the workload before it restarts and
stops the container.

Before every push, the common and Agent suites also run five
times on two CPUs, and the complete E2E gate runs three times.
E2E tests wait for an Agent log line instead of reading it once.

**Rationale:** Only a separate process can be restarted. A copy
shows that V4 applies to existing data and leaves the
development database unchanged. An Agent test that depended on
thread scheduling passed locally and failed in CI, and two E2E
tests read an Agent log line before the Agent had written it.
Repeated runs make such tests visible before a push.

**Consequence:** The Control Plane restart is verified by a
script, not by CI. The development database stays at V3 until
the next Control Plane start.

## ADR-181 - Gateway Module and Process

**Status:** Accepted

**Date:** 2026-12-15

**Context:** Day 04 adds load balancing, failover and rate
limiting in front of the deployed workloads. The Control Plane
holds the authoritative state and must stay responsive when
application traffic is high or a backend is slow.

**Decision:** A new Maven module, gateway, builds a separate
plain Java process. It uses the HTTP server and client of the
JDK, Jackson and no Spring, like the Node Agent. It listens on
127.0.0.1:8090 by default and accepts only loopback listener
addresses. Requests run on virtual threads, and a semaphore
limits the routed requests handled at the same time.

**Rationale:** Application traffic stays out of the Control
Plane process. A process without Spring starts quickly and
keeps the gateway small. A loopback listener matches the
loopback-only container ports of Day 03.

**Consequence:** The reactor has four modules and the build
produces a third executable jar. One gateway instance runs at
a time. TLS and a public listener are not supported.

**Amended by:** ADR-188, which runs requests on platform threads.

## ADR-182 - Gateway Routing Contract

**Status:** Accepted

**Date:** 2026-12-15

**Context:** The gateway needs a request path that names the
application without a DNS name per application, and it must
not forward requests whose path could reach another route.

**Decision:** /apps/{project}/{application}/{rest} routes to
the application. The names follow the resource name rule of
the Control Plane. The backend receives /{rest} and the
original query without decoding. Targets with dot segments,
also percent-encoded, and absolute-form targets are rejected
with 400. GET, HEAD, POST, PUT, PATCH, DELETE and OPTIONS are
forwarded; other methods receive 405 with an Allow header.
/gateway/health answers {"status":"UP"} and needs no free
request slot.

Errors of the gateway have the body
{timestamp, status, code, message} with a fixed message per
code and Cache-Control: no-store. The codes are
INVALID_REQUEST, ROUTE_NOT_FOUND, METHOD_NOT_ALLOWED,
PAYLOAD_TOO_LARGE, RATE_LIMITED, INTERNAL_ERROR, BAD_GATEWAY,
NO_HEALTHY_BACKEND, GATEWAY_BUSY and GATEWAY_TIMEOUT.

**Rationale:** A path prefix needs no name resolution. Dot
segments could change the route after normalization by the
backend. Fixed messages never reveal backend addresses or
exception details.

**Consequence:** Applications receive paths without the
prefix. Links that an application builds from its own root
do not include the prefix.

## ADR-183 - Gateway Backends from the Control Plane

**Status:** Accepted

**Date:** 2026-12-15

**Context:** The gateway must know which workloads serve an
application. The Control Plane owns that state. The gateway
must not read PostgreSQL, and node hostnames are reported by
the Agents and are not trusted.

**Decision:** The Control Plane offers a read-only endpoint,
GET /api/v1/gateway/routes, protected by its own gateway
token, stored as a hash like the operator token. It returns
the RUNNING workloads on READY nodes with their deployment,
creation time and host port. The gateway builds
127.0.0.1:hostPort itself and polls the endpoint every two
seconds. It keeps the routes in memory and replaces them with
each complete answer. A failed poll keeps the last routes.

**Rationale:** One read endpoint keeps the Control Plane the
only owner of the state and needs no migration. Building the
backend address from the host port alone means that a node
cannot point the gateway to another host.

**Consequence:** Route changes reach the gateway within about
one poll interval. All backends must run on the host of the
gateway, which matches the single-host development setup.

## ADR-184 - Gateway Backend Health and Failover

**Status:** Accepted

**Date:** 2026-12-15

**Context:** A RUNNING workload can still fail to answer. The
gateway must stop sending traffic to it quickly and must not
send traffic to a backend that was never seen to answer.

**Decision:** The gateway probes each backend every second
with a timeout of 500 ms. A new backend is UNKNOWN and is not
selected until a probe succeeds. Three failed probes in a row
make it UNHEALTHY, and two successful probes in a row make it
HEALTHY again. A route uses round robin over its healthy
backends or active-backup. In active-backup the oldest
deployment of the application is the primary, ties broken by
deployment identifier, and it receives traffic again after two
successful probes. A failed request is not retried on another
backend. Without a healthy backend the gateway answers 503,
for a failed connection 502 and for a timeout 504.

**Rationale:** Retrying could repeat a request that the
backend already processed. Waiting for a successful probe
avoids sending traffic to a container that is still starting.

**Consequence:** Requests that reach a backend in the second
before a failed probe can fail. Probe results of a removed
backend are ignored.

## ADR-185 - Gateway Rate Limiting Identity and Policy

**Status:** Accepted

**Date:** 2026-12-15

**Context:** A rate limit needs a client identity that the
client cannot choose. X-Forwarded-For is set by the client
unless a trusted proxy replaces it.

**Decision:** Each route has a token bucket per client
address. The client address is the TCP peer address.
X-Forwarded-For is used only when the peer is a configured
trusted proxy; none is configured by default. The limiter runs
before the request is forwarded. A rejected request receives
429 with Retry-After in whole seconds, rounded up. The table
holds at most about 10,000 buckets. It removes only buckets
that are full and idle, and when it is full, new clients share
one overflow bucket.

**Rationale:** A peer address cannot be forged on an
established TCP connection. Removing only full buckets never
gives a limited client new tokens. The overflow bucket keeps
memory bounded under many client addresses.

**Consequence:** Clients behind one untrusted proxy share one
bucket. Limits apply to one gateway instance only.

## ADR-186 - Gateway Resource Bounds

**Status:** Accepted

**Date:** 2026-12-15

**Context:** A gateway that accepts every request can run out
of threads, memory or connections when clients or backends are
slow.

**Decision:** The gateway reads its configuration from
CLOUDFORGE_GATEWAY_* variables with bounded values: listener
host and port, Control Plane URL, connect timeout 1 s, request
timeout 10 s, request body limit 1 MiB and at most 64 routed
requests at the same time. A request above the limit of
concurrent requests receives 503 GATEWAY_BUSY with
Retry-After: 1. A body above the limit receives 413. The Control
Plane URL may use plain HTTP only for loopback hosts and may
not contain credentials, a path, a query or a fragment.
Configuration errors never repeat a configured value.

**Rationale:** Fixed bounds make memory and connection use
predictable. Rejecting early is cheaper than queueing work
that would time out.

**Consequence:** Larger uploads and higher concurrency need
configuration changes and a restart of the gateway.

## ADR-187 - Gateway Reverse Proxy Forwarding

**Status:** Accepted

**Date:** 2026-12-15

**Context:** The gateway must pass requests to a backend and the
answers back without letting either side control the connection
of the other, and without hiding an incomplete answer from the
client.

**Decision:** The gateway forwards with the HTTP client of the
JDK over HTTP/1.1, without a proxy and without following
redirects. It reads a request body up to the configured limit
before it contacts the backend; a larger declared or chunked
body receives 413. It removes the hop-by-hop headers and every
header that Connection names in both directions. The backend
receives its own address as Host, and X-Forwarded-For with the
TCP peer address, X-Forwarded-Host with the original Host and
X-Forwarded-Proto; the gateway removes these headers and
Forwarded when the client sends them. The response body is
streamed and flushed after every read.

The request timeout covers the whole exchange with the backend.
Before the response headers arrive, a timeout receives 504, a
refused connection and a malformed answer 502. After the
headers, a stalled or broken backend makes the gateway close the
client connection without completing the answer. A failed
request is not retried.

**Rationale:** Hop-by-hop headers describe one connection only.
Forwarded headers from a client could forge its address. A
closed connection shows the client that the answer is
incomplete; ending a chunked answer normally would not.

**Consequence:** Request bodies are held in memory, at most the
concurrency limit times the body limit: 64 MiB by default.
Protocol upgrades such as WebSocket are not forwarded.

## ADR-188 - Gateway Request Threads

**Status:** Accepted

**Date:** 2026-12-16

**Context:** ADR-181 ran every gateway request on a virtual
thread. The HTTP server of JDK 21 writes responses inside
synchronized methods. A virtual thread that waits there for a
slow client keeps its carrier thread, and there are only as
many carriers as processors. On one processor, a backend
answer of 8 MiB and a client that did not read its answer both
stopped every other request, including /gateway/health.

**Decision:** The gateway listener runs requests on a pool of
platform threads: one for each permit of
CLOUDFORGE_GATEWAY_MAX_CONCURRENT_REQUESTS and 16 more for
health checks and quick answers. Up to 256 further requests
wait in a queue; beyond that, the listener closes new
connections. Idle threads end after 30 seconds. The HTTP client
of the proxy uses its default executor.

**Rationale:** A platform thread that waits for a client blocks
only itself. The extra threads keep health checks and 503
answers available while every permit is in use.

**Consequence:** With the default limit the gateway uses at most
80 request threads. Every gateway test also runs on one
processor before a push.

**Amendment (2026-12-16):** The listener of the JDK writes the
headers and the body of an answer separately and leaves Nagle's
algorithm on unless sun.net.httpserver.nodelay is set. On a
keep-alive connection, the last part of every answer waited for
the delayed acknowledgement of the client: in Ubuntu WSL, about
44 ms for each /gateway/health answer and 48 ms for each proxied
answer. The gateway now sets the property to true before it
creates its listener, unless it was set explicitly. The JDK reads
it once per process, when the first listener is created.

## ADR-189 - Gateway Route Updates

**Status:** Accepted

**Date:** 2026-12-16

**Context:** ADR-183 gives the gateway its backends from GET
/api/v1/gateway/routes. An answer can be damaged, delayed or
missing, and the gateway token must not leak to another host.

**Decision:** The gateway token is a separate secret. The
Control Plane stores only its SHA-256 hash in
CLOUDFORGE_GATEWAY_TOKEN_HASH and refuses every request without
it; the operator token and node credentials are refused on this
path, and the gateway token is refused on every other path. The
gateway reads the raw token from CLOUDFORGE_GATEWAY_TOKEN; without
it, the gateway starts without routes.

The gateway polls every two seconds by default, one poll at a
time, without following redirects, and refuses answers above
4 MiB. It replaces its routes only with a complete valid answer.
An answer with any invalid part is refused as a whole, and an
answer older than the routes in use is ignored, so a removed
backend cannot return. A failed poll keeps the routes in use.
The first failure of a series and the recovery are logged.

**Rationale:** A separate token limits the gateway to reading
routes. Refusing a whole answer never leaves a partly updated
route table.

**Consequence:** While the Control Plane cannot be reached, the
gateway keeps routing to the backends of the last answer.

## ADR-190 - Gateway Round Robin Selection

**Status:** Accepted

**Date:** 2026-12-16

**Context:** A route can have several backends. Concurrent
requests must share them evenly without choosing a backend
outside the current route table, also while the table changes.

**Decision:** The load balancer reads the route table once per
request, keeps only the backends that are eligible, and passes
them, in table order, to a balancing strategy. A route without
backends is unknown and answers 404; a route whose backends are
all ineligible answers 503 NO_HEALTHY_BACKEND. Round robin keeps
one atomic counter per route. A request takes the next value and
selects the candidate at that value modulo the number of
candidates, with a non-negative modulo so that a counter that
wraps never gives a negative index. Counters of routes that left
the table are dropped when a newer table is first seen. Until the
health monitor of D4.06, every backend in the table is eligible.

**Rationale:** One atomic increment per request needs no lock and
gives every backend of a fixed set the same number of requests,
also under concurrency. Selecting from one table snapshot never
mixes two tables.

**Consequence:** When the backends of a route change, the
rotation continues over the new list from the current counter,
so fairness holds only over a fixed set of backends.

## ADR-191 - Gateway Active-Backup Selection

**Status:** Accepted

**Date:** 2026-12-16

**Context:** ADR-184 allows active-backup instead of round
robin. Priorities must be stable and unambiguous, and recovery
of the primary must follow one agreed policy.

**Decision:** CLOUDFORGE_GATEWAY_BALANCING selects round-robin,
the default, or active-backup for every route of the gateway.
In active-backup the priority of a backend is its position in
the route table: the oldest deployment is the primary, the next
oldest the first backup, ties broken by deployment identifier.
Priorities are derived and never configured, so two backends
cannot share one. Every request goes to the first eligible
backend in that order. When the primary becomes eligible again it
receives the next request, without a cooldown. When the primary
leaves the route table, the first backup becomes the primary.

**Rationale:** Deriving priority from the deployment order needs
no extra configuration and gives every gateway the same primary.
Eligibility, decided by the health monitor of D4.06, is the only
input to failover and failback, so the selection itself keeps no
state.

**Consequence:** A primary that fails and recovers repeatedly
moves traffic back and forth; the recovery threshold of the
health monitor bounds how often. The mode applies to all routes
of one gateway process.

## ADR-192 - Gateway Health Monitor

**Status:** Accepted

**Date:** 2026-12-16

**Context:** ADR-184 fixes the probe interval, timeout and
thresholds. Probes must not compete with requests, must not pile
up behind a slow backend, and a late result must not change the
state of a backend that was removed or added again meanwhile.

**Decision:** Each probe round aligns the tracked backends with the
route table: a new backend starts UNKNOWN, a removed one is
forgotten. Each backend without a probe in progress is probed once
with an HTTP GET of / on four dedicated probe threads; a scheduler
thread starts the next round one interval after the previous round
started its probes. Any answer below 500 is a success; a server
error, a refused or reset connection or no answer within the
timeout is a failure, and the body is never read. The first success
makes an UNKNOWN backend HEALTHY, failureThreshold consecutive
failures make it UNHEALTHY, and recoveryThreshold consecutive
successes make an UNHEALTHY backend HEALTHY again. Only HEALTHY
backends are eligible. A result applies only to the record it was
started for; a result for a backend that was removed, or removed and
added again, is discarded. The values are read from
CLOUDFORGE_GATEWAY_HEALTH_* variables, with the defaults of
ADR-184.

**Rationale:** One probe per backend at a time bounds probe work by
the number of backends, so a slow backend cannot build a backlog.
Separate threads keep probes away from request handling. Records
that are replaced, not reused, make stale results easy to reject.

**Consequence:** A backend that answers / with a server error is
treated as down even if other paths work. Health is local to one
gateway and separate from the workload state of the Control Plane.

## ADR-193 - Gateway Token Bucket Arithmetic

**Status:** Accepted

**Date:** 2026-12-16

**Context:** ADR-185 limits requests with token buckets. Refill
by elapsed time must not drift through rounding, must not
overflow, and must not depend on the wall clock, which can jump.

**Decision:** A policy has a capacity B, a number of refill tokens
r and a refill period P between 1 ms and 1 hour; B and r are
between 1 and 1,000,000. A bucket starts full. Its balance is an
integer in units where one token is worth P in nanoseconds, and
every elapsed nanosecond adds r units, capped at B tokens. The
largest balance, 3.6 x 10^18 units, fits in a long, and the refill
is computed so that no intermediate value can overflow. Time comes
from an injectable monotonic clock, System.nanoTime() in
production; differences are taken by subtraction, so the counter
may wrap, and time that runs backwards adds nothing. Refill, check
and debit happen under the lock of the bucket, and a refused
request takes nothing. A refused request learns the exact time
until enough tokens are available; Retry-After rounds it up to
whole seconds. A cost above the capacity is refused as invalid,
because it could never pass.

**Rationale:** Integer units make refill exact: no fraction of a
token is lost between requests, and tests with a fake clock give
exact expected counts.

**Consequence:** At frozen time exactly B unit-cost requests pass
from a full bucket. The bucket is local to one gateway process.

## ADR-194 - Gateway Rate Limiter Keys and Bounds

**Status:** Accepted

**Date:** 2026-12-16

**Context:** ADR-185 bounds the number of buckets and lets new
clients share an overflow bucket. Concurrent requests must never
pass more than the budget of a key, and removing a bucket must
never give a client new tokens or a second live bucket.

**Decision:** The limiter keeps one bucket per route and client
address in a concurrent map, each with its own lock, and counts the
buckets with an atomic counter that never exceeds the configured
maximum. A key without a bucket reserves a slot first. When no slot
is free, the limiter removes buckets that have refilled to their
capacity: under the bucket lock it checks the bucket, removes it
from the map only if it is still the mapped one, and marks it
retired. A request that finds a retired bucket looks its key up
again. One pass inspects at most 256 buckets and continues where
the previous pass stopped. If no slot can be freed, the request is
charged to the overflow bucket of its route, which all such
clients share. The policy of a bucket is fixed when it is created.

**Rationale:** A full bucket and a new bucket behave the same, so
removing only full buckets cannot reset a debt. The retired mark
closes the race between removal and a debit in flight. A shared
overflow bucket keeps limiting new clients when memory is full,
instead of letting them through.

**Consequence:** While the table is full of buckets that owe
tokens, new clients of a route share one budget. Memory is bounded
by the number of keys and the number of routes.

## ADR-195 - Gateway Rate Limit Policies and Pipeline

**Status:** Accepted

**Date:** 2026-12-16

**Context:** ADR-185 fixes the identity and the bounds of the rate
limiter. Policies, their precedence and the place of the limiter
among the steps of a request remain to be decided.

**Decision:** A default policy applies to every route: 100 tokens
of capacity and 50 tokens a second per route and client, set with
CLOUDFORGE_GATEWAY_RATE_CAPACITY and
CLOUDFORGE_GATEWAY_RATE_PER_SECOND; a capacity of 0 removes the
default. CLOUDFORGE_GATEWAY_RATE_ROUTES overrides single routes
with project/application=capacity:perSecond or turns their limit
off; an override wins over the default. Policies are read at start.
A request passes the steps in this order: route syntax, route in
the table, rate limit, healthy backend, forwarding. An unknown
route therefore takes no token. A request over its budget receives
429 RATE_LIMITED with Retry-After and never reaches a backend. A
request that passed keeps its token whatever happens later, so
failed backend requests count. /gateway/health is not limited.
X-Forwarded-For is read only from peers listed in
CLOUDFORGE_GATEWAY_TRUSTED_PROXIES, as IP addresses: walking from
the right, the first address that is not a trusted proxy is the
client, and a malformed header leaves the peer as the client.

**Rationale:** Limiting before the health check protects the
gateway also while no backend is healthy. Counting failed requests
keeps a client from probing a failing route without limit.
Literal addresses only avoid name lookups in the request path.

**Consequence:** Clients behind one untrusted proxy share its
budget. Changing a policy needs a restart of the gateway.

## ADR-196 - Gateway Distributed Verification and Benchmarks

**Status:** Accepted

**Date:** 2026-12-16

**Context:** Day 04 requires evidence with real workloads: two
instances deployed through the operator API, failover and limits
observed end to end, and performance compared with a direct
baseline. The Control Plane reconciles stopped containers, and
measurements on one development machine vary.

**Decision:** GatewayE2eTest is part of the distributed E2E gate.
It runs the packaged Node Agent and the packaged gateway against
the Control Plane in the test JVM, deploys two nginx workloads of
one application through the operator API and reads routes with a
gateway token. A failed backend is simulated with docker pause:
the container keeps its RUNNING state in the Control Plane, so
only the health monitor can take it out of rotation. Removal is
tested separately by stopping a workload through the operator API.
Requests are counted from the access logs of the containers.

GatewayBenchmarkE2eTest runs only on request, through
scripts/benchmark-gateway.sh. It measures the same GET / of
nginx:alpine directly and through the gateway in round robin,
active-backup and with a rate limit, with the same concurrency,
warmup and duration, and then a failover under load with the
default probes. Tolerances are fixed in the test before it runs:
round robin may differ by one request between two backends,
active-backup sends nothing to the backup, runs without failures
have no errors, the limiter accepts between 90 and 100 percent of
its upper bound under overload, failover takes at most 4500 ms and
recovery at most 3000 ms. The rate limit of the benchmark is a
quarter of the measured round-robin rate, so the client always
offers more than the limit allows.

**Rationale:** Pausing tests health-based failover without racing
the reconciliation of the Control Plane. Fixing tolerances in code
makes a benchmark run pass or fail on agreed numbers rather than
on reading.

**Consequence:** The benchmark measures one machine in which the
client, the gateway and the containers share processors; its
numbers describe that environment and are not capacity figures.
The E2E gate takes about two minutes longer.

## ADR-197 - Day 04 Final Acceptance

**Status:** Accepted

**Date:** 2026-12-16

**Context:** The Day 04 completion gate requires that two real
instances demonstrate distribution and failover and that
concurrent requests obey the configured limits, with the
existing regression preserved. Day 04 added a fourth module and
a third executable but no migration.

**Decision:** The final acceptance packages all three
executables, checks their integrity and runs the complete
regression with the packaged Agent and gateway and with the E2E
and Docker tests enabled. It starts the Day 04 Control Plane on
a pg_dump copy of the development database, runs the workload
lifecycle demonstration three times and scans the repository for
credentials. The gateway benchmark is not repeated: its D4.11
results, measured against tolerances fixed before the run, are
the performance evidence of Day 04.

**Rationale:** The gateway E2E tests in the regression show
distribution, failover and limits with real workloads on every
run, while the benchmark depends on the load of the machine and
takes several minutes. Starting the new executable on a copy
shows that it still accepts the existing data without touching
the development database.

**Consequence:** The benchmark runs only on request. The
development database stays at V3 until the next Control Plane
start.

## ADR-198 - Broker Module and Process

**Status:** Accepted

**Date:** 2026-12-17

**Context:** Day 05 adds a persistent event broker. An outage of
the broker must not break the orchestration path, and no Control
Plane transaction may depend on the broker being available.

**Decision:** A new Maven module, message-broker, builds a
separate plain Java process like the gateway: the HTTP server of
the JDK, Jackson, a bounded pool of platform threads, TCP_NODELAY
and no Spring. It listens on 127.0.0.1:8091 by default and accepts
only loopback listener addresses. Invalid configuration ends it
with exit code 2 before anything is opened; storage that cannot be
used or a listener that cannot be bound end it with exit code 3.
The Control Plane, the Agent and the gateway do not call the
broker in Day 05.

**Rationale:** A separate process keeps record traffic and disk
I/O out of the Control Plane. Reusing the design of the gateway
keeps one model for the plain Java processes of the project.

**Consequence:** The reactor has five modules and the build
produces a fourth executable jar. One broker instance runs at a
time. Publishing Control Plane events to the broker, for example
through a transactional outbox, is future work.

## ADR-199 - Broker Storage Ownership

**Status:** Accepted

**Date:** 2026-12-17

**Context:** The broker owns the bytes of its records, its topic
metadata and the progress of consumer groups. The Control Plane is
the only component that accesses PostgreSQL. Linux releases every
lock of a process on a file when any channel of that file is
closed, and /mnt/c in WSL is a 9p share of a Windows drive.

**Decision:** The broker keeps all its data in the directory
CLOUDFORGE_BROKER_DATA_DIR and uses no database and no migration.
The directory must be an absolute normalized path; its parent
belongs to the broker user and is not writable by others; the
directory has the permissions rwx------; no component of its path
is a symbolic link; and its file system is local and persistent.
9p, drvfs, NFS, CIFS, SMB, vboxsf, FUSE, tmpfs, ramfs and similar
file systems are refused, for the parent before anything is
created and again for the directory. An exclusive lock on
broker.lock makes one process the only writer; the identities of
the locks the process holds are checked before a channel is
opened, as in the Agent. broker.format marks storage format 1; a
directory with other files and no mark, or with an unknown mark,
is refused. Small files are replaced through a forced temporary
file, an atomic rename and a forced directory.

**Rationale:** Independent storage keeps the broker and the
Control Plane free of each other's failures. A forced write on a
shared or network file system does not give the guarantee the
broker promises, and a memory file system loses everything at a
restart. The format mark prevents the broker from taking over a
directory that holds other data.

**Consequence:** Topics, logs and offsets share one storage device
and one failure domain. Nothing is replicated or backed up. A
killed broker releases its lock with the process.

## ADR-200 - Broker Authentication and Ownership

**Status:** Accepted

**Date:** 2026-12-17

**Context:** Producers, consumers and administrators must be
authenticated, and topics and groups must be limited to their
owners. Clients must not be able to name files.

**Decision:** Callers send bearer tokens. The configuration holds
only SHA-256 hashes, computed over the UTF-8 bytes of the token as
in the Control Plane: one administrator hash and up to 100 client
id=hash entries, each hash belonging to one principal. The broker
compares the hash of a token with every configured hash in
constant time, and authenticates every request below /api/v1
before its path is matched to a resource. The administrator
creates and lists topics. Every topic has one owning client fixed
at creation; only the owner publishes, reads and commits offsets.
Consumer groups belong to the committing client. A topic of
another client is answered as missing. Names have 1 to 63
characters of a-z, 0-9, ., _ and -, start with a letter and never
become file names.

**Rationale:** Hashes in the configuration cannot be used as
tokens. Authenticating before matching paths and hiding foreign
topics reveal nothing about other clients. Internal identifiers as
file names make path traversal through names impossible.

**Consequence:** Changing a token needs a restart. A topic cannot
be shared by several clients in v1. Tokens travel over plain HTTP
and are therefore accepted on loopback only.

## ADR-201 - Broker HTTP Contract and Errors

**Status:** Accepted

**Date:** 2026-12-17

**Context:** Clients need a stable contract for topic
administration, publishing, explicit-offset fetching and offset
commits, with bounded errors.

**Decision:** The broker speaks JSON over HTTP below /api/v1 and
serves /broker/health without a token. Record keys and values
travel as Base64 with padding. Path segments may contain only
unreserved characters; percent-encoding, empty and dot segments
and absolute-form targets receive 400. The API accepts GET and
POST. A fixed number of permits bounds the API requests handled
at once; without one the broker answers 503 BROKER_BUSY with
Retry-After: 1. Errors use the format of the Control Plane and the
gateway with 17 fixed codes and messages.

**Rationale:** HTTP and JSON match the rest of the project and
need no client library. Strict path rules leave no room for
encoded traversal. Fixed messages keep input and internals out of
responses.

**Consequence:** The broker is not compatible with the Kafka wire
protocol. Base64 adds about a third to the size of binary data.

## ADR-202 - Broker Partitioning, Ordering and Durability

**Status:** Accepted

**Date:** 2026-12-17

**Context:** Producers need to know when a record is safe, which
order holds and what a retry can cause.

**Decision:** The partition count of a topic is fixed at creation.
A publish request carries 1 to 100 records for one partition: the
partition named in the request, else the partition of the key by
Murmur3 32-bit with seed 0 and floorMod, else the next partition in
turn. Appends to a partition are serialized; offsets are assigned
under the same lock and the records of a request get consecutive
offsets. With CLOUDFORGE_BROKER_SYNC=always, the default, the
broker writes the batch, forces it to the device, makes it
readable and then answers; with os it answers after the write,
before the force. A failed write or force fences the partition
until the broker restarts. A lost answer can lead to duplicates
when the client retries; event IDs are stored but not
deduplicated. Order is guaranteed only within a partition.

**Rationale:** One force per batch makes the cost of durability
per request rather than per record; D5.00 measured a forced
1 KiB append at 1.764 ms (median) on the WSL disk. Fencing keeps
an uncertain offset from being reused.

**Consequence:** Delivery is at-least-once when clients commit
after processing; exactly-once is not provided. The os policy can
lose acknowledged records when the operating system stops.

## ADR-203 - Broker Record Format and Recovery

**Status:** Accepted

**Date:** 2026-12-17

**Context:** A crash can leave an incomplete record at the end of
a log, and storage can be damaged. Recovery must keep every
acknowledged record and must not skip data silently.

**Decision:** Records use frame version 1, big-endian: frame
length (int32, bytes after the field), CRC32C over the bytes after
the checksum (int32), version (int8), attributes (int8), offset
(int64), broker timestamp in milliseconds (int64), event ID length
and ASCII bytes (int16, -1 when absent), key length and bytes
(int32, -1 when absent), value length and bytes (int32); 36 bytes
are fixed. At startup every frame is checked. An incomplete last
frame is cut off only when the bytes after the last valid frame
are no more than one largest batch. A complete frame with a wrong
checksum, offset, version or length quarantines the partition:
nothing is deleted, the partition answers 503
PARTITION_UNAVAILABLE and the health reports DEGRADED, while other
partitions keep working. The offset index is kept in memory with
one entry per 64 KiB of log and rebuilt from the log at every
start. A topic exists once topics.json names it; directories of
unfinished creations are removed at startup.

**Rationale:** Lengths before data allow validation before
allocation, and the checksum finds damage. Limiting truncation to
one batch means only the write in progress at a crash can be cut.
An index without files cannot be stale.

**Consequence:** Startup reads every log completely, so its time
grows with the stored data. A damaged partition needs an operator.

## ADR-204 - Broker Consumer-Group Offsets

**Status:** Accepted

**Date:** 2026-12-17

**Context:** Consumer groups must resume after a restart without
moving backwards or affecting each other.

**Decision:** A group commits the next offset to read, per client,
group, topic and partition. A commit names one topic and one or
more partitions and is stored as one record of the journal
offsets.log, forced before the answer, so it applies completely or
not at all. An offset must lie between 0 and the log end offset.
An offset lower than the committed one fails the whole request
with 409 OFFSET_REGRESSION; the same offset again succeeds without
a change. The journal is rewritten in compacted form when it
exceeds 16 MiB. There is no reset in v1; a client can read from
any offset or start a new group. One consumer per group and
partition is assumed and not enforced; there is no rebalancing
and no member fencing.

**Rationale:** A journal appends small records and reuses the
framing and recovery of the logs. Monotonic commits stop a late or
repeated commit from undoing progress.

**Consequence:** Two consumers of one group and partition can
process the same records. The journal is replayed at startup.

## ADR-205 - Broker Resource Bounds

**Status:** Accepted

**Date:** 2026-12-17

**Context:** Memory, disk, open files and request handling must be
bounded, and a full broker must reject data instead of dropping it.

**Decision:** Values have at most 1 MiB, keys 256 bytes and event
IDs 128 characters; a batch has at most 100 records and 4 MiB of
key, value and event ID bytes. A topic has 1 to 32 partitions, the
broker at most 100 topics and 256 partitions, each with one open
log file. A partition log has at most 1 GiB, and publishing stops
when less than 512 MiB of the device is free; both answer 507
STORAGE_FULL. A fetch returns at most 1000 records and 8 MiB, but
always at least one record when one exists. At most 64 API
requests are handled at once. Every limit is configurable within
fixed bounds, and limits that contradict each other stop the
broker at startup.

**Rationale:** Fixed bounds keep allocation proportional to the
limits instead of to client input. Returning one record that alone
exceeds the fetch size keeps a consumer from stalling on a large
record.

**Consequence:** Records are never deleted by age or size in v1,
so a partition that reaches its limit accepts no more records.

## ADR-206 - Broker Verification Thresholds

**Status:** Accepted

**Date:** 2026-12-17

**Context:** The broker must be shown to keep its promises under
restart, concurrency and faults, with thresholds fixed before the
results are known.

**Decision:** Unit and integration tests of the module run in the
existing clean verify step with temporary directories on the local
disk. Process tests start the broker as its own process. The
restart tests kill the broker with SIGKILL 20 times while records
are published and require every acknowledged record intact, with
contiguous offsets and the committed group offsets. Concurrency
tests publish 8 x 2000 records to one and to four partitions and
require offsets without gaps or duplicates while concurrent
readers never see a partial record. Injected short writes and
failed writes or forces must never be reported as success, and
damaged logs must be quarantined. Before every push the broker
suite runs five times on two CPUs together with every existing
gate. The benchmark runs on request with 1 KiB records, 1 and 4
partitions, 1, 4 and 16 producers and both sync policies, and
reports measured numbers only.

**Rationale:** Real processes and real kills test the guarantees
as an operator relies on them; repeated runs on few CPUs expose
timing-dependent tests before CI does.

**Consequence:** The broker suite takes longer than a unit test
suite, and the benchmark does not run in CI.

## ADR-207 - Broker Topic Registry

**Status:** Accepted

**Date:** 2026-12-17

**Context:** Topics must survive restarts and crashes, concurrent
creation must not produce two topics or directories for one name,
and a client must not learn about the topics of another client.

**Decision:** The registry keeps all topics in topics.json, which
is replaced atomically, and gives each topic a random UUID that
names its directory below topics/. Creation is serialized: the
directory is created and forced first, then the metadata is
replaced, and only then is the topic visible. Lookups read an
immutable snapshot without a lock. A create request for an
existing name returns the existing topic when the partition count
and owner match and is refused with 409 TOPIC_EXISTS otherwise.
Quotas count topics and partitions at creation; topics stored
under higher limits stay. The owner must be a configured client
when the topic is created; a topic whose owner is no longer
configured stays and is listed by the administrator. A failed
metadata write disables creation until restart, because its
durable result is unknown. At startup the broker removes only an
empty directory that no topic names; a missing topic directory, a
directory without metadata that holds files, another entry in
topics/ or invalid metadata stop the broker with exit code 3
without deleting anything. Answers never contain the identifier.

**Rationale:** Creating the directory before the metadata means a
crash leaves at most an empty directory, which is safe to remove.
Refusing everything else keeps data that an operator may need.
Answering the topic of another client like a missing one avoids
revealing names.

**Consequence:** Topic creation costs two forced directory
updates and one forced file. Topics cannot be deleted or
resized in v1. After a metadata write failure, topics can be
created again only after a restart.

## ADR-208 - Broker Partition Selection

**Status:** Accepted

**Date:** 2026-12-17

**Context:** The partition of a record decides its order relative
to other records. Records with one key must land in one partition
every time, records without a key should spread evenly, and the
choice must not serialize concurrent producers.

**Decision:** A partition named in the request wins, then the
key, then the turn of the topic. The key partition is
floorMod(MurmurHash3 x86 32-bit of the raw key bytes with seed 0,
partition count). Each topic has an atomic counter that holds the
next partition between 0 and the partition count minus 1 and is
advanced by compare-and-set; counters are created once per topic
and start at 0 at every broker start. A named partition below 0
is invalid and one at or above the partition count does not
exist.

**Rationale:** MurmurHash3 is a fast, well-distributed and
widely implemented hash, so clients in other languages can
compute the same partition. Hashing bytes avoids differences in
character encoding. Floor modulo cannot yield a negative
partition, unlike Math.abs of Integer.MIN_VALUE. A counter that
wraps at the partition count can never overflow and keeps the
distribution exact under concurrency without a lock.

**Consequence:** The Java hash was compared with the reference
implementation on 100000 random keys. The turn restarts at
partition 0 after a restart, and keyed traffic can be uneven when
few keys dominate. Partition counts stay fixed, as changing them
would move keys.


## ADR-209 - Broker Partition Log Layout

**Status:** Accepted

**Date:** 2026-12-17

**Context:** The storage plan of D5.01 put the log of a
partition at topics/{topic id}/{partition}.log. The Day 05
playbook asks for a dedicated directory per internal partition
identity, which also leaves room for the offset index of D5.08
and later segment files next to the log.

**Decision:** Each partition has the directory
topics/{topic id}/{partition}/ with the file partition.log. The
directories and empty logs of a topic are created and forced
before its metadata is written. Appends to one partition hold its
lock while offsets are assigned, the frames are written until
complete and, with the sync policy always, forced; the end is
published after that. A failed write or force fences the
partition until restart. Startup reads every frame, cuts off only
a provably incomplete tail of at most one largest batch and
quarantines a log with any other damage without changing it. The
durability rules of ADR-202 and the frame format and recovery of
ADR-203 are unchanged.

**Rationale:** Paths made from a UUID and a number contain no
client input. Creating the logs before the metadata keeps the
existing rule that a visible topic always has its storage.
Fencing instead of retrying means an offset whose bytes may be on
disk is never given to a second record. Quarantine fails closed:
an operator decides about damaged data, the broker never skips
it.

**Consequence:** Topic directories of D5.02 receive their
partitions at the next start. A quarantined or fenced partition
refuses appends while the others of the topic keep working; D5.05
reports them in health. A record whose write failed may still be
found after a restart, so producers retry with the same event ID.

## ADR-210 - Broker Publish Contract

**Status:** Accepted

**Date:** 2026-12-18

**Context:** The publish request must carry binary records without
loss, choose one partition per request as ADR-202 requires, refuse
bad input before it costs storage, and make clear what an
acknowledgement means.

**Decision:** POST /api/v1/topics/{topic}/records takes a JSON
object with an optional partition and 1 to 100 records, each with
an optional event ID, an optional key and a value, keys and values
as canonical Base64 with padding. Only the owning client may
publish; the administrator receives 403 and other clients 404,
both before the body is read. Without a named partition the
records of a request must share one key or have none. The answer
is 200 with topic, partition, first and last offset, count and
broker time, sent after the append reached the durability point.

**Rationale:** Base64 keeps every byte. One partition per request
keeps the records of a request consecutive and in order. Requiring
one key keeps key routing unambiguous without splitting a request.
Checking the topic before the body and computing decoded sizes
from the text length bound the work an unwanted request can cause.
200 rather than 201 fits an append that creates no addressable
resource.

**Consequence:** A producer with records of several keys sends one
request per key or names the partition. A lost answer can lead to
duplicates under retry; event IDs let consumers recognize them.

## ADR-211 - Broker Fetch Contract

**Status:** Accepted

**Date:** 2026-12-18

**Context:** Consumers must read ordered committed records from a
position they choose, in bounded batches, while producers keep
appending, and must be able to tell where to continue.

**Decision:** GET /api/v1/topics/{topic}/partitions/{partition}/records
takes the required query parameter offset and the optional
maxRecords and maxBytes, which may only lower the limits of the
broker. Only the owning client may fetch. The answer is 200 with
the records from offset on in ascending order, nextOffset and
logEndOffset; a fetch at the log end returns no records and an
offset beyond it is 400 OFFSET_OUT_OF_RANGE. A fetch reads below
the committed end it saw at its start, takes no lock and reads all
its records before the answer is streamed. A fenced or quarantined
partition answers 503; a damaged committed record found by a fetch
quarantines the partition.

**Rationale:** An explicit offset keeps the broker free of
consumer state until consumer groups exist. Reading below a
snapshot of the committed end gives consistent batches without
blocking appends. Reading before answering means a failure is
never sent as a cut-off 200.

**Consequence:** A consumer keeps nextOffset itself until it
commits offsets with D5.09. Until the offset index of D5.08, a
fetch walks the frame lengths from the start of the log, so its
cost grows with the offset.

## ADR-212 - Broker Offset Commit Contract

**Status:** Accepted

**Date:** 2026-12-21

**Context:** ADR-204 decided what a committed offset means and how
it is stored. Clients also need the request and answer, the checks
against the log, and the behaviour when the journal fails.

**Decision:** POST /api/v1/groups/{group}/offsets takes a topic and
1 to 256 entries of partition and next offset; GET with the topic
as query returns the committed offsets of the group for the topic.
Only the owning client may commit or read; groups are scoped by the
client. An offset must not exceed the log end offset of its
partition at the time of the commit. The answer is 200 with every
committed offset of the group for the topic. The journal records
the topic identifier, uses records of up to 1 MiB regardless of the
record limits of topics, and is compacted when it exceeds 16 MiB
and twice its size after the last compaction. A damaged journal
stops the start with exit code 3; a failed append refuses commits
with 500 INTERNAL_ERROR until restart.

**Rationale:** Returning all offsets of the group lets a consumer
resume from one answer. Checking against the log end keeps a
commit from skipping records that do not exist yet. Stopping on a
damaged journal avoids serving older offsets, which would redeliver
silently or, worse, let progress move backwards. The doubling rule
keeps compaction from repeating when many groups exist.

**Consequence:** A consumer that commits before processing loses
records when it fails; D5.10 documents the commit order. The number
of groups is not bounded; only configured clients on loopback can
create them.

## ADR-213 - Broker Consumer Semantics and Isolation

**Status:** Accepted

**Date:** 2026-12-21

**Context:** The broker stores offsets but does not see whether a
consumer processed its records, so the guarantee depends on the
order of steps in the client. A consumer that stops reading an
answer kept its request permit and thread without a limit: 64 of
them would have answered every producer and consumer with 503
BROKER_BUSY until they disconnected.

**Decision:** The consumer loop is fetch, process, commit, and
delivery is documented as at least once under that order. Consumers
make processing idempotent with event IDs; the broker does not
remove duplicates. One consumer per group and partition is a
requirement on the client, not enforced. Fetches of all clients use
at most half of the request permits and those of one client at most
half of that, never less than one; further fetches are answered with
503 BROKER_BUSY. Every exchange ends 60 seconds after its request
headers through the maxRspTime property of the JDK listener, unless
the property is set explicitly. The loop is demonstrated by
scripts/demo-broker-consumer.sh and tested with consumers and brokers
that are separate processes.

**Rationale:** Appends and commits are short and must not wait for
the slowest reader, so they keep permits that fetches cannot take.
The share per client keeps one client from using all fetches. The
JDK closes the socket channel, which ends a blocked write, so no
watchdog of our own is needed.

**Consequence:** One client can run at most 16 fetches at once with
the default of 64 requests. Two clients with stalled fetches can use
the whole share of fetches until the time limit. The JDK measures
the limit with the wall clock, so a clock that jumps ahead by more
than the limit closes the exchanges that are open. The time to
receive request headers is not limited by this property.

## ADR-214 - Broker Header Time Limit

**Status:** Accepted

**Date:** 2026-12-21

**Context:** The JDK listener reads request headers on a thread of
the request pool, before the token of the request is known. It has
no limit for this by default, so a few connections that send part of
a header, one per thread of the pool, stopped every answer of the
broker, health included.

**Decision:** The broker sets the maxReqTime property of the JDK
listener to 15 seconds, unless it is set explicitly. A connection
whose headers are not complete by then is closed without an answer.

**Rationale:** The limit is the one the listener already has, and it
closes the socket channel, which ends the blocked read. Headers of
the broker are a few hundred bytes, so 15 seconds is generous even
for a busy machine.

**Consequence:** Unfinished requests can still delay answers for up
to 15 seconds, and a process that keeps opening them can repeat this.
The broker listens on a loopback address only, so this takes a
process on the same host. The limit is measured with the wall clock,
as in ADR-213.

## ADR-215 - Broker Benchmark and Day 05 Final Acceptance

**Status:** Accepted

**Date:** 2026-12-22

**Context:** The Day 05 completion gate requires measured
performance of the broker and evidence that acknowledged records
and commits survive, with the existing regression preserved. The
results depend on the disk and the load of one laptop.

**Decision:** An opt-in test starts the packaged broker as its own
process and measures publishing with 1 KiB values for both sync
policies, on 1 and 4 partitions with 1, 4 and 16 producers, batches
of 100, fetches, forced commits, disk growth and the start after
SIGKILL. Each setting runs three times; the median run and the
range are reported. There are no performance thresholds: the run
fails when a request fails or the stored records differ from the
answers. The final acceptance packages all four executables, runs
the complete regression with every E2E and Docker test enabled,
starts the Control Plane on a copy of the development database and
runs both demonstrations three times.

**Rationale:** A threshold measured on one laptop would fail on
another machine without a defect. The check of the stored records
keeps a fast but wrong result from being reported.

**Consequence:** The benchmark runs only on request and is a
skipped test in the regression. A slower broker is noticed only when
the benchmark is run and compared.

## ADR-216 - Managed Database Service Boundary

**Status:** Accepted

**Date:** 2026-12-22

**Context:** Projects request PostgreSQL databases of their own. The
platform database holds the state of CloudForge itself and must not
become the target of a request.

**Decision:** Managed databases live on a second PostgreSQL instance
with its own container, volume and port. The Control Plane keeps the
metadata in the platform database and is the only component that
connects to the managed instance, in a package named provisioning.
A request is stored as an intent before anything is created. A worker
fulfils it later, outside of the transaction. New databases are
refused with 503 PROVISIONING_DISABLED until
CLOUDFORGE_PROVISIONING_ENABLED is set to true.

**Rationale:** Two instances separate administrators, connections and
disk use, which two databases of one instance do not. A new module
would need its own access to the platform database, against the rule
that only the Control Plane has it.

**Consequence:** The metadata and the managed instance can disagree
after a failure and have to be reconciled. Without the switch, nothing
changes for an existing installation except the new tables.

## ADR-217 - Managed Database Lifecycle and Operation Ownership

**Status:** Accepted

**Date:** 2026-12-22

**Context:** CREATE DATABASE cannot run in a transaction block, so
creating a database, its role and its metadata is never one atomic
step.

**Decision:** A managed database is REQUESTED, PROVISIONING, READY,
FAILED, DELETING or DELETED. REQUESTED may become PROVISIONING or
DELETING, PROVISIONING becomes READY or FAILED, READY and FAILED may
become DELETING, and DELETING becomes DELETED. A repeated attempt
keeps its state. An attempt owns the row through an operation
identifier with an expiry time, the number of attempts is stored and
the time of the next attempt is explicit. The names on the managed
instance are cfdb_ and cfrole_ with the identifier of the row, and a
check constraint of PostgreSQL enforces that. Rows are kept after a
deletion.

**Rationale:** The states describe what may exist on the managed
instance, so a worker that finds an unfinished row knows whether to
look for objects first. Names from the identifier cannot be chosen,
collide or contain anything that has to be escaped, and they show
which row owns an object.

**Consequence:** A database cannot be deleted while it is being
provisioned. A failed database is deleted and requested again; it is
not retried in place.

## ADR-218 - Managed Database Request Contract

**Status:** Accepted

**Date:** 2026-12-22

**Context:** A client that receives no answer repeats its request.
Several clients of one project can send requests at the same time.

**Decision:** A request carries an Idempotency-Key that belongs to the
project, and the SHA-256 fingerprint of its content is stored. The
same key with the same content returns the stored database, with other
content 409 IDEMPOTENCY_CONFLICT. The project row is locked with FOR
NO KEY UPDATE while a request is checked and stored. A name is unique
among the databases of a project that are not deleted, and a project
has at most CLOUDFORGE_PROVISIONING_MAX_DATABASES_PER_PROJECT of them.
The capacity is requested in bytes, as a multiple of 1 MiB from
32 MiB to 10 GiB.

**Rationale:** The lock orders the requests of one project only and
does not block rows that refer to the project, such as new
applications. A key per project cannot collide with, or reveal, the
key of another project.

**Consequence:** Requests of one project are stored one after the
other. The unique constraints remain as a second safeguard.

## ADR-219 - Project Access Tokens

**Status:** Accepted

**Date:** 2026-12-22

**Context:** The operator token reaches everything. Ownership of
managed databases needs a caller that reaches one project only.

**Decision:** The operator issues tokens for a project with a lifetime
of 1 to 365 days and can revoke them at once. A token is a 32 byte
random secret, returned once and stored as a SHA-256 hash. It opens
the managed databases of its project and nothing else: no
deployments, no tokens, no other project. For a different project the
answer is 403 ACCESS_DENIED whether that project exists or not. The
operator token is accepted on the same paths. A project has at most
10 active tokens.

**Rationale:** The format and the hash are those of the existing
credentials. A required expiry limits the damage of a token that is
lost without notice.

**Consequence:** A lost answer leaves an unknown token active; the
operator lists the tokens and revokes it. There are no users or roles
within a project.

## ADR-220 - Managed PostgreSQL Instance and Restricted Provisioner

**Status:** Accepted

**Date:** 2026-12-22

**Context:** Creating databases and roles needs privileges that the
platform database must never grant to a request of a project.

**Decision:** The managed instance is a PostgreSQL 17 container of its
own on 127.0.0.1:5434 with the volume cloudforge_managed_postgres_data.
Its init script creates cloudforge_provisioner with LOGIN, CREATEDB
and CREATEROLE but without SUPERUSER, REPLICATION or BYPASSRLS, grants
it pg_signal_backend for later deletions, and revokes the access of
PUBLIC to the databases postgres and template1. The Control Plane
connects only with this role. It refuses to start if the configured
host and port are those of the platform database, and before every
change it compares the system identifiers of both servers and refuses
a superuser.

**Rationale:** A role that can create roles but is no superuser cannot
create a superuser, cannot read the data of a project and cannot
change the platform. The identifier comparison also catches one server
behind two addresses.

**Consequence:** The managed instance needs its own password and is
started separately. The superuser password of the instance is used
only by its administrator.

## ADR-221 - Repeatable Provisioning Sequence

**Status:** Accepted

**Date:** 2026-12-22

**Context:** CREATE DATABASE cannot run in a transaction, so an
attempt can stop between any two statements and leave part of the
work behind.

**Decision:** An attempt creates the role and its marker comment in
one transaction, without LOGIN. It creates the database owned by the
provisioner from template0 with connections disallowed, marks it,
revokes the access of PUBLIC and only then allows connections. Inside
the database it revokes the public schema from PUBLIC and grants
USAGE and CREATE on it to the role, then grants CONNECT and TEMPORARY
on the database. It checks the result before reporting success. An
existing object is continued only if it carries the marker of the same
managed database, or is a database of the provisioner that is still
closed and unmarked. Any other object with the generated name stops
the attempt with UNEXPECTED_OBJECT and is never changed. A session
lock per database keeps two attempts apart. Errors keep only their SQL
state.

**Rationale:** Every state that an interrupted attempt can leave is
recognized and completed by the next one, so retries need no cleanup.
The marker distinguishes objects of CloudForge from objects that an
administrator created.

**Consequence:** A database is READY without a login; credentials
follow in D6.03. A request whose name is taken by a foreign object
fails and keeps the object.

## ADR-222 - Provisioning Worker and Attempt Ownership

**Status:** Accepted

**Date:** 2026-12-22

**Context:** Several Control Plane instances may run, a worker may
stop during an attempt and the managed instance may be unavailable.

**Decision:** A worker on its own scheduler thread takes one due
request at a time with FOR UPDATE SKIP LOCKED, records a new operation
identifier with an expiry of 120 seconds and commits before it calls
the managed instance. A result is stored only if the operation
identifier still matches. An attempt whose time ran out is taken over.
A failure that can pass is retried after 2, 4, 8 seconds and so on, at
most one minute, up to 8 attempts; UNEXPECTED_OBJECT fails at once.
The worker checks the managed instance before it takes a request, so
an outage costs no attempt. Stored times never move backwards.

**Rationale:** Short transactions keep the platform database free of
locks during slow calls. The operation identifier fences a late result
of an attempt that was taken over.

**Consequence:** A request can be repeated on the managed instance,
which ADR-221 makes harmless. A request that keeps failing ends as
FAILED with the last reason.

## ADR-223 - Verification Against a Real Managed Server

**Status:** Accepted

**Date:** 2026-12-22

**Context:** Privileges and catalog rules of PostgreSQL decide whether
isolation holds; a fake server cannot show that.

**Decision:** PostgresManagedServerIntegrationTest starts a disposable
postgres:17 container with the shipped init script and its data in
memory, and removes it afterwards. It provisions databases, proves
that a role reaches only its own database, interrupts the sequence at
each of its 9 statements, and checks the refusal of foreign objects,
of the platform server, of a superuser and of a busy database. It runs
when cloudforge.managed-postgres.enabled is true, through
scripts/verify-managed-databases.sh in CI, which also checks that no
other container or volume changed. The worker is tested against the
platform schema with a server that the test controls.

**Rationale:** The same script runs locally and in CI and verifies the
init script that operators use.

**Consequence:** Plain clean verify skips this test by design, like
the Docker runtime test.

## ADR-224 - Credentials of Managed Databases

**Status:** Accepted

**Date:** 2026-12-22

**Context:** The role of a managed database needs a password. A stored
password could leak with the platform database or its backups, and a
statement log of the managed instance would record a password sent in
ALTER ROLE.

**Decision:** POST
/api/v1/projects/{project}/databases/{databaseId}/credentials, with
the operator token or a token of the project, sets the password of a
READY database. The password is 32 bytes from SecureRandom, 43
characters of URL-safe Base64. The Control Plane turns it into a
SCRAM-SHA-256 verifier with a random salt and sends only the verifier,
in ALTER ROLE ... WITH LOGIN PASSWORD. Before that it checks the
identity of the server and the restricted role, takes the session
lock of the database, and requires the role and the database that
provisioning created: the marker, no attribute beyond LOGIN, no
membership of another role, CONNECT for the role only and the database
open. Otherwise nothing changes. The answer contains host, port,
database, username and password, only in its body and with
Cache-Control: no-store. Only credentials_issued_at is stored,
migration V6; the password is in no column, URL, header, log or
exception message.

**Rationale:** 256 random bits make a verifier that leaks from a log
useless for guessing the password. A password that exists only in one
answer cannot leak from CloudForge later.

**Consequence:** A lost answer cannot be retrieved. The client asks
again, which replaces the password.

## ADR-225 - Rotation and Separation of Credentials

**Status:** Accepted

**Date:** 2026-12-22

**Context:** A password that was lost or leaked must be replaced, and
a session that logged in with it must not continue. Project, platform
and administration credentials must not be mixed.

**Decision:** Asking again is the rotation: it sets a new password and
ends every session of the role through pg_signal_backend, and it fails
if a session remains. The platform database is not locked while the
managed instance works; two requests for one database at the same
time are kept apart by the session lock of the managed instance, and
the second is answered with 409 DATABASE_BUSY. The time is stored
after the change, only if the database is still READY. A failed
request, 503 MANAGED_SERVER_UNAVAILABLE or 502 MANAGED_SERVER_ERROR,
may already have replaced the password; the client asks again. The
Control Plane holds only the password of cloudforge_provisioner, from
the environment; .env.example holds placeholders. A project holds only
the password of its own role. The init script turns off the logging of
statement text for the transaction that sets the password of the
provisioner, which psql places into the statement.

**Rationale:** A rotation that leaves sessions open revokes nothing.
Keeping the platform database unlocked keeps the rule that no platform
transaction waits for the managed instance.

**Consequence:** A rotation disconnects the clients of the role; they
log in again with the new password. Passwords do not expire, a role
has one password, and nothing rotates on a schedule. Credentials are
revoked at deletion in D6.04.

## ADR-226 - Confirmed Deletion of Managed Databases

**Status:** Accepted

**Date:** 2026-12-22

**Context:** A deletion removes data that cannot be recovered. A wrong
identifier, a repeated request or a restart in the middle must not
remove anything else, and an object that CloudForge did not create
must survive.

**Decision:** DELETE /api/v1/projects/{project}/databases/{databaseId}
requires the name of the database in the body; another name is
refused with 400 CONFIRMATION_MISMATCH. The operator or a token of the
project may delete. REQUESTED, READY and FAILED become DELETING with
the attempts counted from zero; PROVISIONING is refused with 409
DATABASE_BUSY; a repeated request returns the database as it is. The
worker takes DELETING like other work: with the session lock of the
database it first requires that an existing role carries the marker
and that an existing database belongs to the provisioning role and
carries the marker or is an interrupted creation, then sets the role
NOLOGIN PASSWORD NULL, ends its sessions, closes and drops the
database WITH (FORCE), drops the role and checks that both are gone.
Each step looks at what exists, so an attempt interrupted at any
statement is completed by the next. A deletion that finds an object it
did not create, or uses up its attempts, becomes FAILED with the
reason; FAILED can be deleted again. DELETED keeps the row and frees
the name.

**Rationale:** Repeating the name is a confirmation that a client
cannot give by accident with a wrong identifier. The marker is the
proof of ownership that provisioning wrote.

**Consequence:** The lifecycle of ADR-217 gains DELETING to FAILED.
The data of a deleted database is gone; there is no recycle bin.

## ADR-227 - Reconciliation Without Changes

**Status:** Accepted

**Date:** 2026-12-22

**Context:** The platform database and the managed instance can
disagree: an object can be removed by hand, a deletion can leave
something behind, or an object with a generated name can appear that
CloudForge did not create.

**Decision:** GET /api/v1/provisioning/reconciliation, for the
operator only, lists the roles and databases with generated names on
the managed instance and compares them with the managed databases. It
reports the number of pending provisionings and deletions, the FAILED
databases with their reason, READY databases whose database or role
is missing, objects with the marker of a database that was deleted or
never stored as orphaned, and objects with a generated name but
without their marker as unmarked, except an interrupted creation of
pending work. It creates, changes and drops nothing. Pending work is
resumed by the worker after a restart, as before.

**Rationale:** Dropping an object that no row explains could destroy
data that someone placed there on purpose; a report leaves that
decision to an operator.

**Consequence:** Differences are not repaired automatically. A report
taken while the worker deletes can name the objects of that deletion
once.

## ADR-228 - Storage Allocation Accounting

**Status:** Accepted

**Date:** 2026-12-22

**Context:** Every managed database states the capacity it needs in
storageBytes. Without accounting, the requests of all projects could
together promise more storage than the managed instance has, and a
release that is repeated or a counter that drifts would give capacity
away twice.

**Decision:** Migration V7 adds storage_pools and
storage_allocations. One pool, managed-postgres, stands for the
managed instance; its capacity is the configuration value
CLOUDFORGE_PROVISIONING_STORAGE_CAPACITY_BYTES and is recorded with
every reservation. Each managed database has one allocation with its
requested bytes, its project and, as backend reference, its generated
database name; no caller supplies a path, device or mount point. The
request transaction stores the database, locks the pool row, sums the
requested bytes of the allocations that are not released and inserts
the allocation only if the sum stays within the capacity; otherwise
the request is refused with 409 STORAGE_CAPACITY_EXHAUSTED and nothing
is stored. The reserved capacity is always that sum, never a stored
counter. An allocation is RESERVED when requested, ATTACHED when the
database becomes READY and RELEASED, in the transaction that records
DELETED, only for a deleted database. A repeated release changes
nothing. FAILED and DELETING databases keep their capacity because
their objects may still exist. Databases that were requested before
V7 receive their allocations from the migration.

**Rationale:** Counting under one lock makes over-allocation
impossible for concurrent requests of all projects, and a sum cannot
drift or count a release twice.

**Consequence:** Requests are serialized on the pool row for the
length of one short transaction. Lowering the capacity below the
reserved sum refuses new requests until deletions free capacity.

## ADR-229 - Measured Storage Without a Quota

**Status:** Accepted

**Date:** 2026-12-22

**Context:** A reservation is a promise, not a measurement. A project
can store more than it reserved, and PostgreSQL offers no per-database
disk quota.

**Decision:** The provisioning scheduler measures every
CLOUDFORGE_PROVISIONING_STORAGE_MEASURE_INTERVAL_MS the size of each
database on the managed instance that carries the marker of its own
name and accepts connections, outside any platform transaction, and
records it with the time in the allocation. GET
/api/v1/projects/{project}/storage shows a project its allocations,
GET /api/v1/provisioning/storage shows the operator capacity,
reserved, available and used bytes and the databases that use more
than they reserved. Nothing is limited or stopped. An outage of the
managed instance is logged once and keeps the last measurement.

**Rationale:** Reporting what is measured, next to what is reserved,
is honest; enforcing a quota would need filesystem or tablespace
limits that this prototype does not have.

**Consequence:** A database can exceed its reservation; the operator
sees it in overReservation. Sizes are as old as the last measurement.

## ADR-230 - RAID Feasibility and Isolation

**Status:** Accepted

**Date:** 2026-12-22

**Context:** RAID 1 mirrors every block on two members and keeps
data readable when one member fails; RAID 0 stripes for speed and
loses everything with one member. Neither is a backup: a deletion or
a corruption is mirrored at once. Creating an array writes to block
devices, and a mistake on a real disk of the laptop or on the virtual
disk that holds WSL would destroy data.

**Decision:** RAID is demonstrated only with RAID 1 on three new
256 MiB files in /var/tmp/cloudforge-raid-test (two members and one
replacement), attached as loop devices, with the array mounted at
/mnt/cloudforge-raid-test. Physical disks, the block devices of WSL
and existing arrays are never used. Before each step the device must
be backed by one of those files, or the demonstration stops. Every
step was approved by the owner of the machine in advance; anything
beyond them needs a new approval. scripts/inspect-raid-feasibility.sh
reads the prerequisites without changing anything and decides
feasible or deferred. The inspection of this machine found the md
driver and the RAID 1 personality as kernel modules, loop devices,
no existing array, no loop device attached, enough space and the test
paths unused; mdadm is not installed and the default shell has no
root rights, so both belong to the approved steps.

**Rationale:** Files that the demonstration creates and deletes
itself cannot hold anyone else's data, and a check of the backing
file before every step keeps a changed device name from redirecting a
command to another device.

**Consequence:** All members lie on one virtual disk on one physical
drive, so they are no independent failure domains: the demonstration
shows mirroring, degraded operation and rebuild, not protection
against a failing drive. Managed databases do not use the array.

## ADR-231 - Metrics Exposure and Cardinality

**Status:** Accepted

**Date:** 2026-12-22

**Context:** An operator needs to see command outcomes, deployment
times, provisioning failures, node and database state and the
answers of the gateway and the broker. Metrics name what they count;
a label with a project, application, topic or node would reveal
tenants to whoever reads the metrics and would grow the number of
series with every new tenant.

**Decision:** The Control Plane uses Micrometer with a Prometheus
registry; the gateway and the broker, which have no framework, write
the same text format themselves. Each process publishes one metrics
endpoint that answers only a monitoring token, a separate token whose
SHA-256 hash is CLOUDFORGE_MONITORING_TOKEN_HASH and which grants
nothing else; the actuator still exposes only health, whose liveness
probe holds only the process state and whose readiness probe adds the
platform database. Labels take
only fixed values, an enum or an error code, and every series is
registered at start, so the number of series does not depend on the
data. Events are counted where they finish, once: the first result of
a command, a provisioning attempt of the worker that owned the
database, an answer of the gateway or the broker. State is sampled
from one read-only snapshot of PostgreSQL on its own scheduler and is
NaN until the first sample; a failed sample keeps the last values and
counts as failed.

**Rationale:** Fixed labels keep the metrics free of tenant data and
bounded in size; a separate token lets a monitoring system read them
without operator rights, and sampling state from the database shows
the same truth as the APIs.

**Consequence:** Counters start at zero when a process restarts, and
state is as old as the last sample. Per-project or per-node figures
are not available as metrics; the APIs remain the source for them.

## ADR-232 - Request IDs, Log Format and Audit Events

**Status:** Accepted

**Date:** 2026-12-23

**Context:** An operator who is told that a request failed needs to
find its log lines, the reason and what it changed, without reading
secrets. Headers come from callers, and a forged value must not be
able to split or fake a log line. Who granted or used access to a
database must be traceable after the fact, but anonymous requests
must not be able to fill a table.

**Decision:** A filter gives every request of the Control Plane an
ID: a single caller-supplied X-Request-Id of 8 to 64 safe characters
is kept, anything else is replaced by a UUID. The ID is returned,
put into the log context and printed in every log line of the
request; CLOUDFORGE_LOG_FORMAT=ecs or logstash switches to the JSON
lines of Spring Boot, plain text stays the default. The gateway
applies the same rule and passes the ID to the application. The
Agent and the provisioning worker are correlated by the command ID
and the database ID that their log lines already carry; the worker
puts the database ID into the log context. Requests that issue or
revoke project tokens, create or delete managed databases or issue
credentials are audited by an interceptor that runs before the
authentication and records, after the answer, the request ID, the
actor (operator or project token ID), the project, the resource,
the outcome and the error code, in migration V8's audit_events and
in the log category cloudforge.audit. Requests without an accepted
token are only logged. Events are deleted after a retention of 90
days by default, and only the operator reads them.

**Rationale:** Identifiers and codes are enough to trace an
operation and never carry a secret; a strict format makes the ID
safe to log. Recording after the answer audits refusals and
failures as well as successes with one mechanism.

**Consequence:** An event is stored after the answer in its own
transaction: if PostgreSQL fails at that moment the event is lost,
logged and counted in cloudforge_audit_write_failures_total. The
Agent does not send request IDs. Bodies and messages are never
audited, so an event shows that a request failed, not its input.

## ADR-233 - Loopback Prometheus and Grafana

**Status:** Accepted

**Date:** 2026-12-23

**Context:** Metrics that nobody stores cannot show a trend, and
alert thresholds need measured baselines. A monitoring stack must
not publish metrics or a login page beyond the machine, and its
configuration must not hold the monitoring token.

**Decision:** scripts/start-monitoring.sh runs prom/prometheus:v3.5.0
and grafana/grafana:12.1.1 in the network of the host, listening on
127.0.0.1 only. Prometheus scrapes the Control Plane, the gateway and
the broker every 15 s with the monitoring token, which the script
copies into the container from a private temporary file, keeps 7
days and at most 1 GB, and evaluates alerts.yml. Grafana provisions
one read-only data source and one dashboard, has no anonymous access
and no plugin downloads, and reads its admin password from a file
the script copies into the container, so neither secret appears in
the container settings. Configuration is copied into the containers, not
bind-mounted, because the Docker engine of the development machine
does not see every host path. Alert thresholds come from the
measurements of scripts/demo-monitoring.sh.

**Rationale:** Loopback listeners and a token outside the repository
keep the stack as private as the services it reads; pinned images
make it reproducible.

**Consequence:** Prometheus itself has no login; anyone on the
machine can read the metrics it stored, which hold no tenant data.
Alertmanager is not part of the stack: alerts are visible in
Prometheus and Grafana, not sent anywhere. Thresholds measured on one
laptop are starting points.

## ADR-234 - Day 06 Final Acceptance

**Status:** Accepted

**Date:** 2026-12-23

**Context:** The Day 06 completion gate requires database isolation
and metrics demonstrated, RAID claimed only if it was tested safely,
all tests passing, limitations recorded and the Day 07 handoff
complete. Figures of earlier days must not stand in for current
results.

**Decision:** The final acceptance packages all four executables,
runs the complete regression with every E2E, Docker and managed
database test enabled, starts the Control Plane on a copy of the
development database, runs the workload, broker and monitoring
demonstrations and checks that the containers and volumes of the
host are unchanged. RAID is reported from the run of D6.08 and not
repeated, because each RAID run needs root rights and its own
approval.

**Rationale:** One run of everything on the final source shows
that the parts work together; repeating the RAID test would touch
loop devices again without adding evidence about the code.

**Consequence:** The RAID evidence is from the source of D6.08; the
script has not changed since. The acceptance describes one laptop.

## ADR-235 - Release Scope and Blocker Policy

**Status:** Accepted

**Date:** 2026-12-23

**Context:** Day 07 turns six days of features into one release. A
release must not promise what was not tested end to end, and late
changes must not weaken the safeguards of the earlier days.

**Decision:** The release v1.0.0 contains the core orchestration
path, the gateway and the broker, and as optional, configured
capabilities the managed databases, storage accounting, metrics,
request IDs, audit events and the monitoring scripts. The RAID 1
prototype stays an experiment run by hand. VM provisioning, a web
dashboard, multi-node high availability and automatic deployment are
not part of the release. A release blocker is a failing required test
or gate, a security defect such as an exposed secret, a bypassed
authentication or access to another project, a loss of data, or a
failed clean-checkout or Compose start. Each blocker is reproduced,
gets a regression test and the smallest safe fix on its own branch.
Everything else is recorded as a known limitation. No new feature
module and no migration enter Day 07 without a separate review.

**Rationale:** A smaller verified platform is worth more than a broad
unfinished one; a fixed blocker list keeps the freeze from becoming
new development.

**Consequence:** Gaps that are not defects, such as images, the
Compose stack, the command-line tool, coverage and scans, are release
work of their own Day 07 tasks, not fixes. Experimental and excluded
capabilities are named as such wherever the release is described.

## ADR-236 - Release Delivery Design

**Status:** Accepted

**Date:** 2026-12-23

**Context:** A release needs reproducible artifacts, a documented
start from a clean checkout and published images whose origin can be
proven, on a private repository and one development laptop.

**Decision:** The control plane, the gateway and the broker are
published as images that copy the jars of the CI build onto
eclipse-temurin:21-jre pinned by digest, run as a non-root user,
declare a health check and carry the source, revision and version as
labels. The Node Agent stays a host process, released as a jar with
its SHA-256, because it drives Docker through its CLI and reports the
capacity of the host; a container would need the Docker socket, which
equals root on the host. infrastructure/release/compose.yml starts a
release stack under its own project name and volumes, with its
PostgreSQL on 127.0.0.1:5435 and the services in the network of the
host on their loopback ports. scripts/cloudforge.sh calls the API with
curl. CI adds a coverage report and a dependency and secret scan. A
delivery workflow, never run for pull requests, builds candidate
images from main on request, scans and publishes them to the GitHub
Container Registry with write access to packages in that job only and
records their digests; the tag v1.0.0 adds the version tag to the
same digests. The Maven version becomes 1.0.0 in the release task.

**Rationale:** Copying verified jars keeps the images equal to what
the tests ran; tagging candidate digests instead of rebuilding keeps
the released images equal to what the smoke test pulled.

**Consequence:** Deployment stays manual or local; nothing is
deployed automatically. Migrations V1 to V8 are forward-only, so a
rollback of the images after a schema change needs a restored backup.

## ADR-237 - Patched Dependency Versions

**Status:** Accepted

**Date:** 2026-12-24

**Context:** The dependency scan prepared for D7.09, Trivy 0.77.0 run
offline against the Maven repository of a finished build, found 29
vulnerabilities in the control plane, 11 of them CRITICAL, and 11 in
each of the gateway, the broker and the Node Agent. Those with a
fixed release on the line in use were in embedded Tomcat 10.1.55 (six
CRITICAL), Jackson 2.21.4 (in all four executables), the PostgreSQL
driver 42.7.11 and the Log4j API 2.24.3 of the logging bridge. Spring
Boot 3.5.16, the last release of 3.5, manages these versions. Under
ADR-235 a known vulnerability with a fixed release is a security
defect and so a release blocker.

**Decision:** The root POM sets tomcat.version 10.1.63,
jackson-bom.version 2.21.10, postgresql.version 42.7.15 and
log4j2.version 2.25.6, the newest releases of these lines.
DependencyVersionsTest in each executable module fails when an older
version is resolved. Spring Boot stays on 3.5.16 and Spring Framework
on 6.2.19, its newest release: Spring Framework 7.0.9 is the only
release that fixes the remaining Spring advisories, and moving to it
means Spring Boot 4, a major migration rather than the smallest safe
fix. The remaining advisories were checked against the source.
CVE-2026-47884 needs XsltView and view rendering; CVE-2026-47890 and
CVE-2026-59313 need Server-Sent Events; CVE-2026-59414, still without
a fix, needs the request matchers of Spring Security;
CVE-2026-59282 needs binding of user-supplied property paths;
CVE-2026-47889 needs WebFlux on Jetty; CVE-2026-59281 needs rendered
field errors. The control plane uses none of them: its REST
controllers answer JSON from request bodies and annotated simple
parameters, it has no views, no Spring Security and no WebFlux, and
the actuator exposes only the health endpoint.

**Rationale:** Releases of the same lines keep the APIs that Spring
Boot 3.5 was built and tested against, so the full gates can verify
the change in the release week; a migration to a new major version
could not be verified to the same standard in that time.

**Consequence:** The scan exceptions of D7.09 name exactly these
remaining advisories with this reasoning and an expiry. A change that
adds views, Server-Sent Events, Spring Security or form binding to the
control plane must review them again; moving to Spring Boot 4 is
future work.

## ADR-238 - CI Quality and Supply Chain Gates

**Status:** Accepted

**Date:** 2026-12-28

**Context:** ADR-236 adds a coverage report and a dependency and secret
scan to CI. The release also needs its builds to be repeatable and its
pipeline to run only the code that was reviewed. A scan that reaches
Maven Central for every POM was refused with HTTP 429 in trials, and a
scan that fails on findings nobody can fix would teach people to
ignore it.

**Decision:** Actions are pinned by commit to the newest release of
their current major version, named in a comment, and the PostgreSQL
service image by digest. JaCoCo writes a coverage report for every
module and the job summary shows it; no threshold is enforced. Right
after the build, Trivy 0.77.0 scans the repository offline against the
Maven repository of that build and fails on any secret and on any
CRITICAL vulnerability with a fixed release. Exceptions live only in
.trivyignore.yaml, each naming one advisory, the exact package version,
the reviewed reason and an expiry date; a second run lists every
finding of every severity, exceptions included, in the job summary and
the report artifact. target/ is skipped by the scan, and the jars are
scanned inside the release images. The jars carry a fixed output
timestamp and Maven runs in UTC, and the Maven wrapper checks the
SHA-256 of the distribution. The protection of main is proposed with
the check Build and Test required, no force pushes and no deletion; it
is enabled only after a separate approval, as recorded for Day 07 in
D7.00.

**Rationale:** Pinned inputs and reproducible jars make a CI run
repeatable and its checksums meaningful. Failing on what can be fixed,
and recording what cannot with a reason and a date, keeps the gate
strict without hiding anything.

**Consequence:** Updating an action, the PostgreSQL image or Trivy is a
reviewed change of the workflow. An exception that expires fails CI
until it is reviewed again. Builds with a umask other than 022 produce
jars with other file modes.

## ADR-239 - Image Delivery Workflow

**Status:** Accepted

**Date:** 2026-12-28

**Context:** ADR-236 publishes the release images to the GitHub
Container Registry from a workflow that never runs for pull requests,
and tags the version on the digests that were verified. A publishing
step that only GitHub can run cannot be tested before it is trusted,
and a registry tag can be moved after the fact.

**Decision:** .github/workflows/cd.yml runs on request on main and on
a pushed tag v<version>. Its steps live in scripts/release-images.sh.
The candidate job takes the jars of the successful CI push run of the
same commit on main and checks their SHA-256, builds the three images
labelled with the Maven version and the commit, scans each image with
Trivy 0.77.0 (secrets and fixable CRITICAL vulnerabilities fail it,
with the exceptions of .trivyignore.yaml), pushes them as
ghcr.io/goutham-n-17/cloudforge-SERVICE:sha-<commit> and records their
digests; a candidate that exists is never replaced. A second job on a
fresh runner pulls the images by digest and runs the release stack
verification against them. The tag job accepts only a tag that names
the Maven version, a release version and a commit on main with a
successful CI run; it copies each candidate manifest unchanged to the
version tag and refuses a version tag that names other images; the
tagged digests are verified the same way. The Dockerfiles install the
security updates of the Ubuntu packages when an image is built and
remove the unused pebble binary of the base image, whose Go runtime
had vulnerabilities with fixed releases; the release stack
verification checks both. Only the candidate and tag jobs have write
access to packages, through the job token; nothing runs for pull
requests. scripts/verify-delivery.sh, a CI step, runs the same script
against a registry of its own on every push. Deployment stays manual:
the images are started with infrastructure/release/compose.yml, and a
rollback starts earlier images by digest.

**Rationale:** Building from the CI jars, which are byte-identical to
any rebuild from a git checkout (ADR-238), keeps the images equal to
what the tests ran; copying the manifest keeps the released digests
equal to what the smoke test pulled. Keeping the steps in a script
lets every change be tested against a real registry before GitHub runs
them.

**Consequence:** Jars are byte-identical to those of CI when built
from a git checkout; a copy of the sources whose files are executable,
as on a Windows drive, gives the pom.xml inside the common jar another
file mode. Images are not byte-identical between builds, since the
package updates and layer times differ, so the digest that was scanned
and verified is the one recorded and tagged. The jar artifact of a CI
run is kept seven days, so a candidate is published within seven days
of the CI run on main, or CI is run again. A failed candidate is
replaced only by a new commit. Migrations are forward-only: images
older than the schema of the platform database need the backup taken
before the upgrade.

## ADR-240 - Release Version from the Build

**Status:** Accepted

**Date:** 2026-12-29

**Context:** The release is version 1.0.0, and the tag job of ADR-239
accepts a tag v<version> only when it names the Maven version of its
commit. Raising the poms from 0.1.0-SNAPSHOT to 1.0.0 reproduced a
defect: GET /api/v1/health still answered "version": "0.1.0-SNAPSHOT",
and the Agent still registered agent_version 0.1.0-SNAPSHOT, because
both were literals in the code. Six older scripts also named the jars
with the old version.

**Decision:** The Control Plane build writes
META-INF/build-info.properties (the build-info goal of the Spring Boot
Maven plugin) and the health endpoint reports its version. The Agent
build filters com/cloudforge/agent/agent-version.properties with the
Maven version, and the Agent prints and registers that version. A
build without these files (outside Maven) reports "unknown"; a build
by Maven always has them. Surefire passes the Maven version to the
tests, which compare the reported versions with it; the release stack
verification compares the version of the health endpoint and the
registered Agent version with the version of the checked-out pom.xml.
The scripts find the jars by pattern.

**Rationale:** The version is set in one place, the poms, and every
report follows it, so a later release cannot keep an earlier version.
The time of the build information is project.build.outputTimestamp,
so the jars stay byte-identical between builds (ADR-238).

**Consequence:** Raising the version is a change of the six poms only.
The Control Plane stores the agent_version a node registered with;
heartbeats do not carry it, so an enrolled Agent restarted with a newer
jar keeps the version stored at its registration. The Control Plane
does not compare versions.

## ADR-241 - Read API for the Dashboard

**Status:** Accepted

**Date:** 2026-12-29

**Context:** The web dashboard of Day 08, approved on 2026-12-29,
shows counters, health, charts of commands and of node resources,
alerts, capacity against reservations and an activity feed per
deployment. The Control Plane stored all of it but answered only
single records: there was no list of nodes, deployments or projects,
and no way to read node metrics, the activity of a deployment or
anything aggregated. The node list and detail of ADR-055 were defined
and tested on Day 01 and held back until an administrator token
existed.

**Decision:** Seven GET endpoints, all for the operator token only:
the node list and detail of ADR-055, the stored metrics of a node, the
deployment list, the activity of a deployment, the project list and an
overview. They change nothing and read with plain SQL in one read-only
transaction each, like the audit API: lists page by a key (before, or
after for projects) and read one more row to know whether a page
follows; every parameter has a range, and a value outside it answers
400 VALIDATION_FAILED naming the rule. Listed deployments have the
shape of GET /api/v1/deployments/{id}. The overview derives its alerts
from the stored state when it is asked: unreachable or suspect nodes,
ready nodes waiting for reconciliation, deployments that should run but
are not reported running, commands failed or expired in the last 24
hours and failed databases. A deployment whose start or restart is
still active, or succeeded less than two minutes ago without a report
since, is not an alert yet, because only a report of the Agent sets
the observed state.

**Rationale:** The dashboard needs only reads, and each panel maps to
one answer, so it makes few requests and the browser holds no logic of
its own about states. Deriving alerts on request needs no new table,
no migration and no background job, and an alert disappears when its
cause does. One token kind per path keeps the rule of the endpoint
inventory test: a new path that is not protected fails it.

**Consequence:** The overview reads several tables on each request;
commands per day scan the commands created in the window, which has no
index of its own. This is fine for the scale of one host and is
measured with the dashboard. Alerts have no history and no
acknowledgement, and the alert counts are capped at 200 of each kind.
A deployment is reported running only after the Agent's next status
report, up to 15 seconds after its start by default.

## ADR-242 - Web Dashboard Stack and Sign-In

**Status:** Accepted

**Date:** 2026-12-29

**Context:** Day 08 adds a web dashboard for the operator. The approved
look is a console: a dark side navigation, breadcrumbs, counter boxes,
charts and tables, and a page per application with tabs and an
activity feed. Its data comes only from the read API of ADR-241 and
the existing operator endpoints, and every one of them takes the
operator token. The build must run in the existing single CI job, and
nothing in the repository was written for a browser yet.

**Decision:** The dashboard lives in frontend/ as a single-page
application in TypeScript with React 19, built by Vite. Its components
come from the open-source Cloudscape Design System (Apache-2.0) in
dark mode, which gives the console look without drawing our own
widgets; it carries the CloudForge name only. Every dependency is
pinned to an exact version and package-lock.json is committed; CI
installs it with npm ci without install scripts, then lints, type-checks,
tests and builds it after the Java build and before the dependency
scan, which skips node_modules and reads package-lock.json instead. The operator signs in
with the operator token: the dashboard checks it with one operator-only
read, keeps it in memory only and sends it only in the Authorization
header of requests to its own origin. It never writes it to local
storage, session storage, cookies or the address. Any answer 401 ends
the session and says why; reloading the page signs out.

**Rationale:** Cloudscape is built for this kind of console and its
tables, charts and status indicators are accessible as they come.
Keeping the token in memory means a script that runs later in the
browser, or a copied address, cannot find it; the cost is signing in
again after a reload, which suits an operator console. One origin for
the page and the API needs no CORS on the Control Plane. Running the
frontend checks in the existing job keeps the one required check of
the branch protection.

**Consequence:** CI sets up Node.js 26 and npm and runs the dashboard
checks in the same job. During development Vite proxies /api to the
Control Plane on 127.0.0.1:8080; the release serves the built files
from nginx with the same proxy (D8.08).

## ADR-243 - Dashboard Image and Same-Origin Proxy

**Status:** Accepted

**Date:** 2026-12-30

**Context:** The release runs every service from published images on
the loopback address of one host. The dashboard is a set of static
files that call the Control Plane API with the operator token; served
from another origin than the API, the browser would need CORS and the
token would cross origins.

**Decision:** An image cloudforge-dashboard serves the files built by
CI with an unprivileged nginx (user 101) pinned by digest, under the
Compose profile dashboard on 127.0.0.1:8070. The same nginx forwards
/api/ to the Control Plane, so pages and API share one origin and the
Control Plane is unchanged. It refuses the paths of the Agents, the
gateway and the monitoring scraper with 404, sends a content security
policy that allows only its own origin, and keeps the API answers
uncompressed. Its root file system is read-only and it has no
capabilities. CI uploads the built files with their checksums; the
delivery workflow checks them, builds, scans and publishes the image
with the three others, and a version tag names its digest like theirs.

**Rationale:** nginx serves static files and proxies with a few lines
of configuration, and the unprivileged image needs no root at any
point. One origin keeps the token in one place and the policy strict.
Building from the files CI tested, instead of building again in the
delivery job, keeps the tested and the published files the same.

**Consequence:** The base image pins the nginx of its build, so the
Dockerfile installs a fixed nginx from nginx.org by version (1.30.9:
the nginx 1.30.6 of the base image has four CRITICAL findings fixed in
1.30.7); a later fix means a new version there or a new base image
digest. The dashboard follows the Control Plane address of the host
network, 127.0.0.1 and CLOUDFORGE_SERVER_PORT. Remote access needs a
TLS proxy in front of it, as for the API. When the Control Plane is
down the pages load and every read shows 502.

## ADR-244 - Browser Tests Inside the Release Check

**Status:** Accepted

**Date:** 2026-12-30

**Context:** The unit tests of the dashboard run its pages against a
fake API in jsdom. They cannot show that the built files load under the
content security policy of nginx, that the same-origin proxy carries
the operator token, or that the pages read the real answers of the
Control Plane.

**Decision:** Playwright tests in frontend/e2e run in Chromium against
the release stack. scripts/verify-release.sh runs them in section 10b,
after it has enrolled a node, deployed and created and deleted a
managed database, inside mcr.microsoft.com/playwright pinned by digest,
whose version must equal @playwright/test in the lock. The container
runs as the user of the script without capabilities on the host
network; the operator token reaches it in a file with mode 600, never
on a command line. Every test fails on a policy violation, a page
error or a console error. Seven screenshots are kept, by CI as an
artifact.

**Rationale:** Running inside the release check uses the stack, the
data and the cleanup that already exist, and every place that verifies
the release, CI and both smoke jobs of the delivery workflow, runs the
browser tests too. The Playwright image brings Chromium and its
libraries, so the runner installs no browser.

**Consequence:** verify-release.sh needs frontend/node_modules from
npm ci and pulls the Playwright image of 2.6 GB (2,575,180,476 bytes
measured) once per runner. A new version of @playwright/test needs the
image of the same version and its digest.
