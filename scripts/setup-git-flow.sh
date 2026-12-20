#!/bin/sh
# One-time setup of a clone (git flow and hooks); the logic is shared and lives in release-tools.
#   sh scripts/setup-git-flow.sh
tools=${RELEASE_TOOLS:-$HOME/dev/git/tools/release-tools}
[ -f "$tools/setup-git-flow.sh" ] || { echo "release-tools not found at $tools (set RELEASE_TOOLS)." >&2; exit 1; }
exec sh "$tools/setup-git-flow.sh" "$@"
