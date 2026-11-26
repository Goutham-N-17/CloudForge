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
The Common module and initial Spring Boot Control Plane are implemented.

## Documentation

See the docs directory for architecture, API contracts, database design,
engineering decisions and development progress.


## Running the Control Plane

Build the application:

    .\mvnw.cmd -B clean verify

Start the executable JAR:

    java -jar control-plane/target/control-plane-0.1.0-SNAPSHOT.jar

Available endpoints:

- http://127.0.0.1:8080/api/v1/health
- http://127.0.0.1:8080/actuator/health

The initial application does not require PostgreSQL.

## Automated Testing

Run all implemented tests:

    .\mvnw.cmd -B verify

Current automated tests verify the custom health API,
Actuator health API and unknown endpoint handling.

## Continuous Integration

The GitHub Actions workflow builds the application
and runs automated tests using Java 21 on Ubuntu.

Remote CI verification is pending.
