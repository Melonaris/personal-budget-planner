import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { Account, EmployerView, Scenario, ScenarioBody, Target, TargetBody } from '../../core/models';
import { Modal } from '../../ui/modal';
import { toBody } from './tax-dialog';

interface TargetRowState { name: string; sharePercent: number; emergencyFund: boolean; accountId: number | null }

/** Settings of one scenario: salary source, home office/holidays, savings plan and the savings split. */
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
        <fieldset class="jobs stack">
          <legend>{{ 'scenario.extraJobs' | translate }}</legend>
          @for (id of extraJobs(); track $index) {
            <div class="row">
              <select class="grow" [attr.aria-label]="'scenario.extraJob' | translate" (change)="setJob($index, $any($event.target).value)">
                <option value="">{{ 'common.choose' | translate }}</option>
                @for (e of jobChoices($index); track e.employer.id) {
                  <option [value]="e.employer.id" [selected]="e.employer.id === id">{{ e.employer.name }}</option>
                }
              </select>
              <button type="button" class="secondary" (click)="removeJob($index)">{{ 'common.delete' | translate }}</button>
            </div>
          }
          <div class="row">
            <button type="button" class="secondary" (click)="addJob()" [disabled]="!form.controls.employerId.value || extraJobs().length >= 5">
              {{ 'scenario.addJob' | translate }}
            </button>
          </div>
          <p class="muted small">{{ 'scenario.jobsHelp' | translate }}</p>
        </fieldset>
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

        <h3>{{ 'scenario.savingsPlan' | translate }}</h3>
        <div class="form-grid">
          <label>
            {{ 'scenario.pillar3a' | translate }}
            <input type="number" min="0" step="10" formControlName="pillar3aYearly" />
          </label>
          <label>
            {{ 'scenario.emergencyMonths' | translate }}
            <input type="number" min="0" max="120" formControlName="emergencyMonths" />
          </label>
          <label>
            {{ 'scenario.emergencyBalance' | translate }}
            <input type="number" min="0" step="10" formControlName="emergencyBalance" />
            @if (emergencyFromLedger()) { <span class="muted small">{{ 'scenario.balanceFromLedger' | translate }}</span> }
          </label>
        </div>

        <h3>{{ 'scenario.split' | translate }}</h3>
        <p class="muted small">{{ 'scenario.splitHelp' | translate }}</p>
        @for (t of targets(); track $index) {
          <div class="row target">
            <input class="grow" [value]="t.name" (input)="setTarget($index, 'name', $any($event.target).value)"
                   [attr.aria-label]="'scenario.targetName' | translate" />
            <input class="share" type="number" min="0" max="100" step="1" [value]="t.sharePercent"
                   (input)="setTarget($index, 'sharePercent', +$any($event.target).value)"
                   [attr.aria-label]="'scenario.targetShare' | translate" />
            <span>%</span>
            <select class="acct" [attr.aria-label]="'item.account' | translate"
                    (change)="setTarget($index, 'accountId', $any($event.target).value === '' ? null : +$any($event.target).value)">
              <option value="" [selected]="t.accountId === null">{{ 'item.noAccount' | translate }}</option>
              @for (a of accounts(); track a.id) { <option [value]="a.id" [selected]="t.accountId === a.id">{{ a.name }}</option> }
            </select>
            <label class="switch"><input type="checkbox" [checked]="t.emergencyFund"
                   (change)="setTarget($index, 'emergencyFund', $any($event.target).checked)" />{{ 'scenario.emergencyFund' | translate }}</label>
            <button type="button" class="icon" (click)="removeTarget($index)" [attr.aria-label]="'common.delete' | translate">×</button>
          </div>
        }
        <div class="row">
          <button type="button" class="secondary" (click)="addTarget()">{{ 'scenario.addTarget' | translate }}</button>
          <span class="grow"></span>
          <span class="chip" [class.ok]="shareSum() === 100" [class.bad]="shareSum() !== 100 && targets().length > 0">{{ 'scenario.sum' | translate }}: {{ shareSum() }} %</span>
        </div>

        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="form.invalid || busy() || !sharesOk()">{{ 'common.save' | translate }}</button>
        </div>
      </form>
    </app-modal>
  `,
  styles: `.share { width: 5.5rem; flex: none; } .acct { width: 11rem; flex: none; } .target { gap: .4rem; }`,
})
export class ScenarioDialog implements OnInit {
  readonly scenario = input.required<Scenario>();
  readonly savedTargets = input.required<Target[]>();
  /** true if the savings ledger tracks the emergency fund: the value there wins, so the field is locked */
  readonly emergencyFromLedger = input(false);
  /** employers of the further jobs of this scenario */
  readonly extraEmployerIds = input<number[]>([]);
  readonly saved = output<void>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly employers = signal<EmployerView[]>([]);
  protected readonly accounts = signal<Account[]>([]);
  protected readonly targets = signal<TargetRowState[]>([]);
  protected readonly extraJobs = signal<(number | null)[]>([]);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly shareSum = computed(() =>
    Math.round(this.targets().reduce((sum, t) => sum + (Number(t.sharePercent) || 0), 0) * 100) / 100);
  protected readonly sharesOk = computed(() => this.targets().length === 0 || this.shareSum() === 100);

  protected readonly form = inject(FormBuilder).group({
    name: ['', [Validators.required, Validators.maxLength(200)]],
    employerId: [null as number | null],
    year: [2026, [Validators.required, Validators.min(2000), Validators.max(2200)]],
    homeofficeDays: [0, [Validators.required, Validators.min(0), Validators.max(5)]],
    holidayWeeks: [5, [Validators.required, Validators.min(0), Validators.max(52)]],
    thresholdPercent: [20, [Validators.required, Validators.min(0), Validators.max(100)]],
    marginPercent: [3, [Validators.required, Validators.min(0), Validators.max(100)]],
    pillar3aYearly: [0, [Validators.required, Validators.min(0)]],
    emergencyMonths: [6, [Validators.required, Validators.min(0), Validators.max(120)]],
    emergencyBalance: [0, [Validators.required, Validators.min(0)]],
  });

  async ngOnInit(): Promise<void> {
    const s = this.scenario();
    this.form.patchValue({
      name: s.name, employerId: s.employerId, year: s.year, homeofficeDays: s.homeofficeDays,
      holidayWeeks: s.holidayWeeks, thresholdPercent: round2(s.savingsThreshold * 100),
      marginPercent: round2(s.safetyMargin * 100), pillar3aYearly: s.pillar3aYearly,
      emergencyMonths: s.emergencyMonths, emergencyBalance: s.emergencyBalance,
    });
    this.extraJobs.set([...this.extraEmployerIds()]);
    if (this.emergencyFromLedger()) {
      this.form.controls.emergencyBalance.disable();
    }
    if (s.isBase) {
      this.form.controls.name.disable(); // the base scenario "Monatsbudget" keeps its name
    }
    this.targets.set(this.savedTargets().map((t) => ({
      name: t.name, sharePercent: round2(t.share * 100), emergencyFund: t.emergencyFund, accountId: t.accountId,
    })));
    this.employers.set(await firstValueFrom(this.api.employers()));
    this.accounts.set(await firstValueFrom(this.api.accounts()));
  }

  protected setTarget<K extends keyof TargetRowState>(index: number, key: K, value: TargetRowState[K]): void {
    this.targets.update((list) => list.map((t, i) => {
      if (i !== index) {
        // only one emergency fund
        return key === 'emergencyFund' && value === true ? { ...t, emergencyFund: false } : t;
      }
      return { ...t, [key]: value };
    }));
  }

  protected addTarget(): void {
    this.targets.update((list) => [...list, { name: '', sharePercent: 0, emergencyFund: false, accountId: null }]);
  }

  protected removeTarget(index: number): void {
    this.targets.update((list) => list.filter((_, i) => i !== index));
  }

  /** Employers that can still be picked for job number `index`: not the main job, not another extra job. */
  protected jobChoices(index: number): EmployerView[] {
    const taken = new Set<number | null>([this.form.controls.employerId.value, ...this.extraJobs().filter((_, i) => i !== index)]);
    return this.employers().filter((e) => !taken.has(e.employer.id));
  }

  protected addJob(): void {
    this.extraJobs.update((list) => [...list, null]);
  }

  protected setJob(index: number, value: string): void {
    this.extraJobs.update((list) => list.map((id, i) => (i === index ? (value === '' ? null : Number(value)) : id)));
  }

  protected removeJob(index: number): void {
    this.extraJobs.update((list) => list.filter((_, i) => i !== index));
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
      pillar3aYearly: v.pillar3aYearly ?? 0,
      emergencyMonths: v.emergencyMonths ?? 6,
      emergencyBalance: v.emergencyBalance ?? s.emergencyBalance,
      extraEmployerIds: this.extraJobs().filter((id): id is number => id !== null),
    };
    const targets: TargetBody[] = this.targets()
      .filter((t) => t.name.trim() !== '')
      .map((t) => ({ name: t.name.trim(), share: round6((Number(t.sharePercent) || 0) / 100), emergencyFund: t.emergencyFund, accountId: t.accountId }));
    this.busy.set(true);
    this.error.set(null);
    try {
      await firstValueFrom(this.api.updateScenario(s.id, body));
      await firstValueFrom(this.api.saveTargets(s.id, targets));
      this.saved.emit();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}

function round2(n: number): number { return Math.round(n * 100) / 100; }
function round6(n: number): number { return Math.round(n * 1_000_000) / 1_000_000; }
