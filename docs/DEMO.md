# CloudForge Release Demonstration

scripts/demo-release.sh walks through the release on one Linux host in
about a minute and a half and can be repeated as often as wanted. It starts
its own release stack, narrates each step with the real output, states
what each step expects and exits with 1 if anything is not as
expected. It removes everything it created at the end. A recorded
video is not part of the release; the script is the reproducible
demonstration.

## Run it

Prerequisites: Linux x86_64, Docker Engine 29 with Compose v2, Java 21,
curl, python3, openssl and ss, and free ports 18380, 18390 to 18393
and 15535 (each can be changed with the DEMO_* variables at the top of
the script).

```bash
./mvnw -B clean package -DskipTests
bash scripts/demo-release.sh
```

The tokens and the database password are generated for the run, kept
in a private temporary folder and never printed; step 8 checks that
none of them appears in the service logs.

## What it shows

| Step | What happens | Expected |
|---|---|---|
| 1. Release stack | Builds the three images from the packaged jars and starts PostgreSQL, Control Plane, gateway and broker with Compose under the project cloudforge-demo | Every container healthy; Control Plane readiness, gateway and broker health 200 |
| 2. Enrollment | scripts/cloudforge.sh enroll issues a one-time token inside the Control Plane container and starts a Node Agent on the host | The Agent enrolls and sends heartbeats |
| 3. Deployments | Two nginx:alpine backends of demo/web, 250 millicores and 64 MiB each, with published ports; the CLI waits for the node to report the start | Both start in one attempt; Docker enforces the CPU and memory limits; the status shows desired and observed RUNNING |
| 4. Gateway | Requests to /apps/demo/web on the gateway | 20 requests split 10 and 10 over the two backends (round robin) |
| 5. Rate limit | 300 requests at once from one client | Requests above the limit answered 429 with Retry-After; no other errors |
| 6. Failover | The first deployment is stopped through the CLI | The gateway keeps answering; the next 10 requests all reach the second backend; the first starts again on restart |
| 7. Broker | A topic owned by the client demo-client; three records published and fetched in order; offset 2 committed for the group demo-readers; the broker restarted | The committed offset survives the restart and the group resumes at order-3 |
| 8. Cleanup | Deployments stopped, Agent stopped, stack and volumes removed, images deleted | No secret in the logs; no container or volume of the project left |

## Measured runs

Three runs of the final script on 2026-12-28, on the development
machine (WSL2 Ubuntu 24.04, 12 processors, Docker 29.10.0), with jars
built from main at b4b33bd and the scripts and Dockerfiles of D7.11:

| Run | Expectations met | Whole run | Stack healthy after | Burst: 200 / 429 | Failover converged |
|---|---:|---:|---:|---:|---:|
| 1 | 23 of 23 | 93 s | 25 s | 111 / 189 | 2 s |
| 2 | 23 of 23 | 95 s | 27 s | 111 / 189 | 2 s |
| 3 | 23 of 23 | 100 s | 28 s | 113 / 187 | 2 s |

The split of the burst depends on timing: the limiter admits a burst
of requests and then refills at a fixed rate, so how many requests
arrive before the refill differs between runs. Every expectation was
met in every run. Images were cached by Docker after the first
build of the session; a first build also downloads the base image.

## Going further

- scripts/verify-release.sh checks the same paths and more (managed
  databases, audit, metrics, restart with data, backup and restore)
  as 114 checks.
- scripts/verify-faults.sh injects one failure at a time and measures
  the recovery; the figures are in docs/OPERATIONS.md.
- The earlier demonstrations of single subsystems remain:
  demo-workload-lifecycle.sh, demo-broker-consumer.sh,
  demo-monitoring.sh and, run by hand as root, the experimental
  demo-raid-redundancy.sh.
