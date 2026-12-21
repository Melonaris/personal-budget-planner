import { Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { Calculation, HistoryPoint, LedgerEntry, ProjectionPoint, Scenario, Target } from '../../core/models';
import { currentMonth } from '../../core/forecast';
import { monthText } from '../../core/month';
import { changeLabel } from '../../core/savings';
import { ChfPipe } from '../../core/chf.pipe';
import { Modal } from '../../ui/modal';
import { NoteHint } from '../../ui/note-hint';
import { Segmented, SegmentedOption } from '../../ui/segmented';
import { bookingSteps, dayAt, dayX, forecastStartX, historyX, monthIndex, since } from '../charts/chart-geometry';
import { LinePart, LineChart, LineSeries, RefLine, VMark } from '../charts/line-chart';

type Action = 'ADD' | 'SUBTRACT' | 'ABSOLUTE';

/** How far back the chart of today looks, in months. */
const RANGES: Record<string, number> = { month: 1, half: 6, all: Infinity };

/**
 * Detail of one Sparen position: the monthly amount, how close the limit is, a chart (today: the past; a future month:
 * from today's balance to that month) and the bookings: add, subtract, or set a new balance (the app works out which of the two it was).
 */
@Component({
  selector: 'app-position-detail',
  imports: [Modal, TranslatePipe, ChfPipe, LineChart, NoteHint, Segmented],
  template: `
    <app-modal [title]="target().name" (closed)="closed.emit()">
      <div class="stack">
        <div class="row head">
          @if (limit() !== null) { <span class="pill">{{ 'position.limitedPill' | translate }}</span> }
          <span class="grow"></span>
          <span class="chip">+{{ monthly() | chf }} {{ 'position.perMonthShort' | translate }}</span>
        </div>

        @if (target().note) { <p class="note small"><app-note-hint [note]="target().note" /> {{ target().note }}</p> }

        <dl class="figures">
          @if (forecastMonth(); as fm) {
            <div>
              <dt>{{ 'detail.expected' | translate: { month: monthLabel(fm) } }}</dt>
              <dd class="big">{{ expected() === null ? '–' : (expected()! | chf) }}</dd>
            </div>
            @if (expected() !== null) {
              <div><dt>{{ 'detail.today' | translate }}</dt><dd>{{ balance() | chf }}</dd></div>
              <div><dt>{{ 'detail.growth' | translate }}</dt><dd>{{ growth()! >= 0 ? '+' : '−' }}{{ absGrowth() | chf }}</dd></div>
            }
          } @else {
            <div><dt>{{ 'detail.balance' | translate }}</dt><dd class="big">{{ balance() | chf }}</dd></div>
          }
          <div><dt>{{ 'detail.perMonth' | translate }}</dt><dd>+{{ monthly() | chf }}</dd></div>
          @if (limit() !== null) { <div><dt>{{ 'detail.limit' | translate }}</dt><dd>{{ limit()! | chf }}</dd></div> }
        </dl>
        @if (!forecastMonth()) {
          <app-segmented class="range" [options]="ranges" [value]="range()" (valueChange)="range.set($event)"
                         [label]="'detail.range' | translate" />
        }
        <figure class="chart">
          @if (hasChart()) {
            <app-line-chart [series]="chartSeries()" [refLines]="chartRefs()" [vMarks]="chartMarks()" [yearsOnly]="yearsOnly()" [days]="!forecastMonth()" [start]="axisStart()"
                            [label]="'detail.chart' | translate" [labelOf]="pointLabel" />
          } @else {
            <p class="muted small">{{ 'detail.noHistory' | translate }}</p>
          }
        </figure>

        @if (recent().length > 0) {
          <div>
            <h3 class="small">{{ 'detail.bookings' | translate }}</h3>
            <ul class="bookings small">
              @for (e of recent(); track e.id) {
                <li>
                  <span class="muted">{{ dateLabel(e.entryDate) }}</span>
                  <span class="grow">{{ 'ledger.kinds.' + e.kind | translate }}</span>
                  <span class="num" [class.plus]="e.amount > 0" [class.minus]="e.amount < 0">{{ e.amount > 0 ? '+' : '' }}{{ e.amount | chf }}</span>
                </li>
              }
            </ul>
          </div>
        }

        @if (limit() !== null) {
          <div>
            <div class="bar" role="progressbar" aria-valuemin="0" aria-valuemax="100" [attr.aria-valuenow]="percent()" [attr.aria-label]="'detail.limit' | translate">
              <span [style.width.%]="percent()"></span>
            </div>
            <p class="muted small">
              {{ 'detail.percentOfLimit' | translate: { percent: percent() } }}
              @if (reached()) { · {{ 'detail.reached' | translate }} }
              @else if (months() !== null) { · {{ 'detail.monthsToGo' | translate: { months: months() } }} }
            </p>
          </div>
        }

        @for (note of taxNotes(); track note) {
          <p class="banner warn small" role="note">{{ note }}</p>
        }
        @if (forecastMonth() && expected() === null && !loading()) {
          <p class="muted small" role="status">{{ 'detail.noForecast' | translate }}</p>
        }
        @if (!scenario().isBase) {
          <div class="banner" role="note">
            <p>{{ 'detail.readOnly' | translate }}</p>
            <button type="button" class="secondary" (click)="openBase.emit()">{{ 'detail.toBase' | translate }}</button>
          </div>
        } @else if (forecastMonth()) {
          <div class="banner" role="note">
            <p>{{ 'detail.forecastReadOnly' | translate }}</p>
            <button type="button" class="secondary" (click)="backToToday.emit()">{{ 'forecast.backToToday' | translate }}</button>
          </div>
        } @else if (!started()) {
          <div class="banner warn">
            <p>{{ 'detail.notStarted' | translate }}</p>
            <button type="button" class="secondary" (click)="startLedger()" [disabled]="busy()">{{ 'detail.start' | translate }}</button>
          </div>
        } @else {
          <div class="seg" role="group" [attr.aria-label]="'detail.action' | translate">
            @for (a of actions; track a) {
              <button type="button" [class.on]="action() === a" [attr.aria-pressed]="action() === a" (click)="action.set(a)">
                {{ 'detail.action' + a | translate }}
              </button>
            }
          </div>
          <form class="row" (submit)="$event.preventDefault(); book()">
            <input class="grow" type="number" inputmode="decimal" min="0" step="any" [value]="amount() ?? ''"
                   (input)="amount.set($any($event.target).value === '' ? null : +$any($event.target).value)"
                   [attr.aria-label]="'detail.amount' | translate" [placeholder]="'detail.amount' | translate" />
            @if (hint()) { <span class="chip" [class.up]="hintKind() === 'up'" [class.down]="hintKind() === 'down'">{{ hint() }}</span> }
            <button type="submit" [disabled]="busy() || amount() === null">{{ 'common.save' | translate }}</button>
          </form>
        }
        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
      </div>
    </app-modal>
  `,
  styles: `
    .head { align-items: center; }
    .pill { font-size: .72rem; padding: .1rem .5rem; border-radius: 999px; background: var(--warn-bg, #fdf0d5); color: var(--warn-text, #7a5200); }
    .figures { margin: 0; display: grid; grid-template-columns: repeat(auto-fit, minmax(7.5rem, 1fr)); gap: .5rem 1rem; }
    .figures dt { font-size: .8rem; color: var(--muted); }
    .figures dd { margin: 0; font-variant-numeric: tabular-nums; }
    .figures .big { font-size: 1.35rem; font-weight: 600; }
    .chart { margin: 0; }
    .range { align-self: flex-end; }
    h3 { margin: 0 0 .25rem; }
    .bookings { list-style: none; margin: 0; padding: 0; max-height: 9rem; overflow-y: auto; }
    .bookings li { display: flex; gap: .75rem; padding: .15rem 0; border-bottom: 1px solid var(--line); font-variant-numeric: tabular-nums; }
    .bookings .plus { color: var(--ok-text, #1b5e20); }
    .bookings .minus { color: var(--bad-text, #8a1c13); }
    .note { margin: 0; display: flex; gap: .4rem; align-items: center; color: var(--muted); }
    .seg { display: flex; border: 1px solid var(--line); border-radius: 8px; overflow: hidden; }
    .seg button { flex: 1; border: 0; border-radius: 0; background: transparent; color: inherit; min-height: 2.25rem; }
    .seg button.on { background: var(--primary); color: #fff; font-weight: 600; }
    .chip.up { background: var(--ok-bg, #e1f3e4); color: var(--ok-text, #1b5e20); }
    .chip.down { background: var(--bad-bg, #fbe3e1); color: var(--bad-text, #8a1c13); }
  `,
})
export class PositionDetail {
  readonly target = input.required<Target>();
  readonly scenario = input.required<Scenario>();
  readonly calc = input.required<Calculation>();
  /** A future month ("2031-03"): the window shows the expected balance at its end and nothing can be booked. null = today. */
  readonly forecastMonth = input<string | null>(null);
  /** something was booked: the budget page reloads */
  readonly changed = output<void>();
  readonly closed = output<void>();
  /** the user wants to book this position in the Monatsbudget */
  readonly openBase = output<void>();
  /** the user wants to leave the forecast to change balances */
  readonly backToToday = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly actions: Action[] = ['ADD', 'SUBTRACT', 'ABSOLUTE'];
  protected readonly action = signal<Action>('ADD');
  protected readonly ranges: SegmentedOption[] = Object.keys(RANGES).map((value) => ({ value, labelKey: `detail.ranges.${value}` }));
  protected readonly range = signal('month');
  protected readonly amount = signal<number | null>(null);
  protected readonly started = signal(true);
  protected readonly history = signal<HistoryPoint[]>([]);
  protected readonly projection = signal<ProjectionPoint[]>([]);
  /** the bookings of this position, oldest first */
  private readonly entries = signal<LedgerEntry[]>([]);
  /** the bookings of the shown past, newest first; those of 0 (e.g. a month with nothing to save) say nothing */
  protected readonly recent = computed(() => (this.forecastMonth() ? []
    : this.entries().filter((e) => e.amount !== 0 && dayX(e.entryDate) >= this.from()).reverse()));
  protected readonly busy = signal(false);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  /** only the answer to the latest chart request counts */
  private chartRequest = 0;

  protected readonly monthLabel = monthLabel;
  /** the expected balance at the end of the forecast month; null without a forecast or if none could be calculated */
  protected readonly expected = computed(() => {
    const month = this.forecastMonth();
    if (!month) { return null; }
    const point = this.projection().find((p) => p.month === month);
    return point ? point.balances[this.target().name] ?? 0 : null;
  });
  protected readonly growth = computed(() => (this.expected() === null ? null : this.expected()! - this.balance()));
  protected readonly absGrowth = computed(() => Math.abs(this.growth() ?? 0));

  constructor() {
    // loads when the window opens and again when the forecast month changes
    effect(() => {
      const until = this.forecastMonth();
      untracked(() => void this.load(until));
    });
  }

  protected readonly monthly = computed(() => {
    const r = this.calc().result;
    const name = this.target().name;
    return r.allocations?.[name] ?? r.primaryAmounts?.[name] ?? 0;
  });
  /** balance, limit and progress as the backend calculated them */
  private readonly status = computed(() => this.calc().result.positions[this.target().name]);
  protected readonly limit = computed(() => this.status()?.limit ?? null);
  protected readonly balance = computed(() => this.status()?.balance ?? 0);
  protected readonly percent = computed(() => this.status()?.percent ?? 0);
  protected readonly reached = computed(() => this.status()?.reached ?? false);
  protected readonly months = computed(() => this.status()?.months ?? null);

  private readonly now = new Date();
  /** Where "today" sits on the month axis: between the last and the coming month-end, by the day of the month. */
  private readonly todayX = historyX(currentMonth(this.now), true, this.now);

  private readonly steps = computed(() => bookingSteps(this.entries(), this.todayX));
  /** where the shown past begins on the month axis */
  private readonly from = computed(() => this.todayX - RANGES[this.range()]);

  /** Today's past, every booking a step; without bookings of its own (e.g. a new position) the month-end balances. */
  private readonly past = computed(() => {
    const booked = this.steps().points;
    if (booked.length > 0) { return booked; }
    const name = this.target().name;
    return this.history().map((p) => ({ x: historyX(p.month, p.partial, this.now), y: p.balances[name] ?? 0 }));
  });

  /**
   * One and six months span the whole period if the history goes back that far; a shorter history starts the axis
   * at its first point, so the chart shows no empty time before it.
   */
  protected readonly axisStart = computed(() => {
    if (this.forecastMonth() || !isFinite(this.from())) { return null; }
    const first = this.past()[0]?.x ?? this.from();
    return Math.max(this.from(), first);
  });

  /**
   * Today: the past of the chosen range, every booking a step (solid). A future month: from today's balance to that
   * month (dashed).
   */
  protected readonly chartSeries = computed<LineSeries[]>(() => {
    const name = this.target().name;
    let part: LinePart;
    if (this.forecastMonth()) {
      const proj = this.projection().map((p) => ({ x: monthIndex(p.month), y: p.balances[name] ?? 0 }));
      // today's balance sits on the previous month-end, so every month step of the forecast is equally wide
      part = { points: proj.length > 0 ? [{ x: forecastStartX(this.now), y: this.balance() }, ...proj] : [], dashed: true };
    } else {
      part = { points: since(this.past(), this.from()), dashed: false };
    }
    return [{ name: this.translate.instant('detail.balance'), color: 'var(--primary)', parts: [part] }];
  });
  protected readonly hasChart = computed(() => this.chartSeries()[0].parts.reduce((n, p) => n + p.points.length, 0) > 1);
  /** A forecast of more than three years: the axis names only the years. */
  protected readonly yearsOnly = computed(() => this.forecastMonth() !== null && this.projection().length > 36);
  protected readonly chartRefs = computed<RefLine[]>(() => {
    const limit = this.limit();
    return limit === null ? [] : [{ y: limit, label: `${this.translate.instant('detail.limit')} ${new ChfPipe().transform(limit, 0)}` }];
  });
  /** In a forecast: the month in which the limit is reached. */
  protected readonly chartMarks = computed<VMark[]>(() => {
    const limit = this.limit();
    if (!this.forecastMonth() || limit === null || this.balance() >= limit) { return []; }
    const name = this.target().name;
    const hit = this.projection().find((p) => (p.balances[name] ?? 0) >= limit - 0.005);
    return hit ? [{ x: monthIndex(hit.month), label: this.translate.instant('detail.limitReachedMark') }] : [];
  });
  /**
   * Past: "7. Dez. 2026 · Einzahlung +60" for a booking, else the day. Forecast: "Heute" for the start, then
   * "Ende Juli 2027 (Prognose)", the expected month-end balance.
   */
  protected readonly pointLabel = (x: number): string => {
    if (!this.forecastMonth()) {
      const booking = this.entries()[this.steps().at.indexOf(x)];
      if (!booking) { return dayAt(x).toLocaleDateString('de-CH', { day: 'numeric', month: 'short', year: 'numeric' }); }
      const amount = `${booking.amount > 0 ? '+' : ''}${new ChfPipe().transform(booking.amount)}`;
      return `${this.dateLabel(booking.entryDate)} · ${this.translate.instant('ledger.kinds.' + booking.kind)} ${amount}`;
    }
    if (x === forecastStartX(this.now)) { return this.translate.instant('detail.today'); }
    const m = Math.round(x);
    const month = new Date(Math.floor(m / 12), m % 12, 1).toLocaleDateString('de-CH', { month: 'long', year: 'numeric' });
    return this.translate.instant('detail.forecastPoint', { month });
  };

  protected dateLabel(date: string): string {
    return new Date(`${date}T00:00:00`).toLocaleDateString('de-CH', { day: 'numeric', month: 'short', year: 'numeric' });
  }

  protected readonly hintKind = computed<'up' | 'down' | null>(() => {
    const v = this.amount();
    if (v === null) { return null; }
    const a = this.action();
    if (a === 'ADD') { return 'up'; }
    if (a === 'SUBTRACT') { return 'down'; }
    return v > this.balance() ? 'up' : v < this.balance() ? 'down' : null;
  });
  protected readonly hint = computed(() => {
    const v = this.amount();
    if (v === null) { return ''; }
    const a = this.action();
    const delta = a === 'ADD' ? v : a === 'SUBTRACT' ? -v : v - this.balance();
    return changeLabel(delta, (k) => this.translate.instant(k));
  });

  /** What the forecast says about its wealth tax: calculated beyond the table, or no wealth table at all. */
  private readonly warnings = signal<string[]>([]);
  protected readonly taxNotes = computed(() => {
    if (!this.forecastMonth()) { return []; }
    return this.warnings().flatMap((w) => {
      const [code, highest, month] = w.split(':');
      if (code === 'WEALTH_TAX_CALCULATED') {
        return [this.translate.instant('detail.wealthTaxCalculated', {
          month: monthText(month ?? ''), wealth: Number(highest).toLocaleString('de-CH') })];
      }
      return code === 'WEALTH_TAX_MISSING' ? [this.translate.instant('detail.wealthTaxMissing')] : [];
    });
  });

  private async load(until: string | null = this.forecastMonth()): Promise<void> {
    const request = ++this.chartRequest;
    this.loading.set(true);
    const ledger = await firstValueFrom(this.api.ledger());
    this.started.set(ledger.state.started);
    // the backend sends them by date, then in the order they were booked
    const name = this.target().name;
    this.entries.set(ledger.entries.filter((e) => e.fund === name)
      .sort((a, b) => a.entryDate.localeCompare(b.entryDate) || a.id - b.id));
    try {
      const chart = await firstValueFrom(this.api.savingsChart(this.scenario().id, 'THIS_YEAR', until ?? undefined));
      if (request !== this.chartRequest) { return; }
      this.history.set(chart.history);
      this.projection.set(chart.projection);
      this.warnings.set(chart.projectionWarnings ?? []);
    } catch {
      if (request !== this.chartRequest) { return; }
      this.history.set([]);
      this.projection.set([]);
      this.warnings.set([]);
    }
    this.loading.set(false);
  }

  protected async startLedger(): Promise<void> {
    await this.run(async () => {
      await firstValueFrom(this.api.openLedger({}));
      await this.load();
      this.changed.emit();
    });
  }

  protected async book(): Promise<void> {
    const v = this.amount();
    if (v === null || v < 0) { return; }
    const fund = this.target().name;
    await this.run(async () => {
      switch (this.action()) {
        case 'ADD':
          await firstValueFrom(this.api.addLedgerEntry({ fund, kind: 'DEPOSIT', date: today(), amount: v, note: null }));
          break;
        case 'SUBTRACT':
          await firstValueFrom(this.api.addLedgerEntry({ fund, kind: 'WITHDRAWAL', date: today(), amount: v, note: null }));
          break;
        case 'ABSOLUTE':
          await firstValueFrom(this.api.setFundBalance(fund, v));
          break;
      }
      this.amount.set(null);
      await this.load();
      this.changed.emit();
    });
  }

  private async run(fn: () => Promise<void>): Promise<void> {
    this.busy.set(true);
    this.error.set(null);
    try {
      await fn();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}

function today(): string {
  const d = new Date();
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

/** "2026-12" -> "Dez. 26" */
function monthLabel(month: string | undefined): string {
  const m = /^(\d{4})-(\d{2})/.exec(month ?? '');
  return m ? new Date(+m[1], +m[2] - 1, 1).toLocaleDateString('de-CH', { month: 'short', year: '2-digit' }) : month ?? '';
}
