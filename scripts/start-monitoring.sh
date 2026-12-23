#!/usr/bin/env bash
# Starts Prometheus and Grafana for CloudForge on the loopback interface.
#
#   CLOUDFORGE_MONITORING_TOKEN=... GRAFANA_ADMIN_PASSWORD=... scripts/start-monitoring.sh
#
# Prometheus listens on 127.0.0.1:9090 and reads the metrics of the
# Control Plane (8080), the gateway (8090) and the broker (8091) with
# the monitoring token; it keeps 7 days and at most 1 GB. Grafana
# listens on 127.0.0.1:3000 with the admin password given here and
# no anonymous access. Both use the network of the host, so nothing
# is published on another interface. The configuration is copied
# into the containers, never bind-mounted, and the token is never
# written to the repository.
#
# scripts/stop-monitoring.sh stops and removes the two containers and
# keeps their data volumes.
set -euo pipefail

PROMETHEUS_IMAGE=prom/prometheus:v3.5.0
GRAFANA_IMAGE=grafana/grafana:12.1.1
PROMETHEUS=cloudforge-prometheus
GRAFANA=cloudforge-grafana
LABEL=com.cloudforge.monitoring=1
ROOT=$(cd "$(dirname "$0")/.." && pwd)
CONFIG=$ROOT/infrastructure/monitoring

fail() { echo "ERROR: $*" >&2; exit 2; }

[ -n "${CLOUDFORGE_MONITORING_TOKEN:-}" ] || fail "CLOUDFORGE_MONITORING_TOKEN is required"
[[ "$CLOUDFORGE_MONITORING_TOKEN" =~ ^[A-Za-z0-9_-]{43}$ ]] \
    || fail "CLOUDFORGE_MONITORING_TOKEN must have 43 base64url characters"
GRAFANA_ADMIN_PASSWORD=${GRAFANA_ADMIN_PASSWORD:-}
[ "${#GRAFANA_ADMIN_PASSWORD}" -ge 12 ] \
    || fail "GRAFANA_ADMIN_PASSWORD must have at least 12 characters"
command -v docker > /dev/null || fail "docker is required"

for name in $PROMETHEUS $GRAFANA; do
    docker container inspect "$name" > /dev/null 2>&1 \
        && fail "container $name exists; run scripts/stop-monitoring.sh first"
done
for port in 9090 3000; do
    ss -ltn 2>/dev/null | grep -q "127.0.0.1:$port \|\*:$port \|0.0.0.0:$port " \
        && fail "port $port is in use"
done

# The token and the Grafana password reach the containers through
# private temporary files, never through the container settings.
# Containers created by this run are removed again if it fails.
SECRET_DIR=$(mktemp -d)
STARTED=no
cleanup() {
    rm -rf "$SECRET_DIR"
    if [ "$STARTED" != yes ]; then
        docker rm -f $PROMETHEUS $GRAFANA > /dev/null 2>&1 || true
    fi
}
trap cleanup EXIT
chmod 700 "$SECRET_DIR"
printf '%s' "$CLOUDFORGE_MONITORING_TOKEN" > "$SECRET_DIR/monitoring-token"
chmod 444 "$SECRET_DIR/monitoring-token"
printf '%s' "$GRAFANA_ADMIN_PASSWORD" > "$SECRET_DIR/admin-password"
chmod 444 "$SECRET_DIR/admin-password"

docker create --name $PROMETHEUS --label $LABEL --network host \
    --restart unless-stopped \
    -v cloudforge_prometheus_data:/prometheus \
    $PROMETHEUS_IMAGE \
    --config.file=/etc/prometheus/prometheus.yml \
    --storage.tsdb.path=/prometheus \
    --storage.tsdb.retention.time=7d \
    --storage.tsdb.retention.size=1GB \
    --web.listen-address=127.0.0.1:9090 > /dev/null
docker cp "$CONFIG/prometheus.yml" $PROMETHEUS:/etc/prometheus/prometheus.yml > /dev/null
docker cp "$CONFIG/alerts.yml" $PROMETHEUS:/etc/prometheus/alerts.yml > /dev/null
docker cp "$SECRET_DIR/monitoring-token" $PROMETHEUS:/etc/prometheus/monitoring-token > /dev/null

docker create --name $GRAFANA --label $LABEL --network host \
    --restart unless-stopped \
    -v cloudforge_grafana_data:/var/lib/grafana \
    -e GF_SERVER_HTTP_ADDR=127.0.0.1 \
    -e GF_SERVER_HTTP_PORT=3000 \
    -e GF_SECURITY_ADMIN_USER=admin \
    -e GF_SECURITY_ADMIN_PASSWORD__FILE=/etc/grafana/admin-password \
    -e GF_AUTH_ANONYMOUS_ENABLED=false \
    -e GF_USERS_ALLOW_SIGN_UP=false \
    -e GF_ANALYTICS_REPORTING_ENABLED=false \
    -e GF_ANALYTICS_CHECK_FOR_UPDATES=false \
    -e GF_PLUGINS_PREINSTALL_DISABLED=true \
    -e GF_NEWS_NEWS_FEED_ENABLED=false \
    $GRAFANA_IMAGE > /dev/null
docker cp "$CONFIG/grafana/provisioning/." $GRAFANA:/etc/grafana/provisioning/ > /dev/null
docker cp "$CONFIG/grafana/dashboards" $GRAFANA:/etc/grafana/dashboards > /dev/null
docker cp "$SECRET_DIR/admin-password" $GRAFANA:/etc/grafana/admin-password > /dev/null

docker start $PROMETHEUS $GRAFANA > /dev/null

for _ in $(seq 1 60); do
    curl -fs http://127.0.0.1:9090/-/ready > /dev/null 2>&1 \
        && curl -fs http://127.0.0.1:3000/api/health > /dev/null 2>&1 && break
    sleep 1
done
curl -fs http://127.0.0.1:9090/-/ready > /dev/null || fail "Prometheus did not become ready"
curl -fs http://127.0.0.1:3000/api/health > /dev/null || fail "Grafana did not become ready"

STARTED=yes
echo "Prometheus: http://127.0.0.1:9090"
echo "Grafana:    http://127.0.0.1:3000 (user admin)"
