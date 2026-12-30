

# CloudForge

CloudForge is a small platform as a service (PaaS) built in Java 21.
Running an application means choosing a host with room for it,
starting its container, routing traffic to it and noticing when
something fails. CloudForge does this with a Spring Boot Control Plane
that keeps the desired state in PostgreSQL, Node Agents that run
containers on Linux hosts through Docker, an HTTP gateway with load
balancing, health checks and rate limits, and a persistent message
broker with partitioned topics and consumer-group offsets. Optional
services provision PostgreSQL databases for projects and export
metrics.

It is a development-stage platform for one host, verified by the tests
and scripts named below; it is not a production-hardened PaaS.

| Start here | |
|---|---|
| See it work | [Quick Start](#quick-start), then [docs/DEMO.md](docs/DEMO.md) |
| What is verified | [Verified Features](#verified-features) and [Latest Verification Baseline](#latest-verification-baseline) |
| Run it | [Release Startup](#release-startup) and [docs/OPERATIONS.md](docs/OPERATIONS.md) |
| When something goes wrong | [Troubleshooting](#troubleshooting) |
| How it works | [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [docs/API_CONTRACTS.md](docs/API_CONTRACTS.md) |

## Development Status

| Milestone | Status |
|---|---|
| Day 01 - Control Plane and Database | Completed and delivered |
| Day 02 - Node Agent and Command Engine | Completed and delivered |
| Day 03 - Container and Workload Orchestration | Completed and delivered |
| Day 04 - Load Balancer and Rate Limiter | Completed and delivered |
| Day 05 - Persistent Event Broker | Completed and delivered |
| Day 06 - Managed Infrastructure and Monitoring | Completed and delivered |
| Day 07 - Integration, CI/CD and Release | Completed and delivered |
| Day 08 - Web Dashboard | Completed and delivered |

Release v1.1.0, release 1.0.0 with the web dashboard, is tagged and published: [https://github.com/Goutham-N-17/CloudForge/releases/tag/v1.1.0](https://github.com/Goutham-N-17/CloudForge/releases/tag/v1.1.0).
The first release, v1.0.0: [https://github.com/Goutham-N-17/CloudForge/releases/tag/v1.0.0](https://github.com/Goutham-N-17/CloudForge/releases/tag/v1.0.0).
Day 08 is complete; see the Day 08 handoff in
[docs/DAILY_HANDOFF.md](docs/DAILY_HANDOFF.md) and the Day 08 report,
[docs/CloudForge_Day_08_Report.pdf](docs/CloudForge_Day_08_Report.pdf).

Day 08 - Web Dashboard was approved on 2026-12-29 and completed on
2026-12-30.
D8.01 adds the read API the dashboard uses (ADR-241); see
[API Contracts](docs/API_CONTRACTS.md#d801---dashboard-read-api).
D8.02 and D8.03 add the dashboard project with its CI checks, the
console frame and the sign-in with the operator token (ADR-242); see
[Web Dashboard](#web-dashboard). D8.04 adds the dashboard page:
counters, service health, commands per day, CPU by node, alerts and
capacity. D8.05 adds the node list and the node page with its details
and its CPU and memory use. D8.06 adds the deployment list, the form
for a new deployment and the application page with its overview,
resources, deploy, metrics, activity and settings tabs. D8.07 adds the
project list, the tokens of a project, the managed databases with the
storage pool, and the audit log. D8.08 adds the dashboard image to the
release stack as the Compose profile dashboard (ADR-243). D8.09 adds
browser tests that run the dashboard in Chromium against the release
stack (ADR-244). D8.10 loads each page of the dashboard on first use
and releases it as version 1.1.0.

The Day 07 release design was approved on 2026-12-23 and is recorded
in ADR-235 and ADR-236. No new features enter the release; see
[Release Scope](#release-scope).

The Day 05 broker architecture was approved on 2026-12-17 and is
recorded in ADR-198 to ADR-206; the topic registry in ADR-207,
partition selection in ADR-208, the partition log layout in
ADR-209, the publish contract in ADR-210, the fetch contract in
ADR-211, the offset commit contract in ADR-212, the consumer
semantics in ADR-213 and the header time limit in ADR-214.

### Latest Verification Baseline

| Verification | Result |
|---|---:|
| Maven clean verify: tests run | 11125 |
| Passed | 11040 |
| Skipped during clean verify, each run by its own gate | 85: managed databases 27, distributed E2E 28, real Docker 28, benchmarks 2 |
| Failures and errors | 0 |
| Test suites | 376 |
| Distributed end-to-end tests | 28/28 |
| Real Docker runtime tests | 28/28 on Docker 29.10.0 and on 29.4.1 |
| Managed database tests | 27/27 |
| Dashboard unit tests (Vitest) | 97/97 |
| Dashboard browser tests (Playwright, Chromium) | 8/8 |
| Release stack checks (verify-release.sh) | 168/168 |
| Image delivery checks (verify-delivery.sh) | 54/54 |
| Fault and recovery checks (verify-faults.sh) | 74/74 |
| Concurrency, security and stability checks (verify-concurrency.sh) | 3 x 105/105 |
| Command-line client checks (verify-cli.sh) | 55/55 |
| Release demonstration (demo-release.sh) | 23/23 at 1.1.0 on two CPUs; 3 runs at 23/23 each in D7.11 |
| Database migrations | 8 |
| Application database tables | 18 |
| RAID 1 prototype on loop-backed files, experimental | 14/14 checks |

The release, delivery, fault, concurrency and CLI checks also ran
with every process on two processors, like the CI runner. These are
the gates of D8.10 on 2026-12-30 at version 1.1.0; CI runs the same tests and scripts
for every push and pull request.

See [Benchmarks](docs/BENCHMARKS.md) for detailed
verification evidence and measurement limitations.

### Implemented

#### Development Foundation

- Java 21 multi-module Maven architecture.
- Spring Boot Control Plane.
- Standalone Linux Node Agent.
- Maven Wrapper.
- PostgreSQL and Docker Compose infrastructure.
- GitHub Actions continuous integration.
- Feature branch and pull request development workflow.

#### Control Plane

- Centralized node registration and management.
- REST-based node communication.
- Persistent node identity and lifecycle management.
- Authenticated heartbeat processing.
- Node health monitoring.
- Historical resource metric storage.
- Scheduled metric retention.
- Transactional database operations.
- Versioned Flyway schema migrations.

#### Security and Authentication

- Cryptographically secure enrollment tokens.
- Single-use, time-limited enrollment authorization.
- Per-node authentication credentials.
- SHA-256-based opaque secret hashing.
- Transactional credential issuance, rotation and revocation.
- Database-enforced single-active-credential policy.
- Bearer credential authentication.
- Restricted Control Plane URL configuration.
- Secure local Agent identity persistence.

#### Node Agent

- Linux CPU, memory and storage capacity collection.
- Secure initial enrollment.
- Persistent node identity.
- Agent instance locking.
- Periodic authenticated heartbeats.
- Persistent heartbeat sequence management.
- Readiness-controlled command polling.
- Runtime worker supervision.
- Graceful application shutdown.

#### Durable Command Engine

- Transactional command creation.
- Persistent command and execution-attempt records.
- Explicit command lifecycle state machine.
- Atomic command claiming.
- Authenticated execution leases.
- Command execution and result reporting.
- Bounded retry scheduling.
- Autonomous lease expiration recovery.
- Stale-result rejection.
- Recovery following Agent disconnection and restart.
- Preservation of committed results after acknowledgement loss.

Supported command types: NO_OP, WORKLOAD_START, WORKLOAD_STOP
and WORKLOAD_RESTART.

#### Workload Runtime

- Container runtime interface with explicit success, failure
  and uncertain outcomes.
- Docker adapter for starting, stopping, restarting and
  inspecting labelled containers.
- Enforced CPU, memory and process limits, compared with the
  values Docker reports.
- One container per workload across repeated, concurrent and
  interrupted start requests.

#### Deployments

- Operator API to deploy, inspect, stop and restart a
  container, protected by an operator token.
- Node selection by free capacity, with CPU, memory and port
  reservations in the same transaction as the deployment.
- Idempotent requests through an Idempotency-Key header.
- Resources are released only after the Agent confirms that
  the container stopped.
- The Agent reports the state of its containers every 15
  seconds and after each change.
- A complete inventory of each node at Agent start, every five
  minutes and after the node was unreachable. A node receives
  new workloads once no untracked container remains on it.
- Deployments, reservations and node identities survive a
  Control Plane restart while the container keeps running.

#### Automated Verification

- Unit and integration testing.
- Real PostgreSQL constraint verification.
- Transaction and concurrency testing.
- Independent Node Agent process testing.
- Deterministic communication failure injection.
- Distributed command execution and recovery testing.
- Real container lifecycle across two Node Agents.
- Executable packaging and integrity verification.
- Scoped repository and credential security review.

- Event broker with partitioned logs, consumer-group offsets
  and crash recovery.
- Managed PostgreSQL databases for projects with generated
  credentials, confirmed deletion and storage accounting.
- Operational metrics, request IDs, audit events and loopback
  Prometheus and Grafana with alert rules.
- A RAID 1 prototype on loop-backed test files.
- A web dashboard for the operator, since release 1.1.0: nodes,
  deployments with an application page, projects and their tokens,
  managed databases and the audit log, tested in a browser against
  the release stack.

### Not in the release

- VM provisioning, multi-node high availability and automatic
  deployment.
- Automatic storage orchestration; the RAID 1 prototype stays an
  experiment run by hand as root.
- TLS: the services listen on 127.0.0.1 only and need a TLS proxy
  before being exposed.

### Release Scope

Release v1.1.0 contains only verified capabilities; it is the first
release, v1.0.0, with the web dashboard:

| Class | Capabilities |
|---|---|
| Core | Enrollment and node credentials, heartbeats and health, durable commands with leases and retries, capacity-aware scheduling, deployments, reconciliation and Docker workloads |
| Networking and broker | Gateway with round robin, active-backup, health checks and rate limits; persistent broker with partitioned logs and consumer-group offsets |
| Optional | Web dashboard (Compose profile dashboard), managed PostgreSQL databases, storage accounting, metrics, request IDs, audit events, Prometheus and Grafana scripts |
| Experimental | RAID 1 prototype on loop-backed test files, run by hand as root |
| Not included | VM provisioning, multi-node high availability, automatic deployment |

Optional capabilities are disabled until configured. Experimental and
excluded capabilities are no release guarantee.

CloudForge remains a development-stage infrastructure
platform and is not represented as a production-hardened
PaaS.

### Verified Features

| Feature | Verified by |
|---|---|
| Enrollment with one-time tokens, node credentials, heartbeats and health | Control Plane and Agent tests; distributed E2E; verify-release.sh |
| Durable commands with leases, bounded retries and stale-result rejection | Command engine tests; E2E with a fault proxy; verify-faults.sh (Agent killed) |
| Capacity-aware scheduling with CPU, memory and port reservations, idempotent deployments | Scheduler and deployment tests; verify-concurrency.sh races |
| Docker workloads with enforced CPU, memory and process limits | Real Docker gate on two Docker versions; verify-release.sh |
| Reconciliation of node inventories after restarts and outages | Reconciliation tests; verify-faults.sh |
| Gateway: round robin, active-backup, health checks, failover, rate limits | Gateway tests; verify-release.sh; verify-faults.sh; demo-release.sh |
| Broker: partitioned logs, crash recovery, consumer-group offsets | Broker tests and fault tests; verify-release.sh; verify-faults.sh |
| Managed PostgreSQL databases, credentials, deletion, storage accounting (optional) | Managed database gate on real PostgreSQL 17; verify-release.sh; verify-faults.sh |
| Metrics, request IDs, audit events (optional) | Packaged runtime checks; verify-release.sh |
| Release stack, command-line client, image delivery | verify-release.sh, verify-cli.sh, verify-delivery.sh, demo-release.sh |

## Quick Start

On Linux x86_64 with Docker Engine 29 (Compose v2), Java 21, curl,
python3, openssl and ss, from a git checkout:

```bash
./mvnw -B clean package -DskipTests
bash scripts/demo-release.sh
```

The demonstration starts the release stack, enrolls this host,
deploys two backends, reaches them through the gateway, shows the rate
limit and a failover, uses the broker, and removes everything again;
see [docs/DEMO.md](docs/DEMO.md). To run the stack yourself, follow
[Release Startup](#release-startup).


## Architecture

CloudForge uses a modular monolith architecture for
the Control Plane and independent Node Agent processes.

Node Agents initiate REST communication with the
Control Plane for enrollment, authenticated heartbeats,
command claiming and execution result reporting.

PostgreSQL provides durable infrastructure and command
state. Node Agents do not directly access the database.

### System Architecture

```mermaid
flowchart TD
    OP[Trusted Operator]
    NA[Standalone Node Agent]
    CP[Spring Boot Control Plane]

    OP --> CP
    NA -->|Enrollment and heartbeats| CP
    NA -->|Command polling and results| CP

    CP --> AUTH[Authentication Services]
    CP --> NM[Node Management]
    CP --> CE[Durable Command Engine]
    CP --> SCH[Background Schedulers]

    AUTH --> P[Persistence Layer]
    NM --> P
    CE --> P
    SCH --> P

    P --> PG[(PostgreSQL)]
    F[Flyway Migrations] --> PG

    NA --> LS[Persistent Local Agent Identity]
    NA --> RC[Linux Resource Collection]
    NA --> EX[Command Execution]
    EX --> DK[Docker Engine]
```

### Module Responsibilities

| Module | Responsibility |
|---|---|
| common | Shared contracts, enumerations and constants |
| control-plane | Authentication, node management, durable commands and persistence |
| node-agent | Enrollment, resource collection, heartbeats and command execution |
| gateway | HTTP reverse proxy, load balancing, health checks and rate limits |
| message-broker | Persistent event broker with partitioned logs and consumer-group offsets |

### Core Persistence Architecture

```mermaid
flowchart TD
    S[Control Plane Services]

    S --> NR[Node Repository]
    S --> MR[Node Metric Repository]
    S --> TR[Enrollment Token Repository]
    S --> CR[Node Credential Repository]
    S --> CMD[Command Repository]
    S --> ATT[Command Attempt Repository]

    NR --> JPA[Spring Data JPA]
    MR --> JPA
    TR --> JPA
    CR --> JPA
    CMD --> JPA
    ATT --> JPA

    JPA --> H[Hibernate]
    H --> HCP[HikariCP]
    HCP --> PG[(PostgreSQL)]

    F[Flyway Migrations] --> PG
```

The Control Plane owns authoritative infrastructure
and command state.

The Node Agent maintains its local identity, reports
runtime information and executes eligible commands
under server-issued execution leases.

The command engine supports NO_OP and the three workload
commands. The Agent reports container states separately.
Complete inventories reconcile the observed state of each
node.

See [Architecture](docs/ARCHITECTURE.md) for detailed
component responsibilities and architectural decisions.

## Database Design

CloudForge uses PostgreSQL for durable Control Plane state.

The database schema is managed through immutable,
versioned Flyway migrations.

### Schema Inventory

| Table | Responsibility |
|---|---|
| nodes | Node identity, capacity, lifecycle and heartbeat state |
| node_metrics | Historical resource utilization samples |
| enrollment_tokens | Single-use enrollment authorization |
| node_credentials | Revocable per-node authentication credentials |
| commands | Durable command scheduling and lifecycle state |
| command_attempts | Execution attempts, leases and reported outcomes |
| projects | Named groups of applications |
| applications | Deployable applications of a project |
| releases | Immutable container specifications |
| deployments | Accepted deployment requests |
| workloads | Placement, desired and observed container state |
| resource_reservations | Reserved node capacity and host ports |
| workload_events | History of observed state changes |
| project_access_tokens | Hashed tokens with which a project manages its databases |
| managed_databases | Requested managed databases and their provisioning state |
| storage_pools | Capacity of a storage backend |
| storage_allocations | Capacity reserved by one managed database |
| audit_events | Token, database and credential requests with actor and outcome |

Application tables: 18.

The Flyway schema history table is maintained separately
from the application tables.

### Database Migrations

| Migration | Responsibility |
|---|---|
| V1 | Core node, metric and authentication schema |
| V2 | Durable command and execution-attempt schema |
| V3 | Preservation of initial command availability |
| V4 | Applications, workloads, reservations and workload commands |
| V5 | Project tokens and managed databases |
| V6 | Credential state of managed databases |
| V7 | Storage pools and allocations |
| V8 | Audit events |

The tests migrate the isolated test database to V8. The
development database is at V3 and applies the later
migrations at the next Control Plane start.

### Repository Inventory

| Repository | Responsibility |
|---|---|
| NodeRepository | Node identity and lifecycle persistence |
| NodeMetricRepository | Historical metric persistence |
| EnrollmentTokenRepository | Enrollment authorization persistence |
| NodeCredentialRepository | Credential lifecycle persistence |
| CommandRepository | Durable command persistence |
| CommandAttemptRepository | Execution-attempt persistence |

### Persistence Guarantees

- Referential integrity.
- Explicit database constraints.
- Unique enrollment token and credential hashes.
- At most one active credential per node.
- Transactional node registration.
- Atomic command creation and claiming.
- Durable execution-attempt records.
- Lease expiration and bounded retry recovery.
- Rejection of stale execution results.

See [Database Design](docs/DATABASE_DESIGN.md) for
schema definitions and persistence invariants.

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
| TypeScript 6, React 19, Vite 8 | Web dashboard |
| Cloudscape Design System | Components of the web dashboard (Apache-2.0) |
| Vitest, Testing Library, ESLint | Tests and lint of the web dashboard |
| Node.js 26 and npm | Build of the web dashboard |


## Repository Structure

    CloudForge/
    |-- common/
    |   |-- src/main/java/
    |   |-- src/test/java/
    |   |-- pom.xml
    |-- control-plane/
    |   |-- Dockerfile
    |   |-- src/main/java/
    |   |-- src/main/resources/
    |   |   |-- db/migration/
    |   |   |-- application.yml
    |   |-- src/test/java/
    |   |-- pom.xml
    |-- node-agent/
    |   |-- src/main/java/
    |   |-- src/test/java/
    |   |-- pom.xml
    |-- gateway/
    |   |-- Dockerfile
    |   |-- src/main/java/
    |   |-- src/test/java/
    |   |-- pom.xml
    |-- message-broker/
    |   |-- Dockerfile
    |   |-- src/main/java/
    |   |-- src/test/java/
    |   |-- pom.xml
    |-- frontend/
    |   |-- e2e/
    |   |-- nginx/
    |   |-- src/
    |   |-- Dockerfile
    |   |-- index.html
    |   |-- package.json
    |   |-- package-lock.json
    |   |-- playwright.config.ts
    |   |-- vite.config.ts
    |-- infrastructure/
    |   |-- managed-postgres/
    |   |-- monitoring/
    |   |-- release/
    |   |   |-- compose.yml
    |   |   |-- .env.example
    |-- scripts/
    |   |-- benchmark-broker.sh
    |   |-- benchmark-gateway.sh
    |   |-- benchmark-release.sh
    |   |-- cloudforge.sh
    |   |-- demo-broker-consumer.sh
    |   |-- demo-monitoring.sh
    |   |-- demo-raid-redundancy.sh
    |   |-- demo-release.sh
    |   |-- demo-workload-lifecycle.sh
    |   |-- inspect-raid-feasibility.sh
    |   |-- release-images.sh
    |   |-- start-monitoring.sh
    |   |-- stop-monitoring.sh
    |   |-- verify-cli.sh
    |   |-- verify-command-e2e.sh
    |   |-- verify-concurrency.sh
    |   |-- verify-delivery.sh
    |   |-- verify-docker-runtime.sh
    |   |-- verify-faults.sh
    |   |-- verify-managed-databases.sh
    |   |-- verify-release.sh
    |-- docs/
    |-- .github/workflows/
    |   |-- ci.yml
    |   |-- cd.yml
    |-- .mvn/
    |   |-- wrapper/
    |   |-- jvm.config
    |-- .trivyignore.yaml
    |-- docker-compose.yml
    |-- pom.xml
    |-- mvnw
    |-- mvnw.cmd
    |-- .env.example
    |-- README.md

The common, control-plane, node-agent, gateway and
message-broker modules are active Maven reactor modules.

Advanced infrastructure services remain planned components.


## Local Development Prerequisites

- Java 21 LTS.
- Git.
- Docker Engine with Docker Compose v2; verified with Docker
  29.10.0 and 29.4.1.
- For the release, demonstration and verification scripts: Linux
  x86_64 (verified on Ubuntu 24.04 in WSL2 and on the CI runner)
  with bash, curl, python3, openssl and ss.
- Windows PowerShell and Ubuntu WSL2 for the verified
  local development environment.
- For the web dashboard: Node.js 22.12 or later with npm; verified
  with Node.js 26.15.1 and npm 11.21.3.

The Maven Wrapper is included in the repository. Build from a git
checkout: copies of the sources with other file modes give jars that
differ from the ones CI records.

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

## Start the Managed PostgreSQL

Managed databases of projects live on a second PostgreSQL
instance, never on the platform database. It is needed only
when CLOUDFORGE_PROVISIONING_ENABLED is true.

Set MANAGED_POSTGRES_PASSWORD and
CLOUDFORGE_PROVISIONER_PASSWORD in .env to two different
strong passwords, then from Ubuntu WSL2 in the project root:

```bash
docker compose --env-file .env \
  -f infrastructure/managed-postgres/compose.yml up -d --wait
```

The instance listens on 127.0.0.1:5434 with its own volume,
cloudforge_managed_postgres_data. On its first start it creates
the role cloudforge_provisioner, which may create databases and
roles but is no superuser, and closes the databases postgres and
template1 to every other role. The Control Plane connects only
with that role and refuses to start if the settings name the
platform database server.

A project receives the login of a ready database from
POST /api/v1/projects/{project}/databases/{databaseId}/credentials.
The password is generated for that answer and never stored;
asking again replaces it and ends the sessions of the old one.
Only its SCRAM-SHA-256 verifier reaches the managed instance.

DELETE /api/v1/projects/{project}/databases/{databaseId} with the
name of the database in the body deletes it: the login and the
sessions end, then the database and its role are dropped, but only
objects that carry the marker of that database. The operator
compares the platform with the managed instance through
GET /api/v1/provisioning/reconciliation, which changes nothing.

Each request reserves its storageBytes in the storage pool of the
managed instance, whose capacity is
CLOUDFORGE_PROVISIONING_STORAGE_CAPACITY_BYTES; a request the pool
cannot hold is refused with 409 STORAGE_CAPACITY_EXHAUSTED, and only a
deletion gives the capacity back. The worker measures the size of
every database. A project reads its storage from
GET /api/v1/projects/{project}/storage, the operator the pool from
GET /api/v1/provisioning/storage. The measured size is reported, not
limited: no disk quota is enforced.

RAID is an isolated experiment, never an automatic host operation.
scripts/inspect-raid-feasibility.sh only reads: it reports whether
the kernel offers the md driver, the RAID 1 personality and loop
devices, whether mdadm and root rights are available, whether the
test paths are unused and whether there is space for three 256 MiB
test files. It loads, installs, attaches and creates nothing.

scripts/demo-raid-redundancy.sh prepare, run as root, creates the
three 256 MiB test files in /var/tmp/cloudforge-raid-test, attaches
each as a loop device, checks that the device is backed by its file,
then detaches the devices and deletes the files. It refuses to start
when a test path exists or a loop device is already backed by the
test directory, and stops when a device is backed by anything else.

scripts/demo-raid-redundancy.sh mirror, run as root with mdadm
installed, builds a RAID 1 array from two of the files, mounts it at
/mnt/cloudforge-raid-test and writes 64 MiB of random data. It fails
and removes one member, reads the data from the degraded array, adds
the third file as replacement, waits for the rebuild and compares
the checksums, then unmounts, stops the array, detaches the devices
and deletes the files. RAID 1 keeps data readable when a member
fails; it is no backup, because a deletion is mirrored at once.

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

The standard Maven verification does not replace the
explicitly enabled distributed Linux E2E acceptance suite.

See the Automated Tests section for the complete
distributed regression procedure.

The development database must be selected explicitly
before starting the Control Plane after test execution.

PostgreSQL must be running before executing integration
tests.


## Start the Control Plane

Start PostgreSQL and package the application before
launching the Control Plane.

From Ubuntu WSL2 in the repository root, load the
trusted local shell-compatible environment configuration:

```bash
set -a
source <(sed 's/\r$//' .env)
set +a

export POSTGRES_HOST=127.0.0.1
export POSTGRES_PORT=5433
export POSTGRES_DB=cloudforge

export CLOUDFORGE_SERVER_ADDRESS=127.0.0.1
export CLOUDFORGE_SERVER_PORT=8080

java -jar control-plane/target/control-plane-1.1.0.jar
```

The local environment file must be trusted before
sourcing it as shell configuration.

The default local Control Plane address is:

    http://127.0.0.1:8080

Verify the application from a separate terminal:

```bash
curl --fail --silent --show-error \
    http://127.0.0.1:8080/api/v1/health
```

The expected health status is UP.

The Control Plane applies pending Flyway migrations
during startup and validates the database schema.

Keep the Control Plane running while enrolling or
operating a Node Agent.

### Operator Token

The deployment API refuses every request until an operator
token is configured. Create a token and give the Control Plane
only its SHA-256 hash:

```bash
read -r CLOUDFORGE_OPERATOR_TOKEN < <(
    openssl rand 32 | basenc --base64url | tr -d '='
)
export CLOUDFORGE_OPERATOR_TOKEN_HASH=$(
    printf '%s' "$CLOUDFORGE_OPERATOR_TOKEN" | sha256sum | cut -d' ' -f1
)
```

Start the Control Plane from the same terminal. Keep the token
private and never store it in the repository.

### Deploy a Container

```bash
curl --fail-with-body --silent --show-error \
    -X POST http://127.0.0.1:8080/api/v1/deployments \
    -H "Authorization: Bearer $CLOUDFORGE_OPERATOR_TOKEN" \
    -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    -H 'Content-Type: application/json' \
    -d '{"project":"demo","application":"web",
         "image":"nginx:alpine","cpuMillicores":250,
         "memoryMib":64,"hostPort":18080,"containerPort":80}'
```

The answer contains the deploymentId. Read the deployment with
GET /api/v1/deployments/{deploymentId}, and stop or restart it
with POST /api/v1/deployments/{deploymentId}/stop or /restart.
GET /api/v1/deployments lists the deployments, and
GET /api/v1/overview, /api/v1/nodes and /api/v1/projects read the
rest of the platform for the operator token.
Each changing request needs a new Idempotency-Key. A repeated
key returns the earlier result.

See [API Contracts](docs/API_CONTRACTS.md) for all fields and
error codes.

Use Ctrl+C to initiate graceful application shutdown.

### Command-Line Client

[cloudforge.sh](scripts/cloudforge.sh) wraps the same API with
validated arguments. It needs bash, curl and python3, reads the
operator token from CLOUDFORGE_OPERATOR_TOKEN and never prints it
or passes it on a command line. From a second terminal, with the
Control Plane running and the variables of the Control Plane
database loaded as above:

```bash
export CLOUDFORGE_OPERATOR_TOKEN   # the token created above
scripts/cloudforge.sh health
scripts/cloudforge.sh enroll node-1
scripts/cloudforge.sh deploy --project demo --app web \
    --image nginx:alpine --cpu 250 --memory 64 --port 18080:80 --wait
curl http://127.0.0.1:18080/
scripts/cloudforge.sh status DEPLOYMENT_ID
scripts/cloudforge.sh restart DEPLOYMENT_ID --wait
scripts/cloudforge.sh stop DEPLOYMENT_ID --wait
scripts/cloudforge.sh agent-stop node-1
```

enroll issues a one-time enrollment token with the packaged
Control Plane jar and starts the Node Agent jar with it in the
background; the token is not printed. The Agent keeps its
identity in ~/.cloudforge/agent-NODE_NAME, or in
CLOUDFORGE_AGENT_HOME. deploy prints the deployment ID and the
Idempotency-Key; repeating it with --key KEY returns the same
deployment instead of creating a second one. --wait follows the
operation for at most CLOUDFORGE_WAIT_SECONDS, 180 by default.

| Exit code | Meaning |
|---|---|
| 0 | Done |
| 1 | Refused by the Control Plane, with its error code, or not reachable |
| 2 | Invalid arguments or settings; nothing was sent |
| 3 | --wait ended before the operation finished |
| 4 | The operation failed on the node, with its error code |

CLOUDFORGE_URL selects another Control Plane; the token is sent
only to a loopback address or over HTTPS. It does not list nodes or
deployments; GET /api/v1/nodes and GET /api/v1/deployments (D8.01) and
the web dashboard do. The stopped container stays on the node; remove it
with docker container rm cloudforge-WORKLOAD_ID.

## Web Dashboard

The dashboard in [frontend/](frontend) is a single-page application
that reads and changes the platform through the Control Plane API with
the operator token (ADR-242). During development Vite serves it on
127.0.0.1:5173 and forwards /api to the Control Plane on
127.0.0.1:8080, so start the Control Plane first:

    cd frontend
    npm ci
    npm run dev

Open http://127.0.0.1:5173 and sign in with the operator token. The
token stays in the memory of the page: it is sent only in the
Authorization header to the same origin, never stored, and a reload
signs out. The checks of CI:

    npm run lint
    npm run typecheck
    npm test
    npm run build

In the release, the image cloudforge-dashboard serves the built files
and forwards /api to the Control Plane in the same way; see
[Release Startup](#release-startup).

The browser tests in frontend/e2e run in Chromium against the release
stack: scripts/verify-release.sh runs them in the Playwright image
after it has deployed, so they need the stack and are not part of
npm test (ADR-244).

## Start the Gateway

The gateway is a separate process that listens on
127.0.0.1:8090 by default.

The gateway reads its routes from the Control Plane with a
gateway token. Create the token like the operator token, start
the Control Plane with its hash and the gateway with the token:

```bash
read -r CLOUDFORGE_GATEWAY_TOKEN < <(
    openssl rand 32 | basenc --base64url | tr -d '='
)
export CLOUDFORGE_GATEWAY_TOKEN_HASH=$(
    printf '%s' "$CLOUDFORGE_GATEWAY_TOKEN" | sha256sum | cut -d' ' -f1
)
```

```bash
export CLOUDFORGE_GATEWAY_TOKEN
java -jar gateway/target/gateway-1.1.0.jar
curl -s http://127.0.0.1:8090/gateway/health
curl -s http://127.0.0.1:8090/apps/demo/web/
```

A running deployment of the application web in the project demo
answers through /apps/demo/web/. See
[API Contracts](docs/API_CONTRACTS.md) for the routing rules,
error codes and CLOUDFORGE_GATEWAY_* variables.

## Start the Message Broker

The broker is a separate process that listens on
127.0.0.1:8091 by default and keeps its data in a private
directory on a local Linux file system. Its configuration holds
only SHA-256 hashes of the administrator and client tokens:

```bash
read -r BROKER_ADMIN_TOKEN < <(
    openssl rand 32 | basenc --base64url | tr -d '='
)
read -r BROKER_CLIENT_TOKEN < <(
    openssl rand 32 | basenc --base64url | tr -d '='
)
export CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH=$(
    printf '%s' "$BROKER_ADMIN_TOKEN" | sha256sum | cut -d' ' -f1
)
export CLOUDFORGE_BROKER_CLIENTS="billing=$(
    printf '%s' "$BROKER_CLIENT_TOKEN" | sha256sum | cut -d' ' -f1
)"
```

```bash
mkdir -p -m 700 "$HOME/.cloudforge"
export CLOUDFORGE_BROKER_DATA_DIR="$HOME/.cloudforge/broker"
java -jar message-broker/target/message-broker-1.1.0.jar
curl -s http://127.0.0.1:8091/broker/health
```

The data directory must not be on /mnt/c or another shared,
network or memory file system. A second broker on the same
directory exits with code 3. See
[API Contracts](docs/API_CONTRACTS.md) for the broker contract
and every CLOUDFORGE_BROKER_* variable.

The administrator creates a topic for a configured client; the
client lists and reads its own topics:

```bash
curl -s -H "Authorization: Bearer $BROKER_ADMIN_TOKEN" \
    -H 'Content-Type: application/json' \
    -d '{"name":"invoices","partitions":4,"owner":"billing"}' \
    http://127.0.0.1:8091/api/v1/topics
curl -s -H "Authorization: Bearer $BROKER_CLIENT_TOKEN" \
    http://127.0.0.1:8091/api/v1/topics/invoices
```

The owner publishes records; keys and values travel as Base64:

```bash
curl -s -H "Authorization: Bearer $BROKER_CLIENT_TOKEN" \
    -H 'Content-Type: application/json' \
    -d '{"records":[{"eventId":"order-17","key":"Y3VzdG9tZXItNA==","value":"eyJ0b3RhbCI6NDJ9"}]}' \
    http://127.0.0.1:8091/api/v1/topics/invoices/records
```

The owner reads a partition from an offset; nextOffset of the
answer is the offset of the next fetch:

```bash
curl -s -H "Authorization: Bearer $BROKER_CLIENT_TOKEN" \
    'http://127.0.0.1:8091/api/v1/topics/invoices/partitions/2/records?offset=0&maxRecords=100'
```

After processing, a consumer group commits the next offset it reads
and finds it again after any restart:

```bash
curl -s -H "Authorization: Bearer $BROKER_CLIENT_TOKEN" \
    -H 'Content-Type: application/json' \
    -d '{"topic":"invoices","offsets":[{"partition":2,"offset":18}]}' \
    http://127.0.0.1:8091/api/v1/groups/readers/offsets
curl -s -H "Authorization: Bearer $BROKER_CLIENT_TOKEN" \
    'http://127.0.0.1:8091/api/v1/groups/readers/offsets?topic=invoices'
```

## Release Startup

The release runs the Control Plane, the gateway and the message
broker as containers from infrastructure/release/compose.yml, with
its own PostgreSQL on 127.0.0.1:5435. The Node Agent runs on each
Docker host as a jar, because it drives the Docker Engine of that
host; no container mounts the Docker socket.

Prerequisites: Linux x86_64, Docker Engine 29 with Compose v2,
Java 21 for the Agent, curl, python3 and openssl.

```bash
./mvnw -B clean package -DskipTests
cp infrastructure/release/.env.example infrastructure/release/.env
chmod 600 infrastructure/release/.env
# fill in every empty value; the file explains how to make tokens
docker compose --env-file infrastructure/release/.env \
    -f infrastructure/release/compose.yml up -d --build --wait
```

up --build builds the three images from the packaged jars; without
--build, Compose uses the published images
ghcr.io/goutham-n-17/cloudforge-SERVICE:VERSION. --wait returns once
every service reports healthy: PostgreSQL through pg_isready, the
Control Plane through its readiness, the gateway and the broker
through their health endpoints. A missing secret stops Compose
before anything starts, with the name of the variable. PostgreSQL
restarts unless stopped; the three services restart at most five
times after a failure, so that an invalid setting ends with its exit
code instead of a restart loop. After a host restart, start the stack
again with up -d --wait.

Enroll this host and deploy with the command-line client:

```bash
export CLOUDFORGE_COMPOSE_PROJECT=cloudforge-release
export CLOUDFORGE_OPERATOR_TOKEN   # the token whose hash is in .env
scripts/cloudforge.sh enroll node-1
scripts/cloudforge.sh deploy --project demo --app web \
    --image nginx:alpine --cpu 250 --memory 64 --port 18080:80 --wait
curl http://127.0.0.1:18080/
```

With CLOUDFORGE_COMPOSE_PROJECT set, enroll issues the enrollment
token inside the Control Plane container.

| Operation | Command, after docker compose --env-file infrastructure/release/.env -f infrastructure/release/compose.yml |
|---|---|
| State | ps |
| Logs | logs SERVICE |
| Stop, keeping all data | stop, or down |
| Start again | up -d --wait |
| Back up the platform database | exec -T postgres pg_dump -U cloudforge --clean --if-exists cloudforge > backup.sql |
| Restore it | stop control-plane gateway, then exec -T postgres psql -U cloudforge -d cloudforge -v ON_ERROR_STOP=1 < backup.sql, then up -d --wait |
| Delete everything, including data | down --volumes |

The data live in the volumes cloudforge-release_platform_data and
cloudforge-release_broker_data, and with the managed profile in
cloudforge-release_managed_data. Another project name, given with
--project-name, gets its own volumes. Workload containers belong to
the Agent and stay on their node when the stack stops.

Managed databases are optional: set CLOUDFORGE_PROVISIONING_ENABLED
to true and both managed passwords in .env, and add
--profile managed to every command.

The web dashboard is optional: build it and add --profile dashboard to
every command, then open http://127.0.0.1:8070 and sign in with the
operator token. It needs no secret of its own (ADR-243):

```bash
(cd frontend && npm ci && npm run build)
docker compose --env-file infrastructure/release/.env \
    -f infrastructure/release/compose.yml --profile dashboard up -d --build --wait
```

The dashboard container serves the built pages and forwards /api to
the Control Plane on the same origin; it answers 404 for the paths of
the Agents, the gateway and the monitoring scraper. It listens on
127.0.0.1:CLOUDFORGE_DASHBOARD_PORT only, runs as an unprivileged
user on a read-only file system, and keeps no data.

Verify the whole release stack from a packaged checkout with:

    bash scripts/verify-release.sh

### Published images and rollback

The delivery workflow, .github/workflows/cd.yml, publishes the images
to the GitHub Container Registry; it deploys nothing. A maintainer
runs it on main once CloudForge CI has passed for that commit, within
the seven days its jars are kept:

    gh workflow run cd.yml --ref main

It builds the images from the jars of that CI run, scans them,
publishes them as ghcr.io/goutham-n-17/cloudforge-SERVICE:sha-COMMIT,
then pulls them by digest on a fresh runner and runs the release
stack verification. The digests are in the job summary and the
image-digests artifact. Pushing the tag vVERSION of a verified commit
on main adds the tag VERSION to the same digests and verifies them
again. A candidate is never replaced and a version tag never moves.

To run published images, log in with a token that may read packages,
then give each image the name the Compose file expects and start the
stack without --build:

```bash
docker login ghcr.io
# image-digests.txt, from the run: lines "SERVICE REFERENCE@sha256:..."
while read -r service reference; do
    docker pull "$reference"
    docker tag "$reference" "ghcr.io/goutham-n-17/cloudforge-$service:1.1.0"
done < image-digests.txt
docker compose --env-file infrastructure/release/.env \
    -f infrastructure/release/compose.yml up -d --wait
```

Rollback: back up the platform database before every upgrade (see
the table above). To return to earlier images, stop the stack, name
the earlier digests as above and start it again. Migrations only move
forward, so if the newer images added a migration, restore the backup
taken before the upgrade first. 1.0.0 is the first published release;
1.1.0 adds the dashboard and no migration, so 1.0.0 and 1.1.0 use the
same database schema.

Check the delivery steps against a registry of their own, from a
packaged checkout:

    bash scripts/verify-delivery.sh

## Health Endpoints

| Endpoint | Purpose |
|---|---|
| GET /api/v1/health | Control Plane health response |
| GET /actuator/health | Application and dependency health |
| GET /gateway/health | Gateway health response |
| GET /broker/health | Broker health response |
| GET /actuator/health/liveness | The Control Plane process runs; restart it if this fails |
| GET /actuator/health/readiness | The Control Plane can serve: the process and its platform database |

Node and workload health are not part of these probes; they are in
the node and deployment APIs and in the metrics.

## Metrics Endpoints

The Control Plane, the gateway and the broker publish metrics in the
Prometheus text format, only for a monitoring token. Create it like
the operator token and start each process with its hash:

```bash
read -r CLOUDFORGE_MONITORING_TOKEN < <(
    openssl rand 32 | basenc --base64url | tr -d '='
)
export CLOUDFORGE_MONITORING_TOKEN_HASH=$(
    printf '%s' "$CLOUDFORGE_MONITORING_TOKEN" | sha256sum | cut -d' ' -f1
)
```

```bash
curl -s -H "Authorization: Bearer $CLOUDFORGE_MONITORING_TOKEN" \
    http://127.0.0.1:8080/api/v1/monitoring/metrics
curl -s -H "Authorization: Bearer $CLOUDFORGE_MONITORING_TOKEN" \
    http://127.0.0.1:8090/gateway/metrics
curl -s -H "Authorization: Bearer $CLOUDFORGE_MONITORING_TOKEN" \
    http://127.0.0.1:8091/broker/metrics
```

Without a configured hash every metrics request is refused. Labels
hold only fixed values such as a status or an error code, never a
project, node, application, topic or token. See
[API Contracts](docs/API_CONTRACTS.md) for the metric names.


## Prometheus and Grafana

scripts/start-monitoring.sh starts Prometheus v3.5.0 on
127.0.0.1:9090 and Grafana 12.1.1 on 127.0.0.1:3000 in the network of
the host. Prometheus reads the three metrics endpoints with the
monitoring token, keeps 7 days and at most 1 GB, and evaluates the
rules in infrastructure/monitoring/alerts.yml. Grafana has no
anonymous access and shows the dashboard CloudForge Overview:

```bash
read -r GRAFANA_ADMIN_PASSWORD < <(
    openssl rand 32 | basenc --base64url | tr -d '='
)
export CLOUDFORGE_MONITORING_TOKEN GRAFANA_ADMIN_PASSWORD
scripts/start-monitoring.sh
scripts/stop-monitoring.sh
```

The configuration is copied into the containers, the token never
reaches a file of the repository, and the stop script keeps the data
volumes. Without the stack, the same figures come from the metrics
endpoints, for example:

```bash
curl -s -H "Authorization: Bearer $CLOUDFORGE_MONITORING_TOKEN" \
    http://127.0.0.1:8080/api/v1/monitoring/metrics \
    | grep -E '^cloudforge_(nodes|command_results_total)'
```

A panel shows No data when a series has never been scraped and 0
when it was measured as zero.

scripts/demo-monitoring.sh starts the packaged services and the
stack, performs known operations, compares what Prometheus reports
with them, stops the broker to show a target going down and its
alert, and stops everything it started.

## Logging and Audit

Every answer of the Control Plane carries X-Request-Id. A caller may
send its own ID of 8 to 64 letters, digits, dots, underscores, colons
or hyphens; anything else is replaced by a new UUID. The ID appears
in brackets in every log line of the request. With
CLOUDFORGE_LOG_FORMAT=ecs or logstash the Control Plane writes one
JSON object per line, with the ID as requestId. The gateway passes
the same kind of ID to the application and returns it.

Requests to issue or revoke project tokens, to create or delete
managed databases and to issue their credentials are audited: who
asked, for which project and resource, and whether the request
succeeded, was denied or failed with which error code. The operator
reads the events, newest first:

```bash
curl -s -H "Authorization: Bearer $CLOUDFORGE_OPERATOR_TOKEN" \
    'http://127.0.0.1:8080/api/v1/audit/events?project=demo&limit=50'
```

Events are deleted after CLOUDFORGE_AUDIT_RETENTION_DAYS, 90 by
default. They never hold a token, a password or a request body.

## Automated Tests

### Latest Local Regression

Final Day 06 regression verified on 2026-12-23 (IST).

| Module | Tests passed | Test suites |
|---|---:|---:|
| Common | 260 | 7 |
| Control Plane | 4287 | 209 |
| Node Agent | 5342 | 86 |
| Gateway | 273 | 26 |
| Message broker | 914 | 39 |
| Total | 11076 | 367 |

| Verification | Result |
|---|---|
| Maven reactor | BUILD SUCCESS |
| Tests executed | 11078 |
| Tests passed | 11076 |
| Failures | 0 |
| Errors | 0 |
| Skipped tests | 2 |
| Distributed E2E tests | 28/28 |
| Real Docker runtime tests | 28/28 |
| Managed database tests | 62 in 7 suites |
| Regression duration | 13 minutes 6 seconds |

The distributed E2E tests and the managed database tests
are included within the Control Plane test count, and the
real Docker runtime tests within the Node Agent test count. The skipped tests
are the gateway and broker benchmarks, which run only through
scripts/benchmark-gateway.sh and scripts/benchmark-broker.sh.

The test pass rate does not represent measured code
coverage.

### Distributed Verification

The distributed acceptance suite runs the packaged
Node Agent as an independent Java process against the
actual Control Plane HTTP server and PostgreSQL.

Verified recovery scenarios include:

- Agent disconnection and unexpected termination.
- Durable pending commands during Agent downtime.
- Restart using persisted Agent credentials.
- Heartbeat sequence continuity.
- Outstanding execution-attempt recovery.
- Execution lease expiration and bounded retries.
- Result acknowledgement loss.
- Preservation of completed command state.
- Successful execution following Agent restart.

A test-only loopback HTTP proxy provides deterministic
communication failure injection.

### Run the Complete Linux Regression

Configure the isolated test database and required
PostgreSQL connection settings before execution.

Package the current executable artifacts:

    ./mvnw -B clean package -DskipTests

Set the isolated database and the Agent and gateway
executables:

    export POSTGRES_DB=cloudforge_test
    export AGENT_JAR="$(realpath node-agent/target/node-agent-1.1.0.jar)"
    export GATEWAY_JAR="$(realpath gateway/target/gateway-1.1.0.jar)"

Execute the complete regression. It needs a reachable
Docker Engine and pulls nginx:alpine when it is missing:

    JDK_JAVA_OPTIONS="${JDK_JAVA_OPTIONS:+$JDK_JAVA_OPTIONS }-XX:-EnableDynamicAgentLoading" \
    ./mvnw -B test \
        -Dcloudforge.e2e.enabled=true \
        "-Dcloudforge.e2e.agent.jar=$AGENT_JAR" \
        "-Dcloudforge.e2e.gateway.jar=$GATEWAY_JAR" \
        -Dcloudforge.docker.enabled=true

### Workload Lifecycle Demonstration

scripts/demo-workload-lifecycle.sh starts the packaged
Control Plane and one Node Agent, deploys nginx:alpine
through the operator API and checks its HTTP answer. It
then restarts the Control Plane and checks that the
deployment, its container and the Agent connection survive,
before it restarts and stops the container.

Package the application, load the PostgreSQL settings and
set POSTGRES_DB to an existing database used only for
demonstrations. The script refuses cloudforge_test.

    bash scripts/demo-workload-lifecycle.sh

DEMO_SERVER_PORT and DEMO_HOST_PORT change the Control
Plane port and the published port, 8080 and 18080 by
default. The script stops both processes when it ends and
prints the command that removes its stopped container.

### Event Broker Consumer Demonstration

scripts/demo-broker-consumer.sh starts the packaged broker with a
temporary data directory, publishes ten orders and consumes them
with two groups. It ends consumers before processing, after
processing but before the commit, and after the commit, kills the
broker with SIGKILL and starts it again. It then checks that no
order was lost, that every order was applied once although some
were delivered again, and that the groups did not affect each
other. It needs no Docker, no PostgreSQL and no configuration.

    ./mvnw -B clean package -DskipTests
    bash scripts/demo-broker-consumer.sh

DEMO_BROKER_PORT changes the port, 18091 by default. The script
stops its broker and removes its temporary directory when it ends.

### Test Database Isolation

Database integration tests use the dedicated
cloudforge_test database.

Transactional tests use rollback where appropriate.

Tests requiring committed or concurrent transactions
use dedicated fixtures and targeted cleanup.

Development database credentials and persistent
application state must not be used as test fixtures.

See [Benchmarks](docs/BENCHMARKS.md) for the complete
verification history and acceptance limitations.


## Continuous Integration

CloudForge uses GitHub Actions for automated verification.

The repository workflow is defined in
[ci.yml](.github/workflows/ci.yml).

The verification environment uses Java 21 and real
PostgreSQL infrastructure for database integration tests.

Development uses feature branches, pull requests and
main branch integration.


### Automated verification stages

The workflow executes on pushes to main and feature
branches, pull requests targeting main and manual dispatch.

The workflow uses an Ubuntu 24.04 runner, Microsoft OpenJDK 21,
Maven dependency caching and an isolated PostgreSQL 17
service pinned by digest. Every action is pinned by its commit,
with the release named in a comment.

Standard automated regression:

    ./mvnw -B clean verify

Web dashboard, after setup-node with Node.js 26.15.1: npm ci without
install scripts, then lint, type check, unit tests and the production
build in frontend/ (ADR-242).

Distributed command execution acceptance:

    bash scripts/verify-command-e2e.sh

Docker workload runtime acceptance:

    bash scripts/verify-docker-runtime.sh

This script starts and removes its own labelled containers.
It fails if any other container or volume changes.

Managed database provisioning acceptance:

    bash scripts/verify-managed-databases.sh

The tests start disposable managed PostgreSQL instances with the
shipped init script and every statement logged, provision databases
on them, interrupt provisioning and deletion at every statement,
issue and replace credentials, check that no password reaches the
log of the server, delete databases, measure their sizes and remove
the containers. The script fails if any other
container or volume changes.

Broker benchmark, run on request and not in CI, after a full
build:

    bash scripts/benchmark-broker.sh

It starts the packaged broker with temporary data directories
and measures publishing, fetching, commits and the restart after
a kill. See D5.12 in docs/BENCHMARKS.md.

Gateway benchmark, run on request and not in CI:

    bash scripts/benchmark-gateway.sh

It deploys two nginx workloads, measures them directly and
through the gateway, and prints one line per measurement.
BENCHMARK_CONCURRENCY, BENCHMARK_WARMUP_SECONDS and
BENCHMARK_SECONDS change the load; the defaults are 16, 5
and 20.

Release benchmark, run on request and not in CI, after a full
build:

    bash scripts/benchmark-release.sh

It starts the release Compose stack with the managed profile under its
own project name, ports and volumes, enrolls an Agent on the host and
measures deployment start, stop and restart (the client wait, and from
PostgreSQL the claim wait and the execution of each command), Agent
restarts until the first heartbeat and until reconciliation, Control
Plane reads one at a time and with 1, 4 and 16 in parallel, requests
directly and through the gateway at a fixed rate, broker publish,
fetch and commit, managed database provisioning, the metrics
endpoints, and the CPU and memory of every process. Every measure
prints its sample count, p50, p95, p99, maximum and errors; any error
fails the run. BENCHMARK_DEPLOYMENTS, BENCHMARK_READS,
BENCHMARK_REQUESTS, BENCHMARK_RATE, BENCHMARK_RECORDS and
BENCHMARK_DATABASES change the load. It removes only its own project,
images and workloads. See D7.08 in docs/BENCHMARKS.md.

Test and coverage reports, the dependency findings and the
packaged jars are uploaded and retained for seven days; see
[Quality and supply chain checks](#quality-and-supply-chain-checks).

Command-line client acceptance:

    bash scripts/verify-cli.sh

It starts a temporary PostgreSQL, the packaged Control Plane and a
Node Agent enrolled through the client, follows the documented
flow and its refusals, and removes only its own containers.

Release stack acceptance:

    bash scripts/verify-release.sh

It builds the three images, starts the release Compose stack with
the managed profile under its own project name, ports and volumes,
and follows the release paths through the real processes: an Agent
enrolled in the Control Plane container deploys two nginx backends,
the gateway forwards, distributes, limits and fails over, a broker
client publishes, commits and resumes, a managed database is
provisioned, used and deleted, and audit events and metrics are read.
It then restarts the stack with its data, restores a backup and
removes only its own project, images and workloads. With
VERIFY_RELEASE_IMAGES it pulls published images by digest instead of
building them.

Image delivery acceptance:

    bash scripts/verify-delivery.sh

It runs scripts/release-images.sh, the steps of the delivery
workflow, against a registry of its own on 127.0.0.1: it builds and
publishes the images, checks that a published candidate is refused,
pulls them by digest for the release stack verification, and checks
that a version tag names the same digests and is never moved.

Failure and recovery acceptance:

    bash scripts/verify-faults.sh

It starts the release stack under another project name and injects
one fault at a time: the Agent killed, workload containers removed or
killed outside CloudForge, the Control Plane, gateway and broker
killed, every backend of a route failing, a torn record at the end of
a broker log, and the managed PostgreSQL unavailable or refusing
CREATE DATABASE during provisioning. It checks the effect, the
recovery and the time each recovery took.

Concurrency, security and stability acceptance:

    bash scripts/verify-concurrency.sh

It starts the release stack under another project name and releases
competing requests together from a barrier: deployments racing for CPU
and for one host port, one idempotency key sent many times, restarts
and stops of one deployment, publishers and committers of one broker
partition, and database and project token requests beyond their
limits. It then checks every API with missing, wrong, foreign, revoked
and expired credentials and with malformed, oversized and hostile
requests, and keeps steady traffic on the gateway and the broker for
VERIFY_LOAD_SOAK_SECONDS (default 120) seconds.

The verification job has a 60-minute timeout.


### Quality and supply chain checks

Coverage: JaCoCo records the unit and integration tests of every
module and writes target/site/jacoco in each; the job summary shows
the lines and branches covered per module. No threshold is enforced.

Dependency and secret scan: right after the build, Trivy scans the
repository offline, resolving the POMs from the Maven repository of
that build. It fails on any secret and on a CRITICAL vulnerability
with a fixed release. The only exceptions are in
[.trivyignore.yaml](.trivyignore.yaml): each names one advisory and
the exact package version, gives the reason reviewed in ADR-237 and
expires, after which the finding fails the scan again. A second run
lists every finding of every severity, the reviewed ones included, in
the job summary and the report artifact. target/ is skipped; the jars
are scanned inside the release images.

Artifacts: the job records the SHA-256 of the four executable jars
and uploads them with the checksums as cloudforge-jars. The delivery
workflow builds the images from these jars; see
[Published images and rollback](#published-images-and-rollback).

Reproducible builds: the jars carry the fixed time of
project.build.outputTimestamp, and .mvn/jvm.config runs Maven in UTC,
so git checkouts in other paths and time zones build byte-identical
jars: a clone built on a development machine gives the four jars of
CI byte for byte. The file modes in the jars follow those of the
checkout and the umask, which must be the default 022, as on the CI
runner; a copy whose files are executable, as on a Windows drive,
gives other bytes. The Maven wrapper checks the
SHA-256 of the Maven distribution it downloads.

The same checks locally:

    ./mvnw -B clean verify
    # coverage: <module>/target/site/jacoco/index.html

Repository permissions are restricted to read-only
contents access, and checkout credential persistence
is disabled.

D2.11 passed feature branch, pull request and main
branch CI verification and was merged through
pull request #20.

D2.12 completed the Day 02 delivery and was merged through
pull request #21.

See [Development Progress](docs/DEVELOPMENT_PROGRESS.md)
for detailed verification and delivery history.

## Development Roadmap

| Milestone | Status |
|---|---|
| Development environment | Completed |
| Java and Maven foundation | Completed |
| Docker and local infrastructure | Completed |
| GitHub and CI foundation | Completed |
| Spring Boot foundation | Completed |
| PostgreSQL integration | Completed |
| Core database persistence | Completed |
| Secure enrollment and authentication | Completed |
| Node registration and heartbeat APIs | Completed |
| Node health management | Completed |
| Standalone Node Agent | Completed |
| Durable command schema | Completed |
| Command lifecycle state machine | Completed |
| Transactional command creation | Completed |
| Atomic command claiming | Completed |
| Command execution and result reporting | Completed |
| Lease recovery and bounded retries | Completed |
| Agent disconnection and restart recovery | Completed |
| Final Day 02 engineering acceptance | Passed |
| Day 02 documentation and technical handoff | Completed |
| Final Day 02 GitHub delivery | Completed |
| Workload runtime abstraction | Completed |
| Docker runtime adapter | Completed |
| Stable workload identity and idempotency | Completed |
| Application and workload database models | Completed |
| Resource specification and enforcement | Completed |
| Transactional capacity reservations | Completed |
| Capacity-aware node scheduler | Completed |
| Deployment API and workload commands | Completed |
| Workload status reporting | Completed |
| Inventory reconciliation and recovery | Completed |
| Real container lifecycle and distributed E2E | Completed |
| Final Day 03 engineering acceptance | Passed |
| Day 03 documentation and technical handoff | Completed |
| Container and workload orchestration | Completed |
| Gateway foundation and contracts | Completed |
| Gateway reverse proxy | Completed |
| Gateway backends from the Control Plane | Completed |
| Gateway round robin | Completed |
| Gateway active-backup | Completed |
| Gateway backend health monitoring | Completed |
| Gateway failover and error handling | Completed |
| Gateway token bucket | Completed |
| Gateway bounded client limiter | Completed |
| Gateway rate limit policies | Completed |
| Gateway E2E and benchmarks | Completed |
| Final Day 04 engineering acceptance | Passed |
| Day 04 documentation and technical handoff | Completed |
| Load balancer and rate limiter | Completed |
| Broker contract and foundation | Completed |
| Broker topic registry | Completed |
| Broker partition selection | Completed |
| Broker partition storage | Completed |
| Broker record recovery | Completed |
| Broker producer API | Completed |
| Broker consumer fetch API | Completed |
| Broker logical offset index | Completed |
| Broker consumer-group offsets | Completed |
| Broker consumer-group semantics | Completed |
| Broker restart, concurrency and fault tests | Completed |
| Broker benchmark | Completed |
| Final Day 05 engineering acceptance | Passed |
| Day 05 documentation and technical handoff | Completed |
| Persistent event broker | Completed |
| Managed database contracts and provisioning | Completed |
| Managed database credentials and deletion | Completed |
| Storage allocation metadata | Completed |
| RAID feasibility and RAID 1 prototype | Completed |
| Operational metrics | Completed |
| Structured logging and audit | Completed |
| Prometheus and Grafana monitoring | Completed |
| Final Day 06 engineering acceptance | Passed |
| Day 06 documentation and technical handoff | Completed |
| Managed infrastructure and monitoring | Completed |
| Release scope, stack, command-line client and verification gates | Completed |
| CI quality gates and image delivery | Completed |
| Documentation, demonstration and portfolio | Completed |
| Release v1.0.0 | Released |
| Web dashboard, Day 08 | Completed |
| Release v1.1.0 | Released |

## Troubleshooting

| Symptom | Cause and remedy |
|---|---|
| docker compose stops with "VARIABLE is required" | A required value of infrastructure/release/.env is empty; the message names it. See [docs/OPERATIONS.md](docs/OPERATIONS.md#configuration) |
| A script stops with "port N is in use" | Another process listens there. The release scripts take other ports through their variables, for example DEMO_SERVER_PORT, VERIFY_RELEASE_SERVER_PORT or VERIFY_DELIVERY_REGISTRY_PORT |
| A service container restarts and then exits | An invalid setting: the service stops and names the variable in docker compose logs SERVICE (the broker with exit code 2); fix .env and run up -d --wait |
| Control Plane readiness answers 503 | The platform database cannot be reached; readiness returns to 200 once it is back |
| The gateway answers 404 ROUTE_NOT_FOUND | No running deployment of that project and application; a stopped deployment leaves the route list |
| The gateway answers 503 NO_HEALTHY_BACKEND | Every backend of the route fails its health check; forwarding resumes about 3 s after one recovers |
| The gateway answers 429 | The client exceeded its rate limit; wait for the seconds of Retry-After |
| A deployment is refused with 409 NO_SUITABLE_NODE | No READY node has the CPU, memory or port free; the message counts the nodes by reason, for example {INSUFFICIENT_CPU=1} |
| Commands stay PENDING after a Control Plane or Agent restart | The node accepts commands again with its next heartbeat, within about 10 s; after an Agent outage it is reconciled first. Check that the Agent runs (scripts/cloudforge.sh enroll prints its log file) |
| Deployments and reconciliation are slow | Each call of a snap-installed Docker client took about 350 ms on the development machine; reconciliation inspects containers one by one (docs/BENCHMARKS.md, D7.08) |
| Jars differ from the checksums recorded by CI | Build from a git checkout with umask 022; copies of the sources with other file modes give other bytes |
| A local Trivy image scan times out | The first scan downloads the Java database of about 1 GB, and the download counts against --timeout; run it once with a longer timeout |

## Documentation

| Document | Purpose |
|---|---|
| [Architecture](docs/ARCHITECTURE.md) | System architecture and component design |
| [Database Design](docs/DATABASE_DESIGN.md) | Database schema and persistence rules |
| [API Contracts](docs/API_CONTRACTS.md) | Implemented and planned API contracts |
| [Architecture Decisions](docs/DECISIONS.md) | Architecture decision records |
| [Development Progress](docs/DEVELOPMENT_PROGRESS.md) | Development milestones and verification |
| [Benchmarks](docs/BENCHMARKS.md) | Measured build and performance observations |
| [Daily Handoff](docs/DAILY_HANDOFF.md) | Development handoff and next milestone prerequisites |
| [Operations](docs/OPERATIONS.md) | Configuration, health, failures and recovery, backup and restore, cleanup |
| [Demonstration](docs/DEMO.md) | The reproducible release demonstration and its measured runs |
| [Portfolio Notes](docs/PORTFOLIO.md) | Measured results for a resume and an interview |

The project documents 240 architecture decision records, including the Day 03 workload runtime, Docker adapter, workload persistence, scheduling, reconciliation and final acceptance decisions, the Day 04 gateway and final acceptance decisions, the Day 05 broker architecture decisions, the Day 06 managed infrastructure decisions and the Day 07 release decisions.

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
- The root POM raises Tomcat, Jackson, the PostgreSQL driver
  and the Log4j API above the versions Spring Boot 3.5.16
  manages, because those have known vulnerabilities;
  DependencyVersionsTest in each executable module guards the
  versions. The advisories that only Spring Framework 7 fixes
  and their review against the source are in ADR-237.

## Project Goal

CloudForge aims to demonstrate practical software
engineering principles through the incremental development
of an infrastructure orchestration platform.

The project emphasizes modular architecture, reliable
persistence, transactional consistency, distributed
systems concepts, automated testing, documentation
and continuous integration.

---

## Development History

The sections below were written at each checkpoint of development and
are kept as written: their test counts, statuses, limitations and next
steps describe that day, not the release. The current state is
described above, in docs/ and in
[docs/DEVELOPMENT_PROGRESS.md](docs/DEVELOPMENT_PROGRESS.md).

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

### Historical Local Test Baseline

| Category | Tests |
|---|---:|
| Existing Control Plane and database tests | 119 |
| Security utility unit tests | 31 |
| Security utility integration tests | 5 |
| Total | 155 |

All 155 tests passed with zero failures, errors or skipped tests.

### Development Status at This Checkpoint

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

See [Current Technical Handoff](docs/DAILY_HANDOFF.md) for the complete technical baseline, operating instructions, verification evidence and upcoming development scope.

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

The current Node Agent operates continuously as an
independent Java process.

Start the Control Plane before launching the Agent.

For first-time enrollment, follow the Secure Agent
Enrollment and Credential Persistence instructions below.

For an already enrolled Agent, run from the repository
root in Ubuntu WSL2:

```bash
export CLOUDFORGE_CONTROL_PLANE_URL=http://127.0.0.1:8080

unset CLOUDFORGE_ENROLLMENT_TOKEN
unset CLOUDFORGE_NODE_NAME

java -jar node-agent/target/node-agent-1.1.0.jar
```

When using a custom Agent identity directory, set
CLOUDFORGE_AGENT_HOME to the same absolute directory
used during enrollment.

The Agent recovers its persistent identity, initializes
runtime supervision, sends authenticated heartbeats and
starts command polling after initial readiness.

Use Ctrl+C to stop the Agent gracefully.

Do not delete its persistent identity directory during
normal shutdown or restart.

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
    java -jar node-agent/target/node-agent-1.1.0.jar
    unset CLOUDFORGE_ENROLLMENT_TOKEN

    Run the trusted operator command from a separate terminal
    configured with the development database environment:

    ```bash
    java -jar control-plane/target/control-plane-1.1.0.jar \
        --spring.main.web-application-type=none \
        --cloudforge.operator.command=issue-enrollment-token \
        --cloudforge.operator.description=local-agent-enrollment \
        --cloudforge.operator.lifetime-minutes=15
    ```

    Keep the issued token private. Supply it to the Agent
    using the hidden terminal input shown below.

    Do not issue another enrollment token for a normal
    restart of an existing Agent.


#### Restart

    unset CLOUDFORGE_ENROLLMENT_TOKEN
    unset CLOUDFORGE_NODE_NAME
    java -jar node-agent/target/node-agent-1.1.0.jar

#### Secure storage

| Path | Permissions |
|---|---|
| ~/.cloudforge | 0700 |
| ~/.cloudforge/agent | 0700 |
| agent.lock | 0600 |
| identity.json | 0600 |
| enrollment.pending | 0600 when present |
| heartbeat-sequence.json | 0600 |

Never commit credentials, tokens or identity files.
Do not automatically retry unresolved enrollment.

#### #### Historical D2.02 verification

- 2120 tests across 27 suites passed.
- Zero failures, errors or skipped tests.
- Real database-backed enrollment passed.
- Credential hash consistency verified.
- Restart without another token verified.
- Duplicate registration absent.

#### Historical checkpoint and current status

At the D2.02 checkpoint, the Agent initialized its
identity and exited.

Continuous authenticated heartbeats were implemented
in D2.04. Command polling, execution and recovery were
subsequently implemented through D2.11.

The Agent now operates continuously during normal startup.

Production TLS deployment, operator-assisted recovery
and physical power-loss testing remain future work.

Agent identity files are protected by Linux filesystem
permissions rather than application-level encryption.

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

    java -jar node-agent/target/node-agent-1.1.0.jar

Identity initialization only:

    java -jar node-agent/target/node-agent-1.1.0.jar --initialize-only

Legacy sequence initialization:

    java -jar node-agent/target/node-agent-1.1.0.jar --initialize-heartbeat-sequence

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

| Verification | Result |
|---|---:|
| Complete Linux regression | 9038/9038 |
| Test suites | 227 |
| Regression failures | 0 |
| Regression errors | 0 |
| Regression skipped tests | 0 |
| Stale test reports | 0 |

| Distributed verification | Result |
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

D2.11 passed feature branch, pull request and main
branch CI verification and was merged through
pull request #20.

### Current recovery limitations

- NO_OP is currently the only supported retry-safe command type.
- Exactly-once external execution is not guaranteed.
- Unsafe or unknown execution outcomes require reconciliation.
- Automatic Agent process restart is not implemented.
- Full Control Plane outage recovery has not been independently
  verified through system-level fault injection.
- Distributed scheduler leader election and production-scale
  high availability remain future work.