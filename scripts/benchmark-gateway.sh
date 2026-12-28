#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge gateway benchmark
#
# Deploys two nginx workloads through the operator API to a
# packaged Node Agent and measures the same load sent directly
# to one backend and through the packaged gateway in round
# robin, active-backup and with a rate limit, followed by a
# failover under load.
#
# Prerequisite:
# A successful full Maven build must have packaged the current
# Node Agent and gateway executables.
#
# Optional environment:
#   BENCHMARK_CONCURRENCY      client threads, default 16
#   BENCHMARK_WARMUP_SECONDS   warmup per mode, default 5
#   BENCHMARK_SECONDS          measurement per mode, default 20
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

AGENT_JAR="$(compgen -G "$ROOT_DIR/node-agent/target/node-agent-*.jar" | grep -v original | head -1 || true)"

GATEWAY_JAR="$(compgen -G "$ROOT_DIR/gateway/target/gateway-*.jar" | grep -v original | head -1 || true)"

LOG="$ROOT_DIR/control-plane/target/gateway-benchmark.log"

if [[ "$(uname -s)" != "Linux" ]]; then
    echo "ERROR: The gateway benchmark requires Linux."
    exit 1
fi

if [[ "${POSTGRES_DB:-}" != "cloudforge_test" ]]; then
    echo "ERROR: POSTGRES_DB must be cloudforge_test."
    exit 1
fi

for jar in "$AGENT_JAR" "$GATEWAY_JAR"; do
    if [[ ! -r "$jar" ]]; then
        echo "ERROR: Missing executable JAR: $jar"
        echo "Run ./mvnw -B clean verify first."
        exit 1
    fi
done

if ! docker version --format '{{.Server.Version}}' > /dev/null; then
    echo "ERROR: Docker Engine is not reachable."
    exit 1
fi

echo "Commit: $(git rev-parse HEAD 2>/dev/null || echo unknown)"
echo "Docker Engine: $(docker version --format '{{.Server.Version}}')"
echo "Processors: $(nproc)"

mkdir -p "$(dirname "$LOG")"

status=0

./mvnw -B -pl control-plane -am \
    -Dtest=GatewayBenchmarkE2eTest \
    -Dsurefire.failIfNoSpecifiedTests=false \
    -Dcloudforge.e2e.benchmark=true \
    "-Dcloudforge.e2e.agent.jar=$AGENT_JAR" \
    "-Dcloudforge.e2e.gateway.jar=$GATEWAY_JAR" \
    "-Dcloudforge.benchmark.concurrency=${BENCHMARK_CONCURRENCY:-16}" \
    "-Dcloudforge.benchmark.warmup-seconds=${BENCHMARK_WARMUP_SECONDS:-5}" \
    "-Dcloudforge.benchmark.seconds=${BENCHMARK_SECONDS:-20}" \
    test > "$LOG" 2>&1 || status=$?

echo "============================================================"
echo "CLOUDFORGE GATEWAY BENCHMARK"
echo "============================================================"

grep '^BENCHMARK ' "$LOG" | sed 's/^BENCHMARK //' || true

if [[ $status -ne 0 ]] || ! grep -q 'Tests run: 1, Failures: 0, Errors: 0, Skipped: 0' "$LOG"; then
    echo "BENCHMARK FAILED, see $LOG"
    exit 1
fi

echo "============================================================"
