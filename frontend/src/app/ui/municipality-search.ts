import { Component, inject, input, output, signal } from '@angular/core';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../core/api.service';
import { EstvLocation, Municipality } from '../core/models';

/** Looks a place up at the Federal Tax Administration (postcode or name) and adds the chosen one. */
@Component({
  selector: 'app-municipality-search',
  imports: [TranslatePipe],
  template: `
    <form class="row" (submit)="$event.preventDefault(); search()">
      <input class="grow" [value]="query()" (input)="query.set($any($event.target).value)"
             [placeholder]="'municipalitySearch.placeholder' | translate" [attr.aria-label]="'municipalitySearch.placeholder' | translate" />
      <button type="submit" class="secondary" [disabled]="query().trim().length < 2 || busy()">{{ 'municipalitySearch.search' | translate }}</button>
    </form>
    @if (message(); as m) { <div class="banner small" [class.error]="isError()" role="status">{{ m }}</div> }
    @if (results().length > 0) {
      <ul class="plain">
        @for (l of results(); track l.locationId) {
          <li class="row">
            <span class="grow">{{ l.zip }} {{ l.city }} <span class="muted">({{ l.canton }})</span></span>
            <button type="button" class="secondary" (click)="add(l)" [disabled]="busy()">{{ 'tax.addMunicipality' | translate }}</button>
          </li>
        }
      </ul>
    }
  `,
  styles: `.plain { list-style: none; padding: 0; margin: 0; } .plain li { padding: .35rem 0; border-bottom: 1px solid var(--line); }`,
})
export class MunicipalitySearch {
  /** The year the ESTV should search for (the tax year of the scenario). Default: current year. */
  readonly year = input<number | null>(null);
  readonly added = output<Municipality>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly query = signal('');
  protected readonly results = signal<EstvLocation[]>([]);
  protected readonly message = signal<string | null>(null);
  protected readonly isError = signal(false);
  protected readonly busy = signal(false);

  protected async search(): Promise<void> {
    const q = this.query().trim();
    if (q.length < 2) { return; }
    this.busy.set(true);
    this.message.set(null);
    try {
      const found = await firstValueFrom(this.api.searchMunicipalities(q, this.year()));
      this.results.set(found);
      this.isError.set(false);
      if (found.length === 0) { this.message.set(this.translate.instant('municipalitySearch.none')); }
    } catch (e) {
      this.results.set([]);
      this.isError.set(true);
      this.message.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }

  protected async add(l: EstvLocation): Promise<void> {
    this.busy.set(true);
    try {
      const m = await firstValueFrom(this.api.addMunicipality(l.city, l.canton, l.locationId));
      this.results.set([]);
      this.query.set('');
      this.message.set(null);
      this.added.emit(m);
    } catch (e) {
      this.isError.set(true);
      this.message.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}
