export type Kind = 'FIXED' | 'SHARED' | 'PER_WEEK' | 'PER_WORKDAY';

export interface Scenario {
  id: number;
  isBase: boolean;
  name: string;
  employerId: number | null;
  /** The year the scenario is calculated with. */
  year: number;
  /** true: always the current year */
  yearFollowsCurrent: boolean;
  municipalityId: number | null;
  taxCivilStatus: string;
  taxDenomination: string;
  taxChildren: number;
  taxWealth: number | null;
  safetyMargin: number;
  homeofficeDays: number;
  holidayWeeks: number;
  pillar3aYearly: number;
  emergencyMonths: number;
  emergencyBalance: number;
}

/** The editable part of a scenario (request body of PUT /api/scenarios/{id}). */
export type ScenarioBody = Omit<Scenario, 'id' | 'isBase'>;

export interface Group {
  id: number;
  scenarioId: number;
  name: string;
  active: boolean;
  sortOrder: number;
  /** NORMAL, or SAVINGS for the Sparen group. */
  kind: 'NORMAL' | 'SAVINGS';
  /** Only the Sparen group can be hidden, and only while it has no positions. */
  hidden: boolean;
}

export interface Item {
  id: number;
  groupId: number;
  name: string;
  amount: number;
  timesPerYear: number;
  kind: Kind;
  sharedBy: number;
  active: boolean;
  essential: boolean;
  note: string | null;
  sortOrder: number;
  accountId: number | null;
  /** Sparen group only. */
  savingsSlot: 'PRIMARY' | 'SECONDARY' | null;
  /** Sparen group only: true = Freiverfügbar, false = Gebunden. */
  free: boolean;
  /** The amount as a formula with today's variables ("200 - abos"); null for a plain amount. */
  formula: string | null;
}

export interface ItemBody {
  name: string;
  amount: number;
  timesPerYear: number;
  kind: Kind;
  sharedBy: number;
  active: boolean;
  essential: boolean;
  note: string | null;
  accountId: number | null;
  savingsSlot?: 'PRIMARY' | 'SECONDARY' | null;
  free?: boolean;
  /** A formula such as "200 - abos" (amount is then ignored); '' = a plain amount; left out keeps the stored one. */
  formula?: string;
}

export interface Target {
  id: number;
  scenarioId: number;
  name: string;
  share: number;
  emergencyFund: boolean;
  sortOrder: number;
  accountId: number | null;
  kind: 'PRIMARY' | 'FIXED' | 'PERCENT';
  amount: number;
  /** how often the amount is paid: 12 monthly, 4 quarterly, 2 half-yearly, 1 yearly */
  timesPerYear: number;
  limitAmount: number | null;
  limitMonths: number | null;
  startBalance: number | null;
  roundingSink: boolean;
  note: string | null;
  essential: boolean;
}

export interface TargetBody {
  name: string;
  share: number;
  emergencyFund: boolean;
  accountId: number | null;
  kind: 'PRIMARY' | 'FIXED' | 'PERCENT';
  amount: number;
  timesPerYear: number;
  limitAmount: number | null;
  limitMonths: number | null;
  startBalance: number | null;
  roundingSink: boolean;
  note?: string | null;
  essential?: boolean;
}

export interface GroupView {
  group: Group;
  items: Item[];
}

/** What a target share is a share of: the necessary sum, net after taxes, net or gross income (all monthly). */
export type ShareBase = 'NECESSARY' | 'NET_AFTER_TAX' | 'NET' | 'GROSS';
export type ShareMode = 'AT_LEAST' | 'AT_MOST';
/** ALWAYS: the pill is shown also when met; WARNINGS: only when missed. */
export type SharePill = 'ALWAYS' | 'WARNINGS';

/** Target share of a group or position (request body of PUT /api/groups|items/{id}/target); percent is whole. */
export interface ShareTargetBody {
  percent: number;
  base: ShareBase;
  mode: ShareMode;
  pill: SharePill;
}

/** A stored target share: of the group groupId (the Sparen group's is the savings target) or the position itemId. */
export interface ShareTarget extends ShareTargetBody {
  id: number;
  groupId: number | null;
  itemId: number | null;
}

/**
 * How a target share stands. PENDING: value or base not known yet (no tax); UNCHECKED: the base is the necessary sum
 * and there is none. percent: the share as shown (rounded down for "at least", up for "at most"), null when the base
 * is unknown, zero or negative.
 */
export interface ShareCheck {
  status: 'MET' | 'MISSED' | 'PENDING' | 'UNCHECKED';
  percent: number | null;
}

export interface ScenarioDetail {
  scenario: Scenario;
  groups: GroupView[];
  savingsTargets: Target[];
  /** the target shares of groups and positions */
  shareTargets: ShareTarget[];
  /** without the ones that are paid off */
  credits: BudgetCredit[];
  /** what a formula can use, groups and positions in page order (Sparen has none); the income ones come on top */
  variables: { variable: string; type: 'GROUP' | 'ITEM'; id: number; groupId: number }[];
}

/** Where one savings position stands; calculated by the backend. */
export interface PositionStatus {
  balance: number;
  limit: number | null;
  percent: number;
  reached: boolean;
  months: number | null;
}
export interface CalcResult {
  grossYearly: number;
  grossMonthly: number;
  ahv: number;
  alv: number;
  nbu: number;
  pk: number;
  net: number;
  taxYearly: number;
  taxMonthly: number;
  taxAboveTable: boolean;
  disposable: number;
  groupTotals: Record<string, number>;
  costsTotal: number;
  surplus: number;
  /** the surplus as a share of disposable income, rounded down; null without a disposable income */
  surplusPercent: number | null;
  pillar3aMonthly: number;
  remainingToSplit: number;
  shortfall: boolean;
  essentialMonthly: number;
  emergencyTarget: number;
  emergencyReached: boolean;
  monthsToEmergencyTarget: number | null;
  allocations: Record<string, number>;
  /** amounts of the primary positions (Säule 3a etc.) */
  primaryAmounts: Record<string, number>;
  unallocated: number;
  /** primary amounts, the split and the savings group's own positions together */
  savingsTotal: number;
  positions: Record<string, PositionStatus>;
}

export interface Calculation {
  result: CalcResult;
  warnings: string[];
  itemMonthly: Record<string, number>;
  /** the balance the budget works with: the ledger's if there is one, else the scenario's */
  emergencyBalance: number;
  emergencyFromLedger: boolean;
  /** sum of the credit payments that count today */
  creditsTotal: number;
  /** the part of the yearly tax that is wealth tax; the rest is income tax. Null while there is no tax. */
  wealthTaxYearly: number | null;
  /** result of every formula by position id (before "shared by") */
  formulaResults: Record<string, number>;
  /** why a formula counts 0, by position id: FORMULA_NEGATIVE, FORMULA_DIVISION_BY_ZERO, FORMULA_CIRCLE, FORMULA_NO_TAX, FORMULA_BROKEN */
  formulaProblems: Record<string, string>;
  /** the check of the Sparen group's target; null without one */
  savingsTarget: ShareCheck | null;
  /** checks of the other targets by group and position id; only of what is counted */
  groupTargets: Record<string, ShareCheck>;
  itemTargets: Record<string, ShareCheck>;
}

/** thirteenthMonths is empty when the 13th salary is spread over all payments, else the months (1 to 12) it is paid in. */
export interface Employer {
  id: number;
  name: string;
  active: boolean;
  startDate: string;
  endDate: string | null;
  baseGrossMonthly: number;
  hasThirteenthSalary: boolean;
  paymentsPerYear: number;
  thirteenthMonths: number[];
  hasMonthlyBonus: boolean;
  /** the Pensum at the entry date, 100 = full time; the gross salaries are for this share of a full-time job */
  employmentPercent: number;
}

/** One version of the monthly bonus: valid from a date until the next version. */
export interface Bonus {
  id: number;
  employerId: number;
  validFrom: string;
  amount: number;
}

/** A version to save; validFrom is left out for a new employer (valid from the entry date). */
export interface BonusBody {
  validFrom?: string;
  amount: number;
}

/** One version of the deductions: valid from a date until the next version. Rates are fractions (0.053 = 5.3 %). */
export interface Deduction {
  id: number;
  employerId: number;
  validFrom: string;
  ahvRate: number;
  alvRate: number;
  nbuRate: number;
  pkMonthly: number;
}

export type DeductionValues = Pick<Deduction, 'ahvRate' | 'alvRate' | 'nbuRate' | 'pkMonthly'>;

export type DeductionBody = DeductionValues & { validFrom: string };

export interface EmployerBody {
  name: string;
  startDate: string;
  endDate: string | null;
  baseGrossMonthly: number;
  hasThirteenthSalary: boolean;
  paymentsPerYear: number;
  thirteenthMonths: number[];
  /** only when an employer is created: the deductions valid from the entry date */
  deduction?: DeductionValues;
  hasMonthlyBonus: boolean;
  /** new or changed bonus versions; the others are kept */
  bonuses: BonusBody[];
  employmentPercent: number;
}

export interface EmployerView {
  employer: Employer;
  deductions: Deduction[];
  bonuses: Bonus[];
}

export interface Municipality {
  id: number;
  name: string;
  estvId: string | null;
  canton: string | null;
}

/** Own table (OK), earlier table in use while the real one is fetched (ESTIMATE), or nothing to calculate with (MISSING). */
export interface TaxStatus {
  state: 'OK' | 'ESTIMATE' | 'MISSING';
  estimatedFrom: number | null;
  fetched: number;
  needed: number;
  error: string | null;
  lastAttemptAt: string | null;
  age: number | null;
  wealth: number | null;
  wealthSource: 'LEDGER' | 'MANUAL' | null;
  /** rows are being fetched right now */
  loading: boolean;
  /** a saved scenario uses these inputs, so they get fetched */
  planned: boolean;
  /** place among the tables that wait for the fetch (null if this one does not wait) and how many wait */
  queuePosition: number | null;
  queueLength: number | null;
  /** estimates, in seconds from now */
  startsInSeconds: number | null;
  doneInSeconds: number | null;
  /** nothing goes out until then: BUDGET (limit per hour) or TOO_MANY_REQUESTS (the Bund asked to slow down) */
  pausedUntil: string | null;
  pauseReason: 'BUDGET' | 'TOO_MANY_REQUESTS' | null;
  /** the wealth tax table of the household */
  wealthTable: WealthTableStatus | null;
}

export interface WealthTableStatus {
  state: 'OK' | 'MISSING';
  fetched: number;
  needed: number;
  error: string | null;
  loading: boolean;
  queuePosition: number | null;
  startsInSeconds: number | null;
  doneInSeconds: number | null;
}

/** A place found by the search at the Federal Tax Administration. */
export interface EstvLocation {
  locationId: string;
  city: string;
  canton: string;
  zip: string;
}

export interface Task {
  id: number;
  kind: string;
  year: number;
  dueOn: string;
  doneAt: string | null;
}

export interface TaskOverview {
  open: Task[];
  done: Task[];
}

export interface PersonalSettings {
  birthday: string | null;
}

export interface WealthView {
  taxYear: number;
  asOf: string;
  exact: number;
  rounded: number;
  source: 'LEDGER' | 'MANUAL';
}

/** Tax inputs that need not be saved yet. */
export interface TaxPreviewBody {
  municipalityId: number;
  year: number;
  taxCivilStatus: string;
  taxDenomination: string;
  taxChildren: number;
  taxWealth: number | null;
}

/** estimatedFrom: year of the table standing in for a missing one. */
export interface TaxPreview {
  rows: TaxRow[];
  estimatedFrom: number | null;
}

export interface TaxRow {
  income: number;
  tax: number;
}

export interface Account {
  id: number;
  name: string;
  bank: string | null;
}

export interface AccountBody {
  name: string;
  bank: string | null;
}

export interface Credit {
  id: number;
  name: string;
  /** a fraction: 0.007 = 0.7 % */
  yearlyRate: number;
  /** null: interest from the first draw */
  interestFrom: string | null;
  repaymentStart: string;
  runtimeMonths: number;
  essential: boolean;
  accountId: number | null;
  /** the day it was marked as paid off by hand */
  paidOffOn: string | null;
}

export interface Draw {
  id: number;
  creditId: number;
  drawDate: string;
  amount: number;
}

export interface CreditSummary {
  totalDrawn: number;
  balanceAtStart: number;
  interestBeforeRepayment: number;
  monthlyPayment: number;
  months: number;
  totalPaid: number;
  totalInterest: number;
}

export interface CreditView {
  credit: Credit;
  draws: Draw[];
  /** marked as paid off, or the month of the last payment is over: no budget shows it any more */
  finished: boolean;
  /** month, e.g. 2033-12 */
  lastPayment: string;
  summary: CreditSummary;
}

/** A credit that was added to a scenario. */
export interface BudgetCredit {
  credit: Credit;
  /** null: counts from its repayment start on; true or false: switched by hand */
  active: boolean | null;
  /** true if the payment is part of the budget today */
  countsNow: boolean;
  lastPayment: string;
  summary: CreditSummary;
}

export interface CreditBody {
  name: string;
  yearlyRate: number;
  interestFrom: string | null;
  repaymentStart: string;
  runtimeMonths: number;
  essential: boolean;
  accountId: number | null;
  draws: { date: string; amount: number }[];
}

export interface TransferLine {
  kind: 'ITEM' | 'CREDIT' | 'SAVING' | 'PILLAR3A';
  label: string;
  amount: number;
}

/** accountId is null for the entry that collects everything without an account. */
export interface AccountTransfer {
  accountId: number | null;
  name: string | null;
  bank: string | null;
  total: number;
  lines: TransferLine[];
}

export interface SalaryChange {
  id: number;
  employerId: number | null;
  effectiveOn: string;
  grossMonthly: number;
  position: string | null;
  changeType: SalaryChangeType | null;
  /** the Pensum from this date on; only on a Pensum change */
  employmentPercent: number | null;
}

export type SalaryChangeType = 'PROMOTION' | 'DEMOTION' | 'RAISE' | 'CUT' | 'PENSUM_INCREASE' | 'PENSUM_REDUCTION';

/** A log entry with its change against the previous entry of the same employer (null for the first one). */
export interface SalaryChangeView {
  change: SalaryChange;
  /** true for the start salary of an employer (change.id is 0, it is edited with the employer) */
  start: boolean;
  previousGross: number | null;
  changeChf: number | null;
  changePercent: number | null;
  /** the Pensum that applies from this entry on */
  employmentPercent: number;
}

export interface SalaryChangeBody {
  employerId: number;
  effectiveOn: string;
  grossMonthly: number;
  position: string | null;
  changeType: SalaryChangeType | null;
  employmentPercent: number | null;
}

export type LedgerKind = 'OPENING' | 'MONTHLY' | 'DEPOSIT' | 'WITHDRAWAL' | 'CORRECTION';
export type Horizon = 'THIS_YEAR' | 'NEXT_YEAR' | 'FIVE_YEARS';

/** The key PILLAR3A stands for the Säule 3a; every other name is a savings target of the base budget. */
export const PILLAR_3A = 'PILLAR3A';

export interface LedgerFund { name: string; balance: number; emergency: boolean; inBaseBudget: boolean }
export interface LedgerState { started: boolean; startedOn: string | null; funds: LedgerFund[]; bookingError: string | null }
export interface LedgerEntry {
  id: number;
  fund: string;
  kind: LedgerKind;
  entryDate: string;
  /** signed: withdrawals are negative */
  amount: number;
  note: string | null;
  caughtUp: boolean;
}
export interface LedgerView { state: LedgerState; entries: LedgerEntry[] }
export interface LedgerEntryBody { fund: string; kind: 'DEPOSIT' | 'WITHDRAWAL' | 'CORRECTION'; date: string; amount: number; note: string | null }

export interface HistoryPoint { month: string; partial: boolean; balances: Record<string, number> }
export interface ProjectionPoint { month: string; balances: Record<string, number> }
export interface SavingsChart {
  started: boolean;
  startedOn: string | null;
  funds: string[];
  history: HistoryPoint[];
  projection: ProjectionPoint[];
  emergencyTarget: number | null;
  emergencyFund: string | null;
  projectionError: string | null;
  /** about the wealth tax of the projected months, e.g. "WEALTH_TAX_CALCULATED:600000:2026-12" */
  projectionWarnings: string[];
}

export interface CreditCurve {
  repaymentStart: string;
  monthlyPayment: number;
  points: { month: string; balance: number }[];
}
