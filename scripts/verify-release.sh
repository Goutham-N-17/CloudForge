#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge release stack verification
#
# Builds the three images from the packaged jars and starts
# infrastructure/release/compose.yml under its own project name,
# ports and volumes. Checks the images, readiness, loopback
# listeners, a deployment through an enrolled Node Agent, a broker
# topic, the state kept across a restart of the stack, graceful
# stops and the refusal of invalid configuration.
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
PROJECT="cloudforge-release-verify"
IMAGE_PREFIX="cloudforge-release-verify/cloudforge"
IMAGE_VERSION="verify"
SERVER_PORT="${VERIFY_RELEASE_SERVER_PORT:-18280}"
GATEWAY_PORT="${VERIFY_RELEASE_GATEWAY_PORT:-18290}"
BROKER_PORT="${VERIFY_RELEASE_BROKER_PORT:-18291}"
DATABASE_PORT="${VERIFY_RELEASE_DATABASE_PORT:-15435}"
HOST_PORT="${VERIFY_RELEASE_HOST_PORT:-18292}"
NODE_NAME="release-verify-$(cut -c1-8 /proc/sys/kernel/random/uuid)"
SERVICES=(control-plane gateway message-broker)

echo "============================================================"
echo "CLOUDFORGE RELEASE VERIFICATION"
echo "============================================================"

for tool in java curl docker python3 openssl sha256sum ss; do
    command -v "$tool" > /dev/null || { echo "ERROR: $tool is required."; exit 1; }
done

for module in "${SERVICES[@]}"; do
    compgen -G "$ROOT_DIR/$module/target/$module-*.jar" > /dev/null || {
        echo "ERROR: $module jar missing; run ./mvnw -B clean package -DskipTests first."
        exit 1
    }
done

docker version --format 'Docker Engine: {{.Server.Version}}'
docker compose version

WORK_DIR="$(mktemp -d -t cloudforge-verify-release-XXXXXX)"
chmod 700 "$WORK_DIR"
ENV_FILE="$WORK_DIR/release.env"
CONTAINERS_BEFORE="$(docker ps --all --quiet --no-trunc | sort)"
VOLUMES_BEFORE="$(docker volume ls --quiet | sort)"

PASSED=0
FAILED=0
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

compose() {
    docker compose --project-name "$PROJECT" --env-file "$ENV_FILE" -f "$COMPOSE_FILE" "$@"
}

container() {
    printf '%s-%s-1' "$PROJECT" "$1"
}

finish() {
    CLOUDFORGE_AGENT_HOME="$WORK_DIR/agent" "$CLI" agent-stop "$NODE_NAME" > /dev/null 2>&1 || true
    local workload
    for workload in "${WORKLOADS[@]}"; do
        docker rm --force "cloudforge-$workload" > /dev/null 2>&1 || true
    done
    compose --profile managed down --volumes --timeout 60 > /dev/null 2>&1 || true
    local module
    for module in "${SERVICES[@]}"; do
        docker image rm "$IMAGE_PREFIX-$module:$IMAGE_VERSION" > /dev/null 2>&1 || true
    done
    rm -rf "$WORK_DIR"
}

trap finish EXIT

# ============================================================
# 1. Secrets of this verification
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

write_env() {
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
CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH=${1:-$(hash_of "$BROKER_ADMIN_TOKEN")}
CLOUDFORGE_BROKER_CLIENTS=release-verify=$(hash_of "$BROKER_CLIENT_TOKEN")
CLOUDFORGE_MONITORING_TOKEN_HASH=
EOF
}

# ============================================================
# 2. Invalid configuration
# ============================================================

: > "$ENV_FILE"
set +e
compose config --quiet > "$WORK_DIR/config.out" 2>&1
CONFIG_CODE=$?
set -e
check "configuration without secrets refused" "$([[ $CONFIG_CODE != 0 ]] && echo yes || echo no)" yes
check "refusal names the missing setting" \
    "$(grep -c 'is required' "$WORK_DIR/config.out" | awk '{print ($1 > 0) ? "yes" : "no"}')" yes

# ============================================================
# 3. Images
# ============================================================

write_env
compose build --build-arg REVISION="$(git rev-parse HEAD 2> /dev/null || echo unknown)" \
    control-plane gateway message-broker > "$WORK_DIR/build.out" 2>&1 \
    || { tail -20 "$WORK_DIR/build.out"; exit 1; }

for module in "${SERVICES[@]}"; do
    image="$IMAGE_PREFIX-$module:$IMAGE_VERSION"
    check "$module image user" "$(docker image inspect --format '{{.Config.User}}' "$image")" 10001:10001
    check "$module image health check" \
        "$(docker image inspect --format '{{if .Config.Healthcheck}}yes{{else}}no{{end}}' "$image")" yes
    check "$module image source label" \
        "$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.source"}}' "$image")" \
        https://github.com/Goutham-N-17/CloudForge
    check "$module image version label" \
        "$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.version"}}' "$image")" \
        "$IMAGE_VERSION"
    check "$module image without secrets" \
        "$(docker image inspect --format '{{json .Config.Env}}' "$image" \
            | grep -c -i 'token\|password\|secret' || true)" 0
    check "$module image files limited to the jar" \
        "$(docker run --rm --entrypoint sh "$image" -c 'ls /opt/cloudforge')" "$module.jar"
done

# ============================================================
# 4. Invalid service setting stops the service
# ============================================================

write_env not-a-hash
set +e
compose run --rm --no-deps message-broker > "$WORK_DIR/invalid.out" 2>&1
INVALID_CODE=$?
set -e
check "broker with an invalid token hash, exit code" "$INVALID_CODE" 2
check "broker names the invalid setting" \
    "$(grep -q CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH "$WORK_DIR/invalid.out" && echo yes || echo no)" yes
write_env

# ============================================================
# 5. Start and readiness
# ============================================================

START=$SECONDS
compose up --detach --wait --wait-timeout 240 > "$WORK_DIR/up.out" 2>&1 \
    || { tail -20 "$WORK_DIR/up.out"; compose logs --tail 40; exit 1; }
echo "Stack healthy after $((SECONDS - START)) s"

for service in postgres "${SERVICES[@]}"; do
    check "$service health" \
        "$(docker inspect --format '{{.State.Health.Status}}' "$(container "$service")")" healthy
done

http() {
    curl --silent --max-time 5 --output /dev/null --write-out '%{http_code}' "$@" || true
}

check "Control Plane readiness" "$(http "http://127.0.0.1:$SERVER_PORT/actuator/health/readiness")" 200
check "gateway health" "$(http "http://127.0.0.1:$GATEWAY_PORT/gateway/health")" 200
check "broker health" "$(http "http://127.0.0.1:$BROKER_PORT/broker/health")" 200

# Java listens on a dual-stack socket and ss shows 127.0.0.1 as
# [::ffff:127.0.0.1]; both name the IPv4 loopback address only.
for port in "$SERVER_PORT" "$GATEWAY_PORT" "$BROKER_PORT" "$DATABASE_PORT"; do
    check "port $port listens on 127.0.0.1 only" \
        "$(ss -ltnH "sport = :$port" | awk '{print $4}' | sed 's/^\[::ffff:\(127\.0\.0\.1\)\]/\1/' \
            | sort -u | tr '\n' ' ' | sed 's/ $//')" \
        "127.0.0.1:$port"
done

check "Docker socket mounted into a service" \
    "$(for s in postgres "${SERVICES[@]}"; do docker inspect --format '{{range .Mounts}}{{.Source}} {{end}}' "$(container "$s")"; done \
        | grep -c 'docker.sock' || true)" 0
check "services running as root" \
    "$(for s in "${SERVICES[@]}"; do docker exec "$(container "$s")" id -u; done | grep -c '^0$' || true)" 0

# ============================================================
# 6. Enrollment, deployment and broker data
# ============================================================

export CLOUDFORGE_URL="http://127.0.0.1:$SERVER_PORT"
export CLOUDFORGE_OPERATOR_TOKEN="$OPERATOR_TOKEN"
export CLOUDFORGE_AGENT_HOME="$WORK_DIR/agent"
export CLOUDFORGE_COMPOSE_PROJECT="$PROJECT"

"$CLI" enroll "$NODE_NAME" > "$WORK_DIR/enroll.out" 2>&1 || cat "$WORK_DIR/enroll.out"
check "Agent enrolled through the Control Plane container" \
    "$(grep -c "Agent $NODE_NAME enrolled" "$WORK_DIR/enroll.out" || true)" 1

"$CLI" deploy --project release --app web --image nginx:alpine --cpu 250 --memory 64 \
    --port "$HOST_PORT:80" --wait > "$WORK_DIR/deploy.out" 2>&1 || cat "$WORK_DIR/deploy.out"
DEPLOYMENT_ID="$(sed -n 's/^Deployment: *//p' "$WORK_DIR/deploy.out")"
WORKLOAD_ID="$(sed -n 's/^Workload: *//p' "$WORK_DIR/deploy.out")"
[[ -z "$WORKLOAD_ID" ]] || WORKLOADS+=("$WORKLOAD_ID")
check "deployment started" "$(grep -c 'WORKLOAD_START SUCCEEDED' "$WORK_DIR/deploy.out" || true)" 1
check "application answers" "$(http "http://127.0.0.1:$HOST_PORT/")" 200

broker() {
    curl --silent --max-time 5 --config - --output "$WORK_DIR/broker.out" --write-out '%{http_code}' \
        "$@" <<< "header = \"Authorization: Bearer $BROKER_ADMIN_TOKEN\""
}

check "broker topic created" "$(broker -X POST -H 'Content-Type: application/json' \
    -d '{"name":"release-orders","partitions":2,"owner":"release-verify"}' \
    "http://127.0.0.1:$BROKER_PORT/api/v1/topics")" 201

# ============================================================
# 7. Graceful stop and restart with retained state
# ============================================================

compose stop --timeout 60 control-plane gateway message-broker > /dev/null 2>&1
for service in "${SERVICES[@]}"; do
    check "$service exit code after stop" \
        "$(docker inspect --format '{{.State.ExitCode}}' "$(container "$service")")" 143
done
check "Control Plane graceful shutdown completed" \
    "$(docker logs "$(container control-plane)" 2>&1 | grep -c 'Graceful shutdown complete' || true)" 1
check "application keeps answering while the services are stopped" \
    "$(http "http://127.0.0.1:$HOST_PORT/")" 200

compose down --timeout 60 > /dev/null 2>&1
check "volumes kept by down" "$(docker volume ls --quiet | grep -c "^${PROJECT}_" || true)" 2

compose up --detach --wait --wait-timeout 240 > "$WORK_DIR/up2.out" 2>&1 \
    || { tail -20 "$WORK_DIR/up2.out"; exit 1; }

check "deployment kept across the restart" \
    "$("$CLI" status "$DEPLOYMENT_ID" 2> /dev/null | grep -c "$DEPLOYMENT_ID" || true)" 1
check "broker topic kept across the restart" \
    "$(broker "http://127.0.0.1:$BROKER_PORT/api/v1/topics/release-orders")" 200

# Backup and restore as documented in the README
compose exec -T postgres pg_dump -U cloudforge --clean --if-exists cloudforge > "$WORK_DIR/backup.sql"
check "backup holds the deployment" "$(grep -c "$DEPLOYMENT_ID" "$WORK_DIR/backup.sql" | awk '{print ($1 > 0) ? "yes" : "no"}')" yes
compose stop --timeout 60 control-plane gateway > /dev/null 2>&1
# A lost database: every table gone
compose exec -T postgres psql -q -U cloudforge -d cloudforge \
    -c 'DROP SCHEMA public CASCADE' -c 'CREATE SCHEMA public' > /dev/null 2>&1
check "tables after the loss" "$(compose exec -T postgres psql -qtA -U cloudforge -d cloudforge \
    -c "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public'")" 0
set +e
compose exec -T postgres psql -q -U cloudforge -d cloudforge -v ON_ERROR_STOP=1 \
    < "$WORK_DIR/backup.sql" > "$WORK_DIR/restore.out" 2>&1
RESTORE_CODE=$?
set -e
check "restore into the empty database, exit code" "$RESTORE_CODE" 0
compose up --detach --wait --wait-timeout 240 > "$WORK_DIR/up3.out" 2>&1 \
    || { tail -20 "$WORK_DIR/up3.out"; exit 1; }
check "deployment present after the restore" \
    "$("$CLI" status "$DEPLOYMENT_ID" 2> /dev/null | grep -c "$DEPLOYMENT_ID" || true)" 1

"$CLI" stop "$DEPLOYMENT_ID" --wait > "$WORK_DIR/stop.out" 2>&1 || cat "$WORK_DIR/stop.out"
check "deployment stopped after the restart" "$(grep -c 'WORKLOAD_STOP SUCCEEDED' "$WORK_DIR/stop.out" || true)" 1

# ============================================================
# 8. Secrets and cleanup
# ============================================================

check "secrets in the service logs" \
    "$(for s in postgres "${SERVICES[@]}"; do docker logs "$(container "$s")" 2>&1; done \
        | grep -c -e "$OPERATOR_TOKEN" -e "$GATEWAY_TOKEN" -e "$BROKER_ADMIN_TOKEN" -e "$DATABASE_PASSWORD" || true)" 0

trap - EXIT
finish

check "project containers left" "$(docker ps --all --quiet --filter "label=com.docker.compose.project=$PROJECT" | wc -l)" 0
check "project volumes left" "$(docker volume ls --quiet | grep -c "^${PROJECT}_" || true)" 0
check "other containers unchanged" \
    "$(comm -3 <(echo "$CONTAINERS_BEFORE") <(docker ps --all --quiet --no-trunc | sort) | wc -l)" 0
check "other volumes unchanged" \
    "$(comm -3 <(echo "$VOLUMES_BEFORE") <(docker volume ls --quiet | sort) | wc -l)" 0

echo "release stack checks: $PASSED passed, $FAILED failed"

if (( FAILED > 0 )); then
    echo "RELEASE VERIFICATION FAILED"
    exit 1
fi

echo "============================================================"
echo "RELEASE VERIFICATION PASSED"
echo "============================================================"
