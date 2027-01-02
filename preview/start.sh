#!/bin/bash
set -euo pipefail
# All data is fictional; this only uses a fresh, container-local PostgreSQL.
# Fail closed if run without the clearly isolated preview flag.
test "${KITCHENPULSE_ISOLATED_PREVIEW:-}" = "true"
test -n "${BOOTSTRAP_ADMIN_PASSWORD:-}"
export BOOTSTRAP_ADMIN_EMAIL=preview-admin@example.test
export ASSISTANT_GEMINI_ENABLED="${ASSISTANT_GEMINI_ENABLED:-false}"
# The API key is supplied exclusively as a Render secret. No key or restaurant records in code.
if [ "$ASSISTANT_GEMINI_ENABLED" != "true" ]; then unset GEMINI_API_KEY; fi
export JWT_SECRET="$(head -c 48 /dev/urandom | base64 -w0)"
export DB_URL=jdbc:postgresql://127.0.0.1:5433/kitchenpulse_preview
export DB_USERNAME=postgres
export DB_PASSWORD="$(head -c 24 /dev/urandom | base64 -w0)"
PG_BIN="$(find /usr/lib/postgresql -name initdb -print -quit | xargs dirname)"
PGDATA="$(mktemp -d /tmp/kp-preview-pg.XXXXXX)"
PWFILE="$(mktemp /tmp/kp-preview-pw.XXXXXX)"
printf '%s\n' "$DB_PASSWORD" > "$PWFILE"
chown postgres:postgres "$PWFILE" "$PGDATA"
chmod 600 "$PWFILE"
runuser -u postgres -- "$PG_BIN/initdb" -D "$PGDATA" --auth-local=peer --auth-host=scram-sha-256 --pwfile="$PWFILE" >/dev/null
rm -f "$PWFILE"
runuser -u postgres -- "$PG_BIN/pg_ctl" -D "$PGDATA" -l "$PGDATA/log" -o "-h 127.0.0.1 -p 5433 -c shared_buffers=16MB -c max_connections=12 -c work_mem=1MB" -w start
PGPASSWORD="$DB_PASSWORD" "$PG_BIN/createdb" -h 127.0.0.1 -p 5433 -U postgres kitchenpulse_preview
export SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=3
export SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE=1
export SERVER_TOMCAT_THREADS_MAX=12
export SERVER_TOMCAT_THREADS_MIN_SPARE=2
export MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE=health
exec setpriv --reuid=10001 --regid="$(id -g appuser)" --init-groups java -Xms64m -Xmx192m -XX:MaxMetaspaceSize=160m -XX:ActiveProcessorCount=2 -Xss512k -jar /app/app.jar
