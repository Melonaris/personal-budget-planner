import { Component, OnInit, inject, input, output, viewChild } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe } from '@ngx-translate/core';
import { Modal } from '../../ui/modal';
import { DatePicker } from '../../ui/date-picker';
import { BonusValue } from './bonus';

/**
 * Amount and start of a monthly bonus. It stores nothing: the employer dialog keeps the value until it is saved.
 * Without dated (a new employer) there is no date: the bonus is valid from the entry date.
 */
@Component({
  selector: 'app-bonus-dialog',
  imports: [DatePicker, Modal, ReactiveFormsModule, TranslatePipe],
  template: `
    <app-modal #modal [title]="title()" (closed)="closed.emit()">
      <form class="stack" [formGroup]="form" (ngSubmit)="apply()">
        <label>
          {{ 'employer.bonus.amount' | translate }}
          <input type="number" inputmode="decimal" min="0" step="0.05" formControlName="amount" />
        </label>
        @if (dated()) {
          <app-date-picker [label]="'employer.bonus.validFrom' | translate" formControlName="validFrom" />
        }
        <div class="row">
          <button type="submit" [disabled]="form.invalid">{{ 'employer.bonus.apply' | translate }}</button>
          <button type="button" class="secondary" (click)="modal.close()">{{ 'common.cancel' | translate }}</button>
        </div>
      </form>
    </app-modal>
  `,
})
export class BonusDialog implements OnInit {
  readonly title = input.required<string>();
  readonly dated = input.required<boolean>();
  /** what the fields start with; amount null = empty */
  readonly amount = input<number | null>(null);
  readonly validFrom = input('');
  readonly applied = output<BonusValue>();
  readonly closed = output<void>();

  // closing goes through the native dialog: only then the focus returns to the button that opened it
  private readonly modal = viewChild.required<Modal>('modal');

  protected readonly form = inject(FormBuilder).group({
    amount: [null as number | null, [Validators.required, Validators.min(0)]],
    validFrom: ['', [Validators.required]],
  });

  ngOnInit(): void {
    this.form.setValue({ amount: this.amount(), validFrom: this.validFrom() });
    if (!this.dated()) { this.form.controls.validFrom.disable(); }
  }

  protected apply(): void {
    if (this.form.invalid) { return; }
    const v = this.form.getRawValue();
    this.applied.emit({ amount: v.amount!, validFrom: this.dated() ? v.validFrom! : '' });
    this.modal().close();
  }
}
