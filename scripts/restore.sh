#!/usr/bin/env bash
# Restores a dump made by backup.sh into the Postgres database in the Docker container.
#
#   scripts/restore.sh [--container NAME] [--app-container NAME] [--yes] DUMP_FILE
#
# Defaults: database container budget-db (or BUDGET_CONTAINER), app container budget-backend (or BUDGET_APP_CONTAINER).
# REPLACES the whole database: in one transaction it drops and recreates the schema public, then restores the dump,
# so a backup made before a migration restores cleanly over a migrated database (tables of later migrations go too,
# and the next app start migrates again). If anything fails, the transaction is rolled back and the old data stays.
# Asks for confirmation unless --yes is given. Refuses while the app container runs: `docker stop budget-backend` first
# (and stop a backend started by hand).
set -euo pipefail

container="${BUDGET_CONTAINER:-budget-db}"
app_container="${BUDGET_APP_CONTAINER:-budget-backend}"
assume_yes=false
dump=""

while [ $# -gt 0 ]; do
  case "$1" in
    --container)     container="${2:?--container needs a value}"; shift 2 ;;
    --app-container) app_container="${2:?--app-container needs a value}"; shift 2 ;;
    --yes|-y)        assume_yes=true; shift ;;
    -h|--help)       sed -n '2,11p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    -*) echo "Unknown argument: $1" >&2; exit 2 ;;
    *)  if [ -n "$dump" ]; then echo "Only one dump file can be given." >&2; exit 2; fi; dump="$1"; shift ;;
  esac
done

if [ -z "$dump" ]; then
  echo "Usage: scripts/restore.sh [--container NAME] [--app-container NAME] [--yes] DUMP_FILE" >&2
  exit 2
fi
if [ ! -f "$dump" ]; then echo "Dump file not found: $dump" >&2; exit 1; fi

export MSYS_NO_PATHCONV=1
export MSYS2_ARG_CONV_EXCL='*'

# docker.exe is a Windows program: on Git Bash it needs host paths like C:/..., not /c/... or /tmp/...
host_path() { if command -v cygpath >/dev/null 2>&1; then cygpath -m "$1"; else printf %s "$1"; fi; }

running() { docker inspect --format '{{.State.Running}}' "$1" 2>/dev/null | grep -q true; }

if ! running "$container"; then
  echo "Container '$container' is not running." >&2
  exit 1
fi

if running "$app_container"; then
  echo "The app container '$app_container' is running and uses the database. Stop it first: docker stop $app_container" >&2
  echo "(start it again after the restore: docker start $app_container)" >&2
  exit 1
fi

if [ "$assume_yes" != true ]; then
  echo "This replaces ALL data in the database of container '$container' with the contents of $dump."
  read -r -p "Type 'yes' to continue: " answer
  if [ "$answer" != "yes" ]; then echo "Cancelled."; exit 1; fi
fi

tmp="/tmp/budget-restore-$$.dump"
sql="/tmp/budget-restore-$$.sql"
docker cp "$(host_path "$dump")" "$container:$tmp"
# 1. Turn the dump into SQL first, so a damaged dump fails before anything is touched.
#    --no-owner: the dump's owner is whoever made it; objects belong to the container's database user.
# 2. One transaction (psql --single-transaction, ON_ERROR_STOP: an error rolls everything back): drop and recreate
#    the schema public like a fresh database's (owner pg_database_owner, usage for everyone), then run the dump.
#    The dump recreates the pg_trgm extension, which lives in public; the container's POSTGRES_USER is a superuser.
status=0
docker exec "$container" sh -c "pg_restore --no-owner -f '$sql' '$tmp' && psql -q -X -v ON_ERROR_STOP=1 --single-transaction -U \"\$POSTGRES_USER\" -d \"\$POSTGRES_DB\" -c 'SET client_min_messages TO warning' -c 'DROP SCHEMA public CASCADE' -c 'CREATE SCHEMA public AUTHORIZATION pg_database_owner' -c 'GRANT USAGE ON SCHEMA public TO PUBLIC' -f '$sql' >/dev/null" || status=$?
docker exec "$container" rm -f "$tmp" "$sql"

if [ "$status" -ne 0 ]; then echo "Restore failed (exit code $status); the database was left unchanged." >&2; exit "$status"; fi
echo "Restore finished from: $dump"
