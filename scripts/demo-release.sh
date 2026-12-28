#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge release demonstration
#
# A narrated walk through the release on one host, reproducible
# from a packaged checkout:
#
#   1. start the release stack (PostgreSQL, Control Plane, gateway,
#      broker) from infrastructure/release/compose.yml
#   2. enroll this host with a Node Agent
#   3. deploy two nginx backends of one application and show their
#      status
#   4. reach the application through the gateway, distributed round
#      robin over both backends
#   5. send a burst above the rate limit of one client
#   6. stop one backend and show the gateway serving from the other
#   7. publish, fetch and commit broker records, restart the broker
#      and resume from the committed offset
#   8. stop everything and remove what the demonstration created
#
# Each step states what it expects; the demonstration exits with 1
# if any expectation is not met. Secrets are generated for the run
# and never printed.
#
# Prerequisites:
# - ./mvnw -B clean package -DskipTests has been run.
# - Docker Engine with Compose v2 on Linux; Java 21, curl, python3,
#   openssl and ss.
#
# The demonstration uses its own project name, ports and volumes and
# removes only its own containers, volumes, images and workloads.
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

COMPOSE_FILE="$ROOT_DIR/infrastructure/release/compose.yml"
CLI="$ROOT_DIR/scripts/cloudforge.sh"
PROJECT="cloudforge-demo"
IMAGE_PREFIX="cloudforge-demo/cloudforge"
IMAGE_VERSION="demo"
SERVER_PORT="${DEMO_SERVER_PORT:-18380}"
GATEWAY_PORT="${DEMO_GATEWAY_PORT:-18390}"
BROKER_PORT="${DEMO_BROKER_PORT:-18391}"
DATABASE_PORT="${DEMO_DATABASE_PORT:-15535}"
FIRST_PORT="${DEMO_FIRST_PORT:-18392}"
SECOND_PORT="${DEMO_SECOND_PORT:-18393}"
NODE_NAME="demo-node-$(cut -c1-8 /proc/sys/kernel/random/uuid)"
SERVICES=(control-plane gateway message-broker)

echo "============================================================"
echo "CLOUDFORGE RELEASE DEMONSTRATION"
echo "============================================================"

for tool in java curl docker python3 openssl sha256sum ss; do
    command -v "$tool" > /dev/null || { echo "ERROR: $tool is required."; exit 1; }
done

for module in "${SERVICES[@]}" node-agent; do
    compgen -G "$ROOT_DIR/$module/target/$module-*.jar" > /dev/null || {
        echo "ERROR: $module jar missing; run ./mvnw -B clean package -DskipTests first."
        exit 1
    }
done

for port in "$SERVER_PORT" "$GATEWAY_PORT" "$BROKER_PORT" "$DATABASE_PORT" "$FIRST_PORT" "$SECOND_PORT"; do
    [[ -z "$(ss -ltnH "sport = :$port")" ]] || { echo "ERROR: port $port is in use."; exit 1; }
done

WORK_DIR="$(mktemp -d -t cloudforge-demo-XXXXXX)"
chmod 700 "$WORK_DIR"
ENV_FILE="$WORK_DIR/demo.env"
WORKLOADS=()
MET=0
MISSED=0

step() {
    echo
    echo "------------------------------------------------------------"
    echo "$1"
    echo "------------------------------------------------------------"
}

expect() {
    local description="$1" actual="$2" expected="$3"
    if [[ "$actual" == "$expected" ]]; then
        MET=$((MET + 1))
        echo "  as expected: $description ($actual)"
    else
        MISSED=$((MISSED + 1))
        echo "  NOT AS EXPECTED: $description: $actual, expected $expected"
    fi
}

compose() {
    docker compose --project-name "$PROJECT" --env-file "$ENV_FILE" -f "$COMPOSE_FILE" "$@"
}

finish() {
    CLOUDFORGE_AGENT_HOME="$WORK_DIR/agent" "$CLI" agent-stop "$NODE_NAME" > /dev/null 2>&1 || true
    local workload module
    for workload in "${WORKLOADS[@]}"; do
        docker rm --force "cloudforge-$workload" > /dev/null 2>&1 || true
    done
    compose down --volumes --timeout 60 > /dev/null 2>&1 || true
    for module in "${SERVICES[@]}"; do
        docker image rm "$IMAGE_PREFIX-$module:$IMAGE_VERSION" > /dev/null 2>&1 || true
    done
    rm -rf "$WORK_DIR"
}

trap finish EXIT

secret() {
    openssl rand 32 | basenc --base64url | tr -d '=\n'
}

hash_of() {
    printf '%s' "$1" | sha256sum | cut -d' ' -f1
}

OPERATOR_TOKEN="$(secret)"
GATEWAY_TOKEN="$(secret)"
BROKER_ADMIN_TOKEN="$(secret)"
BROKER_CLIENT_TOKEN="$(secret)"
DATABASE_PASSWORD="$(secret)"

(
    umask 077
    cat > "$ENV_FILE" << EOF
CLOUDFORGE_IMAGE_PREFIX=$IMAGE_PREFIX
CLOUDFORGE_VERSION=$IMAGE_VERSION
POSTGRES_PASSWORD=$DATABASE_PASSWORD
CLOUDFORGE_RELEASE_DB_PORT=$DATABASE_PORT
CLOUDFORGE_SERVER_PORT=$SERVER_PORT
CLOUDFORGE_OPERATOR_TOKEN_HASH=$(hash_of "$OPERATOR_TOKEN")
CLOUDFORGE_GATEWAY_TOKEN_HASH=$(hash_of "$GATEWAY_TOKEN")
CLOUDFORGE_GATEWAY_PORT=$GATEWAY_PORT
CLOUDFORGE_GATEWAY_TOKEN=$GATEWAY_TOKEN
CLOUDFORGE_BROKER_PORT=$BROKER_PORT
CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH=$(hash_of "$BROKER_ADMIN_TOKEN")
CLOUDFORGE_BROKER_CLIENTS=demo-client=$(hash_of "$BROKER_CLIENT_TOKEN")
EOF
)

http() {
    curl --silent --max-time 5 --output /dev/null --write-out '%{http_code}' "$@" || true
}

# Calls with a token on curl's standard input, so that it never
# appears in the process list.
api() {
    local token="$1"; shift
    curl --silent --max-time 10 --config - --output "$WORK_DIR/api.out" --write-out '%{http_code}' \
        "$@" <<< "header = \"Authorization: Bearer $token\""
}

json() {
    python3 -c 'import json, sys; d = json.load(open(sys.argv[1])); print(eval(sys.argv[2], {}, {"d": d}))' \
        "$WORK_DIR/api.out" "$1" 2> /dev/null || true
}

backend_count() {
    docker logs "cloudforge-$1" 2>&1 | grep -c "$2" || true
}

# ============================================================
# 1. Release stack
# ============================================================

step "1. Start the release stack: PostgreSQL, Control Plane, gateway, broker"
START=$SECONDS
compose build control-plane gateway message-broker > "$WORK_DIR/build.out" 2>&1 \
    || { tail -20 "$WORK_DIR/build.out"; exit 1; }
compose up --detach --wait --wait-timeout 240 > "$WORK_DIR/up.out" 2>&1 \
    || { tail -20 "$WORK_DIR/up.out"; compose logs --tail 40; exit 1; }
echo "  images built and stack healthy after $((SECONDS - START)) s"
compose ps --format '{{.Service}}: {{.Status}}' | sed 's/^/  /'
expect "Control Plane readiness" "$(http "http://127.0.0.1:$SERVER_PORT/actuator/health/readiness")" 200
expect "gateway health" "$(http "http://127.0.0.1:$GATEWAY_PORT/gateway/health")" 200
expect "broker health" "$(http "http://127.0.0.1:$BROKER_PORT/broker/health")" 200

# ============================================================
# 2. Node
# ============================================================

export CLOUDFORGE_URL="http://127.0.0.1:$SERVER_PORT"
export CLOUDFORGE_OPERATOR_TOKEN="$OPERATOR_TOKEN"
export CLOUDFORGE_AGENT_HOME="$WORK_DIR/agent"
export CLOUDFORGE_COMPOSE_PROJECT="$PROJECT"

step "2. Enroll this host: one-time token, Node Agent, heartbeats"
"$CLI" enroll "$NODE_NAME" 2>&1 | sed 's/^/  /' | tee "$WORK_DIR/enroll.out"
expect "Agent enrolled" "$(grep -c "Agent $NODE_NAME enrolled" "$WORK_DIR/enroll.out" || true)" 1

# ============================================================
# 3. Deployments
# ============================================================

step "3. Deploy two backends of demo/web with CPU, memory and port reservations"
deploy() {
    "$CLI" deploy --project demo --app web --image nginx:alpine --cpu 250 --memory 64 \
        --port "$1:80" --wait 2>&1 | sed 's/^/  /' | tee "$2"
}
deploy "$FIRST_PORT" "$WORK_DIR/first.out"
FIRST_DEPLOYMENT="$(sed -n 's/^ *Deployment: *//p' "$WORK_DIR/first.out")"
FIRST_WORKLOAD="$(sed -n 's/^ *Workload: *//p' "$WORK_DIR/first.out")"
[[ -z "$FIRST_WORKLOAD" ]] || WORKLOADS+=("$FIRST_WORKLOAD")
deploy "$SECOND_PORT" "$WORK_DIR/second.out"
SECOND_DEPLOYMENT="$(sed -n 's/^ *Deployment: *//p' "$WORK_DIR/second.out")"
SECOND_WORKLOAD="$(sed -n 's/^ *Workload: *//p' "$WORK_DIR/second.out")"
[[ -z "$SECOND_WORKLOAD" ]] || WORKLOADS+=("$SECOND_WORKLOAD")
expect "both backends started" \
    "$(cat "$WORK_DIR/first.out" "$WORK_DIR/second.out" | grep -c 'WORKLOAD_START SUCCEEDED' || true)" 2
echo "  status of the first deployment:"
"$CLI" status "$FIRST_DEPLOYMENT" 2>&1 | sed 's/^/    /'
expect "container limits enforced by Docker, CPU and memory" \
    "$(docker inspect --format '{{.HostConfig.NanoCpus}} {{.HostConfig.Memory}}' "cloudforge-$FIRST_WORKLOAD")" \
    "250000000 67108864"
expect "first backend answers directly" "$(http "http://127.0.0.1:$FIRST_PORT/")" 200

# ============================================================
# 4. Gateway
# ============================================================

GATEWAY_URL="http://127.0.0.1:$GATEWAY_PORT/apps/demo/web"

await_gateway() {
    local expected="$1" streak=0
    for _ in $(seq 1 120); do
        if [[ "$(http "$GATEWAY_URL/")" == "$expected" ]]; then
            streak=$((streak + 1))
            (( streak >= 5 )) && { echo "$expected"; return; }
        else
            streak=0
        fi
        sleep 0.5
    done
    http "$GATEWAY_URL/"
}

step "4. Reach demo/web through the gateway at /apps/demo/web"
expect "gateway forwards to the application" "$(await_gateway 200)" 200
# Both backends become healthy in the gateway once each was probed.
for _ in $(seq 1 60); do
    for n in 1 2 3 4; do http "$GATEWAY_URL/?probe=warm-$n" > /dev/null; done
    (( $(backend_count "$FIRST_WORKLOAD" 'probe=warm') > 0 && $(backend_count "$SECOND_WORKLOAD" 'probe=warm') > 0 )) && break
    sleep 0.5
done
for n in $(seq 1 20); do http "$GATEWAY_URL/?probe=rr-$n" > /dev/null; done
echo "  20 requests: first backend $(backend_count "$FIRST_WORKLOAD" 'probe=rr-'), second backend $(backend_count "$SECOND_WORKLOAD" 'probe=rr-')"
expect "round robin over both backends" \
    "$(backend_count "$FIRST_WORKLOAD" 'probe=rr-') $(backend_count "$SECOND_WORKLOAD" 'probe=rr-')" "10 10"

# ============================================================
# 5. Rate limit
# ============================================================

step "5. Send 300 requests at once from one client"
sleep 3
BURST_ARGS=()
for n in $(seq 1 300); do BURST_ARGS+=(--output /dev/null "$GATEWAY_URL/?probe=burst-$n"); done
curl --silent --max-time 60 --parallel --parallel-max 20 \
    --write-out '%{http_code} %header{retry-after}\n' "${BURST_ARGS[@]}" > "$WORK_DIR/burst.out" || true
echo "  $(grep -c '^200 ' "$WORK_DIR/burst.out" || true) answered 200, $(grep -c '^429 ' "$WORK_DIR/burst.out" || true) answered 429 Too Many Requests"
expect "requests above the limit refused with 429" \
    "$(grep -c '^429 ' "$WORK_DIR/burst.out" | awk '{print ($1 > 0) ? "yes" : "no"}')" yes
expect "every 429 carries Retry-After" "$(grep -c '^429 $' "$WORK_DIR/burst.out" || true)" 0
expect "no other answers" "$(grep -vc '^200 \|^429 ' "$WORK_DIR/burst.out" || true)" 0

# ============================================================
# 6. Failover
# ============================================================

step "6. Stop the first backend; the gateway serves from the second"
sleep 3
"$CLI" stop "$FIRST_DEPLOYMENT" --wait 2>&1 | sed 's/^/  /' | tee "$WORK_DIR/stop.out"
FAILOVER_START=$SECONDS
expect "gateway still answers" "$(await_gateway 200)" 200
echo "  converged within $((SECONDS - FAILOVER_START)) s"
for n in $(seq 1 10); do http "$GATEWAY_URL/?probe=fo-$n" > /dev/null; done
expect "requests after the stop, first and second backend" \
    "$(backend_count "$FIRST_WORKLOAD" 'probe=fo-') $(backend_count "$SECOND_WORKLOAD" 'probe=fo-')" "0 10"
"$CLI" restart "$FIRST_DEPLOYMENT" --wait > "$WORK_DIR/restart.out" 2>&1 || true
expect "first backend started again" "$(grep -c 'WORKLOAD_START SUCCEEDED' "$WORK_DIR/restart.out" || true)" 1

# ============================================================
# 7. Broker
# ============================================================

step "7. Broker: publish, fetch and commit, restart, resume"
BROKER_URL="http://127.0.0.1:$BROKER_PORT/api/v1"
expect "topic demo-orders created by the administrator for demo-client" "$(api "$BROKER_ADMIN_TOKEN" -X POST \
    -H 'Content-Type: application/json' -d '{"name":"demo-orders","partitions":2,"owner":"demo-client"}' \
    "$BROKER_URL/topics")" 201
RECORDS='{"partition":0,"records":[{"eventId":"order-1","value":"b3JkZXItMQ=="},{"eventId":"order-2","value":"b3JkZXItMg=="},{"eventId":"order-3","value":"b3JkZXItMw=="}]}'
expect "client publishes three records" "$(api "$BROKER_CLIENT_TOKEN" -X POST \
    -H 'Content-Type: application/json' -d "$RECORDS" "$BROKER_URL/topics/demo-orders/records")" 200
api "$BROKER_CLIENT_TOKEN" "$BROKER_URL/topics/demo-orders/partitions/0/records?offset=0" > /dev/null
echo "  fetched from offset 0: $(json '", ".join(r["eventId"] + " at " + str(r["offset"]) for r in d["records"])')"
expect "client commits offset 2 for group demo-readers" "$(api "$BROKER_CLIENT_TOKEN" -X POST \
    -H 'Content-Type: application/json' -d '{"topic":"demo-orders","offsets":[{"partition":0,"offset":2}]}' \
    "$BROKER_URL/groups/demo-readers/offsets")" 200
compose restart --timeout 60 message-broker > /dev/null 2>&1
compose up --detach --wait --wait-timeout 120 message-broker > /dev/null 2>&1
echo "  broker restarted"
api "$BROKER_CLIENT_TOKEN" "$BROKER_URL/groups/demo-readers/offsets?topic=demo-orders" > /dev/null
expect "committed offset kept" "$(json '[o["offset"] for o in d["offsets"] if o["partition"] == 0]')" "[2]"
api "$BROKER_CLIENT_TOKEN" "$BROKER_URL/topics/demo-orders/partitions/0/records?offset=2" > /dev/null
expect "group resumes at the committed offset" "$(json '",".join(r["eventId"] for r in d["records"])')" order-3
rm -f "$WORK_DIR/api.out"

# ============================================================
# 8. Cleanup
# ============================================================

step "8. Stop the deployments and remove the demonstration"
for deployment in "$FIRST_DEPLOYMENT" "$SECOND_DEPLOYMENT"; do
    "$CLI" stop "$deployment" --wait > /dev/null 2>&1 || true
done
expect "secrets in the service logs" \
    "$(for s in postgres "${SERVICES[@]}"; do docker logs "$PROJECT-$s-1" 2>&1; done \
        | grep -c -e "$OPERATOR_TOKEN" -e "$GATEWAY_TOKEN" -e "$BROKER_ADMIN_TOKEN" -e "$BROKER_CLIENT_TOKEN" \
            -e "$DATABASE_PASSWORD" || true)" 0
trap - EXIT
finish
expect "demonstration containers left" \
    "$(docker ps --all --quiet --filter "label=com.docker.compose.project=$PROJECT" | wc -l)" 0
expect "demonstration volumes left" "$(docker volume ls --quiet | grep -c "^${PROJECT}_" || true)" 0

echo
echo "demonstration steps: $MET as expected, $MISSED not as expected"
if (( MISSED > 0 )); then
    echo "DEMONSTRATION FAILED"
    exit 1
fi
echo "============================================================"
echo "DEMONSTRATION COMPLETED"
echo "============================================================"
