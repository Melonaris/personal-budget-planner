import { Component, ElementRef, HostListener, computed, effect, inject, signal } from '@angular/core';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { ChfPipe } from '../../core/chf.pipe';
import { Deduction, EmployerView, SalaryChange, SalaryChangeView } from '../../core/models';
import { TabContext } from '../../core/tab-context';
import { TaskService, taskParams } from '../../core/tasks';
import { Segmented, SegmentedOption } from '../../ui/segmented';
import { ChangeDialog } from './change-dialog';
import { DeductionDialog } from './deduction-dialog';
import { EmployerDialog } from './employer-dialog';
import { HistoryRange, chartEntries, grossOn, lastBirthday, pageOf } from './salary-history';
import { stepChart } from './salary-chart';

const W = 600;
const H = 220;
const DEDUCTION_TASK = 'DEDUCTION_CHECK';

function localToday(): string {
  const d = new Date();
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

/**
 * "Lohn": the employers with their start salary, pay model, salary history (raises and cuts) and deductions.
 */
@Component({
  selector: 'app-salary',
  imports: [TranslatePipe, ChfPipe, ChangeDialog, EmployerDialog, DeductionDialog, Segmented],
  template: `
    <div class="row title">
      <h1 class="grow">{{ 'salary.title' | translate }}</h1>
      <button type="button" class="secondary" (click)="employerDialog.set({ employer: null })">{{ 'employer.add' | translate }}</button>
    </div>

    @if (employers().length > 0) {
      <label class="picker">
        <span class="hidden-visually">{{ 'salary.employer' | translate }}</span>
        <select (change)="selectEmployer($any($event.target).value)">
          @for (e of employers(); track e.employer.id) {
            <option [value]="e.employer.id" [selected]="e.employer.id === employerId()">{{ e.employer.name }}</option>
          }
        </select>
      </label>
    }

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
        <div class="row head">
          <h2 class="grow">{{ cur.employer.name }}</h2>
          <div class="actions">
            <button type="button" class="icon" aria-haspopup="menu" [attr.aria-expanded]="menuOpen()"
                    [attr.aria-label]="'salary.employerActions' | translate" [title]="'salary.employerActions' | translate"
                    (click)="menuOpen.set(!menuOpen())">⋯</button>
            @if (menuOpen()) {
              <div class="menu" role="menu">
                <button type="button" role="menuitem" (click)="menuOpen.set(false); employerDialog.set({ employer: cur })">{{ 'common.edit' | translate }}</button>
                <button type="button" role="menuitem" class="delete" (click)="menuOpen.set(false); deleteEmployer(cur)">{{ 'common.delete' | translate }}</button>
              </div>
            }
          </div>
        </div>
        <div class="row details">
          <div class="grow">
            <p class="muted small">{{ 'salary.period' | translate: { from: dateText(cur.employer.startDate), to: cur.employer.endDate ? dateText(cur.employer.endDate) : ('salary.untilToday' | translate) } }}</p>
            <p class="muted small">{{ modelText(cur) }}</p>
          </div>
          <div class="right">
            <div class="muted small">{{ 'salary.current' | translate }}</div>
            <div class="big num">{{ grossNow() ?? 0 | chf }}</div>
          </div>
        </div>
      </section>

      <section class="card stack" [attr.aria-labelledby]="tab.uid('hist-h')">
        <div class="row">
          <h2 [id]="tab.uid('hist-h')" class="grow">{{ 'salary.history' | translate }}</h2>
          <button type="button" class="secondary icon-btn" (click)="dialog.set({ change: null })"
                  [attr.aria-label]="'salary.new' | translate" [title]="'salary.new' | translate"><svg class="plus" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5v14M5 12h14" /></svg></button>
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
                  <th scope="col">{{ 'salary.pensum' | translate }}</th>
                  <th scope="col">{{ 'salary.grossShort' | translate }}</th>
                </tr>
              </thead>
              <tbody>
                @for (v of paged().items; track v.change.employerId + '/' + v.change.id) {
                  <tr>
                    <td>{{ dateText(v.change.effectiveOn) }}</td>
                    <td>
                      {{ kindKey(v) | translate }}
                      @if (v.change.position) { <div class="muted small">{{ v.change.position }}</div> }
                    </td>
                    <td [class.pos]="(v.changeChf ?? 0) > 0" [class.neg]="(v.changeChf ?? 0) < 0">
                      @if (v.changeChf !== null && v.changePercent !== null) {
                        {{ signed(v.changeChf) || '0.00' }} ({{ signed(v.changePercent) || '0.00' }} %)
                      } @else { – }
                    </td>
                    <td>{{ v.employmentPercent }} %</td>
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

      <section class="card stack" [attr.aria-labelledby]="tab.uid('ded-h')">
        <div class="row">
          <h2 [id]="tab.uid('ded-h')">{{ 'deduction.title' | translate }}</h2>
          @if (deductionNow(); as d) { <span class="chip">{{ 'deduction.validSince' | translate: { date: dateText(d.validFrom) } }}</span> }
          <span class="grow"></span>
          <button type="button" class="secondary icon-btn" (click)="deductionDialog.set(true)" [disabled]="!deductionNow()"
                  [attr.aria-label]="'deduction.change' | translate" [title]="'deduction.change' | translate"><svg class="plus" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5v14M5 12h14" /></svg></button>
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

    @if (dialog(); as d) {
      <app-change-dialog [change]="d.change" [employers]="employerList()" [employerId]="employerId()" [history]="views()" (saved)="afterChange()" (closed)="dialog.set(null)" />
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
    .title { margin-bottom: .75rem; }
    .title h1 { margin: 0; }
    .picker { display: block; margin-bottom: 1rem; }
    .picker select { font-weight: 600; font-size: 1.05rem; }
    .task { display: flex; align-items: center; gap: .75rem; flex-wrap: wrap; margin-bottom: 1rem; }
    .big { font-size: 1.5rem; font-weight: 700; }
    .head h2 { margin: 0; overflow-wrap: anywhere; }
    .head { flex-wrap: nowrap; }
    /* the menu button is taller than the title: it must not push the employment period away from the name */
    .actions { position: relative; margin: -.5rem 0; }
    .head + .details { margin-top: -.5rem; }
    .details p { margin: 0; }
    .details p + p { margin-top: .25rem; }
    .menu { position: absolute; top: 100%; right: 0; z-index: 5; min-width: 220px; display: flex; flex-direction: column; padding: .3rem; background: var(--card); border: 1px solid var(--line); border-radius: 10px; box-shadow: 0 8px 24px rgba(20, 30, 45, .15); }
    .menu button { justify-content: flex-start; background: none; border: none; color: var(--text); font-weight: 500; white-space: nowrap; }
    .menu button:hover:not(:disabled) { background: var(--primary-soft); color: var(--primary-dark); }
    .menu button.delete { color: var(--danger); }
    .menu button.delete:hover:not(:disabled) { background: var(--danger-soft); color: var(--danger); }
    .scroll { overflow-x: auto; }
    @container (max-width: 520px) { table.grid th, table.grid td { padding: .5rem .3rem; font-size: .9rem; } }
    .chart { width: 100%; height: auto; max-height: 260px; }
    .axis { stroke: var(--line); stroke-width: 1; }
    .line { fill: none; stroke: var(--primary); stroke-width: 2.5; }
    .dot { fill: var(--primary); stroke: #fff; stroke-width: 2; }
    .label { fill: var(--muted); font-size: 18px; }
    .pos { color: var(--ok); } .neg { color: var(--danger); }
    .pager { justify-content: flex-end; }
    .icon-btn { min-width: var(--tap); padding: 0; font-size: 1.3rem; }
    .plus { width: 20px; height: 20px; fill: none; stroke: currentColor; stroke-width: 2; stroke-linecap: round; }
    .values { display: grid; grid-template-columns: repeat(auto-fit, minmax(120px, 1fr)); gap: .75rem; margin: 0; }
    .values dt { color: var(--muted); font-size: .85rem; }
    .values dd { margin: 0; font-weight: 600; font-variant-numeric: tabular-nums; }
    .plain { list-style: none; padding: 0; margin: .5rem 0 0; }
    .plain li { padding: .35rem 0; border-bottom: 1px solid var(--line); }
  `,
})
export class SalaryPage {
  private readonly api = inject(ApiService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly translate = inject(TranslateService);
  protected readonly tab = inject(TabContext);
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
  /** The "⋯" menu of the employer card. */
  protected readonly menuOpen = signal(false);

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
    { value: 'list', labelKey: 'salary.listView', icon: 'list' },
    { value: 'graph', labelKey: 'salary.graphView', icon: 'graph' },
  ];
  protected readonly rangeOptions: SegmentedOption[] = [
    { value: '1', labelKey: 'salary.range1' },
    { value: '5', labelKey: 'salary.range5' },
    { value: 'all', labelKey: 'salary.rangeAll' },
  ];

  constructor() {
    effect(() => {
      const id = this.employerId();
      if (id !== null) { this.tab.setRef(id); }
    });
    this.tab.onStale(() => {
      void this.tasks.refresh();
      void this.init();
    });
    void this.tasks.refresh();
    void this.init();
  }

  private async init(): Promise<void> {
    const personal = await firstValueFrom(this.api.personalSettings());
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
    const wanted = select ?? this.employerId() ?? this.tab.ref();
    this.employerId.set(employers.find((e) => e.employer.id === wanted)?.employer.id ?? employers[0]?.employer.id ?? null);
  }

  /** Not one of the same page in another column. */
  private inOwnMenu(target: Element): boolean {
    return target.closest('.actions') !== null && this.host.nativeElement.contains(target);
  }

  /** A click outside the "⋯" menu or Escape closes it. */
  @HostListener('document:click', ['$event'])
  protected onDocumentClick(event: Event): void {
    if (this.menuOpen() && !this.inOwnMenu(event.target as Element)) { this.menuOpen.set(false); }
  }

  @HostListener('document:keydown.escape')
  protected onEscape(): void {
    this.menuOpen.set(false);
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

  protected kindKey(v: SalaryChangeView): string {
    if (v.start) { return 'salary.kindStart'; }
    if (v.change.changeType) { return 'salary.types.' + v.change.changeType; }
    return (v.changeChf ?? 0) < 0 ? 'salary.kindCut' : 'salary.kindRaise';
  }

  /** "13 Monatslöhne · 13. in Jun, Dez (je 1/2 Monatslohn)" and the other forms. */
  protected modelText(e: EmployerView): string {
    const x = e.employer;
    if (!x.hasThirteenthSalary) { return this.translate.instant('employer.modelNo'); }
    if (x.thirteenthMonths.length === 0) { return this.translate.instant('employer.modelAll'); }
    const months = x.thirteenthMonths.map((m) => this.translate.instant('employer.month.' + m)).join(', ');
    if (x.thirteenthMonths.length === 1) { return this.translate.instant('employer.modelOneMonth', { months }); }
    return this.translate.instant('employer.modelMonths', { months, n: x.thirteenthMonths.length });
  }

  protected percent(rate: number): string {
    return new Intl.NumberFormat('de-CH', { maximumFractionDigits: 4 }).format(rate * 100) + ' %';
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
