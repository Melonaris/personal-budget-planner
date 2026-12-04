/** synthetic = not a real entry (the gross in effect where the range starts): it gets no dot. */
export interface ChartEntry { date: string; gross: number; synthetic?: boolean }

export interface ChartGeometry {
  /** SVG path of the step line: the salary stays the same until the next change. */
  path: string;
  points: { x: number; y: number; date: string; gross: number; synthetic: boolean }[];
  min: number;
  max: number;
}

const DAY = 86_400_000;

/**
 * Turns the log into SVG coordinates. Entries must be sorted by date.
 * x grows with time, y with the gross (the lowest gross sits at the bottom, with some padding).
 */
export function stepChart(entries: ChartEntry[], width: number, height: number, pad = 24): ChartGeometry | null {
  if (entries.length === 0) { return null; }
  const times = entries.map((e) => Date.parse(e.date));
  const grosses = entries.map((e) => e.gross);
  const lo = Math.min(...grosses);
  const hi = Math.max(...grosses);
  const t0 = times[0];
  // one entry: show it in the middle; otherwise extend a little past the last change
  const t1 = times.length === 1 ? t0 + 365 * DAY : times[times.length - 1] + Math.max(30 * DAY, (times[times.length - 1] - t0) * 0.1);
  const x = (t: number) => pad + ((t - t0) / (t1 - t0)) * (width - 2 * pad);
  const y = (g: number) => (hi === lo ? height / 2 : height - pad - ((g - lo) / (hi - lo)) * (height - 2 * pad));

  const points = entries.map((e, i) => ({ x: x(times[i]), y: y(e.gross), date: e.date, gross: e.gross, synthetic: e.synthetic === true }));
  let path = `M ${r(points[0].x)} ${r(points[0].y)}`;
  for (let i = 1; i < points.length; i++) {
    path += ` H ${r(points[i].x)} V ${r(points[i].y)}`;
  }
  path += ` H ${r(x(t1))}`;
  return { path, points, min: lo, max: hi };
}

function r(n: number): number { return Math.round(n * 10) / 10; }
