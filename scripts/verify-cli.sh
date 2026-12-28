#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge command-line client verification
#
# Follows the documented flow of scripts/cloudforge.sh against
# the packaged Control Plane and a Node Agent: health, enroll,
# deploy, access, status, restart, stop, start again, and the
# refusals of invalid, unauthorized and unknown requests. A
# temporary PostgreSQL holds the platform data.
#
# Prerequisites:
# - ./mvnw -B clean package -DskipTests (or verify) has been run.
# - Docker Engine is reachable through /var/run/docker.sock.
#
# Only the containers created by this verification are removed;
# every other container and volume stays unchanged.
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

CLI="$ROOT_DIR/scripts/cloudforge.sh"
SERVER_PORT="${VERIFY_CLI_SERVER_PORT:-18190}"
DATABASE_PORT="${VERIFY_CLI_DATABASE_PORT:-15490}"
HOST_PORT="${VERIFY_CLI_HOST_PORT:-18191}"
DATABASE_CONTAINER="cloudforge-verify-cli-postgres"
NODE_NAME="verify-cli-$(cut -c1-8 /proc/sys/kernel/random/uuid)"

echo "============================================================"
echo "CLOUDFORGE COMMAND-LINE CLIENT VERIFICATION"
echo "============================================================"

for tool in java curl docker python3 openssl sha256sum; do
    command -v "$tool" > /dev/null || { echo "ERROR: $tool is required."; exit 1; }
done

CONTROL_PLANE_JAR="$(compgen -G "$ROOT_DIR/control-plane/target/control-plane-*.jar" | grep -v original | head -1 || true)"
if [[ -z "$CONTROL_PLANE_JAR" ]] || ! compgen -G "$ROOT_DIR/node-agent/target/node-agent-*.jar" > /dev/null; then
    echo "ERROR: Packaged jars are missing; run ./mvnw -B clean package -DskipTests first."
    exit 1
fi

docker version --format 'Docker Engine: {{.Server.Version}}'

WORK_DIR="$(mktemp -d -t cloudforge-verify-cli-XXXXXX)"
chmod 700 "$WORK_DIR"
CONTAINERS_BEFORE="$(docker ps --all --quiet --no-trunc | sort)"
VOLUMES_BEFORE="$(docker volume ls --quiet | sort)"

PASSED=0
FAILED=0
CONTROL_PLANE_PID=""
WORKLOADS=()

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

contains() {
    grep -q -- "$2" "$1" && echo yes || echo no
}

stop_control_plane() {
    if [[ -n "$CONTROL_PLANE_PID" ]] && kill -0 "$CONTROL_PLANE_PID" 2> /dev/null; then
        kill -TERM "$CONTROL_PLANE_PID"
        wait "$CONTROL_PLANE_PID" 2> /dev/null || true
    fi
    CONTROL_PLANE_PID=""
}

finish() {
    CLOUDFORGE_AGENT_HOME="$WORK_DIR/agent" "$CLI" agent-stop "$NODE_NAME" > /dev/null 2>&1 || true
    stop_control_plane
    local workload
    for workload in "${WORKLOADS[@]}"; do
        docker rm --force "cloudforge-$workload" > /dev/null 2>&1 || true
    done
    docker rm --force --volumes "$DATABASE_CONTAINER" > /dev/null 2>&1 || true
    rm -rf "$WORK_DIR"
}

trap finish EXIT

# ============================================================
# 1. Platform database and Control Plane
# ============================================================

secret() {
    openssl rand 32 | basenc --base64url | tr -d '=\n'
}

DATABASE_PASSWORD="$(secret)"
OPERATOR_TOKEN="$(secret)"
OPERATOR_TOKEN_HASH="$(printf '%s' "$OPERATOR_TOKEN" | sha256sum | cut -d' ' -f1)"

docker rm --force --volumes "$DATABASE_CONTAINER" > /dev/null 2>&1 || true
POSTGRES_PASSWORD="$DATABASE_PASSWORD" docker run --detach --name "$DATABASE_CONTAINER" \
    --tmpfs /var/lib/postgresql/data \
    -e POSTGRES_USER=cloudforge -e POSTGRES_PASSWORD -e POSTGRES_DB=cloudforge \
    -p "127.0.0.1:$DATABASE_PORT:5432" postgres:17 > /dev/null

for _ in $(seq 1 120); do
    docker exec "$DATABASE_CONTAINER" pg_isready -h 127.0.0.1 -U cloudforge > /dev/null 2>&1 && break
    sleep 0.5
done

export POSTGRES_HOST=127.0.0.1 POSTGRES_PORT="$DATABASE_PORT" POSTGRES_DB=cloudforge \
    POSTGRES_USER=cloudforge POSTGRES_PASSWORD="$DATABASE_PASSWORD"
export CLOUDFORGE_URL="http://127.0.0.1:$SERVER_PORT"
export CLOUDFORGE_AGENT_HOME="$WORK_DIR/agent"
export CLOUDFORGE_WAIT_SECONDS=180

run() {
    local name="$1"; shift
    set +e
    "$@" > "$WORK_DIR/$name.out" 2>&1
    echo $? > "$WORK_DIR/$name.code"
    set -e
}

code() {
    cat "$WORK_DIR/$1.code"
}

out() {
    printf '%s' "$WORK_DIR/$1.out"
}

deployments() {
    docker exec "$DATABASE_CONTAINER" psql -qtA -U cloudforge -d cloudforge \
        -c 'SELECT count(*) FROM deployments'
}

run health-down "$CLI" health
check "health without a Control Plane, exit code" "$(code health-down)" 1
check "health without a Control Plane, message" "$(contains "$(out health-down)" 'not reachable')" yes

CLOUDFORGE_SERVER_ADDRESS=127.0.0.1 CLOUDFORGE_SERVER_PORT="$SERVER_PORT" \
CLOUDFORGE_OPERATOR_TOKEN_HASH="$OPERATOR_TOKEN_HASH" \
    java -jar "$CONTROL_PLANE_JAR" > "$WORK_DIR/control-plane.log" 2>&1 &
CONTROL_PLANE_PID=$!

for _ in $(seq 1 180); do
    "$CLI" health > /dev/null 2>&1 && break
    sleep 0.5
done

run health "$CLI" health
check "health, exit code" "$(code health)" 0
check "health, message" "$(contains "$(out health)" 'Control Plane ready')" yes

# ============================================================
# 2. Enrollment
# ============================================================

run enroll "$CLI" enroll "$NODE_NAME"
check "enroll, exit code" "$(code enroll)" 0
check "enroll, message" "$(contains "$(out enroll)" "Agent $NODE_NAME enrolled")" yes
check "enrollment token not printed" "$(contains "$(out enroll)" 'Enrollment token')" no

run enroll-again "$CLI" enroll "$NODE_NAME"
check "second Agent for the same node refused" "$(code enroll-again)" 2

# ============================================================
# 3. Refused requests store nothing
# ============================================================

DEPLOY=(--project verify --app web --image nginx:alpine --cpu 250 --memory 64 --port "$HOST_PORT:80")

run no-token env -u CLOUDFORGE_OPERATOR_TOKEN "$CLI" deploy "${DEPLOY[@]}"
check "deploy without a token, exit code" "$(code no-token)" 2

run wrong-token env CLOUDFORGE_OPERATOR_TOKEN="$(secret)" "$CLI" deploy "${DEPLOY[@]}"
check "deploy with a wrong token, exit code" "$(code wrong-token)" 1
check "deploy with a wrong token, error code" "$(contains "$(out wrong-token)" 'HTTP 401 AUTHENTICATION_FAILED')" yes

export CLOUDFORGE_OPERATOR_TOKEN="$OPERATOR_TOKEN"

run bad-name "$CLI" deploy --project Verify_1 --app web --image nginx:alpine --cpu 250 --memory 64
check "invalid project name, exit code" "$(code bad-name)" 2
run bad-port "$CLI" deploy --project verify --app web --image nginx:alpine --cpu 250 --memory 64 --port 70000:80
check "invalid port, exit code" "$(code bad-port)" 2
run bad-image "$CLI" deploy --project verify --app web --image https://example.com/nginx --cpu 250 --memory 64
check "image with a URL scheme, exit code" "$(code bad-image)" 2
run server-validation "$CLI" deploy --project verify --app web --image nginx:alpine --cpu 5 --memory 64
check "CPU below the minimum, exit code" "$(code server-validation)" 1
check "CPU below the minimum, error code" "$(contains "$(out server-validation)" 'HTTP 400 VALIDATION_FAILED')" yes
run too-large "$CLI" deploy --project verify --app big --image nginx:alpine --cpu 1024000 --memory 64
check "deployment larger than every node, error code" "$(contains "$(out too-large)" 'HTTP 409 NO_SUITABLE_NODE')" yes
check "deployments stored by refused requests" "$(deployments)" 0

# ============================================================
# 4. Deploy, access, repeat
# ============================================================

KEY="$(python3 -c 'import uuid; print(uuid.uuid4())')"
run deploy "$CLI" deploy "${DEPLOY[@]}" --key "$KEY" --wait
check "deploy --wait, exit code" "$(code deploy)" 0
check "deploy --wait, operation" "$(contains "$(out deploy)" 'WORKLOAD_START SUCCEEDED')" yes
DEPLOYMENT_ID="$(sed -n 's/^Deployment: *//p' "$(out deploy)")"
WORKLOAD_ID="$(sed -n 's/^Workload: *//p' "$(out deploy)")"
WORKLOADS+=("$WORKLOAD_ID")

http_code() {
    curl --silent --max-time 5 --output /dev/null --write-out '%{http_code}' \
        "http://127.0.0.1:$HOST_PORT/" || true
}

await_http() {
    for _ in $(seq 1 60); do
        [[ "$(http_code)" == "$1" ]] && break
        sleep 0.5
    done
    http_code
}

check "application answers on the published port" "$(await_http 200)" 200

run repeat "$CLI" deploy "${DEPLOY[@]}" --key "$KEY"
check "same key and content, exit code" "$(code repeat)" 0
check "same key and content, message" "$(contains "$(out repeat)" 'Same request as before')" yes
check "same key and content, same deployment" "$(contains "$(out repeat)" "$DEPLOYMENT_ID")" yes
check "deployments stored after the repeat" "$(deployments)" 1

run conflict "$CLI" deploy --project verify --app web --image nginx:alpine --cpu 300 --memory 64 --port "$HOST_PORT:80" --key "$KEY"
check "same key, other content, error code" "$(contains "$(out conflict)" 'HTTP 409 IDEMPOTENCY_CONFLICT')" yes

observed_running() {
    for _ in $(seq 1 60); do
        "$CLI" status "$DEPLOYMENT_ID" > "$WORK_DIR/status.out" 2>&1 || true
        grep -q 'Observed state: *RUNNING' "$WORK_DIR/status.out" && { echo yes; return; }
        sleep 1
    done
    echo no
}

check "status reports the observed state RUNNING" "$(observed_running)" yes

run unknown "$CLI" status 00000000-0000-4000-8000-000000000000
check "unknown deployment, exit code" "$(code unknown)" 1
check "unknown deployment, error code" "$(contains "$(out unknown)" 'HTTP 404 RESOURCE_NOT_FOUND')" yes

# ============================================================
# 5. Restart, stop, start again
# ============================================================

run restart "$CLI" restart "$DEPLOYMENT_ID" --wait
check "restart --wait, exit code" "$(code restart)" 0
check "restart --wait, operation" "$(contains "$(out restart)" 'WORKLOAD_RESTART SUCCEEDED')" yes
check "application answers after the restart" "$(await_http 200)" 200

run stop "$CLI" stop "$DEPLOYMENT_ID" --wait
check "stop --wait, exit code" "$(code stop)" 0
check "stop --wait, operation" "$(contains "$(out stop)" 'WORKLOAD_STOP SUCCEEDED')" yes
check "published port closed after the stop" "$(await_http 000)" 000

run start "$CLI" restart "$DEPLOYMENT_ID" --wait
check "start after the stop, exit code" "$(code start)" 0
check "start after the stop, operation" "$(contains "$(out start)" 'WORKLOAD_START SUCCEEDED')" yes
check "application answers after the start" "$(await_http 200)" 200

check "containers of the workload" \
    "$(docker ps --all --quiet --filter "label=com.cloudforge.workload-id=$WORKLOAD_ID" | wc -l)" 1

run stop-again "$CLI" stop "$DEPLOYMENT_ID" --wait
check "final stop, exit code" "$(code stop-again)" 0

# ============================================================
# 6. Bounded waiting and failed operations
# ============================================================

run timeout env CLOUDFORGE_WAIT_SECONDS=0 "$CLI" deploy --project verify --app slow \
    --image nginx:alpine --cpu 100 --memory 32 --wait
check "wait of 0 seconds, exit code" "$(code timeout)" 3
check "wait of 0 seconds, message" "$(contains "$(out timeout)" 'Not finished after 0 seconds')" yes
WORKLOADS+=("$(sed -n 's/^Workload: *//p' "$(out timeout)")")

run missing-image "$CLI" deploy --project verify --app missing \
    --image cloudforge-verify/missing-image:1 --cpu 100 --memory 32 --wait
check "image that cannot be pulled, exit code" "$(code missing-image)" 4
check "image that cannot be pulled, error code" "$(contains "$(out missing-image)" 'error IMAGE_UNAVAILABLE')" yes
WORKLOADS+=("$(sed -n 's/^Workload: *//p' "$(out missing-image)")")

# ============================================================
# 7. Secrets and unreachable Control Plane
# ============================================================

# A curl wrapper records every argument; the token must reach
# curl only through its standard input.
mkdir "$WORK_DIR/bin"
cat > "$WORK_DIR/bin/curl" << EOF
#!/usr/bin/env bash
printf '%s\n' "\$*" >> "$WORK_DIR/curl-arguments"
exec $(command -v curl) "\$@"
EOF
chmod +x "$WORK_DIR/bin/curl"
run recorded env PATH="$WORK_DIR/bin:$PATH" "$CLI" status "$DEPLOYMENT_ID"
check "status through the recording wrapper, exit code" "$(code recorded)" 0
check "token in curl arguments" "$(grep -c -- "$OPERATOR_TOKEN" "$WORK_DIR/curl-arguments" || true)" 0
check "Authorization in curl arguments" "$(grep -c 'Authorization' "$WORK_DIR/curl-arguments" || true)" 0
check "token in the client output" "$(cat "$WORK_DIR"/*.out | grep -c -- "$OPERATOR_TOKEN" || true)" 0
check "token in the Agent log" "$(grep -c -- "$OPERATOR_TOKEN" "$WORK_DIR/agent/agent.log" || true)" 0

run plain-remote env CLOUDFORGE_URL=http://192.0.2.10:8080 "$CLI" status "$DEPLOYMENT_ID"
check "plain HTTP to another host refused, exit code" "$(code plain-remote)" 2

stop_control_plane
run cp-down "$CLI" status "$DEPLOYMENT_ID"
check "status without a Control Plane, exit code" "$(code cp-down)" 1
check "status without a Control Plane, message" "$(contains "$(out cp-down)" 'not reachable')" yes

run agent-stop "$CLI" agent-stop "$NODE_NAME"
check "agent-stop, exit code" "$(code agent-stop)" 0

# ============================================================
# 8. Cleanup of the verification resources only
# ============================================================

trap - EXIT
finish

check "containers other than this verification's unchanged" \
    "$(comm -3 <(sed '/^$/d' <<< "$CONTAINERS_BEFORE") <(docker ps --all --quiet --no-trunc | sort) | wc -l)" 0
check "volumes unchanged" \
    "$(comm -3 <(sed '/^$/d' <<< "$VOLUMES_BEFORE") <(docker volume ls --quiet | sort) | wc -l)" 0

echo "command-line client checks: $PASSED passed, $FAILED failed"

if (( FAILED > 0 )); then
    echo "COMMAND-LINE CLIENT VERIFICATION FAILED"
    exit 1
fi

echo "============================================================"
echo "COMMAND-LINE CLIENT VERIFICATION PASSED"
echo "============================================================"
