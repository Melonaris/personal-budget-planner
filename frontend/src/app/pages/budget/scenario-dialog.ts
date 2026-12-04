import { Component, OnInit, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { EmployerView, GroupView, Scenario, ScenarioBody } from '../../core/models';
import { Modal } from '../../ui/modal';
import { toBody } from './tax-dialog';

/** Settings of one scenario: salary source, home office/holidays and the Sparplan on/off switch (the savings details live in the Sparen section). */
@Component({
  selector: 'app-scenario-dialog',
  imports: [Modal, ReactiveFormsModule, TranslatePipe],
  template: `
    <app-modal [title]="'scenario.settings' | translate" (closed)="closed.emit()">
      <form class="stack" [formGroup]="form" (ngSubmit)="save()">
        <label>
          {{ 'scenario.name' | translate }}
          <input formControlName="name" maxlength="200" />
        </label>
        <div class="form-grid">
          <label>
            {{ 'scenario.employer' | translate }}
            <select formControlName="employerId">
              <option [ngValue]="null">{{ 'common.choose' | translate }}</option>
              @for (e of employers(); track e.employer.id) { <option [ngValue]="e.employer.id">{{ e.employer.name }}</option> }
            </select>
          </label>
          <label>
            {{ 'scenario.year' | translate }}
            <input type="number" min="2000" max="2200" formControlName="year" />
          </label>
        </div>
        <div class="form-grid">
          <label>
            {{ 'scenario.homeoffice' | translate }}
            <input type="number" min="0" max="5" step="0.5" formControlName="homeofficeDays" />
          </label>
          <label>
            {{ 'scenario.holidays' | translate }}
            <input type="number" min="0" max="52" step="0.5" formControlName="holidayWeeks" />
          </label>
        </div>
        <div class="form-grid">
          <label>
            {{ 'scenario.threshold' | translate }}
            <input type="number" min="0" max="100" step="1" formControlName="thresholdPercent" />
          </label>
          <label>
            {{ 'scenario.margin' | translate }}
            <input type="number" min="0" max="100" step="0.5" formControlName="marginPercent" />
          </label>
        </div>

        @if (savingsGroup(); as sg) {
          <label class="switch">
            <input type="checkbox" [checked]="showSavings()" [disabled]="showSavings() && sg.items.length > 0"
                   (change)="showSavings.set($any($event.target).checked)" />{{ 'scenario.showSavings' | translate }}
          </label>
          <p class="muted small">{{ (sg.items.length > 0 ? 'scenario.showSavingsLocked' : 'scenario.showSavingsHelp') | translate }}</p>
        }

        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="form.invalid || busy()">{{ 'common.save' | translate }}</button>
        </div>
      </form>
    </app-modal>
  `,
})
export class ScenarioDialog implements OnInit {
  readonly scenario = input.required<Scenario>();
  /** The Sparen group: it can be hidden here while it has no positions. */
  readonly savingsGroup = input<GroupView | null>(null);
  readonly saved = output<void>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly employers = signal<EmployerView[]>([]);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly showSavings = signal(true);

  protected readonly form = inject(FormBuilder).group({
    name: ['', [Validators.required, Validators.maxLength(200)]],
    employerId: [null as number | null],
    year: [2026, [Validators.required, Validators.min(2000), Validators.max(2200)]],
    homeofficeDays: [0, [Validators.required, Validators.min(0), Validators.max(5)]],
    holidayWeeks: [5, [Validators.required, Validators.min(0), Validators.max(52)]],
    thresholdPercent: [20, [Validators.required, Validators.min(0), Validators.max(100)]],
    marginPercent: [3, [Validators.required, Validators.min(0), Validators.max(100)]],
  });

  async ngOnInit(): Promise<void> {
    const s = this.scenario();
    this.showSavings.set(!(this.savingsGroup()?.group.hidden ?? false));
    this.form.patchValue({
      name: s.name, employerId: s.employerId, year: s.year, homeofficeDays: s.homeofficeDays,
      holidayWeeks: s.holidayWeeks, thresholdPercent: round2(s.savingsThreshold * 100),
      marginPercent: round2(s.safetyMargin * 100),
    });
    if (s.isBase) {
      this.form.controls.name.disable(); // the base scenario "Monatsbudget" keeps its name
    }
    this.employers.set(await firstValueFrom(this.api.employers()));
  }

  async save(): Promise<void> {
    const v = this.form.getRawValue();
    const s = this.scenario();
    const body: ScenarioBody = {
      ...toBody(s),
      name: s.isBase ? s.name : (v.name ?? s.name).trim(),
      employerId: v.employerId ?? null,
      year: v.year ?? s.year,
      homeofficeDays: v.homeofficeDays ?? 0,
      holidayWeeks: v.holidayWeeks ?? 0,
      savingsThreshold: (v.thresholdPercent ?? 20) / 100,
      safetyMargin: (v.marginPercent ?? 3) / 100,
    };
    this.busy.set(true);
    this.error.set(null);
    try {
      await firstValueFrom(this.api.updateScenario(s.id, body));
      const sg = this.savingsGroup()?.group;
      if (sg && sg.hidden === this.showSavings()) {
        await firstValueFrom(this.api.updateGroup(sg.id, sg.name, sg.active, !this.showSavings()));
      }
      this.saved.emit();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}

function round2(n: number): number { return Math.round(n * 100) / 100; }
