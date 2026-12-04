import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../core/api.service';
import { Municipality, WealthView } from '../core/models';
import { MunicipalitySearch } from '../ui/municipality-search';

/** Personal details (birthday, wealth for the taxes) and the list of tax municipalities. Employers are on the Lohn page. */
@Component({
  selector: 'app-settings',
  imports: [ReactiveFormsModule, TranslatePipe, MunicipalitySearch],
  template: `
    <h1>{{ 'nav.settings' | translate }}</h1>
    <div class="cols">
      <section class="card stack" aria-labelledby="pers-h">
        <h2 id="pers-h">{{ 'settings.personal' | translate }}</h2>
        <label>
          {{ 'settings.birthday' | translate }}
          <input type="date" [value]="birthday()" (change)="saveBirthday($any($event.target).value)" />
        </label>
        <p class="muted small">{{ 'settings.birthdayHelp' | translate }}</p>
        @if (birthdayMessage(); as m) { <div class="banner ok small" role="status">{{ m }}</div> }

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
  `,
  styles: `
    .cols { display: grid; gap: 1rem; grid-template-columns: 1fr; align-items: start; }
    @media (min-width: 900px) { .cols { grid-template-columns: 1fr 1fr; } }
    .plain { list-style: none; padding: 0; margin: 0; }
    .plain li { padding: .45rem 0; border-bottom: 1px solid var(--line); }
    .canton { width: 4.5rem; flex: none; text-transform: uppercase; }
  `,
})
export class SettingsPage {
  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  private readonly fb = inject(FormBuilder);

  protected readonly municipalities = signal<Municipality[]>([]);
  protected readonly birthday = signal('');
  protected readonly birthdayMessage = signal<string | null>(null);
  protected readonly splitItems = signal(false);
  protected readonly wealthYear = signal(new Date().getFullYear());
  protected readonly wealth = signal<WealthView | null>(null);

  protected readonly munForm = this.fb.nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(200)]],
    canton: [''],
  });

  constructor() {
    void this.load();
  }

  protected async load(): Promise<void> {
    this.municipalities.set(await firstValueFrom(this.api.municipalities()));
    const personal = await firstValueFrom(this.api.personalSettings());
    this.birthday.set(personal.birthday ?? '');
    this.splitItems.set(personal.splitItems);
    await this.loadWealth();
  }

  private async loadWealth(): Promise<void> {
    const w = await firstValueFrom(this.api.wealth(this.wealthYear()));
    this.wealth.set(w);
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

  protected async setWealthYear(year: number): Promise<void> {
    if (Number.isFinite(year) && year >= 2000 && year <= 2200) {
      this.wealthYear.set(year);
      await this.loadWealth();
    }
  }

  protected async addMunicipality(): Promise<void> {
    const v = this.munForm.getRawValue();
    await firstValueFrom(this.api.addMunicipality(v.name.trim(), v.canton.trim() === '' ? null : v.canton.trim().toUpperCase()));
    this.munForm.reset();
    await this.load();
  }
}

