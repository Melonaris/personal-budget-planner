# Personal Budget Planner

Angular frontend (`frontend/`, served by nginx), Spring Boot backend (`backend/`), Postgres. Two images per version. Setup, demo, production and releases: [README.md](README.md).

## Branches and releases (git flow)
- `main` and `develop` take merges only, never commits. Work goes on `feature/*` branches from `develop` (`git flow feature start <name>`, `git flow feature finish <name>`). Once per clone: `sh scripts/setup-git-flow.sh`.
- Versions are made only by `scripts/release.sh`; never tag by hand. Don't push, publish or release without the user asking.
- Before finishing a feature: `./mvnw test` in `backend/`, `npx ng test --watch=false` in `frontend/`.

## Changelog
- Every feature or fix that the app's user can notice adds its lines to [CHANGELOG.md](CHANGELOG.md) under `## [Unreleased]`, on its own branch, before it is merged into `develop`.
- One line per change (`- ...`) under `### Added`, `### Changed` or `### Fixed` (add the heading if it is missing). Write what the user sees or can do, not how the code does it.
- Leave out internal work (refactoring, tests, build and release tooling, docs).
- Don't add version headings by hand and don't edit released sections (except on a hotfix branch, which has no release script step to do it). The entries become the GitHub release page.
- **Every** change the user can notice updates `CHANGELOG.md` in the same commit that makes it, no exception and not "later".
- Enforced: `scripts/check-changelog.sh` fails on a `feature/*` or `hotfix/*` branch that changes app code (`backend/src/main`, `backend/src/demo`, `frontend/src`, not specs) without touching `CHANGELOG.md`; the Stop hook in `.claude/settings.json` runs it. Run it before finishing a feature. For work the user cannot notice, put the line `Changelog: none` into one commit message of the branch.

## Data and secrets
- Never start, change or delete the production database or its volume, and never read or print a real `.env`; use `.env.example`.
- `docker compose up` in this folder runs only the demo, with a throwaway database.
