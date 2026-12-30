#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge fault verification
#
# Starts infrastructure/release/compose.yml with the profile managed
# under its own project name, ports and volumes, enrolls a Node Agent
# on the host and injects one fault at a time into the running
# release: the Agent killed, workload containers removed or killed
# outside CloudForge, the Control Plane killed, the gateway killed,
# every backend of a route failing, the broker killed with a torn
# record at the end of its log, and the managed PostgreSQL unavailable
# during provisioning. Each fault is checked for its effect while it
# lasts and for the recovery afterwards, with the measured time.
#
# A kill is SIGKILL: no shutdown code runs. Docker does not apply a
# restart policy to a container it was told to kill, so a killed
# service is started again with compose up, as an operator would.
#
# Prerequisites:
# - ./mvnw -B clean package -DskipTests (or verify) has been run.
# - Docker Engine with Compose v2 on Linux.
#
# The verification removes only its own project: containers,
# volumes, the network, the images it built and its workloads.
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

COMPOSE_FILE="$ROOT_DIR/infrastructure/release/compose.yml"
CLI="$ROOT_DIR/scripts/cloudforge.sh"
PROJECT="cloudforge-release-faults"
IMAGE_PREFIX="cloudforge-release-faults/cloudforge"
IMAGE_VERSION="faults"
SERVER_PORT="${VERIFY_FAULTS_SERVER_PORT:-18380}"
GATEWAY_PORT="${VERIFY_FAULTS_GATEWAY_PORT:-18390}"
BROKER_PORT="${VERIFY_FAULTS_BROKER_PORT:-18391}"
DATABASE_PORT="${VERIFY_FAULTS_DATABASE_PORT:-15437}"
MANAGED_PORT="${VERIFY_FAULTS_MANAGED_PORT:-15438}"
HOST_PORT="${VERIFY_FAULTS_HOST_PORT:-18392}"
SECOND_HOST_PORT="${VERIFY_FAULTS_SECOND_HOST_PORT:-18393}"
NODE_NAME="release-faults-$(cut -c1-8 /proc/sys/kernel/random/uuid)"
SERVICES=(control-plane gateway message-broker)

echo "============================================================"
echo "CLOUDFORGE FAULT VERIFICATION"
echo "============================================================"

for tool in java curl docker python3 openssl sha256sum; do
    command -v "$tool" > /dev/null || { echo "ERROR: $tool is required."; exit 1; }
done

for module in "${SERVICES[@]}" node-agent; do
    compgen -G "$ROOT_DIR/$module/target/$module-*.jar" > /dev/null || {
        echo "ERROR: $module jar missing; run ./mvnw -B clean package -DskipTests first."
        exit 1
    }
done

AGENT_JAR="$(compgen -G "$ROOT_DIR/node-agent/target/node-agent-*.jar" | grep -v original | head -1)"

docker version --format 'Docker Engine: {{.Server.Version}}'
docker compose version

WORK_DIR="$(mktemp -d -t cloudforge-verify-faults-XXXXXX)"
chmod 700 "$WORK_DIR"
ENV_FILE="$WORK_DIR/release.env"
AGENT_HOME="$WORK_DIR/agent"
CONTAINERS_BEFORE="$(docker ps --all --quiet --no-trunc | sort)"
VOLUMES_BEFORE="$(docker volume ls --quiet | sort)"

PASSED=0
FAILED=0
WORKLOADS=()
TIMINGS=()

check() {
    local description="$1" actual="$2" expected="$3"
    if [[ "$actual" == "$expected" ]]; then
        PASSED=$((PASSED + 1))
        echo "PASS $description: $actual"
    else
        FAILED=$((FAILED + 1))
        echo "FAIL $description: got $actual, expected $expected"
    fi
}

timing() {
    TIMINGS+=("$1: $2 s")
    echo "Timing, $1: $2 s"
}

compose() {
    docker compose --project-name "$PROJECT" --env-file "$ENV_FILE" -f "$COMPOSE_FILE" \
        --profile managed "$@"
}

container() {
    printf '%s-%s-1' "$PROJECT" "$1"
}

stop_agent() {
    local pid
    [[ -f "$AGENT_HOME/agent.pid" ]] || return 0
    pid="$(cat "$AGENT_HOME/agent.pid")"
    if kill -0 "$pid" 2> /dev/null; then
        kill -TERM "$pid" 2> /dev/null || true
        for _ in $(seq 1 20); do kill -0 "$pid" 2> /dev/null || break; sleep 1; done
        kill -KILL "$pid" 2> /dev/null || true
    fi
    rm -f "$AGENT_HOME/agent.pid"
}

finish() {
    stop_agent
    local workload
    for workload in "${WORKLOADS[@]}"; do
        docker rm --force "cloudforge-$workload" > /dev/null 2>&1 || true
    done
    compose down --volumes --timeout 60 > /dev/null 2>&1 || true
    local module
    for module in "${SERVICES[@]}"; do
        docker image rm "$IMAGE_PREFIX-$module:$IMAGE_VERSION" > /dev/null 2>&1 || true
    done
    rm -rf "$WORK_DIR"
}

trap finish EXIT

# ============================================================
# 1. Secrets and start
# ============================================================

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
MANAGED_PASSWORD="$(secret)"
PROVISIONER_PASSWORD="$(secret)"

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
CLOUDFORGE_BROKER_CLIENTS=release-faults=$(hash_of "$BROKER_CLIENT_TOKEN")
CLOUDFORGE_PROVISIONING_ENABLED=true
CLOUDFORGE_PROVISIONING_MAX_ATTEMPTS=4
MANAGED_POSTGRES_PASSWORD=$MANAGED_PASSWORD
CLOUDFORGE_PROVISIONER_PASSWORD=$PROVISIONER_PASSWORD
CLOUDFORGE_RELEASE_MANAGED_PORT=$MANAGED_PORT
EOF
umask 022

compose build --build-arg REVISION="$(git rev-parse HEAD 2> /dev/null || echo unknown)" \
    control-plane gateway message-broker > "$WORK_DIR/build.out" 2>&1 \
    || { tail -20 "$WORK_DIR/build.out"; exit 1; }

up() {
    compose up --detach --wait --wait-timeout 240 "$@" > "$WORK_DIR/up.out" 2>&1 \
        || { tail -20 "$WORK_DIR/up.out"; compose logs --tail 40; exit 1; }
}

up
for service in postgres managed-postgres "${SERVICES[@]}"; do
    check "$service health" \
        "$(docker inspect --format '{{.State.Health.Status}}' "$(container "$service")")" healthy
done

http() {
    curl --silent --max-time 5 --output /dev/null --write-out '%{http_code}' "$@" || true
}

api() {
    local token="$1"; shift
    curl --silent --max-time 10 --config - --output "$WORK_DIR/api.out" --write-out '%{http_code}' \
        "$@" <<< "header = \"Authorization: Bearer $token\""
}

json() {
    python3 -c 'import json, sys; d = json.load(open(sys.argv[1])); print(eval(sys.argv[2], {}, {"d": d}))' \
        "$WORK_DIR/api.out" "$1"
}

sql() {
    compose exec -T postgres psql -qtA -U cloudforge -d cloudforge -c "$1"
}

managed_sql() {
    compose exec -T managed-postgres psql -qtA -U postgres -d postgres -c "$1"
}

# Seconds until a command prints the expected value, or the last value
# printed when the limit passes: "<seconds> <value>"
await_value() {
    local expected="$1" limit="$2" started=$SECONDS value=""
    shift 2
    while (( SECONDS - started < limit )); do
        value="$("$@" 2> /dev/null || true)"
        [[ "$value" == "$expected" ]] && break
        sleep 0.5
    done
    echo "$((SECONDS - started)) $value"
}

# ============================================================
# 2. Enrollment and the first workload
# ============================================================

export CLOUDFORGE_URL="http://127.0.0.1:$SERVER_PORT"
export CLOUDFORGE_OPERATOR_TOKEN="$OPERATOR_TOKEN"
export CLOUDFORGE_AGENT_HOME="$AGENT_HOME"
export CLOUDFORGE_COMPOSE_PROJECT="$PROJECT"

"$CLI" enroll "$NODE_NAME" > "$WORK_DIR/enroll.out" 2>&1 || cat "$WORK_DIR/enroll.out"
check "Agent enrolled" "$(grep -c "Agent $NODE_NAME enrolled" "$WORK_DIR/enroll.out" || true)" 1

deploy() {
    "$CLI" deploy --project faults --app web --image nginx:alpine --cpu 250 --memory 64 --port "$1:80" "${@:2}"
}

deploy "$HOST_PORT" --wait > "$WORK_DIR/deploy.out" 2>&1 || cat "$WORK_DIR/deploy.out"
DEPLOYMENT_ID="$(sed -n 's/^Deployment: *//p' "$WORK_DIR/deploy.out")"
WORKLOAD_ID="$(sed -n 's/^Workload: *//p' "$WORK_DIR/deploy.out")"
[[ -z "$WORKLOAD_ID" ]] || WORKLOADS+=("$WORKLOAD_ID")
check "first workload started" "$(grep -c 'WORKLOAD_START SUCCEEDED' "$WORK_DIR/deploy.out" || true)" 1
check "first workload answers" "$(http "http://127.0.0.1:$HOST_PORT/")" 200

node_state() {
    sql "SELECT status || ' ' || reconciliation_required FROM nodes WHERE node_name = '$NODE_NAME'"
}

# The stored status stays READY through an outage of the Control
# Plane; work is placed only after a heartbeat in the last 30 s. With a
# time, the heartbeat must also be later than that time: a heartbeat
# from before an outage ages past 30 s while the Agent waits to retry.
schedulable_state() {
    local since="${1:--infinity}"
    sql "SELECT status || ' ' || reconciliation_required || ' ' ||
                CASE WHEN last_heartbeat_at > now() - interval '30 seconds'
                      AND last_heartbeat_at > '$since'::timestamptz THEN 'fresh' ELSE 'stale' END
         FROM nodes WHERE node_name = '$NODE_NAME'"
}

# Field of the status output of the command-line client
field() {
    "$CLI" status "$1" 2> /dev/null | sed -n "s/^$2: *//p"
}

check "node ready" "$(node_state)" "READY false"

# ============================================================
# 3. Agent killed: outstanding work and reconciliation
# ============================================================

FIRST_CONTAINER="$(docker inspect --format '{{.Id}}' "cloudforge-$WORKLOAD_ID")"
kill -KILL "$(cat "$AGENT_HOME/agent.pid")"
AGENT_KILLED=$SECONDS
check "workload keeps answering without its Agent" "$(http "http://127.0.0.1:$HOST_PORT/")" 200

# Accepted while the node still counts as ready; the start command
# waits for an Agent.
deploy "$SECOND_HOST_PORT" > "$WORK_DIR/deploy2.out" 2>&1 || cat "$WORK_DIR/deploy2.out"
SECOND_DEPLOYMENT_ID="$(sed -n 's/^Deployment: *//p' "$WORK_DIR/deploy2.out")"
SECOND_WORKLOAD_ID="$(sed -n 's/^Workload: *//p' "$WORK_DIR/deploy2.out")"
[[ -z "$SECOND_WORKLOAD_ID" ]] || WORKLOADS+=("$SECOND_WORKLOAD_ID")
check "deployment accepted while the Agent is down" \
    "$(grep -c 'Deployment accepted' "$WORK_DIR/deploy2.out" || true)" 1

read -r ELAPSED STATE <<< "$(await_value "UNREACHABLE" 150 sql \
    "SELECT status FROM nodes WHERE node_name = '$NODE_NAME'")"
check "node unreachable without heartbeats" "$STATE" UNREACHABLE
timing "Agent killed until the node is unreachable" "$((SECONDS - AGENT_KILLED))"
check "node needs reconciliation" "$(node_state)" "UNREACHABLE true"
check "start command still outstanding" "$(field "$SECOND_DEPLOYMENT_ID" 'Last operation' | cut -d, -f1)" \
    "WORKLOAD_START PENDING"
check "no container for the outstanding command" \
    "$(docker ps --all --quiet --filter "label=com.cloudforge.workload-id=$SECOND_WORKLOAD_ID" | wc -l)" 0

# The same Agent identity starts again; no new enrollment.
start_agent() {
    env -u CLOUDFORGE_OPERATOR_TOKEN \
        CLOUDFORGE_CONTROL_PLANE_URL="$CLOUDFORGE_URL" \
        CLOUDFORGE_AGENT_HOME="$AGENT_HOME" \
        CLOUDFORGE_NODE_NAME="$NODE_NAME" \
        nohup java -jar "$AGENT_JAR" >> "$AGENT_HOME/agent.log" 2>&1 < /dev/null &
    echo $! > "$AGENT_HOME/agent.pid"
}

TOKENS_BEFORE="$(sql 'SELECT count(*) FROM enrollment_tokens')"
start_agent
read -r ELAPSED STATE <<< "$(await_value "READY false fresh" 120 schedulable_state)"
check "node reconciled after the Agent restart" "$STATE" "READY false fresh"
timing "Agent restart until the node is reconciled" "$ELAPSED"
check "restart used the stored identity" "$(sql 'SELECT count(*) FROM enrollment_tokens')" "$TOKENS_BEFORE"
check "inventory matched the running workload" \
    "$(grep -c 'reconciliationRequired=false; matching=1' "$AGENT_HOME/agent.log" || true)" 1
check "running container kept by the reconciliation" \
    "$(docker inspect --format '{{.Id}}' "cloudforge-$WORKLOAD_ID")" "$FIRST_CONTAINER"

operation() {
    field "$1" 'Last operation' | cut -d, -f1
}

read -r ELAPSED STATE <<< "$(await_value "WORKLOAD_START SUCCEEDED" 120 operation "$SECOND_DEPLOYMENT_ID")"
check "outstanding start command executed" "$STATE" "WORKLOAD_START SUCCEEDED"
timing "node reconciled until the outstanding command completed" "$ELAPSED"
check "outstanding command executed once" "$(field "$SECOND_DEPLOYMENT_ID" 'Last operation' | sed 's/.*attempts //')" 1
check "second workload answers" "$(http "http://127.0.0.1:$SECOND_HOST_PORT/")" 200

# ============================================================
# 4. Workload containers failing outside CloudForge
# ============================================================

docker rm --force "cloudforge-$SECOND_WORKLOAD_ID" > /dev/null
read -r ELAPSED STATE <<< "$(await_value ABSENT 120 field "$SECOND_DEPLOYMENT_ID" 'Observed state')"
check "removed container reported absent" "$STATE" ABSENT
timing "container removed until reported absent" "$ELAPSED"
check "desired state kept for the absent workload" "$(field "$SECOND_DEPLOYMENT_ID" 'Desired state')" RUNNING
"$CLI" stop "$SECOND_DEPLOYMENT_ID" --wait > "$WORK_DIR/stop2.out" 2>&1 || true
check "absent workload stopped" "$(grep -c 'WORKLOAD_STOP SUCCEEDED' "$WORK_DIR/stop2.out" || true)" 1
check "reservation of the stopped workload released" \
    "$(sql "SELECT count(*) FROM resource_reservations WHERE workload_id = '$SECOND_WORKLOAD_ID' AND status = 'ACTIVE'")" 0

docker kill "cloudforge-$WORKLOAD_ID" > /dev/null
read -r ELAPSED STATE <<< "$(await_value EXITED 120 field "$DEPLOYMENT_ID" 'Observed state')"
check "killed container reported exited" "$STATE" EXITED
timing "container killed until reported exited" "$ELAPSED"
"$CLI" restart "$DEPLOYMENT_ID" --wait > "$WORK_DIR/restart.out" 2>&1 || cat "$WORK_DIR/restart.out"
check "killed workload restarted" "$(grep -c 'WORKLOAD_RESTART SUCCEEDED' "$WORK_DIR/restart.out" || true)" 1
check "restarted workload answers" "$(http "http://127.0.0.1:$HOST_PORT/")" 200
check "restart kept the container" "$(docker inspect --format '{{.Id}}' "cloudforge-$WORKLOAD_ID")" "$FIRST_CONTAINER"

# ============================================================
# 5. Control Plane killed
# ============================================================

GATEWAY_URL="http://127.0.0.1:$GATEWAY_PORT/apps/faults/web"

await_gateway() {
    local expected="$1" streak=0 started=$SECONDS
    while (( SECONDS - started < 90 )); do
        if [[ "$(http "$GATEWAY_URL/")" == "$expected" ]]; then
            streak=$((streak + 1))
            (( streak >= 5 )) && { echo "$((SECONDS - started)) $expected"; return; }
        else
            streak=0
        fi
        sleep 0.2
    done
    echo "$((SECONDS - started)) $(http "$GATEWAY_URL/")"
}

read -r ELAPSED STATE <<< "$(await_gateway 200)"
check "gateway forwards before the faults" "$STATE" 200

KILLED_AT="$(sql 'SELECT now()')"
docker kill "$(container control-plane)" > /dev/null
check "Control Plane refuses while killed" \
    "$(http "http://127.0.0.1:$SERVER_PORT/actuator/health/readiness")" 000
# Forwarding is checked only after the gateway has seen a failed
# route poll, so the route table it uses is the one it kept.
route_poll_failed() {
    docker logs "$(container gateway)" 2>&1 | grep -q 'Route update failed, keeping the current routes' \
        && echo yes || echo no
}

read -r ELAPSED STATE <<< "$(await_value yes 30 route_poll_failed)"
check "gateway noticed the Control Plane outage" "$STATE" yes
check "gateway keeps its last routes while the Control Plane is down" "$(await_gateway 200 | cut -d' ' -f2)" 200
check "workload keeps answering while the Control Plane is down" "$(http "http://127.0.0.1:$HOST_PORT/")" 200
sleep 5
RESTARTED=$SECONDS
up control-plane
timing "Control Plane start until healthy after the kill" "$((SECONDS - RESTARTED))"
check "deployment kept by the killed Control Plane" "$(field "$DEPLOYMENT_ID" 'Observed state')" RUNNING
check "stopped deployment kept by the killed Control Plane" "$(field "$SECOND_DEPLOYMENT_ID" 'Desired state')" STOPPED
read -r ELAPSED STATE <<< "$(await_value "READY false fresh" 120 schedulable_state "$KILLED_AT")"
check "node ready after the Control Plane restart" "$STATE" "READY false fresh"
timing "Control Plane healthy until the node is ready" "$ELAPSED"
"$CLI" restart "$DEPLOYMENT_ID" --wait > "$WORK_DIR/restart-cp.out" 2>&1 || cat "$WORK_DIR/restart-cp.out"
check "commands complete after the Control Plane restart" \
    "$(grep -c 'WORKLOAD_RESTART SUCCEEDED' "$WORK_DIR/restart-cp.out" || true)" 1
check "commands left outstanding" \
    "$(sql "SELECT count(*) FROM commands WHERE status NOT IN ('SUCCEEDED', 'FAILED', 'EXPIRED', 'CANCELLED')")" 0

# ============================================================
# 6. Gateway killed
# ============================================================

docker kill "$(container gateway)" > /dev/null
check "gateway refuses while killed" "$(http "$GATEWAY_URL/")" 000
check "workload answers on its own port while the gateway is down" "$(http "http://127.0.0.1:$HOST_PORT/")" 200
RESTARTED=$SECONDS
up gateway
read -r ELAPSED STATE <<< "$(await_gateway 200)"
check "gateway forwards again after its restart" "$STATE" 200
timing "gateway start until it forwards again" "$((SECONDS - RESTARTED))"

# ============================================================
# 7. Every backend of a route failing
# ============================================================

gateway_error() {
    curl --silent --max-time 5 "$GATEWAY_URL/" | python3 -c \
        'import json, sys
try:
    print(json.load(sys.stdin).get("code", "none"))
except ValueError:
    print("none")'
}

docker exec "cloudforge-$WORKLOAD_ID" sh -c \
    'cp /etc/nginx/conf.d/default.conf /tmp/default.conf &&
     printf "server { listen 80; location / { return 503; } }\n" > /etc/nginx/conf.d/default.conf &&
     nginx -s reload' > /dev/null 2>&1
read -r ELAPSED STATE <<< "$(await_value NO_HEALTHY_BACKEND 60 gateway_error)"
check "route with only failing backends answered NO_HEALTHY_BACKEND" "$STATE" NO_HEALTHY_BACKEND
timing "backend failing until the gateway stops forwarding" "$ELAPSED"
check "answer of the gateway while every backend fails" "$(http "$GATEWAY_URL/")" 503
docker exec "cloudforge-$WORKLOAD_ID" sh -c \
    'cp /tmp/default.conf /etc/nginx/conf.d/default.conf && nginx -s reload' > /dev/null 2>&1
read -r ELAPSED STATE <<< "$(await_gateway 200)"
check "gateway forwards after the backend recovers" "$STATE" 200
timing "backend recovered until the gateway forwards" "$ELAPSED"

# ============================================================
# 8. Broker killed with a torn record at the end of its log
# ============================================================

BROKER_URL="http://127.0.0.1:$BROKER_PORT/api/v1"

check "broker topic created" "$(api "$BROKER_ADMIN_TOKEN" -X POST -H 'Content-Type: application/json' \
    -d '{"name":"faults-orders","partitions":1,"owner":"release-faults"}' "$BROKER_URL/topics")" 201
check "three records published" "$(api "$BROKER_CLIENT_TOKEN" -X POST -H 'Content-Type: application/json' \
    -d '{"partition":0,"records":[{"eventId":"order-1","value":"MQ=="},{"eventId":"order-2","value":"Mg=="},{"eventId":"order-3","value":"Mw=="}]}' \
    "$BROKER_URL/topics/faults-orders/records")" 200
check "offset 1 committed" "$(api "$BROKER_CLIENT_TOKEN" -X POST -H 'Content-Type: application/json' \
    -d '{"topic":"faults-orders","offsets":[{"partition":0,"offset":1}]}' \
    "$BROKER_URL/groups/faults-readers/offsets")" 200

docker kill "$(container message-broker)" > /dev/null
# Three bytes of a record that was never completed
# The stack holds one topic with one partition, so one log file.
set +e
docker run --rm --network none --user 10001:10001 --entrypoint sh \
    -v "${PROJECT}_broker_data:/var/lib/cloudforge/broker" "$IMAGE_PREFIX-message-broker:$IMAGE_VERSION" \
    -c 'set -e; f="$(find /var/lib/cloudforge/broker -name partition.log)"; test "$(echo "$f" | wc -l)" = 1;
        test -n "$f"; printf "\001\002\003" >> "$f"; echo written' > "$WORK_DIR/torn.out" 2>&1
set -e
check "torn record written into the stopped broker log" "$(cat "$WORK_DIR/torn.out")" written
RESTARTED=$SECONDS
up message-broker
timing "broker start until healthy after the kill" "$((SECONDS - RESTARTED))"
check "broker removed the torn record" \
    "$(docker logs "$(container message-broker)" 2>&1 | grep -c 'faults-orders/0: removed 3 bytes of an incomplete record' || true)" 1

records() {
    api "$BROKER_CLIENT_TOKEN" "$BROKER_URL/topics/faults-orders/partitions/0/records?offset=$1" > /dev/null
    json '",".join(r["eventId"] for r in d["records"])'
}

check "acknowledged records kept by the killed broker" "$(records 0)" order-1,order-2,order-3
api "$BROKER_CLIENT_TOKEN" "$BROKER_URL/groups/faults-readers/offsets?topic=faults-orders" > /dev/null
check "committed offset kept by the killed broker" "$(json '[o["offset"] for o in d["offsets"]]')" "[1]"
check "publishing continues after the recovery" "$(api "$BROKER_CLIENT_TOKEN" -X POST -H 'Content-Type: application/json' \
    -d '{"partition":0,"records":[{"eventId":"order-4","value":"NA=="}]}' \
    "$BROKER_URL/topics/faults-orders/records")" 200
check "next record follows the recovered end" "$(records 3)" order-4

# ============================================================
# 9. Managed PostgreSQL unavailable during provisioning
# ============================================================

PROJECT_URL="http://127.0.0.1:$SERVER_PORT/api/v1/projects/faults"

request_database() {
    api "$OPERATOR_TOKEN" -X POST -H 'Content-Type: application/json' \
        -H "Idempotency-Key: $(python3 -c 'import uuid; print(uuid.uuid4())')" \
        -d "{\"name\":\"$1\",\"storageBytes\":33554432}" "$PROJECT_URL/databases"
}

database_field() {
    api "$OPERATOR_TOKEN" "$PROJECT_URL/databases/$1" > /dev/null
    json "d[\"$2\"]"
}

tenant_objects() {
    managed_sql "SELECT (SELECT count(*) FROM pg_database WHERE datname LIKE 'cfdb\\_%') || ' '
        || (SELECT count(*) FROM pg_roles WHERE rolname LIKE 'cfrole\\_%')"
}

# The worker spends no attempt while the instance cannot be used: the
# request waits and continues when the instance is back.
compose stop --timeout 60 managed-postgres > /dev/null 2>&1
check "database requested while the managed instance is down" "$(request_database ledger)" 202
LEDGER_ID="$(json 'd["databaseId"]' 2> /dev/null || true)"
sleep 10
check "request waits while the instance is down" "$(database_field "$LEDGER_ID" status)" REQUESTED
check "no attempt spent while the instance is down" "$(database_field "$LEDGER_ID" errorCode)" None
check "Control Plane reported the unusable instance" \
    "$(docker logs "$(container control-plane)" 2>&1 | grep -c 'Managed server cannot be used' \
        | awk '{print ($1 > 0) ? "yes" : "no"}')" yes
RESTARTED=$SECONDS
up managed-postgres
read -r ELAPSED STATE <<< "$(await_value READY 120 database_field "$LEDGER_ID" status)"
check "request completed after the instance returned" "$STATE" READY
timing "managed instance started until the waiting database is ready" "$((SECONDS - RESTARTED))"
check "Control Plane reported the instance usable again" \
    "$(docker logs "$(container control-plane)" 2>&1 | grep -c 'Managed server can be used again' \
        | awk '{print ($1 > 0) ? "yes" : "no"}')" yes
check "tenant databases and roles after the outage" "$(tenant_objects)" "1 1"

# A partial failure: the provisioner may still create roles but no
# longer databases, so every attempt stops after its first step.
managed_sql 'ALTER ROLE cloudforge_provisioner NOCREATEDB' > /dev/null
check "database requested while CREATE DATABASE is refused" "$(request_database archive)" 202
ARCHIVE_ID="$(json 'd["databaseId"]' 2> /dev/null || true)"
read -r ELAPSED STATE <<< "$(await_value FAILED 180 database_field "$ARCHIVE_ID" status)"
check "provisioning given up after its attempts" "$STATE" FAILED
timing "request until the provisioning was given up" "$ELAPSED"
echo "Reason of the failed provisioning: $(database_field "$ARCHIVE_ID" errorCode)"
check "role of the failed database left by the partial attempts" "$(tenant_objects)" "1 2"
managed_sql 'ALTER ROLE cloudforge_provisioner CREATEDB' > /dev/null
check "failed database deletion accepted" "$(api "$OPERATOR_TOKEN" -X DELETE -H 'Content-Type: application/json' \
    -d '{"name":"archive"}' "$PROJECT_URL/databases/$ARCHIVE_ID")" 202
read -r ELAPSED STATE <<< "$(await_value DELETED 120 database_field "$ARCHIVE_ID" status)"
check "failed database deleted" "$STATE" DELETED
check "deletion removed what the partial attempts left" "$(tenant_objects)" "1 1"
check "ready database unaffected" "$(database_field "$LEDGER_ID" status)" READY

# ============================================================
# 10. Cleanup
# ============================================================

"$CLI" stop "$DEPLOYMENT_ID" --wait > "$WORK_DIR/stop.out" 2>&1 || cat "$WORK_DIR/stop.out"
check "first deployment stopped" "$(grep -c 'WORKLOAD_STOP SUCCEEDED' "$WORK_DIR/stop.out" || true)" 1

trap - EXIT
finish

check "project containers left" "$(docker ps --all --quiet --filter "label=com.docker.compose.project=$PROJECT" | wc -l)" 0
check "project volumes left" "$(docker volume ls --quiet | grep -c "^${PROJECT}_" || true)" 0
check "other containers unchanged" \
    "$(comm -3 <(sed '/^$/d' <<< "$CONTAINERS_BEFORE") <(docker ps --all --quiet --no-trunc | sort) | wc -l)" 0
check "other volumes unchanged" \
    "$(comm -3 <(sed '/^$/d' <<< "$VOLUMES_BEFORE") <(docker volume ls --quiet | sort) | wc -l)" 0

printf '%s\n' "${TIMINGS[@]}"
echo "fault checks: $PASSED passed, $FAILED failed"

if (( FAILED > 0 )); then
    echo "FAULT VERIFICATION FAILED"
    exit 1
fi

echo "============================================================"
echo "FAULT VERIFICATION PASSED"
echo "============================================================"
