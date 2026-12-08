import { ShareCheck, ShareTargetBody } from './models';

/** What the pill of a target shows: its colour and the share (null = no number, only the message). */
export interface TargetPill {
  tone: 'ok' | 'bad' | 'pending';
  percent: number | null;
  /** The target is missed: the message goes with the pill. */
  missed: boolean;
}

/** The target of a new group or position: nothing shown while it is kept. */
export const NEW_TARGET: Omit<ShareTargetBody, 'percent'> = { base: 'NET_AFTER_TAX', mode: 'AT_MOST', pill: 'WARNINGS' };

/** The savings target of a budget that has none: at least 20 % of net after taxes, pill always shown. */
export const DEFAULT_SAVINGS_TARGET: ShareTargetBody = { percent: 20, base: 'NET_AFTER_TAX', mode: 'AT_LEAST', pill: 'ALWAYS' };

/**
 * The pill of a target, or null when nothing is shown: without a target or check (not counted), while it cannot be
 * checked (no necessary positions), and with "only warnings" while it is kept or not known yet.
 */
export function targetPill(target: ShareTargetBody | null | undefined, check: ShareCheck | null | undefined): TargetPill | null {
  if (!target || !check) { return null; }
  switch (check.status) {
    case 'MISSED': return { tone: 'bad', percent: check.percent, missed: true };
    case 'MET': return target.pill === 'ALWAYS' ? { tone: 'ok', percent: check.percent, missed: false } : null;
    case 'PENDING': return target.pill === 'ALWAYS' ? { tone: 'pending', percent: null, missed: false } : null;
    default: return null;
  }
}

/** A translation function such as TranslateService.instant. */
export type Translate = (key: string, params?: Record<string, unknown>) => string;

/** "mindestens 20 % vom Netto nach Steuern". */
export function ruleText(t: ShareTargetBody, tr: Translate): string {
  return tr('target.rule' + t.mode, { percent: t.percent, base: tr('target.of' + t.base) });
}

/**
 * The percentage as shown. A share rounded down to 0 reads "<1" (it may be a little more); one rounded up is
 * never 0 unless it is exactly 0.
 */
export function percentText(p: number, tr: Translate, mode: ShareTargetBody['mode'] = 'AT_LEAST'): string {
  return mode === 'AT_LEAST' && p >= 0 && p < 1 ? tr('calc.lessThanOne') : String(p);
}

/** A whole percentage from 0 to 999, as the backend takes it; null for anything else. */
export function parsePercent(text: string): number | null {
  const s = text.trim();
  if (!/^\d{1,3}$/.test(s)) { return null; }
  return Number(s);
}
