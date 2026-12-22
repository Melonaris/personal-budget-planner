import { NgTemplateOutlet } from '@angular/common';
import { Component, ElementRef, HostListener, computed, inject, signal } from '@angular/core';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { Observable, firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { ChfPipe, PctPipe } from '../../core/chf.pipe';
import { CreditCurve, CreditView } from '../../core/models';
import { TabContext } from '../../core/tab-context';
import { monthText } from '../../core/month';
import { monthIndex } from '../charts/chart-geometry';
import { LineChart, LineSeries, VMark } from '../charts/line-chart';
import { CreditDialog } from './credit-dialog';

interface Curve { series: LineSeries[]; marks: VMark[] }

const MONTH_FORMAT = new Intl.DateTimeFormat('de-CH', { month: 'long', year: 'numeric' });

/** All credits of the user. They belong to no scenario; the budget page adds them to one. */
@Component({
  selector: 'app-credits',
  imports: [NgTemplateOutlet, TranslatePipe, ChfPipe, PctPipe, CreditDialog, LineChart],
  template: `
    <div class="row head">
      <h1 class="grow">{{ 'credit.title' | translate }}</h1>
      <button type="button" class="secondary add" (click)="dialog.set({ credit: null })"
              [attr.aria-label]="'credit.new' | translate" [title]="'credit.new' | translate"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5v14M5 12h14" /></svg></button>
    </div>
    <p class="muted small">{{ 'credit.help' | translate }}</p>

    @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }

    @for (v of open(); track v.credit.id) {
      <section class="card stack">
        <div class="row">
          <h2 class="grow">{{ v.credit.name }}</h2>
          <span class="chip" [class.ok]="started(v)">{{ (started(v) ? 'credit.until' : 'credit.from') | translate: { month: monthText(started(v) ? v.lastPayment : v.credit.repaymentStart) } }}</span>
          <ng-container *ngTemplateOutlet="menu; context: { $implicit: v }" />
        </div>
        <div class="columns">
          <table class="kv">
            <tbody>
              <tr class="strong"><th scope="row">{{ 'credit.payment' | translate }}</th><td>{{ v.summary.monthlyPayment | chf }}</td></tr>
              <tr><th scope="row">{{ 'credit.totalDrawn' | translate }}</th><td>{{ v.summary.totalDrawn | chf }}</td></tr>
              <tr><th scope="row">{{ 'credit.balanceAtStart' | translate }}</th><td>{{ v.summary.balanceAtStart | chf }}</td></tr>
              <tr><th scope="row">{{ 'credit.totalInterest' | translate }}</th><td>{{ v.summary.totalInterest | chf }}</td></tr>
              <tr><th scope="row">{{ 'credit.rateShort' | translate }}</th><td>{{ v.credit.yearlyRate | pct }}</td></tr>
              @if (v.credit.interestFrom; as from) {
                <tr><th scope="row">{{ 'credit.interestFrom' | translate }}</th><td>{{ monthText(from) }}</td></tr>
              }
              <tr><th scope="row">{{ 'credit.repayment' | translate }}</th><td class="num">{{ monthText(v.credit.repaymentStart) }} – {{ monthText(v.lastPayment) }}</td></tr>
            </tbody>
          </table>
          @if (curves()[v.credit.id]; as c) {
            <app-line-chart [series]="c.series" [vMarks]="c.marks" [area]="true" [yearsOnly]="true" [label]="'charts.creditCurve' | translate" [labelOf]="monthLabel" />
          }
        </div>
      </section>
    } @empty {
      @if (loaded()) { <p class="muted">{{ (finished().length > 0 ? 'credit.noneOpen' : 'credit.none') | translate }}</p> }
    }

    @if (finished().length > 0) {
      <section class="card">
        <h2 class="paid-title">
          <button type="button" class="fold" [attr.aria-expanded]="showFinished()" (click)="showFinished.set(!showFinished())">
            <span class="muted" aria-hidden="true">{{ showFinished() ? '▾' : '▸' }}</span>{{ 'credit.paidOff' | translate }} ({{ finished().length }})
          </button>
        </h2>
        @if (showFinished()) {
          <ul>
            @for (v of finished(); track v.credit.id) {
              <li class="row">
                <span class="grow">
                  {{ v.credit.name }}
                  <span class="muted small line">{{ 'credit.paidOffLine' | translate: { drawn: (v.summary.totalDrawn | chf), month: monthText(v.credit.paidOffOn ?? v.lastPayment) } }}</span>
                </span>
                <ng-container *ngTemplateOutlet="menu; context: { $implicit: v }" />
              </li>
            }
          </ul>
        }
      </section>
    }

    <ng-template #menu let-v>
      <div class="actions">
        <button type="button" class="icon" aria-haspopup="menu" [attr.aria-expanded]="openMenu() === v.credit.id"
                [attr.aria-label]="'credit.menu' | translate: { name: v.credit.name }"
                (click)="openMenu.set(openMenu() === v.credit.id ? null : v.credit.id)">⋯</button>
        @if (openMenu() === v.credit.id) {
          <div class="menu" role="menu">
            <button type="button" role="menuitem" (click)="openMenu.set(null); dialog.set({ credit: v })">{{ 'common.edit' | translate }}</button>
            @if (!v.finished) {
              <button type="button" role="menuitem" (click)="markPaidOff(v)">{{ 'credit.markPaidOff' | translate }}</button>
            } @else if (v.credit.paidOffOn) {
              <button type="button" role="menuitem" (click)="takeBack(v)">{{ 'credit.notPaidOff' | translate }}</button>
            }
            <button type="button" role="menuitem" class="delete" (click)="remove(v)">{{ 'common.delete' | translate }}</button>
          </div>
        }
      </div>
    </ng-template>

    @if (dialog(); as d) {
      <app-credit-dialog [credit]="d.credit" (saved)="afterSave()" (closed)="dialog.set(null)" />
    }
  `,
  styles: `
    section { margin-bottom: 1rem; }
    .head h1, h2 { margin: 0; }
    .columns { display: grid; gap: 1rem 2rem; align-items: center; }
    @container (min-width: 780px) { .columns { grid-template-columns: 1fr 1fr; } }
    .fold { background: none; border: none; color: inherit; font: inherit; padding: 0; gap: .5rem; width: 100%; justify-content: flex-start; }
    .fold:hover:not(:disabled) { background: none; color: var(--primary-dark); }
    ul { list-style: none; margin: .5rem 0 0; padding: 0; }
    li { border-top: 1px solid var(--line); padding: .4rem 0; }
    .line { display: block; }
    .actions { position: relative; margin: -.5rem 0; }
    .menu { position: absolute; top: 100%; right: 0; z-index: 5; min-width: 220px; display: flex; flex-direction: column; padding: .3rem; background: var(--card); border: 1px solid var(--line); border-radius: 10px; box-shadow: 0 8px 24px rgba(20, 30, 45, .15); }
    .menu button { justify-content: flex-start; background: none; border: none; color: var(--text); font-weight: 500; white-space: nowrap; }
    .menu button:hover:not(:disabled) { background: var(--primary-soft); color: var(--primary-dark); }
    .menu button.delete { color: var(--danger); }
    .menu button.delete:hover:not(:disabled) { background: var(--danger-soft); color: var(--danger); }
  `,
})
export class CreditsPage {
  private readonly api = inject(ApiService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly translate = inject(TranslateService);

  protected readonly monthText = monthText;
  protected readonly monthLabel = (x: number): string => {
    const m = Math.round(x);
    return MONTH_FORMAT.format(new Date(Math.floor(m / 12), m % 12, 1));
  };

  private readonly credits = signal<CreditView[]>([]);
  protected readonly loaded = signal(false);
  protected readonly open = computed(() => this.credits().filter((v) => !v.finished));
  protected readonly finished = computed(() => this.credits().filter((v) => v.finished));
  protected readonly curves = signal<Record<number, Curve>>({});
  protected readonly showFinished = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly dialog = signal<{ credit: CreditView | null } | null>(null);
  /** Id of the credit whose "⋯" menu is open (at most one). */
  protected readonly openMenu = signal<number | null>(null);

  constructor() {
    inject(TabContext).onStale(() => this.run());
    void this.run();
  }

  /** The repayment has begun: the payment is due this month. */
  protected started(v: CreditView): boolean {
    const now = new Date();
    return monthIndex(v.credit.repaymentStart) <= now.getFullYear() * 12 + now.getMonth();
  }

  protected async afterSave(): Promise<void> {
    this.dialog.set(null);
    await this.run();
  }

  protected async markPaidOff(v: CreditView): Promise<void> {
    this.openMenu.set(null);
    if (confirm(this.translate.instant('credit.confirmPaidOff', { name: v.credit.name }))) {
      await this.run(this.api.setCreditPaidOff(v.credit.id, true));
    }
  }

  protected async takeBack(v: CreditView): Promise<void> {
    this.openMenu.set(null);
    await this.run(this.api.setCreditPaidOff(v.credit.id, false));
  }

  protected async remove(v: CreditView): Promise<void> {
    this.openMenu.set(null);
    if (confirm(this.translate.instant('credit.confirmDelete', { name: v.credit.name }))) {
      await this.run(this.api.deleteCredit(v.credit.id));
    }
  }

  /** Not one of the same page in another column. */
  private inOwnMenu(target: Element): boolean {
    return target.closest('.actions') !== null && this.host.nativeElement.contains(target);
  }

  /** A click outside the "⋯" menu or Escape closes it. */
  @HostListener('document:click', ['$event'])
  protected onDocumentClick(event: Event): void {
    if (this.openMenu() !== null && !this.inOwnMenu(event.target as Element)) { this.openMenu.set(null); }
  }

  @HostListener('document:keydown.escape')
  protected onEscape(): void {
    this.openMenu.set(null);
  }

  /** Makes a change, if there is one, and loads the list with its curves. */
  private async run(change?: Observable<unknown>): Promise<void> {
    this.error.set(null);
    try {
      if (change) { await firstValueFrom(change); }
      const credits = await firstValueFrom(this.api.credits());
      this.credits.set(credits);
      this.loaded.set(true);
      const curves = await Promise.all(this.open().map(async (v) =>
        [v.credit.id, this.toChart(v, await firstValueFrom(this.api.creditCurve(v.credit.id)))] as const));
      this.curves.set(Object.fromEntries(curves));
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    }
  }

  private toChart(v: CreditView, c: CreditCurve): Curve {
    const points = c.points.map((p) => ({ x: monthIndex(p.month), y: p.balance }));
    return {
      series: [{ name: v.credit.name, color: 'var(--primary)', parts: [{ points, dashed: false }] }],
      marks: [{ x: monthIndex(c.repaymentStart), label: this.translate.instant('charts.repaymentStart') }],
    };
  }
}
