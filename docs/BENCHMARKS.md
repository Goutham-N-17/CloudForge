# CloudForge Performance Benchmarks

## Application Benchmarks

The first application benchmark measured the gateway in
D4.11; see "D4.11 - Gateway Performance and Distributed
Verification" below.

## Development Build Observations

Date: 2026-11-26

| Metric | Observed Result |
|---|---|
| Maven clean verify duration | 12.990 seconds |
| Automated test duration | 4.755 seconds |
| Automated tests passed | 3 |
| Initial executable JAR size | 25327331 bytes |

These are individual development observations and
must not be interpreted as throughput or latency benchmarks.

## Planned Benchmarks

- Node registration throughput.
- Heartbeat processing latency.
- Concurrent agent capacity.
- Scheduler decision latency.
- Command processing throughput.
- Database query performance.

## D1.07 - PostgreSQL Integration Baseline

Measurement date: 2026-11-27

### Environment

- Java: Microsoft JDK 21.0.13.1.
- Maven: 3.9.16.
- Spring Boot: 3.5.16.
- PostgreSQL: 17.12.
- Hibernate: 6.6.53.Final.
- HikariCP: 6.3.3.
- Flyway: 11.7.2.
- Database runtime: Docker Engine on Ubuntu WSL2.
- Application runtime: Native Windows JVM.

### Observed Build Measurements

| Operation | Duration |
|---|---:|
| Maven configuration validation | 0.640 seconds |
| Production and test compilation | 4.565 seconds |
| Packaging after UTC fix, tests skipped | 9.152 seconds |
| Full Maven clean verify | 16.237 seconds |

### Application Startup Measurements

| Configuration | Startup Time |
|---|---:|
| UTC supplied through JVM argument | 7.482 seconds |
| UTC configured in application code | 5.746 seconds |

### Automated Test Measurements

| Test Class | Tests Passed | Duration |
|---|---:|---:|
| DatabaseIntegrationTest | 5/5 | 7.512 seconds |
| HealthControllerTest | 3/3 | 1.112 seconds |

Total tests passed: 8/8.

Failures: 0.
Errors: 0.
Skipped: 0.

### Database Persistence Verification

- A temporary record was inserted into PostgreSQL.
- The database container was removed and recreated.
- The persistent volume was retained.
- The original record remained available.
- The temporary verification table was removed.

Result: PASS.

### Connection Pool Configuration

| Environment | Maximum Pool Size | Minimum Idle |
|---|---:|---:|
| Development | 10 | 2 |
| Testing | 5 | 1 |

Observed development JDBC connections: 3 idle connections
during one PostgreSQL activity inspection.

### Measurement Limitations

These are individual development-time observations,
not statistically rigorous performance benchmarks.

Startup times may vary due to JVM warm-up, operating
system activity, caching and available resources.

No performance improvement is attributed solely to
the timezone configuration change.

The following benchmarks remain pending:

- HTTP request throughput.
- API response latency (p50, p95, p99).
- Database query latency.
- Concurrent node heartbeat processing.
- Connection pool saturation.
- CPU and memory consumption under load.
- Scheduler throughput.
- Command processing latency.
- Failure recovery and failover timing.

## D1.08 - Core Persistence Verification Baseline

Measurement date: 2026-11-28.

### Local Build Measurements

| Measurement | Observed result |
|---|---:|
| Clean package with tests skipped | 10.470 seconds |
| Control Plane startup with repositories | 11.500 seconds |
| Repository discovery | 87 milliseconds |
| Complete Maven clean verify | 32.134 seconds |
| Executable JAR size | 54.88 MiB |

### Database Migration Measurements

| Database | Migration | Execution time |
|---|---|---:|
| cloudforge | V1 | 151 ms |
| cloudforge_test | V1 | 69 ms |

Both databases reported migration checksum -1550451169.

### Individual Test Suite Measurements

These durations were observed during separate local
test execution runs.

| Test suite | Tests | Observed duration |
|---|---:|---:|
| DatabaseIntegrationTest | 5 | 12.56 s |
| HealthControllerTest | 3 | 2.67 s |
| DatabaseSchemaTest | 9 | 14.20 s |
| NodeRepositoryTest | 15 | 12.98 s |
| NodeMetricRepositoryTest | 15 | 12.49 s |
| EnrollmentTokenRepositoryTest | 20 | 11.85 s |
| NodeCredentialRepositoryTest | 20 | 15.56 s |
| DatabaseConstraintTest | 24 | 13.46 s |
| DatabaseConcurrencyTest | 8 | 15.76 s |

### Complete Verification Results

Command:

`./mvnw -B clean verify`

- Test classes: 9
- Total tests: 119
- Passed: 119
- Failures: 0
- Errors: 0
- Skipped: 0
- Test pass rate: 100 percent
- Build result: SUCCESS
- Total build duration: 32.134 seconds

The individual test durations are not additive because
Spring can reuse application contexts during combined runs.

### Build Artifact Fingerprint

Artifact: control-plane-0.1.0-SNAPSHOT.jar

Size: 54.88 MiB

Algorithm: SHA-256

Checksum:

3591512A1B197AF98406076FC1EC2A9120FA602C17A9150136BC460D81BE16AB

This checksum identifies the specific locally verified
artifact. It does not establish reproducible builds.

### Measurement Limitations

These measurements are individual local development
observations rather than statistically rigorous benchmarks.

They do not establish:

- Maximum request throughput.
- Maximum supported node count.
- Production database performance.
- API latency percentiles.
- Distributed workload scheduling performance.
- Production scalability or availability.
- Automated code coverage percentage.

Dedicated load and performance testing will be performed
after the corresponding services are implemented.

---

## D1.09.3 Security Utility Verification Baseline

**Date:** 2026-11-28

**Branch:** feature/secure-enrollment

**Base commit:** a068a34

### Individual Security Unit Test Runs

| Test Class | Tests | Failures | Errors | Skipped | Execution Time |
|---|---:|---:|---:|---:|---:|
| SecretGeneratorTest | 9 | 0 | 0 | 0 | 0.314 s |
| SecretHasherTest | 22 | 0 | 0 | 0 | 0.475 s |

### Combined Security Test Run

| Test Class | Tests | Failures | Errors | Skipped | Execution Time |
|---|---:|---:|---:|---:|---:|
| SecretGeneratorTest | 9 | 0 | 0 | 0 | 0.252 s |
| SecretHasherTest | 22 | 0 | 0 | 0 | 0.213 s |
| SecurityComponentsIntegrationTest | 5 | 0 | 0 | 0 | 22.33 s |
| Total | 36 | 0 | 0 | 0 | - |

### Concurrent Regression Verification

- Worker threads: 8.
- Operations per worker: 125.
- Total generation operations: 1,000.
- Total hashing operations: 1,000.
- Both concurrency tests passed.
- Sequential generation also verified 1,000 distinct canonical secrets.

These tests verify correctness under the tested conditions. They do not establish maximum throughput, cryptographic strength or production scalability.

### Full Regression Build

Command:

`./mvnw.cmd -B clean verify`

| Metric | Result |
|---|---|
| Test classes | 12 |
| Total tests | 155 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Build duration | 48.225 seconds |
| Build status | SUCCESS |

### Artifact Verification

Artifact:

`control-plane-0.1.0-SNAPSHOT.jar`

SHA-256:

`94CFC3232484AC76294C5615B6EA4165C6DD952321F5286640CA376C138AF224`

Both production security components were present inside the executable JAR.

No matching test classes were found under BOOT-INF/classes.

### Database Integrity

Both cloudforge and cloudforge_test retained Flyway migration version 1 with checksum -1550451169.

All four application tables contained zero records after regression testing.

### Measurement Limitations

Measurements were obtained from local development test executions.

Spring Boot integration test times include application context and database initialization overhead.

Dedicated performance benchmarks, workload profiling and sustained concurrent request tests remain pending.

## Enrollment Security Verification Benchmark

Date: 2026-11-29

Environment:

- Java: Microsoft OpenJDK 21.0.13.1
- Spring Boot: 3.5.16
- PostgreSQL: 17.12
- Hibernate ORM: 6.6.53.Final
- Apache Maven: 3.9.16
- Local Windows and WSL development environment

### Full clean regression

Command: mvnw.cmd -B clean verify

| Measurement | Observed result |
|---|---:|
| Automated tests | 275 |
| Test classes | 22 |
| Failures | 0 |
| Errors | 0 |
| Skipped tests | 0 |
| Aggregate test duration | 25.917 seconds |
| Total Maven build duration | 45.959 seconds |
| Maven modules successful | 3 |

### Security regression

| Measurement | Observed result |
|---|---:|
| Security test classes | 13 |
| Security regression tests | 156 |
| Failures, errors and skips | 0 |
| Aggregate test duration | 38.422 seconds |
| Maven build duration | 44.981 seconds |

### Packaged artifacts

Common JAR:

- Size: 2955 bytes
- SHA-256:
  49339693D03283EAAE71DAFDA56601EFB490A3957AEED1AAAA3322BE01C23177

Control Plane executable JAR:

- Size: 57568162 bytes
- SHA-256:
  97F2FED171D83C02C5EDCA1105AD61C4273792D8E959F2FF6DD879BEF0ADD548

### Runtime smoke verification

- Application startup: 9.362 seconds.
- Custom health endpoint: UP.
- Actuator health endpoint: UP.
- PostgreSQL connectivity: successful.
- Flyway migration version: 1.
- Flyway checksum: -1550451169.
- Hibernate schema validation: successful.
- Expected security production classes packaged: 7 of 7.
- Targeted unexpected-file packaging check: passed.
- Development and test database application tables: empty.
- Abandoned idle transactions: none observed.

These measurements describe individual local verification runs.
They are not throughput, load testing or production scalability
benchmarks.

## D1.09.5 — Node Credential Service Verification

**Date:** November 29, 2026

### Automated test inventory

| Test class | Tests passed |
|---|---:|
| IssuedNodeCredentialTest | 14 |
| CredentialConflictExceptionTest | 11 |
| NodeCredentialServiceTest | 36 |
| NodeCredentialServiceIntegrationTest | 23 |
| NodeCredentialTransactionTest | 10 |
| NodeCredentialConcurrencyTest | 6 |
| NodeCredentialFreshnessTest | 6 |
| Total newly added tests | 106 |

### Full regression results

| Metric | Result |
|---|---:|
| Test classes | 29 |
| Total tests | 381 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Maven clean verify duration | 42.435 seconds |
| Control Plane JAR size | 57,576,534 bytes |

### Concurrency verification

| Initial verification run | Tests passed | Build duration |
|---|---:|---:|
| Run 1 | 6/6 | 25.670 seconds |
| Run 2 | 6/6 | 18.941 seconds |
| Run 3 | 6/6 | 16.179 seconds |

All 18 initial concurrency executions passed with actual database blocking observed.

Following the persistence freshness correction, the combined 48-test verification suite passed in 21.266 seconds. The corrected concurrency implementation also passed the final full regression.

### Runtime verification

- GET /api/v1/health: UP
- GET /actuator/health: UP
- Spring Boot executable JAR: successfully executed
- Targeted JAR content inspection: passed
- VS Code workspace diagnostics: zero errors and warnings

These measurements represent local development and test execution results, not production throughput or scalability benchmarks.


## D1.09.6: Node Authentication Service Verification

Verification date: 2026-11-30

### Automated testing

| Test category | Tests | Result |
|---|---:|---|
| AuthenticatedNode DTO | 18 | Passed |
| Authentication exceptions | 7 | Passed |
| Node access denial exceptions | 8 | Passed |
| Authentication service unit tests | 27 | Passed |
| PostgreSQL integration tests | 25 | Passed |
| Independent transaction tests | 8 | Passed |
| Concurrency tests | 4 | Passed |
| Persistence freshness tests | 6 | Passed |
| Total authentication tests | 103 | Passed |
| Combined security regression | 365 | Passed |
| Complete regression | 484 | Passed |

### Complete regression measurements

| Metric | Measured value |
|---|---:|
| Test classes | 37 |
| Automated tests | 484 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Aggregate Surefire test time | 30.991 seconds |
| Full Maven build duration | 41.031 seconds |
| Combined security build duration | 25.001 seconds |

### Concurrency verification

- Four unique authentication concurrency scenarios.
- Three consecutive successful verification runs.
- Twelve successful scenario executions.
- Twelve observed PostgreSQL blocking relationships.
- Six cross-transaction freshness scenarios passed.
- Six independent database session checks passed.

### Build artifacts

Common JAR:

- Filename: common-0.1.0-SNAPSHOT.jar
- Size: 2955 bytes
- SHA-256:
  71C1793658929C33A106D75948BAE2EC8FF384FDE67B5611AC5F675785985935

Control Plane JAR:

- Filename: control-plane-0.1.0-SNAPSHOT.jar
- Size: 57586338 bytes
- SHA-256:
  4B43D8ED86FE46B6C735ECE7C33C29BE62935D1375D7736334EF78E9ADD3A1CC

All six expected authentication class entries and the
original Flyway migration were present.

Targeted sensitive and test filename inspection passed.

This inspection does not constitute a comprehensive
secret or vulnerability scan.

### Runtime verification

| Metric | Measured value |
|---|---|
| Application version | 0.1.0-SNAPSHOT |
| Java runtime | Microsoft OpenJDK 21.0.13.1 |
| Spring Boot | 3.5.16 |
| PostgreSQL | 17.12 |
| Application startup | 9.084 seconds |
| Java process working set | 318.13 MiB |
| Java process ID | 10248 |
| Listening address | 127.0.0.1:8080 |
| Custom health endpoint | UP |
| Actuator health endpoint | UP |
| Graceful shutdown | Passed |
| HTTP port release | Passed |

### Database integrity

- Development database application tables: empty.
- Test database application tables: empty.
- Abandoned transactions: zero.
- Flyway migration version: 1.
- Flyway checksum: -1550451169.
- Migration validation: successful.

### Measurement limitations

These measurements were collected from a local development
environment during functional verification.

Process working set is not equivalent to JVM heap usage.

Startup time and memory usage represent individual
observations rather than statistically aggregated benchmarks.

Authentication throughput, latency percentiles, sustained
load performance and distributed scalability have not yet
been benchmarked.


## D1.09.7: Security Exceptions and Configuration

Verification date: 2026-11-30

### Automated testing

| Test category | Tests | Result |
|---|---:|---|
| API Error Response DTO | 53 | Passed |
| Global Exception Handler | 36 | Passed |
| New error-handling tests | 89 | Passed |
| Combined exception compatibility | 128 | Passed |
| Complete application regression | 573 | Passed |

### Build measurements

| Metric | Measured value |
|---|---:|
| Test classes | 39 |
| Total tests | 573 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Aggregate Surefire execution | 38.024 seconds |
| Complete Maven build | 49.233 seconds |
| Combined compatibility build | 26.100 seconds |
| Error handler tests in final regression | 1.310 seconds |

### Latest Control Plane artifact

Filename: control-plane-0.1.0-SNAPSHOT.jar

Size: 57596045 bytes

Build completion: 2026-11-30 14:07:21 IST

SHA-256:

0B1CCF9259E659649677C7E8894EF7E92F29709A44496EF3B97F81A2BF9BE6A6

Required package entries: 5 verified.

Targeted packaging safety inspection: passed.

### Packaged application runtime verification

The preceding executable build with the same error-handler
implementation was exercised using actual HTTP requests.

| Scenario | HTTP status | Result |
|---|---:|---|
| Application health | 200 | Passed |
| Unknown endpoint | 404 | Passed |
| Unsupported HTTP method | 405 | Passed |
| Unsupported response media type | 406 | Passed |
| Actuator health | 200 | Passed |

Additional observations:

- HTTP 404 did not disclose sensitive test URL values.
- HTTP 405 included the Allow header.
- HTTP 406 returned an empty response body.
- Handled HTTP errors included Cache-Control: no-store.

### Build environment corrections

Maven Wrapper properties line endings were normalized
to LF without changing configuration values.

A Windows executable JAR file lock initially prevented
the Maven clean phase from completing.

The subsequent complete build succeeded.

### Limitations

These results represent local functional verification,
not HTTP throughput or latency benchmarking.

The final rebuilt artifact passed regression and packaging
verification but was not separately subjected to all five
runtime HTTP requests.

The targeted package inspection is not a comprehensive
secret or dependency vulnerability scan.


## D1.10.2 — DTO Implementation Verification

Date: 2026-11-30

Environment:

- Windows development environment
- Java 21.0.13.1
- Spring Boot 3.5.16
- PostgreSQL 17.12
- Maven Wrapper 3.9.16

### Automated test results

| Test category | Tests passed |
|---|---:|
| Previous regression baseline | 573 |
| Registration DTO | 13 |
| Heartbeat DTO | 38 |
| Query DTO | 22 |
| JSON boundary validation | 51 |
| Total | 697 |

Test classes: 43.

Failures: 0.

Errors: 0.

Skipped: 0.

### Measured execution durations

| Measurement | Duration |
|---|---:|
| Registration DTO compilation | 6.571 s |
| Heartbeat DTO compilation | 7.621 s |
| Node query DTO compilation | 7.255 s |
| Combined DTO test build | 15.881 s |
| Full clean regression build | 54.444 s |
| Aggregate Surefire suite duration | 35.830 s |

### Build artifact

File: control-plane-0.1.0-SNAPSHOT.jar

Size: 57,613,488 bytes.

Production Java source files: 34.

Test Java source files: 43.

### Database integrity

Both cloudforge and cloudforge_test application tables
were empty after regression.

Flyway schema version: 1.

Flyway checksum: -1550451169.

Abandoned database transactions: 0.

### Interpretation

The new strict JSON configuration and DTO implementation
passed the complete existing regression suite.

These measurements represent local development build
and test execution times, not production API throughput
or latency benchmarks.


## D1.10.3 — Registration Service Verification

Date: 2026-12-01

### Automated test inventory

| Category | Tests passed |
|---|---:|
| Previous regression baseline | 697 |
| Node configuration tests | 18 |
| Registration exception tests | 8 |
| Registration service unit tests | 35 |
| Registration integration tests | 12 |
| Registration rollback tests | 7 |
| Registration concurrency tests | 7 |
| Total | 784 |

Test classes: 49.

Failures: 0.
Errors: 0.
Skipped: 0.

### Local execution measurements

| Measurement | Duration |
|---|---:|
| Registration service compilation | 5.934 s |
| Registration unit test build | 13.686 s |
| Registration unit test execution | 3.203 s |
| Registration integration test build | 25.605 s |
| Rollback test build | 19.309 s |
| Combined 54-test registration build | 19.159 s |
| Initial six-test concurrency build | 27.493 s |
| Deterministic contention test build | 14.965 s |
| Full clean regression build | 46.495 s |
| Aggregate Surefire suite duration | 32.910 s |

### Build artifact

File: control-plane-0.1.0-SNAPSHOT.jar

Size: 57,621,099 bytes.

Production Java source files: 37.

Test Java source files: 49.

All three new registration production components
were verified inside the packaged JAR.

### Database verification

PostgreSQL version: 17.12.

Flyway migration version: 1.

Flyway checksum: -1550451169.

Development and test application tables were empty
after regression.

Abandoned transactions: 0.

### Interpretation

These measurements represent local development
build and test execution durations.

The concurrency suite verifies correctness under
small concurrent workloads.

These results are not production throughput,
latency or scalability benchmarks.


## D1.10.4 — Bearer Credential Extraction Verification

Date: 2026-12-01

### Automated test inventory

| Category | Tests passed |
|---|---:|
| Previous regression baseline | 784 |
| Valid Authorization headers | 13 |
| Missing credentials | 7 |
| Malformed authentication schemes | 12 |
| Credential format validation | 18 |
| Whitespace and control characters | 10 |
| Multiple Authorization headers | 5 |
| Header length boundaries | 4 |
| Credential source restrictions | 2 |
| Secret protection | 1 |
| Total | 856 |

Test classes: 50.
Failures: 0.
Errors: 0.
Skipped: 0.

### Execution measurements

| Measurement | Duration |
|---|---:|
| Extractor compilation | 3.465 s |
| Focused security test build | 13.357 s |
| Focused security test execution | 0.591 s |
| Full clean regression build | 57.321 s |
| Aggregate Surefire suite duration | 43.974 s |

### Build artifact

File: control-plane-0.1.0-SNAPSHOT.jar

Size: 57,623,254 bytes.

Production Java source files: 38.
Test Java source files: 50.

BearerCredentialExtractor packaged class verified.

### Database integrity

Both development and test application tables empty.

Flyway version: 1.
Flyway checksum: -1550451169.

These measurements describe local build and test
execution, not production authentication latency.


## D1.10.5 — Heartbeat Entity Operations Verification

Date: 2026-12-01

### Automated test inventory

| Category | Tests passed |
|---|---:|
| Previous regression baseline | 856 |
| Heartbeat entity unit tests | 76 |
| PostgreSQL persistence tests | 14 |
| Total | 946 |

Test classes: 52.
Failures: 0.
Errors: 0.
Skipped: 0.

### Execution measurements

| Measurement | Duration |
|---|---:|
| Entity compilation | 5.896 s |
| Compatibility test build | 7.259 s |
| Heartbeat unit test build | 12.316 s |
| Heartbeat unit test execution | 1.221 s |
| Persistence test build | 20.764 s |
| Persistence test suite duration | 11.970 s |
| Full clean regression build | 49.550 s |
| Aggregate Surefire suite duration | 36.340 s |

Compatibility regression: 95 existing tests passed.

### Build artifact

File: control-plane-0.1.0-SNAPSHOT.jar

Size: 57,626,779 bytes.

SHA256:
F29FD47EDF3397BEA5FD93E39CA14FD89A306E9EF13ADB747887E785DED04543

Production Java source files: 39.
Test Java source files: 52.

Packaged Node and NodeHeartbeatException
classes verified.

Compiled heartbeat method signature verified.

### Database verification

PostgreSQL version: 17.12.

Flyway migration version: 1.
Flyway checksum: -1550451169.

Development and test application tables empty.

Abandoned transactions: 0.

### Interpretation

These measurements describe local development
build and test execution.

Production heartbeat latency, throughput and
concurrent scalability have not yet been measured.


## D1.10.6 — Authenticated Heartbeat Service Verification

Date: 2026-12-01

### Automated test inventory

| Category | Tests passed |
|---|---:|
| Previous regression baseline | 946 |
| Metric sampling policy | 26 |
| Additional configuration validation | 4 |
| Heartbeat service unit tests | 44 |
| PostgreSQL integration tests | 20 |
| Transaction rollback tests | 6 |
| Concurrent heartbeat tests | 8 |
| Total | 1054 |

Test classes: 57.
Failures: 0.
Errors: 0.
Skipped: 0.

### Local execution measurements

| Measurement | Duration |
|---|---:|
| Sampling policy compatibility build | 23.504 s |
| Heartbeat service compilation | 3.363 s |
| Service compatibility build | 8.510 s |
| Service unit test build | 16.431 s |
| Service unit test suite | 5.861 s |
| PostgreSQL integration build | 24.211 s |
| PostgreSQL integration suite | 17.000 s |
| Rollback test build | 21.799 s |
| Rollback test suite | 10.860 s |
| Initial concurrency build | 25.178 s |
| Full clean regression | 1 min 1 s |

### Repeated concurrency verification

| Execution | Tests passed | Build duration |
|---|---:|---:|
| Initial | 8 | 25.178 s |
| Run 1 | 8 | 18.174 s |
| Run 2 | 8 | 14.870 s |
| Run 3 | 8 | 14.713 s |
| Run 4 | 8 | 15.028 s |
| Run 5 | 8 | 16.944 s |

Total repeated test executions: 48.
Failed executions: 0.

All eight concurrency tests also passed during
the complete regression build.

### Build artifact

Spring Boot executable JAR packaging succeeded.

Artifact:
control-plane-0.1.0-SNAPSHOT.jar

Production Java source files: 41.
Test Java source files: 57.

Artifact size and SHA256: pending verification.

### Database integrity

PostgreSQL version: 17.12.
Flyway version: 1.
Flyway checksum: -1550451169.

Development and test application tables empty.

Leftover test triggers: 0.
Leftover test functions: 0.
Abandoned transactions: 0.

### Interpretation

These results describe local build and test
execution performance.

Production heartbeat latency, maximum throughput
and large-scale concurrency have not been measured.


## D1.10.7 — REST Controllers and Query Service Verification

Date: 2026-12-01.

### Automated test inventory

| Category | Tests passed |
|---|---:|
| Previous regression baseline | 1054 |
| Node query service unit tests | 22 |
| Agent controller HTTP tests | 38 |
| PostgreSQL query integration tests | 22 |
| Total | 1136 |

Test classes: 60.
Failures: 0.
Errors: 0.
Skipped: 0.

Independent Surefire XML verification: passed.

### Local execution measurements

| Measurement | Duration |
|---|---:|
| AgentController compilation | 4.982 s |
| Controller compatibility build | 10.782 s |
| Exception handler compatibility build | 13.337 s |
| Query service compilation | 6.225 s |
| Query compatibility build | 21.936 s |
| Query unit test build | 14.888 s |
| Query unit test suite | 1.934 s |
| Controller HTTP test build | 20.081 s |
| Controller HTTP test suite | 6.082 s |
| Query integration test build | 24.796 s |
| Query integration test suite | 11.590 s |
| Full clean regression | 56.484 s |
| Aggregate test suite duration | 40.306 s |

### Executable artifact

Artifact: control-plane-0.1.0-SNAPSHOT.jar

Size: 57639777 bytes.

SHA256:
213D66ACA1890083B4C642360D22F956FA3920C5217D43B6A177980F5697AA53

Build completed: 2026-12-01 23:23:32 IST.

Verified packaged classes:

- AgentController
- GlobalExceptionHandler
- NodeQueryService
- NodeQueryException
- NodeHeartbeatService
- MetricSamplingPolicy

Control-plane production Java files: 44.
Control-plane test Java files: 60.

### Database verification

PostgreSQL: 17.12.
Container health: healthy.

Flyway version: 1.
Flyway checksum: -1550451169.

Development and test application tables empty.

Leftover test triggers: 0.
Leftover test functions: 0.
Abandoned transactions: 0.

### Limitations

These measurements represent local development
build and test execution performance.

Production HTTP latency, throughput and query
performance at scale remain unmeasured.

MockMvc test duration is not network latency.


## D1.10.8 — API Integration and Concurrency Verification

Date: 2026-12-02.

### Automated test inventory

| Test category | Passed |
|---|---:|
| Previous full regression | 1136 |
| Registration API integration | 18 |
| Heartbeat API integration | 24 |
| Concurrent API requests | 8 |
| Deterministic lock contention | 4 |
| Service-owned transaction rollback | 4 |
| Total | 1194 |

Test classes: 65.
Production Java files: 44.
Failures: 0.
Errors: 0.
Skipped: 0.

Independent Surefire XML verification: passed.

### Local execution measurements

| Measurement | Duration |
|---|---:|
| Registration API integration build | 35.493 s |
| Registration API integration suite | 17.630 s |
| Heartbeat API integration build | 30.135 s |
| Heartbeat API integration suite | 15.500 s |
| Latest concurrency build | 16.745 s |
| Latest concurrency suite | 12.260 s |
| Deterministic contention build | 50.520 s |
| Deterministic contention suite | 25.890 s |
| Transaction rollback build | 28.162 s |
| Transaction rollback suite | 15.520 s |
| Full clean regression | 2 min 7 sec |
| Aggregate test suite duration | 92.910 s |

### Repeated concurrency execution

Four successful repeated builds are visible
in the supplied execution logs.

Distinct concurrency tests: 8.
Confirmed repeated test executions: 32.
Failures: 0.

### Database verification markers

DATABASE LOCK CONTENTION VERIFIED: 4.

SERVICE-OWNED TRANSACTION FAILURE VERIFIED: 5.

Both marker counts independently verified
from Surefire XML reports.

### Executable artifact

Artifact: control-plane-0.1.0-SNAPSHOT.jar

Size: 57639777 bytes.

SHA256:
362E4AD7F6B2CB6D91F6851CBD600381313A24A995B8A013F2B1FE2CC98E3BC9

Build completed: 2026-12-02 09:43:34 IST.

Verified packaged classes:

- AgentController
- GlobalExceptionHandler
- MetricSamplingPolicy
- NodeHeartbeatService
- NodeQueryService
- NodeRegistrationService

### Database integrity

PostgreSQL version: 17.12.

Both cloudforge and cloudforge_test:

- Application table rows: 0.
- Flyway migration version: 1.
- Flyway checksum: -1550451169.
- Leftover test triggers: 0.
- Leftover test functions: 0.

Abandoned database transactions: 0.

### Measurement limitations

These are local development build and test
execution measurements.

MockMvc does not measure real network latency.

Test execution durations include application
context initialization and database operations.

No production throughput, scalability or
latency guarantees have been established.


## D1.10.9 — Operator and Runtime Verification

Date: 2026-12-02.

### Automated test inventory

| Category | Tests passed |
|---|---:|
| Previous full regression | 1194 |
| Operator command unit tests | 32 |
| Operator command integration tests | 12 |
| Total | 1238 |

Test classes: 67.
Production Java files: 45.
Failures: 0.
Errors: 0.
Skipped: 0.

### Local measurements

| Measurement | Duration |
|---|---:|
| Operator command compilation | 4.434 s |
| Operator unit test build | 9.097 s |
| Compatibility regression build | 9.459 s |
| Operator integration build | 17.639 s |
| Operator integration suite | 13.880 s |
| Full clean regression | 75 s |
| Aggregate test suite duration | 54.878 s |
| Successful operator startup | 6.243 s |
| Successful control plane restart | 9.819 s |

Compatibility regression: 134 tests passed.

### Executable artifact

Artifact: control-plane-0.1.0-SNAPSHOT.jar

Size: 57643473 bytes.

SHA256:
61F283683459A6C35EF410818C915C169CC28F7E781A88B28ADD0AF5CA21C5F7

Build completed: 2026-12-02 10:15:42 IST.

All eight required packaged components verified.

### Runtime observations

Registered nodes: 1.
Accepted heartbeats: 2.
Rejected duplicate heartbeats: 1.
Rejected unauthenticated heartbeats: 1.
Historical metric samples: 1.

Heartbeat separation: 19.881 seconds.

Configured historical sampling interval: 60 seconds.

Latest persisted simulated node telemetry:

- CPU usage: 42.5 percent.
- Memory used: 3072 MiB.
- Disk free: 48000 MiB.
- Running workloads: 0.
- Last heartbeat sequence: 2.

### Cleanup verification

Both databases contain zero application records.

Leftover test triggers: 0.
Leftover test functions: 0.

Flyway version: 1.
Flyway checksum: -1550451169.

Temporary PowerShell secret variables removed.

### Limitations

Startup and build durations are local measurements.

Heartbeat separation is not HTTP response latency.

No production throughput or scalability benchmarks
have been established.

## D1.11 — Lifecycle and Health Management Verification

**Verification date:** December 2, 2026

**Build completion:** 14:06:40 IST

**Build command:** `.\mvnw.cmd -B clean verify`

**Branch:** `feature/node-lifecycle-health`

### Automated verification

| Metric | Result |
|---|---:|
| Test suites | 78 |
| Tests executed | 1,444 |
| Tests passed | 1,444 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Aggregate Surefire test duration | 51.101 seconds |
| Complete Maven build duration | Approximately 65 seconds |
| New tests since D1.10 | 206 |
| Production Java files | 54 |
| Test Java files | 78 |
| Test pass rate | 100% |

### Build artifact

Artifact: `control-plane-0.1.0-SNAPSHOT.jar`

Size: 57,672,514 bytes

SHA-256:

`44EA3C41A475BF265E4846E865EB4EF5D66E47AAD8D0988759B1951398D156D0`

### Live node lifecycle experiment

Test node: runtime-lifecycle-worker-01

Monitoring delay: 1 second using a temporary runtime override.

Heartbeat interval: 10 seconds.

Suspect timeout: 30 seconds.

Unreachable timeout: 60 seconds.

| Observation | UTC timestamp |
|---|---|
| Node registration | 08:44:28.225409 |
| First accepted heartbeat | 08:44:44.113539 |
| SUSPECT transition | 08:45:14.160269 |
| UNREACHABLE transition | 08:45:44.646152 |
| Second accepted heartbeat and recovery | 08:45:55.818623 |
| Second SUSPECT transition | 08:46:26.279363 |

| Measurement | Observed result |
|---|---:|
| Initial suspect detection | 30.046730 seconds |
| Initial suspect detection beyond threshold | 46.730 milliseconds |
| Unreachable detection since heartbeat | 60.532613 seconds |
| Unreachable detection beyond threshold | 532.613 milliseconds |
| Interval between accepted heartbeats | 71.705084 seconds |
| Second suspect detection | 30.460740 seconds |

Heartbeat recovery restored READY status while preserving the reconciliation requirement.

These measurements represent one local functional experiment using accelerated monitoring configuration. They are not production latency guarantees or load-test results.

### Live historical metric retention experiment

Retention period: seven days.

Cleanup delay: five seconds using a temporary runtime override.

Three synthetic historical records were inserted.

| Fixture | Age | Result |
|---|---:|---|
| 900001 | 9 days | Deleted |
| 900002 | 8 days | Deleted |
| 900003 | 6 days | Preserved |

Automatic deletion and recent metric preservation were verified through PostgreSQL observations.

Dedicated scheduler thread assignments were verified by automated configuration and executor-isolation tests. Live thread-name log evidence was not captured in the supplied verification output.

### Database integrity

Both cloudforge and cloudforge_test databases contained zero application records after cleanup.

Both databases reported:

- Flyway migration version: 1
- Migration checksum: -1550451169
- Migration success: true
- Idle transactions: 0

### Preliminary security checks

31 changed or newly created implementation files were scanned before documentation updates.

No potential secret findings were reported by the configured regular-expression scan.

No tracked sensitive-file candidates were reported.

The local .env and generated executable JAR were confirmed as ignored by Git.

These checks do not constitute comprehensive secret detection, dependency vulnerability scanning or a security audit.


## D2.11 - Agent Recovery Verification Measurements

### Environment

- Java 21.
- Windows development environment.
- WSL Ubuntu Linux E2E environment.
- PostgreSQL 17.
- Isolated cloudforge_test database.
- Packaged Node Agent executable.
- Local embedded Control Plane HTTP server.

### Independent proxy verification

| Metric | Result |
|---|---:|
| Tests executed | 7 |
| Tests passed | 7 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Surefire test duration | 1.451 seconds |
| Total Maven build duration | 9.807 seconds |

### Targeted distributed recovery measurements

| Scenario | Surefire suite duration | Maven build duration |
|---|---:|---:|
| Outstanding command recovery | 166.2 seconds | 4 minutes 25 seconds |
| Committed result acknowledgement loss | 170.9 seconds | 4 minutes 53 seconds |

These measurements correspond to the initial successful
targeted execution of each scenario.

### Recovery stability verification

| Scenario | Successful executions |
|---|---:|
| Forced restart and pending command recovery | 4/4 |
| Outstanding command recovery | 4/4 |
| Committed result acknowledgement loss | 4/4 |

### Complete distributed acceptance

Verification date: 2026-12-13.

| Metric | Result |
|---|---:|
| Expected E2E tests | 20 |
| Executed E2E tests | 20 |
| Successful E2E tests | 20 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Total Maven build duration | 6 minutes 6 seconds |


### Complete Linux regression measurements

Verification completed on 2026-12-13 at 18:34:34 UTC.

| Module | Tests | Suites | Maven reactor duration |
|---|---:|---:|---:|
| Common | 189 | 3 | 7.559 seconds |
| Control Plane | 3793 | 155 | 12 minutes 29 seconds |
| Node Agent | 5056 | 69 | 5 minutes 17 seconds |
| Total | 9038 | 227 | 17 minutes 55 seconds |

Failures: 0.

Errors: 0.

Skipped: 0.

Fresh Surefire reports: 227.

Stale Surefire reports: 0.

The complete regression used the previously packaged Agent
executable with explicitly enabled distributed E2E verification.

All regression acceptance gates passed.

These measurements represent local automated verification
and are not production performance benchmarks.


### Interpretation and limitations

The recorded durations represent local automated verification
and development build measurements.

They include test environment initialization, application
startup, process creation, database operations, intentional
failure injection and time-dependent recovery observation.

They do not represent isolated command execution latency,
production recovery latency, throughput or scalability
benchmarks.

No production performance guarantees are established.


## D2.12 - Final Day 02 Engineering Acceptance

Verification completed on 2026-12-14 (IST).

This checkpoint records the final executable packaging,
automated regression, database migration, standalone runtime
and scoped security verification of the Day 02 implementation.

The verification was performed on the
`feature/day-02-final-acceptance` branch, based on the
D2.11 merge commit `ece1205`.

### Verification environment

| Component | Configuration |
|---|---|
| Operating system | Ubuntu on WSL2 |
| Architecture | AMD64 |
| Java runtime | OpenJDK 21.0.13.1 |
| Java compiler | 21.0.13.1 |
| Maven | 3.9.16 |
| Spring Boot | 3.5.16 |
| PostgreSQL | 17.12 |
| Database runtime | Docker Compose |
| Development database | cloudforge |
| Isolated test database | cloudforge_test |

### Source and implementation inventory

| Module | Production Java files | Test-source Java files |
|---|---:|---:|
| Common | 5 | 3 |
| Control Plane | 108 | 160 |
| Node Agent | 62 | 69 |
| Total | 175 | 232 |

Total Java source files: 407.

The test-source inventory includes five Control Plane
test-support classes that are not independently executed
test suites.

### Final executable packaging

Command:

```bash
./mvnw -B -Dstyle.color=never clean package -DskipTests
```


| Reactor project | Result |
|---|---|
| CloudForge parent | SUCCESS |
| Common | SUCCESS |
| Control Plane | SUCCESS |
| Node Agent | SUCCESS |

Total executable packaging duration: 1 minute 46 seconds.

Maven exit code: 0.

Build completed at 2026-12-13T21:27:54Z.

Both executable archives passed integrity verification.

### Node Agent packaging correction

The Maven Shade configuration was updated to:

- Exclude conflicting Java module descriptors.
- Preserve dependency LICENSE and NOTICE resources.
- Preserve service provider registrations.
- Enable the Multi-Release manifest attribute.
- Preserve the standalone Node Agent entry point.
- Retain the existing signature metadata exclusions.

The corrected shaded executable passed 27 packaging
acceptance checks.

The checks covered archive integrity, manifest configuration,
module descriptor exclusion, license and notice preservation,
service provider preservation and version-specific classes.

The remaining manifest overlap warning was classified as
acceptable for the reviewed packaging configuration.

This verification does not constitute a comprehensive
dependency license compliance certification.

### Mockito instrumentation correction

The Control Plane and Node Agent Maven configurations
were updated to load Mockito explicitly as a Java agent
during automated test execution.

Targeted verification was performed with dynamic agent
loading disabled.

| Test suite | Tests passed |
|---|---:|
| CommandClaimServiceTest | 8 |
| CommandPollingLoopTest | 68 |
| Total | 76 |

Failures: 0.

Errors: 0.

Skipped tests: 0.

The targeted verification completed successfully without
Mockito self-attachment or dynamic agent-loading warnings
in the supplied output.

The remaining JVM class-data-sharing warning was accepted
for the test environment.

These 76 targeted tests are existing tests and must not
be added to the complete regression test count.

### Complete Linux regression

The complete regression was performed with the freshly
packaged Node Agent executable and dynamic Java agent
loading disabled.

```bash
export AGENT_JAR="$(realpath node-agent/target/node-agent-0.1.0-SNAPSHOT.jar)"

JDK_JAVA_OPTIONS="${JDK_JAVA_OPTIONS:+$JDK_JAVA_OPTIONS }-XX:-EnableDynamicAgentLoading" \
./mvnw -B -Dstyle.color=never test \
    -Dcloudforge.e2e.enabled=true \
    "-Dcloudforge.e2e.agent.jar=$AGENT_JAR"
```

| Module | Tests passed | Test suites |
|---|---:|---:|
| Common | 189 | 3 |
| Control Plane | 3793 | 155 |
| Node Agent | 5056 | 69 |
| Total | 9038 | 227 |

| Regression acceptance metric | Result |
|---|---:|
| Tests executed | 9038 |
| Tests passed | 9038 |
| Failures | 0 |
| Errors | 0 |
| Skipped tests | 0 |
| Stale XML reports | 0 |
| Reports outside verification window | 0 |
| Distributed E2E scenarios passed | 20 |
| Maven exit code | 0 |

All expected test report inventories were reconciled.

The 20 distributed E2E scenarios are included within
the 3793 Control Plane tests and are not additional tests.

Regression completed at 2026-12-13T21:44:08Z.

Total Maven regression duration: 14 minutes 34 seconds.

### Regression duration comparison

| Verification checkpoint | Duration |
|---|---|
| D2.11 complete Linux regression | 17 minutes 55 seconds |
| D2.12 complete Linux regression | 14 minutes 34 seconds |

Observed duration reduction: 201 seconds.

Relative duration reduction: approximately 18.70 percent.

These are individual observed development runs.
The difference must not be attributed exclusively to the
Mockito instrumentation correction without controlled
and repeated benchmark measurements.

### Executable artifact fingerprints

Control Plane:

- Artifact: control-plane-0.1.0-SNAPSHOT.jar
- Observed size: approximately 56 MiB
- SHA-256:

```text
505cba2d1d72649f6aac28d23d86147ded33d5c1f3abe0f7e1207f0809a522d8
```

Node Agent:

- Artifact: node-agent-0.1.0-SNAPSHOT.jar
- Observed size: approximately 2.6 MiB
- SHA-256:

```text
ab2e3ccd26c20c61ffdc3cbb07be342f2dc7befe6af4d19a2ed2438c8ac3c57d
```

Both executable fingerprints matched after the complete
automated regression and standalone runtime verification.

These fingerprints identify the verified local artifacts.
They do not establish reproducible builds across machines.

### Development database migration

The development database was upgraded from schema version
V1 to V3 through the packaged Control Plane startup.

| Verification | Result |
|---|---|
| Existing migration version | V1 |
| Pending migrations applied | 2 |
| Final migration version | V3 |
| Successful migration records | 3 |
| Failed migration records | 0 |
| Application tables | 6 |
| Flyway metadata tables | 1 |
| Existing application records before migration | 8 |
| Existing application records after migration | 8 |

Both the development and isolated test databases reached
the expected V3 migration baseline.

Existing record counts were preserved during migration.
A field-by-field comparison was not performed.

### Packaged Control Plane runtime

| Measurement | Observed result |
|---|---|
| Application startup during migration | 24.049 seconds |
| Execution of two pending migrations | 102 milliseconds |
| JPA repositories discovered | 6 |
| Health endpoint | UP |

Health monitoring and metric retention were temporarily
disabled during migration verification to isolate the
existing database record-count comparison.

A subsequent runtime session was started with normal
scheduler settings enabled.

### Standalone Node Agent runtime

The standalone packaged Node Agent successfully enrolled
against the development Control Plane.

Verified observations:

- Registration epoch: 1.
- Configured heartbeat interval: 10 seconds.
- Initial heartbeat sequence: 1.
- Initial node readiness: READY.
- Supported command types: NO_OP.
- Command polling started after initial readiness.
- One enrollment token was consumed.
- One active node credential was persisted.
- Authenticated credential usage was recorded.
- Runtime identity directory permissions were 700.
- Identity, sequence and lock file permissions were 600.

The persistent identity was stored outside the Git
repository in a dedicated Linux runtime directory.

### Persistent identity restart verification

| Measurement | Result |
|---|---|
| Last accepted heartbeat before restart | 27 |
| First accepted heartbeat after restart | 28 |
| Final observed accepted heartbeat | 38 |
| Post-restart accepted heartbeats observed | 11 |
| Registration epoch | Unchanged |
| Node identity | Unchanged |
| Identity file fingerprint | Unchanged |
| Additional node records | 0 |
| Additional credential records | 0 |
| Additional enrollment token records | 0 |

The restarted Agent recovered its existing credentials
without requiring another enrollment token.

Heartbeat sequence continuity and command-worker readiness
were restored successfully.

### Graceful runtime shutdown

The Node Agent reported successful termination of its:

- Heartbeat loop.
- Command polling loop.
- Runtime supervisor.

The Control Plane reported successful termination of its:

- Tomcat graceful shutdown lifecycle.
- JPA EntityManagerFactory.
- HikariCP database connection pool.

No running CloudForge JAR processes or listeners on
port 8080 were detected in WSL after shutdown.

PostgreSQL remained running and healthy.

### Scoped security verification

| Security verification | Result |
|---|---:|
| Tracked text files scanned | 433 |
| Skipped or unavailable files | 0 |
| Potential credential findings | 3 |
| Confirmed test-fixture false positives | 3 |
| Unresolved scan findings | 0 |
| Authentication table constraints | 17 |
| Node credential indexes | 4 |

All three scanner findings were intentional negative-test
fixtures containing synthetic credentials in URLs.

No specified sensitive runtime filenames were detected
in the inspected reachable local Git history.

The shared security utilities were verified to implement:

- SecureRandom-based generation of 32 random bytes.
- Canonical unpadded Base64URL secret encoding.
- SHA-256 hashing of the UTF-8 encoded secret.
- Lowercase hexadecimal digest representation.
- Canonical byte comparison.
- Best-effort cleanup of temporary byte arrays.

PostgreSQL also enforces unique credential hashes and
at most one active credential per node.

### Measurement and acceptance limitations

- The measurements describe local development verification,
  not production performance or capacity benchmarks.
- Automated test counts do not represent measured code
  coverage percentages.
- Complete warning output was not retained for every
  final build and runtime invocation.
- The second Control Plane startup log was not fully
  available for independent review.
- Node health monitoring was observed during standalone
  runtime, but metric retention execution was not
  independently demonstrated in that session.
- Standalone runtime verification confirmed command polling;
  actual command execution and recovery were covered by
  automated distributed E2E scenarios.
- NO_OP remains the only implemented command type.
- Exactly-once external side effects are not guaranteed.
- Full workload reconciliation remains future work.
- Agent credentials are protected by filesystem permissions,
  not application-level encryption at rest.
- Java immutable strings cannot be explicitly erased using
  temporary byte-array cleanup.
- The credential scan was heuristic and did not constitute
  a penetration test or comprehensive Git history
  secret-content audit.

### Acceptance conclusion

The final Day 02 build, automated regression, database
migration, packaged application runtime and scoped security
verification passed within the defined implementation scope.

Documentation consolidation, technical handoff, generated
report disposition and final GitHub delivery remain separate
milestone closure activities.

## D3.12 - Final Day 03 Engineering Acceptance

Measured on 2026-12-15 (IST) on a Linux copy of the final
Day 03 source.

| Component | Configuration |
|---|---|
| Operating system | Ubuntu on WSL2, kernel 6.6.87.2 |
| Architecture | AMD64 |
| Java runtime | OpenJDK 21.0.13.1 |
| Maven | 3.9.16 |
| Spring Boot | 3.5.16 |
| PostgreSQL | 17.12 |
| Docker Engine | 29.10.0, and 29.4.1 inside a temporary container |
| Development database | cloudforge |
| Isolated test database | cloudforge_test |

### Source and implementation inventory

| Module | Production Java files | Test-source Java files |
|---|---:|---:|
| Common | 12 | 7 |
| Control Plane | 163 | 183 |
| Node Agent | 90 | 88 |
| Total | 265 | 278 |

Total Java source files: 543, against 407 at the end of
Day 02.

Before D3.12, Day 03 changed 187 files with 25882
insertions and 342 deletions through pull requests #22
to #32.

### Final executable packaging

```bash
./mvnw -B -Dstyle.color=never clean package -DskipTests
```

| Reactor project | Result |
|---|---|
| CloudForge parent | SUCCESS |
| Common | SUCCESS |
| Control Plane | SUCCESS |
| Node Agent | SUCCESS |

Total executable packaging duration: 25 seconds, with a
populated local Maven repository.

Maven exit code: 0.

| Artifact | Size | SHA-256 |
|---|---:|---|
| control-plane-0.1.0-SNAPSHOT.jar | 57948627 bytes | 7aeb6895b79ba4bdea4c478bce57ed548f1d8a94b497769e513cc371f82b1f94 |
| node-agent-0.1.0-SNAPSHOT.jar | 2767096 bytes | b68aa27a75f9296bc797108351b4081b08bdec323127e73b2720f11f35f7df91 |

Both archives passed an archive integrity test. The
Control Plane archive contains the four migrations V1 to
V4.

Both fingerprints were unchanged after the complete
regression. They identify the verified local artifacts and
do not establish reproducible builds across machines.

### Complete Linux regression

The complete regression ran with the freshly packaged Node
Agent, the distributed E2E tests and the real Docker tests
enabled, and with dynamic Java agent loading disabled.

```bash
export AGENT_JAR="$(realpath node-agent/target/node-agent-0.1.0-SNAPSHOT.jar)"

JDK_JAVA_OPTIONS="-XX:-EnableDynamicAgentLoading" \
./mvnw -B -Dstyle.color=never test \
    -Dcloudforge.e2e.enabled=true \
    "-Dcloudforge.e2e.agent.jar=$AGENT_JAR" \
    -Dcloudforge.docker.enabled=true
```

| Module | Tests passed | Test suites |
|---|---:|---:|
| Common | 260 | 7 |
| Control Plane | 4006 | 176 |
| Node Agent | 5342 | 86 |
| Total | 9608 | 269 |

| Regression acceptance metric | Result |
|---|---:|
| Tests executed | 9608 |
| Tests passed | 9608 |
| Failures | 0 |
| Errors | 0 |
| Skipped tests | 0 |
| Distributed E2E tests passed | 25 |
| Real Docker runtime tests passed | 28 |
| Maven exit code | 0 |

The 25 distributed E2E tests, 20 command tests and 5
workload tests, are included in the Control Plane count.
The 28 real Docker tests are included in the Node Agent
count.

The packaging build removed all earlier build output, so
every counted Surefire report belongs to this run.

Total Maven regression duration: 10 minutes 26 seconds.

### Regression duration comparison

| Verification checkpoint | Tests | Duration |
|---|---:|---|
| D2.12 complete Linux regression | 9038 | 14 minutes 34 seconds |
| D3.12 complete Linux regression | 9608 | 10 minutes 26 seconds |

These are individual observed development runs with
different test sets. They are not a controlled benchmark.

### Continuous integration order

The same source passed the steps of the CI workflow in
order on the local machine before it was pushed.

| CI step | Result |
|---|---:|
| Clean verify, tests run | 9608 |
| Clean verify, skipped by design | 53 |
| Clean verify, test suites | 269 |
| Clean verify duration | 2 min 32 s |
| Separate distributed E2E run | 25/25 |
| Separate real Docker run, Docker 29.10.0 | 28/28 |
| Separate real Docker run, Docker 29.4.1 | 28/28 |

The tests skipped during clean verify are the E2E and
Docker tests, which CI runs in their own steps.

### Timing-sensitive test stability

The first feature branch CI run of D3.10 failed in an Agent
supervisor test that depended on thread scheduling. After
the test was corrected, the common and Agent suites were run
five times on two CPUs before every push.

| Checkpoint | Result |
|---|---:|
| D3.10 | 5 x 5602 run, 0 failures |
| D3.11 | 5 x 5602 run, 0 failures |
| D3.12 | 5 x 5602 run, 0 failures |

The first E2E run of the D3.12 gates failed in
CommandExecutionE2eTest. The test read the Agent log as soon as
PostgreSQL showed the reconciled node, but the Control Plane
commits before it answers and the Agent logs the answer only
after it arrives. WorkloadLifecycleE2eTest read the same line
in the same way.

Both tests now wait up to ten seconds for the log line. With
the log line delayed by two seconds in a throwaway copy, the
earlier tests failed in both places and the corrected tests
passed. Before the push, the complete E2E gate ran three times.

| E2E gate before the D3.12 push | Result |
|---|---:|
| Runs | 3 x 25 run, 0 failures |

### Development database migration

V4 was verified on a copy of the development database. The
development database itself was only read.

The copy was made with pg_dump into a temporary PostgreSQL
17 container. The packaged Control Plane was then started
against the copy, with health monitoring and metric
retention disabled so that row counts stay comparable.

| Verification | Result |
|---|---|
| Migration versions before | V1, V2, V3 |
| Migration applied at startup | V4 - create workload schema |
| Migration versions after | V1 to V4, all successful |
| Application tables before | 6 |
| Application tables after | 13 |
| Rows in the six earlier tables before | 18 |
| Rows in the six earlier tables after | 18 |
| Rows in the seven new tables | 0 |
| Health endpoint | UP after 12.1 seconds |

Row counts were compared table by table. A field-by-field
comparison was not performed.

The temporary container was removed. The development
database remains at V3 with 2 nodes; the Control Plane
applies V4 at its next start.

### Workload lifecycle demonstration

scripts/demo-workload-lifecycle.sh ran three times against
a temporary PostgreSQL database with the packaged artifacts.

| Run | Result | Duration |
|---|---|---:|
| 1 | Passed | 48 seconds |
| 2 | Passed | 47 seconds |
| 3 | Passed | 46 seconds |

Each run verified:

- Control Plane health and Agent enrollment.
- Node reconciliation by the first inventory.
- Deployment of nginx:alpine and HTTP 200 on its port.
- HTTP 200 while the Control Plane process was stopped.
- Control Plane health after its restart.
- Deployment state RUNNING after the restart.
- An accepted Agent heartbeat after the restart.
- One container for the workload after the restart.
- Restart with HTTP 200, then stop with the port closed.

No operator or enrollment token appeared in the output or
the logs of any run. The demonstration containers and the
temporary databases were removed, and the containers and
volumes of the host were unchanged.

### Scoped security verification

| Security verification | Result |
|---|---:|
| Tracked text files scanned | 572 |
| Private keys, cloud keys or access tokens | 0 |
| Quoted secret values outside tests | 0 |
| Quoted secret-like values in tests | 1 |
| Sensitive files tracked or ever added | 0 |
| Migrations changed after their first commit | 0 |
| Whitespace errors in Day 03 changes | 0 |
| Trailing-space lines in earlier files | 2 |

The test value is the synthetic string duplicate-token in
a DTO boundary test.

.env.example is the only tracked environment file and holds
a placeholder. .env is ignored by Git.

The workflow sets the CI-only password of its own test
database. It requests read access to repository contents,
uses no repository secrets and has no pull_request_target
trigger. Actions are referenced by major version tags.

The two trailing-space lines are in two Control Plane test
files last changed before Day 03 and were left unchanged.

No dependency or container image scanning is configured.

### Measurement and acceptance limitations

- The measurements describe local development verification,
  not production performance or capacity.
- Automated test counts do not represent code coverage.
- The Control Plane restart was verified by the
  demonstration script, not by an automated test in CI.
- The E2E tests run two Agents on one Docker engine, which
  registers its capacity twice.
- Docker 29.4.1 ran inside a temporary Docker-in-Docker
  container. Its engine did not start once in D3.10 and once
  in the first D3.12 gates; both runs passed when repeated.
- The credential scan was heuristic and not a complete
  audit of the Git history.

### Acceptance conclusion

The final Day 03 build, complete regression, migration of
a development database copy, workload lifecycle
demonstration and scoped security verification passed
within the defined implementation scope.


## D4.11 - Gateway Performance and Distributed Verification

Measured on 2026-12-17 (IST) on a Linux copy of the D4.11
source, based on commit a82b3bf with the D4.11 changes
applied. The copy was not a Git checkout, so the benchmark
printed its commit as unknown.

| Component | Configuration |
|---|---|
| Operating system | Ubuntu on WSL2, kernel 6.6.87.2 |
| Processor | 13th Gen Intel Core i7-1355U, 12 logical processors in WSL |
| Memory available to WSL | 7 GiB |
| Java runtime | OpenJDK 21.0.13.1 |
| Maven | 3.9.16 |
| PostgreSQL | 17.12, isolated database cloudforge_test |
| Docker Engine | 29.10.0 |
| Backend image | nginx:alpine, digest sha256:25a0ee122bb0... |
| Gateway executable | 2599717 bytes |

### Method

Command, after a full Maven build:

    BENCHMARK_SECONDS=20 BENCHMARK_WARMUP_SECONDS=5 \
    BENCHMARK_CONCURRENCY=16 bash scripts/benchmark-gateway.sh

The script runs GatewayBenchmarkE2eTest. It deploys two nginx
workloads of one application through the operator API to a
packaged Node Agent, then starts the packaged gateway against
the Control Plane once for each mode.

| Setting | Value |
|---|---|
| Request | GET / of the nginx default page, no request body |
| Connection | HTTP/1.1 keep-alive, JDK HttpClient in the test process |
| Client threads | 16 |
| Warmup per mode | 5 seconds, not counted |
| Measurement per mode | 20 seconds |
| Health probes | 1 second interval, 500 ms timeout, down after 3 failures, up after 2 successes |

All modes used the same request, client, concurrency, warmup
and duration. The direct run sent the load to the published
port of the first workload. Distribution was counted from the
access logs of the containers, so it includes the warmup
requests of each mode.

### Tolerances fixed before the measured run

| Check | Tolerance |
|---|---|
| Round robin distribution | The two backends differ by at most 1 request |
| Active-backup distribution | 0 requests to the backup while the primary is healthy |
| Errors in direct, round robin and active-backup runs | 0 |
| Limiter acceptance | At most the upper bound, at least 90% of it |
| Primary paused to UNHEALTHY | At most 4500 ms |
| Primary unpaused to HEALTHY | At most 3000 ms |

### Throughput and latency

| Mode | Requests | 200 | 429 | Errors | Requests/s | p50 | p95 | p99 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Direct to one backend | 17738 | 17738 | 0 | 0 | 886.7 | 3.052 ms | 87.634 ms | 97.499 ms |
| Gateway, round robin | 6467 | 6467 | 0 | 0 | 322.8 | 37.121 ms | 123.467 ms | 217.026 ms |
| Gateway, active-backup | 8023 | 8023 | 0 | 0 | 400.6 | 23.158 ms | 101.111 ms | 173.191 ms |
| Gateway, round robin with a rate limit | 30216 | 1695 | 28521 | 0 | 1508.9 | 5.274 ms | 37.416 ms | 80.872 ms |

The rate-limited run answers most requests in the gateway
with 429, without a backend request, so its throughput and
latency are not comparable with the other gateway runs.

### Distribution

| Mode | First backend | Second backend | First backend share |
|---|---:|---:|---:|
| Round robin | 3714 | 3714 | 0.5000 |
| Active-backup | 9548 | 0 | 1.0000 |

### Rate limiter accuracy

The limit was 25% of the measured round robin rate, with a
minimum of 10: capacity 81 and 81 tokens a second. All
requests came from one client. The bucket starts full, so the
upper bound is the capacity plus the refill of the measured
duration.

| Metric | Result |
|---|---:|
| Expected upper bound | 1703 |
| Accepted | 1695 |
| Refused with 429 | 28521 |
| Accepted share of the bound | 0.9953 |

### Failover and recovery under load

The 16 client threads kept sending through the active-backup
gateway while the primary was paused with docker pause and
unpaused 3 seconds after it was reported UNHEALTHY.

| Metric | Result |
|---|---:|
| Primary paused to UNHEALTHY | 4488 ms |
| Primary unpaused to HEALTHY | 1484 ms |
| Successful requests during the run | 4300 |
| Failed requests during the run | 8 |

The failed requests had been sent to the paused primary
before it was reported UNHEALTHY; the gateway does not retry.
The failover time was 12 ms within its tolerance while the
gateway was under load. Without load, the D4.11 runtime check
measured UNHEALTHY 2973 ms after a container stop began and
HEALTHY 1924 ms after it was started again.

All tolerances passed. The benchmark test took 180.3 seconds
and left no containers behind.

### Proxy cost diagnosis

The gateway reached about a third of the direct throughput.
To separate the gateway from the shared test process, the
packaged gateway was run alone against one nginx:alpine
container, with a stub route source and a load generator of
separate Python processes, each with one keep-alive
connection. Each level ran for 8 seconds after 50 requests of
warmup per connection.

| Clients | Direct requests/s | Gateway requests/s | Gateway p50 | Gateway p99 | Gateway CPU |
|---:|---:|---:|---:|---:|---:|
| 1 | 1380.6 | 305.6 | 2.945 ms | 8.687 ms | 163% |
| 4 | 3661.4 | 911.1 | 3.924 ms | 11.241 ms | 506% |
| 16 | 7772.5 | 2671.9 | 5.530 ms | 14.052 ms | 469% |

With 16 clients, the gateway answered its own health endpoint
at 10051.8 requests a second with 256% CPU. The gateway
reused its backend connections: 5 were established and 2 were
closing during a 4-client run. Most of its CPU was in the
threads of the JDK HttpClient that sends the backend
requests. A proxied request therefore cost about 1.7 ms of
gateway CPU against about 0.25 ms for a request the gateway
answers itself. Run 1 directly followed the gateway start,
so it includes JIT compilation.

### Measurement and acceptance limitations

- The measurements describe one development laptop, not
  production performance or capacity.
- The load client, Control Plane, Node Agent, gateway and
  containers shared the same processors. The client of the
  benchmark test runs in the test process with the Control
  Plane, which limited the direct run as well.
- CPU and memory were not measured during the benchmark
  test; gateway CPU was measured only in the diagnosis.
- Each mode ran once for 20 seconds; run-to-run variation was
  not measured. An earlier 5 second trial measured failover
  in 3482 ms and recovery in 1509 ms.
- Only one request type was measured: a small GET answered
  by nginx.
- The diagnosis used a script outside the repository and a
  stub route source instead of the Control Plane.

### Acceptance conclusion

Two real workloads showed exact round robin, active-backup
without backup traffic, failover and recovery, and a limiter
within 0.5% of its upper bound. The gateway adds measurable
latency and CPU per proxied request, mainly in its backend
HTTP client.


## D4.12 - Final Day 04 Engineering Acceptance

Measured on 2026-12-17 (IST) on a Linux copy of main at
d1ed064, the merge of pull request #45.

| Component | Configuration |
|---|---|
| Operating system | Ubuntu 24.04.1 LTS on WSL2, kernel 6.6.87.2 |
| Architecture | AMD64 |
| Java runtime | OpenJDK 21.0.13.1 |
| Maven | 3.9.16 |
| Spring Boot | 3.5.16 |
| PostgreSQL | 17.12 |
| Docker Engine | 29.10.0, and 29.4.1 inside a temporary container |
| Development database | cloudforge |
| Isolated test database | cloudforge_test |

### Source and implementation inventory

| Module | Production Java files | Test-source Java files |
|---|---:|---:|
| Common | 12 | 7 |
| Control Plane | 172 | 188 |
| Node Agent | 90 | 88 |
| Gateway | 44 | 26 |
| Total | 318 | 309 |

Total Java source files: 627, against 543 at the end of
Day 03.

Before D4.12, Day 04 changed 99 files with 12773
insertions and 32 deletions through pull requests #34
to #45. Day 04 added no database migration.

### Final executable packaging

    ./mvnw -B clean package -DskipTests

Packaging completed in 19 seconds with BUILD SUCCESS for
all five reactor projects.

| Artifact | Size in bytes | Integrity | SHA-256 |
|---|---:|---|---|
| control-plane-0.1.0-SNAPSHOT.jar | 57963822 | Passed | 988cf474d6027940b57bf772cb0a9b57b49894490d5bd3f55d76cb1c1d0f6510 |
| node-agent-0.1.0-SNAPSHOT.jar | 2767096 | Passed | 5dd842514016d4f3adc74109d94cbdc4ba698ec6199d4065dcd52cc4712766dd |
| gateway-0.1.0-SNAPSHOT.jar | 2599717 | Passed | 67875f26a8f4f6aac9d1b3be0a39d2443d7228f92fa5fbfbe1965ff7c17b45a3 |

The gateway executable holds 54 CloudForge classes and,
apart from its manifest, only the bundled Jackson library.
The Control Plane executable holds the four migrations.

The fingerprints identify the verified local build and do
not establish reproducible builds. The three executables
were unchanged after the regression.

### Complete Linux regression

The regression ran with the packaged Agent and gateway and
with the E2E and Docker tests enabled:

    export AGENT_JAR="$(realpath node-agent/target/node-agent-0.1.0-SNAPSHOT.jar)"
    export GATEWAY_JAR="$(realpath gateway/target/gateway-0.1.0-SNAPSHOT.jar)"
    JDK_JAVA_OPTIONS="-XX:-EnableDynamicAgentLoading" \
    ./mvnw -B test \
        -Dcloudforge.e2e.enabled=true \
        "-Dcloudforge.e2e.agent.jar=$AGENT_JAR" \
        "-Dcloudforge.e2e.gateway.jar=$GATEWAY_JAR" \
        -Dcloudforge.docker.enabled=true

| Module | Tests | Passed | Skipped | Suites |
|---|---:|---:|---:|---:|
| Common | 260 | 260 | 0 | 7 |
| Control Plane | 4015 | 4014 | 1 | 179 |
| Node Agent | 5342 | 5342 | 0 | 86 |
| Gateway | 262 | 262 | 0 | 24 |
| Total | 9879 | 9878 | 1 | 296 |

Failures: 0.

Errors: 0.

The skipped test is GatewayBenchmarkE2eTest, which runs
only through scripts/benchmark-gateway.sh.

| Distributed suite | Tests |
|---|---:|
| CommandExecutionE2eTest | 20 |
| WorkloadLifecycleE2eTest | 5 |
| GatewayE2eTest | 3 |
| DockerWorkloadRuntimeIntegrationTest | 28 |

### Regression duration comparison

| Regression | Tests | Duration |
|---|---:|---:|
| Final Day 03, 2026-12-15 | 9608 | 10 minutes 26 seconds |
| Final Day 04, 2026-12-17 | 9879 | 12 minutes 59 seconds |

Of the 153 seconds of increase, GatewayE2eTest took 95.4
seconds and the gateway module 12.1 seconds. Both durations
were measured once on the same machine.

| Reactor project | Duration |
|---|---:|
| Common | 3.390 seconds |
| Control Plane | 8 minutes 37 seconds |
| Node Agent | 4 minutes 3 seconds |
| Gateway | 12.136 seconds |

### Timing-sensitive test stability

Before the D4.12 push, the gates ran:

| Gate | Result |
|---|---|
| Gateway suite, 30 runs on one CPU | 30/30 |
| Common, Agent and gateway suites, five runs on two CPUs | 5 x 5864 run, 0 failures |
| Distributed E2E gate, three runs | 3 x 28/28 |

During D4.11, one E2E run failed after the host slept for
about eight hours in the middle of a workload test; both
repeats on the same build passed.

### Development database migration

Day 04 added no migration. A pg_dump copy of the
development database was restored into a temporary
PostgreSQL 17 container and started with the Day 04
Control Plane executable.

| Check | Result |
|---|---|
| Dump and restore errors | 0 and 0 |
| Migration history before | V1 to V3, successful |
| Control Plane health | UP after 8965 ms |
| Migration history after | V1 to V4, successful |
| Tables before and after | 6 and 13 |
| Row counts of the six earlier tables | Preserved |

The development database itself was only read. It
remains at V3 with its 2 nodes until the next Control
Plane start applies V4.

### Workload lifecycle demonstration

scripts/demo-workload-lifecycle.sh ran three times against
a temporary PostgreSQL database with the packaged
artifacts.

| Run | Result | Duration |
|---|---|---:|
| 1 | Passed | 50 seconds |
| 2 | Passed | 51 seconds |
| 3 | Passed | 46 seconds |

No operator or enrollment token appeared in the output or
the logs of any run. The demonstration containers and the
temporary databases were removed, and the containers and
volumes of the host were unchanged.

### Scoped security verification

| Security verification | Result |
|---|---:|
| Tracked text files scanned | 658 |
| Private keys, cloud keys or access tokens | 0 |
| Quoted secret-like values outside tests | 1 |
| Quoted secret-like values in tests | 2 |
| Sensitive files tracked or ever added | 0 |
| Migrations changed after their first commit | 0 |
| Whitespace errors in Day 04 changes | 0 |
| Trailing-space lines in tracked text files | 0 |

The value outside tests is the name of the variable
CLOUDFORGE_GATEWAY_TOKEN. The test values are the synthetic
gateway token of a route source test and the duplicate-token
string of a DTO boundary test.

The gateway accepts only a loopback listen address, sends
its token only to the configured Control Plane URL and does
not print it. The Control Plane stores only the SHA-256 hash of
the gateway token. The D4.11 runtime gates found no token in
the gateway or Control Plane logs.

.env.example is the only tracked environment file and holds
a placeholder. .env is ignored by Git.

The workflow requests read access to repository contents,
uses no repository secrets and has no pull_request_target
trigger. Actions are referenced by major version tags.

No dependency or container image scanning is configured.

### Measurement and acceptance limitations

- The measurements describe local development verification,
  not production performance or capacity.
- Automated test counts do not represent code coverage.
- The gateway benchmark runs on request, not in CI; its
  results are in D4.11.
- The gateway runs on the host of the containers and reaches
  only loopback-published ports; cross-node routing is not
  implemented.
- Docker 29.4.1 ran inside a temporary Docker-in-Docker
  container. Its engine did not start on the first attempt
  in the D4.09 and D4.11 gates; each run passed
  when repeated. It started on the first attempt in the
  D4.12 gates.
- The credential scan was heuristic and not a complete
  audit of the Git history.

### Acceptance conclusion

The final Day 04 build, complete regression, migration of
a development database copy, workload lifecycle
demonstration and scoped security verification passed
within the defined implementation scope.


## D5.12 - Broker Benchmark and Final Day 05 Engineering Acceptance

Measured on 2026-12-22 (IST) on a Linux copy of the D5.12 source,
based on main at ccc68ed, the merge of pull request #57. The
copy was not a Git checkout, so the benchmark printed its commit as
unknown.

| Component | Configuration |
|---|---|
| Operating system | Ubuntu 24.04.1 LTS on WSL2, kernel 6.6.87.2 |
| Java runtime | OpenJDK 21.0.13.1 |
| Maven | 3.9.16 |
| Spring Boot | 3.5.16 |
| PostgreSQL | 17.12 |
| Docker Engine | 29.10.0, and 29.4.1 inside a temporary container |
| Docker client, API and Compose | 29.10.1, 1.57 and 5.8.0 |
| Processor | 13th Gen Intel Core i7-1355U, 12 logical processors in WSL |
| Development database | cloudforge |
| Isolated test database | cloudforge_test |

### Broker benchmark method

    ./mvnw -B clean package -DskipTests
    bash scripts/benchmark-broker.sh

The script runs BrokerBenchmarkTest, which starts the packaged
broker as its own process with a temporary data directory on ext4.

| Setting | Value |
|---|---|
| Value | 1024 random bytes, sent as Base64, no key, explicit partition |
| Client | JDK HttpClient, one per thread, HTTP/1.1 keep-alive, on the same machine |
| Warmup and measurement per run | 3 and 10 seconds; the warmup is not counted |
| Runs per setting | 3; the median run and the range of all three are shown |
| Fetch data | 4 partitions with 100000 records each, read 100 records at a time |

Sync always forces every publish before its answer and is the
default. Sync os leaves the write to the operating system. The first
producer writes to partition 0, the next to partition 1 and so on.
Every run counted the stored records and compared them with the
answers.

### Publishing

| Sync | Partitions | Producers | Records per request | Records/s | Range | MiB/s | p50 ms | p95 ms | p99 ms |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| always | 1 | 1 | 1 | 415 | 288 - 427 | 0.41 | 2.23 | 3.70 | 5.69 |
| always | 1 | 4 | 1 | 562 | 555 - 577 | 0.55 | 5.76 | 13.63 | 18.79 |
| always | 1 | 16 | 1 | 571 | 528 - 590 | 0.56 | 23.22 | 49.06 | 58.62 |
| always | 4 | 1 | 1 | 380 | 357 - 412 | 0.37 | 2.34 | 4.06 | 12.06 |
| always | 4 | 4 | 1 | 1202 | 1199 - 1243 | 1.17 | 3.07 | 5.80 | 9.98 |
| always | 4 | 16 | 1 | 1087 | 1007 - 1100 | 1.06 | 13.37 | 27.60 | 36.49 |
| always | 4 | 4 | 100 | 46538 | 45515 - 48788 | 45.45 | 7.16 | 20.23 | 24.96 |
| os | 1 | 1 | 1 | 2072 | 1833 - 2268 | 2.02 | 0.37 | 0.93 | 1.61 |
| os | 1 | 4 | 1 | 4906 | 4744 - 4922 | 4.79 | 0.80 | 1.34 | 1.62 |
| os | 1 | 16 | 1 | 12311 | 12242 - 13268 | 12.02 | 1.03 | 3.09 | 5.04 |
| os | 4 | 1 | 1 | 2139 | 2119 - 2246 | 2.09 | 0.36 | 0.91 | 1.37 |
| os | 4 | 4 | 1 | 5071 | 4848 - 5132 | 4.95 | 0.75 | 1.32 | 1.59 |
| os | 4 | 16 | 1 | 11709 | 11404 - 12217 | 11.43 | 1.13 | 3.21 | 5.67 |
| os | 4 | 4 | 100 | 143174 | 137155 - 144644 | 139.82 | 2.57 | 4.71 | 7.96 |

### Fetching and commits

| Operation | Records per request | Records or commits/s | Range | MiB/s | p50 ms | p95 ms | p99 ms |
|---|---:|---:|---:|---:|---:|---:|---:|
| Fetch, 1 consumer | 100 | 84799 | 70484 - 92289 | 82.81 | 0.87 | 2.46 | 3.83 |
| Fetch, 4 consumers | 100 | 215835 | 214822 - 217532 | 210.78 | 1.78 | 2.46 | 3.79 |
| Fetch, 8 consumers | 100 | 279394 | 270438 - 293221 | 272.85 | 2.48 | 5.47 | 7.70 |
| Commit, 1 consumer | - | 429 | 391 - 456 | - | 2.26 | 3.09 | 4.50 |

Every commit is forced, also with sync os.

### Restart and disk

| Metric | Result |
|---|---:|
| Records and log size | 400000 records, 424000000 bytes |
| Start after SIGKILL to listening, median and range of 3 | 879 ms, 854 - 1085 ms |
| Of it, checking and indexing every record | 580 ms, 545 - 675 ms |
| Disk per 1 KiB record | 1060 bytes, 36.0 bytes more than the value |

### Benchmark limitations

- The numbers describe one laptop with a virtual disk of WSL, not
  production performance or capacity.
- Clients and broker shared the same processors. CPU and memory use
  were not measured.
- Only 1 KiB values without keys were measured.
- Records were fetched from the page cache of the operating system.
- The latency is that of a closed loop: a thread sends its next
  request after the answer of the previous one.
- The restart followed a kill of the process, not a loss of power.

### Source and implementation inventory

| Module | Production Java files | Test-source Java files |
|---|---:|---:|
| Common | 12 | 7 |
| Control Plane | 172 | 188 |
| Node Agent | 90 | 88 |
| Gateway | 44 | 26 |
| Message broker | 41 | 41 |
| Total | 359 | 350 |

Total Java source files: 709, against 627 at the end of Day 04.

Before D5.12, Day 05 changed 92 files with 21293 insertions
and 22 deletions through pull requests #47 to #57.

Day 05 added no database migration.

### Final executable packaging

    ./mvnw -B clean package -DskipTests

Packaging completed in 18 seconds with BUILD SUCCESS.

| Artifact | Size in bytes | Integrity | SHA-256 |
|---|---:|---|---|
| control-plane-0.1.0-SNAPSHOT.jar | 57963822 | Passed | d873aa0bfb06d4dd48d3be6f116c14e5ca9f460b92b1c3732f64bdd862ac8e52 |
| node-agent-0.1.0-SNAPSHOT.jar | 2767096 | Passed | 6e71dc0df2acab3f86a43ae6e05f34e0f13dd606496581803750ce53d2a6cccd |
| gateway-0.1.0-SNAPSHOT.jar | 2599716 | Passed | e6d0557abee4e03b65812665a107cd4c55ea63f538fe7508c1a6b69637d98320 |
| message-broker-0.1.0-SNAPSHOT.jar | 2653861 | Passed | 6424a6e6b0f3db9f402f42f0445b0eb88b39b126dc3f944fb42de662b67ce5a0 |

The broker executable holds 70 CloudForge classes and the bundled
Jackson library. The Control Plane executable holds the four
migrations.

The fingerprints identify the verified local build and do not
establish reproducible builds. The four executables were unchanged
after the regression.

### Complete Linux regression

The regression ran with the packaged Agent and gateway and with the
E2E and Docker tests enabled, with the command of the Day 05 handoff.

| Module | Tests | Passed | Skipped | Suites |
|---|---:|---:|---:|---:|
| Common | 260 | 260 | 0 | 7 |
| Control Plane | 4015 | 4014 | 1 | 179 |
| Node Agent | 5342 | 5342 | 0 | 86 |
| Gateway | 262 | 262 | 0 | 24 |
| Message broker | 905 | 904 | 1 | 37 |
| Total | 10784 | 10782 | 2 | 333 |

Failures: 0.

Errors: 0.

The skipped tests are GatewayBenchmarkE2eTest and
BrokerBenchmarkTest, which run only through their scripts.

| Regression | Tests | Duration |
|---|---:|---:|
| Final Day 04, 2026-12-17 | 9879 | 12 minutes 59 seconds |
| Final Day 05, 2026-12-22 | 10784 | 16 minutes 20 seconds |

### Development database migration

Day 05 added no migration. A pg_dump copy of the development
database was restored into a temporary PostgreSQL 17 container and
started with the Day 05 Control Plane executable.

| Check | Result |
|---|---|
| Dump and restore errors | 0 and 0 |
| Migration history before | V1 to V3, successful |
| Control Plane health | UP after 8362 ms |
| Migration history after | V1 to V4, successful |
| Tables before and after | 6 and 13 |
| Row counts of the six earlier tables | Preserved |

The development database itself was only read. It remains at V3 with
its 2 nodes.

### Demonstrations

| Run | Workload lifecycle | Broker consumer |
|---|---:|---:|
| 1 | Passed, 45 seconds | Passed, 2.2 seconds |
| 2 | Passed, 48 seconds | Passed, 2.0 seconds |
| 3 | Passed, 44 seconds | Passed, 2.0 seconds |

No operator or enrollment token appeared in the output or the logs
of the lifecycle runs. The demonstrations removed what they created,
and the containers and volumes of the host were unchanged.

### Scoped security verification

| Security verification | Result |
|---|---:|
| Tracked text files scanned | 740 |
| Private keys, cloud keys or access tokens | 0 |
| Quoted secret-like values outside tests | 2 |
| Quoted secret-like values in tests | 28 |
| Sensitive files tracked or ever added | 0 |
| Migrations changed after their first commit | 0 |
| Whitespace errors in Day 05 changes | 0 |
| Trailing-space lines in tracked text files | 0 |

The values outside tests are the names of the variables
CLOUDFORGE_GATEWAY_TOKEN and CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH. The
values in tests are synthetic tokens.

The broker accepts only a loopback listen address, configures tokens
only as SHA-256 hashes and never logs record keys or values. .env is
ignored by Git; .env.example is the only tracked environment file and
holds a placeholder. The workflow requests read access to repository
contents and uses no repository secrets.

### Acceptance limitations

- The measurements describe local development verification, not
  production performance or capacity.
- Automated test counts do not represent code coverage.
- The credential scan was heuristic and not a complete audit of the
  Git history.
- No dependency or container image scanning is configured.

### Acceptance conclusion

The final Day 05 build, broker benchmark, complete regression,
migration of a development database copy, demonstrations and scoped
security verification passed within the defined implementation scope.

## D6.11 - Monitoring Baseline

scripts/demo-monitoring.sh was run three times on the development machine
(WSL2 Ubuntu 24.04, 12 CPUs, 7.8 GiB, Docker 29.10.0) with the
packaged services, one Node Agent and a temporary PostgreSQL 17. Each
run deployed three nginx:alpine applications at the same time with
the image already present, and one image that does not exist. Run 3
used the source as merged with D6.10.

### Deployment duration

Time from the creation of the start command to its result, from the
deployment API:

| Run | Deployment 1 | Deployment 2 | Deployment 3 | Histogram mean |
|---|---:|---:|---:|---:|
| 1 | 3.024 s | 5.276 s | 7.258 s | 5.186 s |
| 2 | 4.494 s | 6.421 s | 8.643 s | 6.519 s |
| 3 | 2.600 s | 4.993 s | 7.207 s | 4.933 s |

The three start commands of a run finish about 2 s apart, because
one Node Agent runs them one after another. The slowest of the nine
deployments took 8.643 s.

### Alert threshold

The duration histogram has buckets at 1, 5, 15, 30 and 60 s, so
histogram_quantile cannot tell values within one bucket apart.
CloudForgeDeploymentSlow fires when the 95th percentile over 15
minutes stays above 15 s for 15 minutes: the next bucket above the
slowest measured deployment, about 1.7 times its duration. The other
rules count failures or missing data and need no duration baseline.

### Observed against known operations

| Signal | Known | Observed in all three runs |
|---|---:|---:|
| Deployments started | 3 | 3 |
| Deployments failed (missing image) | 1 | 1 |
| Nodes ready | 1 | 1 |
| Workloads running | 3 | 3 |
| Gateway requests forwarded | 5 | 5 |
| Gateway requests without a route | 3 | 3 |
| Broker requests without a token | 2 | 2 |
| Audit write failures | 0 | 0 |

After the broker stopped, its target turned down and the alert
CloudForgeTargetDown appeared while the Control Plane and the gateway
stayed up.

### Limitations

- Six deployments on one laptop are a starting point, not a
  production baseline; images were already present, so pull time is
  not included.
- One Node Agent runs commands one after another, so concurrent
  deployments queue.

## D6.12 - Final Day 06 Engineering Acceptance

Measured on 2026-12-23 (IST) on a Linux copy of the D6.11 source, the
content of main at 3649831, the merge of pull request #69.

| Component | Configuration |
|---|---|
| Operating system | Ubuntu 24.04.1 LTS on WSL2, kernel 6.6.87.2 |
| Java runtime | OpenJDK 21.0.13.1 |
| Maven | 3.9.16 |
| Spring Boot | 3.5.16 |
| PostgreSQL | 17.12, platform and disposable managed instances |
| Docker Engine | 29.10.0 |
| Processor | 13th Gen Intel Core i7-1355U, 12 logical processors in WSL |
| Isolated test database | cloudforge_test |

### Packaging and regression

| Measurement | Result |
|---|---:|
| Clean packaging of the five modules | 16 seconds |
| Complete regression with E2E, Docker and managed database tests | 13 minutes 6 seconds |
| Tests run | 11078 |
| Tests passed | 11076 |
| Skipped | 2, the gateway and broker benchmarks |
| Test suites | 367 |

| Module | Tests | Suites |
|---|---:|---:|
| Common | 260 | 7 |
| Control Plane | 4288 | 209 |
| Node Agent | 5342 | 86 |
| Gateway | 273 | 26 |
| Message broker | 915 | 39 |

The Control Plane count holds 28 distributed E2E tests and 62
managed database tests in 7 suites, the Node Agent count 28 real
Docker runtime tests. The four executables had the same SHA-256
after the regression as before.

| Executable | Bytes |
|---|---:|
| control-plane-0.1.0-SNAPSHOT.jar | 60526716 |
| node-agent-0.1.0-SNAPSHOT.jar | 2767096 |
| gateway-0.1.0-SNAPSHOT.jar | 2610698 |
| message-broker-0.1.0-SNAPSHOT.jar | 2661973 |

### Migration of a copy of the development database

The development database was copied with pg_dump into a temporary
PostgreSQL 17 container; the development database itself was only
read and stayed at V3 with 2 nodes.

| Measurement | Result |
|---|---|
| Versions before and after | V1 to V3, then V1 to V8, all successful |
| Application tables | 6 before, 18 after |
| Rows of the six earlier tables | Preserved: 2 nodes, 2 enrollment tokens, 2 node credentials, 12 node metrics |
| Control Plane health UP after the start, migrations included | 8933 ms |
| Liveness and readiness | 200 and 200 |

### Demonstrations

| Demonstration | Runs | Duration per run |
|---|---:|---|
| Workload lifecycle | 3/3 | 46 s, 47 s, 47 s |
| Broker consumer | 3/3 | 1984 ms, 2230 ms, 2047 ms |
| Monitoring | 1/1 | 121 s |

The monitoring demonstration matched every known operation again.
Its three deployments took 2.917 s, 5.159 s and 7.278 s, below the
slowest of the D6.11 baseline, 8.643 s, so the 15 s threshold of
CloudForgeDeploymentSlow stays.

### Limitations

- One laptop and one run of each step; the durations include the
  start of the JVMs and containers.
- The RAID 1 prototype was not repeated; its evidence is the run of
  D6.08.
- No production capacity or high availability is measured.

## D7.08 - Release Performance Benchmark

Measured on 2026-12-24 (IST) on the development machine, with nothing
else running. scripts/benchmark-release.sh ran three times on the
source of commit 3813b1e (the merge of D7.07) with the script of this
task; scripts/benchmark-gateway.sh and scripts/benchmark-broker.sh ran
three times each on commit 8342256, whose source tree is the same.
Every run started from a fresh stack and counted its errors; a run with
any error fails. Percentiles are nearest rank over the samples of one
run. The tables show the median of the three runs and the range of the
three medians.

### Protocol

| Item | Value |
|---|---|
| Machine | 13th Gen Intel Core i7-1355U, 12 logical processors and 7785 MiB in WSL2 |
| Operating system | Ubuntu 24.04.1 LTS on WSL2, kernel 6.6.87.2, ext4 |
| Java | OpenJDK 21.0.13.1 |
| Docker | Engine 29.10.0, client 29.10.1 installed as a snap, API 1.57, Compose 5.8.0 |
| Images | The three release images built from the source on eclipse-temurin:21-jre pinned by digest; postgres:17 pinned by digest; workloads nginx:alpine sha256:25a0ee122bb0... |
| Configuration | infrastructure/release/compose.yml with the profile managed and its defaults: broker sync always, provisioning enabled, a monitoring token set; one Node Agent on the host with its defaults: idle command poll 2 s, status report 15 s |
| Client | curl on the same machine; one connection at a time unless parallel is stated |

| Measure | Workload | Warmup, not counted | Samples per run |
|---|---|---|---:|
| Deployment start and stop | 33 deployments of nginx:alpine (100 millicores, 32 MiB), each started and stopped, one after another; the client polls the deployment every 20 ms | first 3 | 30 |
| Command wait and execution | From PostgreSQL, for the same commands: created until claimed, claimed until the result | first 3 | 30 |
| Restart | 30 restarts of one deployment with a published port | first 3 | 27 |
| Agent restart | SIGKILL of the Agent and a start with its stored identity while the workload runs, 6 times | first 1 | 5 |
| Reads | GET /api/v1/deployments/{id}: 500 one after another, then 6000 each with 1, 4 and 16 in parallel (curl --parallel) | first 50; 200 at 16 in parallel | 450; 6000 per level |
| Requests | GET / of the workload, directly and through the gateway, 1000 at 40 a second | first 50 | 950 |
| Broker | Publish of one record of 768 bytes (1024 in Base64), fetch of one record, commit of one offset; 500 each, one partition | first 50 | 450 |
| Managed databases | 3 databases of 32 MiB, one after another, and credentials for each | none | 3 |
| Metrics | 110 scrapes of each metrics endpoint; then the gateway requests again while all three endpoints are scraped 5 times a second | first 10 | 100 |
| Resources | docker stats of every container and the resident memory of the Agent, sampled without pause (about one sample in 2 s): 10 s idle, during the reads, during the gateway requests; the CPU of the Agent is its CPU time over each phase | | |

### Core measures

| Measure | Samples per run | p50, median of 3 | p50 range | p95, median | p99, median | Highest max | Errors |
|---|---:|---:|---:|---:|---:|---:|---:|
| deployment start, client wait | 30 | 4637.0 ms | 4618.0 - 4657.0 | 5512.0 ms | 5733.0 ms | 5941.0 ms | 0 |
| deployment stop, client wait | 30 | 3807.0 ms | 3763.0 - 3955.0 | 4462.0 ms | 4686.0 ms | 4830.0 ms | 0 |
| WORKLOAD_START, stored until claimed | 30 | 1942.8 ms | 1937.5 - 1950.8 | 1989.5 ms | 1992.6 ms | 2000.1 ms | 0 |
| WORKLOAD_START, claimed until the result | 30 | 2556.9 ms | 2553.4 - 2572.4 | 3478.5 ms | 3680.9 ms | 3902.5 ms | 0 |
| WORKLOAD_STOP, stored until claimed | 30 | 1950.8 ms | 1949.6 - 1952.4 | 1986.1 ms | 1989.1 ms | 2004.1 ms | 0 |
| WORKLOAD_STOP, claimed until the result | 30 | 1736.6 ms | 1689.8 - 1912.5 | 2418.1 ms | 2591.4 ms | 2786.8 ms | 0 |
| deployment restart, client wait | 27 | 5683.0 ms | 5620.0 - 5856.0 | 6487.0 ms | 6569.0 ms | 6680.0 ms | 0 |
| Agent restart until its first heartbeat is accepted | 5 | 901.0 ms | 870.0 - 917.0 | 999.0 ms | 999.0 ms | 1157.0 ms | 0 |
| Agent restart until reconciled with a running workload | 5 | 12278.0 ms | 12088.0 - 12293.0 | 12880.0 ms | 12880.0 ms | 13285.0 ms | 0 |
| deployment read | 450 | 4.4 ms | 4.3 - 4.6 | 8.6 ms | 11.7 ms | 18.9 ms | 0 |
| deployment read, 1 in parallel | 6000 | 4.4 ms | 4.3 - 4.4 | 13.2 ms | 21.3 ms | 44.7 ms | 0 |
| deployment read, 4 in parallel | 6000 | 7.9 ms | 7.0 - 8.7 | 11.9 ms | 14.6 ms | 50.0 ms | 0 |
| deployment read, 16 in parallel | 6000 | 10.8 ms | 10.6 - 11.6 | 18.1 ms | 24.7 ms | 52.7 ms | 0 |
| request directly to the workload at 40/s | 950 | 1.3 ms | 1.3 - 1.4 | 2.4 ms | 2.8 ms | 4.9 ms | 0 |
| request through the gateway at 40/s | 950 | 4.3 ms | 4.1 - 4.4 | 7.7 ms | 10.3 ms | 24.8 ms | 0 |

| Reads of one deployment | Requests per run | Requests/s, median of 3 | Range | Errors |
|---|---:|---:|---:|---:|
| deployment read, 1 in parallel | 6000 | 175.4 | 173.3 - 179.6 | 0 |
| deployment read, 4 in parallel | 6000 | 485.0 | 444.4 - 485.2 | 0 |
| deployment read, 16 in parallel | 6000 | 1352.6 | 1208.5 - 1397.3 | 0 |

A deployment start is the client wait from the request to the
operation shown as SUCCEEDED. It is the claim wait, the execution on
the Agent and the polling of the client together: the median start
took 4618 to 4657 ms across the three runs, against a claim wait of
1938 to 1952 ms and an execution of 2553 to 2572 ms.

The claim wait sits just below 2 s in every run, with a p99 at 2 s.
The Agent polls every 2 s while it is idle; after a result it polls
once more at once, finds nothing and sleeps the whole interval. The
benchmark sends each request right after the previous result, so each
command arrived just after an idle poll. This is therefore the upper
bound of the wait that the poll interval allows; a command arriving at
a random moment waits between 0 and 2 s.

After a restart the Agent's first heartbeat was accepted after
870 to 917 ms; the Control Plane accepted an inventory without
reconciliation after 12088 to 12293 ms. The node then held 34
containers, because a stop keeps the container. See the bottlenecks
below.

Through the gateway a request took 4.1 to 4.4 ms at the median, against
1.3 to 1.4 ms directly to the workload. Reads of one deployment
reached 173 to 180 requests a second one at a time, 444 to 485 with 4 in
parallel and 1208 to 1397 with 16 in parallel.

### Resource use

| Phase | Process | Median CPU sample, median of 3 | Highest CPU sample, median of 3 | Range | Highest memory, median of 3 | Range |
|---|---|---:|---:|---:|---:|---:|
| idle | control-plane | 0.9% | 7.0% | 3.0 - 7.4 | 486.9 MiB | 465.9 - 492.2 |
| idle | gateway | 0.9% | 1.7% | 1.1 - 1.8 | 99.5 MiB | 97.9 - 100.3 |
| idle | managed-postgres | 0.0% | 6.1% | 3.5 - 6.9 | 33.7 MiB | 33.7 - 38.5 |
| idle | message-broker | 0.2% | 0.2% | 0.2 - 0.2 | 58.0 MiB | 57.7 - 58.1 |
| idle | node-agent | 4.4% (average over the phase) | - | - | 109.8 MiB | 109.3 - 109.8 |
| idle | postgres | 0.4% | 7.2% | 0.6 - 8.1 | 56.1 MiB | 55.8 - 56.5 |
| reads | control-plane | 56.3% | 350.3% | 250.1 - 355.9 | 520.8 MiB | 507.4 - 522.8 |
| reads | gateway | 0.8% | 9.4% | 8.1 - 13.9 | 101.1 MiB | 99.2 - 101.8 |
| reads | managed-postgres | 0.0% | 14.6% | 9.3 - 19.4 | 38.0 MiB | 34.1 - 38.3 |
| reads | message-broker | 0.1% | 8.3% | 8.0 - 9.6 | 58.4 MiB | 58.1 - 61.4 |
| reads | node-agent | 2.6% (average over the phase) | - | - | 113.1 MiB | 112.7 - 114.5 |
| reads | postgres | 23.6% | 162.7% | 123.3 - 169.2 | 78.2 MiB | 77.0 - 78.2 |
| gateway | control-plane | 1.9% | 20.7% | 9.4 - 23.6 | 528.7 MiB | 510.2 - 537.6 |
| gateway | gateway | 27.9% | 38.1% | 36.9 - 41.2 | 163.2 MiB | 163.0 - 163.7 |
| gateway | managed-postgres | 0.0% | 11.6% | 7.6 - 14.0 | 33.8 MiB | 33.7 - 37.4 |
| gateway | message-broker | 0.2% | 5.9% | 5.5 - 10.2 | 58.7 MiB | 58.5 - 59.3 |
| gateway | node-agent | 2.2% (average over the phase) | - | - | 122.3 MiB | 122.0 - 124.5 |
| gateway | postgres | 0.5% | 7.0% | 6.4 - 10.7 | 78.7 MiB | 78.5 - 79.1 |

docker stats reports CPU as a share of one processor, so 100% is one
of the 12. The highest sample is a single moment and the median sample
is typical for the phase.

### Optional measures

| Measure | Samples per run | p50, median of 3 | p50 range | p95, median | p99, median | Highest max | Errors |
|---|---:|---:|---:|---:|---:|---:|---:|
| metrics scrape of the control-plane | 100 | 5.3 ms | 5.1 - 5.5 | 10.8 ms | 13.9 ms | 23.2 ms | 0 |
| metrics scrape of the gateway | 100 | 1.3 ms | 1.1 - 1.4 | 2.6 ms | 3.5 ms | 5.4 ms | 0 |
| metrics scrape of the broker | 100 | 1.5 ms | 1.5 - 1.6 | 2.5 ms | 3.1 ms | 4.3 ms | 0 |
| request through the gateway at 40/s while metrics are scraped | 950 | 3.7 ms | 3.6 - 3.7 | 6.5 ms | 8.1 ms | 25.5 ms | 0 |
| broker publish of one record of 768 bytes | 450 | 4.3 ms | 4.2 - 4.3 | 9.1 ms | 14.0 ms | 22.7 ms | 0 |
| broker fetch of one record | 450 | 1.1 ms | 1.1 - 1.2 | 2.4 ms | 3.9 ms | 9.9 ms | 0 |
| broker commit of one offset | 450 | 4.0 ms | 3.9 - 4.2 | 10.1 ms | 18.0 ms | 40.3 ms | 0 |
| managed database, request until READY | 3 | 1903.4 ms | 1850.7 - 1951.8 | 1938.5 ms | 1938.5 ms | 1963.6 ms | 0 |
| managed database credentials | 3 | 37.3 ms | 34.0 - 50.8 | 52.1 ms | 52.1 ms | 69.6 ms | 0 |

The release stack runs the broker with sync always, so every publish
and commit above waits for its fsync. The slowest managed database was READY
1964 ms after the request.

With all three metrics endpoints scraped five times a second, the
gateway requests took 3.6 to 3.7 ms at the median against 4.1 to 4.4 ms
without scraping, so scraping added no measurable time at this load.
The scraped run came second, after the gateway had already answered
1000 requests, which may explain why it was not slower; it is not a
gain from scraping. The metrics are counted on every request whether
or not an endpoint is scraped, and these runs cannot separate that
cost from the rest of the request.

Gateway, with the D4.11 settings (16 client threads in the test
process, 5 s warmup and 20 s of measurement per mode, two nginx
backends, health probes every second):

| Mode | Requests/s, median of 3 | Range | p50 | p95 | p99 | Errors |
|---|---:|---:|---:|---:|---:|---:|
| direct | 881.1 | 830.8 - 911.0 | 2.752 ms | 89.903 ms | 95.079 ms | 0 |
| round-robin | 1213.3 | 1116.5 - 1300.3 | 7.396 ms | 56.645 ms | 71.215 ms | 0 |
| active-backup | 701.6 | 689.4 - 717.1 | 8.453 ms | 83.458 ms | 92.794 ms | 0 |
| rate-limited | 9909.6 | 8957.0 - 10306.7 | 1.136 ms | 4.412 ms | 7.913 ms | 0 |

| Check | Run 1, run 2, run 3 |
|---|---|
| Round robin, requests to the first and second backend | 17486/17485; 16371/16371; 15643/15643 |
| Active-backup, requests to the primary and backup | 18487/0; 18093/0; 18418/0 |
| Rate limit, accepted of the upper bound, share and refused | 6791 of bound 6826 share 0.9949 refused 199368; 6332 of bound 6365 share 0.9948 refused 191938; 5831 of bound 5861 share 0.9948 refused 173384 |
| Failover under load: pause to UNHEALTHY, unpause to HEALTHY, requests succeeded and failed | unhealthy 3435 healthy 1523 ok 7844 failed 8; unhealthy 3460 healthy 1506 ok 9295 failed 8; unhealthy 3430 healthy 1515 ok 6809 failed 8 |

The 8 failed requests of each failover run were sent to the paused
primary before it was reported UNHEALTHY; the gateway does not retry.

Broker, with the D5.12 settings (1024-byte values, 3 s warmup and 10 s
of measurement, each setting three times per run; the median of the
three runs and the range of all nine):

| Sync | Partitions | Producers | Records per request | Records/s, median of 3 runs | Range of all 9 | p50 | p99 | Errors |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| always | 1 | 1 | 1 | 235 | 144 - 302 | 3.78 ms | 13.20 ms | 0 |
| always | 1 | 4 | 1 | 398 | 133 - 440 | 8.01 ms | 29.19 ms | 0 |
| always | 1 | 16 | 1 | 413 | 360 - 453 | 30.24 ms | 89.86 ms | 0 |
| always | 4 | 1 | 1 | 291 | 180 - 313 | 3.02 ms | 9.82 ms | 0 |
| always | 4 | 4 | 1 | 837 | 689 - 855 | 4.17 ms | 13.61 ms | 0 |
| always | 4 | 16 | 1 | 755 | 643 - 853 | 17.40 ms | 51.92 ms | 0 |
| always | 4 | 4 | 100 | 43875 | 36442 - 49763 | 8.10 ms | 24.86 ms | 0 |
| os | 1 | 1 | 1 | 1303 | 958 - 1640 | 0.53 ms | 3.30 ms | 0 |
| os | 1 | 4 | 1 | 3425 | 2830 - 4365 | 0.89 ms | 3.08 ms | 0 |
| os | 1 | 16 | 1 | 9384 | 8442 - 12179 | 1.33 ms | 6.57 ms | 0 |
| os | 4 | 1 | 1 | 1481 | 1190 - 1662 | 0.50 ms | 2.62 ms | 0 |
| os | 4 | 4 | 1 | 3835 | 3468 - 4536 | 0.89 ms | 2.90 ms | 0 |
| os | 4 | 16 | 1 | 8840 | 8005 - 10785 | 1.34 ms | 7.38 ms | 0 |
| os | 4 | 4 | 100 | 132848 | 121645 - 152718 | 2.58 ms | 8.41 ms | 0 |

| Operation | Records or commits/s, median of 3 runs | Range of all 9 | p50 | p99 | Errors |
|---|---:|---:|---:|---:|---:|
| fetch 1 | 73983 | 45143 - 84129 | 0.99 ms | 5.48 ms | 0 |
| fetch 4 | 170712 | 158381 - 185332 | 2.04 ms | 5.66 ms | 0 |
| fetch 8 | 249315 | 224614 - 252102 | 2.84 ms | 8.11 ms | 0 |
| commit 1 | 300 | 256 - 326 | 3.02 ms | 7.81 ms | 0 |

Start after SIGKILL with 400000 records, median and range per run:
1268(962-1500) ms (logs checked 877(588-896) ms); 1069(962-1108) ms (logs checked 645(578-678) ms); 1146(1023-1250) ms (logs checked 751(611-786) ms).

### Repeat and compare

Every measure ran three times with fresh stacks; the ranges above show
the spread. To compare with D4.11 and D5.12 under the same conditions,
their commits were built and run again in the same session,
interleaved with the current source, after the runs above:

| Mode | D4.11 report, 2026-12-17 | D4.11 commit a9314ce today, 2 runs | Current source today, 2 runs |
|---|---:|---:|---:|
| direct | 886.7 | 902.8, 1004.1 | 934.9, 875.1 |
| round-robin | 322.8 | 1155.7, 1192.2 | 1170.1, 1198.5 |
| active-backup | 400.6 | 750.5, 782.4 | 706.1, 751.6 |
| rate-limited | 1508.9 | 11306.7, 10657.0 | 10480.2, 10182.8 |

| Setting, records or commits a second | D5.12 report, 2026-12-22 | D5.12 commit 409d980 today | Current source today | Today, current against D5.12 commit |
|---|---:|---:|---:|---:|
| publish, sync always, 1 partition, 1 producer, 1 per request | 415 | 264 | 232 | -12% |
| publish, sync always, 1 partition, 4 producers, 1 per request | 562 | 490 | 386 | -21% |
| publish, sync always, 1 partition, 16 producers, 1 per request | 571 | 470 | 402 | -14% |
| publish, sync always, 4 partitions, 1 producer, 1 per request | 380 | 306 | 286 | -6% |
| publish, sync always, 4 partitions, 4 producers, 1 per request | 1202 | 777 | 854 | +10% |
| publish, sync always, 4 partitions, 16 producers, 1 per request | 1087 | 694 | 746 | +8% |
| publish, sync always, 4 partitions, 4 producers, 100 per request | 46538 | 36044 | 42769 | +19% |
| publish, sync os, 1 partition, 1 producer, 1 per request | 2072 | 1260 | 1452 | +15% |
| publish, sync os, 1 partition, 4 producers, 1 per request | 4906 | 3459 | 3634 | +5% |
| publish, sync os, 1 partition, 16 producers, 1 per request | 12311 | 9320 | 9448 | +1% |
| publish, sync os, 4 partitions, 1 producer, 1 per request | 2139 | 1446 | 1243 | -14% |
| publish, sync os, 4 partitions, 4 producers, 1 per request | 5071 | 3669 | 3775 | +3% |
| publish, sync os, 4 partitions, 16 producers, 1 per request | 11709 | 8395 | 8655 | +3% |
| publish, sync os, 4 partitions, 4 producers, 100 per request | 143174 | 118993 | 126194 | +6% |
| fetch, 1 consumer | 84799 | 73751 | 74088 | +0% |
| fetch, 4 consumers | 215835 | 174478 | 168718 | -3% |
| fetch, 8 consumers | 279394 | 280770 | 248442 | -12% |
| commit, 1 consumer | 429 | 369 | 371 | +1% |

The D4.11 commit run today matches the current source within the
spread of the runs, in every mode. The lower D4.11 figures therefore
came from the conditions of that measurement, not from the code; those
conditions were not recorded and are not known. The broker shows the
same: the D5.12 commit run today is below the D5.12 report too, and
the current source differs from it by -21% to +19%, in both
directions, which one run per commit cannot separate from the spread
of the runs. The only broker change since D5.12 is the metrics
counters.

D6.11 measured deployments started three at a time with packaged
services, not the release stack, so its durations are not compared.

### Bottlenecks

1. Reconciliation after an Agent restart grows with the containers of
   the node. DockerWorkloadRuntime.list runs docker container ls and
   then one docker container inspect per container, one after another,
   and each call of the Docker client took about 352 ms on this
   machine. The listing alone, measured with stopped containers created
   for it:

| Containers | One inspect per container, as list() does | One inspect for all of them |
|---:|---:|---:|
| 1 | 656 ms (589 to 720) | 642 ms (613 to 686) |
| 8 | 3331 ms (2949 to 3585) | 656 ms (638 to 716) |
| 34 | 11601 ms (10783 to 13481) | 698 ms (623 to 776) |

   With 34 containers this matches the 12088 to 12293 ms measured
   until reconciliation. One inspect call for all containers stayed
   below a second. Changing the Agent is not a defect fix under the
   release scope (ADR-235), so it is recorded as a known limitation.
2. The idle command poll of 2 s sets the claim wait of every command,
   and a start, stop or restart cannot finish faster than its claim.
3. A request through the gateway took 4.1 to 4.4 ms against 1.3 to 1.4 ms
   directly at this rate. The gateway was the busiest process during
   the gateway requests, with a median CPU sample of 26 to 29%.
4. With sync always, a publish of single records waits for its fsync:
   235 to 837 records a second against 1303 to 9384 with sync os,
   by setting. Batches of 100 records reached 43875 records a
   second with sync always.
5. Reads load the Control Plane and PostgreSQL. During the parallel
   reads the highest CPU sample of the Control Plane was
   250 to 356% and of PostgreSQL 123 to 169%, while the other
   services stayed near idle; the machine was not saturated, so these
   runs do not show the limit of the reads.

### Performance gate

No performance gate was agreed in D7.00 or in the release design:
ADR-235 does not count performance as a blocker, and ADR-215 set no
thresholds for the broker. The measurements block nothing; they
describe this machine.

### Limitations

- One laptop; the client, the Agent, the stack and the workloads shared
  its processors. The numbers are not production capacity.
- The Docker client is installed as a snap on this machine, and one
  call of it took about 352 ms; the Agent's command and
  reconciliation times depend on it.
- Images were present before the runs, so no pull time is included.
- The deployment, restart and Agent restart measures run one at a time;
  concurrent deployments queue on the one Agent (see D6.11 and D7.07).
- The comparison with D4.11 and D5.12 used two runs and one run per
  commit; it shows that the report figures of those days are not
  comparable, not a precise difference.
- The metrics cost is visible only as the difference between two runs
  of 950 requests at 40 a second.

## D8.10 - Cost of the Dashboard Overview

ADR-241 left the cost of GET /api/v1/overview to be measured with the
dashboard: its commands per day scan the commands created in the
window, which has no index of its own.

### Protocol

- The packaged Control Plane of the D8.09 tree (the code of release
  1.1.0 apart from the version) on a temporary PostgreSQL 17 on tmpfs,
  on the development laptop (WSL2, 12 processors), on 2026-12-30.
- One READY node and NO_OP commands with status SUCCEEDED, created at
  random times spread over the last 90 days, at 0, 100 000 and
  1 000 000 stored commands; ANALYZE after each insert.
- At each size: 5 warm-up requests, then 30 requests one after the
  other with the operator token, at days=14 (the default of the
  dashboard) and days=90 (the largest window); times measured by curl.
- EXPLAIN (ANALYZE, BUFFERS) of the commands per day at days=90 and of
  the failed-command alert.

### Results

| Stored commands | Table and indexes | days=14 p50 / p95 / max | days=90 p50 / p95 / max |
|---:|---:|---:|---:|
| 0 | 72 kB | 23.5 / 35.9 / 73.3 ms | 20.4 / 31.5 / 44.7 ms |
| 100 000 | 33 MB | 52.8 / 96.9 / 137.3 ms | 98.3 / 167.4 / 202.9 ms |
| 1 000 000 | 323 MB | 203.9 / 274.4 / 387.8 ms | 500.9 / 583.1 / 1029.3 ms |

All 180 timed requests answered 200, and the Control Plane logged no
error.

| Query at 1 000 000 commands | Plan | Time |
|---|---|---:|
| Commands per day, days=90 | Sequential scan of commands, 995 451 rows, sort spilled to temporary files | scan 345 ms |
| Failed-command alert, last 24 hours | Parallel sequential scan of commands, the leader and 2 workers, 0 rows | 52.7 ms |

### Reading

The overview grows with the number of stored commands, as ADR-241
expected: the commands per day read every command of the window, and
the failed-command alert reads the whole table to find the failed and
expired ones of the last day. At 100 000 commands it answers in about
0.1 s; at 1 000 000, about 0.2 s for the 14 days the dashboard shows
by default and 0.5 s for 90 days. The dashboard reads it once a minute
and on Refresh, so this is acceptable for one host; 1 000 000
commands in 90 days is about 11 000 a day.

An index on commands (created_at), and one on the failed and expired
commands, would make both reads depend on the window instead of the
table. That needs migration V9 and is left for after release 1.1.0,
which adds no migration.

### Limitations

- One laptop, one client, requests one after the other; no
  concurrent readers.
- Synthetic commands of one type on one node; real commands have
  larger payloads, so the table is larger for the same count.
- PostgreSQL on tmpfs with its default settings; on a disk, a cold
  cache adds read time.
