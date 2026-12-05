#!/usr/bin/env bash
# Backs up the Postgres database in the Docker container into a timestamped custom-format dump (pg_dump -Fc).
#
#   scripts/backup.sh [--container NAME] [--out-dir DIR]
#
# Defaults: container budget-db, output directory backups/ (git-ignored). Also settable with BUDGET_CONTAINER and
# BUDGET_BACKUP_DIR. The dump is written inside the container and copied out with `docker cp`, so no shell redirect
# touches the binary data (works the same from Git Bash, WSL, Linux and macOS). The database user and name are
# read from the container's own environment; no credentials are passed or printed.
set -euo pipefail

container="${BUDGET_CONTAINER:-budget-db}"
out_dir="${BUDGET_BACKUP_DIR:-backups}"

while [ $# -gt 0 ]; do
  case "$1" in
    --container) container="${2:?--container needs a value}"; shift 2 ;;
    --out-dir)   out_dir="${2:?--out-dir needs a value}"; shift 2 ;;
    -h|--help)   sed -n '2,9p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "Unknown argument: $1" >&2; exit 2 ;;
  esac
done

# Git Bash on Windows rewrites paths that start with / in arguments; the paths below are container paths.
export MSYS_NO_PATHCONV=1
export MSYS2_ARG_CONV_EXCL='*'

# docker.exe is a Windows program: on Git Bash it needs host paths like C:/..., not /c/... or /tmp/...
host_path() { if command -v cygpath >/dev/null 2>&1; then cygpath -m "$1"; else printf %s "$1"; fi; }

if ! docker inspect --format '{{.State.Running}}' "$container" 2>/dev/null | grep -q true; then
  echo "Container '$container' is not running." >&2
  exit 1
fi

mkdir -p "$out_dir"
file="$out_dir/budget-$(date +%Y%m%d-%H%M%S).dump"
tmp="/tmp/budget-backup-$$.dump"

docker exec "$container" sh -c "pg_dump -U \"\$POSTGRES_USER\" -d \"\$POSTGRES_DB\" -Fc -f '$tmp'"
docker cp "$container:$tmp" "$(host_path "$file")"
docker exec "$container" rm -f "$tmp"

echo "Backup written: $file ($(wc -c < "$file" | tr -d ' ') bytes)"
