/** "2029-01-15" or "2029-01" as "01.2029". */
export function monthText(iso: string): string {
  return iso.slice(0, 7).split('-').reverse().join('.');
}

const pad = (n: number) => String(n).padStart(2, '0');

/** "2029-01-15"; month is 1 to 12, and a day or month outside its range rolls over like in Date. */
export function isoDate(year: number, month: number, day: number): string {
  const d = new Date(2000, 0, 1);
  d.setFullYear(year, month - 1, day);
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

/** "2029-01-15" as "15.01.2029", "" stays "". */
export function dateText(iso: string): string {
  return iso.split('-').reverse().join('.');
}

/** A typed date ("5.3.2029") as "2029-03-05"; null if it is not a date that exists. */
export function parseDate(text: string): string | null {
  const match = /^(\d{1,2})\.(\d{1,2})\.(\d{4})$/.exec(text.trim());
  if (!match) { return null; }
  const [day, month, year] = [+match[1], +match[2], +match[3]];
  const iso = isoDate(year, month, day);
  return iso === `${match[3]}-${pad(month)}-${pad(day)}` ? iso : null;
}

/** The six weeks (Monday first) that show the month, as ISO dates. */
export function monthDays(year: number, month: number): string[] {
  const first = new Date(2000, 0, 1);
  first.setFullYear(year, month - 1, 1);
  const before = (first.getDay() + 6) % 7;
  return Array.from({ length: 42 }, (_, i) => isoDate(year, month, 1 - before + i));
}
