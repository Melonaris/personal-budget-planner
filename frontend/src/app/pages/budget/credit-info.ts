import { Component, inject, input, output, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { ChfPipe } from '../../core/chf.pipe';
import { BudgetCredit } from '../../core/models';
import { monthText } from '../../core/month';
import { Modal } from '../../ui/modal';

/** A credit of the budget: its figures, and removing it from this budget. It is edited on the page "Kredite". */
@Component({
  selector: 'app-credit-info',
  imports: [Modal, RouterLink, TranslatePipe, ChfPipe],
  template: `
    @let c = credit();
    <app-modal [title]="c.credit.name" (closed)="closed.emit()">
      <div class="stack">
        <table class="kv">
          <tbody>
            <tr class="strong"><th scope="row">{{ 'credit.payment' | translate }}</th><td>{{ c.summary.monthlyPayment | chf }}</td></tr>
            <tr><th scope="row">{{ 'credit.repayment' | translate }}</th><td class="num">{{ monthText(c.credit.repaymentStart) }} – {{ monthText(c.lastPayment) }}</td></tr>
            <tr><th scope="row">{{ 'credit.balanceAtStart' | translate }}</th><td>{{ c.summary.balanceAtStart | chf }}</td></tr>
            <tr><th scope="row">{{ 'credit.totalInterest' | translate }}</th><td>{{ c.summary.totalInterest | chf }}</td></tr>
          </tbody>
        </table>
        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <a class="grow" routerLink="/kredite">{{ 'credit.editThere' | translate }}</a>
          <button type="button" class="danger" [disabled]="busy()" (click)="remove()">{{ 'credit.removeFromBudget' | translate }}</button>
        </div>
      </div>
    </app-modal>
  `,
})
export class CreditInfo {
  readonly scenarioId = input.required<number>();
  readonly credit = input.required<BudgetCredit>();
  readonly saved = output<void>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly monthText = monthText;
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected async remove(): Promise<void> {
    const c = this.credit().credit;
    if (!confirm(this.translate.instant('credit.confirmRemove', { name: c.name }))) { return; }
    this.busy.set(true);
    this.error.set(null);
    try {
      await firstValueFrom(this.api.removeCreditFromScenario(this.scenarioId(), c.id));
      this.saved.emit();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}
