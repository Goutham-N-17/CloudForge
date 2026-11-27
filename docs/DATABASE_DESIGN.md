# CloudForge Database Design

## 1. Overview

CloudForge uses PostgreSQL as the persistent relational
database for its Control Plane.

The database will store infrastructure metadata, node
registrations, authentication credentials, workload
information, commands and operational metrics.

Status: Database infrastructure implemented.
Application schema implementation is pending D1.08.

## 2. Technology Stack

| Component | Version |
|---|---|
| PostgreSQL | 17.12 (locally verified) |
| PostgreSQL JDBC Driver | 42.7.11 |
| Hibernate ORM | 6.6.53.Final |
| HikariCP | 6.3.3 |
| Flyway | 11.7.2 |
| Spring Boot | 3.5.16 |

## 3. Database Deployment

PostgreSQL runs inside a Docker container managed by
Docker Compose within Ubuntu WSL2.

- Container: cloudforge-postgres
- Docker image: postgres:17
- Host address: 127.0.0.1
- Host port: 5433
- Container port: 5432
- Docker network: cloudforge_network
- Persistent volume: cloudforge_postgres_data
- Volume mount: /var/lib/postgresql/data

Database persistence has been verified by removing and
recreating the PostgreSQL container without deleting its
persistent volume.

Persistent volumes are not a substitute for database
backups or storage redundancy.

## 4. Database Environments

| Environment | Database | Spring Profile |
|---|---|---|
| Development | cloudforge | default |
| Local testing | cloudforge_test | test |
| GitHub Actions | cloudforge_test | test |

Local development and testing use separate logical
databases within the same PostgreSQL instance.

GitHub Actions is configured to provision a temporary
PostgreSQL service container for each CI job.

Remote CI verification is pending.

## 5. Connection Management

CloudForge uses HikariCP for JDBC connection pooling.

| Configuration | Development | Testing |
|---|---|---|
| Maximum pool size | 10 | 5 |
| Minimum idle connections | 2 | 1 |
| Connection timeout | 10000 ms | 10000 ms |
| Idle timeout | 300000 ms | 300000 ms |
| Maximum lifetime | 1800000 ms | 1800000 ms |
| Validation timeout | 3000 ms | 3000 ms |

Pool sizes are initial development settings and have
not yet been performance-tuned.

## 6. Schema Migration Strategy

Flyway manages all application database schema changes.

Migration directory:

    control-plane/src/main/resources/db/migration/

Migration naming convention:

    V1__description.sql
    V2__description.sql

Hibernate is configured with ddl-auto=validate.
Hibernate must not automatically modify the schema.

Flyway clean operations are disabled.

The flyway_schema_history table has been initialized
in both development and test databases.

Applied application migrations: 0.

The first application migration will be introduced
during D1.08.

## 7. Timestamp Strategy

CloudForge uses UTC for internal timestamp handling.

- Application JVM timezone: UTC
- Maven Surefire test JVM timezone: UTC
- Hibernate JDBC timezone: UTC
- PostgreSQL JDBC session timezone: UTC, verified

Java Instant and PostgreSQL TIMESTAMPTZ will be
preferred for absolute timestamps.

## 8. Planned Database Entities

The following entities are planned but not implemented:

- Node
- NodeMetric
- EnrollmentToken
- NodeCredential

Additional workload and command entities will be
introduced in subsequent development milestones.

Detailed table definitions, relationships, constraints
and indexes will be documented during implementation.

## 9. Security

- Local database credentials are stored in .env.
- The .env file is excluded from Git.
- The database port is published on localhost.
- CI uses disposable test-only credentials.
- Password authentication was verified over the
  Docker network.
- Destructive Flyway clean operations are disabled.

Current limitations:

- Development and test databases share credentials.
- The local database role has administrative privileges.
- PostgreSQL local authentication includes trust rules.
- Production TLS and least-privilege database roles
  are not yet configured.
- Database backup and recovery procedures are pending.
- PostgreSQL container image digest pinning is pending.

## 10. Verification Results

Verified on 2026-11-27:

- PostgreSQL container health
- Docker volume persistence
- JDBC connectivity
- HikariCP connection pooling
- Flyway schema history initialization
- Hibernate initialization
- Development and test database selection
- UTC session timezone
- Eight automated tests passed
- Maven clean verify completed successfully

Remote CI verification remains pending.
