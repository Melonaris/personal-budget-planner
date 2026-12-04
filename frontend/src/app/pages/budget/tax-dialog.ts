import { Component, OnInit, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { Municipality, Scenario, ScenarioBody, TaxPreviewBody, TaxRow } from '../../core/models';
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
  imports: [ReactiveFormsModule, TranslatePipe, MunicipalitySearch, TaxTableDialog],
  template: `
      <div class="stack" [formGroup]="form">
        @if (!create()) { <p class="muted small">{{ 'tax.intro' | translate: { scenario: scenario().name } }}</p> }
        <div class="municipality">
          <label class="grow">
            {{ 'tax.municipality' | translate }}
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
        <div class="form-grid">
          <label>
            {{ 'tax.partnerIncome' | translate }}
            <input type="number" min="0" step="100" formControlName="taxPartnerIncome" />
          </label>
          <label>
            {{ 'tax.wealth' | translate }}
            <input type="number" min="0" step="1000" formControlName="taxWealth" />
          </label>
        </div>
        <p class="muted small">{{ 'tax.profileHint' | translate }}</p>
      </div>

      @if (table(); as t) {
        <app-tax-table-dialog [scenarioId]="scenario().id" [municipalityName]="t.name" [query]="t.query" [saved]="t.saved"
                              (changed)="changed.emit()" (closed)="table.set(null)" />
      }
  `,
  styles: `
    .municipality { display: flex; align-items: flex-end; gap: .5rem; }
    /* quiet until hovered, so it does not compete with the form fields */
    button.table-button { flex: none; background: #fff; color: var(--muted); border-color: var(--line); font-weight: 500; }
    button.table-button:hover:not([aria-disabled='true']) { background: var(--primary-soft); color: var(--primary-dark); border-color: var(--primary); text-decoration: underline; }
    button.table-button[aria-disabled='true'] { opacity: .5; cursor: not-allowed; }
    button.table-button[aria-disabled='true']:hover { background: #fff; }
  `,
})
export class TaxSection implements OnInit {
  readonly scenario = input.required<Scenario>();
  /** The tax year as currently entered in the dialog. */
  readonly year = input.required<number>();
  /** A new scenario is being set up: `scenario` is the one it is copied from. */
  readonly create = input(false);
  readonly changed = output<void>();

  private readonly api = inject(ApiService);
  protected readonly civilStatuses = CIVIL_STATUSES;
  protected readonly denominations = DENOMINATIONS;
  protected readonly municipalities = signal<Municipality[]>([]);
  protected readonly table = signal<{ name: string; query: TaxPreviewBody; saved: boolean } | null>(null);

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
    this.municipalities.set(await firstValueFrom(this.api.municipalities()));
  }

  protected openTable(): void {
    const v = this.form.getRawValue();
    const m = this.municipalities().find((x) => x.id === v.municipalityId);
    if (!m) { return; }
    const query: TaxPreviewBody = {
      municipalityId: m.id, year: this.year(), taxCivilStatus: v.taxCivilStatus ?? 'LEDIG',
      taxDenomination: v.taxDenomination ?? 'KONFESSIONSLOS', taxChildren: v.taxChildren ?? 0,
      taxPartnerIncome: v.taxPartnerIncome ?? null, taxWealth: v.taxWealth ?? null,
    };
    const s = this.scenario();
    const saved = !this.create() && (Object.keys(query) as (keyof TaxPreviewBody)[]).every((k) => query[k] === s[k]);
    this.table.set({ name: m.name, query, saved });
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
