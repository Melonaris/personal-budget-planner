import { Component, inject, signal } from '@angular/core';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { ChfPipe, PctPipe } from '../../core/chf.pipe';
import { CreditBody, CreditView, Scenario } from '../../core/models';
import { pickScenario, rememberScenario } from '../../core/selected-scenario';
import { CreditDialog } from './credit-dialog';

/** Credits of the selected scenario. A credit that counts today is an extra cost line in the budget. */
@Component({
  selector: 'app-credits',
  imports: [TranslatePipe, ChfPipe, PctPipe, CreditDialog],
  template: `
    <h1>{{ 'credit.title' | translate }}</h1>
    <section class="card stack">
      <div class="row">
        <label class="grow">
          {{ 'scenario.select' | translate }}
          <select (change)="onSelect($any($event.target).value)">
            @for (s of scenarios(); track s.id) { <option [value]="s.id" [selected]="s.id === selectedId()">{{ s.name }}</option> }
          </select>
        </label>
        <button type="button" (click)="dialog.set({ credit: null })" [disabled]="selectedId() === null">{{ 'credit.new' | translate }}</button>
      </div>
      <p class="muted small">{{ 'credit.help' | translate }}</p>
    </section>

    @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }

    @for (v of credits(); track v.credit.id) {
      <section class="card stack credit">
        <div class="row">
          <h2 class="grow">{{ v.credit.name }}</h2>
          <span class="chip" [class.ok]="v.countsNow">{{ statusKey(v) | translate: statusParams(v) }}</span>
        </div>
        <table class="kv">
          <tbody>
            <tr><th>{{ 'credit.payment' | translate }}</th><td><strong>{{ v.summary.monthlyPayment | chf }}</strong></td></tr>
            <tr class="sub"><th>{{ 'credit.paymentHelp' | translate }}</th><td></td></tr>
            <tr><th>{{ 'credit.totalDrawn' | translate }}</th><td>{{ v.summary.totalDrawn | chf }}</td></tr>
            <tr><th>{{ 'credit.balanceAtStart' | translate }}</th><td>{{ v.summary.balanceAtStart | chf }}</td></tr>
            <tr><th>{{ 'credit.totalInterest' | translate }}</th><td>{{ v.summary.totalInterest | chf }}</td></tr>
            <tr><th>{{ 'credit.rateShort' | translate }}</th><td>{{ v.credit.yearlyRate | pct }}</td></tr>
            <tr><th>{{ 'credit.start' | translate }}</th><td>{{ v.credit.repaymentStart }}</td></tr>
            <tr><th>{{ 'credit.runtime' | translate }}</th><td>{{ v.credit.runtimeMonths }} {{ 'credit.months' | translate }}</td></tr>
          </tbody>
        </table>
        <div class="row">
          <label class="switch">
            <input type="checkbox" [checked]="v.countsNow" (change)="toggle(v, $any($event.target))" />{{ 'credit.inBudget' | translate }}
          </label>
          <span class="grow"></span>
          <button type="button" class="secondary" (click)="dialog.set({ credit: v })">{{ 'credit.edit' | translate }}</button>
          <button type="button" class="danger" (click)="remove(v)">{{ 'common.delete' | translate }}</button>
        </div>
      </section>
    } @empty {
      @if (!loading()) { <p class="muted">{{ 'credit.none' | translate }}</p> }
    }

    @if (dialog(); as d) {
      <app-credit-dialog [credit]="d.credit" [scenarioId]="selectedId()!" (saved)="afterSave()" (closed)="dialog.set(null)" />
    }
  `,
})
export class CreditsPage {
  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);

  protected readonly loading = signal(true);
  protected readonly scenarios = signal<Scenario[]>([]);
  protected readonly selectedId = signal<number | null>(null);
  protected readonly credits = signal<CreditView[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly dialog = signal<{ credit: CreditView | null } | null>(null);

  constructor() {
    void this.init();
  }

  private async init(): Promise<void> {
    const list = await firstValueFrom(this.api.scenarios());
    this.scenarios.set(list);
    this.selectedId.set(pickScenario(list)?.id ?? null);
    await this.load();
  }

  private async load(): Promise<void> {
    const id = this.selectedId();
    this.loading.set(true);
    this.credits.set(id === null ? [] : await firstValueFrom(this.api.credits(id)));
    this.loading.set(false);
  }

  protected async onSelect(value: string): Promise<void> {
    this.selectedId.set(Number(value));
    rememberScenario(Number(value));
    await this.load();
  }

  protected async afterSave(): Promise<void> {
    this.dialog.set(null);
    await this.load();
  }

  protected statusKey(v: CreditView): string {
    if (v.countsNow) { return 'credit.status.counts'; }
    return v.credit.autoActivate ? 'credit.status.autoLater' : 'credit.status.off';
  }

  protected statusParams(v: CreditView): { start: string } {
    return { start: v.credit.repaymentStart.slice(0, 7).split('-').reverse().join('.') };
  }

  /**
   * Switch a credit on or off. Switching off asks first, because the monthly payment then leaves the budget;
   * it also turns off auto-activation, otherwise the credit would switch itself on again.
   */
  protected async toggle(v: CreditView, box: HTMLInputElement): Promise<void> {
    const switchOn = !v.countsNow;
    if (!switchOn && !confirm(this.translate.instant('credit.confirmOff', { name: v.credit.name }))) {
      box.checked = true;
      return;
    }
    await this.save(v, { ...this.body(v), active: switchOn, autoActivate: switchOn ? v.credit.autoActivate : false });
  }

  protected async remove(v: CreditView): Promise<void> {
    if (!confirm(this.translate.instant('credit.confirmDelete', { name: v.credit.name }))) { return; }
    this.error.set(null);
    try {
      await firstValueFrom(this.api.deleteCredit(v.credit.id));
      await this.load();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    }
  }

  private async save(v: CreditView, body: CreditBody): Promise<void> {
    this.error.set(null);
    try {
      await firstValueFrom(this.api.updateCredit(v.credit.id, body));
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    }
    await this.load();
  }

  private body(v: CreditView): CreditBody {
    const c = v.credit;
    return {
      name: c.name, yearlyRate: c.yearlyRate, repaymentStart: c.repaymentStart, runtimeMonths: c.runtimeMonths,
      active: c.active, autoActivate: c.autoActivate, essential: c.essential, accountId: c.accountId,
      draws: v.draws.map((d) => ({ date: d.drawDate, amount: d.amount })),
    };
  }
}
