#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge managed database verification
#
# Provisions, issues credentials for and deletes databases on disposable
# managed PostgreSQL instances, which the tests start with the
# shipped init script and remove again, and confirms that
# containers and volumes which do not belong to the tests remain
# unchanged.
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

REPORTS="$ROOT_DIR/control-plane/target/surefire-reports"
PACKAGE="com.cloudforge.controlplane.provisioning.server"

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

rm -f "$REPORTS/TEST-$PACKAGE.PostgresManagedServer"*IntegrationTest.xml

# ============================================================
# 4. Execute the tests against real Docker
# ============================================================

TEST_EXIT=0

./mvnw -B -pl control-plane -am \
    -Dtest='PostgresManagedServer*IntegrationTest' \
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

python3 - "$REPORTS" "$PACKAGE" <<'PY'

import sys
from pathlib import Path
import xml.etree.ElementTree as ET

reports = Path(sys.argv[1])
package = sys.argv[2]

# Tests of each class: provisioning, credentials, deletion, storage.
classes = {
    "PostgresManagedServerIntegrationTest": 9,
    "PostgresManagedServerCredentialsIntegrationTest": 8,
    "PostgresManagedServerDeletionIntegrationTest": 7,
    "PostgresManagedServerStorageIntegrationTest": 3,
}

cases = []
tests = failures = errors = skipped = 0

for name, count in classes.items():

    report = reports / f"TEST-{package}.{name}.xml"

    if not report.is_file():
        raise SystemExit(f"ERROR: Test report of {name} was not generated")

    root = ET.parse(report).getroot()

    if int(root.attrib["tests"]) != count:
        raise SystemExit(f"ERROR: {name} ran {root.attrib['tests']} tests, expected {count}")

    cases += root.findall("testcase")
    tests += int(root.attrib["tests"])
    failures += int(root.attrib["failures"])
    errors += int(root.attrib["errors"])
    skipped += int(root.attrib["skipped"])

expected = sum(classes.values())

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
    or len({
        (case.attrib["classname"], case.attrib["name"]) for case in cases
    }) != expected
):
    raise SystemExit("MANAGED DATABASE VERIFICATION FAILED")

print("=" * 60)
print("ALL MANAGED DATABASE GATES PASSED")
print("=" * 60)

PY
