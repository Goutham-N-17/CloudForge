# CloudForge Development Progress

## Day 01 - Control Plane and Database

Date: 2026-11-25

### Completed

- [x] D1.01 - Environment verification
- [x] D1.02 - Java 21 and Maven setup
- [x] D1.03 - WSL2, Docker Engine and Docker Compose

### In Progress

- [x] D1.04 - GitHub repository and Maven parent project

### Pending

- [x] D1.05 - Java programming essentials
- [x] D1.06 - Spring Boot Control Plane
- [x] D1.07 - PostgreSQL configuration
- [ ] D1.08 - Database schema and repositories
- [ ] D1.09 - Authentication and Agent enrollment
- [ ] D1.10 - Node registration and heartbeat APIs
- [ ] D1.11 - Node health monitoring
- [ ] D1.12 - Automated tests, CI and daily handoff

## Verified Development Environment

| Component | Version |
|---|---|
| Java | 21.0.13.1 LTS |
| Maven | 3.9.16 |
| Maven Wrapper | 3.3.4 |
| Git | 2.55.0 |
| Ubuntu | 24.04 LTS |
| Docker Engine | 29.10.1 |
| Docker Compose | 5.8.0 |

## Verification Results

- Java compilation and execution: PASSED
- Docker hello-world execution: PASSED (exit code 0)
- Maven parent validation: PASSED
- Maven Wrapper validation: PASSED
- Ubuntu package database checks: PASSED
- Automated application tests: NOT STARTED

## Environment Decisions

- Java and Maven run natively on Windows.
- Docker Engine runs inside WSL2 Ubuntu.
- Existing Java 23 installation is preserved.
- Existing Windows PostgreSQL installations are preserved.
- CloudForge PostgreSQL host port 5433 is proposed.

## Outstanding Items

- Jenkins APT repository temporarily disabled due to signing key error.
- Ubuntu automatic update timers have been restored.
- Manually downloaded Maven archive checksum not verified.
- PostgreSQL port 5433 availability not yet verified.
- Application modules not yet implemented.
- No Git commits or GitHub CI runs verified yet.


## Progress Update - 2026-11-26

### Repository

- GitHub repository initialized and synchronized.
- Initial commit: 1585b48.
- Feature branch: feature/control-plane-bootstrap.

### Java Learning

All eight learning exercises completed and verified.

### Control Plane Bootstrap

- Spring Boot parent configured.
- Common module implemented.
- NodeStatus enum implemented.
- Control Plane Maven module implemented.
- Package architecture established.
- Application YAML configuration created.
- Executable Spring Boot JAR generated.
- Custom health endpoint verified.
- Actuator health endpoint verified.
- GitHub Actions CI workflow created.

### Automated Testing

- Tests executed: 3
- Passed: 3
- Failures: 0
- Errors: 0
- Skipped: 0
- Test execution time: 4.755 seconds
- Latest clean verify build: SUCCESS
- Total build time: 12.990 seconds

### Outstanding Items

- Remote CI execution and pull request merge.
- PostgreSQL connectivity.
- Database migrations and persistence.
- Authentication and agent enrollment.
- Node registration and heartbeat processing.
- Explicit Mockito Java agent configuration.
- Branch protection configuration.

## D1.06 Completion - 2026-11-26

Status: COMPLETED

### Implementation

- Spring Boot Control Plane implemented.
- Common module implemented.
- Two health endpoints verified.
- Three automated integration tests passed.
- GitHub Actions CI operational.
- Pull request #1 successfully merged.

### Git Checkpoint

- Branch: main
- Feature commit: e2ca218
- Merge commit: ab3d3e4

### Final Verification

- Post-merge Maven build: SUCCESS
- Build duration: 13.624 seconds
- Automated tests: 3 passed, 0 failed
- Feature branch CI: SUCCESS (35 seconds)
- Pull request CI: SUCCESS (39 seconds)
- Main branch CI: SUCCESS (43 seconds)

### Next Task

D1.07 - PostgreSQL database integration.

### Known Technical Debt

- Explicit Mockito Java agent configuration.
- GitHub Actions commit-SHA pinning.
- Branch protection configuration.

### Development Checkpoint

Day 1 tasks completed: 6 of 12.
No functional blockers reported.

## D1.07 - PostgreSQL Integration

Date: 2026-11-27
Branch: feature/postgresql-integration
Status: Locally verified; remote CI verification pending.

### Completed Implementation

- PostgreSQL 17 Docker Compose configuration.
- Persistent Docker volume and dedicated network.
- Local database port configuration on 5433.
- Database authentication verification.
- Container recreation and data persistence verification.
- Spring Data JPA integration.
- PostgreSQL JDBC driver integration.
- HikariCP connection pooling.
- Hibernate configuration.
- Flyway schema management.
- Development and test database separation.
- Application and test JVM timezone configuration.
- Five database integration tests.
- Three existing health endpoint tests.
- PostgreSQL-enabled GitHub Actions workflow.

### Verification Results

- PostgreSQL version: 17.12.
- Development database: cloudforge.
- Testing database: cloudforge_test.
- Custom health endpoint: UP.
- Actuator health endpoint: UP.
- Database persistence after container recreation: PASS.
- Flyway schema history initialization: PASS.
- Database session timezone: UTC.
- Automated tests executed: 8.
- Automated tests passed: 8.
- Failures: 0.
- Errors: 0.
- Skipped tests: 0.
- Maven clean verify: BUILD SUCCESS.
- Full build duration: 16.237 seconds.

### Problems Encountered and Resolved

1. PostgreSQL TCP connectivity temporarily unavailable.
   Connectivity was restored before application startup.

2. PostgreSQL rejected the JVM timezone Asia/Calcutta.
   Resolved by configuring the application JVM and
   Maven Surefire test JVM to use UTC.

3. Docker commands executed in Windows PowerShell.
   Resolved by executing Docker commands inside Ubuntu WSL2.

### Outstanding Technical Debt

- Local PostgreSQL role has administrative privileges.
- Development and test databases share credentials.
- PostgreSQL local authentication includes trust rules.
- Production database TLS is not configured.
- Database backup and recovery procedures are pending.
- PostgreSQL image digest pinning is pending.
- Mockito dynamic Java agent warnings require future review.
- GitHub Actions version references are not pinned to SHAs.
- Jenkins APT repository remains disabled.
- Maven archive checksum verification remains pending.

### Remaining Work

- Final documentation and code review.
- Git commit and feature branch push.
- Pull request creation.
- Remote CI verification.
- Merge into main and synchronize local repository.

### Next Major Milestone

D1.08 - Database Schema, Entities and Repositories.

At the D1.07 completion checkpoint, application tables,
constraints, indexes, JPA entities and repositories
were not yet implemented.

See the subsequent D1.08 section for implementation
and verification results.
### D1.07 Final Completion

Completion date: 2026-11-27
Status: COMPLETED

Feature branch: feature/postgresql-integration
Feature commit: 09adde0
Pull request: #3
Main merge commit: 09df690

Remote CI verification:

| Workflow | Trigger | Duration | Result |
|---|---|---|---|
| CI #6 | Feature branch push | 64 seconds | PASS |
| CI #7 | Pull request | 83 seconds | PASS |
| CI #8 | Main branch merge | 75 seconds | PASS |

- All eight local automated tests passed.
- All three PostgreSQL-enabled CI workflows passed.
- Pull Request #3 merged successfully.
- Local main synchronized with origin/main.
- Working tree verified clean.

D1.07 completion gate satisfied.

Day 1 major milestones completed: 7/12.

Next milestone:
D1.08 - Database Schema, Entities and Repositories.

---

## D1.08 - Database Schema, Entities and Repositories

Development period: 2026-11-27 to 2026-11-28.

Status: IMPLEMENTED AND LOCALLY VERIFIED.

Feature branch: feature/database-schema.

Base commit: 09df690.

### Objectives

- Design and freeze the CloudForge Core database schema.
- Implement versioned Flyway migrations.
- Implement JPA entities and domain-level validation.
- Implement Spring Data JPA repositories.
- Verify database constraints and concurrency behaviour.
- Maintain development documentation.
- Integrate the implementation through GitHub Actions.

### Subproblem Progress

| Subproblem | Description | Status |
|---|---|---|
| D1.08.1 | Core entity identification | COMPLETED |
| D1.08.2 | Database schema design and approval | COMPLETED |
| D1.08.3 | Flyway migration implementation | COMPLETED |
| D1.08.4 | JPA entity implementation | COMPLETED |
| D1.08.5 | Spring Data repository implementation | COMPLETED |
| D1.08.6 | Automated persistence testing | COMPLETED |
| D1.08.7 | Documentation, Git and CI verification | IN PROGRESS |

### Database Implementation

Migration: V1__create_core_schema.sql.

Migration checksum: -1550451169.

Migration size: 19,616 bytes.

Migration lines: 632.

| Database object | Count |
|---|---:|
| Application tables | 4 |
| Columns | 53 |
| Named constraints | 37 |
| Indexes | 15 |
| Primary keys | 4 |
| Foreign keys | 3 |
| Unique constraints | 5 |
| Check constraints | 25 |

Implemented tables:

- nodes
- node_metrics
- enrollment_tokens
- node_credentials

The V1 migration was successfully applied to both the
development and test databases.

### JPA Entity Implementation

- Node
- NodeMetric
- EnrollmentToken
- NodeCredential

Implemented entity capabilities:

- UUID and identity-based identifier generation.
- Explicit column and relationship mappings.
- UTC timestamp persistence.
- Node optimistic versioning.
- Initial node lifecycle configuration.
- Heartbeat epoch and sequence comparison.
- Resource capacity and utilization validation.
- Enrollment token expiration and consumption.
- Credential ownership and revocation.
- Credential usage update eligibility.

### Repository Implementation

| Repository | Custom methods |
|---|---:|
| NodeRepository | 9 |
| NodeMetricRepository | 8 |
| EnrollmentTokenRepository | 10 |
| NodeCredentialRepository | 12 |
| Total | 39 |

Implemented repository capabilities:

- Derived Spring Data queries.
- JPQL queries.
- Native PostgreSQL queries.
- Page and Slice pagination.
- Historical metric retrieval.
- Bounded metric retention deletion.
- Pessimistic write locking.
- Conditional credential usage updates.
- Enrollment and credential audit queries.

### Automated Testing

| Test class | Tests | Passed |
|---|---:|---:|
| DatabaseIntegrationTest | 5 | 5 |
| HealthControllerTest | 3 | 3 |
| DatabaseSchemaTest | 9 | 9 |
| NodeRepositoryTest | 15 | 15 |
| NodeMetricRepositoryTest | 15 | 15 |
| EnrollmentTokenRepositoryTest | 20 | 20 |
| NodeCredentialRepositoryTest | 20 | 20 |
| DatabaseConstraintTest | 24 | 24 |
| DatabaseConcurrencyTest | 8 | 8 |
| Total | 119 | 119 |

Complete verification performed on 2026-11-28.

- Maven clean verify: BUILD SUCCESS.
- Total test classes: 9.
- Total tests: 119.
- Passed: 119.
- Failures: 0.
- Errors: 0.
- Skipped: 0.
- Test pass rate: 100 percent.
- Full build duration: 32.134 seconds.
- Executable JAR size: 54.88 MiB.

Test pass rate does not represent code coverage.

### Verified Concurrency Protocols

- Optimistic version conflict detection.
- Pessimistic database row locking.
- Concurrent single-use enrollment token consumption.
- Concurrent credential usage timestamp updates.
- Credential revocation and usage timestamp consistency.
- Concurrent credential rotation serialization.
- Registration transaction rollback.
- Credential rotation transaction rollback.

These tests exercise repository-level persistence
protocols. Production service implementation is pending.

### Database Consistency Verification

| Property | Development | Test |
|---|---|---|
| Database | cloudforge | cloudforge_test |
| Migration version | V1 | V1 |
| Migration checksum | -1550451169 | -1550451169 |
| Migration successful | Yes | Yes |
| Node records | 0 | 0 |
| Metric records | 0 | 0 |
| Enrollment tokens | 0 | 0 |
| Node credentials | 0 | 0 |

All temporary test records were successfully rolled
back or removed through targeted fixture cleanup.

### Build Artifact Evidence

Artifact: control-plane-0.1.0-SNAPSHOT.jar.

SHA-256:

3591512A1B197AF98406076FC1EC2A9120FA602C17A9150136BC460D81BE16AB

This fingerprint identifies the locally verified
build artifact.

### Documentation

Updated documentation:

- ARCHITECTURE.md
- DATABASE_DESIGN.md
- DECISIONS.md
- BENCHMARKS.md
- DEVELOPMENT_PROGRESS.md

Architecture decision records: ADR-001 through ADR-024.

### Outstanding Technical Debt

Existing technical debt from D1.07 remains applicable.

Additional considerations:

- Automated code coverage measurement is pending.
- Production authentication services are pending.
- Credential management requires consistent lock ordering.
- Credential revocation must use fresh entity state.
- Automated historical metric sampling is pending.
- Scheduled metric retention cleanup is pending.
- Full node lifecycle mutation testing is pending.
- Production load and scalability testing is pending.

### Remaining Work

- Complete README updates.
- Review and stage implementation files.
- Create the feature commit.
- Push feature/database-schema.
- Verify GitHub Actions CI.
- Create and review pull request.
- Merge into main.
- Synchronize local main.

### Next Major Milestone

D1.09 - Secure Enrollment and Node Credential Services.

The database persistence foundation is implemented
and locally verified.

D1.08 final completion remains conditional on successful
remote CI verification and integration into main.

### D1.08 Final Completion

Completion date: 2026-11-28.
Status: COMPLETED.

Feature branch: feature/database-schema.
Feature commit: 47688b8.
Pull request: #4.
Main merge commit: a068a34.

Remote CI verification:

| Workflow | Trigger | Duration | Result |
|---|---|---|---|
| CI #9 | Feature branch push | 75 seconds | PASS |
| CI #10 | Pull request | 63 seconds | PASS |
| CI #11 | Main branch merge | 67 seconds | PASS |

Final verification:

- All 119 local automated tests passed together.
- All nine test classes executed successfully.
- Zero test failures, errors or skipped tests.
- All three remote CI workflows passed.
- Pull Request #4 merged successfully.
- Local main synchronized with origin/main.
- Feature commit ancestry verification passed.
- Working tree verified clean.
- Development and test migration checksums match.
- No temporary application records remain.

Detailed remote test reports and artifact contents were
not independently inspected.

D1.08 completion gate satisfied.

Day 1 major milestones completed: 8/12.

Next milestone:

D1.09 - Secure Enrollment and Node Credential Services.

Next feature branch:

feature/secure-enrollment.

---

## D1.09.2 - Java Security Fundamentals

**Status:** COMPLETED

**Completion date:** 2026-11-28

All eight security-specific Java learning exercises completed:

- Exercise 09: Random and SecureRandom.
- Exercise 10: Base64URL encoding.
- Exercise 11: MessageDigest and SHA-256.
- Exercise 12: HexFormat.
- Exercise 13: Strict secret format validation.
- Exercise 14: Instant, Clock and Duration.
- Exercise 15: Secure Java records.
- Exercise 16: Complete in-memory credential lifecycle.

Total Java learning exercises completed: 16 of 16.

The final credential lifecycle simulation passed all 25 checks.

Learning exercises are maintained outside the production repository.

---

## D1.09.3 - Production Security Utilities

**Status:** IMPLEMENTED AND LOCALLY VERIFIED

**Completion date:** 2026-11-28

**Branch:** feature/secure-enrollment

**Base commit:** a068a34

### Subproblem Completion

| Subproblem | Description | Status |
|---|---|---|
| D1.09.3.1 | Repository and environment verification | Completed |
| D1.09.3.2 | SecretGenerator implementation | Completed |
| D1.09.3.3 | SecretHasher implementation | Completed |
| D1.09.3.4 | Automated unit and integration testing | Completed |
| D1.09.3.5 | Regression, artifact verification and documentation | Completed |

### Production Files Added

- control-plane/src/main/java/com/cloudforge/controlplane/security/SecretGenerator.java
- control-plane/src/main/java/com/cloudforge/controlplane/security/SecretHasher.java

### Automated Test Files Added

- control-plane/src/test/java/com/cloudforge/controlplane/security/SecretGeneratorTest.java
- control-plane/src/test/java/com/cloudforge/controlplane/security/SecretHasherTest.java
- control-plane/src/test/java/com/cloudforge/controlplane/security/SecurityComponentsIntegrationTest.java

### Verification Results

- 9 generator unit tests passed.
- 22 hasher unit tests passed.
- 5 Spring Boot security integration tests passed.
- All 36 security tests passed together.
- Full regression build passed all 155 tests across 12 test classes.
- Zero failures, errors or skipped tests.
- Full regression build duration: 48.225 seconds.
- Both production security classes packaged successfully.
- Existing Flyway V1 migration remained unchanged.
- Both development and test databases verified.
- All four application tables contained zero residual records.

### Git Status

Security utility implementation remains uncommitted on feature/secure-enrollment.

A consolidated security implementation commit and CI verification are planned for D1.09.9.

### Remaining Security Work

- Enrollment token service.
- Node credential issuance, rotation and revocation.
- Node authentication service.
- Security response DTOs.
- Security exceptions and configuration.
- Transactional service testing.
- Sensitive database error handling.
- Documentation, Git commit, pull request and CI verification.

### Next Subproblem

D1.09.4 - Enrollment Token Service.

## D1.09.4 - Enrollment Token Service Completion

Date: 2026-11-29

Branch: feature/secure-enrollment

| Subproblem | Status |
|---|---|
| D1.09.4.1 - Security configuration and Clock | Completed |
| D1.09.4.2 - IssuedEnrollmentToken DTO | Completed |
| D1.09.4.3 - Enrollment token exceptions | Completed |
| D1.09.4.4 - Persistent token issuance | Completed |
| D1.09.4.5 - Validation and pessimistic locking | Completed |
| D1.09.4.6 - Transactional token consumption | Completed |
| D1.09.4.7 - Token revocation | Completed |
| D1.09.4.8 - Automated service testing | Completed |
| D1.09.4.9 - Regression and documentation | Completed |

### Verification evidence

- Full clean Maven regression: 275 tests across 22 classes.
- Security regression: 156 tests across 13 classes.
- Zero failures, errors or skipped tests.
- Unit, integration, transaction, concurrency and freshness tests passed.
- Original Flyway migration preserved.
- Both PostgreSQL databases verified clean.
- Packaged Control Plane application successfully started.
- Both health endpoints returned UP.

### Outstanding work and technical debt

- Node Credential Service.
- Node Authentication Service.
- Complete atomic registration including credential issuance.
- Administrative authorization and external API error mapping.
- Production transaction and database lock timeout policy.
- Expiration during actual database lock contention.
- Sensitive database error sanitization.
- Mockito Java agent configuration.
- Exact temporary configuration override values not retained
  in submitted verification evidence.
- Security feature branch commit, push and CI verification.

### Next development task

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
- 381 full regression tests passed across 29 test classes.
- Zero failures, errors or skipped tests.
- Full Maven build completed in 42.435 seconds.
- Verified rollback after failed credential replacement.
- Verified concurrent credential lifecycle operations.
- Resolved stale versioned entity locking defect.
- Original Flyway migration preserved.
- Both packaged application health endpoints returned UP.
- VS Code workspace diagnostics cleared.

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

## D1.09.6 — Node Authentication Service

Status: Completed locally; commit and CI verification pending.

Completion date: 2026-11-30

Branch: feature/secure-enrollment

### Completed subproblems

| Subproblem | Description | Status |
|---|---|---|
| D1.09.6.1 | AuthenticatedNode DTO | Completed |
| D1.09.6.2 | Authentication exceptions | Completed |
| D1.09.6.3 | Authentication service implementation | Completed |
| D1.09.6.4 | Credential usage throttling | Completed |
| D1.09.6.5 | Automated authentication testing | Completed |
| D1.09.6.6 | Regression and documentation | Completed |

### Production files introduced

- auth/dto/AuthenticatedNode.java
- auth/exception/AuthenticationException.java
- auth/exception/NodeAccessDeniedException.java
- auth/service/NodeAuthenticationService.java

### Test files introduced

- auth/dto/AuthenticatedNodeTest.java
- auth/exception/AuthenticationExceptionTest.java
- auth/exception/NodeAccessDeniedExceptionTest.java
- auth/service/NodeAuthenticationServiceTest.java
- auth/service/NodeAuthenticationServiceIntegrationTest.java
- auth/service/NodeAuthenticationTransactionTest.java
- auth/service/NodeAuthenticationConcurrencyTest.java
- auth/service/NodeAuthenticationFreshnessTest.java

Paths above are relative to the corresponding production
or test Control Plane Java package root.

### Verification evidence

- 103 distinct authentication tests passed.
- 365 combined security tests passed.
- 484 full regression tests passed.
- 37 Surefire test classes independently verified.
- Zero failures, errors and skipped tests.
- Full Maven build duration: 41.031 seconds.
- Aggregate Surefire test time: 30.991 seconds.
- Actual PostgreSQL concurrency and freshness checks passed.
- Development and test databases remained clean.
- Original Flyway migration remained unchanged.
- Executable JAR packaging verified.
- Application startup: 9.084 seconds.
- Java process working set: 318.13 MiB.
- Both health endpoints returned UP.
- Graceful shutdown and port release verified.

### Known limitations and technical debt

- HTTP authentication exception mapping remains pending.
- Bearer credential extraction remains pending.
- Protected Node Agent APIs remain under development.
- Authentication returns an identity snapshot.
- State-changing operations require consistent node-first
  lock ordering and authorization revalidation.
- Persistence freshness has been verified under READ
  COMMITTED isolation.
- Sensitive database exception details require sanitization.
- Mockito dynamic Java agent warning remains unresolved.
- Comprehensive secret and vulnerability scanning remains
  pending.
- Remote CI verification remains pending.

### Next subproblem

D1.09.7 — Security exceptions and configuration.

Existing security configuration and exception classes
introduced during earlier subproblems will be reused.

Remaining work will focus on HTTP-layer integration,
safe error responses and security verification without
duplicating completed implementations.


## D1.09.7 — Security Exceptions and Configuration

Status: Completed locally; remote CI verification pending.

Completion date: 2026-11-30

Branch: feature/secure-enrollment

### Completed subproblems

| Subproblem | Description | Status |
|---|---|---|
| D1.09.7.1 | Standard API error design | Completed |
| D1.09.7.2 | API error response DTO | Completed |
| D1.09.7.3 | Global exception handler | Completed |
| D1.09.7.4 | HTTP exception mapping tests | Completed |
| D1.09.7.4.1 | HTTP 406 correction | Completed |
| D1.09.7.5 | Regression and documentation | Completed |

### Production files introduced

- exception/ApiErrorResponse.java
- exception/GlobalExceptionHandler.java

### Test files introduced

- exception/ApiErrorResponseTest.java
- exception/GlobalExceptionHandlerTest.java

### Verification evidence

- 89 new automated error-handling tests passed.
- 128 combined compatibility tests passed.
- 573 complete regression tests passed.
- 39 Surefire test classes independently verified.
- Zero failures, errors and skipped tests.
- Full Maven build duration: 49.233 seconds.
- Aggregate Surefire execution: 38.024 seconds.
- Executable JAR packaging checks passed.
- Five runtime HTTP verification scenarios passed
  on the preceding executable build.
- HTTP 406 secondary serialization failure corrected.
- Sensitive test request values excluded from HTTP responses.
- Maven Wrapper line endings normalized.
- Windows JAR file-lock issue resolved.

### Known limitations

- Protected Node Agent APIs remain pending.
- Bearer credential extraction remains pending.
- Controller advice does not cover every non-MVC error.
- Sensitive database exception logging requires hardening.
- Authentication authorization consistency must be maintained
  during protected state-changing operations.
- Mockito dynamic Java agent warning remains unresolved.
- Comprehensive security scanning remains pending.
- Remote CI verification remains pending.

### Next subproblem

D1.09.8 — Combined security verification.

Reuse the successful 573-test clean regression and existing
security verification evidence.

Complete remaining database integrity and repository checks
before proceeding to D1.09.9.


## D1.09.8 — Combined Security Verification

Status: Completed locally.

Completion date: 2026-11-30

Branch: feature/secure-enrollment

### Consolidated verification

| Test category | Tests passed |
|---|---:|
| Core database and persistence | 119 |
| Cryptography utilities | 36 |
| Enrollment and security configuration | 120 |
| Node Credential Service | 106 |
| Node Authentication Service | 103 |
| HTTP exception handling | 89 |
| Security-related subtotal | 454 |
| Complete regression | 573 |

### Acceptance results

- All 573 automated tests passed.
- All 39 test classes independently verified.
- Zero failures, errors or skipped tests.
- Full Maven build duration: 49.233 seconds.
- Aggregate Surefire execution: 38.024 seconds.
- Five packaged application HTTP scenarios passed.
- Required executable JAR entries verified.
- Targeted packaging safety inspection passed.
- Development and test database application tables empty.
- Flyway migration version 1 unchanged.
- Flyway checksum: -1550451169.
- Zero abandoned database transactions.
- Local environment configuration remains ignored by Git.
- Existing GitHub Actions configuration reviewed.

### Verification strategy

The successful clean regression from D1.09.7 was reused
for combined security verification.

No production code was modified during D1.09.8.

No redundant test execution was required.

### Remaining integration and technical debt

- Protected Node Agent HTTP endpoint implementation.
- Bearer credential extraction.
- State-changing operation authorization consistency.
- Sensitive database exception logging.
- Mockito dynamic Java agent configuration.
- Comprehensive dependency and secret scanning.
- Remote CI verification.

### Next milestone

D1.09.9 — Git commit, pull request and CI verification.


## D1.09 — Security Subsystem Closure

Status: Completed.

Completion date: 2026-11-30.

Feature commit: 781e20a.

Pull request: #5.

Merge commit: 117c2ac.

GitHub Actions workflows:

- CI #12: Passed.
- CI #13: Passed.
- CI #14: Passed.

Local and remote main synchronization verified.

Security commit ancestry verified.

Local regression baseline: 573 tests.


## D1.10.1 — Node API Architecture

Status: Completed.

The user approved all eight API architecture decisions.

The API design is frozen for v1 implementation.

Development branch:

feature/node-registration-heartbeat

Base commit:

117c2ac5b5ca9badaec0c614c795c90ed8196bc7


## D1.10.2 — Request and Response DTO Implementation

Status: Completed locally, subject to final packaged
class inventory confirmation.

Completion date: 2026-11-30.

### Implemented components

- NodeRegistrationRequest
- NodeRegistrationResponse
- NodeHeartbeatRequest
- NodeHeartbeatResponse
- NodeQueryResponse
- NodePageResponse
- JsonConfiguration
- StrictDoubleDeserializer

### Verification

- Registration DTO tests: 13 passed.
- Heartbeat DTO tests: 38 passed.
- Query DTO tests: 22 passed.
- JSON boundary tests: 51 passed.
- Combined DTO tests: 124 passed.
- Complete clean regression: 697 passed.
- Test classes: 43.
- Zero failures, errors or skipped tests.
- Full build duration: 54.444 seconds.
- Aggregate test duration: 35.830 seconds.
- Independent Surefire XML aggregation verified.
- Database integrity verified.
- Original migration unchanged.
- Repository inventory: 12 new Java files.

### Resolved issues

- Incorrect registration test filename.
- Mockito default numeric wrapper values.
- Jackson acceptance of quoted NaN and Infinity.
- Deprecated Jackson parser feature usage.
- PowerShell XML report aggregation failure.

### Remaining technical debt

- Mockito dynamic agent configuration.
- Sensitive database exception logging.
- HTTP request-size restrictions.
- Additional DTO invariant validation where needed.
- Administrative authentication.
- Protected node query endpoints.
- Registration and heartbeat transactional services.

### Next milestone

D1.10.3 — Transactional Node Registration Service.


## D1.10.3 — Transactional Node Registration Service

Status: Completed locally.

Completion date: 2026-12-01.

Branch: feature/node-registration-heartbeat

### Completed subproblems

- D1.10.3.1: Configuration and exceptions.
- D1.10.3.2: Registration service implementation.
- D1.10.3.3: Service unit testing.
- D1.10.3.4: PostgreSQL integration testing.
- D1.10.3.5: Transaction atomicity testing.
- D1.10.3.6: Concurrent registration testing.
- D1.10.3.7: Final regression and documentation.

### Production components

- NodeProperties
- NodeRegistrationException
- NodeRegistrationService

CloudForgeApplication registers NodeProperties.

### Automated test verification

- Configuration tests: 18.
- Registration exception tests: 8.
- Registration unit tests: 35.
- Registration integration tests: 12.
- Registration rollback tests: 7.
- Registration concurrency tests: 7.

New automated tests: 87.

Full regression baseline: 784 tests.

Test classes: 49.

Failures, errors and skipped tests: 0.

Full build duration: 46.495 seconds.

Aggregate test duration: 32.910 seconds.

Independent Surefire XML aggregation passed.

Executable JAR inventory verified.

### Resolved issues

- Mockito spy stubbing intercepted by Spring
  MANDATORY transactional proxies.
- Test infrastructure bean initialization warning.
- Unused UUID import.
- Cached PostgreSQL activity snapshots during
  deterministic contention monitoring.

### Verified guarantees

- Atomic node registration.
- Single-use enrollment tokens.
- Secure credential hash persistence.
- Authentication using newly issued credentials.
- Database-enforced node name uniqueness.
- Rollback after partial registration writes.
- Retry after rollback.
- Preservation of previously committed records.
- Concurrent registration correctness.
- Actual unique constraint contention handling.

### Remaining limitations

- Registration HTTP controller not implemented.
- Node-specific HTTP exception mappings pending.
- Administrative authentication pending.
- Mockito dynamic agent warning.
- Sensitive database exception logging hardening.
- Remote CI verification pending for this feature.
- Deterministic contention tests depend on
  PostgreSQL activity visibility.

### Next milestone

D1.10.4 — Bearer Credential Extraction.


## D1.10.4 — Bearer Credential Extraction

Status: Completed locally.

Completion date: 2026-12-01.

Branch: feature/node-registration-heartbeat

### Completed tasks

- D1.10.4.1: Bearer credential extractor.
- D1.10.4.2: Automated security testing.
- D1.10.4.3: Regression and documentation.

### Implemented files

- auth/web/BearerCredentialExtractor.java
- auth/web/BearerCredentialExtractorTest.java

### Verification

- Focused security tests: 72 passed.
- Complete regression: 856 passed.
- Test classes: 50.
- Zero failures, errors or skipped tests.
- Full build duration: 57.321 seconds.
- Aggregate test duration: 43.974 seconds.
- Independent Surefire XML verification passed.
- Executable JAR inventory verified.
- Database integrity verified.
- No new dependencies or migrations.

### Remaining limitations

- Actual HTTP controller integration pending.
- Network-level header handling pending verification.
- Authenticated heartbeat service pending.
- Remote CI verification pending.

### Next milestone

D1.10.5 — Node Heartbeat Entity Operations.


## D1.10.5 — Node Heartbeat Entity Operations

Status: Completed locally.

Completion date: 2026-12-01.

Branch: feature/node-registration-heartbeat

### Completed tasks

- D1.10.5.1: Heartbeat exceptions and entity mutation.
- D1.10.5.2: Entity validation and scheduling tests.
- D1.10.5.3: PostgreSQL persistence testing.
- D1.10.5.4: Final regression and documentation.

### Production changes

- Modified Node.java.
- Added NodeHeartbeatException.java.
- Corrected reconciliation-aware scheduling eligibility.

### New automated tests

- NodeHeartbeatTest: 76 tests.
- NodeHeartbeatPersistenceTest: 14 tests.

New tests: 90.

Full regression baseline: 946 tests.

Test classes: 52.

Failures, errors and skipped tests: 0.

Full build duration: 49.550 seconds.
Aggregate test duration: 36.340 seconds.

### Verified behavior

- Heartbeat sequence and epoch validation.
- Resource capacity validation.
- Validation before entity mutation.
- Lifecycle state preservation.
- Scheduling eligibility enforcement.
- PostgreSQL heartbeat persistence.
- Hibernate dirty checking.
- Optimistic version increments.
- Rollback after flushing.
- Retry after rollback.
- Nullable disk measurement persistence.
- Separation of latest state and historical metrics.

### Resolved issues

- Duplicate validateHeartbeatIdentity declaration.
- Trailing whitespace in Node.java.

### Remaining limitations

- Authenticated heartbeat service pending.
- Concurrent heartbeat processing pending.
- Historical metric sampling pending.
- HTTP controller and exception mapping integration pending.
- Node lifecycle transitions pending D1.11.
- Mockito dynamic agent warning.
- Remote CI verification pending.

### Next milestone

D1.10.6 — Authenticated Heartbeat Service.


## D1.10.6 — Authenticated Heartbeat Service

Status: Implementation and full regression completed.
Date: 2026-12-01
Branch: feature/node-registration-heartbeat

### Completed tasks

- D1.10.6.1: Metric sampling policy.
- D1.10.6.2: Transactional heartbeat service.
- D1.10.6.3: Service unit tests.
- D1.10.6.4: PostgreSQL integration tests.
- D1.10.6.5: Transaction rollback tests.
- D1.10.6.6: Concurrent heartbeat tests.
- D1.10.6.7: Full clean regression.

### Production components

- Added MetricSamplingPolicy.java.
- Added NodeHeartbeatService.java.
- Extended NodeProperties.java.
- Updated application.yml.
- Updated .env.example.

### Automated verification

New distinct tests: 108.
Full regression baseline: 1054.
Test classes: 57.
Failures: 0.
Errors: 0.
Skipped: 0.

Repeated concurrency executions: 48.
Observed concurrency test failures: 0.

### Verified functionality

- Configurable historical metric sampling.
- Transactional authenticated heartbeat processing.
- Credential usage timestamp throttling.
- Credential rotation and revocation.
- Latest node resource utilization persistence.
- Historical metric persistence.
- Duplicate and stale sequence rejection.
- Database failure rollback.
- Concurrent sequence preservation.
- Concurrent sampling correctness.

### Resolved implementation issues

- NodeProperties constructor compatibility.
- Missing configuration binding property.
- Java configuration syntax error.
- Generic type inference in concurrency tests.
- Trailing whitespace and redundant import.

### Remaining limitations

- Executable JAR checksum verification.
- REST controller implementation.
- Internal node query service.
- HTTP exception mappings.
- Deterministic heartbeat lock contention testing.
- Standalone downstream database failure testing.
- Remote GitHub CI verification.
- Node lifecycle management.
- Historical metric retention.
- Mockito dynamic agent warning.

### Next milestone

D1.10.7 — REST Controllers and Node Query Service.


## D1.10.7 — REST Controllers and Node Query Service

Date: 2026-12-01.
Status: Implemented and locally verified.
Branch: feature/node-registration-heartbeat.

### Completed tasks

- D1.10.7.1: Agent REST controller.
- D1.10.7.2: HTTP exception mappings.
- D1.10.7.3: Internal node query service.
- D1.10.7.4.1: Query service unit tests.
- D1.10.7.4.2: Agent controller HTTP tests.
- D1.10.7.4.3: PostgreSQL query integration tests.
- D1.10.7.5: Full regression and documentation.

### Production components

Added:

- AgentController.java
- NodeQueryService.java
- NodeQueryException.java

Updated:

- GlobalExceptionHandler.java

### Test components

Added:

- NodeQueryServiceTest.java
- AgentControllerTest.java
- NodeQueryIntegrationTest.java

New distinct tests: 82.

Full regression baseline: 1136.
Test classes: 60.
Failures: 0.
Errors: 0.
Skipped: 0.

Independent XML report verification passed.

Executable JAR packaging, SHA256 calculation
and class verification completed.

### Verified capabilities

- Registration HTTP request handling.
- Authenticated heartbeat HTTP request handling.
- Strict JSON processing.
- Request validation.
- Domain exception mapping.
- Sanitized error responses.
- Internal node detail retrieval.
- Pagination and lifecycle status filtering.
- Deterministic sorting.
- Removed node visibility policy.
- Scheduling eligibility representation.

### Remaining limitations

- Full application HTTP-to-database integration.
- Deterministic heartbeat lock contention testing.
- Standalone transaction failure testing.
- Administrative authentication.
- Safe operator enrollment token bootstrap.
- Node lifecycle and health management.
- Historical metric retention.
- Remote GitHub CI verification.
- Mockito dynamic agent warning.

Administrative node query HTTP endpoints remain
deliberately unexposed.

### Next milestone

D1.10.8 — End-to-End API Integration and
Concurrency Verification.


## D1.10.8 — API Integration and Concurrency

Date: 2026-12-02.
Status: Implemented and locally verified.
Branch: feature/node-registration-heartbeat.

### Completed tasks

- D1.10.8.1: Registration API integration.
- D1.10.8.2: Heartbeat API integration.
- D1.10.8.3: Concurrent API requests.
- D1.10.8.4: Deterministic database lock contention.
- D1.10.8.5: Service-owned transaction failure tests.
- D1.10.8.6: Full regression and documentation.

### Added test classes

- NodeRegistrationApiIntegrationTest.java
- NodeHeartbeatApiIntegrationTest.java
- AgentApiConcurrencyTest.java
- AgentApiLockContentionTest.java
- AgentApiRollbackTest.java

### Verification results

New distinct integration tests: 58.

Full regression baseline: 1194.

Test classes: 65.
Failures: 0.
Errors: 0.
Skipped: 0.

Independent Surefire XML verification: passed.

Database contention markers: 4.
Transaction failure markers: 5.

Executable JAR packaging and SHA256 verification
completed successfully.

Both application databases verified clean.

Flyway migration remains unchanged.

### Verified capabilities

- Full application registration processing.
- Full application heartbeat processing.
- Registration-issued credential authentication.
- Concurrent registration protection.
- Concurrent heartbeat sequence protection.
- Historical metric sampling under concurrency.
- Deterministic PostgreSQL row lock contention.
- Credential revocation visibility after locking.
- Independent node heartbeat processing.
- Service-owned transaction rollback.
- Recovery after database failures.
- Sanitized HTTP error responses.

### Production changes

No additional production Java changes,
dependencies or database migrations were
required during D1.10.8.

### Remaining limitations

- Actual network socket verification.
- Safe operator enrollment token bootstrap.
- Administrative authentication and query endpoints.
- Node lifecycle and health management.
- Historical metric retention.
- Remote GitHub CI verification.
- Mockito dynamic agent warning.
- Production performance benchmarks.

### Next milestone

D1.10.9 — Runtime API Verification,
Git Commit and GitHub CI.


## D1.10.9 — Operator Bootstrap and Runtime Verification

Date: 2026-12-02.
Branch: feature/node-registration-heartbeat.

Status: Runtime verified. Security review and
remote CI verification pending.

### Completed tasks

- D1.10.9.1: Operator command and tests.
- D1.10.9.2.1: Full regression and packaging.
- D1.10.9.2.2: Packaged operator execution.
- D1.10.9.2.3: HTTP server startup.
- D1.10.9.2.4: Registration and heartbeat verification.
- D1.10.9.2.5: Runtime cleanup.

### Added production component

EnrollmentTokenCommand.java

### Added test components

EnrollmentTokenCommandTest.java
EnrollmentTokenCommandIntegrationTest.java

### Verification

Full regression: 1238 tests passed.
Test classes: 67.
Production Java files: 45.

Packaged CLI issued a valid enrollment token.

Real HTTP registration succeeded.

Two authenticated heartbeats succeeded.

Duplicate and unauthenticated heartbeat requests
were rejected with the expected HTTP statuses.

Latest node state and historical metrics were
independently verified using PostgreSQL.

Runtime database records were removed.

Both development and test databases are empty.

### Remaining limitations

- Administrative authentication.
- Administrative HTTP query endpoints.
- HTTPS and TLS.
- API rate limiting.
- Node health lifecycle transitions.
- Workload inventory reconciliation.
- Historical metric retention.
- Remote GitHub CI verification.
- Mockito dynamic agent warning.

The precise cause of the initial runtime
registration HTTP 401 remains unconfirmed.

### Next milestone

Complete security review and Git preparation.

Commit and push the feature branch.

Verify GitHub CI and merge the pull request.

Proceed to D1.11 node lifecycle management.

## D1.11 — Node Lifecycle and Health Management

**Date:** December 2, 2026

**Branch:** feature/node-lifecycle-health

**Status:** Implementation and local verification complete; GitHub CI and merge pending.

### Completed implementation

- D1.11.1: Lifecycle architecture and configuration decisions.
- D1.11.2: Node entity lifecycle operations and persistence validation.
- D1.11.3: Heartbeat-driven lifecycle transitions and recovery protection.
- D1.11.4: Automatic node health monitoring with bounded candidate processing.
- D1.11.5: Time-aware scheduling eligibility.
- D1.11.6: Historical metric retention and automatic cleanup.
- D1.11.7: Scheduler isolation, concurrency, transaction rollback and complete regression.
- D1.11.8: Local runtime verification, cleanup, source review and documentation.

### Newly implemented production components

1. HealthMonitorProperties
2. MetricRetentionProperties
3. SchedulingConfiguration
4. NodeLifecycleException
5. NodeHealthPolicy
6. NodeHealthService
7. NodeHealthMonitor
8. MetricRetentionService
9. MetricRetentionScheduler

### Verification evidence

- Complete local regression: 1,444 passing tests across 78 suites.
- New automated tests: 206.
- Build duration: approximately 65 seconds.
- Executable JAR generated successfully.
- Live registration, heartbeat activation, automatic health transitions and recovery verified.
- Live historical metric retention verified.
- Concurrent heartbeat and lifecycle locking scenarios verified.
- Lifecycle rollback and metric deletion batch atomicity verified.
- Development and test database cleanup verified.
- No new database migrations or Maven dependencies.
- Preliminary changed-file secret scan returned zero findings.

### Known limitations and deferred work

- Administrative authentication and administrative node-management HTTP endpoints.
- Real node-agent runtime and workload command processing.
- Workload inventory reconciliation.
- Actual workload scheduler integration.
- Distributed scheduler coordination.
- Explicit database lock timeouts.
- Production TLS, request limits and rate limiting.
- Comprehensive security and dependency vulnerability scanning.
- Consistent dependency injection and source formatting improvements.

### Pending delivery tasks

- Final documentation review.
- Stage implementation and documentation changes.
- Create feature branch commit.
- Push feature branch.
- Verify GitHub Actions CI.
- Create and merge pull request.
- Synchronize local main branch.

### Next milestone

D1.12 — Final Day 01 delivery verification and development handoff for Day 02.

## D1.12 — Final Day 01 Delivery and Handoff

**Date:** December 2, 2026

**Implementation status:** Complete for the mandatory Day 01 acceptance gates.

**Verified implementation commit:**

`b5081676a37a3cccd77977ba6ee4359ab9f78d5c`

### Delivery verification

- Pull request #7 successfully merged into main.
- CloudForge CI executions #18, #19 and #20 passed.
- Local main synchronized with origin/main.
- Complete local regression: 1,444 passing tests across 78 suites.
- Zero test failures, errors or skipped tests.
- PostgreSQL infrastructure healthy.
- Development and test databases cleaned successfully.
- Flyway V1 migration preserved.
- Runtime node lifecycle and historical metric retention verified.

### Final acceptance criteria

| Acceptance criterion | Result |
|---|---|
| Health endpoints operational | Passed |
| PostgreSQL connectivity | Passed |
| Persistent node registration and heartbeat | Passed |
| Unauthorized requests rejected | Passed |
| Continuous integration | Passed |

All mandatory Day 01 functional acceptance gates are satisfied.

Administrative node listing and detail HTTP endpoints remain deferred until administrative access control is implemented. The underlying internal query services are available.

### Development handoff

The technical handoff is available in `docs/DAILY_HANDOFF.md`.

It records the verified implementation baseline, environment, architecture, API contracts, schema, configuration, operating commands, test evidence, known limitations and Day 02 scope.

The final documentation pull request and post-merge CI verification remain pending at the time of this entry.

### Next development milestone

Day 02 — Node Agent and Command Engine.

The next milestone introduces the real Java Node Agent, secure enrollment, periodic heartbeat reporting, durable command persistence, atomic command claiming, lease management, bounded retries and stale-result rejection.

Day 02 must preserve all established Day 01 security, transaction and lifecycle guarantees.
# Day 02 - Node Agent and Command Engine

## D2.01 - Architecture Review and Node Agent Foundation

**Date:** December 2, 2026

**Implementation status:** Implemented and locally verified.
Git delivery and remote CI verification pending.

**Branch:** feature/node-agent-foundation

**Day 01 starting commit:**

`a4adbd4681d0b6d7d34ade5994592cb1c134bd6f`

### Completed implementation

- Reviewed the Day 01 technical handoff and development playbook.
- Verified the local and remote Git baseline.
- Configured OpenJDK 21 inside Ubuntu 24.04 WSL2.
- Initialized the node-agent Maven module.
- Registered the module in the root Maven POM.
- Implemented immutable Agent configuration.
- Implemented Java HTTP client communication.
- Implemented Jackson JSON configuration.
- Implemented the application entry point.
- Created focused automated tests.
- Configured executable JAR packaging.
- Verified real Linux Agent execution.

### Production components

1. NodeAgentApplication
2. AgentConfig
3. ControlPlaneClient
4. AgentJson

### Automated test evidence

| Test suite | Tests | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|
| AgentConfigTest | 14 | 0 | 0 | 0 |
| AgentJsonTest | 5 | 0 | 0 | 0 |
| ControlPlaneClientTest | 8 | 0 | 0 | 0 |
| Total | 27 | 0 | 0 | 0 |

- Targeted Maven test execution: 8.944 seconds.
- All three Agent test suites passed.
- Day 01 baseline: 1,444 passing tests across 78 suites.
- Combined historical results: 1,471 passing tests across 81 suites.
- Full combined regression remains pending.

### Packaging verification

- Maven Shade Plugin: 3.6.1.
- Successful clean packaging execution: 5.411 seconds.
- Executable JAR: 2,508,420 bytes.
- Original thin JAR: 9,549 bytes.
- Main-Class manifest verified.
- Application and shared dependency classes verified.
- Jackson runtime classes verified.
- Zero org/junit entries in the executable artifact.

### Runtime verification

- Windows and Linux Java version: 21.0.13.1.
- PostgreSQL container healthy.
- Existing Flyway V1 migration preserved.
- Control Plane custom health endpoint: UP.
- Actuator dependency health: UP.
- Node Agent executed successfully inside WSL.
- Real HTTP health response processed successfully.
- Agent exit code: 0.

### Resolved development issues

- Removed leading whitespace before the Node Agent POM
  XML declaration.
- Corrected missing or unsaved Java source files.
- Overrode inherited Maven Shade transformer configuration.
- Resolved Windows-to-WSL loopback connectivity failure
  by running both applications inside WSL.

### Source and database impact

- Four new production Java files.
- Three new automated test files.
- One new module POM.
- One modified parent POM.
- No Control Plane source modifications.
- No database schema modifications.
- Generated JAR artifacts and .env remain ignored by Git.

### Known limitations

- Agent startup is currently a one-shot health probe.
- Enrollment and credential persistence are pending.
- Actual Linux resource collection is pending.
- Periodic heartbeats and command execution are pending.
- Production TLS enforcement is pending.
- Shaded module descriptors and third-party license
  and notice metadata require distribution review.
- Full combined regression and remote CI are pending.

### Next milestone

D2.02 - Secure Agent Enrollment and Credential Persistence.

## D2.02 - Secure Agent Enrollment and Credential Persistence

**Date:** 2026-12-07

**Branch:** feature/agent-secure-enrollment

**Status:** Implementation and local acceptance completed.
Git delivery and remote CI verification pending.

### Completed implementation

- Immutable enrollment configuration.
- Canonical secret validation.
- Registration DTOs and strict response validation.
- Bounded HTTP transport and failure classification.
- Secure Linux identity directories.
- Exclusive instance locking.
- Atomic credential persistence.
- Durable enrollment markers.
- Enrollment orchestration and startup recovery.
- Initial Linux runtime metadata collection.
- Separate-JVM application integration testing.
- Real enrollment and restart verification.

### Automated verification

| Metric | Result |
|---|---:|
| Test suites | 27 |
| Tests | 2120 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |

Maven clean verify: SUCCESS.

This is the Node Agent reactor baseline.
Fresh combined Control Plane and Agent CI remains pending.

### Packaging verification

- Artifact: node-agent-0.1.0-SNAPSHOT.jar.
- Size: 2566984 bytes.
- Required runtime classes present.
- Main-Class manifest verified.
- ZIP integrity verified.
- Zero JUnit entries.

### Real runtime verification

- Ubuntu 24.04 WSL2.
- Java 21.0.13.1.
- PostgreSQL 17 healthy.
- Control Plane and Actuator health UP.
- Registration epoch: 1.
- Heartbeat interval: 10 seconds.
- Reported CPU capacity: 12000 millicores.
- Reported memory capacity: 7785 MiB.
- Agent exit code: 0.
- Agent directories: 0700.
- Identity and lock files: 0600.
- Pending marker absent.

### Restart and database acceptance

- Restart without token or configured node name passed.
- Original identity preserved.
- Identity hash, inode and modification time unchanged.
- Exactly one matching registered node.
- Enrollment token consumed before expiry.
- Exactly one active node credential.
- Local credential matches database SHA-256 hash.
- No unexpected heartbeat metrics.
- All final database acceptance conditions passed.

### Node health monitoring

The node transitioned to UNREACHABLE approximately
62.869 seconds after registration without heartbeats.

The initial acceptance query incorrectly required
REGISTERING indefinitely. The corrected verification
passed without changing production code or database records.

### Source impact

- Production Java files: 23.
- Test Java files: 27.
- Changed files before documentation: 48.
- No Control Plane source changes.
- No database migration changes.
- No new Maven dependencies.

### Remaining limitations

- Comprehensive Linux resource detection.
- Authenticated periodic heartbeats.
- Command polling and execution.
- Operator-assisted enrollment recovery.
- Remote TLS runtime verification.
- Physical power-loss verification.
- Distribution license and notice review.

### Next milestone

D2.03 - Linux Runtime Capacity Collection.

## D2.03 - Linux Runtime Capacity Collection

**Date:** 2026-12-08

**Branch:** feature/linux-resource-collection

**Status:** Implementation and local verification completed.
Remote CI verification pending.

### Completed implementation

- Immutable resource models and collector interface.
- Linux CPU, memory and disk collectors.
- Unified Linux resource collection.
- Registration factory integration.
- Real Linux runtime verification.

### Verification

| Metric | Result |
|---|---:|
| Test suites | 33 |
| Tests | 2211 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Production Java files | 30 |
| Test Java files | 33 |

Maven clean verify: SUCCESS.

No Control Plane changes, database migrations or
additional Maven dependencies.

### Remaining limitations

- Advanced cgroup accounting.
- Physical storage provisioning guarantees.
- Existing registered node capacity updates.
- Authenticated periodic heartbeats.

### Next milestone

D2.04 - Periodic Authenticated Heartbeats.

## D2.04 - Periodic Authenticated Heartbeats

**Date:** 2026-12-08

**Branch:** feature/agent-heartbeat

**Status:** Implementation and local verification completed.
Remote CI verification pending.

### Automated verification

| Metric | Result |
|---|---:|
| Agent test suites | 40 |
| Agent tests | 2418 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Production Java files | 39 |
| Test Java files | 40 |
| New test cases | 207 |
| Packaged JAR bytes | 2607764 |

Maven clean verify: SUCCESS.

### Real runtime verification

- Existing node identity and credential preserved.
- Legacy heartbeat sequence initialized successfully.
- Authenticated heartbeats accepted by the Control Plane.
- Latest telemetry persisted in PostgreSQL.
- Historical metric samples persisted.
- SUSPECT state observed at heartbeat age 37.8 seconds.
- UNREACHABLE state observed at heartbeat age 64.9 seconds.
- Restart recovered the node to READY.
- Sequence continuity verified across Agent restart.
- Control Plane outage produced retry delays of
  2, 4, 8, 16 and 30 seconds.
- Automatic reconnection verified without Agent restart.
- Normal 10-second heartbeat delay restored.
- Registration epoch remained 1.
- Exactly one active credential retained.
- Reconciliation protection remained enabled.

### Remaining limitations

- Disk heartbeat telemetry is deferred.
- Workload inventory reconciliation is not implemented.
- Advanced cgroup accounting is deferred.
- Randomized retry jitter and Retry-After are deferred.
- Physical power-loss durability has not been tested.
- Legacy sequence initialization requires operator verification.

No Control Plane source changes, database migrations
or additional Maven dependencies.

### Next milestone

D2.05 - Durable Command Schema.

## D2.05 - Durable Command Schema

**Date:** 2026-12-08

**Branch:** feature/durable-command-schema

**Status:** Implementation and local verification completed.
Remote CI verification pending.

### Completed implementation

- Shared CommandType, CommandStatus and CommandAttemptStatus
  enumerations.
- Shared CommandLimits configuration and validation contracts.
- Flyway V2 durable command schema.
- Command and CommandAttempt JPA entities.
- CommandRepository and CommandAttemptRepository.
- PostgreSQL JSONB payload and execution result persistence.
- Global command idempotency key uniqueness.
- Unique command attempt numbering.
- Hashed execution lease token persistence.
- Partial unique index enforcing at most one CLAIMED attempt
  per command.
- Priority-based command selection using FOR UPDATE SKIP LOCKED.
- Pessimistic locking query contracts.
- Optimistic locking using JPA version columns.
- Expired command and execution lease candidate queries.
- Microsecond timestamp normalization.
- Defensive copying of mutable JSON objects.

### Database verification

| Metric | Result |
|---|---:|
| New tables | 2 |
| New columns | 30 |
| Primary keys | 2 |
| Foreign keys | 2 |
| Unique constraints | 3 |
| Check constraints | 28 |
| Total indexes | 11 |
| Explicit indexes | 6 |
| Partial unique active-attempt indexes | 1 |

Flyway V1 remained unchanged.

V2 successfully migrated the isolated cloudforge_test
database. The development database remained on V1
during migration verification.

### New automated tests

| Test suite | Tests |
|---|---:|
| CommandContractsTest | 41 |
| CommandPersistenceTest | 24 |
| CommandDatabaseConstraintTest | 39 |
| CommandTest | 24 |
| CommandAttemptTest | 25 |
| CommandConcurrencyTest | 7 |
| Total | 160 |

### Full regression verification

| Module | Suites | Tests | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|---:|
| Common | 1 | 41 | 0 | 0 | 0 |
| Control Plane | 83 | 1563 | 0 | 0 | 0 |
| Node Agent | 40 | 2418 | 0 | 0 | 0 |
| Total | 124 | 4022 | 0 | 0 | 0 |

Maven clean verify: SUCCESS.

Build duration: 6 minutes 33 seconds.

### Concurrency verification

- Locked high-priority commands are skipped.
- Selection returns empty when all eligible commands are locked.
- Commands become selectable after lock release.
- Concurrent active-attempt insertion permits only one winner.
- Stale Command entity updates are rejected.
- Stale CommandAttempt entity updates are rejected.
- Non-null JSONB execution results persist and reload correctly.

All committed concurrency test fixtures were removed.

### Remaining limitations

- Command lifecycle transitions are not implemented.
- Transactional command creation is not implemented.
- Atomic command claiming service is not implemented.
- Agent command execution and result reporting are pending.
- Lease expiration and retry orchestration are pending.
- Command-specific payload validation and size limits are pending.
- Cross-table business invariants require transactional services.
- Database leases do not guarantee exactly-once execution.
- Lease expiration does not prove execution has stopped.

### Next milestone

D2.06 - Command Lifecycle State Machine.

## D2.06 - Command Lifecycle State Machine

**Date:** 2026-12-08

**Branch:** feature/command-lifecycle-state-machine

**Status:** Implementation and local verification completed.
Remote CI verification pending.

### Completed implementation

- Ten legal logical command lifecycle transitions.
- Four legal execution attempt lifecycle transitions.
- Terminal-state immutability.
- Monotonic transition timestamp validation.
- Attempt count allocation and retry-budget enforcement.
- Command availability and expiration enforcement.
- Execution lease deadline validation.
- Execution result and error information validation.
- Defensive copying of execution results.
- Cross-entity lifecycle coordination.
- Lease duration capping at the command deadline.
- Historical attempt protection.
- Reconciliation state for uncertain execution outcomes.
- Validation before entity mutation.

### Production components

- Command.java
- CommandAttempt.java
- CommandLifecycleCoordinator.java

The coordinator remains independent of repositories,
Spring services and network communication.

### New automated tests

| Test suite | Tests |
|---|---:|
| CommandLifecycleTest | 45 |
| CommandAttemptLifecycleTest | 68 |
| CommandLifecycleCoordinatorTest | 47 |
| CommandLifecyclePersistenceTest | 14 |
| Total | 174 |

### PostgreSQL verification

- Coordinated claim and attempt insertion.
- Successful completion of both entities.
- Terminal failure persistence.
- Retry scheduling and historical attempt preservation.
- Lease expiration and reconciliation persistence.
- Pending command cancellation and expiration.
- Hibernate dirty checking.
- Automatic optimistic version increments.
- Transaction rollback after SQL execution.
- Rejected transition mutation protection.
- Successful removal of committed test fixtures.

### Consolidated regression verification

| Module | Suites | Tests | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|---:|
| Common | 1 | 41 | 0 | 0 | 0 |
| Control Plane | 87 | 1737 | 0 | 0 | 0 |
| Node Agent | 40 | 2418 | 0 | 0 | 0 |
| Total | 128 | 4196 | 0 | 0 | 0 |

The initial full reactor build successfully verified
Common and Control Plane but encountered a Node Agent
build-directory cleanup failure.

The cleanup blocker was resolved, and a subsequent
Common and Node Agent verification build succeeded.

Consolidated Surefire reports confirmed that all
4196 tests passed.

### Remaining limitations

- Transactional command creation is pending.
- Production atomic command claiming is pending.
- Agent command execution and result reporting are pending.
- Authenticated lease ownership verification is pending.
- Automated lease expiration and retry orchestration
  are pending.
- Reconciliation resolution requires reliable evidence.
- The lifecycle coordinator does not independently
  establish database transaction boundaries.
- Exactly-once remote execution is not guaranteed.

No database migrations or additional Maven dependencies
were introduced.

### Next milestone

D2.07 - Transactional Command Creation.

## D2.07 - Transactional Command Creation

**Date:** 2026-12-10

**Branch:** feature/transactional-command-creation

**Status:** Implementation and local verification completed.
Remote CI verification pending.

### Completed implementation

- Immutable command creation request and result models.
- Versioned command-specific payload validation.
- Serialized JSON payload size enforcement.
- Bounded priority, attempt and scheduling parameters.
- Microsecond scheduling precision.
- Immutable original command availability.
- Heartbeat-aware node eligibility validation.
- Global idempotency compatibility validation.
- Pessimistic target node locking.
- Transactional PENDING command creation.
- Independent transaction propagation boundaries.
- Exact database constraint violation classification.
- Concurrent idempotency collision recovery.
- Lifecycle-independent idempotent replay.
- Immutable command result snapshots.

### Production components

- CommandLimits.java
- Command.java
- CommandCreationRequest.java
- CommandCreationResult.java
- CommandCreationException.java
- CommandPayloadValidator.java
- CommandIdempotencyValidator.java
- CommandIdempotencyViolationClassifier.java
- CommandNodeEligibilityPolicy.java
- CommandCreationTransaction.java
- CommandCreationService.java

### Database migration

V3__preserve_initial_command_availability.sql

Introduces the original command availability column and its
associated scheduling constraints.

Existing V1 and V2 migrations remain unchanged.

V3 rejects historical commands with allocated execution attempts
when original availability cannot be reliably reconstructed.

No additional Maven dependencies were introduced.

### New automated tests

| Test suite | Additional tests |
|---|---:|
| CommandCreationLimitsTest | 48 |
| CommandCreationRequestTest | 49 |
| CommandCreationResultTest | 38 |
| CommandPayloadValidatorTest | 53 |
| CommandIdempotencyViolationClassifierTest | 27 |
| CommandCreationServiceTest | 17 |
| CommandCreationWiringTest | 10 |
| CommandCreationConcurrencyTest | 6 |
| CommandNodeEligibilityPolicyTest | 34 |
| CommandIdempotencyValidatorTest | 43 |
| CommandCreationPersistenceTest | 18 |
| CommandDatabaseConstraintTest | 4 |
| CommandLifecycleTest | 3 |
| CommandLifecyclePersistenceTest | 1 |
| Total | 351 |

### PostgreSQL verification

- Successful durable command insertion.
- Default and custom scheduling parameter persistence.
- Microsecond timestamp preservation.
- JSONB payload and Unicode persistence.
- Independent transaction visibility.
- Compatible idempotent replay without database mutation.
- Incompatible request rejection.
- Concurrent identical request deduplication.
- Deterministic cross-node uniqueness collision recovery.
- Transaction rollback after flushed insertion.
- Successful creation following rollback.
- Replay after node disconnection.
- Replay after command cancellation.
- Original scheduling parameter preservation across retries.
- Successful removal of committed test fixtures.

### Focused regression verification

| Module | Tests | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|
| Common | 48 | 0 | 0 | 0 |
| Control Plane | 503 | 0 | 0 | 0 |
| Total | 551 | 0 | 0 | 0 |

### Full regression verification

| Module | Suites | Tests | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|---:|
| Common | 2 | 89 | 0 | 0 | 0 |
| Control Plane | 97 | 2040 | 0 | 0 | 0 |
| Node Agent | 40 | 2418 | 0 | 0 | 0 |
| Total | 139 | 4547 | 0 | 0 | 0 |

Maven clean verify: SUCCESS.

Build duration: 8 minutes 3 seconds.

All modules passed within one complete clean reactor execution.

### Resolved verification issues

An initial persistence test incorrectly attempted to retrieve an
aspect-managed transaction status from a TransactionTemplate
transaction.

The test was corrected to use the supplied TransactionStatus
and explicitly mark the transaction rollback-only.

The corrected test, combined focused regression and full reactor
regression subsequently passed.

No production code modification was required for this test issue.

### Database cleanup

- Remaining commands: 0.
- Remaining command attempts: 0.
- Remaining creation test nodes: 0.
- Flyway V1, V2 and V3 successfully applied to the test database.

### Remaining limitations

- Command creation is currently a trusted internal operation.
- Public administrative authorization and HTTP submission are pending.
- Production atomic command claiming is pending.
- Agent execution and result reporting are pending.
- Authenticated lease ownership verification is pending.
- Automated lease expiration and retry orchestration are pending.
- Recovery and reconciliation resolution remain pending.
- Exactly-once remote execution is not guaranteed.
- Production throughput and stress testing remain pending.
- The V3 historical-command migration restriction remains in effect.

### Next milestone

D2.08 - Atomic Command Claiming.

## D2.08 - Atomic Command Claiming

Date: 2026-12-11

Status: Implementation and local verification completed.
GitHub CI and merge pending.

### Implemented capabilities

- Immutable command claiming request and response contracts.
- Secure execution lease token generation.
- SHA-256 execution lease token hashing.
- Constant-time digest comparison.
- Canonical Base64URL token validation.
- Authenticated command ownership verification.
- Registration epoch validation.
- Heartbeat-aware node eligibility.
- Node-first pessimistic locking.
- Transactional command allocation.
- Priority-based candidate selection.
- PostgreSQL FOR UPDATE SKIP LOCKED.
- Atomic command state transition and attempt insertion.
- Execution lease deadline enforcement during allocation.
- Independent allocation transaction rollback.
- Authenticated Agent command claiming endpoint.
- Strict endpoint-specific JSON validation.
- Bounded 1024-byte request body reading.
- Sanitized API exception handling.
- Sensitive response cache prevention.
- Concurrent allocation protection.
- Credential rotation and revocation race protection.

### Implementation inventory

- New production Java files: 10.
- Modified production Java files: 1.
- New automated test suites: 15.
- New automated tests: 410.
- New Maven dependencies: 0.
- New database migrations: 0.

### New automated tests

| Test suite | Tests |
|---|---:|
| CommandClaimRequestTest | 17 |
| CommandClaimResponseTest | 57 |
| CommandClaimExceptionTest | 19 |
| CommandLeaseTokenTest | 26 |
| CommandLeaseTokenServiceTest | 64 |
| CommandClaimEligibilityPolicyTest | 35 |
| CommandClaimAuthenticatorTest | 26 |
| CommandClaimServiceTest | 8 |
| CommandClaimTransactionTest | 27 |
| CommandClaimWiringTest | 13 |
| CommandClaimPersistenceTest | 11 |
| CommandClaimControllerTest | 84 |
| CommandClaimApiIntegrationTest | 12 |
| CommandClaimConcurrencyTest | 5 |
| CommandClaimCredentialConcurrencyTest | 6 |
| Total | 410 |

### PostgreSQL verification

- Successful durable command allocation.
- Atomic execution attempt insertion.
- Independent transaction commit visibility.
- Rollback following flushed allocation.
- Successful allocation following rollback.
- Concurrent single-command allocation protection.
- Distinct allocation of multiple pending commands.
- Locked candidate skipping.
- Empty result when no unlocked candidate is available.
- Descending priority allocation.
- Execution lease token hash verification.
- Cross-node authorization rejection.
- Invalid registration epoch rejection.
- Stale heartbeat rejection.
- Credential revocation serialization.
- Credential rotation serialization.
- Credential lifecycle rollback protection.
- Successful replacement credential authentication.
- Successful removal of committed test fixtures.

### HTTP verification

- HTTP 200 successful allocation.
- HTTP 204 empty allocation result.
- HTTP 400 malformed request rejection.
- HTTP 401 authentication failure.
- HTTP 403 authorization failure.
- HTTP 409 registration epoch and eligibility conflicts.
- HTTP 413 oversized request rejection.
- HTTP 500 sanitized internal errors.
- Strict JSON field and scalar validation.
- Duplicate JSON field rejection.
- Trailing JSON token rejection.
- Signed 64-bit integer overflow rejection.
- Bounded request stream reading.
- Cache-Control: no-store.
- No execution lease hash in successful responses.

### Local regression verification

| Module | Suites | Tests | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|---:|
| Common | 2 | 89 | 0 | 0 | 0 |
| Control Plane | 112 | 2450 | 0 | 0 | 0 |
| Node Agent | 40 | 2418 | 0 | 0 | 0 |
| Total | 154 | 4957 | 0 | 0 | 0 |

Combined local regression acceptance: PASSED.

D2.08 introduced 410 additional automated tests and 15 new
test suites.

The final local regression was completed through two
complementary clean build executions.

The Control Plane passed its full regression, but the initial
reactor stopped during Node Agent build directory deletion.

The Node Agent build directory was removed separately, and
Common and Node Agent were rebuilt successfully.

The combined fresh Surefire XML inventory confirmed all
4957 tests across 154 suites.

An uninterrupted complete reactor execution remains a GitHub
CI acceptance requirement.

### Resolved verification issues

1. PostgreSQL authentication initially failed because the
   correct database environment was not available to Maven.
   Reloading the database environment resolved the error.

2. The allocation concurrency source file accidentally
   contained the credential concurrency implementation,
   while the intended credential concurrency file was empty.

   Both source files were restored to their correct locations.

   All 11 concurrency tests subsequently passed together.

3. Node Agent build directory deletion failed during local
   Maven cleanup.

   The generated build directory was removed separately,
   and the remaining module regression passed.

No production logic changes were required to resolve these
verification issues.

### Database cleanup

- Remaining commands: 0.
- Remaining command attempts: 0.
- Remaining claim test nodes: 0.
- Flyway V1, V2 and V3 remain unchanged.

### Remaining limitations

- Command creation remains a trusted internal operation.
- Public administrative command submission is pending.
- Agent-side command polling and execution are pending.
- Authenticated result reporting is pending.
- Result-side lease ownership verification is pending.
- Automated lease expiration processing is pending.
- Retry orchestration is pending.
- Stale execution result rejection is pending.
- Recovery and reconciliation resolution remain pending.
- Exactly-once remote execution is not guaranteed.
- Production throughput and stress testing remain pending.
- Network-level chunked request verification remains pending.
- Connection-level protection and rate limiting remain pending.
- Mockito dynamic Java agent configuration requires review.
- Maven Shade resource overlap warnings require review.

### Architecture decisions

ADR-134 through ADR-140 document the accepted command
claiming architecture and security decisions.

### Next milestone

D2.09 - Command Execution and Result Reporting.

## D2.09 - Command Execution and Result Reporting

**Implementation status:** Complete.

**Local verification status:** Passed.

**Remote CI and merge status:** Passed and merged through PR #18.

### Completed implementation

- Agent command assignment validation.
- Structured command execution outcomes.
- NO_OP executor and extensible dispatcher.
- Lease and execution eligibility validation.
- Agent result submission client.
- Transactional Control Plane result processing.
- Idempotent result acknowledgement.
- Command result HTTP endpoint.
- Independent heartbeat and command polling workers.
- Agent runtime supervision.
- Real end-to-end integration infrastructure.
- Automated two-stage CI verification configuration.

### Verified regression results

Verification completed on 2026-12-12 using Java 21, PostgreSQL 17 and WSL Ubuntu.

| Module | Tests | Suites |
|---|---:|---:|
| Common | 189 | 3 |
| Control Plane | 3331 | 135 |
| Node Agent | 5056 | 69 |
| Total | 8576 | 207 |

Failures: 0

Errors: 0

Skipped: 0

The Control Plane total includes all 16 real end-to-end tests.

### Artifact fingerprints

Common:

```text
c6dc013df59c5a059ead0253fba44ec99150eb0b693abef9f41eae321daba428
```

Control Plane:

```text
34cd82463603a4a49ea5f1b4a628fbad8cd3ab5ebb59fc49598d20648ac61798
```

Node Agent:

```text
cc19754efbc16d28db455819af4c3e60b5f7c5ee47ae4e4cf87cad3f301af277
```

### Regression investigation

An initial complete regression encountered one failure in AgentApiConcurrencyTest.shouldPersistSingleMetricAtConcurrentSamplingBoundary.

The test expected two persisted metrics but observed one.

The sampling policy, timestamp precision and deterministic test clock were inspected. The isolated test and a focused regression containing 79 tests subsequently passed without production changes.

The repeated complete regression and automated end-to-end verification also passed.

The original intermittent failure was not conclusively diagnosed and remains a recorded testing risk.

### Remaining work

- Validate GitHub-hosted CI.
- Commit and merge D2.09.
- D2.10: Lease expiration, bounded retries and stale-result handling.
- D2.11: Agent disconnection, restart and recovery.
- D2.12: Final Day 02 regression, warning review, documentation and handoff.

## D2.10 - Lease Expiration, Bounded Retries and Recovery

**Implementation status:** Complete.

**Local verification status:** Accepted across platform-specific
regression runs and focused reruns.

**Remote CI and merge status:** Pending.

**Verification date:** 2026-12-13.

### Completed implementation

- Explicit command retry safety classification.
- Bounded exponential retry backoff.
- Expired lease candidate discovery.
- Recovery ownership projection.
- Transactional recovery locking and validation.
- Atomic execution lease expiration.
- Retry budget and deadline enforcement.
- Independent pending command expiration.
- Stale execution result rejection verification.
- Deterministic keyset pagination.
- Bounded recovery engine processing.
- Dedicated autonomous recovery scheduler.
- Recovery cycle statistics.
- Real Agent restart and recovered-command execution verification.
- Standard test profile scheduler isolation.
- Existing integration fixture timestamp corrections.

### Verified test coverage

| Component | Tests | Suites |
|---|---:|---:|
| Common | 189 | 3 |
| Control Plane, excluding real E2E | 3766 | 153 |
| Node Agent | 5056 | 69 |
| Real distributed E2E | 17 | 1 |
| Total | 9028 | 226 |

Compared with the D2.09 baseline:

- Additional test cases: 452.
- Additional test suites: 19.
- Additional real distributed E2E scenarios: 1.

The totals represent distinct test cases covered across separate
platform-specific runs and focused reruns. They do not represent
one uninterrupted successful Linux regression.

### Windows clean regression

The complete Maven clean verify build succeeded on 2026-12-13
at 15:18:05 IST.

| Module | Tests | Passed | Skipped |
|---|---:|---:|---:|
| Common | 189 | 189 | 0 |
| Control Plane | 3783 | 3766 | 17 |
| Node Agent | 4981 | 4794 | 187 |
| Total | 8953 | 8749 | 204 |

Failures: 0.

Errors: 0.

Linux-specific verification was performed separately.

### Timestamp regression investigation

An initial full regression encountered 46 timestamp-related
test fixture errors.

A subsequent regression identified 12 additional errors in the
command claim API integration fixture.

Six existing test classes were corrected:

- CommandClaimConcurrencyTest.
- CommandClaimCredentialConcurrencyTest.
- CommandClaimPersistenceTest.
- CommandCreationConcurrencyTest.
- CommandCreationPersistenceTest.
- CommandClaimApiIntegrationTest.

The corrected fixtures derive node creation timestamps from the
application clock rather than PostgreSQL NOW().

The combined focused regression passed all 58 tests.

The subsequent complete Windows clean regression succeeded.

### Linux Node Agent regression

The Linux Node Agent regression discovered all 5056 tests.

The initial execution passed 5055 tests and encountered one
HTTP security test failure.

The affected test expected INVALID_CONTENT_TYPE but received
REQUEST_TIMEOUT.

The 12-test parameterized method passed on focused rerun.

The complete affected 62-test security suite subsequently passed
with zero failures, errors or skips.

No production HTTP timeout or security validation changes were made.

The precise cause of the intermittent timeout remains unconfirmed.

A complete successful Linux CI regression remains mandatory
before merging.

### Distributed E2E acceptance

All 17 real distributed E2E tests passed using the freshly
packaged Node Agent executable.

Failures: 0.

Errors: 0.

Skipped: 0.

The final verification completed at 15:33:11 IST.

The autonomous recovery scheduler recorded:

    leases=1
    pending=0
    changed=1
    processingFailures=0
    discoveryFailures=0
    outcomes={RETRY_SCHEDULED=1}

The recovery E2E scenario verifies a controlled expired-lease
fixture, autonomous retry scheduling and successful execution
by a restarted real Agent using copied persisted identity and
heartbeat sequence state.

It does not simulate an actual process crash during the original
execution attempt.

### Architecture decisions

ADR-147 through ADR-153 document the accepted retry, recovery,
scheduler and test fixture architecture.

### Remaining limitations

- Exactly-once remote execution is not guaranteed.
- Automatic retry currently supports NO_OP only.
- Explicitly accepted execution failures remain terminal.
- Unsafe execution outcomes require reconciliation.
- Distributed scheduler leader election is not implemented.
- Recovery scan cursors are not durable.
- Production-scale recovery throughput remains unverified.
- Intermittent HTTP test timeout risk remains recorded.
- Mockito dynamic Java agent warnings require review.
- Maven Shade resource overlap warnings require review.

### Remaining milestone work

- Review Git formatting and security integrity.
- Commit and push D2.10.
- Validate GitHub-hosted CI.
- Merge D2.10 and synchronize the main branch.
- D2.11: Agent disconnection, restart and recovery.
- D2.12: Final Day 02 verification, documentation and handoff.


## D2.11 - Agent Disconnection, Restart and Recovery

**Implementation status:** Complete within the defined recovery
verification scope.

**Local verification status:** Targeted recovery scenarios,
independent proxy tests and complete distributed E2E acceptance
passed.

**Complete regression status:** Passed.

**Complete regression date:** 2026-12-13 UTC(2026-12-14 IST).

**Remote CI and merge status:** Pending.

**Verification date:** 2026-12-13.

### Completed implementation

- Existing command and heartbeat interruption coverage audit.
- Independent Agent process forced termination support.
- Same-directory persisted Agent restart support.
- Separate output files for replacement Agent processes.
- Durable pending command recovery after unexpected termination.
- Test-only deterministic HTTP fault injection proxy.
- Result interception before upstream forwarding.
- Successful upstream result acknowledgement interception.
- Independent fault proxy verification.
- Real outstanding command recovery after forced Agent termination.
- Autonomous recovery using the production execution lease.
- Committed result preservation after acknowledgement loss.
- Natural Agent termination following uncertain result submission.
- Persisted identity and heartbeat continuity verification.
- Configurable E2E recovery observation timeout.
- Explicit E2E fixture endpoint selection.
- Updated automated E2E acceptance test count.

### Production implementation scope

No production Java source modifications are introduced.

No database schema changes or production HTTP contract changes
are introduced.

The milestone verifies recovery behavior implemented during
the earlier Day 02 development stages.

### New distributed end-to-end scenarios

1. shouldRecoverPendingCommandsAfterForcedAgentRestart.
2. shouldRecoverOutstandingCommandAfterForcedAgentTermination.
3. shouldPreserveCommittedResultAfterAcknowledgementLoss.

### Verified recovery behavior

The forced restart scenario verifies durable command creation
during Agent downtime and successful execution after restart
using the original persisted Agent directory.

The outstanding command recovery scenario uses an actual
Agent command claim and result request.

The result request is intercepted before forwarding to the
Control Plane.

The Agent is forcibly terminated, the production thirty-second
execution lease expires and the autonomous recovery scheduler
schedules an eligible retry.

The first execution attempt remains LEASE_EXPIRED and the
second execution attempt succeeds.

The acknowledgement-loss scenario forwards a successful
result transaction but drops its upstream HTTP response.

The Agent classifies the result submission outcome as uncertain
and terminates without forced process intervention.

The committed command and attempt remain SUCCEEDED.

The restarted Agent executes subsequent commands normally.

The original completed command remains unchanged beyond its
original execution lease deadline.

### Targeted stability verification

| Scenario | Successful executions |
|---|---:|
| Forced restart and pending command recovery | 4/4 |
| Outstanding command recovery | 4/4 |
| Committed result acknowledgement loss | 4/4 |

Repeated executions provide stability evidence and do not
increase the distinct test case count.

### Independent proxy verification

| Metric | Result |
|---|---:|
| Tests executed | 7 |
| Tests passed | 7 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |

Both supported fault modes were independently verified.

### Complete distributed E2E acceptance

The official scripts/verify-command-e2e.sh acceptance script
was updated from seventeen to twenty expected E2E tests.

The complete acceptance execution succeeded on 2026-12-13
at 17:56:16 UTC (23:26:16 IST).

| Metric | Result |
|---|---:|
| Expected tests | 20 |
| Executed tests | 20 |
| Passed | 20 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Total Maven build duration | 6 minutes 6 seconds |

All end-to-end acceptance gates passed.

The verification script continues to enforce executable
packaging integrity, fresh test report generation, exact test
counts and unique test case names.

### Verified automated test inventory

| Component | Tests | Suites |
|---|---:|---:|
| Common | 189 | 3 |
| Control Plane, excluding real E2E | 3773 | 154 |
| Node Agent | 5056 | 69 |
| Real distributed E2E | 20 | 1 |
| Total | 9038 | 227 |

Compared with the D2.10 baseline:

- Additional test cases: 10.
- Additional test suites: 1.
- Additional distributed E2E scenarios: 3.
- Additional independent proxy tests: 7.


The complete Linux Maven regression verified all 9038 tests
across 227 test suites in a single successful reactor execution.

All Surefire XML reports were generated after the regression
start marker.

The verification completed on 2026-12-13 at 18:34:34 UTC
(2026-12-14 at 00:04:34 IST).

### Complete Linux regression acceptance

| Metric | Result |
|---|---:|
| Common tests | 189 |
| Control Plane tests | 3793 |
| Node Agent tests | 5056 |
| Total tests executed | 9038 |
| Total tests passed | 9038 |
| Test suites | 227 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Stale test reports | 0 |
| Fresh test reports | 227 |
| Total Maven duration | 17 minutes 55 seconds |

All complete regression acceptance gates passed.

The complete regression included the twenty explicitly enabled
distributed end-to-end tests and seven independent fault proxy
tests.

The previously packaged Node Agent executable was retained
for the end-to-end verification.

No production source modifications were required.


A fresh complete regression must confirm the combined totals.

### Architecture decisions

- ADR-154: Same-Directory Agent Restart Verification.
- ADR-155: Deterministic Distributed Communication Fault Injection.

### Remaining limitations

- Automatic execution retry currently supports NO_OP only.
- Exactly-once external execution is not guaranteed.
- Unsafe execution outcomes require reconciliation.
- Automatic Agent process restart is not implemented.
- Complete Control Plane outage recovery has not been
  independently verified through full-system fault injection.
- Full-system claim acknowledgement loss remains future
  verification work.
- Production-scale recovery throughput remains unverified.
- Previously recorded intermittent test failure risks remain open.
- Mockito dynamic Java agent warnings require review.
- Maven Shade resource overlap warnings require review.

### Remaining milestone work

- Complete final source, formatting and security review.
- Commit and push D2.11.
- Validate GitHub-hosted CI.
- Merge D2.11 and synchronize the main branch.
- D2.12: Final Day 02 verification, documentation and handoff.


## D2.12 - Final Day 02 Engineering Acceptance and Delivery

**Date:** 2026-12-14

**Status:** Local engineering acceptance passed.
Documentation, technical handoff and final GitHub
delivery remain in progress.

**Branch:** feature/day-02-final-acceptance

**Previous delivered baseline:** ece1205

The D2.11 implementation was merged through pull
request #20 after successful feature branch, pull
request and main branch CI verification.

### Day 02 Milestone Inventory

| Milestone | Responsibility | Status |
|---|---|---|
| D2.01 | Node Agent foundation | Completed |
| D2.02 | Secure enrollment and credential persistence | Completed |
| D2.03 | Linux runtime capacity collection | Completed |
| D2.04 | Periodic authenticated heartbeats | Completed |
| D2.05 | Durable command schema | Completed |
| D2.06 | Command lifecycle state machine | Completed |
| D2.07 | Transactional command creation | Completed |
| D2.08 | Atomic command claiming | Completed |
| D2.09 | Command execution and result reporting | Completed |
| D2.10 | Lease expiration and bounded retry recovery | Completed |
| D2.11 | Agent disconnection, restart and recovery | Completed |
| D2.12 | Final acceptance, documentation and delivery | In progress |

### Final Acceptance Subproblems

| Subproblem | Responsibility | Status |
|---|---|---|
| D2.12.1 | Implementation and architecture audit | Completed |
| D2.12.2 | Compiler, Maven and runtime warning review | Completed |
| D2.12.3 | Final build, regression and runtime acceptance | Completed |
| D2.12.4 | Scoped security and cleanliness review | Completed |
| D2.12.5 | Documentation consolidation | In progress |
| D2.12.6 | Technical handoff and Day 03 prerequisites | Pending |
| D2.12.7 | Final GitHub delivery and CI verification | Pending |

Physical removal of generated test reports is deferred
until the final verification evidence has been preserved
in the existing documentation.

### Implementation Inventory

| Module | Production Java files | Test-source Java files |
|---|---:|---:|
| Common | 5 | 3 |
| Control Plane | 108 | 160 |
| Node Agent | 62 | 69 |
| Total | 175 | 232 |

Total Java source files: 407.

Five Control Plane test-support classes are included
in the test-source inventory but are not independently
executed test suites.

Active Maven modules:

- common.
- control-plane.
- node-agent.

The Maven reactor includes these three modules and
the parent project.

### Resolved Engineering Issues

#### Standalone Node Agent packaging

The Maven Shade configuration was corrected to:

- Exclude dependency module descriptors.
- Preserve dependency LICENSE and NOTICE resources.
- Preserve service provider registrations.
- Enable Multi-Release manifest behavior.
- Preserve ordinary version-specific classes.
- Retain the existing executable entry point.

All 27 packaging acceptance checks passed.

The remaining manifest overlap warning was accepted
within the reviewed packaging configuration.

#### Mockito test instrumentation

The Control Plane and Node Agent Maven configurations
were updated to load Mockito explicitly as a Java agent
during Surefire test JVM startup.

The existing Control Plane UTC test configuration
was preserved.

Targeted regression with dynamic agent loading disabled
passed all 76 tests.

The remaining JVM class-data-sharing warning was accepted
rather than suppressed.

No production Java source modifications were required
for these packaging and instrumentation corrections.

### Final Automated Regression

The complete Linux Maven regression passed with
dynamic Java agent loading disabled and distributed
E2E verification explicitly enabled.

| Module | Tests passed | Test suites |
|---|---:|---:|
| Common | 189 | 3 |
| Control Plane | 3793 | 155 |
| Node Agent | 5056 | 69 |
| Total | 9038 | 227 |

| Acceptance criterion | Result |
|---|---|
| Maven reactor | BUILD SUCCESS |
| Maven exit code | 0 |
| Tests executed | 9038 |
| Tests passed | 9038 |
| Failures | 0 |
| Errors | 0 |
| Skipped tests | 0 |
| Stale XML test reports | 0 |
| Reports outside verification window | 0 |
| Distributed E2E scenarios | 20/20 |
| Complete regression duration | 14 minutes 34 seconds |
| Clean executable packaging duration | 1 minute 46 seconds |

The 20 distributed E2E scenarios are included within
the Control Plane test inventory.

Targeted verification runs are not added to the
complete regression test count.

Test counts do not represent measured code coverage.

### Database Acceptance

| Database object | Verified count |
|---|---:|
| Application tables | 6 |
| Application columns | 84 |
| Primary keys | 6 |
| Foreign keys | 5 |
| Unique constraints | 8 |
| Check constraints | 54 |
| Total named constraints | 73 |
| Database indexes | 26 |
| Successful Flyway migrations | 3 |
| Failed Flyway migrations | 0 |

Current application schema version: V3.

The schema inventory excludes the Flyway metadata table.

Both development and isolated test databases reached
the expected V3 migration baseline.

The development database was upgraded from V1 to V3
during packaged Control Plane startup.

All eight existing application records were preserved
by row count during migration.

Field-by-field preservation and backup restoration
were not independently verified.

### Standalone Runtime Acceptance

The packaged Control Plane and Node Agent were executed
as independent Java processes in Ubuntu WSL2.

Verified behavior:

- Successful Control Plane startup.
- Successful Flyway migration execution.
- Healthy Control Plane response.
- Secure first-time Agent enrollment.
- Persistent Agent identity creation.
- Authenticated heartbeat processing.
- READY node lifecycle state.
- Command polling after initial readiness.
- Persistent identity recovery across Agent restart.
- Heartbeat sequence continuity.
- No duplicate node or credential creation.
- No additional enrollment token consumption on restart.
- Graceful Agent and Control Plane shutdown.

Heartbeat sequence verification:

| Observation | Result |
|---|---:|
| Last accepted sequence before restart | 27 |
| First accepted sequence after restart | 28 |
| Final observed accepted sequence | 38 |
| Additional accepted heartbeats after restart | 11 |

The registration epoch remained unchanged.

The Agent identity fingerprint remained unchanged.

The standalone session verified command polling and
runtime readiness. Actual distributed command execution
and recovery were verified through the automated E2E suite.

Both Java processes were stopped after verification.

PostgreSQL remained running and healthy.

### Scoped Security Acceptance

| Verification | Result |
|---|---:|
| Tracked text files inspected | 433 |
| Skipped or unavailable files | 0 |
| Potential credential findings | 3 |
| Confirmed synthetic test fixtures | 3 |
| Unresolved scan findings | 0 |
| Authentication table constraints | 17 |
| Node credential indexes | 4 |

Verified security properties:

- SecureRandom-based opaque secret generation.
- 32-byte random secret material.
- Canonical unpadded Base64URL encoding.
- SHA-256 server-side secret hashing.
- Best-effort temporary byte-array cleanup.
- Database-enforced unique credential hashes.
- Database-enforced single-active-credential policy.
- Restrictive Agent identity directory permissions.
- Restrictive Agent identity file permissions.
- Rejection of embedded URL credentials.
- Numeric loopback-only plaintext HTTP configuration.

The repository credential scan was heuristic.

It did not establish comprehensive historical secret
absence, penetration-test coverage or production
security certification.

### Documentation Consolidation

Existing documentation was updated to reflect the
current Day 02 implementation baseline.

The consolidation covers:

- README.md.
- ARCHITECTURE.md.
- API_CONTRACTS.md.
- DATABASE_DESIGN.md.
- BENCHMARKS.md.
- DECISIONS.md.
- DEVELOPMENT_PROGRESS.md.

Detailed historical API and database contracts passed
normalized UTF-8 preservation checks.

The original 155 architecture decisions were preserved.

Two additional decision records were introduced:

- ADR-156: Standalone Node Agent Packaging Integrity.
- ADR-157: Explicit Mockito Java Agent Instrumentation.

Total architecture decision records: 157.

All ADR identifiers are unique and sequential.

Final documentation consistency validation remains
required before closing D2.12.5.

The technical handoff will be consolidated separately
in DAILY_HANDOFF.md.

### Production Implementation Boundaries

The current command engine supports NO_OP.

The following remain outside the implemented Day 02 scope:

- Real container lifecycle management.
- Workload scheduling and placement.
- Workload-specific status reporting.
- Full workload inventory reconciliation.
- Real application deployment.
- Automatic operating-system Agent process restart.
- Exactly-once external side effects.
- Distributed scheduler leader election.
- Production-scale high availability.
- Production backup and disaster recovery.
- Comprehensive production security hardening.

Full Control Plane outage recovery and a separately
fault-injected system-level command claim acknowledgement
loss scenario remain future verification work.

Agent credentials are protected by filesystem permissions
rather than application-level encryption at rest.

### Generated Artifact Disposition

The final automated regression produced 454 Surefire
report files across the three Maven modules.

These reports must remain available until the final
acceptance evidence has been recorded and validated.

After documentation verification, the generated
Surefire report directories may be removed through
a narrowly scoped cleanup operation.

Preserve the executable Control Plane and Node Agent
JARs required for subsequent development.

Preserve the development database, Docker volumes,
local environment configuration and existing Agent
identity state.

Do not introduce standalone manually exported logs
or duplicate verification documents into the repository.

### Remaining Delivery Tasks

- Complete documentation consistency validation.
- Consolidate the Day 02 technical handoff.
- Verify Day 03 development prerequisites.
- Complete scoped generated-report cleanup.
- Review the final Git diff.
- Commit the final acceptance changes.
- Push the feature branch.
- Verify feature branch CI.
- Create and verify the final pull request.
- Merge the accepted changes.
- Verify main branch CI.
- Synchronize the local main branch.
- Record the final delivery checkpoint.

### Acceptance Conclusion

The Day 02 implementation passed its defined local
engineering acceptance requirements.

The final GitHub delivery and technical handoff must
be completed before declaring the Day 02 milestone
fully delivered.


### D2.12.6 - Technical Handoff Preparation Checkpoint

Documentation consolidation completed successfully.

| Documentation verification | Result |
|---|---:|
| Consolidation tasks | 9/9 |
| Historical preservation checks | 6/6 |
| Baseline consistency checks | 6/6 |
| Documents inspected | 7 |
| Markdown table blocks inspected | 190 |
| Local links inspected | 16 |
| Detected structural issues | 0 |

Day 03 Linux, Java, Maven, Docker and PostgreSQL
environment prerequisites were inspected successfully.

A subsequent interrupted test invocation was inferred
from Control Plane build timestamps and diagnostic dumps.
Its exact initiating process was not established.

The original Control Plane executable was missing,
and 294 original Surefire report files were unavailable.

The Control Plane executable was recovered through
scoped packaging without clean or test execution.

Recovery duration: 29.933 seconds.

Recovery archive verification: 7/7 passed.

The original Node Agent executable remained unchanged.

All 160 remaining report files were preserved during
artifact recovery.

The original 9038-test regression remains historical
acceptance evidence, but the complete original report
collection is no longer available locally.

The recovered Control Plane executable has not undergone
an independent repeat runtime acceptance session.

Additional environment and artifact details are recorded
in DAILY_HANDOFF.md.

Final handoff verification, generated-report cleanup and
GitHub delivery remain pending.


### D2.12.6 - Final Technical Handoff Acceptance

**Date:** 2026-12-14

Technical handoff consolidation passed all eight
defined acceptance checks.

The original Day 01 technical handoff was preserved.

Day 03 Linux, Java, Maven, Docker and PostgreSQL
environment prerequisites were verified.

The missing Control Plane executable was recovered
and passed all seven archive acceptance checks.

Scoped generated-report cleanup completed successfully.

| Verification | Result |
|---|---:|
| Report directories removed | 3 |
| Report files removed | 160 |
| File content bytes removed | 1590593 |
| Tracked files removed | 0 |
| Executable fingerprints preserved | 2/2 |
| Database readiness | Passed |
| Agent state permissions | Passed |
| Whitespace validation | Passed |

Both executable JARs remain available for subsequent
development.

The development database and persisted Agent identity
remain available.

The recovered Control Plane executable has not undergone
an independent repeat runtime acceptance session.

D2.12.5 documentation consolidation is complete.

D2.12.6 technical handoff is ready for final verification.

D2.12.7 final GitHub delivery and CI closure remain pending.

Day 02 must not be declared fully delivered until the
final pull request, main branch CI and local repository
synchronization have been verified.


# Day 03 - Container and Workload Orchestration

**Started:** 2026-12-14

**Baseline commit:** e9970fd0fcee914d3ac66e96491099b8f06ade99

| Task | Status |
|---|---|
| D3.00 Baseline inspection and architecture review | Complete |
| D3.01 Workload runtime abstraction | Complete |
| D3.02 Docker runtime adapter | Complete |
| D3.03 Stable workload identity and idempotency | Complete |
| D3.04 Application and workload database models | Complete |
| D3.05 Resource specification and enforcement | Completed |
| D3.06 Transactional capacity reservations | Completed |
| D3.07 Capacity-aware node scheduler | Completed |
| D3.08 Deployment API and command integration | Completed |
| D3.09 Workload lifecycle and status reporting | Completed |
| D3.10 Inventory reconciliation and recovery | Completed |
| D3.11 Real container lifecycle and distributed E2E | Completed |
| D3.12 Final acceptance, packaging and handoff | Completed |

## D3.00 - Baseline Inspection

The Day 02 regression was repeated on an exported copy of
the baseline commit in Ubuntu WSL.

| Verification | Result |
|---|---:|
| Maven clean verify tests | 9038 |
| Passed during clean verify | 9018 |
| E2E tests skipped by design during clean verify | 20 |
| Failures and errors | 0 |
| Test suites | 227 |
| Separate distributed E2E run | 20/20 |
| Maven clean verify duration | 2 min 36 s |

Inspection identified the following existing constraints:

| Constraint | Resolution |
|---|---|
| Any failed claim or rejected result stops the Agent | D3.08 |
| Execution leases are fixed at 30 seconds | D3.08 |
| An ineligible command blocks the claim queue | D3.08 |
| The HTTP API has no operator authentication | D3.08 |
| Command creation always opens its own transaction | D3.06 |
| RECONCILING container commands have no exit | D3.10 |
| Two development nodes describe one physical host | D3.10 |

The D3.01 to D3.03 design was approved on 2026-12-14 and is
recorded in ADR-158 to ADR-161.

## D3.01 - Workload Runtime Abstraction

Added the WorkloadRuntime interface, its validated input
types and its typed outcomes to the node-agent module.

Added an in-memory runtime for tests and a reusable runtime
contract that the Docker adapter must also pass.

No existing production class was changed. NO_OP remains the
only supported command type.

| Verification | Result |
|---|---:|
| New tests | 94 |
| Maven clean verify tests | 9132 |
| Passed during clean verify | 9112 |
| E2E tests skipped by design during clean verify | 20 |
| Failures and errors | 0 |
| Test suites | 230 |

The distributed E2E suite was not repeated locally for this
task. It passed 20/20 in GitHub CI.

D3.01 was merged through pull request #22.

## D3.02 - Docker Runtime Adapter

Added the Docker implementation of WorkloadRuntime to the
node-agent module. It uses the Docker command-line client
and adds no dependency.

| Area | Implementation |
|---|---|
| Process handling | Argument list without shell, shared time budget, 64 KiB output limit |
| Ownership | Container name plus node, workload and generation labels |
| Specification changes | SHA-256 fingerprint label |
| Isolation | Fixed limits, loopback ports and security options |
| Outcomes | Derived from inspection after every change |

The specification fingerprint was planned for D3.03. It was
added here because the runtime contract requires a changed
specification to be rejected.

Added scripts/verify-docker-runtime.sh, which runs the
runtime contract against real Docker. GitHub CI executes it
after the distributed E2E suite.

The Agent does not use the adapter yet. NO_OP remains the
only supported command type.

| Verification | Result |
|---|---:|
| New unit tests | 81 |
| New real Docker tests | 18 |
| Maven clean verify tests | 9231 |
| Passed during clean verify | 9193 |
| Skipped by design during clean verify | 38 |
| Failures and errors | 0 |
| Test suites | 235 |
| Separate distributed E2E run | 20/20 |
| Separate real Docker run | 18/18 |
| Maven clean verify duration | 2 min 51 s |

The skipped tests are the 20 distributed E2E and 18 real
Docker tests, which run through their own scripts.

The first CI run found a defect that did not occur locally.
Docker 29.4 permanently detached a container from its network
after a port conflict, but reported its next start as
successful. The adapter now reconnects such a container and
verifies that its requested ports are in effect.

The real Docker run was therefore executed with nginx:alpine
on Docker Engine 29.10.0 and 29.4.1 in Ubuntu WSL. It
confirmed an HTTP response, the CPU, memory, swap and process
limits inside the container, and unchanged unrelated
containers and volumes.

D3.02 was merged through pull request #23.

## D3.03 - Stable Workload Identity and Idempotency

Container naming, ownership labels, generation checks and the
specification fingerprint were delivered with D3.02. This
task verified them under concurrency and lost responses.

The Docker 29.4.1 run found a race that did not occur on
29.10.0. Docker reserves a name before its container becomes
visible, so a concurrent start could end with an uncertain
outcome. The adapter now repeats the creation until the
container is visible or the name is free again.

| Real Docker scenario | Observed result |
|---|---|
| Six independent adapters start one workload, five rounds | One container and six identical outcomes in each round |
| Response lost after create | The next start continues with the container |
| Response lost after start | The running container is kept, not restarted |
| Response lost after stop or restart | Inspection shows the applied change |
| Start aborted at eleven different points | One running container |
| New adapter instance | Finds the existing container |

| Verification | Result |
|---|---:|
| New unit tests | 3 |
| New real Docker tests | 4 |
| Maven clean verify tests | 9238 |
| Passed during clean verify | 9196 |
| Skipped by design during clean verify | 42 |
| Failures and errors | 0 |
| Test suites | 235 |
| Separate distributed E2E run | 20/20 |
| Separate real Docker run, Docker 29.10.0 | 22/22 |
| Separate real Docker run, Docker 29.4.1 | 22/22 |
| Maven clean verify duration | 2 min 34 s |


D3.03 was merged through pull request #24.

## D3.04 - Application and Workload Database Models

Added migration V4 with seven tables, two columns on existing
tables and the matching JPA entities and repositories.

WorkloadState moved from the node-agent module to the common
module, because both applications now use it.

| Verified rule | Result |
|---|---|
| V4 on an empty database | Four migrations applied |
| V4 on an existing V3 database | Node and command preserved |
| Invalid rows | Rejected by the expected constraint |
| Rolled-back transaction | No rows left |

No service uses the new tables yet. The development database
was not changed by this task.

| Verification | Result |
|---|---:|
| New tests | 63 |
| Maven clean verify tests | 9301 |
| Passed during clean verify | 9259 |
| Skipped by design during clean verify | 42 |
| Failures and errors | 0 |
| Test suites | 240 |
| Separate distributed E2E run | 20/20 |
| Separate real Docker run, Docker 29.10.0 | 22/22 |
| Separate real Docker run, Docker 29.4.1 | 22/22 |
| Maven clean verify duration | 2 min 33 s |


D3.04 was merged through pull request #25.

## D3.05 - Resource Specification and Enforcement

Moved the validated image, limit and port types to the common
module. Releases and reservations in the Control Plane now use
the same rules as the Agent.

The Docker adapter compares the applied CPU, memory, swap and
process limits with the specification before it accepts or
starts a container.

| Real Docker scenario | Observed result |
|---|---|
| Limits inside a running container | Match the request |
| Smallest accepted limits | Applied exactly |
| More CPUs than the node has | Rejected, no container created |
| Memory changed with docker update | Reported as a conflict |

| Verification | Result |
|---|---:|
| New real Docker tests | 3 |
| Maven clean verify tests | 9310 |
| Passed during clean verify | 9265 |
| Skipped by design during clean verify | 45 |
| Failures and errors | 0 |
| Test suites | 242 |
| Separate distributed E2E run | 20/20 |
| Separate real Docker run, Docker 29.10.0 | 25/25 |
| Separate real Docker run, Docker 29.4.1 | 25/25 |
| Maven clean verify duration | 2 min 29 s |


D3.05 was merged through pull request #26.

## D3.06 - Transactional Capacity Reservations

A deployment is now created in one transaction together with
its workload, reservation and start command. Nothing calls it
from outside yet.

| PostgreSQL scenario | Observed result |
|---|---|
| Ten concurrent requests of 300 millicores for 1000 | Three accepted, 900 reserved |
| Six concurrent requests for one host port | One accepted |
| Six concurrent requests with one idempotency key | One deployment, six equal answers |
| Five concurrent releases of one application | Numbers 1 to 5 |
| Last insert of the transaction fails | No record left |
| Node disabled while the request waits for its lock | Rejected, no record left |
| Five concurrent releases of one reservation | Released once |
| Node registers again with less capacity | New requests rejected, reservation kept |

| Verification | Result |
|---|---:|
| New PostgreSQL integration tests | 21 |
| Maven clean verify tests | 9363 |
| Passed during clean verify | 9318 |
| Skipped by design during clean verify | 45 |
| Failures and errors | 0 |
| Test suites | 248 |
| Separate distributed E2E run | 20/20 |
| Separate real Docker run, Docker 29.10.0 | 25/25 |
| Separate real Docker run, Docker 29.4.1 | 25/25 |
| Maven clean verify duration | 2 min 34 s |


D3.06 was merged through pull request #27.

## D3.07 - Capacity-Aware Node Scheduler

Deployments are now placed on the suitable node that keeps the
largest free share of its scarcer resource. The choice is
checked again under the node lock.

| PostgreSQL scenario | Observed result |
|---|---|
| Sixteen concurrent requests, nine fit on three nodes | Nine accepted: two, three and four per node |
| Nodes of equal capacity | Ordered by node ID in repeated runs |
| Node disabled, unreconciled, without heartbeat or too small | Not proposed, counted by reason |
| Six applications use one idempotency key concurrently | One accepted, five conflicts |
| Repeated request while all nodes are full | Existing deployment returned |

| Verification | Result |
|---|---:|
| New PostgreSQL integration tests | 8 |
| Maven clean verify tests | 9378 |
| Passed during clean verify | 9333 |
| Skipped by design during clean verify | 45 |
| Failures and errors | 0 |
| Test suites | 251 |
| Separate distributed E2E run | 20/20 |
| Separate real Docker run, Docker 29.10.0 | 25/25 |
| Separate real Docker run, Docker 29.4.1 | 25/25 |
| Maven clean verify duration | 3 min 10 s |


D3.07 was merged through pull request #28.

## D3.08 - Deployment API and Workload Commands

Operators can deploy, read, stop and restart a container
through an API protected by an operator token. The Agent
executes the start, stop and restart commands with Docker.

The Agent now submits a result again after a temporary failure
and continues to poll, instead of ending its process.

| PostgreSQL and HTTP scenario | Observed result |
|---|---|
| Missing token, wrong token or node credential | 401 before the body is read |
| Paths that are neither Agent nor health paths | All four protected |
| Same key repeated, then used with other content | 200 with equal body, then 409 |
| No node fits | 409 NO_SUITABLE_NODE, nothing stored |
| Start, restart, stop, restart | Commands in this order, resources released after the stop |
| Stop result with a running container | Rejected, resources kept |
| Failed start or failed stop | Resources kept until a successful stop |
| Four concurrent stop and restart requests | One command, three conflicts |
| Restart of a stopped deployment on a full node | 409 INSUFFICIENT_CPU |
| Node requires reconciliation | Start not allocated, stop allowed |
| Lease of a start or stop expired | Repeated, late result rejected |
| Lease of a restart expired | RECONCILING, not repeated |
| Acknowledgement of a result lost | Same Agent submits again, stored result returned |

| Verification | Result |
|---|---:|
| New PostgreSQL and HTTP integration tests | 32 |
| Maven clean verify tests | 9451 |
| Passed during clean verify | 9406 |
| Skipped by design during clean verify | 45 |
| Failures and errors | 0 |
| Test suites | 254 |
| Separate distributed E2E run | 20/20 |
| Separate real Docker run, Docker 29.10.0 | 25/25 |
| Separate real Docker run, Docker 29.4.1 | 25/25 |
| Maven clean verify duration | 2 min 34 s |


D3.08 was merged through pull request #29.

## D3.09 - Workload Status Reporting

The Agent now reports the state of its containers every 15
seconds and after each start, stop or restart. The Control
Plane stores the observation and a workload event for each
change.

| PostgreSQL scenario | Observed result |
|---|---|
| Container runs, stays, exits, is replaced and removed | Four events, one unchanged answer |
| Repeated or older sequence | 409 STALE_REPORT, nothing changed |
| Other registration epoch | 409 REGISTRATION_EPOCH_MISMATCH |
| Workload of another node | Answered as unknown, not changed |
| Report about another generation | Ignored, sequence used |
| Two concurrent reports with one sequence | One accepted, one 409 |
| Disabled or removed node | 403, nothing changed |

| Agent scenario | Observed result |
|---|---|
| Container disappears | Reported as ABSENT once |
| Report fails temporarily | Absence repeated with a new sequence |
| Container paused or duplicated | Not reported, not absent |
| Docker unavailable | No report, new attempt after 2 to 30 seconds |
| 250 workloads | Three reports of 100, 100 and 50 |

| Verification | Result |
|---|---:|
| New PostgreSQL and HTTP integration tests | 10 |
| Maven clean verify tests | 9546 |
| Passed during clean verify | 9499 |
| Skipped by design during clean verify | 47 |
| Failures and errors | 0 |
| Test suites | 263 |
| Separate distributed E2E run | 20/20 |
| Separate real Docker run, Docker 29.10.0 | 27/27 |
| Separate real Docker run, Docker 29.4.1 | 27/27 |
| Maven clean verify duration | 2 min 39 s |


D3.09 was merged through pull request #30.

## D3.10 - Inventory Reconciliation and Recovery

The Agent now sends a complete inventory of its containers at
start, every five minutes and when the node requires
reconciliation. The Control Plane compares it with the
workloads of the node, records what it finds and completes the
reconciliation of a node without untracked containers.

Two constraints found in D3.00 are resolved. A restart without
result no longer stays RECONCILING, and two Agents on one
Docker engine count only the containers with their own node
label. Such Agents still register the capacity of the host
twice, so that setup remains for tests only.

| PostgreSQL scenario | Observed result |
|---|---|
| Every container tracked, one workload missing | Node reconciled, missing workload ABSENT |
| Container without workload identity | Node stays unreconciled |
| Running or paused container of no workload | Node stays unreconciled |
| Exited container of no workload | Counted, node reconciled |
| Untracked container on a reconciled node | Counted, not unreconciled again |
| Created, paused and older-generation containers | Two mismatched, one uncertain, one recorded |
| Same observation as the last report | No new event |
| Container of a workload of another node | Unexpected, workload unchanged |
| Restart without result, then inventory | Restart FAILED, new stop accepted |
| Status report and inventory share a sequence | Reused sequence 409 STALE_REPORT |
| Invalid inventory, other epoch, no credential | Rejected, nothing changed |
| Two concurrent inventories with one sequence | One accepted, one 409 |

| Agent scenario | Observed result |
|---|---|
| Agent start | Inventory before the first report |
| Five minutes since the last inventory | Inventory instead of a report |
| Heartbeat answer requires reconciliation | Inventory, at most every 30 seconds |
| Inventory fails temporarily | Sent again with a new sequence |
| More than 500 containers | No inventory, reports continue |
| Container without workload identity, real Docker | Counted as unidentified |
| Real Agent enrolls | Node reconciled by its first inventory |

| Verification | Result |
|---|---:|
| New PostgreSQL and HTTP integration tests | 11 |
| Maven clean verify tests | 9603 |
| Passed during clean verify | 9555 |
| Skipped by design during clean verify | 48 |
| Failures and errors | 0 |
| Test suites | 268 |
| Separate distributed E2E run | 20/20 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Maven clean verify duration | 3 min 00 s |

The first feature branch CI run failed in the status worker supervisor test added by D3.09. When the status worker failed at once, the supervisor could interrupt the heartbeat thread before its worker started, so the test expected an exit that never had to happen. The test now lets the status worker fail only after the heartbeat worker runs. The test failed every time when the heartbeat thread was delayed and passed after the change, and the common and Agent suites were then run five times on two CPUs before the next push.

| Stability check | Result |
|---|---:|
| Status worker supervisor test repeated on one CPU | 2003 passed, 0 failures |
| Common and Agent suites, five runs on two CPUs | 5 x 5602 run, 0 failures |


D3.10 was merged through pull request #31.

## D3.11 - Real Container Lifecycle and Distributed E2E

The distributed E2E gate now deploys real nginx containers
through the operator API to packaged Agents on the Docker
engine of the host. It runs 25 tests: the 20 command tests and
5 workload tests.

| Workload E2E scenario | Observed result |
|---|---|
| Deploy nginx with a published port | Start succeeded, observed RUNNING, HTTP 200 |
| Restart through the API | Restart succeeded, HTTP 200 again |
| Stop through the API | Observed EXITED, reservation released, port closed |
| Container removed with docker rm | Observed ABSENT, desired state and reservation kept |
| Two deployments with two Agents | One container on each node, labelled with its node |
| Agent stopped until the node is UNREACHABLE | Restarted Agent reconciles the node with matching=1 |
| Deployment after that reconciliation | Placed on the node and started |
| Missing or wrong operator token | 401, nothing stored |
| CPU request equal to the registered capacity | 409 NO_SUITABLE_NODE |
| Same idempotency key twice | 201, then 200 with the same deployment |
| Four concurrent deployments for one host port | One 201, three 409 |
| Containers after these requests | Two, one for each accepted deployment |

A restart of the Control Plane process is not part of these
tests, because the Control Plane runs inside the test process.

| Verification | Result |
|---|---:|
| New distributed E2E tests | 5 |
| Maven clean verify tests | 9608 |
| Passed during clean verify | 9555 |
| Skipped by design during clean verify | 53 |
| Failures and errors | 0 |
| Test suites | 269 |
| Separate distributed E2E run | 25/25 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common and Agent suites, five runs on two CPUs | 5 x 5602 run, 0 failures |
| Maven clean verify duration | 3 min 05 s |


D3.11 was merged through pull request #32.

## D3.12 - Final Acceptance, Packaging and Handoff

The final Day 03 source was packaged, passed the complete
regression with every test enabled, migrated a copy of the
development database and ran the workload lifecycle
demonstration three times.

scripts/demo-workload-lifecycle.sh starts the packaged Control
Plane and one Agent and deploys nginx:alpine. It restarts the
Control Plane and checks that the deployment, its container and
the Agent connection survive, then restarts and stops the
container.

| Acceptance check | Result |
|---|---|
| Complete regression with E2E and Docker tests | 9608 passed, 0 skipped |
| Test suites | 269 |
| Distributed E2E tests | 25/25 |
| Real Docker runtime tests | 28/28 |
| Executable artifact integrity | 2/2 |
| Copy of the development database migrated to V4 | Passed, row counts preserved |
| Workload lifecycle demonstration | 3/3 runs |
| Tokens in demonstration output and logs | 0 |
| Scoped security review | Passed |

| Verification | Result |
|---|---:|
| Maven clean verify tests | 9608 |
| Passed during clean verify | 9555 |
| Skipped by design during clean verify | 53 |
| Failures and errors | 0 |
| Test suites | 269 |
| Separate distributed E2E run | 25/25 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common and Agent suites, five runs on two CPUs | 5 x 5602 run, 0 failures |
| Distributed E2E gate, three runs | 3 x 25 run, 0 failures |
| Maven clean verify duration | 2 min 32 s |

The first E2E run of these gates failed: two E2E tests read
the Agent log as soon as PostgreSQL showed the reconciled node,
before the Agent had logged the inventory answer. Both now wait
for the log line, and AgentProcessHarness offers awaitOutput
for this. With the log line delayed by two seconds, the earlier
tests failed and the corrected tests passed.

### Day 03 Completion Gate

| Gate | Evidence |
|---|---|
| Real container deployment works through the API | D3.11 E2E tests and the demonstration |
| No duplicate containers in tests | D3.03 identity tests, D3.11 concurrent requests, one container after the Control Plane restart |
| No over-allocation in tests | D3.06 reservation tests, D3.11 oversized and concurrent requests |
| State survives restart | Agent restart in the D3.11 E2E tests, Control Plane restart in the demonstration |

### Day 03 Totals

| Metric | End of Day 02 | End of Day 03 |
|---|---:|---:|
| Automated tests | 9038 | 9608 |
| Test suites | 227 | 269 |
| Production Java files | 175 | 265 |
| Test-source Java files | 232 | 278 |
| Database migrations | 3 | 4 |
| Application database tables | 6 | 13 |
| Distributed E2E tests | 20 | 25 |
| Architecture decision records | 157 | 180 |

Day 03 was delivered through pull requests #22 to #33.

### Day 04 Prerequisites

- D3.12 merged and its main branch CI passed.
- Local main synchronized with the remote main and clean.
- An approved Day 04 design for the load balancer and rate
  limiter: gateway scope, module placement and contracts.

D3.12 was merged through pull request #33.

# Day 04 - Load Balancer and Rate Limiter

**Started:** 2026-12-15

**Baseline commit:** 872f4fa5d353630d688ca56d20294b3ca32f9d99

| Task | Status |
|---|---|
| D4.00 Baseline inspection and architecture review | Complete |
| D4.01 Gateway foundation and contracts | Completed |
| D4.02 Reverse proxy | Completed |
| D4.03 Backends from the Control Plane | Completed |
| D4.04 Round robin | Completed |
| D4.05 Active-backup | Completed |
| D4.06 Backend health monitoring | Completed |
| D4.07 Failover and error handling | Completed |
| D4.08 Token bucket | Completed |
| D4.09 Bounded client limiter | Completed |
| D4.10 Rate limit policies | Completed |
| D4.11 Real workload gateway E2E and benchmarks | Completed |
| D4.12 Final acceptance, packaging and handoff | Completed |

## D4.00 - Baseline Inspection

| Check | Result |
|---|---|
| Local main, remote main and HEAD | 872f4fa, clean |
| D3.12 pull request | #33 merged |
| Branch, pull request and main CI of D3.12 | #98, #99 and #100 passed |
| Committed handoff | Day 03 Technical Handoff |
| Java, Maven and Docker in Ubuntu WSL | 21.0.13.1, 3.9.16 and 29.10.0 |

The D3.12 gates had run on the same commit: 9608 tests with
E2E and Docker enabled, E2E 3 x 25 and Docker 28/28 on two
engine versions.

Inspection identified the following constraints for the
gateway:

| Constraint | Resolution |
|---|---|
| Containers publish their ports on 127.0.0.1 only | The gateway runs on the same host and listens on loopback |
| Node hostnames are reported by the Agents | The gateway builds 127.0.0.1:hostPort itself |
| An application can have several deployments | Each RUNNING deployment is one backend |
| No Control Plane API lists the running workloads | D4.03 adds GET /api/v1/gateway/routes |
| X-Forwarded-For can be set by any client | Trusted only from configured proxies |

The gateway design was approved on 2026-12-15 and is recorded
in ADR-181 to ADR-186: a separate gateway module and process,
backends from a read-only Control Plane endpoint, automatic
failback to the oldest deployment and rate limits by TCP peer
address.

## D4.01 - Gateway Foundation and Contracts

Added the gateway module, a plain Java process without Spring.
It reads a validated configuration, listens on 127.0.0.1:8090,
parses /apps/{project}/{application}/{rest} routes, rejects dot
segments, absolute-form targets and unsupported methods, limits
concurrent routed requests and answers errors in a fixed JSON
format. No route has a backend yet, so every valid application
path receives 404.

No production class of the other modules was changed.

The packaged gateway was started in Ubuntu WSL:

| Runtime check | Result |
|---|---|
| Executable jar | 2524656 bytes |
| Ready after start | 360 ms |
| GET and HEAD /gateway/health | 200 |
| POST /gateway/health | 405 |
| /apps/demo/web/index.html?a=1 and /other | 404 ROUTE_NOT_FOUND |
| Encoded dot segment | 400 INVALID_REQUEST |
| TRACE | 405 with Allow |
| Listener | Loopback only |
| SIGTERM | Gateway stopped |
| Public listener address or unsafe Control Plane URL | Exit code 2, configured value not printed |

| Verification | Result |
|---|---:|
| New tests | 77 |
| Maven clean verify tests | 9685 |
| Passed during clean verify | 9632 |
| Skipped by design during clean verify | 53 |
| Failures and errors | 0 |
| Test suites | 273 |
| Separate distributed E2E run | 25/25 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent and gateway suites, five runs on two CPUs | 5 x 5679 run, 0 failures |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, three runs | 3 x 25 run, 0 failures |
| Maven clean verify duration | 2 min 58 s |

The first stress run of these gates failed once: a gateway test
read the number of free request slots as soon as the client had
the answer, before the server had returned the slot. The tests
now wait up to ten seconds for the slot. With the return
delayed by 200 ms, the earlier checks failed and the corrected
test passed.

D4.01 was merged through pull request #34.

## D4.02 - Reverse Proxy

Added forwarding to the gateway. A routed request goes to
127.0.0.1:{hostPort} of the backend that a selector chooses,
with hop-by-hop headers removed in both directions, the Host of
the backend, X-Forwarded headers set by the gateway, redirects
passed on and the response body streamed. The request body
limit, one timeout for the whole backend exchange and the 413,
502, 503 and 504 answers are in place. See ADR-187.

The process starts with a selector without routes, so every
valid application path still receives 404 until D4.03 adds the
backends from the Control Plane.

An answer that cannot be completed after its headers were sent
now closes the client connection. The listener of the JDK keeps
such a connection open otherwise, and closing the exchange would
end a chunked answer as if it were complete.

Running the gateway suite on one processor showed that the
listener of JDK 21 pins a virtual thread while it waits for a
slow client: an 8 MiB answer and a client that did not read its
answer stopped every other request. The listener now runs on a
bounded pool of platform threads. With virtual threads, the new
slow-client test timed out on one processor; with the pool, the
complete gateway suite passed three times on one processor. See
ADR-188.

The packaged gateway was started in Ubuntu WSL:

| Runtime check | Result |
|---|---|
| Executable jar | 2544616 bytes |
| Ready after start | 752 ms |
| GET and HEAD /gateway/health | 200 |
| POST /gateway/health | 405 |
| Valid application path without routes | 404 ROUTE_NOT_FOUND |
| Encoded dot segment | 400 INVALID_REQUEST |
| TRACE | 405 with Allow |
| Listener | Loopback only |
| SIGTERM | Gateway stopped |
| Public listener address or unsafe Control Plane URL | Exit code 2, configured value not printed |

| Verification | Result |
|---|---:|
| New tests | 37 |
| Maven clean verify tests | 9722 |
| Passed during clean verify | 9669 |
| Skipped by design during clean verify | 53 |
| Failures and errors | 0 |
| Test suites | 276 |
| Separate distributed E2E run | 25/25 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent and gateway suites, five runs on two CPUs | 5 x 5716 run, 0 failures |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, three runs | 3 x 25 run, 0 failures |
| Maven clean verify duration | 3 min 48 s |

The first one-processor runs of the gateway suite also found two
tests that read the log before the gateway had written it after
its answer. They now wait up to ten seconds for the line.

D4.02 was merged through pull request #35.

## D4.03 - Backends from the Control Plane

Added GET /api/v1/gateway/routes to the Control Plane. It lists,
per project and application, the workloads that are desired
RUNNING, last observed RUNNING, on a READY node and published on
a host port, oldest deployment first. It is protected by a
separate gateway token whose SHA-256 hash is configured in
CLOUDFORGE_GATEWAY_TOKEN_HASH; the operator token and node
credentials are refused there, and the gateway token is refused
everywhere else. The answer contains no node data, and nothing
is stored for the gateway.

The gateway polls this endpoint every two seconds with
CLOUDFORGE_GATEWAY_TOKEN. A complete valid answer replaces the
route table as a whole; an answer with any invalid part, a
failed poll and an answer older than the table in use keep the
current routes, so a removed backend cannot return. The gateway
connects only to 127.0.0.1 and the published host port. Until
D4.04, each request goes to the oldest backend of its route.
See ADR-189.

The packaged Control Plane and gateway were started in Ubuntu WSL
on the test database, each with a random gateway token:

| Runtime check | Result |
|---|---|
| Executable gateway jar | 2559511 bytes |
| Gateway ready after start | 470 ms |
| Routes with the gateway token | 200, Cache-Control: no-store |
| Routes without a token, with the operator token, with a wrong token | 401 |
| Deployment API with the gateway token | 401 |
| POST to the routes path | 405 |
| Gateway with the correct token while the Control Plane ran | No failed update logged |
| Gateway with a wrong token | "The Control Plane refused the gateway token", routes kept |
| Gateway after the Control Plane stopped | "The Control Plane could not be reached", routes kept |
| Application path without running workloads | 404 |
| Token in any log | 0 occurrences |
| Control Plane errors | 0 |

| Verification | Result |
|---|---:|
| New tests | 46 |
| Maven clean verify tests | 9768 |
| Passed during clean verify | 9715 |
| Skipped by design during clean verify | 53 |
| Failures and errors | 0 |
| Test suites | 283 |
| Separate distributed E2E run | 25/25 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent and gateway suites, five runs on two CPUs | 5 x 5757 run, 0 failures |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, three runs | 3 x 25/25 |
| Maven clean verify duration | 3 min 40 s |

## Gateway listener without Nagle delay

D4.03 was merged through pull request #36.

A trial of the gateway benchmark planned for D4.11 found that a
request through the gateway took about 47 ms at the median, also
for /gateway/health. The HTTP server of the JDK writes the headers
and the body of an answer separately and leaves Nagle's algorithm
on unless sun.net.httpserver.nodelay is set, so on a keep-alive
connection the last part of each answer waited for the delayed
acknowledgement of the client. The gateway now sets this property
before it creates its listener, unless it was set explicitly. See
the amendment of ADR-188.

The packaged gateway was started in Ubuntu WSL in front of an
nginx container, with routes from a stub of the routes API. Each
row measures 250 sequential requests on one keep-alive connection,
after 50 requests of warmup:

| Target | p50 | p99 |
|---|---:|---:|
| nginx directly | 0.226 ms | 0.358 ms |
| Through the gateway | 1.839 ms | 3.128 ms |
| /gateway/health | 0.364 ms | 1.177 ms |
| Through the gateway, nodelay explicitly false | 48.308 ms | 56.029 ms |
| /gateway/health, nodelay explicitly false | 43.990 ms | 44.640 ms |

| Verification | Result |
|---|---:|
| New tests | 2 |
| Maven clean verify tests | 9770 |
| Passed during clean verify | 9717 |
| Skipped by design during clean verify | 53 |
| Failures and errors | 0 |
| Test suites | 283 |
| Separate distributed E2E run | 25/25 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent and gateway suites, five runs on two CPUs | 5 x 5759 run, 0 failures |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, three runs | 3 x 25/25 |
| Maven clean verify duration | 2 min 48 s |

The listener fix was merged through pull request #37.

## D4.04 - Round Robin

Added backend selection to the gateway. The load balancer reads
the route table once per request, keeps the eligible backends and
lets a balancing strategy choose. Round robin keeps one atomic
counter per route and selects the candidate at the counter modulo
the number of candidates. A counter that wraps stays inside the
list, routes that left the table lose their counter, and a route
whose backends are all ineligible answers 503. Until D4.06 every
backend in the table is eligible. See ADR-190.

Tolerance agreed before the distribution tests: on a fixed set of
backends, sequential and concurrent requests are split exactly
evenly; during membership changes only the absence of index
errors and of backends outside the table is required. With
8 threads and 40000 selections over two backends, each received
exactly 20000.

The packaged gateway was started in Ubuntu WSL in front of two
nginx containers, with both as backends of one route from a stub
of the routes API:

| Runtime check | Result |
|---|---|
| Executable gateway jar | 2563810 bytes |
| Answers to 100 sequential requests | 100 x 200 |
| Requests logged by the first backend | 50 |
| Requests logged by the second backend | 50 |
| Requests logged twice | 0 |
| Order of the backends | Strictly alternating |
| Keep-alive /gateway/health, 250 requests | p50 0.893 ms, p99 2.519 ms |

| Verification | Result |
|---|---:|
| New tests | 13 |
| Maven clean verify tests | 9783 |
| Passed during clean verify | 9730 |
| Skipped by design during clean verify | 53 |
| Failures and errors | 0 |
| Test suites | 284 |
| Separate distributed E2E run | 25/25 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent and gateway suites, five runs on two CPUs | 5 x 5772 run, 0 failures |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, three runs | 3 x 25/25 |
| Maven clean verify duration | 3 min 17 s |

D4.04 was merged through pull request #38.

## D4.05 - Active-Backup

Added active-backup selection, chosen for all routes with
CLOUDFORGE_GATEWAY_BALANCING=active-backup; round-robin stays the
default. The oldest deployment of a route is its primary and the
others are backups in table order. A request goes to the first
eligible backend, so failover and failback follow eligibility
alone, without a cooldown. An unknown mode stops the gateway with
exit code 2 and a message that names the variable, not the value.
See ADR-191.

The transition tests cover a healthy primary, primary failure,
backup failure, failure of the primary and the first backup,
primary recovery, removal of the primary from the table, equal
creation times and 4000 concurrent selections after a failover,
which all went to the first backup.

The packaged gateway was started in Ubuntu WSL in front of two
nginx containers, both backends of one route from a stub of the
routes API; the first is the older deployment:

| Runtime check | Result |
|---|---|
| Executable gateway jar | 2566988 bytes |
| Default mode, 100 sequential requests | 100 x 200; 50 and 50, strictly alternating |
| active-backup, 100 sequential requests | 100 x 200; 100 to the older backend, 0 to the other |
| Requests logged twice | 0 in both modes |
| CLOUDFORGE_GATEWAY_BALANCING=least-secret | Exit code 2, configured value not printed |

| Verification | Result |
|---|---:|
| New tests | 15 |
| Maven clean verify tests | 9798 |
| Passed during clean verify | 9745 |
| Skipped by design during clean verify | 53 |
| Failures and errors | 0 |
| Test suites | 286 |
| Separate distributed E2E run | 25/25 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent and gateway suites, five runs on two CPUs | 5 x 5787 run, 0 failures |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, three runs | 3 x 25/25 |
| Maven clean verify duration | 2 min 59 s |

D4.05 was merged through pull request #39.

## D4.06 - Backend Health Monitoring

Added the health monitor of the gateway. Every second it aligns
its records with the route table and probes each backend that has
no probe in progress with GET / on four probe threads, with a
timeout of 500 ms. A new backend is UNKNOWN and receives no
requests until a probe succeeds; three failures in a row make it
UNHEALTHY and two successes in a row HEALTHY again. A result for a
backend that was removed, or removed and added again, is
discarded. The load balancer now offers only healthy backends to
round robin and active-backup. See ADR-192.

The packaged gateway was started in Ubuntu WSL with default probe
settings in front of one nginx container, with routes from a stub
of the routes API. Times are measured from the start of the
gateway or from the moment the docker command began:

| Runtime check | Result |
|---|---|
| Executable gateway jar | 2578923 bytes |
| First HEALTHY after the gateway started | 1433 ms |
| Answer while HEALTHY | 200 |
| docker stop -t 1 | took 905 ms |
| UNHEALTHY after the stop began | 2958 ms |
| Answer while UNHEALTHY | 503 NO_HEALTHY_BACKEND |
| docker start | took 661 ms |
| HEALTHY again after the start began | 1939 ms |
| Answer after recovery | 200 |
| Two HEALTHY nginx backends, round robin and active-backup | 50/50 alternating; 100 to the older backend |
| CLOUDFORGE_GATEWAY_HEALTH_TIMEOUT_MS above the interval | Exit code 2 |

| Verification | Result |
|---|---:|
| New tests | 22 |
| Maven clean verify tests | 9820 |
| Passed during clean verify | 9767 |
| Skipped by design during clean verify | 53 |
| Failures and errors | 0 |
| Test suites | 288 |
| Separate distributed E2E run | 25/25 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent and gateway suites, five runs on two CPUs | 5 x 5809 run, 0 failures |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, three runs | 3 x 25/25 |
| Maven clean verify duration | 2 min 58 s |

D4.06 was merged through pull request #40.

## D4.07 - Failover and Error Handling

Verified failover through the whole gateway: real HTTP backends,
the health monitor with a 200 ms interval, the load balancer, the
reverse proxy and the listener. No production class changed; the
behaviour comes from D4.02 and D4.04 to D4.06, and the failure
answers are recorded in API_CONTRACTS.

| Scenario | Verified result |
|---|---|
| Round robin, one of two backends stops | After UNHEALTHY, 6 of 6 requests to the other backend |
| Both backends stop | 503 NO_HEALTHY_BACKEND without a backend address |
| One backend restarts on its port | HEALTHY again, then 2 of 2 requests to it |
| Active-backup, primary stops | 3 of 3 requests to the backup |
| Active-backup, primary restarts | 2 of 2 requests to the primary |
| Backend removed from the route table | 4 of 4 following requests to the remaining backend |
| Route removed | 404 ROUTE_NOT_FOUND |
| POST whose connection breaks at the primary | 502 once; the primary saw 1 POST, the backup none; the primary stays HEALTHY |
| Backend that never answers a probe | No request reaches it |

The full gateway suite, with these tests, passed 30 of 30 runs on
one processor. The packaged gateway passed the runtime checks with
real nginx containers: 50/50 round robin, active-backup to the older
deployment, UNHEALTHY 2914 ms after docker stop began with 503 while
down, and HEALTHY again 1956 ms after docker start began.

| Verification | Result |
|---|---:|
| New tests | 6 |
| Maven clean verify tests | 9826 |
| Passed during clean verify | 9773 |
| Skipped by design during clean verify | 53 |
| Failures and errors | 0 |
| Test suites | 289 |
| Separate distributed E2E run | 25/25 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent and gateway suites, five runs on two CPUs | 5 x 5815 run, 0 failures |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, three runs | 3 x 25/25 |
| Maven clean verify duration | 2 min 58 s |

D4.07 was merged through pull request #41.

## D4.08 - Token Bucket

Added the token bucket of the gateway rate limiter, not yet
applied to requests. A bucket keeps its balance as an exact
integer, refills by elapsed monotonic time, caps at its capacity,
and refuses a request without taking tokens. A refused request
learns the exact time until a token is available, rounded up to
whole seconds for Retry-After. See ADR-193.

The fake-clock tests cover exactly B passes at frozen time, no
debit on refusal, refill at the configured rate, fractions kept
between requests, a year of idle time, the time until the next
token down to one nanosecond, rounding to whole seconds, larger
costs, time that runs backwards, a wrapping nanosecond counter
and the largest allowed budget.

The bucket is not used by request handling yet, so the packaged
gateway answered as after D4.07: 50/50 round robin and
active-backup to the older deployment with two nginx containers,
UNHEALTHY 2964 ms after docker stop began with 503 while down, and
HEALTHY again 1992 ms after docker start began.

| Verification | Result |
|---|---:|
| New tests | 14 |
| Maven clean verify tests | 9840 |
| Passed during clean verify | 9787 |
| Skipped by design during clean verify | 53 |
| Failures and errors | 0 |
| Test suites | 290 |
| Separate distributed E2E run | 25/25 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent and gateway suites, five runs on two CPUs | 5 x 5829 run, 0 failures |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, three runs | 3 x 25/25 |
| Maven clean verify duration | 3 min 1 s |

D4.08 was merged through pull request #42.

## D4.09 - Bounded Client Limiter

Added the rate limiter that holds the buckets of every route and
client within a fixed number of keys, not yet applied to requests.
Each key has its own lock; a full table frees only buckets that
have refilled to capacity, at most 256 per pass, and new clients
that find no slot share the overflow bucket of their route. A
removed bucket is marked retired, so a key never has two live
buckets. See ADR-194.

| Concurrency test | Result |
|---|---|
| 16 threads, 1600 attempts on one key with a budget of 50 at frozen time | Exactly 50 passed |
| 8 threads, 4000 new clients, at most 10 keys, budget 5 | At most 10 keys tracked, at most 55 passed |
| Eviction racing with requests of one key for 20 ms of fake time | Passes stayed within 3 + 1 per ms |
| Full table, new clients | Shared overflow bucket, no bypass |
| Bucket that owes tokens while the table is full | Kept, still refused |

The limiter is not used by request handling yet, so the packaged
gateway answered as after D4.08: 50/50 round robin and
active-backup to the older deployment with two nginx containers,
UNHEALTHY 2954 ms after docker stop began with 503 while down, and
HEALTHY again 1935 ms after docker start began.

The same pull request makes GatewayRouteApiIntegrationTest assert
explicitly which workloads the routes exclude.

| Verification | Result |
|---|---:|
| New tests | 9 |
| Maven clean verify tests | 9849 |
| Passed during clean verify | 9796 |
| Skipped by design during clean verify | 53 |
| Failures and errors | 0 |
| Test suites | 291 |
| Separate distributed E2E run | 25/25 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28, second attempt |
| Common, Agent and gateway suites, five runs on two CPUs | 5 x 5838 run, 0 failures |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, three runs | 3 x 25/25 |
| Maven clean verify duration | 2 min 49 s |

The engine inside the Docker 29.4.1 container did not start on
the first attempt; the second attempt started it and passed.

D4.09 was merged through pull request #43.

## D4.10 - Rate Limit Policies

Applied the rate limiter to requests. Every known route has a
default budget of 100 requests and 50 a second per client address,
with overrides and exemptions per route. The limit runs after the
route lookup and before the health check and forwarding; a request
over its budget receives 429 RATE_LIMITED with Retry-After and
never reaches a backend. X-Forwarded-For counts only from
configured trusted proxies. See ADR-195.

| Pipeline test | Result |
|---|---|
| Third request with a budget of 2 | 429, Retry-After: 1, fixed body, backend not called |
| Two routes | Separate budgets |
| Route with the limit off | 10 of 10 passed |
| Five requests to an unknown route | 404, no token taken |
| Spoofed X-Forwarded-For from an untrusted client | Ignored, the peer is charged |
| X-Forwarded-For from a trusted proxy | The forwarded client is charged |
| Half a second later with 2 tokens a second | One more request passes |
| 40 concurrent requests with a budget of 2 | 2 passed, 38 refused, 2 reached the next step |
| /gateway/health while limited | 200 |

The packaged gateway was started in Ubuntu WSL in front of one
nginx container, with routes from a stub of the routes API:

| Runtime check | Result |
|---|---|
| Executable gateway jar | 2599717 bytes |
| Capacity 5, 1 a second: 10 requests, each with a different spoofed X-Forwarded-For | 5 x 200, 5 x 429 |
| Refused answer | 429, Retry-After: 1, Cache-Control: no-store, RATE_LIMITED body |
| Requests logged by the container | 5 |
| /gateway/health while limited | 200 |
| CLOUDFORGE_GATEWAY_RATE_ROUTES=demo/web=off, 20 requests | 20 x 200 |
| Malformed CLOUDFORGE_GATEWAY_RATE_ROUTES | Exit code 2, value not printed |
| Host name in CLOUDFORGE_GATEWAY_TRUSTED_PROXIES | Exit code 2, value not printed |
| Default limit, two nginx backends, 100 sequential requests | 100 x 200, 50/50 round robin |

| Verification | Result |
|---|---:|
| New tests | 26 |
| Maven clean verify tests | 9875 |
| Passed during clean verify | 9822 |
| Skipped by design during clean verify | 53 |
| Failures and errors | 0 |
| Test suites | 294 |
| Separate distributed E2E run | 25/25 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent and gateway suites, five runs on two CPUs | 5 x 5864 run, 0 failures |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, three runs | 3 x 25/25 |
| Maven clean verify duration | 2 min 57 s |

D4.10 was merged through pull request #44.

## D4.11 - Real Workload Gateway E2E and Benchmarks

Added three gateway tests to the distributed E2E gate, which now
expects 28 tests. Each test deploys two nginx workloads of one
application through the operator API to a packaged Node Agent,
starts the packaged gateway with a gateway token against the
Control Plane, and counts requests in the access logs of the
containers. A failed backend is simulated with docker pause, which
keeps the workload RUNNING in the Control Plane, so only the health
monitor can take it out of rotation. See ADR-196.

| E2E scenario | Verified result |
|---|---|
| Routes API with two workloads | Both listed, oldest deployment first |
| 20 requests in round robin | 10 to each container, each request logged once |
| Prefix, query and answers of the backend | Prefix stripped, query kept, nginx 404 and 405 passed through, HEAD 200 |
| Spoofed X-Forwarded-For | Not forwarded; the container sees the gateway address |
| Other application of the project | 404 ROUTE_NOT_FOUND |
| Active-backup, primary paused | UNHEALTHY, then every request to the backup |
| Both paused | 503 NO_HEALTHY_BACKEND |
| Primary unpaused | HEALTHY, then every request to the primary again |
| Operator stop of a workload | Routes updated to one backend, then 404 after the last |
| 20 concurrent requests, capacity 5 and 1 a second | 429 with Retry-After: 1 beyond the budget; the container saw only accepted requests; another client address still passed |

GatewayBenchmarkE2eTest and scripts/benchmark-gateway.sh measure
the gateway on request; the tolerances were fixed in the test
before the measured run. The results are in BENCHMARKS.

The benchmark ran for 20 seconds per mode after 5 seconds of
warmup, with 16 client threads:

| Benchmark check | Result |
|---|---|
| Round robin distribution | 3714 / 3714 |
| Active-backup distribution | 9548 / 0 |
| Errors in direct, round robin and active-backup runs | 0 |
| Limiter, capacity and rate 81 | 1695 accepted of an upper bound of 1703 |
| Primary paused to UNHEALTHY under load | 4488 ms, tolerance 4500 ms |
| Primary unpaused to HEALTHY under load | 1484 ms, tolerance 3000 ms |
| Requests a second, direct / round robin / active-backup | 886.7 / 322.8 / 400.6 |

A separate measurement of the packaged gateway alone found
that a proxied request costs about 1.7 ms of gateway CPU,
mostly in the JDK HttpClient that sends the backend request.
BENCHMARKS records the method, all numbers and the
limitations.

| Verification | Result |
|---|---:|
| New tests | 4 |
| Maven clean verify tests | 9879 |
| Passed during clean verify | 9822 |
| Skipped by design during clean verify | 57 |
| Failures and errors | 0 |
| Test suites | 296 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent and gateway suites, five runs on two CPUs | 5 x 5864 run, 0 failures |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, further runs | 3 x 28/28 |
| Maven clean verify duration | 2 min 56 s |

One further E2E run failed after the host slept for about
eight hours during a workload test: a Node Agent process
exited after the pause. The run was repeated twice on the
same build, and both passed with 28/28.

The passed count equals that of D4.10: the four new tests run
only in the E2E gate and on request. All 25 E2E tests of
Day 03 still passed. Day 03 ended with 9608 tests in 269
suites.


D4.11 was merged through pull request #45.

## D4.12 - Final Acceptance, Packaging and Handoff

The final Day 04 source was packaged, passed the complete
regression with every E2E and Docker test enabled, started on
a copy of the development database and ran the workload
lifecycle demonstration three times. See ADR-197.

| Acceptance check | Result |
|---|---|
| Complete regression with E2E and Docker tests | 9879 run, 9878 passed, 1 skipped by design |
| Test suites | 296 |
| Distributed E2E tests | 28/28, including 3 gateway tests |
| Real Docker runtime tests | 28/28 |
| Executable artifact integrity | 3/3, unchanged after the regression |
| Copy of the development database | Migrated to V4, row counts preserved |
| Workload lifecycle demonstration | 3/3 runs |
| Tokens in demonstration output and logs | 0 |
| Scoped security review | Passed |

| Verification | Result |
|---|---:|
| Maven clean verify tests | 9879 |
| Passed during clean verify | 9822 |
| Skipped by design during clean verify | 57 |
| Failures and errors | 0 |
| Test suites | 296 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent and gateway suites, five runs on two CPUs | 5 x 5864 run, 0 failures |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 3 min 27 s |

### Day 04 Completion Gate

| Gate | Evidence |
|---|---|
| Safe reverse proxy and approved backend registry | D4.02 forwarding tests, D4.03 routes API with a gateway token |
| Round robin and active-backup | D4.04 and D4.05 tests; 3714 / 3714 and 9548 / 0 in the D4.11 benchmark |
| Health thresholds, failover and recovery | D4.06 and D4.07 tests; paused primary in GatewayE2eTest |
| Token bucket and HTTP 429 | D4.08 and D4.10 tests; 429 with Retry-After in GatewayE2eTest |
| Concurrent accounting and bounded storage | D4.09 tests; 1695 accepted of a bound of 1703 in the benchmark |
| Two real workloads and verified performance | GatewayE2eTest and the D4.11 benchmark |
| Existing regression preserved | All Day 03 tests pass, including 25 E2E tests |

### Day 04 Totals

| Metric | End of Day 03 | End of Day 04 |
|---|---:|---:|
| Maven modules | 3 | 4 |
| Automated tests | 9608 | 9879 |
| Test suites | 269 | 296 |
| Production Java files | 265 | 318 |
| Test-source Java files | 278 | 309 |
| Database migrations | 4 | 4 |
| Application database tables | 13 | 13 |
| Distributed E2E tests | 25 | 28 |
| Executable artifacts | 2 | 3 |
| Architecture decision records | 180 | 197 |

Day 04 was delivered through pull requests #34 to #45 and the
D4.12 pull request.

### Day 05 Prerequisites

- D4.12 merged and its main branch CI passed.
- Local main synchronized with the remote main and clean.
- An approved Day 05 design for the persistent event broker:
  module placement, contracts, storage format, offset
  semantics and recovery.

D4.12 was merged through pull request #46.

# Day 05 - Persistent Event Broker

**Started:** 2026-12-17

**Baseline commit:** bbb67762c6db5cd1356304484378fb49e27eaf04

| Task | Status |
|---|---|
| D5.00 Baseline inspection and architecture review | Complete |
| D5.01 Broker contract and foundation | Completed |
| D5.02 Topic registry | Completed |
| D5.03 Partition selection | Completed |
| D5.04 Append-only partition storage | Completed |
| D5.05 Record framing and startup recovery | Completed |
| D5.06 Producer API | Completed |
| D5.07 Consumer fetch API | Completed |
| D5.08 Logical offset index | Completed |
| D5.09 Persistent consumer-group offsets | Completed |
| D5.10 Consumer-group semantics | Completed |
| D5.11 Restart, concurrency and fault testing | Completed |
| D5.12 Benchmark, documentation and delivery | Completed |

## D5.00 - Baseline Inspection

| Check | Result |
|---|---|
| Local main, remote main and HEAD | bbb6776, clean |
| D4.12 pull request | #46 merged |
| Branch, pull request and main CI of D4.12 | #137, #138 and #139 passed |
| Main CI #139 clean verify | 9879 run: Common 260, Control Plane 4015, Agent 5342, gateway 262 |
| Main CI #139 E2E and Docker steps | 28/28 and 28/28 |
| Committed handoff | Day 04 Technical Handoff |
| Java, Maven and Docker in Ubuntu WSL | 21.0.13.1, 3.9.16 and 29.10.0 |
| Open file limit in Ubuntu WSL | 10240 |

A storage probe in Ubuntu WSL appended 500 records of 1 KiB with
FileChannel and locked a file from two processes:

| Location | File system | Exclusive lock across processes | Append and force, median / 99th percentile | Append without force, median |
|---|---|---|---:|---:|
| /tmp | ext4 | Yes | 1.764 / 4.036 ms | 0.001 ms |
| /mnt/c | 9p | Yes | 1.956 / 6.602 ms | 0.667 ms |

Inspection identified the following constraints for the broker:

| Constraint | Resolution |
|---|---|
| The Control Plane is the only component that accesses PostgreSQL | The broker keeps topics and offsets in its own data directory; no migration |
| No Control Plane transaction may depend on the broker | No module calls the broker in Day 05 |
| /mnt/c in WSL is a 9p share of the Windows drive | Shared, network and memory file systems are refused |
| On Linux, closing a second channel of a locked file releases the lock of the process | Held lock identities are checked before a channel is opened, as in the Agent |
| A forced append costs about 1.8 ms | One force per publish request of up to 100 records |
| workload_events is an audit history of the Control Plane | Unchanged; not a message log |

The broker design was approved on 2026-12-17 and is recorded in
ADR-198 to ADR-206: a separate message-broker module and process,
storage in a private local directory without PostgreSQL, token
hashes with one owning client per topic, frame version 1 with
CRC32C, an acknowledgement after a forced write by default,
monotonic group offsets in a journal and quarantine of damaged
partitions.

## D5.01 - Broker Contract and Foundation

Added the message-broker module, a plain Java process without
Spring. It reads a validated configuration with bounded and
consistent limits, opens and exclusively locks a private data
directory on a local file system, listens on 127.0.0.1:8091,
authenticates every API request against configured token hashes
before matching a resource and answers errors in a fixed JSON
format. No resource exists yet, so every authenticated API
request receives 404 NOT_FOUND.

No production class of the other modules was changed.

The packaged broker was started in Ubuntu WSL:

| Runtime check | Result |
|---|---|
| Executable jar | 2543410 bytes, 17 broker classes |
| GET and HEAD /broker/health | 200 |
| API without a token or with a wrong token | 401 |
| API with the administrator or a client token | 404 NOT_FOUND |
| Encoded dot segment | 400 INVALID_REQUEST |
| DELETE on the API | 405 |
| Listener | Loopback only |
| Data directory and files | rwx------; broker.format and broker.lock |
| Second broker on the same directory | Exit code 3 |
| SIGTERM | Broker stopped, exit code 143 |
| Start after SIGTERM and after SIGKILL | Healthy |
| Tokens and hashes in the output | 0 |
| Plain token as hash, public listener address | Exit code 2, value not printed |
| Data directory on /mnt/c (9p) or /dev/shm (tmpfs) | Exit code 3, nothing created |

Two safeguards were removed one at a time in a copy of the
source to show that the tests detect them. Without the check of
held lock identities, a broker process started on a directory the
test process still held; without the format check before the
lock, a directory with other data received a lock file. Each time
the corresponding test failed.

The first run of the gates failed once in 30 runs of the broker
suite on one CPU: two tests sent a second request as soon as the
client had the answer to the first, before the server had returned
its only request slot, and received 503 BROKER_BUSY. The tests now
wait for the slot. With the return of the slot delayed by 200 ms,
the earlier tests failed and the corrected tests passed three
times.

The second run of the gates failed once in 30 runs of the gateway
suite on one CPU: a health probe test expected a healthy answer
within the 500 ms probe timeout, and the first request of the new
HTTP client took longer. With three busy loops sharing the CPU, a
route source test failed the same way once in 10 runs of the
gateway suite. Tests of successful probes and route fetches now
use a 10 second timeout and the two stalled-body proxy tests a 2
second deadline; the tests of timeouts keep their short limits.
With the busy loops, the corrected gateway suite passed
20 of 20 runs. No production code changed.

| Verification | Result |
|---|---:|
| New tests | 230 |
| Maven clean verify tests | 10109 |
| Passed during clean verify | 10052 |
| Skipped by design during clean verify | 57 |
| Failures and errors | 0 |
| Test suites | 306 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6094, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 3 min 20 s |

D5.01 was merged through pull request #47.

## D5.02 - Topic Registry

Added the topic registry and the topic resources of the broker.
The administrator creates topics with a fixed partition count for
one configured client; the administrator lists every topic and a
client its own. Topics are kept in topics.json with one private
directory per topic named after an internal identifier, and they
survive SIGTERM, SIGKILL and restarts. See ADR-207.

| Requirement | Implementation |
|---|---|
| Topic identity | Validated name, partition count and owner; random UUID for the directory; the name is never used in a path |
| Durable metadata | topics.json replaced atomically and forced, rw-------; strict reading |
| Uniqueness and quotas | Serialized creation; same settings return the topic, other settings 409; topic and partition quotas |
| Creation lifecycle | Directory before metadata; visible only after the metadata is durable; empty leftover directories removed at startup |
| Lookup and access | Administrator or owner only; another client's topic answered as missing; partition numbers checked |
| Failure behavior | A failed directory leaves nothing; a failed metadata write disables creation until restart |
| Unsafe storage | Missing topic directory, data without metadata, links, foreign entries or invalid metadata stop the broker with exit code 3, nothing deleted |

The packaged broker was started in Ubuntu WSL:

| Runtime check | Result |
|---|---|
| Executable jar | 2575243 bytes, 31 broker classes |
| Topics of an empty broker | 200 {"topics":[]} |
| Create as client, as administrator, again, with other settings, for an unknown owner | 403, 201, 200 with the same body, 409, 400 |
| Owner reads the topic | 200, same body as the creation |
| Data directory | broker.format, broker.lock, topics and topics.json |
| Permissions of topics.json, topics and the topic directory | 600, 700, 700 |
| Topic name in a file path | 0 |
| Topic after SIGKILL and restart | Loaded and returned unchanged |
| Damaged topics.json | Exit code 3, file and topic directory unchanged |
| Earlier D5.01 runtime checks | All passed |
| Runtime checks | 43/43 passed |

Six safeguards were removed one at a time in a copy of the
source: the creation lock, the check for data in a directory
without metadata, the owner check of lookups, the disabling of
creation after a failed metadata write, the check for missing
topic directories and the duplicate name check. Each time at
least one test failed.

| Verification | Result |
|---|---:|
| New tests | 182 |
| Broker tests | 412 |
| Maven clean verify tests | 10291 |
| Passed during clean verify | 10234 |
| Skipped by design during clean verify | 57 |
| Failures and errors | 0 |
| Test suites | 309 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28, second attempt; the inner Docker engine did not start in the first |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6276, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 3 min 15 s |

D5.02 was merged through pull request #48. GitHub answered the
first merge requests with server errors; the merge succeeded when
retried with the same head commit.

## D5.03 - Partition Selection

Added the partition selector of the broker. A partition named in
the request wins, then the partition of the record key, then the
next partition of the topic in turn. See ADR-208. The producer
API of D5.06 uses it.

| Requirement | Implementation |
|---|---|
| Keyed routing | MurmurHash3 x86 32-bit over the raw key bytes, seed 0; floor modulo, never negative |
| Unkeyed routing | One atomic counter per topic holding the next partition; compare-and-set, no overflow |
| Explicit partition | Precedence over the key; below 0 invalid, beyond the topic PARTITION_NOT_FOUND |
| Ordering semantics | Order within a partition only; none across partitions or concurrent producers |
| No global lock | Keyed selection is a pure function; counters are read without a lock after their creation |

The Java hash was compared with the mmh3 library, which wraps
the reference C implementation, on 100000 random keys of 0 to
300 bytes: 0 differences. The tests also check the published test
vectors of MurmurHash3.

| Selection test | Result |
|---|---|
| Fixed keys against reference partitions | 10/10 |
| 10000 keys with a second selector, as after a restart | Same partitions |
| 12 boundary hashes, including Integer.MIN_VALUE, on 1 to 256 partitions | All within the topic |
| 80000 keys on 8 partitions | Every partition between 9000 and 11000 |
| 3000000 turns on 7 partitions | Exact sequence |
| 16 threads x 10003 turns on 7 partitions | Counts differ by at most 1; next turn continues |
| Named partitions 0 to 31; -1 and 4 on 4 partitions | Accepted; INVALID_PARTITION and PARTITION_NOT_FOUND |

Seven faults were introduced one at a time in a copy of the
source: remainder instead of floor modulo, a counter update that
is not atomic, another hash seed, the key before the named
partition, negative partitions accepted, one block byte read
wrongly and the length not mixed into the hash. Each time at
least one test failed.

| Verification | Result |
|---|---:|
| New tests | 49 |
| Broker tests | 461 |
| Maven clean verify tests | 10340 |
| Passed during clean verify | 10283 |
| Skipped by design during clean verify | 57 |
| Failures and errors | 0 |
| Test suites | 311 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6325, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged broker runtime checks | 43/43 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 3 min 56 s |


D5.03 was merged through pull request #49.

## D5.04 - Append-Only Partition Storage

Added the partition logs of the broker: one private directory and
log file per partition, appends that are serialized per partition
and acknowledged only after the configured durability point, and
a startup scan of every log. See ADR-209. The frame encoder and
decoder of D5.05 were brought forward, as the log needs them; the
fault fixtures and health reporting of D5.05 follow.

| Requirement | Implementation |
|---|---|
| Storage layout | topics/{topic id}/{partition}/partition.log, private, made only from internal identifiers; created with the topic before its metadata |
| Exclusive ownership | The data directory lock of D5.01; one channel per partition in one process |
| Append discipline | One lock per partition; offsets assigned under it; the write repeats until the whole batch is written |
| Acknowledgement | Sync policy always forces the data before the end is published and the append returns; os leaves flushing to the system |
| Failure behavior | A failed write or force fences the partition until restart; no offset is reused in that run |
| Disk full | STORAGE_FULL before writing when the partition limit or the free disk minimum would be passed |
| Resource bounds | Value, key, batch and partition limits; one channel per partition within the total partition quota; the request limit of D5.01 |
| Recovery | Every frame is checked at startup; only a provably incomplete tail is cut off; other damage quarantines the partition without changing it |

| Test | Result |
|---|---|
| 8 producers x 2000 records, 1 partition, sync os | 16000 records on offsets 0 to 15999; none lost or repeated |
| 8 producers x 2000 records, 4 partitions, sync os | 16000 records, each partition gap-free from 0; none lost or repeated |
| 8 producers x 250 records, 1 and 4 partitions, sync always | 2000 records each; gap-free, every record read back after reopening |
| Concurrent batches of 1 to 10 records | Each batch on consecutive offsets |
| Writes limited to 1, 7, 36 and 37 bytes | Identical log, every record read back |
| Failed write after 20 bytes, failed force, writes without progress | Partition fenced, no success reported; restart cuts the partial frame and resumes at the same offset |
| Process killed with SIGKILL while appending with sync always, three times | The 300 acknowledgements read before each kill all found again; the log gap-free |
| Incomplete last frame of 1 to 47 bytes, zero-filled tail | Cut off; the next offset is rebuilt |
| Flipped byte inside the log, bad checksum of the last frame, other offset, version or attributes, impossible length, a tail over one batch | Quarantined, file unchanged |
| Every single-bit change of a frame | Detected |
| Damaged partition in a started broker | Quarantined, the broker starts, the file is unchanged |
| Stray file in a partition directory | Exit code 3, nothing deleted |

Fourteen faults were introduced one at a time in a copy of the
source: appends without the partition lock, a short write not
repeated, no force with the sync policy always, no fence after a
failed write, the end published before the write, the partition
limit ignored, the free disk check without the batch, the tail
offset not checked, the tail size not bounded, the checksum not
checked, a topic created without partitions, an unfinished
creation with data removed, a missing log recreated beside data
and changes before every topic was checked. Each time at least
one test failed.

| Verification | Result |
|---|---:|
| New tests | 106 |
| Broker tests | 567 |
| Maven clean verify tests | 10446 |
| Passed during clean verify | 10389 |
| Skipped by design during clean verify | 57 |
| Failures and errors | 0 |
| Test suites | 317 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6431, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged broker runtime checks | 55/55 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 3 min 49 s |

D5.04 was merged through pull request #50.

## D5.05 - Record Framing and Startup Recovery

Completed the record format and the startup recovery of the
broker. The frame encoder, decoder and the startup scan were
brought forward in D5.04; D5.05 adds the fault fixtures, a check
of the format against an independent implementation, length
checks before allocation when records are read, and health
reporting of partitions that refuse appends. See ADR-203.

| Requirement | Implementation |
|---|---|
| Frame definition | Version, length, offset, timestamp, event ID, key and value lengths and CRC32C, big-endian, 36 fixed bytes; maximum frame defined by the format |
| Encoder and decoder | Lengths checked before allocation; overflowing and malformed frames refused; binary data round-trips unchanged |
| Tail recovery | Every frame scanned at startup under the data directory lock; only a provably incomplete last frame is cut; the next offset follows from the valid frames |
| Corruption policy | A complete frame with a wrong checksum, version, attributes, offset or lengths quarantines the partition; nothing is skipped or deleted |
| Surfacing | The log names partition and damage; the health endpoint reports DEGRADED with the number of unavailable partitions |

| Fault fixture | Result |
|---|---|
| The last frame cut after each of its 1 to 54 bytes | Cut off every time; the previous records kept |
| A torn batch: two complete frames and a cut one | The complete frames kept, the cut one removed |
| Checksum, value, version, attributes, skipped and repeated offset, and key length damage, each in the first, middle and last frame | Quarantined at that frame, file unchanged: 21 of 21 |
| Frame length 2147483647 | Quarantined without allocating it |
| Reads limited to 1, 3 and 35 bytes | Same records and end as full reads |
| Reads ending before the size of the file | The open fails and closes the file |
| A force that fails after the write | Fenced; after restart the complete frame is found and was never acknowledged |
| The recovery cut fails, or its force fails | The open fails; the file is unchanged or cut again at the next start |
| A length beyond the format, past the committed end or below the smallest frame, changed after startup and read back | Refused as impossible before allocation |
| Frames built by a separate CRC32C implementation | Identical bytes for 3 of 3 frames |

Nine faults were introduced one at a time in a copy of the
source: no length check before reading a committed frame, health
always UP, fenced partitions not counted, the version and the
offset of a complete frame not checked, a value length not matched
to the frame, a short read not repeated, the version of a tail not
checked and the recovery cut not forced. Each time at least one
named test failed.

| Verification | Result |
|---|---:|
| New tests | 44 |
| Broker tests | 611 |
| Maven clean verify tests | 10490 |
| Passed during clean verify | 10433 |
| Skipped by design during clean verify | 57 |
| Failures and errors | 0 |
| Test suites | 319 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6475, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged broker runtime checks | 58/58 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 47 s |

D5.05 was merged through pull request #51.

## D5.06 - Producer API

Added POST /api/v1/topics/{topic}/records: the owner of a topic
publishes 1 to 100 records, the broker chooses one partition,
appends them and answers with the topic, the partition and the
offsets once the records reached the durability point. See
ADR-210 and the API contracts.

| Requirement | Implementation |
|---|---|
| Publish request | Topic name rule, owner only, strict JSON with known fields, canonical Base64 key and value, event ID rule, record, key, value, batch and body limits; paths come only from internal identifiers |
| Publish path | Authorize, read and check the body, choose the partition (named, key, turn), append, answer 200 with topic, partition, offsets, count and time |
| Failure mapping | 400, 403, 404, 405, 413, 415, 503 and 507 with fixed messages, no paths or secrets |
| Retry contract | A lost answer can cause duplicates; event IDs are stored for consumers, never used to deduplicate |
| Durability | The answer is sent after the append returned, that is after the force with the sync policy always |

| Test | Result |
|---|---|
| Record with event ID, key and value; binary bytes 0 to 255 and an empty value | Stored exactly |
| Requests of 5, 5 and 1 records | Offsets 0 to 4, 5 to 9 and 10 |
| 8 unkeyed requests on 4 partitions | Partitions 0, 1, 2, 3, 0, 1, 2, 3 |
| One key, twice | Same partition, consecutive offsets |
| 27 malformed requests and 3 with different keys | 400, nothing appended |
| Administrator, another client, unknown topic, no token | 403, 404, 404, 401, nothing appended |
| Value, key, batch and body over their limits | 413, nothing appended |
| Every refused append, a fenced partition | 400, 413, 507 and 503 |
| An append held before its force | No answer until it returns |
| 8 producers x 40 requests | 320 answers, 320 stored records, each answer at its own position with its own event ID |
| Packaged broker: 40 publishes, SIGKILL | 40 records on disk at the offsets answered; the next publish continues |

Nine faults were introduced one at a time in a copy of the
source: the administrator allowed to publish, non-canonical Base64
accepted, different keys without a partition accepted, a named
partition ignored, a full storage answered as an internal error,
the body limit without the allowance per record, a query string
accepted, the event ID not validated and another success status.
Each time at least one named test failed.

| Verification | Result |
|---|---:|
| New tests | 59 |
| Broker tests | 670 |
| Maven clean verify tests | 10549 |
| Passed during clean verify | 10492 |
| Skipped by design during clean verify | 57 |
| Failures and errors | 0 |
| Test suites | 320 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6534, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged broker runtime checks | 71/71 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 4 min 8 s |

D5.06 was merged through pull request #52.

## D5.07 - Consumer Fetch API

Added GET /api/v1/topics/{topic}/partitions/{partition}/records:
the owner of a topic reads committed records of a partition from an
explicit offset, bounded by a record count and a byte budget, while
producers keep appending. See ADR-211 and the API contracts.

| Requirement | Implementation |
|---|---|
| Fetch request | Topic name and partition number rules, owner only, offset required, maxRecords and maxBytes at most the broker limits, canonical decimals, no unknown or repeated parameter |
| Read semantics | Committed records in ascending offset with nextOffset and logEndOffset; empty at the log end; 400 OFFSET_OUT_OF_RANGE beyond it |
| Bounded reads | Record bound, byte bound after the first record, committed end; lengths checked before allocation; the first record always returned |
| Concurrency | The committed end is read once per fetch; no lock is taken; the answer is streamed after all records were read |
| Failures | Fenced or quarantined 503; a damaged committed record quarantines the partition; a failed read 503 without quarantine |

| Test | Result |
|---|---|
| Offset 0, a middle offset, the end and 4 offsets beyond it | Records from the offset, empty, 400 |
| Empty partition | Empty at offset 0, 400 at offset 1 |
| Every field, binary bytes 0 to 255, empty value | Returned exactly, absent fields left out |
| Record bound, byte bound at, below and above a batch | Stops at the bound |
| Two records of 1 MiB with a byte bound of 1 | One record each fetch |
| An append held in its force | Not returned, fetch not blocked |
| 4 writers and 3 readers on one log | Every fetch contiguous, every offset always the same record |
| 4 producers and 2 consumers over HTTP | 120 records, each once, in order, at its acknowledged offset |
| Damaged committed record and 5 impossible lengths | Quarantined, log unchanged, health DEGRADED |
| 27 invalid queries, 6 invalid and 4 unknown partitions | 400 and 404 |
| Packaged broker after SIGKILL | Every acknowledged record fetched at its offset |

Thirteen faults were introduced one at a time in a copy of the
source: an offset one beyond the end accepted, the first record not
guaranteed, a batch exactly at the byte bound refused, damage found
by a fetch not quarantined, a length not checked against the
committed end, a fetch waiting for appends, the log end returned as
next offset, the administrator allowed to fetch, the partition not
checked against the topic, leading zeros accepted, a repeated
parameter accepted, a record bound above the broker limit accepted
and the quarantine waiting for appends. Each time at least one named
test failed.

| Verification | Result |
|---|---:|
| New tests | 93 |
| Broker tests | 763 |
| Maven clean verify tests | 10642 |
| Passed during clean verify | 10585 |
| Skipped by design during clean verify | 57 |
| Failures and errors | 0 |
| Test suites | 322 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6627, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged broker runtime checks | 87/87 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 4 min 41 s |

D5.07 was merged through pull request #53.

## D5.08 - Logical Offset Index

Added the in-memory sparse offset index of ADR-203: one entry per
64 KiB of log, rebuilt by the startup scan, extended with committed
frames only, used by every fetch to reach its offset. The startup
log names the index entries and the time the partition logs took to
open. See DATABASE_DESIGN, D5.08.

| Requirement | Implementation |
|---|---|
| Index design | Offset and position of the first frame of every 64 KiB; at most 16385 entries and 256 KiB for 1 GiB; binary search |
| Append updates | Entries added after the durability point, before the committed end is published; none for a failed append |
| Rebuild | The startup scan adds every valid frame; damage and incomplete tails end the index; no index file exists |
| Seek and scan | Nearest indexed frame, then at most one interval of checked frame lengths; empty logs, the end and high offsets handled |
| Verification | Indexed fetch compared with the sequential scan for every offset, after concurrent appends and after restart; startup and lookup measured |

| Test | Result |
|---|---|
| 3000 records of 1 to 2000 bytes, every offset alone and in batches | Identical to the sequential scan |
| Restart | The same index entries, the same records |
| 4 writers with fetches running, then a restart | Identical to the sequential scan before and after |
| An append held in its force | Not indexed until committed |
| A failed append, an incomplete tail, damage | Not indexed; index ends before them |
| 30000 frames, offsets 0 to 29999 | At most one interval of frame reads per lookup |
| Concurrent readers while 200000 entries are added | Only complete entries seen |
| Packaged broker after SIGKILL | Index rebuilt with the expected entries; indexed fetch of a 512 KiB record |

Eight faults were introduced one at a time in a copy of the
source: frames indexed before the durability point, an appended
frame indexed at a wrong position, the startup scan not rebuilding
the index, a fetch ignoring the index, the floor search missing an
exact entry, every frame indexed, the entry order not checked and
the index growth not bounded. Each time at least one named test
failed.

| Verification | Result |
|---|---:|
| New tests | 16 |
| Broker tests | 779 |
| Maven clean verify tests | 10658 |
| Passed during clean verify | 10601 |
| Skipped by design during clean verify | 57 |
| Failures and errors | 0 |
| Test suites | 324 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6643, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged broker runtime checks | 92/92 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 22 s |

D5.08 was merged through pull request #54.

## D5.09 - Persistent Consumer-Group Offsets

Added the consumer-group offsets of ADR-204: POST and GET
/api/v1/groups/{group}/offsets, the forced journal offsets.log with
replay, recovery and compaction, and monotonic commits. See ADR-212,
the API contracts and DATABASE_DESIGN, D5.09.

| Requirement | Implementation |
|---|---|
| Offset meaning | The next offset to read, scoped by client, group, topic and partition |
| Persistence | One forced journal record per commit; answer after the force; replay at startup; compaction by rename |
| Validation | Offsets 0 to the log end offset; no reset; malformed commits refused before anything is stored |
| Concurrency | Check and append under one lock; equal offsets succeed without a change; a lower offset refuses the whole commit with 409 |
| Resume | Two groups on two partitions committed, broker stopped with SIGKILL, offsets read back and fetched from |

| Test | Result |
|---|---|
| Commit, merge, read back | Offsets per partition in order |
| The same commit again | 200, journal unchanged |
| Lower offset in a commit of two partitions | 409, neither offset changed |
| Offset at and beyond the log end | Accepted, 400 |
| Groups, clients and topics | Never share progress |
| Restart | Every commit replayed |
| Incomplete last commit, damaged journal, 16 invalid records | Cut off; start refused, journal unchanged |
| Compaction with a small threshold, leftover compaction file | Every offset kept after compaction and restart |
| 8 threads committing random offsets with readers | Never moved backwards; the highest accepted offset kept |
| Storage full, journal closed, log end unreadable | 507, 500, 503 |
| Packaged broker after SIGKILL | Both groups resume from their offsets; a regression is refused |

Fourteen faults were introduced one at a time in a copy of the
source: a lower offset accepted, equal offsets written again, a
failed append applied, commits not scoped by client, the journal
not replayed, compaction dropping the first group, the last group
or a partition, a leftover compaction file kept, unknown journal
fields accepted, an offset beyond the log end accepted, a partition
accepted twice, a regression answered as invalid and the partition
not checked against the topic. Each time at least one named test
failed.

| Verification | Result |
|---|---:|
| New tests | 87 |
| Broker tests | 866 |
| Maven clean verify tests | 10745 |
| Passed during clean verify | 10688 |
| Skipped by design during clean verify | 57 |
| Failures and errors | 0 |
| Test suites | 326 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6730, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged broker runtime checks | 107/107 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 4 min 1 s |

D5.09 was merged through pull request #55.

## D5.10 - Consumer-Group Semantics

Documented the consumer loop, its crash windows, the delivery
guarantee and its limits, and showed them with consumers and brokers
that run and crash as separate processes. Bounded what consumers
that stop reading can hold. See ADR-213 and the API contracts,
D5.10.

| Requirement | Implementation |
|---|---|
| Consumption loop | Fetch from the committed offset, process, commit nextOffset; tested in both orders |
| Crash windows | Consumer processes that end themselves before processing, before the commit and after it; also with the broker killed |
| Concurrency boundary | One consumer per group and partition, required and not enforced; two consumers get the same records and the late commit is refused |
| Consumer isolation | Fetches limited to half of the permits and a quarter per client; exchanges end after 60 seconds |
| Demo and docs | scripts/demo-broker-consumer.sh with idempotent processing; limits on retention, replication and delivery documented |

| Test | Result |
|---|---|
| Crash before processing record 5 | Batch 4 to 7 again; no record lost |
| Crash after processing, before the commit | The batch processed twice, every effect applied once |
| Crash after the commit | No record again |
| Commit before processing, then a crash | Three records lost, as documented |
| Consumer and broker crash | The group resumes from its last commit |
| Two groups, one of them stopped | Each reads every record; neither moves the other |
| Two consumers of one group and partition | The same records; the late commit answered with 409 |
| One client stalls its fetches | Its further fetches get 503; its appends and commits and other clients continue |
| Fetches of all clients stalled | Appends and commits of every client continue |
| A consumer stops reading with one permit | Disconnected at the time limit; the next request succeeds |
| Demonstration script | Passed with the packaged broker |

Eleven faults were introduced one at a time in a copy of the
source: fetches without a share, a place not returned, every permit
open to fetches, every fetch open to one client, a refused fetch
keeping the place of its client, a busy answer without Retry-After,
no time limit for an exchange, the limit under a wrong name, a
consumer committing the last offset instead of the next, a late
commit accepted and groups sharing progress. Each time at least one
named test failed.

| Verification | Result |
|---|---:|
| New tests | 25 |
| Broker tests | 891 |
| Maven clean verify tests | 10770 |
| Passed during clean verify | 10713 |
| Skipped by design during clean verify | 57 |
| Failures and errors | 0 |
| Test suites | 329 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6755, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged broker runtime checks | 115/115 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 4 min 36 s |

D5.10 was merged through pull request #56.

## D5.11 - Restart, Concurrency and Fault Testing

Compared the tests of D5.01 to D5.10 with the playbook and with the
thresholds of ADR-206, and added the scenarios that were missing.
One of them found that unfinished request headers could stop every
answer; they now have a time limit (ADR-214).

| Requirement | Tests |
|---|---|
| Hashing, framing, offsets, bounds, state and storage errors | Murmur3Test, PartitionSelectorTest, RecordFrameTest, RecordFrameReferenceTest, OffsetIndexTest, PartitionLogTest, GroupOffsetsTest |
| Publish, fetch, commit, restart and recovery on temporary directories | RecordResourceTest, FetchResourceTest, GroupResourceTest, BrokerProcessTest, RecoveryFaultFixturesTest |
| Producers on one and several partitions, concurrent readers | PartitionLogConcurrencyTest (8 x 2000 records), BrokerLoadTest |
| Duplicate topic creation, monotonic commits, saturation | TopicRegistryTest, GroupOffsetsTest, BrokerLoadTest |
| Kills around write, force, answer and commit | PartitionLogBoundaryTest, BrokerCrashTest, PartitionLogCrashTest, ConsumerGroupSemanticsTest |
| Incomplete tails and damage | RecoveryFaultFixturesTest, PartitionLogTest, BrokerProcessTest |
| Unauthorized access, traversal, malformed and oversized input, quotas | BrokerServerTest, TopicResourceTest, RecordResourceTest, GroupResourceTest, StorageRootTest, TopicRegistryTest |
| Full storage and refused writes | PartitionLogTest and GroupOffsetsTest with injected faults, BrokerCrashTest with a limit of the operating system |
| Shutdown | BrokerProcessTest, BrokerCrashTest under load |

| New scenario | Result |
|---|---|
| 20 SIGKILLs of the broker while 3 producers publish and a group commits | Every acknowledged record at its offset, offsets without gaps, nothing stored twice, no answered commit lost |
| A process ended before, inside and after the write and after the force of an append | Acknowledged records kept; the open record whole or absent, never in part |
| SIGTERM while clients publish and commit | Exit code 143; everything acknowledged kept |
| The system refuses to grow a partition file | 503 and the partition fenced, others continue; after restart the incomplete record is cut and publishing continues |
| 16 requests create the same topic | One 201, fifteen 200, one topic |
| 8 producers and 2 groups on 1 and on 4 partitions over HTTP | Every record delivered once to each group; both groups commit the log end |
| 16 producers with 2 permits | Accepted requests stored exactly once, refused ones not at all |
| 17 unfinished request headers on a pool of 17 threads | Closed at the time limit; health answers again |

A kill of the process keeps what the operating system has in its
cache, so these tests show the crash guarantee for the process. The
force of every append, which a loss of power depends on, is checked
separately in PartitionLogTest.

Eight faults were introduced one at a time in a copy of the source:
no time limit for headers, the limit under a wrong name, a publish
acknowledged before its write, a partition not fenced after a
refused write, a commit answered without the journal, requests
accepted beyond the permits, a refusal without Retry-After and an
incomplete record not cut off. Each time at least one named test
failed.

| Verification | Result |
|---|---:|
| New tests | 13 |
| Broker tests | 904 |
| Maven clean verify tests | 10783 |
| Passed during clean verify | 10726 |
| Skipped by design during clean verify | 57 |
| Failures and errors | 0 |
| Test suites | 332 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6768, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged broker runtime checks | 115/115 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 6 min 12 s |

D5.11 was merged through pull request #57.

## D5.12 - Benchmark, Documentation and Delivery

Added BrokerBenchmarkTest and scripts/benchmark-broker.sh, which
measure the packaged broker on request. Six editor warnings were
cleared without a change in behavior: two unused imports, the
deprecated JsonNode.fields() in GroupOffsets and three pollers that
RoutePollerTest did not close.

One of 30 broker runs under parallel load failed because another
process received the port that a test had chosen, before the broker
listened on it. Broker processes of the tests now use ports below the
range from which the system assigns ports, and never the same twice.

The Day 05 source was packaged, measured, passed the complete
regression with every E2E and Docker test enabled, started on a copy
of the development database and ran both demonstrations. See ADR-215
and D5.12 in BENCHMARKS.md.

| Broker benchmark, median of 3 runs | Per second | p50 | p99 |
|---|---:|---:|---:|
| Records published, sync always, 1 producer | 415 | 2.23 ms | 5.69 ms |
| Records published, sync always, 4 partitions, 16 producers | 1087 | 13.37 ms | 36.49 ms |
| Records published, sync always, 4 producers, batches of 100 | 46538 | 7.16 ms | 24.96 ms |
| Records published, sync os, 4 partitions, 16 producers | 11709 | 1.13 ms | 5.67 ms |
| Records fetched, 4 consumers | 215835 | 1.78 ms | 3.79 ms |
| Commits, 1 consumer | 429 | 2.26 ms | 4.50 ms |

The start after a kill with 400000 records took 879 ms.

| Acceptance check | Result |
|---|---|
| Complete regression with E2E and Docker tests | 10784 run, 10782 passed, 2 skipped by design |
| Test suites | 333 |
| Distributed E2E tests | 28/28 |
| Real Docker runtime tests | 28/28 |
| Executable artifact integrity | 4/4, unchanged after the regression |
| Copy of the development database | Migrated to V4, row counts preserved |
| Workload lifecycle demonstration | 3/3 runs |
| Broker consumer demonstration | 3/3 runs |
| Scoped security review | Passed |

| Verification | Result |
|---|---:|
| Maven clean verify tests | 10784 |
| Passed during clean verify | 10726 |
| Skipped by design during clean verify | 58 |
| Failures and errors | 0 |
| Test suites | 333 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6769, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged broker runtime checks | 115/115 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 9 s |

### Day 05 Completion Gate

| Gate | Evidence |
|---|---|
| Topics and partitions with validated names and bounds | D5.02 and D5.03 tests |
| Append-only persistent logs with explicit durability | D5.04 and D5.05 tests; every append forced before its answer with sync always |
| Publish and fetch by logical offset | D5.06 to D5.08 tests |
| Persistent, monotonic consumer-group offsets | D5.09 tests; both groups resume after SIGKILL |
| At-least-once delivery | D5.10 consumer crash tests and demonstration |
| Acknowledged records survive crashes | D5.11: 20 SIGKILLs under load, no acknowledged record or commit lost |
| Measured performance | D5.12 benchmark |
| Existing regression preserved | All Day 04 tests pass, including 28 E2E tests |

### Day 05 Totals

| Metric | End of Day 04 | End of Day 05 |
|---|---:|---:|
| Maven modules | 4 | 5 |
| Automated tests | 9879 | 10784 |
| Test suites | 296 | 333 |
| Production Java files | 318 | 359 |
| Test-source Java files | 309 | 350 |
| Database migrations | 4 | 4 |
| Application database tables | 13 | 13 |
| Distributed E2E tests | 28 | 28 |
| Executable artifacts | 3 | 4 |
| Architecture decision records | 197 | 215 |

Day 05 was delivered through pull requests #47 to #57 and the
D5.12 pull request.

### Day 06 Prerequisites

- D5.12 merged and its main branch CI passed.
- Local main synchronized with the remote main and clean.
- The approved Day 06 design, summarized in the Day 05 handoff.

D5.12 was merged through pull request #58.

# Day 06 - Managed Infrastructure and Monitoring

**Started:** 2026-12-22

**Baseline commit:** 45793584e20df729cc7a56d33afa8b6f32b7c939

| Task | Status |
|---|---|
| D6.00 Baseline inspection and architecture review | Complete |
| D6.01 Provisioning design and contracts | Completed |
| D6.02 PostgreSQL provisioning | Completed |
| D6.03 Credential security | Completed |
| D6.04 Managed database lifecycle | Completed |
| D6.05 Storage allocation metadata | Completed |
| D6.06 RAID feasibility and safety gate | Completed |
| D6.07 Disposable storage preparation | Completed |
| D6.08 RAID redundancy prototype | Completed |
| D6.09 Operational metrics | Completed |
| D6.10 Structured logging and audit | Completed |
| D6.11 Monitoring visualization and validation | Completed |
| D6.12 Testing, documentation and delivery | Completed |

## D6.00 - Baseline Inspection

| Check | Result |
|---|---|
| Local main, remote main and HEAD | 4579358, clean |
| D5.12 pull request | #58 merged |
| Branch, pull request and main CI of D5.12 | #173, #174 and #175 passed |
| Complete regression of D5.12 | 10784 run, 10782 passed, 2 skipped by design |
| Development and test database | V3 and V4 |
| Actuator endpoints | Health only; no metrics registry |
| Logs | Plain text, no request identifiers |
| Callers of the Control Plane | Node credentials, one operator token, one gateway token |
| RAID in the WSL kernel | RAID 1 as a loadable module, loop devices built in, mdadm not installed |

The design of Day 06 was approved on 2026-12-22, with the RAID test as
a separate approval: a provisioning package in the Control Plane, a
second PostgreSQL instance, project tokens, reserved capacity without a
disk quota, metrics in the Prometheus format, structured logs, an audit
history and optional local monitoring containers.

## D6.01 - Provisioning Design and Contracts

Added migration V5, project access tokens, the lifecycle of a managed
database and the API to request, list and inspect one. Requests are
stored as intents; the worker that fulfils them follows in D6.02. New
databases are refused unless provisioning is enabled. See ADR-216 to
ADR-219.

| Requirement | Tests |
|---|---|
| Only the documented transitions are valid | ManagedDatabaseStatusTest, all 36 pairs |
| Repeated and competing requests store one intent | ManagedDatabaseApiIntegrationTest, 8 and 6 at the same time |
| Names and limits hold for competing requests | ManagedDatabaseApiIntegrationTest, ProjectTokenApiIntegrationTest |
| A project reaches only its own databases | ManagedDatabaseApiIntegrationTest |
| Missing, malformed, expired, revoked and node tokens are refused before the body is read | ProjectTokenApiIntegrationTest |
| Exactly one kind of token protects each path | DeploymentApiIntegrationTest |
| Upgrade from V4 and the rules of the schema | ManagedDatabaseSchemaTest |

The broker tests that start a broker process now start it again on
another port when a different process took the chosen port between the
check and the start. Seven broker suites running at the same time
showed this once in BrokerProcessTest. BrokerProcessTest proves that
such a lost port is recognized from the output of a real broker.

Each safeguard was broken on purpose, one at a time in a throwaway
copy; the tests caught 12 of 12.

| Safeguard removed | Caught by |
|---|---|
| A token of another project is accepted | shouldKeepProjectsApart |
| An expired token is accepted | shouldRefuseEveryTokenThatIsNotActive |
| A revoked token is accepted | shouldRefuseEveryTokenThatIsNotActive |
| The project row is not locked | The tests of competing requests and tokens |
| A database of another project is readable | shouldKeepProjectsApart, shouldRejectAnInvalidPage |
| A reused key is not compared | The idempotency tests |
| The path of a single database is unprotected | The test of protected paths |
| The token API is open to project tokens | The test of protected paths, shouldLetOnlyTheOperatorManageTokens |
| A page repeats its last row | The paging test |
| The limit allows one database too many | The limit tests |
| A token appears in the text form of its answer | shouldKeepTheTokenOutOfItsTextForm |
| Requests are accepted while provisioning is disabled | ManagedDatabaseServiceTest |

| Verification | Result |
|---|---:|
| New tests | 77 |
| Maven clean verify tests | 10861 |
| Passed during clean verify | 10803 |
| Skipped by design during clean verify | 58 |
| Failures and errors | 0 |
| Test suites | 339 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Provisioning tests, 10 runs on one CPU | 10 x 97, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6770, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane provisioning checks | 17/17 |
| Packaged broker runtime checks | 115/115 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 4 min 59 s |

D6.01 was merged through pull request #59.

## D6.02 - PostgreSQL Provisioning

Added the managed PostgreSQL instance, its restricted provisioning
role and the worker that fulfils stored requests. A request becomes
READY with a role and a database that only that role can reach;
the role cannot log in until D6.03. See ADR-220 to ADR-223.

| Requirement | Tests |
|---|---|
| A database is reachable only by its own role | PostgresManagedServerIntegrationTest |
| An attempt interrupted at any of the 9 statements is completed by the next | PostgresManagedServerIntegrationTest |
| Objects that CloudForge did not create are never changed | PostgresManagedServerIntegrationTest |
| The platform server and a superuser are refused | PostgresManagedServerIntegrationTest, ManagedServerSettingsCheckTest |
| Every attempt has one owner and late results are ignored | ProvisioningWorkerIntegrationTest |
| Retries, limits and outages behave as documented | ProvisioningWorkerIntegrationTest, ManagedDatabaseTest |
| Only generated names reach the server | ManagedObjectsTest |

Each safeguard was broken on purpose, one at a time in a throwaway
copy; the tests caught 18 of 18. The real-server tests ran against a
disposable managed PostgreSQL for every mutation.

| Safeguard removed | Caught by |
|---|---|
| A late result of a taken-over attempt is stored | shouldIgnoreTheResultOfAnAttemptThatWasTakenOver |
| Work is taken without a row lock | shouldGiveEveryAttemptToOneWorker |
| The attempt limit is ignored | shouldGiveUpAnInterruptedAttemptWithoutAttemptsLeft |
| A permanent failure is retried | shouldFailAtOnceForAnObjectItDidNotCreate |
| Work is taken without checking the server | shouldNotSpendAttemptsWhileTheServerCannotBeUsed |
| Stored times follow a clock that steps back | shouldKeepTimesInOrderWhenTheClockStepsBack |
| No growing pause between attempts | shouldDoublePauseBetweenAttemptsUpToAMinute |
| The platform server is accepted | shouldRefuseThePlatformServer |
| A superuser is accepted | shouldRefuseASuperuser |
| A role without the marker is adopted | shouldNotTouchObjectsItDidNotCreate |
| An open database without the marker is adopted | shouldNotTouchObjectsItDidNotCreate |
| The database stays open to PUBLIC | shouldCreateAnIsolatedDatabase, shouldCompleteEveryInterruptedStep |
| The public schema stays open to PUBLIC | shouldCreateAnIsolatedDatabase, shouldCompleteEveryInterruptedStep |
| A concurrent attempt is not excluded | shouldWaitForAnotherAttempt |
| The role of a project can log in | shouldCreateAnIsolatedDatabase, shouldCompleteEveryInterruptedStep |
| A refused login counts as a server error | shouldReportAServerThatCannotBeUsed |
| The platform address is accepted at startup | ManagedServerSettingsCheckTest |
| Names that were not generated are accepted | ManagedObjectsTest |

| Verification | Result |
|---|---:|
| New tests | 57 |
| Maven clean verify tests | 10918 |
| Passed during clean verify | 10851 |
| Skipped by design during clean verify | 67 |
| Failures and errors | 0 |
| Test suites | 344 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 9/9 |
| Provisioning tests, 10 runs on one CPU | 10 x 145, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6770, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance | 24/24 |
| Packaged broker runtime checks | 115/115 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 4 min 44 s |

D6.02 was merged through pull request #60.

## D6.03 - Credential Security

Added the credentials of managed databases. A project receives the
login of a ready database once; the password is generated for that
answer, reaches the managed instance only as a SCRAM-SHA-256 verifier
and is never stored. Asking again replaces it and ends the sessions
of the old one. See ADR-224 and ADR-225.

| Requirement | Tests |
|---|---|
| The role reaches only its own database, and only after credentials are issued | PostgresManagedServerCredentialsIntegrationTest |
| A new password replaces the old one and ends its sessions | PostgresManagedServerCredentialsIntegrationTest, ManagedDatabaseCredentialApiIntegrationTest |
| No password reaches the log of the managed instance, the provisioner's included | PostgresManagedServerCredentialsIntegrationTest |
| Objects that were changed, removed or are in use are left as they are | PostgresManagedServerCredentialsIntegrationTest |
| The password is returned once, only in the body, and stored nowhere | ManagedDatabaseCredentialApiIntegrationTest |
| Only the project and the operator receive credentials, only of a ready database | ManagedDatabaseCredentialApiIntegrationTest |
| Failures of the managed instance are reported without the password | ManagedDatabaseCredentialApiIntegrationTest |
| Only a verifier with a random salt is sent | PostgresManagedServerVerifierTest |
| Only the time is stored, never before READY | ManagedDatabaseSchemaTest, ManagedDatabaseTest |

Not implemented: expiry of passwords, several passwords per role and
scheduled rotation. Credentials are revoked at deletion in D6.04.

Each safeguard was broken on purpose, one at a time in a throwaway
copy; the tests caught 20 of 20. The real-server tests ran against a
disposable managed PostgreSQL that logs every statement.

| Safeguard removed | Caught by |
|---|---|
| The password is sent instead of its verifier | shouldKeepPasswordsOutOfTheServerLog |
| The role is not allowed to log in | shouldLetTheRoleReachOnlyItsOwnDatabase |
| Sessions of the old password are kept | shouldReplaceThePasswordAndEndItsSessions |
| A role without the marker is accepted | shouldNotTouchARoleItDidNotCreate |
| A role with another membership is accepted | shouldNotTouchARoleItDidNotCreate |
| Missing objects are not detected | shouldReportObjectsThatNoLongerExist |
| Isolation is not checked before the password | shouldRefuseADatabaseThatIsNoLongerIsolated |
| A busy database is not excluded | shouldWaitForAnotherOperation |
| Server and role are not checked before the password | shouldRefuseThePlatformServerAndASuperuser |
| The provisioner password reaches the statement log | shouldKeepPasswordsOutOfTheServerLog |
| Credentials of a database that is not ready | shouldRefuseADatabaseThatIsNotReady |
| The time is stored for a database being deleted | shouldNotRecordCredentialsOfADatabaseThatIsBeingDeleted |
| A database of another project is reachable | shouldRefuseEveryoneButTheProjectAndTheOperator |
| The password is written to the log | shouldReturnAPasswordOnceAndStoreOnlyItsTime |
| The time of the password is not stored | shouldReturnAPasswordOnceAndStoreOnlyItsTime, shouldReplaceThePasswordWhenAskedAgain |
| A busy database is reported as a server error | shouldReportAFailureOfTheManagedServer |
| The answer may be stored by caches | shouldReturnAPasswordOnceAndStoreOnlyItsTime |
| The password is in the text of the answer | ManagedDatabaseCredentialsResponseTest |
| Credentials are recorded before READY | ManagedDatabaseTest |
| The schema accepts credentials before READY | ManagedDatabaseSchemaTest |

| Verification | Result |
|---|---:|
| New tests | 29 |
| Maven clean verify tests | 10947 |
| Passed during clean verify | 10872 |
| Skipped by design during clean verify | 75 |
| Failures and errors | 0 |
| Test suites | 349 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 17/17 |
| Provisioning tests, 10 runs on one CPU | 10 x 166, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6770, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance | 48/48 |
| Packaged broker runtime checks | 115/115 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 52 s |

D6.03 was merged through pull request #61.

## D6.04 - Managed Database Lifecycle

Added the confirmed deletion of managed databases and a reconciliation
report. The worker ends the login and the sessions, then drops the
database and its role, only when they carry the marker of that
database; an interrupted deletion is completed after a restart. The
report compares the platform with the managed instance and changes
nothing. See ADR-226 and ADR-227.

| Requirement | Tests |
|---|---|
| Deletion ends access and removes only the objects of that database | PostgresManagedServerDeletionIntegrationTest |
| A deletion interrupted at any statement is completed by the next | PostgresManagedServerDeletionIntegrationTest |
| What an interrupted provisioning left is removed | PostgresManagedServerDeletionIntegrationTest |
| Objects that CloudForge did not create are never changed | PostgresManagedServerDeletionIntegrationTest, ProvisioningWorkerIntegrationTest |
| Only the repeated name, the project and the operator delete | ManagedDatabaseLifecycleApiIntegrationTest |
| Repeated, retried, interrupted and refused deletions behave as documented | ProvisioningWorkerIntegrationTest, ManagedDatabaseTest |
| Reconciliation reports missing, orphaned and unmarked objects and changes nothing | ManagedDatabaseLifecycleApiIntegrationTest, PostgresManagedServerDeletionIntegrationTest |

Each safeguard was broken on purpose, one at a time in a throwaway
copy; the tests caught 18 of 18. The real-server tests ran against a
disposable managed PostgreSQL that logs every statement.

| Safeguard removed | Caught by |
|---|---|
| The login of the role is kept until the drop | shouldCompleteEveryInterruptedStep |
| A role without the marker is dropped | shouldNotTouchObjectsItDidNotCreate |
| The database is checked only after changes | shouldNotTouchObjectsItDidNotCreate |
| A busy database is not excluded | shouldWaitForAnotherOperation |
| Server and role are not checked before deletion | shouldRefuseThePlatformServerAndASuperuser |
| An interrupted deletion is not completed | shouldCompleteEveryInterruptedStep, shouldRemoveWhatAnInterruptedProvisioningLeft |
| The inventory includes other names | shouldListOnlyObjectsWithGeneratedNames |
| Deletion without the repeated name | shouldDeleteOnlyWithTheRepeatedName |
| A database of another project is deleted | shouldLetOnlyTheProjectAndTheOperatorDelete |
| A repeated deletion starts again | shouldDeleteOnlyWithTheRepeatedName |
| Deletion during an attempt of provisioning | shouldRefuseADeletionDuringAnAttempt |
| The worker does not take deletions | shouldDeleteAReadyDatabaseAndFreeItsName, shouldDeleteARequestThatWasNeverProvisioned |
| A deletion is recorded as provisioning | shouldDeleteAReadyDatabaseAndFreeItsName, shouldDeleteARequestThatWasNeverProvisioned |
| Deletion attempts are not counted from zero | ManagedDatabaseTest |
| A failed deletion is retried forever | ManagedDatabaseStatusTest |
| Orphaned objects are not reported | shouldReportDifferencesWithoutChangingAnything |
| Unmarked objects of finished work are hidden | shouldReportDifferencesWithoutChangingAnything |
| Missing objects are not reported | shouldReportDifferencesWithoutChangingAnything |

| Verification | Result |
|---|---:|
| New tests | 19 |
| Maven clean verify tests | 10966 |
| Passed during clean verify | 10884 |
| Skipped by design during clean verify | 82 |
| Failures and errors | 0 |
| Test suites | 351 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 24/24 |
| Provisioning tests, 10 runs on one CPU | 10 x 178, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6770, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance | 64/64 |
| Packaged broker runtime checks | 115/115 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 4 min 53 s |

D6.04 was merged through pull request #62.

## D6.05 - Storage Allocation Metadata

Added storage pools and allocations (migration V7). Every request
reserves its capacity in the pool of the managed instance under the
pool lock and is refused when the pool cannot hold it; the capacity
is used when the database becomes ready and released once, only when
it is deleted. The sizes of the databases are measured and reported
next to the reservations; no disk quota is enforced. See ADR-228 and
ADR-229.

| Requirement | Tests |
|---|---|
| Competing requests of all projects never reserve more than the capacity | ManagedStorageApiIntegrationTest |
| A refused request leaves nothing behind | ManagedStorageApiIntegrationTest |
| Storage is released only for a deleted database, and only once | ManagedStorageApiIntegrationTest, ProvisioningWorkerIntegrationTest |
| Allocations follow provisioning, deletion and failure | ProvisioningWorkerIntegrationTest |
| Only the project and the operator see storage | ManagedStorageApiIntegrationTest |
| Sizes are measured only for marked databases and reported, not enforced | PostgresManagedServerStorageIntegrationTest, ManagedStorageApiIntegrationTest |
| The schema refuses paths, negative sizes and inconsistent states, and V7 keeps existing databases | StorageAllocationSchemaTest |

Each safeguard was broken on purpose, one at a time in a throwaway
copy; the tests caught 19 of 19. The real-server tests ran against a
disposable managed PostgreSQL.

| Safeguard removed | Caught by |
|---|---|
| The capacity is not checked | shouldNotReserveMoreThanTheCapacity |
| The capacity is checked without the request | shouldNotReserveMoreThanTheCapacity |
| Released capacity is still counted | shouldReleaseOnlyADeletedDatabaseAndOnlyOnce |
| Storage of a database in use is released | shouldReleaseOnlyADeletedDatabaseAndOnlyOnce |
| A repeated release is counted | shouldReleaseOnlyADeletedDatabaseAndOnlyOnce |
| Storage of a database that is not ready is attached | shouldReleaseOnlyADeletedDatabaseAndOnlyOnce |
| A deletion does not release | shouldDeleteAReadyDatabaseAndFreeItsName, shouldDeleteARequestThatWasNeverProvisioned |
| A ready database is not attached | shouldDeleteAReadyDatabaseAndFreeItsName, shouldGiveUpADeletionWhoseAttemptsAreUsedUp |
| A request reserves nothing | shouldNotReserveMoreThanTheCapacity, shouldReportMeasuredSizesWithoutEnforcingThem |
| Released allocations are measured | shouldReleaseOnlyADeletedDatabaseAndOnlyOnce |
| The pool report counts released allocations | shouldReleaseOnlyADeletedDatabaseAndOnlyOnce |
| Every database is reported over its reservation | shouldReportMeasuredSizesWithoutEnforcingThem |
| Storage of other projects is shown | shouldShowStorageOnlyToTheProjectAndTheOperator |
| The storage path needs no project token | shouldShowStorageOnlyToTheProjectAndTheOperator |
| Sizes of unmarked databases are measured | shouldMeasureOnlyDatabasesThatCarryTheirOwnMarker |
| Sizes of closed databases are measured | shouldMeasureOnlyDatabasesThatCarryTheirOwnMarker |
| The backend reference is not restricted | shouldRefuseAnInvalidAllocation |
| Existing ready databases are only reserved | shouldUpgradeVersionSixAndKeepTheCapacityOfItsDatabases |
| Existing databases receive no allocation | shouldUpgradeVersionSixAndKeepTheCapacityOfItsDatabases |

| Verification | Result |
|---|---:|
| New tests | 28 |
| Maven clean verify tests | 10994 |
| Passed during clean verify | 10909 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 354 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 203, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6770, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance | 80/80 |
| Packaged broker runtime checks | 115/115 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 6 min 14 s |

D6.05 was merged through pull request #63.

## D6.06 - RAID Feasibility and Safety Gate

Added scripts/inspect-raid-feasibility.sh, which reads the RAID
prerequisites of a Linux machine and changes nothing, and the
isolation rules of the RAID demonstration. See ADR-230. No disk,
loop device or module was touched in this task.

Inspection of the development machine, run as the normal user:

```text
Kernel:                              6.6.87.2-microsoft-standard-WSL2
Environment:                         WSL 2 virtual machine
Multiple-device driver (md):         module, not loaded
RAID 1 personality:                  module, not loaded
Loop devices:                        supported, 8 device nodes
Existing md arrays:                  0
Attached loop devices:               0
mdadm:                               not installed
Root rights:                         not in this shell
Path /var/tmp/cloudforge-raid-test:  absent
Path /mnt/cloudforge-raid-test:      absent
Free space in /var/tmp:              sufficient, 1024 MiB needed
Filesystem of /var/tmp:              /dev/sdd ext4

Note: every member is a file on the same virtual disk of WSL
Note: mdadm must be installed for the demonstration
Note: creating the array needs root rights
Note: members on one filesystem are no independent failure domains
Decision: feasible, after explicit approval of each step
```

A listing of /var/tmp and /mnt, the loaded modules and the attached
loop devices were the same before and after the inspection.

| Safety requirement | Result |
|---|---|
| Owner approval of every step before any disk operation | Given in advance for the exact steps of ADR-230 |
| Members | Three new 256 MiB files in /var/tmp/cloudforge-raid-test |
| Mount point | /mnt/cloudforge-raid-test |
| Physical disks, WSL block devices, existing arrays | Never used |
| Backing file checked before every step | Required; the demonstration stops otherwise |
| Independent failure domains | No: one virtual disk on one drive |

| Verification | Result |
|---|---:|
| Maven clean verify tests | 10994 |
| Passed during clean verify | 10909 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 354 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 203, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6770, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance | 80/80 |
| Packaged broker runtime checks | 115/115 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 24 s |

D6.06 was merged through pull request #64.

## D6.07 - Disposable Storage Preparation

Added scripts/demo-raid-redundancy.sh with the mode prepare, as
ADR-230 allows. Run as root, it creates three 256 MiB files in
/var/tmp/cloudforge-raid-test (two members and one replacement),
attaches each as a loop device and checks that the device is backed
by its file, then detaches the devices and deletes the files. No
array was created and mdadm was not needed.

Run as root on the development machine, between two snapshots of the
block devices, attached loop devices, md arrays, test paths and
mounts:

```text
--- before
block devices: sda disk 388.6M;sdb disk 186M;sdc disk 2G;sdd disk 1T;
attached loop devices: 0
md arrays: 0
test paths: 0
mounts: b35b2fcc6d5e
--- run
PASS member-a.img attached, backing file, bytes, mount point: /var/tmp/cloudforge-raid-test/member-a.img 268435456 none
PASS member-b.img attached, backing file, bytes, mount point: /var/tmp/cloudforge-raid-test/member-b.img 268435456 none
PASS replacement.img attached, backing file, bytes, mount point: /var/tmp/cloudforge-raid-test/replacement.img 268435456 none
PASS loop devices detached: 0
PASS test files deleted: 0
PASS mount point removed: absent
RAID prepare checks: 6 passed, 0 failed
exit=0
--- after
block devices: sda disk 388.6M;sdb disk 186M;sdc disk 2G;sdd disk 1T;
attached loop devices: 0
md arrays: 0
test paths: 0
mounts: b35b2fcc6d5e
state unchanged: yes
```

Refusals, run as the normal user:

```text
no mode: exit 2
unknown mode: exit 2
ERROR: run as root on Linux
prepare without root: exit 2
0
```

The last line counts the test directories left behind.

| Safety requirement | Result |
|---|---|
| Members | Three new 256 MiB files, each attached as a loop device |
| Backing file checked before every device step | Yes, shown for each device |
| Existing test path or loop device on the test directory | Refused before any change |
| Physical disks, WSL block devices, existing arrays | Not touched; block devices equal before and after |
| Cleanup | Loop devices detached, files and directory deleted |

| Verification | Result |
|---|---:|
| Maven clean verify tests | 10994 |
| Passed during clean verify | 10909 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 354 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 203, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6770, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance | 80/80 |
| Packaged broker runtime checks | 115/115 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 47 s |

D6.07 was merged through pull request #65.

## D6.08 - RAID Redundancy Prototype

Added the mode mirror to scripts/demo-raid-redundancy.sh, as ADR-230
allows. mdadm 4.3 was installed in Ubuntu without recommended
packages. Run as root, the script prepares the three test files as in
D6.07, loads the RAID 1 personality, builds a RAID 1 array with
metadata 1.2 from member-a and member-b, creates an ext4 filesystem,
mounts it at /mnt/cloudforge-raid-test and writes 64 MiB of random
data. It then fails and removes member-b, remounts and reads the data
from the degraded array, adds replacement as new member, waits for
the rebuild, remounts and reads the data again, and finally unmounts,
stops the array, detaches the devices and deletes the files. Before
every step that addresses a device, the device must be backed by its
test file, and the array must consist of exactly the expected
devices. The health ignores whether a write is pending: md reports a
degraded array right after a write as active,degraded and later as
clean,degraded.

Run as root on the development machine, between two snapshots of the
block devices, attached loop devices, md arrays, test paths and
mounts:

```text
--- before
block devices: sda disk 388.6M;sdb disk 186M;sdc disk 2G;sdd disk 1T;
attached loop devices: 0
md arrays: 0
test paths: 0
mounts: b35b2fcc6d5e
--- run
PASS member-a.img attached, backing file, bytes, mount point: /var/tmp/cloudforge-raid-test/member-a.img 268435456 none
PASS member-b.img attached, backing file, bytes, mount point: /var/tmp/cloudforge-raid-test/member-b.img 268435456 none
PASS replacement.img attached, backing file, bytes, mount point: /var/tmp/cloudforge-raid-test/replacement.img 268435456 none
PASS array built, level, health, active members: raid1 optimal 2
PASS synthetic data written: 67108864
PASS member failed and removed, level, health, active members: raid1 degraded 1
PASS data readable while degraded: add66abfba14605fbbd5b7a2d9ff63408c4682ccd35452e26ed38ab369930360
PASS array rebuilt, level, health, active members: raid1 optimal 2
PASS replacement is a member: 1
PASS data unchanged after rebuild: add66abfba14605fbbd5b7a2d9ff63408c4682ccd35452e26ed38ab369930360
PASS array stopped: 0
PASS loop devices detached: 0
PASS test files deleted: 0
PASS mount point removed: absent
RAID mirror checks: 14 passed, 0 failed
exit=0
--- after
block devices: sda disk 388.6M;sdb disk 186M;sdc disk 2G;sdd disk 1T;
attached loop devices: 0
md arrays: 0
test paths: 0
mounts: b35b2fcc6d5e
state unchanged: yes
```

| Requirement | Result |
|---|---|
| RAID 1 from two loop-backed members | Built, optimal, 2 active members |
| One member failed and removed | Degraded, 1 active member |
| Data while degraded | Checksum equal to the written data |
| Rebuild onto the replacement file | Optimal, 2 active members, replacement in sync |
| Data after the rebuild | Checksum equal to the written data |
| Cleanup | Array stopped, 0 loop devices, 0 test paths, mounts unchanged |
| Physical disks, WSL block devices, existing arrays | Not touched |

| Verification | Result |
|---|---:|
| Maven clean verify tests | 10994 |
| Passed during clean verify | 10909 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 354 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 203, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6770, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance | 80/80 |
| Packaged broker runtime checks | 115/115 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 14 s |

D6.08 was merged through pull request #66.

## D6.09 - Operational Metrics

Added metrics to the Control Plane, the gateway and the broker, as
ADR-231 describes. The Control Plane registers a Prometheus registry
and serves GET /api/v1/monitoring/metrics behind the monitoring token.
CommandResultService counts the first result of a command with the
time since its creation, ProvisioningWorker counts every attempt it
still owned with its operation, outcome, reason and duration, and
OperationalStateSampler reads node, command, workload, managed
database and storage figures in one read-only transaction every
CLOUDFORGE_MONITORING_STATE_REFRESH_MS on its own scheduler. The
gateway serves GET /gateway/metrics with its error answers,
forwarding outcomes and times, routes, backend health and requests in
flight; the broker serves GET /broker/metrics with its error answers,
request outcomes and times, topics, partitions and requests in
flight. The Control Plane also exposes the liveness and readiness
probes of Spring Boot; only readiness depends on the platform
database. No migration was added.

| Requirement | Result |
|---|---|
| Metrics only for the monitoring token | Other tokens and no token refused in all three processes |
| No new actuator endpoints | /actuator/prometheus and /actuator/metrics answer 404 |
| Liveness and readiness | Liveness 200 while the platform database is paused, readiness 503, and 200 again after it returned |
| Command results and deployment duration | Counted once by type and outcome; a repeated result is not counted |
| Provisioning attempts | Counted with operation, outcome and reason; an outage of the platform database counts none |
| State gauges | Equal to the database after a sample |
| Restart | Counters start at zero; gauges return after the next sample |
| Labels | Only fixed values; no project, database, topic, path or token in the metrics |
| Invalid token hash | Gateway and broker stop with exit code 2 without printing the value |

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11046 |
| Passed during clean verify | 10961 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 362 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 277, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6788, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance and metrics | 100/100 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 21 s |

D6.09 was merged through pull request #67.

## D6.10 - Structured Logging and Audit

Added request IDs, a JSON log format and audit events, as ADR-232
describes. RequestIdFilter keeps a well-formed X-Request-Id or
creates a UUID, returns it and puts it into every log line of the
request; CLOUDFORGE_LOG_FORMAT selects plain text, ECS or Logstash
JSON. The gateway passes the ID to the application and returns it.
Migration V8 adds audit_events. AuditInterceptor records every
request to the five audited endpoints after its answer, with actor,
project, resource, outcome and error code; requests without an
accepted token are only logged. GET /api/v1/audit/events pages the
events for the operator, and AuditRetentionScheduler deletes events
older than the retention.

| Requirement | Result |
|---|---|
| Request ID in the answer and the log line | Kept when well formed, replaced by a UUID when malformed or repeated |
| JSON log lines | One object per line with requestId when CLOUDFORGE_LOG_FORMAT=ecs |
| Successful, denied and failed requests audited | With actor, resource, outcome and the error code of the answer |
| Anonymous requests | Logged with NOT_RECORDED, not stored |
| Secrets | No token, password or hash in audit rows or the log |
| Audit API | Operator only, newest first, paged |
| Retention | Events older than the retention deleted, newer ones kept |

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11078 |
| Passed during clean verify | 10993 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 367 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6790, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics and audit | 115/115 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 16 s |

D6.10 was merged through pull request #68.

## D6.11 - Monitoring Visualization and Validation

Added infrastructure/monitoring with the Prometheus configuration, the
alert rules, the Grafana data source and the dashboard CloudForge
Overview, scripts/start-monitoring.sh and scripts/stop-monitoring.sh,
and scripts/demo-monitoring.sh, as ADR-233 describes.

Run on the development machine with a temporary PostgreSQL:

```text
------------------------------------------------------------
MATCH   deployments started: 3
MATCH   deployments failed: 1
MATCH   nodes ready: 1
MATCH   workloads running: 3
MATCH   gateway requests forwarded: 5
MATCH   gateway requests without a route: 3
MATCH   broker requests without a token: 2
MATCH   audit write failures: 0
MATCH   alert rules loaded: 8
MATCH   secrets in the Prometheus configuration: 0
MATCH   secrets in the container settings: 0
------------------------------------------------------------
Deployment duration, measured from command creation to result:
  c84610fb-f69d-4994-81f9-03307d59400e 2.600 s
  6776432b-1730-4dfd-a657-6592f92e5e7e 4.993 s
  7892752e-18c9-4a9d-a532-c63989e416cb 7.207 s
Mean from the histogram: 4.933251333333334 s
Reached: broker target down
Reached: alert CloudForgeTargetDown for the broker
MATCH   other targets still up: 2
MATCH   Grafana data source: OK
MATCH   Grafana dashboard: CloudForge Overview
MATCH   Grafana without login: 401
============================================================
MONITORING DEMONSTRATION PASSED
```

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11078 |
| Passed during clean verify | 10993 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 367 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6790, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics and audit | 115/115 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 14 s |

D6.11 was merged through pull request #69.

## D6.12 - Testing, Documentation and Delivery

The Day 06 source was packaged, passed the complete regression with
every E2E, Docker and managed database test enabled, started on a
copy of the development database and ran the workload, broker and
monitoring demonstrations. No source file changed. See ADR-234 and
D6.12 in BENCHMARKS.md.

| Acceptance check | Result |
|---|---|
| Complete regression with E2E, Docker and managed database tests | 11078 run, 11076 passed, 2 skipped by design |
| Test suites | 367 |
| Distributed E2E tests | 28/28 |
| Real Docker runtime tests | 28/28 |
| Managed database tests on disposable instances | 62 in 7 suites |
| Executable artifact integrity | 4/4, unchanged after the regression |
| Copy of the development database | Migrated from V3 to V8, row counts of the six earlier tables preserved, liveness and readiness 200 |
| Workload lifecycle demonstration | 3/3 runs |
| Broker consumer demonstration | 3/3 runs |
| Monitoring demonstration | 1/1 run, after 3 runs in D6.11 |
| Containers and volumes of the host | Unchanged |
| Scoped security review | Passed |

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11078 |
| Passed during clean verify | 10993 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 367 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6790, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics and audit | 115/115 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 34 s |

### Day 06 Completion Gate

| Gate | Evidence |
|---|---|
| Database isolation demonstrated | D6.02 to D6.04 tests on disposable managed instances: one database and role per request, foreign and unknown projects refused alike, deletion only of marked objects, the platform database never a target |
| Credentials protected | D6.03: generated per answer, never stored or logged, only the verifier reaches the managed instance |
| Storage accounted | D6.05: reservations refused beyond the capacity, measured sizes reported |
| RAID claimed only if safely tested | D6.06 inspection, D6.07 preparation and the D6.08 RAID 1 prototype on three loop-backed files, 14/14 checks with the host state unchanged; no automatic RAID provisioning is claimed |
| Metrics demonstrated | D6.09 packaged checks and the D6.11 monitoring demonstration, Prometheus values equal to known operations |
| Logs and audit without secrets | D6.10 packaged checks: request IDs, audit rows, no secret in logs or audit rows |
| All required tests and CI pass | This acceptance, the gates above and the three CI checkpoints of each Day 06 pull request |
| Limitations recorded and Day 07 handoff complete | DAILY_HANDOFF.md, Day 06 technical handoff |

### Day 06 Totals

| Metric | End of Day 05 | End of Day 06 |
|---|---:|---:|
| Maven modules | 5 | 5 |
| Automated tests | 10784 | 11078 |
| Test suites | 333 | 367 |
| Production Java files | 359 | 438 |
| Test-source Java files | 350 | 386 |
| Database migrations | 4 | 8 |
| Application database tables | 13 | 18 |
| Distributed E2E tests | 28 | 28 |
| Executable artifacts | 4 | 4 |
| Architecture decision records | 215 | 234 |

Day 06 was delivered through pull requests #59 to #69 and the
D6.12 pull request.

### Day 07 Prerequisites

- D6.12 merged and its main branch CI passed.
- Local main synchronized with the remote main and clean.
- An approved Day 07 design, following the direction in the Day 06
  handoff.

D6.12 was merged through pull request #70.

# Day 07 - Integration, CI/CD and Release

**Started:** 2026-12-23

**Baseline commit:** 7122e4a0bfdd42fc2c9d82322de538da92c11487

| Task | Status |
|---|---|
| D7.00 Baseline inspection and release readiness | Completed |
| D7.01 Scope freeze and defect triage | Completed |
| D7.02 Module integration and configuration | Completed |
| D7.03 Developer CLI | Completed |
| D7.04 Reproducible Compose startup | Completed |
| D7.05 Distributed end-to-end verification | Completed |
| D7.06 Failure and recovery testing | Completed |
| D7.07 Concurrency and security regression | Completed |
| D7.08 Performance benchmarking | Completed |
| D7.09 CI and quality gates | Completed |
| D7.10 Continuous delivery and image publishing | Completed |
| D7.11 Documentation, demo and portfolio evidence | Completed |
| D7.12 Release sign-off, tag and final handoff | Completed; v1.0.0 released |

## D7.00 - Baseline Inspection

| Check | Result |
|---|---|
| Local main, remote main and HEAD | 7122e4a, clean, no whitespace errors |
| D6.12 pull request | #70 merged |
| Branch, pull request and main CI of D6.12 | #209, #210 and #211 passed |
| Tags and releases | None |
| Regression of the baseline, clean verify | 11078 run, 10993 passed, 85 skipped by design, 0 failures, 5 min 50 s |
| Distributed E2E, real Docker and managed database gates | 28/28, 28/28 and 27/27 |
| Real Docker gate, Docker 29.4.1 | 28/28 |
| Modules | common, control-plane, node-agent, gateway, message-broker |
| Migrations and tables | V1 to V8, 18 application tables |
| Container images, release Compose stack, command-line tool | None |
| Coverage report and security scans in CI | None |
| Protection of main | None |
| Maven version | 0.1.0-SNAPSHOT |

The gateway and the broker refuse listen addresses other than
loopback, and the Control Plane listens on 127.0.0.1 by default. The
Node Agent drives Docker through /usr/bin/docker and reports the
capacity of the host.

The design of Day 07 was approved on 2026-12-23: the release scope of
ADR-235 and the delivery design of ADR-236. Enabling the protection of
main, the first push of images and the tag v1.0.0 each need a separate
approval with the exact commit.

## D7.01 - Scope Freeze and Defect Triage

Recorded the release scope and the blocker policy (ADR-235), the
delivery design (ADR-236) and the release scope in README.md. No
source file changed.

| Capability | Class | Evidence |
|---|---|---|
| Enrollment, node credentials, heartbeats and health | Core | Day 01 and Day 02 tests |
| Durable commands with leases, retries and stale-result rejection | Core | Day 02 tests, 20 command E2E tests |
| Scheduling with capacity reservations, deployments, reconciliation | Core | Day 03 tests, 5 workload E2E tests, 28 Docker runtime tests |
| Gateway: round robin, active-backup, health checks, rate limits | Networking | Day 04 tests, 3 gateway E2E tests, benchmark |
| Broker: partitioned logs, consumer-group offsets, recovery | Broker | Day 05 tests, fault tests, benchmark |
| Managed PostgreSQL databases and storage accounting | Optional | Day 06 tests on disposable instances |
| Metrics, request IDs, audit events, Prometheus and Grafana scripts | Optional | Day 06 packaged checks and monitoring demonstration |
| RAID 1 on loop-backed files | Experimental | Manual root script of D6.08 |
| VM provisioning, web dashboard, multi-node high availability, automatic deployment | Not included | - |

| Item | Classification | Resolution |
|---|---|---|
| No command-line tool beyond the demonstration scripts | Release work | D7.03 |
| No container images and no Compose stack of the services | Release work | D7.04 and D7.10 |
| No coverage report and no dependency or secret scan in CI | Release work | D7.09 |
| main not protected | Release work, needs approval | D7.09 |
| Version 0.1.0-SNAPSHOT | Release work | D7.12 |
| Open issues and pull requests on GitHub | None | - |
| Known defects in the source | None known | - |
| Nested Docker engine of the local 29.4.1 gate started only on the second attempt in D6.11 and D6.12 | Test environment, not CI | Investigated in D7.02 |
| Limitations of the Day 06 handoff | Non-blocking limitations | Recorded in DAILY_HANDOFF.md |

Compatibility: the release keeps every API, configuration variable
and migration of Day 06. Upgrades run Flyway forward from any earlier
version, as verified from V3 to V8 in D6.12; a backout restores a
database backup taken before the upgrade.

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11078 |
| Passed during clean verify | 10993 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 367 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6790, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics and audit | 115/115 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 50 s |

D7.01 was merged through pull request #71.

## D7.02 - Module Integration and Configuration

Added ReleaseUpgradePathTest and the three Control Plane variables
that .env.example did not list: CLOUDFORGE_SERVER_ADDRESS,
CLOUDFORGE_WORKLOAD_HEADROOM_CPU_MILLICORES and
CLOUDFORGE_WORKLOAD_HEADROOM_MEMORY_MIB. The local packaged runtime
checks now also stop the Control Plane with SIGTERM. No production code
changed.

| Subtask | Evidence |
|---|---|
| D7.02.01 Build inventory | Reactor of common, control-plane, node-agent, gateway and message-broker on Spring Boot 3.5.16 and Java 21; the Control Plane is a Spring Boot jar, the Agent, gateway and broker are shaded jars; Surefire runs every module; maven-enforcer-plugin 3.5.0 dependencyConvergence passed for all 6 projects |
| D7.02.02 Contract alignment | Enrollment, heartbeats, claims, leases and results: CommandExecutionE2eTest, 20 tests with a real Agent; workload lifecycle and reconciliation: WorkloadLifecycleE2eTest, 5 tests with real containers; gateway routes, failover and limits: GatewayE2eTest, 3 tests; broker and provisioning APIs: the packaged runtime checks of D5.12 and D6.10 |
| D7.02.03 Configuration | Ports, JDBC URL, credentials, timeouts, volumes and the test profile reconciled in API_CONTRACTS.md D7.02; every variable read by application.yml is listed in .env.example, compared name by name; passwords have no default; unsafe settings stop each service at start |
| D7.02.04 Startup and shutdown | Liveness without the platform database, readiness with it; the Agent keeps working across a Control Plane restart (workload demonstration of D6.12); SIGTERM ends the packaged Control Plane with exit code 143 after Commencing graceful shutdown and Graceful shutdown complete; the Agent, gateway and broker stop through shutdown hooks; provisioning keeps its database transactions short and outside the calls to the managed instance (ProvisioningTransaction) |
| D7.02.05 Compatibility | ReleaseUpgradePathTest, 9 tests: fresh migration, upgrade from each version 1 to 7, data of version 3 kept; incompatible settings refused as above |

| Communication | Contract | Evidence |
|---|---|---|
| Agent to Control Plane | Enrollment token, node credential, heartbeat, claim, lease, result, status, inventory | CommandExecutionE2eTest, WorkloadLifecycleE2eTest |
| Operator to Control Plane | Operator token; deployments, routes, tokens, databases, audit | DeploymentApiIntegrationTest, ManagedDatabaseApiIntegrationTest and the other API tests |
| Gateway to Control Plane | Gateway token; route list | GatewayE2eTest, ControlPlaneRouteSourceTest |
| Client to gateway to workload | Method, path, query and body forwarded; 503 without a healthy backend; 429 with Retry-After | GatewayE2eTest, packaged gateway checks |
| Client to broker | Administrator and client tokens; topics, records, offsets | Packaged broker checks, 125 |
| Prometheus to the three services | Monitoring token only | D6.09 and D6.11 checks |

Each check of the new test was broken on purpose in a throwaway copy;
the test caught 2 of 2.

| Fault introduced | Caught by |
|---|---|
| Migration V5 deletes every node | shouldKeepDataOfTheDevelopmentVersionWhenUpgrading |
| Migration V8 fails | All 9 tests |

The nested Docker engine of the local 29.4.1 gate started at the first
attempt in the D7.00 baseline and at the second in this gate. Its log,
now kept whenever a start fails, names the cause: containerd inside the
nested engine did not start within its timeout while the full
regression ran beside it. The gate exists only on the development
machine, CI uses the Docker engine of its runner, and the second start
passed 28 of 28; the retry stays and every retry is reported.

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11087 |
| Passed during clean verify | 11002 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 368 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6790, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit and shutdown | 118/118 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 12 s |

D7.02 was merged through pull request #72.

## D7.03 - Developer CLI or Documented API Workflow

Added scripts/cloudforge.sh, its acceptance script
scripts/verify-cli.sh and a CI step that runs it after the
managed database gate. Corrected the error codes of failed
workload operations in API_CONTRACTS.md: the Agent reports the
names of WorkloadFailureReason, for example IMAGE_UNAVAILABLE,
not IMAGE_PULL_FAILED.

| Subtask | Evidence |
|---|---|
| D7.03.01 Choose interface | A bash script on curl and python3, the tools the existing scripts already use; no framework, no new endpoint. Listing nodes and deployments is left out: the Control Plane has no such endpoint and the release adds none |
| D7.03.02 Core commands | enroll, deploy, status, restart, stop and agent-stop exercised by verify-cli.sh with validated arguments: invalid names, ports and images refused before a request, server validation shown with its code |
| D7.03.03 Traffic access | The deployed nginx answers 200 on its published port after the deployment, the restart and the start after a stop; the port is closed after the stop. Gateway and broker examples remain in their sections of the README |
| D7.03.04 Safety and errors | Token only from CLOUDFORGE_OPERATOR_TOKEN, absent from every curl argument, output and log; wrong token 401 with exit code 1; plain HTTP to another host refused; unknown deployment 404; --wait bounded by CLOUDFORGE_WAIT_SECONDS with exit code 3; a failed pull ends with exit code 4 and IMAGE_UNAVAILABLE |
| D7.03.05 Reproducibility | verify-cli.sh, 55/55 checks in each of 3 local runs, on a temporary PostgreSQL and a fresh Agent home, and in the CI step added by this task; it removes only its own containers and confirms that every other container and volume is unchanged |

Each safety check of the client was broken on purpose in a throwaway
copy; verify-cli.sh caught 3 of 3.

| Fault introduced in a throwaway copy of the client | Caught by |
|---|---|
| Token passed to curl as a command-line header | token in curl arguments, Authorization in curl arguments, and 28 further checks |
| Plain HTTP allowed to any address | plain HTTP to another host refused |
| --wait reports success when the time is up | wait of 0 seconds, exit code and message |

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11087 |
| Passed during clean verify | 11002 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 368 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28, second start of the nested engine |
| Separate managed database run | 27/27 |
| Command-line client checks, local runs | 3 x 55/55 |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6790, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit and shutdown | 118/118 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 8 s |

D7.03 was merged through pull request #73.

## D7.04 - Reproducible Compose Startup

Added a Dockerfile to the control-plane, gateway and message-broker
modules, infrastructure/release/compose.yml with its .env.example,
scripts/verify-release.sh and its CI step, and a Compose mode of
cloudforge.sh enroll. docker-compose.yml of development is unchanged.

The first runs of verify-release.sh found two faults of the new files
and one of the check itself, each fixed before this change. The broker
refused its data directory, because it requires the parent of the
directory to belong to the broker user as well; the data directory is
now a subdirectory of the volume. With restart unless-stopped, a broker
with an invalid setting restarted forever; the services now restart at
most five times. The check of the listeners did not recognize Java's
dual-stack form [::ffff:127.0.0.1] of the loopback address; it now
accepts that form and still fails for any other address.

| Subtask | Evidence |
|---|---|
| D7.04.01 Compose inventory | PostgreSQL 17 and the three services, images built from the module directories or pulled as ghcr.io/goutham-n-17/cloudforge-SERVICE:VERSION; base images pinned by digest; listeners on 127.0.0.1 only, checked with ss; the managed instance behind the profile managed |
| D7.04.02 Persistence | Named volumes per project for the platform database, the broker and the managed instance; down keeps them, only down --volumes deletes them; a pg_dump backup restored into the emptied database while the Control Plane was stopped brought the deployment back; backup, restore and cleanup documented in the README |
| D7.04.03 Secrets | infrastructure/release/.env.example without values, .env ignored by Git; images hold no token, password or secret variable; no service mounts the Docker socket; services run as user 10001 |
| D7.04.04 Readiness | Health checks for every service; the Control Plane waits for a healthy PostgreSQL and the gateway for a ready Control Plane; the three services restart at most five times after a failure; docker compose stop ends them with exit code 143 and the Control Plane completes its graceful shutdown; a deployed workload keeps answering while they are stopped |
| D7.04.05 Clean start | verify-release.sh, 57/57 checks in each of 2 runs of the final tree, from packaged jars under its own project name: missing secrets refused by Compose, an invalid broker setting stops the broker with exit code 2 and names the setting, the stack becomes healthy, an Agent enrolled in the Control Plane container deploys nginx, and the deployment and a broker topic survive down and up |

Each protection was broken on purpose in a throwaway copy;
verify-release.sh caught 4 of 4.

| Fault introduced in a throwaway copy | Caught by |
|---|---|
| Gateway image runs as root | gateway image user, services running as root |
| Control Plane listens on every address | port 18280 listens on 127.0.0.1 only |
| Broker volume removed from the stack | volumes kept by down, broker topic kept across the restart |
| Token hash baked into the Control Plane image | control-plane image without secrets |

The nested Docker engine of the local 29.4.1 gate again started at the
second attempt. Its first start ended with "sed: write error" in the
entrypoint while the regression ran beside it; the disk was 2% used.
CI does not use this engine.

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11087 |
| Passed during clean verify | 11002 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 368 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28, second start of the nested engine |
| Separate managed database run | 27/27 |
| Command-line client checks | 55/55 |
| Release stack checks | 2 x 57/57 on the final tree |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6790, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit and shutdown | 118/118 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 29 s |

D7.04 was merged through pull request #74.

## D7.05 - Distributed End-to-End Verification

Extended scripts/verify-release.sh with the distributed paths of the
release, run against the release stack with real processes: the
Control Plane, gateway and broker containers, the managed PostgreSQL,
a Node Agent on the host and nginx workloads. Nothing is mocked.

| Subtask | Evidence |
|---|---|
| D7.05.01 Core path | Agent enrolled through the Control Plane container, heartbeats accepted, WORKLOAD_START completed in one attempt, the container runs with 250000000 nano CPUs and 67108864 bytes of memory as requested, nginx answers on its published port |
| D7.05.02 Lifecycle | WORKLOAD_RESTART keeps the workload ID, its single container and the node; stop and start again in the gateway scenario; the deployments survive a restart of the whole stack and a restore of the database, and the same Agent stops one afterwards |
| D7.05.03 Gateway path | Two backends of one route listed by the routes API; path and query forwarded; POST forwarded and the backend's 405 returned; 20 requests split 10 and 10 by round robin, counted in the access logs of the backends; a burst of 300 requests, 20 at a time, answered 200 and 429 only, with Retry-After on every 429; after a stop the remaining backend took all requests within 2 s; a route without a running backend answers 404 ROUTE_NOT_FOUND; forwarding resumes after a start |
| D7.05.04 Optional paths | Broker: three records published and fetched in order, offset 2 committed, kept across a broker restart and a stack restart, reading resumes at order-3; the administrator cannot read records. Managed database: requested, READY, credentials issued, tenant login with them, deletion confirmed, DELETED, login refused afterwards. Audit: create, credentials and delete recorded as SUCCEEDED by OPERATOR. Metrics: Control Plane, gateway and broker answer the monitoring token, refuse the operator token, and the gateway counted forwarded requests |
| D7.05.05 Evidence | Approved harnesses, each 0 failed and 0 skipped: distributed E2E 28/28, Docker runtime 28/28, managed databases 27/27, command-line client 2 x 55/55, release stack 2 x 103/103 on the final tree; every harness removes only its own containers and confirms the others unchanged |

nginx does not log request bodies; the forwarding of the body itself
is checked by ReverseProxyTest.shouldForwardMethodTargetAndBodyAndReturnTheAnswer
against a backend that records it.

Each new check was broken on purpose in a throwaway copy;
verify-release.sh caught 5 of 5.

| Fault introduced in a throwaway copy | Caught by |
|---|---|
| Gateway rate limit raised to 100000 per client | burst above the client limit answered 429 |
| Command-line client requests twice the CPU | container limits, CPU and memory: 500000000 instead of 250000000 |
| Provisioning switched off in the stack | managed database requested: 503; ready, credentials, login, deletion and the audit events |
| Monitoring token hash removed from the gateway | gateway metrics with the monitoring token: 401; gateway counted forwarded requests |
| Gateway balancing set to active-backup | round robin over both backends: 20 0 instead of 10 10 |

The nested Docker engine of the local 29.4.1 gate started at its
first attempt this time. CI does not use this engine.

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11087 |
| Passed during clean verify | 11002 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 368 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Command-line client checks | 2 x 55/55 |
| Release stack checks | 2 x 103/103 on the final tree |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6790, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit and shutdown | 118/118 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 57 s |

D7.05 was merged through pull request #75.

## D7.06 - Failure and Recovery Testing

Added scripts/verify-faults.sh, run in CI after the release stack.
It starts the release stack under the project
cloudforge-release-faults with an Agent on the host and injects one
fault at a time. A kill is SIGKILL, so no shutdown code runs.

| Subtask | Evidence |
|---|---|
| D7.06.01 Agent failure, lease recovery, stale results | Agent killed: the workload kept answering, a deployment accepted meanwhile stayed WORKLOAD_START PENDING without a container, the node became UNREACHABLE with reconciliation required; the Agent restarted with its stored identity and no new enrollment token, its inventory matched the running workload, the container was kept, the pending command ran once and its workload answered. Lease expiry and stale results: CommandExecutionE2eTest.shouldRecoverOutstandingCommandAfterForcedAgentTermination and shouldPreserveCommittedResultAfterAcknowledgementLoss with a real Agent and a fault proxy, CommandAutonomousRecoveryIntegrationTest.shouldAutomaticallyRecoverExpiredExecutionLease, CommandRecoveryDatabaseIntegrationTest.shouldRejectOldLeaseTokenForCurrentAttempt and shouldRejectLateResultAfterRetryBudgetExhaustion, CommandResultHttpIntegrationTest.shouldRejectResultAtLeaseExpiration |
| D7.06.02 Container failure | Container removed outside CloudForge: ABSENT with desired state RUNNING, stop completed and the reservation released. Container killed: EXITED, restart started the same container and it answered |
| D7.06.03 Control Plane restart | Control Plane killed: readiness refused, workloads answered, the gateway logged a failed route poll and then kept forwarding with its last routes; after the restart both deployments were unchanged, the node READY without reconciliation and with a heartbeat in the last 30 s, a restart command completed and no command was left outstanding |
| D7.06.04 Optional failures | Gateway killed: refused, workload answered on its own port, forwarding again after the restart. Every backend failing (nginx answering 503): 503 NO_HEALTHY_BACKEND, forwarding again after recovery. Broker killed and 3 bytes of an incomplete record appended to its log: "removed 3 bytes of an incomplete record" at start, records order-1 to order-3 and offset 1 kept, order-4 appended at offset 3. Managed PostgreSQL stopped: the request stayed REQUESTED without a spent attempt and became READY after the start. CREATE DATABASE refused to the provisioner: FAILED after 4 attempts with SERVER_ERROR, the created role left, deletion removed it, the ready database unaffected |
| D7.06.05 Fault evidence | verify-faults.sh 2 x 74/74, each fault with its measured time below; only its own project, images and workloads removed, other containers and volumes unchanged |

| Recovery measured | First run | Second run |
|---|---:|---:|
| Agent killed until the node is unreachable | 56 s | 52 s |
| Agent restart until the node is reconciled | 1 s | 2 s |
| Node reconciled until the outstanding command completed | 3 s | 4 s |
| Container removed until reported absent | 16 s | 16 s |
| Container killed until reported exited | 13 s | 14 s |
| Control Plane start until healthy after the kill | 16 s | 16 s |
| Control Plane healthy until the node is ready | 0 s | 8 s |
| Gateway start until it forwards again | 8 s | 8 s |
| Backend failing until the gateway stops forwarding | 3 s | 3 s |
| Backend recovered until the gateway forwards | 3 s | 3 s |
| Broker start until healthy after the kill | 7 s | 7 s |
| Managed instance started until the waiting database is ready | 7 s | 8 s |
| Request until the provisioning was given up | 14 s | 16 s |

A node counts as unreachable 60 s after its last heartbeat; heartbeats
come every 10 s and the health monitor checks every 5 s, so the time
after the kill lies between about 50 and 65 s. The time until a failed
container is reported follows the 15 s status report interval of the
Agent. After the Control Plane restart the node counts as ready only
with a heartbeat in the last 30 s, so that time depends on when the
next heartbeat of the Agent arrives: 0 s in the first run, where one
arrived while the Control Plane started, and 8 s in the second.

Each fault check was broken on purpose in a throwaway copy;
verify-faults.sh caught 4 of 4.

| Fault introduced in a throwaway copy | Caught by |
|---|---|
| Broker no longer removes an incomplete record at start | broker removed the torn record |
| Provisioning worker no longer checks the managed server before a cycle | request waits while the instance is down: PROVISIONING; no attempt spent: SERVER_UNAVAILABLE; both log checks |
| Gateway drops its routes when a route poll fails | gateway keeps its last routes while the Control Plane is down (answered 404) |
| Gateway probes its backends once a minute | route with only failing backends answered NO_HEALTHY_BACKEND |

Without the removal the broker still kept every record and appended
order-4 at offset 3, because it writes from the end its scan found;
only its log showed that the incomplete bytes stayed in the file.

The mutation runs used the harness before it waited for a heartbeat
in the last 30 s after the Control Plane restart; the checks that
caught them did not change.

The nested Docker engine of the local 29.4.1 gate started at its
first attempt this time. CI does not use this engine.

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11087 |
| Passed during clean verify | 11002 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 368 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Command-line client checks | 55/55 |
| Release stack checks | 103/103 |
| Fault checks | 2 x 74/74 |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6790, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit and shutdown | 118/118 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 7 min 43 s |

D7.06 was merged through pull request #76.

## D7.07 - Concurrency and Security Regression

Added scripts/verify-concurrency.sh, run in CI after the fault
verification. It starts the release stack under the project
cloudforge-release-load with an Agent on the host. Each race holds
its requests at a barrier until all of them are ready and releases
them together.

| Subtask | Evidence |
|---|---|
| D7.07.01 Reservations | Eight deployments with CPU for two: 201 x2, 409 x6 NO_SUITABLE_NODE, exactly two shares reserved and within the free capacity; six deployments of one host port: 201 x1, 409 x5, one active reservation of the port, the winner answered on it; every reservation released after the stops. Lock order application, then node (DeploymentTransaction); a reservation change without the node lock is refused (ResourceReservationIntegrationTest.shouldRequireTransactionAndNodeLock, shouldReleaseExactlyOnceUnderContention). Without the node lock the race over-allocated, see the mutations |
| D7.07.02 Commands and workloads | One Idempotency-Key eight times: one deployment, one 201 and seven 200, every answer naming the same deployment ID, also after the fix below; six restarts: 202 x1, 409 x5 OPERATION_IN_PROGRESS and one RESTART command; three stops and three restarts: one accepted, the others OPERATION_IN_PROGRESS; no command outstanding and none failed after the races. Claim, result and recovery under concurrency and attempt fencing: CommandClaimConcurrencyTest, CommandResultConflictingConcurrencyTest, CommandResultIdenticalConcurrencyTest, CommandCreationConcurrencyTest, CommandConcurrencyTest, CommandRecoveryDatabaseIntegrationTest.shouldRejectOldLeaseTokenForCurrentAttempt, DeploymentTransactionIntegrationTest.shouldCreateOneDeploymentForConcurrentRepeats, DeploymentLifecycleApiIntegrationTest.shouldCreateOneCommandForConcurrentOperations |
| D7.07.03 Optional concurrency | Gateway: 300 requests 20 at a time with a different X-Forwarded-For each were still limited (200 and 429 counts below), RateLimiterTest and RoundRobinStrategyTest with latches. Broker: 20 publishers of five records at once, 100 offsets without gaps or repeats, each batch together and in order; ten commits at once, only 200 or 409 OFFSET_REGRESSION, the committed offset the highest (PartitionLogConcurrencyTest). Provisioning: eight database requests for a limit of five, 202 x5 and 409 x3 DATABASE_LIMIT_REACHED, five stored; twelve token requests for a limit of ten, 201 x10 and 409 x2 TOKEN_LIMIT_REACHED; a project token on another project 403 |
| D7.07.04 Security | Missing, wrong, gateway and monitoring tokens on the operator API, Basic credentials, the operator token on gateway routes and on the node heartbeat: 401; project token on another project 403, on its tokens and on deployments 401; revoked and expired project tokens 401. Headers: missing or non-UUID Idempotency-Key 400 INVALID_REQUEST, text/plain 415, WWW-Authenticate: Bearer on 401, Cache-Control: no-store. Input: privileged and env 400, image with a URL scheme or registry credentials and a project name with SQL 400 VALIDATION_FAILED, malformed JSON 400, a 2 MB body refused, the nodes table intact. Paths: plain and encoded dot segments 400, the gateway metrics not reachable through a route. SSRF: the gateway refuses an absolute-form target naming 169.254.169.254 with 400, and backends come only from Control Plane routes. Broker: a client cannot create topics (403) or read another client's topic (404). The Control Plane database refuses a wrong password. Secret redaction: no token or password in the logs of the five services and the Agent; error answers without stack traces |
| D7.07.05 Stability | Barrier spreads below; three complete runs 3 x 105/105; steady traffic with every gateway request answered 200, no broker publish refused, no service restart, no OutOfMemoryError, the Agent and the node still up. Repeated suites in the gates: the common, Agent, gateway and broker suites 5 runs on 2 CPUs, the gateway and broker suites 30 runs each on 1 CPU, the provisioning tests 10 runs on 1 CPU. Flake investigated rather than masked: the D7.06 harness read a stored READY status while placement needs a heartbeat in the last 30 s; the harness now waits for that. Every skipped test explained below |

The first branch CI run of this task (#230, two CPUs) found a race the
twelve-CPU machine had not shown in six runs: of eight requests with
one Idempotency-Key, one answered 409 NO_SUITABLE_NODE. DeploymentService
looked the key up, found nothing yet, and then selected nodes after the
equal request had committed and reserved the host port, so no node was
left and the request was refused without looking again. It now looks
the key up again before refusing. DeploymentServiceTest
shouldReturnDeploymentCreatedMeanwhileWhenNoNodeIsLeft and
shouldReturnDeploymentCreatedMeanwhileWhenEveryNodeRejects reproduce
both orders with stubs; both fail without the change. Since then the
harness is also run locally with itself, the Agent and every service
of the stack pinned to two CPUs (with the old code one of two runs answered 409 x4; with the change verify-concurrency.sh 5 x 105/105 on two CPUs and 105/105 on twelve, and on two CPUs verify-release.sh 103/103, verify-faults.sh 74/74 and verify-cli.sh 55/55; the three timed runs below ran before the change, which touches only the refusal path).

| Race, start spread of its requests | Run 1 | Run 2 | Run 3 |
|---|---:|---:|---:|
| Eight deployments for CPU for two | 9 ms | 5 ms | 6 ms |
| Six deployments for one host port | 6 ms | 3 ms | 5 ms |
| One idempotency key sent eight times | 8 ms | 11 ms | 7 ms |
| Six restarts of one deployment | 2 ms | 2 ms | 4 ms |
| Three stops and three restarts of one deployment | 3 ms | 2 ms | 2 ms |
| Twenty publishers of one partition | 12 ms | 18 ms | 18 ms |
| Ten commits of one group | 8 ms | 11 ms | 6 ms |
| Eight database requests, limit five | 4 ms | 1 ms | 8 ms |
| Twelve project token requests, limit ten | 14 ms | 8 ms | 12 ms |

| Steady traffic | Run 1 | Run 2 | Run 3 |
|---|---:|---:|---:|
| Gateway requests at 20 a second, all answered 200 | 2400 | 2400 | 2400 |
| Broker publishes, one a second, none refused | 120 | 119 | 119 |
| Duration | 123 s | 122 s | 122 s |
| Memory of the control-plane, before and after | 472.8MiB / 477.8MiB | 481.7MiB / 487.1MiB | 475.3MiB / 487.3MiB |
| Memory of the gateway, before and after | 104.4MiB / 176.5MiB | 100.9MiB / 173.3MiB | 104MiB / 168.1MiB |
| Memory of the message-broker, before and after | 74.04MiB / 81.89MiB | 73.77MiB / 82.18MiB | 74.37MiB / 82.72MiB |
| Burst of 300 with other X-Forwarded-For addresses, 200 and 429 | 105 / 195 | 115 / 185 | 105 / 195 |

Each run starts a fresh stack. The gateway's memory rose from about
100 MiB to between 168 and 177 MiB under the traffic in all three runs;
that is its level under this load, not a measure of growth over a
longer time, which this run does not cover.

The skipped tests of the clean verify are the suites that need a
resource the plain build does not start, and each runs in a gate of
its own:

| Skipped during clean verify | Tests | Where they run |
|---|---:|---|
| PostgresManagedServer integration tests (4 classes) | 27 | verify-managed-databases.sh, 27/27 |
| CommandExecutionE2eTest, WorkloadLifecycleE2eTest, GatewayE2eTest | 28 | verify-command-e2e.sh, 28/28 |
| DockerWorkloadRuntimeIntegrationTest | 28 | verify-docker-runtime.sh, 28/28 |
| GatewayBenchmarkE2eTest, BrokerBenchmarkTest | 2 | D7.08 benchmarks |
| Total | 85 | |

Each protection was broken on purpose in a throwaway copy;
verify-concurrency.sh caught 5 of 5.

| Protection removed in a throwaway copy | Caught by |
|---|---|
| Node row lock of placement and the check that a reservation change holds it | eight deployments racing for CPU for two: 201 x7 409 x1, CPU reserved 7 shares, 33537 millicores against 9582 free; six deployments racing for one host port: 201 x1 500 x5 |
| Refusal of an operation while the latest command is active | six restarts at once: 202 x1 500 x5; refusals INTERNAL_ERROR instead of OPERATION_IN_PROGRESS, also for the stops and restarts |
| Project row lock before the database and token limits | eight database requests for a limit of five: 202 x8, eight stored; twelve token requests for a limit of ten: 201 x11 409 x1 |
| Project scope check of project tokens | project token on another project: 200 instead of 403 |
| Dot segment check of the gateway | gateway path leaving the route and its encoded form: 400 from the backend without the gateway code INVALID_REQUEST |

The unique indexes are the last line behind the application checks:
without the node lock, uq_resource_reservations_active_port still left
one winner of the port race, and without the operation guard
uq_commands_active_workload still kept one active command per
workload, but both answered 500 INTERNAL_ERROR instead of the
documented 409.

The mutations also found two weaknesses of the first harness, fixed
before the final runs. The scope check was first removed from
ProjectAccessTokenService.requireAccess, which has no caller in the
services, so nothing changed; the check that answers is in
ProjectAuthenticationInterceptor. And the dot segment checks accepted
any 400, which the nginx backend also answers for such paths once the
gateway forwards them; they now require the gateway's code
INVALID_REQUEST.

The nested Docker engine of the local 29.4.1 gate started at its
first attempt this time. CI does not use this engine.

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11089 |
| Passed during clean verify | 11004 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 368 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Command-line client checks | 55/55 |
| Release stack checks | 103/103 |
| Fault checks | 74/74 |
| Concurrency, security and stability checks | 3 x 105/105 |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6790, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit and shutdown | 118/118 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Maven clean verify duration | 5 min 54 s |

D7.07 was merged through pull request #77.

## D7.08 - Performance Benchmarking

Added scripts/benchmark-release.sh, run on request and not in CI. It
starts the release stack with the profile managed under the project
cloudforge-release-bench and measures every path of the release on
the real processes. The gateway and broker benchmarks of D4.11 and
D5.12 were run again three times each, and their old commits were run
again beside the current source to compare under the same conditions.
See D7.08 in docs/BENCHMARKS.md for all tables. GatewayBenchmarkE2eTest
and BrokerBenchmarkTest, the two tests that the clean verify skips for
the benchmarks, are the ones these gateway and broker runs execute.

| Subtask | Evidence |
|---|---|
| D7.08.01 Protocol | Every run prints the commit, kernel, processors, memory, Java, Docker and Compose versions and the workload; BENCHMARKS records the images, configuration, client, sample counts, warmups, payloads, parallelism, rates and durations of each measure. No device lookup beyond these |
| D7.08.02 Core measures | API: deployment reads 173 to 180, 444 to 485 and 1208 to 1397 requests a second with 1, 4 and 16 in parallel, with p50, p95 and p99. Deployment start 4618 to 4657 ms at p50; command claim 1938 to 1952 ms and execution 2553 to 2572 ms from PostgreSQL; stop and restart likewise. Recovery: Agent restart to the first heartbeat 870 to 917 ms and to reconciliation 12088 to 12293 ms |
| D7.08.03 Optional measures | Gateway round robin and active-backup distribution, failover under load and limiter accuracy (benchmark-gateway.sh, 3 runs); broker throughput with sync always and os, batches, fetch, commit and restart (benchmark-broker.sh, 3 runs); managed database provisioning and credentials; metrics scrape times and gateway requests while the metrics are scraped |
| D7.08.04 Repeat and compare | Three runs of each benchmark, each with its errors (0 in all) and the range of its medians; CPU and memory of every process idle and under load; the D4.11 and D5.12 commits rebuilt and run interleaved with the current source in the same session, because the report figures of those days were measured under other conditions |
| D7.08.05 Report | BENCHMARKS D7.08 with the measured values and limitations; five bottlenecks with their evidence, the first measured on its own: serial container inspection in reconciliation, the 2 s idle poll, the gateway hop, fsync with sync always, Control Plane and PostgreSQL CPU for reads. No performance gate was agreed; nothing blocks the release |

Three weaknesses of the first benchmark draft were found in trial runs
and fixed before the final runs: the resource sampler took no sample
during a 1.5 s load and printed nothing, so every phase now runs long
enough and a phase without samples fails the run; a failure count read
from a file that does not exist ended the script under pipefail; and
the broker record was named 1 KiB while it holds 768 bytes, 1024 in
Base64.

The reconciliation time was traced to its cause rather than assumed.
The status reporter sends a full inventory as its first report and
spaces a requested inventory at least 30 s from the last, so a second
inventory could not explain 12 s; DockerWorkloadRuntime.list inspects
each container with its own Docker call, and timing that pattern alone
on stopped containers made for it reproduced the delay (see
BENCHMARKS). The containers were removed afterwards.

In the local gates the packaged Control Plane check first answered
116 of 118: the gate harness, not CloudForge, passed a random password
that began with "-" to grep as its pattern, and grep read it as
options. The harness now passes every such pattern with -e; the check
ran twice more on the same build, 118/118 both times.

| Verification | Result |
|---|---:|
| Release benchmark | 3 runs, 0 errors |
| Gateway benchmark | 3 runs, 0 errors |
| Broker benchmark | 3 runs, 0 errors |
| Same-session comparison | D4.11 commit 2 runs and current source 2 runs, gateway; D5.12 commit and current source 1 run each, broker; 0 errors |
| Maven clean verify tests | 11089 |
| Passed during clean verify | 11004 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 368 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6790, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit and shutdown | 118/118 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, fault, concurrency and CLI checks on two CPUs | verify-concurrency.sh 3 x 105/105, verify-release.sh 103/103, verify-faults.sh 74/74 and verify-cli.sh 55/55, with the harness, the Agent and every service of the stack on two CPUs |
| Maven clean verify duration | 5 min 54 s |

D7.08 was merged through pull request #78.

## Release Blocker - Vulnerable Dependencies

The dependency scan prepared for D7.09, Trivy 0.77.0 run offline
against the Maven repository of a finished build, found known
vulnerabilities with fixed releases in versions that Spring Boot
3.5.16 manages. Under ADR-235 that is a security defect and a release
blocker, so it was reproduced, given regression tests and fixed on its
own branch before D7.09. ADR-237 records the decision.

| Step | Evidence |
|---|---|
| Found | Scan of main dd82c6e: control plane 29 (11 CRITICAL, 9 HIGH, 9 MEDIUM), of them 27 with a fixed release; gateway, broker and Node Agent 11 each (5 HIGH, 6 MEDIUM), all Jackson; no secrets |
| Reproduced | DependencyVersionsTest in the control plane, gateway, broker and Node Agent, run against main's POM after a clean build: all four classes fail, seven assertions, naming Tomcat 10.1.55.0, PostgreSQL JDBC 42.7.11, jackson-core 2.21.4 in every module and log4j-api 2.24.3 |
| Fixed | Root POM properties tomcat.version 10.1.63, jackson-bom.version 2.21.10, postgresql.version 42.7.15 and log4j2.version 2.25.6, the newest releases of these lines on Maven Central; no code change |
| Regression tests | The same four classes, 7 tests, pass; dependency:list resolves the new versions in every module, and the packaged control plane holds tomcat-embed-core-10.1.63, jackson-core and jackson-databind 2.21.10, postgresql-42.7.15 and log4j-api-2.25.6, the shaded gateway, broker and Agent Jackson 2.21.10 |
| Scan after the fix | Control plane 8 (5 CRITICAL, 2 HIGH, 1 MEDIUM), gateway, broker and Node Agent 0; no secrets. Left: three CRITICAL in spring-webmvc, one HIGH in spring-beans and one HIGH and one MEDIUM in spring-web 6.2.19, fixed only in Spring Framework 7.0.9, and CVE-2026-59414 in spring-boot-autoconfigure and spring-boot-actuator-autoconfigure 3.5.16, without a fix |
| Remaining advisories | Checked against the source: no XsltView or view rendering (CVE-2026-47884), no Server-Sent Events or functional routes (CVE-2026-47890, CVE-2026-59313), no Spring Security request matchers (CVE-2026-59414), no binding of user-supplied property paths, every handler parameter annotated with a simple type (CVE-2026-59282), no WebFlux or Jetty (CVE-2026-47889), no rendered field errors (CVE-2026-59281); the actuator exposes only health |

The first PostgreSQL assertion read DriverInfo.DRIVER_VERSION
directly. The compiler copies such a constant into the test class, so
it reported 42.7.11 even with 42.7.15 on the classpath, which
dependency:list and the jar's own DriverInfo showed. The test now
reads the field from the loaded class, and every run of the check
starts with a clean build.

Spring Boot 4 and Spring Framework 7 are not part of the release: a
major migration is not the smallest safe fix, and the scan exceptions
of D7.09 name the remaining advisories with this reasoning.

| Verification | Result |
|---|---:|
| New tests | 7, in 4 classes |
| Maven clean verify tests | 11096 |
| Passed during clean verify | 11011 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 372 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6793, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit and shutdown | 118/118 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, fault, concurrency and CLI checks on two CPUs | verify-concurrency.sh 3 x 105/105, verify-release.sh 103/103, verify-faults.sh 74/74 and verify-cli.sh 55/55, with the harness, the Agent and every service of the stack on two CPUs |
| Maven clean verify duration | 5 min 5 s |


The vulnerable dependencies were fixed through pull request #79.

## D7.09 - Finalize CI and Quality Gates

The workflow now pins every input, reports coverage, scans the
dependencies and the files of the repository, records checksums of the
packaged jars and keeps every earlier gate. Builds are reproducible.
ADR-238 records the policy.

| Subtask | Evidence |
|---|---|
| D7.09.01 Workflow audit | Triggers: pushes to main and feature/**, pull requests to main, manual dispatch; no pull_request_target, no secrets. One job with read-only contents permission, checkout without persisted credentials, Microsoft OpenJDK 21 through setup-java with the Maven cache, ./mvnw in every step, 60-minute timeout. Changed: ubuntu-latest to ubuntu-24.04; actions/checkout v6.1.0, actions/setup-java v5.7.0 and actions/upload-artifact v6.0.0 pinned by commit, each the newest release of its major version on 2026-12-28 (newer majors were not adopted during the release); aquasecurity/trivy-action v0.36.0 pinned by the commit of its annotated tag; postgres:17 pinned by digest. actionlint 1.7.12: 0 findings for the old and the new workflow |
| D7.09.02 Verification jobs | Clean verify with the unit and integration tests and the PostgreSQL 17 service (no module uses Testcontainers), then the distributed E2E, real Docker, managed database, command-line, release stack, fault and concurrency gates on the Linux runner. No step continues on error or is retried; any failure fails the job, and the reports are uploaded after a failure too |
| D7.09.03 Quality and security | JaCoCo 0.8.16 report for every module, summarized in the job summary, no threshold (ADR-236); JUnit XML and text reports and the coverage reports uploaded for seven days. Trivy 0.77.0 offline scan with the flags of the workflow, reproduced locally on a clean copy: exit 0 with the exceptions; exit 1 without them (the three spring-webmvc CRITICAL); exit 1 with the exceptions past their date; exit 1 with a GitHub token planted in a temporary copy. Four reviewed exceptions in .trivyignore.yaml, each tied to the package version and expiring 2027-03-31 (ADR-237); the listing shows all 8 findings of the control plane and none elsewhere; no secrets. Images are scanned in D7.10 |
| D7.09.04 Reproducibility | Two clean copies of the 895 tracked files, in different paths, one built in Asia/Tokyo time: all 8 jars byte-identical. Two causes of difference were found and handled: Spring Boot's repackaging stored the build time in the zone of the JVM, fixed by -Duser.timezone=UTC in .mvn/jvm.config; file modes follow the umask (077 gave other bytes in the five unshaded jars), so builds need the default 022, documented. Wrapper: a download into an empty Maven home passes the new distributionSha256Sum, verified against the published SHA-512; a wrong sum stops it. No version ranges, no snapshot dependencies outside com.cloudforge, no Maven warnings. Protection of main: not enabled by this change; the branch API answers 404 Branch not protected, so the feature is available to the repository; enabling it needs a separate approval of the exact settings, asked after the merge |
| D7.09.05 Three checkpoints | Before this change, the dependency fix: feature push run #237 (51529604313) and pull request run #238 (51533541386) on e7c2018, main run #239 (51537413450) on the merge 1690663, all passed. This change: the feature push, pull request and main runs are recorded in its pull request and with the next task |

The first gates of this task found a flaky gateway test: of 30 runs of
the gateway suite on one CPU, now with the coverage agent, one failed
in FailoverIntegrationTest
shouldNotSendRequestsToABackendBeforeItsFirstSuccessfulProbe with 404
ROUTE_NOT_FOUND. The test read a free port from a socket it closed
and used it for a backend that must stay silent; the gateway started
afterwards could be given that same port. The health probe counts any
answer below 500 as healthy, so the silent backend became the gateway
itself, and round robin sent requests to it, which answered 404 for
/item. On this machine, a freed port went to the next bind to port 0
2 times in 20000. ReverseProxyTest's refused backend had the same
flaw. RefusedPort, a new test helper, holds a loopback port bound but
never listening and without SO_REUSEADDR: connections are refused and
no other socket can take the port (0 of 20000 binds did). The four
gateway tests that need a refused port use it. RefusedPortTest checks
that connections are refused and that a server cannot bind the held
port; with the old pattern, or with address reuse allowed, that test
fails. The five changed classes then passed 20 of 20 runs on one CPU
and the suite 277 of 277. The product code is unchanged.

The workflow order: checkout, clean verify with coverage, the scan and
the listing of every finding, the coverage summary, the jar checksums
and the jar artifact, then the earlier gates and the reports.

| Module | Lines covered | Branches covered |
|---|---:|---:|
| common | 86/106 (81.1%) | 78/82 (95.1%) |
| control-plane | 6062/6480 (93.5%) | 2077/2365 (87.8%) |
| node-agent | 3801/4119 (92.3%) | 1511/1714 (88.2%) |
| gateway | 1229/1350 (91.0%) | 513/584 (87.8%) |
| message-broker | 2261/2445 (92.5%) | 1046/1140 (91.8%) |

| Verification | Result |
|---|---:|
| New tests | 3, in 1 class |
| Maven clean verify tests | 11099 |
| Passed during clean verify | 11014 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 373 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6796, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit and shutdown | 118/118 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, fault, concurrency and CLI checks on two CPUs | verify-concurrency.sh 3 x 105/105, verify-release.sh 103/103, verify-faults.sh 74/74 and verify-cli.sh 55/55, with the jars rebuilt from this tree |
| Maven clean verify duration | 5 min 24 s |

## D7.10 - Finalize Continuous Delivery and Image Publishing

D7.09 was merged through pull request #80: feature push run #240
(52290376498), pull request run #241 (52294410736) and main run #242
(52298829520) on the merge b4b33bd, all passed. After its approval on
2026-12-28, main was protected as proposed in ADR-238: the check Build
and Test is required on a branch up to date with main, the rules apply
to administrators too, no review approval is required, and force
pushes and deletion are refused; the branch API reads these settings
back, with the check bound to GitHub Actions. This change is the first
merged under them.

The delivery workflow .github/workflows/cd.yml publishes the release
images to the GitHub Container Registry and verifies them by digest;
it deploys nothing and never runs for pull requests. Its steps are in
scripts/release-images.sh, which scripts/verify-delivery.sh runs in CI
against a registry of its own. ADR-239 records the design.

| Subtask | Evidence |
|---|---|
| D7.10.01 Build images | The three images build from the CI jars on eclipse-temurin:21-jre pinned by digest (Ubuntu 26.04.1, Java 21.0.13), run as 10001:10001, declare a health check and carry the source, version and revision labels; the release stack verification checks user, health check, labels, that only the jar is added and that no setting in the image names a token, password or secret. Image scans with the workflow flags: 0 secrets; 0 fixable CRITICAL apart from the three spring-webmvc advisories of ADR-237 in the Control Plane image, which fail the scan without the exceptions. The listing of fixable findings found glibc CVE-2026-136270 and shadow CVE-2026-150246 (HIGH, fixed in Ubuntu) and Go CVE-2026-97044 (HIGH) in the unused pebble binary of the base image, whose digest is still the newest 21-jre. Fixed in the Dockerfiles: the package updates are installed and pebble is removed; after the fix the gateway and broker images have no fixable finding of any severity and the Control Plane image only the Spring advisories reviewed in ADR-237. Regression checks in verify-release.sh: pass for all three new images (security updates installed, no pebble) and fail for images from the earlier Dockerfiles |
| D7.10.02 Trust and permissions | Triggers: manual dispatch, accepted only on main, and tags v*; no pull_request trigger. Workflow permission contents: read; packages: write only in the candidate and tag jobs, actions: read to find the CI run, the smoke jobs read packages; the job token logs in to the registry and is logged out at the end; checkout without persisted credentials; actions pinned by commit as in CI. The jars come only from a successful CI push run of the same commit on main, checked by commit, branch and conclusion, and their SHA-256 is checked. actionlint 1.7.12 with ShellCheck 0.11.0: 0 findings for both workflows; ShellCheck: 0 warnings in the three scripts |
| D7.10.03 Version policy | Candidates ghcr.io/goutham-n-17/cloudforge-SERVICE:sha-COMMIT labelled with the Maven version and the commit, never replaced; digests in the job summary and an artifact kept 90 days. The tag v<version> is accepted only for the Maven version, a release version and a commit on main with a successful CI run; the version tag is an exact copy of the candidate manifest and never moves. Found while testing: buildx imagetools create wraps a single image in a new index with another digest unless --prefer-index=false, which the script now passes. The first push to the registry and the tag v1.0.0 each wait for a separate approval of the exact commit |
| D7.10.04 Delivery smoke | verify-delivery.sh against registry:3 pinned by digest on 127.0.0.1: 42/42. The images are removed locally and pulled back by digest on the same path a fresh runner uses, and verify-release.sh checks the stack started from them: 115/115. The jars of CI run #240, downloaded as the workflow does, pass their checksums; a git clone of the same commit built here gives the four jars byte for byte. Mutations of release-images.sh: 6/6 caught |
| D7.10.05 Rollback and deployment | README "Published images and rollback": pulling by digest, naming the images for the release Compose file, starting without a build, and rolling back to earlier digests with the backup taken before the upgrade when a migration was added; migrations are forward-only and nothing rolls back automatically. Deployment stays manual or local; no runner deploys. 1.0.0 is the first published release, so no earlier image exists |

D7.09 recorded byte-identical jars from two copies of the working
tree. Comparing with the jars of CI showed that the Control Plane jar
of those copies differed in one entry: the pom.xml inside the embedded
common jar had mode 755, because files copied from the Windows drive
are executable, while a git checkout gives 644. A git clone built here
gives the four jars of CI run #240 byte for byte; README and ADR-239
now name git checkouts as the condition.

The editor reported nine unchecked-conversion warnings in
OperationalStateSamplerTest, from a raw RowMapper matcher. A typed
matcher removes them: javac with -Xlint:all reports 6 warnings for the
class before and 0 after, and no module has another unchecked, raw
type or deprecation warning.

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11099 |
| Passed during clean verify | 11014 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 373 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6796, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit and shutdown | 118/118 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, delivery, fault, concurrency and CLI checks on two CPUs | verify-concurrency.sh 3 x 105/105, verify-release.sh 112/112, verify-delivery.sh 42/42 with the pulled release stack 115/115, verify-faults.sh 74/74 and verify-cli.sh 55/55, with the jars rebuilt from this tree |
| Maven clean verify duration | 7 min 50 s |


## D7.11 - Documentation, Demo and Portfolio Evidence

D7.10 was merged through pull request #81: feature push run #243
(52337342026), pull request run #244 (52342842750) and main run #245
(52348436821) on the merge d455524, all passed.

After the approval of the first publication, the delivery workflow ran
on main at d455524 (run 52353105227). The candidate job took the jars
of run #245, scanned the three images (gates passed: no secret, no
fixable CRITICAL apart from the Spring advisories reviewed in ADR-237)
and published them:

| Image | Digest |
|---|---|
| ghcr.io/goutham-n-17/cloudforge-control-plane:sha-d455524a0ea18a4854536a6c92ea912d601c5536 | sha256:d65ea3c857150b05a33de71da949834f29a3eb89c18242edd32f49a33a709f04 |
| ghcr.io/goutham-n-17/cloudforge-gateway:sha-d455524a0ea18a4854536a6c92ea912d601c5536 | sha256:2c479c28ce5566f8e56a25e7ec21a9a81bc3b26da9198b7dd3924f60b32f3586 |
| ghcr.io/goutham-n-17/cloudforge-message-broker:sha-d455524a0ea18a4854536a6c92ea912d601c5536 | sha256:204c8bf97b33bef6f210b58cf2d5d927ec0cdc1cda8a2201fcd5842809a3a229 |

The smoke job on a fresh runner then failed, twice, with 113 of 115
checks: "other containers unchanged" and "other volumes unchanged"
each counted 1. Reproduced on a fresh Docker engine inside a temporary
container (110 of 112 in build mode, nothing left inside afterwards):
with no container and no volume before the run, the saved list is
empty, echo prints it as one blank line, and comm counts that line as
a change. CI and development machines always have other containers,
which hid it. The same comparison was in six scripts (verify-release,
verify-delivery, verify-faults, verify-concurrency, verify-cli and
benchmark-release); blank lines are now removed from the saved list
before the comparison. The fresh-engine run after the fix: 112 passed, 0 failed, on an engine with no image, container or volume before the run and none left after it;
the candidate smoke runs on a fresh runner for every candidate and
keeps this covered. The candidates of d455524 stay in the registry,
never replaced, but are not verified; the next candidate is published
from the merge of this change.

D7.11 brings the documentation to the release candidate: what a
reviewer reads first, the architecture and schema as committed, the
API as it answers, how the stack is operated and recovered, a
demonstration that checks itself, and portfolio notes with measured
figures only. Besides the leftover comparison of six scripts
described above, no code, migration or workflow changes.

| Subtask | Evidence |
|---|---|
| D7.11.01 README | The introduction states the problem and what CloudForge does, and a start table points to the demo, the verified features, startup, troubleshooting and the design. New sections: Verified Features maps each feature to the tests and scripts that verify it; Quick Start builds and runs the demonstration; Troubleshooting lists twelve symptoms with their cause and remedy, each taken from a verified check, an error code of the API or a measurement. The baseline names the D7.10 gates and the 85 skipped tests by gate. Not in the release: VM provisioning, a web dashboard, multi-node high availability, automatic deployment, storage orchestration (RAID 1 stays an experiment) and TLS. The roadmap marks Day 07 work, the documentation table adds OPERATIONS, DEMO and PORTFOLIO, and the checkpoint sections are kept under a Development History heading that says they describe their day |
| D7.11.02 Architecture and ERD | ARCHITECTURE: the overview described Day 02 (NO_OP execution, no container operations). Now a system diagram of the Control Plane, Agents, gateway, broker, PostgreSQL and the managed instance; tables of the main flows, transaction boundaries and failure semantics, each checked against the code (DeploymentTransaction, DeploymentOperationTransaction, NodeRegistrationService, WorkloadCommandCompletion, WorkloadRuntime) and verify-faults.sh; persistence, schedulers, security boundaries, scope, limitations and baseline updated. DATABASE_DESIGN: the overview stood at V7 with 17 tables. Read from the PostgreSQL catalogs of the migrated test database: 18 tables, 195 columns, 165 constraints (18 primary keys, 18 foreign keys, 21 unique, 108 checks) and 67 indexes, the counts the document now states; the ERD now shows all 18 foreign keys, including the storage pool and allocations, and why audit events have none |
| D7.11.03 API and operations | API_CONTRACTS: 25 endpoints in 13 controllers listed with their authentication, and 22 exchanges captured from a running release stack: success, 401, 403, 404 ROUTE_NOT_FOUND, 409 NO_SUITABLE_NODE and 429 with Retry-After; tokens and passwords replaced by placeholders. OPERATIONS (new): configuration, changing tokens, health, failures and recovery with the D7.06 measurements, backup and restore with its limits, safe cleanup that never removes other containers, logs and audit; every statement checked against the scripts that verify it |
| D7.11.04 Demo | scripts/demo-release.sh runs the release on one host in eight narrated steps: stack start, enrollment, two deployments with status and limits, round robin through the gateway, a burst above the rate limit, failover after a stop, broker publish, commit, restart and resume, and cleanup. Each step states what it expects and the run exits with 1 on a miss. Three runs: 23/23 each, 93 s to 100 s, stack healthy after 25 s to 28 s, burst 111 to 113 forwarded and 187 to 189 refused with 429, failover within 2 s; on two CPUs: 23/23 in the harness run and again in a timed run of 91 s, stack healthy after 25 s, 117 forwarded and 183 refused with 429, failover within 2 s. A video was not recorded: the scripted demonstration is reproducible and checks itself, while a recording would only show one run (docs/DEMO.md) |
| D7.11.05 Portfolio | docs/PORTFOLIO.md: eight resume bullets and an interview explanation, each figure taken from BENCHMARKS, the gates or the demo runs, and the trade-offs. The repository is private; the release link is added with v1.0.0 in D7.12. Secrets review of the changed files: the eight documents and the demonstration script were read for secrets: tokens, credentials and passwords in the captured exchanges are placeholders, and there is no e-mail address or private address; the repository scan of 905 text files finds no key or token and no sensitive file, and the 4 quoted secret-like values outside tests are the ones main already has |

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11099 |
| Passed during clean verify | 11014 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 373 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 307, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6796, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit and shutdown | 118/118 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, delivery, fault, concurrency, CLI checks and the demonstration on two CPUs | verify-concurrency.sh 3 x 105/105, verify-release.sh 112/112, verify-delivery.sh 42/42 with the release stack 115/115, verify-faults.sh 74/74, verify-cli.sh 55/55 and demo-release.sh 23/23, with the jars rebuilt from this tree |
| Maven clean verify duration | 5 min 32 s |

## D7.12 - Release Sign-off, Tag and Final Handoff

D7.11 was merged through pull request #82: feature push run #246
(52376233137), pull request run #247 (52380955290) and main run #248
(52386144747) on the merge 1c9c53c, all passed. The delivery workflow
then ran on main at 1c9c53c (run 52391165488) with the jars of run
#248. The candidate smoke on a fresh runner passed, 115 of 115 checks,
including other containers and volumes unchanged at 0, which failed on
the first candidate before the fix of D7.11:

| Image | Digest |
|---|---|
| ghcr.io/goutham-n-17/cloudforge-control-plane:sha-1c9c53c92a6beff24b26c457f5e8d190c30506b3 | sha256:82fc9e046ab519bb480055222803b5621053eced014b894c373f0ff76b909eaf |
| ghcr.io/goutham-n-17/cloudforge-gateway:sha-1c9c53c92a6beff24b26c457f5e8d190c30506b3 | sha256:7637c42e276ecf708d59316eed4167d1a1776c63b731c96546fb0a27852d76fb |
| ghcr.io/goutham-n-17/cloudforge-message-broker:sha-1c9c53c92a6beff24b26c457f5e8d190c30506b3 | sha256:b8c6078edc3991a989db67e46796c1ff79c4f15819d1789ec056a9962f10cbf2 |

The image scans matched the first publication: 77 findings in the
Ubuntu packages of each image, none HIGH or CRITICAL, and 8 in the
Control Plane jar, the Spring advisories reviewed in ADR-237.

The release is version 1.0.0, and the tag job accepts v1.0.0 only on
a commit whose poms say 1.0.0. Raising the six poms reproduced a
release blocker (ADR-235 policy): with the new assertions and the old
code, HealthControllerTest failed twice and NodeAgentApplicationTest
once, each "expected 1.0.0 but was 0.1.0-SNAPSHOT". The health
endpoint and the Agent registration reported literals. The Control
Plane now reports the version of META-INF/build-info.properties, which
the Spring Boot Maven plugin writes, and the Agent the version Maven
filters into agent-version.properties (ADR-240); a build outside Maven
reports "unknown". With the fix the 31 targeted tests passed, and the
built files say 1.0.0. Six older scripts and the README commands named
the 0.1.0-SNAPSHOT jars; the scripts find the jars by pattern and the
commands name 1.0.0. verify-release.sh compares the version of the
health endpoint and the registered Agent version with the version of
the checked-out pom.xml.

| Subtask | Evidence |
|---|---|
| D7.12.01 Pre-commit sign-off | Implementation, regression, E2E, benchmark and documentation complete through D7.11; the version blocker above reproduced, fixed and covered: HealthControllerTest compares the reported version with the Maven version, HealthControllerVersionTest (3) covers the build information and its absence, AgentVersionTest (6) the filtered resource, an unfiltered or missing one and a read failure, and NodeAgentApplicationTest the registered version. Exclusions stay those of the README (not in the release) and the 85 tests skipped in clean verify, each run by its own gate. Staged change reviewed: 28 files (4 production, 6 poms, 4 tests, 7 scripts, 7 documents), no whitespace error, 0 secrets |
| D7.12.02 GitHub Flow | Conventional commit on feature/release-sign-off; feature push, pull request and main CI recorded in the pull request; merged only green |
| D7.12.03 Clean-checkout gate | A clone of the repository checked out at the merge 02c6f37210dc02109838af99679fd13bf0c477a3 in a new workspace: clean tree, poms at 1.0.0; the documented ./mvnw -B clean package -DskipTests built in 18 s, and the four jars are byte-identical to jar-checksums.txt of main run #251; demo-release.sh 23/23 (stack healthy after 29 s) and verify-release.sh 114/114 including both version checks; the tree clean afterwards. Release manifest: candidate run #3 (52419705780) on 02c6f37 took the jars of run #251, compared by checksum, and published the images below with version label 1.0.0 and revision 02c6f37; its smoke on a fresh runner, pulled by digest: 117/117, other containers and volumes unchanged |
| D7.12.04 Tag approval | v1.0.0 absent locally and on the remote before; no tag existed. Approved commit 02c6f37 (main, version 1.0.0). Annotated tag v1.0.0, tag object 6776a1cd6679c51382dd476e4e25591e508988ee, pushed without changing any other ref. Release run #4 (52421325870): Tag Release Images copied the three candidate digests to the tag 1.0.0 without a rebuild |
| D7.12.05 Release validation | Verify Release Images of run #4 pulled the 1.0.0 images by digest on a fresh runner: jar checksums OK, version label 1.0.0 and revision 02c6f37 on each, Control Plane and Agent report 1.0.0, release stack checks 117/117, other containers and volumes unchanged. Release published: https://github.com/Goutham-N-17/CloudForge/releases/tag/v1.0.0 with node-agent-1.0.0.jar (sha256 b16cec5c4eb407ee6de8bdc6d1a55cf9644b90b3461e18aed809250fdd314b06, the CI build) and SHA256SUMS of the four jars; the notes name the commit, tag, pull request, runs, image digests, results and limitations. Image scans as before: 77 findings in the Ubuntu packages of each image, none HIGH or CRITICAL; 8 in the Control Plane jar (ADR-237) |
| D7.12.06 Final handoff | Day 07 handoff at the top of DAILY_HANDOFF.md: release, main and tag SHAs, pull requests and CI runs, test counts, E2E, benchmark results, jar and image digests, reproduction steps and known risks; README status and the release link of PORTFOLIO.md updated. The handoff is merged after the tag through its own pull request, so its merge commit is recorded in that pull request and not in the tagged commit |

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11109 |
| Passed during clean verify | 11024 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 375 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning tests, 10 runs on one CPU | 10 x 311, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6802, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit, version and shutdown | 120/120 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, delivery, fault, concurrency, CLI checks and the demonstration on two CPUs | verify-concurrency.sh 3 x 105/105, verify-release.sh 114/114 including the two version checks, verify-delivery.sh 42/42 with the release stack 117/117, verify-faults.sh 74/74, verify-cli.sh 55/55 and demo-release.sh 23/23, with the jars rebuilt from this tree |
| Maven clean verify duration | 6 min 21 s |

The packaged Control Plane checks first reported one failure: the new
check read the build information from BOOT-INF/classes in the jar,
where Spring Boot does not put it (it is META-INF/build-info.properties
at the root of the jar), while the endpoint answered 1.0.0. With the
path of the check corrected, the stage was run again on the same
build.

### Release record

D7.12 was merged through pull request #83: feature push run #249
(52407920807), pull request run #250 (52411801716) and main run #251
(52415683561) on the merge 02c6f37, all passed. The release is that
commit, tagged v1.0.0.

| Image | Digest |
|---|---|
| ghcr.io/goutham-n-17/cloudforge-control-plane:1.0.0 | sha256:4f63f7eefefd22617def87dbcae089082b5815635e82d96abdd145562d164479 |
| ghcr.io/goutham-n-17/cloudforge-gateway:1.0.0 | sha256:50fc6625bb3b855059fe439ce35d5252a5a970163fb8deff1b8bef00105b5d6e |
| ghcr.io/goutham-n-17/cloudforge-message-broker:1.0.0 | sha256:0991d472cc3e8d68f56d8c1e1d672df280cdcf5d82c7018d8401b1bef174685f |

| Jar of main run #251 | SHA-256 |
|---|---|
| control-plane-1.0.0.jar | 3cb35e54d4d0de66c0d8931546e44bd374f676fee874ebd66623e1c36e099293 |
| gateway-1.0.0.jar | c306aeaa1e95bb0a7e7231d3b2cab09fa4f7de414190168065b94dd5a74cd4ed |
| message-broker-1.0.0.jar | 34a4f2ea8c8e1b51f871d5b3162b11dcc27836b395c4a56a7781a88214e3b150 |
| node-agent-1.0.0.jar | b16cec5c4eb407ee6de8bdc6d1a55cf9644b90b3461e18aed809250fdd314b06 |

To reproduce: clone the repository, git checkout v1.0.0, run
./mvnw -B clean package -DskipTests with the default umask 022, and
compare the jars with SHA256SUMS of the release; then run
scripts/demo-release.sh and scripts/verify-release.sh.

# Day 08 - Web Dashboard

**Started:** 2026-12-29

**Baseline commit:** 55f40ea6a67824d6fe3e178097652eedd58138ee (main
after the v1.0.0 handoff)

The design was approved on 2026-12-29: a React and TypeScript
dashboard built with Vite in frontend/, read-only list endpoints in
the Control Plane, the operator token held in page memory only, an
nginx container that serves the pages and forwards /api on the
loopback address, unit tests with Vitest and React Testing Library,
end-to-end tests with Playwright against the real stack, a CI job and
an image published like the others, released as 1.1.0. The look
follows the two references given with the approval: a console with a
dark side navigation, counters, health, charts and tables, and an
application page with tabs and an activity feed. It uses the
open-source Cloudscape components (Apache-2.0) and carries only the
CloudForge name. The version stays 1.0.0 on main until the release
task, so the documented 1.0.0 commands stay true meanwhile.

| Task | Status |
|---|---|
| D8.01 Dashboard read API | Completed |
| D8.02 Frontend scaffold and CI job | Completed |
| D8.03 Application shell and sign-in | Completed |
| D8.04 Dashboard page | Completed |
| D8.05 Node pages | Completed |
| D8.06 Deployment list and application page | Completed |
| D8.07 Databases, tokens and audit | Completed |
| D8.08 Dashboard image and release stack | Completed |
| D8.09 Browser end-to-end tests | Completed |
| D8.10 Delivery, documentation and release 1.1.0 | Completed; v1.1.0 released |

## D8.01 - Dashboard Read API

Added seven read endpoints for the operator token (ADR-241,
API_CONTRACTS.md D8.01): the node list and detail of ADR-055, the
stored metrics of a node, the deployment list, the activity of a
deployment, the project list and an overview with counts, capacity,
commands per day and alerts. No migration, no change of an existing
answer. The tests that asserted the node queries were not exposed now
assert that they refuse every caller without the operator token.

The first run of the overview found a defect of my rule, not of the
platform: a deployment whose start had just succeeded was reported as
an alert, because only a status report or an inventory of the Agent
sets the observed state (D3), and a command result does not. A
succeeded start or restart now has two minutes for its first report;
the Agent reports every 15 seconds by default.

| Subtask | Evidence |
|---|---|
| D8.01.01 Data inventory | Each panel of the approved look mapped to stored data: nodes and node_metrics (one sample a minute, kept 7 days), workloads and resource_reservations, commands and command_attempts, releases, workload_events, projects and managed_databases; indexes exist for metrics by node and time, commands and events by workload; commands per day scan the window without an index of their own (ADR-241) |
| D8.01.02 Endpoints | NodeQueryController (list, detail, metrics), DeploymentController list and activity, ProjectController, OverviewController; plain SQL in read-only transactions; keyset paging with one more row read |
| D8.01.03 Access | The seven paths added to the operator interceptor; the endpoint inventory test now counts 17 operator paths and still requires exactly one token kind per path; no token, a wrong token, a node credential and Basic credentials answer 401 on each new path |
| D8.01.04 Validation and errors | Every parameter range answers 400 VALIDATION_FAILED naming the rule; wrong types 400 INVALID_REQUEST; unknown node or deployment 404 RESOURCE_NOT_FOUND; NodeQueryException now has HTTP mappings |
| D8.01.05 Tests | DashboardReadApiIntegrationTest, 16 tests on PostgreSQL: access, node list, detail and filters, metric windows and the newest samples kept on a cut, deployment pages, activity order and error codes, project counts, overview counts, capacity, daily commands, alert kinds, order and the report grace. Mutations: 5/5. AgentControllerTest and NodeRegistrationApiIntegrationTest assert the refusal without the operator token |
| D8.01.06 Documentation | API_CONTRACTS.md D8.01, ARCHITECTURE.md D8.01, ADR-241, README status |

| Mutation of the code, on a copy | Failing test |
|---|---|
| /api/v1/overview removed from the operator paths | shouldRefuseEveryReadEndpointWithoutOperatorToken and the endpoint inventory test |
| The grace for a succeeded start removed | shouldWaitForTheFirstReportAfterASuccessfulStart |
| Active commands no longer excluded from the alerts | shouldNotAlertForAStartThatIsStillActive |
| Deployment list oldest first | shouldListDeploymentsNewestFirstInPages |
| Metric samples left newest first | shouldReturnNodeMetricsOfTheWindowOldestFirst |

| Verification | Result |
|---|---:|
| Maven clean verify tests | 11125 |
| Passed during clean verify | 11040 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 376 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning, deployment API, audit and monitoring tests, 10 runs on one CPU | 10 x 311, 0 failures |
| Dashboard, node query, node registration, Agent controller and deployment API tests, 10 runs on one CPU | 10 x 241, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6802, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit, version and shutdown | 120/120 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, delivery, fault, concurrency, CLI checks and the demonstration on two CPUs | verify-concurrency.sh 3 x 105/105, verify-release.sh 114/114, verify-delivery.sh 42/42 with the release stack 117/117, verify-faults.sh 74/74, verify-cli.sh 55/55 and demo-release.sh 23/23, with the jars rebuilt from this tree; a first run, made while a repeated test run of its own PostgreSQL container ran beside it, failed only the check "other containers unchanged" of its third concurrency run, because that container was removed meanwhile; the whole run was repeated alone |
| Maven clean verify duration | 5 min 22 s |

## D8.02 - Frontend Scaffold and CI Job

Added the dashboard project in frontend/ (ADR-242): TypeScript 6,
React 19, Vite 8 and the Cloudscape components, every package pinned
to an exact version in package.json and package-lock.json. CI installs
from the lock file without install scripts and runs lint, the type
check, the unit tests and the production build in the same job, after
the Maven build and before the Trivy scans. The scans skip
node_modules: package-lock.json names every npm package and is
scanned.

| Subtask | Evidence |
|---|---|
| D8.02.01 Project | package.json with the scripts dev, build, typecheck, lint, test and preview; tsconfig.json strict with noUnusedLocals and noUnusedParameters; vite.config.ts serves 127.0.0.1:5173 and forwards /api to 127.0.0.1:8080; .gitignore for node_modules, dist and test output |
| D8.02.02 Exact versions | 5 dependencies and 16 development dependencies, each an exact version; package-lock.json holds 289 packages with their integrity hashes; npm ci --ignore-scripts on the frozen tree: exit 0 in 8 s |
| D8.02.03 Checks | ESLint with typescript-eslint and the React hooks rules, no warning allowed: 0 problems, 2 s; tsc --noEmit: 0 errors, 2 s; Vitest in jsdom: 2 files, 16 passed, 8 s; production build: CSS 851.68 kB (217.84 kB gzipped) and JavaScript 897.86 kB (249.66 kB gzipped), 3 s |
| D8.02.04 The checks can fail | An unused variable fails the lint (exit 1, no-unused-vars); a wrong type fails the type check (exit 2, TS2322) |
| D8.02.05 CI job | ci.yml: actions/setup-node pinned by commit (v7.2.0) with Node.js 26.15.1 and the npm cache of the lock file, then npm ci, lint, type check, test and build in frontend/; actionlint 0 findings |
| D8.02.06 Dependency scan | Trivy 0.77.0 on package-lock.json with the database of 2026-12-29 01:15 UTC: 0 vulnerabilities, development dependencies included; the CRITICAL gate with ignore-unfixed passes; the CI scans skip **/node_modules |
| D8.02.07 Documentation | ADR-242, ARCHITECTURE.md D8.02 and D8.03, README technology stack, repository structure, prerequisites, Web Dashboard and CI stages |

## D8.03 - Application Shell and Sign-In

Added the console frame and the sign-in. The page asks for the
operator token, checks it with GET /api/v1/overview?days=1, and keeps
it in React state only: it is sent in the Authorization header to the
same origin and written nowhere else, so a reload signs out. A 401 on
any later read ends the session and the sign-in page says why. The
frame has the product name and sign out at the top, the side
navigation and breadcrumbs; the first page shows the health of the
Control Plane, and D8.04 fills the dashboard.

The README still said that the Control Plane offers no list of nodes
or deployments; D8.01 added both, and the sentence is corrected.

| Subtask | Evidence |
|---|---|
| D8.03.01 Session | session.tsx: token and the reason of the last sign-out in React state; after sign-in localStorage and sessionStorage are empty, no cookie is set and the page text does not contain the token; the requested paths never contain it |
| D8.03.02 API client | client.ts: one fetch wrapper with cache no-store and credentials omit; error answers become ApiError with status, code and message; a failed connection is NETWORK_ERROR; useApiGet ends the session on 401 |
| D8.03.03 Sign-in | Empty input refused before any request; a refused token keeps the page with the reason; an unreachable Control Plane is named; only a token the Control Plane accepts is kept |
| D8.03.04 Shell | Top bar with CloudForge and Sign out, side navigation, breadcrumbs, a page for unknown paths; dark mode of the Cloudscape global styles |
| D8.03.05 Tests | App.test.tsx 10 tests and client.test.ts 6 tests against a fake fetch that answers like the Control Plane and records every request. Mutations: 5/5 |

| Mutation of the code, on a copy | Failing test |
|---|---|
| The token kept in sessionStorage | opens the dashboard with the operator token and stores it nowhere |
| A refused read no longer ends the session | signs out and says why when a later request is refused |
| The token also sent in the query of the path | four tests of the shell and the sign-in, which assert every requested path |
| Cookies sent with requests | sends the token only in the Authorization header |
| Sign-in keeps a token the Control Plane refused | keeps the sign-in page when the Control Plane refuses the token |

| Verification | Result |
|---|---:|
| Dashboard unit tests | 16/16 |
| Maven clean verify tests | 11125 |
| Passed during clean verify | 11040 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 376 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning, deployment API, audit and monitoring tests, 10 runs on one CPU | 10 x 311, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6802, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit, version and shutdown | 120/120 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, delivery, fault, concurrency, CLI checks and the demonstration on two CPUs | verify-concurrency.sh 3 x 105/105, verify-release.sh 114/114, verify-delivery.sh 42/42 with the release stack 117/117, verify-faults.sh 74/74, verify-cli.sh 55/55 and demo-release.sh 23/23, with the jars rebuilt from this tree |
| Maven clean verify duration | 5 min 32 s |

## D8.04 - Dashboard Page

The landing page of the console, after the approved reference: the
counters of the platform, the service health, the commands of each
day as stacked bars, the CPU use of each node as lines, the alerts
and the capacity reserved on each node. It reads GET /api/v1/overview
and the metrics of up to five nodes, and reads again every minute,
the interval of the node samples, or on Refresh.

| Subtask | Evidence |
|---|---|
| D8.04.01 Counters and health | Nodes ready of all, deployments running of all, projects, managed databases ready of all; the Control Plane status and version from GET /api/v1/health; nodes unreachable or suspect, deployments not running and failed databases, each None, a count or Unknown |
| D8.04.02 Commands per day | Stacked bars of start, stop, restart and no-op in this fixed order, for 7, 14 or 30 days; days without commands get 0, because the Control Plane leaves them out; the same data as a table on request |
| D8.04.03 CPU by node | One line per node, the first five nodes by name, for 1, 6 or 24 hours; latest, average and highest use as a table on request; with more nodes the chart says it shows the first five of all |
| D8.04.04 Alerts and capacity | Alerts with severity, kind in words, subject and since, most severe first; the count beyond the 50 shown is named; reservations against capacity as bars with cores and MiB or GiB |
| D8.04.05 Refresh and errors | Reads again every 60 seconds and on Refresh; a failed overview shows its message, the commands chart a retry; a refused metric read ends the session like any other |
| D8.04.06 Tests | format.test.ts 5, series.test.ts 6 and Dashboard.test.tsx 13 tests; 40/40 in all. Mutations: 5/5 |

| Mutation of the code, on a copy | Failing test |
|---|---|
| Days without commands left out of the series | gives every type a value for every day, in the fixed order of the legend |
| Percent of an empty whole not guarded | rounds a part of a whole and answers 0 for an empty whole |
| Alerts capped by the overview not mentioned | says how many alerts are not shown when the overview caps them |
| The default window 7 days instead of 14 | reads the overview of 14 days and the metrics of each node for the last hour |
| A refresh no longer reads again | reads everything again on refresh |

| Verification | Result |
|---|---:|
| Dashboard unit tests | 40/40 |
| Maven clean verify tests | 11125 |
| Passed during clean verify | 11040 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 376 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning, deployment API, audit and monitoring tests, 10 runs on one CPU | 10 x 311, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6802, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit, version and shutdown | 120/120 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, delivery, fault, concurrency, CLI checks and the demonstration on two CPUs | verify-concurrency.sh 3 x 105/105, verify-release.sh 114/114, verify-delivery.sh 42/42 with the release stack 117/117, verify-faults.sh 74/74, verify-cli.sh 55/55 and demo-release.sh 23/23, with the jars rebuilt from this tree |
| Maven clean verify duration | 5 min 23 s |

## D8.05 - Node Pages

Added the node list and the node page. The list reads GET
/api/v1/nodes a page of 20 at a time, with a status filter; the page
and the filter stay in the address, so a link or a reload shows the
same view. The node page shows the details of GET /api/v1/nodes/{id}
and the CPU and memory samples of 1, 6 or 24 hours. Nodes is a section
of the side navigation, and the capacity table and the node alerts of
the dashboard link to the node.

| Subtask | Evidence |
|---|---|
| D8.05.01 Node list | Name, status with its icon and word, CPU use, memory used of capacity, heartbeat; 20 nodes a page with the total; the status filter, by default every status but removed; page and status in the address |
| D8.05.02 Node page | Status, takes deployments, waits for reconciliation, hostname, platform, operating system, CPU, memory, disk, Agent version, last heartbeat, status since and registration; a CPU chart from 0 to 100 percent and a memory chart from 0 to the capacity |
| D8.05.03 Not found | An unknown node (404) and a malformed ID (400) both show that the node does not exist, with a link back to the list |
| D8.05.04 Navigation | Nodes in the side navigation, marked on the list and on every node page; the capacity table and node alerts of the dashboard link to the node page |
| D8.05.05 Tests | Nodes.test.tsx 12 tests; 52/52 in all. Mutations: 5/5 |

| Mutation of the code, on a copy | Failing test |
|---|---|
| The status filter not sent | reads the nodes of one status when the operator filters |
| A malformed node ID not treated as not found | treats a malformed node ID as not found |
| The notice of a cut window removed | says when the window has more samples than shown |
| The next page off by one | reads the next page |
| A node linked by its name | opens a node from the list |

| Verification | Result |
|---|---:|
| Dashboard unit tests | 52/52 |
| Maven clean verify tests | 11125 |
| Passed during clean verify | 11040 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 376 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning, deployment API, audit and monitoring tests, 10 runs on one CPU | 10 x 311, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6802, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit, version and shutdown | 120/120 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, delivery, fault, concurrency, CLI checks and the demonstration on two CPUs | verify-concurrency.sh 3 x 105/105, verify-release.sh 114/114, verify-delivery.sh 42/42 with the release stack 117/117, verify-faults.sh 74/74, verify-cli.sh 55/55 and demo-release.sh 23/23, with the jars rebuilt from this tree |
| Maven clean verify duration | 5 min 38 s |

## D8.06 - Deployment List and Application Page

Added the deployment list, the form for a new deployment and the
application page after the second reference: tabs Overview,
Resources, Deploy, Metrics, Activity and Settings, a formation, and
the latest activity as a feed. The status of a deployment is derived
from its desired state, its last operation and the state the Agent
last reported, so a start that succeeded shows Starting until the
next report (ADR-241).

Every change sends an Idempotency-Key: one key per intended change,
kept for a retry of the same content after a failure or a lost
answer, and a new key when the content changes, so a retry is never a
second deployment, stop or restart.

| Subtask | Evidence |
|---|---|
| D8.06.01 Deployment list | Application, project, derived status, release, image, port and creation, newest first; a project filter from GET /api/v1/projects; pages by the key of the last entry, the keys of the pages seen kept for going back; the project in the address |
| D8.06.02 New deployment | Project, application, image, CPU, memory and both ports or none, checked against the rules of the Control Plane before anything is sent: names of 1 to 63 lowercase letters, digits and inner hyphens, 10 to 1024000 millicores, 6 to 16777216 MiB, ports 1 to 65535; the refusal of the Control Plane is shown with its code |
| D8.06.03 Application page | Overview with the application, the formation and the latest activity; Resources with the reservation against the capacity of the node; Deploy for a new release of the same application, which runs beside the current one; Metrics of the node, named as such, since the Agents report per node; Activity with the 100 newest entries; Settings with stop and restart after confirmation and the identifiers |
| D8.06.04 Derived status | Running, Starting, Restarting, Stopping, Stopped, Failed, Stop failed, Exited and Not running, each with an icon and a word |
| D8.06.05 Idempotency keys | Random version 4 UUIDs from getRandomValues; the same key for a retry of the same content or operation, a new one after a change or a success |
| D8.06.06 Tests | deployment.test.ts 11, Deployments.test.tsx 9 and DeploymentDetail.test.tsx 10 tests; 82/82 in all. Mutations: 6/6 |

| Mutation of the code, on a copy | Failing test |
|---|---|
| A new key for every submission | shows the refusal of the Control Plane and retries the same content with the same key |
| The key kept when the content changes | uses a new key when the content changes after a refusal |
| A new key for the retry of an operation | shows why the Control Plane refused a restart and keeps the key for a retry |
| An active restart shown as starting | is starting or restarting while its command is active |
| The host port not checked | sends both ports or neither |
| The Idempotency-Key header not sent | deploys with an idempotency key and opens the new deployment |

| Verification | Result |
|---|---:|
| Dashboard unit tests | 82/82 |
| Maven clean verify tests | 11125 |
| Passed during clean verify | 11040 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 376 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning, deployment API, audit and monitoring tests, 10 runs on one CPU | 10 x 311, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6802, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit, version and shutdown | 120/120 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, delivery, fault, concurrency, CLI checks and the demonstration on two CPUs | verify-concurrency.sh 3 x 105/105, verify-release.sh 114/114, verify-delivery.sh 42/42 with the release stack 117/117, verify-faults.sh 74/74, verify-cli.sh 55/55 and demo-release.sh 23/23, with the jars rebuilt from this tree |
| Maven clean verify duration | 5 min 23 s |

## D8.07 - Projects, Databases, Tokens and Audit

Added the remaining pages of the console. Projects lists every project
with what it holds. The access page of a project issues, lists and
revokes its tokens; a new token is shown once, with a copy button,
and kept nowhere. Databases shows the storage pool and the managed
databases of a project, which can be created and, after the name is
typed, deleted. Audit lists the events of tokens and databases.

These pages call the project endpoints of ADR-219, which accept the
operator token as well as a project token, so the Control Plane needs
no change. Lists that page by key share one hook, which
the deployment list now uses too.

| Subtask | Evidence |
|---|---|
| D8.07.01 Projects | Name, applications, deployments running of all, databases, links to the deployments, databases and access of the project, creation; 100 a page by key |
| D8.07.02 Access tokens | GET, POST and DELETE /api/v1/projects/{project}/tokens; lifetime 1 to 365 days checked before sending; the issued token in a dialog with a copy button, gone when the dialog closes; revoke after confirmation |
| D8.07.03 Databases | Storage pool reserved and used against capacity, databases using more than reserved named; databases of the project chosen in the address, without deleted ones; create with a name and whole MiB from 32 MiB to 10 GiB, sent in bytes with an Idempotency-Key; delete only after the name is typed |
| D8.07.04 Audit | Action, outcome, project, actor, reason and request ID, newest first, by project; 50 a page by key |
| D8.07.05 Application page | Access is a tab, and Resources lists the databases of the project; a failed database alert opens the databases of its project |
| D8.07.06 Navigation | Dashboard, Projects, Deployments, Nodes and Databases, then Audit |
| D8.07.07 Tests | Platform.test.tsx 14 tests; 96/96 in all. Mutations: 5/5 |

| Mutation of the code, on a copy | Failing test |
|---|---|
| Storage sent in MiB instead of bytes | creates a database with an idempotency key and whole MiB |
| Delete enabled before the name is typed | deletes a database only after its name is typed |
| Deleted databases listed | shows the storage pool and the databases of the first project, without deleted ones |
| Token lifetimes up to 3650 days | checks the lifetime of a token |
| Storage above 10 GiB accepted | checks the name and storage of a new database |

| Verification | Result |
|---|---:|
| Dashboard unit tests | 96/96 |
| Maven clean verify tests | 11125 |
| Passed during clean verify | 11040 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 376 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning, deployment API, audit and monitoring tests, 10 runs on one CPU | 10 x 311, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6802, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit, version and shutdown | 120/120 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, delivery, fault, concurrency, CLI checks and the demonstration on two CPUs | verify-concurrency.sh 3 x 105/105, verify-release.sh 114/114, verify-delivery.sh 42/42 with the release stack 117/117, verify-faults.sh 74/74, verify-cli.sh 55/55 and demo-release.sh 23/23, with the jars rebuilt from this tree |
| Maven clean verify duration | 5 min 38 s |

## D8.08 - Dashboard Image and Release Stack

Added the dashboard to the release stack (ADR-243). An image
cloudforge-dashboard serves the files built by CI with an
unprivileged nginx pinned by digest and forwards /api/ to the Control
Plane, so the pages and the API share one origin and the Control
Plane is unchanged. It runs under the Compose profile dashboard on
127.0.0.1:8070 with a read-only root file system and no
capabilities. CI uploads the built files with their checksums; the
delivery workflow checks them, then builds, scans, publishes, tags
and tests the image with the three others.

| Subtask | Evidence |
|---|---|
| D8.08.01 Image | frontend/Dockerfile: nginxinc/nginx-unprivileged 1.30.6-alpine by digest with nginx 1.30.9 from nginx.org, since the nginx of the base image has four CRITICAL findings fixed in 1.30.7, and the Alpine updates; user 101:101, a health check on /healthz, the OCI labels of the other images; .dockerignore sends dist/ and nginx/ only |
| D8.08.02 nginx | The content security policy of the own origin only, nosniff, DENY framing, no referrer, same-origin opener and a permissions policy on every answer; hashed files cached a year and compressed; index.html with no-cache for every other path; API answers not compressed; 404 for /api/v1/agents, /api/v1/gateway and /api/v1/monitoring in every spelling |
| D8.08.03 Compose | Profile dashboard on host networking at 127.0.0.1:CLOUDFORGE_DASHBOARD_PORT (8070), read-only, tmpfs for the generated configuration and temporary files, all capabilities dropped, no-new-privileges, restart on failure |
| D8.08.04 Delivery | ci.yml uploads frontend/dist with dashboard-checksums.txt as cloudforge-dashboard; release-images.sh jars downloads and checks it and refuses a changed or an added file; build, publish, tag and smoke handle four images; cd.yml scans the dashboard image and lists its findings |
| D8.08.05 Release checks | verify-release.sh section 10: the image, the pages, the headers, the proxy, the refused paths, the loopback listener, and the dashboard while the Control Plane is stopped; 163/163 checks in all |
| D8.08.06 Delivery checks | verify-delivery.sh: four images through the registry steps and the checksum check of the downloaded jars and dashboard; 54/54 checks in all |
| D8.08.07 Fault check race | verify-faults.sh failed once on two CPUs: commands complete after the Control Plane restart, 409 NODE_NOT_ELIGIBLE. The wait for the node took a heartbeat from before the kill as fresh, which can pass the suspect timeout of 30 s before the Agent sends the next one. Reproduced with the Agent paused for 45 s across the restart: the old script fails the same check, 73/74; the wait now needs a heartbeat after the kill and passes, 74/74 |

| Refusal checked by the scripts | Check |
|---|---|
| A dashboard file changed after the build | dashboard file changed after the build refused |
| A file added to the dashboard after the build | dashboard file added after the build refused |
| Agent and gateway paths through the dashboard, encoded, doubled slash and dot segments | Agent and gateway path ... through the dashboard: 404 |
| Metrics through the dashboard with the monitoring token | 404, while the Control Plane answers 200 directly |
| Overview through the dashboard without a token | 401 |

| Verification | Result |
|---|---:|
| Dashboard unit tests | 96/96 |
| Maven clean verify tests | 11125 |
| Passed during clean verify | 11040 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 376 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning, deployment API, audit and monitoring tests, 10 runs on one CPU | 10 x 311, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6802, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit, version and shutdown | 120/120 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, delivery, fault, concurrency, CLI checks and the demonstration on two CPUs, with the dashboard | verify-concurrency.sh 3 x 105/105, verify-release.sh 163/163, verify-delivery.sh 54/54 with the release stack 167/167, verify-faults.sh 74/74, verify-cli.sh 55/55 and demo-release.sh 23/23, with the jars and the dashboard rebuilt from this tree; the dashboard image scanned: 0 vulnerabilities |
| Maven clean verify duration | 6 min 2 s |

## D8.09 - Browser End-to-End Tests

Added browser tests of the dashboard (ADR-244). Eight Playwright tests
in frontend/e2e run in Chromium against the release stack that
scripts/verify-release.sh starts, with the dashboard image, the
enrolled node, the deployment and the managed database that the script
creates. They run inside the Playwright image pinned by digest, in
section 10b of verify-release.sh, so CI and the delivery workflow run
them wherever they verify the release stack.

| Subtask | Evidence |
|---|---|
| D8.09.01 Tests | frontend/e2e/dashboard.spec.ts: a wrong token refused; sign-in and the dashboard with the enrolled node; the token in the memory of the page only (no local or session storage, no cookie, signed out after a reload); the node list and the node page; the application page and each of its tabs; the project and the audit events of its database; sign-in on the address of a page; an unknown address, the dashboard again and sign-out |
| D8.09.02 Browser checks | Every test fails on a content security policy violation, an error of the page or an error on the console; only the refusal of the wrong token is an expected console error |
| D8.09.03 Configuration | playwright.config.ts: Chromium at 1440 x 900, one worker, no retry, forbidOnly, 60 s a test, 15 s an expectation; the address, the node and the token only from the environment; tsconfig.e2e.json type-checks the tests with the Node types; Vitest leaves e2e/ out |
| D8.09.04 Dependencies | @playwright/test 1.66.1 and @types/node 26.6.12, exact versions; the lock holds 294 packages; playwright and playwright-core are Apache-2.0 |
| D8.09.05 Release check | verify-release.sh section 10b: mcr.microsoft.com/playwright:v1.66.1-noble by digest, as the user running the script, without capabilities, on the host network; the token in a file of the work directory with mode 600, never on a command line, removed afterwards; checks the exit code, 8 passed, none failed, flaky or skipped, 7 screenshots and no token in the output; the version of @playwright/test must equal that of the image. The first run against the stack failed with EACCES on rmdir /output: Playwright empties its output directory by removing it, which the container user cannot do to a mount point, so the tests write to results/ inside the mount |
| D8.09.06 Workflows | ci.yml keeps the screenshots as the artifact cloudforge-dashboard-browser for 7 days, also after a failure; the smoke jobs of cd.yml set up Node.js 26 and install the browser tests before verify-release.sh |

| Verification | Result |
|---|---:|
| Dashboard browser tests against the release stack on two CPUs | 8/8, each 0.5 to 2.2 s, 7 screenshots |
| Dashboard unit tests | 96/96 |
| Maven clean verify tests | 11125 |
| Passed during clean verify | 11040 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 376 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning, deployment API, audit and monitoring tests, 10 runs on one CPU | 10 x 311, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6802, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit, version and shutdown | 120/120 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, delivery, fault, concurrency, CLI checks and the demonstration on two CPUs, with the dashboard in a browser | verify-concurrency.sh 3 x 105/105, verify-release.sh 168/168 with the 8 browser tests, verify-delivery.sh 54/54 with the release stack 172/172, verify-faults.sh 74/74, verify-cli.sh 55/55 and demo-release.sh 23/23, with the jars and the dashboard rebuilt from this tree; the dashboard image scanned: 0 vulnerabilities |
| Maven clean verify duration | 5 min 29 s |

## D8.10 - Delivery, Documentation and Release 1.1.0

Prepared release 1.1.0 with the dashboard. The version is 1.1.0 in
Maven, the dashboard package and the Compose defaults. The dashboard
loads each page when it is first opened, so the sign-in page loads
548.57 kB (157.91 kB gzipped, in four files) of scripts instead of the whole application of
1,275.17 kB (366.23 kB gzipped); React and the router are a file of their own that the
browser keeps while the pages change. The cost of the overview that
ADR-241 left to be measured is measured with up to 1 000 000 stored
commands (BENCHMARKS.md). The activity feed of the application page
separates the detail of an entry from its time, which the screenshots
of D8.09 showed run together.

| Subtask | Evidence |
|---|---|
| D8.10.01 Version | 1.1.0 in the six pom files, frontend/package.json and its lock, the Compose defaults and .env.example, OPERATIONS.md and the commands of the README and API_CONTRACTS.md; the jars are named 1.1.0 and the health endpoint reports 1.1.0 |
| D8.10.02 Pages loaded on use | App.tsx imports each of the 11 pages when it is first opened, with a loading indicator meanwhile; vite.config.ts puts React, React DOM, React Router and the scheduler in the chunk react; the largest JavaScript file is Shell at 357.25 kB (98.20 kB gzipped) and the build reports no chunk above 500 kB |
| D8.10.03 Overview cost | Measured with 0, 100 000 and 1 000 000 stored commands, 30 requests each: p50 23.5, 52.8 and 203.9 ms at days=14 and 20.4, 98.3 and 500.9 ms at days=90, all 200; the commands per day and the failed-command alert scan the table as ADR-241 expected; indexes need migration V9 and are left for after 1.1.0 (BENCHMARKS.md D8.10) |
| D8.10.04 Activity feed | The detail and the time of an entry on one line, separated by a middle dot; ActivityFeed.test.tsx fails with the old layout and passes with the new one |
| D8.10.05 Documentation | README status and baseline, BENCHMARKS.md overview cost, ARCHITECTURE.md D8.10 |
| D8.10.06 Release | Tag v1.1.0 on the merge commit of this change after its main CI, the delivery workflow for the candidate and the tag, the GitHub release with the Agent jar and its checksum; recorded in the handoff after the release |

| Verification | Result |
|---|---:|
| Dashboard browser tests against the release stack on two CPUs | 8/8, each 0.8 to 2.2 s, 7 screenshots |
| Dashboard unit tests | 97/97 |
| Maven clean verify tests | 11125 |
| Passed during clean verify | 11040 |
| Skipped by design during clean verify | 85 |
| Failures and errors | 0 |
| Test suites | 376 |
| Separate distributed E2E run | 28/28 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |
| Separate managed database run | 27/27 |
| Provisioning, deployment API, audit and monitoring tests, 10 runs on one CPU | 10 x 311, 0 failures |
| Common, Agent, gateway and broker suites, five runs on two CPUs | 5 x 6802, 0 failures |
| Broker suite, 30 runs on one CPU | 30/30 |
| Gateway suite, 30 runs on one CPU | 30/30 |
| Packaged Control Plane with a managed instance, metrics, audit, version and shutdown | 120/120 |
| Packaged broker runtime checks | 125/125 |
| Packaged gateway metrics checks | 10/10 |
| Distributed E2E gate, further runs | 2 x 28/28 |
| Release, delivery, fault, concurrency, CLI checks and the demonstration on two CPUs, with the dashboard in a browser | verify-concurrency.sh 3 x 105/105, verify-release.sh 168/168 with the 8 browser tests, verify-delivery.sh 54/54 with the release stack 172/172, verify-faults.sh 74/74, verify-cli.sh 55/55 and demo-release.sh 23/23, with the 1.1.0 jars and the dashboard rebuilt from this tree; the dashboard image scanned: 0 vulnerabilities |
| Maven clean verify duration | 5 min 20 s |

### D8.10 Release Record

| Item | Evidence |
|---|---|
| Release commit | 0d1b504f5728dd67421125e6dd5e3e4b2ddd4d43, the merge of pull request #93 |
| CI of the release commit | Feature push #279, pull request #280 and main #281, all passed |
| Candidate | Delivery run #5 (52798615854): the four images built from the jars and the dashboard of CI run #281, scanned and published as sha-0d1b504f5728dd67421125e6dd5e3e4b2ddd4d43; on a fresh runner the release stack checks with the published images 172/172, with the 8 browser tests |
| Scans of the images | Control Plane, gateway and broker: 75 findings each in the Ubuntu packages, none HIGH or CRITICAL; the Control Plane jar has the 8 Spring advisories reviewed in ADR-237; dashboard: 0 vulnerabilities |
| Tag | v1.1.0, annotated, tag object 40ceae9b2bf247eacfd5907ff9196cfac128525d on the release commit |
| Release images | Delivery run #6 (52800211675): the tag 1.1.0 added to the candidate digests without a rebuild; on a fresh runner 172/172 again, with the 8 browser tests |
| Clean checkout | Fresh clone of the tag from GitHub: the four jars byte-identical to CI, demonstration 23/23, release stack checks 168/168 with the 8 browser tests, version 1.1.0 reported by the Control Plane and the Agent |
| GitHub release | https://github.com/Goutham-N-17/CloudForge/releases/tag/v1.1.0, with node-agent-1.1.0.jar and SHA256SUMS of the four jars of CI run #281 |
| Final handoff | Day 08 handoff at the top of DAILY_HANDOFF.md and the Day 08 report docs/CloudForge_Day_08_Report.pdf; README status, release scope and PORTFOLIO.md updated; D6.12 marked Completed, which it was since pull request #70. The handoff is merged after the tag through its own pull request |
