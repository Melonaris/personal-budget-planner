import { describe, expect, it } from 'vitest';
import { monthIndex, yearTicks } from './chart-geometry';

describe('yearTicks', () => {
  const years = (from: string, to: string) => yearTicks(monthIndex(from), monthIndex(to)).map((t) => t.year);

  it('marks every January', () => {
    expect(years('2029-03', '2032-02')).toEqual([2030, 2031, 2032]);
    expect(yearTicks(monthIndex('2029-01'), monthIndex('2029-12'))).toEqual([{ x: monthIndex('2029-01'), year: 2029 }]);
  });

  it('skips years on a long range so the labels do not overlap', () => {
    expect(years('2030-01', '2049-12')).toEqual([2030, 2032, 2034, 2036, 2038, 2040, 2042, 2044, 2046, 2048]);
  });

  it('still names the year of a range without a January', () => {
    expect(years('2029-03', '2029-09')).toEqual([2029]);
  });
});
