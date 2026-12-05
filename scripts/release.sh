#!/bin/sh
# Releases with git flow, and the two Docker images of a version (README -> "Release").
#   sh scripts/release.sh all     <x.y.z>   the whole release: start, finish, push main + develop + tag, push the images
#   sh scripts/release.sh start   <x.y.z>   release/x.y.z from develop (needs a clean tree)
#   sh scripts/release.sh finish  <x.y.z>   merge into main, tag vX.Y.Z on main, merge back into develop, build the images
#   sh scripts/release.sh image   <x.y.z>   (re)build the images of an existing tag
#   sh scripts/release.sh publish <x.y.z>   push main, develop and the tag to GitHub, then the images to ghcr.io
# `all`, `start` and `finish` refuse a version that already exists (local tag, tag on origin, image in the registry);
# `all` and `start` refuse a tree with uncommitted changes; `publish` never overwrites a published image.
# The release edits no files for the version: the app shows the container's APP_VERSION.
# Both images are built from the tag's own files (git archive), not from the working tree, as
# budget-planner-backend / budget-planner-frontend :x.y.z and :x.y (plus the same tags under $REGISTRY) with the labels
# org.opencontainers.image.version / .revision.
# Only `all` and `publish` push anything. They need `gh` signed in with the write:packages scope (README -> "Release").
set -e

REGISTRY=${REGISTRY:-ghcr.io/melonaris}
REGISTRY_HOST=${REGISTRY%%/*}
PARTS="backend frontend"   # the folders with a Dockerfile; image name budget-planner-<part>

cmd=$1
version=$2
case "$cmd" in all|start|finish|image|publish) ;; *) echo "usage: sh scripts/release.sh all|start|finish|image|publish <x.y.z>" >&2; exit 2 ;; esac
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
    git -c core.autocrlf=false -c core.eol=lf archive --format=tar "$tag:$part" | docker build \
      -t "$name:$version" -t "$name:$minor" \
      -t "$REGISTRY/$name:$version" -t "$REGISTRY/$name:$minor" \
      --label "org.opencontainers.image.version=$version" \
      --label "org.opencontainers.image.revision=$revision" -
    echo "Built $name:$version and $name:$minor."
  done
}

publish() {
  check_publish_access
  git rev-parse --verify --quiet "refs/tags/$tag" >/dev/null || { echo "No tag $tag." >&2; exit 1; }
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
}

case "$cmd" in
  start)
    need_clean_develop
    need_new_version
    git flow release start "$version"
    echo "On release/$version. Only fixes go here; then: sh scripts/release.sh finish $version"
    ;;
  finish)
    need_new_version
    git flow release finish -m "Release $version" "$version"
    build_images
    echo "Done locally; nothing is pushed. To publish: sh scripts/release.sh publish $version"
    ;;
  image)
    build_images
    ;;
  publish)
    publish
    ;;
  all)
    need_clean_develop
    check_publish_access
    registry_login
    need_new_version
    git flow release start "$version"
    git flow release finish -m "Release $version" "$version"
    build_images
    publish
    ;;
esac
