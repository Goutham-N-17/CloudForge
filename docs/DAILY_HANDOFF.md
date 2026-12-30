# CloudForge - Day 08 Technical Handoff

**Date:** 2026-12-30 (IST)

**Next sprint:** not yet approved.

**Status:** Day 08 complete. Release v1.1.0 with the web dashboard
tagged, published and validated.

## 1. Delivery Baseline

- Repository: https://github.com/Goutham-N-17/CloudForge
- Day 08 baseline: 55f40ea, the merge of pull request #84 (the Day 07
  handoff).
- Release v1.1.0: commit 0d1b504f5728dd67421125e6dd5e3e4b2ddd4d43, the merge of pull request
  #93; annotated tag object 40ceae9b2bf247eacfd5907ff9196cfac128525d.
- GitHub release:
  https://github.com/Goutham-N-17/CloudForge/releases/tag/v1.1.0
- D8.01 through D8.10: completed and merged. This handoff is merged
  after the tag through its own pull request; its merge commit is
  recorded in that pull request.

| Task | Pull request | Merge commit |
|---|---:|---|
| D8.01 Dashboard read API | #85 | 7a2525a |
| D8.02 Frontend scaffold and CI job, D8.03 Application shell and sign-in | #86 | f1db9b0 |
| D8.04 Dashboard page | #87 | 33630e8 |
| D8.05 Node pages | #88 | 6b60d04 |
| D8.06 Deployment list and application page | #89 | 9ee3042 |
| D8.07 Projects, databases, tokens and audit | #90 | 03b5c54 |
| D8.08 Dashboard image and release stack | #91 | d7168ee |
| D8.09 Browser end-to-end tests | #92 | 9355d8e |
| D8.10 Delivery, documentation and release 1.1.0 | #93 | 0d1b504 |

Every CI run of Day 08 passed, from #255 to #281: for each pull
request the feature push, the pull request and main after the merge.
CI of the release commit: feature push run #279, pull request run
#280 and main run #281. Delivery runs: candidate #5 (52798615854) and
release #6 (52800211675), both passed. main stays protected: the check Build and
Test is required on a branch up to date with main, for administrators
too.

## 2. Current Architecture

The five Maven modules are unchanged in structure: common,
control-plane, node-agent, gateway and message-broker. Day 08 added:

- frontend/: the web dashboard, React 19 and TypeScript 6 built with
  Vite 8 and the open-source Cloudscape components, every package
  pinned in package-lock.json. Each page is loaded when first opened.
- Seven read endpoints of the Control Plane for the operator token
  (ADR-241): the node list and detail, the metrics of a node, the
  deployment list and the activity of a deployment, the project list
  and an overview with counts, capacity, commands per day and alerts.
- The image cloudforge-dashboard (ADR-243): the built files served by
  an unprivileged nginx pinned by digest, which forwards /api/ to the
  Control Plane on the same origin; in the release stack under the
  Compose profile dashboard on 127.0.0.1:8070, read-only, without
  capabilities.
- Eight Playwright tests that run the dashboard in Chromium against the
  release stack inside verify-release.sh (ADR-244), in CI and in both
  smoke jobs of the delivery workflow.

The operator token is kept in the memory of the page only: a reload
signs out, nothing is stored in the browser.

## 3. Verified Day 08 Implementation

- Read API with tests that every new path refuses a caller without the
  operator token (D8.01).
- Dashboard project, CI job and dependency scan; sign-in, shell and the
  pages Dashboard, Nodes, Deployments with the application page,
  Projects with tokens and access, Databases and Audit (D8.02 to D8.07).
- The dashboard image built from the files of the CI run, checked by
  checksum, scanned and published with the three others; the base
  image's nginx replaced by nginx 1.30.9 from nginx.org after four
  CRITICAL findings (D8.08).
- A race in verify-faults.sh found on two CPUs and fixed with a
  reproduction first (D8.08), and a permission failure of the browser
  output directory (D8.09), both by the ADR-235 policy.
- The cost of the overview measured with up to 1 000 000 stored
  commands (D8.10, BENCHMARKS.md).

## 4. Engineering Acceptance

| Metric | Verified result |
|---|---:|
| Production Java files | 452 |
| Test-source Java files | 396 |
| Dashboard TypeScript files in src/ and e2e/ | 57, of them 12 test files |
| Tracked files of the release commit | 993 |
| Automated tests in Maven clean verify | 11125 |
| Passed during clean verify | 11040 |
| Skipped during clean verify, each run by its own gate | 85: managed databases 27, distributed E2E 28, real Docker 28, benchmarks 2 |
| Failures and errors | 0 |
| Executed test suites | 376 |
| Distributed E2E tests | 28/28 |
| Real Docker runtime tests | 28/28 on Docker 29.10.0 and on 29.4.1 |
| Managed database tests | 27/27 |
| Dashboard unit tests, Vitest | 97/97 |
| Dashboard browser tests, Playwright in Chromium | 8/8 |
| Release stack checks, verify-release.sh | 168/168 |
| Release stack with the published images, fresh runner | 172/172 for the candidate and again for the version tag, with the 8 browser tests |
| Image delivery checks, verify-delivery.sh | 54/54 |
| Fault and recovery checks, verify-faults.sh | 74/74 |
| Concurrency, security and stability checks, verify-concurrency.sh | 3 x 105/105 |
| Command-line client checks, verify-cli.sh | 55/55 |
| Release demonstration, demo-release.sh | 23/23 |
| Clean checkout of the tag | Fresh clone of the tag from GitHub: the four jars byte-identical to CI, demonstration 23/23, release stack checks 168/168 with the 8 browser tests, version 1.1.0 reported by the Control Plane and the Agent |
| Database migrations | 8, none added in Day 08 |
| Architecture decision records | 244 |

The release, delivery, fault, concurrency and command-line checks, the
browser tests and the demonstration ran with every process on two
processors, like the CI runner. Maven clean verify took 5 minutes 20
seconds in the gates of D8.10.

Overview of the dashboard, D8.10 in BENCHMARKS.md: p50 23.5 ms with no
commands, 52.8 ms with 100 000 and 203.9 ms with 1 000 000 for 14
days; 500.9 ms for 90 days at 1 000 000.

## 5. Development Environment

As in the Day 07 handoff, and:

| Component | Verified environment |
|---|---|
| Node.js | 26.15.1 with npm 11.21.3; CI uses Node.js 26 from actions/setup-node |
| Dashboard build | Vite 8.4.6, TypeScript 6, Vitest, ESLint |
| Browser tests | @playwright/test 1.66.1 in the Playwright image pinned by digest, Chromium |

## 6. Storage Baseline

Day 08 added no migration and no table; V1 to V8 are immutable, and
1.0.0 and 1.1.0 use the same schema. The dashboard has no storage.

## 7. API Contracts

Day 08 added the seven read endpoints of D8.01 (API_CONTRACTS.md);
no existing answer changed. GET /api/v1/health reports 1.1.0 for this
release.

## 8. Release and Delivery

Built by main run #281 of the release commit; SHA256SUMS of the
GitHub release lists the jars. The rules of the Day 07 handoff apply
to the four images. The
dashboard files are built by CI with their checksums; the delivery
workflow builds the dashboard image only from the files of the CI run
of the same commit, after checking them.

| Artifact | SHA-256 |
|---|---|
| control-plane-1.1.0.jar | 5d1d1662f3eead1a60610d3d7333e1674ed778f73051eb281e5a26cc890561db |
| node-agent-1.1.0.jar | 26fe068abccb8aba3c356fa81262b972b091cc9123898d7b7e36c18655f29f3b |
| gateway-1.1.0.jar | 0f2aae9da54e3762b56e3ba5ea2ca3e5f55424b19fe46401e24b4e1a1013a44d |
| message-broker-1.1.0.jar | bb49a6b97a2f8fec6126cbfdded2158ed7ad3dacbc3e0650edf7b0aaae7b5e94 |

| Image | Digest |
|---|---|
| ghcr.io/goutham-n-17/cloudforge-control-plane:1.1.0 | sha256:1ed28be4076ac4926b7e880f0b8ef1117f498aedbe490be4c8a8fc711f11cab2 |
| ghcr.io/goutham-n-17/cloudforge-gateway:1.1.0 | sha256:63bfe76baecbf9f27d292f0450fda1a76a5bbe67903990eea29fec8a80e77881 |
| ghcr.io/goutham-n-17/cloudforge-message-broker:1.1.0 | sha256:d1bca5b409fabe286a98ebc5866048a1e3cb55c24bc8b4e60a592a4f18d19bf6 |
| ghcr.io/goutham-n-17/cloudforge-dashboard:1.1.0 | sha256:9efb0284fd345a2feb81c14cca1ae56fc6355cfa772072d5a7bb9542d4023fb5 |

## 9. Operating Instructions

Build and start the release from a checkout of the tag:

    git checkout v1.1.0
    ./mvnw -B clean package -DskipTests
    bash scripts/demo-release.sh

The dashboard: README, Web Dashboard. With the published images, the
profile dashboard starts it on http://127.0.0.1:8070; sign in with the
operator token.

Gates: as in the Day 07 handoff, and in frontend/:

    npm ci --ignore-scripts
    npm run lint && npm run typecheck && npm test && npm run build

## 10. Security and Known Limitations

Verified protections added in Day 08:

- The token only in page memory and the Authorization header; no
  cookie, no browser storage; a 401 ends the session.
- nginx sends a content security policy without inline scripts and the
  usual security headers; every browser test fails on a policy
  violation, a page error or a console error.
- The dashboard image runs as user 101 with a read-only root file
  system and no capabilities; Trivy found 0 vulnerabilities in it.
- npm packages installed from the lock file without install scripts
  and scanned in CI.

Known limitations:

- The overview scans the commands of the window and, for the failed
  command alert, the whole table: about 0.2 s at 1 000 000 commands
  for 14 days on the development laptop; indexes need migration V9.
- The browser tests run in Chromium only, and only against the
  release stack.
- The dashboard has one role, the operator; there is no per-user sign-in.
- The Control Plane jar still carries the 8 Spring advisories of
  ADR-237; each Java image has 75 findings in its Ubuntu packages,
  none HIGH or CRITICAL; the dashboard image had 0 at the release.
- The limitations of the Day 07 handoff remain, apart from the web
  dashboard.

## 11. Starting the Next Milestone

Begin only after this handoff is verified on GitHub and the next
milestone is approved. Synchronize local main with the verified remote
main and confirm that the working tree is clean. Read the documents
listed in the Day 07 handoff; the Day 08 report is
docs/CloudForge_Day_08_Report.pdf.

---

**Historical checkpoint notice**

The Day 07 technical handoff follows below.

Its environment snapshots, test counts, implementation status and
pending tasks describe the earlier Day 07 checkpoint.

The Day 08 handoff above defines the current baseline.

---

# CloudForge - Day 07 Technical Handoff

**Date:** 2026-12-29 (IST)

**Next sprint:** not yet approved; the next milestone is proposed
after this handoff.

**Status:** Day 07 complete. Release v1.0.0 tagged, published and
validated.

## 1. Delivery Baseline

- Repository: https://github.com/Goutham-N-17/CloudForge
- Day 07 baseline: 7122e4a, the merge of pull request #70.
- Release v1.0.0: commit 02c6f37210dc02109838af99679fd13bf0c477a3,
  the merge of pull request #83; annotated tag object
  6776a1cd6679c51382dd476e4e25591e508988ee.
- GitHub release:
  https://github.com/Goutham-N-17/CloudForge/releases/tag/v1.0.0
- D7.00 through D7.12: completed and merged. This handoff is merged
  after the tag through its own pull request; its merge commit is
  recorded in that pull request, because a commit cannot name its own
  SHA.

| Task | Pull request | Merge commit |
|---|---:|---|
| D7.00 Baseline inspection and D7.01 Scope freeze | #71 | ca3834c |
| D7.02 Module integration and configuration | #72 | 25d6525 |
| D7.03 Developer CLI | #73 | 5fa2081 |
| D7.04 Reproducible Compose startup | #74 | 27d4788 |
| D7.05 Distributed end-to-end verification | #75 | cc7ccdf |
| D7.06 Failure and recovery testing | #76 | d63f8d4 |
| D7.07 Concurrency and security regression | #77 | 3813b1e |
| D7.08 Performance benchmarking | #78 | dd82c6e |
| Release blocker: dependencies with known vulnerabilities | #79 | 1690663 |
| D7.09 CI and quality gates | #80 | b4b33bd |
| D7.10 Continuous delivery and image publishing | #81 | d455524 |
| D7.11 Documentation, demonstration and portfolio | #82 | 1c9c53c |
| D7.12 Release sign-off: version 1.0.0 | #83 | 02c6f37 |

CI of the release commit: feature push run #249 (52407920807),
pull request run #250 (52411801716) and main run #251 (52415683561),
all passed. Delivery runs: candidate #3 (52419705780) and release #4
(52421325870), both passed. main is protected: the check Build and
Test is required on a branch up to date with main, for administrators
too, and force pushes and deletion are refused.

## 2. Current Architecture

The five Maven modules of Day 06 are unchanged: common,
control-plane, node-agent, gateway and message-broker. Day 07 added no
feature (ADR-235); it packaged and verified them:

- Container images of the Control Plane, the gateway and the broker,
  each built on eclipse-temurin:21-jre pinned by digest, running as
  user 10001.
- The release stack infrastructure/release/compose.yml: platform
  PostgreSQL, Control Plane, gateway, broker and, with the profile
  managed, the managed PostgreSQL, all on 127.0.0.1, with health
  checks and named volumes; PostgreSQL restarts unless stopped, the
  three services at most five times. The Node Agent runs
  on the host next to Docker; no container mounts the Docker socket.
- scripts/cloudforge.sh, a command-line client on curl and python3
  for enroll, deploy, status, restart, stop and agent-stop.
- The CI workflow with every gate, and the delivery workflow
  .github/workflows/cd.yml, which publishes the images to the GitHub
  Container Registry by digest from the jars of the tested CI run and
  deploys nothing.
- The Control Plane health endpoint and the Agent registration report
  the version of the build (ADR-240).

## 3. Verified Day 07 Implementation

- Scope frozen with a blocker policy: reproduce the defect, add a
  regression test, make the smallest safe fix (ADR-235). Blockers
  fixed this way: dependency vulnerabilities (#79), a race in
  deployment idempotency found on two CPUs (D7.07), a flaky gateway
  test (D7.09), the candidate smoke on a fresh runner (D7.11) and the
  version literals (D7.12).
- Configuration reconciled: every variable that application.yml reads
  is in .env.example; upgrade paths tested (D7.02).
- The release stack and the distributed paths verified with real
  processes and nothing mocked: verify-release.sh, 114 checks (D7.04,
  D7.05, D7.12).
- One fault at a time injected into the release stack with SIGKILL,
  recovery timed: verify-faults.sh, 74 checks. After an Agent was
  killed and restarted its node was reconciled in 1 to 2 s and the
  waiting command completed 3 to 4 s later; the gateway stopped
  sending to a failing backend within 3 s (D7.06).
- Races from a barrier and attacks on the release stack:
  verify-concurrency.sh, 105 checks per run (D7.07).
- A benchmark of the release stack, three runs each; see section 4
  and D7.08 in BENCHMARKS.md.
- CI pinned and extended: actions by commit, coverage reports, an
  offline dependency and secret scan, jar checksums; builds are
  reproducible (D7.09).
- Images published by digest, scanned, and verified on a fresh runner
  before and after the version tag; tags never move (D7.10, ADR-239).
- README, OPERATIONS.md, DEMO.md, PORTFOLIO.md and a self-checking
  demonstration, scripts/demo-release.sh (D7.11).

## 4. Engineering Acceptance

| Metric | Verified result |
|---|---:|
| Production Java files | 439 |
| Test-source Java files | 395 |
| Total Java source files | 834 |
| Tracked files of the release commit | 909 |
| Automated tests in Maven clean verify | 11109 |
| Passed during clean verify | 11024 |
| Skipped during clean verify, each run by its own gate | 85: managed databases 27, distributed E2E 28, real Docker 28, benchmarks 2 |
| Failures and errors | 0 |
| Executed test suites | 375 |
| Distributed E2E tests | 28/28 |
| Real Docker runtime tests, Docker 29.10.0 | 28/28 |
| Real Docker runtime tests, Docker 29.4.1 | 28/28, in the gates |
| Managed database tests | 27/27 |
| Release stack checks, verify-release.sh | 114/114 |
| Release stack with the published images, fresh runner | 117/117 for the candidate and again for the version tag |
| Image delivery checks, verify-delivery.sh | 42/42 |
| Fault and recovery checks, verify-faults.sh | 74/74 |
| Concurrency, security and stability checks, verify-concurrency.sh | 3 x 105/105 |
| Command-line client checks, verify-cli.sh | 55/55 |
| Release demonstration, demo-release.sh | 23/23 |
| Clean checkout of the release commit | Jars byte-identical to CI, demonstration 23/23, release stack 114/114 |
| Database migrations | 8 |
| Architecture decision records | 240 |

The release, delivery, fault, concurrency and command-line checks and
the demonstration also ran with every process on two processors, like
the CI runner. Maven clean verify took 6 minutes 21 seconds; the clean
packaging of the release commit took 18 seconds.

Test counts are not code coverage measurements; the coverage reports
of every module are in the CI artifacts, without a threshold
(ADR-236).

Benchmark of D7.08 on the development machine, median of three runs:
deployment start 4637 ms at p50, the claim wait just below the 2 s
idle poll of the Agent; reads of one deployment 175, 485 and 1353
requests a second with 1, 4 and 16 in parallel; a request through the
gateway 4.3 ms at p50 against 1.3 ms directly; 0 errors. See D7.08 in
BENCHMARKS.md for the protocol and the limitations.

## 5. Development Environment

Windows repository:

    C:\SEM-07\Cloud_Project

Ubuntu WSL repository:

    /mnt/c/SEM-07/Cloud_Project

| Component | Verified environment |
|---|---|
| Operating system | Ubuntu 24.04.1 LTS on WSL2, kernel 6.6.87.2 |
| Java runtime | OpenJDK 21.0.13.1 |
| Maven | 3.9.16 through the wrapper, with a checked distribution sum |
| Spring Boot | 3.5.16 |
| PostgreSQL | 17.12 |
| Docker Engine | 29.10.0, client 29.10.1, Compose 5.8.0; 29.4.1 inside a temporary container |
| CI runner | ubuntu-24.04 with Microsoft OpenJDK 21, two processors |

The clock of Ubuntu WSL must not be stepped while tests run; a monitor
recorded no step during the final gates. Builds need the default umask
022 for byte-identical jars (D7.09).

These are environment snapshots, not workload capacity.

## 6. Docker Runtime Prerequisites

The prerequisites of the Day 06 handoff are unchanged, and:

- The release scripts need the ports of the release stack free; each
  takes other ports through its variables (README, Troubleshooting).
- Each release script starts its own Compose project and removes only
  its own containers, volumes, images and workloads, and confirms that
  every other container and volume is unchanged.
- Remove only containers and volumes that the current test or
  demonstration created.

## 7. Storage Baseline

| Database | Purpose | Migration version |
|---|---|---|
| cloudforge | Development runtime | V3; V4 to V8 apply at its next Control Plane start |
| cloudforge_test | Automated tests | V8 |
| Release stack platform database, 127.0.0.1:5435 | The release | V8, applied at the first start |
| Managed instance of the release stack, 127.0.0.1:5436 | Databases of projects | Created by the init script, no Flyway |

Day 07 added no migration; V1 to V8 are immutable. Only the platform
database has a tested backup procedure (pg_dump, OPERATIONS.md).

## 8. API Contracts

Day 07 added no endpoint. GET /api/v1/health now reports the version
of the build instead of a literal, 1.0.0 for the release, or
"unknown" outside a Maven build; the Agent registers with the same
version. The endpoints of Day 01 to Day 06 are unchanged. See
API_CONTRACTS.md, D7.02 and D7.12.

## 9. Release, Delivery and Recovery Rules

- Images are published only from the jars of a passed CI run of the
  same commit on main, compared by checksum, and only after a scan
  without a secret and without a fixable CRITICAL apart from the
  advisories reviewed in ADR-237.
- A candidate is tagged sha-COMMIT; a version tag vX.Y.Z is accepted
  only on a commit of main whose poms name that version, with a
  candidate and a passed CI run, and only copies the candidate
  digests. An existing version tag is never moved.
- Every publication is verified by pulling the images by digest on a
  fresh runner and running the release stack checks.
- Rollback is a start with an earlier version or digest
  (README, Published images and rollback).
- The release stack restarts a failed Control Plane, gateway or broker
  at most five times, then leaves it stopped with its exit code.

## 10. Operating Instructions

Use Ubuntu WSL for builds, Docker and runtime verification, and
Windows PowerShell for Git delivery.

Build and start the release from a checkout of the tag:

    git checkout v1.0.0
    ./mvnw -B clean package -DskipTests
    bash scripts/demo-release.sh

Release stack and Agent: README, Release Startup; configuration,
health, recovery, backup and cleanup: OPERATIONS.md.

Gates:

    bash scripts/verify-release.sh
    bash scripts/verify-faults.sh
    bash scripts/verify-concurrency.sh
    bash scripts/verify-cli.sh
    bash scripts/verify-delivery.sh

The complete regression of the Day 06 handoff is unchanged, with the
1.0.0 jars. Do not expose any service publicly; put a TLS proxy in
front first.

## 11. Preserved Executable Artifacts

Built by main run #251 of the release commit; a clean checkout of the
commit gives the same bytes. SHA256SUMS of the GitHub release lists
them.

| Artifact | SHA-256 |
|---|---|
| control-plane-1.0.0.jar | 3cb35e54d4d0de66c0d8931546e44bd374f676fee874ebd66623e1c36e099293 |
| node-agent-1.0.0.jar | b16cec5c4eb407ee6de8bdc6d1a55cf9644b90b3461e18aed809250fdd314b06 |
| gateway-1.0.0.jar | c306aeaa1e95bb0a7e7231d3b2cab09fa4f7de414190168065b94dd5a74cd4ed |
| message-broker-1.0.0.jar | 34a4f2ea8c8e1b51f871d5b3162b11dcc27836b395c4a56a7781a88214e3b150 |

| Image | Digest |
|---|---|
| ghcr.io/goutham-n-17/cloudforge-control-plane:1.0.0 | sha256:4f63f7eefefd22617def87dbcae089082b5815635e82d96abdd145562d164479 |
| ghcr.io/goutham-n-17/cloudforge-gateway:1.0.0 | sha256:50fc6625bb3b855059fe439ce35d5252a5a970163fb8deff1b8bef00105b5d6e |
| ghcr.io/goutham-n-17/cloudforge-message-broker:1.0.0 | sha256:0991d472cc3e8d68f56d8c1e1d672df280cdcf5d82c7018d8401b1bef174685f |

## 12. Security and Known Limitations

Verified protections added in Day 07:

- Every service listens on 127.0.0.1 only, the images run as user
  10001 and carry no secret, and no container mounts the Docker
  socket.
- Tokens and authentication attacked in verify-concurrency.sh:
  wrong, foreign, revoked and expired tokens refused; input, path and
  SSRF attempts refused; no token or password in any log.
- Actions pinned by commit, the CI job with read-only permissions and
  no secrets; the delivery workflow never runs for pull requests.
- Dependencies and files scanned in CI, images scanned before
  publishing; four reviewed exceptions expiring 2027-03-31 (ADR-237).

Known limitations:

- One host: no multi-node high availability, VM provisioning, web
  dashboard, automatic deployment, storage orchestration or TLS.
- The Control Plane jar carries 8 Spring advisories (5 CRITICAL,
  2 HIGH, 1 MEDIUM) whose fixes exist only in Spring Framework 7,
  which needs Spring Boot 4 (ADR-237); each image has 77 findings in
  its Ubuntu packages, none HIGH or CRITICAL.
- Only the platform database has a tested backup procedure; the broker
  data, the managed PostgreSQL and the data inside workload
  containers have none.
- The Control Plane keeps the agent_version an Agent registered with;
  heartbeats do not carry it.
- The Agent drives Docker through its command line, which makes
  reconciliation of many containers slow (D7.08).
- The benchmark describes one laptop. RAID 1 remains an experiment.
- The Day 06 limitations remain.

## 13. Development Direction After v1.0.0

The completion gate of the playbook is met: a clean checkout of the
release commit builds and runs, the tests pass, a versioned release
and a reproducible demonstration exist, and no feature is claimed
without a test.

A web frontend is the next proposed milestone, a separate phase on
top of the released API; its design is proposed for approval before
any code. The release stays as tagged: a change to it is a new version
with its own tag.

## 14. Starting the Next Milestone

Begin only after this handoff is verified on GitHub and the next
milestone is approved.

Synchronize local main with the verified remote main and confirm
that the working tree is clean.

Read:

- README.md
- docs/ARCHITECTURE.md
- docs/API_CONTRACTS.md
- docs/OPERATIONS.md
- docs/DECISIONS.md
- docs/DEVELOPMENT_PROGRESS.md
- docs/DAILY_HANDOFF.md

Source code and applied migrations remain authoritative for exact
implementation details.

---

**Historical checkpoint notice**

The Day 06 technical handoff follows below.

Its environment snapshots, test counts, implementation status and
pending tasks describe the earlier Day 06 checkpoint.

The Day 07 handoff above defines the current baseline.

---

# CloudForge - Day 06 Technical Handoff

**Date:** 2026-12-23 (IST)

**Next sprint:** Day 07 - Integration, Testing and Delivery

**Status:** Local engineering acceptance passed.
Final GitHub delivery of D6.12 is in progress.

## 1. Delivery Baseline

- Repository: https://github.com/Goutham-N-17/CloudForge
- Day 06 baseline: 4579358, the merge of pull request #58.
- Last merged implementation: 3649831, pull request #69.
- D6.00 through D6.11: completed and merged.
- D6.12: testing, documentation and final delivery, delivered
  through its own pull request.

| Task | Pull request | Merge commit |
|---|---:|---|
| D6.00 Baseline inspection and D6.01 Provisioning contracts | #59 | d22beac |
| D6.02 Managed PostgreSQL provisioning | #60 | d425462 |
| D6.03 Credentials | #61 | c3bfb7e |
| D6.04 Deletion and reconciliation | #62 | a09de7a |
| D6.05 Storage allocation metadata | #63 | af4be1a |
| D6.06 RAID feasibility | #64 | 9cf03b6 |
| D6.07 Disposable storage preparation | #65 | e1e1c8d |
| D6.08 RAID 1 redundancy prototype | #66 | 79a6484 |
| D6.09 Operational metrics | #67 | 3ad4ff3 |
| D6.10 Structured logging and audit | #68 | 5a35071 |
| D6.11 Monitoring visualization and validation | #69 | 3649831 |

The D6.12 merge commit and its main branch CI result must
be read from GitHub after delivery.

## 2. Current Architecture

CloudForge consists of five Maven modules:

| Module | Responsibility |
|---|---|
| common | Shared contracts and utilities |
| control-plane | Nodes, commands, deployments, scheduling, reconciliation, gateway routes, managed databases, storage accounting, metrics and audit |
| node-agent | Resource collection, command execution and Docker containers |
| gateway | HTTP reverse proxy, load balancing, health checks, rate limits and metrics |
| message-broker | Topics, partitioned append-only logs, consumer-group offsets and metrics |

The Control Plane remains a modular monolith and the only
component that accesses PostgreSQL. Day 06 added two separate
data paths:

- Managed databases of projects live on a second PostgreSQL 17
  instance on 127.0.0.1:5434 with its own volume. The Control
  Plane reaches it only as cloudforge_provisioner, a role without
  superuser rights, and refuses to start if the settings name the
  platform database server.
- Prometheus and Grafana run on request in the network of the
  host on 127.0.0.1:9090 and 127.0.0.1:3000 and read the three
  metrics endpoints with a monitoring token. Nothing in the
  orchestration path depends on them.

## 3. Verified Day 06 Implementation

- Project access tokens, stored as SHA-256 hashes, that reach
  only their own project; the operator token reaches every
  project.
- Managed database requests that are stored before anything is
  created, with an idempotency key, and a worker that moves them
  through REQUESTED, PROVISIONING and READY or FAILED with a
  limited number of attempts and continues after a restart.
- One database and one role per request on the managed instance,
  with validated identifiers and a marker comment, and the
  databases postgres and template1 closed to other roles.
- Credentials generated for one answer and never stored; only the
  SCRAM-SHA-256 verifier reaches the managed instance, and asking
  again replaces the password and ends the old sessions.
- Deletion that repeats the database name, ends sessions and drops
  only objects that carry the marker, and a read-only
  reconciliation report for the operator.
- Storage reserved in bytes in one pool with a configured capacity,
  refused when the pool cannot hold it, and measured sizes that are
  reported, not limited.
- A RAID feasibility inspection that only reads, and a RAID 1
  prototype on three 256 MiB loop-backed files that showed
  mirroring, degraded reads and a rebuild with unchanged checksums.
- Metrics in the Prometheus format from the Control Plane, the
  gateway and the broker, only for a monitoring token, with fixed
  label values; liveness and readiness probes, readiness with a
  2-second database check.
- Request IDs in every answer and log line of the Control Plane,
  passed through the gateway, JSON log lines on request, and audit
  events for token, database and credential requests with a
  retention.
- Loopback Prometheus and Grafana with eight alert rules and a
  provisioned dashboard, validated against known operations.

## 4. Engineering Acceptance

| Metric | Verified result |
|---|---:|
| Production Java files | 438 |
| Test-source Java files | 386 |
| Total Java source files | 824 |
| Automated tests | 11078 |
| Passing automated tests | 11076 |
| Executed test suites | 367 |
| Failures | 0 |
| Errors | 0 |
| Skipped tests | 2, the on-request benchmarks |
| Distributed E2E tests | 28/28 |
| Real Docker runtime tests, Docker 29.10.0 | 28/28 |
| Real Docker runtime tests, Docker 29.4.1 | 28/28, in the gates |
| Managed database tests on disposable instances | 62 in 7 suites |
| Workload lifecycle demonstration | 3/3 runs |
| Broker consumer demonstration | 3/3 runs |
| Monitoring demonstration | 1/1 run, after 3 runs in D6.11 |
| RAID 1 prototype of D6.08 | 14/14 checks, host state unchanged |
| Executable artifact integrity | 4/4 |
| Database migrations | 8 |
| Architecture decision records | 234 |

The E2E, Docker and managed database tests are included in the
complete regression.

Final Linux regression duration: 13 minutes 6 seconds.

Clean packaging duration: 16 seconds.

Test counts are not code coverage measurements.

Deployment duration of the monitoring baseline of D6.11, from the
creation of the start command to its result: nine deployments in
three runs, slowest 8.643 s. See D6.11 and D6.12 in BENCHMARKS.md.

## 5. Development Environment

Windows repository:

    C:\SEM-07\Cloud_Project

Ubuntu WSL repository:

    /mnt/c/SEM-07/Cloud_Project

| Component | Verified environment |
|---|---|
| Operating system | Ubuntu 24.04.1 LTS on WSL2, kernel 6.6.87.2 |
| Java runtime | OpenJDK 21.0.13.1 |
| Maven | 3.9.16 |
| Spring Boot | 3.5.16 |
| PostgreSQL | 17.12 |
| Docker Engine | 29.10.0, and 29.4.1 inside a temporary container |
| mdadm | 4.3, installed for the approved RAID test |
| Prometheus and Grafana images | prom/prometheus:v3.5.0 and grafana/grafana:12.1.1 |

The clock of Ubuntu WSL must not be stepped while tests run. It
follows the Windows clock; systemd-timesyncd stays disabled. A
monitor recorded no step during the final gates.

These are environment snapshots, not workload capacity.

## 6. Docker Runtime Prerequisites

The prerequisites of the Day 05 handoff are unchanged, and:

- The managed database tests start disposable PostgreSQL 17
  containers with the shipped init script and remove them again.
- scripts/demo-monitoring.sh needs the ports 8080, 8090, 8091,
  9090 and 3000 free and pins the Prometheus and Grafana images.
- scripts/stop-monitoring.sh keeps the volumes
  cloudforge_prometheus_data and cloudforge_grafana_data.
- Remove only containers and volumes that the current test or
  demonstration created.

## 7. Storage Baseline

| Database | Purpose | Migration version |
|---|---|---|
| cloudforge | Development runtime | V3; V4 to V8 apply at its next Control Plane start |
| cloudforge_test | Automated tests | V8 |
| Managed instance, 127.0.0.1:5434 | Databases of projects | Created by the init script, no Flyway |

Day 06 added migrations V5 to V8: managed databases, credentials,
storage pools and allocations, project access tokens and audit
events. Migrations V1 to V8 are immutable. A copy of the
development database was migrated from V3 to V8 with its earlier
rows preserved; see section 4 of D6.12 in DEVELOPMENT_PROGRESS.md.

The RAID test paths /var/tmp/cloudforge-raid-test and
/mnt/cloudforge-raid-test do not exist outside a run of
scripts/demo-raid-redundancy.sh, which removes them.

## 8. API Contracts

Control Plane endpoints added in Day 06:

| Method | Path | Caller |
|---|---|---|
| POST, GET | /api/v1/projects/{project}/tokens | Operator |
| DELETE | /api/v1/projects/{project}/tokens/{tokenId} | Operator |
| POST, GET | /api/v1/projects/{project}/databases | Operator or project |
| GET, DELETE | /api/v1/projects/{project}/databases/{databaseId} | Operator or project |
| POST | /api/v1/projects/{project}/databases/{databaseId}/credentials | Operator or project |
| GET | /api/v1/projects/{project}/storage | Operator or project |
| GET | /api/v1/provisioning/reconciliation | Operator |
| GET | /api/v1/provisioning/storage | Operator |
| GET | /api/v1/audit/events | Operator |
| GET | /api/v1/monitoring/metrics | Monitoring token |
| GET | /actuator/health/liveness and /actuator/health/readiness | Anyone on the host |

The gateway answers GET /gateway/metrics and the broker
GET /broker/metrics, both only for the monitoring token. Every
Control Plane answer carries X-Request-Id. The endpoints of Day 01
to Day 05 are unchanged. See API_CONTRACTS.md, D6.01 to D6.10, for
bodies, errors and settings.

## 9. Provisioning, Isolation and Recovery Rules

- A request is stored before anything is created; repeating it
  with the same Idempotency-Key and body returns the same
  database, and another body with that key is refused with 409
  IDEMPOTENCY_CONFLICT.
- The worker retries a failed attempt a limited number of times,
  then marks the database FAILED; an outage of the managed instance
  costs no attempt.
- After a restart the worker continues stored requests and
  deletions.
- A project never sees another project's databases; an unknown
  project gets the same 403 as a foreign one.
- Deletion is final: there is no backup, retention or undo.
- The platform database is never a provisioning target.
- An audit event is written after the answer in its own
  transaction; a failure is logged and counted, never changes the
  answer.

## 10. Operating Instructions

Use Ubuntu WSL for builds, Docker and runtime verification,
and Windows PowerShell for Git delivery.

Build:

    ./mvnw -B clean package -DskipTests

Complete regression against cloudforge_test:

    export AGENT_JAR="$(realpath node-agent/target/node-agent-0.1.0-SNAPSHOT.jar)"
    export GATEWAY_JAR="$(realpath gateway/target/gateway-0.1.0-SNAPSHOT.jar)"
    JDK_JAVA_OPTIONS="-XX:-EnableDynamicAgentLoading" \
    ./mvnw -B test \
        -Dcloudforge.e2e.enabled=true \
        "-Dcloudforge.e2e.agent.jar=$AGENT_JAR" \
        "-Dcloudforge.e2e.gateway.jar=$GATEWAY_JAR" \
        -Dcloudforge.docker.enabled=true \
        -Dcloudforge.managed-postgres.enabled=true

Managed PostgreSQL, with MANAGED_POSTGRES_PASSWORD and
CLOUDFORGE_PROVISIONER_PASSWORD set in .env:

    docker compose --env-file .env \
      -f infrastructure/managed-postgres/compose.yml up -d --wait

Managed database verification and monitoring demonstration:

    bash scripts/verify-managed-databases.sh
    bash scripts/demo-monitoring.sh

Prometheus and Grafana, with CLOUDFORGE_MONITORING_TOKEN and
GRAFANA_ADMIN_PASSWORD set:

    scripts/start-monitoring.sh
    scripts/stop-monitoring.sh

The RAID scripts are run by hand as root and only as README.md
describes. Do not expose the Control Plane, the gateway, the broker,
the managed instance, Prometheus or Grafana publicly.

## 11. Preserved Executable Artifacts

| Artifact | SHA-256 |
|---|---|
| control-plane-0.1.0-SNAPSHOT.jar | 57b66b962848d81c104e879b2a3a6774cf91d4350c1d30498300f025e4049d1e |
| node-agent-0.1.0-SNAPSHOT.jar | be01b712b1af3ac8b01ced6532769b31391be5052a88a2f0a6bf9428bbd319cb |
| gateway-0.1.0-SNAPSHOT.jar | 25b8aed128c095f7159f5ad0c111834aeed85d716ae2dc3eaf3a7d00afb93c56 |
| message-broker-0.1.0-SNAPSHOT.jar | 536e8c676a539ba9ca84c43278e2bae754d7ab30babb26b7659f7f40f24d88f5 |

The fingerprints identify the verified local build and do
not establish reproducible builds.

## 12. Security and Known Limitations

Verified protections added in Day 06:

- Project, operator and monitoring tokens are stored or configured
  only as SHA-256 hashes; each opens only its own endpoints.
- Managed database passwords are returned once and never stored or
  logged; only their verifier reaches the managed instance.
- The provisioning role is no superuser, and the Control Plane
  refuses a superuser login and the platform database server.
- Metrics labels, audit rows and log lines hold no tenant name,
  path, token, password or request body.
- Prometheus and Grafana listen on 127.0.0.1 only, and their
  secrets reach the containers as files, not settings.
- RAID operations touch only the three approved test files and
  stop when a device is backed by anything else.

Known limitations:

- No disk quota: a database can store more than it reserved; one
  storage pool with a configured capacity.
- Passwords do not expire and nothing rotates on a schedule.
- Deletion is final; reconciliation only reports.
- There are no users or roles inside a project.
- The RAID members lie on one virtual disk of WSL; the prototype
  shows mirroring and rebuild, not protection against a failing
  drive, and managed databases do not use the array.
- Metrics counters restart at zero with a process; no per-project
  metrics.
- Prometheus has no login, and Alertmanager is not part of the
  stack.
- An audit event can be lost if PostgreSQL fails right after the
  answer; reads are not audited; the Agent and the broker have no
  request IDs.
- The monitoring baseline describes one laptop.
- The Day 05 limitations remain.

## 13. Day 07 Development Direction

The development playbook defines Day 07 as integration, testing
and delivery:

1. Freeze scope: no new features, only blocking defects.
2. Integrate modules: verify API contracts and configuration
   across the services.
3. Developer CLI or documented API scripts for deploy, status,
   stop and restart.
4. Compose startup: a reproducible local stack with health checks
   and persistent volumes.
5. End-to-end tests: deploy an application and reach it through
   its published port or the gateway.
6. Failure tests: kill an Agent or a container, restart the
   Control Plane, verify reconciliation and leases.
7. Concurrency tests: reservations, duplicate prevention and the
   rate limiter.
8. Benchmark: throughput, latency, recovery time and test
   conditions.
9. Finalize CI: Maven verify, integration tests, coverage and
   feasible security scans.
10. Finalize CD: versioned images in GHCR; local deployment only
    through a trusted workflow or a manual pull.
11. Document and demonstrate: README, architecture, ERD, API
    examples, limitations and a short video.
12. Release: tag v1.0.0 after the gates pass, and the final
    handoff.

Completion gate of the playbook: a clean checkout builds and
runs, the tests pass, a versioned release and a reproducible
demonstration exist, and no feature is claimed without a test.

The Day 06 completion gate is met: database isolation and metrics
were demonstrated, and RAID is claimed only as the safely tested
prototype. Day 07 starts only after its design is approved.

## 14. Starting Day 07

Begin only after the D6.12 delivery is verified on GitHub and
Day 07 is approved.

Synchronize local main with the verified remote main and
confirm that the working tree is clean.

Read:

- README.md
- docs/ARCHITECTURE.md
- docs/API_CONTRACTS.md
- docs/DATABASE_DESIGN.md
- docs/DECISIONS.md
- docs/BENCHMARKS.md
- docs/DEVELOPMENT_PROGRESS.md
- docs/DAILY_HANDOFF.md
- The development playbook

Source code and applied migrations remain authoritative
for exact implementation details.

---

**Historical checkpoint notice**

The Day 05 technical handoff follows below.

Its environment snapshots, test counts, implementation status
and pending tasks describe the earlier Day 05 checkpoint.

The Day 06 handoff above defines the current baseline.

---

# CloudForge - Day 05 Technical Handoff

**Date:** 2026-12-22 (IST)

**Next sprint:** Day 06 - Managed Infrastructure and Monitoring

**Status:** Local engineering acceptance passed.
Final GitHub delivery of D5.12 is in progress.

## 1. Delivery Baseline

- Repository: https://github.com/Goutham-N-17/CloudForge
- Day 05 baseline: bbb6776, the merge of pull request #46.
- Last merged implementation: ccc68ed, pull request #57.
- D5.00 through D5.11: completed and merged.
- D5.12: benchmark, final acceptance, packaging and handoff,
  delivered through its own pull request.

| Task | Pull request | Merge commit |
|---|---:|---|
| D5.00 Baseline inspection and D5.01 Broker foundation | #47 | 1c64e01 |
| D5.02 Topic registry | #48 | 9875934 |
| D5.03 Partition selection | #49 | a3e392f |
| D5.04 Append-only partition storage | #50 | 8da5e6b |
| D5.05 Record framing and startup recovery | #51 | e5522f3 |
| D5.06 Producer API | #52 | de18186 |
| D5.07 Consumer fetch API | #53 | 7266deb |
| D5.08 Logical offset index | #54 | 98ba1e0 |
| D5.09 Persistent consumer-group offsets | #55 | c5fce85 |
| D5.10 Consumer-group semantics | #56 | 4a979d8 |
| D5.11 Restart, concurrency and fault testing | #57 | ccc68ed |

The D5.12 merge commit and its main branch CI result must
be read from GitHub after delivery.

## 2. Current Architecture

CloudForge consists of five Maven modules:

| Module | Responsibility |
|---|---|
| common | Shared contracts and utilities |
| control-plane | Nodes, commands, deployments, scheduling, reconciliation and gateway routes |
| node-agent | Resource collection, command execution and Docker containers |
| gateway | HTTP reverse proxy, load balancing, health checks and rate limits |
| message-broker | Topics, partitioned append-only logs and consumer-group offsets |

The Control Plane remains a modular monolith and the only
component that accesses PostgreSQL.

The broker is a separate plain Java process without Spring. It
listens on 127.0.0.1:8091 by default and keeps everything in one
private data directory that it locks exclusively. No other module
calls it, so a broker outage does not affect the orchestration
path.

## 3. Verified Day 05 Implementation

- Broker module with a validated configuration that accepts only
  a loopback listen address and a local file system.
- Topics with an immutable partition count and one owning
  client, in a registry that is replaced atomically.
- Partition selection by explicit number, by murmur3 hash of the
  key, or in turn without a key.
- Append-only partition logs of CRC32C-framed records, forced
  before a publish is acknowledged with the default sync policy.
- Startup recovery that cuts off an incomplete last record and
  quarantines a damaged partition without changing its file.
- Fetch by logical offset with a sparse in-memory index that is
  rebuilt at startup.
- Consumer-group offsets in a forced journal with monotonic,
  idempotent commits and compaction.
- At-least-once delivery for a consumer that commits after
  processing, with a demonstration script.
- Bounded concurrent requests, a share of them for fetches, and
  time limits for request headers and responses.
- Kill, restart, saturation and refused-write tests of the broker
  process, and an on-request benchmark.

## 4. Engineering Acceptance

| Metric | Verified result |
|---|---:|
| Production Java files | 359 |
| Test-source Java files | 350 |
| Total Java source files | 709 |
| Automated tests | 10784 |
| Passing automated tests | 10782 |
| Executed test suites | 333 |
| Failures | 0 |
| Errors | 0 |
| Skipped tests | 2, the on-request benchmarks |
| Distributed E2E tests | 28/28 |
| Real Docker runtime tests, Docker 29.10.0 | 28/28 |
| Real Docker runtime tests, Docker 29.4.1 | 28/28 |
| Workload lifecycle demonstration | 3/3 runs |
| Broker consumer demonstration | 3/3 runs |
| Executable artifact integrity | 4/4 |
| Database migrations | 4 |
| Architecture decision records | 215 |

The E2E and Docker tests are included in the complete
regression.

Final Linux regression duration: 16 minutes 20 seconds.

Clean packaging duration: 18 seconds.

Test counts are not code coverage measurements.

Broker benchmark of D5.12, 1 KiB values:

| Broker benchmark, median of 3 runs | Per second | p50 | p99 |
|---|---:|---:|---:|
| Records published, sync always, 1 producer | 415 | 2.23 ms | 5.69 ms |
| Records published, sync always, 4 partitions, 16 producers | 1087 | 13.37 ms | 36.49 ms |
| Records published, sync always, 4 producers, batches of 100 | 46538 | 7.16 ms | 24.96 ms |
| Records published, sync os, 4 partitions, 16 producers | 11709 | 1.13 ms | 5.67 ms |
| Records fetched, 4 consumers | 215835 | 1.78 ms | 3.79 ms |
| Commits, 1 consumer | 429 | 2.26 ms | 4.50 ms |

The start after a kill with 400000 records took 879 ms.

See D5.12 in BENCHMARKS.md for the measurements and their
limitations.

## 5. Development Environment

Windows repository:

    C:\SEM-07\Cloud_Project

Ubuntu WSL repository:

    /mnt/c/SEM-07/Cloud_Project

| Component | Verified environment |
|---|---|
| Operating system | Ubuntu 24.04.1 LTS on WSL2, kernel 6.6.87.2 |
| Java runtime | OpenJDK 21.0.13.1 |
| Maven | 3.9.16 |
| Spring Boot | 3.5.16 |
| PostgreSQL | 17.12 |
| Docker Engine | 29.10.0, and 29.4.1 inside a temporary container |
| Docker client, API and Compose | 29.10.1, 1.57 and 5.8.0 |

The clock of Ubuntu WSL must not be stepped while tests run: the
Control Plane compares times of commands, and a step back of one
second failed one regression and two E2E runs during D5.09. The
time service systemd-timesyncd stepped the clock about every 31
seconds while WSL also adjusted it. It is disabled in this Ubuntu
since 2026-12-21, and WSL follows the Windows clock.

These are environment snapshots, not workload capacity.

## 6. Docker Runtime Prerequisites

The broker does not use Docker. The prerequisites of the Day 04
handoff are unchanged:

- The Agent user needs access to the Docker socket.
- The E2E tests, the gateway benchmark and the workload
  demonstration use nginx:alpine and pull it when it is missing.
- The Agent never removes containers. Remove only containers
  whose labels name a node of the current test or demonstration.

## 7. Storage Baseline

| Database | Purpose | Migration version |
|---|---|---|
| cloudforge | Development runtime | V3 |
| cloudforge_test | Automated tests | V4 |

Day 05 added no migration; the broker does not use PostgreSQL.
Migrations V1 to V4 are immutable.

| File in the broker data directory | Content |
|---|---|
| broker.lock | Exclusive lock of the running broker |
| broker.format | Version of the storage format |
| topics.json | Topics, owners and partition counts |
| topics/{id}/{partition}/partition.log | Records of one partition |
| offsets.log | Journal of the consumer-group offsets |

Do not edit, copy into place or delete these files while the
broker runs. DATABASE_DESIGN.md documents the formats.

## 8. API Contracts

Broker endpoints, on 127.0.0.1:8091 by default:

| Method | Path | Caller |
|---|---|---|
| GET, HEAD | /broker/health | Anyone on the host |
| POST | /api/v1/topics | Administrator |
| GET | /api/v1/topics and /api/v1/topics/{topic} | Administrator or owning client |
| POST | /api/v1/topics/{topic}/records | Owning client |
| GET | /api/v1/topics/{topic}/partitions/{partition}/records | Owning client |
| POST, GET | /api/v1/groups/{group}/offsets | Owning client |

Every API request needs a bearer token whose SHA-256 hash is
configured. The endpoints of Day 01 to Day 04 are unchanged. See
API_CONTRACTS.md, D5.01 to D5.11, for bodies, errors and every
CLOUDFORGE_BROKER_* variable.

## 9. Delivery, Ordering and Recovery Rules

- Order holds within one partition only.
- A publish is acknowledged after its records are forced to the
  device with sync always, the default. With sync os, records the
  operating system had not written yet can be lost with a power
  failure.
- An answer that is lost leaves the result of a publish unknown;
  repeating it can store the records twice.
- A consumer fetches, processes and then commits the next offset.
  After a failure it can process records again, so processing must
  tolerate repetition.
- One consumer reads a partition for a group at a time. The
  broker does not assign partitions or fence consumers.
- A commit never moves backwards: 409 OFFSET_REGRESSION.
- A damaged partition is quarantined and answered with 503; the
  others continue and health reports DEGRADED.
- A damaged offsets.log stops the start with exit code 3.

## 10. Operating Instructions

Use Ubuntu WSL for builds, Docker and runtime verification,
and Windows PowerShell for Git delivery.

Build:

    ./mvnw -B clean package -DskipTests

Complete regression against cloudforge_test:

    export AGENT_JAR="$(realpath node-agent/target/node-agent-0.1.0-SNAPSHOT.jar)"
    export GATEWAY_JAR="$(realpath gateway/target/gateway-0.1.0-SNAPSHOT.jar)"
    JDK_JAVA_OPTIONS="-XX:-EnableDynamicAgentLoading" \
    ./mvnw -B test \
        -Dcloudforge.e2e.enabled=true \
        "-Dcloudforge.e2e.agent.jar=$AGENT_JAR" \
        "-Dcloudforge.e2e.gateway.jar=$GATEWAY_JAR" \
        -Dcloudforge.docker.enabled=true

Broker, with CLOUDFORGE_BROKER_DATA_DIR and the token hashes set:

    java -jar message-broker/target/message-broker-0.1.0-SNAPSHOT.jar

Broker consumer demonstration, with its own temporary broker:

    bash scripts/demo-broker-consumer.sh

Broker benchmark, after a full build:

    bash scripts/benchmark-broker.sh

The other scripts are described in the Day 04 handoff.

Do not expose the local Control Plane, the gateway or the broker
publicly.

## 11. Preserved Executable Artifacts

| Artifact | SHA-256 |
|---|---|
| control-plane-0.1.0-SNAPSHOT.jar | d873aa0bfb06d4dd48d3be6f116c14e5ca9f460b92b1c3732f64bdd862ac8e52 |
| node-agent-0.1.0-SNAPSHOT.jar | 6e71dc0df2acab3f86a43ae6e05f34e0f13dd606496581803750ce53d2a6cccd |
| gateway-0.1.0-SNAPSHOT.jar | e6d0557abee4e03b65812665a107cd4c55ea63f538fe7508c1a6b69637d98320 |
| message-broker-0.1.0-SNAPSHOT.jar | 6424a6e6b0f3db9f402f42f0445b0eb88b39b126dc3f944fb42de662b67ce5a0 |

The fingerprints identify the verified local build and do
not establish reproducible builds.

## 12. Security and Known Limitations

Verified protections added in Day 05:

- Tokens are configured only as SHA-256 hashes and compared
  before a resource is looked up.
- A client reaches only its own topics and offsets.
- The data directory is private to its user, locked against a
  second broker, and refused on shared, network and memory file
  systems.
- Record keys and values are never logged.
- Request sizes, concurrent requests, topics, partitions and
  partition sizes are bounded, and a minimum of free disk space
  is kept.

Known limitations:

- One broker process with one copy of the data: no replication
  and no high availability.
- Records are never deleted; a full partition refuses records.
- At-least-once delivery; no transactions, no exactly-once.
- No partition assignment, rebalancing or fencing for consumer
  groups.
- A partition count cannot be changed.
- HTTP only, on a loopback address; not Kafka wire-compatible.
- A loss of power was not simulated; the force of every append is
  verified in tests.
- Unfinished request headers can delay answers for up to 15
  seconds.
- The benchmark measures one development machine and runs on
  request, not in CI.
- The Day 04 limitations remain.

## 13. Day 06 Development Direction

The development playbook defines Day 06 as managed
infrastructure and monitoring:

1. Design provisioning: database request, status and ownership.
2. Provision PostgreSQL: an isolated database and role with
   validated identifiers.
3. Protect credentials: generated secrets, restricted privileges
   and no passwords in logs.
4. Manage the lifecycle: list, inspect and delete with explicit
   confirmation; test isolation.
5. Storage metadata: allocation, capacity and ownership.
6. RAID feasibility: verify the WSL kernel and mdadm before any
   disk operation.
7. Disposable disks: isolated virtual disk files only.
8. RAID prototype if it is supported, else a documented
   limitation.
9. Metrics: deployment latency, command counts and node health
   with Micrometer.
10. Logging: structured logs, correlation IDs and audit events
    with secrets removed.
11. Visualization with Prometheus and Grafana only if the memory
    permits it, else a metrics endpoint.
12. Tests, documentation and delivery.

Completion gate of the playbook: database isolation and metrics
demonstrated, and RAID claimed only if it was tested safely.

Approved design:

- A provisioning package in the Control Plane and a second
  PostgreSQL 17 container with its own volume on
  127.0.0.1:5434. The platform database is never a target.
- New migrations from V5 for managed databases, storage
  allocations, project access tokens and audit events.
- REQUESTED, PROVISIONING, READY or FAILED, then DELETING and
  DELETED. The request is stored before anything is created.
- One access token per project, stored as a hash. The operator
  token reaches every project.
- A provisioning role without superuser rights and one login per
  database. Passwords are generated on request, returned once
  and never stored.
- Deletion repeats the database name and removes only verified
  objects.
- Capacity is reserved in bytes. A disk quota is not enforced.
- Metrics in the Prometheus format, structured logs with request
  IDs, and optional local Prometheus and Grafana containers.
- A RAID 1 test on three temporary 256 MiB files only.

## 14. Starting Day 06

Begin only after the D5.12 delivery is verified on GitHub.

Synchronize local main with the verified remote main and
confirm that the working tree is clean.

Read:

- README.md
- docs/ARCHITECTURE.md
- docs/API_CONTRACTS.md
- docs/DATABASE_DESIGN.md
- docs/DECISIONS.md
- docs/BENCHMARKS.md
- docs/DEVELOPMENT_PROGRESS.md
- docs/DAILY_HANDOFF.md
- The development playbook

Source code and applied migrations remain authoritative
for exact implementation details.

---

**Historical checkpoint notice**

The Day 04 technical handoff follows below.

Its environment snapshots, test counts, implementation status
and pending tasks describe the earlier Day 04 checkpoint.

The Day 05 handoff above defines the current baseline.

---

# CloudForge - Day 04 Technical Handoff

**Date:** 2026-12-17 (IST)

**Next sprint:** Day 05 - Persistent Event Broker

**Status:** Local engineering acceptance passed.
Final GitHub delivery of D4.12 is in progress.

## 1. Delivery Baseline

- Repository: https://github.com/Goutham-N-17/CloudForge
- Day 04 baseline: 872f4fa, the merge of pull request #33.
- Last merged implementation: d1ed064, pull request #45.
- D4.00 through D4.11: completed and merged.
- D4.12: final acceptance, packaging and handoff, delivered
  through its own pull request.

| Task | Pull request | Merge commit |
|---|---:|---|
| D4.00 Baseline inspection and D4.01 Gateway foundation | #34 | 66c6e1d |
| D4.02 Reverse proxy | #35 | 8cc87ec |
| D4.03 Backends from the Control Plane | #36 | 3e578f4 |
| Gateway listener without Nagle delay | #37 | 2f72866 |
| D4.04 Round robin | #38 | 3ded494 |
| D4.05 Active-backup | #39 | f24286e |
| D4.06 Backend health monitoring | #40 | 6c09656 |
| D4.07 Failover and error handling | #41 | 1933c31 |
| D4.08 Token bucket | #42 | a351c46 |
| D4.09 Bounded client limiter | #43 | b8366f8 |
| D4.10 Rate limit policies | #44 | a82b3bf |
| D4.11 Real workload gateway E2E and benchmarks | #45 | d1ed064 |

The D4.12 merge commit and its main branch CI result must
be read from GitHub after delivery.

## 2. Current Architecture

CloudForge consists of four Maven modules:

| Module | Responsibility |
|---|---|
| common | Shared contracts and utilities |
| control-plane | Nodes, commands, deployments, scheduling, reconciliation and gateway routes |
| node-agent | Resource collection, command execution and Docker containers |
| gateway | HTTP reverse proxy, load balancing, health checks and rate limits |

The Control Plane remains a modular monolith and the only
component that accesses PostgreSQL.

The gateway is a separate plain Java process without Spring.
It listens on 127.0.0.1:8090 by default and reads its routes
every 2 seconds from GET /api/v1/gateway/routes with a
gateway token. It keeps no state in a database: routes,
health states and rate limit buckets live in its memory.

The gateway forwards /apps/{project}/{application}/{rest} to
127.0.0.1:{hostPort} of each RUNNING deployment of the
application, because containers publish their ports on the
loopback address of the host.

## 3. Verified Day 04 Implementation

- Gateway module with a validated configuration that accepts
  only a loopback listen address.
- Reverse proxy for GET, HEAD, POST, PUT, PATCH, DELETE and
  OPTIONS with path, query and body, hop-by-hop header
  removal, X-Forwarded headers, body limits and timeouts.
- Routes from a read-only Control Plane endpoint protected by
  a separate gateway token whose SHA-256 hash the Control
  Plane stores.
- Round robin among healthy backends, exact under
  concurrency.
- Active-backup with the oldest deployment as primary and
  automatic failback.
- Health probes every second with a 500 ms timeout, down
  after 3 failures, up after 2 successes; a new backend is
  UNKNOWN until its first success.
- 503 NO_HEALTHY_BACKEND without a healthy backend and no
  automatic retries.
- Token bucket on monotonic time with Retry-After rounded up.
- Per-route, per-client limits in a bounded table of 10000
  keys by default; only full buckets are evicted and a shared
  overflow bucket applies when the table is full.
- 429 RATE_LIMITED; the client is the TCP peer, and
  X-Forwarded-For is read only from configured trusted
  proxies.
- Gateway E2E tests with two real nginx workloads, and an
  on-request benchmark with tolerances fixed in the test.

## 4. Engineering Acceptance

| Metric | Verified result |
|---|---:|
| Production Java files | 318 |
| Test-source Java files | 309 |
| Total Java source files | 627 |
| Automated tests | 9879 |
| Passing automated tests | 9878 |
| Executed test suites | 296 |
| Failures | 0 |
| Errors | 0 |
| Skipped tests | 1, the on-request benchmark |
| Distributed E2E tests | 28/28 |
| Real Docker runtime tests, Docker 29.10.0 | 28/28 |
| Real Docker runtime tests, Docker 29.4.1 | 28/28 |
| Workload lifecycle demonstration runs | 3/3 |
| Executable artifact integrity | 3/3 |
| Database migrations | 4 |
| Architecture decision records | 197 |

The E2E and Docker tests are included in the complete
regression of 9879 tests.

Final Linux regression duration: 12 minutes 59 seconds.

Clean packaging duration: 19 seconds.

Test counts are not code coverage measurements.

Gateway benchmark of D4.11, 16 client threads, 20 seconds
per mode:

| Measurement | Result |
|---|---:|
| Requests a second, direct to one backend | 886.7 |
| Requests a second, round robin | 322.8 |
| Requests a second, active-backup | 400.6 |
| Round robin distribution | 3714 / 3714 |
| Active-backup distribution | 9548 / 0 |
| Limiter accepted of its upper bound | 1695 of 1703 |
| Failover under load | 4488 ms |
| Recovery under load | 1484 ms |

See D4.11 and D4.12 in BENCHMARKS.md for the measurements
and their limitations.

## 5. Development Environment

Windows repository:

    C:\SEM-07\Cloud_Project

Ubuntu WSL repository:

    /mnt/c/SEM-07/Cloud_Project

| Component | Verified environment |
|---|---|
| Linux distribution | Ubuntu 24.04.1 LTS |
| WSL kernel | 6.6.87.2-microsoft-standard-WSL2 |
| Java and javac | 21.0.13.1 |
| Maven Wrapper distribution | 3.9.16 |
| Spring Boot | 3.5.16 |
| PostgreSQL | 17.12 |
| Docker client | 29.10.1 |
| Docker server | 29.10.0 |
| Docker API | 1.57 |
| Docker Compose | 5.8.0 |
| Storage driver | overlay2 |
| Cgroup driver and version | systemd, 2 |

Observed on 2026-12-17: 12 logical CPUs and 7 GiB of
memory visible to WSL. These are environment snapshots,
not workload capacity.

## 6. Docker Runtime Prerequisites

- The Agent user needs access to the Docker socket.
- The E2E tests, the benchmark and the demonstration use
  nginx:alpine and pull it when it is missing.
- Published container ports bind to 127.0.0.1 only, so the
  gateway must run on the host of the containers.
- CloudForge containers are named cloudforge-<workloadId>
  and carry the labels com.cloudforge.managed,
  com.cloudforge.node-id, com.cloudforge.workload-id and
  com.cloudforge.generation.
- The Agent never removes containers. Stopped containers
  remain until an operator removes them.
- Remove only containers whose labels name a node of the
  current test or demonstration.

## 7. PostgreSQL Baseline

| Database | Purpose | Migration version |
|---|---|---|
| cloudforge | Development runtime | V3 |
| cloudforge_test | Automated tests | V4 |

Day 04 added no migration. The development database keeps
its 2 nodes. The Control Plane applies V4 at its next start;
D4.12 verified this again on a copy of the database with the
Day 04 executable.

Migrations V1 to V4 are immutable. Day 05 schema changes
require a new migration.

Never use cloudforge_test for manual runs or the
demonstration, and never use cloudforge for tests.

## 8. API Contracts

Control Plane endpoint added in Day 04:

| Method | Path | Caller |
|---|---|---|
| GET | /api/v1/gateway/routes | Gateway |

Gateway endpoints, on 127.0.0.1:8090 by default:

| Method | Path | Purpose |
|---|---|---|
| GET, HEAD | /gateway/health | Gateway health |
| GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS | /apps/{project}/{application}/{rest} | Forwarded to a backend of the application |

The routes endpoint requires the gateway token as a bearer
token; the Control Plane stores its SHA-256 hash in
CLOUDFORGE_GATEWAY_TOKEN_HASH. It lists deployments that are
desired and last observed RUNNING on a READY node with a host
port, oldest first, without node data.

Gateway errors: 400 INVALID_REQUEST, 404 ROUTE_NOT_FOUND,
405 METHOD_NOT_ALLOWED, 413 PAYLOAD_TOO_LARGE, 429
RATE_LIMITED, 500 INTERNAL_ERROR, 502 BAD_GATEWAY, 503
NO_HEALTHY_BACKEND, 503 GATEWAY_BUSY and 504 GATEWAY_TIMEOUT.

The Day 01 to Day 03 endpoints are unchanged. See
API_CONTRACTS.md for the routing rules, the response bodies
and every CLOUDFORGE_GATEWAY_* variable.

## 9. Gateway Routing, Health and Limits

- The gateway replaces its routes only with a complete valid
  answer that is not older than the routes in use. A failed
  poll, for example while the Control Plane is unreachable,
  keeps the routes in use.
- One balancing mode applies to every route:
  CLOUDFORGE_GATEWAY_BALANCING is round-robin or
  active-backup.
- Health states are kept per backend. A backend removed from
  the routes loses its state; one that returns starts as
  UNKNOWN.
- A request is sent to one backend only. A failed request is
  answered with 502 or 504, never retried.
- Limits apply per route and client address. A route can have
  its own capacity and rate or no limit through
  CLOUDFORGE_GATEWAY_RATE_ROUTES.
- /gateway/health is never limited.
- Limits and health states are per gateway process and are
  lost when it restarts.

## 10. Operating Instructions

Use Ubuntu WSL for builds, Docker and runtime verification,
and Windows PowerShell for Git delivery.

Build:

    ./mvnw -B clean package -DskipTests

Complete regression against cloudforge_test:

    export AGENT_JAR="$(realpath node-agent/target/node-agent-0.1.0-SNAPSHOT.jar)"
    export GATEWAY_JAR="$(realpath gateway/target/gateway-0.1.0-SNAPSHOT.jar)"
    JDK_JAVA_OPTIONS="-XX:-EnableDynamicAgentLoading" \
    ./mvnw -B test \
        -Dcloudforge.e2e.enabled=true \
        "-Dcloudforge.e2e.agent.jar=$AGENT_JAR" \
        "-Dcloudforge.e2e.gateway.jar=$GATEWAY_JAR" \
        -Dcloudforge.docker.enabled=true

Distributed E2E gate, as in CI:

    bash scripts/verify-command-e2e.sh

Gateway benchmark, against cloudforge_test after a full
build:

    bash scripts/benchmark-gateway.sh

Start the gateway with the gateway token, after the Control
Plane was started with its hash:

    java -jar gateway/target/gateway-0.1.0-SNAPSHOT.jar

Workload lifecycle demonstration, with the PostgreSQL
settings of a database used only for demonstrations:

    bash scripts/demo-workload-lifecycle.sh

Do not expose the local Control Plane or the gateway
publicly.

## 11. Preserved Executable Artifacts

| Artifact | SHA-256 |
|---|---|
| control-plane-0.1.0-SNAPSHOT.jar | 988cf474d6027940b57bf772cb0a9b57b49894490d5bd3f55d76cb1c1d0f6510 |
| node-agent-0.1.0-SNAPSHOT.jar | 5dd842514016d4f3adc74109d94cbdc4ba698ec6199d4065dcd52cc4712766dd |
| gateway-0.1.0-SNAPSHOT.jar | 67875f26a8f4f6aac9d1b3be0a39d2443d7228f92fa5fbfbe1965ff7c17b45a3 |

The fingerprints identify the verified local build and do
not establish reproducible builds.

## 12. Security and Known Limitations

Verified protections added in Day 04:

- Gateway token stored only as a SHA-256 hash in the Control
  Plane, accepted only on the routes endpoint, and refused
  there for the operator token and node credentials.
- The routes endpoint returns no node identifiers, hostnames
  or addresses.
- The gateway listens on a loopback address only and accepts
  a plain HTTP Control Plane URL only for a loopback host.
- Configuration errors stop the gateway with exit code 2 and
  name the variable without its value.
- Rejected dot segments and absolute-form targets; no
  backend addresses or exception details in error messages.
- Spoofed X-Forwarded-For from an untrusted client is
  ignored and not forwarded.
- Rate limit storage is bounded.

Known limitations:

- HTTP only: no TLS termination, WebSocket or HTTP/2.
- One gateway process: no gateway high availability, and
  limits are not shared between gateway processes.
- The gateway reaches only loopback-published ports on its
  own host; cross-node routing is not implemented.
- Requests are not retried on another backend; a request to
  a backend that fails before it is marked UNHEALTHY fails.
- A proxied request costs about 1.7 ms of gateway CPU,
  mostly in the JDK HttpClient that sends it; through the
  gateway, round robin reached about a third of the direct
  throughput in the D4.11 benchmark.
- One balancing mode for all routes.
- The benchmark measures one development machine and runs
  on request, not in CI.
- The Day 03 limitations remain: missing workloads are
  reported, not corrected; workloads are not moved when a
  node fails; one operator token; no dependency or image
  scanning; exactly-once external side effects are not
  guaranteed.

## 13. Day 05 Development Direction

The development playbook defines Day 05 as a persistent
event broker: publish to partitioned append-only logs, fetch
by logical offset, persist consumer-group progress and
recover safely after a restart.

1. D5.00 Baseline inspection and architecture review.
2. D5.01 Broker contract and foundation.
3. D5.02 Topic registry.
4. D5.03 Partition selection.
5. D5.04 Append-only partition storage.
6. D5.05 Record framing and startup recovery.
7. D5.06 Producer API.
8. D5.07 Consumer fetch API.
9. D5.08 Logical offset index.
10. D5.09 Persistent consumer-group offsets.
11. D5.10 Consumer-group semantics.
12. D5.11 Restart, concurrency and fault testing.
13. D5.12 Benchmark, documentation and delivery.

Proposed scope: a single broker process with exclusive
storage ownership, partition-local ordering, explicit fetch
and offset commits and bounded local persistence. It is not
Kafka wire-compatible, replicated, highly available or
exactly-once. Broker outages must not break the existing
orchestration path.

Decisions that need approval before code or migrations:
module placement, HTTP contracts with authentication and
ownership, an immutable partition count, payload and storage
limits, record format and checksum, sync and acknowledgement
policy, offset commit semantics, startup recovery and
corruption handling, and testing thresholds.

This is the playbook sequence, not an approved Day 05
design.

## 14. Starting Day 05

Begin only after the D4.12 delivery is verified on GitHub.

Synchronize local main with the verified remote main and
confirm that the working tree is clean.

Read:

- README.md
- docs/ARCHITECTURE.md
- docs/API_CONTRACTS.md
- docs/DATABASE_DESIGN.md
- docs/DECISIONS.md
- docs/BENCHMARKS.md
- docs/DEVELOPMENT_PROGRESS.md
- docs/DAILY_HANDOFF.md
- The development playbook

Source code and applied migrations remain authoritative
for exact implementation details.

---

**Historical checkpoint notice**

The Day 03 technical handoff follows below.

Its environment snapshots, test counts, implementation status
and pending tasks describe the earlier Day 03 checkpoint.

The Day 04 handoff above defines the current baseline.

---

# CloudForge - Day 03 Technical Handoff

**Date:** 2026-12-15 (IST)

**Next sprint:** Day 04 - Load Balancer and Rate Limiter

**Status:** Local engineering acceptance passed.
Final GitHub delivery of D3.12 is in progress.

## 1. Delivery Baseline

- Repository: https://github.com/Goutham-N-17/CloudForge
- Day 03 baseline: e9970fd, the merge of pull request #21.
- Last merged implementation: ff35bb8, pull request #32.
- D3.00 through D3.11: completed and merged.
- D3.12: final acceptance, packaging and handoff, delivered
  through its own pull request.

| Task | Pull request | Merge commit |
|---|---:|---|
| D3.01 Workload runtime abstraction | #22 | 10ac8a0 |
| D3.02 Docker runtime adapter | #23 | 3286aae |
| D3.03 Stable workload identity | #24 | aa1a82e |
| D3.04 Application and workload schema | #25 | 69406e4 |
| D3.05 Resource limits | #26 | 18c9c94 |
| D3.06 Capacity reservations | #27 | dcb5d5c |
| D3.07 Capacity-aware scheduler | #28 | 7accfff |
| D3.08 Deployment API and workload commands | #29 | 24b84b1 |
| D3.09 Workload status reporting | #30 | fbce447 |
| D3.10 Inventory reconciliation | #31 | 4aa0f43 |
| D3.11 Real container lifecycle E2E | #32 | ff35bb8 |

The D3.12 merge commit and its main branch CI result must
be read from GitHub after delivery.

## 2. Current Architecture

CloudForge consists of three Maven modules:

| Module | Responsibility |
|---|---|
| common | Shared contracts and utilities |
| control-plane | Nodes, commands, deployments, scheduling and reconciliation |
| node-agent | Resource collection, command execution and Docker containers |

The Control Plane remains a modular monolith and the only
component that accesses PostgreSQL.

The Node Agent initiates all communication through REST.

PostgreSQL is authoritative for desired state: projects,
applications, releases, deployments, workloads and resource
reservations. The Docker engine of each node holds the
actual containers, which the Agent reports.

Hybrid workload reporting is implemented: heartbeats, a
status report every 15 seconds and after each change, and a
complete inventory at Agent start, every five minutes and
after the node was unreachable.

## 3. Verified Day 03 Implementation

- Container runtime interface with success, failure and
  uncertain outcomes.
- Docker adapter with labelled containers, enforced CPU,
  memory and process limits and loopback-published ports.
- One container per workload across repeated, concurrent
  and interrupted starts.
- Application and workload schema V4 with PostgreSQL rules
  for identities, states and reservations.
- CPU, memory and port reservations in the transaction that
  creates the deployment.
- Placement on the best fitting READY node.
- Operator API to deploy, read, stop and restart, protected
  by an operator token and idempotent by Idempotency-Key.
- WORKLOAD_START, WORKLOAD_STOP and WORKLOAD_RESTART commands
  through the durable command engine.
- Workload status reports and complete inventories.
- Node reconciliation from an inventory, without starting,
  stopping or removing containers.
- Real container lifecycle across two packaged Agents.
- Deployments, reservations and node identities that survive
  a Control Plane restart while the container keeps running.

## 4. Engineering Acceptance

| Metric | Verified result |
|---|---:|
| Production Java files | 265 |
| Test-source Java files | 278 |
| Total Java source files | 543 |
| Passing automated tests | 9608 |
| Executed test suites | 269 |
| Failures | 0 |
| Errors | 0 |
| Skipped tests | 0 |
| Distributed E2E tests | 25/25 |
| Real Docker runtime tests, Docker 29.10.0 | 28/28 |
| Real Docker runtime tests, Docker 29.4.1 | 28/28 |
| Workload lifecycle demonstration runs | 3/3 |
| Executable artifact integrity | 2/2 |
| Database migrations | 4 |
| Architecture decision records | 180 |

The E2E and Docker tests are included in the complete
regression of 9608 tests.

Final Linux regression duration: 10 minutes 26 seconds.

Clean packaging duration: 25 seconds.

Test counts are not code coverage measurements.

See D3.12 in BENCHMARKS.md for the measurements.

## 5. Development Environment

Windows repository:

    C:\SEM-07\Cloud_Project

Ubuntu WSL repository:

    /mnt/c/SEM-07/Cloud_Project

| Component | Verified environment |
|---|---|
| Linux distribution | Ubuntu 24.04.1 LTS |
| WSL kernel | 6.6.87.2-microsoft-standard-WSL2 |
| Java and javac | 21.0.13.1 |
| Maven Wrapper distribution | 3.9.16 |
| Spring Boot | 3.5.16 |
| PostgreSQL | 17.12 |
| Docker client | 29.10.1 |
| Docker server | 29.10.0 |
| Docker API | 1.57 |
| Docker Compose | 5.8.0 |
| Storage driver | overlay2 |
| Cgroup driver and version | systemd, 2 |

Observed on 2026-12-15: 12 logical CPUs and 7 GiB of
memory visible to WSL. These are environment snapshots,
not workload capacity.

## 6. Docker Runtime Prerequisites

- The Agent user needs access to the Docker socket.
- The E2E tests and the demonstration use nginx:alpine and
  pull it when it is missing.
- Published container ports bind to 127.0.0.1 only.
- CloudForge containers are named cloudforge-<workloadId>
  and carry the labels com.cloudforge.managed,
  com.cloudforge.node-id, com.cloudforge.workload-id and
  com.cloudforge.generation.
- The Agent never removes containers. Stopped containers
  remain until an operator removes them.
- Remove only containers whose labels name a node of the
  current test or demonstration.

## 7. PostgreSQL Baseline

| Database | Purpose | Migration version |
|---|---|---|
| cloudforge | Development runtime | V3 |
| cloudforge_test | Automated tests | V4 |

The development database keeps its 2 nodes. The Control
Plane applies V4 at its next start; this was verified on a
copy of the database.

Migrations V1 to V4 are immutable. Day 04 schema changes
require a new migration.

Never use cloudforge_test for manual runs or the
demonstration, and never use cloudforge for tests.

## 8. API Contracts

| Method | Path | Caller |
|---|---|---|
| POST | /api/v1/deployments | Operator |
| GET | /api/v1/deployments/{deploymentId} | Operator |
| POST | /api/v1/deployments/{deploymentId}/stop | Operator |
| POST | /api/v1/deployments/{deploymentId}/restart | Operator |
| POST | /api/v1/agents/{nodeId}/workloads/status | Node Agent |
| POST | /api/v1/agents/{nodeId}/workloads/inventory | Node Agent |

Operator requests carry a bearer token whose SHA-256 hash
is configured as CLOUDFORGE_OPERATOR_TOKEN_HASH. Write
requests require an Idempotency-Key header.

The Day 01 and Day 02 endpoints are unchanged. See
API_CONTRACTS.md for request bodies and error codes.

## 9. Workload State and Reconciliation

- Lock order: application, node, command, attempt,
  workload, reservation.
- No Docker operation runs while a database lock is held.
- Resources are released only after the Agent confirms
  that the container stopped.
- A node with reconciliationRequired receives no new start
  commands. Only an accepted inventory with no untracked
  running or unidentified container clears the flag.
- A restart without result stays RECONCILING until an
  inventory of its node ends it as FAILED.

## 10. Operating Instructions

Use Ubuntu WSL for builds, Docker and runtime verification,
and Windows PowerShell for Git delivery.

Build:

    ./mvnw -B clean package -DskipTests

Complete regression against cloudforge_test:

    export AGENT_JAR="$(realpath node-agent/target/node-agent-0.1.0-SNAPSHOT.jar)"
    JDK_JAVA_OPTIONS="-XX:-EnableDynamicAgentLoading" \
    ./mvnw -B test \
        -Dcloudforge.e2e.enabled=true \
        "-Dcloudforge.e2e.agent.jar=$AGENT_JAR" \
        -Dcloudforge.docker.enabled=true

Workload lifecycle demonstration, with the PostgreSQL
settings of a database used only for demonstrations:

    bash scripts/demo-workload-lifecycle.sh

It prints the command that removes its stopped container.

Do not expose the local Control Plane publicly.

## 11. Preserved Executable Artifacts

| Artifact | SHA-256 |
|---|---|
| control-plane-0.1.0-SNAPSHOT.jar | 7aeb6895b79ba4bdea4c478bce57ed548f1d8a94b497769e513cc371f82b1f94 |
| node-agent-0.1.0-SNAPSHOT.jar | b68aa27a75f9296bc797108351b4081b08bdec323127e73b2720f11f35f7df91 |

The fingerprints identify the verified local build and do
not establish reproducible builds.

## 12. Security and Known Limitations

Verified protections added in Day 03:

- Operator token stored only as a SHA-256 hash.
- Workload reports accepted only with the credential of the
  node in the path.
- Containers limited in CPU, memory and processes, with
  ports published on the loopback address.
- Containers are created with no-new-privileges and without
  volumes, privileged mode or a command override.
- Containers that CloudForge does not own are counted and
  never changed.

Known limitations:

- Missing and mismatched workloads are reported, not
  corrected; the operator restarts or stops them.
- Workloads are not moved to another node when a node
  fails.
- A container that appears after reconciliation is counted
  but does not block new starts on the node.
- A node with more than 500 CloudForge containers sends no
  inventory and stays unreconciled.
- The Agent executes one command at a time, so a slow image
  pull delays the commands that follow.
- Two Agents on one Docker engine register its capacity
  twice; this setup is for tests only.
- One operator token; there are no users or roles.
- Plain HTTP on the loopback address; no TLS.
- The Control Plane restart is verified by the
  demonstration, not by an automated CI test.
- No dependency or container image scanning is configured.
- Exactly-once external side effects are not guaranteed.

## 13. Day 04 Development Direction

The development playbook defines Day 04 as the load
balancer and rate limiter:

1. Gateway scope: HTTP reverse proxy for registered
   backends only.
2. Request forwarding with method, path, query and body,
   timeouts and hop-by-hop headers.
3. Backend registration for application routes.
4. Thread-safe round robin among healthy instances.
5. Active-backup policy.
6. Health checks with failure and recovery thresholds.
7. Failover: 503 without a healthy backend, no unsafe
   automatic retries.
8. Token bucket with monotonic time.
9. Concurrency control and bounded key storage.
10. Per-client or per-route limits with 429 and Retry-After.
11. Distribution, failover and limiter accuracy measurements.
12. Delivery through CI.

Completion gate: two local instances demonstrate
distribution and failover, and concurrent requests obey the
configured limits.

This is the playbook sequence, not an approved Day 04
design. The architecture, contracts and module placement
need approval before implementation.

## 14. Starting Day 04

Begin only after the D3.12 delivery is verified on GitHub.

Synchronize local main with the verified remote main and
confirm that the working tree is clean.

Read:

- README.md
- docs/ARCHITECTURE.md
- docs/API_CONTRACTS.md
- docs/DATABASE_DESIGN.md
- docs/DECISIONS.md
- docs/BENCHMARKS.md
- docs/DEVELOPMENT_PROGRESS.md
- docs/DAILY_HANDOFF.md
- The development playbook

Source code and applied migrations remain authoritative
for exact implementation details.

---

**Historical checkpoint notice**

The Day 02 technical handoff follows below.

Its environment snapshots, test counts, implementation status
and pending tasks describe the earlier Day 02 checkpoint.

The Day 03 handoff above defines the current baseline.

---

# CloudForge - Day 02 Technical Handoff

**Date:** 2026-12-14 (IST)

**Next sprint:** Day 03 - Container and Workload Orchestration

**Status:** Local engineering acceptance passed.
Final technical handoff and GitHub delivery remain in progress.

## 1. Delivery Baseline

- Repository: https://github.com/Goutham-N-17/CloudForge
- Current branch: feature/day-02-final-acceptance.
- Previous delivered implementation: ece1205.
- Previous merged pull request: #20.
- D2.01 through D2.11: completed.
- D2.12.1 through D2.12.5: completed.
- Final technical handoff and GitHub delivery: in progress.

The final Day 02 merge commit and main branch CI result
must be obtained after delivery.

Do not assume that ece1205 is the final Day 02 commit.

## 2. Current Architecture

CloudForge consists of three active Maven modules:

| Module | Responsibility |
|---|---|
| common | Shared contracts and utilities |
| control-plane | Authoritative infrastructure and command management |
| node-agent | Linux resource collection and command execution |

The Control Plane remains a modular monolith.

The Node Agent is an independently executable Java process.

The Agent initiates communication through REST APIs.

PostgreSQL is authoritative for infrastructure metadata,
node lifecycle state and durable command state.

The Agent does not directly access PostgreSQL.

Containers-first orchestration remains the approved direction.
Virtual machine management is deferred.

Hybrid workload reporting remains the approved design:
lightweight heartbeats, separate workload status reporting
and periodic full inventory reconciliation.

Full workload reporting and reconciliation are not yet implemented.

## 3. Verified Day 02 Implementation

- Standalone Java Node Agent.
- Secure enrollment and persistent node credentials.
- Linux CPU, memory and disk capacity collection.
- Independent authenticated heartbeat processing.
- Persistent heartbeat sequence tracking.
- Durable command and execution-attempt schema.
- Explicit command lifecycle transitions.
- Transactional command creation.
- Atomic command claiming.
- Lease-based command execution.
- Authenticated execution result reporting.
- Bounded retry and lease expiration recovery.
- Stale execution result rejection.
- Agent disconnection and restart recovery.
- Deterministic distributed communication fault injection.

The implemented command executor supports NO_OP.

Real Docker workload execution belongs to Day 03.

## 4. Engineering Acceptance

| Metric | Verified result |
|---|---:|
| Production Java files | 175 |
| Test-source Java files | 232 |
| Total Java source files | 407 |
| Passing automated tests | 9038 |
| Executed test suites | 227 |
| Failures | 0 |
| Errors | 0 |
| Skipped tests | 0 |
| Distributed E2E scenarios | 20/20 |
| Packaging acceptance checks | 27/27 |
| Targeted instrumentation tests | 76/76 |
| Architecture decision records | 157 |
| Documentation consolidation tasks | 9/9 |
| Historical documentation checks | 6/6 |

The 20 distributed E2E scenarios are included in the
complete regression inventory.

Final Linux regression duration: 14 minutes 34 seconds.

Original clean packaging duration: 1 minute 46 seconds.

The complete regression passed with dynamic Java agent
loading disabled.

Test counts are not code coverage measurements.

## 5. Development Environment

Windows repository:

    C:\SEM-07\Cloud_Project

Ubuntu WSL repository:

    /mnt/c/SEM-07/Cloud_Project

Editor: VS Code.

| Component | Verified environment |
|---|---|
| Linux distribution | Ubuntu 24.04.1 LTS |
| WSL kernel | 6.6.87.2-microsoft-standard-WSL2 |
| Architecture | x86_64 |
| Java and javac | 21.0.13.1 |
| Maven Wrapper distribution | 3.9.16 |
| Spring Boot | 3.5.16 |
| Docker client | 29.10.1 |
| Docker server | 29.10.0 |
| Docker API | 1.57 |
| Docker Compose | 5.8.0 |
| Storage driver | overlay2 |
| Cgroup driver | systemd |
| Cgroup version | 2 |

Linux JAVA_HOME:

    /usr/lib/jvm/java-21-openjdk-amd64

Observed Linux resources on 2026-12-14:

- 12 logical CPUs visible to WSL.
- 7.6 GiB total Linux memory.
- 6.9 GiB available Linux memory.
- 2.0 GiB unused swap.
- 136 GiB available on the Windows workspace filesystem.
- 944 GiB reported available in the WSL virtual filesystem.

These values are environment snapshots, not guaranteed
future workload capacity.

The WSL virtual filesystem capacity does not represent
additional physical storage.

## 6. Docker Runtime Prerequisites

Docker daemon access was verified successfully.

The Docker socket is owned by root:docker with mode 660.

The development user belongs to the docker group.

The observed Docker data directory is:

    /var/snap/docker/common/var-lib-docker

Do not replace or reinstall the existing working Docker
environment without an identified requirement.

Docker group membership provides powerful host privileges.

Do not expose the Docker socket publicly, weaken its
permissions or accept unrestricted Docker arguments
from remote command payloads.

Useful existing local images include:

- hello-world:latest
- busybox:latest
- nginx:1.25
- postgres:17

These images were present locally during inspection.

Day 03 must verify actual container execution separately.

Preserve unrelated containers, images and volumes.

## 7. PostgreSQL Baseline

| Database object | Count |
|---|---:|
| Application tables | 6 |
| Application columns | 84 |
| Named constraints | 73 |
| Database indexes | 26 |
| Successful Flyway migrations | 3 |

Current schema version: V3.

Application tables:

- nodes
- node_metrics
- enrollment_tokens
- node_credentials
- commands
- command_attempts

The Flyway metadata table is excluded from these counts.

Development database: cloudforge.

Integration and CI database: cloudforge_test.

PostgreSQL service: postgres.

Container: cloudforge-postgres.

Host address: 127.0.0.1.

Host port: 5433.

Both development and test databases reached schema V3.

Do not modify applied V1, V2 or V3 migrations.

New schema changes require new versioned Flyway migrations.

Do not delete the PostgreSQL volume or reset the development
database to prepare for Day 03.

## 8. API and Command Engine Contracts

Implemented HTTP endpoints:

| Method | Endpoint |
|---|---|
| GET | /api/v1/health |
| GET | /actuator/health |
| POST | /api/v1/agents/register |
| POST | /api/v1/agents/{nodeId}/heartbeat |
| POST | /api/v1/agents/{nodeId}/commands/claim |
| POST | /api/v1/agents/{nodeId}/commands/{commandId}/result |

Enrollment uses a short-lived single-use enrollment token.

Subsequent Agent communication uses a per-node
Bearer credential.

Preserve existing strict JSON validation and authorization.

Command creation remains an internal application service.
Public administrative command creation is not implemented.

Read API_CONTRACTS.md and production DTOs before introducing
additional command types.

Preserve the existing command ownership, transaction,
lease-token and stale-result validation rules.

Do not perform external Docker operations while holding
Control Plane database locks.

A command claim is not a guarantee of exactly-once execution.

Uncertain external outcomes require appropriate reconciliation
and must not automatically be treated as safe to retry.

## 9. Node Identity and Restart Continuity

The standalone runtime verified:

- Successful secure enrollment.
- Persistent node identity.
- Authenticated heartbeats.
- READY node state.
- Command polling readiness.
- Identity continuity across process restart.
- Heartbeat sequence continuity.
- No additional enrollment token consumption on restart.

The last accepted heartbeat before restart was sequence 27.

The first accepted heartbeat after restart was sequence 28.

The final observed accepted sequence was 38.

The registration epoch and identity fingerprint remained unchanged.

The acceptance Agent directory is:

    $HOME/.cloudforge-day02-acceptance-agent

Verified Linux permissions:

| Artifact | Mode |
|---|---|
| Agent directory | 700 |
| identity.json | 600 |
| heartbeat-sequence.json | 600 |
| agent.lock | 600 |

Do not print credential files or raw enrollment tokens.

The credential is protected by filesystem permissions,
not application-level encryption at rest.

A restart must reuse the original Agent directory when
identity continuity is required.

Do not create unnecessary duplicate node registrations.

The node still requires workload inventory reconciliation.

READY status alone does not establish workload placement
eligibility.

## 10. Operating Instructions

Use Ubuntu WSL for Linux builds, Docker operations
and distributed runtime verification.

Use Windows PowerShell for Git delivery operations.

Database readiness:

    docker compose ps
    docker compose exec -T postgres pg_isready -U cloudforge -d cloudforge

Start the existing database service only when necessary:

    docker compose up -d --wait postgres

Build from the repository root using the Maven Wrapper:

    ./mvnw -B clean package -DskipTests

This clean build command is for intentional rebuilds.
It removes existing generated build artifacts.

Use the current README operating instructions for loading
the trusted local database environment, launching the
Control Plane, issuing enrollment tokens and starting
or restarting the Node Agent.

Ensure runtime commands use cloudforge and automated
integration tests use cloudforge_test.

Verify local Control Plane health:

    curl -fsS http://127.0.0.1:8080/api/v1/health
    curl -fsS http://127.0.0.1:8080/actuator/health

Stop standalone Java processes gracefully before cleanup.

Do not expose the local Control Plane publicly.

## 11. Preserved Executable Artifacts

Control Plane executable:

    control-plane/target/control-plane-0.1.0-SNAPSHOT.jar

Original engineering acceptance SHA-256:

    505cba2d1d72649f6aac28d23d86147ded33d5c1f3abe0f7e1207f0809a522d8

Recovered executable SHA-256:

    cd802b88cc7c2e6d59480f10c4bcf56a77eb11816d8a7668e1963ce206bf1a62

Recovered executable size: 57824181 bytes.

Recovered executable archive entries: 382.

Recovery packaging duration: 29.933 seconds.

Recovery archive acceptance: 7/7 passed.

Recovery build completion: 2026-12-14T10:42:29Z.

The recovered artifact passed archive verification.
It was not independently subjected to another complete
regression or standalone runtime acceptance session.

Node Agent executable:

    node-agent/target/node-agent-0.1.0-SNAPSHOT.jar

Verified SHA-256:

    ab2e3ccd26c20c61ffdc3cbb07be342f2dc7befe6af4d19a2ed2438c8ac3c57d

The Node Agent executable remained unchanged during
Control Plane recovery.

These fingerprints identify local build artifacts and
do not establish reproducible builds.

## 12. Generated Artifact Discrepancy

The original complete regression generated 454 Surefire
report files.

A subsequent inspection identified a missing Control Plane
JAR and a reduced Control Plane report inventory.

Filesystem timestamps and Surefire diagnostic dumps were
consistent with a subsequent interrupted Maven test run.

The initiating process and exact interruption cause were
not established.

| Module | Original reports | Remaining reports |
|---|---:|---:|
| Common | 6 | 6 |
| Control Plane | 310 | 16 |
| Node Agent | 138 | 138 |
| Total | 454 | 160 |

The remaining Control Plane reports include seven XML
reports, seven text reports and two diagnostic dumps.

The original complete regression evidence was recorded
before this discrepancy was detected.

The complete original report collection is no longer
available locally.

The Control Plane executable was recovered using a scoped
Maven package invocation with tests skipped and without clean.

The recovery build preserved all 160 remaining report files.

Do not represent these remaining files as the complete
9038-test regression report collection.


### Final Generated-Report Cleanup

The scoped generated-report cleanup was completed
successfully on 2026-12-14.

| Module | Report files removed | File content bytes removed |
|---|---:|---:|
| Common | 6 | 45116 |
| Control Plane | 16 | 211646 |
| Node Agent | 138 | 1333831 |
| Total | 160 | 1590593 |

Report directories removed: 3/3.

Tracked files removed: 0.

Preserved executable fingerprints: 2/2.

PostgreSQL remained operational and accepted connections.

The persisted Agent directory retained permission 700.
The identity, heartbeat sequence and lock files retained
permission 600.

No additional regression was executed during cleanup.

Historical engineering acceptance evidence remains
recorded in BENCHMARKS.md and DEVELOPMENT_PROGRESS.md.

The original raw regression report collection is no
longer available locally.


## 13. Security and Known Limitations

Verified security protections include:

- SecureRandom-based opaque secret generation.
- SHA-256 server-side secret hashing.
- Single-use enrollment tokens.
- Unique credential hashes.
- At most one active credential per node.
- Strict authentication and ownership validation.
- Restrictive Agent filesystem permissions.
- Loopback-only plaintext HTTP restrictions.
- Rejection of embedded URL credentials.

The scoped repository scan inspected 433 tracked text files.
Three potential credential findings were synthetic negative
test fixtures.

No confirmed credential exposure was identified within
the reviewed findings.

The scan was heuristic and not a comprehensive security audit.

Remaining implementation and verification boundaries include:

- Real Docker workload execution.
- Workload placement and resource reservations.
- Workload status reporting and inventory reconciliation.
- Public administrative authentication and authorization.
- Exactly-once external side effects.
- Automatic operating-system Agent restart.
- Distributed scheduler leadership.
- Full Control Plane outage recovery testing.
- Independent system-level claim acknowledgement loss testing.
- Database backup and disaster recovery.
- Production high availability and security hardening.

## 14. Day 03 Development Direction

Review the original development playbook before approving
the detailed Day 03 implementation scope.

Proposed technical sequence:

1. Inspect existing command executor extension points.
2. Define workload identity and lifecycle contracts.
3. Design a restricted Docker runtime abstraction.
4. Design any necessary workload schema migration.
5. Introduce validated container lifecycle command types.
6. Implement controlled Docker container operations.
7. Introduce resource limits and workload ownership checks.
8. Persist and report workload execution outcomes.
9. Design workload inventory reconciliation.
10. Verify restart, retry and uncertain-outcome behavior.
11. Complete focused regression and distributed E2E testing.
12. Document and deliver the implementation through GitHub CI.

This is a proposed implementation sequence, not a claim
that Day 03 architecture or detailed contracts are approved.

Preserve existing Day 02 behavior and transaction invariants.

Do not implement arbitrary remote shell execution.

Do not artificially clear reconciliationRequired to make
workload placement succeed.

Do not treat multiple containers on the same host as
independent physical infrastructure capacity.

## 15. Starting Day 03

Begin only after final Day 02 GitHub delivery is verified.

Synchronize local main with the verified remote main.

Confirm the working tree is clean.

Record the actual final Day 02 commit and CI status.

Read:

- README.md
- docs/ARCHITECTURE.md
- docs/API_CONTRACTS.md
- docs/DATABASE_DESIGN.md
- docs/DECISIONS.md
- docs/BENCHMARKS.md
- docs/DEVELOPMENT_PROGRESS.md
- docs/DAILY_HANDOFF.md
- Original CloudForge development playbook

Source code and applied migrations remain authoritative
for exact implementation details.

Continue using Java 21 and the existing Maven monorepo.

Work through one approved subproblem at a time.

Use exact commands, focused tests and documented
acceptance evidence.

Suggested next chat title:

    CloudForge - Day 03: Container and Workload Orchestration

---

**Historical checkpoint notice**

The original Day 01 technical handoff follows below.

Its environment snapshots, test counts, implementation status
and pending tasks describe the earlier Day 01 checkpoint.

The Day 02 handoff above defines the current baseline.

---

# CloudForge — Day 01 Technical Handoff

Date: 2026-12-02 (IST). Next sprint: Day 02 — Node Agent and Command Engine.

## 1. Delivery baseline and evidence

- Repository: https://github.com/Goutham-N-17/CloudForge (private).
- Verified implementation branch: main, commit `b5081676a37a3cccd77977ba6ee4359ab9f78d5c` (PR #7 merge). Feature commit `4b623b6fc8dcecd5d5079bb84d24d024e89e3299`.
- Documentation branch at handoff preparation: `docs/day-01-handoff`, based on the above main commit; clean before adding documents. Final documentation commit/merge is pending at preparation time. Obtain actual latest main hash before beginning Day 02; do not assume this implementation hash remains HEAD.
- CI #18 (feature), #19 (PR), #20 (main) all green in screenshots; #19 101 s, #20 117 s. Individual remote test totals not independently inspected.
- Local `clean verify` completed 2026-12-02 14:06:40 IST: 1,444 tests, 78 suites, zero failures/errors/skips, approximately 65 s wall time, 51.101 s aggregate Surefire time. All 206 new D1.11 tests included.
- JAR `control-plane/target/control-plane-0.1.0-SNAPSHOT.jar`, 57,672,514 bytes, SHA-256 `44EA3C41A475BF265E4846E865EB4EF5D66E47AAD8D0988759B1951398D156D0` (local verified artifact, not a reproducible-build guarantee).
- 54 control-plane production Java files, one common production Java file, 78 test Java files. Source line counts observed during final audit: 6,010 production, 33,646 test; the audit temporarily had one unused import removed, subsequently restored to the verified commit. Counts are not coverage measurements. No JaCoCo coverage established.
- All mandatory Day 01 playbook gates passed: health and DB operational, registration and heartbeat persist, unauthorized requests rejected, CI green. Scope exception: internal node list/detail services implemented; administrative HTTP endpoints withheld until admin authentication exists. Final handoff PR remains to be merged.

## 2. Working environment

- Windows workspace `C:\SEM-07\Cloud_Project`; WSL equivalent `/mnt/c/SEM-07/Cloud_Project`; editor VS Code.
- Microsoft OpenJDK and javac 21.0.13.1 LTS, JAVA_HOME `C:\Program Files\Microsoft\jdk-21.0.13.102-hotspot`. Maven Wrapper 3.3.4, distribution Maven 3.9.16. Use wrapper, not arbitrary installed Maven. Git 2.55.0 observed earlier.
- Ubuntu-24.04 WSL distribution, systemd, Docker Engine 29.10.1 and Compose 5.8.0 installed directly in WSL. Do not install a second Docker engine/Desktop or remove unrelated containers/volumes. Earlier hello-world passed. Do not infer physical machine capacity from simulated node fixtures; measure actual Linux capacity in Day 02.
- PostgreSQL 17.12 in Docker container `cloudforge-postgres`, service `postgres`, image `postgres:17`, named persistent volume `cloudforge_postgres_data`, bridge `cloudforge_network`, bound to 127.0.0.1:5433 -> 5432. Last audit healthy, pg_isready accepting connections. Existing Windows PostgreSQL installations use port 5432; do not alter them.
- Databases `cloudforge` (development) and `cloudforge_test` (integration/CI); role `cloudforge`. Both empty of application records after verified cleanup, zero idle-in-transaction sessions, Flyway version 1 checksum -1550451169 successful. Server stopped (8080 closed) after runtime test. Do not delete volumes or reset the database.
- `.env` local ignored, password never included here. `.env.example` contains placeholders and defaults. Existing local DB role privileges and local trust authentication are development-only debt.

## 3. Repository and architecture

Root Maven parent `com.cloudforge:cloudforge-parent:0.1.0-SNAPSHOT`, Spring Boot 3.5.16, Java 21. Existing modules `common`, `control-plane`; no real node-agent module yet. Planned later modules include node-agent, gateway, message-broker. Control plane modular monolith, Java agent separate process, REST polling (not push) in v1. Containers-first; VM orchestration deferred. Hybrid reporting: lightweight heartbeat, separate workload status, periodic full inventory reconciliation. No actual workload deployment yet.

Read the repository's README and docs/ARCHITECTURE.md, DATABASE_DESIGN.md, API_CONTRACTS.md, DECISIONS.md (ADR-001–088), DEVELOPMENT_PROGRESS.md, BENCHMARKS.md and CloudForge_7_Day_Development_Playbook.pdf before changing contracts. This handoff is a navigation aid; source and migrations are authoritative for exact implementation details. Never rewrite applied Flyway V1; add a new migration for command schema.

Main Java package `com.cloudforge.controlplane`; paths under `control-plane/src/main/java/`, corresponding tests under `src/test/java/`. Shared enum `common/src/main/java/com/cloudforge/common/enums/NodeStatus.java`. Root `docker-compose.yml`, `.env.example`, `mvnw`, `mvnw.cmd`, `.github/workflows/ci.yml`. CI runs Ubuntu, Microsoft Java 21, PostgreSQL service, `./mvnw -B clean verify`, uploads Surefire reports. Feature branches + PR + green CI before merge. No CD/security workflows implemented yet.

## 4. Configuration and operating commands

Main configuration `control-plane/src/main/resources/application.yml`, test overrides `control-plane/src/test/resources/application-test.yml`. Spring config imports optional root `.env` as properties; run JAR from repository root. Java startup sets UTC default timezone to avoid PostgreSQL Asia/Calcutta issue; use UTC Instant and microsecond normalization for persisted event times. JPA ddl-auto validate, open-in-view false; Flyway enabled, clean disabled, public schema. Server loopback default 127.0.0.1:8080, actuator health only, graceful shutdown.

Environment keys/defaults (verify actual config before modifying):

| Key | Default |
|---|---|
| POSTGRES_HOST | 127.0.0.1 |
| POSTGRES_PORT | 5433 |
| POSTGRES_DB | cloudforge |
| POSTGRES_USER | cloudforge |
| POSTGRES_PASSWORD | local secret; no default |
| CLOUDFORGE_SERVER_PORT | 8080 |
| CLOUDFORGE_SERVER_ADDRESS | 127.0.0.1 |
| CLOUDFORGE_HEARTBEAT_INTERVAL_SECONDS | 10 |
| CLOUDFORGE_NODE_SUSPECT_TIMEOUT_SECONDS | 30 |
| CLOUDFORGE_NODE_UNREACHABLE_TIMEOUT_SECONDS | 60 |
| CLOUDFORGE_NODE_METRICS_SAMPLE_INTERVAL_SECONDS | 60 |
| CLOUDFORGE_ENROLLMENT_DEFAULT_LIFETIME_MINUTES | 15 |
| CLOUDFORGE_ENROLLMENT_MINIMUM_LIFETIME_MINUTES | 1 |
| CLOUDFORGE_ENROLLMENT_MAXIMUM_LIFETIME_MINUTES | 60 |
| CLOUDFORGE_CREDENTIAL_USAGE_UPDATE_INTERVAL_SECONDS | 60 |
| CLOUDFORGE_HEALTH_MONITOR_ENABLED | true |
| CLOUDFORGE_HEALTH_MONITOR_INTERVAL_MS | 5000 |
| CLOUDFORGE_HEALTH_MONITOR_BATCH_SIZE | 100 |
| CLOUDFORGE_HEALTH_MONITOR_MAX_BATCHES | 10 |
| CLOUDFORGE_HEALTH_MONITOR_INITIAL_DELAY_MS | 5000 |
| CLOUDFORGE_METRIC_RETENTION_ENABLED | true |
| CLOUDFORGE_METRIC_RETENTION_DAYS | 7 |
| CLOUDFORGE_METRIC_RETENTION_INTERVAL_MS | 3600000 |
| CLOUDFORGE_METRIC_RETENTION_BATCH_SIZE | 1000 |
| CLOUDFORGE_METRIC_RETENTION_MAX_BATCHES | 10 |
| CLOUDFORGE_METRIC_RETENTION_INITIAL_DELAY_MS | 60000 |

WSL:
```bash
cd /mnt/c/SEM-07/Cloud_Project
docker compose up -d --wait postgres
docker compose ps
docker exec cloudforge-postgres pg_isready -U cloudforge -d cloudforge
```
Windows PowerShell, reload DB environment before builds (earlier authentication failure resolved by reloading):
```powershell
cd C:\SEM-07\Cloud_Project
Get-Content .env | ForEach-Object {
    if ($_ -match '^(POSTGRES_DB|POSTGRES_USER|POSTGRES_PASSWORD|POSTGRES_PORT|POSTGRES_HOST)=(.*)$') {
        [System.Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
    }
}
if ([string]::IsNullOrWhiteSpace($env:POSTGRES_PASSWORD)) { throw 'Database password was not loaded.' }
.\mvnw.cmd -B clean verify
```
Targeted tests: `.\mvnw.cmd -B -pl control-plane -am "-Dtest=ClassName" "-Dsurefire.failIfNoSpecifiedTests=false" test`. Test profile always targets cloudforge_test. Integration suites share DB and must not run in parallel. Guard DB name before any fixture deletion. If VS Code generates stale classes, save all and use clean test.

Server (separate PowerShell, ensure DB environment loaded in that process):
```powershell
$env:POSTGRES_DB = 'cloudforge'
java -jar control-plane/target/control-plane-0.1.0-SNAPSHOT.jar
```
Check `Invoke-RestMethod http://127.0.0.1:8080/api/v1/health` and `/actuator/health` (both UP). Stop with Ctrl+C. Keep real agent connectivity in mind: Windows loopback may not be reachable from WSL under all networking modes; verify network mode and safe local binding rather than exposing server publicly.

Issue enrollment via a separate non-web operator process (capture output privately, never share raw token):
```powershell
$tokenOutput = @(& java -jar control-plane/target/control-plane-0.1.0-SNAPSHOT.jar --spring.main.web-application-type=none --cloudforge.operator.command=issue-enrollment-token --cloudforge.operator.lifetime-minutes=15 '--cloudforge.operator.description=Day 02 agent enrollment' 2>&1)
if ($LASTEXITCODE -ne 0) { throw 'Enrollment token issuance failed' }
$matchesFound = [regex]::Matches(($tokenOutput -join "`n"), '(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048](?![A-Za-z0-9_-])')
if ($matchesFound.Count -ne 1) { throw 'Unable to identify token uniquely' }
$enrollmentToken = $matchesFound[0].Value
```
Do not print tokenOutput, enrollmentToken, credential, authorization headers, or secret-bearing response. CLI relies on trusted local OS/DB access, not admin HTTP authentication. Persist future agent credentials securely outside repository and protect file permissions.

## 5. Existing HTTP contracts

All timestamps UTC ISO-8601. JSON validation strict: reject unknown properties, duplicate keys, trailing tokens, quoted numeric coercion, floats as integers and nonfinite numbers. Existing DTOs in control-plane node/dto; inspect before extracting shared contracts. Errors safe structured JSON (timestamp, status, code, message, path); no-store for secret-bearing responses and errors. Do not introduce incompatible changes silently.

### POST /api/v1/agents/register

Body fields: enrollmentToken (write-only), nodeName (nonblank <=128), hostname (<=255), platform, architecture, agentVersion (<=50 each), optional osVersion (<=128), positive integer cpuCapacityMillicores, positive long memoryCapacityMib, optional positive long diskCapacityMib. Required strings reject NUL. Node name normalized; DB unique constraint authoritative.

HTTP 201 response: nodeId UUID, nodeName, status REGISTERING, registrationEpoch 1, credential (raw opaque 43-character Base64URL), heartbeatIntervalSeconds 10, registeredAt. Token consumed atomically with node and initial credential creation; raw credential returned once. New node reconciliationRequired=true, lastHeartbeatSequence=0. Invalid/expired/reused/revoked enrollment token -> 401 INVALID_ENROLLMENT_TOKEN. Name conflict -> 409 NODE_NAME_CONFLICT. Invalid DTO -> 400 VALIDATION_FAILED; malformed JSON -> 400 INVALID_REQUEST.

### POST /api/v1/agents/{nodeId}/heartbeat

Exactly one Authorization header `Bearer <opaque credential>`. JSON body registrationEpoch positive long, sequence positive long, cpuUsagePercent finite 0..100, memoryUsedMib nonnegative long <= registered capacity, optional diskFreeMib nonnegative <= known capacity, runningWorkloads nonnegative int. Capacities fixed in v1. Epoch must match; sequence strictly increases, gaps allowed. Use server receipt time after locking/auth, never agent time for health.

HTTP 200 response: nodeId, registrationEpoch, acceptedSequence, status, reconciliationRequired, heartbeatIntervalSeconds, serverTime. First valid heartbeat/recovery transitions to READY; DRAINING remains DRAINING. Invalid/missing/revoked credential or unknown node -> 401 AUTHENTICATION_FAILED; valid credential for wrong node or disabled/removed -> 403 ACCESS_DENIED; stale/duplicate sequence -> 409 STALE_HEARTBEAT; mismatched epoch -> 409 REGISTRATION_EPOCH_MISMATCH; invalid resources -> 400 VALIDATION_FAILED. Rejected heartbeat rolls back telemetry, lifecycle, metric and credential usage changes.

### Other endpoints

GET `/api/v1/health` custom liveness (service/status/version/timestamp), GET `/actuator/health` dependency health. No admin HTTP endpoints yet: `NodeQueryService` supports internal list/detail, default page 0 size 20 max 100, default excludes REMOVED, explicit status includes it; DTO schedulable is persisted-state only.

Planned Day 02 commands: POST `/api/v1/agents/{nodeId}/commands/claim` and POST `/api/v1/agents/{nodeId}/commands/{commandId}/result`. Planned workload reports: `/workloads/status`, `/workloads/inventory` under same agent prefix. These do not exist yet. Define schemas before implementation.

## 6. Database schema and repository interfaces

Migration `control-plane/src/main/resources/db/migration/V1__create_core_schema.sql`, 632 lines as verified previously, 4 application tables, 53 columns, 37 constraints, 15 indexes. Applied unchanged to both DBs. Review actual SQL before adding V2.

- `nodes`: UUID id, unique node_name (uq_nodes_node_name), hostname/platform/architecture/os_version/agent_version, cpu_capacity_millicores, memory_capacity_mib, optional disk_capacity_mib, latest cpu_usage_percent/memory_used_mib/disk_free_mib/running_workloads, status, registration_epoch, last_heartbeat_sequence, last_heartbeat_at, status_changed_at, last_inventory_at, reconciliation_required, created_at/updated_at/removed_at, optimistic version. Capacity and telemetry check constraints; removed_at iff REMOVED.
- `node_metrics`: bigint identity id, node_id FK RESTRICT, registration_epoch, heartbeat_sequence, cpu_usage_percent, memory_used_mib/memory_capacity_mib, disk_free_mib/disk_capacity_mib, running_workloads, cpu_capacity_millicores, sampled_at/created_at; unique node/epoch/sequence. Indexes support latest sample and expiry.
- `enrollment_tokens`: UUID id, unique lowercase hex64 token_hash, optional description, created_at/expires_at, consumed_at/revoked_at, unique consumed_by_node_id FK RESTRICT. Single-use and timestamp consistency constraints.
- `node_credentials`: UUID id, node_id FK RESTRICT, unique lowercase hex64 credential_hash, created_at, revoked_at, revocation_reason, last_used_at. Partial unique active credential per node, timestamp/revocation constraints.

Relevant repository contracts (inspect code for full signatures):
- NodeRepository: findByNodeName, existsByNodeName, findByIdForUpdate, findAllByStatusAndReconciliationRequiredFalse, findHealthCheckCandidateIds(Instant suspectCutoff, Instant unreachableCutoff, UUID afterId, Pageable). Native keyset query includes REGISTERING/READY overdue suspect cutoff and SUSPECT overdue unreachable cutoff, COALESCE(last_heartbeat_at,created_at), ascending UUID.
- NodeMetricRepository: findFirstByNode_IdOrderBySampledAtDescIdDesc, range and history queries, countBySampledAtBefore, deleteExpiredMetricsBatch(Instant cutoff,int batchSize). Native CTE selects oldest sampled_at then id, strict sampled_at < cutoff, bounded LIMIT, @Modifying.
- EnrollmentTokenRepository: findByHashForUpdate, findByIdForUpdate, usable/expired/consumed queries.
- NodeCredentialRepository: findActiveByCredentialHash (join fetch node), findActiveByNodeIdForUpdate, conditional updateLastUsedIfDue, credential history queries.

## 7. Important Java components and transaction rules

All names relative to control-plane base package unless noted.

- `CloudForgeApplication`: configuration properties registered (SecurityProperties, NodeProperties, HealthMonitorProperties, MetricRetentionProperties), UTC startup. `config/TimeConfiguration` supplies Clock; use injected Clock for deterministic tests. `config/JsonConfiguration` and `config/json/StrictDoubleDeserializer` enforce strict JSON.
- `security/SecretGenerator`: secure random 32 bytes, Base64URL unpadded 43 chars. `security/SecretHasher`: canonical format validation + SHA-256 lowercase hex64. No plaintext secrets in DB. DTO toString redacts raw secrets.
- `auth/service/EnrollmentTokenService`: issueToken(String,Duration), lockUsableToken(String) MANDATORY, consumeLockedToken(EnrollmentToken,Node) MANDATORY, revokeToken(UUID). Lock token and validate expiry after lock; registration transaction atomic. Default lifetime 15 min, allowed 1–60 min. No public issuance endpoint.
- `auth/service/NodeCredentialService`: issueInitialCredential(Node) MANDATORY, rotateCredential(UUID), revokeCredential(UUID,String). Node-first locking; flush revoked credential before replacement. Rotation does not change registration epoch. No recovery/reenrollment workflow yet.
- `auth/service/NodeAuthenticationService.authenticate(UUID,String)` returns AuthenticatedNode snapshot (nodeId,credentialId,status,registrationEpoch); verifies canonical opaque credential, active state, ownership, node administrative status, throttled usage update (60s). No cache. `auth/web/BearerCredentialExtractor` validates exactly one header; use it for future authenticated agent routes.
- `node/service/NodeRegistrationService.register(...)`: validated DTO, token lock first, name conflict check, flush new node, consume token, issue credential in one transaction. DB unique constraint handles races.
- `node/service/NodeHeartbeatService.acceptHeartbeat(UUID,String,NodeHeartbeatRequest)`: validate, find node then EntityManager.refresh(PESSIMISTIC_WRITE), authenticate, obtain server time, detect pre-heartbeat unreachable timeout, update telemetry, apply lifecycle, sample metric if due, flush. Same transaction. Directly constructs stateless NodeHealthPolicy (DI consistency debt).
- `node/controller/AgentController`: registration + heartbeat only. `exception/GlobalExceptionHandler` safe error mapping; avoid leaking secrets in logs or exception messages.
- `node/entity/Node`: acceptHeartbeat(long epoch,long sequence,double cpu,long mem,Long disk,int workloads,Instant receivedAt); markReady/markSuspect/markUnreachable(Instant) return boolean changed, idempotent if already target, validate timestamp and allowed transitions; isAutomaticallyHealthManaged; isSchedulable (READY && !reconciliationRequired). Entity operations do not themselves enforce freshness beyond explicit timestamp checks.
- `node/service/MetricSamplingPolicy`: first sample, new epoch, or >=60s since last sample; rejects inconsistent time. NodeMetric constructed from accepted node telemetry.
- `node/service/NodeHealthPolicy`: evaluateTimeout(Node,Instant), requiresUnreachableTransition(Node,Instant), heartbeatAge(Node,Instant), isSchedulingEligible(Node,Instant). Pure policy; fail closed for missing heartbeat or invalid clock in eligibility check.
- `node/service/NodeHealthService.evaluateNode(UUID)`: REQUIRES_NEW, node row lock + refresh, clock after lock, reevaluate, flush. Results NODE_NOT_FOUND, UNCHANGED, MARKED_SUSPECT, MARKED_UNREACHABLE.
- `node/scheduler/NodeHealthMonitor`: runOnce synchronized, independent per-node transactions, fixed cutoff per scan, bounded batches, cursor persists in memory across capped executions, wraps at scan end, failure isolation. Default 100 x 10 candidates per cycle; five-second fixed delay.
- `node/service/MetricRetentionService`: calculateCutoff(), deleteExpiredBatch(Instant) REQUIRES_NEW; validate cutoff no later than current configured boundary, normalize micros, bounded result count. `node/scheduler/MetricRetentionScheduler`: fixed cutoff per execution, stop after partial/empty/failed batch, preserve confirmed committed counts. Default 7 days, 1000 x 10 rows, hourly fixed delay, 60s initial delay.
- `config/SchedulingConfiguration`: servlet mode only, named single-thread ThreadPoolTaskSchedulers `nodeHealthTaskScheduler` and `metricRetentionTaskScheduler`; independent enable flags, thread prefixes cloudforge-health- and cloudforge-retention-. Ordinary tests disable both, operator non-web mode excludes them. No cluster-wide lock; database contention still possible.

### Lock ordering and lifecycle invariants

For existing nodes, lock the node row first before credential/workload-related updates. Refresh after lock to avoid stale entity state/version conflicts. Avoid holding an outer node lock and invoking REQUIRES_NEW on the same row (self-blocking). Avoid network I/O while holding DB locks. Maintain atomicity and use idempotent transitions.

REGISTERING -> READY on accepted heartbeat. REGISTERING/READY -> SUSPECT at >=30s; REGISTERING/READY/SUSPECT -> UNREACHABLE at >=60s; age since last accepted heartbeat or created_at if none. SUSPECT/UNREACHABLE -> READY on accepted heartbeat. DRAINING excluded from automatic transitions but may report telemetry; DISABLED/REMOVED reject authentication. Initial reconciliation=true; SUSPECT preserves it; UNREACHABLE sets true; recovery never clears it. Delayed monitor cannot bypass protection: heartbeat checks prior age >=60s. Only future inventory reconciliation may clear flag. Actual placement must check READY, !reconciliationRequired, valid heartbeat age < suspect timeout, capacity and reservations under lock. Do not mark node reconciled artificially in production to make scheduling work.

## 8. Verification evidence and limitations

- Local runtime registration and authenticated heartbeat success; 401 unauthorized and 409 duplicate tested previously. D1.11 real server automatically transitioned READY -> SUSPECT at 30.046730s and UNREACHABLE at 60.532613s after heartbeat, then READY on second heartbeat at 71.705084s, reconciliation still true. Second suspect at 30.460740s. Accelerated 1s monitor; single local experiment, not production latency guarantee.
- Retention experiment: synthetic 9-day and 8-day metrics deleted, 6-day preserved, accelerated 5s cleanup; default retention unchanged. Runtime fixtures deleted (3 metrics, 1 credential, 1 token, 1 node), variables removed (not secure memory erasure). Both DBs clean. Dedicated scheduler thread names verified by configuration/executor tests; live log evidence not supplied.
- Tests include real PostgreSQL locks, stale candidate refresh, lifecycle and batch rollback, trigger-induced deletion failure, retries and scheduler isolation. One lock-order test simulates monitor transition directly; bounded Future timeout is not proof of exact PostgreSQL wait location. Temporary trigger/function removed.
- Preliminary regex secret scan 31 implementation files zero findings; ignored .env/JAR and no tracked sensitive-file candidates verified. Final 37-file staged scan output not supplied. No comprehensive security or dependency vulnerability audit. Do not claim production readiness.
- Deferred: administrative access control/list/detail HTTP, real Agent, command engine, inventory reconciliation, capacity-aware workload placement, TLS outside isolated local environment, body/rate limits, explicit DB lock/statement timeouts, distributed scheduler coordination, retention scale tuning, non-superuser DB credentials, dependency scanning, JaCoCo, action pinning, source formatting and policy DI cleanup, Mockito future dynamic-agent warning. Retention deletes rows, not necessarily OS disk space. NodeHeartbeatService timestamp validation may change error precedence when multiple inputs are invalid; do not promise precedence for combined-invalid conditions without tests.

## 9. Day 02 — scope from original playbook

Goal: one real Java Agent registers, polls and completes a durable command; restart and stale-result tests pass. P0; planned 10–12 hours in playbook (planning estimate, not verified duration).

1. Create Agent module: Java HTTP client, configuration, shared DTOs.
2. Enroll Agent: persist credential securely outside Git; authenticate requests.
3. Collect capacity from actual Linux runtime (CPU millicores, memory MiB; avoid double counting simulated nodes).
4. Schedule heartbeats independently of command execution.
5. Create command schema: durable commands, attempts, lease expiry, unique attempt identifiers; add Flyway V2 rather than edit V1.
6. Define command state machine and terminal transitions.
7. Persist pending commands transactionally.
8. Claim atomically using row locking or conditional updates; prevent double claims.
9. Execute harmless test command and report with attempt ID and lease token.
10. Bound retries, expire leases, reject stale results, inspect uncertain outcomes before retrying.
11. Test disconnection, restart, duplicate claims and expired leases.
12. Run tests, document contracts/gaps, commit/CI and hand off.

Approved planning context: command states PENDING, CLAIMED, SUCCEEDED, FAILED, RECONCILING, CANCELLED, EXPIRED. Exact transition table, SQL schema, command payload, attempt/lease contract and retry policy still need design approval. Use stable idempotency identifiers; do not claim exactly-once execution. Reject stale epoch/generation/sequence as applicable. Keep command execution separate from heartbeat so long commands do not cause false health failures. A harmless command is sufficient for Day 02; real Docker deployment belongs to Day 03. Do not expose unauthenticated administrative command creation; choose a trusted local operator mechanism or design admin access explicitly.

## 10. Starting Day 02

After handoff PR merges and CI succeeds, sync main (`git switch main`, `git pull --ff-only origin main`, `git fetch --prune origin`), verify clean working tree and record actual HEAD. Review playbook Day 02 page and this file, inspect existing source where exact contract matters. Verify DB healthy, environment and baseline tests as appropriate. Create short-lived feature branch only after design review. Start with D2.01 module/contract planning; do not assume command tables or Agent exist. Protect P0 and avoid hundreds of redundant tests; focus on new failure modes and regression. Teach Java concepts alongside exact PowerShell/WSL commands, file paths and focused tests. Wait for user verification at each small subproblem. Update docs and handoff after each day. Never retrieve laptop specifications from unrelated conversations.

Suggested next chat title: `CloudForge | Day 02 | Node Agent and command engine`.
