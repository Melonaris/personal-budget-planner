import { Component, OnInit, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { EmployerBody, EmployerView } from '../../core/models';
import { Modal } from '../../ui/modal';

const MONTHS = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12];
const round6 = (n: number) => Math.round(n * 1_000_000) / 1_000_000;

/**
 * Adds an employer (with everything the calculation needs) or edits the start salary, dates and pay model of one.
 * Raises and cuts are entries of the salary history; later deductions are new versions on the Lohn page.
 */
@Component({
  selector: 'app-employer-dialog',
  imports: [Modal, ReactiveFormsModule, TranslatePipe],
  template: `
    <app-modal [title]="(employer() ? 'employer.edit' : 'employer.add') | translate" (closed)="closed.emit()">
      <form class="stack" [formGroup]="form" (ngSubmit)="save()">
        <label>
          {{ 'employer.name' | translate }}
          <input formControlName="name" maxlength="200" />
        </label>
        <div class="form-grid">
          <label>
            {{ 'employer.startDate' | translate }}
            <input type="date" formControlName="startDate" />
          </label>
          <label>
            {{ 'employer.endDate' | translate }}
            <input type="date" formControlName="endDate" />
          </label>
        </div>
        <label>
          {{ 'employer.baseGross' | translate }}
          <input type="number" inputmode="decimal" min="0" step="50" formControlName="baseGrossMonthly" />
        </label>

        <h3>{{ 'employer.payModel' | translate }}</h3>
        <div class="form-grid">
          <label>
            {{ 'employer.payments' | translate }}
            <input type="number" min="1" max="26" formControlName="paymentsPerYear" />
          </label>
          <div class="switch-cell">
            <label class="switch"><input type="checkbox" formControlName="hasThirteenthSalary" />{{ 'employer.thirteenth' | translate }}</label>
          </div>
        </div>
        @if (form.controls.hasThirteenthSalary.value) {
          <fieldset class="months stack">
            <legend class="hidden-visually">{{ 'employer.thirteenth' | translate }}</legend>
            <label class="inline">
              <input type="radio" formControlName="distribution" value="ALL" />
              {{ 'employer.distAll' | translate: { count: form.controls.paymentsPerYear.value } }}
            </label>
            <label class="inline">
              <input type="radio" formControlName="distribution" value="MONTHS" />
              {{ 'employer.distMonths' | translate }}
            </label>
            @if (form.controls.distribution.value === 'MONTHS') {
              <div class="stack">
                <span class="muted small">{{ 'employer.monthsHelp' | translate }}</span>
                <div class="chips">
                  @for (m of months; track m) {
                    <label class="chip-check" [class.on]="chosen().includes(m)">
                      <input type="checkbox" [checked]="chosen().includes(m)" (change)="toggle(m)" />
                      {{ 'employer.month.' + m | translate }}
                    </label>
                  }
                </div>
                @if (chosen().length > 0) {
                  <span class="muted small">{{ 'employer.monthsShare' | translate: { count: chosen().length } }}</span>
                }
              </div>
            }
          </fieldset>
        }

        @if (!employer()) {
          <h3>{{ 'employer.deductions' | translate }}</h3>
          <div class="form-grid">
            <label>{{ 'deduction.ahv' | translate }}<input type="number" min="0" max="100" step="0.001" formControlName="ahvPercent" /></label>
            <label>{{ 'deduction.alv' | translate }}<input type="number" min="0" max="100" step="0.001" formControlName="alvPercent" /></label>
            <label>{{ 'deduction.nbu' | translate }}<input type="number" min="0" max="100" step="0.0001" formControlName="nbuPercent" /></label>
            <label>{{ 'deduction.pk' | translate }}<input type="number" inputmode="decimal" min="0" step="0.05" formControlName="pkMonthly" /></label>
          </div>
        }

        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="form.invalid || busy()">{{ 'common.save' | translate }}</button>
        </div>
      </form>
    </app-modal>
  `,
  styles: `
    .switch-cell { display: flex; align-items: flex-end; }
    .months { border: 1px solid var(--line); border-radius: 10px; padding: .75rem; margin: 0; }
    .chips { display: flex; flex-wrap: wrap; gap: .4rem; }
    .chip-check { flex-direction: row; align-items: center; gap: .35rem; padding: .3rem .65rem; border: 1px solid var(--line); border-radius: 999px; font-weight: 500; cursor: pointer; min-height: 36px; }
    .chip-check input { position: absolute; opacity: 0; width: 0; height: 0; }
    .chip-check.on { background: var(--primary); border-color: var(--primary); color: #fff; }
    .chip-check:focus-within { outline: 3px solid #f2a900; outline-offset: 2px; }
    input[type='radio'] { width: 20px; height: 20px; min-height: 0; accent-color: var(--primary); }
  `,
})
export class EmployerDialog implements OnInit {
  /** null = a new employer */
  readonly employer = input<EmployerView | null>(null);
  readonly saved = output<number>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly months = MONTHS;
  protected readonly chosen = signal<number[]>([]);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(200)]],
    startDate: ['', [Validators.required]],
    endDate: [''],
    baseGrossMonthly: [null as number | null, [Validators.required, Validators.min(0.01)]],
    paymentsPerYear: [12, [Validators.required, Validators.min(1), Validators.max(26)]],
    hasThirteenthSalary: [false],
    distribution: ['ALL' as 'ALL' | 'MONTHS'],
    ahvPercent: [5.3, [Validators.required, Validators.min(0), Validators.max(100)]],
    alvPercent: [1.1, [Validators.required, Validators.min(0), Validators.max(100)]],
    nbuPercent: [0.2425, [Validators.required, Validators.min(0), Validators.max(100)]],
    pkMonthly: [null as number | null, [Validators.required, Validators.min(0.01)]],
  });

  ngOnInit(): void {
    const e = this.employer()?.employer;
    if (e) {
      this.form.patchValue({
        name: e.name, startDate: e.startDate, endDate: e.endDate ?? '', baseGrossMonthly: e.baseGrossMonthly,
        paymentsPerYear: e.paymentsPerYear, hasThirteenthSalary: e.hasThirteenthSalary,
        distribution: e.thirteenthMonths.length > 0 ? 'MONTHS' : 'ALL',
      });
      this.chosen.set([...e.thirteenthMonths]);
      this.form.controls.pkMonthly.disable(); // no deduction fields when editing
    }
  }

  protected toggle(month: number): void {
    this.chosen.update((c) => (c.includes(month) ? c.filter((m) => m !== month) : [...c, month].sort((a, b) => a - b)));
  }

  protected async save(): Promise<void> {
    const v = this.form.getRawValue();
    const byMonths = v.hasThirteenthSalary && v.distribution === 'MONTHS';
    if (byMonths && this.chosen().length === 0) {
      this.error.set(this.translate.instant('employer.monthsRequired'));
      return;
    }
    const body: EmployerBody = {
      name: v.name.trim(), startDate: v.startDate, endDate: v.endDate === '' ? null : v.endDate,
      baseGrossMonthly: v.baseGrossMonthly ?? 0, hasThirteenthSalary: v.hasThirteenthSalary,
      paymentsPerYear: v.paymentsPerYear, thirteenthMonths: byMonths ? this.chosen() : [],
    };
    const existing = this.employer();
    if (!existing) {
      body.deduction = {
        ahvRate: round6(v.ahvPercent / 100), alvRate: round6(v.alvPercent / 100),
        nbuRate: round6(v.nbuPercent / 100), pkMonthly: v.pkMonthly ?? 0,
      };
    }
    this.busy.set(true);
    this.error.set(null);
    try {
      const saved = await firstValueFrom(existing
        ? this.api.updateEmployer(existing.employer.id, body)
        : this.api.addEmployer(body));
      this.saved.emit(saved.employer.id);
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}
