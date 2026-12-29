#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge event broker consumer demonstration
#
# Starts the packaged broker with a temporary data directory,
# publishes ten orders and consumes them with two groups. One
# consumer is ended before it processes a record, one after it
# processed records but before it committed them, and one after
# its commit. The broker is then killed and started again. The
# script checks what every group received and fails when a record
# is lost, an effect is applied twice or a group affects another.
#
# Prerequisites:
# - ./mvnw -B clean package -DskipTests has been run.
# - The temporary directory is on a local Linux file system.
#
# Docker and PostgreSQL are not used. The script removes only the
# temporary directory it created and stops only its own broker.
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

BROKER_JAR="$(compgen -G "$ROOT_DIR/message-broker/target/message-broker-*.jar" | grep -v original | head -1 || true)"
PORT="${DEMO_BROKER_PORT:-18091}"

export BASE_URL="http://127.0.0.1:$PORT"

# ============================================================
# 1. Environment validation
# ============================================================

echo "============================================================"
echo "CLOUDFORGE EVENT BROKER CONSUMER DEMONSTRATION"
echo "============================================================"

for tool in java curl python3 openssl basenc sha256sum; do
    if ! command -v "$tool" > /dev/null; then
        echo "ERROR: $tool is required."
        exit 1
    fi
done

if [[ ! -r "$BROKER_JAR" ]]; then
    echo "ERROR: Missing $BROKER_JAR"
    echo "Run ./mvnw -B clean package -DskipTests first."
    exit 1
fi

if curl --silent --max-time 2 --output /dev/null "$BASE_URL/broker/health"; then
    echo "ERROR: Port $PORT is in use. Set DEMO_BROKER_PORT."
    exit 1
fi

WORK_DIR="$(mktemp -d -t cloudforge-broker-demo-XXXXXX)"
chmod 700 "$WORK_DIR"
export WORK_DIR

BROKER_PID=""

finish() {
    if [[ -n "$BROKER_PID" ]] && kill -0 "$BROKER_PID" 2> /dev/null; then
        kill -TERM "$BROKER_PID"
        wait "$BROKER_PID" 2> /dev/null || true
    fi
    rm -rf "$WORK_DIR"
}

trap finish EXIT

# ============================================================
# 2. Broker
# ============================================================

# Only the hashes reach the broker; the tokens are never printed
# or written to a file.
ADMIN_TOKEN="$(openssl rand 32 | basenc --base64url | tr -d '=')"
CLIENT_TOKEN="$(openssl rand 32 | basenc --base64url | tr -d '=')"
export ADMIN_TOKEN CLIENT_TOKEN

hash_of() {
    printf '%s' "$1" | sha256sum | cut -d' ' -f1
}

start_broker() {
    CLOUDFORGE_BROKER_PORT="$PORT" \
    CLOUDFORGE_BROKER_DATA_DIR="$WORK_DIR/data" \
    CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH="$(hash_of "$ADMIN_TOKEN")" \
    CLOUDFORGE_BROKER_CLIENTS="shop=$(hash_of "$CLIENT_TOKEN")" \
        env -u ADMIN_TOKEN -u CLIENT_TOKEN \
        java -jar "$BROKER_JAR" >> "$WORK_DIR/broker.log" 2>&1 &
    BROKER_PID=$!

    for _ in $(seq 1 120); do
        if curl --silent --fail --max-time 2 --output /dev/null "$BASE_URL/broker/health"; then
            return 0
        fi
        if ! kill -0 "$BROKER_PID" 2> /dev/null; then
            break
        fi
        sleep 0.25
    done

    echo "ERROR: The broker did not start:"
    cat "$WORK_DIR/broker.log"
    exit 1
}

start_broker
echo "Broker started at $BASE_URL"

# ============================================================
# 3. Consumer
# ============================================================

cat > "$WORK_DIR/broker_client.py" << 'PYTHON'
"""Publishes orders and runs the consumer loop of one group.

The consumer reads from the committed offset, processes every
record and only then commits the next offset. A crash before the
commit delivers the open batch again, so processing is idempotent:
an order is applied once per event ID. The line written to the
effects file is both the effect and the note that it happened, so
a crash leaves both or neither.
"""
import base64
import json
import os
import sys
import urllib.request

BASE = os.environ["BASE_URL"] + "/api/v1"
WORK = os.environ["WORK_DIR"]
BATCH = 4


def call(path, token, body=None):
    request = urllib.request.Request(BASE + path, headers={"Authorization": "Bearer " + os.environ[token]})
    if body is not None:
        request.data = json.dumps(body).encode()
        request.add_header("Content-Type", "application/json")
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def lines(group, kind):
    path = f"{WORK}/{group}.{kind}"
    if not os.path.exists(path):
        return []
    with open(path) as file:
        return file.read().split()


def append(group, kind, line):
    with open(f"{WORK}/{group}.{kind}", "a") as file:
        file.write(line + "\n")


def publish(first, last):
    for number in range(first, last + 1):
        value = base64.b64encode(json.dumps({"order": number}).encode()).decode()
        call("/topics/orders/records", "CLIENT_TOKEN",
             {"records": [{"eventId": f"order-{number}", "value": value}]})


def committed(group):
    offsets = call(f"/groups/{group}/offsets?topic=orders", "CLIENT_TOKEN")["offsets"]
    return offsets[0]["offset"] if offsets else 0


def consume(group, crash, at):
    applied = set(lines(group, "effects"))
    offset = committed(group)
    while True:
        batch = call(f"/topics/orders/partitions/0/records?offset={offset}&maxRecords={BATCH}", "CLIENT_TOKEN")
        if not batch["records"]:
            return
        for record in batch["records"]:
            if crash == "before-processing" and record["offset"] == at:
                os._exit(9)
            append(group, "attempts", record["eventId"])
            if record["eventId"] not in applied:
                applied.add(record["eventId"])
                append(group, "effects", record["eventId"])
            if crash == "before-commit" and record["offset"] == at:
                os._exit(9)
        call(f"/groups/{group}/offsets", "CLIENT_TOKEN",
             {"topic": "orders", "offsets": [{"partition": 0, "offset": batch["nextOffset"]}]})
        if crash == "after-commit" and offset <= at < batch["nextOffset"]:
            os._exit(9)
        offset = batch["nextOffset"]


def check(group, offset, *attempts):
    expected = [f"order-{number}" for number in attempts]
    seen = lines(group, "attempts")
    once = list(dict.fromkeys(expected))
    state = committed(group)
    print(f"  {group}: committed offset {state}, processed {len(seen)} times, "
          f"{len(lines(group, 'effects'))} orders applied")
    if state != offset or seen != expected or lines(group, "effects") != once:
        sys.exit(f"ERROR: unexpected progress of {group}: {seen}")


command, arguments = sys.argv[1], sys.argv[2:]

if command == "create":
    call("/topics", "ADMIN_TOKEN", {"name": "orders", "partitions": 1, "owner": "shop"})
elif command == "publish":
    publish(int(arguments[0]), int(arguments[1]))
elif command == "consume":
    consume(arguments[0], arguments[1] if len(arguments) > 1 else None,
            int(arguments[2]) if len(arguments) > 2 else -1)
elif command == "check":
    check(arguments[0], int(arguments[1]), *map(int, arguments[2:]))
PYTHON

client() {
    python3 "$WORK_DIR/broker_client.py" "$@"
}

crash() {
    local code=0

    client consume "$@" || code=$?

    if [[ "$code" -ne 9 ]]; then
        echo "ERROR: The consumer should have crashed, but ended with $code."
        exit 1
    fi
}

# ============================================================
# 4. Demonstration
# ============================================================

client create
client publish 0 9
echo "Published orders 0 to 9; consumers read four at a time"

echo "Crash before processing order 1: nothing was committed"
crash readers before-processing 1
client check readers 0 0

echo "Crash after processing orders 0 to 3, before the commit: they come again"
crash readers before-commit 3
client check readers 0 0 0 1 2 3

echo "Crash after the commit: orders 0 to 3 do not come again"
crash readers after-commit 0
client check readers 4 0 0 1 2 3 0 1 2 3

echo "Another group reads every order and does not move the first one"
client consume audit
client check audit 10 0 1 2 3 4 5 6 7 8 9
client check readers 4 0 0 1 2 3 0 1 2 3

echo "The broker is killed and started again"
kill -KILL "$BROKER_PID"
wait "$BROKER_PID" 2> /dev/null || true
start_broker

echo "The first group continues from its committed offset"
client consume readers
client check readers 10 0 0 1 2 3 0 1 2 3 4 5 6 7 8 9
client check audit 10 0 1 2 3 4 5 6 7 8 9

echo "============================================================"
echo "DEMONSTRATION PASSED"
echo "Delivery is at least once: order 0 was processed three"
echo "times, and the event ID kept its effect single."
echo "============================================================"
