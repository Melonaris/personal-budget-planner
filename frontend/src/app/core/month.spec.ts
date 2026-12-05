import { describe, expect, it } from 'vitest';
import { dateText, monthDays, parseDate } from './month';

describe('dates', () => {
  it('reads a typed date', () => {
    expect(parseDate('5.3.2029')).toBe('2029-03-05');
    expect(parseDate(' 29.02.2028 ')).toBe('2028-02-29');
  });

  it('refuses what is no date', () => {
    for (const text of ['', '29.02.2029', '1.13.2029', '1.1.29', '2029-01-01']) {
      expect(parseDate(text)).toBeNull();
    }
  });

  it('writes a date the Swiss way', () => {
    expect(dateText('2029-03-05')).toBe('05.03.2029');
    expect(dateText('')).toBe('');
  });

  it('fills six weeks starting on a Monday', () => {
    const days = monthDays(2029, 1); // 1 January 2029 is a Monday
    expect(days.length).toBe(42);
    expect(days[0]).toBe('2029-01-01');
    expect(monthDays(2029, 3)[0]).toBe('2029-02-26');
  });
});
