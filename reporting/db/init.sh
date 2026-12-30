#!/bin/sh
# Executed by the PostgreSQL image, only on the lab's first initialization.
set -eu
create_login() {
    role="$1"
    secret="$(cat "/run/$2/password")"
    psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
        -c "CREATE ROLE $role LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOBYPASSRLS"
    # psql's password command hashes on the client. Keep the cleartext out of SQL.
    printf '%s\n%s\n' "$secret" "$secret" | psql -X -v ON_ERROR_STOP=1 \
        -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "\\password $role"
}
create_login visit_reader reader
create_login visit_ingest writer
