# Future features

Ideas that were decided or sketched but are **not built**. Nothing here is in the code.

## Several jobs at once in one scenario

Built once and removed again on request (see git history of `develop`, branch `feature/remove-multiple-jobs`,
for the removed code). The rules that were decided:

- A scenario has one main job plus up to 5 further jobs (an employer can appear only once per scenario).
  Same year for all jobs; salary, rates and PK come from each employer's settings for that year.
- Every job is deducted on its own (AHV, ALV, NBU rounded to CHF 0.05 per job, PK per job); the results are added up.
- Tax: ONE lookup on the **sum of the yearly grosses** (the existing rule: the table is looked up on gross).
- A missing salary setting for any job blocks the calculation (`NO_SALARY_SETTINGS`).
- "Benötigter Bruttolohn" works for one job only: with several jobs it is open which job carries the difference.
- What-if (Lohn page) changes the gross of a chosen job, the others stay as saved.
- API sketch: `extraEmployerIds` on the scenario (left out = unchanged, empty = none) and `employerId` on the what-if.

Open points before building it again:

- **Tax table fetching with several jobs:** the fetched tables are keyed by gross, but the ESTV request needs a net
  (derived from the gross with each job's deductions). Options discussed: split the combined gross in today's
  proportion between the jobs, or let only the main job vary while the others stay fixed. Not decided.
- A table then depends on all jobs' rates and PK.
- The savings projection and the what-if need a rule for which job changes.

## Other ideas

- Login throttling (slow down repeated wrong passwords).
- Backup and restore with one command.
