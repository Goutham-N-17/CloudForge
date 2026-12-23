#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge command-line client
#
# Deploys, inspects, stops and restarts applications through
# the Control Plane API, and enrolls a Node Agent on this host.
# Run it without arguments for the list of commands.
#
# Environment:
#   CLOUDFORGE_URL             Control Plane address,
#                              default http://127.0.0.1:8080
#   CLOUDFORGE_OPERATOR_TOKEN  operator token, required by the
#                              deployment commands; never printed
#   CLOUDFORGE_WAIT_SECONDS    longest wait of --wait, default 180
#   CLOUDFORGE_COMPOSE_PROJECT project name of the release stack;
#                              enroll then issues the token in its
#                              Control Plane container
#
# Exit codes: 0 success, 1 refused by the Control Plane or not
# reachable, 2 invalid usage, 3 wait timed out, 4 the operation
# failed on the node.
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

BASE_URL="${CLOUDFORGE_URL:-http://127.0.0.1:8080}"
BASE_URL="${BASE_URL%/}"
WAIT_SECONDS="${CLOUDFORGE_WAIT_SECONDS:-180}"

UUID_PATTERN='^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
NAME_PATTERN='^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$'

usage() {
    cat << 'EOF'
Usage: cloudforge.sh <command> [arguments]

Commands:
  health
      Control Plane health.
  deploy --project NAME --app NAME --image IMAGE --cpu MILLICORES
         --memory MIB [--port HOST:CONTAINER] [--key UUID] [--wait]
      Deploy one container. --key repeats an earlier request
      without creating a second deployment.
  status DEPLOYMENT_ID
      Deployment, node, desired and observed state, last operation.
  stop DEPLOYMENT_ID [--wait]
      Stop the container; the resources are released once the
      node reports the stop.
  restart DEPLOYMENT_ID [--wait]
      Restart the container, or start it again after a stop.
  enroll NODE_NAME
      Issue a one-time enrollment token and start a Node Agent
      on this host with it. The token is issued in the Control
      Plane container of CLOUDFORGE_COMPOSE_PROJECT, or else with
      the packaged Control Plane jar and the POSTGRES_* variables.
  agent-stop NODE_NAME
      Stop the Node Agent started by enroll.

--wait follows the operation until the node reports it, for at
most CLOUDFORGE_WAIT_SECONDS seconds.
EOF
}

fail() {
    echo "ERROR: $2" >&2
    exit "$1"
}

require_tools() {
    local tool
    for tool in "$@"; do
        command -v "$tool" > /dev/null \
            || fail 1 "$tool is required."
    done
}

# The token is sent only over loopback or HTTPS, so that it
# never crosses a network in clear text.
require_safe_url() {
    case "$BASE_URL" in
        https://*) ;;
        http://127.0.0.1|http://127.0.0.1:*|http://localhost|http://localhost:*|http://\[::1\]|http://\[::1\]:*) ;;
        *) fail 2 "CLOUDFORGE_URL must use https or a loopback address: $BASE_URL" ;;
    esac
}

require_token() {
    [[ -n "${CLOUDFORGE_OPERATOR_TOKEN:-}" ]] \
        || fail 2 "CLOUDFORGE_OPERATOR_TOKEN is not set."
}

require_uuid() {
    [[ "$2" =~ $UUID_PATTERN ]] || fail 2 "$1 must be a UUID: $2"
}

require_integer() {
    [[ "$2" =~ ^[0-9]{1,9}$ ]] || fail 2 "$1 must be a whole number: $2"
}

new_key() {
    python3 -c 'import uuid; print(uuid.uuid4())'
}

RESPONSE_FILE=""

cleanup() {
    [[ -z "$RESPONSE_FILE" ]] || rm -f "$RESPONSE_FILE"
}

trap cleanup EXIT

# Calls the API. The Authorization header is passed to curl as
# configuration on standard input, so the token appears neither
# in the process list nor in any output. Sets HTTP_STATUS and
# leaves the body in RESPONSE_FILE.
api() {
    local method="$1" path="$2" body="${3:-}" key="${4:-}"
    local arguments=(--silent --show-error --max-time 30
        --output "$RESPONSE_FILE" --write-out '%{http_code}'
        --config - --request "$method"
        --header 'Accept: application/json')

    [[ -z "$key" ]] || arguments+=(--header "Idempotency-Key: $key")
    if [[ -n "$body" ]]; then
        arguments+=(--header 'Content-Type: application/json'
            --data-binary "$body")
    fi

    if ! HTTP_STATUS="$(
        printf 'header = "Authorization: Bearer %s"\n' \
            "$CLOUDFORGE_OPERATOR_TOKEN" \
            | curl "${arguments[@]}" "$BASE_URL$path" 2> /dev/null
    )"; then
        fail 1 "Control Plane not reachable at $BASE_URL"
    fi
}

# Prints the error code and message of a refused request.
refused() {
    python3 - "$HTTP_STATUS" "$RESPONSE_FILE" << 'EOF' >&2
import json, sys
status, path = sys.argv[1], sys.argv[2]
try:
    body = json.load(open(path, encoding="utf-8"))
    print(f"ERROR: HTTP {status} {body.get('code')}: {body.get('message')}")
except (ValueError, OSError):
    print(f"ERROR: HTTP {status}")
EOF
    exit 1
}

# Prints one deployment as aligned fields.
show() {
    python3 - "$RESPONSE_FILE" << 'EOF'
import json, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
op = d.get("lastOperation") or {}
port = "-" if d.get("hostPort") is None else f"127.0.0.1:{d['hostPort']} -> {d['containerPort']}"
rows = [
    ("Deployment", d["deploymentId"]),
    ("Application", f"{d['project']}/{d['application']} release {d['releaseNumber']}"),
    ("Image", d["image"]),
    ("Resources", f"{d['cpuMillicores']} millicores, {d['memoryMib']} MiB"),
    ("Published port", port),
    ("Workload", d["workloadId"]),
    ("Container", f"cloudforge-{d['workloadId']}"),
    ("Node", d["nodeId"]),
    ("Desired state", d["desiredState"]),
    ("Observed state", d.get("observedState") or "not reported yet"),
    ("Last operation", f"{op.get('type')} {op.get('status')}, attempts {op.get('attempts')}"
        + (f", error {op['errorCode']}" if op.get("errorCode") else "")),
]
for name, value in rows:
    print(f"{name + ':':<16} {value}")
EOF
}

operation_of() {
    python3 -c '
import json, sys
op = json.load(open(sys.argv[1], encoding="utf-8")).get("lastOperation") or {}
print(op.get("type"), op.get("status"))
' "$RESPONSE_FILE"
}

# Polls the deployment until its last operation, one of the
# given types, has finished.
await_operation() {
    local id="$1"; shift
    local deadline=$((SECONDS + WAIT_SECONDS)) type status expected

    while (( SECONDS < deadline )); do
        api GET "/api/v1/deployments/$id"
        [[ "$HTTP_STATUS" == 200 ]] || refused
        read -r type status <<< "$(operation_of)"
        for expected in "$@"; do
            [[ "$type" == "$expected" ]] || continue
            case "$status" in
                SUCCEEDED) show; return 0 ;;
                FAILED|CANCELLED|EXPIRED)
                    show
                    fail 4 "$type ended $status." ;;
            esac
        done
        sleep 1
    done

    show
    fail 3 "Not finished after $WAIT_SECONDS seconds; check again with: cloudforge.sh status $id"
}

command_health() {
    require_tools curl
    local status
    status="$(curl --silent --max-time 10 --output /dev/null \
        --write-out '%{http_code}' "$BASE_URL/actuator/health/readiness" || true)"
    if [[ "$status" == 200 ]]; then
        echo "Control Plane ready at $BASE_URL"
    elif [[ "$status" == 000 ]]; then
        fail 1 "Control Plane not reachable at $BASE_URL"
    else
        fail 1 "Control Plane not ready at $BASE_URL: HTTP $status"
    fi
}

command_deploy() {
    local project="" app="" image="" cpu="" memory="" port="" key="" wait=no
    while (( $# )); do
        case "$1" in
            --project) project="${2:-}"; shift 2 || fail 2 "--project needs a value" ;;
            --app) app="${2:-}"; shift 2 || fail 2 "--app needs a value" ;;
            --image) image="${2:-}"; shift 2 || fail 2 "--image needs a value" ;;
            --cpu) cpu="${2:-}"; shift 2 || fail 2 "--cpu needs a value" ;;
            --memory) memory="${2:-}"; shift 2 || fail 2 "--memory needs a value" ;;
            --port) port="${2:-}"; shift 2 || fail 2 "--port needs a value" ;;
            --key) key="${2:-}"; shift 2 || fail 2 "--key needs a value" ;;
            --wait) wait=yes; shift ;;
            *) fail 2 "Unknown argument: $1" ;;
        esac
    done

    [[ "$project" =~ $NAME_PATTERN ]] \
        || fail 2 "--project must be 1 to 63 lowercase letters, digits or inner hyphens"
    [[ "$app" =~ $NAME_PATTERN ]] \
        || fail 2 "--app must be 1 to 63 lowercase letters, digits or inner hyphens"
    [[ "$image" =~ ^[a-z0-9./_:@-]+$ && "$image" != *://* ]] \
        || fail 2 "--image must be an image reference such as nginx:alpine"
    require_integer --cpu "$cpu"
    require_integer --memory "$memory"

    local ports="" host container
    if [[ -n "$port" ]]; then
        [[ "$port" =~ ^([0-9]{1,5}):([0-9]{1,5})$ ]] \
            || fail 2 "--port must be HOST:CONTAINER, for example 18080:80"
        host="${BASH_REMATCH[1]}"; container="${BASH_REMATCH[2]}"
        (( host >= 1 && host <= 65535 && container >= 1 && container <= 65535 )) \
            || fail 2 "--port numbers must be 1 to 65535"
        ports=",\"hostPort\":$host,\"containerPort\":$container"
    fi
    if [[ -n "$key" ]]; then
        require_uuid --key "$key"
    else
        key="$(new_key)"
    fi

    local body
    body="{\"project\":\"$project\",\"application\":\"$app\",\"image\":\"$image\",\"cpuMillicores\":$cpu,\"memoryMib\":$memory$ports}"

    api POST /api/v1/deployments "$body" "$key"
    case "$HTTP_STATUS" in
        201) echo "Deployment accepted (Idempotency-Key $key)" ;;
        200) echo "Same request as before (Idempotency-Key $key)" ;;
        *) refused ;;
    esac

    if [[ "$wait" == yes ]]; then
        local id
        id="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["deploymentId"])' "$RESPONSE_FILE")"
        await_operation "$id" WORKLOAD_START
    else
        show
    fi
}

command_status() {
    [[ $# == 1 ]] || fail 2 "Usage: cloudforge.sh status DEPLOYMENT_ID"
    require_uuid DEPLOYMENT_ID "$1"
    api GET "/api/v1/deployments/$1"
    [[ "$HTTP_STATUS" == 200 ]] || refused
    show
}

command_change() {
    local action="$1" id="${2:-}" wait=no
    [[ -n "$id" ]] || fail 2 "Usage: cloudforge.sh $action DEPLOYMENT_ID [--wait]"
    require_uuid DEPLOYMENT_ID "$id"
    shift 2
    while (( $# )); do
        case "$1" in
            --wait) wait=yes; shift ;;
            *) fail 2 "Unknown argument: $1" ;;
        esac
    done

    api POST "/api/v1/deployments/$id/$action" "" "$(new_key)"
    [[ "$HTTP_STATUS" == 202 ]] || refused
    echo "${action^} accepted"

    if [[ "$wait" == yes ]]; then
        if [[ "$action" == stop ]]; then
            await_operation "$id" WORKLOAD_STOP
        else
            await_operation "$id" WORKLOAD_RESTART WORKLOAD_START
        fi
    else
        show
    fi
}

find_jar() {
    local pattern="$1" found
    found="$(compgen -G "$ROOT_DIR/$pattern" | grep -v -- '-original\|-sources' | head -1 || true)"
    [[ -n "$found" ]] || fail 1 "No $pattern; run ./mvnw -B clean package -DskipTests first."
    printf '%s' "$found"
}

agent_home() {
    printf '%s' "${CLOUDFORGE_AGENT_HOME:-$HOME/.cloudforge/agent-$1}"
}

command_enroll() {
    [[ $# == 1 && "$1" =~ $NAME_PATTERN ]] \
        || fail 2 "Usage: cloudforge.sh enroll NODE_NAME (lowercase letters, digits, hyphens)"
    require_tools java
    local name="$1" home issuer agent_jar
    if [[ -n "${CLOUDFORGE_COMPOSE_PROJECT:-}" ]]; then
        require_tools docker
        [[ "$CLOUDFORGE_COMPOSE_PROJECT" =~ ^[a-z0-9][a-z0-9_-]*$ ]] \
            || fail 2 "CLOUDFORGE_COMPOSE_PROJECT is not a Compose project name."
        issuer=(docker exec "$CLOUDFORGE_COMPOSE_PROJECT-control-plane-1"
            java -jar /opt/cloudforge/control-plane.jar)
    else
        [[ -n "${POSTGRES_PASSWORD:-}" ]] \
            || fail 2 "POSTGRES_PASSWORD of the Control Plane database is not set."
        issuer=(java -jar "${CLOUDFORGE_CONTROL_PLANE_JAR:-$(find_jar 'control-plane/target/control-plane-*.jar')}")
    fi
    home="$(agent_home "$name")"
    agent_jar="${CLOUDFORGE_AGENT_JAR:-$(find_jar 'node-agent/target/node-agent-*.jar')}"

    if [[ -f "$home/agent.pid" ]] && kill -0 "$(cat "$home/agent.pid")" 2> /dev/null; then
        fail 2 "An Agent for $name is already running (PID $(cat "$home/agent.pid"))."
    fi
    mkdir -p "$home"
    chmod 700 "$home"

    # The token goes from the issuing command straight into the
    # environment of the Agent; it is not printed or stored.
    local token
    token="$("${issuer[@]}" \
        --spring.main.web-application-type=none \
        --cloudforge.operator.command=issue-enrollment-token \
        --cloudforge.operator.description="cli-$name" \
        --cloudforge.operator.lifetime-minutes=15 2> /dev/null \
        | sed -n 's/^Enrollment token: //p')" || true
    [[ -n "$token" ]] || fail 1 "No enrollment token was issued; check the Control Plane database settings."

    env -u CLOUDFORGE_OPERATOR_TOKEN \
        CLOUDFORGE_CONTROL_PLANE_URL="$BASE_URL" \
        CLOUDFORGE_AGENT_HOME="$home" \
        CLOUDFORGE_NODE_NAME="$name" \
        CLOUDFORGE_ENROLLMENT_TOKEN="$token" \
        nohup java -jar "$agent_jar" >> "$home/agent.log" 2>&1 < /dev/null &
    echo $! > "$home/agent.pid"
    unset token

    local deadline=$((SECONDS + WAIT_SECONDS))
    while (( SECONDS < deadline )); do
        if grep -q 'Workload inventory accepted.*reconciliationRequired=false' "$home/agent.log" 2> /dev/null; then
            echo "Agent $name enrolled (PID $(cat "$home/agent.pid"), log $home/agent.log)"
            return 0
        fi
        kill -0 "$(cat "$home/agent.pid")" 2> /dev/null \
            || fail 1 "The Agent stopped; see $home/agent.log"
        sleep 1
    done
    fail 3 "The Agent did not report to the Control Plane in $WAIT_SECONDS seconds; see $home/agent.log"
}

command_agent_stop() {
    [[ $# == 1 && "$1" =~ $NAME_PATTERN ]] \
        || fail 2 "Usage: cloudforge.sh agent-stop NODE_NAME"
    local home pid
    home="$(agent_home "$1")"
    [[ -f "$home/agent.pid" ]] || fail 2 "No Agent was started for $1."
    pid="$(cat "$home/agent.pid")"
    if kill -0 "$pid" 2> /dev/null; then
        kill -TERM "$pid"
        for _ in $(seq 1 100); do
            kill -0 "$pid" 2> /dev/null || break
            sleep 0.2
        done
        kill -0 "$pid" 2> /dev/null && fail 1 "Agent $pid did not stop in 20 seconds."
    fi
    rm -f "$home/agent.pid"
    echo "Agent $1 stopped; its identity stays in $home"
}

main() {
    local command="${1:-}"
    [[ -n "$command" ]] || { usage; exit 2; }
    shift

    [[ "$WAIT_SECONDS" =~ ^[0-9]{1,5}$ ]] \
        || fail 2 "CLOUDFORGE_WAIT_SECONDS must be a whole number of seconds."

    case "$command" in
        help|-h|--help) usage; return 0 ;;
        health) require_safe_url; command_health ;;
        deploy|status|stop|restart)
            require_tools curl python3
            require_safe_url
            require_token
            RESPONSE_FILE="$(mktemp)"
            case "$command" in
                deploy) command_deploy "$@" ;;
                status) command_status "$@" ;;
                *) command_change "$command" "$@" ;;
            esac ;;
        enroll) require_safe_url; command_enroll "$@" ;;
        agent-stop) command_agent_stop "$@" ;;
        *) usage >&2; fail 2 "Unknown command: $command" ;;
    esac
}

main "$@"
