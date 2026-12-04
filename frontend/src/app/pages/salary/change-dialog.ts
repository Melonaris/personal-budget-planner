import { Component, OnInit, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { Employer, SalaryChange, SalaryChangeType } from '../../core/models';
import { Modal } from '../../ui/modal';
import { DatePicker } from '../../ui/date-picker';

/** One entry of the salary-change log: effective date, new monthly gross, employer. */
@Component({
  selector: 'app-change-dialog',
  imports: [DatePicker, Modal, ReactiveFormsModule, TranslatePipe],
  template: `
    <app-modal [title]="(change() ? 'salary.edit' : 'salary.new') | translate" (closed)="closed.emit()">
      <form class="stack" [formGroup]="form" (ngSubmit)="save()">
        <div class="form-grid">
          <app-date-picker [label]="'salary.date' | translate" formControlName="effectiveOn" />
          <label>
            {{ 'salary.gross' | translate }}
            <input type="number" inputmode="decimal" min="0" step="50" formControlName="grossMonthly" />
          </label>
        </div>
        <div class="form-grid">
          <label>
            {{ 'salary.type' | translate }}
            <select formControlName="changeType">
              <option [ngValue]="null">{{ 'common.choose' | translate }}</option>
              @for (t of types; track t) { <option [ngValue]="t">{{ 'salary.types.' + t | translate }}</option> }
            </select>
          </label>
          @if (form.controls.position.enabled) {
            <label>
              {{ 'salary.position' | translate }}
              <input type="text" maxlength="100" formControlName="position" [placeholder]="'salary.positionPlaceholder' | translate" />
            </label>
          }
        </div>
        <label>
          {{ 'salary.employer' | translate }}
          <select formControlName="employerId">
            @for (e of employers(); track e.id) { <option [ngValue]="e.id">{{ e.name }}</option> }
          </select>
        </label>
        <p class="muted small">{{ 'salary.dialogHelp' | translate }}</p>
        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="form.invalid || busy()">{{ 'common.save' | translate }}</button>
          @if (change()) {
            <span class="grow"></span>
            <button type="button" class="danger" (click)="remove()" [disabled]="busy()">{{ 'common.delete' | translate }}</button>
          }
        </div>
      </form>
    </app-modal>
  `,
})
export class ChangeDialog implements OnInit {
  readonly change = input<SalaryChange | null>(null);
  readonly employers = input.required<Employer[]>();
  /** the employer shown on the page: preselected for a new entry */
  readonly employerId = input<number | null>(null);
  readonly saved = output<void>();
  readonly closed = output<void>();

  protected readonly types: SalaryChangeType[] = ['PROMOTION', 'DEMOTION', 'RAISE', 'CUT'];
  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly form = inject(FormBuilder).group({
    effectiveOn: ['', [Validators.required]],
    grossMonthly: [null as number | null, [Validators.required, Validators.min(0.01)]],
    employerId: [null as number | null, [Validators.required]],
    changeType: [null as SalaryChangeType | null],
    // only a promotion or demotion has a position, and needs one; disabled (and hidden) for the other types
    position: [{ value: '', disabled: true }, [Validators.required, Validators.pattern(/\S/), Validators.maxLength(100)]],
  });

  constructor() {
    this.form.controls.changeType.valueChanges.pipe(takeUntilDestroyed()).subscribe((t) => this.togglePosition(t));
  }

  ngOnInit(): void {
    const c = this.change();
    if (c) {
      this.form.setValue({
        effectiveOn: c.effectiveOn, grossMonthly: c.grossMonthly, employerId: c.employerId,
        changeType: c.changeType, position: c.position ?? '',
      });
    } else {
      this.form.patchValue({ employerId: this.employerId() ?? this.employers()[0]?.id ?? null });
    }
  }

  private togglePosition(type: SalaryChangeType | null): void {
    const position = this.form.controls.position;
    if (type === 'PROMOTION' || type === 'DEMOTION') {
      position.enable();
    } else {
      position.disable();
    }
  }

  async save(): Promise<void> {
    const v = this.form.getRawValue();
    const body = {
      effectiveOn: v.effectiveOn ?? '', grossMonthly: v.grossMonthly ?? 0, employerId: v.employerId ?? 0,
      changeType: v.changeType, position: this.form.controls.position.enabled ? v.position?.trim() || null : null,
    };
    const existing = this.change();
    await this.run(() => existing
      ? firstValueFrom(this.api.updateSalaryChange(existing.id, body))
      : firstValueFrom(this.api.addSalaryChange(body)));
  }

  async remove(): Promise<void> {
    const c = this.change();
    if (c && confirm(this.translate.instant('salary.confirmDelete'))) {
      await this.run(() => firstValueFrom(this.api.deleteSalaryChange(c.id)));
    }
  }

  private async run(action: () => Promise<unknown>): Promise<void> {
    this.busy.set(true);
    this.error.set(null);
    try {
      await action();
      this.saved.emit();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}
