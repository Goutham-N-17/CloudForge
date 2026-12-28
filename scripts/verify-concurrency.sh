#!/usr/bin/env bash

set -euo pipefail

# Descriptor 3 is the output of the script, also inside command
# substitutions, which capture only descriptor 1.
exec 3>&1

# ============================================================
# CloudForge concurrency, security and stability verification
#
# Starts infrastructure/release/compose.yml with the profile managed
# under its own project name, ports and volumes, enrolls a Node Agent
# on the host and sends competing requests at the same moment:
# deployments racing for CPU and for one host port, one idempotency
# key sent many times, restarts of one deployment, publishers and
# committers of one broker partition, database requests beyond the
# project limit and project tokens beyond theirs. It then checks the
# security boundaries of every API with missing, wrong and foreign
# credentials and with malformed or oversized requests, and keeps
# traffic on the gateway and the broker for a while to check that the
# services stay stable.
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
PROJECT="cloudforge-release-load"
IMAGE_PREFIX="cloudforge-release-load/cloudforge"
IMAGE_VERSION="load"
SERVER_PORT="${VERIFY_LOAD_SERVER_PORT:-18480}"
GATEWAY_PORT="${VERIFY_LOAD_GATEWAY_PORT:-18490}"
BROKER_PORT="${VERIFY_LOAD_BROKER_PORT:-18491}"
DATABASE_PORT="${VERIFY_LOAD_DATABASE_PORT:-15439}"
MANAGED_PORT="${VERIFY_LOAD_MANAGED_PORT:-15440}"
RACE_PORT="${VERIFY_LOAD_RACE_PORT:-18495}"
WEB_PORT="${VERIFY_LOAD_WEB_PORT:-18496}"
SOAK_SECONDS="${VERIFY_LOAD_SOAK_SECONDS:-120}"
NODE_NAME="release-load-$(cut -c1-8 /proc/sys/kernel/random/uuid)"
SERVICES=(control-plane gateway message-broker)

echo "============================================================"
echo "CLOUDFORGE CONCURRENCY, SECURITY AND STABILITY VERIFICATION"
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

docker version --format 'Docker Engine: {{.Server.Version}}'
docker compose version

WORK_DIR="$(mktemp -d -t cloudforge-verify-concurrency-XXXXXX)"
chmod 700 "$WORK_DIR"
ENV_FILE="$WORK_DIR/release.env"
CONTAINERS_BEFORE="$(docker ps --all --quiet --no-trunc | sort)"
VOLUMES_BEFORE="$(docker volume ls --quiet | sort)"

PASSED=0
FAILED=0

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

compose() {
    docker compose --project-name "$PROJECT" --env-file "$ENV_FILE" -f "$COMPOSE_FILE" \
        --profile managed "$@"
}

container() {
    printf '%s-%s-1' "$PROJECT" "$1"
}

finish() {
    CLOUDFORGE_AGENT_HOME="$WORK_DIR/agent" "$CLI" agent-stop "$NODE_NAME" > /dev/null 2>&1 || true
    local workload
    for workload in $(cat "$WORK_DIR/workloads" 2> /dev/null); do
        docker rm --force "$workload" > /dev/null 2>&1 || true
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
OTHER_CLIENT_TOKEN="$(secret)"
MONITORING_TOKEN="$(secret)"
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
CLOUDFORGE_BROKER_CLIENTS=load-client=$(hash_of "$BROKER_CLIENT_TOKEN"),other-client=$(hash_of "$OTHER_CLIENT_TOKEN")
CLOUDFORGE_MONITORING_TOKEN_HASH=$(hash_of "$MONITORING_TOKEN")
CLOUDFORGE_PROVISIONING_ENABLED=true
MANAGED_POSTGRES_PASSWORD=$MANAGED_PASSWORD
CLOUDFORGE_PROVISIONER_PASSWORD=$PROVISIONER_PASSWORD
CLOUDFORGE_RELEASE_MANAGED_PORT=$MANAGED_PORT
EOF
umask 022

compose build --build-arg REVISION="$(git rev-parse HEAD 2> /dev/null || echo unknown)" \
    control-plane gateway message-broker > "$WORK_DIR/build.out" 2>&1 \
    || { tail -20 "$WORK_DIR/build.out"; exit 1; }
compose up --detach --wait --wait-timeout 240 > "$WORK_DIR/up.out" 2>&1 \
    || { tail -20 "$WORK_DIR/up.out"; compose logs --tail 40; exit 1; }
for service in postgres managed-postgres "${SERVICES[@]}"; do
    check "$service health" \
        "$(docker inspect --format '{{.State.Health.Status}}' "$(container "$service")")" healthy
done

API="http://127.0.0.1:$SERVER_PORT/api/v1"
BROKER_URL="http://127.0.0.1:$BROKER_PORT/api/v1"

# One request: answer body into a file, status code on standard output,
# token on curl's standard input.
call() {
    local out="$1" token="$2"; shift 2
    curl --silent --max-time 30 --config - --output "$out" --write-out '%{http_code}' "$@" \
        <<< "header = \"Authorization: Bearer $token\"" || true
}

json() {
    python3 -c 'import json, sys; d = json.load(open(sys.argv[1])); print(eval(sys.argv[2], {"d": d}))' "$@"
}

sql() {
    compose exec -T postgres psql -qtA -U cloudforge -d cloudforge -c "$1"
}

new_key() {
    cut -c1-36 /proc/sys/kernel/random/uuid
}

# Starts the same request COUNT times at once; prints the sorted
# status codes as "code xN" and keeps every answer in DIR/N.json.
# A barrier holds every request until all of them are ready, so they
# are released together; the spread of their start times is printed.
race() {
    local dir="$1" count="$2"; shift 2
    rm -rf "$dir"; mkdir -p "$dir"
    local n
    for n in $(seq 1 "$count"); do
        (
            touch "$dir/$n.ready"
            while [[ ! -e "$dir/go" ]]; do sleep 0.01; done
            date +%s%N > "$dir/$n.start"
            "$@" "$dir/$n.json" "$n"; echo
        ) > "$dir/$n.code" &
    done
    until [[ "$(find "$dir" -name '*.ready' | wc -l)" -eq "$count" ]]; do sleep 0.01; done
    touch "$dir/go"
    wait
    echo "Race $(basename "$dir"): $count requests released together, started within $(sort -n "$dir"/*.start \
        | awk 'NR == 1 { first = $1 } { last = $1 } END { printf "%d", (last - first) / 1000000 }') ms" >&3
    cat "$dir"/*.code | sort | uniq -c | awk '{printf "%s%s x%s", (NR > 1 ? " " : ""), $2, $1}'
}

codes_in() {
    cat "$1"/*.json 2> /dev/null | python3 -c 'import json, sys
codes = []
for line in sys.stdin.read().replace("}{", "}\n{").splitlines():
    try:
        codes.append(json.loads(line).get("code") or "-")
    except ValueError:
        pass
print(" ".join(sorted(set(codes))))'
}

# ============================================================
# 2. Agent
# ============================================================

export CLOUDFORGE_URL="http://127.0.0.1:$SERVER_PORT"
export CLOUDFORGE_OPERATOR_TOKEN="$OPERATOR_TOKEN"
export CLOUDFORGE_AGENT_HOME="$WORK_DIR/agent"
export CLOUDFORGE_COMPOSE_PROJECT="$PROJECT"

"$CLI" enroll "$NODE_NAME" > "$WORK_DIR/enroll.out" 2>&1 || cat "$WORK_DIR/enroll.out"
check "Agent enrolled" "$(grep -c "Agent $NODE_NAME enrolled" "$WORK_DIR/enroll.out" || true)" 1

deployment_body() {
    local app="$1" cpu="$2" port="${3:-}"
    printf '{"project":"load","application":"%s","image":"nginx:alpine","cpuMillicores":%s,"memoryMib":16%s}' \
        "$app" "$cpu" "${port:+,\"hostPort\":$port,\"containerPort\":80}"
}

remember_workloads() {
    local file
    for file in "$1"/*.json; do
        json "$file" 'd.get("workloadId") or ""' 2> /dev/null | sed -n 's/^\(.\+\)$/cloudforge-\1/p' \
            >> "$WORK_DIR/workloads" || true
    done
}

operation() {
    call "$WORK_DIR/op.json" "$OPERATOR_TOKEN" "$API/deployments/$1" > /dev/null
    json "$WORK_DIR/op.json" '(d.get("lastOperation") or {}).get("type", "") + " " + (d.get("lastOperation") or {}).get("status", "")' \
        2> /dev/null || true
}

await_operation() {
    local id="$1" expected="$2" value=""
    for _ in $(seq 1 240); do
        value="$(operation "$id")"
        [[ "$value" == "$expected" ]] && break
        sleep 0.5
    done
    echo "$value"
}

stop_deployment() {
    "$CLI" stop "$1" --wait > /dev/null 2>&1 || true
}

# ============================================================
# 3. Reservation races
# ============================================================

CAPACITY="$(sql "SELECT cpu_capacity_millicores FROM nodes WHERE node_name = '$NODE_NAME'")"
HEADROOM=500
AVAILABLE=$((CAPACITY - HEADROOM))
# Between a third and a half of what is free: exactly two fit.
SHARE=$((AVAILABLE * 5 / 12))
echo "Node CPU: $CAPACITY millicores, free for workloads $AVAILABLE, request $SHARE each"

cpu_request() {
    call "$1" "$OPERATOR_TOKEN" -X POST -H 'Content-Type: application/json' \
        -H "Idempotency-Key: $(new_key)" -d "$(deployment_body "cpu-$2" "$SHARE")" "$API/deployments"
}

check "eight deployments racing for CPU for two" "$(race "$WORK_DIR/cpu" 8 cpu_request)" "201 x2 409 x6"
check "refusals of the CPU race" "$(codes_in "$WORK_DIR/cpu" | sed 's/^- //')" NO_SUITABLE_NODE
remember_workloads "$WORK_DIR/cpu"
check "CPU reserved by the race" \
    "$(sql "SELECT count(*) || ' ' || sum(cpu_millicores) FROM resource_reservations r JOIN nodes n ON n.id = r.node_id WHERE n.node_name = '$NODE_NAME' AND r.status = 'ACTIVE'")" \
    "2 $((SHARE * 2))"
check "CPU reserved within the free capacity" "$(( SHARE * 2 <= AVAILABLE ? 1 : 0 ))" 1

for file in "$WORK_DIR"/cpu/*.json; do
    id="$(json "$file" 'd.get("deploymentId") or ""' 2> /dev/null || true)"
    [[ -n "$id" ]] || continue
    check "racing deployment started" "$(await_operation "$id" "WORKLOAD_START SUCCEEDED")" "WORKLOAD_START SUCCEEDED"
    stop_deployment "$id"
done
check "reservations released after the stops" \
    "$(sql "SELECT count(*) FROM resource_reservations WHERE status = 'ACTIVE'")" 0

port_request() {
    call "$1" "$OPERATOR_TOKEN" -X POST -H 'Content-Type: application/json' \
        -H "Idempotency-Key: $(new_key)" -d "$(deployment_body "port-$2" 50 "$RACE_PORT")" "$API/deployments"
}

check "six deployments racing for one host port" "$(race "$WORK_DIR/port" 6 port_request)" "201 x1 409 x5"
remember_workloads "$WORK_DIR/port"
check "reservations of the host port" \
    "$(sql "SELECT count(*) FROM resource_reservations WHERE host_port = $RACE_PORT AND status = 'ACTIVE'")" 1
PORT_ID="$(cat "$WORK_DIR"/port/*.json | python3 -c 'import json, sys
for line in sys.stdin.read().replace("}{", "}\n{").splitlines():
    d = json.loads(line)
    if d.get("deploymentId"):
        print(d["deploymentId"])')"
check "winner of the port race started" "$(await_operation "$PORT_ID" "WORKLOAD_START SUCCEEDED")" "WORKLOAD_START SUCCEEDED"
check "winner answers on the host port" "$(
    for _ in $(seq 1 40); do
        code="$(curl --silent --max-time 2 --output /dev/null --write-out '%{http_code}' "http://127.0.0.1:$RACE_PORT/" || true)"
        [[ "$code" == 200 ]] && break
        sleep 0.25
    done
    echo "$code")" 200
stop_deployment "$PORT_ID"

# ============================================================
# 4. Commands and workloads
# ============================================================

IDEMPOTENCY_KEY="$(new_key)"
same_key_request() {
    call "$1" "$OPERATOR_TOKEN" -X POST -H 'Content-Type: application/json' \
        -H "Idempotency-Key: $IDEMPOTENCY_KEY" -d "$(deployment_body web 100 "$WEB_PORT")" "$API/deployments"
}

SAME_KEY="$(race "$WORK_DIR/same" 8 same_key_request)"
echo "Same key sent 8 times at once: $SAME_KEY"
check "one deployment created for one key sent eight times" \
    "$(sql "SELECT count(*) FROM deployments WHERE idempotency_key = '$IDEMPOTENCY_KEY'")" 1
check "answers to the repeated key" "$(cat "$WORK_DIR"/same/*.code | grep -c '^201$' || true) $(cat "$WORK_DIR"/same/*.code | grep -vc '^20[01]$' || true)" "1 0"
remember_workloads "$WORK_DIR/same"
WEB_ID="$(json "$WORK_DIR/same/1.json" 'd["deploymentId"]')"
check "every answer names the same deployment" \
    "$(for f in "$WORK_DIR"/same/*.json; do json "$f" 'd["deploymentId"]'; done | sort -u | wc -l)" 1
check "deployment of the repeated key started" "$(await_operation "$WEB_ID" "WORKLOAD_START SUCCEEDED")" "WORKLOAD_START SUCCEEDED"

restart_request() {
    call "$1" "$OPERATOR_TOKEN" -X POST -H "Idempotency-Key: $(new_key)" "$API/deployments/$WEB_ID/restart"
}

check "six restarts of one deployment at once" "$(race "$WORK_DIR/restart" 6 restart_request)" "202 x1 409 x5"
check "refusals of the concurrent restarts" "$(codes_in "$WORK_DIR/restart" | tr ' ' '\n' | grep -v '^-$' | sort -u | tr '\n' ' ' | sed 's/ $//')" OPERATION_IN_PROGRESS
check "concurrent restart executed" "$(await_operation "$WEB_ID" "WORKLOAD_RESTART SUCCEEDED")" "WORKLOAD_RESTART SUCCEEDED"
check "restart commands stored" \
    "$(sql "SELECT count(*) FROM commands c JOIN workloads w ON w.id = c.workload_id WHERE w.deployment_id = '$WEB_ID' AND c.command_type = 'WORKLOAD_RESTART'")" 1

stop_request() {
    if (( $2 % 2 )); then
        call "$1" "$OPERATOR_TOKEN" -X POST -H "Idempotency-Key: $(new_key)" "$API/deployments/$WEB_ID/stop"
    else
        call "$1" "$OPERATOR_TOKEN" -X POST -H "Idempotency-Key: $(new_key)" "$API/deployments/$WEB_ID/restart"
    fi
}

STOP_RACE="$(race "$WORK_DIR/stop" 6 stop_request)"
echo "Stops and restarts of one deployment at once: $STOP_RACE"
check "one of the competing stops and restarts accepted" "$(cat "$WORK_DIR"/stop/*.code | grep -c '^202$' || true)" 1
check "the others refused as in progress" "$(codes_in "$WORK_DIR/stop" | tr ' ' '\n' | grep -v '^-$' | sort -u | tr '\n' ' ' | sed 's/ $//')" OPERATION_IN_PROGRESS
check "commands left outstanding after the races" "$(
    for _ in $(seq 1 120); do
        n="$(sql "SELECT count(*) FROM commands WHERE status NOT IN ('SUCCEEDED', 'FAILED', 'EXPIRED', 'CANCELLED')")"
        [[ "$n" == 0 ]] && break
        sleep 0.5
    done
    echo "$n")" 0
check "commands that failed during the races" "$(sql "SELECT count(*) FROM commands WHERE status = 'FAILED'")" 0

# ============================================================
# 5. Broker and managed databases
# ============================================================

check "topic created" "$(call "$WORK_DIR/topic.json" "$BROKER_ADMIN_TOKEN" -X POST -H 'Content-Type: application/json' \
    -d '{"name":"load-orders","partitions":1,"owner":"load-client"}' "$BROKER_URL/topics")" 201

publish_request() {
    local batch="$2" records="" n
    for n in 1 2 3 4 5; do
        records+="${records:+,}{\"eventId\":\"b$batch-r$n\",\"value\":\"$(printf 'b%s-r%s' "$batch" "$n" | base64)\"}"
    done
    call "$1" "$BROKER_CLIENT_TOKEN" -X POST -H 'Content-Type: application/json' \
        -d "{\"partition\":0,\"records\":[$records]}" "$BROKER_URL/topics/load-orders/records"
}

check "20 publishers of five records at once" "$(race "$WORK_DIR/publish" 20 publish_request)" "200 x20"
call "$WORK_DIR/fetch.json" "$BROKER_CLIENT_TOKEN" \
    "$BROKER_URL/topics/load-orders/partitions/0/records?offset=0&maxRecords=1000" > /dev/null
check "records stored, offsets without gaps or repeats" "$(json "$WORK_DIR/fetch.json" \
    '"%d %s %d" % (len(d["records"]), [r["offset"] for r in d["records"]] == list(range(100)), len({r["eventId"] for r in d["records"]}))')" \
    "100 True 100"
check "each batch kept together and in order" "$(json "$WORK_DIR/fetch.json" \
    'all([r["eventId"] for r in d["records"]][i:i + 5] == [d["records"][i]["eventId"].split("-")[0] + "-r" + str(k) for k in range(1, 6)] for i in range(0, 100, 5))')" \
    True

commit_request() {
    call "$1" "$BROKER_CLIENT_TOKEN" -X POST -H 'Content-Type: application/json' \
        -d "{\"topic\":\"load-orders\",\"offsets\":[{\"partition\":0,\"offset\":$(($2 * 10))}]}" \
        "$BROKER_URL/groups/load-readers/offsets"
}

COMMITS="$(race "$WORK_DIR/commit" 10 commit_request)"
echo "Ten commits of different offsets at once: $COMMITS"
check "answers to the concurrent commits" "$(cat "$WORK_DIR"/commit/*.code | grep -vc '^200$\|^409$' || true)" 0
check "refusals of the concurrent commits" "$(codes_in "$WORK_DIR/commit" | tr ' ' '\n' | grep -v '^-$' | sort -u | tr '\n' ' ' | sed 's/ $//' | sed 's/^$/none/')" \
    "$(grep -q 409 "$WORK_DIR"/commit/*.code && echo OFFSET_REGRESSION || echo none)"
call "$WORK_DIR/offsets.json" "$BROKER_CLIENT_TOKEN" "$BROKER_URL/groups/load-readers/offsets?topic=load-orders" > /dev/null
check "committed offset is the highest one" "$(json "$WORK_DIR/offsets.json" '[o["offset"] for o in d["offsets"]]')" "[100]"

database_request() {
    call "$1" "$OPERATOR_TOKEN" -X POST -H 'Content-Type: application/json' -H "Idempotency-Key: $(new_key)" \
        -d "{\"name\":\"db$2\",\"storageBytes\":33554432}" "$API/projects/load/databases"
}

check "eight database requests at once for a limit of five" "$(race "$WORK_DIR/databases" 8 database_request)" "202 x5 409 x3"
check "refusals beyond the database limit" "$(codes_in "$WORK_DIR/databases" | tr ' ' '\n' | grep -v '^-$' | sort -u | tr '\n' ' ' | sed 's/ $//')" DATABASE_LIMIT_REACHED
check "databases stored for the project" \
    "$(sql "SELECT count(*) FROM managed_databases WHERE project_id = (SELECT id FROM projects WHERE name = 'load')")" 5

token_request() {
    call "$1" "$OPERATOR_TOKEN" -X POST -H 'Content-Type: application/json' -d '{"lifetimeDays":1}' \
        "$API/projects/tokens-race/tokens"
}

check "twelve project token requests at once for a limit of ten" "$(race "$WORK_DIR/tokens" 12 token_request)" "201 x10 409 x2"
check "refusals beyond the token limit" "$(codes_in "$WORK_DIR/tokens" | tr ' ' '\n' | grep -v '^-$' | sort -u | tr '\n' ' ' | sed 's/ $//')" TOKEN_LIMIT_REACHED

# ============================================================
# 6. Security boundaries
# ============================================================

status_of() {
    curl --silent --max-time 10 --output "$WORK_DIR/sec.json" --write-out '%{http_code}' "$@" || true
}

check "deployment without a token" "$(status_of -X POST -H 'Content-Type: application/json' \
    -H "Idempotency-Key: $(new_key)" -d "$(deployment_body nope 50)" "$API/deployments")" 401
WRONG="$(secret)"
check "deployment with a wrong token" "$(call "$WORK_DIR/sec.json" "$WRONG" "$API/deployments/$WEB_ID")" 401
check "deployment with the gateway token" "$(call "$WORK_DIR/sec.json" "$GATEWAY_TOKEN" "$API/deployments/$WEB_ID")" 401
check "deployment with the monitoring token" "$(call "$WORK_DIR/sec.json" "$MONITORING_TOKEN" "$API/deployments/$WEB_ID")" 401
check "routes with the operator token" "$(call "$WORK_DIR/sec.json" "$OPERATOR_TOKEN" "$API/gateway/routes")" 401
check "routes without a token" "$(status_of "$API/gateway/routes")" 401
check "audit without a token" "$(status_of "$API/audit/events?project=load")" 401
check "metrics without a token" "$(status_of "$API/monitoring/metrics")" 401
NODE_ID="$(sql "SELECT id FROM nodes WHERE node_name = '$NODE_NAME'")"
HEARTBEAT='{"registrationEpoch":1,"sequence":1,"cpuUsagePercent":1.0,"memoryUsedMib":1,"runningWorkloads":0}'
check "Agent heartbeat with the operator token" "$(call "$WORK_DIR/sec.json" "$OPERATOR_TOKEN" -X POST \
    -H 'Content-Type: application/json' -d "$HEARTBEAT" "$API/agents/$NODE_ID/heartbeat")" 401
check "Agent heartbeat without a token" "$(status_of -X POST -H 'Content-Type: application/json' \
    -d "$HEARTBEAT" "$API/agents/$NODE_ID/heartbeat")" 401
check "registration without an enrollment token" "$(status_of -X POST -H 'Content-Type: application/json' \
    -d '{}' "$API/agents/register")" 400
check "error answers without stack traces" \
    "$(grep -c 'Exception\|at com\.\|at org\.' "$WORK_DIR/sec.json" || true)" 0

call "$WORK_DIR/alpha-token.json" "$OPERATOR_TOKEN" -X POST -H 'Content-Type: application/json' \
    -d '{"lifetimeDays":1}' "$API/projects/alpha/tokens" > /dev/null
ALPHA_TOKEN="$(json "$WORK_DIR/alpha-token.json" 'd["token"]')"
ALPHA_TOKEN_ID="$(json "$WORK_DIR/alpha-token.json" 'd["tokenId"]')"
rm -f "$WORK_DIR/alpha-token.json"
call "$WORK_DIR/sec.json" "$OPERATOR_TOKEN" -X POST -H 'Content-Type: application/json' \
    -d '{"lifetimeDays":1}' "$API/projects/beta/tokens" > /dev/null
rm -f "$WORK_DIR/sec.json"
check "project token on its own project" "$(call "$WORK_DIR/sec.json" "$ALPHA_TOKEN" "$API/projects/alpha/databases")" 200
check "project token on another project" "$(call "$WORK_DIR/sec.json" "$ALPHA_TOKEN" "$API/projects/beta/databases")" 403
check "project token on its project tokens" "$(call "$WORK_DIR/sec.json" "$ALPHA_TOKEN" "$API/projects/alpha/tokens")" 401
check "project token on deployments" "$(call "$WORK_DIR/sec.json" "$ALPHA_TOKEN" "$API/deployments/$WEB_ID")" 401
check "project token revoked" "$(call "$WORK_DIR/sec.json" "$OPERATOR_TOKEN" -X DELETE \
    "$API/projects/alpha/tokens/$ALPHA_TOKEN_ID")" 204
check "revoked project token refused" "$(call "$WORK_DIR/sec.json" "$ALPHA_TOKEN" "$API/projects/alpha/databases")" 401
# Lifetimes are whole days, so the token is moved into the past in
# the database instead of waiting for it to expire.
call "$WORK_DIR/expiring.json" "$OPERATOR_TOKEN" -X POST -H 'Content-Type: application/json' \
    -d '{"lifetimeDays":1}' "$API/projects/alpha/tokens" > /dev/null
EXPIRING_TOKEN="$(json "$WORK_DIR/expiring.json" 'd["token"]')"
EXPIRING_TOKEN_ID="$(json "$WORK_DIR/expiring.json" 'd["tokenId"]')"
rm -f "$WORK_DIR/expiring.json"
check "project token before it expires" "$(call "$WORK_DIR/sec.json" "$EXPIRING_TOKEN" "$API/projects/alpha/databases")" 200
check "project token moved past its expiry" "$(sql "WITH moved AS (UPDATE project_access_tokens
    SET created_at = now() - interval '2 days', expires_at = now() - interval '1 day'
    WHERE id = '$EXPIRING_TOKEN_ID' RETURNING 1) SELECT count(*) FROM moved")" 1
check "expired project token refused" "$(call "$WORK_DIR/sec.json" "$EXPIRING_TOKEN" "$API/projects/alpha/databases")" 401

deploy_status() {
    call "$WORK_DIR/sec.json" "$OPERATOR_TOKEN" -X POST -H 'Content-Type: application/json' \
        -H "Idempotency-Key: $(new_key)" -d "$1" "$API/deployments"
    printf ' %s' "$(json "$WORK_DIR/sec.json" 'd.get("code")' 2> /dev/null || echo -)"
}

check "privileged container requested" \
    "$(deploy_status '{"project":"load","application":"p","image":"nginx:alpine","cpuMillicores":50,"memoryMib":16,"privileged":true}')" \
    "400 INVALID_REQUEST"
check "environment variables requested" \
    "$(deploy_status '{"project":"load","application":"p","image":"nginx:alpine","cpuMillicores":50,"memoryMib":16,"env":{"A":"1"}}')" \
    "400 INVALID_REQUEST"
check "image with a URL scheme" \
    "$(deploy_status '{"project":"load","application":"p","image":"https://example.com/x:1","cpuMillicores":50,"memoryMib":16}')" \
    "400 VALIDATION_FAILED"
check "image with credentials for its registry" \
    "$(deploy_status '{"project":"load","application":"p","image":"user:secret@registry.example.com/x:1","cpuMillicores":50,"memoryMib":16}')" \
    "400 VALIDATION_FAILED"
check "project name with SQL" \
    "$(deploy_status "{\"project\":\"x'; DROP TABLE nodes; --\",\"application\":\"p\",\"image\":\"nginx:alpine\",\"cpuMillicores\":50,\"memoryMib\":16}")" \
    "400 VALIDATION_FAILED"
check "malformed JSON" "$(deploy_status '{"project":')" "400 INVALID_REQUEST"
check "deployment without an Idempotency-Key" "$(call "$WORK_DIR/sec.json" "$OPERATOR_TOKEN" -X POST \
    -H 'Content-Type: application/json' -d "$(deployment_body nokey 50)" "$API/deployments") $(json "$WORK_DIR/sec.json" 'd.get("code")')" \
    "400 INVALID_REQUEST"
check "Idempotency-Key that is not a UUID" "$(call "$WORK_DIR/sec.json" "$OPERATOR_TOKEN" -X POST \
    -H 'Content-Type: application/json' -H 'Idempotency-Key: ../../etc/passwd' -d "$(deployment_body badkey 50)" \
    "$API/deployments") $(json "$WORK_DIR/sec.json" 'd.get("code")')" "400 INVALID_REQUEST"
check "deployment sent as plain text" "$(call "$WORK_DIR/sec.json" "$OPERATOR_TOKEN" -X POST \
    -H 'Content-Type: text/plain' -H "Idempotency-Key: $(new_key)" -d "$(deployment_body text 50)" \
    "$API/deployments") $(json "$WORK_DIR/sec.json" 'd.get("code")')" "415 UNSUPPORTED_MEDIA_TYPE"
check "Basic credentials instead of a bearer token" "$(status_of -D "$WORK_DIR/headers.txt" \
    -H "Authorization: Basic $(secret)" "$API/deployments/$WEB_ID") $(grep -ci '^www-authenticate: bearer' "$WORK_DIR/headers.txt" || true)" \
    "401 1"
call "$WORK_DIR/sec.json" "$OPERATOR_TOKEN" -D "$WORK_DIR/headers.txt" "$API/deployments/$WEB_ID" > /dev/null
check "deployment answer not cached" "$(grep -ci '^cache-control: no-store' "$WORK_DIR/headers.txt" || true)" 1
check "nodes table after the SQL attempt" "$(sql "SELECT count(*) FROM nodes WHERE node_name = '$NODE_NAME'")" 1
head -c 2000000 /dev/zero | tr '\0' 'a' > "$WORK_DIR/large.txt"
check "oversized deployment request" "$(call "$WORK_DIR/sec.json" "$OPERATOR_TOKEN" -X POST \
    -H 'Content-Type: application/json' -H "Idempotency-Key: $(new_key)" --data-binary "@$WORK_DIR/large.txt" \
    "$API/deployments" | grep -c '^4' || true)" 1

# Running again whichever of the competing stop and restart won
check "web deployment running for the gateway" "$("$CLI" restart "$WEB_ID" --wait 2>&1 | grep -c 'SUCCEEDED' || true)" 1
GATEWAY_URL="http://127.0.0.1:$GATEWAY_PORT/apps/load/web"
for _ in $(seq 1 120); do
    [[ "$(status_of "$GATEWAY_URL/")" == 200 ]] && break
    sleep 0.5
done
check "gateway forwards to the route" "$(status_of "$GATEWAY_URL/")" 200
# The code tells the gateway's refusal from one by the backend, which
# answers such paths with 400 as well.
gateway_code() {
    printf '%s %s' "$(status_of "$@")" "$(json "$WORK_DIR/sec.json" 'd.get("code")' 2> /dev/null || echo -)"
}
check "gateway path leaving the route" "$(gateway_code --path-as-is "$GATEWAY_URL/../../../gateway/metrics")" "400 INVALID_REQUEST"
check "gateway encoded path leaving the route" "$(gateway_code --path-as-is "$GATEWAY_URL/%2e%2e/%2e%2e/x")" "400 INVALID_REQUEST"
check "gateway metrics without the token through a dot path" \
    "$(status_of --path-as-is "http://127.0.0.1:$GATEWAY_PORT/apps/load/web/../../../gateway/metrics" | grep -c '^200$' || true)" 0
check "gateway body over its limit" "$(status_of -X POST --data-binary "@$WORK_DIR/large.txt" "$GATEWAY_URL/")" 413
check "gateway unknown route" "$(status_of "http://127.0.0.1:$GATEWAY_PORT/apps/load/nothing/")" 404
check "gateway request naming another destination" \
    "$(gateway_code --request-target 'http://169.254.169.254/latest/meta-data/' "http://127.0.0.1:$GATEWAY_PORT/")" "400 INVALID_REQUEST"
# Each request claims another client address; without a trusted
# proxy the gateway charges the connection's address all the same.
for n in $(seq 1 300); do
    [[ "$n" -gt 1 ]] && echo next
    printf 'url = "%s/"\noutput = "/dev/null"\nmax-time = 30\nwrite-out = "%%{http_code}\\n"\nheader = "X-Forwarded-For: 10.%d.%d.1"\n' \
        "$GATEWAY_URL" $((n / 200)) $((n % 200))
done > "$WORK_DIR/spoofed.cfg"
curl --silent --parallel --parallel-max 20 --config "$WORK_DIR/spoofed.cfg" > "$WORK_DIR/spoofed.txt" || true
check "rate limit applied despite other X-Forwarded-For addresses" \
    "$(grep -c '^429$' "$WORK_DIR/spoofed.txt" | awk '{ print ($1 > 0 ? "limited" : "not limited") }')" limited
echo "Spoofed burst: $(grep -c '^200$' "$WORK_DIR/spoofed.txt" || true) answered 200, $(grep -c '^429$' "$WORK_DIR/spoofed.txt" || true) answered 429"
# The bucket refills at 50 requests a second before the steady traffic.
sleep 3
check "broker topic creation by a client" "$(call "$WORK_DIR/sec.json" "$BROKER_CLIENT_TOKEN" -X POST \
    -H 'Content-Type: application/json' -d '{"name":"stolen","partitions":1,"owner":"load-client"}' "$BROKER_URL/topics")" 403
# Another client's topic is answered like a missing one.
check "broker records of another client" "$(call "$WORK_DIR/sec.json" "$OTHER_CLIENT_TOKEN" \
    "$BROKER_URL/topics/load-orders/partitions/0/records?offset=0") $(json "$WORK_DIR/sec.json" 'd.get("code")')" \
    "404 TOPIC_NOT_FOUND"
check "broker without a token" "$(status_of "$BROKER_URL/topics")" 401
check "broker metrics with a client token" "$(call "$WORK_DIR/sec.json" "$BROKER_CLIENT_TOKEN" \
    "http://127.0.0.1:$BROKER_PORT/broker/metrics")" 401
check "Control Plane database refuses a wrong password" "$(compose exec -T -e PGPASSWORD=wrong postgres \
    psql -h "$(docker inspect --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$(container postgres)")" \
    -U cloudforge -d cloudforge -qtAc 'SELECT 1' > /dev/null 2>&1 && echo accepted || echo refused)" refused

# ============================================================
# 7. Stability under steady traffic
# ============================================================

memory_of() {
    docker stats --no-stream --format '{{.MemUsage}}' "$(container "$1")" | cut -d/ -f1 | tr -d ' '
}

declare -A MEMORY_BEFORE
for service in "${SERVICES[@]}"; do MEMORY_BEFORE[$service]="$(memory_of "$service")"; done

SOAK_ARGS=()
for n in $(seq 1 $((SOAK_SECONDS * 20))); do SOAK_ARGS+=(--output /dev/null "$GATEWAY_URL/?soak=$n"); done
STARTED=$SECONDS
curl --silent --max-time $((SOAK_SECONDS + 120)) --rate 20/s --write-out '%{http_code}\n' "${SOAK_ARGS[@]}" \
    > "$WORK_DIR/soak.out" &
SOAK_PID=$!
PUBLISHED=0
PUBLISH_ERRORS=0
while kill -0 "$SOAK_PID" 2> /dev/null; do
    code="$(call "$WORK_DIR/soak-publish.json" "$BROKER_CLIENT_TOKEN" -X POST -H 'Content-Type: application/json' \
        -d "{\"partition\":0,\"records\":[{\"eventId\":\"soak-$PUBLISHED\",\"value\":\"c29haw==\"}]}" \
        "$BROKER_URL/topics/load-orders/records")"
    if [[ "$code" == 200 ]]; then PUBLISHED=$((PUBLISHED + 1)); else PUBLISH_ERRORS=$((PUBLISH_ERRORS + 1)); fi
    sleep 1
done
wait "$SOAK_PID" || true
echo "Steady traffic: $(wc -l < "$WORK_DIR/soak.out") gateway requests and $PUBLISHED broker publishes in $((SECONDS - STARTED)) s"
check "gateway requests answered 200 during the steady traffic" \
    "$(grep -c '^200$' "$WORK_DIR/soak.out" || true)" $((SOAK_SECONDS * 20))
check "broker publishes refused during the steady traffic" "$PUBLISH_ERRORS" 0
call "$WORK_DIR/fetch2.json" "$BROKER_CLIENT_TOKEN" \
    "$BROKER_URL/topics/load-orders/partitions/0/records?offset=100&maxRecords=1000" > /dev/null
check "published records stored" "$(json "$WORK_DIR/fetch2.json" 'len(d["records"])')" "$PUBLISHED"
for service in "${SERVICES[@]}"; do
    echo "Memory of $service: ${MEMORY_BEFORE[$service]} before, $(memory_of "$service") after"
    check "$service restarts" "$(docker inspect --format '{{.RestartCount}} {{.State.Status}}' "$(container "$service")")" "0 running"
    check "$service fatal errors in its log" \
        "$(docker logs "$(container "$service")" 2>&1 | grep -c 'OutOfMemoryError\|Exception in thread' || true)" 0
done
check "Agent still running" "$(kill -0 "$(cat "$WORK_DIR/agent/agent.pid")" 2> /dev/null && echo yes || echo no)" yes
check "node ready after the traffic" "$(sql "SELECT status FROM nodes WHERE node_name = '$NODE_NAME'")" READY

check "secrets in the service and Agent logs" \
    "$({ for s in postgres managed-postgres "${SERVICES[@]}"; do docker logs "$(container "$s")" 2>&1; done
         cat "$WORK_DIR/agent/agent.log"; } \
        | grep -c -e "$OPERATOR_TOKEN" -e "$GATEWAY_TOKEN" -e "$BROKER_ADMIN_TOKEN" -e "$BROKER_CLIENT_TOKEN" \
            -e "$OTHER_CLIENT_TOKEN" -e "$MONITORING_TOKEN" -e "$DATABASE_PASSWORD" -e "$MANAGED_PASSWORD" \
            -e "$PROVISIONER_PASSWORD" -e "$ALPHA_TOKEN" -e "$EXPIRING_TOKEN" || true)" 0

# ============================================================
# 8. Cleanup
# ============================================================

stop_deployment "$WEB_ID"

trap - EXIT
finish

check "project containers left" "$(docker ps --all --quiet --filter "label=com.docker.compose.project=$PROJECT" | wc -l)" 0
check "project volumes left" "$(docker volume ls --quiet | grep -c "^${PROJECT}_" || true)" 0
check "other containers unchanged" \
    "$(comm -3 <(sed '/^$/d' <<< "$CONTAINERS_BEFORE") <(docker ps --all --quiet --no-trunc | sort) | wc -l)" 0
check "other volumes unchanged" \
    "$(comm -3 <(sed '/^$/d' <<< "$VOLUMES_BEFORE") <(docker volume ls --quiet | sort) | wc -l)" 0

echo "concurrency, security and stability checks: $PASSED passed, $FAILED failed"

if (( FAILED > 0 )); then
    echo "CONCURRENCY AND SECURITY VERIFICATION FAILED"
    exit 1
fi

echo "============================================================"
echo "CONCURRENCY AND SECURITY VERIFICATION PASSED"
echo "============================================================"
