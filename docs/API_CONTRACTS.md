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
