import { chartEntries, grossOn, lastBirthday, pageOf, rangeStart } from './salary-history';

const ENTRIES = [
  { date: '2021-04-01', gross: 7200 },
  { date: '2023-07-01', gross: 7900 },
  { date: '2025-01-01', gross: 8300 },
  { date: '2026-01-01', gross: 8250 },
];

describe('grossOn', () => {
  it('is the latest entry on or before the day', () => {
    expect(grossOn(ENTRIES, '2023-06-30')).toBe(7200);
    expect(grossOn(ENTRIES, '2023-07-01')).toBe(7900);
    expect(grossOn(ENTRIES, '2030-01-01')).toBe(8250);
  });

  it('uses the first entry for a day before all entries and nothing for no entries', () => {
    expect(grossOn(ENTRIES, '2000-01-01')).toBe(7200);
    expect(grossOn([], '2026-01-01')).toBeNull();
  });
});

describe('rangeStart', () => {
  it('goes back one or five years', () => {
    expect(rangeStart('1', '2026-12-04', '2014-04-01')).toBe('2025-12-04');
    expect(rangeStart('5', '2026-12-04', '2014-04-01')).toBe('2021-12-04');
  });

  it('never starts before the first entry and "all" starts there', () => {
    expect(rangeStart('5', '2026-12-04', '2024-02-01')).toBe('2024-02-01');
    expect(rangeStart('all', '2026-12-04', '2021-04-01')).toBe('2021-04-01');
  });

  it('handles 29 February', () => {
    expect(rangeStart('1', '2024-02-29', '2014-04-01')).toBe('2023-03-01');
  });
});

describe('chartEntries', () => {
  it('shows everything for "all", from the first entry, with a dot on each', () => {
    const e = chartEntries(ENTRIES, 'all', '2026-12-04');
    expect(e.map((x) => x.date)).toEqual(['2021-04-01', '2023-07-01', '2025-01-01', '2026-01-01']);
    expect(e.some((x) => x.synthetic)).toBe(false);
  });

  it('starts the last year with the gross in effect then, without a dot', () => {
    const e = chartEntries(ENTRIES, '1', '2026-12-04');
    expect(e).toEqual([
      { date: '2025-12-04', gross: 8300, synthetic: true },
      { date: '2026-01-01', gross: 8250 },
    ]);
  });

  it('ignores entries after today and returns nothing for no entries', () => {
    expect(chartEntries([...ENTRIES, { date: '2030-01-01', gross: 9000 }], 'all', '2026-12-04')).toHaveLength(4);
    expect(chartEntries([], 'all', '2026-12-04')).toEqual([]);
  });
});

describe('pageOf', () => {
  const items = Array.from({ length: 23 }, (_, i) => i);

  it('cuts pages of 10', () => {
    expect(pageOf(items, 0)).toEqual({ items: items.slice(0, 10), page: 0, pages: 3 });
    expect(pageOf(items, 2).items).toHaveLength(3);
  });

  it('keeps the page inside the list', () => {
    expect(pageOf(items, 9).page).toBe(2);
    expect(pageOf(items, -1).page).toBe(0);
    expect(pageOf([], 0)).toEqual({ items: [], page: 0, pages: 1 });
  });
});

describe('lastBirthday', () => {
  it('is this year\'s birthday once it has passed, else last year\'s', () => {
    expect(lastBirthday('1990-03-14', '2026-12-04')).toBe('2026-03-14');
    expect(lastBirthday('1990-12-24', '2026-12-04')).toBe('2025-12-24');
    expect(lastBirthday('1990-12-04', '2026-12-04')).toBe('2026-12-04');
  });

  it('uses 28 February for a leap-day birthday in other years', () => {
    expect(lastBirthday('1992-02-29', '2026-12-04')).toBe('2026-02-28');
  });

  it('falls back to today without a birthday', () => {
    expect(lastBirthday(null, '2026-12-04')).toBe('2026-12-04');
  });
});
