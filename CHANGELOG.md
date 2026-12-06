# Changelog

What is new in each version. A version's entries are also the text of its GitHub release page.
New entries go under "Unreleased"; the release script gives them the version and date.
Versions up to 1.0.0 are not listed here.

## [Unreleased]

### Fixed
- Budget: when the savings target is missed, the red pill on the Sparen card only shows the percentage, so the total stays in place. The message «Sparziel von … nicht erreicht» is shown under the heading.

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
