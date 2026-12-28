# CloudForge Operations

This guide covers running the release on one Linux host: the release
stack of infrastructure/release/compose.yml (platform PostgreSQL,
Control Plane, gateway, message broker and, optionally, the managed
PostgreSQL) and a Node Agent started on the host. Startup is in the
README section "Release Startup"; published images and rollback in
"Published images and rollback". Every behavior described here is
checked by a script named in its section.

## Configuration

The stack reads infrastructure/release/.env, copied from
.env.example. A missing required value stops Compose before anything
starts, naming the variable. The services store only SHA-256 hashes of
tokens; the tokens stay with their clients.

| Setting | Default | Meaning |
|---|---|---|
| CLOUDFORGE_IMAGE_PREFIX, CLOUDFORGE_VERSION | ghcr.io/goutham-n-17/cloudforge, 1.0.0 | Image names: PREFIX-SERVICE:VERSION |
| POSTGRES_PASSWORD | required | Password of the platform database |
| CLOUDFORGE_RELEASE_DB_PORT | 5435 | Platform PostgreSQL on 127.0.0.1 |
| CLOUDFORGE_SERVER_PORT | 8080 | Control Plane on 127.0.0.1 |
| CLOUDFORGE_OPERATOR_TOKEN_HASH | required | Hash of the operator token of scripts/cloudforge.sh and the operator API |
| CLOUDFORGE_GATEWAY_TOKEN_HASH, CLOUDFORGE_GATEWAY_TOKEN | required | The token the gateway presents to read routes, and its hash for the Control Plane |
| CLOUDFORGE_GATEWAY_PORT | 8090 | Gateway on 127.0.0.1 |
| CLOUDFORGE_BROKER_PORT | 8091 | Broker on 127.0.0.1 |
| CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH | required | Hash of the broker administrator token, which manages topics |
| CLOUDFORGE_BROKER_CLIENTS | empty | Broker clients as id=hash,id=hash; a client owns the topics created for it |
| CLOUDFORGE_MONITORING_TOKEN_HASH | empty | Hash of the token for the metrics of the three services; empty refuses every metrics request |
| CLOUDFORGE_PROVISIONING_ENABLED | false | Managed databases; needs --profile managed and both passwords below |
| CLOUDFORGE_PROVISIONING_MAX_ATTEMPTS | 8 | Attempts of one database before FAILED, 1 to 100 |
| MANAGED_POSTGRES_PASSWORD, CLOUDFORGE_PROVISIONER_PASSWORD | empty | Superuser of the managed PostgreSQL, and the provisioner role the Control Plane uses |
| CLOUDFORGE_RELEASE_MANAGED_PORT | 5436 | Managed PostgreSQL on 127.0.0.1 |

The services read the hashes when they start: to change a token, put
the hash of a new token in .env and recreate the service that reads it
with up -d --wait. Project tokens are revoked through
DELETE /api/v1/projects/{project}/tokens/{tokenId}.

Every service listens on 127.0.0.1 only and no container mounts the
Docker socket (scripts/verify-release.sh). Put a TLS proxy in front
before exposing anything beyond the host; the release has no TLS of
its own.

## Health

| Probe | Healthy | Meaning when not |
|---|---|---|
| GET /actuator/health/liveness | 200 | The Control Plane process is stuck; restart it |
| GET /actuator/health/readiness | 200 | 503 while the platform database cannot be reached; it returns to 200 by itself |
| GET /gateway/health | 200 | The gateway is not serving |
| GET /broker/health | 200 | The broker is not serving; the body also names partitions that refuse appends |

Node and workload health are in the deployment API and the metrics,
not in these probes. docker compose ps shows the health of every
container.

## Failures and recovery

Measured by scripts/verify-faults.sh on this host, two runs each (D7.06
in DEVELOPMENT_PROGRESS):

| Failure | What happens | Recovery measured |
|---|---|---|
| Node Agent killed | Workloads keep running; the node becomes UNREACHABLE 60 s after its last heartbeat (52 to 56 s); new commands wait | Restart the Agent with the same CLOUDFORGE_AGENT_HOME: reconciled in 1 to 2 s, the waiting command completed 3 to 4 s later, no new enrollment |
| Workload container removed or killed outside CloudForge | Reported ABSENT or EXITED at the next status report, 13 to 16 s | Killed: restart starts the same container again. Removed: stop completes and releases its reservation |
| Control Plane killed | Workloads keep answering; the gateway keeps its last routes | Healthy 16 s after its start; the node is READY with its next heartbeat, 0 to 8 s |
| Gateway killed | Requests through it are refused; workloads answer on their own ports | Forwarding 8 s after its start |
| Every backend of a route failing | 503 NO_HEALTHY_BACKEND after 3 s | Forwarding 3 s after a backend recovers |
| Broker killed while writing | An incomplete record at the end of a log is removed at the next start | Healthy 7 s after its start; committed records and offsets kept |
| Managed PostgreSQL down | Requests wait in REQUESTED without spending attempts | READY 7 to 8 s after the server is back |
| Managed server refusing CREATE DATABASE | FAILED with SERVER_ERROR after the configured attempts | Delete the database and request it again |

The three services restart at most five times after a failure, so an
invalid setting ends with its exit code instead of a restart loop;
PostgreSQL restarts unless stopped. After a host restart start the
stack again with up -d --wait, then the Agent.

## Backup and restore

The platform database holds nodes, deployments, commands, projects,
tokens, managed database records and audit events. Back it up with the
stack running:

```bash
docker compose --env-file infrastructure/release/.env \
    -f infrastructure/release/compose.yml \
    exec -T postgres pg_dump -U cloudforge --clean --if-exists cloudforge > backup.sql
```

To restore, stop control-plane and gateway, load the file with
exec -T postgres psql -U cloudforge -d cloudforge -v ON_ERROR_STOP=1
< backup.sql, then up -d --wait. scripts/verify-release.sh takes such
a backup, empties the database, restores it and checks that the
deployment is back.

Limitations of the release:

- Only the platform database has a tested backup procedure. The
  broker data (volume broker_data), the managed PostgreSQL (volume
  managed_data) and the data inside workload containers have none.
- A restore returns the platform to the time of the backup:
  deployments made later are unknown to it, and their containers
  are untracked by the inventory rules of D3.10, so the node receives
  no new workloads until they are removed.
- Migrations only move forward: a backup taken before an upgrade is
  the way back to the earlier images.

## Safe cleanup

| Goal | Command, after docker compose --env-file infrastructure/release/.env -f infrastructure/release/compose.yml | Data |
|---|---|---|
| Stop | stop, or down | Kept in the volumes |
| Start again | up -d --wait | Kept |
| Remove everything | down --volumes | Platform database, broker data and managed databases deleted |

Workload containers belong to the Agent, not to Compose: stop the
deployments through the CLI or API before removing the stack, and stop
the Agent with scripts/cloudforge.sh agent-stop NODE_NAME. Its identity
stays in CLOUDFORGE_AGENT_HOME (default ~/.cloudforge/agent-NODE_NAME);
deleting that directory means the host has to be enrolled again as a
new node. The verification and demonstration scripts use their own
project names, ports and volumes and remove only what they created.

## Logs and audit

Services log JSON lines with the request ID of each request; secrets
are never logged (checked by verify-release.sh and demo-release.sh).
docker compose logs SERVICE shows them. Creating a managed database,
issuing its credentials, deleting it and issuing a project token are
audit events, read with GET /api/v1/audit/events and the operator
token.
