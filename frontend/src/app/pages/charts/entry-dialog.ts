import { Component, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { LedgerEntryBody, LedgerFund, PILLAR_3A } from '../../core/models';
import { Modal } from '../../ui/modal';
import { DatePicker } from '../../ui/date-picker';

/** A withdrawal, an extraordinary deposit or a correction. The monthly amounts are booked by the app itself. */
@Component({
  selector: 'app-entry-dialog',
  imports: [DatePicker, Modal, ReactiveFormsModule, TranslatePipe],
  template: `
    <app-modal [title]="'ledger.newEntry' | translate" (closed)="closed.emit()">
      <form class="stack" [formGroup]="form" (ngSubmit)="save()">
        <div class="form-grid">
          <label>
            {{ 'ledger.fund' | translate }}
            <select formControlName="fund">
              @for (f of funds(); track f.name) { <option [value]="f.name">{{ fundName(f.name) }}</option> }
            </select>
          </label>
          <label>
            {{ 'ledger.kind' | translate }}
            <select formControlName="kind">
              <option value="DEPOSIT">{{ 'ledger.kinds.DEPOSIT' | translate }}</option>
              <option value="WITHDRAWAL">{{ 'ledger.kinds.WITHDRAWAL' | translate }}</option>
              <option value="CORRECTION">{{ 'ledger.kinds.CORRECTION' | translate }}</option>
            </select>
          </label>
          <app-date-picker [label]="'ledger.date' | translate" formControlName="date" [max]="today" />
          <label>
            {{ (form.controls.kind.value === 'CORRECTION' ? 'ledger.amountSigned' : 'ledger.amount') | translate }}
            <input type="number" inputmode="decimal" step="0.05" formControlName="amount" />
          </label>
        </div>
        <label>
          {{ 'ledger.note' | translate }}
          <input type="text" maxlength="500" formControlName="note" />
        </label>
        <p class="muted small">{{ 'ledger.kindHelp.' + form.controls.kind.value | translate }}</p>
        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="form.invalid || busy()">{{ 'common.save' | translate }}</button>
        </div>
      </form>
    </app-modal>
  `,
})
export class EntryDialog {
  readonly funds = input.required<LedgerFund[]>();
  readonly saved = output<void>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly today = new Date().toISOString().slice(0, 10);

  protected readonly form = inject(FormBuilder).group({
    fund: ['', [Validators.required]],
    kind: ['WITHDRAWAL' as LedgerEntryBody['kind'], [Validators.required]],
    date: [this.today, [Validators.required]],
    amount: [null as number | null, [Validators.required]],
    note: [''],
  });

  constructor() {
    queueMicrotask(() => this.form.patchValue({ fund: this.funds()[0]?.name ?? '' }));
  }

  protected fundName(name: string): string {
    return name === PILLAR_3A ? this.translate.instant('savings.pillar3a') : name;
  }

  protected async save(): Promise<void> {
    const v = this.form.getRawValue();
    const body: LedgerEntryBody = {
      fund: v.fund ?? '', kind: v.kind ?? 'DEPOSIT', date: v.date ?? '', amount: v.amount ?? 0,
      note: (v.note ?? '').trim() || null,
    };
    this.busy.set(true);
    this.error.set(null);
    try {
      await firstValueFrom(this.api.addLedgerEntry(body));
      this.saved.emit();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}
