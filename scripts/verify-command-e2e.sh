#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge command execution end-to-end verification
#
# Prerequisite:
# A successful full Maven build must have packaged the
# current Node Agent executable.
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

AGENT_JAR="$ROOT_DIR/node-agent/target/node-agent-0.1.0-SNAPSHOT.jar"

REPORT="$ROOT_DIR/control-plane/target/surefire-reports/TEST-com.cloudforge.controlplane.command.e2e.CommandExecutionE2eTest.xml"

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

echo "Database: ${POSTGRES_DB}"
echo "Database host: ${POSTGRES_HOST:-127.0.0.1}"
echo "Database port: ${POSTGRES_PORT:-5433}"
echo "Agent executable: $AGENT_JAR"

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

# ============================================================
# 3. Remove any stale E2E test report
# ============================================================

rm -f "$REPORT"

# ============================================================
# 4. Execute actual E2E tests
# ============================================================

./mvnw -B -pl control-plane -am \
    -Dtest=CommandExecutionE2eTest \
    -Dsurefire.failIfNoSpecifiedTests=false \
    -Dcloudforge.e2e.enabled=true \
    "-Dcloudforge.e2e.agent.jar=$AGENT_JAR" \
    test

# ============================================================
# 5. Verify fresh test report
# ============================================================

python3 - "$REPORT" <<'PY'

import sys
from pathlib import Path
import xml.etree.ElementTree as ET

report = Path(sys.argv[1])

if not report.is_file():
    raise SystemExit("ERROR: E2E test report was not generated")

root = ET.parse(report).getroot()

tests = int(root.attrib["tests"])
failures = int(root.attrib["failures"])
errors = int(root.attrib["errors"])
skipped = int(root.attrib["skipped"])

expected = 16

print("=" * 60)
print("CLOUDFORGE E2E ACCEPTANCE SUMMARY")
print("=" * 60)

for case in root.findall("testcase"):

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
    tests != expected
    or failures != 0
    or errors != 0
    or skipped != 0
    or len(root.findall("testcase")) != expected
    or len({
        case.attrib["name"]
        for case in root.findall("testcase")
    }) != expected
):
    raise SystemExit("E2E ACCEPTANCE FAILED")

print("=" * 60)
print("ALL END-TO-END ACCEPTANCE GATES PASSED")
print("=" * 60)

PY