#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge managed database verification
#
# Provisions databases on a disposable managed PostgreSQL
# instance, which the tests start with the shipped init script
# and remove again, and confirms that containers and volumes
# which do not belong to the test remain unchanged.
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

REPORT="$ROOT_DIR/control-plane/target/surefire-reports/TEST-com.cloudforge.controlplane.provisioning.server.PostgresManagedServerIntegrationTest.xml"

DOCKER=(/usr/bin/docker --host unix:///var/run/docker.sock)

# ============================================================
# 1. Environment validation
# ============================================================

echo "============================================================"
echo "CLOUDFORGE MANAGED DATABASE VERIFICATION"
echo "============================================================"

if [[ "$(uname -s)" != "Linux" ]]; then
    echo "ERROR: Managed database verification requires Linux."
    exit 1
fi

if ! "${DOCKER[@]}" version --format 'Docker Engine: {{.Server.Version}}'; then
    echo "ERROR: Docker Engine is not available."
    exit 1
fi

# ============================================================
# 2. Record existing containers and volumes
# ============================================================

describe_docker_host() {
    "${DOCKER[@]}" container ls --all --no-trunc \
        --format 'container {{.ID}} {{.Names}} {{.State}}' | sort
    "${DOCKER[@]}" volume ls --format 'volume {{.Name}}' | sort
}

BEFORE="$(describe_docker_host)"

# ============================================================
# 3. Remove any stale test report
# ============================================================

rm -f "$REPORT"

# ============================================================
# 4. Execute the tests against real Docker
# ============================================================

TEST_EXIT=0

./mvnw -B -pl control-plane -am \
    -Dtest=PostgresManagedServerIntegrationTest \
    -Dsurefire.failIfNoSpecifiedTests=false \
    -Dcloudforge.managed-postgres.enabled=true \
    test || TEST_EXIT=$?

# ============================================================
# 5. Verify that the Docker host is unchanged
# ============================================================

# Checked even after a test failure, so that containers left
# behind are always reported.
AFTER="$(describe_docker_host)"

if [[ "$BEFORE" != "$AFTER" ]]; then
    echo "ERROR: Containers or volumes changed:"
    diff <(echo "$BEFORE") <(echo "$AFTER") || true
    exit 1
fi

echo "Existing containers and volumes unchanged: PASS"

if [[ "$TEST_EXIT" -ne 0 ]]; then
    echo "ERROR: Managed database tests failed."
    exit "$TEST_EXIT"
fi

# ============================================================
# 6. Verify fresh test report
# ============================================================

python3 - "$REPORT" <<'PY'

import sys
from pathlib import Path
import xml.etree.ElementTree as ET

report = Path(sys.argv[1])

if not report.is_file():
    raise SystemExit("ERROR: Managed database test report was not generated")

root = ET.parse(report).getroot()
cases = root.findall("testcase")

tests = int(root.attrib["tests"])
failures = int(root.attrib["failures"])
errors = int(root.attrib["errors"])
skipped = int(root.attrib["skipped"])

expected = 9

print("=" * 60)
print("CLOUDFORGE MANAGED DATABASE SUMMARY")
print("=" * 60)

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
    tests != expected
    or failures != 0
    or errors != 0
    or skipped != 0
    or len({case.attrib["name"] for case in cases}) != expected
):
    raise SystemExit("MANAGED DATABASE VERIFICATION FAILED")

print("=" * 60)
print("ALL MANAGED DATABASE GATES PASSED")
print("=" * 60)

PY
