import { describe, expect, it } from 'vitest';
import { currentMonth, forecastChoice, forecastLast } from './forecast';

const now = new Date(2026, 11, 6); // 6 December 2026

describe('forecast month', () => {
  it('ends at the current month 50 years ahead', () => {
    expect(currentMonth(now)).toBe('2026-12');
    expect(forecastLast(now)).toBe('2076-12');
    expect(forecastLast(new Date(2026, 2, 10))).toBe('2076-03');
  });

  it('treats the current month, an earlier one and nothing as today', () => {
    expect(forecastChoice('2026-12', now)).toBeNull();
    expect(forecastChoice('2026-03', now)).toBeNull();
    expect(forecastChoice('', now)).toBeNull();
  });

  it('keeps a later month', () => {
    expect(forecastChoice('2031-03', now)).toBe('2031-03');
    expect(forecastChoice('2027-01', now)).toBe('2027-01');
  });

  it('moves a month beyond 50 years back to the last one', () => {
    expect(forecastChoice('2090-05', now)).toBe('2076-12');
    expect(forecastChoice('2076-12', now)).toBe('2076-12');
  });
});
