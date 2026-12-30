#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge release stack verification
#
# Builds the three service images from the packaged jars and the
# dashboard image from the built dashboard, and starts
# infrastructure/release/compose.yml with the profiles managed and
# dashboard under its own project name, ports and volumes. Checks the
# images, the pages, headers and proxy of the dashboard, the
# readiness, loopback listeners and the refusal of invalid
# configuration, then the distributed paths through real processes:
# an enrolled Node Agent deploying containers with their limits, the
# gateway forwarding, distributing, limiting and failing over, a
# broker client publishing, fetching and resuming from its committed
# offset, a managed database provisioned, used and deleted, audit
# events and metrics; the dashboard in a browser; then the state kept
# across a restart of the stack, a backup restored into an empty
# database and graceful stops.
#
# Prerequisites:
# - ./mvnw -B clean package -DskipTests (or verify) has been run.
# - The dashboard has been built: cd frontend && npm ci && npm run build;
#   the browser tests use frontend/node_modules of that npm ci.
# - Docker Engine with Compose v2 on Linux; the browser tests run in
#   the Playwright image, pulled by digest.
#
# Published images: when VERIFY_RELEASE_IMAGES names a file of lines
# "<module> <repository>@sha256:<digest>", the four images are pulled
# by digest instead of built, and their labels must name the commit
# VERIFY_RELEASE_REVISION and the version VERIFY_RELEASE_IMAGE_VERSION
# (scripts/release-images.sh smoke).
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
SECOND_HOST_PORT="${VERIFY_RELEASE_SECOND_HOST_PORT:-18293}"
MANAGED_PORT="${VERIFY_RELEASE_MANAGED_PORT:-15436}"
DASHBOARD_PORT="${VERIFY_RELEASE_DASHBOARD_PORT:-18270}"
NODE_NAME="release-verify-$(cut -c1-8 /proc/sys/kernel/random/uuid)"
SERVICES=(control-plane gateway message-broker)
DASHBOARD_DIST="$ROOT_DIR/frontend/dist"
# The version of @playwright/test in frontend/package-lock.json
BROWSER_IMAGE="mcr.microsoft.com/playwright:v1.66.1-noble@sha256:6e51ecafc37cbc4a35e851b5610767561f89e7f0de7d2e91032b74a24f854199"
BROWSER_TESTS=8
BROWSER_SCREENSHOTS=7
IMAGES_FILE="${VERIFY_RELEASE_IMAGES:-}"
REVISION="${VERIFY_RELEASE_REVISION:-$(git rev-parse HEAD 2> /dev/null || echo unknown)}"
LABEL_VERSION="$IMAGE_VERSION"
PULLED=()

if [[ -n "$IMAGES_FILE" ]]; then
    LABEL_VERSION="${VERIFY_RELEASE_IMAGE_VERSION:?VERIFY_RELEASE_IMAGE_VERSION is required with VERIFY_RELEASE_IMAGES}"
fi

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

[[ -f "$DASHBOARD_DIST/index.html" ]] || {
    echo "ERROR: dashboard build missing; run npm ci and npm run build in frontend first."
    exit 1
}

[[ "$(sed -n 's/^  "version": "\(.*\)",$/\1/p' "$ROOT_DIR/frontend/node_modules/@playwright/test/package.json" 2> /dev/null)" \
    == "$(sed -n 's/^.*playwright:v\([0-9.]*\)-.*$/\1/p' <<< "$BROWSER_IMAGE")" ]] || {
    echo "ERROR: @playwright/test missing or not the version of the browser image; run npm ci in frontend first."
    exit 1
}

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
    docker compose --project-name "$PROJECT" --env-file "$ENV_FILE" -f "$COMPOSE_FILE" \
        --profile managed --profile dashboard "$@"
}

container() {
    printf '%s-%s-1' "$PROJECT" "$1"
}

finish() {
    docker rm --force "$PROJECT-browser" > /dev/null 2>&1 || true
    CLOUDFORGE_AGENT_HOME="$WORK_DIR/agent" "$CLI" agent-stop "$NODE_NAME" > /dev/null 2>&1 || true
    local workload
    for workload in "${WORKLOADS[@]}"; do
        docker rm --force "cloudforge-$workload" > /dev/null 2>&1 || true
    done
    compose down --volumes --timeout 60 > /dev/null 2>&1 || true
    local module
    for module in "${SERVICES[@]}" dashboard; do
        docker image rm "$IMAGE_PREFIX-$module:$IMAGE_VERSION" > /dev/null 2>&1 || true
    done
    local reference
    for reference in "${PULLED[@]}"; do
        docker image rm "$reference" > /dev/null 2>&1 || true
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
MONITORING_TOKEN="$(secret)"
DATABASE_PASSWORD="$(secret)"
MANAGED_PASSWORD="$(secret)"
PROVISIONER_PASSWORD="$(secret)"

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
CLOUDFORGE_MONITORING_TOKEN_HASH=$(hash_of "$MONITORING_TOKEN")
CLOUDFORGE_PROVISIONING_ENABLED=true
MANAGED_POSTGRES_PASSWORD=$MANAGED_PASSWORD
CLOUDFORGE_PROVISIONER_PASSWORD=$PROVISIONER_PASSWORD
CLOUDFORGE_RELEASE_MANAGED_PORT=$MANAGED_PORT
CLOUDFORGE_DASHBOARD_PORT=$DASHBOARD_PORT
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
if [[ -n "$IMAGES_FILE" ]]; then
    for module in "${SERVICES[@]}" dashboard; do
        reference="$(awk -v module="$module" '$1 == module {print $2}' "$IMAGES_FILE")"
        [[ "$reference" =~ @sha256:[0-9a-f]{64}$ ]] || {
            echo "ERROR: no digest reference for $module in $IMAGES_FILE."
            exit 1
        }
        PULLED+=("$reference")
        docker pull --quiet "$reference" > /dev/null
        check "$module image pulled by digest" \
            "$(docker image inspect --format '{{range .RepoDigests}}{{println .}}{{end}}' "$reference" \
                | grep -c -x -F -e "$reference" || true)" 1
        docker tag "$reference" "$IMAGE_PREFIX-$module:$IMAGE_VERSION"
    done
else
    compose build --build-arg REVISION="$REVISION" \
        control-plane gateway message-broker dashboard > "$WORK_DIR/build.out" 2>&1 \
        || { tail -20 "$WORK_DIR/build.out"; exit 1; }
fi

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
        "$LABEL_VERSION"
    check "$module image revision label" \
        "$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$image")" \
        "$REVISION"
    check "$module image without secrets" \
        "$(docker image inspect --format '{{json .Config.Env}}' "$image" \
            | grep -c -i 'token\|password\|secret' || true)" 0
    check "$module image files limited to the jar" \
        "$(docker run --rm --entrypoint sh "$image" -c 'ls /opt/cloudforge')" "$module.jar"
    # Security updates of the base image packages are installed and
    # its unused pebble binary is removed (ADR-239).
    check "$module image security updates" \
        "$(docker run --rm --entrypoint sh "$image" -c '
            dpkg --compare-versions "$(dpkg-query -W -f "\${Version}" libc6)" ge 2.43-2ubuntu2.8 \
                && dpkg --compare-versions "$(dpkg-query -W -f "\${Version}" passwd)" ge 1:4.17.4-2ubuntu3.2 \
                && echo installed || echo missing')" installed
    check "$module image without pebble" \
        "$(docker run --rm --entrypoint sh "$image" -c 'test -e /usr/bin/pebble && echo present || echo absent')" absent
done

# The dashboard: nginx as user 101 with the files of the build only.
image="$IMAGE_PREFIX-dashboard:$IMAGE_VERSION"
check "dashboard image user" "$(docker image inspect --format '{{.Config.User}}' "$image")" 101:101
check "dashboard image health check" \
    "$(docker image inspect --format '{{if .Config.Healthcheck}}yes{{else}}no{{end}}' "$image")" yes
check "dashboard image source label" \
    "$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.source"}}' "$image")" \
    https://github.com/Goutham-N-17/CloudForge
check "dashboard image version label" \
    "$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.version"}}' "$image")" \
    "$LABEL_VERSION"
check "dashboard image revision label" \
    "$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$image")" \
    "$REVISION"
check "dashboard image without secrets" \
    "$(docker image inspect --format '{{json .Config.Env}}' "$image" \
        | grep -c -i 'token\|password\|secret' || true)" 0
# One digest of the names and digests of every file on each side
files_digest() {
    sha256sum | cut -c1-64
}
check "dashboard image files limited to the build" \
    "$(docker run --rm --entrypoint sh "$image" -c 'cd /usr/share/nginx/html && find . -type f | sort | xargs sha256sum' \
        | files_digest)" \
    "$(cd "$DASHBOARD_DIST" && find . -type f | sort | xargs sha256sum | files_digest)"
check "dashboard image nginx without its default site" \
    "$(docker run --rm --entrypoint sh "$image" -c 'ls /etc/nginx/conf.d | wc -l')" 0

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

for service in postgres managed-postgres "${SERVICES[@]}" dashboard; do
    check "$service health" \
        "$(docker inspect --format '{{.State.Health.Status}}' "$(container "$service")")" healthy
done

http() {
    curl --silent --max-time 5 --output /dev/null --write-out '%{http_code}' "$@" || true
}

check "Control Plane readiness" "$(http "http://127.0.0.1:$SERVER_PORT/actuator/health/readiness")" 200
check "gateway health" "$(http "http://127.0.0.1:$GATEWAY_PORT/gateway/health")" 200
check "broker health" "$(http "http://127.0.0.1:$BROKER_PORT/broker/health")" 200

# The version of the checkout: the services report the version of their
# build, never a literal that a release could leave behind.
PROJECT_VERSION="$(sed -n '/<artifactId>cloudforge-parent<\/artifactId>/,/<\/version>/s/.*<version>\(.*\)<\/version>.*/\1/p' \
    "$ROOT_DIR/pom.xml")"
check "Control Plane reports the version of the build" \
    "$(curl --silent --max-time 5 "http://127.0.0.1:$SERVER_PORT/api/v1/health" \
        | python3 -c 'import json, sys; print(json.load(sys.stdin)["version"])' 2> /dev/null || true)" \
    "$PROJECT_VERSION"

# Java listens on a dual-stack socket and ss shows 127.0.0.1 as
# [::ffff:127.0.0.1]; both name the IPv4 loopback address only.
for port in "$SERVER_PORT" "$GATEWAY_PORT" "$BROKER_PORT" "$DATABASE_PORT" "$MANAGED_PORT" "$DASHBOARD_PORT"; do
    check "port $port listens on 127.0.0.1 only" \
        "$(ss -ltnH "sport = :$port" | awk '{print $4}' | sed 's/^\[::ffff:\(127\.0\.0\.1\)\]/\1/' \
            | sort -u | tr '\n' ' ' | sed 's/ $//')" \
        "127.0.0.1:$port"
done

check "Docker socket mounted into a service" \
    "$(for s in postgres "${SERVICES[@]}" dashboard; do docker inspect --format '{{range .Mounts}}{{.Source}} {{end}}' "$(container "$s")"; done \
        | grep -c 'docker.sock' || true)" 0
check "services running as root" \
    "$(for s in "${SERVICES[@]}" dashboard; do docker exec "$(container "$s")" id -u; done | grep -c '^0$' || true)" 0
check "dashboard root file system read-only" \
    "$(docker inspect --format '{{.HostConfig.ReadonlyRootfs}}' "$(container dashboard)")" true
check "dashboard capabilities dropped" \
    "$(docker inspect --format '{{json .HostConfig.CapDrop}}' "$(container dashboard)")" '["ALL"]'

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
check "Agent registered with the version of the build" \
    "$(compose exec -T postgres psql -qtA -U cloudforge -d cloudforge \
        -c "SELECT agent_version FROM nodes WHERE node_name = '$NODE_NAME'" 2> /dev/null || true)" \
    "$PROJECT_VERSION"

"$CLI" deploy --project release --app web --image nginx:alpine --cpu 250 --memory 64 \
    --port "$HOST_PORT:80" --wait > "$WORK_DIR/deploy.out" 2>&1 || cat "$WORK_DIR/deploy.out"
DEPLOYMENT_ID="$(sed -n 's/^Deployment: *//p' "$WORK_DIR/deploy.out")"
WORKLOAD_ID="$(sed -n 's/^Workload: *//p' "$WORK_DIR/deploy.out")"
[[ -z "$WORKLOAD_ID" ]] || WORKLOADS+=("$WORKLOAD_ID")
check "deployment started" "$(grep -c 'WORKLOAD_START SUCCEEDED' "$WORK_DIR/deploy.out" || true)" 1
check "application answers" "$(http "http://127.0.0.1:$HOST_PORT/")" 200
check "container limits, CPU and memory" \
    "$(docker inspect --format '{{.HostConfig.NanoCpus}} {{.HostConfig.Memory}}' "cloudforge-$WORKLOAD_ID")" \
    "250000000 67108864"
check "node heartbeats accepted" \
    "$(grep -c 'Heartbeat accepted' "$WORK_DIR/agent/agent.log" | awk '{print ($1 > 0) ? "yes" : "no"}')" yes
check "start command completed in one attempt" "$(grep -c 'attempts 1' "$WORK_DIR/deploy.out" || true)" 1

# Calls of the Control Plane API with a token on curl's standard input
api() {
    local token="$1"; shift
    curl --silent --max-time 10 --config - --output "$WORK_DIR/api.out" --write-out '%{http_code}' \
        "$@" <<< "header = \"Authorization: Bearer $token\""
}

json() {
    python3 -c 'import json, sys; d = json.load(open(sys.argv[1])); print(eval(sys.argv[2], {}, {"d": d}))' \
        "$WORK_DIR/api.out" "$1"
}

# ============================================================
# 7. Lifecycle and the gateway
# ============================================================

"$CLI" restart "$DEPLOYMENT_ID" --wait > "$WORK_DIR/restart.out" 2>&1 || cat "$WORK_DIR/restart.out"
check "restart, operation" "$(grep -c 'WORKLOAD_RESTART SUCCEEDED' "$WORK_DIR/restart.out" || true)" 1
check "restart keeps the workload and its container" \
    "$(grep -c "Workload: *$WORKLOAD_ID" "$WORK_DIR/restart.out") $(docker ps --all --quiet \
        --filter "label=com.cloudforge.workload-id=$WORKLOAD_ID" | wc -l)" "1 1"
check "restart keeps the node" \
    "$(grep -h '^Node:' "$WORK_DIR/deploy.out" "$WORK_DIR/restart.out" | sort -u | wc -l)" 1

"$CLI" deploy --project release --app web --image nginx:alpine --cpu 250 --memory 64 \
    --port "$SECOND_HOST_PORT:80" --wait > "$WORK_DIR/deploy2.out" 2>&1 || cat "$WORK_DIR/deploy2.out"
SECOND_DEPLOYMENT_ID="$(sed -n 's/^Deployment: *//p' "$WORK_DIR/deploy2.out")"
SECOND_WORKLOAD_ID="$(sed -n 's/^Workload: *//p' "$WORK_DIR/deploy2.out")"
[[ -z "$SECOND_WORKLOAD_ID" ]] || WORKLOADS+=("$SECOND_WORKLOAD_ID")
check "second backend started" "$(grep -c 'WORKLOAD_START SUCCEEDED' "$WORK_DIR/deploy2.out" || true)" 1

route_backends() {
    api "$GATEWAY_TOKEN" "http://127.0.0.1:$SERVER_PORT/api/v1/gateway/routes" > /dev/null
    json 'sum(len(r["backends"]) for r in d["routes"] if r["project"] == "release" and r["application"] == "web")'
}

GATEWAY_URL="http://127.0.0.1:$GATEWAY_PORT/apps/release/web"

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

await_route_backends() {
    local expected="$1" count=""
    for _ in $(seq 1 60); do
        count="$(route_backends)"
        [[ "$count" == "$expected" ]] && break
        sleep 0.5
    done
    echo "$count"
}

check "route lists both backends" "$(await_route_backends 2)" 2
check "gateway forwards to the route" "$(await_gateway 200)" 200

# Wait until both backends are healthy in the gateway: each answers
# a request that names it in the query.
for _ in $(seq 1 60); do
    for n in 1 2 3 4; do http "$GATEWAY_URL/?probe=warm-$n" > /dev/null; done
    [[ "$(docker logs "cloudforge-$WORKLOAD_ID" 2>&1 | grep -c 'probe=warm')" -gt 0 \
        && "$(docker logs "cloudforge-$SECOND_WORKLOAD_ID" 2>&1 | grep -c 'probe=warm')" -gt 0 ]] && break
    sleep 0.5
done

backend_count() {
    docker logs "cloudforge-$1" 2>&1 | grep -c "$2" || true
}

check "path and query forwarded" "$(http "$GATEWAY_URL/index.html?probe=path-check")" 200
check "backend received the path and query" \
    "$(( $(backend_count "$WORKLOAD_ID" 'GET /index.html?probe=path-check') + $(backend_count "$SECOND_WORKLOAD_ID" 'GET /index.html?probe=path-check') ))" 1
check "method forwarded, answer of the backend returned" \
    "$(http -X POST --data 'order=1' "$GATEWAY_URL/index.html?probe=post-check")" 405
check "backend received the POST" \
    "$(( $(backend_count "$WORKLOAD_ID" 'POST /index.html?probe=post-check') + $(backend_count "$SECOND_WORKLOAD_ID" 'POST /index.html?probe=post-check') ))" 1

for n in $(seq 1 20); do http "$GATEWAY_URL/?probe=rr-$n" > /dev/null; done
check "round robin over both backends" \
    "$(backend_count "$WORKLOAD_ID" 'probe=rr-') $(backend_count "$SECOND_WORKLOAD_ID" 'probe=rr-')" "10 10"

sleep 3
# One curl process, one output per URL, so each transfer prints only
# its status and its Retry-After header.
BURST_ARGS=()
for n in $(seq 1 300); do BURST_ARGS+=(--output /dev/null "$GATEWAY_URL/?probe=burst-$n"); done
curl --silent --max-time 60 --parallel --parallel-max 20 \
    --write-out '%{http_code} %header{retry-after}\n' "${BURST_ARGS[@]}" > "$WORK_DIR/burst.out" || true
check "burst answered for every request" "$(wc -l < "$WORK_DIR/burst.out")" 300
check "burst above the client limit answered 429" \
    "$(grep -c '^429 ' "$WORK_DIR/burst.out" | awk '{print ($1 > 0) ? "yes" : "no"}')" yes
check "burst answers other than 200 and 429" "$(grep -vc '^200 \|^429 ' "$WORK_DIR/burst.out" || true)" 0
check "429 answers without Retry-After" "$(grep -c '^429 $' "$WORK_DIR/burst.out" || true)" 0
echo "Burst: $(grep -c '^200 ' "$WORK_DIR/burst.out" || true) answered 200, $(grep -c '^429 ' "$WORK_DIR/burst.out" || true) answered 429"
sleep 3

"$CLI" stop "$DEPLOYMENT_ID" --wait > "$WORK_DIR/failover-stop.out" 2>&1 || cat "$WORK_DIR/failover-stop.out"
FAILOVER_START=$SECONDS
check "gateway fails over to the remaining backend" "$(await_gateway 200)" 200
echo "Failover converged within $((SECONDS - FAILOVER_START)) s"
for n in $(seq 1 10); do http "$GATEWAY_URL/?probe=fo-$n" > /dev/null; done
check "requests after the failover on the remaining backend" \
    "$(backend_count "$WORKLOAD_ID" 'probe=fo-') $(backend_count "$SECOND_WORKLOAD_ID" 'probe=fo-')" "0 10"

"$CLI" stop "$SECOND_DEPLOYMENT_ID" --wait > /dev/null 2>&1 || true
# A stopped deployment leaves the route list, so without a running
# backend the route itself is gone.
check "route without a running backend answered 404" "$(await_gateway 404)" 404
"$CLI" restart "$SECOND_DEPLOYMENT_ID" --wait > "$WORK_DIR/restart2.out" 2>&1 || cat "$WORK_DIR/restart2.out"
check "backend started again" "$(grep -c 'WORKLOAD_START SUCCEEDED' "$WORK_DIR/restart2.out" || true)" 1
check "gateway forwards again" "$(await_gateway 200)" 200

broker() {
    curl --silent --max-time 5 --config - --output "$WORK_DIR/broker.out" --write-out '%{http_code}' \
        "$@" <<< "header = \"Authorization: Bearer $BROKER_ADMIN_TOKEN\""
}

check "broker topic created" "$(broker -X POST -H 'Content-Type: application/json' \
    -d '{"name":"release-orders","partitions":2,"owner":"release-verify"}' \
    "http://127.0.0.1:$BROKER_PORT/api/v1/topics")" 201

# ============================================================
# 8. Broker client: publish, fetch, commit, resume
# ============================================================

BROKER_URL="http://127.0.0.1:$BROKER_PORT/api/v1"
RECORDS='{"partition":0,"records":[{"eventId":"order-1","value":"b3JkZXItMQ=="},{"eventId":"order-2","value":"b3JkZXItMg=="},{"eventId":"order-3","value":"b3JkZXItMw=="}]}'

check "client publishes three records" "$(api "$BROKER_CLIENT_TOKEN" -X POST -H 'Content-Type: application/json' \
    -d "$RECORDS" "$BROKER_URL/topics/release-orders/records")" 200
check "client fetches them in order" "$(api "$BROKER_CLIENT_TOKEN" \
    "$BROKER_URL/topics/release-orders/partitions/0/records?offset=0" > /dev/null
    json '",".join(r["eventId"] for r in d["records"])')" order-1,order-2,order-3
check "client commits offset 2" "$(api "$BROKER_CLIENT_TOKEN" -X POST -H 'Content-Type: application/json' \
    -d '{"topic":"release-orders","offsets":[{"partition":0,"offset":2}]}' \
    "$BROKER_URL/groups/release-readers/offsets")" 200
check "administrator cannot read the records" "$(api "$BROKER_ADMIN_TOKEN" \
    "$BROKER_URL/topics/release-orders/partitions/0/records?offset=0")" 403

compose restart --timeout 60 message-broker > /dev/null 2>&1
compose up --detach --wait --wait-timeout 120 message-broker > /dev/null 2>&1

committed_offset() {
    api "$BROKER_CLIENT_TOKEN" "$BROKER_URL/groups/release-readers/offsets?topic=release-orders" > /dev/null
    json '[o["offset"] for o in d["offsets"] if o["partition"] == 0]'
}

check "committed offset after a broker restart" "$(committed_offset)" "[2]"
check "client resumes at the committed offset" "$(api "$BROKER_CLIENT_TOKEN" \
    "$BROKER_URL/topics/release-orders/partitions/0/records?offset=2" > /dev/null
    json '",".join(r["eventId"] for r in d["records"])')" order-3

# ============================================================
# 9. Managed database, audit and metrics
# ============================================================

PROJECT_URL="http://127.0.0.1:$SERVER_PORT/api/v1/projects/release"
check "managed database requested" "$(api "$OPERATOR_TOKEN" -X POST -H 'Content-Type: application/json' \
    -H "Idempotency-Key: $(python3 -c 'import uuid; print(uuid.uuid4())')" \
    -d '{"name":"orders","storageBytes":33554432}' "$PROJECT_URL/databases")" 202
DATABASE_ID="$(json 'd["databaseId"]' 2> /dev/null || true)"

database_status() {
    for _ in $(seq 1 120); do
        api "$OPERATOR_TOKEN" "$PROJECT_URL/databases/$DATABASE_ID" > /dev/null
        [[ "$(json 'd["status"]')" == "$1" ]] && { echo "$1"; return; }
        sleep 1
    done
    json 'd["status"]'
}

check "managed database ready" "$(database_status READY)" READY
check "credentials issued" "$(api "$OPERATOR_TOKEN" -X POST "$PROJECT_URL/databases/$DATABASE_ID/credentials")" 200
TENANT_USER="$(json 'd["username"]' 2> /dev/null || true)"
TENANT_DATABASE="$(json 'd["database"]' 2> /dev/null || true)"
TENANT_PASSWORD="$(json 'd["password"]' 2> /dev/null || true)"
rm -f "$WORK_DIR/api.out"

# Over the network address of the container, where pg_hba asks for a
# password; inside the container 127.0.0.1 is trusted.
tenant_login() {
    local address
    address="$(docker inspect --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$(container managed-postgres)")"
    docker exec -e PGPASSWORD="$TENANT_PASSWORD" "$(container managed-postgres)" \
        psql -h "$address" -U "$TENANT_USER" -d "$TENANT_DATABASE" -qtAc 'SELECT 1' 2> /dev/null || echo refused
}

check "tenant logs in with the issued password" "$(tenant_login)" 1
check "database deletion confirmed" "$(api "$OPERATOR_TOKEN" -X DELETE -H 'Content-Type: application/json' \
    -d '{"name":"orders"}' "$PROJECT_URL/databases/$DATABASE_ID")" 202
check "managed database deleted" "$(database_status DELETED)" DELETED
check "tenant login after the deletion" "$(tenant_login)" refused

api "$OPERATOR_TOKEN" "http://127.0.0.1:$SERVER_PORT/api/v1/audit/events?project=release" > /dev/null
check "audit events of the database" \
    "$(json '" ".join(sorted({e["action"] + ":" + e["outcome"] + ":" + e["actorType"] for e in d["events"] if e["action"].startswith("DATABASE_")}))')" \
    "DATABASE_CREATE:SUCCEEDED:OPERATOR DATABASE_CREDENTIALS_ISSUE:SUCCEEDED:OPERATOR DATABASE_DELETE:SUCCEEDED:OPERATOR"

check "Control Plane metrics with the monitoring token" \
    "$(api "$MONITORING_TOKEN" "http://127.0.0.1:$SERVER_PORT/api/v1/monitoring/metrics")" 200
check "Control Plane metrics name deployments" "$(grep -c '^cloudforge_' "$WORK_DIR/api.out" | awk '{print ($1 > 0) ? "yes" : "no"}')" yes
check "gateway metrics with the monitoring token" \
    "$(api "$MONITORING_TOKEN" "http://127.0.0.1:$GATEWAY_PORT/gateway/metrics")" 200
check "gateway counted forwarded requests" \
    "$(grep '^cloudforge_gateway_forwarded_total' "$WORK_DIR/api.out" | awk '{s += $NF} END {print (s > 0) ? "yes" : "no"}')" yes
check "broker metrics with the monitoring token" \
    "$(api "$MONITORING_TOKEN" "http://127.0.0.1:$BROKER_PORT/broker/metrics")" 200
check "metrics refused with the operator token" \
    "$(api "$OPERATOR_TOKEN" "http://127.0.0.1:$SERVER_PORT/api/v1/monitoring/metrics")" 401

# ============================================================
# 10. Dashboard
# ============================================================

DASHBOARD_URL="http://127.0.0.1:$DASHBOARD_PORT"
EXPECTED_CSP="default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; font-src 'self' data:; connect-src 'self'; object-src 'none'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'"

# GET with the headers in headers.out and the body in page.out
page() {
    curl --silent --max-time 5 --dump-header "$WORK_DIR/headers.out" --output "$WORK_DIR/page.out" \
        --write-out '%{http_code}' "$@" || true
}

header() {
    tr -d '\r' < "$WORK_DIR/headers.out" \
        | awk -v name="$1" 'index(tolower($0), tolower(name) ": ") == 1 {print substr($0, length(name) + 3)}'
}

body_digest() {
    sha256sum < "$WORK_DIR/page.out" | cut -c1-64
}

INDEX_DIGEST="$(sha256sum < "$DASHBOARD_DIST/index.html" | cut -c1-64)"

check "dashboard page" "$(page "$DASHBOARD_URL/")" 200
check "dashboard page is the built index.html" "$(body_digest)" "$INDEX_DIGEST"
check "dashboard page type" "$(header Content-Type)" "text/html; charset=utf-8"
check "dashboard page not cached without a check" "$(header Cache-Control)" no-cache
check "dashboard content security policy" "$(header Content-Security-Policy)" "$EXPECTED_CSP"
check "dashboard content type sniffing" "$(header X-Content-Type-Options)" nosniff
check "dashboard framing" "$(header X-Frame-Options)" DENY
check "dashboard referrer policy" "$(header Referrer-Policy)" no-referrer
check "dashboard opener policy" "$(header Cross-Origin-Opener-Policy)" same-origin
check "dashboard server version hidden" "$(header Server)" nginx

check "dashboard page of an application path" "$(page "$DASHBOARD_URL/deployments/release-check")" 200
check "application path served by index.html" "$(body_digest)" "$INDEX_DIGEST"

ASSET="$(grep -o '/assets/[^"]*\.js' "$DASHBOARD_DIST/index.html" | head -1)"
check "dashboard script" "$(page --compressed "$DASHBOARD_URL$ASSET")" 200
check "dashboard script is the built file" "$(body_digest)" "$(sha256sum < "$DASHBOARD_DIST$ASSET" | cut -c1-64)"
check "dashboard script cached for a year" "$(header Cache-Control)" "public, max-age=31536000, immutable"
check "dashboard script compressed" "$(header Content-Encoding)" gzip
check "dashboard script content security policy" "$(header Content-Security-Policy)" "$EXPECTED_CSP"
check "dashboard missing file" "$(page "$DASHBOARD_URL/assets/missing.js")" 404

check "Control Plane health through the dashboard" "$(page --compressed "$DASHBOARD_URL/api/v1/health")" 200
check "Control Plane version through the dashboard" \
    "$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["version"])' "$WORK_DIR/page.out" 2> /dev/null || true)" \
    "$PROJECT_VERSION"
check "answers of the API not compressed" "$(header Content-Encoding)" ""
check "overview through the dashboard without a token" "$(page "$DASHBOARD_URL/api/v1/overview?days=1")" 401
check "overview through the dashboard with the operator token" \
    "$(api "$OPERATOR_TOKEN" --dump-header "$WORK_DIR/headers.out" "$DASHBOARD_URL/api/v1/overview?days=1")" 200
check "overview through the dashboard not stored" "$(header Cache-Control)" no-store
check "overview through the dashboard names the node" \
    "$(json 'sum(1 for n in d["capacity"] if n["nodeName"] == "'"$NODE_NAME"'")')" 1

# Paths of the Agents, the gateway and the scraper answer the Control
# Plane directly, but never through the dashboard, in any spelling.
check "metrics directly with the monitoring token" \
    "$(api "$MONITORING_TOKEN" "http://127.0.0.1:$SERVER_PORT/api/v1/monitoring/metrics")" 200
check "metrics through the dashboard with the monitoring token" \
    "$(api "$MONITORING_TOKEN" "$DASHBOARD_URL/api/v1/monitoring/metrics")" 404
check "gateway routes through the dashboard with the gateway token" \
    "$(api "$GATEWAY_TOKEN" "$DASHBOARD_URL/api/v1/gateway/routes")" 404
for path in /api/v1/agents /api/v1/agents/heartbeat /api/v1//agents/heartbeat /api/v1/%61gents/heartbeat \
    /api/v1/gateway/../gateway/routes; do
    check "Agent and gateway path $path through the dashboard" "$(page --path-as-is "$DASHBOARD_URL$path")" 404
done

# ============================================================
# 10b. Dashboard in a browser
# ============================================================

# frontend/e2e in Chromium of the Playwright image, against the
# dashboard of this stack and the data created above. The token reaches
# the container in a file of the work directory, never on a command
# line; the screenshots go to VERIFY_RELEASE_BROWSER_OUTPUT when it is
# set, for example as a CI artifact. Playwright empties its output
# directory by removing it, which the container user cannot do to a
# mount point, so it writes to results/ inside the mount.
BROWSER_OUTPUT="${VERIFY_RELEASE_BROWSER_OUTPUT:-$WORK_DIR/browser}"
mkdir -p "$BROWSER_OUTPUT"
printf 'CLOUDFORGE_E2E_TOKEN=%s\n' "$OPERATOR_TOKEN" > "$WORK_DIR/browser.env"
chmod 600 "$WORK_DIR/browser.env"

BROWSER_EXIT=0
docker run --rm --name "$PROJECT-browser" --network host --shm-size 1g \
    --cap-drop ALL --security-opt no-new-privileges \
    --user "$(id -u):$(id -g)" --env HOME=/tmp --env CI=true \
    --env-file "$WORK_DIR/browser.env" \
    --env CLOUDFORGE_E2E_URL="$DASHBOARD_URL" \
    --env CLOUDFORGE_E2E_NODE="$NODE_NAME" \
    --env CLOUDFORGE_E2E_OUTPUT=/output/results \
    --volume "$ROOT_DIR/frontend:/work:ro" \
    --volume "$BROWSER_OUTPUT:/output" \
    --workdir /work \
    "$BROWSER_IMAGE" npx --no-install playwright test > "$WORK_DIR/browser.out" 2>&1 || BROWSER_EXIT=$?
rm -f "$WORK_DIR/browser.env"

grep -E '^\s+(✓|✘|-) ' "$WORK_DIR/browser.out" | sed 's/^ */  /' || true
[[ "$BROWSER_EXIT" == 0 ]] || tail -60 "$WORK_DIR/browser.out"
check "browser tests exit code" "$BROWSER_EXIT" 0
check "browser tests passed" \
    "$(grep -oE '^\s+[0-9]+ passed' "$WORK_DIR/browser.out" | tr -d ' ' || true)" "${BROWSER_TESTS}passed"
check "browser tests failed, flaky or skipped" \
    "$(grep -cE '^\s+[0-9]+ (failed|flaky|skipped|did not run)' "$WORK_DIR/browser.out" || true)" 0
check "browser screenshots" "$(find "$BROWSER_OUTPUT" -name '*.png' | wc -l)" "$BROWSER_SCREENSHOTS"
check "operator token in the browser output" \
    "$(grep -rlF "$OPERATOR_TOKEN" "$WORK_DIR/browser.out" "$BROWSER_OUTPUT" 2> /dev/null | wc -l)" 0

# ============================================================
# 11. Graceful stop and restart with retained state
# ============================================================

compose stop --timeout 60 control-plane gateway message-broker > /dev/null 2>&1
for service in "${SERVICES[@]}"; do
    check "$service exit code after stop" \
        "$(docker inspect --format '{{.State.ExitCode}}' "$(container "$service")")" 143
done
check "Control Plane graceful shutdown completed" \
    "$(docker logs "$(container control-plane)" 2>&1 | grep -c 'Graceful shutdown complete' || true)" 1
check "application keeps answering while the services are stopped" \
    "$(http "http://127.0.0.1:$SECOND_HOST_PORT/")" 200
check "dashboard keeps answering while the Control Plane is stopped" "$(http "$DASHBOARD_URL/")" 200
check "API through the dashboard while the Control Plane is stopped" "$(http "$DASHBOARD_URL/api/v1/health")" 502
compose stop --timeout 30 dashboard > /dev/null 2>&1
check "dashboard exit code after stop" \
    "$(docker inspect --format '{{.State.ExitCode}}' "$(container dashboard)")" 0

compose down --timeout 60 > /dev/null 2>&1
check "volumes kept by down" "$(docker volume ls --quiet | grep -c "^${PROJECT}_" || true)" 3

compose up --detach --wait --wait-timeout 240 > "$WORK_DIR/up2.out" 2>&1 \
    || { tail -20 "$WORK_DIR/up2.out"; exit 1; }

check "dashboard answers after the restart" "$(http "$DASHBOARD_URL/")" 200
check "deployment kept across the restart" \
    "$("$CLI" status "$DEPLOYMENT_ID" 2> /dev/null | grep -c "$DEPLOYMENT_ID" || true)" 1
check "broker topic kept across the restart" \
    "$(broker "http://127.0.0.1:$BROKER_PORT/api/v1/topics/release-orders")" 200
check "committed offset kept across the restart" "$(committed_offset)" "[2]"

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

"$CLI" stop "$SECOND_DEPLOYMENT_ID" --wait > "$WORK_DIR/stop.out" 2>&1 || cat "$WORK_DIR/stop.out"
check "deployment stopped after the restart" "$(grep -c 'WORKLOAD_STOP SUCCEEDED' "$WORK_DIR/stop.out" || true)" 1

# ============================================================
# 12. Secrets and cleanup
# ============================================================

check "secrets in the service logs" \
    "$(for s in postgres managed-postgres "${SERVICES[@]}" dashboard; do docker logs "$(container "$s")" 2>&1; done \
        | grep -c -e "$OPERATOR_TOKEN" -e "$GATEWAY_TOKEN" -e "$BROKER_ADMIN_TOKEN" -e "$BROKER_CLIENT_TOKEN" \
            -e "$MONITORING_TOKEN" -e "$DATABASE_PASSWORD" -e "$MANAGED_PASSWORD" -e "$PROVISIONER_PASSWORD" \
            -e "${TENANT_PASSWORD:-$OPERATOR_TOKEN}" || true)" 0

trap - EXIT
finish

check "project containers left" "$(docker ps --all --quiet --filter "label=com.docker.compose.project=$PROJECT" | wc -l)" 0
check "project volumes left" "$(docker volume ls --quiet | grep -c "^${PROJECT}_" || true)" 0
check "other containers unchanged" \
    "$(comm -3 <(sed '/^$/d' <<< "$CONTAINERS_BEFORE") <(docker ps --all --quiet --no-trunc | sort) | wc -l)" 0
check "other volumes unchanged" \
    "$(comm -3 <(sed '/^$/d' <<< "$VOLUMES_BEFORE") <(docker volume ls --quiet | sort) | wc -l)" 0

echo "release stack checks: $PASSED passed, $FAILED failed"

if (( FAILED > 0 )); then
    echo "RELEASE VERIFICATION FAILED"
    exit 1
fi

echo "============================================================"
echo "RELEASE VERIFICATION PASSED"
echo "============================================================"
