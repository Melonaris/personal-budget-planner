import { describe, expect, it } from 'vitest';
import { forecastStartX, historyX, linePath, linearScale, monthIndex, monthKey, nearestIndex, niceMax } from './chart-geometry';

describe('chart geometry', () => {
  it('turns months into running numbers and back', () => {
    expect(monthKey(monthIndex('2026-03'))).toBe('2026-03');
    expect(monthIndex('2027-01') - monthIndex('2026-12')).toBe(1);
    expect(monthKey(monthIndex('2026-12') + 1)).toBe('2027-01');
  });

  it('picks a round axis maximum that covers the value', () => {
    for (const v of [1, 87, 8340, 123456]) {
      const { max, ticks } = niceMax(v);
      expect(max).toBeGreaterThanOrEqual(v);
      expect(ticks[0]).toBe(0);
      expect(ticks[ticks.length - 1]).toBe(max);
      expect(ticks.length).toBeLessThanOrEqual(9);
    }
    expect(niceMax(8340).max).toBe(10000);
    expect(niceMax(0).max).toBe(1);
  });

  it('scales linearly and survives a flat domain', () => {
    const s = linearScale(0, 10, 100, 200);
    expect(s(0)).toBe(100);
    expect(s(5)).toBe(150);
    expect(linearScale(3, 3, 0, 10)(3)).toBe(5);
  });

  it('builds a path', () => {
    expect(linePath([{ x: 0, y: 1 }, { x: 2.04, y: 3 }])).toBe('M 0 1 L 2 3');
    expect(linePath([])).toBe('');
  });

  it('finds the closest point', () => {
    expect(nearestIndex([0, 10, 20], 14)).toBe(1);
    expect(nearestIndex([0, 10, 20], 16)).toBe(2);
    expect(nearestIndex([], 1)).toBe(-1);
  });

  it('places the current month between two month-ends', () => {
    const today = new Date(2026, 2, 15); // 15 March, 31 days
    const x = historyX('2026-03', true, today);
    expect(x).toBeGreaterThan(monthIndex('2026-02'));
    expect(x).toBeLessThan(monthIndex('2026-03'));
    expect(historyX('2026-02', false, today)).toBe(monthIndex('2026-02'));
  });

  it('starts the forecast on the previous month-end, one month before the coming one', () => {
    const today = new Date(2026, 11, 6); // 6 December
    expect(forecastStartX(today)).toBe(monthIndex('2026-11'));
    expect(monthIndex('2026-12') - forecastStartX(today)).toBe(1);
    expect(forecastStartX(new Date(2026, 0, 20))).toBe(monthIndex('2025-12'));
  });
});
