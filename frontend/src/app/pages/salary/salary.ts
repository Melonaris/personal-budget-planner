import { Component, computed, inject, signal } from '@angular/core';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { ChfPipe } from '../../core/chf.pipe';
import { CalcResult, Deduction, EmployerView, SalaryChange, SalaryChangeView, Scenario } from '../../core/models';
import { pickScenario, rememberScenario } from '../../core/selected-scenario';
import { TaskService, taskParams } from '../../core/tasks';
import { Segmented, SegmentedOption } from '../../ui/segmented';
import { ChangeDialog } from './change-dialog';
import { DeductionDialog } from './deduction-dialog';
import { EmployerDialog } from './employer-dialog';
import { HistoryRange, chartEntries, grossOn, lastBirthday, pageOf } from './salary-history';
import { stepChart } from './salary-chart';

interface Metric { key: string; get: (r: CalcResult) => number; sign?: -1 | 1; strong?: boolean }

const W = 600;
const H = 220;
const DEDUCTION_TASK = 'DEDUCTION_CHECK';

function localToday(): string {
  const d = new Date();
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

/**
 * "Lohn": the employers with their start salary, pay model, salary history (raises and cuts) and deductions,
 * and a what-if calculator (which changes nothing).
 */
@Component({
  selector: 'app-salary',
  imports: [TranslatePipe, ChfPipe, ChangeDialog, EmployerDialog, DeductionDialog, Segmented],
  template: `
    <h1>{{ 'salary.title' | translate }}</h1>

    <div class="row picker">
      @if (employers().length > 0) {
        <label class="grow">
          <span class="hidden-visually">{{ 'salary.employer' | translate }}</span>
          <select (change)="selectEmployer($any($event.target).value)">
            @for (e of employers(); track e.employer.id) {
              <option [value]="e.employer.id" [selected]="e.employer.id === employerId()">{{ e.employer.name }}</option>
            }
          </select>
        </label>
      } @else { <span class="grow"></span> }
      <button type="button" class="secondary" (click)="employerDialog.set({ employer: null })">{{ 'employer.add' | translate }}</button>
    </div>

    @if (deductionTask(); as t) {
      <div class="banner warn task" role="status">
        <div class="grow">
          <strong>{{ 'tasks.' + t.kind + '.title' | translate: params(t) }}</strong><br />
          <span class="small">{{ 'tasks.' + t.kind + '.text' | translate: params(t) }}</span>
        </div>
        <button type="button" class="secondary" (click)="deductionDialog.set(true)" [disabled]="!deductionNow()">{{ 'deduction.change' | translate }}</button>
        <button type="button" (click)="tasks.setDone(t, true)">{{ 'tasks.markDone' | translate }}</button>
      </div>
    }

    @if (current(); as cur) {
      <section class="card stack">
        <div class="row">
          <div class="grow">
            <h2>{{ cur.employer.name }}</h2>
            <p class="muted small">{{ 'salary.period' | translate: { from: dateText(cur.employer.startDate), to: cur.employer.endDate ? dateText(cur.employer.endDate) : ('salary.untilToday' | translate) } }}</p>
            <p class="muted small">{{ modelText(cur) }}</p>
          </div>
          <div class="right">
            <div class="muted small">{{ 'salary.current' | translate }}</div>
            <div class="big num">{{ grossNow() ?? 0 | chf }}</div>
          </div>
        </div>
        <div class="row">
          <button type="button" class="secondary" (click)="employerDialog.set({ employer: cur })">{{ 'employer.edit' | translate }}</button>
          <span class="grow"></span>
          <button type="button" class="danger" (click)="deleteEmployer(cur)">{{ 'salary.deleteEmployer' | translate }}</button>
        </div>
      </section>

      <section class="card stack" aria-labelledby="hist-h">
        <div class="row">
          <h2 id="hist-h" class="grow">{{ 'salary.history' | translate }}</h2>
          <button type="button" class="secondary" (click)="dialog.set({ change: null })">{{ 'salary.new' | translate }}</button>
          <app-segmented [options]="viewOptions" [label]="'salary.viewLabel' | translate" [(value)]="mode" />
        </div>

        @if (mode() === 'graph') {
          <app-segmented [options]="rangeOptions" [label]="'salary.rangeLabel' | translate" [(value)]="range" />
          @if (chart(); as c) {
            <svg [attr.viewBox]="'0 0 ' + W + ' ' + H" class="chart" role="img" [attr.aria-label]="chartLabel()">
              <line x1="24" [attr.x2]="W - 24" [attr.y1]="H - 24" [attr.y2]="H - 24" class="axis" />
              <path [attr.d]="c.path" class="line" />
              @for (p of c.points; track p.date + p.gross) {
                @if (!p.synthetic) {
                  <circle [attr.cx]="p.x" [attr.cy]="p.y" r="5" class="dot"><title>{{ dateText(p.date) }}: {{ p.gross | chf }}</title></circle>
                }
              }
              <text x="24" y="18" class="label">{{ c.max | chf }}</text>
              <text x="24" [attr.y]="H - 4" class="label">{{ c.min | chf }}</text>
            </svg>
          }
        } @else {
          <div class="scroll">
            <table class="grid">
              <thead>
                <tr>
                  <th scope="col">{{ 'salary.date' | translate }}</th>
                  <th scope="col">{{ 'salary.kind' | translate }}</th>
                  <th scope="col">{{ 'salary.change' | translate }}</th>
                  <th scope="col">{{ 'salary.grossShort' | translate }}</th>
                </tr>
              </thead>
              <tbody>
                @for (v of paged().items; track v.change.employerId + '/' + v.change.id) {
                  <tr>
                    <td><button type="button" class="link" (click)="edit(v, cur)" [attr.aria-label]="('salary.edit' | translate) + ' ' + dateText(v.change.effectiveOn)">{{ dateText(v.change.effectiveOn) }}</button></td>
                    <td>
                      {{ kindKey(v) | translate }}
                      @if (v.change.position) { <div class="muted small">{{ v.change.position }}</div> }
                    </td>
                    <td [class.pos]="(v.changeChf ?? 0) > 0" [class.neg]="(v.changeChf ?? 0) < 0">
                      @if (v.changeChf !== null && v.changePercent !== null) {
                        {{ signed(v.changeChf) || '0.00' }} ({{ signed(v.changePercent) || '0.00' }} %)
                      } @else { – }
                    </td>
                    <td>{{ v.change.grossMonthly | chf }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
          <div class="row pager">
            <span class="muted small grow">{{ 'salary.showing' | translate: { from: shownFrom(), to: shownTo(), total: empViews().length } }}</span>
            <button type="button" class="secondary icon-btn" (click)="page.set(paged().page - 1)" [disabled]="paged().page === 0" [attr.aria-label]="'salary.newer' | translate">‹</button>
            <span class="small">{{ 'salary.pageOf' | translate: { page: paged().page + 1, pages: paged().pages } }}</span>
            <button type="button" class="secondary icon-btn" (click)="page.set(paged().page + 1)" [disabled]="paged().page >= paged().pages - 1" [attr.aria-label]="'salary.older' | translate">›</button>
          </div>
        }
      </section>

      <section class="card stack" aria-labelledby="ded-h">
        <div class="row">
          <h2 id="ded-h">{{ 'deduction.title' | translate }}</h2>
          @if (deductionNow(); as d) { <span class="chip">{{ 'deduction.validSince' | translate: { date: dateText(d.validFrom) } }}</span> }
          <span class="grow"></span>
          <button type="button" class="secondary" (click)="deductionDialog.set(true)" [disabled]="!deductionNow()">{{ 'deduction.change' | translate }}</button>
        </div>
        @if (deductionNow(); as d) {
          <dl class="values">
            <div><dt>{{ 'deduction.ahv' | translate }}</dt><dd>{{ percent(d.ahvRate) }}</dd></div>
            <div><dt>{{ 'deduction.alv' | translate }}</dt><dd>{{ percent(d.alvRate) }}</dd></div>
            <div><dt>{{ 'deduction.nbu' | translate }}</dt><dd>{{ percent(d.nbuRate) }}</dd></div>
            <div><dt>{{ 'deduction.pk' | translate }}</dt><dd>{{ d.pkMonthly | chf }}</dd></div>
          </dl>
        }
        @if (olderDeductions().length > 0) {
          <details>
            <summary>{{ 'deduction.earlier' | translate: { count: olderDeductions().length } }}</summary>
            <ul class="plain">
              @for (d of olderDeductions(); track d.id) {
                <li class="row">
                  <span class="grow">{{ 'deduction.validSince' | translate: { date: dateText(d.validFrom) } }}:
                    {{ 'deduction.summary' | translate: { ahv: percent(d.ahvRate), alv: percent(d.alvRate), nbu: percent(d.nbuRate), pk: (d.pkMonthly | chf) } }}</span>
                  <button type="button" class="link" (click)="deleteDeduction(cur, d)">{{ 'common.delete' | translate }}</button>
                </li>
              }
            </ul>
          </details>
        }
      </section>
    } @else if (!loading()) {
      <section class="card stack">
        <p class="banner warn">{{ 'salary.noEmployer' | translate }}</p>
      </section>
    }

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

      @if (calcNow() && whatIf()) {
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
                  <td>{{ value(m, calcNow()!) | chf }}</td>
                  <td>{{ value(m, whatIf()!) | chf }}</td>
                  <td [class.pos]="delta(m) > 0" [class.neg]="delta(m) < 0">{{ signed(delta(m)) }}</td>
                </tr>
              }
              <tr>
                <th scope="row">{{ 'compare.savingsShare' | translate }}</th>
                <td>{{ percentText(calcNow()!) }}</td>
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
      <app-change-dialog [change]="d.change" [employers]="employerList()" [employerId]="employerId()" (saved)="afterChange()" (closed)="dialog.set(null)" />
    }
    @if (employerDialog(); as d) {
      <app-employer-dialog [employer]="d.employer" (saved)="afterEmployer($event)" (closed)="employerDialog.set(null)" />
    }
    @if (deductionDialog() && current() && deductionNow()) {
      <app-deduction-dialog [employerId]="current()!.employer.id" [current]="deductionNow()!" [suggestedDate]="suggestedDate()"
                            (saved)="afterDeduction()" (closed)="deductionDialog.set(false)" />
    }
  `,
  styles: `
    section { margin-bottom: 1rem; }
    .picker { margin-bottom: 1rem; }
    .picker select { font-weight: 600; font-size: 1.05rem; }
    .task { display: flex; align-items: center; gap: .75rem; flex-wrap: wrap; margin-bottom: 1rem; }
    .big { font-size: 1.5rem; font-weight: 700; }
    .scroll { overflow-x: auto; }
    .chart { width: 100%; height: auto; max-height: 260px; }
    .axis { stroke: var(--line); stroke-width: 1; }
    .line { fill: none; stroke: var(--primary); stroke-width: 2.5; }
    .dot { fill: var(--primary); stroke: #fff; stroke-width: 2; }
    .label { fill: var(--muted); font-size: 18px; }
    .strong th, .strong td { font-weight: 700; }
    .pos { color: var(--ok); } .neg { color: var(--danger); }
    .pager { justify-content: flex-end; }
    .icon-btn { min-width: var(--tap); padding: 0; font-size: 1.3rem; }
    .values { display: grid; grid-template-columns: repeat(auto-fit, minmax(120px, 1fr)); gap: .75rem; margin: 0; }
    .values dt { color: var(--muted); font-size: .85rem; }
    .values dd { margin: 0; font-weight: 600; font-variant-numeric: tabular-nums; }
    .plain { list-style: none; padding: 0; margin: .5rem 0 0; }
    .plain li { padding: .35rem 0; border-bottom: 1px solid var(--line); }
  `,
})
export class SalaryPage {
  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly tasks = inject(TaskService);
  protected readonly params = taskParams;

  protected readonly W = W;
  protected readonly H = H;
  protected readonly today = localToday();
  protected readonly loading = signal(true);
  protected readonly employers = signal<EmployerView[]>([]);
  protected readonly employerId = signal<number | null>(null);
  protected readonly views = signal<SalaryChangeView[]>([]);
  protected readonly birthday = signal<string | null>(null);
  protected readonly mode = signal('list');
  protected readonly range = signal('all');
  protected readonly page = signal(0);
  protected readonly dialog = signal<{ change: SalaryChange | null } | null>(null);
  protected readonly employerDialog = signal<{ employer: EmployerView | null } | null>(null);
  protected readonly deductionDialog = signal(false);

  protected readonly scenarios = signal<Scenario[]>([]);
  protected readonly selectedId = signal<number | null>(null);
  protected readonly whatIfGross = signal<number | null>(null);
  protected readonly calcNow = signal<CalcResult | null>(null);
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

  protected readonly current = computed(() => this.employers().find((e) => e.employer.id === this.employerId()) ?? null);
  protected readonly employerList = computed(() => this.employers().map((e) => e.employer));

  /** The history of the chosen employer, oldest first (the start salary is the first entry). */
  protected readonly empViews = computed(() => this.views().filter((v) => v.change.employerId === this.employerId()));
  private readonly points = computed(() => this.empViews().map((v) => ({ date: v.change.effectiveOn, gross: v.change.grossMonthly })));
  protected readonly grossNow = computed(() => grossOn(this.points(), this.today));
  protected readonly paged = computed(() => pageOf([...this.empViews()].reverse(), this.page()));
  protected readonly shownFrom = computed(() => (this.empViews().length === 0 ? 0 : this.paged().page * 10 + 1));
  protected readonly shownTo = computed(() => this.paged().page * 10 + this.paged().items.length);
  protected readonly chart = computed(() => stepChart(chartEntries(this.points(), this.range() as HistoryRange, this.today), W, H));

  /** The version of the deductions valid today (the oldest one if all start later) and the other versions. */
  protected readonly deductionNow = computed<Deduction | null>(() => {
    const versions = this.current()?.deductions ?? [];
    return versions.find((d) => d.validFrom <= this.today) ?? versions[versions.length - 1] ?? null;
  });
  protected readonly olderDeductions = computed(() => (this.current()?.deductions ?? []).filter((d) => d.id !== this.deductionNow()?.id));

  protected readonly deductionTask = computed(() => this.tasks.overview().open.find((t) => t.kind === DEDUCTION_TASK) ?? null);
  protected readonly suggestedDate = computed(() => lastBirthday(this.birthday(), this.today));

  protected readonly viewOptions: SegmentedOption[] = [
    { value: 'list', labelKey: 'salary.listView' },
    { value: 'graph', labelKey: 'salary.graphView' },
  ];
  protected readonly rangeOptions: SegmentedOption[] = [
    { value: '1', labelKey: 'salary.range1' },
    { value: '5', labelKey: 'salary.range5' },
    { value: 'all', labelKey: 'salary.rangeAll' },
  ];

  constructor() {
    void this.tasks.refresh();
    void this.init();
  }

  private async init(): Promise<void> {
    const [list, personal] = await Promise.all([
      firstValueFrom(this.api.scenarios()),
      firstValueFrom(this.api.personalSettings()),
    ]);
    this.scenarios.set(list);
    this.selectedId.set(pickScenario(list)?.id ?? null);
    this.birthday.set(personal.birthday ?? null);
    await this.loadEmployers();
    this.loading.set(false);
  }

  /** Loads employers and the history; keeps the chosen employer if it still exists. */
  private async loadEmployers(select?: number): Promise<void> {
    const [employers, views] = await Promise.all([
      firstValueFrom(this.api.employers()),
      firstValueFrom(this.api.salaryChanges()),
    ]);
    this.employers.set(employers);
    this.views.set(views);
    const wanted = select ?? this.employerId();
    this.employerId.set(employers.find((e) => e.employer.id === wanted)?.employer.id ?? employers[0]?.employer.id ?? null);
  }

  protected selectEmployer(value: string): void {
    this.employerId.set(Number(value));
    this.page.set(0);
  }

  protected async afterChange(): Promise<void> {
    this.dialog.set(null);
    await this.loadEmployers();
  }

  protected async afterEmployer(id: number): Promise<void> {
    this.employerDialog.set(null);
    this.page.set(0);
    await this.loadEmployers(id);
  }

  protected async afterDeduction(): Promise<void> {
    this.deductionDialog.set(false);
    await this.loadEmployers();
  }

  protected async deleteEmployer(e: EmployerView): Promise<void> {
    if (!confirm(this.translate.instant('salary.confirmDeleteEmployer', { name: e.employer.name }))) { return; }
    await firstValueFrom(this.api.deleteEmployer(e.employer.id));
    this.employerId.set(null);
    await this.loadEmployers();
  }

  protected async deleteDeduction(e: EmployerView, d: Deduction): Promise<void> {
    if (!confirm(this.translate.instant('deduction.confirmDelete', { date: this.dateText(d.validFrom) }))) { return; }
    await firstValueFrom(this.api.deleteDeduction(e.employer.id, d.id));
    await this.loadEmployers();
  }

  /** The start salary is edited with the employer, every other entry in its own dialog. */
  protected edit(v: SalaryChangeView, e: EmployerView): void {
    if (v.start) {
      this.employerDialog.set({ employer: e });
    } else {
      this.dialog.set({ change: v.change });
    }
  }

  protected kindKey(v: SalaryChangeView): string {
    if (v.start) { return 'salary.kindStart'; }
    if (v.change.changeType) { return 'salary.types.' + v.change.changeType; }
    return (v.changeChf ?? 0) < 0 ? 'salary.kindCut' : 'salary.kindRaise';
  }

  /** "13. Monatslohn in Jun, Dez (je 1/2 Monatslohn) · 12 Zahlungen pro Jahr" and the other forms. */
  protected modelText(e: EmployerView): string {
    const x = e.employer;
    if (!x.hasThirteenthSalary) { return this.translate.instant('employer.modelNo', { count: x.paymentsPerYear }); }
    if (x.thirteenthMonths.length === 0) { return this.translate.instant('employer.modelAll', { count: x.paymentsPerYear }); }
    const months = x.thirteenthMonths.map((m) => this.translate.instant('employer.month.' + m)).join(', ');
    if (x.thirteenthMonths.length === 1) { return this.translate.instant('employer.modelOneMonth', { months, count: x.paymentsPerYear }); }
    return this.translate.instant('employer.modelMonths', { months, n: x.thirteenthMonths.length, count: x.paymentsPerYear });
  }

  protected percent(rate: number): string {
    return new Intl.NumberFormat('de-CH', { maximumFractionDigits: 4 }).format(rate * 100) + ' %';
  }

  protected onSelect(value: string): void {
    this.selectedId.set(Number(value));
    rememberScenario(Number(value));
    this.calcNow.set(null);
    this.whatIf.set(null);
  }

  protected async compute(): Promise<void> {
    const id = this.selectedId();
    const gross = this.whatIfGross();
    if (id === null || !gross || gross <= 0) { return; }
    this.whatIfError.set(null);
    try {
      const [now, later] = await Promise.all([
        firstValueFrom(this.api.calculation(id)),
        firstValueFrom(this.api.whatIf(id, gross)),
      ]);
      this.calcNow.set(now.result);
      this.whatIf.set(later.result);
    } catch (e) {
      this.calcNow.set(null);
      this.whatIf.set(null);
      this.whatIfError.set(errorCode(e));
    }
  }

  protected value(m: Metric, r: CalcResult): number {
    return m.get(r) * (m.sign ?? 1);
  }

  protected delta(m: Metric): number {
    const a = this.calcNow();
    const b = this.whatIf();
    return a && b ? this.value(m, b) - this.value(m, a) : 0;
  }

  protected percentText(r: CalcResult): string {
    return r.surplusPercent === null ? '–' : r.surplusPercent + ' %';
  }

  protected chartLabel(): string {
    const v = this.empViews();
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
