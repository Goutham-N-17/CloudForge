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
