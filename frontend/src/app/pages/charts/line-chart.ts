import { Component, computed, input, signal } from '@angular/core';
import { ChfPipe } from '../../core/chf.pipe';
import { Frame, XY, dayAt, linePath, linearScale, monthKey, nearestIndex, niceMax, yearTicks } from './chart-geometry';

export interface LinePart { points: XY[]; dashed: boolean }
export interface LineSeries { name: string; color: string; parts: LinePart[] }
export interface RefLine { y: number; label: string }
interface AxisTick { x: number; px: number; label: string; anchor: 'start' | 'middle' | 'end' }
export interface VMark { x: number; label: string }

const W = 640;
const H = 300;
const FRAME: Frame = { width: W, height: H, left: 78, right: 18, top: 16, bottom: 40 };
/** room right of the last data point, so its axis label fits centred under it while the grid runs on */
const END_PAD = 34;
/** most month labels on the axis before it switches to years */
const MAX_LABELS = 7;
const MONTHS = new Intl.DateTimeFormat('de-CH', { month: 'short', year: '2-digit' });
const DAYS = new Intl.DateTimeFormat('de-CH', { day: 'numeric', month: 'short' });

/** Line chart on a month axis (x = running month number). Hover or touch shows a crosshair with the values. */
@Component({
  selector: 'app-line-chart',
  imports: [ChfPipe],
  template: `
    <div class="wrap">
      <svg [attr.viewBox]="'0 0 ' + W + ' ' + H" role="img" [attr.aria-label]="label()"
           (pointermove)="onMove($event)" (pointerdown)="onMove($event)" (pointerleave)="hover.set(null)">
        @for (t of yTicks(); track t.value) {
          <line [attr.x1]="F.left" [attr.x2]="W - F.right" [attr.y1]="t.y" [attr.y2]="t.y" class="grid" />
          <text [attr.x]="F.left - 8" [attr.y]="t.y + 6" text-anchor="end" class="tick">{{ t.value | chf: 0 }}</text>
        }
        @for (t of xTicks(); track t.x) {
          <text [attr.x]="t.px" [attr.y]="H - 12" [attr.text-anchor]="t.anchor" class="tick">{{ t.label }}</text>
        }
        @for (m of vMarks(); track m.x) {
          <line [attr.x1]="px(m.x)" [attr.x2]="px(m.x)" [attr.y1]="F.top" [attr.y2]="H - F.bottom" class="vmark" />
          <text [attr.x]="px(m.x) + 4" [attr.y]="F.top + 36" class="tick">{{ m.label }}</text>
        }
        @for (r of refLines(); track r.label) {
          <line [attr.x1]="F.left" [attr.x2]="W - F.right" [attr.y1]="py(r.y)" [attr.y2]="py(r.y)" class="ref" />
          <text [attr.x]="W - F.right" [attr.y]="py(r.y) - 5" text-anchor="end" class="tick">{{ r.label }}</text>
        }
        @if (area() && series().length > 0) {
          <path [attr.d]="areaPath()" [style.fill]="series()[0].color" class="area" />
        }
        @for (s of series(); track s.name) {
          @for (p of s.parts; track $index) {
            <path [attr.d]="path(p)" [style.stroke]="s.color" [attr.stroke-dasharray]="p.dashed ? '7 6' : null" class="line" />
          }
        }
        @if (hoverX() !== null) {
          <line [attr.x1]="px(hoverX()!)" [attr.x2]="px(hoverX()!)" [attr.y1]="F.top" [attr.y2]="H - F.bottom" class="cross" />
          @for (v of hoverValues(); track v.name) {
            <circle [attr.cx]="px(hoverX()!)" [attr.cy]="py(v.value)" r="5" [style.fill]="v.color" class="dot" />
          }
        }
      </svg>
      @if (hoverX() !== null) {
        <div class="tip" [class.left]="px(hoverX()!) > W / 2" [style.left.%]="(px(hoverX()!) / W) * 100" role="status">
          <strong>{{ labelOf()(hoverX()!) }}</strong>
          @for (v of hoverValues(); track v.name) {
            <div><span class="sw" [style.background]="v.color"></span>{{ v.name }}: {{ v.value | chf }}</div>
          }
        </div>
      }
    </div>
  `,
  styles: `
    .wrap { position: relative; }
    svg { width: 100%; height: auto; display: block; touch-action: pan-y; }
    .grid { stroke: var(--line); stroke-width: 1; }
    .tick { fill: var(--muted); font-size: 18px; }
    .line { fill: none; stroke-width: 2.5; stroke-linejoin: round; stroke-linecap: round; }
    .area { opacity: .12; }
    .ref { stroke: var(--muted); stroke-width: 1.5; stroke-dasharray: 3 5; }
    .vmark { stroke: var(--muted); stroke-width: 1.5; stroke-dasharray: 3 5; }
    .cross { stroke: var(--muted); stroke-width: 1; }
    .dot { stroke: #fff; stroke-width: 2; }
    .tip { position: absolute; top: 4px; transform: translateX(10px); background: #fff; border: 1px solid var(--line);
           border-radius: 8px; padding: .35rem .6rem; font-size: .85rem; box-shadow: 0 2px 8px rgba(0,0,0,.12);
           pointer-events: none; white-space: nowrap; }
    .tip.left { transform: translateX(calc(-100% - 10px)); }
    .sw { display: inline-block; width: .7rem; height: .7rem; border-radius: 50%; margin-right: .4rem; }
  `,
})
export class LineChart {
  readonly series = input.required<LineSeries[]>();
  readonly refLines = input<RefLine[]>([]);
  readonly vMarks = input<VMark[]>([]);
  readonly area = input(false);
  /** the month axis names only the years; the tooltip still says the month */
  readonly yearsOnly = input(false);
  /** where the month axis begins, even if the lines start later; null: at the first point */
  readonly start = input<number | null>(null);
  /** a range of less than two months gets days on the axis (first, middle, last) */
  readonly days = input(false);
  readonly label = input('');
  /** text for the tooltip title, given the x of the hovered point */
  readonly labelOf = input<(x: number) => string>((x) => monthKey(Math.round(x)));

  protected readonly W = W;
  protected readonly H = H;
  protected readonly F = FRAME;
  protected readonly hover = signal<number | null>(null);

  private readonly domain = computed(() => {
    const xs: number[] = [];
    const ys: number[] = [0];
    const stops = new Set<number>(); // where hovering can snap to
    this.series().forEach((s) => s.parts.forEach((p) => p.points.forEach((pt) => {
      xs.push(pt.x);
      ys.push(pt.y);
      if (!pt.corner) { stops.add(pt.x); }
    })));
    this.refLines().forEach((r) => ys.push(r.y));
    const x0 = Math.min(...(xs.length ? xs : [0]), this.start() ?? Infinity);
    const x1 = xs.length ? Math.max(...xs) : 1;
    return { x0, x1: x1 === x0 ? x0 + 1 : x1, stops: [...stops].sort((a, b) => a - b), y: niceMax(Math.max(...ys)) };
  });

  protected px(x: number): number {
    const d = this.domain();
    return linearScale(d.x0, d.x1, FRAME.left, W - FRAME.right - END_PAD)(x);
  }

  protected py(y: number): number {
    return linearScale(0, this.domain().y.max, H - FRAME.bottom, FRAME.top)(y);
  }

  protected path(part: LinePart): string {
    return linePath(part.points.map((p) => ({ x: this.px(p.x), y: this.py(p.y) })));
  }

  protected readonly areaPath = computed(() => {
    // only points that move right: the dashed forecast may start left of today's point
    const pts: { x: number; y: number }[] = [];
    for (const p of this.series()[0]?.parts.flatMap((part) => part.points) ?? []) {
      if (pts.length === 0 || p.x > pts[pts.length - 1].x) { pts.push(p); }
    }
    if (pts.length === 0) { return ''; }
    const base = H - FRAME.bottom;
    return `${linePath(pts.map((p) => ({ x: this.px(p.x), y: this.py(p.y) })))} L ${this.px(pts[pts.length - 1].x)} ${base} L ${this.px(pts[0].x)} ${base} Z`;
  });

  protected readonly yTicks = computed(() => this.domain().y.ticks.map((value) => ({ value, y: this.py(value) })));

  /** A label this close to the edge would be cut off when centred, so it ends at the tick instead (or starts there on the left). */
  private tick(x: number, label: string): AxisTick {
    const px = this.px(x);
    const half = label.length * 5.5;
    const anchor = px + half > W ? 'end' : px - half < 0 ? 'start' : 'middle';
    return { x, px, label, anchor };
  }

  protected readonly xTicks = computed(() => {
    const d = this.domain();
    const first = Math.ceil(d.x0);
    const last = Math.floor(d.x1);
    if (this.days() && d.x1 - d.x0 < 2) {
      return [d.x0, (d.x0 + d.x1) / 2, d.x1].map((x) => this.tick(x, DAYS.format(dayAt(x))));
    }
    if (this.yearsOnly()) {
      return yearTicks(first, last).map((t) => this.tick(t.x, String(t.year)));
    }
    // every month, then every 2nd, 3rd, 6th; beyond that only the years (thinned further by yearTicks)
    const n = last - first + 1;
    const step = [1, 2, 3, 6].find((s) => Math.ceil(n / s) <= MAX_LABELS);
    if (step === undefined) {
      return yearTicks(first, last, MAX_LABELS).map((t) => this.tick(t.x, String(t.year)));
    }
    const ticks: AxisTick[] = [];
    for (let m = first; m <= last; m++) {
      if (m % step === 0) {
        ticks.push(this.tick(m, MONTHS.format(new Date(Math.floor(m / 12), m % 12, 1))));
      }
    }
    return ticks;
  });

  protected readonly hoverX = computed(() => {
    const h = this.hover();
    const xs = this.domain().stops;
    if (h === null) { return null; }
    const i = nearestIndex(xs, h);
    return i < 0 ? null : xs[i];
  });

  protected readonly hoverValues = computed(() => {
    const x = this.hoverX();
    if (x === null) { return []; }
    const out: { name: string; color: string; value: number }[] = [];
    for (const s of this.series()) {
      const hit = s.parts.flatMap((p) => p.points).find((p) => p.x === x);
      if (hit) { out.push({ name: s.name, color: s.color, value: hit.y }); }
    }
    return out;
  });

  protected onMove(event: PointerEvent): void {
    const svg = event.currentTarget as SVGSVGElement;
    const rect = svg.getBoundingClientRect();
    const vx = ((event.clientX - rect.left) / rect.width) * W;
    const d = this.domain();
    this.hover.set(linearScale(FRAME.left, W - FRAME.right - END_PAD, d.x0, d.x1)(vx));
  }
}
