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
  /** percent position that takes the rounding rest of the split */
  roundingSink: boolean;
  note: string | null;
  essential: boolean;
}

type SinkFields = Pick<PositionState, 'rule' | 'limitKind' | 'sharePercent' | 'roundingSink'>;

/**
 * Can this position take the rounding rest? Only a percent position without a limit (so it is never full) with a
 * share; a single percent position always has 100 %.
 */
export function canBeSink(p: SinkFields, list: SinkFields[]): boolean {
  if (p.rule !== 'PERCENT' || p.limitKind !== 'NONE') { return false; }
  return list.filter((o) => o.rule === 'PERCENT').length === 1 || Number(p.sharePercent) > 0;
}

/** The position that takes the rest: the chosen one, else the first that can; -1 if none can. */
export function sinkIndex(list: SinkFields[]): number {
  const chosen = list.findIndex((p) => p.roundingSink && canBeSink(p, list));
  return chosen >= 0 ? chosen : list.findIndex((p) => canBeSink(p, list));
}

/** Order of the groups in the list: the order they are paid in. */
export const RULE_ORDER: SavingsRule[] = ['PRIMARY', 'FIXED', 'PERCENT'];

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
