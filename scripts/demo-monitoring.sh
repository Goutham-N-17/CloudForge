#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge monitoring demonstration
#
# Starts the packaged Control Plane, one Node Agent, the gateway
# and the broker with a monitoring token, then Prometheus and
# Grafana through scripts/start-monitoring.sh. It performs known
# operations (three deployments that start, one whose image does
# not exist, forwarded and unrouted gateway requests, broker
# requests without a token), waits for two scrapes and compares
# what Prometheus reports with what was done. It then stops the
# broker and checks that its target turns down and its alert
# becomes pending, prints the measured deployment durations and
# stops everything it started.
#
# Prerequisites:
# - ./mvnw -B clean package -DskipTests has been run.
# - PostgreSQL is reachable with the POSTGRES_* variables; use a
#   database meant for demonstrations, not cloudforge_test.
# - Docker Engine with the images nginx:alpine,
#   prom/prometheus:v3.5.0 and grafana/grafana:12.1.1.
# - The ports 8080, 8090, 8091, 9090, 3000 and DEMO_HOST_PORT to
#   DEMO_HOST_PORT+2 are free.
#
# The deployments, the node and the Prometheus and Grafana data
# volumes are kept; the workload containers are removed.
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

CONTROL_PLANE_JAR="$(compgen -G "$ROOT_DIR/control-plane/target/control-plane-*.jar" | grep -v original | head -1 || true)"
AGENT_JAR="$(compgen -G "$ROOT_DIR/node-agent/target/node-agent-*.jar" | grep -v original | head -1 || true)"
GATEWAY_JAR="$(compgen -G "$ROOT_DIR/gateway/target/gateway-*.jar" | grep -v original | head -1 || true)"
BROKER_JAR="$(compgen -G "$ROOT_DIR/message-broker/target/message-broker-*.jar" | grep -v original | head -1 || true)"

BASE_URL="http://127.0.0.1:8080"
GATEWAY_URL="http://127.0.0.1:8090"
BROKER_URL="http://127.0.0.1:8091"
PROMETHEUS_URL="http://127.0.0.1:9090"
GRAFANA_URL="http://127.0.0.1:3000"
HOST_PORT="${DEMO_HOST_PORT:-18180}"

echo "============================================================"
echo "CLOUDFORGE MONITORING DEMONSTRATION"
echo "============================================================"

for tool in java curl docker python3 openssl sha256sum ss; do
    command -v "$tool" > /dev/null || { echo "ERROR: $tool is required."; exit 1; }
done
for jar in "$CONTROL_PLANE_JAR" "$AGENT_JAR" "$GATEWAY_JAR" "$BROKER_JAR"; do
    [[ -r "$jar" ]] || { echo "ERROR: Missing $jar; run ./mvnw -B clean package -DskipTests first."; exit 1; }
done
if [[ -z "${POSTGRES_PASSWORD:-}" || -z "${POSTGRES_DB:-}" ]]; then
    echo "ERROR: POSTGRES_DB and POSTGRES_PASSWORD are required."
    exit 1
fi
if [[ "$POSTGRES_DB" == "cloudforge_test" ]]; then
    echo "ERROR: cloudforge_test is reserved for automated tests."
    exit 1
fi
for port in 8080 8090 8091 9090 3000 "$HOST_PORT" $((HOST_PORT + 1)) $((HOST_PORT + 2)); do
    if ss -ltn | awk '{print $4}' | grep -qE "[:.]$port\$"; then
        echo "ERROR: port $port is in use."
        exit 1
    fi
done

WORK_DIR="$(mktemp -d -t cloudforge-monitoring-XXXXXX)"
chmod 700 "$WORK_DIR"

secret() { openssl rand 32 | basenc --base64url | tr -d '='; }
hash() { printf '%s' "$1" | sha256sum | cut -d' ' -f1; }

# Tokens live only in this process; only hashes reach the services.
OPERATOR_TOKEN="$(secret)"
GATEWAY_TOKEN="$(secret)"
MONITORING_TOKEN="$(secret)"
BROKER_ADMIN_TOKEN="$(secret)"
BROKER_CLIENT_TOKEN="$(secret)"
GRAFANA_PASSWORD="$(secret)"

CONTROL_PLANE_PID=""
AGENT_PID=""
GATEWAY_PID=""
BROKER_PID=""
MONITORING_STARTED=no
WORKLOADS=()

stop_process() {
    local pid="$1"
    if [[ -n "$pid" ]] && kill -0 "$pid" 2> /dev/null; then
        kill -TERM "$pid"
        for _ in $(seq 1 50); do
            kill -0 "$pid" 2> /dev/null || return 0
            sleep 0.2
        done
        kill -KILL "$pid" 2> /dev/null || true
    fi
}

finish() {
    if [[ "$MONITORING_STARTED" == yes ]]; then
        "$ROOT_DIR/scripts/stop-monitoring.sh" > /dev/null || true
    fi
    stop_process "$BROKER_PID"
    stop_process "$GATEWAY_PID"
    stop_process "$AGENT_PID"
    stop_process "$CONTROL_PLANE_PID"
    for workload in "${WORKLOADS[@]}"; do
        docker rm -f "cloudforge-$workload" > /dev/null 2>&1 || true
    done
    rm -rf "$WORK_DIR/broker"
    echo "Logs: $WORK_DIR"
}
trap finish EXIT

await() {
    local description="$1" seconds="$2"
    shift 2
    for _ in $(seq 1 $((seconds * 2))); do
        if "$@"; then
            echo "Reached: $description"
            return 0
        fi
        sleep 0.5
    done
    echo "ERROR: Timed out waiting for: $description"
    exit 1
}

FAILURES=0
compare() {
    local description="$1" observed="$2" expected="$3"
    if [[ "$observed" == "$expected" ]]; then
        echo "MATCH   $description: $observed"
    else
        echo "DIFFERS $description: observed $observed, expected $expected"
        FAILURES=$((FAILURES + 1))
    fi
}

# ============================================================
# 1. Services
# ============================================================

CLOUDFORGE_SERVER_ADDRESS=127.0.0.1 \
CLOUDFORGE_SERVER_PORT=8080 \
CLOUDFORGE_OPERATOR_TOKEN_HASH="$(hash "$OPERATOR_TOKEN")" \
CLOUDFORGE_GATEWAY_TOKEN_HASH="$(hash "$GATEWAY_TOKEN")" \
CLOUDFORGE_MONITORING_TOKEN_HASH="$(hash "$MONITORING_TOKEN")" \
CLOUDFORGE_MONITORING_STATE_REFRESH_MS=5000 \
    java -jar "$CONTROL_PLANE_JAR" > "$WORK_DIR/control-plane.log" 2>&1 &
CONTROL_PLANE_PID=$!

control_plane_up() { curl --silent --fail "$BASE_URL/api/v1/health" > /dev/null; }
await "Control Plane health" 90 control_plane_up

ENROLLMENT_TOKEN="$(
    java -jar "$CONTROL_PLANE_JAR" \
        --spring.main.web-application-type=none \
        --cloudforge.operator.command=issue-enrollment-token \
        --cloudforge.operator.description=monitoring-demo \
        --cloudforge.operator.lifetime-minutes=15 2> /dev/null \
        | sed -n 's/^Enrollment token: //p'
)"
[[ -n "$ENROLLMENT_TOKEN" ]] || { echo "ERROR: No enrollment token was issued."; exit 1; }

NODE_NAME="monitoring-node-$(cut -c1-8 /proc/sys/kernel/random/uuid)"
env -u CLOUDFORGE_OPERATOR_TOKEN_HASH \
    CLOUDFORGE_CONTROL_PLANE_URL="$BASE_URL" \
    CLOUDFORGE_AGENT_HOME="$WORK_DIR/agent" \
    CLOUDFORGE_NODE_NAME="$NODE_NAME" \
    CLOUDFORGE_ENROLLMENT_TOKEN="$ENROLLMENT_TOKEN" \
    java -jar "$AGENT_JAR" > "$WORK_DIR/agent.log" 2>&1 &
AGENT_PID=$!
unset ENROLLMENT_TOKEN

node_reconciled() { grep -q "Workload inventory accepted.*reconciliationRequired=false" "$WORK_DIR/agent.log"; }
await "node $NODE_NAME enrolled" 90 node_reconciled

CLOUDFORGE_CONTROL_PLANE_URL="$BASE_URL" \
CLOUDFORGE_GATEWAY_TOKEN="$GATEWAY_TOKEN" \
CLOUDFORGE_GATEWAY_ROUTE_POLL_MS=1000 \
CLOUDFORGE_MONITORING_TOKEN_HASH="$(hash "$MONITORING_TOKEN")" \
    java -jar "$GATEWAY_JAR" > "$WORK_DIR/gateway.log" 2>&1 &
GATEWAY_PID=$!

mkdir -m 700 "$WORK_DIR/broker"
CLOUDFORGE_BROKER_DATA_DIR="$WORK_DIR/broker/data" \
CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH="$(hash "$BROKER_ADMIN_TOKEN")" \
CLOUDFORGE_BROKER_CLIENTS="demo=$(hash "$BROKER_CLIENT_TOKEN")" \
CLOUDFORGE_MONITORING_TOKEN_HASH="$(hash "$MONITORING_TOKEN")" \
    java -jar "$BROKER_JAR" > "$WORK_DIR/broker.log" 2>&1 &
BROKER_PID=$!

gateway_up() { curl --silent --fail "$GATEWAY_URL/gateway/health" > /dev/null; }
broker_up() { curl --silent --fail "$BROKER_URL/broker/health" > /dev/null; }
await "gateway health" 30 gateway_up
await "broker health" 30 broker_up

CLOUDFORGE_MONITORING_TOKEN="$MONITORING_TOKEN" GRAFANA_ADMIN_PASSWORD="$GRAFANA_PASSWORD" \
    "$ROOT_DIR/scripts/start-monitoring.sh"
MONITORING_STARTED=yes

promql() {
    curl --silent --fail -G "$PROMETHEUS_URL/api/v1/query" --data-urlencode "query=$1" \
        | python3 -c '
import json, sys
result = json.load(sys.stdin)["data"]["result"]
print(" ".join(sorted(r["value"][1] for r in result)) if result else "none")'
}
all_up() { [[ "$(promql 'sum(up{job=~"control-plane|gateway|broker"})')" == "3" ]]; }
await "three targets scraped and up" 60 all_up

# ============================================================
# 2. Known operations
# ============================================================

operator() {
    curl --silent --show-error --fail-with-body \
        -H "Authorization: Bearer $OPERATOR_TOKEN" \
        -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" "$@"
}
field() { python3 -c 'import json, sys; print(json.load(sys.stdin)[sys.argv[1]] or "")' "$1"; }
deploy() {
    operator -X POST "$BASE_URL/api/v1/deployments" -H 'Content-Type: application/json' \
        -d "{\"project\":\"monitoring-demo\",\"application\":\"$1\",\"image\":\"$2\",
             \"cpuMillicores\":100,\"memoryMib\":32,\"hostPort\":$3,\"containerPort\":80}"
}
operation() {
    curl --silent --fail -H "Authorization: Bearer $OPERATOR_TOKEN" \
        "$BASE_URL/api/v1/deployments/$1" | python3 -c '
import json, sys
body = json.load(sys.stdin)
operation = body.get("lastOperation") or {}
print(operation.get("type"), operation.get("status"))'
}

SUFFIX="$(cut -c1-8 /proc/sys/kernel/random/uuid)"
DEPLOYMENTS=()
for i in 0 1 2; do
    created="$(deploy "web-$i-$SUFFIX" nginx:alpine $((HOST_PORT + i)))"
    DEPLOYMENTS+=("$(printf '%s' "$created" | field deploymentId)")
    WORKLOADS+=("$(printf '%s' "$created" | field workloadId)")
done
for deployment in "${DEPLOYMENTS[@]}"; do
    started() { [[ "$(operation "$deployment")" == "WORKLOAD_START SUCCEEDED" ]]; }
    await "deployment $deployment started" 180 started
done

missing="$(deploy "missing-$SUFFIX" "cloudforge-demo/missing-image:0" $((HOST_PORT + 3)))"
MISSING="$(printf '%s' "$missing" | field deploymentId)"
WORKLOADS+=("$(printf '%s' "$missing" | field workloadId)")
failed() { [[ "$(operation "$MISSING")" == "WORKLOAD_START FAILED" ]]; }
await "deployment of a missing image failed" 300 failed

routed() { [[ "$(curl -s -o /dev/null -w '%{http_code}' "$GATEWAY_URL/apps/monitoring-demo/web-0-$SUFFIX/")" == 200 ]]; }
await "gateway route to web-0" 60 routed

# Waiting for the route may itself have been answered with errors,
# so the gateway and broker counts are compared as differences
# between two scrapes around the known requests.
FORWARDED='cloudforge_gateway_forwarded_total{outcome="completed"}'
UNROUTED='cloudforge_gateway_errors_total{error="route_not_found"}'
UNAUTHORIZED='cloudforge_broker_errors_total{error="unauthorized"}'
sleep 20
BEFORE_FORWARDED="$(promql "$FORWARDED")"
BEFORE_UNROUTED="$(promql "$UNROUTED")"
BEFORE_UNAUTHORIZED="$(promql "$UNAUTHORIZED")"

for _ in 1 2 3 4 5; do curl -s -o /dev/null "$GATEWAY_URL/apps/monitoring-demo/web-0-$SUFFIX/"; done
for _ in 1 2 3; do curl -s -o /dev/null "$GATEWAY_URL/apps/monitoring-demo/none-$SUFFIX/"; done
for _ in 1 2; do curl -s -o /dev/null "$BROKER_URL/api/v1/topics"; done

# Two scrapes after the last operation.
sleep 35

difference() { python3 -c 'import sys; print(int(float(sys.argv[1]) - float(sys.argv[2])))' "$1" "$2"; }

# ============================================================
# 3. Observed against known
# ============================================================

echo "------------------------------------------------------------"
compare "deployments started" \
    "$(promql 'cloudforge_command_results_total{type="workload_start",outcome="succeeded"}')" 3
compare "deployments failed" \
    "$(promql 'cloudforge_command_results_total{type="workload_start",outcome="failed"}')" 1
compare "nodes ready" "$(promql 'cloudforge_nodes{status="ready"}')" 1
compare "workloads running" \
    "$(promql 'sum(cloudforge_workloads{desired="running",observed="running"})')" 3
compare "gateway requests forwarded" \
    "$(difference "$(promql "$FORWARDED")" "$BEFORE_FORWARDED")" 5
compare "gateway requests without a route" \
    "$(difference "$(promql "$UNROUTED")" "$BEFORE_UNROUTED")" 3
compare "broker requests without a token" \
    "$(difference "$(promql "$UNAUTHORIZED")" "$BEFORE_UNAUTHORIZED")" 2
compare "audit write failures" "$(promql 'cloudforge_audit_write_failures_total')" 0
compare "alert rules loaded" "$(curl --silent --fail "$PROMETHEUS_URL/api/v1/rules" | python3 -c '
import json, sys
print(sum(len(g["rules"]) for g in json.load(sys.stdin)["data"]["groups"]))')" 8
compare "secrets in the Prometheus configuration" \
    "$(curl --silent --fail "$PROMETHEUS_URL/api/v1/status/config" | grep -cF -e "$MONITORING_TOKEN" -e "$GRAFANA_PASSWORD")" 0
compare "secrets in the container settings" \
    "$(docker inspect cloudforge-prometheus cloudforge-grafana | grep -cF -e "$MONITORING_TOKEN" -e "$GRAFANA_PASSWORD")" 0

echo "------------------------------------------------------------"
echo "Deployment duration, measured from command creation to result:"
python3 - "$BASE_URL" "$OPERATOR_TOKEN" "${DEPLOYMENTS[@]}" <<'PY'
import json, sys, urllib.request
from datetime import datetime
base, token, ids = sys.argv[1], sys.argv[2], sys.argv[3:]
for deployment in ids:
    request = urllib.request.Request(base + "/api/v1/deployments/" + deployment,
                                     headers={"Authorization": "Bearer " + token})
    body = json.load(urllib.request.urlopen(request))
    op = body["lastOperation"]
    start = datetime.fromisoformat(op["createdAt"].replace("Z", "+00:00"))
    end = datetime.fromisoformat(op["completedAt"].replace("Z", "+00:00"))
    print("  %s %.3f s" % (deployment, (end - start).total_seconds()))
PY
echo "Mean from the histogram: $(promql 'cloudforge_command_duration_seconds_sum{type="workload_start",outcome="succeeded"} / cloudforge_command_duration_seconds_count{type="workload_start",outcome="succeeded"}') s"

# ============================================================
# 4. Failure: the broker stops
# ============================================================

stop_process "$BROKER_PID"
BROKER_PID=""
broker_down() { [[ "$(promql 'up{job="broker"}')" == "0" ]]; }
await "broker target down" 60 broker_down
broker_alert() {
    curl --silent --fail "$PROMETHEUS_URL/api/v1/alerts" | python3 -c '
import json, sys
alerts = json.load(sys.stdin)["data"]["alerts"]
sys.exit(0 if any(a["labels"].get("alertname") == "CloudForgeTargetDown"
                  and a["labels"].get("job") == "broker" for a in alerts) else 1)'
}
await "alert CloudForgeTargetDown for the broker" 60 broker_alert
compare "other targets still up" "$(promql 'sum(up{job=~"control-plane|gateway"})')" 2

# ============================================================
# 5. Grafana
# ============================================================

grafana() { curl --silent --fail -u "admin:$GRAFANA_PASSWORD" "$GRAFANA_URL$1"; }
compare "Grafana data source" \
    "$(grafana /api/datasources/uid/cloudforge-prometheus/health | field status)" OK
compare "Grafana dashboard" \
    "$(grafana /api/dashboards/uid/cloudforge-overview | python3 -c 'import json,sys;print(json.load(sys.stdin)["dashboard"]["title"])')" \
    "CloudForge Overview"
compare "Grafana without login" \
    "$(curl -s -o /dev/null -w '%{http_code}' "$GRAFANA_URL/api/dashboards/uid/cloudforge-overview")" 401

echo "============================================================"
if [[ "$FAILURES" -eq 0 ]]; then
    echo "MONITORING DEMONSTRATION PASSED"
else
    echo "MONITORING DEMONSTRATION FAILED: $FAILURES differences"
    exit 1
fi
echo "============================================================"
