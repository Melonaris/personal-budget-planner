import { Component, DestroyRef, ElementRef, OnInit, afterNextRender, inject, input, output, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { EmployerView, GroupView, Scenario, ScenarioBody } from '../../core/models';
import { Modal } from '../../ui/modal';
import { TaxSection, toBody } from './tax-dialog';

/**
 * Settings of one scenario: work, taxes and showing the Sparen group (the savings details live in the Sparen section).
 * With `create` the same form sets up a new scenario, prefilled from `scenario`, which is copied.
 */
@Component({
  selector: 'app-scenario-dialog',
  imports: [Modal, ReactiveFormsModule, TranslatePipe, TaxSection],
  template: `
    <app-modal [title]="(create() ? 'scenario.new' : 'scenario.settings') | translate" (closed)="closed.emit()">
      <div class="stack" [formGroup]="form">
        <label>
          {{ 'scenario.name' | translate }}
          <input formControlName="name" maxlength="200" />
        </label>

        <hr />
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
            <select formControlName="yearFollowsCurrent">
              <option [ngValue]="true">{{ 'scenario.yearCurrent' | translate: { year: currentYear } }}</option>
              <option [ngValue]="false">{{ 'scenario.yearFixed' | translate }}</option>
            </select>
          </label>
          @if (!form.controls.yearFollowsCurrent.value) {
            <label>
              {{ 'scenario.yearNumber' | translate }}
              <input type="number" min="2000" max="2200" formControlName="year" />
            </label>
          }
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

        <hr #taxStart />
        <app-tax-section [scenario]="scenario()" [create]="create()" [year]="year()"
                         (changed)="changed.emit()" />

        @if (savingsGroup(); as sg) {
          <hr />
          <label class="switch">
            <input type="checkbox" [checked]="showSavings()" [disabled]="showSavings() && sg.items.length > 0"
                   (change)="showSavings.set($any($event.target).checked)" />{{ 'scenario.showSavings' | translate }}
          </label>
          @if (sg.items.length > 0) { <p class="muted small">{{ 'scenario.showSavingsLocked' | translate }}</p> }
        }

        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="button" (click)="save()" [disabled]="form.invalid || busy()">{{ 'common.save' | translate }}</button>
        </div>
      </div>
    </app-modal>
  `,
  styles: `hr { width: 100%; border: none; border-top: 1px solid var(--line); margin: 0; }`,
})
export class ScenarioDialog implements OnInit {
  readonly scenario = input.required<Scenario>();
  /** The Sparen group: it can be hidden here while it has no positions. */
  readonly savingsGroup = input<GroupView | null>(null);
  /** Set up a new scenario as a copy of `scenario` instead of changing it. */
  readonly create = input(false);
  /** Scroll to the tax inputs when the dialog opens. */
  readonly focusTax = input(false);
  /** Id of the newly created scenario. */
  readonly created = output<number>();
  readonly saved = output<void>();
  /** The tax table changed (import): the page reloads while the dialog stays open. */
  readonly changed = output<void>();
  private readonly tax = viewChild(TaxSection);
  private readonly taxStart = viewChild.required<ElementRef<HTMLElement>>('taxStart');
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly translate = inject(TranslateService);
  protected readonly employers = signal<EmployerView[]>([]);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly showSavings = signal(true);

  protected readonly currentYear = new Date().getFullYear();

  protected readonly form = inject(FormBuilder).group({
    name: ['', [Validators.required, Validators.maxLength(200)]],
    employerId: [null as number | null],
    yearFollowsCurrent: [true],
    year: [new Date().getFullYear(), [Validators.required, Validators.min(2000), Validators.max(2200)]],
    homeofficeDays: [0, [Validators.required, Validators.min(0), Validators.max(5)]],
    holidayWeeks: [5, [Validators.required, Validators.min(0), Validators.max(52)]],
    thresholdPercent: [20, [Validators.required, Validators.min(0), Validators.max(100)]],
    marginPercent: [3, [Validators.required, Validators.min(0), Validators.max(100)]],
  });

  constructor() {
    // after the modal has opened (it does so in its own afterNextRender)
    afterNextRender(() => setTimeout(() => {
      if (this.focusTax()) { this.taxStart().nativeElement.scrollIntoView({ block: 'start' }); }
    }));
  }

  async ngOnInit(): Promise<void> {
    const s = this.scenario();
    this.showSavings.set(!(this.savingsGroup()?.group.hidden ?? false));
    this.form.patchValue({
      name: this.create() ? '' : s.name, employerId: s.employerId,
      yearFollowsCurrent: this.create() || s.yearFollowsCurrent,
      year: this.create() ? this.currentYear : s.year, homeofficeDays: s.homeofficeDays,
      holidayWeeks: s.holidayWeeks, thresholdPercent: round2(s.savingsThreshold * 100),
      marginPercent: round2(s.safetyMargin * 100),
    });
    // the number of a fixed year only counts (and is only checked) while "fixed" is chosen
    const toggleYear = (follows: boolean | null) =>
      follows ? this.form.controls.year.disable() : this.form.controls.year.enable();
    toggleYear(this.form.controls.yearFollowsCurrent.value);
    this.form.controls.yearFollowsCurrent.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(toggleYear);
    if (s.isBase && !this.create()) {
      this.form.controls.name.disable(); // the base scenario "Monatsbudget" keeps its name
    }
    this.employers.set(await firstValueFrom(this.api.employers()));
  }

  /** The year the scenario would be calculated with, as entered. */
  protected year(): number {
    const v = this.form.getRawValue();
    return v.yearFollowsCurrent ? this.currentYear : v.year ?? this.scenario().year;
  }

  async save(): Promise<void> {
    const v = this.form.getRawValue();
    const s = this.scenario();
    const body: ScenarioBody = {
      ...toBody(s),
      ...(this.tax()?.values() ?? {}),
      name: s.isBase && !this.create() ? s.name : (v.name ?? '').trim(),
      employerId: v.employerId ?? null,
      year: this.year(),
      yearFollowsCurrent: v.yearFollowsCurrent ?? true,
      homeofficeDays: v.homeofficeDays ?? 0,
      holidayWeeks: v.holidayWeeks ?? 0,
      savingsThreshold: (v.thresholdPercent ?? 20) / 100,
      safetyMargin: (v.marginPercent ?? 3) / 100,
    };
    this.busy.set(true);
    this.error.set(null);
    try {
      if (this.create()) {
        const hidden = this.savingsGroup() ? !this.showSavings() : null;
        const { id } = await firstValueFrom(this.api.createScenario(body.name, s.id, body, hidden));
        this.created.emit(id);
        return;
      }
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
