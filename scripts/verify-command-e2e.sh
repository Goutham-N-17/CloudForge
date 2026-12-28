#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge command execution end-to-end verification
#
# Prerequisite:
# A successful full Maven build must have packaged the
# current Node Agent and gateway executables.
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

AGENT_JAR="$(compgen -G "$ROOT_DIR/node-agent/target/node-agent-*.jar" | grep -v original | head -1 || true)"

GATEWAY_JAR="$(compgen -G "$ROOT_DIR/gateway/target/gateway-*.jar" | grep -v original | head -1 || true)"

REPORTS="$ROOT_DIR/control-plane/target/surefire-reports"

COMMAND_REPORT="$REPORTS/TEST-com.cloudforge.controlplane.command.e2e.CommandExecutionE2eTest.xml"

WORKLOAD_REPORT="$REPORTS/TEST-com.cloudforge.controlplane.command.e2e.WorkloadLifecycleE2eTest.xml"

GATEWAY_REPORT="$REPORTS/TEST-com.cloudforge.controlplane.command.e2e.GatewayE2eTest.xml"

# ============================================================
# 1. Environment validation
# ============================================================

echo "============================================================"
echo "CLOUDFORGE END-TO-END VERIFICATION"
echo "============================================================"

if [[ "$(uname -s)" != "Linux" ]]; then
    echo "ERROR: E2E verification requires Linux."
    exit 1
fi

if [[ "${POSTGRES_DB:-}" != "cloudforge_test" ]]; then
    echo "ERROR: POSTGRES_DB must be cloudforge_test."
    exit 1
fi

if [[ ! -f "$AGENT_JAR" ]]; then
    echo "ERROR: Node Agent executable JAR is missing."
    echo "Run ./mvnw -B clean verify first."
    exit 1
fi

if [[ ! -r "$AGENT_JAR" ]]; then
    echo "ERROR: Node Agent executable JAR is not readable."
    exit 1
fi

if [[ ! -r "$GATEWAY_JAR" ]]; then
    echo "ERROR: Gateway executable JAR is missing or not readable."
    echo "Run ./mvnw -B clean verify first."
    exit 1
fi

# The workload lifecycle tests start real containers.
if ! docker version --format '{{.Server.Version}}' > /dev/null; then
    echo "ERROR: Docker Engine is not reachable."
    exit 1
fi

echo "Database: ${POSTGRES_DB}"
echo "Database host: ${POSTGRES_HOST:-127.0.0.1}"
echo "Database port: ${POSTGRES_PORT:-5433}"
echo "Agent executable: $AGENT_JAR"
echo "Gateway executable: $GATEWAY_JAR"

# ============================================================
# 2. Verify executable packaging
# ============================================================

python3 - "$AGENT_JAR" <<'PY'

import sys
from pathlib import Path
from zipfile import ZipFile

jar = Path(sys.argv[1])

with ZipFile(jar) as archive:

    entries = set(archive.namelist())

    required = {
        "com/cloudforge/agent/NodeAgentApplication.class",
        "com/cloudforge/agent/command/runtime/CommandProcessor.class",
        "com/cloudforge/agent/command/runtime/CommandPollingLoop.class",
        "com/cloudforge/agent/runtime/AgentRuntimeSupervisor.class",
    }

    missing = required - entries

    if missing:
        raise SystemExit(
            f"Missing Agent runtime classes: {sorted(missing)}"
        )

    forbidden = (
        "org/mockito/",
        "org/junit/",
        "org/opentest4j/",
        "net/bytebuddy/",
    )

    for prefix in forbidden:

        if any(
            entry.startswith(prefix)
            for entry in entries
        ):
            raise SystemExit(
                f"Test dependency packaged into Agent: {prefix}"
            )

    manifest = archive.read(
        "META-INF/MANIFEST.MF"
    ).decode("utf-8")

    if (
        "Main-Class: com.cloudforge.agent.NodeAgentApplication"
        not in manifest
    ):
        raise SystemExit("Invalid Agent executable entry point")

print("Agent executable packaging: PASS")

PY

python3 - "$GATEWAY_JAR" <<'PY'

import sys
from zipfile import ZipFile

with ZipFile(sys.argv[1]) as archive:

    entries = set(archive.namelist())

    required = {
        "com/cloudforge/gateway/GatewayApplication.class",
        "com/cloudforge/gateway/balance/LoadBalancer.class",
        "com/cloudforge/gateway/health/HealthMonitor.class",
        "com/cloudforge/gateway/limit/RateLimiter.class",
    }

    missing = required - entries

    if missing:
        raise SystemExit(f"Missing gateway classes: {sorted(missing)}")

    for prefix in ("org/junit/", "org/opentest4j/", "org/springframework/"):
        if any(entry.startswith(prefix) for entry in entries):
            raise SystemExit(f"Unexpected dependency packaged into gateway: {prefix}")

    manifest = archive.read("META-INF/MANIFEST.MF").decode("utf-8")

    if "Main-Class: com.cloudforge.gateway.GatewayApplication" not in manifest:
        raise SystemExit("Invalid gateway executable entry point")

print("Gateway executable packaging: PASS")

PY

# ============================================================
# 3. Remove any stale E2E test report
# ============================================================

rm -f "$COMMAND_REPORT" "$WORKLOAD_REPORT" "$GATEWAY_REPORT"

# ============================================================
# 4. Execute actual E2E tests
# ============================================================

./mvnw -B -pl control-plane -am \
    -Dtest=CommandExecutionE2eTest,WorkloadLifecycleE2eTest,GatewayE2eTest \
    -Dsurefire.failIfNoSpecifiedTests=false \
    -Dcloudforge.e2e.enabled=true \
    "-Dcloudforge.e2e.agent.jar=$AGENT_JAR" \
    "-Dcloudforge.e2e.gateway.jar=$GATEWAY_JAR" \
    test

# ============================================================
# 5. Verify fresh test report
# ============================================================

python3 - "$COMMAND_REPORT" "$WORKLOAD_REPORT" "$GATEWAY_REPORT" <<'PY'

import sys
from pathlib import Path
import xml.etree.ElementTree as ET

# Report and expected number of tests of each class.
suites = [
    (Path(sys.argv[1]), 20),
    (Path(sys.argv[2]), 5),
    (Path(sys.argv[3]), 3),
]

print("=" * 60)
print("CLOUDFORGE E2E ACCEPTANCE SUMMARY")
print("=" * 60)

expected = 0
tests = failures = errors = skipped = 0
complete = True

for report, count in suites:

    if not report.is_file():
        raise SystemExit(f"ERROR: E2E test report was not generated: {report.name}")

    root = ET.parse(report).getroot()
    cases = root.findall("testcase")

    expected += count
    tests += int(root.attrib["tests"])
    failures += int(root.attrib["failures"])
    errors += int(root.attrib["errors"])
    skipped += int(root.attrib["skipped"])

    if (
        int(root.attrib["tests"]) != count
        or len(cases) != count
        or len({case.attrib["name"] for case in cases}) != count
    ):
        complete = False

    for case in cases:

        passed = all(
            case.find(element) is None
            for element in ("failure", "error", "skipped")
        )

        print(
            f"{'PASS' if passed else 'FAIL'} "
            f"{case.attrib['name']}"
        )

print("-" * 60)
print(f"Expected tests: {expected}")
print(f"Executed tests: {tests}")
print(f"Failures:       {failures}")
print(f"Errors:         {errors}")
print(f"Skipped:        {skipped}")

if (
    not complete
    or tests != expected
    or failures != 0
    or errors != 0
    or skipped != 0
):
    raise SystemExit("E2E ACCEPTANCE FAILED")

print("=" * 60)
print("ALL END-TO-END ACCEPTANCE GATES PASSED")
print("=" * 60)

PY