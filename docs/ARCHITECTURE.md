
# CloudForge Architecture

## Architecture Style

CloudForge uses a modular monolith Control Plane with
independently deployed Node Agent processes, and two
independent services in front of and beside the workloads: an
HTTP gateway and a message broker.

The Control Plane owns authoritative infrastructure,
authentication, node lifecycle, deployment and durable command
state in PostgreSQL.

Node Agents initiate communication with the Control
Plane through REST APIs and periodic command polling, and run
the workloads as Docker containers on their host.

## Current Architecture Baseline

This section and the sections up to Verification Baseline describe
the release candidate of Day 07 (D7.11, 2026-12-28). The sections
after them are kept as written at each checkpoint.

### System Architecture

```mermaid
flowchart TD
    OP[Operator: scripts/cloudforge.sh or HTTP]
    PT[Project clients with project tokens]
    U[Users of the applications]
    PC[Producers and consumers]

    subgraph CP[Control Plane - Modular Monolith]
        API[REST API, bearer authentication, audit]
        NODE[Enrollment, credentials, heartbeats, node health]
        DEP[Deployments, scheduling, reservations]
        CMD[Durable command engine with leases]
        REC[Status reports and inventory reconciliation]
        PROV[Managed databases and storage, optional]
        MON[Metrics sampler, optional]
        API --> NODE
        API --> DEP
        API --> PROV
        DEP --> CMD
        REC --> DEP
    end

    subgraph NA[Node Agent on each Linux host]
        POLL[Heartbeats, command polling, results]
        RT[Docker runtime adapter]
        ID[Persistent identity file]
    end

    OP --> API
    PT --> API
    POLL -->|claims, results, status, inventory| API
    RT --> WL[Workload containers, 127.0.0.1:HOST_PORT]
    POLL --> RT
    POLL --> ID

    GW[Gateway] -->|polls routes| API
    U --> GW
    GW -->|round robin or active-backup, health checks, rate limits| WL

    PC --> BR[Message broker]
    BR --> BD[(Partition logs and offsets on disk)]

    CP --> PG[(PostgreSQL: 18 tables, Flyway V1 to V8)]
    PROV --> MPG[(Managed PostgreSQL instance)]
```

### Main Flows

| Flow | Path |
|---|---|
| Enrollment | Operator issues a one-time token; the Agent registers with it, receives a node credential and stores its identity; later starts reuse the identity |
| Deployment | The operator posts a deployment; under the application and node locks the Control Plane picks a READY node with free CPU, memory and port, reserves them and creates a WORKLOAD_START command in one transaction |
| Execution | The Agent claims the oldest eligible command with a lease token, runs the container with its limits and posts the result; a result with an old lease is refused |
| Observation | The Agent posts status changes and periodic full inventories; the Control Plane records the observed state and reconciles a node that was unreachable before it accepts work again |
| Access | The gateway polls the route table of running deployments and forwards each request to a healthy backend, after its rate limit |
| Messaging | Producers append records to partition logs; consumers fetch them and commit offsets per group; the broker shares no state with the Control Plane |
| Managed databases | A project token requests a database; a worker creates its role and database on the managed instance and accounts its storage |

### Transaction Boundaries

| Operation | One transaction holds |
|---|---|
| Node registration | Token consumption, node row and its credential |
| Deployment | Idempotency lookup, placement, reservations, deployment, workload and its start command |
| Stop and restart | Node and workload locks, the check for an active command, the new command |
| Command claim | The selected command (FOR UPDATE SKIP LOCKED) and its new attempt with lease |
| Command result | Attempt and lease validation, the command outcome, the workload state and the release of reservations |
| Lease recovery | Expiry of the attempt and the retry or failure of the command |
| Audit event | Its own transaction after the answer, so a rolled-back request is still audited |

Locks are taken in one order: application, then node, then workload.
Claims, results and lease recovery lock the node too, so the latest
command of a node cannot change while a new one is added. Limits of
project tokens and managed databases lock the project row (D7.07).

### Failure Semantics

| Failure | Behaviour |
|---|---|
| Agent stops | Workloads keep running; the node becomes SUSPECT, then UNREACHABLE with reconciliation required; its commands wait as PENDING and run once after the Agent returns and reports its inventory |
| Agent dies between claim and result | The lease ends, the command is retried up to its attempt limit, and a late result of the old attempt is refused |
| Container removed or killed | The next report records ABSENT or EXITED; the desired state stays, and the operator stops or restarts the deployment |
| Control Plane down | Running workloads and the gateway's last routes keep serving; after the restart nodes accept work with their next heartbeat and outstanding commands complete |
| Backend unhealthy | After three failed probes the gateway stops sending to it; with no healthy backend it answers 503 NO_HEALTHY_BACKEND |
| Broker stopped or crashed | Acknowledged records and commits survive; an incomplete record at the end of a log is cut off at start, a damaged complete one quarantines the partition |
| Managed instance down | The provisioning worker spends no attempt while it cannot reach the instance and retries with growing delays afterwards |

External side effects are at least once: a command can be executed
again after an uncertain outcome, and the Agent's operations are
written to be repeatable. Verified by scripts/verify-faults.sh and the
tests named in D7.06.

## Implemented Components

### Common Module

The Common module provides shared contracts,
enumerations and constants used by the Control Plane
and Node Agent.

Its responsibilities include shared node status,
command lifecycle and execution-related definitions.

It does not own application persistence or runtime
orchestration.

### Control Plane

The Control Plane is implemented using Java 21,
Spring Boot 3.5.16 and PostgreSQL. The root POM raises embedded
Tomcat to 10.1.63, Jackson to 2.21.10, the PostgreSQL driver to
42.7.15 and the Log4j API to 2.25.6, releases that fix known
vulnerabilities of the versions Spring Boot 3.5.16 manages; Jackson
is raised in every executable (ADR-237).

Its responsibilities include:

- Centralized node registration.
- Secure enrollment token issuance and consumption.
- Node credential issuance, authentication and lifecycle management.
- Authenticated heartbeat processing.
- Node health and scheduling eligibility management.
- Historical resource metric persistence and retention.
- Transactional command creation.
- Durable command and execution-attempt persistence.
- Atomic command claiming.
- Execution lease issuance and validation.
- Command result processing.
- Stale-result rejection.
- Autonomous lease expiration recovery.
- Bounded retry scheduling.
- Centralized HTTP exception handling.
- Application health monitoring.
- Project tokens and requests for managed databases (D6.01,
  ADR-216 to ADR-219). The requests are stored as intents in the
  platform database.
- A provisioning worker that creates the role and the database of
  each request on a separate managed PostgreSQL instance with a
  restricted role (D6.02, ADR-220 to ADR-223).
- Credentials of managed databases: a generated password, returned
  once and never stored, reaches the managed instance only as a
  SCRAM-SHA-256 verifier; asking again rotates it and ends the old
  sessions (D6.03, ADR-224 and ADR-225).
- Confirmed deletion by the worker, which drops only objects that
  carry the marker of their database, and a reconciliation report
  that changes nothing (D6.04, ADR-226 and ADR-227).
- Storage allocations: each request reserves its capacity in the pool
  of the managed instance under the pool lock, a deletion releases it
  once, and measured sizes are reported without a quota (D6.05,
  ADR-228 and ADR-229).
- A read-only RAID feasibility inspection and the isolation rules of
  the RAID demonstration: loop-backed test files only, each step
  approved, no host disk (D6.06, ADR-230).
- Disposable storage preparation: three 256 MiB files attached as
  loop devices, each checked against its backing file, then detached
  and deleted (D6.07, ADR-230).
- RAID 1 redundancy prototype on those files: mirror, fail a member,
  read degraded, rebuild onto a replacement and compare checksums;
  managed databases do not use the array (D6.08, ADR-230).
- Operational metrics: the Control Plane counts command results and
  provisioning attempts and samples node, command, workload, managed
  database and storage state from PostgreSQL; the gateway and the
  broker count their answers. All three publish the Prometheus text
  format for a monitoring token, with fixed label values only
  (D6.09, ADR-231).
- Request IDs and audit: every request of the Control Plane has an
  ID in its answer and its log lines, plain or JSON; the gateway
  passes one to the application. Token, database and credential
  requests leave an audit event with actor, resource, outcome and
  error code, deleted after the retention (D6.10, ADR-232).
- Monitoring stack: Prometheus and Grafana on the loopback interface,
  started by a script with pinned images, scraping the three metrics
  endpoints with the monitoring token, with alert rules and one
  dashboard (D6.11, ADR-233).
- Graceful application shutdown.

The persistence infrastructure uses Spring Data JPA,
Hibernate, HikariCP and versioned Flyway migrations.

### Node Agent

The Node Agent is an independent Java application
designed for Linux runtime environments.

Its responsibilities include:

- Validated Control Plane connection configuration.
- Secure first-time enrollment.
- Persistent node identity and credentials.
- Exclusive local Agent instance locking.
- Linux CPU, memory and storage capacity collection.
- Periodic authenticated heartbeats.
- Durable heartbeat sequence management.
- Readiness-controlled command polling.
- Command execution and result reporting.
- Runtime worker supervision.
- Conservative handling of uncertain communication outcomes.
- Persistent identity recovery across restarts.
- Graceful runtime shutdown.

The Node Agent does not directly access PostgreSQL.

### Gateway

The gateway is a separate plain Java process in the gateway
module. It uses the HTTP server and client of the JDK and runs
each request on a thread of a bounded pool of platform threads.
Its connections use TCP_NODELAY, so an answer on a keep-alive
connection is not delayed by Nagle's algorithm.
See ADR-181 to ADR-188.

Its responsibilities after D4.10:

- Validated configuration from CLOUDFORGE_GATEWAY_* variables.
- A loopback listener, 127.0.0.1:8090 by default.
- Parsing of /apps/{project}/{application}/{rest} routes.
- Rejection of dot segments, absolute-form targets and
  unsupported methods.
- A limit of concurrent routed requests.
- A health endpoint, /gateway/health.
- Fixed JSON error responses without internal details.
- Forwarding to 127.0.0.1:{hostPort} with hop-by-hop headers
  removed, X-Forwarded headers set, redirects passed on and
  the response body streamed.
- A request body limit and one timeout for the whole exchange
  with the backend.
- Routes from GET /api/v1/gateway/routes of the Control Plane,
  polled with the gateway token and replaced only by a complete,
  newer answer.
- Round robin over the eligible backends of a route, with one
  counter per route and one route table snapshot per request.
- Active-backup as the alternative mode, with the oldest
  deployment as primary and automatic failback.
- Health probes of every backend on separate probe threads, with
  failure and recovery thresholds; only healthy backends are
  eligible.
- Rate limits per route and client address with token buckets,
  a bounded number of keys and 429 with Retry-After before a
  request is forwarded. The gateway does not access PostgreSQL.

### Message Broker

The message broker is a separate plain Java process in the
message-broker module, built like the gateway: the HTTP server
of the JDK, a bounded pool of platform threads, TCP_NODELAY and
no Spring. See ADR-198 to ADR-206.

Its responsibilities after D5.01:

- Validated configuration from CLOUDFORGE_BROKER_* variables,
  with exit code 2 for an invalid value and 3 when the storage
  or the listener cannot be used.
- A loopback listener, 127.0.0.1:8091 by default.
- A private data directory on a local Linux file system, locked
  exclusively by one broker process and marked with its storage
  format.
- Bearer tokens checked against configured SHA-256 hashes of one
  administrator and up to 100 clients before any resource is
  matched.
- A limit of concurrent API requests, a health endpoint,
  /broker/health, and fixed JSON error responses.
- A topic registry (D5.02): topics with a fixed partition count
  and one owning client, created by the administrator, kept in
  topics.json with one directory per topic named after an
  internal identifier, and visible only to the administrator and
  the owner. See ADR-207.
- Partition selection (D5.03): a partition named in the request,
  else the partition of the key by Murmur3 over its bytes, else
  the next partition of the topic in turn, without a lock. See
  ADR-208.
- Append-only partition logs (D5.04): one private directory per
  partition holding partition.log, opened and checked at startup.
  Appends to one partition are serialized by its lock, which also
  assigns the offsets; a batch is written completely, forced to
  the device with the sync policy always and only then made
  readable and acknowledged. A failed write or force fences the
  partition until restart; a damaged log is quarantined and left
  unchanged. See ADR-209.

- Record framing and recovery (D5.05): version 1 frames with
  CRC32C, lengths checked before any allocation, and a startup
  scan that cuts only a provably incomplete tail. The health
  endpoint reports DEGRADED with the number of partitions that
  refuse appends, without naming them. See ADR-203.

- Producer API (D5.06): the owner of a topic publishes 1 to 100
  records with POST /api/v1/topics/{topic}/records. The topic is
  checked before the body is read, the whole batch before
  anything is appended, and the answer with topic, partition and
  offsets is sent only after the durability point. See ADR-210.

- Consumer fetch API (D5.07): the owner reads committed records of
  a partition from an explicit offset with GET
  /api/v1/topics/{topic}/partitions/{partition}/records. A fetch
  sees the committed end at its start and takes no lock, so it
  runs while appends continue and never returns an uncommitted or
  incomplete record. The records are read completely before the
  answer is streamed. See ADR-211.

- Logical offset index (D5.08): every partition log keeps in memory
  the offset and position of the first frame of every 64 KiB of
  log, rebuilt from the log at every start and extended only with
  committed frames. A fetch starts at the nearest indexed frame and
  follows at most one interval of frames. See ADR-203 and
  DATABASE_DESIGN, D5.08.

- Consumer-group offsets (D5.09): a client commits the next offset
  its group reads per topic and partition with POST
  /api/v1/groups/{group}/offsets and reads it back with GET. Every
  commit is one forced record of the journal offsets.log, replayed
  at startup and compacted beyond 16 MiB. Commits are serialized and
  never move an offset backwards. See ADR-204 and ADR-212.

- Consumer-group semantics (D5.10): a consumer fetches from the
  committed offset, processes, and only then commits, which gives
  at-least-once delivery. Fetches use at most half of the request
  permits, one client at most a quarter, and an exchange ends after
  60 seconds, so consumers that stop reading do not stop appends,
  commits or other clients. See ADR-213 and API_CONTRACTS, D5.10.

- Verified failure model (D5.11): the broker process is killed 20
  times while clients publish and commit, ended at every step of an
  append, stopped with SIGTERM under load and refused writes by the
  operating system. Acknowledged records and commits are there
  afterwards at the offsets that were answered. A loss of power is
  not simulated; there the guarantee rests on the force to the
  device. See DEVELOPMENT_PROGRESS, D5.11.

```mermaid
flowchart LR
    P[Producer client] -->|POST records| B[Broker process]
    C[Consumer client] -->|GET records, POST offsets| B
    A[Administrator] -->|POST topics| B
    B --> L[(Data directory: broker.lock, topics.json, partition logs, offsets.log)]
```

The broker keeps topic metadata, record logs and group offsets
in its own data directory and does not access PostgreSQL. The
Control Plane, the Agent and the gateway do not call the broker,
so an outage of the broker does not affect deployments.

### Durable Persistence

PostgreSQL stores authoritative infrastructure state
in 18 application tables:

| Table | Responsibility |
|---|---|
| nodes | Node identity, capacity and lifecycle state |
| node_metrics | Historical resource utilization |
| enrollment_tokens | Single-use enrollment authorization |
| node_credentials | Revocable node authentication credentials |
| commands | Durable logical command state |
| command_attempts | Execution attempts, leases and outcomes |
| projects, applications | Named deployable applications |
| releases | Immutable container specifications |
| deployments | Accepted deployment requests |
| workloads | Placement, desired and observed state |
| resource_reservations | Reserved node capacity and ports |
| workload_events | History of observed state changes |
| project_access_tokens | Hashes of tokens that act for a project |
| managed_databases | Requested databases and their lifecycle |
| storage_pools, storage_allocations | Storage of the managed instance and each database's share |
| audit_events | Audited requests of operators and projects |

The schema is managed through immutable Flyway
migrations V1 to V8; see
[DATABASE_DESIGN.md](DATABASE_DESIGN.md) for the relationships
and the catalog counts.

### Background Schedulers

The Control Plane implements scheduled processing for:

- Node health monitoring.
- Historical metric retention.
- Command expiration and execution lease recovery.
- Provisioning of managed databases and measurement of their
  storage, when the managed profile is enabled.
- Sampling of operational metrics, when monitoring is enabled.
- Deletion of audit events after their retention.

Scheduler operations remain subject to their configured
enablement, transaction boundaries and processing limits.

## Communication

Node Agents initiate REST communication with the
Control Plane.

| Operation | Communication model |
|---|---|
| Deployment operations | Operator-initiated request |
| Initial enrollment | Agent-initiated request |
| Heartbeat reporting | Periodic authenticated request |
| Command allocation | Agent-initiated polling |
| Execution result | Authenticated result submission |
| Lease recovery | Autonomous Control Plane processing |

The Control Plane does not require an inbound
command-execution listener on the Node Agent.

The approved hybrid workload reporting architecture
consists of:

- Lightweight node heartbeats.
- Separate workload status updates.
- Periodic full workload inventory reconciliation.

All three parts are implemented: heartbeats since
Day 01, status updates since D3.09 and inventories since
D3.10.

## Workload Runtime Boundary

Container operations belong to the Node Agent.
The Control Plane never contacts a container engine.

The com.cloudforge.agent.workload package defines:

| Type | Responsibility |
|---|---|
| WorkloadRuntime | Start, stop, restart, inspect and list operations |
| WorkloadListing | Workloads of a node, or why they could not be read |
| WorkloadSpec | Validated desired container configuration |
| WorkloadIdentity | Node, workload and generation identity |
| WorkloadObservation | Container state read from the runtime |
| WorkloadOutcome | Succeeded, Failed or Uncertain result |

WorkloadRuntimeContract is a reusable test contract. Every
runtime implementation must pass it.

| Operation | Absent | Created or exited | Running |
|---|---|---|---|
| start | Create and start | Start existing | No change |
| stop | No change | No change | Stop, keep container |
| restart | WORKLOAD_ABSENT | Start existing | Restart |
| inspect | Observed as absent | Observed | Observed |

WorkloadCommandExecutor connects WORKLOAD_START,
WORKLOAD_STOP and WORKLOAD_RESTART to these operations.

### Docker Runtime Adapter

The com.cloudforge.agent.workload.docker package implements
the contract using the local Docker Engine:

| Type | Responsibility |
|---|---|
| DockerWorkloadRuntime | Lifecycle rules and outcome classification |
| DockerCli | Bounded execution of the Docker command-line client |
| DockerContainerDefinition | Container name, labels and creation options |
| DockerContainer | Validated container inspection result |

A start request performs these steps within one time budget:

    inspect container
        |-- foreign or incompatible -> WORKLOAD_CONFLICT
        |-- already running         -> Succeeded
        |-- absent
        |       pull image if it is not present
        |       create container
        |       inspect container
        v
    start container
        v
    inspect container -> outcome

An existing container is used only if its node, workload and
generation labels match. Starting it also requires a matching
specification fingerprint and the requested limits, as
reported by Docker.

The adapter keeps no workload state in memory. A repeated
start, a replacement attempt or a restarted Agent therefore
finds and continues with the same container.

See ADR-160 to ADR-164 and ADR-167 for the underlying
decisions.

## Deployment and Capacity Reservation

The Control Plane creates a deployment without contacting the
Agent:

| Type | Responsibility |
|---|---|
| DeploymentController | Operator API, see API_CONTRACTS.md |
| OperatorAuthenticationInterceptor | Checks the operator token first |
| DeploymentService | Tries the proposed nodes in order |
| NodeSelector | Filters and orders nodes without locks |
| DeploymentTransaction | Creates all records for one node or none |
| ResourceReservationService | Reserves and releases resources of a locked node |
| AvailableCapacity | Capacity minus headroom and active reservations |
| DeploymentOperationTransaction | Requests a stop or a restart |
| WorkloadCommandFactory | Builds the durable workload commands |
| WorkloadCommandCompletion | Releases resources after a successful stop |

A part of every node is kept free for its operating system,
Docker and the Agent:

| Setting | Default |
|---|---:|
| CLOUDFORGE_WORKLOAD_HEADROOM_CPU_MILLICORES | 500 |
| CLOUDFORGE_WORKLOAD_HEADROOM_MEMORY_MIB | 512 |

A request that fits on no node is rejected with the number of
nodes for each reason: NODE_NOT_ELIGIBLE, INSUFFICIENT_CPU,
INSUFFICIENT_MEMORY or PORT_UNAVAILABLE. See ADR-168 and
ADR-169.

### Workload Command Flow

    Operator            Control Plane               Node Agent
       |-- deploy ---------->|                           |
       |                     | select node               |
       |                     | reserve resources         |
       |                     | store WORKLOAD_START      |
       |<-- 201 -------------|                           |
       |                     |<-- claim -----------------|
       |                     |--- lease of 5 minutes --->|
       |                     |                           | Docker
       |                     |<-- result with state -----|
       |-- stop ------------>|                           |
       |<-- 202 -------------| store WORKLOAD_STOP       |
       |                     |<-- claim, result ---------|
       |                     | release resources         |

| Result | Command | Reserved resources |
|---|---|---|
| Start or restart succeeded, container runs | SUCCEEDED | Kept |
| Start, restart or stop failed | FAILED | Kept |
| Stop succeeded, container does not run | SUCCEEDED | Released |
| No result, start or stop | Repeated after the lease | Kept |
| No result, restart | RECONCILING | Kept |

See ADR-170 to ADR-173.

### Workload Status Reporting

The Agent reports container states independently of heartbeats
and commands:

| Type | Responsibility |
|---|---|
| WorkloadStatusReporter | Lists, compares and reports from its own thread |
| ReportingWorkloadRuntime | Requests a report after each start, stop or restart |
| ReportTrigger | Combines requests that arrive between two reports |
| WorkloadStatusController | Receives reports, see API_CONTRACTS.md |
| WorkloadStatusService | Checks and stores observations |

    Node Agent                                Control Plane
       | every 15 s or after a change              |
       | list labelled containers                  |
       | inspect each container                    |
       | reserve next sequence                     |
       |-- POST .../workloads/status ------------->|
       |                                           | lock node
       |                                           | check epoch and sequence
       |                                           | lock workloads by ID
       |                                           | store changes and events
       |<-- outcome per workload ------------------|

| Situation on the node | Report |
|---|---|
| Container created, running or exited | Its state |
| Container reported before, now missing | ABSENT |
| Container paused, restarting, being removed or dead | Nothing |
| Several containers for one workload | Nothing |
| Docker unavailable or answer unreadable | No report |

A temporary failure is followed by a new reading after 2 to 30
seconds. A rejected credential or request ends the Agent, as it
does for heartbeats. See ADR-174 and ADR-175.

### Workload Inventory Reconciliation

A status report cannot show that a container disappeared while
the Agent was not running. A complete inventory can:

| Type | Responsibility |
|---|---|
| WorkloadStatusReporter | Sends an inventory instead of a report when one is due |
| WorkloadStatusController | Receives inventories, see API_CONTRACTS.md |
| ReportingNodeGuard | Locks and checks the node for reports and inventories |
| WorkloadInventoryService | Compares the inventory with the workloads of the node |

    Node Agent                                Control Plane
       | at start, every 5 min, or when a          |
       | heartbeat answer asks, at most every 30 s |
       | list labelled containers                  |
       | reserve next sequence                     |
       |-- POST .../workloads/inventory ---------->|
       |                                           | lock node
       |                                           | check epoch and sequence
       |                                           | lock restarts without result
       |                                           | lock workloads by ID
       |                                           | compare and record
       |                                           | fail restarts without result
       |                                           | complete reconciliation
       |                                           |   if nothing is untracked
       |<-- counts and reconciliationRequired -----|

| Finding | Action |
|---|---|
| Container agrees with the desired state | Recorded |
| No container | Recorded as ABSENT, reservation kept |
| Container disagrees with the desired state | Recorded, nothing started or stopped |
| Container of another generation | Counted, not recorded |
| Container without a reportable state | Last observation kept |
| Container of no workload | Counted, never removed |

The locks follow the order node, command, workload of the
command result path. The Agent reads Docker before it sends
the inventory, so no lock is held during Docker calls. See
ADR-176 to ADR-178.

### Workload Lifecycle Verification

WorkloadLifecycleE2eTest runs the Control Plane with an HTTP
server and starts packaged Agents as separate processes on the
Docker engine of the host:

| Scenario | Path checked |
|---|---|
| Deploy, restart and stop nginx | API, scheduler, commands, Docker, HTTP answer, reservation release |
| Container removed with docker rm | Status report records ABSENT |
| Two deployments, two Agents | Placement on both nodes, each container labelled with its node |
| Agent stopped until the node is UNREACHABLE | Inventory reconciles the node, new deployment accepted |
| Unauthorized, oversized, repeated and concurrent requests | 401, 409 or the same deployment, no extra container |

The tests run in scripts/verify-command-e2e.sh together with
the command E2E tests. See ADR-179.

The Control Plane runs inside the test process, so these tests
cannot restart it. scripts/demo-workload-lifecycle.sh stops and
starts the packaged Control Plane while a deployment runs and
requires the deployment to stay RUNNING, an accepted Agent
heartbeat and exactly one container. See ADR-180.

## State Ownership and Consistency

| State | Authoritative owner |
|---|---|
| Node registration | Control Plane and PostgreSQL |
| Node credential lifecycle | Control Plane and PostgreSQL |
| Logical command state | Control Plane and PostgreSQL |
| Execution-attempt history | Control Plane and PostgreSQL |
| Execution lease validity | Control Plane |
| Persisted Agent identity | Node Agent filesystem |
| Local heartbeat sequence | Node Agent filesystem |
| Accepted heartbeat sequence | Control Plane and PostgreSQL |
| Runtime resource observations | Node Agent |
| Desired workload state and placement | Control Plane and PostgreSQL |
| Resource reservations | Control Plane and PostgreSQL |
| Actual container state | Docker on the node |
| Last observed container state | Control Plane, from Agent reports |

The Control Plane validates incoming requests against
its authoritative state before accepting lifecycle changes.

Persisted Agent identity allows a replacement process
to recover existing credentials without repeating
successful enrollment.

An uncertain HTTP outcome does not establish whether
the corresponding database transaction committed.

Command recovery is therefore based on durable state,
lease validity, command expiration and retry policy.

## Security Boundaries

- Enrollment tokens are securely generated, time-limited
  and intended for single use.
- Each node uses its own authentication credential.
- Deployment requests require the operator token. Node
  credentials do not grant access to them.
- Server-side enrollment and credential storage uses
  SHA-256 hashes of high-entropy opaque secrets.
- PostgreSQL enforces at most one active credential
  per node.
- Agent identity files use restrictive Linux filesystem
  permissions.
- HTTPS is supported by Agent URL configuration.
- Plain HTTP is restricted to numeric loopback addresses.
- Embedded URL credentials are rejected.
- Execution results are subject to ownership, attempt,
  lifecycle and lease validation.
- The Node Agent has no direct database access.
- The broker is configured with SHA-256 hashes of its tokens
  only, listens on loopback addresses only and authenticates
  every API request before matching a resource.
- The broker data directory must be private to the broker user;
  symbolic links in its path are refused.
- A project token acts for one project only; only its hash is
  stored. Issuing and revoking project tokens, creating and deleting
  managed databases and issuing their credentials are audited
  without tokens, passwords or request bodies.
- The gateway charges its rate limit to the TCP peer unless the peer
  is a configured trusted proxy, and a request cannot name another
  destination than its route.
- In the release stack every service listens on 127.0.0.1 only and
  the images run as an unprivileged user; the Agent is not given
  to a container because the Docker socket would hand over the host.

The local development configuration is not a
production security deployment.

## Not in the Release

- Replacement of a deployment by a newer release.
- Events of the Control Plane published to the broker through a
  transactional outbox.
- Storage orchestration and redundancy; the RAID 1 prototype is an
  experiment run by hand.
- Distributed coordination and high availability.
- VM provisioning and a web dashboard.

## Current Limitations

- One operator token protects the deployment API; project tokens
  act only for the managed databases and storage of their project.
  There are no users or roles.
- An Agent executes one command at a time.
- Exactly-once external side effects are not guaranteed.
- Unknown or unsafe execution outcomes require
  reconciliation.
- Missing and mismatched workloads are reported, not
  corrected automatically.
- A container that appears after reconciliation is counted
  but does not stop new starts on the node.
- Automatic operating-system-level Agent process
  restart is not implemented.
- A killed Control Plane is verified to recover on one host
  (verify-faults.sh); a replicated Control Plane is not part of
  the release.
- Reconciliation inspects containers one at a time, so its time
  grows with the containers of a node (BENCHMARKS.md, D7.08).
- Distributed scheduler leader election remains
  future work.
- Production TLS deployment and administrative
  authorization require further development.
- Agent credential files are protected by filesystem
  permissions rather than application-level encryption.
- Production capacity, scalability and high-availability
  benchmarks remain future work.

## Verification Baseline

| Verification | Result |
|---|---:|
| Maven clean verify: tests run / passed | 11109 / 11024 |
| Skipped during clean verify, each run by its own gate | 85 |
| Failures and errors | 0 |
| Test suites | 375 |
| Distributed E2E tests | 28/28 |
| Real Docker runtime tests | 28/28 on two Docker versions |
| Managed database tests | 27/27 |
| Release stack checks | 114/114 |
| Image delivery checks | 42/42 |
| Fault and recovery checks | 74/74 |
| Concurrency and security checks | 3 x 105/105 |
| Command-line client checks | 55/55 |
| Database migrations | 8 |

These are the gates of D7.12 (2026-12-29, version 1.0.0); the README lists the
skipped tests by gate.

Detailed verification measurements and their limitations
are recorded in [BENCHMARKS.md](BENCHMARKS.md).

---

**Historical architecture checkpoints**

The following sections preserve the chronological
architecture evolution of CloudForge.

Statements describing planned functionality, pending
integration, implementation boundaries and verification
counts refer to their respective development checkpoints.

They must not be interpreted as the current implementation
status when superseded by a later checkpoint or by the
current architecture baseline above.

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

---

## Security Utility Architecture

### Implementation Status

Implemented and locally verified on 2026-11-28.

### Production Components

| Component | Responsibility |
|---|---|
| SecretGenerator | Cryptographically secure opaque secret generation |
| SecretHasher | Strict format validation and SHA-256 hashing |

Both components reside in:

`com.cloudforge.controlplane.security`

Both are Spring-managed singleton components and support constructor dependency injection.

### Secret Generation Contract

- Generate 32 bytes using Java SecureRandom.
- Encode using URL-safe Base64 without padding.
- Return exactly 43 ASCII characters.
- Use a reusable SecureRandom instance.
- Allocate independent temporary buffers for each invocation.
- Perform best-effort cleanup of temporary byte arrays.
- Never log raw generated secrets.

### Secret Validation Contract

Incoming secrets must satisfy all of the following:

1. Non-null input.
2. Exactly 43 characters.
3. Base64URL alphabet only.
4. Exactly 32 decoded bytes.
5. Canonical unpadded Base64URL representation.

Format validation does not establish credential authenticity or authorization.

### Hashing Contract

- Algorithm: SHA-256.
- Input: UTF-8 bytes of the canonical encoded secret.
- Output: 64 lowercase hexadecimal characters.
- Create an independent MessageDigest instance for each operation.
- Reject invalid inputs using generic exception messages.
- Never log raw secrets or their hashes.

### Component Consumers

Planned consumers:

- EnrollmentTokenService
- NodeCredentialService
- NodeAuthenticationService

The security utilities do not access repositories, manage transactions, issue persistent credentials or authorize requests.

### Security Boundaries

Temporary array cleanup is best-effort memory hygiene. Java String values cannot be reliably erased from JVM memory.

Credential authorization, expiration, revocation, rotation, transactional consistency and HTTP transport security remain responsibilities of subsequent implementation layers.

## Enrollment Token Service Architecture

The EnrollmentTokenService is responsible for issuing, validating,
locking, consuming and revoking persistent enrollment tokens.

### Component dependencies

- EnrollmentTokenRepository: persistence and pessimistic row locking.
- SecretGenerator: cryptographically secure random token generation.
- SecretHasher: canonical token validation and SHA-256 hashing.
- SecurityProperties: validated enrollment policy.
- Clock: injectable UTC time source.
- EntityManager: managed entity and lock verification, entity refresh.

### Transaction boundaries

| Operation | Propagation |
|---|---|
| issueToken | REQUIRED |
| lockUsableToken | MANDATORY |
| consumeLockedToken | MANDATORY |
| revokeToken | REQUIRED |

Token validation acquires a pessimistic write lock, refreshes the
managed entity and then reads the current time.

Consumption requires a managed token holding a pessimistic write
lock and a managed persistent node. Token expiry is checked again
immediately before consumption.

Revocation acquires the token lock and refreshes the current state.
Consumed tokens cannot be revoked. Repeated revocation preserves
the original revocation timestamp.

Expired but unused tokens may be revoked.

### Registration transaction contract

The future node registration transaction must:

1. Lock and validate the enrollment token.
2. Persist the new node.
3. Issue the initial node credential.
4. Consume the enrollment token.
5. Commit all database changes atomically.

A failure must roll back all registration-related changes.

This complete registration flow is not yet implemented.

Raw token and credential values must not be delivered externally
before the encompassing transaction successfully commits.

### Persistence-context freshness

Explicit entity refresh prevents lifecycle decisions from relying
on previously loaded stale managed entity state.

Callers must not independently modify enrollment token entities
before invoking locking or revocation operations.

The extra database read is an accepted correctness trade-off for
security-sensitive enrollment operations.

### Security boundaries

Enrollment token issuance and revocation are internal service
operations. Administrative authorization must be established
before exposing them through external interfaces.

Production transaction timeout policy and sensitive database
error sanitization remain outstanding.

## Node Credential Lifecycle Service

The NodeCredentialService manages the initial issuance, rotation and permanent revocation of Node Agent authentication credentials.

### Initial issuance

- Requires an existing registration transaction.
- Requires a persisted and managed node in REGISTERING status.
- Rejects nodes with existing credential history.
- Generates a cryptographically secure 256-bit opaque credential.
- Persists only the SHA-256 credential hash.
- Returns the raw credential for delivery after successful transaction commit.

### Credential rotation

- Executes within a single database transaction.
- Acquires the node lock before the active credential lock.
- Revokes and flushes the original credential before inserting its replacement.
- Preserves historical credential records.
- Rejects disabled and removed nodes.
- Restores the original active credential if replacement persistence fails.

### Credential revocation

- Supports every node lifecycle status.
- Requires a validated revocation reason.
- Preserves historical records and usage timestamps.
- Performs a successful no-op when no active credential exists.
- Does not generate a replacement credential.

### Concurrency and persistence freshness

Node lifecycle state is loaded through an ordinary repository lookup followed by an explicit EntityManager refresh using PESSIMISTIC_WRITE.

This approach resolves optimistic version conflicts caused by attempting to acquire a pessimistic lock on a stale managed Node entity before refreshing it.

Credential lifecycle operations consistently acquire node locks before credential locks. PostgreSQL partial unique indexes independently enforce the maximum of one active credential per node.

### Current limitations

Administrative authorization, credential recovery, request-level idempotency and Node Agent authentication enforcement remain pending.


## Node Agent Authentication Architecture

### Authentication service

NodeAuthenticationService is responsible for authenticating
Node Agents using opaque, revocable credentials.

Dependencies:

- NodeCredentialRepository
- SecretHasher
- SecurityProperties
- Clock
- EntityManager

### Authentication execution flow

1. Validate requested node identity.
2. Validate credential presence.
3. Validate canonical credential format.
4. Calculate the SHA-256 credential hash.
5. Retrieve an active credential and its associated node.
6. Refresh credential state from PostgreSQL.
7. Verify that the credential remains active.
8. Verify credential ownership.
9. Refresh node lifecycle state from PostgreSQL.
10. Validate node authentication eligibility.
11. Conditionally update the credential usage timestamp.
12. Return an immutable AuthenticatedNode identity.

### Authentication eligibility

Allowed states:

- REGISTERING
- READY
- SUSPECT
- UNREACHABLE
- DRAINING

Denied states:

- DISABLED
- REMOVED

Authentication eligibility is independent of workload
scheduling eligibility.

### Credential usage tracking

Credential usage updates are throttled using the configured
minimum update interval.

Default interval: 60 seconds.

The implementation uses two levels of protection:

1. Application-level timestamp eligibility evaluation.
2. Atomic conditional PostgreSQL update.

The database independently verifies that the credential
remains active, the operation timestamp is valid, and the
minimum usage update interval has elapsed.

All persisted usage timestamps use microsecond precision.

Bulk JPQL usage updates are followed by an entity refresh.

### Transaction semantics

Authentication uses REQUIRED transaction propagation.

A standalone authentication creates its own transaction.

When invoked inside an existing transaction, authentication
participates in the caller's transaction.

Usage timestamp changes commit or roll back with that
transaction.

Persistence freshness behavior has been verified under
READ COMMITTED isolation.

### Authorization consistency

AuthenticatedNode represents an identity snapshot observed
during authentication.

Authentication does not guarantee that a credential or node
will remain authorized indefinitely.

Protected state-changing operations must enforce consistent
node-first lock ordering and authorization revalidation.

Callers must not independently modify managed credential
or node entities before invoking authentication when those
changes could be discarded by an entity refresh.

HTTP authentication integration and protected operation
transaction boundaries will be implemented in subsequent
development milestones.


## Centralized HTTP Exception Handling

The Control Plane uses Spring MVC controller advice to
translate application exceptions into standardized HTTP
responses.

Production components:

- exception/ApiErrorResponse.java
- exception/GlobalExceptionHandler.java

### Error handling flow

1. A controller or service throws an exception.
2. Spring MVC resolves the matching exception handler.
3. The handler classifies the failure.
4. A predefined HTTP status, error code and safe message
   are selected.
5. A UTC timestamp is obtained from the existing Clock bean.
6. The server-defined matched route template is resolved.
7. An immutable ApiErrorResponse is constructed.
8. Response headers and the JSON body are returned.

### Security controls

Raw exception messages, rejected input values, credentials,
credential hashes and stack traces are not copied into
public error responses.

Raw request URLs are not reflected in error responses.

Missing, unsafe, wildcard or oversized matched route
patterns fall back to "/".

Error responses generated by the handler use
Cache-Control: no-store.

Node authentication failures include a Bearer challenge.

Enrollment token authentication failures use the
CloudForgeEnrollment challenge identifier, whose client
semantics must be documented during registration integration.

### Content negotiation

HttpMediaTypeNotAcceptableException has a dedicated handler.

It returns HTTP 406 with an empty response body, preventing
a second serialization failure when JSON is unacceptable.

### Integration boundaries

Controller advice handles exceptions resolved through
Spring MVC.

Servlet filters, container-level errors and other exceptions
outside MVC require separate integration where applicable.

Safe HTTP responses do not guarantee sanitization of logs
generated independently by database or framework components.


## Node API Boundary Architecture

Implemented during D1.10.2.

### Data flow

Node Agent
    -> JSON deserialization
    -> Request DTO
    -> Bean Validation
    -> Controller (pending)
    -> Transactional business service (pending)
    -> Security and persistence layers
    -> Response DTO
    -> JSON serialization

### Implemented DTOs

- NodeRegistrationRequest
- NodeRegistrationResponse
- NodeHeartbeatRequest
- NodeHeartbeatResponse
- NodeQueryResponse
- NodePageResponse

### JSON infrastructure

JsonConfiguration customizes the existing Spring Boot
Jackson mapper.

StrictDoubleDeserializer enforces finite numeric JSON
values for heartbeat CPU utilization.

### Validation responsibilities

1. Jackson validates JSON structure and value types.
2. Bean Validation validates request field constraints.
3. Business services validate credentials, node identity,
   registered capacities and heartbeat ordering.
4. PostgreSQL enforces persistence integrity.

### Security boundary

Secret-bearing DTOs redact their string representations.

Enrollment token serialization is disabled.

Registration response credentials are deliberately
serialized for delivery to the registered agent.

JPA entities are not used as public API responses.

Administrative node query endpoints remain protected
by design and will not be exposed prematurely.

### Persistence compatibility

The DTO implementation requires no database schema
changes.

Flyway migration version 1 remains unchanged.


## Transactional Node Registration Architecture

Implemented: 2026-12-01

### Components

- NodeRegistrationService
- NodeRegistrationException
- NodeProperties

### Registration workflow

1. Validate registration request.
2. Lock and authenticate enrollment token.
3. Normalize node name.
4. Check preliminary name availability.
5. Construct node with server-controlled timestamp.
6. Persist and flush node.
7. Consume enrollment token.
8. Issue initial node credential.
9. Construct registration response.
10. Commit transaction before returning to a
    nontransactional caller.

### Transaction management

The registration service owns the transaction boundary.

Existing enrollment and credential services participate
in the same transaction.

Database flushing does not commit the transaction.

Any registration failure must roll back all incomplete
registration writes.

### Concurrency control

Enrollment token access uses pessimistic locking.

Node name uniqueness is enforced by PostgreSQL.

Concurrent conflicting registrations cannot both
successfully persist the same node name.

Failed duplicate-name registrations preserve their
unused enrollment tokens.

### Test verification

Transaction atomicity, concurrent token consumption
and actual database uniqueness contention were verified
against PostgreSQL 17.12.

No production schema changes were required.

### Remaining integration

HTTP controllers, bearer credential extraction,
heartbeat processing and administrative node queries
remain pending.


## Node Bearer Authentication Boundary

Implemented: 2026-12-01

### Component

auth/web/BearerCredentialExtractor.java

### Authentication flow

Incoming HTTP request
    -> BearerCredentialExtractor
    -> Canonical credential validation
    -> Transactional heartbeat service (pending)
    -> NodeAuthenticationService
    -> Authenticated node operation (pending)

### Responsibilities

BearerCredentialExtractor validates HTTP header
structure and returns the raw credential.

SecretHasher validates canonical credential encoding.

NodeAuthenticationService verifies the stored credential
hash, ownership and node eligibility.

GlobalExceptionHandler maps authentication exceptions
to safe HTTP error responses.

### Implementation properties

- Stateless Spring component.
- Constructor dependency injection.
- No database access during extraction.
- No additional Maven dependencies.
- No database schema changes.

### Testing

72 tests using MockHttpServletRequest passed.

Actual network-level HTTP behavior remains subject
to controller and server integration testing.


## Heartbeat Domain and Persistence Architecture

Implemented: 2026-12-01

### Components

- Node.acceptHeartbeat()
- Node.isSchedulable()
- NodeHeartbeatException

### Domain operation workflow

1. Validate node eligibility.
2. Validate registration epoch and sequence.
3. Validate resource utilization.
4. Validate server timestamp.
5. Mutate latest resource utilization.
6. Update heartbeat sequence and timestamps.

All validations precede entity mutation.

### Persistence behavior

Managed entity mutations are automatically
persisted through Hibernate dirty checking.

The existing JPA optimistic version tracks
committed entity updates.

Transaction rollback restores the previous
database state even after explicit flushing.

### Scheduling eligibility

A node must be READY and must not require
workload reconciliation before scheduling.

Heartbeat processing does not automatically
make a node schedulable.

### Responsibility separation

Node entity:

- Domain validation.
- Latest heartbeat state.
- Scheduling eligibility.

Authenticated heartbeat service (pending):

- Transaction ownership.
- Node-level pessimistic locking.
- Credential authentication.
- Historical metric sampling.
- Response construction.

Node lifecycle management (D1.11):

- Heartbeat timeout detection.
- Lifecycle transitions.
- Recovery and reconciliation safeguards.

No database schema changes were required.


## Authenticated Heartbeat Service Architecture

Implemented: 2026-12-01.

### Components

- NodeHeartbeatService
- MetricSamplingPolicy
- NodeProperties
- NodeAuthenticationService
- NodeRepository
- NodeMetricRepository
- Node.acceptHeartbeat()

### Transaction workflow

1. Validate heartbeat request.
2. Load and pessimistically lock the node.
3. Authenticate node credentials.
4. Obtain server-generated UTC timestamp.
5. Validate and mutate the node entity.
6. Retrieve the latest historical metric.
7. Evaluate metric sampling eligibility.
8. Insert a historical metric when due.
9. Flush managed entity changes.
10. Construct the heartbeat response.
11. Commit the transaction.

The service uses Hibernate dirty checking for
latest node state persistence.

### Concurrency guarantees tested

- Duplicate heartbeat rejection.
- Highest sequence preservation.
- Independent node processing.
- Single metric sampling at a shared boundary.
- Serialized credential rotation.
- Serialized credential revocation.

### Transaction guarantees tested

- Rejected heartbeat rollback.
- Credential usage update rollback.
- Metric insertion failure rollback.
- Node update failure rollback.
- Outer transaction rollback.
- Retry after database failure.

### Responsibility boundaries

Heartbeat processing does not modify node lifecycle
status or complete workload reconciliation.

Lifecycle management remains assigned to D1.11.

Metric retention and cleanup remain pending.

No new production dependencies or database
migrations were required.


## Agent REST and Internal Query Architecture

Implemented: 2026-12-01.

### Agent HTTP processing

AgentController delegates registration requests
to NodeRegistrationService.

Heartbeat requests pass through
BearerCredentialExtractor before delegation
to NodeHeartbeatService.

Spring MVC performs request deserialization and
validation using the existing strict JSON
configuration.

GlobalExceptionHandler translates domain
exceptions into sanitized HTTP responses.

Controllers do not directly access repositories
or manage business transactions.

### Internal node query processing

NodeQueryService uses NodeRepository through
read-only transactional service methods.

NodeQueryResponse represents individual nodes.

NodePageResponse represents paginated results.

Credentials, credential hashes and persistence
version fields are excluded from response DTOs.

Scheduling eligibility requires READY status
and completed reconciliation.

### Pagination

Offset-based pagination is used for v1.

Ordering is deterministic for a fixed dataset.

Concurrent changes can affect results between
different page requests.

Cursor-based pagination may be considered later.

### Security boundaries

Administrative query endpoints are not exposed.

Enrollment token issuance remains an internal
service operation.

External deployments require HTTPS and suitable
administrative access controls.

### Verification

- 22 query service unit tests.
- 38 AgentController HTTP tests.
- 22 PostgreSQL query integration tests.
- 1136 full regression tests.

No production dependency or database migration
changes were required.


## Agent API Integration and Transaction Verification

Implemented and verified: 2026-12-02.

### Integration boundaries

The full Spring application context is used
to verify the following processing chain:

Spring MVC
    -> AgentController
    -> Authentication and validation
    -> Transactional business services
    -> JPA and Hibernate
    -> PostgreSQL

Independent JDBC assertions inspect committed
database state after requests complete.

MockMvc does not open a real network socket.

### Concurrency guarantees

Node-level pessimistic locking serializes
conflicting heartbeat and credential operations.

Enrollment token locking prevents concurrent
consumption of the same token.

Database uniqueness constraints remain the
authoritative protection against duplicate
node names.

Deterministic lock contention tests explicitly
observe blocked PostgreSQL transactions.

Independent node processing was verified while
another node remained locked.

### Transaction atomicity

Registration persists the node, consumes the
enrollment token and issues a credential inside
one business transaction.

Heartbeat processing authenticates credentials,
updates latest node state and conditionally
persists historical metrics inside one business
transaction.

Injected database write failures verified
rollback behavior for both APIs.

### Integration test infrastructure

- PostgreSQL 17 test database.
- Mutable test clock.
- Concurrent request execution.
- Database activity inspection.
- Independent committed-state snapshots.
- Temporary failure-injection triggers.

Failure injection is restricted to cloudforge_test.

Test fixtures and temporary database objects
were successfully removed.

No production code, dependency or Flyway
migration changes were required for D1.10.8.


## Operator Bootstrap and Runtime Architecture

Implemented: 2026-12-02.

The control plane supports two execution modes.

### Normal server mode

- Spring Boot web application.
- Embedded Tomcat.
- REST controllers.
- Transactional business services.
- PostgreSQL persistence.

### Enrollment operator mode

- Spring Boot non-web application.
- Explicit operator command activation.
- EnrollmentTokenCommand ApplicationRunner.
- Existing EnrollmentTokenService.
- One-time raw token output.
- Database persistence of token hashes.

The operator process shuts down after command
execution.

Normal server mode does not activate the operator
command under default configuration.

### Verified runtime processing

PowerShell HTTP client
    -> TCP loopback connection
    -> Embedded Tomcat
    -> Spring MVC
    -> AgentController
    -> Transactional services
    -> PostgreSQL

The first runtime worker was registered and
authenticated successfully.

Two accepted heartbeats updated the latest
node state.

Only the first heartbeat created a historical
metric because the second arrived before the
60-second sampling boundary.

Node status remains REGISTERING until lifecycle
management is implemented.

The Java node agent remains assigned to Day 2.

External deployment requires HTTPS, stronger
administrative access controls and additional
operational security measures.

## Node Lifecycle and Automatic Health Management — D1.11

### Lifecycle states

CloudForge supports the following node lifecycle states:

| State | Description |
|---|---|
| REGISTERING | Node registered but has not yet established healthy communication |
| READY | Node has accepted a valid heartbeat and is considered operational |
| SUSPECT | Heartbeat age has reached the suspect timeout |
| UNREACHABLE | Heartbeat age has reached the unreachable timeout |
| DRAINING | Administrative state reserved for controlled workload evacuation |
| DISABLED | Administrative state that prevents node authentication and heartbeat acceptance |
| REMOVED | Terminal administrative state representing a removed node |

Administrative state-management workflows are reserved for later implementation.

### Automatic lifecycle transitions

- REGISTERING to READY after the first accepted heartbeat.
- REGISTERING or READY to SUSPECT after 30 seconds without communication.
- REGISTERING, READY or SUSPECT to UNREACHABLE after 60 seconds without communication.
- SUSPECT or UNREACHABLE to READY after an accepted heartbeat.
- DRAINING, DISABLED and REMOVED are excluded from automatic health transitions.

For nodes without an accepted heartbeat, the registration creation timestamp is used as the initial timeout reference.

Timeout boundaries are inclusive.

### Reconciliation protection

Newly registered nodes require workload inventory reconciliation.

A SUSPECT transition preserves the existing reconciliation requirement. An UNREACHABLE transition establishes a reconciliation requirement.

Heartbeat recovery does not clear this requirement.

Heartbeat processing also detects an exceeded unreachable timeout independently of the background monitor. This prevents delayed monitoring from bypassing reconciliation protection.

Only an accepted workload inventory without untracked containers clears the requirement, see Workload Inventory Reconciliation.

### Scheduling eligibility

Persisted-state scheduling eligibility requires READY status and reconciliationRequired=false.

Time-aware scheduling eligibility additionally requires an accepted heartbeat, consistent timestamps and a heartbeat age below the suspect timeout.

The future workload scheduler must reevaluate eligibility while holding the node lock before committing workload placement.

### Health monitoring components

- NodeHealthPolicy: pure lifecycle evaluation and time-aware scheduling eligibility.
- NodeHealthService: transactional node evaluation and lifecycle persistence.
- NodeHealthMonitor: scheduled candidate discovery and bounded batch coordination.
- NodeRepository: native PostgreSQL candidate discovery with UUID keyset pagination.

The default monitoring delay is five seconds. Each execution processes up to ten batches of 100 candidate nodes.

The pagination cursor is retained across batch-limited executions to reduce candidate starvation. It resets when the candidate scan is completed.

Each node evaluation executes in an independent transaction using pessimistic row locking and refreshed entity state.

Heartbeat processing and health evaluation serialize modifications through the same node row.

### Historical metric retention

Historical node metrics are sampled at a default interval of 60 seconds.

MetricRetentionService validates retention boundaries and executes independent deletion transactions.

MetricRetentionScheduler coordinates bounded cleanup executions.

Default configuration:

- Retention period: seven days.
- Cleanup delay: one hour.
- Initial cleanup delay: 60 seconds.
- Deletion batch size: 1,000 rows.
- Maximum batches per execution: ten.

Only metrics strictly older than the retention cutoff are deleted.

Deletion proceeds in ascending sampled timestamp and metric ID order.

Previously committed batches remain committed if a later batch fails.

Current telemetry in the nodes table is independent of historical retention.

### Scheduler isolation

Node health monitoring and metric retention use separate Spring-managed, single-threaded task schedulers.

Thread name prefixes:

- cloudforge-health-
- cloudforge-retention-

Both scheduled jobs have independent configuration flags.

Ordinary test contexts disable both jobs. Non-web operator CLI execution does not initialize the dedicated schedulers.

Dedicated scheduler threads prevent direct executor-level contention between the two jobs, but database and system resources remain shared.

### Current limitations

- No distributed scheduler coordination across multiple control plane instances.
- Database lock acquisition and total monitoring execution duration are not explicitly bounded.
- Retention capacity requires tuning as node count increases.
- PostgreSQL row deletion does not guarantee immediate operating-system disk-space reclamation.
- Time-aware scheduling eligibility is implemented but not yet connected to workload placement.
- Inventory reconciliation and administrative node-management workflows remain deferred.
- The heartbeat service constructs the stateless health policy directly; dependency injection consistency may be improved during later refactoring.
## Day 02 - Node Agent Foundation

The Node Agent is an independent Java 21 application
within the CloudForge Maven multi-module repository.

### Module boundaries

- common: shared CloudForge types and contracts.
- control-plane: central management and persistence.
- node-agent: Linux node communication and execution.

The Node Agent depends on the common module but does
not depend on the control-plane module.

The Agent does not directly access PostgreSQL and
does not host an embedded HTTP server.

### Foundation components

- NodeAgentApplication: application entry point and startup.
- AgentConfig: immutable environment-based configuration.
- ControlPlaneClient: Java HTTP communication.
- AgentJson: Jackson serialization configuration.

The Agent reuses its HTTP client, disables redirects
and applies connection and request timeouts.

Default configuration:

- Control Plane URL: http://127.0.0.1:8080
- Connection timeout: five seconds.
- Request timeout: ten seconds.

The existing registration and heartbeat server DTOs
remain unchanged. Compatible client-side DTOs will
be introduced alongside their respective features.

### Local runtime architecture

Windows provides the development environment through
VS Code, Git, Java 21 and the Maven Wrapper.

The Control Plane and Node Agent execute as separate
Java processes inside Ubuntu 24.04 WSL2.

PostgreSQL remains hosted in the existing Docker
container with its loopback-bound published port.

Runtime communication:

- Node Agent to Control Plane: 127.0.0.1:8080.
- Control Plane to PostgreSQL: 127.0.0.1:5433.

WSL NAT separates the Windows and Linux loopback
interfaces. Running both applications inside WSL
avoids unnecessary firewall and networking changes.

### Application packaging

The Node Agent is packaged as a standalone executable
JAR using Maven Shade Plugin 3.6.1.

Inherited transformer configuration is explicitly
overridden to avoid Spring Boot parent conflicts.

Runtime dependencies are bundled into the artifact.
JUnit remains excluded from production packaging.

### Current implementation boundary

The Agent currently performs a one-shot health check
against GET /api/v1/health.

Successful initialization returns process exit code 0.
Configuration or connectivity failures return code 1.

Secure enrollment, persistent credentials, resource
collection, periodic heartbeats and durable command
execution are not implemented at this checkpoint.

HTTP is used only for isolated local development.
Production transport security remains deferred.

## Day 02 - Secure Agent Enrollment Architecture

### Component responsibilities

| Component | Responsibility |
|---|---|
| AgentConfig | Validated immutable configuration |
| EnrollmentInput | Deferred enrollment token access |
| SecretFormatValidator | Canonical secret validation |
| ControlPlaneClient | Registration HTTP communication |
| BoundedHttpExecutor | Execution deadlines |
| BoundedBodySubscriber | Response size limits |
| StrictUtf8Decoder | Strict UTF-8 decoding |
| RegistrationResponseReader | Response validation |
| AgentIdentity | Immutable persistent identity |
| SecureAgentDirectory | Linux filesystem security |
| AgentInstanceLock | Exclusive process ownership |
| CredentialStore | Atomic identity persistence |
| EnrollmentAttemptStore | Durable recovery marker |
| AgentEnrollmentService | Startup orchestration |
| DefaultRegistrationRequestFactory | Runtime metadata |
| NodeAgentApplication | Application entry point |

### Enrollment workflow

1. Load configuration.
2. Acquire the exclusive instance lock.
3. Inspect identity and pending enrollment state.
4. Read enrollment input only when required.
5. Construct registration metadata.
6. Persist a durable pending marker.
7. Submit registration.
8. Validate the response.
9. Persist the identity atomically.
10. Finalize the marker.
11. Complete initialization and release resources.

### Recovery policy

| Identity | Pending marker | Action |
|---|---|---|
| Absent | Absent | Permit explicit enrollment |
| Valid | Absent | Reuse identity |
| Valid | Matching | Finalize marker and reuse identity |
| Absent | Present | Stop for operator recovery |
| Invalid | Any | Stop safely |
| Valid | Invalid or mismatching | Stop safely |

Identity reuse requires matching Control Plane configuration
and the configured node name when supplied.

### Transport and filesystem security

Use HTTPS with standard Java TLS validation.
Restrict HTTP to numeric loopback addresses.
Disable redirects and default proxy routing.
Limit response bodies to 16 KiB.
Enforce execution deadlines and strict JSON validation.

Use native Linux storage, private permissions, ownership
validation, symbolic-link rejection and hard-link checks.

Use an exclusive OS lock with same-JVM coordination.
Retain the lock file across restarts.

Persist identity through private temporary files, file
synchronization, atomic moves and directory synchronization.

### Distributed consistency

The server transaction and local filesystem do not share
one atomic transaction.

The pending marker prevents unsafe automatic re-enrollment.
It is not a server-side idempotency key.

### Runtime metadata

Registration collects hostname, platform, architecture,
OS version, CPU capacity and memory capacity.

CPU capacity is expressed in millicores.
Memory capacity is expressed in MiB.
Disk capacity collection is deferred to D2.03.

### Implementation boundaries

Credentials are protected by filesystem permissions,
not encryption at rest.

Root and malicious same-user processes are outside the
local credential protection boundary.
Trusted ancestor directories are assumed.

Process-termination recovery is tested.
Physical power-loss durability remains unverified.
Remote TLS deployment remains unverified.
Operator-assisted enrollment recovery remains pending.

The current Agent lifecycle is one-shot initialization.
Authenticated heartbeat communication remains pending.

No Control Plane code or database schema changes were
required for this milestone.

## Day 02 - Linux Resource Collection Architecture

The ResourceCollector interface separates resource
measurement from enrollment and future heartbeat logic.

LinuxResourceCollector coordinates:

- LinuxCpuCollector
- LinuxMemoryCollector
- LinuxDiskCollector

ResourceCapacity represents node capacity.
ResourceSnapshot represents sampled utilization.

CPU utilization uses two aggregate counter samples
separated by 250 milliseconds.

Memory utilization uses MemTotal minus MemAvailable.

Disk information is optional. Unavailable disk
measurements are represented as null rather than zero.

Measurements are sequential rather than atomic.
Filesystem capacity is not a provisioning guarantee.

The registration factory receives ResourceCollector
through constructor dependency injection.

## Day 02 - Periodic Heartbeat Architecture

The Agent retains its exclusive instance lock throughout
continuous execution.

Execution flow:

1. Initialize or load persistent Agent identity.
2. Validate durable heartbeat sequence state.
3. Collect current Linux resource measurements.
4. Reserve and atomically persist the next sequence.
5. Transmit the authenticated heartbeat.
6. Validate the Control Plane response.
7. Wait for the server-provided interval or retry delay.

HeartbeatSequenceStore binds persistent sequence state
to the node ID and registration epoch.

Sequence gaps are allowed because failed or uncertain
transmissions must not reuse reserved sequence numbers.

HeartbeatLoop uses fixed-delay sequential execution
to prevent overlapping heartbeat requests.

Temporary failures trigger exponential backoff.
Terminal authentication, request and identity failures
stop Agent execution.

The shutdown hook interrupts the Agent thread and waits
up to 15 seconds for cooperative cleanup.

Successful heartbeat processing does not clear workload
inventory reconciliation requirements.

## Command Lifecycle Domain Architecture - D2.06

### Components

Command:
- Maintains logical command state.
- Allocates execution attempt numbers.
- Enforces attempt budgets and command deadlines.
- Validates legal state transitions.

CommandAttempt:
- Maintains individual execution state.
- Validates lease deadlines.
- Stores execution results and failure information.
- Prevents reopening terminal attempts.

CommandLifecycleCoordinator:
- Coordinates command and attempt transitions.
- Validates cross-entity relationships.
- Caps execution leases at command deadlines.
- Applies trusted retry decisions.
- Preserves historical execution attempts.

### Component interaction

Future Transactional Command Service
    |
    v
CommandLifecycleCoordinator
    |
    +-- Command
    |
    +-- CommandAttempt

The lifecycle coordinator is independent of Spring
repositories and database infrastructure.

Future transactional services must acquire appropriate
locks, authenticate Agent requests, verify lease
ownership and persist coordinated changes atomically.

### Supported command transitions

| From | To |
|---|---|
| PENDING | CLAIMED |
| PENDING | CANCELLED |
| PENDING | EXPIRED |
| CLAIMED | SUCCEEDED |
| CLAIMED | FAILED |
| CLAIMED | PENDING |
| CLAIMED | RECONCILING |
| RECONCILING | PENDING |
| RECONCILING | SUCCEEDED |
| RECONCILING | FAILED |

Reconciliation resolution methods exist at the entity
level. Evidence-driven reconciliation orchestration
is not yet implemented.

### Supported attempt transitions

| From | To |
|---|---|
| CLAIMED | SUCCEEDED |
| CLAIMED | FAILED |
| CLAIMED | LEASE_EXPIRED |
| CLAIMED | CANCELLED |

### Retry semantics

A definitive failed attempt may permit another
execution attempt when:

- Trusted server-side policy permits retry.
- Remaining attempts are available.
- Retry availability precedes the command deadline.

An uncertain expired lease moves the command into
RECONCILING instead of automatically retrying.

### Transactional guarantees

PostgreSQL integration tests verify that coordinated
changes commit together and roll back together when
executed within an appropriate transaction.

Production transactional services are introduced
in subsequent milestones.

## Atomic Command Claiming Architecture (D2.08)

The Control Plane exposes an authenticated polling endpoint
for registered Node Agents.

### Component flow

```mermaid
flowchart TD
    A[Node Agent Claim Request] --> B[CommandClaimController]
    B --> C[BearerCredentialExtractor]
    C --> D[Bounded JSON Request Reader]
    D --> E[CommandClaimService]
    E --> F[CommandClaimTransaction]
    F --> G[Lock Target Node]
    G --> H[Authenticate Node Credential]
    H --> I[Validate Registration Epoch and Eligibility]
    I --> J[Select Pending Command]
    J --> K{Candidate Available?}
    K -->|No| L[Commit Empty Result]
    K -->|Yes| M[Lock and Revalidate Command]
    M --> N[Generate Execution Lease Token]
    N --> O[CommandLifecycleCoordinator]
    O --> P[Persist Command and Attempt]
    P --> Q[Commit Allocation Transaction]
    Q --> R[HTTP 200 Command Assignment]
    L --> S[HTTP 204 No Content]
```

### Transaction boundaries

CommandClaimService is a nontransactional entry boundary
enforced using Propagation.NEVER.

CommandClaimTransaction executes within an independent
REQUIRES_NEW transaction using READ_COMMITTED isolation.

CommandClaimAuthenticator requires an existing transaction
through Propagation.MANDATORY.

The target node is locked before authoritative credential
authentication and command selection.

The command state transition and execution attempt insertion
commit within the same transaction.

### Database locking strategy

1. Lock the target node.
2. Authenticate its current credential.
3. Validate registration epoch and node eligibility.
4. Select an available pending command using SKIP LOCKED.
5. Lock and revalidate the selected command.
6. Allocate an execution attempt.
7. Persist and commit the allocation.

Credential rotation and revocation follow compatible
node-first locking semantics.

The existing database uniqueness constraints provide
additional protection against duplicate active attempts.

### Security model

Execution lease tokens are independently generated from
32 cryptographically secure random bytes.

Only the SHA-256 token hash is stored in PostgreSQL.

The raw execution lease token is returned to the
authenticated Agent through the successful claim response.

The HTTP endpoint uses bounded request reading,
strict JSON validation, sanitized exceptions and
Cache-Control: no-store.

### Failure semantics

A failed allocation transaction rolls back command state
changes and execution attempt insertion.

A locked or unavailable candidate can result in an empty
allocation response.

A lost successful response can leave a committed command
assignment unknown to the Agent.

Such uncertain execution outcomes require lease expiration,
retry policy and reconciliation handling.

Command claiming establishes durable allocation ownership,
not exactly-once remote execution.

### Current implementation boundary

The Control Plane supports atomic command claiming.

The next milestone introduces Agent-side command polling,
execution and authenticated result reporting.

## D2.09 - Distributed Command Execution Architecture

### Runtime components

The Node Agent maintains two independent workers supervised by AgentRuntimeSupervisor.

```mermaid
flowchart TD
    A[NodeAgentApplication] --> B[AgentRuntimeSupervisor]
    B --> C[HeartbeatLoop]
    B --> D[CommandPollingLoop]
    D --> E[CommandProcessor]
    E --> F[CommandExecutionEligibility]
    E --> G[CommandDispatcher]
    G --> H[NoOpCommandExecutor]
    C --> I[ControlPlaneClient]
    E --> I
    I --> J[Control Plane HTTP API]
    J --> K[PostgreSQL]
```

### Agent startup and readiness

1. Load or establish the persistent Agent identity.
2. Initialize the durable heartbeat sequence.
3. Start the heartbeat worker.
4. Wait for an accepted heartbeat confirming READY status.
5. Release the command worker readiness gate.
6. Poll for eligible command assignments.

The readiness gate prevents command processing from starting before the Agent has established authenticated heartbeat communication.

### Command processing sequence

```mermaid
sequenceDiagram
    participant A as Node Agent
    participant C as Control Plane
    participant D as PostgreSQL

    A->>C: Authenticated command claim
    C->>D: Lock and allocate eligible command
    D-->>C: Committed execution attempt
    C-->>A: Assignment and lease token
    A->>A: Validate eligibility
    A->>A: Execute command
    A->>C: Authenticated result submission
    C->>D: Validate ownership and lease
    C->>D: Commit command and attempt result
    D-->>C: Transaction committed
    C-->>A: Result acknowledgement
```

### Result processing

The Control Plane validates:

- Node authentication.
- Registration epoch.
- Command ownership.
- Execution attempt identity.
- Lease token.
- Command and attempt lifecycle state.
- Command validity and execution lease timestamps.
- Structured result payload.

New results are persisted transactionally. Matching previously committed results may receive an idempotent acknowledgement without repeating the state transition.

### Failure handling

Terminal worker failures propagate to AgentRuntimeSupervisor. The supervisor interrupts the sibling worker and coordinates termination.

The current implementation does not automatically retry uncertain command allocation or result submission outcomes.

### Concurrency model

Heartbeat processing and command execution operate independently. Command processing is sequential within each Agent runtime.

Database synchronization protects allocation and result persistence, while Agent-side execution eligibility prevents execution of assignments that are already invalid or have insufficient remaining lease time.

### Verification

The architecture is verified using real HTTP requests, PostgreSQL transactions and an independently launched packaged Node Agent.

The end-to-end test suite contains 16 tests covering enrollment, command execution, durability, sequential processing, heartbeat continuity, authentication failures and cooperative shutdown.

## D2.10 - Command Lease Recovery Architecture

### Overview

The Control Plane owns command recovery decisions.

Node Agents do not independently extend expired execution leases
or allocate replacement execution attempts.

Recovery is implemented through dedicated domain policies,
candidate discovery services, transactional recovery operations
and an autonomous background scheduler.

### Recovery components

| Component | Responsibility |
|---|---|
| CommandRetrySafetyPolicy | Classify automatic retry eligibility |
| CommandRetryBackoffPolicy | Calculate bounded retry delay |
| CommandRetrySchedulingPolicy | Enforce retry budget and deadline |
| CommandRecoveryCandidateService | Discover recovery candidates |
| CommandRecoveryLocker | Acquire and validate recovery locks |
| CommandRecoveryTransaction | Recover an expired execution lease |
| PendingCommandExpirationTransaction | Expire overdue pending commands |
| CommandRecoveryEngine | Coordinate bounded recovery cycles |
| CommandRecoveryScheduler | Trigger autonomous recovery cycles |
| CommandRecoveryProperties | Configure recovery processing |
| CommandRecoveryCycleResult | Represent recovery cycle statistics |

### Execution lease recovery

An execution lease becomes expired when the authoritative
Control Plane time reaches or exceeds its expiration timestamp.

The recovery transaction acquires database locks in the following
order:

1. Node.
2. Command.
3. Command attempt.

After acquiring the locks, the transaction revalidates ownership,
current state, attempt identity and lease expiration.

The expired attempt transitions to LEASE_EXPIRED.

The associated command transitions through RECONCILING.

The retry scheduling policy then determines the final committed
command state:

- PENDING when an automatic retry is safe and permitted.
- FAILED when the retry budget is exhausted.
- FAILED when the next retry cannot occur before the command deadline.
- RECONCILING when automatic execution retry is unsafe.

Attempt expiration and the resulting command transition are committed
atomically within one transaction.

### Retry policy

The first retry delay is two seconds.

Subsequent retry delays increase exponentially using a multiplier
of two, capped at sixty seconds.

The retry delay is measured from the actual recovery timestamp.

A retry is permitted only when:

- The command type is classified as safe to retry.
- The command has remaining execution attempts.
- The calculated retry timestamp is strictly before command expiration.
- All command lifecycle invariants remain satisfied.

NO_OP is currently the only supported automatic retry-safe command.

An explicitly accepted FAILED execution result remains terminal.
Automatic recovery does not retry definitive execution failures.

### Autonomous recovery scheduler

The recovery scheduler uses a dedicated single-threaded
ThreadPoolTaskScheduler.

Default configuration:

| Property | Default |
|---|---:|
| enabled | true |
| interval-ms | 5000 |
| initial-delay-ms | 5000 |
| batch-size | 100 |
| max-batches-per-cycle | 10 |

The configuration prefix is cloudforge.command.recovery.

Expired execution leases and overdue pending commands are scanned
independently using deterministic deadline and UUID ordering.

Each scan retains its cutoff and pagination cursor across bounded
cycles until the scan is complete.

Recovery cursors are held in memory. They may be reconstructed
after a Control Plane restart.

Individual recovery operations execute in independent transactions.

Candidate discovery or processing failures are isolated and recorded
without unnecessarily terminating the remaining recovery work.

### Concurrency and consistency

Recovery, command claiming and result processing use compatible
database lock ordering.

Candidate discovery does not establish ownership of a command.

The recovery transaction must revalidate the candidate after
acquiring its database locks.

Duplicate recovery attempts cannot create additional execution
attempts for the same expired lease.

A replacement attempt is allocated only through normal command
claiming after the retry becomes eligible.

### Architectural limitations

- Exactly-once remote execution is not guaranteed.
- External side effects require command-specific idempotency.
- Unsafe execution outcomes require reconciliation.
- Automatic retry jitter is not implemented.
- Recovery batch limits bound candidate processing, not total
  wall-clock execution time.
- Recovery pagination cursors are not durable.
- Distributed scheduler leader election is not implemented.
- Production-scale recovery throughput remains unverified.


## D2.11 - Agent Disconnection and Recovery Architecture

### Architectural scope

D2.11 validates the interaction between existing Agent identity
persistence, heartbeat processing, command execution, transactional
result reporting and autonomous command recovery.

No production runtime components or database schema changes are
introduced by this verification milestone.

### Recovery responsibilities

| Component | Responsibility |
|---|---|
| Node Agent | Execute authorized commands and report results |
| AgentRuntimeSupervisor | Coordinate runtime workers and terminate after unrecoverable worker failures |
| Persistent Agent identity | Preserve node credentials across process restarts |
| Heartbeat sequence store | Preserve heartbeat sequence continuity |
| Control Plane | Own authoritative command and attempt lifecycle state |
| Recovery scheduler | Discover and recover eligible expired execution leases |
| PostgreSQL | Preserve durable command, attempt and node state |

### Offline command recovery

1. An enrolled Agent terminates unexpectedly.
2. The Control Plane accepts an eligible command for the node.
3. The command remains PENDING while no Agent claims it.
4. No execution attempt is consumed during the unclaimed period.
5. A replacement Agent process starts using the same persisted
   Agent directory.
6. Authenticated heartbeat processing resumes.
7. Normal claim eligibility permits the pending command to be
   allocated and executed.

Previously committed commands remain unchanged.

### Outstanding execution recovery

An Agent may terminate after executing a command but before its
result reaches the Control Plane.

The durable execution attempt remains outstanding until its
execution lease expires.

The autonomous recovery scheduler:

1. Discovers the expired execution lease.
2. Acquires the required transactional locks.
3. Revalidates execution ownership and lifecycle state.
4. Marks the abandoned attempt as LEASE_EXPIRED.
5. Evaluates command retry safety, attempt budget and expiration.
6. Schedules a bounded retry when permitted.

A restarted Agent may subsequently claim the logical command
under a new execution attempt.

The abandoned execution attempt remains part of the durable
execution history.

### Committed result acknowledgement loss

A successful result transaction may commit before its HTTP
response reaches the Agent.

The Agent cannot infer the transaction outcome from a transport
failure alone.

The Agent does not execute the command again. Since D3.08 it
submits the same result again until the lease ends, and the
Control Plane answers with the stored acknowledgement. See
ADR-173.

The committed SUCCEEDED command and its successful attempt remain
authoritative.

The recovery scheduler must not reopen the completed command
after the original execution lease deadline.

The Agent continues to send heartbeats and to execute
subsequent eligible commands.

### Communication interruption policy

Transient heartbeat communication failures use the existing
bounded heartbeat retry policy.

An uncertain command allocation is never executed. The Agent
polls again after a delay of 2 to 30 seconds, and the abandoned
allocation is recovered after its lease. An uncertain result
submission is repeated until the lease ends.

The Control Plane remains responsible for authorized command
recovery based on durable lifecycle state.

### Deterministic end-to-end fault injection

The verification infrastructure includes:

- AgentProcessHarness.
- CommandE2eTestSupport.
- AgentFaultInjectionProxy.
- AgentFaultInjectionProxyTest.
- CommandExecutionE2eTest.

AgentProcessHarness launches the packaged Node Agent executable,
supports forced process termination and creates replacement
process fixtures using the original persisted Agent directory.

AgentFaultInjectionProxy operates exclusively within test
infrastructure using an isolated loopback HTTP server.

Two explicit fault modes are supported:

- HOLD_BEFORE_FORWARDING.
- HOLD_AFTER_UPSTREAM_SUCCESS.

The first mode prevents the selected result request from reaching
the Control Plane.

The second mode forwards the result request and intercepts its
successful upstream response before delivery to the Agent.

The interception opportunity applies to the first matching result
request. Subsequent requests are forwarded normally.

CountDownLatch synchronization establishes deterministic fault
injection boundaries without introducing production testing hooks.

Database observations independently verify durable result state.

### Verification boundaries

The complete distributed E2E suite contains twenty-eight
tests: twenty command tests, since D3.11 five workload tests
and, since D4.11, three gateway tests with real workloads.

Seven independent proxy tests verify HTTP forwarding,
interception, concurrent heartbeat traffic and cleanup.

The real outstanding-command recovery and acknowledgement-loss
scenarios each passed four consecutive targeted executions.

The implemented tests demonstrate recovery for NO_OP under the
specified failure conditions.

They do not establish exactly-once execution, automatic process
restart, arbitrary workload reconciliation or complete
Control Plane outage recovery.

## D7.04 - Release Deployment

    Docker host
    |-- Compose project cloudforge-release, host network, 127.0.0.1 only
    |   |-- postgres:17          127.0.0.1:5435   volume platform_data
    |   |-- control-plane        127.0.0.1:8080   -> postgres
    |   |-- gateway              127.0.0.1:8090   -> control-plane routes, workloads
    |   |-- message-broker       127.0.0.1:8091   volume broker_data
    |   |-- managed-postgres     127.0.0.1:5436   profile managed
    |-- Node Agent jar           -> control-plane, Docker Engine
    |-- workload containers      created by the Agent, 127.0.0.1:HOST_PORT

The services share the host network so that the Agent reaches the
Control Plane and the gateway reaches workloads on loopback addresses
exactly as in development; each listens on 127.0.0.1 only. Start order
follows health: PostgreSQL, then the Control Plane, then the gateway;
the broker depends on nothing. The images hold only a Java 21 runtime
and the jar, run as user 10001 and take every setting from the
environment. The Agent stays outside the stack because it needs the
Docker Engine of its host; giving a container the Docker socket would
hand it the host.

## D7.06 - Failure and Recovery Verification

scripts/verify-faults.sh injects faults into a running release stack
and checks the recovery paths that the earlier days built, now across
the real processes and containers:

- Node failure: heartbeats stop, the health monitor marks the node
  SUSPECT and then UNREACHABLE and sets reconciliation required. Work
  for the node waits as PENDING commands. The restarted Agent reports
  its inventory, the Control Plane matches it with the expected
  workloads and the pending commands are claimed and executed once.
- Lease recovery and stale results: a command whose lease ends is
  recovered and retried, and a result with an old lease token is
  refused. A release-level kill cannot be timed into the short window
  between claim and result, so these paths stay covered by
  CommandExecutionE2eTest (forced termination, acknowledgement loss),
  CommandAutonomousRecoveryIntegrationTest and
  CommandRecoveryDatabaseIntegrationTest.
- Container failure: the next status report records ABSENT or EXITED;
  the desired state does not change by itself, and the operator stops
  or restarts the deployment.
- Control Plane restart: all state is in PostgreSQL; the gateway keeps
  the last route table while polls fail. Placement and operations
  require a heartbeat within the suspect timeout, not only the stored
  READY status, so after a long outage they wait for the Agent's next
  heartbeat; the harness waits for the same condition.
- Gateway health: three failed probes of the only backend give
  503 NO_HEALTHY_BACKEND.
- Broker restart: the scan at start truncates an incomplete record at
  the end of a partition log; a damaged complete record would instead
  quarantine the partition (RecoveryFaultFixturesTest).
- Provisioning: the worker checks the managed server before each
  cycle and spends no attempt while it cannot be used; failed steps
  are retried with growing delays up to the attempt limit, and a
  FAILED database can be deleted, which removes what its attempts
  created.

## D7.07 - Concurrency Control and Security Boundaries

scripts/verify-concurrency.sh drives the release stack with requests
held at a barrier and released together, and checks the invariants
that the locks below protect:

- Placement: a deployment locks the application row, then the node
  row (SELECT ... FOR UPDATE), and only then reads the reservations,
  so two placements on one node are serialized and the free capacity
  they see is current. A reservation change refuses to run without
  the node lock. Without that lock the CPU race reserved 7 of 8
  requests on capacity for two.
- Idempotency: the key is looked up under the application lock, so a
  repeated key returns the first deployment instead of creating one.
  A request that finds no suitable node looks the key up once more
  before refusing, because an equal request may have created the
  deployment after the first lookup and taken the capacity or port.
- Lifecycle: stop and restart lock the node and the workload and
  refuse while the latest command is still active, so one operation
  runs at a time.
- Limits: project tokens and managed databases lock the project row
  (FOR NO KEY UPDATE) before counting, so concurrent requests cannot
  pass a limit together. The lock does not block new rows that refer
  to the project.
- Commands: claims take the oldest eligible command with FOR UPDATE
  SKIP LOCKED; every attempt carries a lease token, and a result with
  the token of an older attempt is refused, which fences a stale
  Agent.
- Broker: appends to a partition hold its append lock, so the
  records of one request stay together; a commit lower than the
  committed offset is refused.
- Gateway: the rate limit is charged to the TCP peer unless the peer
  is a configured trusted proxy; routes are replaced as a whole, and
  a request cannot name another destination or leave its route.

## D7.08 - Performance Characteristics

scripts/benchmark-release.sh measured the release stack; see D7.08 in
BENCHMARKS.md. Three properties of the design set its times:

- Commands are pulled. An idle Agent polls every 2 s, so a command
  waits up to 2 s for its claim; the benchmark measured just below
  2 s, the upper bound, because each request followed the previous
  result.
- Reconciliation reads Docker one container at a time. The inventory
  is built from docker container ls and one docker container inspect
  per container of the node, and the Agent starts the inventory only
  after the listing, so the time to reconcile after a restart grows
  with the containers the node keeps, including stopped ones.
- Durability is chosen by the broker's sync policy. With sync always
  each publish and commit waits for its fsync, which bounds single
  record publishes; batches share one fsync.

## D7.09 - Build and Verification Pipeline

One GitHub Actions job builds and verifies every revision of a feature
branch, a pull request to main and main itself, on Ubuntu 24.04 with
read-only access to the repository:

    checkout -> ./mvnw clean verify (unit, integration and PostgreSQL
    tests, JaCoCo) -> dependency and secret scan -> coverage summary
    -> jar checksums and artifact -> distributed E2E -> real Docker
    -> managed databases -> CLI -> release stack -> image delivery
    (D7.10) -> faults -> concurrency and security -> reports

- Supply chain: actions are pinned by commit and the PostgreSQL
  service image by digest; the Maven wrapper checks the SHA-256 of
  the distribution; dependency versions are fixed, without ranges or
  outside snapshots.
- Scan: Trivy reads the POMs offline against the Maven repository of
  the build and fails on secrets and on fixable CRITICAL
  vulnerabilities, apart from the reviewed, expiring exceptions of
  .trivyignore.yaml (ADR-237, ADR-238). The packaged jars are scanned
  inside the release images.
- Reproducibility: a fixed output timestamp, Maven in UTC and the
  default umask give byte-identical jars from clean checkouts, so a
  checksum recorded in CI identifies the same jar wherever it is
  rebuilt.
- Any failing step fails the job: no step may continue on error or is
  retried. The findings listing runs also after a failed scan, and
  the reports are uploaded after any failure.

## D7.10 - Image Delivery

The delivery workflow publishes the release images; it never deploys
them and never runs for pull requests (ADR-236, ADR-239):

    run on main -> jars of the successful CI run of the commit
    (SHA-256 checked) -> three images, labelled with version and
    commit -> image scans -> push sha-<commit>, digests recorded
    -> fresh runner: pull by digest -> release stack verification

    tag v<version> on main -> checks (version, main, CI run)
    -> version tag copied onto the candidate digests -> fresh runner:
    pull by digest -> release stack verification

- Provenance: an image carries the commit and the version as labels,
  its jar is the one CI tested, identified by its checksum, and its
  digest is recorded in the job summary and an artifact kept 90 days.
- Immutability: a candidate is never replaced, and a version tag that
  names other images is never moved.
- Permissions: the workflow reads the repository; only the candidate
  and tag jobs may write packages, with the job token; the smoke jobs
  read them.
- Tested before trusted: scripts/release-images.sh holds the steps,
  and scripts/verify-delivery.sh runs it in CI against a registry on
  127.0.0.1, with the release stack verification of the pulled images.
- Rollback: start the previous images by digest with the release
  Compose file; a schema change since then needs the backup of the
  platform database taken before the upgrade.

## D8.01 - Dashboard Read API

The web dashboard of Day 08 reads the Control Plane only; it changes
state through the existing deployment, token and database endpoints.
Seven read endpoints, all behind the operator token (ADR-241):

    GET /api/v1/overview             -> OverviewService: counts,
                                        capacity, commands per day,
                                        alerts derived on request
    GET /api/v1/nodes[/{id}]         -> NodeQueryService (ADR-055)
    GET /api/v1/nodes/{id}/metrics   -> NodeMetricQueryService
    GET /api/v1/deployments          -> DeploymentReadService ->
                                        DeploymentQueryService per row
    GET /api/v1/deployments/{id}/activity -> releases, commands and
                                        workload events merged
    GET /api/v1/projects             -> ProjectReadService

- Each reads with plain SQL in one read-only transaction; nothing is
  cached and nothing is stored for the dashboard.
- Lists page by a key and read one more row to know whether a page
  follows; every parameter has a range.
- Alerts are computed from nodes, workloads, commands and managed
  databases at each request, so they have no history and disappear
  with their cause. The observed state of a workload comes only from
  the Agent's reports, so a start that succeeded waits two minutes for
  a report before it can become an alert.
- The overview package is new; the node, deployment and project reads
  sit next to the writes of their domain.

## D8.02 and D8.03 - Dashboard Project, Shell and Sign-In

The web dashboard is a single-page application in frontend/, built by
Vite into static files (ADR-242):

    browser --- same origin --> page files (Vite in development,
                                nginx in the release, D8.08)
            \-- /api/... -----> Control Plane on 127.0.0.1:8080,
                                Authorization: Bearer <operator token>

- main.tsx: Cloudscape global styles in dark mode, then
  SessionProvider > BrowserRouter > App.
- session: the operator token and the reason of the last sign-out in
  React state only; signIn and signOut. Nothing is written to browser
  storage, cookies or the address.
- api/client: one fetch wrapper; the token only in the Authorization
  header, cache no-store, credentials omit; error answers become
  ApiError with the status, code and message of the Control Plane, a
  failed connection NETWORK_ERROR.
- api/useApiGet: reads a path, reads again on request, and ends the
  session on 401 with the reason shown on the sign-in page.
- SignIn: checks the token with GET /api/v1/overview?days=1, an
  operator-only read, before it is kept.
- layout/Shell: the console frame of every page: top bar with the
  product name and sign out, side navigation, breadcrumbs.
- Tests run in jsdom against a fake fetch that answers like the
  Control Plane and records every request, so they assert the header,
  the paths and that the token appears nowhere else.

## D8.04 - Dashboard Page

    Dashboard --useApiGet--> GET /api/v1/health
              --useApiGet--> GET /api/v1/overview?days=7|14|30
              --useApiGetAll-> GET /api/v1/nodes/{id}/metrics?minutes=60|360|1440
                               for the first five nodes of the capacity list

- useRefresh: a counter that grows every 60 seconds, the sampling
  interval of the Agents, and on Refresh; every read of the page reads
  again when it changes.
- series.ts turns the answers into chart series: every UTC day of the
  window for each command type in a fixed order, one CPU line per
  node. The charts are Cloudscape bar and line charts, each with a
  table view of the same numbers.
- The overview already caps alerts at 50 and names the total; the page
  shows that count.

## D8.05 - Node Pages

    /nodes       Nodes      --> GET /api/v1/nodes?page&size=20[&status]
    /nodes/{id}  NodeDetail --> GET /api/v1/nodes/{id}
                            --> GET /api/v1/nodes/{id}/metrics?minutes

- Page and status filter live in the address, so a reload or a link
  shows the same view. A 400 or 404 for the node is shown as not found.
- components/NodeStatus pairs each status with an icon and its word;
  components/RouterLink makes Cloudscape links navigate inside the
  page. The side navigation marks the section of the path.

## D8.06 - Deployments and Application Page

    /deployments        Deployments      --> GET /api/v1/deployments?[project]&before&limit
    /deployments/new    NewDeployment    --> POST /api/v1/deployments
    /deployments/{id}   DeploymentDetail --> GET /api/v1/deployments/{id}
                                         --> GET /api/v1/deployments/{id}/activity
                                         --> GET /api/v1/nodes/{nodeId}[/metrics]
                                         --> POST .../{id}/stop | restart

- api/client apiSend sends the Idempotency-Key header and accepts 204;
  useApiAction runs one change at a time and ends the session on 401.
- One key per intended change: DeploymentForm keeps the key while the
  content stays the same, the operations keep theirs until they
  succeed, so a retry after a lost answer is the same change.
- DeploymentStatus derives the status shown from the desired state,
  the last operation and the observed state (ADR-241).

## D8.07 - Projects, Databases, Tokens and Audit

    /projects                 Projects      --> GET /api/v1/projects?after&limit
    /projects/{p}/access      ProjectAccess --> GET|POST|DELETE /api/v1/projects/{p}/tokens
    /databases?project=       Databases     --> GET /api/v1/provisioning/storage
                                            --> GET|POST|DELETE /api/v1/projects/{p}/databases
    /audit?project=           Audit         --> GET /api/v1/audit/events

- The project endpoints accept the operator token (ADR-219), so the
  Control Plane is unchanged.
- useCursorPages keeps the keys of the pages seen of a list that the
  Control Plane pages by key; CursorPagination shows it. The project,
  database, audit and deployment lists use it.
- An issued token lives only in the state of its dialog.

## D8.08 - Dashboard Image and Release Stack

The release stack gains the dashboard as a Compose profile (ADR-243):

    browser -> 127.0.0.1:8070 dashboard (nginx, user 101, read-only)
                 /            -> index.html, no-cache
                 /assets/...  -> hashed files, cached a year, gzip
                 /api/v1/agents, /gateway, /monitoring -> 404
                 /api/...     -> 127.0.0.1:CLOUDFORGE_SERVER_PORT

- frontend/Dockerfile: nginxinc/nginx-unprivileged 1.30.6-alpine by
  digest with nginx 1.30.9 from nginx.org, signed with the key of the
  base image, and the Alpine updates; the security headers and the server template
  of frontend/nginx/, the files of dist/; the image entrypoint fills in
  the address, the port and the Control Plane address.
- Delivery: CI uploads frontend/dist with dashboard-checksums.txt as
  cloudforge-dashboard; release-images.sh jars downloads and checks
  it, build makes the fourth image from frontend/, and publish, tag
  and smoke handle it like the others; cd.yml scans it.
- verify-release.sh builds or pulls it, starts it with the stack and
  checks the image, the pages, the headers, the proxy, the refused
  paths, the loopback listener and its stop; verify-delivery.sh adds
  it to the registry steps and tests the checksum check of the
  download.

## D8.09 - Browser End-to-End Tests

verify-release.sh tests the dashboard of the stack it starts in a real
browser (ADR-244):

    verify-release.sh: stack, node, deployment, managed database
      -> section 10b: docker run playwright (Chromium, by digest)
           --network host, --user of the script, --cap-drop ALL
           /work   = frontend (read-only: e2e/, node_modules/)
           /output = screenshots
           env: CLOUDFORGE_E2E_URL, _NODE, token from a 600 file
      -> 8 tests, each failing on a CSP violation, a page error or a
         console error; 7 screenshots; no token in any output

- frontend/e2e/dashboard.spec.ts and playwright.config.ts: one worker,
  no retry, the address, node and token only from the environment.
- CI keeps the screenshots as cloudforge-dashboard-browser; the smoke
  jobs of the delivery workflow install the tests with npm ci first.

## D8.10 - Release 1.1.0

Release 1.1.0 is release 1.0.0 with the web dashboard: the read API of
D8.01, the pages of D8.02 to D8.07, the dashboard image under the
Compose profile dashboard (ADR-243) and its browser tests in the
release check (ADR-244). The Control Plane, the Agent, the gateway and
the broker keep their API and data; migrations stay V1 to V8.

The dashboard loads each page on first use:

    index.html -> index (sign-in, shell frame)  + react (React, router)
                                                + session (Cloudscape)
    first visit of a page -> that page and the components it uses

The release follows the process of 1.0.0: the delivery workflow builds
the four images from the jars and the dashboard of the CI run of the
merge commit, publishes them as candidates, verifies them on a fresh
runner, and the tag v1.1.0 adds the tag 1.1.0 to the same digests.
