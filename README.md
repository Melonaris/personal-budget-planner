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

Once per clone: `sh scripts/setup-git-flow.sh` (git flow config, `merge.ff=false` and the hooks in `.githooks/`:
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

Open `http://localhost:8091` and click "Demo (leer)" or "Demo (Testdaten)". The password `demo-Password-2026`
(invented) can also be typed; it opens the demo with data.

There is one set of demo data. "Demo (leer)" replaces it with an empty budget each time; "Demo (Testdaten)" brings the
filled demo back if the empty one is there and otherwise keeps it with your changes. A demo started before 3.0.0 has to
be stopped first (`docker compose down`).

- This is the **only** thing `docker compose up` starts. It uses invented data in a database held in memory (`tmpfs`),
  its own Compose project (`budget-demo`), and never the real data.
- Every `up` rebuilds from the current files; `--build` is not needed.
- Stop: `docker compose down` (the demo data goes with it).
- The footer shows `development-SNAPSHOT`.
- Everything is bound to `127.0.0.1`, because the demo logs in without a password. `DEMO_PORT` (8091) and
  `DEMO_DB_PORT` (5434) change the ports.

### Backend or frontend from source

```powershell
docker compose up -d db
```

```powershell
cd backend
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

The API runs on `http://127.0.0.1:8080` against the demo database (`127.0.0.1:5434`); the `dev` profile creates the
invented demo data; the demo password's hash is in `backend/src/main/resources/application-dev.yml`. It refuses to
start with any other `APP_PASSWORD_HASH`, and on a database that holds data it did not put there.
Never use the `dev` profile when the app is reachable from outside.

```powershell
cd frontend
npm install
npm start
```

Open `http://localhost:4200` (`/api` is proxied to the backend). Frontend tests: `npx ng test --watch=false`.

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

It does the git flow release (`develop` into `main`, tag `v1.0.0` on `main`, merge back into `develop`), builds both
images from the tag's files (not the working tree), and pushes `main`, `develop`, the tag and the images
`ghcr.io/melonaris/budget-planner-backend` and `ghcr.io/melonaris/budget-planner-frontend` (`:1.0.0` and `:1.0`).
Last it creates the GitHub release page of the tag. It refuses uncommitted changes, a version that already exists and
an empty `Unreleased` section in [CHANGELOG.md](CHANGELOG.md). It does not run the tests.

The changelog is the only file a release edits: on the release branch the `Unreleased` entries get the heading
`## [1.1.0] - <date>` (one commit), below a new empty `Unreleased`. Those entries are the text of the release page.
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

- **Login:** see below. The backend does not start without `APP_PASSWORD_HASH`, and the frontend needs
  `TRUSTED_PROXY`.
- Time zone: `TZ` decides when a month ends for the savings ledger.

## Login

One password, no user name. The backend checks it against the bcrypt hash in the setting `APP_PASSWORD_HASH`; no
password is stored in the database or accepted as a setting. The app has one person: there are no users and there is
no sign-up page. What belongs to no other table (birthday, first use) is in `app_settings`, one row per key.

**Create the hash** (it asks twice, without showing the input; at least 12 characters, at most 72 bytes):

```powershell
docker run --rm -it ghcr.io/melonaris/budget-planner-backend:<version> hash-password
```

From source: `.\mvnw.cmd -DskipTests package`, then `java -jar target\budget-backend-0.2.0-SNAPSHOT.jar hash-password`.

It prints one line for the `.env` file:

```text
APP_PASSWORD_HASH='$2a$10$...'
```

**Keep the single quotes.** A bcrypt hash contains `$`, and compose would otherwise replace parts of it with (empty)
variables; the backend then refuses to start. In a compose file's `environment:` write every `$` as `$$`. In
PowerShell use single quotes too (`$env:APP_PASSWORD_HASH = '...'`). `docker run --env-file` takes quotes literally:
there, leave them out. To change the password, replace the hash and recreate the backend container. Sessions already
open stay valid until they expire; `delete from auth_session` ends them at once.

**Sessions** are rows in `auth_session`: the cookie `budget_session` holds a random token, the table only its SHA-256.
A session ends 8 hours after the login (use does not extend it) or at logout; expired rows are deleted hourly. The
cookie is `HttpOnly`, `Secure` and `SameSite=Strict`. Over plain HTTP it works on `localhost` / `127.0.0.1` in Chrome,
Edge and Firefox (they treat it as secure); any other host needs HTTPS.

**Rate limit:** after 5 failed logins within a minute from one address, further attempts from it get 429 for the rest
of that minute. It is kept in memory (a restart clears it). Settings: `app.auth.login-max-failures` and
`app.auth.login-failure-window`.

**The client's address** passes two proxies:

1. The reverse proxy must **overwrite** `X-Forwarded-For` with the address it sees (not append to it).
2. The frontend's nginx accepts that header only from `TRUSTED_PROXY` (an address or subnet, default: nobody) and
   passes on exactly one address.
3. The backend takes it because the request comes from a private address (`server.forward-headers-strategy: native`).
   Never publish the backend's port: whoever reaches it directly from a private address can name any client.

Without `TRUSTED_PROXY` nothing can be forged, but all visitors share one limit. Everything on a trusted subnet can
name any address, so keep it to the proxy's network.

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
   `APP_PASSWORD_HASH` first (see "Login").

The user ID, user name, old password hash and the unused split-items setting are not carried over.

**Back to the previous version:** `docker stop budget-backend`, then `scripts/restore.sh backups/budget-<time>.dump`,
then set the old `APP_VERSION` and `docker compose up -d`. Do not `docker start budget-backend` in between: that starts
3.0.0 again, which migrates the restored database. Coming back to 1.x also needs the settings it used.

`--container NAME` (both) and `--app-container NAME` (restore) point them at other containers. The dumps hold salary
data; `backups/` is git-ignored.

## API overview

All calls under `/api` need a login except `POST /api/auth/login`, `/logout`, `GET /api/auth/mode` and the demo login
(demo mode only). Changing calls (POST/PUT/DELETE), login and logout included, need the CSRF
header: read the `XSRF-TOKEN` cookie and send its value as `X-XSRF-TOKEN`.

| Call | What |
|---|---|
| `POST /api/auth/login` `{"password": "..."}`, `POST /api/auth/logout`, `GET /api/auth/session` | 204 on success; 401 wrong password or no session; 429 too many failed logins |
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
