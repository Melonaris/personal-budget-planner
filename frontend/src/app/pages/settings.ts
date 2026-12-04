import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../core/api.service';
import { EmployerView, Municipality, WealthView, YearSettings } from '../core/models';
import { MunicipalitySearch } from '../ui/municipality-search';
import { NameDialog } from '../ui/name-dialog';

const round4 = (n: number) => Math.round(n * 10000) / 10000;

/** Employers with yearly salary and deduction rates, and the list of tax municipalities. */
@Component({
  selector: 'app-settings',
  imports: [ReactiveFormsModule, TranslatePipe, NameDialog, MunicipalitySearch],
  template: `
    <h1>{{ 'nav.settings' | translate }}</h1>
    <div class="cols">
      <section class="card stack" aria-labelledby="emp-h">
        <h2 id="emp-h">{{ 'settings.employers' | translate }}</h2>
        <p class="muted small">{{ 'settings.employersHelp' | translate }}</p>
        <div class="row">
          <label class="grow">
            <span class="hidden-visually">{{ 'settings.employer' | translate }}</span>
            <select [value]="employerId() ?? ''" (change)="selectEmployer($any($event.target).value)">
              @for (e of employers(); track e.employer.id) { <option [value]="e.employer.id" [selected]="e.employer.id === employerId()">{{ e.employer.name }}</option> }
            </select>
          </label>
          <button type="button" class="secondary" (click)="newEmployer.set(true)">{{ 'settings.addEmployer' | translate }}</button>
        </div>

        @if (current(); as cur) {
          <form class="stack" [formGroup]="form" (ngSubmit)="save()">
            <div class="form-grid">
              <label>
                {{ 'settings.year' | translate }}
                <input type="number" min="2000" max="2200" [value]="year()" (change)="setYear(+$any($event.target).value)" />
              </label>
              <label>
                {{ 'settings.baseGross' | translate }}
                <input type="number" inputmode="decimal" min="0" step="50" formControlName="baseGrossMonthly" />
              </label>
            </div>
            <div class="row">
              <label class="switch"><input type="checkbox" formControlName="hasThirteenthSalary" />{{ 'settings.thirteenth' | translate }}</label>
            </div>
            <div class="form-grid">
              <label>
                {{ 'settings.payments' | translate }}
                <input type="number" min="1" max="26" formControlName="paymentsPerYear" />
              </label>
              <label>
                {{ 'settings.pk' | translate }}
                <input type="number" inputmode="decimal" min="0" step="1" formControlName="pkMonthly" />
              </label>
            </div>
            <p class="muted small">{{ 'settings.paymentsHelp' | translate }}</p>
            <div class="form-grid">
              <label>{{ 'settings.ahv' | translate }}<input type="number" min="0" max="100" step="0.001" formControlName="ahvPercent" /></label>
              <label>{{ 'settings.alv' | translate }}<input type="number" min="0" max="100" step="0.001" formControlName="alvPercent" /></label>
              <label>{{ 'settings.nbu' | translate }}<input type="number" min="0" max="100" step="0.0001" formControlName="nbuPercent" /></label>
            </div>
            <label>
              {{ 'item.note' | translate }}
              <input formControlName="notes" />
            </label>
            @if (message(); as m) { <div class="banner" [class.ok]="messageOk()" [class.error]="!messageOk()" role="status">{{ m }}</div> }
            <div class="row">
              <button type="submit" [disabled]="form.invalid || busy()">{{ 'common.save' | translate }}</button>
              <span class="grow"></span>
              <button type="button" class="danger" (click)="deleteEmployer(cur.employer.id, cur.employer.name)">{{ 'settings.deleteEmployer' | translate }}</button>
            </div>
          </form>
        } @else {
          <p class="banner warn">{{ 'settings.noEmployer' | translate }}</p>
        }
      </section>

      <section class="card stack" aria-labelledby="pers-h">
        <h2 id="pers-h">{{ 'settings.personal' | translate }}</h2>
        <label>
          {{ 'settings.birthday' | translate }}
          <input type="date" [value]="birthday()" (change)="saveBirthday($any($event.target).value)" />
        </label>
        <p class="muted small">{{ 'settings.birthdayHelp' | translate }}</p>
        @if (birthdayMessage(); as m) { <div class="banner ok small" role="status">{{ m }}</div> }

        <label class="switch"><input type="checkbox" [checked]="splitItems()" (change)="saveSplitItems($any($event.target).checked)" />{{ 'settings.split' | translate }}</label>
        <p class="muted small">{{ 'settings.splitHelp' | translate }}</p>
        @if (splitMessage(); as m) { <div class="banner ok small" role="status">{{ m }}</div> }

        <h3>{{ 'settings.wealthTitle' | translate }}</h3>
        <p class="muted small">{{ 'settings.wealthHelp' | translate }}</p>
        <label>
          {{ 'settings.wealthYear' | translate }}
          <input type="number" min="2000" max="2200" [value]="wealthYear()" (change)="setWealthYear(+$any($event.target).value)" />
        </label>
        @if (wealth(); as w) {
          <p class="small">
            {{ 'settings.wealthAsOf' | translate: { date: w.asOf } }}<br />
            {{ 'settings.wealthTotal' | translate: { amount: w.exact, rounded: w.rounded } }}<br />
            {{ 'settings.wealthSource' | translate: { source: ('tax.source.' + w.source | translate) } }}
          </p>
          <form class="row" (submit)="$event.preventDefault(); saveInvestment()">
            <label class="grow">
              {{ 'settings.investmentOverride' | translate }}
              <input type="number" min="0" step="100" [value]="investmentInput()" (input)="investmentInput.set($any($event.target).value)" />
            </label>
            <button type="submit" class="secondary" [disabled]="investmentInput() === ''">{{ 'common.save' | translate }}</button>
          </form>
          @if (w.investmentOverride !== null) {
            <div class="row"><button type="button" class="secondary" (click)="removeInvestment()">{{ 'settings.investmentOverrideRemove' | translate }}</button></div>
          }
        }
      </section>

      <section class="card stack" aria-labelledby="mun-h">
        <h2 id="mun-h">{{ 'settings.municipalities' | translate }}</h2>
        <ul class="plain">
          @for (m of municipalities(); track m.id) { <li>{{ m.name }} @if (m.canton) { <span class="muted">({{ m.canton }})</span> }</li> }
        </ul>
        <app-municipality-search (added)="load()" />
        <details>
          <summary>{{ 'municipalitySearch.manual' | translate }}</summary>
        <form class="row" [formGroup]="munForm" (ngSubmit)="addMunicipality()">
          <input class="grow" formControlName="name" [placeholder]="'tax.newMunicipalityPlaceholder' | translate" [attr.aria-label]="'tax.newMunicipalityPlaceholder' | translate" />
          <input class="canton" formControlName="canton" maxlength="2" placeholder="SG" [attr.aria-label]="'settings.canton' | translate" />
          <button type="submit" class="secondary" [disabled]="munForm.invalid">{{ 'tax.addMunicipality' | translate }}</button>
        </form>
        </details>
        <p class="muted small">{{ 'settings.municipalitiesHelp' | translate }}</p>
      </section>
    </div>

    @if (newEmployer()) {
      <app-name-dialog [title]="'settings.addEmployer' | translate" [label]="'settings.employerName' | translate"
                       (submitted)="createEmployer($event)" (cancelled)="newEmployer.set(false)" />
    }
  `,
  styles: `
    .cols { display: grid; gap: 1rem; grid-template-columns: 1fr; align-items: start; }
    @media (min-width: 900px) { .cols { grid-template-columns: 2fr 1fr; } }
    .plain { list-style: none; padding: 0; margin: 0; }
    .plain li { padding: .45rem 0; border-bottom: 1px solid var(--line); }
    .canton { width: 4.5rem; flex: none; text-transform: uppercase; }
  `,
})
export class SettingsPage {
  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  private readonly fb = inject(FormBuilder);

  protected readonly employers = signal<EmployerView[]>([]);
  protected readonly municipalities = signal<Municipality[]>([]);
  protected readonly employerId = signal<number | null>(null);
  protected readonly year = signal(new Date().getFullYear());
  protected readonly newEmployer = signal(false);
  protected readonly busy = signal(false);
  protected readonly message = signal<string | null>(null);
  protected readonly messageOk = signal(false);
  protected readonly birthday = signal('');
  protected readonly birthdayMessage = signal<string | null>(null);
  protected readonly splitItems = signal(false);
  protected readonly splitMessage = signal<string | null>(null);
  protected readonly wealthYear = signal(new Date().getFullYear());
  protected readonly wealth = signal<WealthView | null>(null);
  protected readonly investmentInput = signal('');

  protected readonly current = computed(() => this.employers().find((e) => e.employer.id === this.employerId()) ?? null);

  protected readonly form = this.fb.nonNullable.group({
    baseGrossMonthly: [0, [Validators.required, Validators.min(0)]],
    hasThirteenthSalary: [false],
    paymentsPerYear: [12, [Validators.required, Validators.min(1), Validators.max(26)]],
    ahvPercent: [5.3, [Validators.required, Validators.min(0), Validators.max(100)]],
    alvPercent: [1.1, [Validators.required, Validators.min(0), Validators.max(100)]],
    nbuPercent: [0.2425, [Validators.required, Validators.min(0), Validators.max(100)]],
    pkMonthly: [0, [Validators.required, Validators.min(0)]],
    notes: [''],
  });

  protected readonly munForm = this.fb.nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(200)]],
    canton: [''],
  });

  constructor() {
    void this.load();
  }

  protected async load(selectId?: number): Promise<void> {
    const [employers, municipalities] = await Promise.all([
      firstValueFrom(this.api.employers()), firstValueFrom(this.api.municipalities()),
    ]);
    this.employers.set(employers);
    this.municipalities.set(municipalities);
    const personal = await firstValueFrom(this.api.personalSettings());
    this.birthday.set(personal.birthday ?? '');
    this.splitItems.set(personal.splitItems);
    await this.loadWealth();
    const id = selectId ?? this.employerId();
    this.employerId.set(employers.find((e) => e.employer.id === id)?.employer.id ?? employers[0]?.employer.id ?? null);
    this.fillForm();
  }

  private async loadWealth(): Promise<void> {
    const w = await firstValueFrom(this.api.wealth(this.wealthYear()));
    this.wealth.set(w);
    this.investmentInput.set(w.investmentOverride === null ? '' : String(w.investmentOverride));
  }

  protected async saveBirthday(value: string): Promise<void> {
    this.birthdayMessage.set(null);
    try {
      await firstValueFrom(this.api.savePersonalSettings(value === '' ? null : value, this.splitItems()));
      this.birthday.set(value);
      this.birthdayMessage.set(this.translate.instant('settings.birthdaySaved'));
    } catch (e) {
      this.birthdayMessage.set(this.translate.instant('error.' + errorCode(e)));
    }
  }

  protected async saveSplitItems(checked: boolean): Promise<void> {
    this.splitMessage.set(null);
    try {
      await firstValueFrom(this.api.savePersonalSettings(this.birthday() === '' ? null : this.birthday(), checked));
      this.splitItems.set(checked);
      this.splitMessage.set(this.translate.instant('settings.splitSaved'));
    } catch (e) {
      this.splitMessage.set(this.translate.instant('error.' + errorCode(e)));
    }
  }

  protected async setWealthYear(year: number): Promise<void> {
    if (Number.isFinite(year) && year >= 2000 && year <= 2200) {
      this.wealthYear.set(year);
      await this.loadWealth();
    }
  }

  protected async saveInvestment(): Promise<void> {
    const value = Number(this.investmentInput());
    if (!Number.isFinite(value) || value < 0) { return; }
    this.wealth.set(await firstValueFrom(this.api.setInvestment(this.wealthYear(), value)));
  }

  protected async removeInvestment(): Promise<void> {
    this.wealth.set(await firstValueFrom(this.api.deleteInvestment(this.wealthYear())));
    this.investmentInput.set('');
  }

  protected selectEmployer(value: string): void {
    this.employerId.set(Number(value));
    this.fillForm();
  }

  protected setYear(year: number): void {
    if (Number.isFinite(year)) {
      this.year.set(year);
      this.fillForm();
    }
  }

  /** Loads the settings of the chosen year; for a new year it starts from the latest known year. */
  private fillForm(): void {
    this.message.set(null);
    const cur = this.current();
    if (!cur) { return; }
    const exact = cur.years.find((y) => y.year === this.year());
    const base: YearSettings | undefined = exact ?? [...cur.years].sort((a, b) => b.year - a.year)[0];
    if (!base) { return; }
    this.form.setValue({
      baseGrossMonthly: base.baseGrossMonthly, hasThirteenthSalary: base.hasThirteenthSalary,
      paymentsPerYear: base.paymentsPerYear, ahvPercent: round4(base.ahvRate * 100),
      alvPercent: round4(base.alvRate * 100), nbuPercent: round4(base.nbuRate * 100),
      pkMonthly: base.pkMonthly, notes: base.notes ?? '',
    });
  }

  protected async save(): Promise<void> {
    const cur = this.current();
    if (!cur) { return; }
    const v = this.form.getRawValue();
    this.busy.set(true);
    try {
      await firstValueFrom(this.api.saveYear(cur.employer.id, this.year(), {
        baseGrossMonthly: v.baseGrossMonthly, hasThirteenthSalary: v.hasThirteenthSalary,
        paymentsPerYear: v.paymentsPerYear, ahvRate: round6(v.ahvPercent / 100), alvRate: round6(v.alvPercent / 100),
        nbuRate: round6(v.nbuPercent / 100), pkMonthly: v.pkMonthly, notes: v.notes.trim() === '' ? null : v.notes.trim(),
      }));
      await this.load(cur.employer.id);
      this.messageOk.set(true);
      this.message.set(this.translate.instant('settings.saved', { year: this.year() }));
    } catch (e) {
      this.messageOk.set(false);
      this.message.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }

  protected async createEmployer(name: string): Promise<void> {
    const e = await firstValueFrom(this.api.addEmployer(name));
    this.newEmployer.set(false);
    await this.load(e.id);
  }

  protected async deleteEmployer(id: number, name: string): Promise<void> {
    if (!confirm(this.translate.instant('settings.confirmDeleteEmployer', { name }))) { return; }
    await firstValueFrom(this.api.deleteEmployer(id));
    this.employerId.set(null);
    await this.load();
  }

  protected async addMunicipality(): Promise<void> {
    const v = this.munForm.getRawValue();
    await firstValueFrom(this.api.addMunicipality(v.name.trim(), v.canton.trim() === '' ? null : v.canton.trim().toUpperCase()));
    this.munForm.reset();
    await this.load();
  }
}

function round6(n: number): number { return Math.round(n * 1_000_000) / 1_000_000; }
