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

## Planned Components

- Node registration and heartbeat management.
- Authentication and enrollment.
- Persistent PostgreSQL storage.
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
Database integration and agent communication are pending.
