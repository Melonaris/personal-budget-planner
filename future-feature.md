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

## Other ideas

- Login throttling (slow down repeated wrong passwords).
- Backup and restore with one command.
