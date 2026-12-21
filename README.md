# Personal Budget Planner

Web app that replaces `budget_lohnprogression.xlsx`. Requirements: [REQUIREMENTS.md](REQUIREMENTS.md).

Stack: Java 21 + Spring Boot 4 (backend), Angular 22 (frontend), PostgreSQL. `docker compose up` here runs the demo; production runs the released images from
`generic-reverse-proxy`.

## Git workflow (git-flow)

| Branch | Rule |
|---|---|
| `main` | Released versions only. It takes merges from `release/*` and `hotfix/*`, no commits. |
| `develop` | The integration branch. It takes finished `feature/*` branches, no commits. |
| `feature/<name>` | One piece of work, started from `develop`. Tests must pass before it is finished. |

Once per clone: `sh scripts/setup-git-flow.sh` (git flow config, `merge.ff=false` and the hooks of release-tools:
`pre-commit` refuses commits on `main` / `develop`, `pre-merge-commit` refuses merging anything but `release/*`,
`hotfix/*` or `origin/main` into `main`, `pre-push` refuses a tag whose commit is not on `main`). Hooks work only in
a set-up clone, can be skipped with `--no-verify` and do not see a fast-forward (`git merge --ff` / `--ff-only`).

```powershell
git flow feature start <name>      # branch off develop
git flow feature finish <name>     # merge into develop with a merge commit and delete the branch
```

Run `./mvnw test` (backend) and `npx ng test --watch=false` (frontend) before finishing a feature.
A feature or fix the user can notice also adds a line to [CHANGELOG.md](CHANGELOG.md) under `Unreleased`, on its own
branch (`### Added`, `### Changed` or `### Fixed`; see CLAUDE.md).
Versions are only made by `scripts/release.sh` (see "Release"). Never tag by hand.
The branching rules, the hooks and the release script are shared with my other projects and live in
`~/dev/git/tools/release-tools` (set `RELEASE_TOOLS` if it is elsewhere); `scripts/release.sh` and
`scripts/setup-git-flow.sh` only call it, and `release.conf` holds what is budget's own (the three images).
Never committed (see `.gitignore`): `.env`, the original spreadsheet, logs, backups and build output.

## Status

| Part | State |
|---|---|
| Calculation engine (`backend/src/main/java/ch/personalbudget/calc`) | Done, 26 unit tests |
| Database schema (Flyway `V1__init.sql`) and data access | Done |
| Login (password only, bcrypt hash from the settings, sessions in the database, CSRF, rate limit), demo data | Done |
| REST API: scenarios (copy/save), groups, items, savings targets, employers + yearly settings, municipalities, calculation | Done, 14 integration tests against a real PostgreSQL |
| Credits (of the user, added to scenarios; draws, yearly interest, deferred repayment, paid off) and bank accounts (assign items, credits, savings targets; monthly transfer summary): database, API, UI | Done, 14 more backend tests |
| Salary-change view (log with change in CHF and %, step chart): database, API, UI | Done, 14 more backend tests, 4 more frontend tests |
| Charts page "Diagramme" (cost breakdown, savings over time with booked history + projection, credit balance curve) and the savings ledger: database, API, UI | Done, 20 more backend tests, 6 more frontend tests |
| Full-stack Docker Compose (db + backend + frontend/nginx, db unpublished, first user from `.env`) | Done, 5 more backend tests; image build and login through nginx checked by hand |
| Lohn page: employers with entry date, start salary, pay model (13th salary spread or paid in chosen months), salary history (list/graph, raises and cuts, 10 per page), dated deductions, birthday task "Abzüge prüfen" (also in "Aufgaben"); replaces the yearly employer settings (migration V19) | Done, 15 more backend tests, 14 more frontend tests |
| Task tab "Aufgaben" (task rules, year-end check from 31 December, badge in the navigation) | Done, 9 backend tests, 3 frontend tests |
| Automatic tax fetching (ESTV, throttled background job, estimate while incomplete, birthday and wealth inputs) | Done, 44 more backend tests (fake ESTV + local fake HTTP server), 2 more frontend tests; checked once against the real ESTV with demo data |
| Frontend (Angular, German UI, phone layout): login, budget, scenarios, tax dialog, comparison, settings | Done, 7 unit tests |

## Run the tests

Needs Java 21 and a running Docker (the integration tests start their own temporary PostgreSQL).
Nothing else to install: the Maven wrapper downloads Maven.

```powershell
cd backend
.\mvnw.cmd test
```

## Run the demo (development)

Needs only a running Docker: no `.env`, Java or Node. In this folder:

```powershell
docker compose up -d
```

Open `http://localhost:8091` and log in with `demo-normal` or `demo-full` (the dev login, see "Single sign-on"). With
`demo-full` the header also has "Vollzugriff beenden", which switches the session to normal mode and reloads the page.

- This is the **only** thing `docker compose up` starts. It uses invented data in a database held in memory (`tmpfs`),
  its own Compose project (`budget-demo`), and never the real data.
- The images are dev builds: the backend with `-Pdev` (dev login, demo data, SSO off), both frontends with the login
  page. `dev/proxy.conf` stands in for the gitops nginx: it asks the backend for the session's mode and serves the
  normal or the full frontend.
- Every `up` rebuilds from the current files; `--build` is not needed.
- Stop: `docker compose down` (the demo data goes with it).
- The footer shows `development-SNAPSHOT`.
- Everything is bound to `127.0.0.1`, because the dev passwords are public. `DEMO_PORT` (8091) and `DEMO_DB_PORT`
  (5434) change the ports.

### Primary color

The app takes its primary color from the CSS variable `--hue` (an oklch hue, 0-360), which the page loads from
`/_sso/theme.css`. In production the gateway nginx answers that path (set in `schwiede-gitops`). In development the
property `app.theme.hue` (env `APP_THEME_HUE`) sets it, and the backend serves the file; unset, the path is 404 and
the app is neutral grey. The logo and the tab icon take the same color (`favicon.ico`, a static file,
is always grey). Anything but a number from 0 to 360 stops the start. For the demo (or put it into `.env`):

```powershell
$env:APP_THEME_HUE = "155"; docker compose up -d
```

For a backend from source set the same variable before `spring-boot:run`.

### Backend or frontend from source, SSO off

```powershell
docker compose up -d --wait db
```

```powershell
cd backend
.\mvnw.cmd spring-boot:run -Pdev "-Dspring-boot.run.profiles=dev"
```

The API runs on `http://127.0.0.1:8080` against the demo database (`127.0.0.1:5434`). `-Pdev` builds in `src/dev` (the
dev login and the demo data); the `dev` profile switches the SSO service off and creates the invented demo data. It
refuses a database that holds data it did not put there. Never run a dev build where it is reachable from outside.

```powershell
cd frontend
npm install
npm start
```

```powershell
cd frontend
npm run start:full
```

`npm start` is the normal build on `http://localhost:4200`, `npm run start:full` the full build on
`http://localhost:4201` (`/api` is proxied to the backend). `ng serve` cannot pick the build by the login, so open the
port that fits your login (4200 with `demo-normal`, 4201 with `demo-full`). On the other port the page notices that it
is the wrong build (`X-Build`), reloads a few times and then shows "Die Anmeldung klappt gerade nicht"; production
would serve the fitting build instead. Frontend tests: `npx ng test --watch=false`.

### From source, SSO on, through the dev gateway

The SSO service's repository (`sso-service`) has a dev gateway that does what the gitops nginx does, with the SSO
service's dev passwords (`dev-normal`, `dev-full`):

```powershell
cd ~/dev/git/sso-service
$env:APP_FRONTEND_FULL = "host.docker.internal:4201"; docker compose --profile gateway up -d --build
```

```powershell
cd backend
.\mvnw.cmd spring-boot:run -Pdev "-Dspring-boot.run.profiles=dev" "-Dspring-boot.run.arguments=--app.sso.enabled=true --app.sso.issuer=http://localhost:8094 --app.sso.jwks-uri=http://localhost:8095/.well-known/jwks.json --app.sso.audience=localhost"
```

Then `npm start -- --host 127.0.0.1` and `npm run start:full -- --host 127.0.0.1` (Docker cannot reach `[::1]`), and
open `http://localhost:8090`.

## Run the tests

Needs Java 21 and a running Docker (the integration tests start their own temporary PostgreSQL).

```powershell
cd backend
.\mvnw.cmd test
```

## Release

One command, from a clean `develop`, in Git Bash:

```bash
sh scripts/release.sh all 1.0.0
```

It does the git flow release (`develop` into `main`, tag `v1.0.0` on `main`, merge back into `develop`), builds the
three images from the tag's files (not the working tree), and pushes `main`, `develop`, the tag and the images
`ghcr.io/melonaris/budget-planner-backend`, `-frontend` and `-frontend-full` (`:1.0.0` and `:1.0`).
Last it creates the GitHub release page of the tag. It refuses uncommitted changes, a version that already exists and
an empty `Unreleased` section in [CHANGELOG.md](CHANGELOG.md). It does not run the tests.

The changelogs are the only files a release edits: on the release branch the `Unreleased` entries of `CHANGELOG.md`
(and of `CHANGELOG.full.md`, when it has some) get the heading `## [1.1.0] - <date>` (one commit), below a new empty
`Unreleased`. The entries of `CHANGELOG.md` are the text of the release page; those of `CHANGELOG.full.md` never are.
If a feature is merged into `develop` while a release branch is open, `finish` warns when its line landed under the
released heading; move it back to `Unreleased` on a feature branch.

Step by step:

| Command | What |
|---|---|
| `sh scripts/release.sh start 1.0.0` | `release/1.0.0` from `develop`, changelog dated; last fixes go there |
| `sh scripts/release.sh finish 1.0.0` | merge, tag, merge back, build the images; pushes nothing |
| `sh scripts/release.sh image 1.0.0` | rebuild the images of an existing tag |
| `sh scripts/release.sh publish 1.0.0` | push branches, tag and images (can be repeated if it stopped half way), then the release page |
| `sh scripts/release.sh notes 1.0.0` | only the release page, if that last step failed (an existing page is left as it is) |

Needs once: git flow, `sh scripts/setup-git-flow.sh`, and `gh` signed in with the `write:packages` scope
(`gh auth refresh -h github.com -s write:packages`). A new package on ghcr.io is private.
Hotfix: `git flow hotfix start 1.0.1`, fix, add `## [1.0.1] - <date>` with its entries to `CHANGELOG.md` (below the
`Unreleased` section) and commit, `git flow hotfix finish -m "Release 1.0.1" 1.0.1`, then
`sh scripts/release.sh image 1.0.1` and `sh scripts/release.sh publish 1.0.1`.

## Production

Production is part of `generic-reverse-proxy` (`apps/budget/`), reached over HTTPS through the proxy. It only pulls the
released images. To run another version, change `APP_VERSION` in `apps/budget/.env` there and run
`docker compose up -d`. Its README has the details, including the first start, which replaces the old stack that used to be in
this folder.

- **Login:** the SSO service, see below. The nginx in front (gitops) checks the session, serves `-frontend` or
  `-frontend-full` by its mode and sends `/api/` to the backend with the token.
- Time zone: `TZ` decides when a month ends for the savings ledger.

## Single sign-on

The app has no login of its own: the SSO service (`sso.schwiede.ch`, repository `sso-service`) logs you in once for all
apps. The app has one person: there are no users and there is no sign-up page. What belongs to no other table
(birthday, first use) is in `app_settings`, one row per key.

**How a request gets in.** The gitops nginx asks the SSO service (`auth_request`) for every request. Without a session
it sends the browser to the SSO login, which brings it back to the same page. With one, it knows the mode (`normal` or
`full`, decided by the password used at the SSO login), serves the normal or the full frontend image, and passes the
SSO service's short-lived token to the backend as `Authorization: Bearer`. The backend checks the token (ES256, the
SSO service's key set, `iss`, `aud`, `exp`, and a `mode` of `normal` or `full`) and answers 401 otherwise. Changes still
need the CSRF token (cookie `XSRF-TOKEN`, header `X-XSRF-TOKEN`).

| Setting | Default | |
|---|---|---|
| `APP_SSO_ENABLED` | `true` | `false` only in the dev build (`-Pdev`); a release refuses to start with it |
| `APP_SSO_ISSUER` | `https://sso.schwiede.ch` | the token's `iss` |
| `APP_SSO_JWKS_URI` | `http://proxy:8082/.well-known/jwks.json` | the SSO service's public keys |
| `APP_SSO_AUDIENCE` | `budget.schwiede.ch` | must be in the token's `aud` |

**Two frontend builds.** The normal build has nothing of full mode in its files: no button, text, style or header
name. Full-only code lives only in `frontend/src/app/sso/*.full.ts`, which the `full` configuration puts in place of the
`*.ts` files of the same name (`angular.json`, `fileReplacements`). The frontend Dockerfile fails the release build if
the normal bundle names anything of full mode, if either bundle has the dev login, or if the full bundle lacks
"Vollzugriff beenden". Entries about full mode go into `CHANGELOG.full.md`, which only the full image contains.

**Buttons.** "Abmelden" is a plain form post to `/_sso/logout`, "Vollzugriff beenden" (full build only) one to
`/_sso/leave-full`; the SSO service answers both.

**Switching builds.** nginx never tells the browser the mode. Instead the backend puts `X-Build` on every answer to a
logged-in request: an opaque id of the frontend build that fits the session (`Mode.buildId()`, the same ids as
`frontend/src/app/sso/build-id(.full).ts`). A page whose own id differs reloads, and nginx serves the fitting build.
This covers leaving full mode in another tab or app, the SSO service's fallback to normal, and a login in the other
mode in another tab; the normal build holds only its own id, so it learns nothing of a second mode. When
the session ends, any API call answers 401 and the page reloads into the SSO login. If reloading does not help (three
times within 30 seconds, e.g. a wrong `APP_SSO_AUDIENCE`), the app shows a message instead of reloading forever.

**The dev login** (`backend/src/dev`, only in a build with `-Pdev`): `app.sso.enabled=false` (profile `dev`) logs in
with `demo-normal` or `demo-full` at `/login`, as the demo stack does. The backend Dockerfile checks that a release jar
has none of it. The tests have `src/dev` on their classpath (Maven profile `dev-in-tests`), so they keep using it.

## Backup and restore

For the production database (container `budget-db`), in Git Bash in this folder:

```bash
scripts/backup.sh                                  # writes backups/budget-<time>.dump
docker stop budget-backend                         # restore refuses while the backend runs
scripts/restore.sh backups/budget-<time>.dump      # replaces the whole database
docker start budget-backend
```

### Upgrading to 3.0.0

3.0.0 removes the users from the database. **Going back needs the backup made just before**, and what you enter after
the upgrade is lost then.

1. The database must hold one user at most, or 3.0.0 does not start (it changes nothing then):
   `docker exec budget-db psql -U budget -d budget -c "select id, username from app_user"`
2. `scripts/backup.sh`, and keep the file.
3. Set the new `APP_VERSION` and `docker compose up -d` in the deployment project. Coming from 1.x, set
   `APP_PASSWORD_HASH` first (that version's README, "Login"; 4.0.0 replaced it with the SSO service).

The user ID, user name, old password hash and the unused split-items setting are not carried over.

**Back to the previous version:** `docker stop budget-backend`, then `scripts/restore.sh backups/budget-<time>.dump`,
then set the old `APP_VERSION` and `docker compose up -d`. Do not `docker start budget-backend` in between: that starts
3.0.0 again, which migrates the restored database. Coming back to 1.x also needs the settings it used.

`--container NAME` (both) and `--app-container NAME` (restore) point them at other containers. The dumps hold salary
data; `backups/` is git-ignored.

## API overview

All calls under `/api` need the SSO service's token (`Authorization: Bearer`, which the nginx in front adds), or in a
dev build the dev login's cookie. Changing calls (POST/PUT/DELETE) need the CSRF header: read the `XSRF-TOKEN` cookie
and send its value as `X-XSRF-TOKEN`.

| Call | What |
|---|---|
| `GET /api/auth/session` | 204 with a valid token, else 401 |
| `GET/POST /api/scenarios`, `GET/PUT/DELETE /api/scenarios/{id}` | Scenarios. POST copies the base scenario "Monatsbudget" (or `copyFromId`). |
| `PUT /api/scenarios/{id}/savings-targets` | Savings split (shares must add up to 100 %) |
| `POST /api/scenarios/{id}/groups`, `PUT/DELETE /api/groups/{id}` | Budget groups (can be switched off, except in the base scenario) |
| `POST /api/groups/{id}/items`, `PUT/DELETE /api/items/{id}` | Budget items (same rule for switching off) |
| `GET /api/scenarios/{id}/calculation` | Monthly budget result and warning codes |
| `GET/POST /api/employers`, `PUT/DELETE /api/employers/{id}`, `POST /api/employers/{id}/deductions` | Employers (start salary, pay model, monthly bonus versions) and dated deductions |
| `GET/POST /api/accounts`, `PUT/DELETE /api/accounts/{id}` | Bank accounts. Deleting one only clears the links. |
| `GET/POST /api/credits`, `PUT/DELETE /api/credits/{id}` | Credits with their draws (the monthly payment is calculated) |
| `PUT /api/credits/{id}/paid-off` | Mark as paid off (gone from every budget) or take that back |
| `POST /api/scenarios/{id}/credits`, `PUT/DELETE /api/scenarios/{id}/credits/{creditId}` | Add a credit to a scenario, switch it on or off there (not in the base scenario), remove it. `GET /api/scenarios/{id}` lists them |
| `GET /api/scenarios/{id}/transfers` | What flows to each account per month |
| `GET/POST /api/salary-changes`, `PUT/DELETE /api/salary-changes/{id}` | Salary-change log (date, employer, new monthly gross). Never feeds the budget. |
| `GET /api/ledger`, `POST /api/ledger/opening`, `POST /api/ledger/entries`, `DELETE /api/ledger/entries/{id}`, `PUT /api/ledger/emergency-balance` | Savings ledger (real balances). Opening balances are entered once. The app books the base budget's monthly amounts at each month-end (missed months are caught up and flagged). You add withdrawals, extra deposits and corrections; only those can be deleted. |
| `GET /api/scenarios/{id}/savings-chart?horizon=THIS_YEAR\|NEXT_YEAR\|FIVE_YEARS` | Booked history plus projection per fund. With `until=YYYY-MM` (up to 50 years ahead) the projection runs to that month; `projectionWarnings` says if the wealth tax was calculated beyond its table or is missing |
| `GET /api/credits/{id}/curve` | Balance per month: grows at each year end until the repayment starts, then falls to 0 |
| `GET/POST /api/municipalities` | Tax municipalities. `POST` takes an optional `estvId` (ESTV location id) |
| `GET /api/municipalities/search?q=8887 Mels&year=2026` | Looks a place up at the ESTV (one request, at most one per second); returns `locationId`, `city`, `canton`, `zip` |
| `GET /api/scenarios/{id}/tax-table` | Income tax table of the scenario's municipality, year and tax profile (read only: the app fetches it) |
| `GET /api/scenarios/{id}/tax-status`, `POST /api/scenarios/{id}/tax-status/retry` | State of the income table (OK / ESTIMATE / MISSING) and of the wealth table, fetch progress, place in the queue and time estimates, pause (`pausedUntil`, `pauseReason`), last error; "retry now" |
| `GET/PUT /api/settings` | Birthday (age for the tax request) |
| `GET /api/tasks`, `POST /api/tasks/{id}/done`, `POST /api/tasks/{id}/reopen` | Task list ("Aufgaben"): open and done tasks. Due tasks are created when the list is opened, at startup and every night |
| `GET /api/wealth/{taxYear}` | Wealth on 31 Dec of the year before (from the savings ledger) |

Items and savings targets carry an optional `accountId`. On `PUT /api/items/{id}` a missing `accountId` clears the account.

The tax profile (civil status, denomination, children, ...) belongs to the scenario. A scenario with a different
profile needs its own tax table.

### Automatic tax tables

The app fetches the tax tables from the ESTV calculator itself (rules: `REQUIREMENTS.md` section 5.8). It sends
only tax inputs (municipality, year, civil status, denomination, children, age, net income, wealth), one request
every 5 seconds, in the background. The tax of a year is the **income tax** (income table, fetched at wealth 0) plus
the **wealth tax** (wealth table per municipality, year and household, fetched at income 0: wealth 20'000 to 600'000
in steps of 20'000). The budget page shows the total. While a table is incomplete the latest complete income table of
the same municipality and household is used and marked as an estimate; without a wealth table the income tax alone is
used, with a warning. At most 61 requests go out in any hour (all of them are kept in the database), and the missing
tables form a queue whose place and expected times are shown in the tax dialogs. Settings (`application.yml` /
environment, e.g. `APP_TAX_MAX_REQUESTS_PER_HOUR`):

| Setting | Default | Meaning |
|---|---|---|
| `app.tax.fetch-enabled` | `true` | `false` switches the fetch off (tests do this) |
| `app.tax.from` / `to` / `step` | 65000 / 140000 / 2500 | net income steps of an income table |
| `app.tax.wealth-step` / `wealth-to` | 20000 / 600000 | wealth steps of a wealth table (from one step up to `wealth-to`) |
| `app.tax.max-requests-per-hour` | 61 | requests to the ESTV in any rolling hour |
| `app.tax.delay` | `PT5S` | pause between requests |
| `app.tax.max-delay` | `PT5M` | longest pause after "too many requests" |
| `app.tax.retry-after-failure` | `PT6H` | when a failed table is tried again |
| `app.tax.retry-year-missing` | `P14D` | re-check while the ESTV has no rates for the year |
| `app.estv.base-url` | the ESTV URL | for tests with a fake server |

The ESTV service is internal and undocumented: if it changes, the fetch fails with an error shown in the tax dialog.
A change of the birthday, household data or municipality creates a new table, so a new one is fetched (the old one
serves as estimate meanwhile). Income tables are keyed by **net** income and fetched at wealth 0; tables saved
before the wealth table existed are used as estimates until the new ones are there (31 requests per budget and year).
Tables saved with gross steps (before the net keying) are kept in the database but not used. The demo seeds one
invented income table and one invented wealth table for every municipality.

## Data and privacy

All tests and seed data are invented. The real spreadsheet is never read by the app and `*.xlsx` is git-ignored.
The production database password and the login's password hash live in `generic-reverse-proxy/apps/budget/.env` (git-ignored).

## Savings ledger (decisions)

- Belongs to the savings targets of the base scenario "Monatsbudget" plus the Säule 3a (key `PILLAR3A`). Other scenarios never book anything.
- The ledger is the source of truth for the emergency balance: once it has entries for the emergency fund, the budget uses its balance. "Stand ändern" books a correction; the scenario field is locked.
- Booked amounts are never rewritten. Booking runs at start-up, daily at 00:10 and whenever the ledger is opened.
- Known limitation: funds are matched by name, so renaming a savings target of the base budget separates its old history.
- Projection: the budget engine runs month by month (the emergency fund fills first, then its share flows to the other funds); credits are counted from the month they start.
