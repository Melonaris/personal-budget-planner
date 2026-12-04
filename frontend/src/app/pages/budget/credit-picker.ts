import { Component, OnInit, inject, input, output, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { ChfPipe } from '../../core/chf.pipe';
import { CreditView } from '../../core/models';
import { monthText } from '../../core/month';
import { Modal } from '../../ui/modal';

/** Adds one of the user's credits to a scenario: a click on it is enough. Paid off ones are not offered. */
@Component({
  selector: 'app-credit-picker',
  imports: [Modal, RouterLink, TranslatePipe, ChfPipe],
  template: `
    <app-modal [title]="'credit.add' | translate" (closed)="closed.emit()">
      <div class="stack">
        @for (v of choices(); track v.credit.id) {
          <button type="button" class="secondary choice" [disabled]="busy()" (click)="add(v)">
            <span class="grow">
              {{ v.credit.name }}
              <span class="muted small">{{ monthText(v.credit.repaymentStart) }} – {{ monthText(v.lastPayment) }}</span>
            </span>
            <span class="num">{{ v.summary.monthlyPayment | chf }}</span>
          </button>
        } @empty {
          @if (choices()) { <p class="muted">{{ 'credit.noneToAdd' | translate }}</p> }
        }
        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <a routerLink="/kredite">{{ 'credit.manage' | translate }}</a>
      </div>
    </app-modal>
  `,
  styles: `
    .choice { text-align: left; padding: .5rem 1rem; }
    .choice .small { display: block; font-weight: 400; }
  `,
})
export class CreditPicker implements OnInit {
  readonly scenarioId = input.required<number>();
  /** ids of the credits that are already part of the scenario */
  readonly taken = input.required<number[]>();
  readonly saved = output<void>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly monthText = monthText;
  protected readonly choices = signal<CreditView[] | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  async ngOnInit(): Promise<void> {
    try {
      const all = await firstValueFrom(this.api.credits());
      this.choices.set(all.filter((v) => !v.finished && !this.taken().includes(v.credit.id)));
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    }
  }

  protected async add(v: CreditView): Promise<void> {
    this.busy.set(true);
    this.error.set(null);
    try {
      await firstValueFrom(this.api.addCreditToScenario(this.scenarioId(), v.credit.id));
      this.saved.emit();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}
