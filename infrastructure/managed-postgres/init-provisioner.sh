#!/usr/bin/env bash
# Runs once, when the data directory of the managed instance is new.
#
# Creates the restricted role that the Control Plane uses: it may
# create databases and roles, but it is no superuser and cannot read
# what projects store. PUBLIC loses access to the databases of the
# instance, so a project role reaches only its own database.
set -euo pipefail

: "${PROVISIONER_USER:?PROVISIONER_USER is required}"
: "${PROVISIONER_PASSWORD:?PROVISIONER_PASSWORD is required}"

if [[ ! "$PROVISIONER_USER" =~ ^[a-z_][a-z0-9_]{0,62}$ ]]; then
    echo "PROVISIONER_USER is not a valid role name" >&2
    exit 1
fi

# The password is read from the environment by psql, so it appears
# neither in a command line nor in a statement log.
psql -v ON_ERROR_STOP=1 \
    --username "$POSTGRES_USER" \
    --dbname postgres \
    -v provisioner="$PROVISIONER_USER" <<'SQL'
\getenv provisioner_password PROVISIONER_PASSWORD
SET password_encryption = 'scram-sha-256';
CREATE ROLE :"provisioner" LOGIN CREATEDB CREATEROLE
    NOSUPERUSER NOREPLICATION NOBYPASSRLS
    PASSWORD :'provisioner_password';
REVOKE ALL ON DATABASE postgres FROM PUBLIC;
REVOKE ALL ON DATABASE template1 FROM PUBLIC;
GRANT CONNECT ON DATABASE postgres TO :"provisioner";
-- Ends the sessions of a database that is deleted.
GRANT pg_signal_backend TO :"provisioner";
SQL
