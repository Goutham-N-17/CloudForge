# CloudForge Database Design


## 1. Overview

CloudForge uses PostgreSQL as the authoritative
persistent relational database for its Control Plane.

The implemented database stores node identity, lifecycle
state, authentication credentials, historical resource
metrics, durable commands, command execution attempts,
applications, workloads, resource reservations, project
tokens, managed databases, storage accounting and audit events.

The Node Agent communicates with the Control Plane
through REST APIs and does not directly access PostgreSQL.

The release baseline below was read from the PostgreSQL system
catalogs of a database migrated by Flyway on 2026-12-28 (D7.11).

Current application schema version: V8.

### 1.1 Current Schema Inventory

| Application table | Responsibility | Columns | Constraints | Indexes |
|---|---|---:|---:|---:|
| nodes | Node identity, capacity and lifecycle | 26 | 11 | 3 |
| node_metrics | Historical resource utilization | 13 | 10 | 4 |
| enrollment_tokens | Single-use enrollment authorization | 8 | 10 | 4 |
| node_credentials | Node authentication credentials | 7 | 7 | 4 |
| commands | Durable logical command state | 18 | 20 | 8 |
| command_attempts | Execution attempts, leases and outcomes | 14 | 18 | 5 |
| projects | Named groups of applications | 3 | 3 | 2 |
| applications | Deployable applications of a project | 4 | 4 | 2 |
| releases | Immutable container specifications | 9 | 7 | 2 |
| deployments | Accepted deployment requests | 5 | 4 | 3 |
| workloads | Placement, desired and observed state | 14 | 13 | 4 |
| resource_reservations | Reserved node capacity and ports | 10 | 7 | 4 |
| workload_events | History of observed state changes | 10 | 5 | 2 |
| project_access_tokens | Hashes of tokens that act for a project | 6 | 5 | 3 |
| managed_databases | Requested databases and their lifecycle | 20 | 15 | 7 |
| storage_pools | Storage pool of the managed instance | 6 | 6 | 2 |
| storage_allocations | Capacity reserved by each managed database | 12 | 13 | 5 |
| audit_events | Audited requests of operators and projects | 10 | 7 | 3 |
| Total | | 195 | 165 | 67 |

Application tables: 18.

The inventory was obtained directly from the PostgreSQL
system catalogs using a read-only transaction.

The Flyway schema history table is excluded from all
application schema inventory counts.

### 1.2 Database Constraint Inventory

| Table | Primary keys | Foreign keys | Unique constraints | Check constraints | Total |
|---|---:|---:|---:|---:|---:|
| nodes | 1 | 0 | 1 | 9 | 11 |
| node_metrics | 1 | 1 | 1 | 7 | 10 |
| enrollment_tokens | 1 | 1 | 2 | 6 | 10 |
| node_credentials | 1 | 1 | 1 | 4 | 7 |
| commands | 1 | 2 | 1 | 16 | 20 |
| command_attempts | 1 | 1 | 2 | 14 | 18 |
| projects | 1 | 0 | 1 | 1 | 3 |
| applications | 1 | 1 | 1 | 1 | 4 |
| releases | 1 | 1 | 1 | 4 | 7 |
| deployments | 1 | 1 | 1 | 1 | 4 |
| workloads | 1 | 2 | 2 | 8 | 13 |
| resource_reservations | 1 | 1 | 0 | 5 | 7 |
| workload_events | 1 | 1 | 0 | 3 | 5 |
| project_access_tokens | 1 | 1 | 1 | 2 | 5 |
| managed_databases | 1 | 1 | 3 | 10 | 15 |
| storage_pools | 1 | 0 | 1 | 4 | 6 |
| storage_allocations | 1 | 3 | 2 | 7 | 13 |
| audit_events | 1 | 0 | 0 | 6 | 7 |
| Total | 18 | 18 | 21 | 108 | 165 |

The constraint inventory represents entries in
PostgreSQL pg_constraint.

Column-level NOT NULL declarations are not counted
as separate named constraints in this PostgreSQL 17
inventory.

The index inventory includes constraint-backed indexes,
partial indexes and independently defined indexes.

The 67 indexes must not be interpreted as 64 additional
performance optimization indexes.

### 1.3 Database Evolution

| Database object | Day 01 V1 baseline | Day 02 V3 baseline | Day 03 V4 | D6.01 V5 | D6.03 V6 | D6.05 V7 | D6.10 V8 |
|---|---:|---:|---:|---:|---:|---:|---:|
| Application tables | 4 | 6 | 13 | 15 | 15 | 17 | 18 |
| Application columns | 53 | 84 | 141 | 166 | 167 | 185 | 195 |
| Named constraints | 37 | 73 | 119 | 138 | 139 | 158 | 165 |
| Database indexes | 15 | 26 | 47 | 57 | 57 | 64 | 67 |
| Successful Flyway migrations | 1 | 3 | 4 | 5 | 6 | 7 | 8 |

Day 02 introduced durable command and execution-attempt
persistence.

At V3, the two command-related tables contained 31 columns,
36 named constraints and 11 indexes.

Day 03 adds seven application and workload tables. The full
V4 design is documented in the D3.04 section below.

D6.01 adds two tables for project tokens and managed databases,
documented in the D6.01 section below. D6.05 adds the storage
pool and its allocations, and D6.10 the audit events; Day 07 adds
no migration.

### 1.4 Entity Relationships

```mermaid
erDiagram
    NODES ||--o{ NODE_METRICS : records
    NODES o|--o| ENROLLMENT_TOKENS : consumes
    NODES ||--o{ NODE_CREDENTIALS : owns
    NODES ||--o{ COMMANDS : receives
    COMMANDS ||--o{ COMMAND_ATTEMPTS : contains
    PROJECTS ||--o{ APPLICATIONS : groups
    PROJECTS ||--o{ PROJECT_ACCESS_TOKENS : "accessed with"
    PROJECTS ||--o{ MANAGED_DATABASES : owns
    APPLICATIONS ||--o{ RELEASES : versions
    RELEASES ||--o{ DEPLOYMENTS : "deployed by"
    DEPLOYMENTS ||--o| WORKLOADS : creates
    NODES ||--o{ WORKLOADS : hosts
    WORKLOADS ||--o{ RESOURCE_RESERVATIONS : holds
    WORKLOADS ||--o{ WORKLOAD_EVENTS : records
    WORKLOADS |o--o{ COMMANDS : "targeted by"
    PROJECTS ||--o{ STORAGE_ALLOCATIONS : reserves
    MANAGED_DATABASES ||--o| STORAGE_ALLOCATIONS : "sized by"
    STORAGE_POOLS ||--o{ STORAGE_ALLOCATIONS : provides
    AUDIT_EVENTS {
        string project_name "no foreign key, kept after deletion"
    }
```

The diagram summarizes logical relationships. It shows the 18
foreign keys of the catalog; audit events refer to projects by
name only, so that the history outlives the project.

Detailed foreign key definitions, deletion restrictions,
unique constraints and lifecycle invariants remain
documented in the corresponding historical schema
sections and Flyway migrations.

### 1.5 Persistence and Consistency Guarantees

The implemented persistence model supports:

- Referential integrity.
- Optimistic entity versioning.
- Pessimistic row-level locking.
- Transactional node registration.
- Single-use enrollment token consumption.
- Unique enrollment token and credential hashes.
- At most one active credential per node.
- Historical resource metric persistence.
- Transactional command creation.
- Unique command idempotency keys.
- Atomic command allocation.
- Unique command and attempt-number combinations.
- At most one active execution attempt per command.
- Durable execution lease state.
- Bounded execution attempt counts.
- Transactional command result persistence.
- Stale execution result rejection.
- Atomic lease expiration and retry recovery.

Database constraints and application transaction
protocols jointly enforce these guarantees.

Not every application-level lifecycle rule is enforced
by an independent database constraint.

### 1.6 Authentication Persistence

The Control Plane generates high-entropy opaque secrets
for enrollment tokens and node credentials.

Server-side persistence uses SHA-256 hashes of the
UTF-8 representation of canonical Base64URL secrets.

Raw enrollment tokens and node credentials are not
stored in dedicated plaintext database columns.

The authentication tables contain 17 named constraints
in total.

PostgreSQL enforces unique credential hashes and
at most one active credential per node.

The Node Agent persists its authentication credential
locally under restrictive Linux filesystem permissions.

Local Agent credential storage does not currently
provide application-level encryption at rest.

### 1.7 Command Persistence and Recovery

The commands table stores authoritative logical command
state, scheduling information and execution configuration.

The command_attempts table stores durable execution
attempts, lease information and execution outcomes.

An unclaimed command does not consume an execution
attempt.

Execution attempt counts increase when new attempts
are successfully allocated.

Expired attempts remain part of the durable execution
history.

When permitted by the retry policy, lease recovery
returns a command to an eligible pending state with
the required retry availability timestamp.

Successfully committed command results remain
authoritative even if their HTTP acknowledgement
does not reach the Agent.

The persistence model does not guarantee exactly-once
external side effects.

### 1.8 Current Database Boundaries

The implemented schema does not yet provide dedicated
persistence for:

- Storage redundancy and RAID orchestration.
- Distributed scheduler coordination.

Production backup, disaster recovery, replication,
capacity planning and high-availability verification
remain future work. The backup and restore of the release
stack, and their limits, are described in
[OPERATIONS.md](OPERATIONS.md#backup-and-restore).


## 2. Technology Stack

| Component | Version |
|---|---|
| PostgreSQL | 17.12 (locally verified) |
| PostgreSQL JDBC Driver | 42.7.15 (ADR-237) |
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

Remote CI verification passed on 2026-11-27.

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

### Implemented Migrations

| Version | Migration file | Responsibility |
|---|---|---|
| V1 | V1__create_core_schema.sql | Core node, metric and authentication schema |
| V2 | V2__create_command_schema.sql | Durable command and execution-attempt schema |
| V3 | V3__preserve_initial_command_availability.sql | Preservation of initial command availability |
| V4 | V4__create_workload_schema.sql | Applications, workloads, reservations and workload commands |
| V5 | V5__create_managed_database_schema.sql | Project access tokens and managed databases |
| V6 | V6__add_managed_database_credentials.sql | Time of the last credentials of a managed database |
| V7 | V7__create_storage_allocation_schema.sql | Storage pools and allocations of managed databases |

### Migration Configuration

Hibernate is configured with ddl-auto=validate.

Hibernate must not automatically modify the schema.

Flyway migration validation is enabled.

Flyway baseline-on-migrate is disabled.

Flyway clean operations are disabled.

Applied migrations must remain immutable.

Future database schema changes require new versioned
Flyway migrations.

### Final Day 02 Migration Verification

| Verification | Result |
|---|---|
| Development database | cloudforge |
| Isolated test database | cloudforge_test |
| Development schema version | V3 |
| Test schema version | V3 |
| Successful migrations | 3 |
| Failed migrations | 0 |
| Application tables | 6 |
| Flyway metadata tables | 1 |

The development database was upgraded from V1 to V3
during final packaged Control Plane acceptance.

Both pending migrations completed successfully.

All eight existing application records were preserved
by row count during the migration.

A field-by-field data preservation comparison was not
performed.

The migration verification does not establish backup
restoration or production disaster recovery guarantees.

A database backup should be obtained before applying
schema changes to important persistent environments.

## 7. Timestamp Strategy

CloudForge uses UTC for internal timestamp handling.

- Application JVM timezone: UTC
- Maven Surefire test JVM timezone: UTC
- Hibernate JDBC timezone: UTC
- PostgreSQL JDBC session timezone: UTC, verified

Java Instant and PostgreSQL TIMESTAMPTZ are used for absolute timestamps in the implemented persistence model.

Java Instant and PostgreSQL TIMESTAMPTZ are used
for absolute timestamps in the implemented
persistence model.

## 8. Original Database Entity Planning
This section preserves the original D1.07 planning baseline.
The implemented D1.08 schema is documented in Section 11.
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

Remote CI verification passed on 2026-11-27.

## 11. Implemented Core Database Schema - D1.08

Status: Implemented and locally verified.
Verification date: 2026-11-28.

### 11.1 Migration Baseline

Migration: V1__create_core_schema.sql

Location:
control-plane/src/main/resources/db/migration/

Migration checksum: -1550451169

The migration has been successfully applied to both
cloudforge and cloudforge_test.

V1 is immutable after application. Future schema changes
must be introduced through subsequent Flyway migrations.

### 11.2 Schema Inventory

| Table | Columns | Named constraints | Indexes |
|---|---:|---:|---:|
| nodes | 25 | 10 | 3 |
| node_metrics | 13 | 10 | 4 |
| enrollment_tokens | 8 | 10 | 4 |
| node_credentials | 7 | 7 | 4 |
| Total | 53 | 37 | 15 |

Constraint inventory:

- Primary keys: 4
- Foreign keys: 3
- Unique constraints: 5
- Check constraints: 25

Index inventory:

- Constraint-generated indexes: 9
- Explicitly declared indexes: 6

### 11.3 Entity Relationships

```mermaid
erDiagram
    NODES ||--o{ NODE_METRICS : records
    NODES ||--o{ NODE_CREDENTIALS : owns
    NODES o|--o| ENROLLMENT_TOKENS : consumes

    NODES {
        UUID id PK
        VARCHAR node_name UK
        VARCHAR status
        BIGINT registration_epoch
        BIGINT last_heartbeat_sequence
        TIMESTAMPTZ last_heartbeat_at
        BOOLEAN reconciliation_required
        BIGINT version
    }

    NODE_METRICS {
        BIGINT id PK
        UUID node_id FK
        BIGINT registration_epoch
        BIGINT heartbeat_sequence
        DOUBLE cpu_usage_percent
        BIGINT memory_used_mib
        TIMESTAMPTZ sampled_at
    }

    ENROLLMENT_TOKENS {
        UUID id PK
        VARCHAR token_hash UK
        TIMESTAMPTZ created_at
        TIMESTAMPTZ expires_at
        TIMESTAMPTZ consumed_at
        TIMESTAMPTZ revoked_at
        UUID consumed_by_node_id FK
    }

    NODE_CREDENTIALS {
        UUID id PK
        UUID node_id FK
        VARCHAR credential_hash UK
        TIMESTAMPTZ created_at
        TIMESTAMPTZ revoked_at
        VARCHAR revocation_reason
        TIMESTAMPTZ last_used_at
    }
```

The diagram lists selected fields. The Flyway migration
is the authoritative source for all column definitions.

### 11.4 Node Identity and Lifecycle

Node identifiers are UUIDs generated through JPA.

Node names are globally unique, including logically
removed nodes.

Supported lifecycle states:

- REGISTERING
- READY
- SUSPECT
- UNREACHABLE
- DRAINING
- DISABLED
- REMOVED

Initial registration state:

- Status: REGISTERING.
- Registration epoch: 1.
- Last heartbeat sequence: 0.
- Reconciliation required: true.
- Resource utilization: unknown.
- Last heartbeat timestamp: null.

Incoming heartbeat identity is considered newer only when
the registration epoch matches and the incoming sequence
is greater than the last accepted sequence.

Node lifecycle mutation and heartbeat processing services
remain pending.

### 11.5 Historical Node Metrics

Each historical sample records its node, registration epoch
and heartbeat sequence.

The combination of these three values must be unique.

Historical samples preserve resource capacity snapshots
and resource utilization measurements.

The metrics repository supports:

- Latest sample retrieval.
- Slice-based pagination.
- Half-open time range queries.
- Heartbeat identity lookup.
- Expiration counting.
- Bounded retention deletion.

The approved operational policy is a 60-second sampling
interval and seven-day retention period.

Automatic sampling and retention execution remain pending.

### 11.6 Enrollment Token Integrity

Enrollment tokens persist only a 64-character lowercase
hexadecimal hash representation, never a raw token.

Token usability is derived from creation, expiration,
consumption and revocation timestamps.

The validity interval includes created_at but excludes
expires_at.

A consumed or revoked token cannot authorize registration.

The database requires consumption timestamp and consumed
node identity to be present together.

An enrollment token cannot be both consumed and revoked.

Token consumption and revocation operations must acquire
the corresponding pessimistic write lock.

The approved default token lifetime is 15 minutes.

Secure token generation and issuance services remain pending.

### 11.7 Node Credential Integrity

Node credentials persist only a 64-character lowercase
hexadecimal hash representation.

A PostgreSQL partial unique index enforces at most one
unrevoked credential per node.

Historical revoked credentials are retained for auditing.

Revocation requires a valid timestamp and nonblank reason.

The last usage timestamp cannot precede credential creation
or exceed the credential revocation timestamp.

Credential usage recording uses a conditional atomic
update with a 60-second minimum interval.

Credentials do not automatically expire in CloudForge v1.

Secure credential generation and request authentication
remain pending.

### 11.8 Referential Integrity

All three foreign keys referencing nodes use ON DELETE
RESTRICT.

Application-level node removal will be logical rather than
physical.

Credential and enrollment history will not be automatically
deleted through cascading entity relationships.

### 11.9 Transaction Management

The approved registration persistence protocol performs
the following operations in one transaction:

1. Lock and validate the enrollment token.
2. Create the node.
3. Consume the enrollment token.
4. Create the initial node credential.
5. Commit all changes atomically.

Credential rotation uses the following protocol:

1. Lock the node.
2. Lock the current active credential.
3. Revoke the current credential.
4. Flush the revocation.
5. Insert the replacement credential.
6. Commit the transaction.

Fresh entity state must be obtained under the appropriate
lock to avoid overwriting concurrent usage timestamp updates.

### 11.10 Verification Results

- Development database migration: PASS.
- Test database migration: PASS.
- Hibernate schema validation: PASS.
- Repository initialization: PASS.
- Automated tests: 119 passed.
- Failures: 0.
- Errors: 0.
- Skipped tests: 0.
- Development database application records: 0.
- Test database application records: 0.

All results represent local verification as of 2026-11-28.
Remote CI verification remains pending.

## Durable Command Engine - Implemented Schema V2

**Milestone:** D2.05

**Implementation date:** 2026-12-08

**Migration:** V2__create_command_schema.sql

This section supersedes earlier planning statements
concerning the command persistence schema.

### Entity relationships

nodes
  |
  | 1:N
  |
commands
  |
  | 1:N
  |
command_attempts

Both foreign keys use ON DELETE RESTRICT.

### Commands table

| Column | PostgreSQL type | Nullable |
|---|---|---|
| id | UUID | No |
| node_id | UUID | No |
| command_type | VARCHAR(50) | No |
| payload | JSONB | No |
| payload_version | INTEGER | No |
| idempotency_key | UUID | No |
| status | VARCHAR(20) | No |
| priority | INTEGER | No |
| attempt_count | INTEGER | No |
| max_attempts | INTEGER | No |
| available_at | TIMESTAMPTZ | No |
| expires_at | TIMESTAMPTZ | No |
| completed_at | TIMESTAMPTZ | Yes |
| created_at | TIMESTAMPTZ | No |
| updated_at | TIMESTAMPTZ | No |
| version | BIGINT | No |

### Command attempts table

| Column | PostgreSQL type | Nullable |
|---|---|---|
| id | UUID | No |
| command_id | UUID | No |
| attempt_number | INTEGER | No |
| registration_epoch | BIGINT | No |
| lease_token_hash | VARCHAR(64) | No |
| status | VARCHAR(20) | No |
| claimed_at | TIMESTAMPTZ | No |
| lease_expires_at | TIMESTAMPTZ | No |
| finished_at | TIMESTAMPTZ | Yes |
| result | JSONB | Yes |
| error_code | VARCHAR(100) | Yes |
| error_message | VARCHAR(1024) | Yes |
| updated_at | TIMESTAMPTZ | No |
| version | BIGINT | No |

### Command status contract

Active states:

- PENDING
- CLAIMED
- RECONCILING

Terminal states:

- SUCCEEDED
- FAILED
- CANCELLED
- EXPIRED

Terminal commands require a completion timestamp.

Active commands must not contain a completion timestamp.

Legal state transitions will be implemented in D2.06.

### Attempt status contract

Active state:

- CLAIMED

Terminal states:

- SUCCEEDED
- FAILED
- LEASE_EXPIRED
- CANCELLED

Terminal attempts require a finished timestamp.

Successful attempts require a JSON object result
and must not contain error information.

Failed attempts require an error code.

Accepted successful and failed results must precede
the execution lease deadline.

LEASE_EXPIRED attempts cannot finish before their
lease expiration timestamp.

### Command configuration limits

| Configuration | Value |
|---|---|
| Supported command type | NO_OP |
| Payload version | 1 |
| Priority range | 0-100 |
| Default priority | 0 |
| Maximum attempt range | 1-10 |
| Default maximum attempts | 3 |
| Default lease duration | 30 seconds |
| Default command validity | 5 minutes |
| Raw lease token length | 32 bytes |
| Stored lease hash length | 64 hexadecimal characters |

### Database indexes

| Index | Purpose |
|---|---|
| pk_commands | Command primary key |
| uq_commands_idempotency_key | Global idempotency |
| idx_commands_pending_poll | Pending command selection |
| idx_commands_pending_expiry | Pending command expiration |
| idx_commands_node_created_at | Node command history |
| idx_commands_reconciling | Reconciliation candidates |
| pk_command_attempts | Attempt primary key |
| uq_command_attempts_number | Unique attempt number per command |
| uq_command_attempts_lease_token | Unique lease token hash |
| uq_command_attempts_active | Single CLAIMED attempt |
| idx_command_attempts_lease_expiry | Expired lease candidates |

The schema contains 28 check constraints across the
two command tables.

The Flyway migration is the authoritative definition
of individual constraint expressions.

### Command selection semantics

Pending command selection filters by:

- Target node identity.
- PENDING status.
- Availability timestamp reached.
- Expiration timestamp not reached.
- Remaining execution attempts.

Selection order:

1. Priority descending.
2. Creation timestamp ascending.
3. Command UUID ascending.

The repository uses FOR UPDATE SKIP LOCKED.

Selection and durable ownership allocation must occur
inside the same future claiming transaction.

### Persistence and concurrency

Map both command tables using Hibernate JPA.

Use UUID foreign key fields rather than automatic
entity relationship loading.

Use optimistic locking version columns and explicit
pessimistic locking queries.

Maintain node, command and attempt lock ordering.

Use PostgreSQL JSONB for payloads and results.

Normalize Java Instant values to microsecond precision.

### Transactional invariants

The following require application-level transactional
enforcement:

- Command status and active attempt consistency.
- Attempt count and allocated attempt consistency.
- Agent authentication and registration epoch validation.
- Execution lease token verification.
- Command ownership and node eligibility.
- Retry eligibility and reconciliation policy.
- Command-specific payload validation.

Database constraints provide independent protection
but do not replace application lifecycle rules.

### Verification

- 160 new automated tests passed.
- 4022 total automated tests passed.
- 124 total test suites passed.
- Zero failures, errors or skipped tests.
- PostgreSQL concurrency protection verified.
- JSONB payload and result persistence verified.
- Test fixtures successfully removed.

The development database migration will occur during
an appropriate subsequent runtime checkpoint.

## D2.09 - Transactional Command Result Persistence

### Existing schema

Command result reporting uses the existing commands and command_attempts tables introduced by the command engine migrations.

No additional Flyway migration is required for D2.09.

### Lock ordering

Result processing follows the established database lock ordering:

```text
Node
  |
  v
Command
  |
  v
Command attempt
```

This ordering preserves consistency with node authentication and command allocation.

### Transaction boundary

Result processing executes within a dedicated transaction using READ COMMITTED isolation.

The transaction authenticates the node, locks and validates the command and execution attempt, verifies lease ownership, evaluates completion eligibility, and persists the terminal result.

### Successful completion

| Record | Persisted state |
|---|---|
| Command | SUCCEEDED |
| Command attempt | SUCCEEDED |
| Command completed_at | Server completion timestamp |
| Attempt finished_at | Same completion timestamp |
| Attempt result | Structured execution result |
| Error fields | Null |

### Failed completion

A valid terminal failure updates both the command and execution attempt to FAILED and persists the structured failure information.

Automatic failure retry scheduling remains outside D2.09.

### Idempotent replay

An authorized replay matching the previously committed result returns the existing completion acknowledgement without modifying persisted command state.

### Rollback guarantees

An unsuccessful result transaction must not leave partially updated command and attempt records.

### End-to-end fixture isolation

The integration suite uses the dedicated cloudforge_test database, uniquely named test nodes and temporary Agent identity directories.

Fixture cleanup terminates the Agent process before deleting records in foreign-key-compatible order.

All fixture deletion is restricted to the test database and fixture-owned records.

## D2.10 - Durable Command Recovery

### Schema compatibility

D2.10 reuses the existing commands and command_attempts tables.

Flyway migrations V1, V2 and V3 remain unchanged.

No additional database schema migration is required.

### Candidate discovery

Expired execution lease discovery selects active CLAIMED attempts
whose lease expiration timestamp is at or before the scan cutoff.

Overdue pending command discovery selects PENDING commands whose
expiration timestamp is at or before the scan cutoff.

Recovery candidates are ordered by:

1. Deadline ascending.
2. UUID ascending.

Keyset pagination uses the previous candidate deadline and UUID
as the continuation cursor.

This supports deterministic pagination when multiple candidates
share the same expiration timestamp.

### Transaction isolation and lock ordering

Each recovery mutation executes in a separate REQUIRES_NEW
transaction with READ_COMMITTED isolation.

Execution lease recovery acquires pessimistic write locks in
the following order:

1. Node row.
2. Command row.
3. Command attempt row.

Pending command expiration acquires the node and command locks
in the same relative order.

Locked entities are refreshed before lifecycle decisions are made.

The recovery operation revalidates current database state and
reads the authoritative application clock after acquiring locks.

### Atomic recovery persistence

The expired attempt and resulting command state are persisted
within a single transaction.

An unsuccessful recovery transaction rolls back both the
attempt expiration and command state mutation.

No intermediate RECONCILING state is committed when a safe retry
is successfully scheduled within the same transaction.

The original expired attempt remains part of command history.

Scheduling a retry does not increment attemptCount.

The attempt count increases only when a new execution attempt
is successfully allocated.

### Existing constraints

Existing database protections remain applicable:

- Unique command idempotency keys.
- Unique command and attempt-number combinations.
- At most one active attempt per command.
- Bounded execution attempt counts.
- Valid command availability and expiration timestamps.
- Valid execution lease timestamps.
- Consistent terminal states and completion timestamps.

### Timestamp consistency in integration fixtures

Test fixtures that invoke application-clock-based domain operations
must use timestamps derived from the same application clock.

Mixing PostgreSQL NOW() with independently generated Java timestamps
can violate node lifecycle timestamp ordering.

Six existing command creation and claiming test fixtures were
corrected to use explicit Java-generated JDBC timestamps.

Production timestamp validation remains unchanged.


## D2.11 - Durable Agent Recovery Verification

### Schema compatibility

D2.11 does not introduce a database migration.

The existing logical command, execution attempt, node and
credential persistence model remains unchanged.

### Pending command preservation

A command created while its Agent is disconnected remains
durable in PostgreSQL.

An unclaimed command does not consume an execution attempt.

Pending commands remain subject to their configured validity
deadline and normal allocation eligibility.

### Abandoned execution attempt preservation

An Agent process failure does not directly remove or overwrite
an outstanding execution attempt.

The existing recovery transaction determines the resulting
command state after execution lease expiration.

When retry is permitted:

- The original attempt becomes LEASE_EXPIRED.
- The logical command becomes PENDING.
- The original attempt count remains preserved.
- Retry availability respects the configured backoff.
- A subsequent claim creates a distinct execution attempt.

### Committed result preservation

A lost HTTP acknowledgement does not reverse a successfully
committed command result transaction.

The completed command and its successful execution attempt
remain durable.

The acknowledgement-loss E2E test verifies preservation of:

- Logical command identity.
- Execution attempt identity.
- Terminal command and attempt status.
- Execution attempt count.
- Completion timestamps.
- Persisted result payload.
- Command and attempt entity versions.

These properties remain unchanged after Agent restart and
observation beyond the original execution lease deadline.

### Identity continuity

Agent restart preserves the registered node identifier and
registration epoch.

The recovery tests verify that restart does not consume an
additional enrollment token.

### Verification boundaries

All recovery observations are performed against the isolated
cloudforge_test PostgreSQL database.

The end-to-end fixtures use the existing production command
creation, claiming, result reporting and recovery transactions.

The recovery verification does not establish production-scale
database throughput, disaster recovery or exactly-once external
execution.


## D3.04 - Application and Workload Schema V4

Migration V4 is additive. Existing tables keep their rows and
receive two new columns.

### Tables

| Table | Purpose | Changes after insertion |
|---|---|---|
| projects | Unique name | None |
| applications | Name, unique within its project | None |
| releases | Image, limits and optional port | None |
| deployments | Idempotency key and request fingerprint | None |
| workloads | Node, generation, desired and observed state | State only |
| resource_reservations | CPU, memory and port held on a node | Released once |
| workload_events | Accepted observation history | None |

### Changes to existing tables

| Table | Change |
|---|---|
| commands | workload_id, required for every type except NO_OP |
| commands | Types WORKLOAD_START, WORKLOAD_STOP and WORKLOAD_RESTART |
| nodes | last_report_sequence, default 0 |

### Rules enforced by PostgreSQL

| Rule | Mechanism |
|---|---|
| One deployment per idempotency key | uq_deployments_idempotency_key |
| One workload per deployment | uq_workloads_deployment |
| One active reservation per workload | Partial unique index |
| One active reservation per node and host port | Partial unique index |
| One unfinished command per workload | Partial unique index |
| Commands and reservations use the node of their workload | Composite foreign keys |
| An observation is complete or missing | ck_workloads_observation |
| A released reservation has a release time | ck_resource_reservations_release |

The total capacity of a node spans several rows and cannot be
expressed as a constraint. It is checked under the node row
lock:

    BEGIN
      insert project and application if absent
      lock application
      return the deployment if the idempotency key is known
      lock node and check its eligibility
      insert release, deployment and workload
      sum active reservations, compare, insert reservation
      insert start command
    COMMIT

See ADR-167 for the calculation and ADR-168 for the lock order.

### Desired and observed state

The desired state is RUNNING or STOPPED and belongs to the
Control Plane. The observed state is ABSENT, CREATED, RUNNING
or EXITED and is only what the Agent reported, together with
its registration epoch, sequence and time.

A new workload has no observed state. The container ID is
stored only as part of an observation. The workload ID remains
the stable identity.

Since D3.09 the observations come from the workload status
reports of the Agent. The node row keeps the last accepted
report sequence in last_report_sequence. An observation that
changes the state, container ID or exit code also writes a
workload_events row with source STATUS_REPORT; see ADR-174.

Since D3.10 a complete inventory updates the same columns and
writes workload_events rows with source INVENTORY. Reports and
inventories share last_report_sequence. An inventory without
untracked containers sets nodes.reconciliation_required to
FALSE; no inventory sets it to TRUE. See ADR-176 to ADR-178.
No migration was needed.

### Verification

The migration is applied to an isolated PostgreSQL schema, once
from an empty database and once on top of V3 with an existing
node and command. The development database was not used.

### Migration of the development database

D3.12 applied V4 to a pg_dump copy of the development
database in a temporary PostgreSQL container, through the
packaged Control Plane. The six earlier tables kept their 18
rows, the seven new tables were empty and the migration
history listed V1 to V4 as successful.

The development database itself was only read. It remains
at V3 until the next Control Plane start applies V4.

## D5.01 - Event Broker Storage

Day 05 adds no migration and no table. The Control Plane remains
the only component that accesses PostgreSQL, and the schema stays
at V4.

The message broker keeps its data in its own directory,
CLOUDFORGE_BROKER_DATA_DIR, see ADR-199:

| Path | Content | Written |
|---|---|---|
| broker.lock | Exclusive lock of the broker process | D5.01 |
| broker.format | Storage format version 1 | D5.01 |
| topics.json | Topic metadata, replaced atomically | D5.02 |
| topics/{topic id}/{partition}/partition.log | Append-only record log of a partition, see ADR-209 | D5.04 |
| offsets.log | Append-only journal of consumer-group commits | D5.09 |

Directories and files are named after internal identifiers, never
after names chosen by clients. Small files are replaced through a
temporary file that is forced to the device, renamed and followed
by a forced directory.

## D5.02 - Broker Topic Metadata

D5.02 adds no migration and no table. Topics are kept in
topics.json in the broker data directory:

```json
{
  "version": 1,
  "topics": [
    {
      "id": "6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10",
      "name": "invoices",
      "partitions": 4,
      "owner": "billing",
      "createdAt": "2026-12-17T10:00:00.123Z"
    }
  ]
}
```

| Field | Rule |
|---|---|
| version | 1; another version stops the broker |
| id | Random UUID in lowercase form, unique; names the topic directory |
| name | Topic name rule, unique |
| partitions | 1 to 256; fixed after creation |
| owner | Client name rule; the owner need not be configured at startup |
| createdAt | UTC instant in milliseconds |

Topics are written sorted by name. The file has the permissions
rw------- and is replaced atomically. An unknown or missing
field, a repeated key, name or identifier, a value of the wrong
type or text after the document stops the broker with exit code 3
and leaves the file unchanged.

| Path | Permissions | Content |
|---|---|---|
| topics.json | rw------- | Topic metadata |
| topics/ | rwx------ | One directory per topic |
| topics/{topic id}/ | rwx------ | Partition logs, from D5.04 |

A topic is created in this order:

1. The quota and the name are checked under the creation lock.
2. topics/{topic id} is created and the topics directory is
   forced.
3. The new topics.json is written to topics.json.tmp, forced,
   renamed over topics.json and the data directory is forced.
4. The topic becomes visible to lookups.

At startup the broker removes a leftover topics.json.tmp and the
empty directory of a creation that stopped before step 3. It
refuses to start when a topic directory is missing, when a
directory without metadata holds files or when topics/ holds any
other entry: a symbolic link, a file, a directory that is not
named after a UUID or not private to the broker user. Nothing is
deleted in these cases.


## D5.04 - Broker Partition Logs

D5.04 adds no migration and no table. Each partition has its own
directory, named only after internal identifiers, so no name a
client chooses becomes part of a path. This replaces the planned
topics/{topic id}/{partition}.log of D5.01. See ADR-209.

| Path | Permissions | Content |
|---|---|---|
| topics/{topic id}/ | rwx------ | One directory per partition |
| topics/{topic id}/{partition}/ | rwx------ | Partition number 0 to partitions - 1, without leading zeros |
| topics/{topic id}/{partition}/partition.log | rw------- | Record frames, appended only |

partition.log is a sequence of version 1 frames, in big-endian
byte order:

| Field | Type | Rule |
|---|---|---|
| length | int32 | Bytes after this field: 32 to 32 + 128 + 4096 + 16 MiB |
| crc32c | int32 | CRC32C of every byte after this field |
| version | int8 | 1 |
| attributes | int8 | 0 |
| offset | int64 | Previous offset + 1; the first record of a partition has 0 |
| timestamp | int64 | Broker time of the append, milliseconds since the epoch |
| eventIdLength | int16 | -1 without an event ID, else 1 to 128 |
| eventId | bytes | Visible ASCII characters |
| keyLength | int32 | -1 without a key, else 0 to 4096 |
| key | bytes | Raw key bytes |
| valueLength | int32 | 0 or more; the value ends the frame |
| value | bytes | Raw value bytes |

A frame takes 36 bytes plus its event ID, key and value. The
format maxima are fixed by the format; the configured limits are
lower and only apply to new appends.

A topic is now created in this order:

1. The quota and the name are checked under the creation lock.
2. topics/{topic id} is created, then one directory and an empty
   partition.log per partition; each partition directory, the
   topic directory and the topics directory are forced.
3. The new topics.json replaces the old one atomically.
4. The topic becomes visible to lookups.

An append to a partition:

1. Checks the batch: 1 to 100 records, each value, key and the
   whole batch within the configured limits.
2. Takes the lock of the partition. A fenced or quarantined
   partition refuses here.
3. Refuses with STORAGE_FULL when the batch would pass the
   partition size limit or leave less free disk than the minimum.
4. Assigns the next offsets, encodes the frames into one buffer
   and writes it at the end of the log, repeating the write until
   every byte is written.
5. Forces the data to the device with the sync policy always.
6. Publishes the new end, so readers see the records, and returns
   the first offset.

A write or force that fails fences the partition: it refuses
every append until the broker restarts, and the offsets after the
last acknowledged record are never given to another record in
that run.

At startup every partition log is read from the start and every
frame is checked. The end of the last valid frame is the end of
the log, and the next offset follows from it.

| Found after the last valid frame | Action |
|---|---|
| Nothing | The partition is available |
| An incomplete frame of at most one largest batch whose header fields present are version 1, attributes 0 and the next offset | Cut off; the partition is available |
| Only zero bytes, at most one largest batch | Cut off; the partition is available |
| A complete frame that fails a check, an impossible length or any other incomplete data | The partition is quarantined; the file is left unchanged |

At startup the broker also:

- creates the partition directories and empty logs of a topic
  whose logs are all missing or empty, as a topic created before
  D5.04 has them;
- removes the directory of a creation that stopped before step 3
  when it holds only partition directories that are empty or
  hold an empty log;
- refuses to start, deleting nothing, when a topic directory holds
  another entry, a partition outside the topic, a partition
  directory or log that is not private to the broker user or a
  symbolic link, or when a log is missing while another log of the
  topic holds data.

## D5.05 - Broker Record Recovery

D5.05 changes no file format. The frame of D5.04 was checked
against frames built by a separate CRC32C implementation from
the field definitions, byte for byte.

Lengths are checked before anything is allocated for them: a
frame length outside 32 to the format maximum, or one that runs
past the committed end when records are read, is refused as
impossible. A frame is complete only when all its bytes are
present; then every field is checked.

| Damage found at startup | Result |
|---|---|
| A frame cut anywhere in its header or body, at the end of the log | Cut off; the partition is available |
| Zero bytes at the end, at most one largest batch | Cut off; the partition is available |
| A complete frame with a wrong checksum | Quarantined |
| A complete frame of another version or with other attributes | Quarantined |
| A complete frame with an offset that skips or repeats one | Quarantined |
| A complete frame whose lengths do not add up | Quarantined |
| A length beyond the format maximum | Quarantined, nothing allocated |
| Reads that end before the size of the file | The start fails with exit code 3 |
| The cut or its force fails | The start fails with exit code 3; the next start cuts again |

A quarantined log is never changed: the scan stops at the first
damaged frame, the records before it stay readable for the
operator and nothing after it is skipped.

What an acknowledged record survives:

| Failure | Sync policy always | Sync policy os |
|---|---|---|
| The broker process is killed | Kept | Kept |
| The operating system stops or the power fails | Kept | Records acknowledged since the system last wrote them out can be lost; a torn end is cut |
| A write or force fails | Nothing is acknowledged; the partition is fenced | Same |
| Stored bytes change later | Quarantined, never skipped | Same |

A batch that was written but not acknowledged, because the
broker stopped or the force failed, can be found complete after a
restart. Producers retry with the same event ID, so a retried
batch may be stored twice.

## D5.07 - Broker Reads

A fetch reads the partition log without a lock. It takes the
committed end, the next offset and its byte position, once at its
start and reads only below that position. Appends write only
beyond the committed end and publish the new end after the
durability point, so a fetch never sees a record that is not yet
committed or a frame that is still being written.

| Step | Rule |
|---|---|
| Find the offset | Frame lengths are followed from the start of the log; the logical offset index of D5.08 replaces this walk |
| Check a length | Below the smallest frame, beyond the format maximum or past the committed end is damage; nothing is allocated for it |
| Read a record | The frame is read and decoded with its checksum and expected offset |
| Stop | At the record bound, before the byte bound is exceeded after the first record, or at the committed end |

| Found during a fetch | Result |
|---|---|
| Damaged committed frame | The partition is quarantined, the log is left unchanged, the fetch answers 503 |
| Read failure of the device | The fetch answers 503; the partition stays available for the next fetch |
| Partition fenced or quarantined | 503 without reading |

A fetch holds at most the records it returns: the byte bound and
one record beyond it.

## D5.08 - Broker Offset Index

The logical offset index maps offsets to byte positions of a
partition log, as decided in ADR-203. It lives in memory only; the
log stays the single source of truth.

| Property | Rule |
|---|---|
| Entries | Offset and byte position of the frame at position 0 and of the first frame at or after every further 64 KiB of log |
| Order | Offsets and positions strictly increase; an entry that does not follow the last one is refused |
| Memory | At most log size / 64 KiB + 1 entries of 16 bytes: 16385 entries, 256 KiB, for a partition of 1 GiB |
| Rebuild | The startup scan adds every valid frame, so the index ends before damage or an incomplete tail and can never be stale |
| Append | Entries are added after the durability point and before the new committed end is published; a failed append adds none |
| Lookup | Binary search for the greatest indexed offset not above the wanted one, then at most one interval of frame lengths |
| Concurrency | One writer, the appender under the append lock or the startup scan; fetches read a published view without a lock |

A fetch that starts at the committed end reads nothing. An entry
can never point past the committed end a fetch saw: entries follow
commits, and a fetch only looks up offsets below its committed end.

Measured on the WSL disk with one partition of 300000 records of
100 bytes (40.8 MB), 200 fetches of one record at random offsets,
three runs each; the table gives the median of the three runs:

| Measurement | Linear walk, D5.07 | Offset index, D5.08 |
|---|---:|---:|
| Open with the startup scan | 215 ms (208 to 486) | 282 ms (262 to 338) |
| Fetch lookup, median | 53118 us | 144 us |
| Fetch lookup, 99th percentile | 186172 us | 428 us |
| Fetch of the last record | 131673 us | 135 us |
| Index entries | none | 623 |
| Index memory | none | 16384 bytes |

The startup scan reads every frame either way; the open times of
the three runs overlap and vary more between runs than between the
two versions. A lookup no longer grows with the offset.

## D5.09 - Broker Consumer-Group Offsets

The committed offsets live in the journal offsets.log in the data
directory, with mode rw-------, as decided in ADR-204. The journal
uses the record format and recovery of the partition logs: every
commit is one record whose value is a JSON object, forced before
the commit is acknowledged.

```json
{"client":"billing","group":"readers","topic":"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10","offsets":{"0":18,"2":5}}
```

| Field | Rule |
|---|---|
| client | The committing client |
| group | The group name |
| topic | The internal topic identifier, never the name, so a path or name never enters the journal |
| offsets | Partition number to next offset; 1 to 256 entries |

The key of a committed offset is client, group, topic and
partition. A later record replaces the offsets it names.

| Event | Result |
|---|---|
| Startup | Every record is replayed; an incomplete last record is cut off as in a partition log |
| Damaged record or invalid content | The broker does not start (exit 3) and the journal is left unchanged, as with damaged topic metadata |
| Journal above 16 MiB and twice its size after the last compaction | Rewritten with one record per client, group and topic as offsets.log.compact, forced, renamed over offsets.log, directory forced |
| Stop during a compaction | The old or the new journal is complete; a leftover offsets.log.compact is removed at startup |
| Failed append | Nothing applied; the journal refuses commits until restart |

Commits are serialized by one lock that covers the check against
the committed offsets and the append; no partition log lock is
held during a commit. Reads see the offsets of a group and topic
before or after a commit, never part of one.

## D6.01 - Managed Database Schema V5

Migration V5 is additive. Existing tables are unchanged.

| Table | Purpose | Changes after insertion |
|---|---|---|
| project_access_tokens | Hash, creation, expiry and revocation of a token | Revoked once |
| managed_databases | Accepted request, generated names and lifecycle | Lifecycle columns only |

The rows of managed_databases describe databases on a different
PostgreSQL instance. None of them is a database of the platform
instance.

### Rules enforced by PostgreSQL

| Rule | Object |
|---|---|
| A key is used once per project | uq_managed_databases_idempotency_key |
| A name is used once per project among databases that are not deleted | uq_managed_databases_active_name, a partial index |
| Server names consist of a fixed prefix and the identifier of the row | ck_managed_databases_generated_names |
| FAILED has a reason; REQUESTED, READY and DELETED have none | ck_managed_databases_error |
| A reason is an upper case code and never a message | ck_managed_databases_error |
| An operation has an identifier and an expiry time or neither, and only while PROVISIONING or DELETING | ck_managed_databases_operation |
| Exactly the unfinished states have a time of the next attempt | ck_managed_databases_operation |
| READY has a time, and exactly DELETED has a deletion time | ck_managed_databases_lifecycle_time |
| A token has a SHA-256 hash and expires after its creation | ck_project_access_tokens_hash, ck_project_access_tokens_time |

The order of the states is checked by the Control Plane, not by the
database. See ADR-217.

### Transactions

A request locks its project row with FOR NO KEY UPDATE, then checks
the key, the name and the limit and inserts the row. No other row is
locked. The lock of a new token is the same. The transaction contains
no call to the managed instance.

### Verification

V5 is applied to an isolated schema from an empty database and on top
of V4 with an existing project. One test per rule shows that
PostgreSQL refuses a row that breaks it. The development database was
not used.

## D6.03 - Managed Database Credentials V6

Migration V6 adds credentials_issued_at to managed_databases and
ck_managed_databases_credentials: the time exists only for a database
that became ready, and never precedes ready_at. No password or
verifier is stored. Existing rows keep a null time.

## D6.05 - Storage Allocation Schema V7

Migration V7 is additive. Existing tables are unchanged.

| Table | Purpose | Changes after insertion |
|---|---|---|
| storage_pools | One pool per storage backend with its configured capacity | Capacity and update time |
| storage_allocations | Capacity reserved by one managed database | Status, measurement and release time |

### Rules enforced by PostgreSQL

| Rule | Object |
|---|---|
| One allocation per managed database and per backend object | uq_storage_allocations_database, uq_storage_allocations_backend_reference |
| A backend reference is a generated database name, never a path | ck_storage_allocations_backend_reference |
| Requested capacity is positive, a measured size is not negative | ck_storage_allocations_requested, ck_storage_allocations_used |
| A size and its time are measured together | ck_storage_allocations_measurement |
| Exactly RELEASED has a release time | ck_storage_allocations_released |
| A pool has a lower case name, a known backend and a positive capacity | ck_storage_pools_name, ck_storage_pools_backend, ck_storage_pools_capacity |
| A database, pool or project with allocations cannot be deleted | fk_storage_allocations_database, fk_storage_allocations_pool, fk_storage_allocations_project |

The reserved capacity of a pool is not stored: it is the sum of the
allocations that are not released, which ix_storage_allocations_active
serves. See ADR-228.

### Transactions

A request locks its project row, inserts the managed database, then
creates or updates the pool row with INSERT ... ON CONFLICT DO UPDATE,
which locks it until the transaction ends, sums the reserved capacity
and inserts the allocation. Releasing updates the allocation in the
transaction that records DELETED. Measurements are recorded in a short
transaction of their own after the managed instance was asked.

### Upgrade

V7 creates the pool and an allocation for every managed database that
is not deleted: RESERVED before it became ready, ATTACHED after. The
capacity of that pool is the sum of their requests until the next
reservation records the configured capacity.

### Verification

V7 is applied to an isolated schema on top of V6 with and without
managed databases. One test per rule shows that PostgreSQL refuses a
row that breaks it. The development database was not used.

## D6.10 - Audit Event Schema V8

Migration V8 is additive. Existing tables are unchanged.

| Table | Purpose | Changes after insertion |
|---|---|---|
| audit_events | One audited request: request ID, actor, project, action, resource, outcome and error code | None; deleted after the retention |

### Rules enforced by PostgreSQL

| Rule | Object |
|---|---|
| Only a project token has an actor ID | ck_audit_events_actor |
| Only an unsuccessful request has a reason, and it is an error code | ck_audit_events_reason |
| Known actions and outcomes only | ck_audit_events_action, ck_audit_events_outcome |
| A project name and a request ID have the format of the API | ck_audit_events_project_name, ck_audit_events_request_id |

The project is stored by name, without a foreign key, so an event
outlives its project and a denied request for an unknown project can
be recorded. ix_audit_events_occurred serves the pages of the
operator and the deletion after the retention, ix_audit_events_project
the pages of one project.

### Transactions

An event is inserted in a transaction of its own after the request
was answered, so a rolled-back request is still audited and a failed
insert never changes the answer. The retention deletes the oldest
events in batches, each in its own transaction.

### Verification

One test per rule shows that PostgreSQL refuses a row that breaks
it. The development database was not used.

## D7.02 - Release Upgrade Paths

ReleaseUpgradePathTest applies the migrations to isolated schemas: an
empty database reaches version 8 with 18 application tables, every
earlier version from 1 to 7 is upgraded to 8 with each migration
successful, and the nodes and commands of version 3, the version of the
development database, are kept unchanged by the upgrade while the
tables of the later versions start empty. A repeated start applies
nothing. Migrations are forward-only; a backout restores a backup taken
before the upgrade.
