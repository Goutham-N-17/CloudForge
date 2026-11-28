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
