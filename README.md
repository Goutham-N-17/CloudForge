# CloudForge

CloudForge is a Java-based distributed infrastructure orchestration
platform designed to simplify application deployment, node management,
resource scheduling and infrastructure operations.

## Project Status

Under active development.

Current phase: Day 1 - Control Plane and Database.

## Planned Capabilities

- Authenticated node registration and heartbeat monitoring
- Distributed node management
- Durable command execution
- Capacity-aware workload scheduling
- Docker container orchestration
- Load balancing and rate limiting
- Persistent event streaming
- Managed database provisioning
- Infrastructure monitoring

These capabilities are planned and will be marked as implemented
only after successful verification.

## Technology Stack

- Java 21 LTS
- Apache Maven 3.9.16
- Maven Wrapper
- Spring Boot
- PostgreSQL
- Flyway
- Docker Engine
- Docker Compose
- GitHub Actions
- JUnit

## Repository Structure

| Directory | Responsibility |
|---|---|
| common | Shared contracts and utilities |
| control-plane | Central management server |
| node-agent | Node management and command execution |
| gateway | Load balancing and rate limiting |
| message-broker | Persistent event streaming |
| infrastructure | Infrastructure configuration |
| tests | System integration tests |
| docs | Technical documentation |

## Build

Windows:

    .\mvnw.cmd -B verify

Linux:

    ./mvnw -B verify

## Development Status

The development environment and root Maven project have been verified.
Application modules are not yet implemented.

## Documentation

See the docs directory for architecture, API contracts, database design,
engineering decisions and development progress.
