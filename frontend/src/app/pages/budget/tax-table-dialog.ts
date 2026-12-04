import { Component, OnDestroy, OnInit, inject, input, output, signal } from '@angular/core';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { ChfPipe } from '../../core/chf.pipe';
import { TaxPreview, TaxPreviewBody, TaxStatus } from '../../core/models';
import { Modal } from '../../ui/modal';
import { parseTaxRows } from './tax-dialog';

/**
 * The tax table of the chosen municipality and tax inputs. Fetch status, retry and manual import work on the saved
 * scenario, so they are only offered while the inputs are the saved ones.
 */
@Component({
  selector: 'app-tax-table-dialog',
  imports: [Modal, TranslatePipe, ChfPipe],
  template: `
    <app-modal [title]="'tax.tableFor' | translate: { name: municipalityName() }" (closed)="closed.emit()">
      <div class="stack">
        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        @if (preview(); as p) {
          @if (p.estimatedFrom !== null) {
            <div class="banner warn">{{ 'tax.statusEstimate' | translate: { year: p.estimatedFrom } }}</div>
          } @else if (p.rows.length === 0) {
            <div class="banner warn">{{ 'tax.noTable' | translate }}</div>
          } @else {
            <p class="banner ok">{{ 'tax.tableOk' | translate: { count: p.rows.length, from: p.rows[0].income, to: p.rows[p.rows.length - 1].income } }}</p>
          }
        } @else if (!error()) {
          <p class="muted" role="status">{{ 'common.loading' | translate }}</p>
        }

        @if (!saved()) {
          <p class="muted small">{{ 'tax.savedOnly' | translate }}</p>
        } @else {
          @if (status(); as st) {
            @if (st.state !== 'OK') {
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
            }
          }
        }

        @if (preview()?.rows?.length) {
          <div class="rows">
            <table class="grid">
              <thead><tr><th scope="col">{{ 'tax.income' | translate }}</th><th scope="col">{{ 'tax.amount' | translate }}</th></tr></thead>
              <tbody>
                @for (r of preview()!.rows; track r.income) { <tr><td>{{ r.income | chf }}</td><td>{{ r.tax | chf }}</td></tr> }
              </tbody>
            </table>
          </div>
        }

        @if (saved() && preview(); as p) {
          <details [open]="p.rows.length === 0">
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
      </div>
    </app-modal>
  `,
  styles: `
    .rows { max-height: 45vh; overflow: auto; flex: none; }
    summary { cursor: pointer; font-weight: 600; min-height: 32px; }
  `,
})
export class TaxTableDialog implements OnInit, OnDestroy {
  readonly scenarioId = input.required<number>();
  readonly municipalityName = input.required<string>();
  readonly query = input.required<TaxPreviewBody>();
  /** The inputs are the saved ones of the scenario. */
  readonly saved = input.required<boolean>();
  /** The table changed (import). */
  readonly changed = output<void>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly preview = signal<TaxPreview | null>(null);
  protected readonly status = signal<TaxStatus | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly retryMessage = signal<string | null>(null);
  protected readonly importText = signal('');
  protected readonly importMessage = signal<string | null>(null);
  protected readonly importOk = signal(false);
  protected readonly busy = signal(false);
  private timer: ReturnType<typeof setInterval> | null = null;

  async ngOnInit(): Promise<void> {
    // while the table is fetched in the background, show the progress
    this.timer = setInterval(() => void this.load(), 10_000);
    await this.load();
  }

  ngOnDestroy(): void {
    if (this.timer !== null) { clearInterval(this.timer); }
  }

  private async load(): Promise<void> {
    try {
      this.preview.set(await firstValueFrom(this.api.previewTaxTable(this.scenarioId(), this.query())));
      if (this.saved()) { this.status.set(await firstValueFrom(this.api.taxStatus(this.scenarioId()))); }
      this.error.set(null);
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    }
  }

  protected async retry(): Promise<void> {
    await firstValueFrom(this.api.retryTaxFetch(this.scenarioId()));
    this.retryMessage.set(this.translate.instant('tax.retryAsked'));
  }

  protected async importTable(): Promise<void> {
    const rows = parseTaxRows(this.importText());
    if (rows.length === 0) {
      this.importOk.set(false);
      this.importMessage.set(this.translate.instant('tax.importNothing'));
      return;
    }
    this.busy.set(true);
    try {
      const r = await firstValueFrom(this.api.importTaxTable(this.scenarioId(), rows));
      this.importOk.set(true);
      this.importMessage.set(this.translate.instant('tax.importDone', { count: r.imported }));
      this.importText.set('');
      await this.load();
      this.changed.emit();
    } catch (e) {
      this.importOk.set(false);
      this.importMessage.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}
