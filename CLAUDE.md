# Personal Budget Planner

Angular frontend (`frontend/`, served by nginx), Spring Boot backend (`backend/`), Postgres. Three images per version (backend, frontend, frontend-full). Login: the SSO service (README, "Single sign-on"). Setup, demo, production and releases: [README.md](README.md).

## Branches and releases (git flow)
- `main` and `develop` take merges only, never commits. Work goes on `feature/*` branches from `develop` (`git flow feature start <name>`, `git flow feature finish <name>`). Once per clone: `sh scripts/setup-git-flow.sh`.
- Versions are made only by `scripts/release.sh`, which calls the shared release-tools (`~/dev/git/tools/release-tools`; settings in `release.conf`); never tag by hand and don't copy its logic back here. Don't push, publish or release without the user asking.
- Before finishing a feature: `./mvnw test` in `backend/`, `npx ng test --watch=false` in `frontend/`.

## Changelog
- Every feature or fix that the app's user can notice adds its lines to [CHANGELOG.md](CHANGELOG.md) under `## [Unreleased]`, on its own branch, before it is merged into `develop`.
- One line per change (`- ...`) under `### Added`, `### Changed` or `### Fixed` (add the heading if it is missing). Write what the user sees or can do, not how the code does it.
- Leave out internal work (refactoring, tests, build and release tooling, docs).
- Don't add version headings by hand and don't edit released sections (except on a hotfix branch, which has no release script step to do it). The entries become the GitHub release page.
- **Every** change the user can notice updates `CHANGELOG.md` in the same commit that makes it, no exception and not "later".
- Full-mode entries go into `CHANGELOG.full.md` instead (see below); it counts as a changelog change.
- Enforced: `scripts/check-changelog.sh` fails on a `feature/*` or `hotfix/*` branch that changes app code (`backend/src/main`, `backend/src/demo`, `frontend/src`, not specs) without touching `CHANGELOG.md`; the Stop hook in `.claude/settings.json` runs it. Run it before finishing a feature. For work the user cannot notice, put the line `Changelog: none` into one commit message of the branch.

## Full mode and the dev login
- Full-only frontend code lives only in `frontend/src/app/sso/*.full.ts` (angular.json `full` swaps them in). Nothing in the normal build, `de.json` or `CHANGELOG.md` may name or hint at full mode; the frontend Dockerfile checks the normal bundle.
- Entries about what only full mode has go into `CHANGELOG.full.md` (same format, same version headings), never into `CHANGELOG.md`.
- The dev login and the demo data are in `backend/src/dev`, built only with `-Pdev` (and in the tests). Never move them into `src/main`.

## Data and secrets
- Never start, change or delete the production database or its volume, and never read or print a real `.env`; use `.env.example`.
- `docker compose up` in this folder runs only the demo, with a throwaway database.
