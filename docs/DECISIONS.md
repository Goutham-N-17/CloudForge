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

Status: Initial CI verified; PostgreSQL-enabled CI verification pending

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

Remote workflow execution is awaiting verification.
