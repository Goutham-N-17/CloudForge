
# CloudForge API Contracts

## Current API Baseline

This document describes the Control Plane HTTP interfaces,
internal application service contracts and Node Agent
communication semantics.

The current baseline is the release candidate of Day 07: every
endpoint below is implemented and covered by tests, and the release
examples captured from a running stack are in D7.11 - Release API
Examples at the end. The sections of each day keep the contracts as
they were introduced, with later changes noted where they were made.

## Base URL

Default local development address:

    http://127.0.0.1:8080

The Node Agent supports HTTPS and restricts plaintext
HTTP communication to numeric loopback addresses.

The local development configuration is not intended
for public production exposure.

## Implemented Endpoints

| Method | Endpoint | Purpose |
|---|---|---|
| GET | /api/v1/health | Control Plane responsiveness |
| GET | /actuator/health | Spring Boot application health |
| POST | /api/v1/agents/register | Secure initial node registration |
| POST | /api/v1/agents/{nodeId}/heartbeat | Authenticated node heartbeat |
| POST | /api/v1/agents/{nodeId}/commands/claim | Claim an eligible command |
| POST | /api/v1/agents/{nodeId}/commands/{commandId}/result | Report an execution result |
| POST | /api/v1/agents/{nodeId}/workloads/status | Report workload states |
| POST | /api/v1/agents/{nodeId}/workloads/inventory | Report every container of the node |
| POST | /api/v1/deployments | Deploy a container |
| GET | /api/v1/deployments/{deploymentId} | Read a deployment |
| POST | /api/v1/deployments/{deploymentId}/stop | Stop a deployment |
| POST | /api/v1/deployments/{deploymentId}/restart | Restart a deployment |
| GET | /api/v1/gateway/routes | Routes and backends for the gateway |
| POST | /api/v1/projects/{project}/tokens | Issue a project token |
| GET | /api/v1/projects/{project}/tokens | List the active project tokens |
| DELETE | /api/v1/projects/{project}/tokens/{tokenId} | Revoke a project token |
| POST | /api/v1/projects/{project}/databases | Request a managed database |
| GET | /api/v1/projects/{project}/databases | List the managed databases of a project |
| GET | /api/v1/projects/{project}/databases/{databaseId} | Read a managed database |
| DELETE | /api/v1/projects/{project}/databases/{databaseId} | Delete a managed database, confirmed by name |
| POST | /api/v1/projects/{project}/databases/{databaseId}/credentials | Issue database credentials |
| GET | /api/v1/projects/{project}/storage | Storage of a project |
| GET | /api/v1/provisioning/storage | Storage of every project |
| GET | /api/v1/provisioning/reconciliation | Managed databases against the managed server |
| GET | /api/v1/monitoring/metrics | Operational metrics, Prometheus text format |
| GET | /api/v1/audit/events | Audit events |

The twenty-five application-defined endpoints are implemented
across thirteen production REST controllers.

Spring Boot Actuator provides its health endpoint
separately from these application controllers.

### Production Controller Inventory

| Controller | Responsibility |
|---|---|
| HealthController | Basic Control Plane health |
| AgentController | Node registration and heartbeat processing |
| CommandClaimController | Atomic command allocation |
| CommandResultController | Execution result reporting |
| DeploymentController | Deployment requests of operators |
| WorkloadStatusController | Workload status reports and inventories of Agents |
| GatewayRouteController | Read API of the gateway |
| ProjectTokenController | Project tokens |
| ManagedDatabaseController | Managed databases and their credentials |
| ManagedStorageController | Storage of projects and of the managed server |
| ManagedReconciliationController | Comparison of managed databases with the managed server |
| MonitoringController | Operational metrics |
| AuditController | Audit events |

### GET /api/v1/health

Purpose: Verify basic Control Plane responsiveness.

Authentication: Not required.

Success status: HTTP 200 OK.

Illustrative response:

```json
{
    "service": "CloudForge Control Plane",
    "status": "UP",
    "version": "1.0.0",
    "timestamp": "2026-12-14T08:57:43.880116171Z"
}
```

The version is the version of the build, read from
META-INF/build-info.properties that Maven writes into the
jar; a build without it reports "unknown".

This endpoint reports basic application responsiveness
and must not be interpreted as comprehensive dependency
or workload readiness verification.

### GET /actuator/health

Purpose: Spring Boot application health monitoring.

Authentication: Not required in the documented local
development configuration.

Illustrative healthy response:

```json
{
    "status": "UP"
}
```

The response depends on the configured health indicators
and current application dependency state.

## Authentication and Authorization

| Operation | Authentication requirement |
|---|---|
| Initial node registration | Valid single-use enrollment token |
| Heartbeat processing | Active node bearer credential |
| Command claiming | Active node bearer credential |
| Execution result reporting | Active node bearer credential and execution lease validation |
| Deployment requests | Operator token |

Authenticated Agent requests use the following header:

    Authorization: Bearer <node-credential>

Authentication and authorization remain separate concerns.

A valid credential does not automatically authorize
operations against another node or an ineligible
command execution attempt.

The Control Plane validates the applicable node identity,
registration epoch, lifecycle state, command ownership
and execution-attempt requirements.

## Agent Communication Semantics

### Initial Registration

Initial registration uses a securely generated,
time-limited enrollment token.

Successful enrollment establishes a persistent node
identity and issues its authentication credential.

The enrollment token is consumed transactionally.

The Agent persists its identity in its local protected
runtime directory.

An Agent with a valid existing identity does not require
another enrollment token during normal restart.

### Authenticated Heartbeats

Heartbeats communicate runtime resource observations
and node liveness information.

The Control Plane validates authentication,
registration epoch and heartbeat sequence information.

Accepted heartbeats update authoritative node state.

Duplicate and stale heartbeat sequences are rejected
according to the existing heartbeat contract.

The Agent starts command polling only after its initial
readiness requirements are satisfied.

### Command Claiming

The Agent polls the Control Plane for eligible commands.

A successful allocation establishes a durable
execution attempt and execution lease.

Command claiming remains subject to authentication,
node readiness, scheduling eligibility, command state,
availability and expiration requirements.

The Agent must not execute an assignment that has not
been successfully received and validated.

### Command Result Reporting

The Agent reports command execution outcomes using
the existing authenticated result submission contract.

Result acceptance validates command ownership,
registration epoch, execution-attempt identity,
lease token and applicable lifecycle requirements.

Expired or superseded attempts must not complete
a newer execution attempt.

Previously committed, authorized and matching result
replays retain their defined acknowledgement behavior.

Implemented command types: NO_OP, WORKLOAD_START,
WORKLOAD_STOP and WORKLOAD_RESTART.

### Communication Failure and Recovery

A transport failure does not prove whether a Control
Plane database transaction committed.

The Agent never executes an allocation it did not receive.
It submits a result again until the lease ends and never
executes a command again for this purpose.

The Control Plane manages recovery using durable command
state, execution leases, command expiration and bounded
retry policy.

Automatic execution retry applies only when the existing
retry eligibility requirements are satisfied.

Exactly-once external side effects are not guaranteed.

## API Error Handling

The Control Plane uses centralized HTTP exception handling.

Relevant production components include:

- GlobalExceptionHandler.
- ApiErrorResponse.
- BearerCredentialExtractor.
- AuthenticationException.
- NodeAccessDeniedException.

Common rejection categories include:

| HTTP status | General meaning |
|---|---|
| 400 Bad Request | Invalid request structure or input |
| 401 Unauthorized | Missing or invalid authentication |
| 403 Forbidden | Authenticated but unauthorized operation |
| 409 Conflict | Conflicting lifecycle or request state |

These categories summarize the existing API behavior.

Endpoint-specific status mappings, error codes,
response headers and error response fields remain
defined in the detailed contracts below.

This summary does not replace those contracts.

## Internal Services and Operator Interfaces

The following capabilities are implemented through
internal Java services or trusted local operator
interfaces rather than exposed public management APIs:

- Enrollment token issuance and revocation.
- Node credential issuance, rotation and revocation.
- Internal administrative node queries.
- Transactional command creation.

The trusted enrollment operator command is documented
in the Local Operator Enrollment Command section.

Node Agents must communicate through the supported
Control Plane HTTP interfaces and must not directly
access PostgreSQL.

## Planned HTTP Interfaces

The following administrative HTTP interfaces are not
exposed by the current application controller inventory:

| Method | Endpoint | Intended purpose |
|---|---|---|
| GET | /api/v1/nodes | List registered nodes |
| GET | /api/v1/nodes/{nodeId} | Retrieve node information |

Public management APIs for command creation,
credential administration and workload reporting
remain future development work.

Their final endpoint paths, authorization requirements
and request schemas must be established before
implementation.

The gateway process has its own HTTP contract, described in
D4.01 - Gateway HTTP Contract.

The message broker process has its own HTTP contract, described
in D5.01 - Broker HTTP Contract.

## Verification Baseline

| Verification | Result |
|---|---:|
| Maven clean verify, D7.12 gates on 2026-12-29 | 11109 run, 11024 passed |
| Test suites | 375 |
| Skipped during clean verify | 85, each run by its own gate: managed databases 27, E2E 28, Docker 28, benchmarks 2 |
| Distributed E2E tests | 28/28 |
| Real Docker runtime tests | 28/28 on Docker 29.10.0 and on 29.4.1 |
| Managed database tests | 27/27 |
| Failures | 0 |
| Errors | 0 |

The regression includes application service,
HTTP integration, database concurrency and real
distributed command execution tests.

The total test count is project-wide and must not
be interpreted as the number of API-specific tests.

Detailed verification evidence and limitations are
recorded in [BENCHMARKS.md](BENCHMARKS.md).

---

**Historical and detailed API contracts**

The following sections preserve the detailed service
contracts, HTTP request and response definitions,
error mappings and chronological implementation history.

Statements describing pending HTTP integration or planned
functionality refer to their respective development
checkpoints where superseded by later sections.

The detailed implemented contracts remain authoritative
for endpoint-specific behavior.

## Internal Enrollment Token Service Contracts

These are Java application service contracts, not implemented
HTTP endpoints.

### issueToken

Signature:

    IssuedEnrollmentToken issueToken(
        String description,
        Duration lifetime
    )

A null lifetime selects the configured default lifetime.

A null or blank description is normalized to null.
Nonblank descriptions are stripped and limited to 255 characters.

Returns the token UUID, raw token, creation time and expiry time.

Only the token hash is persisted in the token_hash column.
The raw token must not be logged or exposed through ordinary
diagnostic responses.

Transaction propagation: REQUIRED.

### lockUsableToken

Signature:

    EnrollmentToken lockUsableToken(String rawToken)

Validates canonical secret formatting, hashes the supplied value,
acquires a pessimistic write lock and refreshes the managed entity.

Rejects unknown, malformed, expired, consumed, revoked and
future-dated tokens.

Transaction propagation: MANDATORY.

### consumeLockedToken

Signature:

    void consumeLockedToken(
        EnrollmentToken token,
        Node node
    )

Requires an active transaction, a managed token with a
pessimistic write lock and a managed persistent node.

Revalidates token usability and persists the node association
and consumption timestamp.

Transaction propagation: MANDATORY.

### revokeToken

Signature:

    void revokeToken(UUID tokenId)

Revokes an existing unused token. Expired unused tokens are
eligible for revocation.

Repeated revocation is idempotent.
Revocation of a consumed token is rejected.

Transaction propagation: REQUIRED.

### Enrollment failure handling

Internal exception reasons include:

- INVALID_TOKEN
- TOKEN_EXPIRED
- TOKEN_CONSUMED
- TOKEN_REVOKED
- INVALID_LIFETIME
- INVALID_DESCRIPTION
- REVOCATION_NOT_ALLOWED
- TOKEN_NOT_FOUND

Public registration error responses must not disclose token
lifecycle information unnecessarily.

HTTP status mapping and administrative authorization are
not implemented at this checkpoint.

## Node Credential Service Contracts

The following internal service operations are implemented:

| Operation | Transaction propagation | Result |
|---|---|---|
| issueInitialCredential(Node) | MANDATORY | IssuedNodeCredential |
| rotateCredential(UUID) | REQUIRED | IssuedNodeCredential |
| revokeCredential(UUID, String) | REQUIRED | void |

### IssuedNodeCredential

| Field | Type |
|---|---|
| credentialId | UUID |
| nodeId | UUID |
| rawCredential | String |
| createdAt | Instant |

Raw credentials must not be logged or persisted. The DTO's toString implementation redacts the raw credential, but its accessor and serialization still expose the value intentionally.

### Credential lifecycle failure reasons

- NODE_NOT_FOUND
- NODE_NOT_ELIGIBLE
- ACTIVE_CREDENTIAL_EXISTS
- ACTIVE_CREDENTIAL_NOT_FOUND
- INVALID_REVOCATION_REASON
- INVALID_CREDENTIAL_TIMESTAMP

CredentialConflictException provides predefined safe messages and structured failure reasons.

These are internal service contracts. Public administrative credential management endpoints have not yet been exposed.


## Node Authentication Service Contract

### Java service operation

AuthenticatedNode authenticate(
    UUID requestedNodeId,
    String rawCredential
);

### Inputs

requestedNodeId:

- Required UUID.
- Identifies the requested Node Agent.
- Must match the credential's associated node.

rawCredential:

- Required opaque credential.
- Generated from 32 cryptographically secure random bytes.
- Encoded using canonical Base64 URL-safe encoding.
- Exactly 43 characters without padding.
- Never included in the authenticated identity response.

### Successful response

AuthenticatedNode is an immutable Java record containing:

| Field | Type |
|---|---|
| nodeId | UUID |
| credentialId | UUID |
| status | NodeStatus |
| registrationEpoch | long |

Registration epoch must be positive.

The identity does not contain raw credentials,
credential hashes or managed persistence entities.

### Authentication failures

AuthenticationException internal reasons:

- MISSING_CREDENTIAL
- MALFORMED_CREDENTIAL
- INVALID_CREDENTIAL

Safe message:

Node authentication failed

Planned HTTP mapping: 401 Unauthorized.

Unknown and revoked credentials use the same internal
INVALID_CREDENTIAL reason.

### Authorization failures

NodeAccessDeniedException internal reasons:

- NODE_MISMATCH
- NODE_DISABLED
- NODE_REMOVED

Safe message:

Node access denied

Planned HTTP mapping: 403 Forbidden.

Internal failure reasons must not be exposed unnecessarily
in public HTTP responses.

### Usage timestamp behavior

Successful authentication may conditionally update the
credential's last_used_at timestamp.

The default minimum update interval is 60 seconds.

Failed authentication and denied access do not record
credential usage.

Usage changes participate in the active transaction.

### Integration status

The Java service contract is implemented and tested.

Bearer credential extraction, HTTP exception mapping,
protected endpoint integration and authorization consistency
for state-changing requests remain pending.


## Standard API Error Response

Content-Type: application/json

Example:

{
    "timestamp": "2026-11-30T08:00:00Z",
    "status": 401,
    "code": "AUTHENTICATION_FAILED",
    "message": "Node authentication failed",
    "path": "/api/v1/agents/{nodeId}/heartbeat"
}

### Field definitions

| Field | Type | Description |
|---|---|---|
| timestamp | Instant | UTC error timestamp |
| status | int | HTTP error status, 400 through 599 |
| code | String | Stable machine-readable error identifier |
| message | String | Safe public error description |
| path | String | Server-defined route template or "/" |

Error codes contain uppercase ASCII letters, digits and
underscores, begin with an uppercase letter and have a
maximum length of 64 characters.

### Error mappings

| HTTP status | Error code |
|---:|---|
| 400 | INVALID_REQUEST |
| 400 | VALIDATION_FAILED |
| 401 | AUTHENTICATION_FAILED |
| 401 | INVALID_ENROLLMENT_TOKEN |
| 403 | ACCESS_DENIED |
| 404 | RESOURCE_NOT_FOUND |
| 405 | METHOD_NOT_ALLOWED |
| 406 | NOT_ACCEPTABLE, when a JSON body is possible |
| 409 | RESOURCE_CONFLICT |
| 409 | CREDENTIAL_CONFLICT |
| 413 | PAYLOAD_TOO_LARGE |
| 415 | UNSUPPORTED_MEDIA_TYPE |
| 429 | TOO_MANY_REQUESTS |
| 500 | INTERNAL_ERROR |

Other framework error statuses may use REQUEST_FAILED or
INTERNAL_ERROR according to their status category.

### Response headers

- Cache-Control: no-store for handled errors.
- WWW-Authenticate: Bearer for node authentication failures.
- WWW-Authenticate: CloudForgeEnrollment for unavailable
  enrollment tokens.
- Allow for unsupported HTTP methods where available.
- Supported media types where applicable.

### HTTP 406 exception

Content negotiation failures handled by
HttpMediaTypeNotAcceptableException return:

- HTTP status 406.
- Empty response body.
- Cache-Control: no-store.
- Supported media types in the Accept response header,
  when available.

This is an intentional exception to the five-field JSON
response contract.

Internal exception reasons and sensitive request values
must not be exposed to API clients.


## Node Agent API Contracts

Status: DTO implementation completed.
HTTP controllers and transactional services pending.

### Node Registration

POST /api/v1/agents/register

Request fields:

| Field | Type | Required |
|---|---|---|
| enrollmentToken | String | Yes |
| nodeName | String | Yes |
| hostname | String | Yes |
| platform | String | Yes |
| architecture | String | Yes |
| osVersion | String | No |
| agentVersion | String | Yes |
| cpuCapacityMillicores | Integer | Yes |
| memoryCapacityMib | Long | Yes |
| diskCapacityMib | Long | No |

Successful response: HTTP 201 Created.

Response fields:

- nodeId
- nodeName
- status
- registrationEpoch
- credential
- heartbeatIntervalSeconds
- registeredAt

Initial status: REGISTERING.

Initial registration epoch: 1.

The enrollment token is validated by the enrollment
security service.

Raw node credentials must only be delivered after
successful transaction completion.

Registration responses must use Cache-Control: no-store.


### Node Heartbeat

POST /api/v1/agents/{nodeId}/heartbeat

Authentication:

Authorization: Bearer <node-credential>

Request fields:

| Field | Type | Required |
|---|---|---|
| registrationEpoch | Long | Yes |
| sequence | Long | Yes |
| cpuUsagePercent | Double | Yes |
| memoryUsedMib | Long | Yes |
| diskFreeMib | Long | No |
| runningWorkloads | Integer | Yes |

CPU utilization must be finite and between 0 and 100.

Memory and disk utilization must satisfy registered
resource capacity constraints.

Successful response: HTTP 200 OK.

Response fields:

- nodeId
- registrationEpoch
- acceptedSequence
- status
- reconciliationRequired
- heartbeatIntervalSeconds
- serverTime


### Planned Node Error Codes

| HTTP | Code |
|---|---|
| 400 | INVALID_REQUEST |
| 400 | VALIDATION_FAILED |
| 401 | INVALID_ENROLLMENT_TOKEN |
| 401 | AUTHENTICATION_FAILED |
| 403 | ACCESS_DENIED |
| 409 | NODE_NAME_CONFLICT |
| 409 | REGISTRATION_EPOCH_MISMATCH |
| 409 | STALE_HEARTBEAT |
| 500 | INTERNAL_ERROR |

Node-specific HTTP mappings remain pending.


### Administrative Node Queries

GET /api/v1/nodes
GET /api/v1/nodes/{nodeId}

These endpoints require administrator authentication
and must not be exposed before access control exists.

NodeQueryResponse contains 25 approved fields covering
node identity, capacity, resource utilization, lifecycle,
heartbeat information and scheduling eligibility.

NodePageResponse contains:

- nodes
- page
- size
- totalElements
- totalPages
- hasNext
- hasPrevious

Page numbers are zero-based.


### JSON Validation Policy

- Unknown JSON properties rejected, except properties
  explicitly configured to be ignored.
- Duplicate JSON property names rejected.
- Trailing JSON tokens rejected.
- Numeric strings rejected for numeric request fields.
- Floating-point values rejected for integer fields.
- Nonnumeric CPU values rejected.
- Non-finite CPU values rejected.
- Required null values rejected by Bean Validation.
- Unknown optional resource metrics preserved as null.
- Enrollment tokens excluded from request serialization.


## Node Registration Service Implementation Status

Updated: 2026-12-01

NodeRegistrationService.register(NodeRegistrationRequest)
is implemented and verified at the service layer.

### Implemented behavior

- Registration metadata validation.
- Enrollment token authentication and locking.
- Node name normalization.
- Database-enforced node name uniqueness.
- Initial REGISTERING lifecycle state.
- Registration epoch initialized to 1.
- Heartbeat sequence initialized to 0.
- Workload reconciliation required.
- Atomic enrollment token consumption.
- Initial node credential issuance.
- Configurable heartbeat interval.
- Server-controlled registration timestamp.

### Failure behavior

Invalid metadata:

NodeRegistrationException.INVALID_REQUEST

Duplicate node name:

NodeRegistrationException.NODE_NAME_CONFLICT

Enrollment authentication failures retain the existing
EnrollmentTokenException reasons.

Unexpected persistence errors are not incorrectly
translated into node name conflicts.

A failed registration must not persist a partial node,
consumed token or credential.

### Verification

- Unit tests: 35 passed.
- PostgreSQL integration tests: 12 passed.
- Transaction rollback tests: 7 passed.
- Concurrency tests: 7 passed.

### Pending HTTP implementation

POST /api/v1/agents/register

The registration service is ready for controller
integration.

HTTP status mappings, response headers and complete
HTTP endpoint verification remain pending.


## Bearer Credential Extraction

Updated: 2026-12-01

Status: Implemented at the request extraction layer.

Protected node endpoints accept credentials through:

Authorization: Bearer <credential>

### Header requirements

- Exactly one Authorization header.
- Case-insensitive Bearer scheme.
- Canonical 43-character Base64URL credential.
- Maximum header length of 256 characters.

### Failure classification

Missing or blank Authorization header:

AuthenticationException.Reason.MISSING_CREDENTIAL

Invalid or ambiguous Authorization header:

AuthenticationException.Reason.MALFORMED_CREDENTIAL

Both reasons use the existing authentication error
mapping:

HTTP 401 Unauthorized
Code: AUTHENTICATION_FAILED
WWW-Authenticate: Bearer

Header parsing does not establish node identity.

NodeAuthenticationService remains responsible for
credential verification, ownership and lifecycle checks.

Controller integration remains pending.


## Heartbeat Entity Operations

Updated: 2026-12-01

Status: Implemented at the domain and persistence layers.

### Domain operation

Node.acceptHeartbeat(
    incomingEpoch,
    incomingSequence,
    cpuUsagePercent,
    memoryUsedMib,
    diskFreeMib,
    runningWorkloads,
    receivedAt
)

### Updated fields

- cpuUsagePercent
- memoryUsedMib
- diskFreeMib
- runningWorkloads
- lastHeartbeatSequence
- lastHeartbeatAt
- updatedAt

### Validation failure mappings

| Exception reason | Planned HTTP status | API code |
|---|---:|---|
| INVALID_REQUEST | 400 | VALIDATION_FAILED |
| INVALID_RESOURCE_USAGE | 400 | VALIDATION_FAILED |
| REGISTRATION_EPOCH_MISMATCH | 409 | REGISTRATION_EPOCH_MISMATCH |
| STALE_HEARTBEAT | 409 | STALE_HEARTBEAT |
| NODE_NOT_ELIGIBLE | 403 | ACCESS_DENIED |
| INVALID_TIMESTAMP | 500 | INTERNAL_ERROR |

These HTTP exception mappings remain pending
controller integration.

### Additional behavior

Missing disk measurements replace previous disk
measurements with null.

Unknown disk capacity permits nonnegative disk
measurements without an upper capacity bound.

Heartbeat sequence gaps are permitted.

Rejected heartbeats must not mutate node state.

Heartbeat acceptance does not change node lifecycle
status or complete workload reconciliation.

### Remaining integration

POST /api/v1/agents/{nodeId}/heartbeat

Authentication, transactional locking, historical
metric sampling and HTTP response handling remain
pending service and controller integration.


## Authenticated Heartbeat Service

Updated: 2026-12-01
Status: Service layer implemented and verified.

### Service operation

NodeHeartbeatService.acceptHeartbeat(
    UUID nodeId,
    String rawCredential,
    NodeHeartbeatRequest request
)

### Processing guarantees

- Request validation before database operations.
- Node-level pessimistic write locking.
- Credential authentication and ownership verification.
- Strict registration epoch and sequence validation.
- Latest resource utilization persistence.
- Historical metric sampling when due.
- Atomic transaction rollback on failure.

### Configuration

CLOUDFORGE_NODE_METRICS_SAMPLE_INTERVAL_SECONDS=60

Historical samples are created on the first
heartbeat and at subsequent sampling boundaries.

Every accepted heartbeat updates the latest node
state regardless of historical sampling eligibility.

Rejected heartbeats do not commit credential usage
timestamp changes.

### Response

NodeHeartbeatResponse contains:

- nodeId
- registrationEpoch
- acceptedSequence
- status
- reconciliationRequired
- heartbeatIntervalSeconds
- serverTime

### Pending HTTP integration

POST /api/v1/agents/{nodeId}/heartbeat

REST controller exposure and HTTP exception
mapping remain assigned to D1.10.7.


## Agent HTTP API Implementation

Updated: 2026-12-01.

Status: Controllers implemented and MVC-tested.
End-to-end integration verification pending.

### Registration

POST /api/v1/agents/register

Content-Type: application/json

Success status: 201 Created.
Cache-Control: no-store.

Request: NodeRegistrationRequest.
Response: NodeRegistrationResponse.

The response contains the newly issued opaque
node credential.

### Heartbeat

POST /api/v1/agents/{nodeId}/heartbeat

Authorization: Bearer <node-credential>
Content-Type: application/json

Success status: 200 OK.
Cache-Control: no-store.

Request: NodeHeartbeatRequest.
Response: NodeHeartbeatResponse.

### Domain exception mappings

| Reason | HTTP status | Error code |
|---|---:|---|
| Registration INVALID_REQUEST | 400 | VALIDATION_FAILED |
| NODE_NAME_CONFLICT | 409 | NODE_NAME_CONFLICT |
| Heartbeat INVALID_REQUEST | 400 | VALIDATION_FAILED |
| INVALID_RESOURCE_USAGE | 400 | VALIDATION_FAILED |
| REGISTRATION_EPOCH_MISMATCH | 409 | REGISTRATION_EPOCH_MISMATCH |
| STALE_HEARTBEAT | 409 | STALE_HEARTBEAT |
| NODE_NOT_ELIGIBLE | 403 | ACCESS_DENIED |
| INVALID_TIMESTAMP | 500 | INTERNAL_ERROR |

All errors reuse ApiErrorResponse.

### Internal administrative query contract

NodeQueryService provides:

- getNode(UUID nodeId)
- listNodes()
- listNodes(int page, int size, NodeStatus status)

Default page: 0.
Default size: 20.
Maximum size: 100.

Sorting: createdAt DESC, id ASC.

A null status filter excludes REMOVED nodes.

Explicit REMOVED filtering is supported.

Individual lookup includes removed nodes.

Query exceptions:

- INVALID_NODE_ID
- INVALID_PAGINATION
- NODE_NOT_FOUND

GET /api/v1/nodes and GET /api/v1/nodes/{nodeId}
remain deliberately unexposed pending admin
authentication.

Internal query exceptions do not yet have
dedicated public HTTP mappings.


## Full Application Agent API Verification

Updated: 2026-12-02.

### Registration API

POST /api/v1/agents/register

Verified:

- Successful registration returns HTTP 201.
- Node metadata is persisted.
- Only credential hashes are stored.
- Enrollment tokens are consumed atomically.
- Missing, malformed, unknown, consumed and
  revoked enrollment tokens return HTTP 401.
- Duplicate node names return HTTP 409.
- Rejected duplicate-name requests preserve
  reusable enrollment tokens.
- Invalid request data returns HTTP 400.
- Unknown and duplicate JSON properties are rejected.

### Heartbeat API

POST /api/v1/agents/{nodeId}/heartbeat

Verified:

- Registration-issued credentials authenticate.
- Successful heartbeats return HTTP 200.
- Latest resource utilization is persisted.
- First historical metric is persisted.
- Additional historical metrics respect the
  configured 60-second sampling interval.
- Missing, malformed, unknown and revoked
  credentials return HTTP 401.
- Credential ownership violations return HTTP 403.
- Disabled and removed nodes return HTTP 403.
- Duplicate and stale sequences return HTTP 409.
- Registration epoch mismatches return HTTP 409.
- Invalid resource utilization returns HTTP 400.
- Rejected requests preserve committed state.

### Concurrent requests

Duplicate registrations and heartbeat requests
are rejected consistently under the tested
concurrent execution scenarios.

The highest successfully accepted heartbeat
sequence remains authoritative.

### Database failures

Unexpected database write failures return:

HTTP 500
Error code: INTERNAL_ERROR
Cache-Control: no-store

Public error responses do not expose raw
credentials or injected database failure details.

Failed transactions can be retried when the
underlying failure is removed.

### Verification status

58 new integration tests passed.

Full regression: 1194 tests passed.

Actual HTTP socket communication remains pending.

Administrative node query endpoints and public
enrollment token issuance remain unexposed.


## Local Operator Enrollment Command

Implemented: 2026-12-02.

The command must run in non-web mode.

Example:

java -jar control-plane/target/control-plane-1.0.0.jar --spring.main.web-application-type=none --cloudforge.operator.command=issue-enrollment-token --cloudforge.operator.lifetime-minutes=15

Optional description:

--cloudforge.operator.description

Optional token lifetime:

--cloudforge.operator.lifetime-minutes

Default lifetime: 15 minutes.
Supported policy range: 1 to 60 minutes.

Output contains:

- Token ID.
- Creation timestamp.
- Expiration timestamp.
- Raw enrollment token.

The raw token must not be included in source
control, shared logs or documentation.

The command does not expose an HTTP endpoint.

## Real HTTP Verification

Verified on 2026-12-02.

Control plane address:

http://127.0.0.1:8080

Verified endpoints:

- GET /api/v1/health
- GET /actuator/health
- POST /api/v1/agents/register
- POST /api/v1/agents/{nodeId}/heartbeat

Successful registration and two authenticated
heartbeats were verified against PostgreSQL.

Duplicate heartbeat: HTTP 409.

Missing authentication: HTTP 401.

Successful heartbeat responses use
Cache-Control: no-store.

Administrative query endpoints remain unexposed.

## D1.11 — Node Lifecycle Contract Updates

### POST /api/v1/agents/register

Successful registration continues to return HTTP 201 Created.

Initial node status remains REGISTERING.

The initial registration epoch is 1, and workload inventory reconciliation is required.

### POST /api/v1/agents/{nodeId}/heartbeat

The request schema and bearer credential authentication contract remain unchanged.

Successful heartbeat processing returns HTTP 200 OK.

Example response:

```json
{
  "nodeId": "a8f6824d-0e3e-4b24-a382-6df755a67de5",
  "registrationEpoch": 1,
  "acceptedSequence": 1,
  "status": "READY",
  "reconciliationRequired": true,
  "heartbeatIntervalSeconds": 10,
  "serverTime": "2026-12-02T08:44:44.113539Z"
}
```

### Updated response semantics

An accepted heartbeat transitions REGISTERING, SUSPECT or UNREACHABLE nodes to READY.

READY nodes remain READY.

DRAINING nodes may continue reporting telemetry but retain their administrative lifecycle state.

DISABLED and REMOVED nodes cannot accept authenticated heartbeats.

A successful heartbeat does not establish workload inventory reconciliation.

Recovery following an unreachable timeout requires reconciliation before workload placement.

Existing epoch, sequence, credential and resource validation requirements remain applicable.

Rejected heartbeat requests do not commit lifecycle or telemetry changes.

### Internal node query semantics

The existing NodeQueryResponse schedulable property represents persisted-state eligibility:

READY status and reconciliationRequired=false.

The time-aware NodeHealthPolicy provides an additional heartbeat freshness check for future scheduling decisions.

The administrative node-list and node-detail HTTP endpoints remain deferred until administrative access control is implemented.

### Background operations

Automatic node health monitoring and historical metric retention are internal scheduled operations.

No additional public HTTP endpoints are introduced by D1.11.
## D2.02 - Node Agent Client Registration Contract

### Registration

POST /api/v1/agents/register

The client sends application/json and expects HTTP 201.

Required response fields:

- nodeId
- nodeName
- status
- registrationEpoch
- credential
- heartbeatIntervalSeconds
- registeredAt

The initial status must be REGISTERING.
The initial registration epoch must be 1.
The response node name must match the requested name.

Credentials use canonical unpadded Base64URL encoding
of 32 bytes.

### Client validation

Reject duplicate keys, trailing JSON tokens, missing
fields, unexpected fields, null required values,
incorrect types and invalid scalar coercion.

Reject invalid UUIDs, timestamps, credentials,
malformed UTF-8 and unsupported content types.

Reject response bodies exceeding 16 KiB.
Do not follow redirects.

### Failure classification

| Outcome | Meaning |
|---|---|
| NOT_SUBMITTED | Client preparation failure |
| REJECTED | Recognized server rejection |
| UNKNOWN | Registration outcome cannot be established |

HTTP 400, 401 and 409 are recognized rejection responses.

Transport failures, timeouts, server errors and invalid
responses are conservatively classified as UNKNOWN.

Once persisted, the pending marker is retained following
registration failure.

No application-level automatic registration retries.

### Restart semantics

Existing identity reuse does not call the registration API.
An enrollment token is not required for restart.

Local identity reuse does not prove current server-side
credential authorization.

### Node lifecycle

REGISTERING describes initial registration state.
Missing heartbeats can cause transition to UNREACHABLE.

This transition was verified against the real Control Plane.
Authenticated heartbeat communication remains part of D2.04.

## Node Agent Heartbeat Client - D2.04

The existing heartbeat endpoint is unchanged:

    POST /api/v1/agents/{nodeId}/heartbeat

The Node Agent sends its persisted credential using
the Authorization Bearer header.

HTTP 200 responses must contain the expected node ID,
registration epoch and accepted heartbeat sequence.

Retryable failures include transport failures, HTTP
408, HTTP 429 and HTTP 5xx responses.

HTTP 400, 401, 403 and 409 responses are treated as
terminal failures by the current Agent implementation.

Malformed successful responses and response identity
mismatches are also terminal failures.

The Agent reserves a new durable sequence before
each application-level transmission attempt.

Disk telemetry is temporarily omitted.
Running workload count remains zero until CloudForge
workload execution is implemented.

## Agent Command Claiming

Introduced in D2.08.

### Endpoint

POST /api/v1/agents/{nodeId}/commands/claim

### Authentication

Authorization: Bearer <node-credential>

The credential must be active and belong to the target node.

The target node identity is supplied as a UUID path parameter.

### Request headers

- Content-Type: application/json
- Accept: application/json
- Authorization: Bearer <node-credential>

### Request body

```json
{
  "registrationEpoch": 1
}
```

### Request validation

- Maximum request body size: 1024 bytes.
- JSON object required.
- Exactly one registrationEpoch field required.
- Positive signed 64-bit integer required.
- Unknown fields rejected.
- Duplicate fields rejected.
- Trailing JSON tokens rejected.
- Numeric strings and floating-point values rejected.
- Numeric overflow rejected.

### Successful allocation

HTTP 200 OK

Cache-Control: no-store

Content-Type: application/json

Example response:

```json
{
  "commandId": "10000000-0000-4000-8000-000000000001",
  "attemptId": "20000000-0000-4000-8000-000000000001",
  "nodeId": "30000000-0000-4000-8000-000000000001",
  "registrationEpoch": 1,
  "commandType": "NO_OP",
  "payloadVersion": 1,
  "payload": {
    "message": "CloudForge command execution"
  },
  "attemptNumber": 1,
  "maxAttempts": 3,
  "leaseToken": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
  "claimedAt": "2026-12-11T12:00:00Z",
  "leaseExpiresAt": "2026-12-11T12:00:30Z",
  "commandExpiresAt": "2026-12-11T12:05:00Z"
}
```

The identifiers, timestamps and lease token above are
illustrative values only.

Production execution lease tokens are independently generated
using cryptographically secure randomness.

### Response field definitions

| Field | Type | Description |
|---|---|---|
| commandId | UUID | Durable command identity |
| attemptId | UUID | Execution attempt identity |
| nodeId | UUID | Assigned node identity |
| registrationEpoch | Integer | Authoritative node registration epoch |
| commandType | String | Supported command type |
| payloadVersion | Integer | Command payload contract version |
| payload | Object | Command execution parameters |
| attemptNumber | Integer | Current execution attempt number |
| maxAttempts | Integer | Maximum allowed attempts |
| leaseToken | String | Raw execution lease ownership token |
| claimedAt | Timestamp | Committed allocation timestamp |
| leaseExpiresAt | Timestamp | Execution lease deadline |
| commandExpiresAt | Timestamp | Absolute command deadline |

Timestamps are represented as UTC ISO-8601 instants with
microsecond-compatible precision.

### No allocation

HTTP 204 No Content

Cache-Control: no-store

The response body is empty.

This means no command was allocated during the current poll.
It does not guarantee that no pending commands exist.

### Error responses

| HTTP status | Error code |
|---|---|
| 400 | INVALID_REQUEST |
| 401 | AUTHENTICATION_FAILED |
| 403 | ACCESS_DENIED |
| 409 | REGISTRATION_EPOCH_MISMATCH |
| 409 | NODE_NOT_ELIGIBLE |
| 409 | NODE_HEARTBEAT_MISSING |
| 409 | NODE_HEARTBEAT_STALE |
| 405 | METHOD_NOT_ALLOWED |
| 413 | PAYLOAD_TOO_LARGE |
| 415 | UNSUPPORTED_MEDIA_TYPE |
| 500 | INTERNAL_ERROR |

Unsupported response media negotiation returns HTTP 406
with an empty response body.

HTTP 401 responses include:

WWW-Authenticate: Bearer

Errors use the existing sanitized ApiErrorResponse contract.

### Allocation semantics

- At most one command is allocated per request.
- Only eligible commands assigned to the authenticated node
  can be allocated.
- Higher-priority available commands are preferred.
- Locked command candidates may be skipped.
- Allocation and attempt insertion are atomic.
- Successful allocation is committed before returning.
- Default execution lease duration is 30 seconds.
- The lease deadline cannot exceed the command deadline.
- Raw execution lease tokens are not persisted.
- Execution lease hashes are not returned.
- Repeated requests can allocate different commands.
- Exactly-once remote execution is not guaranteed.

### Current implementation scope

The Control Plane claiming endpoint is implemented.

Agent-side polling, command execution and authenticated
result reporting are introduced in subsequent milestones.

## Agent Command Result Reporting - D2.09

### Endpoint

```text
POST /api/v1/agents/{nodeId}/commands/{commandId}/result
```

### Authentication

```http
Authorization: Bearer <node-credential>
Content-Type: application/json
Accept: application/json
```

The authenticated node must own the specified command.

### Request body

| Field | Type | Description |
|---|---|---|
| attemptId | UUID | Execution attempt identifier |
| registrationEpoch | Integer | Current positive registration epoch |
| leaseToken | String | Opaque execution lease token |
| status | String | SUCCEEDED or FAILED |
| result | Object or null | Structured execution result |
| errorCode | String or null | Structured failure code |
| errorMessage | String or null | Sanitized failure description |

All seven request fields are required in the JSON document, including nullable fields.

Successful NO_OP result example:

```json
{
  "attemptId": "550e8400-e29b-41d4-a716-446655440000",
  "registrationEpoch": 1,
  "leaseToken": "<assigned-lease-token>",
  "status": "SUCCEEDED",
  "result": {
    "acknowledged": true
  },
  "errorCode": null,
  "errorMessage": null
}
```

The lease token placeholder must be replaced with the actual token received during command claiming.

### Validation constraints

- Canonical UUID identifiers.
- Positive registration epoch.
- Canonical lease token encoding.
- Supported terminal execution status.
- Maximum request body size: 32 KiB.
- Maximum serialized result size: 16 KiB.
- Maximum error code length: 100 characters.
- Maximum error message length: 1024 characters.
- Strict JSON parsing, including rejection of duplicate and unexpected fields.

### Successful response

HTTP 200 OK

```json
{
  "commandId": "550e8400-e29b-41d4-a716-446655440001",
  "attemptId": "550e8400-e29b-41d4-a716-446655440000",
  "nodeId": "550e8400-e29b-41d4-a716-446655440002",
  "registrationEpoch": 1,
  "commandStatus": "SUCCEEDED",
  "attemptStatus": "SUCCEEDED",
  "attemptNumber": 1,
  "finishedAt": "2026-12-12T12:00:00Z",
  "idempotentReplay": false
}
```

The response includes `Cache-Control: no-store`.

### Error responses

| HTTP status | Description |
|---|---|
| 400 | Invalid request or result payload |
| 401 | Missing or invalid node authentication |
| 403 | Command ownership, attempt identity or lease authorization failure |
| 409 | Stale epoch, invalid lifecycle state, expired lease or conflicting result |
| 413 | Request exceeds the permitted size |
| 415 | Unsupported request media type |
| 500 | Unexpected internal processing failure |

### Idempotency

A matching result submitted for an already completed authorized execution attempt can receive a successful acknowledgement with `idempotentReplay=true`.

Conflicting terminal results are rejected.

Idempotent acknowledgement does not imply exactly-once execution of external workload operations.

### Security

Credentials and raw lease tokens must not appear in application logs, exception descriptions or persisted result payloads. Lease authorization uses the stored lease token hash.

### Agent behavior

The Agent validates the response against its original assignment and submitted outcome before accepting the acknowledgement.

Uncertain submission outcomes are not automatically retried in D2.09.

## D2.10 - Lease Recovery and Retry Semantics

### HTTP contract compatibility

D2.10 preserves the existing command creation, command claiming
and command result submission contracts.

No new public recovery HTTP endpoint is introduced.

Recovery is performed internally by the Control Plane.

### Lease expiration boundary

Execution lease validity is exclusive at the expiration timestamp.

An attempt is eligible for new result acceptance only while its
execution lease remains valid.

At the exact lease expiration timestamp, the attempt becomes
eligible for recovery.

### Replacement execution attempts

When automatic retry is permitted, the command returns to PENDING
with a future availableAt timestamp.

The original command identifier, payload and idempotency key
remain unchanged.

The expired attempt remains available in durable attempt history.

A subsequent successful claim allocates:

- A new attempt identifier.
- A new execution lease token.
- An incremented attempt number.
- A new execution lease.

The previous execution lease does not become valid again.

### Stale result handling

A result from an expired or superseded execution attempt must not
complete a newer execution attempt.

Result authorization continues to validate:

- Authenticated node identity.
- Command ownership.
- Registration epoch.
- Attempt identity.
- Execution lease token.
- Current attempt eligibility.
- Command and lease deadlines.

The existing sanitized rejection responses remain unchanged.

Previously committed and authorized matching result replays retain
their existing idempotent acknowledgement behavior.

An expired lease is not equivalent to an accepted terminal result.

### Failure semantics

An explicitly accepted FAILED execution result remains terminal.

Automatic retries address expired execution leases for commands
classified as safe to retry.

Retry exhaustion does not establish that external execution
never occurred.

CloudForge does not guarantee exactly-once external side effects.


## D2.11 - Communication Failure and Restart Semantics

### HTTP contract compatibility

D2.11 introduces no new production HTTP endpoints, request DTOs,
response DTOs or error codes.

The existing registration, heartbeat, command claim and command
result contracts remain unchanged.

### Uncertain allocation

A command claim transport failure does not establish whether
the allocation transaction committed.

The Agent must not execute an assignment that it has not
successfully received and validated.

Uncertain allocation failures are not automatically retried by
the Agent command processing loop.

Any durable abandoned allocation remains subject to the existing
Control Plane lease recovery policy.

### Uncertain result submission

A result submission transport failure does not establish whether
the result transaction committed.

Two distinct durable outcomes are possible:

| Durable outcome | Recovery semantics |
|---|---|
| Result was not committed | Outstanding attempt remains subject to lease recovery |
| Result was committed | Terminal command and attempt state remain authoritative |

An uncertain result submission failure is propagated through
the Agent runtime rather than triggering a blind execution or
result submission retry.

### Restart semantics

An Agent with a valid persisted identity can restart without
submitting another enrollment token.

Authenticated heartbeat processing resumes using persisted
heartbeat sequence state.

Normal command claiming remains subject to current Control Plane
authentication, lifecycle and scheduling eligibility checks.

### Verification

D2.11 verifies result-request loss and successful result
acknowledgement loss using real distributed execution tests.

A committed successful result remains unchanged after Agent
restart and after the original execution lease deadline.

The HTTP failure classification and command processing behavior
for uncertain allocation are covered by existing client and
runtime tests.

A separately fault-injected full-system claim acknowledgement
loss scenario remains future verification work.


## D3.08 - Deployment API

All paths require the operator token:

    Authorization: Bearer <operator-token>

The token is checked before the request body is read. A missing
or wrong token, or a node credential, results in HTTP 401
AUTHENTICATION_FAILED with WWW-Authenticate: Bearer. Responses
are sent with Cache-Control: no-store.

### POST /api/v1/deployments

Header Idempotency-Key: a UUID chosen by the client.

```json
{
    "project": "demo",
    "application": "web",
    "image": "nginx:alpine",
    "cpuMillicores": 250,
    "memoryMib": 64,
    "hostPort": 18080,
    "containerPort": 80
}
```

| Field | Rule |
|---|---|
| project, application | 1 to 63 lowercase letters, digits or inner hyphens |
| image | Repository with a tag or a sha256 digest, no URL scheme |
| cpuMillicores | 10 to 1024000 |
| memoryMib | 6 to 16777216 |
| hostPort, containerPort | 1 to 65535, both or neither |

Unknown fields are rejected. Commands, volumes, environment
variables and privileges cannot be requested.

| Status | Code | Meaning |
|---|---|---|
| 201 | | Deployment, reservation and WORKLOAD_START stored |
| 200 | | Same key and content as an earlier request |
| 400 | VALIDATION_FAILED | A field breaks its rule |
| 400 | INVALID_REQUEST | Malformed JSON, unknown field or missing key |
| 409 | IDEMPOTENCY_CONFLICT | Key used for different content |
| 409 | NO_SUITABLE_NODE | No node fits; message counts nodes per reason |

A rejected request stores nothing.

### GET /api/v1/deployments/{deploymentId}

```json
{
    "deploymentId": "...",
    "project": "demo",
    "application": "web",
    "releaseNumber": 1,
    "image": "nginx:alpine",
    "cpuMillicores": 250,
    "memoryMib": 64,
    "hostPort": 18080,
    "containerPort": 80,
    "createdAt": "...",
    "workloadId": "...",
    "nodeId": "...",
    "desiredState": "RUNNING",
    "observedState": null,
    "observedAt": null,
    "lastOperation": {
        "commandId": "...",
        "type": "WORKLOAD_START",
        "status": "SUCCEEDED",
        "attempts": 1,
        "errorCode": null,
        "createdAt": "...",
        "completedAt": "..."
    }
}
```

observedState and observedAt stay null until the Agent has
reported the workload, see D3.09 and D3.10. errorCode is the reason
of a failed attempt as reported by the Agent, one of
RUNTIME_UNAVAILABLE, IMAGE_UNAVAILABLE, PORT_UNAVAILABLE,
WORKLOAD_ABSENT, WORKLOAD_CONFLICT, START_FAILED or RUNTIME_ERROR.

The POST endpoints return this body as well. An unknown
deployment results in HTTP 404 RESOURCE_NOT_FOUND.

### POST /api/v1/deployments/{deploymentId}/stop

Header Idempotency-Key. HTTP 202 after WORKLOAD_STOP was
stored. The resources stay reserved until the Agent reports a
successful stop. Nothing is stored if they were already
released.

### POST /api/v1/deployments/{deploymentId}/restart

Header Idempotency-Key. HTTP 202 after the command was stored.
A reserved workload whose last command succeeded receives
WORKLOAD_RESTART, every other workload WORKLOAD_START. A stopped
workload reserves its resources again on its node.

| Status | Code | Meaning |
|---|---|---|
| 409 | OPERATION_IN_PROGRESS | The last command has not finished |
| 409 | IDEMPOTENCY_CONFLICT | Key used for another operation |
| 409 | NODE_NOT_ELIGIBLE | Node not ready, not reconciled or stale |
| 409 | INSUFFICIENT_CPU, INSUFFICIENT_MEMORY, PORT_UNAVAILABLE | Restart does not fit |

A stop is accepted on a node that still requires
reconciliation, because it cannot create a container.

### Workload command results

| Command | Lease | Successful result |
|---|---|---|
| WORKLOAD_START | 5 minutes | {"state":"RUNNING"} |
| WORKLOAD_RESTART | 5 minutes | {"state":"RUNNING"} |
| WORKLOAD_STOP | 5 minutes | State other than RUNNING |

A successful result that contradicts its command is rejected
with HTTP 400. WORKLOAD_START and WORKLOAD_RESTART are allocated
only to a reconciled node.

## D3.09 - Workload Status Reports

### POST /api/v1/agents/{nodeId}/workloads/status

Authenticated with the node credential:

    Authorization: Bearer <node credential>

Request:

```json
{
  "registrationEpoch": 1,
  "sequence": 42,
  "observations": [
    {
      "workloadId": "6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10",
      "generation": 1,
      "state": "EXITED",
      "runtimeId": "<64 lowercase hexadecimal characters>",
      "exitCode": 137
    }
  ]
}
```

| Field | Rule |
|---|---|
| registrationEpoch | Current registration epoch of the node |
| sequence | Above the last accepted report sequence of the node |
| observations | 1 to 100, each workload at most once |
| generation | Positive |
| state | ABSENT, CREATED, RUNNING or EXITED |
| runtimeId | Full container ID, present unless ABSENT |
| exitCode | Present only for EXITED |

Response 200, with Cache-Control: no-store:

```json
{
  "nodeId": "1b4e28ba-2fa1-41d2-883f-0016d3cca427",
  "registrationEpoch": 1,
  "acceptedSequence": 42,
  "results": [
    {
      "workloadId": "6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10",
      "outcome": "RECORDED"
    }
  ]
}
```

Results keep the order of the request.

| Outcome | Meaning |
|---|---|
| RECORDED | Observation stored and a workload event written |
| UNCHANGED | Same state, container ID and exit code; observation time updated |
| STALE_GENERATION | Report about another generation, ignored |
| UNKNOWN_WORKLOAD | No workload of this node with this ID, ignored |

| HTTP | Code | Cause |
|---|---|---|
| 400 | INVALID_REQUEST | Unreadable JSON, unknown field or wrong type |
| 400 | VALIDATION_FAILED | A rule of the field table is broken |
| 401 | AUTHENTICATION_FAILED | Missing or invalid credential, unknown node |
| 403 | ACCESS_DENIED | Credential of another node, node disabled or removed |
| 409 | REGISTRATION_EPOCH_MISMATCH | Other registration epoch |
| 409 | STALE_REPORT | Sequence not above the last accepted report |

A rejected report changes nothing. An accepted report uses its
sequence even if every workload in it was ignored.

## D3.10 - Workload Inventories

### POST /api/v1/agents/{nodeId}/workloads/inventory

Authenticated with the node credential:

    Authorization: Bearer <node credential>

Request:

```json
{
  "registrationEpoch": 1,
  "sequence": 57,
  "containers": [
    {
      "workloadId": "6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10",
      "generation": 1,
      "state": "RUNNING",
      "runtimeId": "<64 lowercase hexadecimal characters>",
      "exitCode": null
    }
  ],
  "undetermined": [
    {
      "workloadId": "9b2d4f61-0c3e-4a7b-8f15-2e6a9c0d1b34",
      "generation": 1
    }
  ],
  "unidentifiedContainers": 0
}
```

| Field | Rule |
|---|---|
| registrationEpoch | Current registration epoch of the node |
| sequence | Above the last accepted report or inventory sequence |
| containers | Containers with a state: CREATED, RUNNING or EXITED |
| undetermined | Containers without a reportable state, such as paused ones |
| containers and undetermined | At most 500 together, each workload at most once |
| unidentifiedContainers | Containers with the node labels but without a valid workload identity, not negative |

The fields of a container follow the rules of D3.09. A
workload of the node that the inventory does not name has no
container.

Response 200, with Cache-Control: no-store:

```json
{
  "nodeId": "1b4e28ba-2fa1-41d2-883f-0016d3cca427",
  "registrationEpoch": 1,
  "acceptedSequence": 57,
  "reconciliationRequired": false,
  "matching": 1,
  "missing": 0,
  "mismatched": 0,
  "uncertain": 1,
  "unexpected": 0,
  "untracked": 0,
  "resolvedCommands": 0
}
```

| Count | Meaning |
|---|---|
| matching | Workload whose container, or its absence, agrees with the desired state |
| missing | Desired RUNNING without a container, recorded as ABSENT |
| mismatched | Container that disagrees with the desired state or has another generation |
| uncertain | Container without a reportable state, last observation kept |
| unexpected | Container of no workload of this node |
| untracked | Running or undetermined container without an active reservation, and unidentified containers |
| resolvedCommands | Restarts without result that the inventory ended as FAILED |

reconciliationRequired is the state of the node after the
inventory. It becomes false when untracked is 0. An inventory
never sets it. The Control Plane starts, stops and removes no
container because of an inventory.

The error responses are those of D3.09. A rejected inventory
changes nothing.

## D4.01 - Gateway HTTP Contract

The gateway is a separate process that forwards application
traffic to deployed workloads. It listens on
http://127.0.0.1:8090 by default. See ADR-181 to ADR-186.

D4.01 adds the listener, the routing rules and the error
format, D4.02 the forwarding. Backends, health checks and rate
limits follow in later Day 04 tasks; until then every valid
application path receives 404 ROUTE_NOT_FOUND.

### GET /gateway/health

Response 200:

```json
{"status":"UP"}
```

HEAD returns the headers without a body. Other methods receive
405 with Allow: GET, HEAD. The health endpoint needs no free
request slot.

### Application routes

    /apps/{project}/{application}/{rest}?{query}

| Part | Rule |
|---|---|
| project, application | Lowercase letters, digits and hyphens, starting and ending with a letter or digit, at most 63 characters |
| rest | Forwarded as /{rest}, without decoding; / when empty |
| query | Forwarded unchanged |
| Dot segments | ., .. and their percent-encoded forms are rejected with 400 |
| Absolute-form target | Rejected with 400 |
| Methods | GET, HEAD, POST, PUT, PATCH, DELETE and OPTIONS |

A path outside /apps/ or with an invalid name receives 404.

### Gateway errors

```json
{
  "timestamp": "2026-12-15T10:15:30Z",
  "status": 404,
  "code": "ROUTE_NOT_FOUND",
  "message": "No route matches the request"
}
```

| Status | Code | Message |
|---:|---|---|
| 400 | INVALID_REQUEST | The request target is not accepted |
| 404 | ROUTE_NOT_FOUND | No route matches the request |
| 405 | METHOD_NOT_ALLOWED | The request method is not supported |
| 413 | PAYLOAD_TOO_LARGE | The request body is too large |
| 429 | RATE_LIMITED | The request rate limit was exceeded |
| 500 | INTERNAL_ERROR | The gateway could not handle the request |
| 502 | BAD_GATEWAY | The backend did not return a valid response |
| 503 | NO_HEALTHY_BACKEND | No healthy backend is available for the route |
| 503 | GATEWAY_BUSY | The gateway is handling too many requests |
| 504 | GATEWAY_TIMEOUT | The backend did not respond in time |

Every error has Content-Type: application/json and
Cache-Control: no-store. 405 adds Allow. GATEWAY_BUSY adds
Retry-After: 1. A response to HEAD has no body. Messages never
contain backend addresses or exception details.

### Configuration

| Variable | Default | Allowed values |
|---|---|---|
| CLOUDFORGE_GATEWAY_HOST | 127.0.0.1 | A loopback IPv4 address or ::1 |
| CLOUDFORGE_GATEWAY_PORT | 8090 | 1 to 65535 |
| CLOUDFORGE_CONTROL_PLANE_URL | http://127.0.0.1:8080 | https, or http to a loopback host; no credentials, path, query or fragment |
| CLOUDFORGE_GATEWAY_CONNECT_TIMEOUT_MS | 1000 | 100 to 60000 |
| CLOUDFORGE_GATEWAY_REQUEST_TIMEOUT_MS | 10000 | 100 to 300000 |
| CLOUDFORGE_GATEWAY_MAX_BODY_BYTES | 1048576 | 0 to 16777216 |
| CLOUDFORGE_GATEWAY_MAX_CONCURRENT_REQUESTS | 64 | 1 to 1024 |

An invalid value stops the gateway with exit code 2 and a
message that names the variable but not its value.

## D4.02 - Gateway Forwarding

A request of a route with a backend is forwarded to
http://127.0.0.1:{hostPort}/{rest}?{query}. The method, the
end-to-end headers and the body are passed on, and the status,
end-to-end headers and body of the backend are returned
unchanged, including redirects and errors of the backend.

| Request header | Backend receives |
|---|---|
| Host | 127.0.0.1:{hostPort} |
| X-Forwarded-For | TCP peer address of the client |
| X-Forwarded-Host | Host of the original request |
| X-Forwarded-Proto | http |
| Forwarded, X-Forwarded-* sent by the client | Removed |
| Connection, Keep-Alive, Proxy-Authenticate, Proxy-Authorization, Proxy-Connection, TE, Trailer, Transfer-Encoding, Upgrade | Removed |
| Headers named in Connection | Removed |
| Expect, Content-Length | Set by the gateway |

The same hop-by-hop headers are removed from the response. The
gateway writes Date and the length or chunked encoding itself.

| Situation | Answer |
|---|---|
| Body above CLOUDFORGE_GATEWAY_MAX_BODY_BYTES | 413 PAYLOAD_TOO_LARGE, backend not contacted |
| Backend refuses the connection | 502 BAD_GATEWAY |
| Backend answer is not valid HTTP | 502 BAD_GATEWAY |
| No response headers within the request timeout | 504 GATEWAY_TIMEOUT |
| Body stalls or breaks after the headers | Client connection closed, answer incomplete |
| Route exists without a healthy backend | 503 NO_HEALTHY_BACKEND |
| All permits in use | 503 GATEWAY_BUSY with Retry-After: 1 |
| Request threads and their queue full | Connection closed without an answer |

The request timeout, CLOUDFORGE_GATEWAY_REQUEST_TIMEOUT_MS,
covers the whole exchange with the backend. A failed request is
not retried.

## D4.03 - Gateway Routes API

### GET /api/v1/gateway/routes

Authenticated with the gateway token:

    Authorization: Bearer <gateway token>

The Control Plane stores only the SHA-256 hash of the token in
CLOUDFORGE_GATEWAY_TOKEN_HASH. Without a configured hash every
request is refused. The operator token and node credentials are
refused here, and the gateway token is refused on every other
path.

Response 200, with Cache-Control: no-store:

```json
{
  "generatedAt": "2026-12-16T10:00:05Z",
  "routes": [
    {
      "project": "demo",
      "application": "web",
      "backends": [
        {
          "deploymentId": "6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10",
          "hostPort": 18081,
          "createdAt": "2026-12-16T09:58:12Z"
        }
      ]
    }
  ]
}
```

| Rule | Value |
|---|---|
| Listed workload | Desired RUNNING, last observed RUNNING, on a READY node, with a host port |
| Route order | Project, then application |
| Backend order | Oldest deployment first, ties broken by deployment identifier |
| Node data | None: no node identifier, hostname or address |

Response 401 AUTHENTICATION_FAILED with WWW-Authenticate: Bearer
and the message "Gateway authentication failed" for a missing,
wrong or other token. The endpoint reads without locks and
changes nothing.

### Gateway configuration

| Variable | Default | Allowed values |
|---|---|---|
| CLOUDFORGE_GATEWAY_TOKEN | Empty: no routes | Visible ASCII characters, at most 512 |
| CLOUDFORGE_GATEWAY_ROUTE_POLL_MS | 2000 | 200 to 60000 |

The gateway connects to 127.0.0.1:{hostPort} of each backend and
replaces its routes only with a complete valid answer that is not
older than the routes in use. A failed poll keeps the routes in
use.

## D4.04 - Backend Selection

| Situation | Answer |
|---|---|
| Route not in the route table | 404 ROUTE_NOT_FOUND |
| Route with backends, none eligible | 503 NO_HEALTHY_BACKEND |
| Route with eligible backends, round-robin | Forwarded to the next backend in round robin |
| Route with eligible backends, active-backup | Forwarded to the first eligible backend, oldest first |

Backends of a route are taken in the order of the routes API,
oldest deployment first. Requests of one route rotate over its
eligible backends; every route has its own rotation. A request
that fails at its backend is not sent to another backend.

## D4.05 - Balancing Mode

| Variable | Default | Allowed values |
|---|---|---|
| CLOUDFORGE_GATEWAY_BALANCING | round-robin | round-robin or active-backup |

The mode applies to every route of the gateway. In active-backup
the oldest deployment of a route is its primary; the others are
backups in the order of the routes API. A request goes to the
primary while it is eligible and to the first eligible backup
otherwise. The primary receives requests again as soon as it is
eligible.

## D4.06 - Backend Health

| State | Meaning | Receives requests |
|---|---|---|
| UNKNOWN | Discovered, no probe has decided yet | No |
| HEALTHY | First success, or recovered | Yes |
| UNHEALTHY | Failed the failure threshold in a row | No |

A probe is GET / on 127.0.0.1:{hostPort} with the User-Agent
cloudforge-gateway-health. An answer below 500 counts as a success.

| Variable | Default | Allowed values |
|---|---|---|
| CLOUDFORGE_GATEWAY_HEALTH_INTERVAL_MS | 1000 | 100 to 60000 |
| CLOUDFORGE_GATEWAY_HEALTH_TIMEOUT_MS | 500 | 50 to the interval |
| CLOUDFORGE_GATEWAY_HEALTH_FAILURES | 3 | 1 to 10 |
| CLOUDFORGE_GATEWAY_HEALTH_SUCCESSES | 2 | 1 to 10 |

The gateway logs every change of state with the deployment
identifier and the backend address.

## D4.07 - Failover and Failure Answers

| Situation | Answer to new requests |
|---|---|
| A backend failed the failure threshold | Sent only to the other healthy backends |
| Active-backup primary unhealthy | Sent to the first healthy backup |
| Active-backup primary healthy again | Sent to the primary again |
| Every backend of the route unhealthy or still UNKNOWN | 503 NO_HEALTHY_BACKEND |
| Backend left the route table | Not sent to it, from the next request on |
| Route left the route table | 404 ROUTE_NOT_FOUND |

| Situation of a request in flight | Answer |
|---|---|
| Connection to the backend refused | 502 BAD_GATEWAY |
| No response headers before the request timeout | 504 GATEWAY_TIMEOUT |
| Malformed answer or connection lost before the headers | 502 BAD_GATEWAY |
| Answer breaks or stalls after its headers | Client connection closed |

A request is sent to one backend only and is never retried on
another, whatever its method: the gateway cannot know whether the
backend already acted on it. A failed request does not change the
health of its backend; only probes do. Requests that reach a
backend between its failure and the probe that confirms it can
fail, so exactly-once execution is not promised.

## D4.10 - Rate Limits

| Variable | Default | Allowed values |
|---|---|---|
| CLOUDFORGE_GATEWAY_RATE_CAPACITY | 100 | 0 to 1000000; 0 means no default limit |
| CLOUDFORGE_GATEWAY_RATE_PER_SECOND | 50 | 1 to 1000000 |
| CLOUDFORGE_GATEWAY_RATE_ROUTES | Empty | project/application=capacity:perSecond or project/application=off, separated by commas |
| CLOUDFORGE_GATEWAY_RATE_MAX_KEYS | 10000 | 100 to 1000000 |
| CLOUDFORGE_GATEWAY_TRUSTED_PROXIES | Empty | Up to 64 IP addresses separated by commas |

Each route has one budget per client address. The client address
is the TCP peer, or, for a trusted proxy, the rightmost address of
X-Forwarded-For that is not a trusted proxy.

Response 429 when the budget of the client is used up:

    Retry-After: 1
    Cache-Control: no-store

```json
{
  "timestamp": "2026-12-16T10:15:30Z",
  "status": 429,
  "code": "RATE_LIMITED",
  "message": "The request rate limit was exceeded"
}
```

Retry-After is the time until the next token, in whole seconds,
rounded up. The body names neither the client nor the backend.

| Request | Takes a token |
|---|---|
| /gateway/health | No |
| Invalid target or unknown route | No |
| Known route, limit on | Yes, also when the backend then fails |
| Known route, limit off | No |

## D5.01 - Broker HTTP Contract

The message broker is a separate process that stores events in
partitioned append-only logs. It listens on http://127.0.0.1:8091
by default. See ADR-198 to ADR-206.

D5.01 adds the listener, authentication, the path rules, the
error format and the configuration. D5.02 adds the topic
resources; an authenticated request for a resource that does not
exist yet receives 404 NOT_FOUND.

### Terms

| Term | Meaning |
|---|---|
| Topic | A named stream of events with a fixed number of partitions |
| Partition | An append-only, ordered log of records of one topic |
| Offset | The position of a record in its partition, from 0, without gaps |
| Log end offset | The offset the next record of a partition receives |
| Consumer group | A named reader that keeps its own progress per partition |
| Committed offset | The next offset a group reads, not the last one it read |

### GET /broker/health

Response 200:

```json
{"status":"UP"}
```

HEAD returns the headers without a body. Other methods receive
405 with Allow: GET, HEAD. The health endpoint needs neither a
token nor a free request slot.

### Authentication

Every request below /api/v1 needs exactly one header

    Authorization: Bearer {token}

with a token of 1 to 512 visible ASCII characters. The broker
compares the SHA-256 hash of the token with the configured hash
of the administrator and of every client. A missing, repeated or
unknown token receives 401 UNAUTHORIZED with
WWW-Authenticate: Bearer, before the path is matched to a
resource.

| Principal | May |
|---|---|
| Administrator | Create and list topics |
| Client | Publish to, read and commit offsets for the topics it owns; list its own topics |

Every topic has one owning client, set when it is created. A
topic of another client is answered like a missing topic, 404
TOPIC_NOT_FOUND. An action of the wrong principal kind, such as a
client creating a topic, receives 403 FORBIDDEN. Consumer groups
belong to the client that commits them: two clients can use the
same group name without sharing progress.

### Names

Topic, group and client names have 1 to 63 characters:
lowercase letters, digits, dots, underscores and hyphens,
starting with a letter, without two dots in a row.

### Paths and methods

    /api/v1/{segment}/{segment}...?{query}

| Rule | Result |
|---|---|
| A segment with a character other than A-Z, a-z, 0-9, ., _, ~ or - | 400 INVALID_REQUEST |
| Percent-encoding, an empty segment or a . or .. segment | 400 INVALID_REQUEST |
| Absolute-form target | 400 INVALID_REQUEST |
| Method other than GET or POST | 405 with Allow: GET, POST |
| No free request slot | 503 BROKER_BUSY with Retry-After: 1 |
| A path outside /api/v1 and /broker/health | 404 NOT_FOUND |

### Resources

| Method | Path | Principal | Task |
|---|---|---|---|
| POST | /api/v1/topics | Administrator | D5.02 |
| GET | /api/v1/topics | Administrator, or a client for its own topics | D5.02 |
| GET | /api/v1/topics/{topic} | Administrator or owner | D5.02 |
| POST | /api/v1/topics/{topic}/records | Owner | D5.06 |
| GET | /api/v1/topics/{topic}/partitions/{partition}/records | Owner | D5.07 |
| POST | /api/v1/groups/{group}/offsets | Owner of the topic | D5.09 |
| GET | /api/v1/groups/{group}/offsets?topic={topic} | Owner of the topic | D5.09 |

Request and response bodies are JSON. Record keys and values are
binary and travel as Base64 with padding, RFC 4648 section 4, so
no byte is lost. Each task documents its request and response.

### Publish and delivery model

- A publish request carries 1 to 100 records for one partition
  of a topic. The partition is the one named in the request, else
  the one of the record key, Murmur3 32-bit with seed 0 over the
  key bytes modulo the partition count, else the next one in
  turn.
- The records of one request receive consecutive offsets. Order
  is guaranteed within a partition only.
- With CLOUDFORGE_BROKER_SYNC=always the broker answers after the
  records are forced to the storage device; with os, after they
  are written to the file.
- An answer that is lost after the append is ambiguous: a client
  that retries can store the records twice. An optional event ID
  of up to 128 ASCII characters is stored and returned, never used
  for deduplication.
- A client that commits the next offset only after it has
  processed the records gets at-least-once delivery. Exactly-once
  delivery is not provided.

### Broker errors

```json
{
  "timestamp": "2026-12-17T10:15:30Z",
  "status": 404,
  "code": "TOPIC_NOT_FOUND",
  "message": "The topic does not exist"
}
```

| Status | Code | Message |
|---:|---|---|
| 400 | INVALID_REQUEST | The request is not valid |
| 400 | OFFSET_OUT_OF_RANGE | The offset is beyond the end of the partition log |
| 401 | UNAUTHORIZED | A valid bearer token is required |
| 403 | FORBIDDEN | The caller may not perform this action |
| 404 | NOT_FOUND | No broker resource matches the request |
| 404 | TOPIC_NOT_FOUND | The topic does not exist |
| 404 | PARTITION_NOT_FOUND | The partition does not exist |
| 405 | METHOD_NOT_ALLOWED | The request method is not supported |
| 409 | TOPIC_EXISTS | A topic with this name exists with different settings |
| 409 | OFFSET_REGRESSION | A committed offset cannot move backwards |
| 409 | QUOTA_EXCEEDED | The topic or partition quota of the broker is reached |
| 413 | PAYLOAD_TOO_LARGE | The request or a record is too large |
| 415 | UNSUPPORTED_MEDIA_TYPE | The request body must be application/json |
| 500 | INTERNAL_ERROR | The broker could not handle the request |
| 503 | BROKER_BUSY | The broker is handling too many requests |
| 503 | PARTITION_UNAVAILABLE | The partition is not available |
| 507 | STORAGE_FULL | The storage limit of the broker is reached |

Every error has Content-Type: application/json and
Cache-Control: no-store. Messages are fixed texts without client
input, paths or exception details.

### Configuration

| Variable | Default | Allowed values |
|---|---|---|
| CLOUDFORGE_BROKER_HOST | 127.0.0.1 | A loopback IPv4 address or ::1 |
| CLOUDFORGE_BROKER_PORT | 8091 | 1 to 65535 |
| CLOUDFORGE_BROKER_DATA_DIR | None, required | An absolute normalized path below the root directory |
| CLOUDFORGE_BROKER_SYNC | always | always or os |
| CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH | Empty, no administrator | 64 hexadecimal characters |
| CLOUDFORGE_BROKER_CLIENTS | Empty, no client | Up to 100 id=hash entries separated by commas |
| CLOUDFORGE_BROKER_MAX_VALUE_BYTES | 1048576 | 1 to 16777216 |
| CLOUDFORGE_BROKER_MAX_KEY_BYTES | 256 | 1 to 4096 |
| CLOUDFORGE_BROKER_MAX_BATCH_RECORDS | 100 | 1 to 1000 |
| CLOUDFORGE_BROKER_MAX_BATCH_BYTES | 4194304 | 1024 to 67108864 |
| CLOUDFORGE_BROKER_MAX_PARTITIONS_PER_TOPIC | 32 | 1 to 256 |
| CLOUDFORGE_BROKER_MAX_TOPICS | 100 | 1 to 10000 |
| CLOUDFORGE_BROKER_MAX_TOTAL_PARTITIONS | 256 | 1 to 4096 |
| CLOUDFORGE_BROKER_MAX_PARTITION_BYTES | 1073741824 | 1048576 to 1099511627776 |
| CLOUDFORGE_BROKER_MIN_FREE_DISK_BYTES | 536870912 | 0 to 1099511627776 |
| CLOUDFORGE_BROKER_MAX_CONCURRENT_REQUESTS | 64 | 1 to 1024 |
| CLOUDFORGE_BROKER_MAX_FETCH_RECORDS | 1000 | 1 to 10000 |
| CLOUDFORGE_BROKER_MAX_FETCH_BYTES | 8388608 | 1024 to 67108864 |

The batch size counts the key, value and event ID bytes of the
records of one request. The limits must agree: a batch holds one
record with the largest key, value and event ID; a partition
holds one largest batch together with 36 bytes per record of
frame overhead; the total partitions hold one topic with the most
partitions. Client identifiers follow the name rule, and every
token hash belongs to one principal only.

The data directory is created with the permissions rwx------ when
it does not exist. Its parent must belong to the broker user and
must not be writable by other users, no component of its path may
be a symbolic link, and it must be on a local file system that
persists data: 9p, drvfs, NFS, CIFS, SMB, vboxsf, FUSE, tmpfs and
ramfs are refused. A directory that holds other files is never
taken over.

| Exit code | Cause |
|---:|---|
| 2 | Invalid configuration; the message names the variable but not its value |
| 3 | The data directory cannot be used or is locked by another broker, or the listener cannot be bound |

## D5.02 - Broker Topics

See ADR-207. Requests with a query string receive 400
INVALID_REQUEST.

### POST /api/v1/topics

Administrator only; a client receives 403 FORBIDDEN before its
body is read.

```http
POST /api/v1/topics
Authorization: Bearer {administrator token}
Content-Type: application/json

{"name":"invoices","partitions":4,"owner":"billing"}
```

| Field | Rule |
|---|---|
| name | Topic name rule |
| partitions | Whole number from 1 to CLOUDFORGE_BROKER_MAX_PARTITIONS_PER_TOPIC, fixed after creation |
| owner | A client of CLOUDFORGE_BROKER_CLIENTS |

The body must be a JSON object of at most 4096 bytes with exactly
these fields, without repeated keys or text after it, sent as
application/json with charset=utf-8 at most.

Response 201 with Location: /api/v1/topics/invoices:

```json
{
  "name": "invoices",
  "partitions": 4,
  "owner": "billing",
  "createdAt": "2026-12-17T10:00:00.123Z"
}
```

| Case | Result |
|---|---|
| A topic of the name with the same partitions and owner exists | 200 with the existing topic |
| A topic of the name exists with other settings | 409 TOPIC_EXISTS |
| The topic or total partition quota would be exceeded | 409 QUOTA_EXCEEDED |
| Invalid name, partition count, owner or body | 400 INVALID_REQUEST |
| Body not declared as JSON | 415 UNSUPPORTED_MEDIA_TYPE |
| Body larger than 4096 bytes | 413 PAYLOAD_TOO_LARGE |
| The topic could not be stored | 500 INTERNAL_ERROR; the topic was not created |
| A metadata write failed earlier | 500 INTERNAL_ERROR until the broker restarts |

Concurrent requests for the same name create one topic: every
request with the same settings receives that topic, and every
request with other settings 409 TOPIC_EXISTS. Repeated requests
are checked against the limits in force.

### GET /api/v1/topics

The administrator receives every topic, a client its own topics,
sorted by name:

```json
{"topics":[{"name":"invoices","partitions":4,"owner":"billing","createdAt":"2026-12-17T10:00:00.123Z"}]}
```

### GET /api/v1/topics/{topic}

Response 200 with the topic for the administrator and the owner.
A topic of another client and a missing topic both receive 404
TOPIC_NOT_FOUND with the same body. A name that breaks the name
rule receives 400 INVALID_REQUEST; other methods receive 405 with
Allow: GET.

The internal identifier of a topic is never returned. A partition
in a path is a whole number without sign or leading zeros, lower
than the partition count; otherwise 400 INVALID_REQUEST or 404
PARTITION_NOT_FOUND, from D5.06.

## D5.03 - Broker Partition Selection

See ADR-208. The publish request of D5.06 uses these rules.

| Request | Partition |
|---|---|
| Names a partition | That partition, whether or not a key is given |
| Has a key and names no partition | floorMod(Murmur3 x86 32-bit of the key bytes with seed 0, partition count) |
| Has neither | The next partition of the topic in turn |

| Rule | Detail |
|---|---|
| Key bytes | The Base64-decoded bytes exactly as sent; no character encoding is applied. An empty key is a key and maps to partition 0 |
| Hash | MurmurHash3 x86 32-bit, blocks read as little-endian integers, seed 0, interpreted as a signed 32-bit integer |
| Mapping | Floor modulo, never negative: a hash of -1 on 7 partitions maps to 6 |
| Stability | The partition count of a topic never changes, so a key keeps its partition across requests, restarts and broker versions |
| Turns | One counter per topic holds the next partition; it starts at 0 when the broker starts and never exceeds the partition count |
| Named partition | Below 0: 400 INVALID_REQUEST; at or above the partition count: 404 PARTITION_NOT_FOUND |

Examples, with the key bytes in hexadecimal:

| Key | Hash | 4 partitions | 7 partitions | 32 partitions |
|---|---:|---:|---:|---:|
| empty | 0 | 0 | 0 | 0 |
| 74657374 ("test") | -1167338989 | 3 | 2 | 19 |
| 6f726465722d3432 ("order-42") | 1259446670 | 2 | 6 | 14 |
| fffe0080 | -1762844945 | 3 | 6 | 15 |

Order is guaranteed within a partition only. Records of different
partitions have no order among each other, and concurrent
requests have no order among each other, also within one
partition. Keyed and named requests do not advance the turn.


## D5.04 - Broker Partition Storage

D5.04 adds no endpoint. It fixes the results the publish request
of D5.06 will return when it appends to a partition. See ADR-209.

| Append result | Response in D5.06 |
|---|---|
| Written and, with the sync policy always, forced | Success with the first offset |
| Batch passes the partition size limit or the free disk minimum | 507 STORAGE_FULL; nothing is written |
| Partition fenced after a failed write or force | 503 PARTITION_UNAVAILABLE until restart |
| Partition quarantined at startup | 503 PARTITION_UNAVAILABLE |

| Bound | Default | Enforced by |
|---|---:|---|
| Value | 1 MiB | The append checks every record |
| Key | 256 bytes | The append checks every record |
| Batch | 100 records, 4 MiB | The append checks the batch |
| Partition log | 1 GiB | The append, before writing |
| Free disk | 512 MiB | The append, before writing |
| Open log channels | 256 | One per partition, bounded by the total partition quota |
| Requests in flight | 64 | The concurrency limit of D5.01 |

A refused append writes nothing and never reports success. An
acknowledged record keeps its offset after a restart; with the
sync policy os an acknowledged record survives a process crash
but not the loss of power.

## D5.05 - Broker Health and Recovery

GET /broker/health now reports partitions that refuse appends.
The answer is 200 in both cases, so a probe sees that the process
serves; the status tells whether every partition does.

| State | Body |
|---|---|
| Every partition available | {"status":"UP"} |
| A partition quarantined at startup or fenced after a failed write | {"status":"DEGRADED","unavailablePartitions":N} |

The health endpoint needs no token, so it gives a count only and
never a topic name or a path. HEAD answers 200 without a body in
both states. The log names the quarantined partition and the
damage found; see DATABASE_DESIGN, D5.05.

## D5.06 - Broker Producer API

See ADR-210.

### POST /api/v1/topics/{topic}/records

Principal: the client that owns the topic.

```json
{
  "partition": 2,
  "records": [
    {
      "eventId": "order-17",
      "key": "Y3VzdG9tZXItNA==",
      "value": "eyJ0b3RhbCI6NDJ9"
    }
  ]
}
```

| Field | Rule |
|---|---|
| partition | Optional integer; 0 to the partition count - 1 |
| records | 1 to 100 records |
| records[].eventId | Optional; 1 to 128 visible ASCII characters; stored, never used to remove duplicates |
| records[].key | Optional; canonical Base64 with padding; at most 256 bytes decoded |
| records[].value | Required; canonical Base64 with padding; at most 1 MiB decoded; may be empty |

No other field is accepted. Event ID, key and value bytes of all
records together are at most 4 MiB. The body is at most the
Base64 size of the largest batch plus 512 bytes per record and
4096 bytes; a larger body is refused before it is read.

The partition is the one named, else the partition of the key,
else the next partition of the topic in turn. Without a named
partition the records of one request either all have the same
key or all have none; otherwise the request is refused.

Response 200, sent only after the records reached the durability
point of the sync policy:

```json
{
  "topic": "invoices",
  "partition": 2,
  "baseOffset": 17,
  "lastOffset": 17,
  "count": 1,
  "timestamp": "2026-12-18T09:00:00.123Z"
}
```

The records of the request have the offsets baseOffset to
lastOffset in the order sent; the timestamp is the broker time of
the append, shared by all of them.

| Case | Answer |
|---|---|
| The administrator publishes | 403 FORBIDDEN, before the body is read |
| Another client's or an unknown topic | 404 TOPIC_NOT_FOUND, before the body is read |
| Invalid topic name, query string | 400 INVALID_REQUEST |
| Method other than POST | 405 METHOD_NOT_ALLOWED with Allow: POST |
| Body not declared as application/json | 415 UNSUPPORTED_MEDIA_TYPE |
| Malformed JSON, unknown or missing field, wrong type, invalid Base64 or event ID, no records or more than 100, different keys without a partition, partition below 0 | 400 INVALID_REQUEST |
| Partition at or above the partition count | 404 PARTITION_NOT_FOUND |
| Body, value, key or batch over its limit | 413 PAYLOAD_TOO_LARGE |
| Partition fenced or quarantined | 503 PARTITION_UNAVAILABLE |
| Partition limit or free disk minimum reached | 507 STORAGE_FULL |
| No free request slot | 503 BROKER_BUSY with Retry-After: 1 |

A refused request appends nothing. Error answers never contain a
path, a token or a part of the request.

### Retry contract

An answer of 200 maps to exactly the records of that request at
the offsets it names. When the answer is lost, for example
because the connection breaks after the append, the producer
cannot know whether the records were stored; sending the request
again can store them twice, at new offsets. Producers that need
to recognize such duplicates give every record an event ID and
let their consumers skip event IDs they have processed. The
broker does not remove duplicates.

## D5.07 - Broker Consumer Fetch API

See ADR-211.

### GET /api/v1/topics/{topic}/partitions/{partition}/records

Principal: the client that owns the topic.

```
GET /api/v1/topics/invoices/partitions/2/records?offset=17&maxRecords=100&maxBytes=1048576
```

| Parameter | Rule |
|---|---|
| offset | Required; the first offset to read, 0 to the log end offset |
| maxRecords | Optional; 1 to CLOUDFORGE_BROKER_MAX_FETCH_RECORDS, which is also the default |
| maxBytes | Optional; 1 to CLOUDFORGE_BROKER_MAX_FETCH_BYTES, which is also the default |

Values are decimal digits without sign or leading zeros. Each
parameter appears at most once; no other parameter is accepted.
The partition is a decimal number below the partition count of the
topic.

Response 200:

```json
{
  "topic": "invoices",
  "partition": 2,
  "records": [
    {
      "offset": 17,
      "timestamp": "2026-12-18T09:00:00.123Z",
      "eventId": "order-17",
      "key": "Y3VzdG9tZXItNA==",
      "value": "eyJ0b3RhbCI6NDJ9"
    }
  ],
  "nextOffset": 18,
  "logEndOffset": 18
}
```

The records are committed records in ascending offset order from
offset on, with no gap and no record twice. eventId and key are
left out when the record has none; keys and values are Base64 with
padding. nextOffset is the offset after the last record returned,
or offset when none is returned; logEndOffset is the committed end
the fetch saw. A fetch at the log end returns no records.

A fetch stops at maxRecords records, before the record that would
make the event ID, key and value bytes exceed maxBytes, or at the
committed end. The first record is always returned, even when it
alone exceeds maxBytes, so a consumer never stalls. Records that a
running append has written but not yet committed are never
returned.

| Case | Answer |
|---|---|
| The administrator fetches | 403 FORBIDDEN |
| Another client's or an unknown topic | 404 TOPIC_NOT_FOUND |
| Invalid topic name or partition number, invalid or missing parameter, bound above the broker limit | 400 INVALID_REQUEST |
| Partition at or above the partition count | 404 PARTITION_NOT_FOUND |
| Offset beyond the log end offset | 400 OFFSET_OUT_OF_RANGE |
| Method other than GET | 405 METHOD_NOT_ALLOWED with Allow: GET |
| Partition fenced or quarantined, a read failed | 503 PARTITION_UNAVAILABLE |
| No free request slot | 503 BROKER_BUSY with Retry-After: 1 |

The topic is checked before the parameters. A committed record
that a fetch finds damaged quarantines the partition, which the
health endpoint then counts; the answer names no path and no
damage.

Since D5.10 fetches use only a share of the request slots; a fetch
beyond it is also answered with 503 BROKER_BUSY and Retry-After: 1.
See D5.10.

## D5.09 - Broker Consumer-Group Offsets

See ADR-204 and ADR-212. A committed offset is the next offset the
group reads. Groups belong to the client that commits them; two
clients never share the progress of a group name.

### POST /api/v1/groups/{group}/offsets

Principal: the client that owns the topic.

```json
{
  "topic": "invoices",
  "offsets": [
    { "partition": 0, "offset": 18 },
    { "partition": 2, "offset": 5 }
  ]
}
```

| Field | Rule |
|---|---|
| topic | A topic of the client |
| offsets | 1 to 256 entries with distinct partitions |
| offsets[].partition | 0 to the partition count - 1 |
| offsets[].offset | 0 to the log end offset of the partition |

No other field is accepted and the body is at most 64 KiB.

Response 200, sent after the commit was forced to the journal,
with every committed offset of the group for the topic, ordered by
partition:

```json
{
  "group": "readers",
  "topic": "invoices",
  "offsets": [
    { "partition": 0, "offset": 18 },
    { "partition": 2, "offset": 5 }
  ]
}
```

A commit applies completely or not at all. Offsets equal to the
committed ones succeed without a change, so a repeated commit is
safe. An offset lower than the committed one refuses the whole
commit with 409 OFFSET_REGRESSION. There is no reset: a client can
fetch from any offset or use a new group.

### GET /api/v1/groups/{group}/offsets?topic={topic}

Principal: the client that owns the topic. The answer has the
format of the commit answer; partitions without a commit are left
out, and a group without commits has an empty list.

| Case | Answer |
|---|---|
| The administrator commits or reads | 403 FORBIDDEN |
| Another client's or an unknown topic | 404 TOPIC_NOT_FOUND |
| Invalid group name, malformed body, unknown or missing field, wrong type, no or more than 256 entries, a partition twice, a negative value, query on a commit, missing or invalid topic query | 400 INVALID_REQUEST |
| Partition at or above the partition count | 404 PARTITION_NOT_FOUND |
| Offset beyond the log end offset | 400 OFFSET_OUT_OF_RANGE |
| Offset below the committed offset | 409 OFFSET_REGRESSION |
| Method other than GET and POST | 405 METHOD_NOT_ALLOWED with Allow: GET, POST |
| Body not declared as application/json | 415 UNSUPPORTED_MEDIA_TYPE |
| The log end of a partition cannot be read | 503 PARTITION_UNAVAILABLE |
| The journal reached the free disk minimum | 507 STORAGE_FULL |
| The journal failed and refuses commits until restart | 500 INTERNAL_ERROR |

## D5.10 - Broker Consumer Semantics

See ADR-213. This section states what a consumer must do and what
the broker guarantees in return.

### Consumer loop

1. Read the committed offsets of the group; a partition without one
   starts at 0, or where the consumer chooses.
2. Fetch from that offset.
3. Process every record of the answer.
4. Commit nextOffset of the answer.
5. Continue with step 2 from nextOffset. When the answer had no
   records, wait before fetching again; the broker does not hold a
   fetch open until records arrive.

A consumer never commits an offset before it has processed every
record below it. scripts/demo-broker-consumer.sh runs this loop.

### Crash windows

| The consumer stops | Committed offset | After its restart |
|---|---|---|
| Before processing a record | Start of the open batch | The whole batch again, including records processed before the crash |
| After processing, before the commit | Start of the open batch | The whole batch again |
| After the commit | End of the batch | The next batch; nothing again |
| After a commit whose answer was lost | Unknown to the consumer | It reads the committed offset and continues there |
| Any point, when it commits before processing | End of the batch | The rest of the batch is lost |

### Delivery guarantee

Delivery is at least once for records that were acknowledged, as
long as the consumer commits only after processing and the data
directory is intact. With CLOUDFORGE_BROKER_SYNC=os acknowledged
records can be lost when the operating system stops. Delivery is
not exactly once: a producer that repeats a request stores its
records twice, and a consumer that crashes before its commit
receives records again.

Processing is therefore idempotent. A consumer keeps the event IDs
it has applied together with their effects, so that both are
stored or neither, and skips an event ID it finds there. When the
effect and the event ID are stored separately, a crash between
them applies the effect twice or not at all.

### One consumer per group and partition

A group and partition has one consumer at a time. The broker does
not assign partitions, detect members, rebalance or fence. Two
consumers of the same group and partition both receive the same
records. When the slower one commits a lower offset it receives
409 OFFSET_REGRESSION; it should stop, because another consumer is
active. Partitions are divided among consumers by configuration.

### Slow consumers

A consumer that takes long to process holds nothing in the broker
between its requests. A consumer that reads an answer slowly keeps
the request until the answer is written:

| Bound | Value | With 64 concurrent requests |
|---|---|---:|
| Fetches of all clients at once | Half of CLOUDFORGE_BROKER_MAX_CONCURRENT_REQUESTS, at least 1 | 32 |
| Fetches of one client at once | Half of that, at least 1 | 16 |
| Time from the request headers to the end of the answer | 60 seconds, then the connection is closed | 60 s |

A fetch beyond either bound is answered with 503 BROKER_BUSY and
Retry-After: 1. The time bound applies to every request; a publish
whose connection is closed by it is ambiguous and follows the retry
contract of D5.06. With one concurrent request there is nothing to
divide, and a stalled fetch blocks the API until its time is over.

Request headers must be complete 15 seconds after their first byte;
the broker then closes the connection without an answer (D5.11,
ADR-214).

### Limits of version 1

- Records are never deleted by age or size; a full partition
  answers 507 STORAGE_FULL.
- There is one broker with one copy of the data: no replication, no
  failover.
- Committed offsets are never reset; reading again from the start
  takes a new group or an explicit offset without commits.

## D6.01 - Project Tokens

The operator token is required for these paths. A project token
receives 401.

### POST /api/v1/projects/{project}/tokens

```json
{"lifetimeDays": 30}
```

lifetimeDays is required, from 1 to 365. The project is created if it
does not exist. Response 201, with Cache-Control: no-store:

```json
{
  "tokenId": "6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10",
  "project": "shop",
  "token": "<43 characters, shown only here>",
  "createdAt": "2026-12-22T06:00:00Z",
  "expiresAt": "2027-01-21T06:00:00Z"
}
```

If the answer is lost, issue another token and revoke the unknown one.

### GET /api/v1/projects/{project}/tokens

Response 200 with the active tokens, at most 10, without their values:

```json
{
  "project": "shop",
  "tokens": [
    {
      "tokenId": "6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10",
      "createdAt": "2026-12-22T06:00:00Z",
      "expiresAt": "2027-01-21T06:00:00Z"
    }
  ]
}
```

### DELETE /api/v1/projects/{project}/tokens/{tokenId}

Response 204. The token is refused from the next request on. Repeating
the request changes nothing.

| Status | Code | Condition |
|---:|---|---|
| 400 | VALIDATION_FAILED | Project name or lifetime not valid |
| 401 | AUTHENTICATION_FAILED | No valid operator token |
| 404 | RESOURCE_NOT_FOUND | Unknown project, or no such token in it |
| 409 | TOKEN_LIMIT_REACHED | The project has 10 active tokens |

## D6.01 - Managed Databases

The operator token, or an active token of the project in the path, is
required. See ADR-216 to ADR-219.

### POST /api/v1/projects/{project}/databases

    Idempotency-Key: {UUID}

```json
{"name": "orders", "storageBytes": 67108864}
```

| Field | Rule |
|---|---|
| name | 1 to 63 lowercase letters, digits or inner hyphens; unique among the databases of the project that are not deleted |
| storageBytes | Multiple of 1048576 from 33554432 to 10737418240; reserved capacity, not a disk quota |

Other fields are refused. Response 202 for a new request and 200 for a
repeated one, with Cache-Control: no-store:

```json
{
  "databaseId": "9b2d4f61-0c3e-4a7b-8f15-2e6a9c0d1b34",
  "project": "shop",
  "name": "orders",
  "status": "REQUESTED",
  "storageBytes": 67108864,
  "errorCode": null,
  "createdAt": "2026-12-22T06:00:00Z",
  "updatedAt": "2026-12-22T06:00:00Z",
  "readyAt": null,
  "deletedAt": null
}
```

The request is stored; the database does not exist yet.

| Status | Meaning |
|---|---|
| REQUESTED | Stored, nothing created |
| PROVISIONING | An attempt was started; errorCode names the last failure |
| READY | The database and its role exist |
| FAILED | Given up; errorCode names the reason |
| DELETING | Deletion was confirmed |
| DELETED | The database and its role no longer exist |

### GET /api/v1/projects/{project}/databases/{databaseId}

Response 200 with the same object.

### GET /api/v1/projects/{project}/databases

| Parameter | Rule |
|---|---|
| limit | 1 to 100, default 50 |
| after | databaseId of the last database of the previous page |

Response 200. Databases are ordered by the time of their request and
then by their identifier. Deleted ones stay listed as history.
nextAfter is null on the last page:

```json
{"databases": [], "nextAfter": null}
```

| Status | Code | Condition |
|---:|---|---|
| 400 | INVALID_REQUEST | Malformed body, unknown field, missing key, malformed identifier |
| 400 | VALIDATION_FAILED | Value outside the rules above |
| 401 | AUTHENTICATION_FAILED | No operator token and no active project token |
| 403 | ACCESS_DENIED | Token of a different project, whether the named one exists or not |
| 404 | RESOURCE_NOT_FOUND | Unknown project, or no such database in it |
| 409 | IDEMPOTENCY_CONFLICT | Key used for different content |
| 409 | DATABASE_NAME_IN_USE | Name used by another database of the project |
| 409 | DATABASE_LIMIT_REACHED | The project cannot have more databases |
| 409 | STORAGE_CAPACITY_EXHAUSTED | The storage pool cannot reserve storageBytes |
| 503 | PROVISIONING_DISABLED | CLOUDFORGE_PROVISIONING_ENABLED is not true |

| Variable | Default | Meaning |
|---|---|---|
| CLOUDFORGE_PROVISIONING_ENABLED | false | Accept new databases |
| CLOUDFORGE_PROVISIONING_MAX_DATABASES_PER_PROJECT | 5 | Databases of a project that are not deleted, 1 to 1000 |
| CLOUDFORGE_PROVISIONING_STORAGE_CAPACITY_BYTES | 107374182400 | Capacity that all databases may reserve together, at least 33554432 |
| CLOUDFORGE_PROVISIONING_STORAGE_MEASURE_INTERVAL_MS | 60000 | Pause between measurements of the sizes, 1000 to 86400000 |

## D6.02 - Provisioning Results

The API is unchanged. Requests now reach READY when provisioning is
enabled and the managed instance is configured.

| errorCode | Meaning | Further attempts |
|---|---|---|
| SERVER_UNAVAILABLE | No connection, refused login or the instance is starting or stopping | Yes |
| SERVER_ERROR | The managed instance refused a statement | Yes |
| OPERATION_BUSY | Another attempt works on the same database | Yes |
| PLATFORM_SERVER | The settings name the platform database server | Yes, after the settings are fixed |
| ROLE_NOT_RESTRICTED | The configured role is a superuser | Yes, after the settings are fixed |
| UNEXPECTED_OBJECT | An object with the generated name was not created by CloudForge | No, FAILED at once |
| OPERATION_INTERRUPTED | The last attempt never reported a result and no attempt is left | No |

While PROVISIONING, errorCode names the last failed attempt. After
the last attempt the database is FAILED with that reason.

| Variable | Default | Meaning |
|---|---|---|
| CLOUDFORGE_PROVISIONING_MAX_ATTEMPTS | 8 | Attempts before FAILED, 1 to 100 |
| CLOUDFORGE_PROVISIONING_OPERATION_TIMEOUT_SECONDS | 120 | Time after which another attempt may take over, 60 to 3600 |
| CLOUDFORGE_PROVISIONING_WORKER_ENABLED | true | Run the worker in this instance |
| CLOUDFORGE_PROVISIONING_WORKER_INTERVAL_MS | 2000 | Pause between cycles |
| CLOUDFORGE_MANAGED_POSTGRES_HOST | 127.0.0.1 | Managed instance |
| CLOUDFORGE_MANAGED_POSTGRES_PORT | 5434 | Managed instance |
| CLOUDFORGE_MANAGED_POSTGRES_DATABASE | postgres | Database for administration on the managed instance |
| CLOUDFORGE_PROVISIONER_USER | cloudforge_provisioner | Restricted role |
| CLOUDFORGE_PROVISIONER_PASSWORD | none | Required when provisioning is enabled |

## D6.03 - Credentials

The operator token, or an active token of the project in the path, is
required. See ADR-224 and ADR-225.

### POST /api/v1/projects/{project}/databases/{databaseId}/credentials

No body. Sets a new password of a READY database and returns it once.
Response 200 with Cache-Control: no-store:

```json
{
  "databaseId": "9b2d4f61-0c3e-4a7b-8f15-2e6a9c0d1b34",
  "host": "127.0.0.1",
  "port": 5434,
  "database": "cfdb_9b2d4f610c3e4a7b8f152e6a9c0d1b34",
  "username": "cfrole_9b2d4f610c3e4a7b8f152e6a9c0d1b34",
  "password": "<43 characters, shown only here>",
  "issuedAt": "2026-12-22T06:00:05Z"
}
```

The password is not stored and cannot be read again. Asking again
replaces it and ends every session that logged in with the earlier
password. host and port are those the Control Plane uses for the
managed instance.

| Status | code | Meaning |
|---|---|---|
| 404 | RESOURCE_NOT_FOUND | No such project, or no such database in it |
| 409 | DATABASE_NOT_READY | The database is not READY |
| 409 | DATABASE_BUSY | Another operation works on the database; repeat |
| 502 | MANAGED_SERVER_ERROR | The managed instance did not complete it, or its objects were changed outside CloudForge |
| 503 | MANAGED_SERVER_UNAVAILABLE | The managed instance cannot be reached or used |
| 503 | PROVISIONING_DISABLED | Provisioning is not enabled |

After a 502 or 503 the earlier password may have stopped working;
ask again.

The database object gains credentialsIssuedAt, the time of the last
password or null; it never contains a password.

## D6.04 - Deletion and Reconciliation

See ADR-226 and ADR-227.

### DELETE /api/v1/projects/{project}/databases/{databaseId}

The operator token or a token of the project.

```json
{"name": "orders"}
```

Response 202 with the database in DELETING, or 200 with the database
as it is when it is already DELETING or DELETED; Cache-Control:
no-store. The worker ends the login and the sessions, drops the
database and the role and sets DELETED with deletedAt. A deletion that
finds an object CloudForge did not create, or uses up its attempts,
ends as FAILED with errorCode and can be asked again.

| Status | code | Meaning |
|---|---|---|
| 400 | CONFIRMATION_MISMATCH | The name is not the name of this database |
| 400 | VALIDATION_FAILED | No name |
| 400 | INVALID_REQUEST | Another field, or a body that is not JSON |
| 404 | RESOURCE_NOT_FOUND | No such project, or no such database in it |
| 409 | DATABASE_BUSY | An attempt of provisioning is running; repeat |
| 503 | PROVISIONING_DISABLED | Provisioning is not enabled |

### GET /api/v1/provisioning/reconciliation

The operator token only. Nothing is changed. Response 200 with
Cache-Control: no-store:

```json
{
  "checkedAt": "2026-12-22T06:10:00Z",
  "pending": 0,
  "failed": [{"databaseId": "...", "project": "shop", "name": "orders", "errorCode": "UNEXPECTED_OBJECT"}],
  "missing": [{"databaseId": "...", "project": "shop", "name": "events", "objects": ["database"]}],
  "orphaned": ["cfrole_..."],
  "unmarked": ["cfdb_..."]
}
```

| Field | Meaning |
|---|---|
| pending | Provisionings and deletions the worker has not finished |
| failed | Databases that were given up, with the reason |
| missing | READY databases whose database or role no longer exists |
| orphaned | Objects with the marker of a database that was deleted or never stored |
| unmarked | Objects with a generated name but without their marker, which CloudForge never changes |

503 MANAGED_SERVER_UNAVAILABLE when the managed instance cannot be
used.

## D6.05 - Storage

See ADR-228 and ADR-229. Sizes are in bytes. Reserved capacity is
accounting; the measured size is reported and no quota is enforced.

### GET /api/v1/projects/{project}/storage

The operator token or a token of the project. Response 200 with
Cache-Control: no-store, the allocations that are not released:

```json
{
  "project": "shop",
  "reservedBytes": 134217728,
  "usedBytes": 7930403,
  "allocations": [
    {"databaseId": "...", "name": "orders", "status": "ATTACHED", "requestedBytes": 67108864, "usedBytes": 7930403, "measuredAt": "2026-12-22T06:10:00Z"},
    {"databaseId": "...", "name": "events", "status": "RESERVED", "requestedBytes": 67108864, "usedBytes": null, "measuredAt": null}
  ]
}
```

| Status | Meaning |
|---|---|
| RESERVED | Reserved when the database was requested |
| ATTACHED | The database became ready |
| RELEASED | The database was deleted; not listed |

401 without a token, 403 with a token of another project, 404
RESOURCE_NOT_FOUND for an unknown project.

### GET /api/v1/provisioning/storage

The operator token only. Response 200 with Cache-Control: no-store:

```json
{
  "pool": "managed-postgres",
  "backend": "MANAGED_POSTGRES",
  "capacityBytes": 107374182400,
  "reservedBytes": 134217728,
  "availableBytes": 107240964672,
  "usedBytes": 7930403,
  "allocations": 2,
  "unmeasured": 1,
  "overReservation": [{"databaseId": "...", "project": "shop", "name": "orders", "requestedBytes": 67108864, "usedBytes": 90234880, "measuredAt": "2026-12-22T06:10:00Z"}]
}
```

| Field | Meaning |
|---|---|
| capacityBytes | CLOUDFORGE_PROVISIONING_STORAGE_CAPACITY_BYTES |
| reservedBytes | Sum of the allocations that are not released |
| availableBytes | Capacity that can still be reserved |
| usedBytes | Sum of the last measured sizes |
| unmeasured | Allocations without a measurement yet |
| overReservation | Databases whose measured size is larger than their reservation |

## D6.09 - Operational Metrics

See ADR-231. Each endpoint answers only a monitoring token whose
SHA-256 hash is CLOUDFORGE_MONITORING_TOKEN_HASH; the operator,
gateway, node, project and broker tokens are refused, and the
monitoring token is refused everywhere else. The answer is 200 in
the Prometheus text format, Content-Type
text/plain; version=0.0.4; charset=utf-8, with Cache-Control:
no-store. Counters start at zero when a process starts.

### GET /api/v1/monitoring/metrics

The Control Plane. 401 AUTHENTICATION_FAILED, "Monitoring
authentication failed", with WWW-Authenticate: Bearer, without the
monitoring token. /actuator/prometheus and /actuator/metrics are not
exposed.

| Metric | Type | Labels | Meaning |
|---|---|---|---|
| cloudforge_command_results_total | counter | type, outcome | First result of a command; a repeated result is not counted |
| cloudforge_command_duration_seconds | histogram | type, outcome | From the creation of the command to its result; buckets 1, 5, 15, 30, 60, 120 and 300 s |
| cloudforge_provisioning_attempts_total | counter | operation, outcome, reason | Provisioning and deletion attempts of the worker |
| cloudforge_provisioning_attempt_duration_seconds | histogram | operation, outcome | Duration of an attempt; buckets 0.1, 0.5, 1, 5, 15 and 60 s |
| cloudforge_nodes | gauge | status | Nodes per status |
| cloudforge_commands | gauge | status | Commands per status |
| cloudforge_workloads | gauge | desired, observed | Deployments per desired and observed state; none before the first observation |
| cloudforge_managed_databases | gauge | status | Managed databases per status |
| cloudforge_storage_capacity_bytes | gauge | | Capacity of the storage pool |
| cloudforge_storage_reserved_bytes | gauge | | Bytes reserved by allocations that are not released |
| cloudforge_state_sampled_at_seconds | gauge | | Time of the last successful sample |
| cloudforge_state_samples_total | counter | outcome | Samples of the state, succeeded or failed |

The deployment duration is cloudforge_command_duration_seconds with
type workload_start. A command result counts once, under its type and
its outcome succeeded or failed. A provisioning attempt counts only
if the worker still owned the database; reason is none for a success
and the failure reason otherwise. The state gauges come from one
read-only snapshot of PostgreSQL every
CLOUDFORGE_MONITORING_STATE_REFRESH_MS; they are NaN until the first
sample, and a failed sample keeps the last values.

| Label | Values |
|---|---|
| type | no_op, workload_start, workload_stop, workload_restart |
| outcome | succeeded, failed |
| operation | provision, delete |
| reason | none, server_unavailable, server_error, operation_busy, platform_server, role_not_restricted, unexpected_object, object_missing |
| status of cloudforge_nodes | registering, ready, suspect, unreachable, draining, disabled, removed |
| status of cloudforge_commands | pending, claimed, succeeded, failed, reconciling, cancelled, expired |
| desired | running, stopped |
| observed | none, absent, created, running, exited |
| status of cloudforge_managed_databases | requested, provisioning, ready, failed, deleting, deleted |

| Variable | Default | Meaning |
|---|---|---|
| CLOUDFORGE_MONITORING_TOKEN_HASH | empty | 64 lowercase hexadecimal characters; empty refuses every metrics request |
| CLOUDFORGE_MONITORING_STATE_ENABLED | true | Sample the state gauges |
| CLOUDFORGE_MONITORING_STATE_REFRESH_MS | 15000 | Pause between two samples, 1000 to 3600000 |

### Liveness and readiness

GET /actuator/health/liveness and GET /actuator/health/readiness
answer without a token, 200 with {"status":"UP"} or 503 with
{"status":"DOWN"}, without details. Liveness contains only the state
of the process, so an outage of PostgreSQL does not make a
supervisor restart a healthy process; readiness adds the platform
database. The database check borrows a connection within the pool's
timeouts and validates it within 2 seconds, so readiness answers 503
instead of hanging when PostgreSQL accepts connections but does not
answer. /actuator/health keeps all indicators. Node, workload and
managed database health are not probes; they are in the APIs and in
the state gauges.

### GET /gateway/metrics

The gateway. 401 AUTHENTICATION_FAILED without the monitoring token,
405 METHOD_NOT_ALLOWED for other methods than GET and HEAD.

| Metric | Type | Labels | Meaning |
|---|---|---|---|
| cloudforge_gateway_errors_total | counter | error | Error answers of the gateway, by error code |
| cloudforge_gateway_forwarded_total | counter | outcome | Requests forwarded to a backend |
| cloudforge_gateway_forward_duration_seconds | summary | | Count and sum of the forwarding times |
| cloudforge_gateway_routes | gauge | | Routes of the last route table |
| cloudforge_gateway_backends | gauge | state | Backends per health state |
| cloudforge_gateway_requests_in_flight | gauge | | Requests being answered |

### GET /broker/metrics

The broker. 401 UNAUTHORIZED without the monitoring token, 405
METHOD_NOT_ALLOWED for other methods than GET and HEAD.

| Metric | Type | Labels | Meaning |
|---|---|---|---|
| cloudforge_broker_errors_total | counter | error | Error answers of the broker, by error code |
| cloudforge_broker_requests_total | counter | outcome | API requests, succeeded or failed |
| cloudforge_broker_request_duration_seconds | summary | | Count and sum of the API request times |
| cloudforge_broker_topics | gauge | | Topics |
| cloudforge_broker_partitions | gauge | | Partitions of all topics |
| cloudforge_broker_partitions_unavailable | gauge | | Partitions that cannot be read or written |
| cloudforge_broker_requests_in_flight | gauge | | Requests being answered |

The gateway and the broker read CLOUDFORGE_MONITORING_TOKEN_HASH at
start; a value that is not 64 hexadecimal characters stops them with
exit code 2 and the message "CLOUDFORGE_MONITORING_TOKEN_HASH must
have 64 hexadecimal characters", without the value.

## D6.10 - Request IDs and Audit

See ADR-232.

### X-Request-Id

Every answer of the Control Plane carries X-Request-Id. A request
may send one X-Request-Id of 8 to 64 characters from letters,
digits, dots, underscores, colons and hyphens, starting with a
letter or digit; it is kept. A missing, repeated or malformed value
is replaced by a new UUID. The gateway applies the same rule to a
forwarded request, sends the ID to the backend and returns it to the
client in place of any X-Request-Id of the backend.

### Audited requests

| Action | Request |
|---|---|
| PROJECT_TOKEN_ISSUE | POST /api/v1/projects/{project}/tokens |
| PROJECT_TOKEN_REVOKE | DELETE /api/v1/projects/{project}/tokens/{tokenId} |
| DATABASE_CREATE | POST /api/v1/projects/{project}/databases |
| DATABASE_DELETE | DELETE /api/v1/projects/{project}/databases/{databaseId} |
| DATABASE_CREDENTIALS_ISSUE | POST /api/v1/projects/{project}/databases/{databaseId}/credentials |

| Outcome | Answer |
|---|---|
| SUCCEEDED | 2xx; no reason |
| DENIED | 403; reason is the error code, ACCESS_DENIED |
| FAILED | Any other error; reason is the error code of the answer |

A request without an accepted token (401) or for a malformed project
name has no actor or project to record: it is written to the log
category cloudforge.audit with outcome NOT_RECORDED and not stored.

### GET /api/v1/audit/events?project={project}&before={eventId}&limit={limit}

The operator token only; 401 AUTHENTICATION_FAILED otherwise.
project and before are optional; limit is 1 to 200, 50 by default.
Response 200 with Cache-Control: no-store, newest first:

```json
{
  "events": [
    {
      "id": "...",
      "occurredAt": "2026-12-23T08:00:00Z",
      "requestId": "0f8e9a3c-1d2b-4c5d-8e7f-001122334455",
      "actorType": "PROJECT_TOKEN",
      "actorId": "...",
      "project": "shop",
      "action": "DATABASE_CREATE",
      "resourceId": "...",
      "outcome": "SUCCEEDED",
      "reason": null
    }
  ],
  "nextBefore": null
}
```

| Field | Meaning |
|---|---|
| actorType | OPERATOR, or PROJECT_TOKEN with the token ID as actorId |
| resourceId | The token or database created or named in the path; null if none |
| nextBefore | Value of before for the next page; null on the last page |

400 VALIDATION_FAILED for a limit outside 1 to 200, a malformed
project name or a before that names no event.

| Metric | Type | Labels | Meaning |
|---|---|---|---|
| cloudforge_audit_events_total | counter | outcome | Audit events stored |
| cloudforge_audit_write_failures_total | counter | | Audit events that could not be stored |

| Variable | Default | Meaning |
|---|---|---|
| CLOUDFORGE_AUDIT_RETENTION_ENABLED | true | Delete events after the retention |
| CLOUDFORGE_AUDIT_RETENTION_DAYS | 90 | Age after which an event is deleted, 1 to 3650 |
| CLOUDFORGE_AUDIT_RETENTION_INTERVAL_MS | 3600000 | Pause between two deletion runs, 1000 to 86400000 |
| CLOUDFORGE_AUDIT_BATCH_SIZE | 1000 | Events deleted per transaction, 1 to 10000; at most 100 batches per run |
| CLOUDFORGE_LOG_FORMAT | empty | Empty for plain text; ecs or logstash for one JSON object per line |

## D7.02 - Release Ports and Configuration

Every service listens on a loopback address. The release keeps the
ports, variables and contracts of Day 06.

| Service | Address | Variables |
|---|---|---|
| Control Plane | 127.0.0.1:8080, CLOUDFORGE_SERVER_ADDRESS and CLOUDFORGE_SERVER_PORT | .env.example |
| Gateway | 127.0.0.1:8090, CLOUDFORGE_GATEWAY_HOST and CLOUDFORGE_GATEWAY_PORT | D4.01 to D4.10 |
| Message broker | 127.0.0.1:8091, CLOUDFORGE_BROKER_HOST and CLOUDFORGE_BROKER_PORT | D5.01 to D5.11 |
| Node Agent | No listener; CLOUDFORGE_CONTROL_PLANE_URL | D2.01 to D3.10 |
| Platform PostgreSQL, development | 127.0.0.1:5433 | .env.example |
| Managed PostgreSQL | 127.0.0.1:5434 | infrastructure/managed-postgres |
| Prometheus and Grafana, on request | 127.0.0.1:9090 and 127.0.0.1:3000 | scripts/start-monitoring.sh |

The Control Plane connects to
jdbc:postgresql://POSTGRES_HOST:POSTGRES_PORT/POSTGRES_DB, by default
127.0.0.1:5433/cloudforge as user cloudforge; the password has no
default and comes only from POSTGRES_PASSWORD. Node timeouts default to
a heartbeat every 10 s, SUSPECT after 30 s and UNREACHABLE after 60 s;
provisioning operations time out after 120 s. Every variable read by
application.yml is listed in .env.example. The only profile is test,
used by the automated tests with the database cloudforge_test. The
development database keeps its data in the named volume
cloudforge_postgres_data and the managed instance in
cloudforge_managed_postgres_data;
neither is removed by the project scripts.

Unsafe settings stop a service at start instead of being corrected:
the gateway and the broker exit with code 2 for a listener that is not
loopback, a malformed limit or an invalid token hash; the broker exits
with code 3 for a shared, network or memory file system and for a
damaged offsets journal; the Control Plane refuses to start when the
provisioning settings name the platform database server or lack the
provisioner password, and never provisions with a superuser login. An
empty token hash refuses every request of its kind.

## D7.03 - Command-Line Client

scripts/cloudforge.sh calls the deployment API of D3.05 to D3.08
and adds no endpoint.

| Command | Request | Success |
|---|---|---|
| health | GET /actuator/health/readiness | 200 |
| deploy | POST /api/v1/deployments with a new or the given Idempotency-Key | 201, or 200 for a repeated key |
| status | GET /api/v1/deployments/{id} | 200 |
| stop, restart | POST /api/v1/deployments/{id}/stop or /restart with a new Idempotency-Key | 202 |
| --wait | GET /api/v1/deployments/{id} once a second until the last operation of the expected type has finished | SUCCEEDED |
| enroll | issue-enrollment-token of the Control Plane jar, or in the Control Plane container of CLOUDFORGE_COMPOSE_PROJECT since D7.04, then the Agent jar | Inventory accepted without reconciliation |

Arguments are checked before a request: names as in D3.05, CPU
and memory as whole numbers, ports from 1 to 65535 as
HOST:CONTAINER, an image without a URL scheme, UUIDs for
deployment IDs and keys. A refusal prints the HTTP status, the
error code and the message of the Control Plane. The token is
handed to curl as configuration on its standard input, so it is
in no process argument; plain HTTP is refused for any address
other than a loopback one.

## D7.04 - Release Stack Configuration

infrastructure/release/.env.example lists every setting of the release
stack. Required: POSTGRES_PASSWORD, CLOUDFORGE_OPERATOR_TOKEN_HASH,
CLOUDFORGE_GATEWAY_TOKEN with its hash CLOUDFORGE_GATEWAY_TOKEN_HASH, and
CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH; Compose refuses to start without
them. CLOUDFORGE_SERVER_PORT,
CLOUDFORGE_GATEWAY_PORT, CLOUDFORGE_BROKER_PORT and
CLOUDFORGE_RELEASE_DB_PORT move the listeners, which stay on 127.0.0.1.
Every other setting keeps the default of its service. Health checks:

| Service | Check | Interval, timeout, retries, start period |
|---|---|---|
| postgres | pg_isready | 5 s, 5 s, 12, 30 s |
| control-plane | GET /actuator/health/readiness | 10 s, 5 s, 3, 90 s |
| gateway | GET /gateway/health | 10 s, 5 s, 3, 30 s |
| message-broker | GET /broker/health | 10 s, 5 s, 3, 30 s |
| managed-postgres | pg_isready | 5 s, 5 s, 12, 30 s |

## D7.06 - Failure Behaviour of the Release Stack

The release stack passes CLOUDFORGE_PROVISIONING_MAX_ATTEMPTS (default
8, 1 to 100) to the Control Plane. No endpoint, status or error code
changed. The failure behaviour that clients and operators observe,
measured by scripts/verify-faults.sh:

| Fault | Observed behaviour |
|---|---|
| Node Agent killed | Its containers keep running; deployments are still accepted and their start commands stay PENDING; the node becomes UNREACHABLE after the unreachable timeout (60 s by default) and needs reconciliation; the Agent restarted with its stored identity reconciles, keeps the running containers and executes the pending commands once |
| Workload container removed outside CloudForge | Observed state ABSENT with desired state RUNNING; a stop completes and releases the reservation |
| Workload container killed outside CloudForge | Observed state EXITED; a restart starts the same container again |
| Control Plane killed | Workloads keep answering; the gateway keeps its last route table and keeps forwarding; after the restart the deployments are unchanged, the node is READY again and commands complete. After an outage longer than the suspect timeout (30 s by default) the stored status is still READY, but operations on the node answer 409 NODE_NOT_ELIGIBLE until the next heartbeat arrives |
| Gateway killed | Requests through the gateway are refused; workloads answer on their own ports; after the restart the gateway forwards again |
| Every backend of a route failing | 503 NO_HEALTHY_BACKEND after three failed health probes, one a second; forwarding resumes after two successful probes |
| Broker killed with an incomplete record at the end of a log | The broker removes the incomplete bytes at start, keeps every acknowledged record and committed offset, and appends after the recovered end |
| Managed PostgreSQL unavailable | Database requests stay REQUESTED and spend no attempt; the Control Plane logs "Managed server cannot be used" and continues when it can be used again |
| Managed PostgreSQL refusing a provisioning step | Each attempt fails with errorCode SERVER_ERROR; after the configured attempts the database is FAILED; deleting it removes the role the attempts created |

docker kill counts as a manual stop, so Docker does not apply the
on-failure restart policy to it; a killed service is started again
with docker compose up -d --wait.

## D7.07 - Concurrency and Security Behaviour

No endpoint, status or error code changed. The answers below were
measured by scripts/verify-concurrency.sh on the release stack, with
every competing request released together.

| Competing requests | Answers |
|---|---|
| Eight deployments, free CPU for two | 201 for two, 409 NO_SUITABLE_NODE for six; the reserved CPU never exceeds the free capacity |
| Six deployments of one host port | 201 for one, 409 for five; one active reservation of the port |
| One Idempotency-Key sent eight times | 201 once and 200 for the repeats, all naming the same deployment, also when the first request took the last free capacity or the port |
| Six restarts of one deployment | 202 for one, 409 OPERATION_IN_PROGRESS for five; one RESTART command |
| Stops and restarts of one deployment | 202 for one, 409 OPERATION_IN_PROGRESS for the others |
| Twenty publishers of one partition | 200 for all; the offsets are contiguous and every batch stays together and in order |
| Ten commits of one group | 200 or 409 OFFSET_REGRESSION; the committed offset ends at the highest one |
| Eight database requests, limit five | 202 for five, 409 DATABASE_LIMIT_REACHED for three |
| Twelve project token requests, limit ten | 201 for ten, 409 TOKEN_LIMIT_REACHED for two |

| Request | Answer |
|---|---|
| Missing, wrong, gateway or monitoring token on the operator API | 401 |
| Basic credentials instead of a bearer token | 401 with WWW-Authenticate: Bearer |
| Operator token on the gateway routes, node heartbeat with the operator token or without a token | 401 |
| Project token on another project | 403 ACCESS_DENIED |
| Project token on its project tokens or on deployments | 401 |
| Revoked or expired project token | 401 |
| Missing Idempotency-Key, or one that is not a UUID | 400 INVALID_REQUEST |
| Deployment sent as text/plain | 415 UNSUPPORTED_MEDIA_TYPE |
| privileged or env in a deployment | 400 INVALID_REQUEST |
| Image with a URL scheme or with credentials, project name with SQL | 400 VALIDATION_FAILED |
| Gateway path with plain or encoded dot segments | 400 |
| Gateway request naming another destination (absolute form) | 400 |
| Gateway body over 1 MiB | 413 |
| Gateway client sending X-Forwarded-For without a trusted proxy | Charged to its connection address; the rate limit still applies |
| Broker client creating a topic, or reading another client's topic | 403, or 404 TOPIC_NOT_FOUND |

Authenticated Control Plane answers carry Cache-Control: no-store, and
error answers carry no stack trace.

## D7.11 - Release API Examples

The exchanges below were captured on 2026-12-28 from the release stack
of infrastructure/release/compose.yml with the managed profile, built
from main at b4b33bd, with one enrolled Node Agent. Status codes,
headers and bodies are as returned; identifiers and times are those of
that run. Tokens appear as <token> and the issued database password as
<password>. The complete contracts, with every error, are in the
sections of each day above.

| Area | Paths | Authentication |
|---|---|---|
| Health | GET /api/v1/health, /actuator/health, /actuator/health/liveness, /actuator/health/readiness | None |
| Deployments | POST /api/v1/deployments; GET /api/v1/deployments/{id}; POST .../stop, .../restart | Operator token; POST needs Idempotency-Key |
| Gateway routes | GET /api/v1/gateway/routes | Gateway token |
| Agents | /api/v1/agents/register, /api/v1/agents/{nodeId}/... | Enrollment token, then the node credential |
| Project tokens | POST, GET /api/v1/projects/{project}/tokens; DELETE .../tokens/{tokenId} | Operator token |
| Managed databases | POST, GET /api/v1/projects/{project}/databases; GET, DELETE .../databases/{id}; POST .../credentials | Operator token or a token of the project |
| Storage, reconciliation and audit | GET /api/v1/projects/{project}/storage (operator or project token); GET /api/v1/provisioning/storage, /api/v1/provisioning/reconciliation, /api/v1/audit/events | Operator token |
| Metrics | GET /api/v1/monitoring/metrics, /gateway/metrics, /broker/metrics | Monitoring token |
| Gateway traffic | ANY /apps/{project}/{application}/... | None; limited per client |
| Broker | /api/v1/topics..., /api/v1/groups/{group}/offsets | Broker administrator or client token |

#### Health

```http
GET /api/v1/health
```

```http
HTTP/1.1 200

{
  "service": "CloudForge Control Plane",
  "status": "UP",
  "version": "1.0.0",
  "timestamp": "2026-12-28T22:39:42.290686893Z"
}
```

Captured again from the 1.0.0 jar in D7.12; the version is the one
of the build.

#### Deploy a container

```http
POST /api/v1/deployments
Authorization: Bearer <token>
Idempotency-Key: 03a7b877-5011-43cd-b23e-d5114d5f94b1
Content-Type: application/json

{
  "project": "shop",
  "application": "web",
  "image": "nginx:alpine",
  "cpuMillicores": 250,
  "memoryMib": 64,
  "hostPort": 18492,
  "containerPort": 80
}
```

```http
HTTP/1.1 201
X-Request-Id: 0bdfccb9-dd0f-40c7-8db8-84d7b4e286b7

{
  "deploymentId": "450a4c3d-4f35-48bf-99dc-9bc85e4ec671",
  "project": "shop",
  "application": "web",
  "releaseNumber": 1,
  "image": "nginx:alpine",
  "cpuMillicores": 250,
  "memoryMib": 64,
  "hostPort": 18492,
  "containerPort": 80,
  "createdAt": "2026-12-28T16:46:59.728581Z",
  "workloadId": "f004b6df-63d7-4735-8ce0-68ac4bf666dc",
  "nodeId": "087a8006-96dd-410a-a657-b14daee93be3",
  "desiredState": "RUNNING",
  "observedState": null,
  "observedAt": null,
  "lastOperation": {
    "commandId": "5cc3b057-2bb1-4a44-a92d-d8ed184e177d",
    "type": "WORKLOAD_START",
    "status": "PENDING",
    "attempts": 0,
    "errorCode": null,
    "createdAt": "2026-12-28T16:46:59.728581Z",
    "completedAt": null
  }
}
```

#### Read the deployment once the container runs

```http
GET /api/v1/deployments/450a4c3d-4f35-48bf-99dc-9bc85e4ec671
Authorization: Bearer <token>
```

```http
HTTP/1.1 200

{
  "deploymentId": "450a4c3d-4f35-48bf-99dc-9bc85e4ec671",
  "project": "shop",
  "application": "web",
  "releaseNumber": 1,
  "image": "nginx:alpine",
  "cpuMillicores": 250,
  "memoryMib": 64,
  "hostPort": 18492,
  "containerPort": 80,
  "createdAt": "2026-12-28T16:46:59.728581Z",
  "workloadId": "f004b6df-63d7-4735-8ce0-68ac4bf666dc",
  "nodeId": "087a8006-96dd-410a-a657-b14daee93be3",
  "desiredState": "RUNNING",
  "observedState": "RUNNING",
  "observedAt": "2026-12-28T16:47:05.116746Z",
  "lastOperation": {
    "commandId": "5cc3b057-2bb1-4a44-a92d-d8ed184e177d",
    "type": "WORKLOAD_START",
    "status": "SUCCEEDED",
    "attempts": 1,
    "errorCode": null,
    "createdAt": "2026-12-28T16:46:59.728581Z",
    "completedAt": "2026-12-28T16:47:04.320204Z"
  }
}
```

#### Repeat the deployment with the same Idempotency-Key

```http
POST /api/v1/deployments
Authorization: Bearer <token>
Idempotency-Key: 03a7b877-5011-43cd-b23e-d5114d5f94b1
Content-Type: application/json

{
  "project": "shop",
  "application": "web",
  "image": "nginx:alpine",
  "cpuMillicores": 250,
  "memoryMib": 64,
  "hostPort": 18492,
  "containerPort": 80
}
```

```http
HTTP/1.1 200

{
  "deploymentId": "450a4c3d-4f35-48bf-99dc-9bc85e4ec671",
  "project": "shop",
  "application": "web",
  "releaseNumber": 1,
  "image": "nginx:alpine",
  "cpuMillicores": 250,
  "memoryMib": 64,
  "hostPort": 18492,
  "containerPort": 80,
  "createdAt": "2026-12-28T16:46:59.728581Z",
  "workloadId": "f004b6df-63d7-4735-8ce0-68ac4bf666dc",
  "nodeId": "087a8006-96dd-410a-a657-b14daee93be3",
  "desiredState": "RUNNING",
  "observedState": "RUNNING",
  "observedAt": "2026-12-28T16:47:05.116746Z",
  "lastOperation": {
    "commandId": "5cc3b057-2bb1-4a44-a92d-d8ed184e177d",
    "type": "WORKLOAD_START",
    "status": "SUCCEEDED",
    "attempts": 1,
    "errorCode": null,
    "createdAt": "2026-12-28T16:46:59.728581Z",
    "completedAt": "2026-12-28T16:47:04.320204Z"
  }
}
```

The same deployment is returned; no second container is started.

#### A request without a token

```http
GET /api/v1/deployments/450a4c3d-4f35-48bf-99dc-9bc85e4ec671
```

```http
HTTP/1.1 401
WWW-Authenticate: Bearer

{
  "timestamp": "2026-12-28T16:47:05.269717988Z",
  "status": 401,
  "code": "AUTHENTICATION_FAILED",
  "message": "Operator authentication failed",
  "path": "/api/v1/deployments/{deploymentId}"
}
```

#### A deployment larger than any node

```http
POST /api/v1/deployments
Authorization: Bearer <token>
Idempotency-Key: 14f151e4-ea5d-47d0-aeb2-3126ac38889c
Content-Type: application/json

{
  "project": "shop",
  "application": "big",
  "image": "nginx:alpine",
  "cpuMillicores": 512000,
  "memoryMib": 64
}
```

```http
HTTP/1.1 409

{
  "timestamp": "2026-12-28T16:47:05.295842805Z",
  "status": 409,
  "code": "NO_SUITABLE_NODE",
  "message": "No node can run the workload: {INSUFFICIENT_CPU=1}",
  "path": "/api/v1/deployments"
}
```

#### Routes for the gateway

```http
GET /api/v1/gateway/routes
Authorization: Bearer <token>
```

```http
HTTP/1.1 200

{
  "generatedAt": "2026-12-28T16:47:07.900364269Z",
  "routes": [
    {
      "project": "shop",
      "application": "web",
      "backends": [
        {
          "deploymentId": "450a4c3d-4f35-48bf-99dc-9bc85e4ec671",
          "hostPort": 18492,
          "createdAt": "2026-12-28T16:46:59.728581Z"
        }
      ]
    }
  ]
}
```

#### The application through the gateway

```http
GET /apps/shop/web/
```

```http
HTTP/1.1 200
Content-Type: text/html
X-Request-Id: b8c79753-8eaf-428c-8e51-e07c6ef8fc0d

<!DOCTYPE html> ... the nginx welcome page of the backend
```

#### An unknown route on the gateway

```http
GET /apps/shop/missing/
```

```http
HTTP/1.1 404

{
  "timestamp": "2026-12-28T16:47:07.914349436Z",
  "status": 404,
  "code": "ROUTE_NOT_FOUND",
  "message": "No route matches the request"
}
```

#### Above the rate limit of the client

```http
GET /apps/shop/web/
```

```http
HTTP/1.1 429
Retry-After: 1

{
  "timestamp": "2026-12-28T16:47:08.384550874Z",
  "status": 429,
  "code": "RATE_LIMITED",
  "message": "The request rate limit was exceeded"
}
```

#### Stop the deployment

```http
POST /api/v1/deployments/450a4c3d-4f35-48bf-99dc-9bc85e4ec671/stop
Authorization: Bearer <token>
Idempotency-Key: 65a531a2-8513-40ba-ad20-39df0c96487d
```

```http
HTTP/1.1 202

{
  "deploymentId": "450a4c3d-4f35-48bf-99dc-9bc85e4ec671",
  "project": "shop",
  "application": "web",
  "releaseNumber": 1,
  "image": "nginx:alpine",
  "cpuMillicores": 250,
  "memoryMib": 64,
  "hostPort": 18492,
  "containerPort": 80,
  "createdAt": "2026-12-28T16:46:59.728581Z",
  "workloadId": "f004b6df-63d7-4735-8ce0-68ac4bf666dc",
  "nodeId": "087a8006-96dd-410a-a657-b14daee93be3",
  "desiredState": "STOPPED",
  "observedState": "RUNNING",
  "observedAt": "2026-12-28T16:47:05.116746Z",
  "lastOperation": {
    "commandId": "a9d175ca-f086-44f2-8684-2ccd7592d969",
    "type": "WORKLOAD_STOP",
    "status": "PENDING",
    "attempts": 0,
    "errorCode": null,
    "createdAt": "2026-12-28T16:47:11.442607Z",
    "completedAt": null
  }
}
```

#### Create a topic (administrator)

```http
POST /api/v1/topics
Authorization: Bearer <token>
Content-Type: application/json

{
  "name": "orders",
  "partitions": 2,
  "owner": "shop-client"
}
```

```http
HTTP/1.1 201

{
  "name": "orders",
  "partitions": 2,
  "owner": "shop-client",
  "createdAt": "2026-12-28T16:47:11.530Z"
}
```

#### Publish records (owner)

```http
POST /api/v1/topics/orders/records
Authorization: Bearer <token>
Content-Type: application/json

{
  "partition": 0,
  "records": [
    {
      "eventId": "order-1",
      "value": "b3JkZXItMQ=="
    },
    {
      "eventId": "order-2",
      "value": "b3JkZXItMg=="
    }
  ]
}
```

```http
HTTP/1.1 200

{
  "topic": "orders",
  "partition": 0,
  "baseOffset": 0,
  "lastOffset": 1,
  "count": 2,
  "timestamp": "2026-12-28T16:47:11.580Z"
}
```

#### Fetch records

```http
GET /api/v1/topics/orders/partitions/0/records?offset=0
Authorization: Bearer <token>
```

```http
HTTP/1.1 200

{
  "topic": "orders",
  "partition": 0,
  "records": [
    {
      "offset": 0,
      "timestamp": "2026-12-28T16:47:11.580Z",
      "eventId": "order-1",
      "value": "b3JkZXItMQ=="
    },
    {
      "offset": 1,
      "timestamp": "2026-12-28T16:47:11.580Z",
      "eventId": "order-2",
      "value": "b3JkZXItMg=="
    }
  ],
  "nextOffset": 2,
  "logEndOffset": 2
}
```

#### Commit an offset for a group

```http
POST /api/v1/groups/readers/offsets
Authorization: Bearer <token>
Content-Type: application/json

{
  "topic": "orders",
  "offsets": [
    {
      "partition": 0,
      "offset": 2
    }
  ]
}
```

```http
HTTP/1.1 200

{
  "group": "readers",
  "topic": "orders",
  "offsets": [
    {
      "partition": 0,
      "offset": 2
    }
  ]
}
```

#### Read the committed offsets

```http
GET /api/v1/groups/readers/offsets?topic=orders
Authorization: Bearer <token>
```

```http
HTTP/1.1 200

{
  "group": "readers",
  "topic": "orders",
  "offsets": [
    {
      "partition": 0,
      "offset": 2
    }
  ]
}
```

#### The administrator reading records

```http
GET /api/v1/topics/orders/partitions/0/records?offset=0
Authorization: Bearer <token>
```

```http
HTTP/1.1 403

{
  "timestamp": "2026-12-28T16:47:11.606041556Z",
  "status": 403,
  "code": "FORBIDDEN",
  "message": "The caller may not perform this action"
}
```

#### Issue a project token

```http
POST /api/v1/projects/shop/tokens
Authorization: Bearer <token>
Content-Type: application/json

{
  "lifetimeDays": 30
}
```

```http
HTTP/1.1 201
Cache-Control: no-store

{
  "tokenId": "5ffd75c5-a596-436c-acc3-e694e7321a4e",
  "project": "shop",
  "token": "<token>",
  "createdAt": "2026-12-28T16:47:11.624387Z",
  "expiresAt": "2027-01-27T16:47:11.624387Z"
}
```

#### Request a managed database

```http
POST /api/v1/projects/shop/databases
Authorization: Bearer <token>
Idempotency-Key: 159b2e9a-ec58-47fb-9df8-09f399c7e353
Content-Type: application/json

{
  "name": "orders",
  "storageBytes": 33554432
}
```

```http
HTTP/1.1 202

{
  "databaseId": "ae49395b-7935-4669-b720-ca027d351e79",
  "project": "shop",
  "name": "orders",
  "status": "REQUESTED",
  "storageBytes": 33554432,
  "errorCode": null,
  "createdAt": "2026-12-28T16:47:11.699516Z",
  "updatedAt": "2026-12-28T16:47:11.699516Z",
  "readyAt": null,
  "deletedAt": null,
  "credentialsIssuedAt": null
}
```

#### Read the managed database

```http
GET /api/v1/projects/shop/databases/ae49395b-7935-4669-b720-ca027d351e79
Authorization: Bearer <token>
```

```http
HTTP/1.1 200

{
  "databaseId": "ae49395b-7935-4669-b720-ca027d351e79",
  "project": "shop",
  "name": "orders",
  "status": "READY",
  "storageBytes": 33554432,
  "errorCode": null,
  "createdAt": "2026-12-28T16:47:11.699516Z",
  "updatedAt": "2026-12-28T16:47:13.240505Z",
  "readyAt": "2026-12-28T16:47:13.240505Z",
  "deletedAt": null,
  "credentialsIssuedAt": null
}
```

#### Issue database credentials

```http
POST /api/v1/projects/shop/databases/ae49395b-7935-4669-b720-ca027d351e79/credentials
Authorization: Bearer <token>
```

```http
HTTP/1.1 200

{
  "databaseId": "ae49395b-7935-4669-b720-ca027d351e79",
  "host": "127.0.0.1",
  "port": 15636,
  "database": "cfdb_ae49395b79354669b720ca027d351e79",
  "username": "cfrole_ae49395b79354669b720ca027d351e79",
  "password": "<password>",
  "issuedAt": "2026-12-28T16:47:13.907166Z"
}
```

#### Delete the managed database (confirmed by name)

```http
DELETE /api/v1/projects/shop/databases/ae49395b-7935-4669-b720-ca027d351e79
Authorization: Bearer <token>
Content-Type: application/json

{
  "name": "orders"
}
```

```http
HTTP/1.1 202

{
  "databaseId": "ae49395b-7935-4669-b720-ca027d351e79",
  "project": "shop",
  "name": "orders",
  "status": "DELETING",
  "storageBytes": 33554432,
  "errorCode": null,
  "createdAt": "2026-12-28T16:47:11.699516Z",
  "updatedAt": "2026-12-28T16:47:13.959370Z",
  "readyAt": "2026-12-28T16:47:13.240505Z",
  "deletedAt": null,
  "credentialsIssuedAt": "2026-12-28T16:47:13.907166Z"
}
```

## D8.01 - Dashboard Read API

Read-only endpoints for the web dashboard of Day 08. Each needs the
operator token (Authorization: Bearer <token>) and answers 401
AUTHENTICATION_FAILED with WWW-Authenticate: Bearer without it; a node
credential, a project token, the gateway token or the monitoring token
is refused the same way. Every answer carries Cache-Control: no-store.
None of them changes anything, and no migration was added (ADR-241).

The administrative node queries of ADR-055 were held back until an
administrator token existed; the operator token of D6 is that token,
so GET /api/v1/nodes and GET /api/v1/nodes/{nodeId} are now exposed
with the DTOs and the paging that Day 01 defined and tested.

| Method | Path | Parameters | Answer |
|---|---|---|---|
| GET | /api/v1/nodes | page (0), size (20, 1 to 100), status (a NodeStatus) | NodePageResponse: nodes newest first; REMOVED nodes only when asked for by status |
| GET | /api/v1/nodes/{nodeId} | | NodeQueryResponse, the 25 fields of ADR-055 |
| GET | /api/v1/nodes/{nodeId}/metrics | minutes (60, 1 to 10080), limit (1000, 1 to 2000) | The newest stored samples of the window, oldest first |
| GET | /api/v1/deployments | project, before (a deployment ID), limit (50, 1 to 100) | Deployments newest first, each as GET /api/v1/deployments/{id} answers it |
| GET | /api/v1/deployments/{deploymentId}/activity | limit (50, 1 to 200) | Releases of its application, its commands and the reported container states, newest first |
| GET | /api/v1/projects | after (a project name), limit (100, 1 to 200) | Projects in name order with their counts |
| GET | /api/v1/overview | days (14, 1 to 90) | Counts, capacity, commands per day and alerts |

### Errors

| HTTP | Code | When |
|---|---|---|
| 400 | VALIDATION_FAILED | A parameter outside its range, a project name that is not valid, before naming no deployment; the message names the rule, not the value |
| 400 | INVALID_REQUEST | A parameter of the wrong type: a status that is not a NodeStatus, an ID that is not a UUID |
| 401 | AUTHENTICATION_FAILED | No operator token |
| 404 | RESOURCE_NOT_FOUND | Unknown node ("Node was not found") or deployment ("Deployment was not found") |

### Node metrics

The heartbeat stores one sample a minute by default
(CLOUDFORGE_NODE_METRICS_SAMPLE_INTERVAL_SECONDS) and keeps samples for
7 days (CLOUDFORGE_METRIC_RETENTION_DAYS), so the longest window is
10080 minutes.

| Field | Meaning |
|---|---|
| nodeId, from, to | The node and the window, to being the time of the request |
| truncated | true when the window holds more than limit samples; the oldest are left out |
| samples[] | sampledAt, cpuUsagePercent, cpuCapacityMillicores, memoryUsedMib, memoryCapacityMib, diskFreeMib and diskCapacityMib (null when not reported), runningWorkloads |

### Deployment list

nextBefore names the last deployment of the page when another page
follows, otherwise it is null; pass it as before. The order is the
creation time, then the ID, both descending.

### Deployment activity

| Field | Set for |
|---|---|
| kind | RELEASE, COMMAND or STATE |
| occurredAt | All: the creation of the release or command, the recording of the state |
| releaseNumber, image | RELEASE |
| commandId, commandType, commandStatus, attempts, errorCode, completedAt | COMMAND; errorCode is the one of the last attempt |
| observedState, source, exitCode | STATE: what the Agent reported, STATUS_REPORT or INVENTORY |

Fields of another kind are null. A command result does not set the
observed state; only a status report or an inventory of the Agent
does (D3).

### Projects

| Field | Meaning |
|---|---|
| name, createdAt | The project, created by its first deployment |
| applications, deployments | How many it has |
| runningDeployments | Deployments that should run and were last reported running |
| managedDatabases | Databases that are not deleted |

nextAfter names the last project of the page when another follows.

### Overview

Removed nodes and deleted databases are not counted. Days are UTC
days; from is the first day of the window, today included.

| Field | Meaning |
|---|---|
| generatedAt, from | Time of the answer, first day of commandsPerDay |
| nodes | total, ready, suspect, unreachable, other |
| deployments | total; running (should run, reported running); notRunning (should run, not reported running); stopped |
| projects | Number of projects |
| managedDatabases | total, ready, failed |
| capacity[] | Per node in name order, at most 100: nodeId, nodeName, status, cpuCapacityMillicores, cpuReservedMillicores, memoryCapacityMib, memoryReservedMib; reserved is the sum of the active reservations |
| commandsPerDay[] | day, type, count of the commands created; days without commands are left out |
| alerts[] | At most 50, errors first and then the newest: severity, kind, subjectId, subject, since |
| alertsTotal | All alerts found, at most 200 of each kind |

| Alert kind | Severity | Raised when |
|---|---|---|
| NODE_UNREACHABLE | ERROR | The node is UNREACHABLE |
| NODE_SUSPECT | WARNING | The node is SUSPECT |
| NODE_RECONCILIATION_REQUIRED | WARNING | The node is READY but its inventory was not reconciled |
| WORKLOAD_NOT_RUNNING | ERROR | The deployment should run and is not reported running, no command of it is active, and no start or restart succeeded in the last two minutes without a report since |
| COMMAND_FAILED | WARNING | A command FAILED or EXPIRED in the last 24 hours |
| DATABASE_FAILED | ERROR | Provisioning of a managed database FAILED |

The subject is the node name for node alerts and project/application
or project/database otherwise; a command without a deployment names
its node.

Illustrative answer of GET /api/v1/overview?days=1, shortened:

```json
{
  "generatedAt": "2026-12-29T05:57:41.722285996Z",
  "from": "2026-12-29",
  "nodes": {"total": 2, "ready": 1, "suspect": 0, "unreachable": 1, "other": 0},
  "deployments": {"total": 2, "running": 1, "notRunning": 1, "stopped": 0},
  "projects": 1,
  "managedDatabases": {"total": 0, "ready": 0, "failed": 0},
  "capacity": [
    {"nodeId": "2a85430b-ebfb-4e0c-85a6-1451a682630d", "nodeName": "node-1",
     "status": "READY", "cpuCapacityMillicores": 1500,
     "cpuReservedMillicores": 500, "memoryCapacityMib": 1536,
     "memoryReservedMib": 128}
  ],
  "commandsPerDay": [{"day": "2026-12-29", "type": "WORKLOAD_START", "count": 2}],
  "alerts": [
    {"severity": "ERROR", "kind": "NODE_UNREACHABLE",
     "subjectId": "32063a2f-ab3f-4cc0-b08f-65fecb849270",
     "subject": "node-2", "since": "2026-12-29T05:57:41.719420Z"},
    {"severity": "WARNING", "kind": "COMMAND_FAILED",
     "subjectId": "f947309f-63f2-4607-b65d-cf33fa6d3f32",
     "subject": "shop/broken", "since": "2026-12-29T05:57:41.711193Z"}
  ],
  "alertsTotal": 3
}
```
