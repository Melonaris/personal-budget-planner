import { describe, expect, it } from 'vitest';
import { savingsGroupTotal } from './savings';

describe('savingsGroupTotal', () => {
  it('adds pillar 3a, all split targets and own positions', () => {
    expect(savingsGroupTotal(580, { Notfall: 300, Anlage: 200 }, 50)).toBe(1130);
  });
  it('works without targets and positions', () => {
    expect(savingsGroupTotal(580, {}, 0)).toBe(580);
  });
});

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

import { changeLabel, monthsToLimit, positionLimit } from './savings';

describe('positionLimit', () => {
  const r = { essentialMonthly: 2000, pillar3aMonthly: 100, emergencyTarget: 12600 };
  const t = { emergencyFund: false, limitAmount: null as number | null, limitMonths: null as number | null };
  it('is an amount, months of costs, the emergency target or nothing', () => {
    expect(positionLimit({ ...t, limitAmount: 3000 }, r)).toBe(3000);
    expect(positionLimit({ ...t, limitMonths: 3 }, r)).toBe(6300);
    expect(positionLimit({ ...t, emergencyFund: true, limitMonths: 6 }, r)).toBe(12600);
    expect(positionLimit(t, r)).toBeNull();
  });
});

describe('monthsToLimit', () => {
  it('rounds up and handles the edge cases', () => {
    expect(monthsToLimit(5000, 13730, 1206.54)).toBe(8);
    expect(monthsToLimit(13730, 13730, 100)).toBe(0);
    expect(monthsToLimit(5000, 13730, 0)).toBeNull();
    expect(monthsToLimit(5000, null, 100)).toBeNull();
  });
});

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
