# Personal Budget Planner

Web app that replaces `budget_lohnprogression.xlsx`. Requirements: [REQUIREMENTS.md](REQUIREMENTS.md).

Stack: Java 21 + Spring Boot 4 (backend), Angular 22 (frontend), PostgreSQL. The whole stack runs with Docker Compose.

## Git workflow (git-flow)

| Branch | Rule |
|---|---|
| `main` | Only releases that work. Nothing is committed here directly; it only receives merges from `release/*` and `hotfix/*`. |
| `develop` | The integration branch. Nothing is committed here directly; it only receives finished `feature/*` branches. |
| `feature/<name>` | One piece of work, started from `develop`. Tests must pass before it is finished. |

```powershell
git flow feature start <name>      # branch off develop
git flow feature finish <name>     # merge back into develop (linear history) and delete the branch
git flow release start 1.0.0       # when develop is ready: stabilise, then
git flow release finish 1.0.0      # merge into main, tag v1.0.0, merge back into develop
git flow hotfix start 1.0.1        # urgent fix of what is on main
```

Run `./mvnw test` (backend) and `npx ng test --watch=false` (frontend) before finishing a feature.
The app version is `APP_VERSION` in `.env` (see "Run the full stack"). `"version"` in `frontend/package.json` is only what
the footer shows without it (`npm start`, demo).
The git-flow settings live in `.git/config` (`gitflow.*`); on a fresh clone run `git flow init -d` after creating `develop`.
Never committed (see `.gitignore`): `.env`, the original spreadsheet, logs and build output.

## Status

| Part | State |
|---|---|
| Calculation engine (`backend/src/main/java/ch/personalbudget/calc`) | Done, 26 unit tests |
| Database schema (Flyway `V1__init.sql`) and data access | Done |
| Login (session cookie, CSRF, bcrypt hashes), demo user | Done |
| REST API: scenarios (copy/save), groups, items, savings targets, employers + yearly settings, municipalities, tax table import, calculation | Done, 14 integration tests against a real PostgreSQL |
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

## Try the demo (one command)

Needs only a running Docker: no `.env`, Java or Node.

```powershell
docker compose -f docker-compose.demo.yml up -d --build
```

Open `http://localhost:8091` and click "Demo (leer)" or "Demo (Testdaten)". It uses invented data in its own volume,
never the real database, and is reachable only from this computer.

- Stop: `docker compose -f docker-compose.demo.yml down`
- Stop and reset the demo data: `docker compose -f docker-compose.demo.yml down -v`
- After a code change, run the `up` command again.

## Run the full stack (Docker Compose)

Starts the database, the backend and the frontend (nginx) as containers.

```powershell
copy .env.example .env      # then edit .env: set POSTGRES_PASSWORD, APP_ADMIN_USERNAME, APP_ADMIN_PASSWORD
docker compose up -d --build
```

- Open `http://localhost:8081`. The backend is also published on `http://localhost:8082` (the frontend already passes `/api` to it).
- **Only the frontend and the backend are published, and only on this computer (127.0.0.1).** The database has no
  published port and is reachable only by the backend inside the Compose network.
- **First login:** while there is no user yet, the backend creates one from `APP_ADMIN_USERNAME` and `APP_ADMIN_PASSWORD`
  (at least 12 characters; stored as a bcrypt hash). It does nothing once any user exists, so you can empty
  these two lines in `.env` afterwards. There is no sign-up page. The new user gets an empty base budget "Monatsbudget":
  add your birthday under "Einstellungen", your employer on the "Lohn" page and the municipality and tax data in the scenario settings, then your costs.
- No demo data and no demo login in this mode (the `dev` profile is not used).
- Time zone: `TZ` (default `Europe/Zurich`) decides when a month ends for the savings ledger.
- Data lives in the Docker volume `db-data`. `docker compose down` keeps it, `docker compose down -v` deletes it.
- Update after a code change: `docker compose up -d --build`. Logs: `docker compose logs -f backend`.
- **Version:** `APP_VERSION` in `.env` tags both images (`budget-planner-frontend`, `budget-planner-backend`) and is
  shown in the footer. For a new version raise it and run `docker compose up -d --build`. To go back, set the older
  number and run `docker compose up -d` (without `--build`, which would rebuild that tag from today's files).

### Reaching it from a phone

Both ports are bound to `127.0.0.1` on purpose. Setting `PUBLISH_HOST=0.0.0.0` in `.env` makes them reachable from your whole
local network, **without HTTPS** (passwords and the session cookie would travel unencrypted). Do that only on a network you
trust. Reaching it from outside your home (VPN or other hosting) is Phase B and needs HTTPS and a decision first.

## Run the app for development

Backend and frontend run from the IDE or terminal, only the database is a container:

1. Start the database (published on `127.0.0.1:5432` only):

```powershell
copy .env.example .env      # then edit .env and set a password
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d --wait db
```

2. Start the backend with the demo profile. It uses its own database `budget_demo` (create it once:
   `docker compose -f docker-compose.yml -f docker-compose.dev.yml exec db psql -U budget -c "create database budget_demo"`)
   and creates two invented demo users on first start: `demo` (filled budget) and `demo-leer` (empty budget):

```powershell
cd backend
$env:POSTGRES_PASSWORD = "<the password from .env>"
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

The API runs on `http://127.0.0.1:8080`. The demo login is in `backend/src/main/resources/application-dev.yml`
(invented credentials for local development only; never use the `dev` profile when the app is reachable from outside).
In this demo mode the login page shows two buttons, "Demo (leer)" and "Demo (Testdaten)", that log in without typing
anything (`POST /api/auth/demo-login`, answers 404 outside the `dev` profile). The normal start never touches
the demo database.

3. Start the frontend (needs Node 20+; `/api` is proxied to the backend):

```powershell
cd frontend
npm install
npm start
```

Open `http://localhost:4200`. Frontend tests: `npx ng test --watch=false`.

4. Stop with Ctrl+C, then `docker compose stop`. (The dev database and the full stack share the volume `db-data`; do not run both at once.)

## API overview

All calls under `/api` need a login except `POST /api/auth/login`. Changing calls (POST/PUT/DELETE) need the CSRF
header: read the `XSRF-TOKEN` cookie and send its value as `X-XSRF-TOKEN`.

| Call | What |
|---|---|
| `POST /api/auth/login`, `POST /api/auth/logout`, `GET /api/auth/me` | Session login |
| `GET/POST /api/scenarios`, `GET/PUT/DELETE /api/scenarios/{id}` | Scenarios. POST copies the base scenario "Monatsbudget" (or `copyFromId`). |
| `PUT /api/scenarios/{id}/savings-targets` | Savings split (shares must add up to 100 %) |
| `POST /api/scenarios/{id}/groups`, `PUT/DELETE /api/groups/{id}` | Budget groups (can be switched off, except in the base scenario) |
| `POST /api/groups/{id}/items`, `PUT/DELETE /api/items/{id}` | Budget items (same rule for switching off) |
| `GET /api/scenarios/{id}/calculation` | Monthly budget result and warning codes |
| `GET/POST /api/employers`, `PUT /api/employers/{id}/years/{year}` | Employers and yearly salary, rates, PK |
| `GET/POST /api/accounts`, `PUT/DELETE /api/accounts/{id}` | Bank accounts. Deleting one only clears the links. |
| `GET/POST /api/credits`, `PUT/DELETE /api/credits/{id}` | Credits of the user with their draws (the monthly payment is calculated) |
| `PUT /api/credits/{id}/paid-off` | Mark as paid off (gone from every budget) or take that back |
| `POST /api/scenarios/{id}/credits`, `PUT/DELETE /api/scenarios/{id}/credits/{creditId}` | Add a credit to a scenario, switch it on or off there (not in the base scenario), remove it. `GET /api/scenarios/{id}` lists them |
| `GET /api/scenarios/{id}/transfers` | What flows to each account per month |
| `GET/POST /api/salary-changes`, `PUT/DELETE /api/salary-changes/{id}` | Salary-change log (date, employer, new monthly gross). Never feeds the budget. |
| `GET /api/ledger`, `POST /api/ledger/opening`, `POST /api/ledger/entries`, `DELETE /api/ledger/entries/{id}`, `PUT /api/ledger/emergency-balance` | Savings ledger (real balances). Opening balances are entered once. The app books the base budget's monthly amounts at each month-end (missed months are caught up and flagged). You add withdrawals, extra deposits and corrections; only those can be deleted. |
| `GET /api/scenarios/{id}/savings-chart?horizon=THIS_YEAR\|NEXT_YEAR\|FIVE_YEARS` | Booked history plus projection per fund |
| `GET /api/credits/{id}/curve` | Balance per month: grows at each year end until the repayment starts, then falls to 0 |
| `GET/POST /api/municipalities` | Tax municipalities. `POST` takes an optional `estvId` (ESTV location id) |
| `GET /api/municipalities/search?q=8887 Mels&year=2026` | Looks a place up at the ESTV (one request, at most one per second); returns `locationId`, `city`, `canton`, `zip` |
| `GET/PUT /api/scenarios/{id}/tax-table` | Tax table of the scenario's municipality, year and tax profile (manual import) |
| `GET /api/scenarios/{id}/tax-status`, `POST /api/scenarios/{id}/tax-status/retry` | State of the table (OK / ESTIMATE / MISSING), fetch progress, last error; "retry now" |
| `GET/PUT /api/settings` | Birthday (age for the tax request) |
| `GET /api/tasks`, `POST /api/tasks/{id}/done`, `POST /api/tasks/{id}/reopen` | Task list ("Aufgaben"): open and done tasks. Due tasks are created when the list is opened, at startup and every night |
| `GET /api/wealth/{taxYear}` | Wealth on 31 Dec of the year before (from the savings ledger) |

Items and savings targets carry an optional `accountId`. On `PUT /api/items/{id}` a missing `accountId` clears the account.

The tax profile (civil status, denomination, children, ...) belongs to the scenario. A scenario with a different
profile needs its own tax table.

### Automatic tax tables

The app fetches the tax tables from the ESTV calculator itself (rules: `REQUIREMENTS.md` section 5.8). It sends
only tax inputs (municipality, year, civil status, denomination, children, age, net income, wealth), one request
every 5 seconds, in the background. While a table is incomplete the latest complete table of the same municipality
and household is used and marked as an estimate. Settings (`application.yml` / environment):

| Setting | Default | Meaning |
|---|---|---|
| `app.tax.fetch-enabled` | `true` | `false` switches the fetch off (tests do this) |
| `app.tax.from` / `to` / `step` | 65000 / 140000 / 2500 | net income steps of a table |
| `app.tax.delay` | `PT5S` | pause between requests |
| `app.tax.max-delay` | `PT5M` | longest pause after "too many requests" |
| `app.tax.retry-after-failure` | `PT6H` | when a failed table is tried again |
| `app.tax.retry-year-missing` | `P14D` | re-check while the ESTV has no rates for the year |
| `app.estv.base-url` | the ESTV URL | for tests with a fake server |

The ESTV service is internal and undocumented: if it changes, the fetch fails with an error shown in the tax dialog
and the manual import still works. A change of the birthday, wealth, household data or municipality creates a new table profile, so a new table is fetched
(the old one serves as estimate meanwhile). Tables are keyed by **net** income; tables saved before that change
(gross steps) are kept in the database but not used.

## Data and privacy

All tests and seed data are invented. The real spreadsheet is never read by the app and `*.xlsx` is git-ignored.
The database password lives in `.env` (git-ignored).

## Savings ledger (decisions)

- Belongs to the savings targets of the base scenario "Monatsbudget" plus the Säule 3a (key `PILLAR3A`). Other scenarios never book anything.
- The ledger is the source of truth for the emergency balance: once it has entries for the emergency fund, the budget uses its balance. "Stand ändern" books a correction; the scenario field is locked.
- Booked amounts are never rewritten. Booking runs at start-up, daily at 00:10 and whenever the ledger is opened.
- Known limitation: funds are matched by name, so renaming a savings target of the base budget separates its old history.
- Projection: the budget engine runs month by month (the emergency fund fills first, then its share flows to the other funds); credits are counted from the month they start.
