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
