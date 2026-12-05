import { Component, inject, input, output, signal } from '@angular/core';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../core/api.service';
import { EstvLocation, Municipality } from '../core/models';

/** Looks a place up at the Federal Tax Administration (postcode or name) and adds the chosen one, or takes it by hand. */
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
      <!-- picking a place adds it and selects it as the tax municipality -->
      <ul class="results" [attr.aria-label]="'municipalitySearch.results' | translate">
        @for (l of results(); track $index) {
          <li>
            <button type="button" (click)="add(l)" [disabled]="busy()">
              {{ l.zip }} {{ l.city }} <span class="muted">({{ l.canton }})</span>
            </button>
          </li>
        }
      </ul>
    }
    <!-- the fallback, offered once a search found nothing or the Federal Tax Administration could not be asked -->
    @if (notFound()) {
      <button type="button" class="link manual-toggle" [attr.aria-expanded]="manual()" (click)="manual.set(!manual())">
        {{ 'municipalitySearch.manual' | translate }}
      </button>
      @if (manual()) {
        <form class="row panel" (submit)="$event.preventDefault(); addByHand()">
          <input class="grow" maxlength="200" [value]="name()" (input)="name.set($any($event.target).value)"
                 [placeholder]="'tax.newMunicipalityPlaceholder' | translate" [attr.aria-label]="'tax.newMunicipalityPlaceholder' | translate" />
          <input class="canton" maxlength="2" placeholder="SG" [value]="canton()" (input)="canton.set($any($event.target).value)"
                 [attr.aria-label]="'municipalitySearch.canton' | translate" />
          <button type="submit" class="secondary" [disabled]="name().trim() === '' || busy()">{{ 'tax.addMunicipality' | translate }}</button>
        </form>
      }
    }
  `,
  styles: `
    /* room between the search field, the answer and the entry by hand (also for the focus outline) */
    :host { display: flex; flex-direction: column; gap: .75rem; }
    .results { list-style: none; padding: 0; margin: 0; max-height: 15rem; overflow-y: auto; border: 1px solid var(--line); border-radius: 10px; }
    .results li + li { border-top: 1px solid var(--line); }
    .results button { width: 100%; justify-content: flex-start; background: #fff; color: var(--text); border: none; border-radius: 0; font-weight: 500; text-align: left; }
    .results button:hover:not(:disabled) { background: var(--primary-soft); color: var(--primary-dark); }
    .results button:focus-visible { outline-offset: -3px; }
    .canton { width: 4.5rem; flex: none; text-transform: uppercase; }
    .manual-toggle { align-self: flex-start; margin-top: -.25rem; }
  `,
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
  protected readonly name = signal('');
  protected readonly canton = signal('');
  /** The last search did not lead to a place. */
  protected readonly notFound = signal(false);
  /** The entry by hand is open. */
  protected readonly manual = signal(false);

  protected async search(): Promise<void> {
    const q = this.query().trim();
    if (q.length < 2) { return; }
    this.busy.set(true);
    this.message.set(null);
    this.notFound.set(false);
    this.manual.set(false);
    try {
      const found = await firstValueFrom(this.api.searchMunicipalities(q, this.year()));
      this.results.set(found);
      this.isError.set(false);
      if (found.length === 0) {
        this.notFound.set(true);
        this.message.set(this.translate.instant('municipalitySearch.none'));
      }
    } catch (e) {
      this.results.set([]);
      this.isError.set(true);
      this.message.set(this.translate.instant('error.' + errorCode(e)));
      // searching too fast is no reason to type the place by hand
      this.notFound.set(errorCode(e) !== 'SEARCH_TOO_FAST');
    } finally {
      this.busy.set(false);
    }
  }

  protected add(l: EstvLocation): Promise<void> {
    return this.save(l.city, l.canton, l.locationId);
  }

  protected async addByHand(): Promise<void> {
    const name = this.name().trim();
    if (name === '') { return; }
    await this.save(name, this.canton().trim().toUpperCase() || null, null);
  }

  private async save(city: string, canton: string | null, estvId: string | null): Promise<void> {
    this.busy.set(true);
    try {
      const m = await firstValueFrom(this.api.addMunicipality(city, canton, estvId));
      this.results.set([]);
      this.query.set('');
      this.name.set('');
      this.canton.set('');
      this.manual.set(false);
      this.notFound.set(false);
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
