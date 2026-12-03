import { Component, OnDestroy, OnInit, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { Municipality, Scenario, ScenarioBody, TaxRow, TaxStatus } from '../../core/models';
import { Modal } from '../../ui/modal';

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
 * The tax inputs of ONE scenario (civil status, children, ...) and its tax table.
 * A scenario with different values needs its own table, so everything here is saved on the scenario.
 */
@Component({
  selector: 'app-tax-dialog',
  imports: [Modal, ReactiveFormsModule, TranslatePipe],
  template: `
    <app-modal [title]="'tax.title' | translate" (closed)="closed.emit()">
      <p class="muted small">{{ 'tax.intro' | translate: { scenario: scenario().name } }}</p>
      <form class="stack" [formGroup]="form" (ngSubmit)="save()">
        <label>
          {{ 'tax.municipality' | translate }}
          <select formControlName="municipalityId">
            <option [ngValue]="null">{{ 'common.choose' | translate }}</option>
            @for (m of municipalities(); track m.id) { <option [ngValue]="m.id">{{ m.name }}{{ m.canton ? ' (' + m.canton + ')' : '' }}</option> }
          </select>
        </label>
        <div class="row">
          <input class="grow" [value]="newMunicipality()" (input)="newMunicipality.set($any($event.target).value)"
                 [placeholder]="'tax.newMunicipalityPlaceholder' | translate" [attr.aria-label]="'tax.newMunicipalityPlaceholder' | translate" />
          <button type="button" class="secondary" (click)="addMunicipality()" [disabled]="newMunicipality().trim() === ''">{{ 'tax.addMunicipality' | translate }}</button>
        </div>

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
        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="form.invalid || busy()">{{ 'common.save' | translate }}</button>
        </div>
      </form>

      <hr />
      <h3>{{ 'tax.tableTitle' | translate }}</h3>
      @if (tableRows() === null) {
        <p class="muted small">{{ 'tax.chooseMunicipalityFirst' | translate }}</p>
      } @else if (tableRows()!.length === 0) {
        @if (status(); as st) {
          @if (st.state === 'ESTIMATE') {
            <div class="banner warn">{{ 'tax.statusEstimate' | translate: { year: st.estimatedFrom } }}</div>
          } @else {
            <div class="banner warn">{{ 'tax.noTable' | translate }}</div>
          }
          @if (st.fetched > 0) {
            <p class="small">{{ 'tax.statusFetching' | translate: { fetched: st.fetched, needed: st.needed } }}</p>
          }
          @if (st.error) { <div class="banner error small" role="alert">{{ 'tax.fetchError.' + st.error | translate }}</div> }
          @if (st.age !== null && st.wealth !== null && st.wealthSource !== null) {
            <p class="muted small">{{ 'tax.statusInputs' | translate: { age: st.age, wealth: st.wealth, source: ('tax.source.' + st.wealthSource | translate) } }}</p>
          }
          <div class="row">
            <button type="button" class="secondary" (click)="retry()" [disabled]="busy()">{{ 'tax.retry' | translate }}</button>
          </div>
          @if (retryMessage()) { <div class="banner ok small" role="status">{{ retryMessage() }}</div> }
        } @else {
          <div class="banner warn">{{ 'tax.noTable' | translate }}</div>
        }
      } @else {
        <p class="banner ok">{{ 'tax.tableOk' | translate: { count: tableRows()!.length, from: tableRows()![0].income, to: tableRows()![tableRows()!.length - 1].income } }}</p>
      }
      @if (tableRows() !== null) {
        <details [open]="tableRows()!.length === 0">
          <summary>{{ 'tax.import' | translate }}</summary>
          <div class="stack">
            <p class="muted small">{{ 'tax.importHelp' | translate }}</p>
            <textarea [value]="importText()" (input)="importText.set($any($event.target).value)"
                      [attr.aria-label]="'tax.import' | translate" placeholder="40000;2621&#10;42500;2944"></textarea>
            @if (importMessage()) { <div class="banner" [class.ok]="importOk()" [class.error]="!importOk()" role="status">{{ importMessage() }}</div> }
            <div class="row">
              <button type="button" class="secondary" (click)="importTable()" [disabled]="importText().trim() === '' || busy()">{{ 'tax.importButton' | translate }}</button>
            </div>
          </div>
        </details>
      }
    </app-modal>
  `,
  styles: `hr { border: none; border-top: 1px solid var(--line); margin: 1rem 0; } summary { cursor: pointer; font-weight: 600; min-height: 32px; }`,
})
export class TaxDialog implements OnInit, OnDestroy {
  readonly scenario = input.required<Scenario>();
  readonly changed = output<void>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly civilStatuses = CIVIL_STATUSES;
  protected readonly denominations = DENOMINATIONS;
  protected readonly municipalities = signal<Municipality[]>([]);
  protected readonly newMunicipality = signal('');
  protected readonly tableRows = signal<TaxRow[] | null>(null);
  protected readonly status = signal<TaxStatus | null>(null);
  protected readonly retryMessage = signal<string | null>(null);
  private timer: ReturnType<typeof setInterval> | null = null;
  protected readonly importText = signal('');
  protected readonly importMessage = signal<string | null>(null);
  protected readonly importOk = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly form = inject(FormBuilder).group({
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
    await this.loadTable();
    // while the table is fetched in the background, show the progress
    this.timer = setInterval(() => void this.loadTable(), 10_000);
  }

  ngOnDestroy(): void {
    if (this.timer !== null) { clearInterval(this.timer); }
  }

  protected async retry(): Promise<void> {
    await firstValueFrom(this.api.retryTaxFetch(this.scenario().id));
    this.retryMessage.set(this.translate.instant('tax.retryAsked'));
  }

  private async loadTable(): Promise<void> {
    const s = this.scenario();
    if (s.municipalityId === null) {
      this.tableRows.set(null);
      return;
    }
    try {
      this.tableRows.set((await firstValueFrom(this.api.taxTable(s.id))).rows);
      this.status.set(await firstValueFrom(this.api.taxStatus(s.id)));
    } catch {
      this.tableRows.set(null);
    }
  }

  async addMunicipality(): Promise<void> {
    const name = this.newMunicipality().trim();
    if (name === '') { return; }
    try {
      const m = await firstValueFrom(this.api.addMunicipality(name, null));
      this.municipalities.update((list) => [...list, m].sort((a, b) => a.name.localeCompare(b.name)));
      this.form.patchValue({ municipalityId: m.id });
      this.newMunicipality.set('');
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    }
  }

  async save(): Promise<void> {
    const v = this.form.getRawValue();
    const body: ScenarioBody = {
      ...toBody(this.scenario()),
      municipalityId: v.municipalityId,
      taxCivilStatus: v.taxCivilStatus ?? 'LEDIG',
      taxDenomination: v.taxDenomination ?? 'KONFESSIONSLOS',
      taxChildren: v.taxChildren ?? 0,
      taxPartnerIncome: v.taxPartnerIncome ?? null,
      taxWealth: v.taxWealth ?? null,
    };
    this.busy.set(true);
    this.error.set(null);
    try {
      const updated = await firstValueFrom(this.api.updateScenario(this.scenario().id, body));
      this.changed.emit();
      // the table depends on municipality, year and profile: look it up for the new values
      await this.loadTable();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }

  async importTable(): Promise<void> {
    const rows = parseTaxRows(this.importText());
    if (rows.length === 0) {
      this.importOk.set(false);
      this.importMessage.set(this.translate.instant('tax.importNothing'));
      return;
    }
    this.busy.set(true);
    try {
      const r = await firstValueFrom(this.api.importTaxTable(this.scenario().id, rows));
      this.importOk.set(true);
      this.importMessage.set(this.translate.instant('tax.importDone', { count: r.imported }));
      this.importText.set('');
      await this.loadTable();
      this.changed.emit();
    } catch (e) {
      this.importOk.set(false);
      this.importMessage.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}
