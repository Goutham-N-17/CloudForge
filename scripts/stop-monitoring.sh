#!/usr/bin/env bash
# Stops and removes the Prometheus and Grafana containers that
# scripts/start-monitoring.sh created. Their data volumes
# cloudforge_prometheus_data and cloudforge_grafana_data are kept.
set -euo pipefail

for name in cloudforge-prometheus cloudforge-grafana; do
    if ! docker container inspect "$name" > /dev/null 2>&1; then
        echo "$name: not present"
        continue
    fi
    # Only containers that the start script labelled are removed.
    if [ "$(docker container inspect -f '{{index .Config.Labels "com.cloudforge.monitoring"}}' "$name")" != 1 ]; then
        echo "ERROR: $name was not created by scripts/start-monitoring.sh" >&2
        exit 2
    fi
    docker rm -f "$name" > /dev/null
    echo "$name: removed"
done
