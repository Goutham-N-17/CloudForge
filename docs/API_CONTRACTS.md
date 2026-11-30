# CloudForge API Contracts

## Base URL

http://127.0.0.1:8080

## Implemented Endpoints

### GET /api/v1/health

Purpose: Verify basic Control Plane responsiveness.

Authentication: Not required.

Success status: HTTP 200 OK.

Example response:

    {
        "service": "CloudForge Control Plane",
        "status": "UP",
        "version": "0.1.0-SNAPSHOT",
        "timestamp": "2026-11-26T07:11:05Z"
    }

### GET /actuator/health

Purpose: Spring Boot application health monitoring.

Authentication: Not required in the current bootstrap.

Success status: HTTP 200 OK.

Example response:

    {
        "status": "UP"
    }

## Planned Endpoints

| Method | Endpoint | Purpose |
|---|---|---|
| POST | /api/v1/agents/register | Register a node |
| POST | /api/v1/agents/{nodeId}/heartbeat | Report node health |
| GET | /api/v1/nodes | List registered nodes |
| GET | /api/v1/nodes/{nodeId} | Retrieve node information |

Planned endpoints are not implemented yet.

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
