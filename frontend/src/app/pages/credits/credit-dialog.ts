import { Component, OnInit, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { Account, CreditBody, CreditView } from '../../core/models';
import { Modal } from '../../ui/modal';

interface DrawState { date: string; amount: number }

/** Create or edit one credit: interest, repayment start, runtime and the draws. The payment is calculated. */
@Component({
  selector: 'app-credit-dialog',
  imports: [Modal, ReactiveFormsModule, TranslatePipe],
  template: `
    <app-modal [title]="(credit() ? 'credit.edit' : 'credit.new') | translate" (closed)="closed.emit()">
      <form class="stack" [formGroup]="form" (ngSubmit)="save()">
        <label>
          {{ 'credit.name' | translate }}
          <input formControlName="name" maxlength="200" />
        </label>
        <div class="form-grid">
          <label>
            {{ 'credit.rate' | translate }}
            <input type="number" inputmode="decimal" min="0" max="100" step="0.01" formControlName="ratePercent" />
          </label>
          <label>
            {{ 'credit.start' | translate }}
            <input type="date" formControlName="repaymentStart" />
          </label>
        </div>
        <div class="form-grid">
          <label>
            {{ 'credit.runtime' | translate }}
            <input type="number" min="1" max="1200" formControlName="runtime" />
          </label>
          <label>
            {{ 'credit.runtimeUnit' | translate }}
            <select formControlName="unit">
              <option value="YEARS">{{ 'credit.years' | translate }}</option>
              <option value="MONTHS">{{ 'credit.months' | translate }}</option>
            </select>
          </label>
        </div>
        <p class="muted small">{{ 'credit.startHelp' | translate }}</p>

        <h3>{{ 'credit.draws' | translate }}</h3>
        <p class="muted small">{{ 'credit.drawsHelp' | translate }}</p>
        @for (d of draws(); track $index) {
          <div class="row">
            <input class="grow" type="date" [value]="d.date" (input)="setDraw($index, 'date', $any($event.target).value)"
                   [attr.aria-label]="'credit.drawDate' | translate" />
            <input class="amount" type="number" inputmode="decimal" min="0" step="100" [value]="d.amount"
                   (input)="setDraw($index, 'amount', +$any($event.target).value)"
                   [attr.aria-label]="'credit.drawAmount' | translate" />
            <button type="button" class="icon" (click)="removeDraw($index)" [attr.aria-label]="'common.delete' | translate">×</button>
          </div>
        }
        <div class="row">
          <button type="button" class="secondary" (click)="addDraw()">{{ 'credit.addDraw' | translate }}</button>
        </div>

        <label>
          {{ 'item.account' | translate }}
          <select formControlName="accountId">
            <option [ngValue]="null">{{ 'item.noAccount' | translate }}</option>
            @for (a of accounts(); track a.id) { <option [ngValue]="a.id">{{ a.name }}</option> }
          </select>
        </label>
        <div class="row">
          <label class="switch"><input type="checkbox" formControlName="active" />{{ 'credit.active' | translate }}</label>
          <label class="switch"><input type="checkbox" formControlName="autoActivate" />{{ 'credit.auto' | translate }}</label>
          <label class="switch"><input type="checkbox" formControlName="essential" />{{ 'item.essential' | translate }}</label>
        </div>
        <p class="muted small">{{ 'credit.activeHelp' | translate }}</p>

        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="form.invalid || busy() || draws().length === 0">{{ 'common.save' | translate }}</button>
        </div>
      </form>
    </app-modal>
  `,
  styles: `.amount { width: 9rem; flex: none; }`,
})
export class CreditDialog implements OnInit {
  readonly credit = input<CreditView | null>(null);
  readonly scenarioId = input.required<number>();
  readonly saved = output<void>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly accounts = signal<Account[]>([]);
  protected readonly draws = signal<DrawState[]>([]);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly form = inject(FormBuilder).group({
    name: ['', [Validators.required, Validators.maxLength(200)]],
    ratePercent: [0, [Validators.required, Validators.min(0), Validators.max(100)]],
    repaymentStart: ['', [Validators.required]],
    runtime: [10, [Validators.required, Validators.min(1), Validators.max(1200)]],
    unit: ['YEARS' as 'YEARS' | 'MONTHS'],
    accountId: [null as number | null],
    active: [false],
    autoActivate: [true],
    essential: [false],
  });

  async ngOnInit(): Promise<void> {
    const v = this.credit();
    if (v) {
      const c = v.credit;
      const wholeYears = c.runtimeMonths % 12 === 0;
      this.form.patchValue({
        name: c.name, ratePercent: Math.round(c.yearlyRate * 10000) / 100, repaymentStart: c.repaymentStart,
        runtime: wholeYears ? c.runtimeMonths / 12 : c.runtimeMonths, unit: wholeYears ? 'YEARS' : 'MONTHS',
        accountId: c.accountId, active: c.active, autoActivate: c.autoActivate, essential: c.essential,
      });
      this.draws.set(v.draws.map((d) => ({ date: d.drawDate, amount: d.amount })));
    } else {
      this.draws.set([{ date: '', amount: 0 }]);
    }
    this.accounts.set(await firstValueFrom(this.api.accounts()));
  }

  protected setDraw<K extends keyof DrawState>(index: number, key: K, value: DrawState[K]): void {
    this.draws.update((list) => list.map((d, i) => (i === index ? { ...d, [key]: value } : d)));
  }

  protected addDraw(): void {
    this.draws.update((list) => [...list, { date: '', amount: 0 }]);
  }

  protected removeDraw(index: number): void {
    this.draws.update((list) => list.filter((_, i) => i !== index));
  }

  async save(): Promise<void> {
    const v = this.form.getRawValue();
    const draws = this.draws();
    if (draws.some((d) => d.date === '' || !(d.amount > 0))) {
      this.error.set(this.translate.instant('credit.drawsInvalid'));
      return;
    }
    const body: CreditBody = {
      name: (v.name ?? '').trim(),
      yearlyRate: Math.round(((v.ratePercent ?? 0) / 100) * 1_000_000) / 1_000_000,
      repaymentStart: v.repaymentStart ?? '',
      runtimeMonths: (v.unit === 'YEARS' ? 12 : 1) * (v.runtime ?? 1),
      active: !!v.active,
      autoActivate: !!v.autoActivate,
      essential: !!v.essential,
      accountId: v.accountId ?? null,
      draws,
    };
    this.busy.set(true);
    this.error.set(null);
    try {
      const existing = this.credit();
      await firstValueFrom(existing
        ? this.api.updateCredit(existing.credit.id, body)
        : this.api.addCredit(this.scenarioId(), body));
      this.saved.emit();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}
