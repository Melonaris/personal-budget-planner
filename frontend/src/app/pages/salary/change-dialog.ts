import { Component, OnInit, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { Employer, SalaryChange, SalaryChangeType, SalaryChangeView } from '../../core/models';
import { Modal } from '../../ui/modal';
import { DatePicker } from '../../ui/date-picker';

/** One entry of the salary-change log: effective date, new monthly gross, employer. */
@Component({
  selector: 'app-change-dialog',
  imports: [DatePicker, Modal, ReactiveFormsModule, TranslatePipe],
  styles: `.pensum-gross { display: grid; grid-template-columns: 1fr 2fr; gap: .75rem; }`,
  template: `
    <app-modal [title]="(change() ? 'salary.edit' : 'salary.new') | translate" (closed)="closed.emit()">
      <form class="stack" [formGroup]="form" (ngSubmit)="save()">
        <div class="form-grid">
          <app-date-picker [label]="'salary.date' | translate" formControlName="effectiveOn" />
          <label>
            {{ 'salary.employer' | translate }}
            <select formControlName="employerId">
              @for (e of employers(); track e.id) { <option [ngValue]="e.id">{{ e.name }}</option> }
            </select>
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
        @if (form.controls.employmentPercent.enabled) {
          <div class="pensum-gross">
            <label>
              {{ 'salary.pensumFrom' | translate }}
              <input type="number" inputmode="decimal" min="1" max="100" step="5" formControlName="employmentPercent" />
            </label>
            <label>
              {{ 'salary.gross' | translate }}
              <input type="number" inputmode="decimal" min="0" step="50" formControlName="grossMonthly" (input)="grossTouched = true" />
            </label>
          </div>
          @if (pensumError(); as err) { <div class="banner error" role="alert">{{ err.key | translate: err.params }}</div> }
        } @else {
          <label>
            {{ 'salary.gross' | translate }}
            <input type="number" inputmode="decimal" min="0" step="50" formControlName="grossMonthly" />
          </label>
        }
        <p class="muted small">{{ 'salary.dialogHelp' | translate }}</p>
        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="form.invalid || busy() || !!pensumError()">{{ 'common.save' | translate }}</button>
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
  /** the whole salary history, to find the Pensum and the gross that apply before the date */
  readonly history = input<SalaryChangeView[]>([]);
  readonly saved = output<void>();
  readonly closed = output<void>();

  protected readonly types: SalaryChangeType[] = ['PROMOTION', 'DEMOTION', 'RAISE', 'CUT', 'PENSUM_INCREASE', 'PENSUM_REDUCTION'];
  /** true once the gross was typed by hand: then a changed Pensum no longer rescales it */
  protected grossTouched = false;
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
    // only a Pensum change has a Pensum; disabled (and hidden) for the other types
    employmentPercent: [{ value: null as number | null, disabled: true }, [Validators.required, Validators.min(1), Validators.max(100)]],
    position: [{ value: '', disabled: true }, [Validators.required, Validators.pattern(/\S/), Validators.maxLength(100)]],
  });

  constructor() {
    this.form.controls.changeType.valueChanges.pipe(takeUntilDestroyed()).subscribe((t) => {
      this.togglePosition(t);
      this.togglePensum(t);
    });
    this.form.controls.employmentPercent.valueChanges.pipe(takeUntilDestroyed()).subscribe((p) => this.rescaleGross(p));
  }

  ngOnInit(): void {
    const c = this.change();
    if (c) {
      this.form.setValue({
        effectiveOn: c.effectiveOn, grossMonthly: c.grossMonthly, employerId: c.employerId,
        changeType: c.changeType, position: c.position ?? '', employmentPercent: c.employmentPercent,
      });
      this.togglePensum(c.changeType);
      this.grossTouched = true;
    } else {
      this.form.patchValue({ employerId: this.employerId() ?? this.employers()[0]?.id ?? null });
    }
  }

  /** The Pensum and the monthly gross that apply just before the chosen date (this entry itself not counted). */
  private before(): { percent: number; gross: number } | null {
    const v = this.form.getRawValue();
    const day = v.effectiveOn ?? '';
    const own = this.change()?.id;
    const earlier = this.history().filter((h) => h.change.employerId === v.employerId
      && !(own !== undefined && h.change.id === own && !h.start) && (day === '' || h.change.effectiveOn < day));
    const last = earlier[earlier.length - 1];
    return last ? { percent: last.employmentPercent, gross: last.change.grossMonthly } : null;
  }

  /** What is wrong with the Pensum: an increase has to be above and a reduction below the Pensum before the date. */
  protected pensumError(): { key: string; params: { percent: number } } | null {
    const c = this.form.controls;
    const percent = c.employmentPercent.value;
    const before = this.before();
    if (c.employmentPercent.disabled || percent === null || !before) { return null; }
    const type = c.changeType.value;
    if (type === 'PENSUM_INCREASE' && percent <= before.percent) {
      return { key: 'salary.pensumNotHigher', params: { percent: before.percent } };
    }
    if (type === 'PENSUM_REDUCTION' && percent >= before.percent) {
      return { key: 'salary.pensumNotLower', params: { percent: before.percent } };
    }
    return null;
  }

  private togglePensum(type: SalaryChangeType | null): void {
    const pensum = this.form.controls.employmentPercent;
    if (type === 'PENSUM_INCREASE' || type === 'PENSUM_REDUCTION') {
      if (pensum.disabled) {
        pensum.enable({ emitEvent: false });
        pensum.setValue(this.before()?.percent ?? 100, { emitEvent: false });
      }
    } else {
      pensum.disable({ emitEvent: false });
    }
  }

  /** The gross keeps its hourly value: a new Pensum scales the gross from before, until it is typed by hand. */
  private rescaleGross(percent: number | null): void {
    const before = this.before();
    if (this.grossTouched || !percent || !before || before.percent <= 0) { return; }
    this.form.controls.grossMonthly.setValue(Math.round((before.gross / before.percent) * percent), { emitEvent: false });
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
      employmentPercent: this.form.controls.employmentPercent.enabled ? v.employmentPercent : null,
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
