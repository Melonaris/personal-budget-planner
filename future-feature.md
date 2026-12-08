# Future features

Ideas that were decided or sketched but are **not built**, or only partly (then the section says what exists).

## Several jobs at once in one scenario

Built once and removed again on request (see git history of `develop`, branch `feature/remove-multiple-jobs`,
for the removed code). The rules that were decided:

- A scenario has one main job plus up to 5 further jobs (an employer can appear only once per scenario).
  Same year for all jobs; salary, rates and PK come from each employer's settings for that year.
- Every job is deducted on its own (AHV, ALV, NBU rounded to CHF 0.05 per job, PK per job); the results are added up.
- Tax: ONE lookup on the **sum of the yearly grosses** (the existing rule: the table is looked up on gross).
- A missing salary setting for any job blocks the calculation (`NO_SALARY_SETTINGS`).
- What-if (if built again, see below) changes the gross of a chosen job, the others stay as saved.
- API sketch: `extraEmployerIds` on the scenario (left out = unchanged, empty = none) and `employerId` on a what-if.

Open points before building it again:

- **Tax table fetching with several jobs:** the fetched tables are keyed by gross, but the ESTV request needs a net
  (derived from the gross with each job's deductions). Options discussed: split the combined gross in today's
  proportion between the jobs, or let only the main job vary while the others stay fixed. Not decided.
- A table then depends on all jobs' rates and PK.
- The savings projection and the what-if need a rule for which job changes.

## Check after the app was off for a long time (missed months)

Goal: the backend keeps the finances moving on its own, also without the frontend. After a long gap it must not
assume that everything happened as planned.

The idea:

- The backend records every day that it ran (a stored "last run" date or a log).
- On startup it checks that date. If it is more than a month ago, I have to confirm by hand what really happened in
  the missed months, for example: the credit payments were made, the savings deposits were made.

Today: at startup and every night the savings ledger books every missed month-end by itself
(`LedgerService.catchUp`) and marks it as caught up. It calculates with **today's** date and budget, not those of the
missed month, so year, salary and credits can be wrong for that month.

Open points before building it:

- Do missed months wait for the confirmation, or are they booked and then corrected?
- Where to confirm: a task in "Aufgaben" would fit; without the frontend it needs an API call.
- What can be answered per month: yes, no, or a different amount (savings per position, each credit payment).
- Each month should be calculated as of its own month-end. Changes of budget amounts during the gap are still not
  known, because old versions of the budget are not kept.
- "More than a month" still lets one month-end pass unnoticed (a gap of three weeks over the 31st). Decide whether
  any missed month-end should ask.

## What-if calculation ("Was wäre wenn?")

Built once on the Lohn page and removed again on request, for now (see git history for the code).

- Pick a scenario and a hypothetical monthly gross; see gross, net, tax, disposable, costs, surplus and savings share
  next to today, with the difference. Nothing is saved.
- Used the scenario's tax table and the saved pay model and deductions; only the base gross was replaced.
- API: `GET /api/scenarios/{id}/what-if?gross=` (a gross of 0 or less was rejected).

## 14th monthly salary

Some employers pay 14 monthly salaries. Today an employer has either 12 or 13 ("13. Monatslohn" on or off).

Open points before building it:

- The pay model needs the number of salaries (12, 13, 14) instead of the yes/no flag (database, API, calculation,
  employer dialog, text on the Lohn page).
- In which months the 14th is paid, and whether it is chosen separately from the 13th.
- Yearly gross, deductions and the tax lookup then use 14 salaries.

## Properly implement "Diagramme" and "Vergleich"

Both are already partly implemented, but hidden from the "⋯" menu for now.

What exists:

- "Diagramme" (`/diagramme`, `pages/charts`): cost breakdown per group, savings over time (booked history and
  projection), credit balance curve, each also as a table, and the savings ledger with opening balances and entries.
- "Vergleich" (`/vergleich`, `pages/compare.ts`): scenarios side by side, with a difference column when two are chosen.

Both pages can still be opened by their address. The task "year-end check" links to the savings ledger on "Diagramme".

To do:

- Decide what each page has to show and finish it.
- Put both back into the "⋯" menu (`pages/shell.ts`, desktop and phone menu, and the highlight of the "⋯" button).

## Change savings balances only in the Monatsbudget

Goal: adding, subtracting and setting a balance is only possible in the default budget (★ Monatsbudget).

- In the Monatsbudget the window of a savings position stays as it is.
- In every other budget the same window is read-only: balance and chart stay, the controls are gone, and so is the
  button that starts the savings ledger.
- Instead it shows a short note, always and without a button: balances are changed in the Monatsbudget.

Today: the window books from any budget (`pages/budget/position-detail.ts`) into the one shared ledger. Only the
Monatsbudget books by itself at month-end.

Open points before building it:

- The ledger on "Diagramme" belongs to no budget view. Proposed: entries can still be added and deleted there.
- The ledger API does not know which budget is being viewed. Proposed: block in the frontend only.

## Salary raises in the savings forecast

The savings forecast (month picker on the budget page) keeps the salary as it is today. Planned raises and cuts from
the salary-change log are ignored; the tax follows the savings (wealth of the year before) but not a new salary.
Goal: let the forecast follow planned raises.

## Partner in the tax calculation

Married people are sent to the tax calculator with the partner's age and denomination of the first person and no partner
income, so the tax of a couple with two incomes is not right. Goal: enter a partner's income and have the tax table
(and the wealth tax of the household) follow it. The partner income field was removed from the tax details until then.

## Home ownership (Wohneigentum)

Goal: take the taxable rental value and the deductions of a home (mortgage interest, upkeep) into the tax. The
calculator of the budget takes the net income, so the tax needs the extra income and deductions as input.

## Changelog page from the version number

Goal: clicking the version of the app opens a page that shows the changelog, so you can see what changed.

Proposed, not confirmed:

- An in-app page, not a link to GitHub: it matches the running version, works offline and does not depend on the
  repository being visible.
- Newest version first, with date and the Added / Changed / Fixed groups; the running version is marked.
- Generated from `CHANGELOG.md` at build time, so there is one source. "Unreleased" is hidden in released builds.
- The version looks clickable (underline on hover or a small icon).
- Left out for now: a "What's new" popup after an update, search and filtering. A small dot next to the version until
  the page was opened is possible later.

Open points before building it:

- The frontend image only sees `frontend/`, but `CHANGELOG.md` is in the repository root: the build setup has to
  make the file available.

## Target shares for groups and positions

Goal: give any group and any single position a target share (optional for both) and see whether it is kept.

A target has:

- A percentage.
- What it is a share of: the necessary sum (total of the positions marked «Notwendig»), net after taxes, net income or
  gross income.
- A mode: **at least** or **at most**. Exactly on target counts as met.
- A pill setting, per target: **always** (green when met, red with the percentage and message when missed) or
  **only warnings** (nothing when met).

What is measured: a group counts the sum of its positions, a position its own amount. **Sparen is different:** it
counts the surplus left after all costs and deductions, as today.

Sparen uses the same mechanic and its target is editable. Default: at least 20 % of net after taxes, pill always shown.
It replaces today's savings target setting; existing budgets keep their percentage.

Today: only the savings share is checked, as a minimum share of net after taxes (`BudgetCalculator`, "surplus and the
check").

Proposed, not confirmed:

- The shown value is rounded down for "at least" and up for "at most", so it never reads as the target while the check
  says it is missed.
- New targets on other groups and positions start with "only warnings".
- Group and position targets are checked independently of each other.

## Formulas in budget amounts

Goal: an amount can be a number or a formula, for example `200 - abos`.

- Every group and position has a variable: its name in lowercase with `_` between words (`Handy Abo` → `handy_abo`).
- A group's variable is the sum of its positions, a position's variable its own amount.
- Income is available too: `brutto`, `netto` and `netto_nach_steuern`.
- Only budget positions: savings positions and Sparen have no variables and take no formulas (using the surplus would
  go in a circle).
- Variables belong to one budget. A duplicated budget keeps the same variable names, and its formulas use the copy's
  own groups and positions.
- Renaming updates the variable in every formula; the results do not change. A formula therefore has to remember the
  group or position it means, not the typed word.

Needed for this: names must be unique within a budget. Today only budget names are checked, not group or position names.

Proposed, not confirmed:

- Unique means unique variable: across all groups and positions of a budget, also in different groups, and `Handy Abo`
  equals `handy_abo`. Existing duplicates get a number once at the update ("Abos 2").
- Values are monthly (a yearly 120 counts as 10); inactive groups and positions count as 0.
- Operators `+ - * /` and brackets.
- Unknown names and circles are refused when saving. Deleting something a formula uses is blocked, with a list of the
  formulas.
- A negative result counts as 0 and shows a warning.
- The field keeps the formula, the list shows the calculated amount.

## "⋯" menu on the budget page

Goal: a menu in the top bar of the budget page with:

- Settings, delete, duplicate and new (empty budget).
- Show variables: swaps the names on the page for their variables, to see what is what (needs the formulas above).

Proposed, not confirmed:

- Settings means those of the shown budget. Delete comes last and is not available for the Monatsbudget.
- Show variables is a toggle: choosing it again brings the names back.

## Other ideas

- Login throttling (slow down repeated wrong passwords).
- Backup and restore with one command.
