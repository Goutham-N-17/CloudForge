# CloudForge Portfolio Notes

Truthful material for a resume and an interview. Every figure below
was measured in this repository and names its source; none is an
estimate. Repository: https://github.com/Goutham-N-17/CloudForge
(private). Release v1.1.0:
https://github.com/Goutham-N-17/CloudForge/releases/tag/v1.1.0; the
first release, v1.0.0:
https://github.com/Goutham-N-17/CloudForge/releases/tag/v1.0.0.

## What CloudForge is

A small platform-as-a-service built from scratch in Java 21: a Spring
Boot Control Plane with PostgreSQL schedules containers onto Linux
hosts through Node Agents, an HTTP gateway balances and rate-limits
traffic to them, and a persistent message broker gives applications
partitioned topics with consumer-group offsets. Optional services
provision PostgreSQL databases for projects and export metrics. It
runs on one host as a Docker Compose release stack, with the Agent as
a host process.

It is a development-stage platform, not a production-hardened PaaS:
it has no TLS of its own and no multi-node high availability. Since
release 1.1.0 an operator can run it from a web dashboard.

## Resume bullets

- Built a container orchestration platform in Java 21 and Spring Boot
  (Control Plane, Node Agent, HTTP gateway, persistent message broker;
  five Maven modules, PostgreSQL 17 with eight Flyway migrations).
- Designed a durable command engine with leases, bounded retries and
  stale-result rejection, so commands survive Agent crashes: after an
  Agent was killed and restarted, its node was reconciled in 1 to 2 s
  and the waiting command completed 3 to 4 s later (fault tests,
  D7.06).
- Implemented capacity-aware scheduling with CPU, memory and port
  reservations in the deployment transaction and idempotent requests;
  concurrency tests race deployments for CPU and for one host port
  from a barrier (105 checks, D7.07).
- Wrote a reverse proxy with round robin, active-backup, health
  checks and per-client token-bucket rate limits; it stops sending to
  a failing backend within 3 s (D7.06) and served 1213 requests a
  second round robin over two nginx backends on a laptop, 0 errors
  (median of 3 runs, D7.08).
- Built an append-only, partitioned message broker with crash
  recovery of torn records and consumer-group offsets: 4.3 ms p50 to
  publish one 768-byte record with fsync and 126,194 records a second
  in batches of 100 without fsync per write (D7.08).
- Verified the system with 11,109 automated tests (0 failures; the 85
  skipped in the main run each run in their own gate), 28 distributed
  end-to-end scenarios with real Agent processes and 28 real Docker
  runtime tests on two Docker versions (D7.12).
- Set up CI/CD on GitHub Actions: actions pinned by commit, coverage
  reports, an offline dependency and secret scan, jars byte-identical
  between a local git checkout and CI, and a delivery workflow that
  publishes images by digest only from tested jars and verifies them
  on a fresh runner (D7.09, D7.10).
- Built the web dashboard in React and TypeScript on a read-only API
  of the Control Plane: 97 unit tests and 8 browser tests that run it
  in Chromium against the release stack, in CI and again on the
  published images; served by an unprivileged nginx image with a
  strict content security policy and 0 vulnerabilities in its scan at
  the release, the token kept in page memory only (D8.01 to D8.10).
- Recorded 244 architecture decisions and fixed every defect found by
  the gates with a reproduction and a regression test, including a
  race in deployment idempotency found under two CPUs and a test port
  reuse flake (D7.07, D7.09).

## Interview explanation

Start from the problem: running an application means choosing a host
with room for it, starting its container, routing traffic to it and
noticing when something fails. CloudForge splits this the way larger
platforms do. The Control Plane owns the desired state in PostgreSQL;
Agents on the hosts pull commands, run Docker and report what they
see; reconciliation compares the two.

Points worth explaining in depth:

- Why commands are pulled, leased and retried instead of pushed: an
  Agent can die between running a command and reporting it, so every
  attempt has a lease, a result is accepted only for the current
  lease, and a lost acknowledgement does not run the command twice.
- How a deployment reserves capacity: CPU, memory and the host port
  are reserved in the same transaction that records the deployment,
  so two requests cannot take the same port; the reservation is
  released only after the Agent confirms the stop.
- How the gateway stays useful when the Control Plane is down: it
  keeps the last routes it read, and health checks decide which
  backends receive traffic.
- How the broker recovers: records are appended as frames with a
  length and a CRC32C checksum; at start a torn record at the end of a log is cut off and
  committed offsets are kept.
- How the release is verified: the same scripts run locally and in
  CI, including deliberate faults, races and a two-CPU run, and the
  published images are the ones the tests pulled, identified by
  digest.

Trade-offs to be honest about: the Agent drives Docker through its
command line, which costs about 350 ms a call on the snap Docker of
the development machine and makes reconciliation of many containers
slow (D7.08); deployments are a single container each; one host runs
the stack, so there is no failover of the Control Plane itself.

## Secrets review

These notes and the other documents contain no tokens, passwords or
personal data: examples mask tokens as <token>, and the repository
scan of CI found no secret (D7.09).
