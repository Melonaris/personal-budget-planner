#!/bin/sh
# Releases with git flow, and the three Docker images of a version (README -> "Release").
#   sh scripts/release.sh all     <x.y.z>   the whole release: start, finish, push main + develop + tag, push the images, GitHub release page
#   sh scripts/release.sh start   <x.y.z>   release/x.y.z from develop (needs a clean tree)
#   sh scripts/release.sh finish  <x.y.z>   merge into main, tag vX.Y.Z on main, merge back into develop, build the images
#   sh scripts/release.sh image   <x.y.z>   (re)build the images of an existing tag
#   sh scripts/release.sh publish <x.y.z>   push main, develop and the tag to GitHub, the images to ghcr.io, then the release page
#   sh scripts/release.sh notes   <x.y.z>   only the GitHub release page of a pushed tag (if that last step failed)
# `all`, `start` and `finish` refuse a version that already exists (local tag, tag on origin, image in the registry);
# `all` and `start` refuse a tree with uncommitted changes; `publish` never overwrites a published image.
# The release edits no files for the version (the app shows the container's APP_VERSION), only CHANGELOG.md and
# CHANGELOG.full.md: on release/x.y.z their "Unreleased" entries get the version and date (one commit; CHANGELOG.full.md
# only when it has entries). The entries of CHANGELOG.md become the text of the GitHub release page (never those of
# CHANGELOG.full.md, which only the full image shows); `all`, `start`, `finish` and `publish` refuse a version without
# any.
# All images are built from the tag's own files (git archive), not from the working tree, as
# budget-planner-backend / -frontend / -frontend-full :x.y.z and :x.y (plus the same tags under $REGISTRY) with the
# labels org.opencontainers.image.version / .revision. Both frontends come from frontend/Dockerfile (targets runtime
# and runtime-full).
# Only `all` and `publish` push anything (`notes` creates only the release page). They need `gh` signed in with the write:packages scope (README -> "Release").
set -e

REGISTRY=${REGISTRY:-ghcr.io/melonaris}
REGISTRY_HOST=${REGISTRY%%/*}
PARTS="backend frontend frontend-full"   # image name budget-planner-<part>; the frontends share frontend/Dockerfile

cmd=$1
version=$2
case "$cmd" in all|start|finish|image|publish|notes) ;; *) echo "usage: sh scripts/release.sh all|start|finish|image|publish|notes <x.y.z>" >&2; exit 2 ;; esac
if ! printf '%s\n' "$version" | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+$'; then
  echo "give the version as x.y.z (no leading v), e.g. 1.3.0" >&2
  exit 2
fi
export GIT_MERGE_AUTOEDIT=no   # git flow's merges take their default messages, no editor
minor=${version%.*}
tag="v$version"

gh_cli() {
  if command -v gh >/dev/null 2>&1; then gh "$@"; else "/c/Program Files/GitHub CLI/gh.exe" "$@"; fi
}

need_clean_develop() {
  if [ "$(git branch --show-current)" != "develop" ]; then
    echo "Start from the develop branch (git checkout develop)." >&2
    exit 1
  fi
  if [ -n "$(git status --porcelain --untracked-files=no)" ]; then
    echo "The working tree has uncommitted changes; commit or set them aside first." >&2
    exit 1
  fi
}

check_publish_access() {
  if ! git remote get-url origin >/dev/null 2>&1; then
    echo "No remote 'origin'." >&2
    exit 1
  fi
  if ! gh_cli auth status 2>&1 | grep -q 'write:packages'; then
    echo "gh is not signed in with the write:packages scope. Run once:  gh auth refresh -h github.com -s write:packages" >&2
    exit 1
  fi
}

registry_login() {
  gh_cli auth token | docker login "$REGISTRY_HOST" -u "$(gh_cli api user --jq .login)" --password-stdin
}

# Is this part's image of the version in the registry? (Without a login a private image counts as absent; publish
# checks again.)
image_published() { docker manifest inspect "$REGISTRY/budget-planner-$1:$version" >/dev/null 2>&1; }

need_new_version() {
  if git rev-parse --verify --quiet "refs/tags/$tag" >/dev/null; then
    echo "Version $version already exists (tag $tag)." >&2
    exit 1
  fi
  if git remote get-url origin >/dev/null 2>&1; then
    remote_tag=$(git ls-remote --tags origin "refs/tags/$tag") || { echo "Cannot ask origin whether $tag exists." >&2; exit 1; }
    if [ -n "$remote_tag" ]; then
      echo "Version $version already exists (tag $tag on origin)." >&2
      exit 1
    fi
  fi
  for part in $PARTS; do
    if image_published "$part"; then
      echo "Version $version already exists ($REGISTRY/budget-planner-$part:$version in the registry)." >&2
      exit 1
    fi
  done
}

build_images() {
  if ! git rev-parse --verify --quiet "refs/tags/$tag" >/dev/null; then
    echo "No tag $tag." >&2
    exit 1
  fi
  revision=$(git rev-parse "$tag^{commit}")
  for part in $PARTS; do
    name="budget-planner-$part"
    echo "Building $name:$version from $tag ($revision) ..."
    # the files as committed (no CRLF conversion on Windows)
    # the frontends are built from the whole tag (their context is the repository root: the app shows CHANGELOG.md)
    case "$part" in
      frontend) tree="$tag"; dockerfile="frontend/Dockerfile"; target="runtime" ;;
      frontend-full) tree="$tag"; dockerfile="frontend/Dockerfile"; target="runtime-full" ;;
      *) tree="$tag:$part"; dockerfile="Dockerfile"; target="" ;;
    esac
    git -c core.autocrlf=false -c core.eol=lf archive --format=tar "$tree" | docker build -f "$dockerfile" \
      ${target:+--target "$target"} \
      -t "$name:$version" -t "$name:$minor" \
      -t "$REGISTRY/$name:$version" -t "$REGISTRY/$name:$minor" \
      --label "org.opencontainers.image.version=$version" \
      --label "org.opencontainers.image.revision=$revision" -
    echo "Built $name:$version and $name:$minor."
  done
}

# --- Changelog (CHANGELOG.md) and the GitHub release page ----------------------------------------------------------

# The lines under "## [<name>]" in the changelog text on stdin, up to the next "## " heading.
changelog_section() {
  awk -v h="## [$1]" '{ sub(/\r$/, "") } /^## / { on = (index($0, h) == 1); next } on' | sed '/./,$!d'
}

# notes_in <commit> <name>: that section of the changelog as committed there.
notes_in() { git show "$1:CHANGELOG.md" 2>/dev/null | changelog_section "$2"; }

# Does that section hold at least one entry (a line starting with "- ")?
has_notes() { notes_in "$1" "$2" | grep '^- ' >/dev/null; }

need_unreleased_notes() {
  if ! has_notes HEAD Unreleased; then
    echo "CHANGELOG.md has no entries under \"## [Unreleased]\": write what is new in $version there and commit it first." >&2
    exit 1
  fi
}

need_version_notes() {
  if ! has_notes "$1" "$version"; then
    echo "CHANGELOG.md on $1 has no entries under \"## [$version]\"; they become the GitHub release notes." >&2
    exit 1
  fi
}

# On release/x.y.z: what was "Unreleased" becomes this version, below a new empty "Unreleased". In CHANGELOG.md always,
# in CHANGELOG.full.md (entries about full mode) only when it has entries there.
date_changelog() {
  root="$(git rev-parse --show-toplevel)"
  files="CHANGELOG.md"
  if git show "HEAD:CHANGELOG.full.md" 2>/dev/null | changelog_section Unreleased | grep '^- ' >/dev/null; then
    files="$files CHANGELOG.full.md"
  fi
  heading="## [$version] - $(date +%Y-%m-%d)"
  for file in $files; do
    awk -v h="$heading" '{ print } /^## \[Unreleased\]/ && !done { print ""; print h; done = 1 }' \
      "$root/$file" > "$root/$file.tmp"
    mv "$root/$file.tmp" "$root/$file"
  done
  (cd "$root" && git commit -q -m "Changelog for $version" -- $files)
}

# The release page on GitHub, with the version's changelog entries as the tag has them. An existing page stays as it is.
release_page() {
  if gh_cli release view "$tag" >/dev/null 2>&1; then
    echo "The GitHub release $tag exists already; left as it is."
    return
  fi
  if ! notes_in "$tag" "$version" | gh_cli release create "$tag" --verify-tag --title "$tag" --notes-file -; then
    echo "The GitHub release page was not created. Retry only that step: sh scripts/release.sh notes $version" >&2
    exit 1
  fi
  echo "Created the GitHub release $tag."
}

# An entry merged into develop while the release was open can land under the released heading there: say so.
check_merged_changelog() {
  if [ "$(notes_in develop "$version")" != "$(notes_in "$tag" "$version")" ]; then
    echo "Check CHANGELOG.md on develop: \"## [$version]\" differs from the tag. Entries that are not in this release belong under \"## [Unreleased]\" (fix it on a feature branch)." >&2
  fi
}

publish() {
  check_publish_access
  git rev-parse --verify --quiet "refs/tags/$tag" >/dev/null || { echo "No tag $tag." >&2; exit 1; }
  need_version_notes "$tag"
  for part in $PARTS; do
    docker image inspect "$REGISTRY/budget-planner-$part:$version" >/dev/null 2>&1 || { echo "No local image $REGISTRY/budget-planner-$part:$version; run: sh scripts/release.sh image $version" >&2; exit 1; }
  done
  registry_login
  # A publish that stopped half way can be run again: only the missing images are pushed.
  missing=""
  for part in $PARTS; do
    image_published "$part" || missing="$missing $part"
  done
  if [ -z "$missing" ]; then
    echo "Version $version is already published; a published version is never overwritten." >&2
    exit 1
  fi
  echo "Pushing main, develop and $tag to origin ..."
  git push origin main develop "$tag"
  echo "Pushing the images to $REGISTRY_HOST ..."
  for part in $missing; do
    docker push "$REGISTRY/budget-planner-$part:$version"
    docker push "$REGISTRY/budget-planner-$part:$minor"
  done
  echo "Published $tag and the images$missing :$version (and :$minor) under $REGISTRY."
  release_page
}

case "$cmd" in
  start)
    need_clean_develop
    need_unreleased_notes
    need_new_version
    git flow release start "$version"
    date_changelog
    echo "On release/$version. Only fixes go here; then: sh scripts/release.sh finish $version"
    ;;
  finish)
    need_new_version
    need_version_notes "release/$version"
    git flow release finish -m "Release $version" "$version"
    check_merged_changelog
    build_images
    echo "Done locally; nothing is pushed. To publish: sh scripts/release.sh publish $version"
    ;;
  image)
    build_images
    ;;
  publish)
    publish
    ;;
  notes)
    git rev-parse --verify --quiet "refs/tags/$tag" >/dev/null || { echo "No tag $tag." >&2; exit 1; }
    need_version_notes "$tag"
    release_page
    ;;
  all)
    need_clean_develop
    need_unreleased_notes
    check_publish_access
    registry_login
    need_new_version
    git flow release start "$version"
    date_changelog
    git flow release finish -m "Release $version" "$version"
    build_images
    publish
    ;;
esac
