/** Sum shown on the Sparen group: pillar 3a + split targets + the group's own positions (display only, not used in the calculation). */
export function savingsGroupTotal(pillar3aMonthly: number, allocations: Record<string, number>, ownPositions: number): number {
  return pillar3aMonthly + Object.values(allocations).reduce((sum, v) => sum + v, 0) + ownPositions;
}

export type SavingsRule = 'PRIMARY' | 'FIXED' | 'PERCENT';

/**
 * Do the percentages of the PERCENT positions work? None: nothing to check. One: it is automatically 100 %.
 * Two or more: they must add up to exactly 100.
 */
export function percentCheck(rows: { rule: SavingsRule; sharePercent: number }[]): { sum: number; count: number; ok: boolean } {
  const percent = rows.filter((r) => r.rule === 'PERCENT');
  const sum = Math.round(percent.reduce((s, r) => s + (Number(r.sharePercent) || 0), 0) * 100) / 100;
  return { sum, count: percent.length, ok: percent.length <= 1 || sum === 100 };
}

export type LimitKind = 'NONE' | 'CHF' | 'MONTHS';

/** One savings position as the dialogs edit it. */
export interface PositionState {
  name: string;
  rule: SavingsRule;
  /** CHF per payment (Fixbetrag and Betragsziel) */
  amount: number;
  /** payments per year: 12 monthly, 4 quarterly, 2 half-yearly, 1 yearly */
  timesPerYear: number;
  /** share in percent (percent positions); filled in the list, not in the add window */
  sharePercent: number;
  limitKind: LimitKind;
  limitValue: number;
  startBalance: number | null;
  emergencyFund: boolean;
  accountId: number | null;
}

/** Order of the groups in the list: the order they are paid in. */
export const RULE_ORDER: SavingsRule[] = ['PRIMARY', 'FIXED', 'PERCENT'];

/** Limit of a position in CHF, or null: an amount, months of costs (+ primary savings), or the emergency target. */
export function positionLimit(
  t: { emergencyFund: boolean; limitAmount: number | null; limitMonths: number | null },
  r: { essentialMonthly: number; pillar3aMonthly: number; emergencyTarget: number },
): number | null {
  if (t.emergencyFund) { return r.emergencyTarget; }
  if (t.limitAmount !== null) { return t.limitAmount; }
  if (t.limitMonths !== null) { return t.limitMonths * (r.essentialMonthly + r.pillar3aMonthly); }
  return null;
}

/** Whole months until the limit is reached at the monthly amount; 0 if reached; null without limit or without saving. */
export function monthsToLimit(balance: number, limit: number | null, monthly: number): number | null {
  if (limit === null) { return null; }
  if (balance >= limit) { return 0; }
  return monthly > 0 ? Math.ceil((limit - balance) / monthly) : null;
}

/** "Einzahlung +60" / "Auszahlung -120" / "" for the change a booking makes; t translates the two kind keys. */
export function changeLabel(delta: number, t: (key: string) => string): string {
  const rounded = Math.round(delta * 100) / 100;
  if (rounded > 0) { return `${t('detail.deposit')} +${rounded}`; }
  if (rounded < 0) { return `${t('detail.withdrawal')} ${rounded}`; }
  return t('detail.noChange');
}

/**
 * The position that is the emergency fund when the list is saved: the one that already is, as long as it still has a
 * limit in months, else the first with such a limit; -1 if there is none. Primary positions never are.
 */
export function emergencyIndex(list: { rule: SavingsRule; limitKind: LimitKind; emergencyFund: boolean }[]): number {
  const fits = (p: (typeof list)[number]) => p.rule !== 'PRIMARY' && p.limitKind === 'MONTHS';
  const current = list.findIndex((p) => p.emergencyFund && fits(p));
  return current >= 0 ? current : list.findIndex(fits);
}
