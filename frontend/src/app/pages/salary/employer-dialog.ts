import { Component, OnInit, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { ChfPipe } from '../../core/chf.pipe';
import { EmployerBody, EmployerView } from '../../core/models';
import { dateText } from '../../core/month';
import { Modal } from '../../ui/modal';
import { DatePicker } from '../../ui/date-picker';
import { BonusValue, bonusOn, mergeBonuses, nextBonus } from './bonus';
import { BonusDialog } from './bonus-dialog';

const MONTHS = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12];
/** Salaries are paid monthly; the API still asks for the number. */
const PAYMENTS_PER_YEAR = 12;
const round6 = (n: number) => Math.round(n * 1_000_000) / 1_000_000;

/**
 * Adds an employer (with everything the calculation needs) or edits the start salary, dates and pay model of one.
 * Raises and cuts are entries of the salary history; later deductions are new versions on the Lohn page.
 * The monthly bonus (switch and new versions) is changed here and saved together with the employer.
 */
@Component({
  selector: 'app-employer-dialog',
  imports: [BonusDialog, ChfPipe, DatePicker, Modal, ReactiveFormsModule, TranslatePipe],
  template: `
    <app-modal [title]="(employer() ? 'employer.edit' : 'employer.add') | translate" (closed)="closed.emit()">
      <form class="stack" [formGroup]="form" (ngSubmit)="save()">
        <label>
          {{ 'employer.name' | translate }}
          <input formControlName="name" maxlength="200" />
        </label>
        <div class="form-grid">
          <app-date-picker [label]="'employer.startDate' | translate" formControlName="startDate" />
          <app-date-picker [label]="'employer.endDate' | translate" formControlName="endDate" />
        </div>
        <div class="pensum-gross">
          <label>
            {{ 'employer.pensum' | translate }}
            <input type="number" inputmode="decimal" min="1" max="100" step="5" formControlName="employmentPercent" />
          </label>
          <label>
            {{ 'employer.baseGross' | translate }}
            <input type="number" inputmode="decimal" min="0" step="50" formControlName="baseGrossMonthly" />
          </label>
        </div>
        @if (fullTimeGross(); as full) {
          <p class="muted small">{{ 'employer.pensumHint' | translate: { percent: form.controls.employmentPercent.value, amount: (full | chf) } }}</p>
        }

        <h3>{{ 'employer.payModel' | translate }}</h3>
        <label class="switch"><input type="checkbox" formControlName="hasThirteenthSalary" />{{ 'employer.thirteenth' | translate }}</label>
        @if (form.controls.hasThirteenthSalary.value) {
          <fieldset class="months stack">
            <legend class="hidden-visually">{{ 'employer.thirteenth' | translate }}</legend>
            <label class="inline">
              <input type="radio" formControlName="distribution" value="ALL" />
              {{ 'employer.distAll' | translate }}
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
        <label class="switch"><input type="checkbox" formControlName="hasMonthlyBonus" />{{ 'employer.bonus.switch' | translate }}</label>
        @if (form.controls.hasMonthlyBonus.value) {
          <div class="bonus row">
            <div class="grow">
              @if (shownBonus(); as b) {
                <div><strong class="num">CHF {{ b.amount | chf }}</strong>&ngsp;
                  @if (b.validFrom) { <span class="muted small">{{ 'employer.bonus.since' | translate: { date: dateText(b.validFrom) } }}</span> }
                </div>
              } @else {
                <div>{{ 'employer.bonus.none' | translate }}</div>
              }
              @if (upcomingBonus(); as n) {
                <div class="muted small">{{ (n.amount > 0 ? 'employer.bonus.next' : 'employer.bonus.nextNone') | translate: { date: dateText(n.validFrom), amount: (n.amount | chf) } }}</div>
              }
            </div>
            <button type="button" class="secondary" (click)="bonusOpen.set(true)">{{ bonusAction() | translate }}</button>
          </div>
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
    <!-- outside the employer's form and dialog: a form cannot hold another one -->
    @if (bonusOpen()) {
      <app-bonus-dialog [title]="bonusAction() | translate" [dated]="!!employer()" [amount]="bonusStart()"
                        [validFrom]="bonusDate()" (applied)="applyBonus($event)" (closed)="bonusOpen.set(false)" />
    }
  `,
  styles: `
    .pensum-gross { display: grid; grid-template-columns: 1fr 2fr; gap: .75rem; }
    .bonus { border: 1px solid var(--line); border-radius: 10px; padding: .75rem; }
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
  protected readonly dateText = dateText;
  protected readonly today = new Date().toLocaleDateString('sv').slice(0, 10);
  protected readonly bonusOpen = signal(false);
  /** Bonus versions entered here and not saved yet. For a new employer there is at most one, without a date. */
  private readonly bonusChanges = signal<BonusValue[]>([]);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(200)]],
    startDate: ['', [Validators.required]],
    endDate: [''],
    employmentPercent: [100, [Validators.required, Validators.min(1), Validators.max(100)]],
    baseGrossMonthly: [null as number | null, [Validators.required, Validators.min(0.01)]],
    hasThirteenthSalary: [false],
    hasMonthlyBonus: [false],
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
        name: e.name, startDate: e.startDate, endDate: e.endDate ?? '', baseGrossMonthly: e.baseGrossMonthly, employmentPercent: e.employmentPercent,
        hasThirteenthSalary: e.hasThirteenthSalary,
        distribution: e.thirteenthMonths.length > 0 ? 'MONTHS' : 'ALL',
        hasMonthlyBonus: e.hasMonthlyBonus,
      });
      this.chosen.set([...e.thirteenthMonths]);
      this.form.controls.pkMonthly.disable(); // no deduction fields when editing
    }
  }

  /** The salary at 100 %, shown only for a part-time job. */
  protected fullTimeGross(): number | null {
    const v = this.form.controls;
    const percent = v.employmentPercent.value;
    const gross = v.baseGrossMonthly.value;
    return percent > 0 && percent < 100 && gross ? (gross / percent) * 100 : null;
  }

  protected toggle(month: number): void {
    this.chosen.update((c) => (c.includes(month) ? c.filter((m) => m !== month) : [...c, month].sort((a, b) => a - b)));
  }

  /** Saved and entered versions. A new employer's bonus starts on the entry date as it is typed now. */
  private bonusVersions(): BonusValue[] {
    const changes = this.employer()
      ? this.bonusChanges()
      : this.bonusChanges().map((b) => ({ ...b, validFrom: this.form.controls.startDate.value }));
    return mergeBonuses(this.employer()?.bonuses ?? [], changes);
  }

  /** The bonus that counts today, null if there is none. Without an entry date yet: what was entered. */
  protected shownBonus(): BonusValue | null {
    const versions = this.bonusVersions();
    const now = versions[0]?.validFrom === '' ? versions[0] : bonusOn(versions, this.today);
    return now && now.amount > 0 ? now : null;
  }

  protected upcomingBonus(): BonusValue | null {
    return nextBonus(this.bonusVersions(), this.today);
  }

  protected bonusAction(): string {
    return this.bonusVersions().length === 0 ? 'employer.bonus.add' : 'employer.bonus.change';
  }

  /** What the popup starts with: today's amount, for a new employer the one entered before. */
  protected bonusStart(): number | null {
    if (!this.employer()) { return this.bonusChanges()[0]?.amount ?? null; }
    return bonusOn(this.bonusVersions(), this.today)?.amount ?? null;
  }

  /** The popup suggests today, or the entry date if that is still to come. */
  protected bonusDate(): string {
    const start = this.form.controls.startDate.value;
    return start > this.today ? start : this.today;
  }

  protected applyBonus(bonus: BonusValue): void {
    this.bonusChanges.update((c) => (this.employer() ? mergeBonuses(c, [bonus]) : [bonus]));
  }

  protected async save(): Promise<void> {
    const v = this.form.getRawValue();
    const byMonths = v.hasThirteenthSalary && v.distribution === 'MONTHS';
    if (byMonths && this.chosen().length === 0) {
      this.error.set(this.translate.instant('employer.monthsRequired'));
      return;
    }
    const existing = this.employer();
    const body: EmployerBody = {
      name: v.name.trim(), startDate: v.startDate, endDate: v.endDate === '' ? null : v.endDate,
      baseGrossMonthly: v.baseGrossMonthly ?? 0, employmentPercent: v.employmentPercent,
      hasThirteenthSalary: v.hasThirteenthSalary,
      paymentsPerYear: PAYMENTS_PER_YEAR, thirteenthMonths: byMonths ? this.chosen() : [],
      // with the switch off the popup's changes are hidden, so they are not saved either
      hasMonthlyBonus: v.hasMonthlyBonus,
      bonuses: v.hasMonthlyBonus
        ? this.bonusChanges().map((b) => (existing ? b : { amount: b.amount })) : [],
    };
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
