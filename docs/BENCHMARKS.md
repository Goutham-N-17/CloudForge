# CloudForge Performance Benchmarks

## Application Benchmarks

No formal application performance benchmarks have
been conducted yet.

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
- Gateway request throughput.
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
