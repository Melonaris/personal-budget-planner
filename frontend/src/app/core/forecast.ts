/** How far ahead the savings forecast may look (the backend refuses more). */
export const FORECAST_YEARS = 50;

/** "2031-03" for the given year and month (1 to 12). */
export function monthKey(year: number, month: number): string {
  return `${year}-${String(month).padStart(2, '0')}`;
}

/** The current month as "2026-12". */
export function currentMonth(now: Date): string {
  return monthKey(now.getFullYear(), now.getMonth() + 1);
}

/** The last month the forecast can reach: the current month FORECAST_YEARS years ahead. */
export function forecastLast(now: Date): string {
  return monthKey(now.getFullYear() + FORECAST_YEARS, now.getMonth() + 1);
}

/**
 * The forecast month a picked month stands for, moved into the allowed range. The current month (or anything
 * before it, or nothing) is "today" and gives null: everything behaves as usual.
 */
export function forecastChoice(month: string, now: Date): string | null {
  if (month === '' || month <= currentMonth(now)) { return null; }
  const last = forecastLast(now);
  return month > last ? last : month;
}
