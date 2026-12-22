import { Component, computed, inject, signal } from '@angular/core';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { ChfPipe } from '../../core/chf.pipe';
import {
  Calculation, CreditCurve, CreditView, Horizon, LedgerEntry, LedgerView, PILLAR_3A, SavingsChart, Scenario,
} from '../../core/models';
import { pickScenario, rememberScenario } from '../../core/selected-scenario';
import { TabContext } from '../../core/tab-context';
import { forecastStartX, historyX, monthIndex, monthKey } from './chart-geometry';
import { EntryDialog } from './entry-dialog';
import { LineChart, LineSeries, RefLine, VMark } from './line-chart';
import { OpeningDialog } from './opening-dialog';

/** One hue per fund, in a fixed order (checked with the palette validator; text stays in the normal ink). */
const COLORS = ['#2a6ebb', '#c26a12', '#2a9d8f', '#8a5cc2'];
const MONTH_FORMAT = new Intl.DateTimeFormat('de-CH', { month: 'long', year: 'numeric' });

const HORIZONS: Horizon[] = ['THIS_YEAR', 'NEXT_YEAR', 'FIVE_YEARS'];

/** Three charts: where the money goes, how the savings grow, how a credit is paid off. Plus the savings ledger. */
@Component({
  selector: 'app-charts',
  imports: [TranslatePipe, ChfPipe, LineChart, OpeningDialog, EntryDialog],
  template: `
    <h1>{{ 'charts.title' | translate }}</h1>

    <section class="card">
      <div class="form-grid">
        <label>
          {{ 'scenario.select' | translate }}
          <select (change)="onScenario($any($event.target).value)">
            @for (s of scenarios(); track s.id) { <option [value]="s.id" [selected]="s.id === selectedId()">{{ s.name }}</option> }
          </select>
        </label>
        <label>
          {{ 'charts.horizon' | translate }}
          <select (change)="onHorizon($any($event.target).value)">
            @for (h of horizons; track h) { <option [value]="h" [selected]="h === horizon()">{{ 'charts.horizons.' + h | translate }}</option> }
          </select>
        </label>
        <label>
          {{ 'charts.credit' | translate }}
          <select (change)="onCredit($any($event.target).value)" [disabled]="credits().length === 0">
            @for (c of credits(); track c.credit.id) { <option [value]="c.credit.id" [selected]="c.credit.id === creditId()">{{ c.credit.name }}</option> }
          </select>
        </label>
      </div>
    </section>

    @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }

    <!-- 1. costs -->
    <section class="card stack">
      <div class="row">
        <h2 class="grow">{{ 'charts.costs' | translate }}</h2>
        <button type="button" class="secondary" (click)="tableCosts.set(!tableCosts())" [attr.aria-pressed]="tableCosts()">
          {{ (tableCosts() ? 'charts.showChart' : 'charts.showTable') | translate }}
        </button>
      </div>
      @if (costRows().length === 0) {
        <p class="muted">{{ 'charts.noCosts' | translate }}</p>
      } @else if (tableCosts()) {
        <div class="scroll">
          <table class="grid">
            <thead><tr><th scope="col">{{ 'charts.group' | translate }}</th><th scope="col" class="right">CHF</th><th scope="col" class="right">%</th></tr></thead>
            <tbody>
              @for (r of costRows(); track r.name) {
                <tr><th scope="row">{{ r.name }}</th><td class="num">{{ r.value | chf }}</td><td class="num">{{ r.percent }}</td></tr>
              }
            </tbody>
          </table>
        </div>
      } @else {
        <ul class="bars" [attr.aria-label]="'charts.costs' | translate">
          @for (r of costRows(); track r.name) {
            <li>
              <span class="name">{{ r.name }}</span>
              <span class="track"><span class="fill" [style.width.%]="r.width"></span></span>
              <span class="value num">{{ r.value | chf }}</span>
            </li>
          }
        </ul>
      }
      <p class="muted small">{{ 'charts.costsHelp' | translate }}</p>
    </section>

    <!-- 2. savings -->
    <section class="card stack">
      <div class="row">
        <h2 class="grow">{{ 'charts.savings' | translate }}</h2>
        <button type="button" class="secondary" (click)="tableSavings.set(!tableSavings())" [attr.aria-pressed]="tableSavings()">
          {{ (tableSavings() ? 'charts.showChart' : 'charts.showTable') | translate }}
        </button>
      </div>
      @if (chart(); as c) {
        @if (!c.started) { <p class="banner warn small">{{ 'charts.notStarted' | translate }}</p> }
        @if (c.projectionError) { <div class="banner warn" role="alert">{{ 'error.' + c.projectionError | translate }}</div> }
        @if (c.projection.length === 0 && c.history.length === 0) {
          <p class="muted">{{ 'charts.noData' | translate }}</p>
        } @else if (tableSavings()) {
          <div class="scroll">
            <table class="grid">
              <thead>
                <tr>
                  <th scope="col">{{ 'charts.month' | translate }}</th>
                  @for (f of c.funds; track f) { <th scope="col" class="right">{{ fundName(f) }}</th> }
                </tr>
              </thead>
              <tbody>
                @for (r of savingsRows(); track r.key) {
                  <tr [class.projected]="r.projected">
                    <th scope="row">{{ r.label }} <span class="muted small">{{ (r.projected ? 'charts.projection' : r.partial ? 'charts.today' : 'charts.recorded') | translate }}</span></th>
                    @for (f of c.funds; track f) { <td class="num">{{ r.balances[f] | chf }}</td> }
                  </tr>
                }
              </tbody>
            </table>
          </div>
        } @else {
          <app-line-chart [series]="savingsSeries()" [refLines]="savingsRefs()" [vMarks]="savingsMarks()"
                          [label]="'charts.savings' | translate" [labelOf]="monthLabel" />
          <ul class="legend">
            @for (s of savingsSeries(); track s.name) { <li><span class="sw" [style.background]="s.color"></span>{{ s.name }}</li> }
          </ul>
          <p class="muted small">{{ 'charts.savingsHelp' | translate }}</p>
        }
      }
    </section>

    <!-- ledger -->
    <section class="card stack">
      <div class="row">
        <h2 class="grow">{{ 'ledger.title' | translate }}</h2>
        @if (ledger()?.state?.started) {
          <button type="button" (click)="entryOpen.set(true)">{{ 'ledger.newEntry' | translate }}</button>
        } @else if (ledger()) {
          <button type="button" (click)="openingOpen.set(true)">{{ 'ledger.start' | translate }}</button>
        }
      </div>
      @if (ledger(); as l) {
        @if (l.state.bookingError) { <div class="banner warn" role="alert">{{ 'ledger.bookingError' | translate }} ({{ 'error.' + l.state.bookingError | translate }})</div> }
        @if (!l.state.started) {
          <p class="muted">{{ 'ledger.explain' | translate }}</p>
        } @else {
          <p class="muted small">{{ 'ledger.since' | translate: { date: l.state.startedOn } }}</p>
          <ul class="funds">
            @for (f of l.state.funds; track f.name) {
              <li><span>{{ fundName(f.name) }}</span><strong class="num">{{ f.balance | chf }}</strong></li>
            }
          </ul>
          <div class="scroll">
            <table class="grid">
              <thead>
                <tr>
                  <th scope="col">{{ 'ledger.date' | translate }}</th>
                  <th scope="col">{{ 'ledger.fund' | translate }}</th>
                  <th scope="col">{{ 'ledger.kind' | translate }}</th>
                  <th scope="col" class="right">CHF</th>
                  <th scope="col"><span class="hidden-visually">{{ 'common.delete' | translate }}</span></th>
                </tr>
              </thead>
              <tbody>
                @for (e of shownEntries(); track e.id) {
                  <tr>
                    <td>{{ e.entryDate }}</td>
                    <td>{{ fundName(e.fund) }}</td>
                    <td>
                      {{ 'ledger.kinds.' + e.kind | translate }}
                      @if (e.caughtUp) { <span class="chip warn" [title]="'ledger.caughtUpHelp' | translate">{{ 'ledger.caughtUp' | translate }}</span> }
                      @if (e.note) { <div class="muted small">{{ e.note }}</div> }
                    </td>
                    <td class="num" [class.neg]="e.amount < 0">{{ e.amount | chf }}</td>
                    <td>
                      @if (deletable(e)) {
                        <button type="button" class="link" (click)="removeEntry(e)" [attr.aria-label]="('common.delete' | translate) + ' ' + e.entryDate">{{ 'common.delete' | translate }}</button>
                      }
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
          @if (l.entries.length > shownEntries().length) {
            <button type="button" class="secondary" (click)="showAll.set(true)">{{ 'ledger.showAll' | translate: { n: l.entries.length } }}</button>
          }
        }
      }
    </section>

    <!-- 3. credit -->
    <section class="card stack">
      <div class="row">
        <h2 class="grow">{{ 'charts.creditCurve' | translate }}</h2>
        <button type="button" class="secondary" (click)="tableCredit.set(!tableCredit())" [attr.aria-pressed]="tableCredit()">
          {{ (tableCredit() ? 'charts.showChart' : 'charts.showTable') | translate }}
        </button>
      </div>
      @if (credits().length === 0) {
        <p class="muted">{{ 'charts.noCredits' | translate }}</p>
      } @else if (curve(); as cv) {
        @if (tableCredit()) {
          <div class="scroll">
            <table class="grid">
              <thead><tr><th scope="col">{{ 'charts.month' | translate }}</th><th scope="col" class="right">{{ 'charts.balance' | translate }}</th></tr></thead>
              <tbody>
                @for (p of cv.points; track p.month) {
                  <tr><th scope="row">{{ monthLabel(monthIdx(p.month)) }}</th><td class="num">{{ p.balance | chf }}</td></tr>
                }
              </tbody>
            </table>
          </div>
        } @else {
          <app-line-chart [series]="creditSeries()" [vMarks]="creditMarks()" [area]="true" [yearsOnly]="true"
                          [label]="'charts.creditCurve' | translate" [labelOf]="monthLabel" />
          <p class="muted small">{{ 'charts.creditHelp' | translate: { payment: (cv.monthlyPayment | chf) } }}</p>
        }
      }
    </section>

    @if (openingOpen() && ledger()) {
      <app-opening-dialog [funds]="ledger()!.state.funds" [emergencySuggestion]="emergencyNow()"
                          (saved)="afterLedgerChange()" (closed)="openingOpen.set(false)" />
    }
    @if (entryOpen() && ledger()) {
      <app-entry-dialog [funds]="ledger()!.state.funds" (saved)="afterLedgerChange()" (closed)="entryOpen.set(false)" />
    }
  `,
  styles: `
    section { margin-bottom: 1rem; }
    .scroll { overflow-x: auto; }
    .bars { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: .5rem; }
    .bars li { display: grid; grid-template-columns: minmax(6rem, 11rem) 1fr auto; align-items: center; gap: .6rem; }
    .bars .name { overflow-wrap: anywhere; }
    .track { display: block; height: 16px; }
    .fill { display: block; height: 100%; min-width: 2px; background: var(--primary); border-radius: 0 4px 4px 0; }
    .value { white-space: nowrap; }
    .legend { list-style: none; margin: 0; padding: 0; display: flex; flex-wrap: wrap; gap: .4rem 1.1rem; }
    .sw { display: inline-block; width: .8rem; height: .8rem; border-radius: 50%; margin-right: .4rem; }
    .funds { list-style: none; margin: 0; padding: 0; display: grid; gap: .25rem .75rem; grid-template-columns: repeat(auto-fit, minmax(14rem, 1fr)); }
    .funds li { display: flex; justify-content: space-between; border-bottom: 1px solid var(--line); padding: .25rem 0; }
    .projected th, .projected td { color: var(--muted); }
    .neg { color: var(--danger); }
    .chip.warn { background: var(--warn-soft); color: var(--warn); margin-left: .4rem; }
    @container (max-width: 720px) { .bars li { grid-template-columns: 1fr auto; } .bars .track { grid-column: 1 / -1; grid-row: 2; } }
  `,
})
export class ChartsPage {
  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);

  protected readonly horizons = HORIZONS;
  protected readonly scenarios = signal<Scenario[]>([]);
  protected readonly selectedId = signal<number | null>(null);
  protected readonly horizon = signal<Horizon>('THIS_YEAR');
  protected readonly calc = signal<Calculation | null>(null);
  protected readonly chart = signal<SavingsChart | null>(null);
  protected readonly ledger = signal<LedgerView | null>(null);
  protected readonly credits = signal<CreditView[]>([]);
  protected readonly creditId = signal<number | null>(null);
  protected readonly curve = signal<CreditCurve | null>(null);
  protected readonly error = signal<string | null>(null);

  protected readonly tableCosts = signal(false);
  protected readonly tableSavings = signal(false);
  protected readonly tableCredit = signal(false);
  protected readonly openingOpen = signal(false);
  protected readonly entryOpen = signal(false);
  protected readonly showAll = signal(false);

  protected readonly monthIdx = monthIndex;
  protected readonly monthLabel = (x: number): string => {
    const m = Math.round(x);
    return MONTH_FORMAT.format(new Date(Math.floor(m / 12), m % 12, 1));
  };

  // ---- derived data ----

  protected readonly costRows = computed(() => {
    const r = this.calc()?.result;
    if (!r) { return []; }
    const rows = Object.entries(r.groupTotals).filter(([, v]) => v > 0).sort((a, b) => b[1] - a[1]);
    const max = rows.length ? rows[0][1] : 1;
    const total = rows.reduce((sum, [, v]) => sum + v, 0);
    return rows.map(([name, value]) => ({
      name, value, width: Math.max(1, (value / max) * 100),
      percent: total > 0 ? (Math.round((value / total) * 1000) / 10).toFixed(1) : '0.0',
    }));
  });

  private readonly today = new Date();

  protected readonly savingsSeries = computed<LineSeries[]>(() => {
    const c = this.chart();
    if (!c) { return []; }
    return c.funds.map((f, i) => {
      const hist = c.history.map((h) => ({ x: historyX(h.month, h.partial, this.today), y: h.balances[f] ?? 0 }));
      const proj = c.projection.map((p) => ({ x: monthIndex(p.month), y: p.balances[f] ?? 0 }));
      const parts = [];
      if (hist.length > 0) { parts.push({ points: hist, dashed: false }); }
      if (proj.length > 0) {
        // start the dashed part at today's balance, placed on the previous month-end so every month step is equally wide
        const start = hist.length > 0 ? [{ x: forecastStartX(this.today), y: hist[hist.length - 1].y }] : [];
        parts.push({ points: [...start, ...proj], dashed: true });
      }
      return { name: this.fundName(f), color: COLORS[i % COLORS.length], parts };
    });
  });

  protected readonly savingsRefs = computed<RefLine[]>(() => {
    const t = this.chart()?.emergencyTarget;
    return t && t > 0 ? [{ y: t, label: this.translate.instant('charts.emergencyTarget') }] : [];
  });

  protected readonly savingsMarks = computed<VMark[]>(() => {
    const c = this.chart();
    if (!c || c.history.length === 0) { return []; }
    const now = this.today.getFullYear() * 12 + this.today.getMonth();
    return [{ x: historyX(monthKey(now), true, this.today), label: this.translate.instant('charts.today') }];
  });

  protected readonly savingsRows = computed(() => {
    const c = this.chart();
    if (!c) { return []; }
    const rows = c.history.map((h) => ({ key: 'h' + h.month, label: this.monthLabel(monthIndex(h.month)), partial: h.partial, projected: false, balances: h.balances }));
    for (const p of c.projection) {
      rows.push({ key: 'p' + p.month, label: this.monthLabel(monthIndex(p.month)), partial: false, projected: true, balances: p.balances });
    }
    return rows;
  });

  protected readonly creditSeries = computed<LineSeries[]>(() => {
    const cv = this.curve();
    const name = this.credits().find((c) => c.credit.id === this.creditId())?.credit.name ?? '';
    return cv ? [{ name, color: 'var(--primary)', parts: [{ points: cv.points.map((p) => ({ x: monthIndex(p.month), y: p.balance })), dashed: false }] }] : [];
  });

  protected readonly creditMarks = computed<VMark[]>(() => {
    const cv = this.curve();
    return cv ? [{ x: monthIndex(cv.repaymentStart), label: this.translate.instant('charts.repaymentStart') }] : [];
  });

  protected readonly shownEntries = computed(() => {
    const all = this.ledger()?.entries ?? [];
    return this.showAll() ? all : all.slice(0, 15);
  });

  protected readonly emergencyNow = computed(() => this.calc()?.emergencyBalance ?? 0);

  constructor() {
    inject(TabContext).onStale(() => this.init());
    void this.init();
  }

  // ---- loading ----

  private async init(): Promise<void> {
    const list = await firstValueFrom(this.api.scenarios());
    this.scenarios.set(list);
    // loaded again: the picked budget stays, if it still exists
    this.selectedId.set((list.find((s) => s.id === this.selectedId()) ?? pickScenario(list))?.id ?? null);
    await this.loadAll();
  }

  private async loadAll(): Promise<void> {
    const id = this.selectedId();
    if (id === null) { return; }
    this.error.set(null);
    try {
      const [calc, credits] = await Promise.all([
        firstValueFrom(this.api.calculation(id)).catch((e) => { this.error.set(this.translate.instant('error.' + errorCode(e))); return null; }),
        firstValueFrom(this.api.credits()),
      ]);
      this.calc.set(calc);
      this.credits.set(credits);
      this.creditId.set(credits.some((c) => c.credit.id === this.creditId()) ? this.creditId() : (credits.find((c) => !c.finished) ?? credits[0])?.credit.id ?? null);
      await Promise.all([this.loadLedger(), this.loadChart(), this.loadCurve()]);
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    }
  }

  private async loadLedger(): Promise<void> {
    this.ledger.set(await firstValueFrom(this.api.ledger()));
  }

  private async loadChart(): Promise<void> {
    const id = this.selectedId();
    if (id === null) { return; }
    this.chart.set(await firstValueFrom(this.api.savingsChart(id, this.horizon())));
  }

  private async loadCurve(): Promise<void> {
    const id = this.creditId();
    this.curve.set(id === null ? null : await firstValueFrom(this.api.creditCurve(id)));
  }

  // ---- events ----

  protected async onScenario(value: string): Promise<void> {
    this.selectedId.set(+value);
    rememberScenario(+value);
    await this.loadAll();
  }

  protected async onHorizon(value: string): Promise<void> {
    this.horizon.set(value as Horizon);
    await this.loadChart();
  }

  protected async onCredit(value: string): Promise<void> {
    this.creditId.set(+value);
    await this.loadCurve();
  }

  protected async afterLedgerChange(): Promise<void> {
    this.openingOpen.set(false);
    this.entryOpen.set(false);
    await this.loadAll();
  }

  protected deletable(e: LedgerEntry): boolean {
    return e.kind === 'DEPOSIT' || e.kind === 'WITHDRAWAL' || e.kind === 'CORRECTION';
  }

  protected async removeEntry(e: LedgerEntry): Promise<void> {
    if (!confirm(this.translate.instant('ledger.confirmDelete'))) { return; }
    try {
      await firstValueFrom(this.api.deleteLedgerEntry(e.id));
      await this.loadAll();
    } catch (err) {
      this.error.set(this.translate.instant('error.' + errorCode(err)));
    }
  }

  protected fundName(name: string): string {
    return name === PILLAR_3A ? this.translate.instant('savings.pillar3a') : name;
  }
}
