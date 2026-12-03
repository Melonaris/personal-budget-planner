import { Component, computed, inject, signal } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { ChfPipe } from '../../core/chf.pipe';
import { CalcResult, Employer, SalaryChange, SalaryChangeView, Scenario } from '../../core/models';
import { pickScenario, rememberScenario } from '../../core/selected-scenario';
import { ChangeDialog } from './change-dialog';
import { stepChart } from './salary-chart';

interface Metric { key: string; get: (r: CalcResult) => number; sign?: -1 | 1; strong?: boolean }

const W = 600;
const H = 220;

/** Salary-change log and a what-if calculator. Neither one changes the budget. */
@Component({
  selector: 'app-salary',
  imports: [TranslatePipe, ChfPipe, ChangeDialog],
  template: `
    <h1>{{ 'salary.title' | translate }}</h1>
    <p class="banner ok small">{{ 'salary.separate' | translate }}</p>

    <section class="card stack">
      <div class="row">
        <h2 class="grow">{{ 'salary.history' | translate }}</h2>
        <button type="button" (click)="dialog.set({ change: null })">{{ 'salary.new' | translate }}</button>
      </div>

      @if (chart(); as c) {
        <svg [attr.viewBox]="'0 0 ' + W + ' ' + H" class="chart" role="img" [attr.aria-label]="chartLabel()">
          <line x1="24" [attr.x2]="W - 24" [attr.y1]="H - 24" [attr.y2]="H - 24" class="axis" />
          <path [attr.d]="c.path" class="line" />
          @for (p of c.points; track p.date + p.gross) {
            <circle [attr.cx]="p.x" [attr.cy]="p.y" r="5" class="dot"><title>{{ p.date }}: {{ p.gross | chf }}</title></circle>
          }
          <text x="24" y="18" class="label">{{ c.max | chf }}</text>
          <text x="24" [attr.y]="H - 4" class="label">{{ c.min | chf }}</text>
        </svg>
      }

      @if (views().length === 0 && !loading()) {
        <p class="muted">{{ 'salary.none' | translate }}</p>
      } @else {
        <div class="scroll">
          <table class="grid">
            <thead>
              <tr>
                <th scope="col">{{ 'salary.date' | translate }}</th>
                @if (employers().length > 1) { <th scope="col">{{ 'salary.employer' | translate }}</th> }
                <th scope="col">{{ 'salary.grossShort' | translate }}</th>
                <th scope="col">{{ 'salary.change' | translate }}</th>
              </tr>
            </thead>
            <tbody>
              @for (v of newestFirst(); track v.change.id) {
                <tr>
                  <td><button type="button" class="link" (click)="dialog.set({ change: v.change })" [attr.aria-label]="('salary.edit' | translate) + ' ' + dateText(v.change.effectiveOn)">{{ dateText(v.change.effectiveOn) }}</button></td>
                  @if (employers().length > 1) { <td>{{ employerName(v.change.employerId) }}</td> }
                  <td>{{ v.change.grossMonthly | chf }}</td>
                  <td [class.pos]="(v.changeChf ?? 0) > 0" [class.neg]="(v.changeChf ?? 0) < 0">
                    @if (v.changeChf !== null && v.changePercent !== null) {
                      {{ signed(v.changeChf) || '0.00' }} ({{ signed(v.changePercent) || '0.00' }} %)
                    } @else { – }
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
    </section>

    <section class="card stack">
      <h2>{{ 'salary.whatIf' | translate }}</h2>
      <p class="muted small">{{ 'salary.whatIfHelp' | translate }}</p>
      <div class="form-grid">
        <label>
          {{ 'scenario.select' | translate }}
          <select (change)="onSelect($any($event.target).value)">
            @for (s of scenarios(); track s.id) { <option [value]="s.id" [selected]="s.id === selectedId()">{{ s.name }}</option> }
          </select>
        </label>
        @if (jobs().length > 1) {
          <label>
            {{ 'salary.whatIfJob' | translate }}
            <select (change)="whatIfJob.set(+$any($event.target).value)">
              @for (id of jobs(); track id) { <option [value]="id" [selected]="id === whatIfJob()">{{ employerName(id) }}</option> }
            </select>
          </label>
        }
        <label>
          {{ 'salary.whatIfGross' | translate }}
          <input type="number" inputmode="decimal" min="0" step="50" [value]="whatIfGross() ?? ''"
                 (input)="whatIfGross.set($any($event.target).value === '' ? null : +$any($event.target).value)"
                 (keydown.enter)="compute()" />
        </label>
      </div>
      <div class="row">
        <button type="button" (click)="compute()" [disabled]="!whatIfGross() || selectedId() === null">{{ 'salary.compute' | translate }}</button>
      </div>
      @if (whatIfError()) { <div class="banner warn" role="alert">{{ 'error.' + whatIfError() | translate }}</div> }

      @if (current() && whatIf()) {
        <div class="scroll">
          <table class="grid">
            <thead>
              <tr>
                <th scope="col">{{ 'compare.metric' | translate }}</th>
                <th scope="col">{{ 'salary.today' | translate }}</th>
                <th scope="col">{{ 'salary.withNew' | translate }}</th>
                <th scope="col">{{ 'compare.difference' | translate }}</th>
              </tr>
            </thead>
            <tbody>
              @for (m of metrics; track m.key) {
                <tr [class.strong]="m.strong">
                  <th scope="row">{{ 'compare.' + m.key | translate }}</th>
                  <td>{{ value(m, current()!) | chf }}</td>
                  <td>{{ value(m, whatIf()!) | chf }}</td>
                  <td [class.pos]="delta(m) > 0" [class.neg]="delta(m) < 0">{{ signed(delta(m)) }}</td>
                </tr>
              }
              <tr>
                <th scope="row">{{ 'compare.savingsShare' | translate }}</th>
                <td>{{ percentText(current()!) }}</td>
                <td>{{ percentText(whatIf()!) }}</td>
                <td></td>
              </tr>
            </tbody>
          </table>
        </div>
        <p class="muted small">{{ 'salary.notSaved' | translate }}</p>
      }
    </section>

    @if (dialog(); as d) {
      <app-change-dialog [change]="d.change" [employers]="employers()" (saved)="afterSave()" (closed)="dialog.set(null)" />
    }
  `,
  styles: `
    section { margin-bottom: 1rem; }
    .scroll { overflow-x: auto; }
    .chart { width: 100%; height: auto; max-height: 260px; }
    .axis { stroke: var(--line); stroke-width: 1; }
    .line { fill: none; stroke: var(--primary); stroke-width: 2.5; }
    .dot { fill: var(--primary); stroke: #fff; stroke-width: 2; }
    .label { fill: var(--muted); font-size: 18px; }
    .strong th, .strong td { font-weight: 700; }
    .pos { color: var(--ok); } .neg { color: var(--danger); }
  `,
})
export class SalaryPage {
  private readonly api = inject(ApiService);

  protected readonly W = W;
  protected readonly H = H;
  protected readonly loading = signal(true);
  protected readonly views = signal<SalaryChangeView[]>([]);
  protected readonly employers = signal<Employer[]>([]);
  protected readonly dialog = signal<{ change: SalaryChange | null } | null>(null);

  protected readonly scenarios = signal<Scenario[]>([]);
  protected readonly selectedId = signal<number | null>(null);
  protected readonly whatIfGross = signal<number | null>(null);
  /** employers of all jobs of the selected scenario (main job first) and the one the what-if changes */
  protected readonly jobs = signal<number[]>([]);
  protected readonly whatIfJob = signal<number | null>(null);
  protected readonly current = signal<CalcResult | null>(null);
  protected readonly whatIf = signal<CalcResult | null>(null);
  protected readonly whatIfError = signal<string | null>(null);

  protected readonly metrics: Metric[] = [
    { key: 'gross', get: (r) => r.grossMonthly },
    { key: 'net', get: (r) => r.net },
    { key: 'tax', get: (r) => r.taxMonthly, sign: -1 },
    { key: 'disposable', get: (r) => r.disposable, strong: true },
    { key: 'costs', get: (r) => r.costsTotal, sign: -1 },
    { key: 'surplus', get: (r) => r.surplus, strong: true },
  ];

  protected readonly newestFirst = computed(() => [...this.views()].reverse());
  protected readonly chart = computed(() =>
    stepChart(this.views().map((v) => ({ date: v.change.effectiveOn, gross: v.change.grossMonthly })), W, H));

  constructor() {
    void this.init();
  }

  private async init(): Promise<void> {
    const [list, employers] = await Promise.all([
      firstValueFrom(this.api.scenarios()),
      firstValueFrom(this.api.employers()),
    ]);
    this.scenarios.set(list);
    this.employers.set(employers.map((e) => e.employer));
    this.selectedId.set(pickScenario(list)?.id ?? null);
    await Promise.all([this.loadLog(), this.loadJobs()]);
  }

  private async loadLog(): Promise<void> {
    this.loading.set(true);
    this.views.set(await firstValueFrom(this.api.salaryChanges()));
    this.loading.set(false);
  }

  protected async afterSave(): Promise<void> {
    this.dialog.set(null);
    await this.loadLog();
  }

  private async loadJobs(): Promise<void> {
    const id = this.selectedId();
    if (id === null) { return; }
    const d = await firstValueFrom(this.api.scenario(id));
    const ids = [d.scenario.employerId, ...d.extraEmployerIds].filter((e): e is number => e !== null);
    this.jobs.set(ids);
    this.whatIfJob.set(ids[0] ?? null);
  }

  protected async onSelect(value: string): Promise<void> {
    this.selectedId.set(Number(value));
    rememberScenario(Number(value));
    this.current.set(null);
    this.whatIf.set(null);
    await this.loadJobs();
  }

  protected async compute(): Promise<void> {
    const id = this.selectedId();
    const gross = this.whatIfGross();
    if (id === null || !gross || gross <= 0) { return; }
    this.whatIfError.set(null);
    try {
      const [now, later] = await Promise.all([
        firstValueFrom(this.api.calculation(id)),
        firstValueFrom(this.api.whatIf(id, gross, this.jobs().length > 1 ? this.whatIfJob() : null)),
      ]);
      this.current.set(now.result);
      this.whatIf.set(later.result);
    } catch (e) {
      this.current.set(null);
      this.whatIf.set(null);
      this.whatIfError.set(errorCode(e));
    }
  }

  protected value(m: Metric, r: CalcResult): number {
    return m.get(r) * (m.sign ?? 1);
  }

  protected delta(m: Metric): number {
    const a = this.current();
    const b = this.whatIf();
    return a && b ? this.value(m, b) - this.value(m, a) : 0;
  }

  protected percentText(r: CalcResult): string {
    return r.surplusPercent === null ? '–' : r.surplusPercent + ' %';
  }

  protected employerName(id: number | null): string {
    return this.employers().find((e) => e.id === id)?.name ?? '–';
  }

  protected chartLabel(): string {
    const v = this.views();
    return v.length === 0 ? '' : v.map((x) => `${x.change.effectiveOn}: ${x.change.grossMonthly}`).join(', ');
  }

  protected dateText(iso: string): string {
    return iso.split('-').reverse().join('.');
  }

  /** +1'250.00 / −300.00; zero stays empty so the table is easy to scan. */
  protected signed(n: number): string {
    if (Math.abs(n) < 0.005) { return ''; }
    return (n > 0 ? '+' : '−') + new Intl.NumberFormat('de-CH', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(Math.abs(n));
  }
}
