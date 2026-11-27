# CloudForge

A Java-based infrastructure orchestration and Platform
as a Service (PaaS) project.

CloudForge is designed to provide centralized infrastructure
management, application deployment, workload scheduling,
node monitoring and supporting platform services.

## Development Status

CloudForge Core PaaS is under active development.

### Implemented

- Java 21 multi-module Maven project.
- Spring Boot Control Plane.
- REST and Actuator health endpoints.
- PostgreSQL Docker Compose infrastructure.
- Persistent database storage.
- HikariCP connection pooling.
- Spring Data JPA and Hibernate configuration.
- Flyway schema management infrastructure.
- Separate development and test databases.
- UTC timestamp configuration.
- Eight passing local automated tests.
- GitHub Actions CI pipeline.

The updated PostgreSQL-enabled CI workflow is awaiting
remote verification.

### Planned

- Node registration and authentication.
- Node Agent communication.
- Heartbeat and health management.
- Durable command processing.
- Workload scheduling and container orchestration.
- Application deployment.
- Monitoring and infrastructure management.
- Gateway, rate limiting and messaging services.

## Technology Stack

| Technology | Purpose |
|---|---|
| Java 21 | Primary programming language |
| Maven 3.9.16 | Build and dependency management |
| Spring Boot 3.5.16 | Control Plane framework |
| PostgreSQL 17 | Persistent relational database |
| Hibernate | Object-relational mapping |
| HikariCP | Database connection pooling |
| Flyway | Database migrations |
| Docker Compose | Local infrastructure |
| JUnit 5 | Automated testing |
| GitHub Actions | Continuous integration |

## Repository Structure

    CloudForge/
    |-- common/
    |-- control-plane/
    |-- node-agent/
    |-- gateway/
    |-- message-broker/
    |-- infrastructure/
    |-- tests/
    |-- docs/
    |-- .github/workflows/
    |-- docker-compose.yml
    |-- pom.xml
    |-- mvnw
    |-- mvnw.cmd
    |-- .env.example
    |-- README.md

The common and control-plane modules are currently active.
Other modules are reserved for subsequent milestones.

## Local Development Prerequisites

- Java 21 LTS.
- Git.
- Docker Engine and Docker Compose.
- Windows PowerShell and Ubuntu WSL2 for the verified
  local development environment.

The Maven Wrapper is included in the repository.

## Environment Configuration

From Windows PowerShell in the project root:

    Copy-Item .env.example .env

Set POSTGRES_PASSWORD in .env to a strong local password.

Do not commit the .env file.

Do not overwrite an existing .env file or change an
existing database password without coordinating the
database configuration.

## Start PostgreSQL

From Ubuntu WSL2, navigate to the project root:

    docker compose up -d --wait postgres
    docker compose ps

Create the separate test database on first-time setup:

    docker compose exec -T postgres psql -X -U cloudforge -d postgres -c "CREATE DATABASE cloudforge_test OWNER cloudforge;"

This database creation command only needs to run once.

## Build and Test

From Windows PowerShell in the project root, load the
database environment variables:

    Get-Content ".env" | ForEach-Object {
        if ($_ -match '^(POSTGRES_DB|POSTGRES_USER|POSTGRES_PASSWORD|POSTGRES_PORT|POSTGRES_HOST)=(.*)$') {
            [System.Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], "Process")
        }
    }

Run the complete Maven build:

    .\mvnw.cmd -B clean verify

On Linux, export the corresponding database environment
variables before executing:

    ./mvnw -B clean verify

PostgreSQL must be running before executing integration
tests.

## Start the Control Plane

From the project root:

    java -jar control-plane/target/control-plane-0.1.0-SNAPSHOT.jar

The default HTTP address is:

    http://127.0.0.1:8080

## Health Endpoints

| Endpoint | Purpose |
|---|---|
| GET /api/v1/health | Control Plane health response |
| GET /actuator/health | Application and dependency health |

## Automated Tests

Current locally verified test suite:

| Test Class | Tests |
|---|---|
| HealthControllerTest | 3 |
| DatabaseIntegrationTest | 5 |
| Total | 8 |

Tests use a dedicated cloudforge_test database.

## Continuous Integration

GitHub Actions executes the Maven clean verify command
using Java 21 and a temporary PostgreSQL test service.

Text test reports are retained for seven days.

## Documentation

- docs/ARCHITECTURE.md
- docs/DATABASE_DESIGN.md
- docs/API_CONTRACTS.md
- docs/DECISIONS.md
- docs/DEVELOPMENT_PROGRESS.md
- docs/BENCHMARKS.md

## Security and Development Notes

- Never commit database passwords or node credentials.
- Do not expose local development services publicly.
- Do not use docker compose down -v unless intentional
  permanent database data deletion is required.
- Local infrastructure is not production-hardened.
