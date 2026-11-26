# CloudForge Architecture Decisions

## ADR-001: Modular Monolith

Status: Accepted

The Control Plane will use a modular monolith architecture
to reduce infrastructure complexity while maintaining
clear functional boundaries.

## ADR-002: Java and Spring Boot

Status: Accepted

Java 21 LTS and Spring Boot 3.5.16 provide a consistent
backend development environment.

## ADR-003: Maven Monorepo

Status: Accepted

Related CloudForge components will reside in one repository.
Maven Wrapper pins the build environment to Maven 3.9.16.

## ADR-004: Agent-Initiated Polling

Status: Accepted

Node Agents will initiate communication with the Control
Plane through REST APIs.

## ADR-005: Hybrid Workload Reporting

Status: Accepted

Use lightweight heartbeats, separate workload status
updates and periodic full inventory reconciliation.

## ADR-006: Package by Feature

Status: Selected for implementation

Organize Control Plane source code by functional domain.

## ADR-007: Local Development Network

Status: Selected for implementation

Bind the initial HTTP server to localhost.
Expose only the Actuator health endpoint over HTTP.

## ADR-008: Continuous Integration

Status: Configured; remote execution pending

Use GitHub Actions, Ubuntu runners, Microsoft Java 21
and Maven Wrapper to build and test the application.

## ADR-009: Automated API Testing

Status: Implemented

Use JUnit 5, Spring Boot Test and MockMvc for initial
application context and REST endpoint testing.
