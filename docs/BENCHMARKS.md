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
