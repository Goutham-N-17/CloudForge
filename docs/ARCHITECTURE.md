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

Remote CI verification is pending.

### Current Infrastructure Limitations

- Local development and testing share one database server.
- Database roles are not yet restricted to least privilege.
- Database backups and recovery are not implemented.
- High availability and replication are not implemented.

See DATABASE_DESIGN.md for additional details.
