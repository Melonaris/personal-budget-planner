import { describe, expect, it } from 'vitest';
import { canBeSink, sinkIndex } from './savings';

import { percentCheck } from './savings';

describe('percentCheck', () => {
  it('needs nothing without percent positions', () => {
    expect(percentCheck([{ rule: 'FIXED', sharePercent: 0 }]).ok).toBe(true);
  });
  it('a single percent position is always fine (it is 100 % by itself)', () => {
    expect(percentCheck([{ rule: 'PERCENT', sharePercent: 40 }]).ok).toBe(true);
  });
  it('two or more must add up to 100', () => {
    expect(percentCheck([{ rule: 'PERCENT', sharePercent: 60 }, { rule: 'PERCENT', sharePercent: 40 }]).ok).toBe(true);
    expect(percentCheck([{ rule: 'PERCENT', sharePercent: 60 }, { rule: 'PERCENT', sharePercent: 30 }]).ok).toBe(false);
  });
  it('ignores fixed and primary positions', () => {
    const r = percentCheck([{ rule: 'PRIMARY', sharePercent: 0 }, { rule: 'PERCENT', sharePercent: 50 }, { rule: 'PERCENT', sharePercent: 50 }]);
    expect(r.ok).toBe(true);
    expect(r.count).toBe(2);
  });
});

import { changeLabel } from './savings';

describe('changeLabel', () => {
  const t = (k: string) => ({ 'detail.deposit': 'Einzahlung', 'detail.withdrawal': 'Auszahlung', 'detail.noChange': 'keine Änderung' }[k] ?? k);
  it('names deposits, withdrawals and no change', () => {
    expect(changeLabel(60, t)).toBe('Einzahlung +60');
    expect(changeLabel(-120.5, t)).toBe('Auszahlung -120.5');
    expect(changeLabel(0, t)).toBe('keine Änderung');
  });
});

import { emergencyIndex } from './savings';

describe('emergencyIndex', () => {
  const months = { rule: 'FIXED' as const, limitKind: 'MONTHS' as const, emergencyFund: false };
  it('keeps the emergency fund where it is, also below another position with a limit in months', () => {
    expect(emergencyIndex([months, { ...months, emergencyFund: true }])).toBe(1);
  });
  it('else takes the first with a limit in months, never a primary one', () => {
    expect(emergencyIndex([{ ...months, rule: 'PRIMARY' }, months])).toBe(1);
    expect(emergencyIndex([{ ...months, limitKind: 'NONE', emergencyFund: true }, months])).toBe(1);
    expect(emergencyIndex([])).toBe(-1);
  });
});

describe('rounding sink', () => {
  const pos = (sharePercent: number, extra: Partial<{ rule: 'PRIMARY' | 'FIXED' | 'PERCENT'; limitKind: 'NONE' | 'CHF' | 'MONTHS'; roundingSink: boolean }> = {}) =>
    ({ rule: 'PERCENT' as const, limitKind: 'NONE' as const, roundingSink: false, sharePercent, ...extra });

  it('is the first percent position without a limit if none is chosen', () => {
    expect(sinkIndex([pos(0, { rule: 'FIXED' }), pos(50, { limitKind: 'MONTHS' }), pos(25), pos(25)])).toBe(2);
  });

  it('is the chosen position', () => {
    expect(sinkIndex([pos(50), pos(25), pos(25, { roundingSink: true })])).toBe(2);
  });

  it('ignores a choice that has a limit or is no percent position', () => {
    expect(sinkIndex([pos(50, { roundingSink: true, limitKind: 'CHF' }), pos(50)])).toBe(1);
    expect(sinkIndex([pos(0, { rule: 'PRIMARY', roundingSink: true }), pos(100)])).toBe(1);
  });

  it('skips a position without a share', () => {
    expect(sinkIndex([pos(0, { roundingSink: true }), pos(50), pos(50)])).toBe(1);
  });

  it('takes a single percent position whatever is typed as its share', () => {
    const only = pos(0);
    expect(canBeSink(only, [only])).toBe(true);
  });

  it('is nobody when every percent position has a limit', () => {
    expect(sinkIndex([pos(50, { limitKind: 'CHF' }), pos(50, { limitKind: 'MONTHS' })])).toBe(-1);
    expect(sinkIndex([])).toBe(-1);
  });
});
