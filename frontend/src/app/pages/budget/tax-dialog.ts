import { Component, DestroyRef, OnChanges, OnInit, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { ChfPipe } from '../../core/chf.pipe';
import { Municipality, Scenario, ScenarioBody, TaxPreviewBody, TaxRow, TaxStatus, WealthView } from '../../core/models';
import { MunicipalitySearch } from '../../ui/municipality-search';
import { TaxTableDialog } from './tax-table-dialog';

export const CIVIL_STATUSES = ['LEDIG', 'VERHEIRATET', 'GESCHIEDEN', 'VERWITWET', 'EINGETRAGENE_PARTNERSCHAFT'];
export const DENOMINATIONS = ['KONFESSIONSLOS', 'REFORMIERT', 'ROEMISCH_KATHOLISCH', 'CHRISTKATHOLISCH', 'ANDERE'];

export function toBody(s: Scenario): ScenarioBody {
  const { id: _id, userId: _userId, isBase: _isBase, ...body } = s;
  return body;
}

/** Parses pasted lines like "40000;2621", "40000 2621" or "40'000, 2'621" into tax rows. */
export function parseTaxRows(text: string): TaxRow[] {
  const rows: TaxRow[] = [];
  for (const line of text.split(/\r?\n/)) {
    const clean = line.replace(/['’]/g, '').trim();
    if (clean === '') { continue; }
    const parts = clean.split(/[;\t ,]+/).filter((p) => p !== '');
    const income = Number(parts[0]);
    const tax = Number(parts[1]);
    if (parts.length >= 2 && Number.isFinite(income) && Number.isFinite(tax)) {
      rows.push({ income, tax });
    }
  }
  return rows;
}

/**
 * The tax inputs of ONE scenario (municipality, civil status, children, ...). A scenario with different values needs
 * its own tax table, shown by the "Steuertabelle" button. The inputs are saved together with the rest of the scenario
 * settings (see `values()`).
 */
@Component({
  selector: 'app-tax-section',
  imports: [ReactiveFormsModule, TranslatePipe, MunicipalitySearch, TaxTableDialog, ChfPipe],
  template: `
      <div class="stack" [formGroup]="form">
        <div class="municipality">
          <label class="grow">
            <span class="title">
              {{ 'tax.municipality' | translate }}
              <!-- only a visual cue: the status line below says the same in words -->
              @if (status()?.loading || status()?.queued) {
                <span class="spinner" aria-hidden="true" [title]="'tax.progress' | translate"></span>
              }
            </span>
            <select formControlName="municipalityId">
              <option [ngValue]="null">{{ 'common.choose' | translate }}</option>
              @for (m of municipalities(); track m.id) { <option [ngValue]="m.id">{{ m.name }}{{ m.canton ? ' (' + m.canton + ')' : '' }}</option> }
            </select>
          </label>
          <!-- aria-disabled instead of disabled: the tooltip must still appear -->
          <button type="button" class="table-button" [attr.aria-disabled]="form.controls.municipalityId.value === null"
                  [attr.title]="(form.controls.municipalityId.value === null ? 'tax.chooseMunicipalityFirst' : 'tax.showTable') | translate"
                  (click)="openTable()">{{ 'tax.tableTitle' | translate }}</button>
        </div>
        <!-- whether the tax data of the chosen place, year and inputs is there, and how far the fetch is -->
        @if (status(); as st) {
          <div class="fetch small" role="status">
            @if (st.state === 'OK') {
              <span class="muted">{{ 'tax.dataReady' | translate }}</span>
            } @else if (st.loading || st.queued) {
              <span>{{ (st.loading ? 'tax.statusFetching' : 'tax.statusQueued') | translate: { name: municipalityName(), fetched: st.fetched, needed: st.needed } }}</span>
              <progress [value]="st.fetched" [max]="st.needed" [attr.aria-label]="'tax.progress' | translate"></progress>
            } @else if (!st.planned) {
              <span class="muted">{{ 'tax.dataAfterSave' | translate }}</span>
            } @else if (st.error) {
              <span class="field-error">{{ 'tax.fetchError.' + st.error | translate }}</span>
            } @else {
              <span class="muted">{{ 'tax.dataIncomplete' | translate: { fetched: st.fetched, needed: st.needed } }}</span>
            }
          </div>
        }

        <app-municipality-search [year]="year()" (added)="municipalityAdded($event)" />

        <div class="form-grid">
          <label>
            {{ 'tax.civilStatus' | translate }}
            <select formControlName="taxCivilStatus">
              @for (c of civilStatuses; track c) { <option [value]="c">{{ 'civil.' + c | translate }}</option> }
            </select>
          </label>
          <label>
            {{ 'tax.denomination' | translate }}
            <select formControlName="taxDenomination">
              @for (d of denominations; track d) { <option [value]="d">{{ 'denomination.' + d | translate }}</option> }
            </select>
          </label>
          <label>
            {{ 'tax.children' | translate }}
            <input type="number" min="0" max="30" formControlName="taxChildren" />
          </label>
        </div>
        <div class="form-grid money">
          <label>
            {{ 'tax.partnerIncome' | translate }}
            <input type="number" min="0" step="100" placeholder="0" formControlName="taxPartnerIncome" />
          </label>
          <!-- the savings ledger wins; the field only counts while it has no values -->
          @if (wealth(); as w) {
            @if (w.source === 'LEDGER') {
              <div>
                {{ 'tax.wealth' | translate }}
                <p class="wealth">{{ w.exact | chf }}</p>
                <p class="muted small">{{ 'tax.wealthFromLedger' | translate: { date: swissDate(w.asOf) } }}</p>
              </div>
            } @else {
              <label>
                {{ 'tax.wealth' | translate }}
                <input type="number" min="0" step="1000" placeholder="0" formControlName="taxWealth" />
              </label>
            }
          }
        </div>
      </div>

      @if (table(); as t) {
        <app-tax-table-dialog [scenarioId]="scenario().id" [municipalityName]="t.name" [query]="t.query" [saved]="t.saved" [manual]="t.manual"
                              (changed)="changed.emit()" (closed)="table.set(null)" />
      }
  `,
  styles: `
    /* the ledger text below the wealth must not push the partner income down */
    .money { align-items: start; }
    .wealth { margin: .35rem 0 0; font-weight: 600; }
    .fetch { display: flex; flex-direction: column; gap: .25rem; }
    progress { width: 100%; height: .6rem; accent-color: var(--primary); }
    .municipality { display: flex; align-items: flex-end; gap: .5rem; }
    .title { display: flex; align-items: center; gap: .4rem; }
    /* quiet until hovered, so it does not compete with the form fields */
    button.table-button { flex: none; background: #fff; color: var(--muted); border-color: var(--line); font-weight: 500; }
    button.table-button:hover:not([aria-disabled='true']) { background: var(--primary-soft); color: var(--primary-dark); border-color: var(--primary); }
    button.table-button[aria-disabled='true'] { opacity: .5; cursor: not-allowed; }
    button.table-button[aria-disabled='true']:hover { background: #fff; }
  `,
})
export class TaxSection implements OnInit, OnChanges {
  readonly scenario = input.required<Scenario>();
  /** The tax year as currently entered in the dialog. */
  readonly year = input.required<number>();
  /** A new scenario is being set up: `scenario` is the one it is copied from. */
  readonly create = input(false);
  readonly changed = output<void>();

  private readonly api = inject(ApiService);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly status = signal<TaxStatus | null>(null);
  /** the inputs the shown status belongs to */
  private statusKey = '';
  protected readonly civilStatuses = CIVIL_STATUSES;
  protected readonly denominations = DENOMINATIONS;
  protected readonly municipalities = signal<Municipality[]>([]);
  protected readonly wealth = signal<WealthView | null>(null);
  /** the tax year the wealth was last asked for */
  private wealthYear: number | null = null;
  protected readonly table = signal<{ name: string; query: TaxPreviewBody; saved: boolean; manual: boolean } | null>(null);

  readonly form = inject(FormBuilder).group({
    municipalityId: [null as number | null],
    taxCivilStatus: ['LEDIG', Validators.required],
    taxDenomination: ['KONFESSIONSLOS', Validators.required],
    taxChildren: [0, [Validators.required, Validators.min(0), Validators.max(30)]],
    taxPartnerIncome: [null as number | null, Validators.min(0)],
    taxWealth: [null as number | null, Validators.min(0)],
  });

  async ngOnInit(): Promise<void> {
    const s = this.scenario();
    this.form.patchValue({
      municipalityId: s.municipalityId, taxCivilStatus: s.taxCivilStatus, taxDenomination: s.taxDenomination,
      taxChildren: s.taxChildren, taxPartnerIncome: s.taxPartnerIncome, taxWealth: s.taxWealth,
    });
    this.form.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => void this.loadStatus());
    // the fetch runs in the background: keep asking until the data is complete
    const timer = setInterval(() => void this.loadStatus(), 3000);
    this.destroyRef.onDestroy(() => clearInterval(timer));
    void this.loadStatus();
    void this.loadWealth();
    this.municipalities.set(await firstValueFrom(this.api.municipalities()));
  }

  ngOnChanges(): void {
    // the year is typed in the surrounding dialog; before ngOnInit the form does not hold the scenario yet
    if (this.statusKey !== '') {
      void this.loadStatus();
      void this.loadWealth();
    }
  }

  private async loadWealth(): Promise<void> {
    const year = this.year();
    if (year === this.wealthYear || year < 2000 || year > 2200) { return; }
    this.wealthYear = year;
    const wealth = await firstValueFrom(this.api.wealth(year));
    // an answer for a year that was changed meanwhile is dropped
    if (year === this.wealthYear) { this.wealth.set(wealth); }
  }

  protected swissDate(iso: string): string {
    return iso.split('-').reverse().join('.');
  }

  /** The tax inputs as entered; null without municipality or with a year that is still being typed. */
  private query(): TaxPreviewBody | null {
    const v = this.form.getRawValue();
    const year = this.year();
    if (v.municipalityId === null || year < 2000 || year > 2200) { return null; }
    return {
      municipalityId: v.municipalityId, year, taxCivilStatus: v.taxCivilStatus ?? 'LEDIG',
      taxDenomination: v.taxDenomination ?? 'KONFESSIONSLOS', taxChildren: v.taxChildren ?? 0,
      taxPartnerIncome: v.taxPartnerIncome ?? null, taxWealth: v.taxWealth ?? null,
    };
  }

  private async loadStatus(): Promise<void> {
    const query = this.query();
    const key = JSON.stringify(query);
    // complete data does not change any more
    if (key === this.statusKey && this.status()?.state === 'OK') { return; }
    if (key !== this.statusKey) { this.status.set(null); }
    this.statusKey = key;
    if (!query) { return; }
    try {
      const status = await firstValueFrom(this.api.previewTaxStatus(this.scenario().id, query));
      // an answer for inputs that were changed meanwhile is dropped
      if (key === this.statusKey) { this.status.set(status); }
    } catch {
      if (key === this.statusKey) { this.status.set(null); }
    }
  }

  protected municipalityName(): string {
    const id = this.form.controls.municipalityId.value;
    return this.municipalities().find((m) => m.id === id)?.name ?? '';
  }

  protected openTable(): void {
    const query = this.query();
    const m = this.municipalities().find((x) => x.id === query?.municipalityId);
    if (!query || !m) { return; }
    const s = this.scenario();
    const saved = !this.create() && (Object.keys(query) as (keyof TaxPreviewBody)[]).every((k) => query[k] === s[k]);
    // a place without an id of the Federal Tax Administration was entered by hand and not found there yet
    this.table.set({ name: m.name, query, saved, manual: !m.estvId });
  }

  protected municipalityAdded(m: Municipality): void {
    this.municipalities.update((list) => [...list, m].sort((x, y) => x.name.localeCompare(y.name)));
    this.form.patchValue({ municipalityId: m.id });
  }

  /** The tax inputs as part of a scenario body. */
  values(): Partial<ScenarioBody> {
    const v = this.form.getRawValue();
    return {
      municipalityId: v.municipalityId,
      taxCivilStatus: v.taxCivilStatus ?? 'LEDIG',
      taxDenomination: v.taxDenomination ?? 'KONFESSIONSLOS',
      taxChildren: v.taxChildren ?? 0,
      taxPartnerIncome: v.taxPartnerIncome ?? null,
      taxWealth: v.taxWealth ?? null,
    };
  }
}
