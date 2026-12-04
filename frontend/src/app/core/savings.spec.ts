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
