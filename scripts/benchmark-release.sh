#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge release benchmark
#
# Starts infrastructure/release/compose.yml with the profile managed
# under its own project name, ports and volumes, enrolls a Node Agent
# on the host and measures, after a warmup:
# - deployment start, stop and restart: the time the client waits and,
#   from PostgreSQL, the time a command waits for its claim and the
#   time the Agent takes to execute it;
# - Control Plane reads of a deployment, one at a time and with 1, 4
#   and 16 requests in parallel for the throughput;
# - requests through the gateway and directly to the workload, at a
#   fixed rate below the client limit of the gateway;
# - broker publish, fetch and commit of single records;
# - managed database provisioning and credential issue;
# - the time to scrape the three metrics endpoints and the gateway
#   requests again while they are scraped;
# - CPU and memory of every container and of the Agent: idle, during
#   the parallel reads and during the gateway requests.
# Every measure prints its sample count, the 50th, 95th and 99th
# percentile (nearest rank), the maximum and its errors; any error
# fails the benchmark. There is no time limit: the numbers are
# evidence of one machine, not a target.
#
# Prerequisites:
# - ./mvnw -B clean package -DskipTests (or verify) has been run.
# - Docker Engine with Compose v2 on Linux; nginx:alpine available.
#
# Optional environment:
#   BENCHMARK_DEPLOYMENTS   start and stop cycles, default 30
#   BENCHMARK_REQUESTS      gateway and direct requests, default 1000
#   BENCHMARK_RATE          requests a second, default 40
#   BENCHMARK_RECORDS       broker publishes and fetches, default 500
#   BENCHMARK_DATABASES     managed databases, default 3
#   BENCHMARK_READS         reads for each throughput level, default 6000
#
# The benchmark removes only its own project: containers, volumes,
# the network, the images it built and its workloads.
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

COMPOSE_FILE="$ROOT_DIR/infrastructure/release/compose.yml"
CLI="$ROOT_DIR/scripts/cloudforge.sh"
PROJECT="cloudforge-release-bench"
IMAGE_PREFIX="cloudforge-release-bench/cloudforge"
IMAGE_VERSION="bench"
SERVER_PORT="${BENCHMARK_SERVER_PORT:-18580}"
GATEWAY_PORT="${BENCHMARK_GATEWAY_PORT:-18590}"
BROKER_PORT="${BENCHMARK_BROKER_PORT:-18591}"
DATABASE_PORT="${BENCHMARK_DATABASE_PORT:-15441}"
MANAGED_PORT="${BENCHMARK_MANAGED_PORT:-15442}"
WEB_PORT="${BENCHMARK_WEB_PORT:-18592}"
DEPLOYMENTS="${BENCHMARK_DEPLOYMENTS:-30}"
REQUESTS="${BENCHMARK_REQUESTS:-1000}"
RATE="${BENCHMARK_RATE:-40}"
RECORDS="${BENCHMARK_RECORDS:-500}"
DATABASES="${BENCHMARK_DATABASES:-3}"
READS="${BENCHMARK_READS:-6000}"
NODE_NAME="release-bench-$(cut -c1-8 /proc/sys/kernel/random/uuid)"
SERVICES=(control-plane gateway message-broker)

for tool in java curl docker python3 openssl sha256sum; do
    command -v "$tool" > /dev/null || { echo "ERROR: $tool is required."; exit 1; }
done

for module in "${SERVICES[@]}" node-agent; do
    compgen -G "$ROOT_DIR/$module/target/$module-*.jar" > /dev/null || {
        echo "ERROR: $module jar missing; run ./mvnw -B clean package -DskipTests first."
        exit 1
    }
done

echo "============================================================"
echo "CLOUDFORGE RELEASE BENCHMARK"
echo "============================================================"
REVISION="${BENCHMARK_REVISION:-$(git rev-parse HEAD 2> /dev/null || echo unknown)}"
echo "Commit: $REVISION"
echo "Kernel: $(uname -sr)"
echo "Processors: $(nproc)"
echo "Memory: $(awk '/MemTotal/ {printf "%d MiB", $2 / 1024}' /proc/meminfo)"
echo "Java: $(java -version 2>&1 | head -1)"
docker version --format 'Docker Engine: {{.Server.Version}}'
echo "Compose: $(docker compose version --short)"
echo "Workload: $DEPLOYMENTS start and stop cycles after 3 warmups, $DEPLOYMENTS restarts and 6 Agent restarts with the first 3 and the first 1 as warmups, $READS reads for each of 1, 4 and 16 parallel after 200 warmups, $REQUESTS requests at $RATE a second, $RECORDS broker records, $DATABASES databases"

WORK_DIR="$(mktemp -d -t cloudforge-benchmark-release-XXXXXX)"
chmod 700 "$WORK_DIR"
ENV_FILE="$WORK_DIR/release.env"
SAMPLES="$WORK_DIR/samples"
mkdir "$SAMPLES"
CONTAINERS_BEFORE="$(docker ps --all --quiet --no-trunc | sort)"
VOLUMES_BEFORE="$(docker volume ls --quiet | sort)"
ERRORS=0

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
MONITORING_TOKEN="$(secret)"

umask 077
cat > "$ENV_FILE" << EOF
CLOUDFORGE_IMAGE_PREFIX=$IMAGE_PREFIX
CLOUDFORGE_VERSION=$IMAGE_VERSION
POSTGRES_PASSWORD=$(secret)
CLOUDFORGE_RELEASE_DB_PORT=$DATABASE_PORT
CLOUDFORGE_SERVER_PORT=$SERVER_PORT
CLOUDFORGE_OPERATOR_TOKEN_HASH=$(hash_of "$OPERATOR_TOKEN")
CLOUDFORGE_GATEWAY_TOKEN_HASH=$(hash_of "$GATEWAY_TOKEN")
CLOUDFORGE_GATEWAY_PORT=$GATEWAY_PORT
CLOUDFORGE_GATEWAY_TOKEN=$GATEWAY_TOKEN
CLOUDFORGE_BROKER_PORT=$BROKER_PORT
CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH=$(hash_of "$BROKER_ADMIN_TOKEN")
CLOUDFORGE_BROKER_CLIENTS=bench-client=$(hash_of "$BROKER_CLIENT_TOKEN")
CLOUDFORGE_PROVISIONING_ENABLED=true
CLOUDFORGE_MONITORING_TOKEN_HASH=$(hash_of "$MONITORING_TOKEN")
MANAGED_POSTGRES_PASSWORD=$(secret)
CLOUDFORGE_PROVISIONER_PASSWORD=$(secret)
CLOUDFORGE_RELEASE_MANAGED_PORT=$MANAGED_PORT
EOF
umask 022

compose build --build-arg REVISION="$REVISION" \
    control-plane gateway message-broker > "$WORK_DIR/build.out" 2>&1 \
    || { tail -20 "$WORK_DIR/build.out"; exit 1; }
compose up --detach --wait --wait-timeout 240 > "$WORK_DIR/up.out" 2>&1 \
    || { tail -20 "$WORK_DIR/up.out"; exit 1; }

API="http://127.0.0.1:$SERVER_PORT/api/v1"
BROKER_URL="http://127.0.0.1:$BROKER_PORT/api/v1"

call() {
    local out="$1" token="$2"; shift 2
    curl --silent --max-time 30 --config - --output "$out" --write-out '%{http_code}' "$@" \
        <<< "header = \"Authorization: Bearer $token\"" || true
}

json() {
    python3 -c 'import json, sys; d = json.load(open(sys.argv[1])); print(eval(sys.argv[2], {}, {"d": d}))' "$@"
}

sql() {
    compose exec -T postgres psql -qtA -U cloudforge -d cloudforge -c "$1"
}

new_key() {
    cut -c1-36 /proc/sys/kernel/random/uuid
}

now_ms() {
    date +%s%3N
}

error() {
    ERRORS=$((ERRORS + 1))
    echo "ERROR: $*"
}

# Prints one result line from a file of millisecond samples
report() {
    local name="$1" file="$2" errors="${3:-0}"
    python3 - "$name" "$file" "$errors" << 'PY'
import math, sys
name, path, errors = sys.argv[1], sys.argv[2], sys.argv[3]
values = sorted(float(line) for line in open(path) if line.strip())
def rank(p):
    return values[max(0, math.ceil(p / 100 * len(values)) - 1)]
fmt = lambda v: f"{v:.1f}"
print(f"BENCH {name}: n={len(values)} p50={fmt(rank(50))} p95={fmt(rank(95))} "
      f"p99={fmt(rank(99))} max={fmt(values[-1])} ms errors={errors}")
PY
}

# Samples CPU and memory of the project containers and the Agent into
# $WORK_DIR/resources-<phase> until stopped with stop_sampling
start_sampling() {
    local phase="$1"
    (
        while true; do
            docker stats --no-stream --format '{{.Name}} {{.CPUPerc}} {{.MemUsage}}' \
                $(compose ps --quiet) 2> /dev/null || true
            ps -o rss= -p "$(cat "$CLOUDFORGE_AGENT_HOME/agent.pid")" 2> /dev/null \
                | awk '{printf "node-agent - %.1fMiB / -\n", $1 / 1024}' || true
        done >> "$WORK_DIR/resources-$phase"
    ) &
    SAMPLER=$!
    AGENT_TICKS="$(agent_ticks)"
    SAMPLING_STARTED="$(now_ms)"
}

# CPU time of the Agent in clock ticks
agent_ticks() {
    awk '{print $14 + $15}' "/proc/$(cat "$CLOUDFORGE_AGENT_HOME/agent.pid")/stat"
}

stop_sampling() {
    kill "$SAMPLER" 2> /dev/null || true
    wait "$SAMPLER" 2> /dev/null || true
    AGENT_CPU="$(python3 -c "print(f'{($(agent_ticks) - $AGENT_TICKS) / $(getconf CLK_TCK) * 100000 / ($(now_ms) - $SAMPLING_STARTED):.1f}')")"
}

# Prints the samples and the highest CPU and memory of each process
resources() {
    local phase="$1"
    touch "$WORK_DIR/resources-$phase"
    python3 - "$phase" "$WORK_DIR/resources-$phase" "$PROJECT-" "$AGENT_CPU" << 'PY' || ERRORS=$((ERRORS + 1))
import re, sys
phase, path, prefix, agent_cpu = sys.argv[1:]
units = {"B": 1 / 2**20, "KiB": 1 / 1024, "kB": 1 / 1024, "MiB": 1, "MB": 1, "GiB": 1024, "GB": 1024}
seen, cpus = {}, {}
for line in open(path):
    parts = line.split()
    if len(parts) < 3 or not (parts[1].endswith("%") or parts[1] == "-"):
        continue
    match = re.match(r"([0-9.]+)([A-Za-z]+)", parts[2])
    if not match:
        continue
    name = parts[0].removeprefix(prefix).removesuffix("-1")
    cpu = float(parts[1][:-1]) if parts[1] != "-" else 0.0
    mem = float(match.group(1)) * units.get(match.group(2), 1)
    cpus.setdefault(name, []).append(cpu)
    count, top_cpu, top_mem = seen.get(name, (0, 0.0, 0.0))
    seen[name] = (count + 1, max(top_cpu, cpu), max(top_mem, mem))
if not seen:
    print(f"ERROR: no resource samples during {phase}")
    sys.exit(1)
for name, (count, cpu, mem) in sorted(seen.items()):
    middle = sorted(cpus[name])[(len(cpus[name]) - 1) // 2]
    cpu_text = f"cpu_average={agent_cpu}%" if name == "node-agent" else f"cpu_median={middle:.1f}% cpu_max={cpu:.1f}%"
    print(f"RESOURCE {phase} {name}: samples={count} {cpu_text} memory_max={mem:.1f} MiB")
PY
}

export CLOUDFORGE_URL="http://127.0.0.1:$SERVER_PORT"
export CLOUDFORGE_OPERATOR_TOKEN="$OPERATOR_TOKEN"
export CLOUDFORGE_AGENT_HOME="$WORK_DIR/agent"
export CLOUDFORGE_COMPOSE_PROJECT="$PROJECT"

"$CLI" enroll "$NODE_NAME" > "$WORK_DIR/enroll.out" 2>&1 || { cat "$WORK_DIR/enroll.out"; exit 1; }
docker image inspect nginx:alpine > /dev/null 2>&1 || docker pull -q nginx:alpine > /dev/null

operation() {
    call "$WORK_DIR/op.json" "$OPERATOR_TOKEN" "$API/deployments/$1" > /dev/null
    json "$WORK_DIR/op.json" '(d.get("lastOperation") or {}).get("type", "") + " " + (d.get("lastOperation") or {}).get("status", "")' \
        2> /dev/null || true
}

# Waits for the operation with 20 ms polls; prints the client wait in ms
await_operation() {
    local id="$1" expected="$2" started="$3" value=""
    for _ in $(seq 1 3000); do
        value="$(operation "$id")"
        [[ "$value" == "$expected" ]] && { echo $(( $(now_ms) - started )); return 0; }
        [[ "$value" == *FAILED ]] && break
        sleep 0.02
    done
    return 1
}

deploy() {
    local app="$1" port="${2:-}"
    call "$WORK_DIR/deploy.json" "$OPERATOR_TOKEN" -X POST -H 'Content-Type: application/json' \
        -H "Idempotency-Key: $(new_key)" \
        -d "{\"project\":\"bench\",\"application\":\"$app\",\"image\":\"nginx:alpine\",\"cpuMillicores\":100,\"memoryMib\":32${port:+,\"hostPort\":$port,\"containerPort\":80}}" \
        "$API/deployments"
}

# ============================================================
# 1. Deployment start, stop and restart
# ============================================================

cycle() {
    local app="$1" record="$2" started code id wait
    started="$(now_ms)"
    code="$(deploy "$app")"
    [[ "$code" == 201 ]] || { error "deployment answered $code"; return; }
    id="$(json "$WORK_DIR/deploy.json" 'd["deploymentId"]')"
    json "$WORK_DIR/deploy.json" 'd["workloadId"]' >> "$WORK_DIR/workloads"
    if wait="$(await_operation "$id" "WORKLOAD_START SUCCEEDED" "$started")"; then
        [[ "$record" == yes ]] && echo "$wait" >> "$SAMPLES/start"
    else
        error "start of $id did not succeed"; return
    fi
    started="$(now_ms)"
    code="$(call "$WORK_DIR/stop.json" "$OPERATOR_TOKEN" -X POST -H "Idempotency-Key: $(new_key)" "$API/deployments/$id/stop")"
    [[ "$code" == 202 ]] || { error "stop answered $code"; return; }
    if wait="$(await_operation "$id" "WORKLOAD_STOP SUCCEEDED" "$started")"; then
        [[ "$record" == yes ]] && echo "$wait" >> "$SAMPLES/stop"
    else
        error "stop of $id did not succeed"
    fi
    [[ "$record" == yes ]] && echo "$id" >> "$WORK_DIR/measured"
    return 0
}

for n in 1 2 3; do cycle "warmup-$n" no; done
for n in $(seq 1 "$DEPLOYMENTS"); do cycle "cycle-$n" yes; done
report "deployment start, client wait" "$SAMPLES/start"
report "deployment stop, client wait" "$SAMPLES/stop"

IDS="$(sed "s/.*/'&'/" "$WORK_DIR/measured" | paste -sd,)"
for type in WORKLOAD_START WORKLOAD_STOP; do
    sql "SELECT 1000 * EXTRACT(EPOCH FROM a.claimed_at - c.created_at) FROM commands c
         JOIN command_attempts a ON a.command_id = c.id
         JOIN workloads w ON w.id = c.workload_id
         WHERE w.deployment_id IN ($IDS) AND c.command_type = '$type'" > "$SAMPLES/claim-$type"
    sql "SELECT 1000 * EXTRACT(EPOCH FROM a.finished_at - a.claimed_at) FROM commands c
         JOIN command_attempts a ON a.command_id = c.id
         JOIN workloads w ON w.id = c.workload_id
         WHERE w.deployment_id IN ($IDS) AND c.command_type = '$type'" > "$SAMPLES/run-$type"
    report "$type, stored until claimed" "$SAMPLES/claim-$type"
    report "$type, claimed until the result" "$SAMPLES/run-$type"
done
check_attempts="$(sql "SELECT count(*) FROM command_attempts a JOIN commands c ON c.id = a.command_id
    JOIN workloads w ON w.id = c.workload_id WHERE w.deployment_id IN ($IDS)")"
[[ "$check_attempts" == $((DEPLOYMENTS * 2)) ]] || error "$check_attempts attempts for $((DEPLOYMENTS * 2)) commands"

code="$(deploy web "$WEB_PORT")"
[[ "$code" == 201 ]] || error "web deployment answered $code"
WEB_ID="$(json "$WORK_DIR/deploy.json" 'd["deploymentId"]')"
json "$WORK_DIR/deploy.json" 'd["workloadId"]' >> "$WORK_DIR/workloads"
await_operation "$WEB_ID" "WORKLOAD_START SUCCEEDED" "$(now_ms)" > /dev/null || error "web deployment did not start"
for n in $(seq 1 "$DEPLOYMENTS"); do
    started="$(now_ms)"
    code="$(call "$WORK_DIR/restart.json" "$OPERATOR_TOKEN" -X POST -H "Idempotency-Key: $(new_key)" "$API/deployments/$WEB_ID/restart")"
    [[ "$code" == 202 ]] || { error "restart answered $code"; continue; }
    wait="$(await_operation "$WEB_ID" "WORKLOAD_RESTART SUCCEEDED" "$started")" || { error "restart did not succeed"; continue; }
    (( n > 3 )) && echo "$wait" >> "$SAMPLES/restart"
done
report "deployment restart, client wait" "$SAMPLES/restart"

# ============================================================
# 1b. Agent restart and reconciliation
# ============================================================

# The Agent is killed and started again with its stored identity
# while the web workload runs; measured from the start of the Agent
# until the Control Plane accepted its inventory without reconciliation.
AGENT_JAR="$(compgen -G "$ROOT_DIR/node-agent/target/node-agent-*.jar" | grep -v original | head -1)"
reconciled() {
    grep -c 'Workload inventory accepted.*reconciliationRequired=false' "$CLOUDFORGE_AGENT_HOME/agent.log" || true
}
heartbeats() {
    grep -c 'Heartbeat accepted' "$CLOUDFORGE_AGENT_HOME/agent.log" || true
}
NODE_ID="$(sql "SELECT id FROM nodes WHERE node_name = '$NODE_NAME'")"
echo "Containers of the node during the Agent restarts: $(docker ps --all --quiet \
    --filter label=com.cloudforge.managed=true --filter "label=com.cloudforge.node-id=$NODE_ID" | wc -l)"
for n in $(seq 1 6); do
    kill -KILL "$(cat "$CLOUDFORGE_AGENT_HOME/agent.pid")"
    sleep 1
    before="$(reconciled)"
    beats="$(heartbeats)"
    started="$(now_ms)"
    env -u CLOUDFORGE_OPERATOR_TOKEN \
        CLOUDFORGE_CONTROL_PLANE_URL="$CLOUDFORGE_URL" \
        CLOUDFORGE_AGENT_HOME="$CLOUDFORGE_AGENT_HOME" \
        CLOUDFORGE_NODE_NAME="$NODE_NAME" \
        nohup java -jar "$AGENT_JAR" >> "$CLOUDFORGE_AGENT_HOME/agent.log" 2>&1 < /dev/null &
    echo $! > "$CLOUDFORGE_AGENT_HOME/agent.pid"
    # Not a job of this shell, so its later kill is not reported.
    disown
    done_ms=""
    beat_ms=""
    for _ in $(seq 1 1500); do
        [[ -z "$beat_ms" ]] && (( $(heartbeats) > beats )) && beat_ms=$(( $(now_ms) - started ))
        if (( $(reconciled) > before )); then done_ms=$(( $(now_ms) - started )); break; fi
        sleep 0.02
    done
    [[ -n "$done_ms" && -n "$beat_ms" ]] || { error "Agent restart $n not reconciled"; continue; }
    if (( n > 1 )); then
        echo "$beat_ms" >> "$SAMPLES/first-heartbeat"
        echo "$done_ms" >> "$SAMPLES/reconcile"
    fi
done
report "Agent restart until its first heartbeat is accepted" "$SAMPLES/first-heartbeat"
report "Agent restart until reconciled with a running workload" "$SAMPLES/reconcile"
[[ "$(curl --silent --max-time 5 --output /dev/null --write-out '%{http_code}' "http://127.0.0.1:$WEB_PORT/" || true)" == 200 ]] \
    || error "web workload not answering after the Agent restarts"

# ============================================================
# 2. Control Plane reads
# ============================================================

READ_ERRORS=0
for n in $(seq 1 500); do
    result="$(curl --silent --max-time 10 --config - --output /dev/null --write-out '%{http_code} %{time_total}' \
        "$API/deployments/$WEB_ID" <<< "header = \"Authorization: Bearer $OPERATOR_TOKEN\"" || echo "000 0")"
    if [[ "${result% *}" == 200 ]]; then
        (( n > 50 )) && python3 -c "print(${result#* } * 1000)" >> "$SAMPLES/read"
    else
        READ_ERRORS=$((READ_ERRORS + 1))
    fi
done
ERRORS=$((ERRORS + READ_ERRORS))
report "deployment read" "$SAMPLES/read" "$READ_ERRORS"

# ============================================================
# 2b. Control Plane read throughput
# ============================================================

start_sampling idle
sleep 10
stop_sampling
resources idle

# Sends the reads with curl --parallel; the token stays in a file of
# the private work directory, not on a command line.
throughput_run() {
    local parallel="$1" total="$2" name="$3" config="$WORK_DIR/reads.cfg" n started elapsed failed
    {
        echo "header = \"Authorization: Bearer $OPERATOR_TOKEN\""
        echo 'write-out = "%{http_code} %{time_total}\n"'
        for n in $(seq 1 "$total"); do
            echo "url = \"$API/deployments/$WEB_ID?n=$n\""
            echo 'output = "/dev/null"'
        done
    } > "$config"
    started="$(now_ms)"
    curl --silent --max-time 600 --parallel --parallel-immediate --parallel-max "$parallel" \
        --config "$config" > "$WORK_DIR/reads.out" || true
    elapsed=$(( $(now_ms) - started ))
    rm -f "$config"
    [[ -z "$name" ]] && return 0
    awk '$1 == 200 {print $2 * 1000}' "$WORK_DIR/reads.out" > "$SAMPLES/$name"
    failed="$(awk '$1 != 200' "$WORK_DIR/reads.out" | wc -l)"
    [[ "$(wc -l < "$WORK_DIR/reads.out")" == "$total" ]] || failed=$((failed + 1))
    ERRORS=$((ERRORS + failed))
    report "deployment read, $parallel in parallel" "$SAMPLES/$name" "$failed"
    python3 -c "print(f'THROUGHPUT deployment read, $parallel in parallel: requests=$total seconds={$elapsed / 1000:.2f} per_second={$total * 1000 / $elapsed:.1f} errors=$failed')"
}

throughput_run 16 200 ""
start_sampling reads
throughput_run 1 "$READS" read-1
throughput_run 4 "$READS" read-4
throughput_run 16 "$READS" read-16
stop_sampling
resources reads

# ============================================================
# 3. Gateway and direct requests
# ============================================================

GATEWAY_URL="http://127.0.0.1:$GATEWAY_PORT/apps/bench/web"
for _ in $(seq 1 120); do
    [[ "$(curl --silent --max-time 5 --output /dev/null --write-out '%{http_code}' "$GATEWAY_URL/" || true)" == 200 ]] && break
    sleep 0.5
done

rate_run() {
    local name="$1" url="$2" args=() n
    for n in $(seq 1 "$REQUESTS"); do args+=(--output /dev/null "$url?n=$n"); done
    curl --silent --max-time 600 --rate "$RATE/s" --write-out '%{http_code} %{time_total}\n' "${args[@]}" \
        > "$WORK_DIR/$name.out" || true
    awk '$1 == 200 && NR > 50 {print $2 * 1000}' "$WORK_DIR/$name.out" > "$SAMPLES/$name"
    local failed
    failed="$(awk '$1 != 200' "$WORK_DIR/$name.out" | wc -l)"
    [[ "$(wc -l < "$WORK_DIR/$name.out")" == "$REQUESTS" ]] || failed=$((failed + 1))
    ERRORS=$((ERRORS + failed))
    report "$3" "$SAMPLES/$name" "$failed"
}

rate_run direct "http://127.0.0.1:$WEB_PORT/" "request directly to the workload at $RATE/s"
start_sampling gateway
rate_run gateway "$GATEWAY_URL/" "request through the gateway at $RATE/s"
stop_sampling
resources gateway

# ============================================================
# 3b. Metrics endpoints and their effect on the gateway
# ============================================================

METRICS_URLS=(
    "$API/monitoring/metrics"
    "http://127.0.0.1:$GATEWAY_PORT/gateway/metrics"
    "http://127.0.0.1:$BROKER_PORT/broker/metrics"
)
METRICS_NAMES=(control-plane gateway broker)

scrape() {
    curl --silent --max-time 10 --config - --output /dev/null --write-out '%{http_code} %{time_total}' "$1" \
        <<< "header = \"Authorization: Bearer $MONITORING_TOKEN\"" || echo "000 0"
}

for i in "${!METRICS_URLS[@]}"; do
    failed=0
    for n in $(seq 1 110); do
        result="$(scrape "${METRICS_URLS[$i]}")"
        if [[ "${result% *}" == 200 ]]; then
            (( n > 10 )) && python3 -c "print(${result#* } * 1000)" >> "$SAMPLES/scrape-$i"
        else
            failed=$((failed + 1))
        fi
    done
    ERRORS=$((ERRORS + failed))
    report "metrics scrape of the ${METRICS_NAMES[$i]}" "$SAMPLES/scrape-$i" "$failed"
done

# Every endpoint scraped five times a second while the gateway
# requests run again
(
    while true; do
        for url in "${METRICS_URLS[@]}"; do
            [[ "$(scrape "$url")" == 200* ]] || echo failed >> "$WORK_DIR/scrape-failures"
        done
        sleep 0.2
    done
) &
SCRAPER=$!
rate_run gateway-scraped "$GATEWAY_URL/" "request through the gateway at $RATE/s while metrics are scraped"
kill "$SCRAPER" 2> /dev/null || true
wait "$SCRAPER" 2> /dev/null || true
SCRAPE_FAILURES=0
[[ -f "$WORK_DIR/scrape-failures" ]] && SCRAPE_FAILURES="$(wc -l < "$WORK_DIR/scrape-failures")"
(( SCRAPE_FAILURES == 0 )) || error "$SCRAPE_FAILURES metrics scrapes failed during the gateway requests"

# ============================================================
# 4. Broker
# ============================================================

[[ "$(call "$WORK_DIR/topic.json" "$BROKER_ADMIN_TOKEN" -X POST -H 'Content-Type: application/json' \
    -d '{"name":"bench","partitions":1,"owner":"bench-client"}' "$BROKER_URL/topics")" == 201 ]] || error "topic not created"

timed() {
    curl --silent --max-time 10 --config - --output /dev/null --write-out '%{http_code} %{time_total}' "$@" \
        <<< "header = \"Authorization: Bearer $BROKER_CLIENT_TOKEN\"" || echo "000 0"
}

broker_run() {
    local name="$1" label="$2" expected="$3"; shift 3
    local failed=0 n result
    for n in $(seq 1 "$RECORDS"); do
        result="$("$@" "$n")"
        if [[ "${result% *}" == "$expected" ]]; then
            (( n > 50 )) && python3 -c "print(${result#* } * 1000)" >> "$SAMPLES/$name"
        else
            failed=$((failed + 1))
        fi
    done
    ERRORS=$((ERRORS + failed))
    report "$label" "$SAMPLES/$name" "$failed"
}

publish_one() {
    timed -X POST -H 'Content-Type: application/json' \
        -d "{\"partition\":0,\"records\":[{\"eventId\":\"e$1\",\"value\":\"$(head -c 768 /dev/zero | base64 -w0)\"}]}" \
        "$BROKER_URL/topics/bench/records"
}

fetch_one() {
    timed "$BROKER_URL/topics/bench/partitions/0/records?offset=$(($1 - 1))&maxRecords=1"
}

commit_one() {
    timed -X POST -H 'Content-Type: application/json' \
        -d "{\"topic\":\"bench\",\"offsets\":[{\"partition\":0,\"offset\":$1}]}" "$BROKER_URL/groups/bench/offsets"
}

broker_run publish "broker publish of one record of 768 bytes" 200 publish_one
broker_run fetch "broker fetch of one record" 200 fetch_one
broker_run commit "broker commit of one offset" 200 commit_one

# ============================================================
# 5. Managed databases
# ============================================================

DB_ERRORS=0
for n in $(seq 1 "$DATABASES"); do
    code="$(call "$WORK_DIR/db.json" "$OPERATOR_TOKEN" -X POST -H 'Content-Type: application/json' \
        -H "Idempotency-Key: $(new_key)" -d "{\"name\":\"bench$n\",\"storageBytes\":33554432}" \
        "$API/projects/bench/databases")"
    [[ "$code" == 202 ]] || { DB_ERRORS=$((DB_ERRORS + 1)); continue; }
    db="$(json "$WORK_DIR/db.json" 'd["databaseId"]')"
    for _ in $(seq 1 600); do
        call "$WORK_DIR/db.json" "$OPERATOR_TOKEN" "$API/projects/bench/databases/$db" > /dev/null
        [[ "$(json "$WORK_DIR/db.json" 'd["status"]')" == READY ]] && break
        sleep 0.1
    done
    [[ "$(json "$WORK_DIR/db.json" 'd["status"]')" == READY ]] || { DB_ERRORS=$((DB_ERRORS + 1)); continue; }
    result="$(curl --silent --max-time 30 --config - --output /dev/null --write-out '%{http_code} %{time_total}' \
        -X POST "$API/projects/bench/databases/$db/credentials" <<< "header = \"Authorization: Bearer $OPERATOR_TOKEN\"" || echo "000 0")"
    if [[ "${result% *}" == 200 ]]; then python3 -c "print(${result#* } * 1000)" >> "$SAMPLES/credentials"; else DB_ERRORS=$((DB_ERRORS + 1)); fi
done
sql "SELECT 1000 * EXTRACT(EPOCH FROM ready_at - created_at) FROM managed_databases WHERE status = 'READY'" \
    > "$SAMPLES/provision"
ERRORS=$((ERRORS + DB_ERRORS))
report "managed database, request until READY" "$SAMPLES/provision" "$DB_ERRORS"
report "managed database credentials" "$SAMPLES/credentials" "$DB_ERRORS"

# ============================================================
# 6. Cleanup
# ============================================================

trap - EXIT
finish

[[ "$(docker ps --all --quiet --filter "label=com.docker.compose.project=$PROJECT" | wc -l)" == 0 ]] || error "project containers left"
[[ "$(comm -3 <(sed '/^$/d' <<< "$CONTAINERS_BEFORE") <(docker ps --all --quiet --no-trunc | sort) | wc -l)" == 0 ]] || error "other containers changed"
[[ "$(comm -3 <(sed '/^$/d' <<< "$VOLUMES_BEFORE") <(docker volume ls --quiet | sort) | wc -l)" == 0 ]] || error "other volumes changed"

echo "============================================================"
if (( ERRORS > 0 )); then
    echo "RELEASE BENCHMARK FAILED: $ERRORS errors"
    exit 1
fi
echo "RELEASE BENCHMARK COMPLETED: 0 errors"
echo "============================================================"
