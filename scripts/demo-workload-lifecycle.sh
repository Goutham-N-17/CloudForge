#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge workload lifecycle demonstration
#
# Starts the packaged Control Plane and one Node Agent, deploys
# nginx:alpine through the operator API, checks its HTTP answer,
# restarts the Control Plane, checks that the deployment and its
# container survive, restarts and stops the container, then stops
# both processes.
#
# Prerequisites:
# - ./mvnw -B clean package -DskipTests has been run.
# - PostgreSQL is reachable with the POSTGRES_* variables.
# - Docker Engine is reachable through /var/run/docker.sock.
#
# The demonstration keeps its node, deployment and stopped
# container. Use a database meant for demonstrations.
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

CONTROL_PLANE_JAR="$(compgen -G "$ROOT_DIR/control-plane/target/control-plane-*.jar" | grep -v original | head -1 || true)"
AGENT_JAR="$(compgen -G "$ROOT_DIR/node-agent/target/node-agent-*.jar" | grep -v original | head -1 || true)"

SERVER_PORT="${DEMO_SERVER_PORT:-8080}"
HOST_PORT="${DEMO_HOST_PORT:-18080}"
BASE_URL="http://127.0.0.1:$SERVER_PORT"

# ============================================================
# 1. Environment validation
# ============================================================

echo "============================================================"
echo "CLOUDFORGE WORKLOAD LIFECYCLE DEMONSTRATION"
echo "============================================================"

for tool in java curl docker python3 openssl sha256sum; do
    if ! command -v "$tool" > /dev/null; then
        echo "ERROR: $tool is required."
        exit 1
    fi
done

for jar in "$CONTROL_PLANE_JAR" "$AGENT_JAR"; do
    if [[ ! -r "$jar" ]]; then
        echo "ERROR: Missing $jar"
        echo "Run ./mvnw -B clean package -DskipTests first."
        exit 1
    fi
done

if [[ -z "${POSTGRES_PASSWORD:-}" || -z "${POSTGRES_DB:-}" ]]; then
    echo "ERROR: POSTGRES_DB and POSTGRES_PASSWORD are required."
    exit 1
fi

if [[ "$POSTGRES_DB" == "cloudforge_test" ]]; then
    echo "ERROR: cloudforge_test is reserved for automated tests."
    exit 1
fi

docker version --format 'Docker Engine: {{.Server.Version}}'

echo "Database: $POSTGRES_DB"
echo "Control Plane: $BASE_URL"
echo "Published port: 127.0.0.1:$HOST_PORT"

WORK_DIR="$(mktemp -d -t cloudforge-demo-XXXXXX)"
chmod 700 "$WORK_DIR"

CONTROL_PLANE_PID=""
AGENT_PID=""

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
    stop_process "$AGENT_PID"
    stop_process "$CONTROL_PLANE_PID"
    echo "Logs: $WORK_DIR"
}

trap finish EXIT

await() {
    local description="$1"
    local seconds="$2"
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

# ============================================================
# 2. Operator token
# ============================================================

# Only the hash reaches the Control Plane; the token is never
# printed or written to a file.
OPERATOR_TOKEN="$(openssl rand 32 | basenc --base64url | tr -d '=')"
CLOUDFORGE_OPERATOR_TOKEN_HASH="$(
    printf '%s' "$OPERATOR_TOKEN" | sha256sum | cut -d' ' -f1
)"
export CLOUDFORGE_OPERATOR_TOKEN_HASH

# ============================================================
# 3. Control Plane
# ============================================================

start_control_plane() {
    CLOUDFORGE_SERVER_ADDRESS=127.0.0.1 \
    CLOUDFORGE_SERVER_PORT="$SERVER_PORT" \
        java -jar "$CONTROL_PLANE_JAR" \
        >> "$WORK_DIR/control-plane.log" 2>&1 &
    CONTROL_PLANE_PID=$!
}

control_plane_up() {
    curl --silent --fail "$BASE_URL/api/v1/health" > /dev/null
}

start_control_plane
await "Control Plane health" 90 control_plane_up

# ============================================================
# 4. Enrollment
# ============================================================

ENROLLMENT_OUTPUT="$(
    java -jar "$CONTROL_PLANE_JAR" \
        --spring.main.web-application-type=none \
        --cloudforge.operator.command=issue-enrollment-token \
        --cloudforge.operator.description=workload-demo \
        --cloudforge.operator.lifetime-minutes=15 2> /dev/null
)"

ENROLLMENT_TOKEN="$(
    printf '%s\n' "$ENROLLMENT_OUTPUT" \
        | sed -n 's/^Enrollment token: //p'
)"
unset ENROLLMENT_OUTPUT

if [[ -z "$ENROLLMENT_TOKEN" ]]; then
    echo "ERROR: No enrollment token was issued."
    exit 1
fi

NODE_NAME="demo-node-$(cat /proc/sys/kernel/random/uuid | cut -c1-8)"

env -u CLOUDFORGE_OPERATOR_TOKEN_HASH \
    CLOUDFORGE_CONTROL_PLANE_URL="$BASE_URL" \
    CLOUDFORGE_AGENT_HOME="$WORK_DIR/agent" \
    CLOUDFORGE_NODE_NAME="$NODE_NAME" \
    CLOUDFORGE_ENROLLMENT_TOKEN="$ENROLLMENT_TOKEN" \
    java -jar "$AGENT_JAR" \
    > "$WORK_DIR/agent.log" 2>&1 &
AGENT_PID=$!
unset ENROLLMENT_TOKEN

node_reconciled() {
    grep -q "Workload inventory accepted.*reconciliationRequired=false" \
        "$WORK_DIR/agent.log"
}

await "node $NODE_NAME enrolled and reconciled" 90 node_reconciled

# ============================================================
# 5. Deployment
# ============================================================

operator() {
    curl --silent --show-error --fail-with-body \
        -H "Authorization: Bearer $OPERATOR_TOKEN" \
        -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
        "$@"
}

field() {
    python3 -c 'import json, sys; print(json.load(sys.stdin)[sys.argv[1]] or "")' "$1"
}

operation() {
    python3 -c '
import json, sys
body = json.load(sys.stdin)
operation = body.get("lastOperation") or {}
print(operation.get("type"), operation.get("status"), body.get("observedState"))
'
}

DEPLOYMENT="$(
    operator -X POST "$BASE_URL/api/v1/deployments" \
        -H 'Content-Type: application/json' \
        -d "{\"project\":\"demo\",\"application\":\"web-$NODE_NAME\",
             \"image\":\"nginx:alpine\",\"cpuMillicores\":250,
             \"memoryMib\":64,\"hostPort\":$HOST_PORT,
             \"containerPort\":80}"
)"

DEPLOYMENT_ID="$(printf '%s' "$DEPLOYMENT" | field deploymentId)"
WORKLOAD_ID="$(printf '%s' "$DEPLOYMENT" | field workloadId)"

echo "Deployment: $DEPLOYMENT_ID"
echo "Container: cloudforge-$WORKLOAD_ID"

state_is() {
    local expected="$1"
    local actual

    actual="$(
        curl --silent --fail \
            -H "Authorization: Bearer $OPERATOR_TOKEN" \
            "$BASE_URL/api/v1/deployments/$DEPLOYMENT_ID" | operation
    )"

    [[ "$actual" == "$expected" ]]
}

http_ok() {
    [[ "$(curl --silent --output /dev/null --write-out '%{http_code}' \
        "http://127.0.0.1:$HOST_PORT/")" == "200" ]]
}

http_closed() {
    ! curl --silent --output /dev/null "http://127.0.0.1:$HOST_PORT/"
}

await "container started" 180 state_is "WORKLOAD_START SUCCEEDED RUNNING"
await "HTTP 200 from nginx" 60 http_ok

# ============================================================
# 6. Control Plane restart
# ============================================================

# The deployment, its reservation and the node identity are
# stored in PostgreSQL, and the container belongs to the Docker
# engine. Neither depends on the Control Plane process.

workload_containers() {
    docker ps --all --quiet \
        --filter "label=com.cloudforge.workload-id=$WORKLOAD_ID" \
        | wc -l
}

accepted_heartbeats() {
    grep -c "Heartbeat accepted" "$WORK_DIR/agent.log" || true
}

stop_process "$CONTROL_PLANE_PID"
CONTROL_PLANE_PID=""
echo "Control Plane stopped"

ACCEPTED_BEFORE_RESTART="$(accepted_heartbeats)"

await "HTTP 200 while the Control Plane is stopped" 10 http_ok

start_control_plane
await "Control Plane health after restart" 90 control_plane_up
await "deployment RUNNING after restart" 30 \
    state_is "WORKLOAD_START SUCCEEDED RUNNING"

heartbeat_after_restart() {
    (( $(accepted_heartbeats) > ACCEPTED_BEFORE_RESTART ))
}

await "Agent heartbeat accepted after restart" 90 heartbeat_after_restart

if [[ "$(workload_containers)" != "1" ]]; then
    echo "ERROR: Expected one container for workload $WORKLOAD_ID"
    exit 1
fi

echo "Reached: one container for the workload"

# ============================================================
# 7. Restart and stop
# ============================================================

operator -X POST "$BASE_URL/api/v1/deployments/$DEPLOYMENT_ID/restart" > /dev/null
await "container restarted" 60 state_is "WORKLOAD_RESTART SUCCEEDED RUNNING"
await "HTTP 200 after restart" 60 http_ok

operator -X POST "$BASE_URL/api/v1/deployments/$DEPLOYMENT_ID/stop" > /dev/null
await "container stopped" 60 state_is "WORKLOAD_STOP SUCCEEDED EXITED"
await "published port closed" 30 http_closed

echo "============================================================"
echo "WORKLOAD LIFECYCLE DEMONSTRATION PASSED"
echo "Remove the stopped container with:"
echo "    docker container rm cloudforge-$WORKLOAD_ID"
echo "============================================================"
