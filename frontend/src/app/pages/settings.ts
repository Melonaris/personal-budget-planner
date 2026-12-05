import { Component, inject, signal } from '@angular/core';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../core/api.service';
import { DatePicker } from '../ui/date-picker';

/** Personal details (birthday). Employers are on the Lohn page, the tax inputs belong to each scenario. */
@Component({
  selector: 'app-settings',
  imports: [DatePicker, TranslatePipe],
  template: `
    <h1>{{ 'nav.settings' | translate }}</h1>
    <section class="card stack" aria-labelledby="pers-h">
      <h2 id="pers-h">{{ 'settings.personal' | translate }}</h2>
      <app-date-picker [label]="'settings.birthday' | translate" [value]="birthday()" (valueChange)="saveBirthday($event)" />
      <p class="muted small">{{ 'settings.birthdayHelp' | translate }}</p>
      @if (birthdayMessage(); as m) { <div class="banner ok small" role="status">{{ m }}</div> }
    </section>
  `,
  styles: `section { max-width: 32rem; }`,
})
export class SettingsPage {
  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);

  protected readonly birthday = signal('');
  protected readonly birthdayMessage = signal<string | null>(null);
  protected readonly splitItems = signal(false);

  constructor() {
    void this.load();
  }

  private async load(): Promise<void> {
    const personal = await firstValueFrom(this.api.personalSettings());
    this.birthday.set(personal.birthday ?? '');
    this.splitItems.set(personal.splitItems);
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
}
