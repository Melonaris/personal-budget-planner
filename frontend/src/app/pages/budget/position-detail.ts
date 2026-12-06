import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { Calculation, HistoryPoint, ProjectionPoint, Scenario, Target } from '../../core/models';
import { changeLabel } from '../../core/savings';
import { ChfPipe } from '../../core/chf.pipe';
import { Modal } from '../../ui/modal';

type Action = 'ADD' | 'SUBTRACT' | 'ABSOLUTE';

/**
 * Detail of one Sparen position: the monthly amount, how the saved amount grew, how close the limit is,
 * and the bookings: add, subtract, or set a new balance (the app works out which of the two it was).
 */
@Component({
  selector: 'app-position-detail',
  imports: [Modal, TranslatePipe, ChfPipe],
  template: `
    <app-modal [title]="target().name" (closed)="closed.emit()">
      <div class="stack">
        <div class="row head">
          @if (limit() !== null) { <span class="pill">{{ 'position.limitedPill' | translate }}</span> }
          <span class="grow"></span>
          <span class="chip">+{{ monthly() | chf }} {{ 'position.perMonthShort' | translate }}</span>
        </div>

        <div class="two">
          <dl class="figures">
            <div><dt>{{ 'detail.balance' | translate }}</dt><dd class="big">{{ balance() | chf }}</dd></div>
            <div><dt>{{ 'detail.perMonth' | translate }}</dt><dd>+{{ monthly() | chf }}</dd></div>
            @if (limit() !== null) { <div><dt>{{ 'detail.limit' | translate }}</dt><dd>{{ limit()! | chf }}</dd></div> }
          </dl>
          <figure class="chart">
            @if (series().length > 1) {
              <svg viewBox="0 0 180 110" role="img" [attr.aria-label]="'detail.chart' | translate">
                @if (area(); as a) { <path [attr.d]="a" fill="var(--bg-accent, #e3eefc)" /> }
                <path [attr.d]="historyPath()" fill="none" stroke="var(--primary, #1f4e79)" stroke-width="2" />
                @if (forecastPath()) { <path [attr.d]="forecastPath()" fill="none" stroke="var(--primary, #1f4e79)" stroke-width="1.5" stroke-dasharray="4 3" /> }
                @if (limitY() !== null) { <line x1="8" x2="176" [attr.y1]="limitY()" [attr.y2]="limitY()" stroke="var(--muted, #888)" stroke-width="0.7" stroke-dasharray="3 3" /> }
                <line x1="8" x2="176" y1="96" y2="96" stroke="var(--line, #ddd)" stroke-width="0.5" />
                <text x="8" y="108" class="tk">{{ firstLabel() }}</text>
                <text x="176" y="108" class="tk" text-anchor="end">{{ lastLabel() }}</text>
              </svg>
            } @else {
              <p class="muted small">{{ 'detail.noHistory' | translate }}</p>
            }
          </figure>
        </div>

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

        @if (!scenario().isBase) {
          <div class="banner" role="note">
            <p>{{ 'detail.readOnly' | translate }}</p>
            <button type="button" class="secondary" (click)="openBase.emit()">{{ 'detail.toBase' | translate }}</button>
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
    .two { display: grid; grid-template-columns: 9rem 1fr; gap: 1rem; align-items: center; }
    .figures { margin: 0; display: flex; flex-direction: column; gap: .5rem; }
    .figures dt { font-size: .8rem; color: var(--muted); }
    .figures dd { margin: 0; font-variant-numeric: tabular-nums; }
    .figures .big { font-size: 1.35rem; font-weight: 600; }
    .chart { margin: 0; }
    .tk { font-size: 9px; fill: var(--muted, #888); }
    .seg { display: flex; border: 1px solid var(--line); border-radius: 8px; overflow: hidden; }
    .seg button { flex: 1; border: 0; border-radius: 0; background: transparent; color: inherit; min-height: 2.25rem; }
    .seg button.on { background: var(--primary); color: #fff; font-weight: 600; }
    .chip.up { background: var(--ok-bg, #e1f3e4); color: var(--ok-text, #1b5e20); }
    .chip.down { background: var(--bad-bg, #fbe3e1); color: var(--bad-text, #8a1c13); }
    @media (max-width: 480px) { .two { grid-template-columns: 1fr; } }
  `,
})
export class PositionDetail implements OnInit {
  readonly target = input.required<Target>();
  readonly scenario = input.required<Scenario>();
  readonly calc = input.required<Calculation>();
  /** something was booked: the budget page reloads */
  readonly changed = output<void>();
  readonly closed = output<void>();
  /** the user wants to book this position in the Monatsbudget */
  readonly openBase = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly actions: Action[] = ['ADD', 'SUBTRACT', 'ABSOLUTE'];
  protected readonly action = signal<Action>('ADD');
  protected readonly amount = signal<number | null>(null);
  protected readonly started = signal(true);
  protected readonly history = signal<HistoryPoint[]>([]);
  protected readonly projection = signal<ProjectionPoint[]>([]);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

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

  /** [label, balance] of history then forecast */
  protected readonly series = computed(() => {
    const name = this.target().name;
    const h = this.history().map((p) => ({ label: p.month, value: p.balances[name] ?? 0, forecast: false }));
    const f = this.projection().map((p) => ({ label: p.month, value: p.balances[name] ?? 0, forecast: true }));
    return [...h, ...f];
  });
  private readonly maxValue = computed(() => Math.max(1, this.limit() ?? 0, ...this.series().map((s) => s.value)));
  private x(i: number): number { return 8 + (i * 168) / Math.max(1, this.series().length - 1); }
  private y(v: number): number { return 96 - (v / this.maxValue()) * 74; }
  protected readonly limitY = computed(() => (this.limit() === null ? null : this.y(this.limit()!)));
  private path(from: number, to: number): string {
    return this.series().slice(from, to + 1)
      .map((s, k) => `${k === 0 ? 'M' : 'L'}${this.x(from + k).toFixed(1)} ${this.y(s.value).toFixed(1)}`).join(' ');
  }
  private readonly lastHistory = computed(() => this.series().map((s) => s.forecast).lastIndexOf(false));
  protected readonly historyPath = computed(() => this.lastHistory() < 0 ? '' : this.path(0, this.lastHistory()));
  protected readonly forecastPath = computed(() => {
    const n = this.series().length;
    return this.lastHistory() < 0 || this.lastHistory() >= n - 1 ? '' : this.path(this.lastHistory(), n - 1);
  });
  protected readonly area = computed(() => {
    const e = this.lastHistory();
    return e < 1 ? '' : `${this.path(0, e)} L${this.x(e).toFixed(1)} 96 L${this.x(0).toFixed(1)} 96 Z`;
  });
  protected readonly firstLabel = computed(() => monthLabel(this.series()[0]?.label));
  protected readonly lastLabel = computed(() => monthLabel(this.series()[this.series().length - 1]?.label));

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

  async ngOnInit(): Promise<void> {
    await this.load();
  }

  private async load(): Promise<void> {
    const ledger = await firstValueFrom(this.api.ledger());
    this.started.set(ledger.state.started);
    try {
      const chart = await firstValueFrom(this.api.savingsChart(this.scenario().id, 'THIS_YEAR'));
      this.history.set(chart.history);
      this.projection.set(chart.projection);
    } catch {
      this.history.set([]);
      this.projection.set([]);
    }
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
