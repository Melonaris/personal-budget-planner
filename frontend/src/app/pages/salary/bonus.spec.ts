import { bonusOn, mergeBonuses, nextBonus } from './bonus';

describe('monthly bonus versions', () => {
  const saved = [{ validFrom: '2027-01-01', amount: 90 }, { validFrom: '2026-01-01', amount: 80.6 }];

  it('sorts them and replaces a version on the same date', () => {
    expect(mergeBonuses(saved, [{ validFrom: '2026-01-01', amount: 85 }])).toEqual([
      { validFrom: '2026-01-01', amount: 85 }, { validFrom: '2027-01-01', amount: 90 },
    ]);
  });

  it('has no bonus before the first date', () => {
    const versions = mergeBonuses(saved, []);
    expect(bonusOn(versions, '2025-12-31')).toBeNull();
    expect(bonusOn(versions, '2026-01-01')?.amount).toBe(80.6);
    expect(bonusOn(versions, '2027-06-01')?.amount).toBe(90);
  });

  it('finds the next change after a day', () => {
    const versions = mergeBonuses(saved, []);
    expect(nextBonus(versions, '2025-01-01')?.validFrom).toBe('2026-01-01');
    expect(nextBonus(versions, '2026-01-01')?.validFrom).toBe('2027-01-01');
    expect(nextBonus(versions, '2027-01-01')).toBeNull();
  });
});
