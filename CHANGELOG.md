# Changelog

What is new in each version. A version's entries are also the text of its GitHub release page.
New entries go under "Unreleased"; the release script gives them the version and date.

## [Unreleased]

## [4.2.1] - 2026-12-22

### Fixed
- An open page that waits for tax data no longer keeps you logged in: only what you do yourself counts as activity. Before, an open tax table did this for as long as it was open.

## [4.2.0] - 2026-12-22

### Added
- Several pages can be open at once in tabs, for example two budgets, or a budget and a "Lohn". Each tab says what it shows ("Budget: Monatsbudget", "Lohn: Muster AG"); "+" opens another one.
- Tabs can be shown side by side: drag a tab to the left or right side of the page, or use the button at the end of the tabs. Up to three columns fit next to each other. They are equally wide until you drag the border between them, and each one scrolls on its own.
- A change in one tab shows in the other open ones right away, and the open tabs are still there the next time you open the app.
- On phones and in narrow windows the tabs are there too, one page at a time.

### Changed
- The pages adapt to the width of their column, so a budget is readable next to another page.

## [4.1.0] - 2026-12-21

### Changed
- The app has a new logo, a wallet, in the header and as the tab icon.
- The app and its logo have their own color, set where it runs; without a setting both are grey.

## [4.0.1] - 2026-12-20

### Changed
- Data of the old login is removed from the database.

## [4.0.0] - 2026-12-20

### Changed
- You log in once at the SSO service (sso.schwiede.ch) for all apps; the budget's own login page and password are gone.
- "Abmelden" logs you out at the SSO service; after the next login you are back on the page you were on.

## [3.14.0] - 2026-12-17

### Changed
- In a savings position's chart, "1 Monat" and "6 Monate" start at the first booking when the position is younger than that, instead of showing empty time before it.

## [3.13.0] - 2026-12-08

### Added
- Every group and every position outside Sparen can have a target share: a whole percentage of the necessary costs, net after taxes, net or gross income, either at least or at most. Set it in the group's "⋯" menu (Zielanteil …) or in the position's window.
- A target shows a short pill with the share next to the sum or amount: green when it is kept and red when it is missed, with the message under the group heading or position name. With "Nur Warnungen" it shows only when the target is missed. Exactly on target counts as kept.
- Switched-off groups and positions keep their target but are not checked. Without any positions marked Notwendig, a target on the necessary costs is not checked.

### Changed
- The savings target is set in the Sparen group's "⋯" menu (Sparziel …) instead of the budget settings, and works like the other targets: at least or at most, of any of the four bases, pill always or only on warnings. It can also be removed; the Sparen card then shows the share in grey. Every budget keeps its savings target (default at least 20 % of net after taxes).
- The share is rounded down for "at least" and up for "at most", so it never reads as the target while the target is missed.
- In "Vergleich", the savings share is red when the budget misses its savings target.

## [3.12.0] - 2026-12-08

### Added
- The amount of a budget position can be a formula: switch the position's amount from Betrag to Formel and type, for example, `200 - abos`. In it every group and position can be used by its name in lowercase with `_` (Handy Abo → `handy_abo`), together with `brutto`, `netto` and `netto_nach_steuern`, with `+ - * /` and brackets. A group counts the sum of its positions, a position its monthly amount; switched-off ones count 0.
- While you type a formula, a list suggests the groups, positions and income that fit the word at the cursor, with their monthly amounts; arrow keys and Enter or Tab take one, Ctrl+Space shows all.
- The list shows what a formula comes to, the formula itself only in the position's window; a formula that comes out below 0, divides by 0 or cannot be worked out counts as 0 and is marked with ⚠.
- Renaming a group or position updates every formula that uses it, and a duplicated budget's formulas use the copy's own groups and positions.

### Changed
- Groups and positions in one budget need names of their own (`Handy Abo` and `handy_abo` count as the same). Existing duplicates were numbered once ("Abos 2"), as were names that clash with `brutto`, `netto` or `netto_nach_steuern`; names without a letter got "Gruppe" or "Position" in front. Sparen is not affected.
- A formula is always per month and only possible with Fester or Geteilter Betrag. Formulas that use an unknown name, divide by 0 or go in a circle are refused, and a group or position that a formula uses cannot be deleted; the message names the formulas.

## [3.11.0] - 2026-12-07

### Added
- In the window of a Sparen position you can choose how far back the chart and its bookings go: 1 month (default), 6 months or everything.

### Changed
- For today the chart of a Sparen position shows only the past; for a future month it shows only the way from today's balance to that month.

### Fixed
- Hovering over the chart of a Sparen position shows only the balance after a booking: the lower end of a withdrawal, the upper end of a deposit.

## [3.10.0] - 2026-12-07

### Added
- The window of a Sparen position shows every deposit, withdrawal and monthly booking as its own step up or down in the chart, and lists them below it.

## [3.9.0] - 2026-12-07

### Changed
- The "Notwendige" button is greyed out while it is off, so it no longer looks like the other buttons in the bar.

### Fixed
- With "Notwendige" on, Sparen positions marked "Notwendig" now light up too.

## [3.8.2] - 2026-12-07

### Fixed
- Sparen positions of type Fixbetrag (e.g. Säule 3a) have a "Notwendig" switch; it decides whether they count towards the essential costs behind "Monate Kosten" limits and the emergency fund target (existing Fixbetrag positions stay on).

## [3.8.1] - 2026-12-06

### Fixed
- Sparen positions with a fixed amount that are marked "Notwendig" now count as essential costs: limits in "Monate Kosten" and the emergency fund target include them. The switch is only offered for fixed-amount positions.

## [3.8.0] - 2026-12-06

### Added
- Sparen positions can be marked "Notwendig" like budget items; the "Notwendige" button on the budget page then lights them up too.

### Fixed
- Sparen positions: the emergency fund's start amount is now hidden and locked too once the savings ledger tracks it.

## [3.7.0] - 2026-12-06

### Changed
- Sparen positions: as soon as an amount has been booked for a position, the start amount field disappears and can no longer be changed; the account then sits next to the limit field.

## [3.6.0] - 2026-12-06

### Added
- Budget page: a "Notwendige" button next to the month highlights all positions marked as necessary and greys out the others.

### Changed
- Sparen positions: once a start amount is saved, it can no longer be changed.

## [3.5.1] - 2026-12-06

### Changed
- Line charts: the "Heute" label sits lower, the chart runs a little past the last point so its month label is centred and fully visible, and the time axis shows fewer labels the further ahead you look (months, then years, then every 2nd, 5th or 10th year).

## [3.5.0] - 2026-12-06

### Fixed
- Sparen group: the note icon of a savings target is now always visible and looks and works like in the other groups (hover, keyboard focus or tap shows the note).

## [3.4.0] - 2026-12-06

### Fixed
- Savings chart and savings detail: the dashed forecast line now rises in a straight line when the monthly saving is the same each month; the first segment no longer looks steeper than the rest.
### Added
- A position with a note now shows a small note icon before its amount; hover it, focus it with the keyboard or tap it to read the note.
### Added
- Savings positions in the Sparen group can carry a note (edit it in the position window of the Sparen settings); a small note icon appears on hover and shows it, and the note is also shown in the position's detail window. Each budget keeps its own note, like its start balance.

## [3.3.3] - 2026-12-06

### Fixed
- Savings detail: the last month on the chart axis is no longer cut off at the right edge («Dez. 26» was shown as «Dez. 2»).

### Changed
- Savings detail: a point in the forecast is titled «Ende Dezember 2026 (Prognose)», so it is clear that it is the expected balance at the end of the month and not the current balance.

## [3.3.2] - 2026-12-06

### Fixed
- Budget: when the savings target is missed, the red pill on the Sparen card only shows the percentage, so the total stays in place. The message «Sparziel von … nicht erreicht» is shown under the heading.

## [3.3.1] - 2026-12-06

### Changed
- Changelog: the list now goes back to the first release, 1.0.0.

## [3.3.0] - 2026-12-06

### Added
- Changelog: the version at the bottom of every page opens the list of what is new in each version.

## [3.2.0] - 2026-12-06

### Added
- Budget: hovering the yearly tax («Steuern (… / Jahr)») shows a small card with the income tax, the wealth tax and the total.

### Changed
- Budget: the note shown while the tax data loads is smaller. It stacks its lines and shows only what is being loaded right now («Einkommen: 16 von 31 Zeilen»), not the queue position.

## [3.1.0] - 2026-12-06

### Added
- Savings forecast: a month picker (up to 50 years ahead) on the budget page. With a future month selected, a savings position shows the expected balance at the end of that month and how much it grew, assuming the salary stays as today and no interest. The tax of each year is calculated from the wealth at the end of the year before, so it grows with the savings. Nothing is booked, and balances cannot be changed while a future month is selected.
- Part-time work: an employer has a Pensum (100 % by default) next to the gross salary, which is the salary for that Pensum. Below 100 % the dialog shows what the salary comes to at 100 %.
- Salary changes: the new types «Pensumerhöhung» and «Pensumreduktion» set a new Pensum from a date on. The app checks that it is really higher or lower than the Pensum before that date.
- Salary history: a new column shows the Pensum of each entry.

### Changed
- Taxes: the tax now consists of the income tax and the wealth tax, calculated from the wealth at the end of the year before (the budget page shows the total). Without a wealth tax table the income tax alone is used, with a warning; above the highest value of the table the wealth tax is calculated and flagged.
- Tax data loading: at most 61 requests per hour go to the tax calculator of the Bund. The tax dialogs and the budget page show the place in the queue and when a table starts and is done («In der Warteschlange: Position 2 von 4, startet in ca. 38 Minuten»), and until when loading is paused. Tax tables saved so far are used as estimates until the new ones are loaded.
- Savings balances can only be changed in the Monatsbudget. In every other budget the window of a savings position shows the balance and chart, with a note and a button that opens the same position in the Monatsbudget, where balances can be changed.

### Removed
- Partner income in the tax details, and adding a tax table by hand: the tax tables are loaded from the Bund.

### Fixed
- Savings share: it is shown rounded down (below 1 % as «<1 %»), so it no longer reads 20 % while the target of 20 % is reported as missed. When the target is missed, a red pill shows the share together with the message.

## [3.0.0] - 2026-12-06

### Changed
- Updating needs action: back up the database first. This version changes how your data is stored, and going back to an older version needs that backup (see «Upgrading to 3.0.0» in the README).
- Updating: your data stays as it is. If the database holds more than one user, the app does not start and changes nothing.
- Demo: there is one set of demo data. «Demo (leer)» replaces it with an empty budget, «Demo (Testdaten)» brings the filled one back.

## [2.0.0] - 2026-12-05

### Changed
- Login: only the password is asked for, there is no user name any more. The password is the one set for this installation; after the update you log in again.
- Login: you stay logged in for 8 hours from the login, also when the app is restarted in between.
- Login: after 5 wrong passwords within a minute you have to wait before trying again.
- Updating needs action: set the password as `APP_PASSWORD_HASH` before starting this version, or it does not start (see «Login» in the README). The old `APP_ADMIN_USERNAME` and `APP_ADMIN_PASSWORD` are no longer used.

## [1.3.0] - 2026-12-05

### Added
- Sparen: you can choose which percentage position gets the rounding rest («Rest» in the savings dialog). Only positions without a limit can be chosen.

### Changed
- Sparen: all savings amounts are in whole Rappen, and the percentage positions add up exactly to the amount that is split.
- The monthly amount of every cost is rounded up to whole Rappen, so the totals add up from the amounts shown.
- The monthly tax is rounded up to the next 5 Rappen.
- With a 13th salary, its monthly part is rounded down to whole Rappen, so gross, net and net after tax have no fractions of a Rappen.

### Fixed
- Sparen: for a limit in months, the position window now shows the same limit the budget calculates with, also when a primary position is full.

## [1.2.0] - 2026-12-05

### Changed
- Lohn: the date in the salary history is plain text instead of a link; entries can no longer be opened from the list to edit or delete them.

## [1.1.1] - 2026-12-05

### Changed
- Accounts: the edit button in the list is now a pencil icon.

### Fixed
- Accounts: the edit buttons no longer touch the dividing line below them.

## [1.1.0] - 2026-12-05

### Added
- Budget groups and their positions can be put in any order: drag them by the handle (⠿) or use the arrow keys on it. In «Sparen», positions are sorted within their own part; fixed amounts are paid from top to bottom.
- Accounts can be sorted the same way. The account choices and the monthly transfers follow that order; a new account is listed last.
- Employers can have a monthly bonus on top of the salary: switch it on in the employer dialog and set the amount and the date it is valid from. It counts in the budget, the deductions and the tax.

## [1.0.0] - 2026-12-05

### Added
- First release: a personal budget planner that replaces the budget spreadsheet. A budget has groups with positions; the monthly amounts, the totals and the savings are calculated from them. Login with a session, German UI, also for phones.
- Scenarios: copy a budget, change it and compare the results; a scenario can follow the current year.
- Lohn: employers with start salary, entry date and pay model (13th salary spread over the year or paid in chosen months), the salary history as list and chart (raises and cuts with the change in CHF and %), and dated deductions. A task reminds you to check the deductions on the birthday.
- Taxes: the tax data of the Bund is fetched automatically in the background (an estimate is used while it is incomplete), with a tax dialog and settings for birthday and wealth.
- Sparen: savings positions with targets and limits, the booked balances over time and a projection.
- Kredite and Konten: loans with draws, yearly interest and deferred repayment that are added to budgets; bank accounts that budget positions, credits and savings are assigned to, with a summary of the monthly transfers.
- Diagramme: the cost breakdown, savings over time and the balance of a credit as charts.
- Aufgaben: tasks the app asks you to do, for example the check at the end of the year, with a badge in the navigation.
- Demo mode: the app can start with invented data, or empty, without a password.
