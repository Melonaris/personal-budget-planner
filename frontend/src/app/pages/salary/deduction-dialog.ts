import { Component, OnInit, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { Deduction } from '../../core/models';
import { Modal } from '../../ui/modal';
import { DatePicker } from '../../ui/date-picker';

const round4 = (n: number) => Math.round(n * 10000) / 10000;
const round6 = (n: number) => Math.round(n * 1_000_000) / 1_000_000;

/**
 * A new version of the deductions of one employer. It starts from the values valid now and is valid from the
 * given day (suggested: the last birthday, because the task asks for the check then).
 */
@Component({
  selector: 'app-deduction-dialog',
  imports: [DatePicker, Modal, ReactiveFormsModule, TranslatePipe],
  template: `
    <app-modal [title]="'deduction.new' | translate" (closed)="closed.emit()">
      <form class="stack" [formGroup]="form" (ngSubmit)="save()">
        <div>
          <app-date-picker [label]="'deduction.validFrom' | translate" formControlName="validFrom" />
          <span class="muted small">{{ 'deduction.validFromHelp' | translate }}</span>
        </div>
        <div class="form-grid">
          <label>{{ 'deduction.ahv' | translate }}<input type="number" min="0" max="100" step="0.001" formControlName="ahvPercent" /></label>
          <label>{{ 'deduction.alv' | translate }}<input type="number" min="0" max="100" step="0.001" formControlName="alvPercent" /></label>
          <label>{{ 'deduction.nbu' | translate }}<input type="number" min="0" max="100" step="0.0001" formControlName="nbuPercent" /></label>
          <label>{{ 'deduction.pk' | translate }}<input type="number" inputmode="decimal" min="0" step="1" formControlName="pkMonthly" /></label>
        </div>
        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="form.invalid || busy()">{{ 'common.save' | translate }}</button>
        </div>
      </form>
    </app-modal>
  `,
})
export class DeductionDialog implements OnInit {
  readonly employerId = input.required<number>();
  /** the version valid now: its values are the starting point */
  readonly current = input.required<Deduction>();
  readonly suggestedDate = input.required<string>();
  readonly saved = output<void>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    validFrom: ['', [Validators.required]],
    ahvPercent: [0, [Validators.required, Validators.min(0), Validators.max(100)]],
    alvPercent: [0, [Validators.required, Validators.min(0), Validators.max(100)]],
    nbuPercent: [0, [Validators.required, Validators.min(0), Validators.max(100)]],
    pkMonthly: [0, [Validators.required, Validators.min(0)]],
  });

  ngOnInit(): void {
    const d = this.current();
    this.form.setValue({
      validFrom: this.suggestedDate(), ahvPercent: round4(d.ahvRate * 100), alvPercent: round4(d.alvRate * 100),
      nbuPercent: round4(d.nbuRate * 100), pkMonthly: d.pkMonthly,
    });
  }

  protected async save(): Promise<void> {
    const v = this.form.getRawValue();
    this.busy.set(true);
    this.error.set(null);
    try {
      await firstValueFrom(this.api.saveDeduction(this.employerId(), {
        validFrom: v.validFrom, ahvRate: round6(v.ahvPercent / 100), alvRate: round6(v.alvPercent / 100),
        nbuRate: round6(v.nbuPercent / 100), pkMonthly: v.pkMonthly,
      }));
      this.saved.emit();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}
