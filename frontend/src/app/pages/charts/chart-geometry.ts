/** Small pure helpers for the hand-drawn SVG charts (no chart library). */

/** "2026-03" -> a running month number, so months can be placed on one axis. */
export function monthIndex(month: string): number {
  const [y, m] = month.split('-').map(Number);
  return y * 12 + (m - 1);
}

/** Running month number -> "2026-03". */
export function monthKey(index: number): string {
  const y = Math.floor(index / 12);
  return `${y}-${String(index - y * 12 + 1).padStart(2, '0')}`;
}

/**
 * The Januaries between two running month numbers, for an axis that shows only years: at most `max`, evenly
 * spaced. A range without a January gets its first month, so the axis still names the year.
 */
export function yearTicks(first: number, last: number, max = 7): { x: number; year: number }[] {
  const januaries: number[] = [];
  for (let m = Math.ceil(first / 12) * 12; m <= last; m += 12) { januaries.push(m); }
  // a round step (every year, 2nd, 5th, 10th ...) on years divisible by it, so the labels stay readable
  const step = niceStep(Math.ceil(januaries.length / max));
  const shown = januaries.length ? januaries.filter((m) => (m / 12) % step === 0) : [Math.ceil(first)];
  return shown.map((x) => ({ x, year: Math.floor(x / 12) }));
}

/** The smallest of 1, 2, 5, 10, 20, 50 ... that is at least `n`. */
function niceStep(n: number): number {
  let unit = 1;
  while (true) {
    for (const f of [1, 2, 5]) { if (f * unit >= n) { return f * unit; } }
    unit *= 10;
  }
}

/** Axis maximum with a round number, e.g. 8'340 -> 9'000; ticks are 0..max in `steps` equal parts. */
export function niceMax(value: number, steps = 4): { max: number; ticks: number[] } {
  if (!(value > 0)) { return { max: 1, ticks: [0, 1] }; }
  const rough = value / steps;
  const pow = Math.pow(10, Math.floor(Math.log10(rough)));
  const unit = [1, 2, 2.5, 5, 10].map((f) => f * pow).find((u) => u >= rough) ?? 10 * pow;
  const count = Math.ceil(value / unit);
  const ticks = Array.from({ length: count + 1 }, (_, i) => Math.round(i * unit * 100) / 100);
  return { max: ticks[ticks.length - 1], ticks };
}

export interface Frame { width: number; height: number; left: number; right: number; top: number; bottom: number }

export function linearScale(d0: number, d1: number, r0: number, r1: number): (v: number) => number {
  return (v) => (d1 === d0 ? (r0 + r1) / 2 : r0 + ((v - d0) / (d1 - d0)) * (r1 - r0));
}

/** `corner`: only there to shape the line (the old value just before a step); hovering never snaps to it. */
export interface XY { x: number; y: number; corner?: boolean }

/** "M x y L x y ..." for a list of points. */
export function linePath(points: XY[]): string {
  return points.map((p, i) => `${i === 0 ? 'M' : 'L'} ${round1(p.x)} ${round1(p.y)}`).join(' ');
}

/** The index of the entry of `xs` closest to `x` (xs sorted ascending); -1 if empty. */
export function nearestIndex(xs: number[], x: number): number {
  let best = -1;
  let bestDist = Infinity;
  xs.forEach((v, i) => {
    const d = Math.abs(v - x);
    if (d < bestDist) { best = i; bestDist = d; }
  });
  return best;
}

/**
 * Position of a history point on the month axis. A month-end balance sits at the month number itself;
 * the partial (current) month sits between the previous month-end and its own end, by the day of the month.
 */
export function historyX(month: string, partial: boolean, today: Date): number {
  const idx = monthIndex(month);
  if (!partial) { return idx; }
  const days = new Date(today.getFullYear(), today.getMonth() + 1, 0).getDate();
  return idx - 1 + today.getDate() / days;
}

/**
 * Where the dashed forecast starts on the month axis: the previous month-end. The forecast adds a full month's
 * saving to reach the coming month-end, so starting there (not part-way through the month) keeps the steps even.
 */
export function forecastStartX(today: Date): number {
  return today.getFullYear() * 12 + today.getMonth() - 1;
}

/** Where a day ("2026-03-14") sits on the month axis: a month-end sits at the month number itself. */
export function dayX(date: string): number {
  const [y, m, d] = date.split('-').map(Number);
  return y * 12 + (m - 1) - 1 + d / new Date(y, m, 0).getDate();
}

/** The day at a position of the month axis, the reverse of dayX. */
export function dayAt(x: number): Date {
  const month = Math.ceil(x);
  const y = Math.floor(month / 12);
  const m = month - y * 12;
  return new Date(y, m, Math.round((x - month + 1) * new Date(y, m + 1, 0).getDate()));
}

/** The part of a line from `from` on; if it began before, it enters at `from` with the value it had there. */
export function since(points: XY[], from: number): XY[] {
  const inside = points.filter((p) => p.x >= from);
  const before = points.filter((p) => p.x < from).pop();
  return before ? [{ x: from, y: before.y }, ...inside] : inside;
}

/** The least width of one booking step, in months (about a day and a half). */
const MIN_STEP = 0.05;
/** The width of the rise or fall of a step: next to nothing, so it is drawn upright. */
const EDGE = 1e-4;

/**
 * The balance of one fund as a staircase: flat between bookings, a step up or down at each one. `bookings` are in
 * the order they were made. Bookings close together (e.g. several on one day) are moved apart towards the past,
 * so every one keeps a visible step. `at` holds the x of each booking after its step.
 */
export function bookingSteps(bookings: { entryDate: string; amount: number; kind: string }[], todayX: number): { points: XY[]; at: number[] } {
  const at: number[] = [];
  let next = Infinity;
  for (let i = bookings.length - 1; i >= 0; i--) {
    next = Math.min(dayX(bookings[i].entryDate), next - MIN_STEP);
    at[i] = next;
  }
  const points: XY[] = [];
  let balance = 0;
  bookings.forEach((b, i) => {
    // the opening balance is where the line begins, not a step up from 0
    if (i > 0 || b.kind !== 'OPENING') { points.push({ x: at[i] - EDGE, y: balance, corner: true }); }
    balance = Math.round((balance + b.amount) * 100) / 100;
    points.push({ x: at[i], y: balance });
  });
  if (at.length > 0 && at[at.length - 1] < todayX) { points.push({ x: todayX, y: balance }); }
  return { points, at };
}

function round1(n: number): number { return Math.round(n * 10) / 10; }
