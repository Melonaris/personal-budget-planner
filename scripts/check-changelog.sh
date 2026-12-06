#!/usr/bin/env bash
# Fails when a feature or hotfix branch changed app code but not CHANGELOG.md.
#
#   scripts/check-changelog.sh [base]     base defaults to develop
#   scripts/check-changelog.sh --hook     as the Claude Code Stop hook: reads the hook's JSON on stdin, prints to
#                                         stderr and exits 2 (Claude must fix it) instead of 1, and never loops
#
# Skip it for work the app's user cannot notice (refactoring, tests, tooling, docs): put the line
# `Changelog: none` into the message of one commit of the branch.
set -euo pipefail

hook=
base=develop
for arg in "$@"; do
	if [[ $arg == --hook ]]; then hook=1; else base=$arg; fi
done
fail=1
if [[ $hook ]]; then
	fail=2
	# a second stop in a row (the hook already blocked once) is let through
	if grep -q '"stop_hook_active"[[:space:]]*:[[:space:]]*true' <<<"$(cat)"; then exit 0; fi
fi

branch=$(git branch --show-current)
case $branch in feature/* | hotfix/*) ;; *) exit 0 ;; esac
git rev-parse --verify --quiet "$base" >/dev/null || exit 0

changed=$(git diff --name-only "$base"...HEAD)
# also what is not committed yet
changed+=$'\n'$(git diff --name-only HEAD; git ls-files --others --exclude-standard)

# app code the user can notice: not tests, not docs, not tooling
code=$(grep -E '^(backend/src/(main|demo)/|frontend/src/)' <<<"$changed" | grep -vE '\.spec\.ts$|/testing/' || true)
[[ -z $code ]] && exit 0
grep -qE '^CHANGELOG(\.full)?\.md$' <<<"$changed" && exit 0
git log "$base"..HEAD --format=%B | grep -qiE '^Changelog:[[:space:]]*none[[:space:]]*$' && exit 0

{
	echo "Changelog missing: this branch changes app code but not CHANGELOG.md."
	echo "Add a line under \"## [Unreleased]\" (what the user sees or can do), or, for work the user cannot notice,"
	echo "put \"Changelog: none\" into a commit message."
} >&2
exit "$fail"
