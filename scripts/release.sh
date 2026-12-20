#!/bin/sh
# Releases this project; the logic is shared and lives in release-tools. Settings: release.conf.
#   sh scripts/release.sh all|start|finish|image|publish|notes <x.y.z>
tools=${RELEASE_TOOLS:-$HOME/dev/git/tools/release-tools}
[ -f "$tools/release.sh" ] || { echo "release-tools not found at $tools (set RELEASE_TOOLS)." >&2; exit 1; }
exec sh "$tools/release.sh" "$@"
