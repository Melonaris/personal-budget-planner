#!/bin/sh
# One-time setup of a clone for git flow (README -> "Git workflow"). Safe to run again. Local config only.
# Run from the repository root:  sh scripts/setup-git-flow.sh
set -e
git config gitflow.branch.master main
git config gitflow.branch.develop develop
git config gitflow.prefix.feature feature/
git config gitflow.prefix.release release/
git config gitflow.prefix.hotfix hotfix/
git config gitflow.prefix.support support/
git config gitflow.prefix.versiontag v
git config core.hooksPath .githooks
git config gitflow.feature.finish.no-ff true
git config merge.ff false
if ! git show-ref --verify --quiet refs/heads/develop; then
  git branch develop main
  echo "Created develop from main."
fi
echo "git flow and the hooks in .githooks are set up."
