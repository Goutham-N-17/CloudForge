
# CloudForge

A Java-based infrastructure orchestration and Platform
as a Service (PaaS) project.

CloudForge is designed to provide centralized infrastructure
management, application deployment, workload scheduling,
node monitoring and supporting platform services.

## Development Status

Current milestone: D1.09 - Secure Enrollment and
Node Credential Services.

The core persistence layer is implemented, locally
verified and integrated into main.

D1.08 remote CI verification has passed.
D1.08 passed feature branch, pull request and main
branch CI verification.
### Implemented

#### Development Foundation

- Java 21 multi-module Maven project.
- Spring Boot Control Plane.
- REST and Actuator health endpoints.
- Maven Wrapper.
- GitHub Actions CI pipeline.
- Feature branch and pull request development workflow.

#### Database Infrastructure

- PostgreSQL Docker Compose infrastructure.
- Persistent database storage.
- HikariCP connection pooling.
- Spring Data JPA and Hibernate.
- Versioned Flyway database migrations.
- Separate development and test databases.
- UTC timestamp configuration.

#### Core Persistence Layer

- Four core database tables.
- 53 database columns.
- 37 named database constraints.
- 15 database indexes.
- Four JPA entities.
- Four Spring Data JPA repositories.
- 39 custom repository methods.

#### Data Integrity and Concurrency

- UUID-based node identity.
- Explicit node lifecycle states.
- Optimistic node versioning.
- Pessimistic database row locking.
- Enrollment token expiration and consumption rules.
- Hash-only credential persistence model.
- Single-active-credential database enforcement.
- Conditional credential usage timestamp updates.
- Transactional registration persistence protocol.
- Transactional credential rotation persistence protocol.
- Historical node metric storage and retrieval.
- Bounded historical metric deletion.

#### Automated Verification

- 119 passing automated tests.
- Nine automated test classes.
- 24 direct database constraint tests.
- Eight transaction and concurrency tests.
- Real PostgreSQL integration testing.
- Automatic transaction rollback.
- Targeted committed test fixture cleanup.

The PostgreSQL-enabled CI workflow passed remote
verification for D1.07.

D1.08 has passed complete local Maven verification.

### Planned

- Secure enrollment token generation and issuance.
- Node credential generation and authentication.
- Node registration REST APIs.
- Node Agent communication.
- Heartbeat processing and health management.
- Automatic metric sampling and retention scheduling.
- Durable command processing.
- Workload scheduling and container orchestration.
- Application deployment.
- Database provisioning.
- Monitoring and infrastructure management.
- Gateway and rate limiting.
- Message broker and event streaming.
- Load balancing and failover.

## Architecture

CloudForge uses a modular monolith architecture for
the Control Plane.

Node Agents will operate as separate processes and
communicate with the Control Plane through agent-initiated
REST polling.

### Core Persistence Architecture

```mermaid
flowchart TD
    S[Control Plane Services - Planned]

    S --> NR[Node Repository]
    S --> MR[Node Metric Repository]
    S --> TR[Enrollment Token Repository]
    S --> CR[Node Credential Repository]

    NR --> JPA[Spring Data JPA]
    MR --> JPA
    TR --> JPA
    CR --> JPA

    JPA --> H[Hibernate]
    H --> CP[HikariCP]
    CP --> PG[(PostgreSQL)]

    F[Flyway Migrations] --> PG
```

The repository and database layers are implemented.

Production service orchestration remains pending.

## Database Design

The initial database schema is managed through the
immutable Flyway V1 migration.

| Table | Responsibility |
|---|---|
| nodes | Node identity, capacity, lifecycle and latest heartbeat state |
| node_metrics | Historical resource utilization samples |
| enrollment_tokens | Single-use enrollment authorization |
| node_credentials | Revocable per-node authentication credentials |

### Schema Inventory

| Database object | Count |
|---|---:|
| Application tables | 4 |
| Columns | 53 |
| Primary keys | 4 |
| Foreign keys | 3 |
| Unique constraints | 5 |
| Check constraints | 25 |
| Total named constraints | 37 |
| Database indexes | 15 |

### Repository Inventory

| Repository | Custom methods |
|---|---:|
| NodeRepository | 9 |
| NodeMetricRepository | 8 |
| EnrollmentTokenRepository | 10 |
| NodeCredentialRepository | 12 |
| Total | 39 |

The database enforces referential integrity, valid
resource measurements, unique enrollment token hashes,
unique credential hashes and at most one active
credential per node.

See [Database Design](docs/DATABASE_DESIGN.md) for
additional implementation details.

## Technology Stack

| Technology | Purpose |
|---|---|
| Java 21 | Primary programming language |
| Maven 3.9.16 | Build and dependency management |
| Spring Boot 3.5.16 | Control Plane framework |
| Spring Data JPA | Repository abstraction |
| PostgreSQL 17 | Persistent relational database |
| Hibernate | Object-relational mapping |
| HikariCP | Database connection pooling |
| Flyway | Database migrations |
| Docker Compose | Local infrastructure |
| JUnit 5 | Automated testing |
| AssertJ | Fluent test assertions |
| GitHub Actions | Continuous integration |

## Repository Structure

    CloudForge/
    |-- common/
    |-- control-plane/
    |   |-- src/
    |       |-- main/
    |       |   |-- java/
    |       |   |-- resources/
    |       |       |-- db/migration/
    |       |       |-- application.yml
    |       |-- test/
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

Other module paths represent planned components and may
not yet exist in a fresh repository checkout.

## Local Development Prerequisites

- Java 21 LTS.
- Git.
- Docker Engine and Docker Compose.
- Windows PowerShell and Ubuntu WSL2 for the verified
  local development environment.

The Maven Wrapper is included in the repository.

## Environment Configuration

From Windows PowerShell in the project root:

```powershell
if (-not (Test-Path ".env")) {
    Copy-Item ".env.example" ".env"
}
```

Set POSTGRES_PASSWORD in .env to a strong local password
before starting PostgreSQL for the first time.

Do not commit the .env file.

Do not overwrite an existing .env file or change an
existing database password without coordinating the
database configuration.

## Start PostgreSQL

From Ubuntu WSL2, navigate to the project root:

```bash
docker compose up -d --wait postgres
docker compose ps
```

Create the separate test database on first-time setup:

```bash
docker compose exec -T postgres psql -X \
  -U cloudforge \
  -d postgres \
  -c "CREATE DATABASE cloudforge_test OWNER cloudforge;"
```

This database creation command only needs to run once.

The default local PostgreSQL host port is 5433.

Flyway applies the required database migrations
automatically during application and test startup.

## Build and Test

From Windows PowerShell in the project root, load the
database environment variables:

```powershell
Get-Content ".env" | ForEach-Object {
    if ($_ -match '^(POSTGRES_DB|POSTGRES_USER|POSTGRES_PASSWORD|POSTGRES_PORT|POSTGRES_HOST)=(.*)$') {
        [System.Environment]::SetEnvironmentVariable(
            $Matches[1],
            $Matches[2],
            "Process"
        )
    }
}

if ([string]::IsNullOrWhiteSpace($env:POSTGRES_PASSWORD)) {
    throw "Database password was not loaded."
}
```

Run the complete Maven build:

```powershell
.\mvnw.cmd -B clean verify
```

On Linux, export the corresponding database environment
variables before executing:

```bash
./mvnw -B clean verify
```

PostgreSQL must be running before executing integration
tests.

## Start the Control Plane

From the project root after a successful build:

```bash
java -jar control-plane/target/control-plane-0.1.0-SNAPSHOT.jar
```

The default HTTP address is:

    http://127.0.0.1:8080

The application connects to the cloudforge development
database by default.

## Health Endpoints

| Endpoint | Purpose |
|---|---|
| GET /api/v1/health | Control Plane health response |
| GET /actuator/health | Application and dependency health |

## Automated Tests

Complete locally verified test suite as of 2026-11-28:

| Test Class | Tests | Passed |
|---|---:|---:|
| HealthControllerTest | 3 | 3 |
| DatabaseIntegrationTest | 5 | 5 |
| DatabaseSchemaTest | 9 | 9 |
| NodeRepositoryTest | 15 | 15 |
| NodeMetricRepositoryTest | 15 | 15 |
| EnrollmentTokenRepositoryTest | 20 | 20 |
| NodeCredentialRepositoryTest | 20 | 20 |
| DatabaseConstraintTest | 24 | 24 |
| DatabaseConcurrencyTest | 8 | 8 |
| Total | 119 | 119 |

### Verification Results

| Measurement | Result |
|---|---|
| Maven clean verify | BUILD SUCCESS |
| Tests executed | 119 |
| Tests passed | 119 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Test pass rate | 100 percent |
| Local build duration | 32.134 seconds |
| Executable JAR size | 54.88 MiB |

Test pass rate does not represent code coverage.

### Concurrency Verification

The test suite verifies the following persistence
protocols:

- Optimistic version conflict detection.
- Pessimistic row-level locking.
- Concurrent single-use enrollment token consumption.
- Concurrent credential usage timestamp updates.
- Credential revocation and usage consistency.
- Concurrent credential rotation serialization.
- Registration transaction atomicity.
- Credential rotation transaction rollback.

These tests exercise repository-level transaction
protocols, not the production authentication APIs.

### Test Database Isolation

Tests use a dedicated cloudforge_test database.

Ordinary persistence tests use automatic transaction
rollback.

Concurrency tests use independently committed transactions
with targeted fixture cleanup.

Both the development and test databases were verified
to contain zero application records after the complete
local test run.

## Continuous Integration

GitHub Actions executes:

```bash
./mvnw -B clean verify
```

The CI environment uses Java 21 and a temporary
PostgreSQL test service.

The workflow executes automated integration tests
against real PostgreSQL infrastructure.

Text test reports are retained for seven days.

D1.08 remote CI verification is pending.

## Development Roadmap

| Milestone | Status |
|---|---|
| Development environment | Completed |
| Java and Maven foundation | Completed |
| Docker and local infrastructure | Completed |
| GitHub and CI foundation | Completed |
| Java fundamentals | Completed |
| Spring Boot foundation | Completed |
| PostgreSQL integration | Completed |
| Core database persistence | Completed |
| Secure enrollment and authentication | In progress |
| Node registration and heartbeat APIs | Planned |
| Node health management | Planned |
| Node Agent and durable commands | Planned |
| Workload orchestration | Planned |
| Application deployment | Planned |
| Advanced platform services | Planned |

## Documentation

| Document | Purpose |
|---|---|
| [Architecture](docs/ARCHITECTURE.md) | System architecture and component design |
| [Database Design](docs/DATABASE_DESIGN.md) | Database schema and persistence rules |
| [API Contracts](docs/API_CONTRACTS.md) | Implemented and planned API contracts |
| [Architecture Decisions](docs/DECISIONS.md) | Architecture decision records |
| [Development Progress](docs/DEVELOPMENT_PROGRESS.md) | Development milestones and verification |
| [Benchmarks](docs/BENCHMARKS.md) | Measured build and performance observations |

The project currently documents 24 architecture
decision records.

## Security and Development Notes

- Never commit database passwords or raw node credentials.
- Do not expose local development services publicly.
- Do not use docker compose down -v unless intentional
  permanent database data deletion is required.
- Applied Flyway migrations must not be modified.
- Future schema changes require new versioned migrations.
- Development and test database credentials currently
  share the same local configuration.
- Production authentication and TLS remain pending.
- Local infrastructure is not production-hardened.

## Project Goal

CloudForge aims to demonstrate practical software
engineering principles through the incremental development
of an infrastructure orchestration platform.

The project emphasizes modular architecture, reliable
persistence, transactional consistency, distributed
systems concepts, automated testing, documentation
and continuous integration.

---

## Security Foundation Implementation Checkpoint

**Verified:** 2026-11-28

CloudForge now includes reusable security utilities for enrollment tokens and per-node credentials.

Implemented capabilities:

- Cryptographically secure 256-bit opaque secret generation.
- Canonical unpadded Base64URL encoding.
- Strict secret format validation.
- SHA-256 hashing with lowercase hexadecimal output.
- Thread-safe Spring-managed utility components.
- Automated sequential and concurrent correctness tests.
- Spring Boot dependency injection verification.

### Latest Local Test Baseline

| Category | Tests |
|---|---:|
| Existing Control Plane and database tests | 119 |
| Security utility unit tests | 31 |
| Security utility integration tests | 5 |
| Total | 155 |

All 155 tests passed with zero failures, errors or skipped tests.

### Current Development Status

- Completed major Day 1 milestones: 8 of 12.
- Java learning exercises: 16 of 16.
- Production security utility implementation: locally verified.
- Enrollment and node authentication services: pending.
- Current feature branch: feature/secure-enrollment.
- Security feature CI verification: pending.

## Secure Enrollment Token Service

CloudForge implements a persistent, transaction-safe enrollment
token service for future Node Agent registration.

Implemented capabilities:

- Cryptographically secure 256-bit opaque enrollment tokens.
- Canonical Base64 URL-safe token representation.
- SHA-256 hash-only token persistence.
- Configurable token lifetime with validated minimum and maximum bounds.
- Default enrollment lifetime of 15 minutes.
- Single-use enrollment enforcement.
- Pessimistic database row locking.
- Explicit persistence-context refresh before lifecycle validation.
- Transactional token consumption.
- Idempotent administrative token revocation service.
- Atomic rollback of simulated failed registration operations.
- Concurrent registration and revocation serialization.

Verification checkpoint:

- 275 automated tests passed in one clean Maven build.
- 156 security-related regression tests passed together.
- Real PostgreSQL persistence, commit, rollback and concurrency tested.
- Executable Control Plane JAR successfully started.

The enrollment service is currently an internal application service.
Public registration endpoints, administrative authorization and
node credential issuance are subsequent implementation milestones.

## Node Credential Management

CloudForge implements transactional Node Agent credential lifecycle management with the following capabilities:

- Cryptographically secure 256-bit opaque credentials.
- SHA-256 hash-only credential persistence.
- Atomic initial credential issuance during registration.
- Transactional credential rotation with rollback protection.
- Permanent credential revocation.
- Historical credential record preservation.
- Node-first pessimistic locking.
- Cross-transaction persistence freshness protection.
- Database-enforced single-active-credential constraints.

### Automated verification

The current local regression baseline consists of 381 successful automated tests across 29 test classes, including real PostgreSQL integration, transaction rollback and concurrent credential lifecycle verification.

Node Agent authentication enforcement and public administrative credential management endpoints remain under development.

## D1.09.5 — Node Credential Service

**Status:** Completed locally

**Completion date:** November 29, 2026

| Subproblem | Status |
|---|---|
| D1.09.5.1 — IssuedNodeCredential DTO | Completed |
| D1.09.5.2 — Credential service exceptions | Completed |
| D1.09.5.3 — Initial credential issuance | Completed |
| D1.09.5.4 — Transactional credential rotation | Completed |
| D1.09.5.5 — Credential revocation | Completed |
| D1.09.5.6 — Unit and integration testing | Completed |
| D1.09.5.7 — Transaction and concurrency verification | Completed |
| D1.09.5.8 — Regression, runtime and documentation | Completed |

### Verification evidence

- 106 newly added automated tests.
- 381 full regression tests passed.
- 29 test classes.
- Zero test failures, errors or skipped tests.
- Verified atomic rollback after failed credential replacement.
- Verified concurrent credential lifecycle operations.
- Resolved stale versioned entity locking defect.
- Original Flyway migration preserved.
- Both packaged application health endpoints responding successfully.

### Technical debt

- Administrative credential management authorization.
- Lost-credential recovery workflow.
- Request-level idempotency for rotation.
- Sensitive database exception sanitization.
- Mockito explicit Java agent configuration.
- Comprehensive secret scanning.
- Remote CI verification pending consolidated security commit.

### Next milestone

D1.09.6 — Node Authentication Service.

## Node Agent Authentication

CloudForge implements database-backed Node Agent authentication
using cryptographically secure opaque credentials.

### Authentication capabilities

- Strict canonical Base64 URL-safe credential validation.
- SHA-256 credential hashing.
- Active credential lookup against PostgreSQL.
- Node-specific credential ownership enforcement.
- Node lifecycle-based access restrictions.
- Immediate rejection of previously committed credential revocations.
- Credential rotation support.
- Immutable authenticated node identity.
- Configurable credential usage timestamp throttling.
- Conditional database updates for concurrent authentication.
- Explicit persistence-context refresh for entity freshness.
- Transaction-aware usage timestamp persistence.

Authentication is permitted for nodes in REGISTERING, READY,
SUSPECT, UNREACHABLE and DRAINING states.

DISABLED and REMOVED nodes are denied access.

Authentication eligibility does not imply scheduling eligibility.

### Verification status

- Full regression: 484 automated tests passed.
- Test classes: 37.
- Security subsystem: 365 automated tests passed.
- Authentication subsystem: 103 automated tests passed.
- Failed, errored or skipped tests: 0.
- PostgreSQL integration and concurrency testing completed.
- Executable Control Plane JAR verified.
- Application and Actuator health endpoints verified.

HTTP authentication enforcement and protected Node Agent
endpoint integration remain under development.


## Centralized API Error Handling

CloudForge provides centralized REST API exception handling
through GlobalExceptionHandler and the immutable
ApiErrorResponse record.

Capabilities:

- Standardized HTTP error responses.
- Consistent machine-readable error codes.
- Authentication and authorization exception mapping.
- Enrollment and credential management exception mapping.
- Request validation error handling.
- Safe public error messages.
- Server-defined route templates instead of raw request URLs.
- Authentication challenge headers.
- Cache-Control: no-store for handled error responses.
- Dedicated HTTP 406 content negotiation handling.
- Protection against disclosure of internal exception details.

The standard JSON error response contains timestamp, status,
code, message and path.

HTTP 406 responses may have an empty body when the requested
representation is unsupported.

### Current verification baseline

- Automated tests: 573.
- Test classes: 39.
- Failed, errored or skipped tests: 0.
- API error response tests: 53.
- Global exception handler tests: 36.
- Runtime HTTP verification scenarios: 5 passed.

Protected Node Agent endpoint integration remains pending.


## Security Subsystem Verification

The CloudForge security subsystem has completed local
functional verification.

- 454 security-related automated tests passed.
- 573 complete regression tests passed.
- 39 test classes verified.
- PostgreSQL transaction and concurrency tests passed.
- Database integrity and migration validation passed.
- Centralized HTTP error handling verified.

Remote CI verification passed. Protected node registration
and heartbeat endpoints are implemented and verified.
Real Node Agent integration remains assigned to Day 02.

### Node Lifecycle and Health Management

CloudForge provides automatic node lifecycle management using authenticated heartbeats, PostgreSQL-backed node state and independent background schedulers.

Implemented capabilities:

- Node registration and revocable opaque node credentials.
- Heartbeat epoch and sequence validation.
- Automatic READY, SUSPECT and UNREACHABLE transitions.
- Recovery with workload inventory reconciliation protection.
- Transactional health evaluation using pessimistic row locking.
- Time-aware scheduling eligibility.
- Historical metric sampling and configurable seven-day retention.
- Bounded metric cleanup with independent batch transactions.
- Dedicated health monitoring and metric retention scheduler threads.

### Current verification status

| Metric | Result |
|---|---:|
| Passing automated tests | 1,444 |
| Test suites | 78 |
| Local regression pass rate | 100% |
| Latest complete build | Successful |
| Database schema version | 1 |

Real node-agent execution, inventory reconciliation, administrative access control and workload orchestration remain under development.

## Development Status — Day 01

The CloudForge control plane and database foundation has satisfied the mandatory Day 01 functional acceptance gates.

| Component | Status |
|---|---|
| Control plane and PostgreSQL infrastructure | Implemented |
| Secure node enrollment and authentication | Implemented |
| Node registration and heartbeat processing | Implemented |
| Automatic node lifecycle management | Implemented |
| Historical metric retention | Implemented |
| Time-aware scheduling eligibility | Implemented |
| Automated regression | 1,444 passing tests |
| Test suites | 78 |
| Latest implementation CI | Passed |
| Implementation pull request | #7 merged |
| Administrative HTTP endpoints | Deferred |
| Real Node Agent | Planned for Day 02 |
| Durable command engine | Planned for Day 02 |
| Container orchestration | Planned for Day 03 |

### Development handoff

See [Day 01 Technical Handoff](docs/DAILY_HANDOFF.md) for the complete technical baseline, operating instructions, verification evidence and upcoming development scope.

CloudForge remains a development-stage infrastructure orchestration platform. Production security hardening, distributed coordination, real workload deployment and scalability benchmarking remain under development.
## Development Status - Day 02

### Node Agent Foundation

CloudForge includes an independent Java 21 Node Agent
with configuration management, HTTP communication
and executable JAR packaging.

Implemented capabilities:

- Independent node-agent Maven module.
- Shared common module integration.
- Immutable environment-based configuration.
- Java HTTP client with explicit timeouts.
- Jackson JSON serialization.
- Standalone executable JAR.
- Successful Linux runtime health verification.

### Build the Node Agent

From the repository root using Windows PowerShell:

```powershell
.\mvnw.cmd -B -pl node-agent -am clean verify
```

### Run the Node Agent

Start the Control Plane inside WSL using the local
database configuration described in the technical handoff.

In a separate WSL terminal:

```bash
cd /mnt/c/SEM-07/Cloud_Project

export CLOUDFORGE_CONTROL_PLANE_URL=http://127.0.0.1:8080

java -jar node-agent/target/node-agent-0.1.0-SNAPSHOT.jar
```

The current Agent performs a one-shot health check.
Successful initialization returns exit code 0.

### Node Agent verification

| Metric | Result |
|---|---:|
| Passing Agent tests | 27 |
| Agent test suites | 3 |
| Failures | 0 |
| Errors | 0 |
| Skipped tests | 0 |
| Linux runtime verification | Passed |
| Agent exit code | 0 |
| Executable JAR size | 2,508,420 bytes |

The Day 01 regression established 1,444 passing tests.
The 27 Agent tests were executed separately during
Day 02. Combined full regression remains pending.

Secure Agent enrollment, resource collection,
periodic heartbeats and durable command execution
remain under development.

### Secure Agent Enrollment and Credential Persistence

**Milestone:** D2.02

Implemented capabilities:

- Secure single-use token enrollment.
- Strict HTTP and JSON response validation.
- HTTPS and numeric loopback-only HTTP.
- Bounded HTTP response sizes and deadlines.
- Exclusive Agent instance locking.
- Atomic credential persistence.
- Durable pending enrollment markers.
- Restart without another enrollment token.

#### Environment configuration

| Variable | Purpose |
|---|---|
| CLOUDFORGE_CONTROL_PLANE_URL | Control Plane URL |
| CLOUDFORGE_NODE_NAME | First enrollment node name |
| CLOUDFORGE_AGENT_HOME | Absolute Linux identity directory |
| CLOUDFORGE_ENROLLMENT_TOKEN | Single-use bootstrap token |

Default URL: http://127.0.0.1:8080

Default storage: ~/.cloudforge/agent

#### Build

    bash ./mvnw -B -pl node-agent -am clean verify

#### First enrollment

Start PostgreSQL and the Control Plane.
Issue a token using the trusted local operator command.

    export CLOUDFORGE_CONTROL_PLANE_URL=http://127.0.0.1:8080
    export CLOUDFORGE_NODE_NAME=cloudforge-node-01
    read -r -s -p "Enrollment token: " CLOUDFORGE_ENROLLMENT_TOKEN
    echo
    export CLOUDFORGE_ENROLLMENT_TOKEN
    java -jar node-agent/target/node-agent-0.1.0-SNAPSHOT.jar
    unset CLOUDFORGE_ENROLLMENT_TOKEN

#### Restart

    unset CLOUDFORGE_ENROLLMENT_TOKEN
    unset CLOUDFORGE_NODE_NAME
    java -jar node-agent/target/node-agent-0.1.0-SNAPSHOT.jar

#### Secure storage

| Path | Permissions |
|---|---|
| ~/.cloudforge | 0700 |
| ~/.cloudforge/agent | 0700 |
| agent.lock | 0600 |
| identity.json | 0600 |
| enrollment.pending | 0600 when present |

Never commit credentials, tokens or identity files.
Do not automatically retry unresolved enrollment.

#### Latest verification

- 2120 tests across 27 suites passed.
- Zero failures, errors or skipped tests.
- Real database-backed enrollment passed.
- Credential hash consistency verified.
- Restart without another token verified.
- Duplicate registration absent.

#### Current limitations

The Agent initializes its identity and exits.
Periodic heartbeats and command processing remain pending.
The Control Plane may mark inactive nodes UNREACHABLE.

Remote TLS verification, operator-assisted recovery and
physical power-loss testing remain pending.

The earlier foundation health-probe instructions describe
a historical checkpoint rather than current startup behavior.

### Linux Runtime Resource Collection - D2.03

The Node Agent supports dedicated Linux resource collection.

- CPU capacity from JVM-visible logical processors.
- CPU utilization from /proc/stat counter differences.
- Memory capacity and utilization from /proc/meminfo.
- Disk capacity and usable space through Java FileStore.
- Immutable resource capacity and snapshot models.
- Resource collector integration with Agent registration.

Verification: 2211 tests across 33 suites passed.

Disk capacity represents filesystem-reported space,
not guaranteed physical storage availability.

Advanced cgroup accounting and periodic heartbeats
remain pending.

## Periodic Authenticated Heartbeats - D2.04

The Node Agent now runs continuously and reports resource
utilization through authenticated heartbeats.

Implemented capabilities:

- Bearer credential authentication.
- Strict heartbeat request and response validation.
- Durable, monotonically increasing heartbeat sequences.
- Atomic sequence persistence before transmission.
- Server-directed heartbeat intervals.
- Bounded exponential retry delays from 2 to 30 seconds.
- Automatic reconnection after Control Plane outages.
- Graceful shutdown and exclusive Agent ownership.
- Recovery without re-enrollment.

### Agent startup modes

Normal continuous operation:

    java -jar node-agent/target/node-agent-0.1.0-SNAPSHOT.jar

Identity initialization only:

    java -jar node-agent/target/node-agent-0.1.0-SNAPSHOT.jar --initialize-only

Legacy sequence initialization:

    java -jar node-agent/target/node-agent-0.1.0-SNAPSHOT.jar --initialize-heartbeat-sequence

The legacy initialization command must only be used
after an operator verifies that the identity has never
submitted a heartbeat successfully.

Verification: 2418 Agent tests across 40 suites passed.

### Durable Command Engine Foundation (D2.05)

CloudForge includes a PostgreSQL-backed persistence
foundation for distributed command processing.

Implemented capabilities:

- Durable logical commands and execution attempt history.
- Database-enforced command idempotency.
- Execution lease metadata and hashed lease token storage.
- Single-active-attempt database protection.
- Priority-based command selection using SKIP LOCKED.
- Optimistic and pessimistic locking.
- JSONB command payload and execution result persistence.
- Deadline and retry-limit validation.
- Expiration and reconciliation candidate queries.

The transactional command lifecycle, atomic claiming,
Agent execution and retry orchestration will be
implemented in subsequent milestones.

#### Latest local regression verification

| Module | Tests |
|---|---:|
| Common | 41 |
| Control Plane | 1563 |
| Node Agent | 2418 |
| Total | 4022 |

All 124 test suites passed with zero failures,
errors or skipped tests.

### Command Lifecycle State Machine (D2.06)

Implemented domain-level command processing capabilities:

- Explicit command and execution attempt state machines.
- Cross-entity lifecycle coordination.
- Bounded retry eligibility.
- Execution lease deadline enforcement.
- Terminal-state immutability.
- Historical execution attempt preservation.
- Reconciliation handling for uncertain execution outcomes.
- PostgreSQL transaction commit and rollback verification.

Production command creation, atomic claiming and
authenticated Agent result processing remain upcoming
development milestones.

#### Local regression verification - D2.06

| Module | Tests |
|---|---:|
| Common | 41 |
| Control Plane | 1737 |
| Node Agent | 2418 |
| Total | 4196 |

All 128 test suites passed with zero failures,
errors or skipped tests.

D2.06 introduced 174 additional automated tests.

### Transactional Command Creation (D2.07)

CloudForge supports durable command submission through a trusted
internal Control Plane service.

Implemented capabilities:

- Immutable command creation requests and result snapshots.
- Versioned and bounded JSON command payload validation.
- Configurable execution priority and retry budgets.
- Delayed execution and command expiration windows.
- Heartbeat-aware target node eligibility.
- Transactional PostgreSQL command insertion.
- Global command idempotency protection.
- Lifecycle-independent compatible request replay.
- Pessimistic node locking.
- Concurrent database uniqueness collision recovery.
- Independent transaction rollback and recovery.
- Immutable original scheduling parameters across execution retries.

The command creation service currently supports NO_OP commands.

Public administrative command submission, atomic command claiming,
Agent execution and authenticated result reporting remain subsequent
development milestones.

Command creation idempotency does not guarantee exactly-once remote
execution.

#### Local regression verification - D2.07

| Module | Suites | Tests |
|---|---:|---:|
| Common | 2 | 89 |
| Control Plane | 97 | 2040 |
| Node Agent | 40 | 2418 |
| Total | 139 | 4547 |

All 4547 automated tests passed with zero failures,
errors or skipped tests.

D2.07 introduced 351 additional automated tests.

Full Maven clean verify completed successfully.

#### Database migration note

Flyway V3 preserves original command availability for reliable
idempotency comparison.

The migration deliberately rejects historical commands with allocated
execution attempts when their original availability cannot be
reliably reconstructed.

### Atomic Command Claiming (D2.08)

CloudForge supports authenticated and transactional
command allocation through its Control Plane.

Implemented capabilities:

- Secure Node Agent command claiming API.
- Node credential ownership verification.
- Registration epoch validation.
- Heartbeat-aware command allocation eligibility.
- Node-first pessimistic locking.
- PostgreSQL FOR UPDATE SKIP LOCKED candidate selection.
- Priority-based command allocation.
- Atomic command and execution attempt persistence.
- Cryptographically secure execution lease tokens.
- SHA-256 lease token storage.
- Constant-time token hash comparison.
- Transaction rollback and recovery.
- Concurrent duplicate allocation protection.
- Credential rotation and revocation race protection.
- Strict JSON request validation.
- Bounded 1024-byte request body reading.
- Sanitized API errors and response cache prevention.

#### Agent command claiming endpoint

    POST /api/v1/agents/{nodeId}/commands/claim

Successful allocation returns HTTP 200 with an execution
assignment.

An empty allocation result returns HTTP 204.

The Control Plane currently supports allocation of NO_OP
commands.

Agent-side execution, authenticated result reporting,
automated lease expiration and retry orchestration remain
subsequent development milestones.

Command allocation does not guarantee exactly-once
remote execution.

#### Local regression verification - D2.08

| Module | Suites | Tests |
|---|---:|---:|
| Common | 2 | 89 |
| Control Plane | 112 | 2450 |
| Node Agent | 40 | 2418 |
| Total | 154 | 4957 |

All 4957 automated tests passed with zero failures,
errors or skipped tests.

D2.08 introduced 410 additional automated tests across
15 new test suites.

Local verification was completed through complementary
clean Maven build executions after resolving a generated
build directory deletion issue.

Combined fresh Surefire reports verified the complete
automated test inventory.

No additional Maven dependencies or database migrations
were introduced.

### Command Execution and Result Reporting (D2.09)

CloudForge supports authenticated, distributed command execution between the Control Plane and Linux Node Agents.

#### Implemented capabilities

- Strict command assignment decoding and validation.
- Authenticated command claiming and lease-based execution eligibility.
- Extensible command dispatcher and executor abstraction.
- NO_OP command execution.
- Structured execution outcomes.
- Authenticated command result submission.
- Transactional command and attempt completion.
- Idempotent acknowledgement of previously committed results.
- Independent heartbeat and command polling workers.
- Runtime supervision and coordinated process shutdown.
- Real end-to-end integration using PostgreSQL and a packaged Node Agent.

#### Command execution lifecycle

```text
Command creation
      |
      v
   PENDING
      |
      v
   CLAIMED
      |
      v
Agent execution
      |
      v
Result submission
      |
      +---------> SUCCEEDED
      |
      +---------> FAILED
```

The Node Agent executes one command at a time while maintaining an independent heartbeat worker.

#### Automated verification

Run the complete standard regression:

```bash
./mvnw -B clean verify
```

After packaging the Node Agent, execute the real distributed integration suite from Linux or WSL with the test database environment configured:

```bash
export POSTGRES_DB=cloudforge_test

bash scripts/verify-command-e2e.sh
```

The GitHub Actions workflow executes both verification stages automatically.

#### Verified regression baseline

| Module | Tests | Suites |
|---|---:|---:|
| Common | 189 | 3 |
| Control Plane | 3331 | 135 |
| Node Agent | 5056 | 69 |
| Total | 8576 | 207 |

The consolidated local regression completed on 2026-12-12 with zero failures, errors or skipped tests, including 16 real end-to-end tests.

#### Current limitations

- NO_OP is the only supported command type.
- Command execution is sequential within each agent.
- Automatic retry scheduling and expired lease recovery are implemented for retry-safe NO_OP commands.
- Unsafe execution outcomes require reconciliation.
- At the D2.09 checkpoint, Agent restart and crash recovery
  verification remained pending. D2.11 subsequently verified
  persisted-identity restart and command recovery for NO_OP.
  External workload reconciliation remains future work.
- Distributed exactly-once execution is not guaranteed.
- End-to-end verification currently requires Linux or WSL.

## Command Lease Recovery and Bounded Retries

CloudForge supports autonomous recovery of expired command execution
leases through a Control Plane recovery engine.

Implemented capabilities:

- Automatic detection of expired execution leases.
- Explicit command retry safety classification.
- Bounded exponential retry backoff.
- Retry attempt and command deadline enforcement.
- Automatic expiration of pending commands.
- Durable command attempt history.
- Transactional lease recovery.
- Stale execution result rejection.
- Deterministic candidate pagination.
- Bounded background recovery processing.
- Recovery after Node Agent restart.

Automatic execution retries currently support NO_OP commands.
Future command types require an explicit retry safety assessment.

CloudForge does not guarantee exactly-once remote execution.

### D2.10 Local Verification

| Component | Verified tests |
|---|---:|
| Common | 189 |
| Control Plane, excluding real E2E | 3766 |
| Node Agent | 5056 |
| Real distributed E2E | 17 |
| Total | 9028 |

The verification totals represent distinct test cases covered across
Windows and Linux verification runs, including focused reruns.

The initial Linux regression encountered one intermittent HTTP timeout.
The affected 12-test method and complete 62-test security suite
subsequently passed without production changes.

All 17 real distributed end-to-end acceptance tests passed.

Complete GitHub-hosted CI verification is required before merging.


## Agent Disconnection, Restart and Recovery (D2.11)

D2.11 verifies the existing distributed command execution
and autonomous lease recovery architecture under controlled
Agent process failures and communication interruptions.

### Verified recovery capabilities

- Unexpected termination of an independent Node Agent process.
- Durable command creation while the Agent is disconnected.
- Restart using the original persisted Agent directory.
- Preservation of node identity and registration epoch.
- Restart without consuming another enrollment token.
- Heartbeat sequence continuity across process restarts.
- Recovery of an outstanding execution attempt after lease expiration.
- Bounded retry scheduling for retry-safe commands.
- Preservation of completed commands after acknowledgement loss.
- Natural Agent termination following uncertain result submission.
- Successful command processing after Agent restart.

### Recovery behavior

| Failure scenario | Recovery behavior |
|---|---|
| Agent terminates before claiming a pending command | Preserve the pending command until an eligible Agent claims it |
| Agent terminates before result persistence | Recover the expired attempt and retry when permitted |
| Control Plane commits a result but its acknowledgement is lost | Preserve the committed result without execution retry |
| Agent restarts | Reuse persisted identity and continue heartbeat processing |

Recovery remains subject to command expiration, scheduling
eligibility, retry safety and the configured attempt budget.

### End-to-end verification

The Linux end-to-end suite launches the packaged Node Agent
as an independent Java process and communicates with the
actual Control Plane HTTP server backed by PostgreSQL.

A test-only loopback HTTP proxy provides deterministic
communication failure injection without modifying production
execution code.

Run the official acceptance script after packaging the
current Node Agent executable and configuring the isolated
test database:

```bash
export POSTGRES_DB=cloudforge_test

bash scripts/verify-command-e2e.sh
```

The remaining PostgreSQL connection settings must match the
local test environment.

### D2.11 local verification

| Complete Linux regression | 9038/9038 |
| Test suites | 227 |
| Regression failures | 0 |
| Regression errors | 0 |
| Regression skipped tests | 0 |
| Stale test reports | 0 |

| Verification | Result |
|---|---:|
| Real distributed E2E tests | 20/20 |
| Independent fault proxy tests | 7/7 |
| Outstanding-command recovery stability runs | 4/4 |
| Acknowledgement-loss stability runs | 4/4 |
| E2E failures | 0 |
| E2E errors | 0 |
| E2E skipped tests | 0 |

The official E2E acceptance script passed all acceptance
gates on 2026-12-13.

The complete Linux regression passed all 9038 automated
tests across 227 test suites with zero failures, errors
or skipped tests.

All 227 Surefire XML reports were verified as fresh.

Remote GitHub Actions CI verification remains required
before feature delivery.

### Current recovery limitations

- NO_OP is currently the only supported retry-safe command type.
- Exactly-once external execution is not guaranteed.
- Unsafe or unknown execution outcomes require reconciliation.
- Automatic Agent process restart is not implemented.
- Full Control Plane outage recovery has not been independently
  verified through system-level fault injection.
- Distributed scheduler leader election and production-scale
  high availability remain future work.