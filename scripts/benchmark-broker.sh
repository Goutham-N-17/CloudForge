#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge event broker benchmark
#
# Starts the packaged broker with temporary data directories and
# measures publishing with 1 KiB values on 1 and 4 partitions with
# 1, 4 and 16 producers and both sync policies, batches of 100
# records, fetching, offset commits, disk growth and the start
# after SIGKILL. Every setting is measured several times; the
# median run and the range are printed.
#
# Prerequisites:
# - ./mvnw -B clean package -DskipTests has been run.
# - The temporary directory is on a local Linux file system with
#   several GiB of free space.
#
# Optional environment:
#   BENCHMARK_WARMUP_SECONDS   warmup per run, default 3
#   BENCHMARK_SECONDS          measurement per run, default 10
#   BENCHMARK_REPEATS          runs per setting, default 3
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

BROKER_JAR="$(compgen -G "$ROOT_DIR/message-broker/target/message-broker-*.jar" | grep -v original | head -1 || true)"

LOG="$ROOT_DIR/message-broker/target/broker-benchmark.log"

if [[ "$(uname -s)" != "Linux" ]]; then
    echo "ERROR: The broker benchmark requires Linux."
    exit 1
fi

if [[ ! -r "$BROKER_JAR" ]]; then
    echo "ERROR: Missing executable JAR: $BROKER_JAR"
    echo "Run ./mvnw -B clean package -DskipTests first."
    exit 1
fi

echo "Commit: $(git rev-parse HEAD 2>/dev/null || echo unknown)"
echo "Processors: $(nproc)"

status=0

./mvnw -B -pl message-broker -am \
    -Dtest=BrokerBenchmarkTest \
    -Dsurefire.failIfNoSpecifiedTests=false \
    -Dcloudforge.broker.benchmark=true \
    "-Dcloudforge.broker.jar=$BROKER_JAR" \
    "-Dcloudforge.benchmark.warmup-seconds=${BENCHMARK_WARMUP_SECONDS:-3}" \
    "-Dcloudforge.benchmark.seconds=${BENCHMARK_SECONDS:-10}" \
    "-Dcloudforge.benchmark.repeats=${BENCHMARK_REPEATS:-3}" \
    test > "$LOG" 2>&1 || status=$?

echo "============================================================"
echo "CLOUDFORGE EVENT BROKER BENCHMARK"
echo "============================================================"

grep '^BENCHMARK ' "$LOG" | sed 's/^BENCHMARK //' || true

if [[ $status -ne 0 ]] || ! grep -q 'Tests run: 1, Failures: 0, Errors: 0, Skipped: 0' "$LOG"; then
    echo "BENCHMARK FAILED, see $LOG"
    exit 1
fi

echo "============================================================"
