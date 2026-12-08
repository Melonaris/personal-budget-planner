# Requirements: Personal Budget Planner

Status: **DRAFT v3 for approval** (Stage 3, all open questions answered). Source: `budget_lohnprogression.xlsx` + interview answers.
Rule: no calculation in this document is changed silently. Every place where the new app differs from the spreadsheet is marked **[CHANGE]**; things that need your decision are marked **[ASK]** and collected in section 8.

---

## 1. Goals and overview

A web app (first local, later reachable from anywhere through a VPN) that replaces the spreadsheet. It plans one person's monthly budget in CHF from a gross salary:

gross → deductions → net → tax → costs → savings, split over bank accounts.

Goals, in your words:
- Change a value in **one** place (today: 3 near-identical sheets that must be edited 3×).
- Good on desktop, **also a good phone UI**. Desktop is the main device.
- Switch any budget item, group or credit on or off to try things out. In the base scenario "Monatsbudget" there are no switches: it shows what is real, entries are only added and deleted (with confirmation). What was still off there can be switched on or deleted.
- Create, save and compare **scenarios**.
- Tax tables updated **automatically**; an error is shown if that breaks.
- Later: scan bills so that estimated budget items (e.g. electricity) move toward real values.

Success (confirmed by you): one change updates everything, the phone is usable for checking and editing the budget, no more `#REF!`, and a scenario can be compared in seconds.

## 2. Users and roles

- **One person; there are no users.** A password protects the app (login with a session), and demo mode has invented data. (Until 2.0.0 data belonged to a user account.)
- Hosting and VPN access are **not** part of the MVP.

## 3. Data model

All money is stored as exact decimals (not floating point). Currency CHF. Fields marked * are required.

### 3.1 Employer and salary
| Entity | Fields | Notes |
|---|---|---|
| **Employer** | name*, active | You can have more than one |
| **EmployerYearSettings** | employer*, year*, base_gross_monthly*, has_13th_salary*, payments_per_year* (default 12; any number allowed), ahv_rate*, alv_rate*, nbu_rate*, pk_monthly_amount*, notes | Editable at any time. Spreadsheet values: AHV 5.3 %, ALV 1.1 %, NBU 0.2425 %, PK a CHF amount per month |
| **SalaryChange** | employer*, effective_date*, gross_monthly*, note | Log for the separate **salary view** only. Never feeds the budget. |

### 3.2 Budget
| Entity | Fields | Notes |
|---|---|---|
| **Scenario** | name*, is_base, tax_municipality*, safety_margin (default 3 %), homeoffice_days_per_week, holiday_weeks, reference_date | A scenario is a full copy of the budget, including its own tax profile. There is always one base scenario named **"Monatsbudget"** (your normal monthly budget). Other scenarios are copies of it that you can change freely. |
| **BudgetGroup** | scenario*, name*, sort_order, active* | You can create your own groups and switch each group on or off (an off group counts nothing). Spreadsheet groups: Versicherungen, Wohnen, Wohnen+, Weiteres, Subscriptions. |
| **BudgetItem** | group*, name*, amount*, interval* (monthly, quarterly, yearly, or N times per year), active*, **is_essential*** (toggle), account, note, amount_kind | See 3.2.1. `is_essential` marks necessities; the emergency-fund target is based on these. |
| **Account** | name*, bank, kind* (salary, expenses, savings, emergency, investment) | Spreadsheet: Lohnkonto, Ausgaben, Sparkonto, Notfallkonto, Investment |

**3.2.1 Amount kinds** (the spreadsheet hides these inside labels and formulas):
All amounts, including food and dining out, are values **you set and change** in the app; none are fixed in the code.
- `fixed`: a plain amount.
- `shared`: amount ÷ number of people (rent `1487/2`, electricity `480/2` become amount 1487 / 2 and 480 / 2).
- `per_week`: amount × 52/12 (food: 85 per week).
- `per_workday`: amount × (5 − homeoffice_days) × ((52 − holiday_weeks)/12) (dining out: 25 per day).
- `linked`: taken from a credit (3.4).

### 3.3 Savings plan (per scenario)
Edited in the **Sparen** group on the budget page with "Konfigurieren" in the group's "⋯" menu (modal "Sparen konfigurieren"). The scenario settings only hold the on/off switch for the Sparplan (locked while the Sparen group has positions).

The plan is a list of **positions** (Säule 3a is one of them, added by the user like any other). Each position has a **rule**:
| Rule | Meaning |
|---|---|
| PRIMARY ("Fixbetrag") | Must-save amount per month, paid first and in full, whatever the income (shortfall is warned about). |
| FIXED ("Betragsziel") | Up to an amount per month, from what is left after the primary positions. Served first, in list order. |
| PERCENT ("Prozentanteil") | Share of what is left after the fixed positions. With two or more percent positions the shares must add up to 100 % (the dialog shows the rest in red otherwise); a single one is automatically 100 %. |

Every position can also have:
- a **limit**: a CHF amount, or N months of (essential costs + primary savings). From the month after its balance has reached the limit it gets nothing (in the month it crosses the limit it may go past it). Freed money goes only to the other PERCENT positions, in proportion to their shares. FIXED positions never get more than their amount.
- a **start balance** (to become the ledger opening balance) and an optional **account** (Konto).
- the emergency flag (one position): its limit is the scenario's "months of essential costs", its balance comes from the ledger.

Primary positions never count as wealth for the tax profile. The Sparen group shows the sum of all its members (display only).

### 3.4 Credit (replaces the "Darlehen" sheet)
| Entity | Fields |
|---|---|
| **Credit** (belongs to the **user**) | name*, annual_interest_rate*, interest_from (optional), repayment_start_date*, runtime* (months or years), essential, account, paid_off_on |
| **ScenarioCredit** | scenario*, credit*, active (empty = follows the dates, on/off = switched by hand) |
| **CreditDraw** | credit*, date*, amount* (spreadsheet: 6 draws per semester, about CHF 47.4k incl. interest after 5 years) |

Interest is added once a year (5.6). A credit that was added to a scenario appears there in the group "Kredite", see 5.6.

### 3.5 Tax
| Entity | Fields |
|---|---|
| **TaxProfile** (one per **scenario**) | civil_status* (ledig, verheiratet, ...), denomination* (yours: konfessionslos), children and any other input the federal calculator requires (the wealth comes from the savings ledger). Each scenario has its own values, so a scenario with kids does not change "Monatsbudget". Values are entered in a **tax modal** (see below). |
| **Municipality** | name*, ESTV place id (looked up automatically when you add a place), canton. **Mels** and **Hasle b. B.** exist by default; you can add more. |
| **TaxStepConfig** | income_from, income_to, step (spreadsheet: 40 000 to 140 000 in steps of 2 500; you define them) |
| **TaxTable** | municipality*, year*, **profile_hash*** (the tax-profile inputs it was calculated for), status (ok / outdated / failed), fetched_at, origin (auto / manual) |
| **TaxRow** | table*, income_step*, tax_amount* |
| **TaxFetchLog** | municipality, run_at, result, message |

## 4. Features

### MVP

**Tax modal:** clicking the tax value (or a tax button) opens a modal where you enter all inputs for the tax request (civil status, denomination, children, municipality...). The inputs are saved **on the current scenario**. Changing them only affects that scenario. After saving, the app fetches the tax table for that profile.
0. Login and authentication from the start.
1. Employer + yearly settings (salary, rates, PK, 13th salary, payments per year).
2. Budget groups and items (create, edit, reorder, interval, amount kinds, active on/off, account assignment).
3. Monthly calculation (section 5): net, tax, costs, savings, 20 % check.
4. Savings plan: 3a, emergency-fund target with automatic redistribution, user-defined split.
5. Scenarios: duplicate ("Szenario duplizieren": copies every value of the selected scenario, including the year), save, switch, **side-by-side comparison**.
6. Credits with draws, deferred interest and repayment and calculated monthly payment, managed on their own page and added to scenarios.
7. Required-gross calculator (the old "MIN Budget" and "Budget Calculator" in one feature, 5.5). Removed again, see 5.5.
8. Tax tables: automatic fetching about twice a month from the federal tax calculator (swisstaxcalculator.estv.admin.ch), error banner. Tax profile (civil status, denomination), default places Mels and Hasle b. B.; when you add a place the app tries to find its id.
9. Per-account monthly transfer summary.
10. Charts: cost breakdown by group, savings over time, credit balance curve.
11. Salary-change view (separate, no effect on budget). **Decided in increment 5:** (a) a saved log of entries (effective date, new monthly gross, optional employer; the change in CHF and % is calculated against the previous entry of the same employer) with a step chart of the gross over time, and (b) a read-only what-if: pick a scenario and a hypothetical monthly gross and see net, tax, costs, surplus next to today. The what-if uses the scenario's tax table and saves nothing. The log never changes salary settings, scenarios or tax tables. **Later:** the what-if (b) was removed for now, see `future-feature.md`.
12. Phone-friendly UI (responsive).
13. Demo data for development and tests. No import of the spreadsheet (you chose "start fresh").

### Later
- Scan bills, store them, adjust estimates (electricity etc.).
- Actual spending vs plan.
- Export to Excel/PDF.
- Offline use (you answered: not needed).
- Hosting and VPN access (Phase B).

## 5. Business rules and calculations (carried over exactly)

Notation: `Y` = gross per **year** = `base_gross_monthly × 13` with a 13th salary, otherwise `base_gross_monthly × 12`, plus `bonus × 12` (the monthly bonus, 5.9). `G` = average gross per month = `Y / 12`, which is `base_gross_monthly × 13 / 12 + bonus` with a 13th salary, otherwise `base_gross_monthly + bonus`. The budget always uses `G`. **[CHANGE, whole Rappen]** `G = base_gross_monthly + 13th part + bonus`, where the 13th part is `base_gross_monthly ÷ 12` **rounded down to CHF 0.01** (zero without a 13th salary); any fraction of a Rappen in salary or bonus is rounded down too. So `12 × G` can be up to a few Rappen below `Y`. `payments_per_year` (12, 13, ...) only affects how much each payout is (`Y / payments_per_year`), not tax or budget. A 13th salary is taxed as normal income on top of the regular earnings (no special tax). If it is split over 12 payments, `G` is the same.

### 5.1 Deductions
- AHV = `MROUND(ahv_rate × G, 0.05)`, ALV and NBU the same (round to the nearest CHF 0.05).
- PK = the fixed `pk_monthly_amount` (spreadsheet: `D8`, not a percentage).
- **Net** = `G − AHV − ALV − NBU − PK`.
- Spreadsheet equivalent: the deduction rate in the calculators is `AHV + ALV + NBU` = 6.6425 %.

### 5.2 Tax
- **[CHANGE, decided in the tax-fetching increment]** The tax tables are keyed by the **yearly net income** `N = 12 × (monthly gross − AHV − ALV − NBU − PK)` (the spreadsheet looked up the gross). Tax per year = tax row of the **first income step strictly above `N`**:
  `index = MIN(number_of_steps, COUNT(steps < N) + 1)`; if `N` equals a step, that step is used.
  Spreadsheet formula (old, on gross): `INDEX(TABELLE_STEUER, MIN(ROWS(TABELLE_EINKOMMEN), COUNTIF(TABELLE_EINKOMMEN,"<"&12*G)+1), MATCH(domicile, TABELLE_ORTE, 0))`.
- Tables imported by hand must now contain net income steps; tables saved before this change (gross steps) are kept but not used.
- **[CHANGE]** Above the last step, the spreadsheet silently uses the last row (tax understated). The app will show a warning instead and still use the last row.
- Monthly tax = `Y_tax / 12`, **[CHANGE]** rounded **up** to the next CHF 0.05 (unchanged if it already is a multiple). Net after tax therefore has no fraction of a Rappen.
- The tax table used comes from the scenario's municipality **and** its tax profile. Because the profile differs per scenario, tables are fetched and stored per (municipality, year, profile).

### 5.3 Costs and savings
- Monthly amount of an item: `yearly ÷ 12`; `quarterly × 4 ÷ 12`; `monthly` as is. **[CHANGE, whole Rappen]** The monthly amount of every item is rounded **up** to CHF 0.01, so group totals, surplus and the savings split add up from the amounts shown. **[CHANGE]** adds "N times per year" = `amount × N ÷ 12`.
- Only **active** items count (the spreadsheet's "x").
- Group total = sum of its active items. Spreadsheet quirk: the Subscriptions group sums all rows regardless of "x"; the app uses the active flag everywhere. **[CHANGE, confirmed by you]**
- **Formulas in amounts [decided 2026-12-08]:** an item's amount can be a formula (`200 - abos`) with `+ - * /`, brackets, numbers and variables. Every group and item outside Sparen has a variable: its name in lowercase, ä/ö/ü/ß as ae/oe/ue/ss, other accents dropped, every other run of characters as one `_` (`Handy Abo` → `handy_abo`); a name needs a letter and must not become `brutto`, `netto` or `netto_nach_steuern` (monthly gross, net, disposable). Variables are unique per budget across groups and items. An item's variable is its monthly amount as shown (rounded up to the Rappen, after "shared by"), a group's the sum of them; inactive ones count 0. Formulas are worked out after the tax and before the costs, are always monthly and only for Fester/Geteilter Betrag ("shared by" applies to the result). Stored by id, so renaming changes no result. Refused when saving: unknown names, a constant divisor of 0, circles (a group links to its items; an item using its own group is a circle). Counts 0 with a warning: a negative result, a division by 0 at run time, `netto_nach_steuern` without a tax table, and (safety net) a circle. Deleting what a formula uses is refused.
- **Disposable = Net − monthly tax.** (Spreadsheet: `D21 = E4 + D1`, where `E4` contains the deductions and tax as negatives.)
- **Surplus** = `Disposable − sum of group totals` (spreadsheet `E98`).
- **Target shares [decided 2026-12-08]:** any group, any position outside Sparen and the Sparen group can have one optional target: a whole percentage (0–999) of a base, mode **at least** or **at most**, pill **always** or **only warnings**. Bases (monthly): the necessary sum (positions and credits marked Notwendig plus Fixbetrag Sparen positions marked notwendig), net after taxes, net, gross. A group is measured by its total, a position by its monthly amount, **Sparen by the surplus**. Met when `value × 100 ≥ base × percent` (at least) or `≤` (at most): amounts are compared, never the rounded share. The share is shown rounded down for at least, up for at most; none when the base is ≤ 0 (still checked by the same rule). A necessary base of 0 is not checked; net after taxes and the surplus wait for the tax. Switched-off groups and positions are not checked; Sparen always is. The Sparen target replaced the scenario's savings threshold (default: at least 20 % of net after taxes, pill always) and can be removed. Kredite (generated) and positions inside Sparen have no targets. Group and position targets are checked independently.

### 5.4 Savings split
- Step 1: pillar 3a = `yearly ÷ 12`, taken off the surplus.
- Step 2: `Remaining = Surplus − 3a`; each target gets `Remaining × share`.
- **[CHANGE, whole Rappen]** Primary amounts are rounded up to CHF 0.01, fixed amounts down. Costs are already in whole Rappen, so `Surplus` and `Remaining` are too. The shortfall warning compares the rounded values.
- **[CHANGE, rounding sink]** Every percentage position is rounded down to CHF 0.01 except one, the sink, which gets what is left, so they add up exactly. Only a percentage position without a limit (and with a share) can be the sink; if none is chosen it is the first such one. If every percentage position has a limit, the first one that is not full takes the rest; if all are full, the money stays unassigned.
- Spreadsheet default shares: emergency 50 %, fund `(100 % − emergency) ÷ 2` = 25 %, savings account 25 % (`D101 = (100% − D100)/2`, `D102 = D101`).
- **[CHANGE]** Shares are free percentages you define (must total 100 %).
- **[CHANGE]** When the emergency fund balance reaches its target, its share is redistributed to the other targets in proportion to their shares.
- Emergency-fund **target** = `emergency_fund_months × sum of monthly amounts of all active items with is_essential = on` (default 6 months). **[CHANGE]** The spreadsheet instead used 6 × (basic groups + 3a − leisure items), with inconsistent ranges in `F100`; your answer replaces that with the essential toggle.
- While `emergency_fund_balance < target`, the emergency share is paid in. When balance >= target, its share goes to the other targets (proportional to their shares). If you withdraw money, the balance drops and filling resumes.
- "Months to reach the target" = `(target − balance) ÷ monthly emergency contribution`.
- Pillar 3a counts as essential (confirmed by you, as in the spreadsheet). It is part of the target calculation: `emergency_fund_months × (essential items + 3a monthly)`.

### 5.5 Required gross for a target (old MIN Budget / Budget Calculator)

**Removed from the app on 2026-12-04:** the card on the budget page and its endpoint no longer exist. The text below describes the old behaviour.
Inputs: target disposable income `T`, PK, deduction rate `r = AHV + ALV + NBU`, safety margin `m` (3 %), municipality.
- Note on signs: the spreadsheet stores PK as a **negative** number (`E8 = −276.3`), so its `(goal − PK)` really adds the pension contribution. In the app PK is a positive amount and the formulas read `T + PK`. Result is identical; verified against the spreadsheet's cached values.
- Start: `G₀ = (T + PK) / (1 − r)`.
- Repeat 10 times: `tax_k = tax(12 × (G_k × (1 − r) − PK)) × (1 + m)` (lookup on the yearly net, see 5.2), `G_{k+1} = (T + PK + tax_k/12) / (1 − r)`.
- Result is the last `G` and its yearly tax.
- Target `T` is either entered manually (Calculator: 5000) or derived from costs: `T = sum of group totals / 80 × 100` (MIN Budget, i.e. costs equal 80 % of disposable, which leaves the 20 % savings).
- The spreadsheet always iterates exactly 10 times; the app keeps 10 (confirmed) and shows a note if the result has not settled.

### 5.6 Credits **[CHANGE, decided on 2026-12-04: yearly interest, credits independent of scenarios]**
- **Interest** is charged once a year, on **31 December**, on what is still owed that day (after the December payment): always the full yearly rate, added to the debt. There is no interest before `interest_from`; without that date it starts with the first draw. This is the only method (the monthly compounding of increment 4 is gone).
- **Monthly payment** `p`: always the same amount, so that the balance is zero after the runtime of `n` months, rounded **up** to CHF 0.01. The last payment can be smaller. If rate = 0: `p = B / n` with the balance at repayment start `B`.
- Outputs: monthly payment, total interest (accrued + paid), exact duration, schedule of balances.
- Example: CHF 20'000 at 2 %, interest and repayment from January 2029, 60 months: 346.67 per month, about CHF 800 interest in total.
- **Credits belong to the user**, not to a scenario. The page "Kredite" lists them; editing one changes it in every budget, deleting one (with confirmation) removes it from all. Duplicating a scenario does not duplicate the credits, the copy refers to the same ones.
- **In a budget** a credit is added with "Kredit hinzufügen" and can be removed again without deleting it. The group "Kredite" is only there while the budget has a credit and has no show/hide setting.
- **When it counts:** from the month of the repayment start to the month of the last payment. Before that it is shown in grey ("ab 01.2029"). Outside the base scenario it can be switched on and off by hand as often as wanted; one switched by hand no longer follows the start date. Payments fall on the **last day of each month**. A credit is not "essential" unless you mark it so.
- **Paid off:** after the last payment, or when marked as "abbezahlt" by hand, a credit disappears from **every** budget and can no longer be added. It stays in the section "Abbezahlt" (folded, only there if it has an entry). Taking the mark back or extending the runtime brings it back into the budgets it was in.
- Not included: extra payments, a "paid off by" date, a typed-in monthly amount.
- **Migration (V23):** credits that are equal in every value were merged, different ones with the same name got the name of their scenario added.
- **Accounts** belong to the user. Items, savings targets and credits can point to one account. The transfer summary per account lists assigned items, credit payments and savings shares; everything without an account (and the pillar 3a payment) is collected under "Ohne Konto".
- Spreadsheet reference values for tests: rate 0.7 %, 10 years, 5-year deferral, `H9 = 47 425.60`, payment 410.59 per month. The payment of the app differs slightly, because interest is charged per calendar year.

### 5.7 13th salary
The spreadsheet's switch is half broken (`#REF!`). Resolved with your answer: see the notation at the top of section 5. The 13th salary is one more `base` per year (never of the bonus), taxed as normal income, budget uses `Y / 12`.

### 5.8 Tax fetching (tax-fetching increment, extended for the savings forecast)
Source: the calculator of the Federal Tax Administration (ESTV), an internal service without a documented API. Only tax inputs are sent (no names), with a generic User-Agent.

- **The tax of a year is the income tax plus the wealth tax.** The income tax is looked up in the income table on the net income of the budget; the wealth tax is looked up in the wealth table on the wealth at 31 December of the year before. The budget page shows one total, "Steuern". The tax of a month is the yearly tax divided by 12 (rounded up as before).
- **Income table:** per scenario profile one table with the **net** income steps 65'000 to 140'000 in steps of 2'500 (31 steps), fetched **at wealth 0**. The ESTV is asked for the tax on exactly each net income step (as "net income", no deduction logic needed) and the answer is stored under that step; the lookup rule is in 5.2. Stored value: `TotalNetTax`.
- **Wealth table:** per municipality, year and household (civil status, denomination, children; no age, no wealth) one table fetched **at income 0**: wealth 0 is always 0 and is not requested, then CHF 20'000 to 600'000 in steps of CHF 20'000 (30 requests). The wealth tax is read from the answer as `FortuneTaxCanton + FortuneTaxCity + FortuneTaxChurch`, not from the total. The highest wealth is asked first: if everything is 0 there, the ESTV has no rates for the year yet (a low wealth at income 0 is legitimately 0, so only the highest tells).
- **Lookup in the wealth table:** the wealth is rounded **up** to the next step (0 stays 0) and the table value is taken. Above the last step the table is continued with the slope of its last two steps per step, and the budget shows the warning "Vermögenssteuer berechnet, kein Tabellenwert" (with the highest wealth of the table; in the forecast also the first month). Without a wealth table the income tax alone is used, with a warning; a wealth of 0 needs no table.
- **Wealth:** balance on 31 December of the previous year of all savings positions in the savings ledger, without the Säule 3a and the PRIMARY positions (locked money). Without any ledger value the wealth field of the scenario is used. In the forecast the wealth of a later year is the projected balance at the end of December of the year before; the tax is recalculated every January. Salary and tax law stay as today.
- **Inputs sent:** municipality (ESTV location id, looked up once and saved), tax year = scenario year (either the current year, which moves on by itself on 1 January, or a fixed one; "Monatsbudget" and new scenarios follow the current year by default), civil status and denomination (mapped to the ESTV codes), children (age 8 is sent for each, unknown), **age** (31 December of the tax year, from the birthday in "Einstellungen"; a spouse gets the same age and denomination), wealth (0 for the income table, a step for the wealth table) and net income (0 for the wealth table). There is no partner income.
- **Table profile** (a new income table is needed when it changes): civil status, denomination, children, age. The salary, its deductions and the wealth are not part of it.
- **When:** in the background after saving the tax inputs, the salary settings or the birthday, once at startup and every night at 03:30. A table that cannot be fetched is retried after 6 hours; if the ESTV has no rates for the year yet (it answers with zeros) about every 14 days until they exist, then the check stops by itself.
- **Politeness:** one request at a time, 5 seconds between requests plus up to a second of jitter. After "too many requests" (HTTP 429/503) the pause doubles (at least `Retry-After`, at most 5 minutes) and returns to 5 s after 10 good requests. After 3 failures in a row the job stops and retries later. Rows are saved one by one, so an interrupted job continues where it stopped.
- **Limit per hour:** at most 61 requests (`app.tax.max-requests-per-hour`) in any rolling hour, so one municipality's income and wealth table fit in one hour and several municipalities are spread out. Every request, the location search included, is written to the database, so a restart does not forget them.
- **Queue:** the missing tables are fetched in a fixed order: the current year of the budget in use (Monatsbudget) first, its income table then its wealth table, then the other budgets and years. The tax dialogs and the loading note of the budget page show where a table stands: "In der Warteschlange: Position 2 von 4, startet in ca. 38 Minuten", "Wird geladen: 12 von 31 Zeilen, fertig in ca. 3 Minuten" and "Pausiert bis 14:35". The times are estimates from the missing rows, the pauses and the limit per hour, recalculated at every look.
- **Complete only:** a table is used for the calculation only when all its steps exist. Until then the **latest complete income table of the same municipality and household** (civil status, denomination, children) of any other year or profile is used as an **estimate**; the budget shows "Schätzung auf Basis der Steuertarife von <Jahr>". Without such a table the calculation says `NO_TAX_TABLE`. Income tables saved before the wealth table existed hold the wealth in their profile; they are not found by the new profile, so they serve as estimates until the new ones are fetched (31 requests per budget and year).
- **Failures** (year not published, birthday missing, municipality not found/ambiguous, too many requests, other errors) are shown in the tax dialog with a "retry now" button. There is no manual import.
- **Open assumptions (to confirm):** divorced and widowed people are sent as single; children are sent with age 8; `TotalNetTax` (not `TotalTax`) is stored for the income table; the wealth allowance differs per canton and household and was only checked for Mels (single, no confession, 2026).

### 5.9 Monthly bonus
- A CHF amount paid every month on top of the salary (for example 80.60). Each employer has a switch for it, off by default.
- **Dated versions:** amount (0 or more) and "valid from"; a version counts until the next one. A version on the same date is replaced.
- The version valid on the same reference day as the salary and the deductions counts (the scenario year decides it: today inside the year, else its last day for a past year or its first day for a future year).
- Before the first "valid from" date the bonus is 0 (unlike the deductions, which fall back to the oldest version).
- Switch off: no bonus counts for any date; the saved versions are kept.
- The 13th salary never raises the bonus. AHV, ALV and NBU are calculated on `G` including the bonus, each rounded to 0.05 on its own; PK is subtracted last; the tax follows from the resulting net.
- Yearly gross uses the bonus of the reference day × 12, also if another version starts during the year.
- The salary history shows the base salary without the bonus.
- Edited in the employer dialog (add and edit); nothing is stored until "Speichern". For a new employer the bonus is valid from the entry date.
- Example (AHV 5.3 %, ALV 1.1 %, NBU 0.2425 %, PK 250, base 6'000, bonus 80.60): with a 13th salary gross 6'580.60, AHV 348.75, ALV 72.40, NBU 15.95, net 5'893.50, yearly gross 78'967.20; without it gross 6'080.60, net 5'426.70, yearly gross 72'967.20.

## 6. Non-functional needs

- **Performance:** small data (one person, tens of items, a few hundred loan rows). Every screen should update in under 1 s.
- **Security and privacy:** salary data stays local in the MVP; no third-party services; secrets not in the code; passwords hashed (Phase B). Demo data only in tests, never the real file in the repo.
- **Accessibility:** readable contrast, keyboard use, touch targets at least 44 px, works with browser zoom.
- **Phone:** all MVP screens usable at about 375 px width.
- **Backups:** the local database can be exported and restored with one command; a documented backup for Phase B.
- **Correctness:** every calculation and rule in section 5 has automated tests with demo numbers. Decimal arithmetic, CHF formatting `1'234.50`.
- **Language:** German first. All texts live in translation files so a second language can be added without touching the code.
- **Retention:** keep all data until you delete it (assumption).

## 7. Assumptions

- Single currency (CHF), single user.
- The spreadsheet remains untouched; the app never writes to it.
- Tax tables follow the personal situation set in the tax profile (civil status, denomination). The spreadsheet's original settings are unknown.
- No import (you chose "start fresh"); the app starts with demo data you can delete.
- Hosting and VPN are decided after the MVP works. Login exists from the start.

## 8. Open questions

All questions from v1 and v2 are answered. Decisions taken: required-gross calculator keeps exactly 10 iterations; tax profile includes civil status, denomination and children, edited per scenario in a modal (partner income and a manual wealth per profile were dropped in the forecast increment); tax lookup was on gross salary (`12 × G` / `Y`), changed to the yearly net income in the tax-fetching increment (5.2); pillar 3a counts as essential.

Remaining item, to be checked in Stage 4 (not a decision for you yet):
1. **Tax fetching feasibility:** whether the federal tax calculator can be queried automatically, and if not, how manual import works. I'll report what I find.


## 9. Charts and savings ledger (decided)

- New page "Diagramme": cost breakdown per group, savings over time (booked history solid, projection dashed, horizons: end of this year, end of next year, in 5 years), credit balance curve. Every chart also has a table view.
- Savings history is a ledger of real balances. Opening balances are entered once (default 0, emergency fund prefilled). The app books the base budget's monthly amounts at each month-end with catch-up (flagged "nachgebucht"); withdrawals, extraordinary deposits and corrections are entered by hand. A withdrawal that would make a balance negative is rejected.
- The ledger is the source of the emergency balance (see README).

## 10. Tasks ("Aufgaben")
- A tab with the things the app asks you to do. Open tasks show a badge with their number in the navigation. A task can be marked done and opened again; done tasks stay in a list below.
- A task is created by a **rule** (one class per kind of task, see `TaskRule`) and exists once per user, kind and year. Rules run when the list is opened, at startup and every night, so a task also appears if the app was not running on its day. A done task never comes back.
- **Year-end check** (first kind): from **31 December** of a year the task "Jahresabschluss <year>: Stände prüfen" appears. It asks you to check the ledger balances on 31.12. and to enter the value of the investment fund for the next tax year; those values are the wealth of that tax year (5.8). A link leads to the diagrams/ledger page. No task is created for years before the user existed.
- More kinds of tasks are added later as new rules plus texts in the translation file.
