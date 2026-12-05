import { ChartEntry } from './salary-chart';

/** Part of the history the graph shows: the last year, the last 5 years, everything. */
export type HistoryRange = '1' | '5' | 'all';

/** A salary entry: the date it took effect and the monthly gross. Dates are ISO strings (yyyy-mm-dd). */
export interface SalaryPoint { date: string; gross: number }

export const PAGE_SIZE = 10;

/** The monthly gross in effect on a day: the latest entry on or before it, else the first entry. Entries sorted by date. */
export function grossOn(entries: SalaryPoint[], day: string): number | null {
  if (entries.length === 0) { return null; }
  let result = entries[0].gross;
  for (const e of entries) {
    if (e.date <= day) { result = e.gross; }
  }
  return result;
}

/** The first day shown by the graph. */
export function rangeStart(range: HistoryRange, today: string, firstEntry: string): string {
  if (range === 'all') { return firstEntry; }
  const d = new Date(`${today}T00:00:00Z`);
  d.setUTCFullYear(d.getUTCFullYear() - Number(range));
  const start = d.toISOString().slice(0, 10);
  return start > firstEntry ? start : firstEntry;
}

/**
 * The entries for the graph: the gross in effect on the first day (so the line does not start in the middle of
 * the range) followed by every change inside the range. The first point is marked synthetic: it has no dot.
 * Entries sorted by date.
 */
export function chartEntries(entries: SalaryPoint[], range: HistoryRange, today: string): ChartEntry[] {
  if (entries.length === 0) { return []; }
  const from = rangeStart(range, today, entries[0].date);
  const result: ChartEntry[] = [{ date: from, gross: grossOn(entries, from)!, synthetic: entries.some((e) => e.date === from) ? undefined : true }];
  for (const e of entries) {
    if (e.date > from && e.date <= today) { result.push({ date: e.date, gross: e.gross }); }
  }
  // the entry on the first day itself is already the first point
  return result;
}

/** One page of a list (page counts from 0; a page beyond the end is the last page). */
export function pageOf<T>(items: T[], page: number, size = PAGE_SIZE): { items: T[]; page: number; pages: number } {
  const pages = Math.max(1, Math.ceil(items.length / size));
  const p = Math.min(Math.max(0, page), pages - 1);
  return { items: items.slice(p * size, p * size + size), page: p, pages };
}

/** The last birthday on or before {@code today}; today itself when no birthday is known. */
export function lastBirthday(birthday: string | null, today: string): string {
  if (!birthday) { return today; }
  const [, month, day] = birthday.split('-');
  const year = Number(today.slice(0, 4));
  const inYear = (y: number) => {
    // 29 February in a year without it is 28 February
    const leap = (y % 4 === 0 && y % 100 !== 0) || y % 400 === 0;
    const d = month === '02' && day === '29' && !leap ? '28' : day;
    return `${y}-${month}-${d}`;
  };
  return inYear(year) <= today ? inYear(year) : inYear(year - 1);
}
