import { Component, OnInit, inject, input, output, signal } from '@angular/core';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { LedgerFund, PILLAR_3A } from '../../core/models';
import { Modal } from '../../ui/modal';

/** Opening balances, entered once. Funds left empty start at 0; booking starts with the next month-end. */
@Component({
  selector: 'app-opening-dialog',
  imports: [Modal, TranslatePipe],
  template: `
    <app-modal [title]="'ledger.openingTitle' | translate" (closed)="closed.emit()">
      <form class="stack" (submit)="$event.preventDefault(); save()">
        <p class="muted small">{{ 'ledger.openingHelp' | translate }}</p>
        @for (f of funds(); track f.name) {
          <label>
            {{ fundName(f.name) }}
            <input type="number" inputmode="decimal" min="0" step="10" [value]="values()[f.name] ?? ''"
                   (input)="set(f.name, $any($event.target).value)" />
          </label>
        }
        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="busy()">{{ 'ledger.start' | translate }}</button>
        </div>
      </form>
    </app-modal>
  `,
})
export class OpeningDialog implements OnInit {
  readonly funds = input.required<LedgerFund[]>();
  /** what the budget tracked so far for the emergency fund: the suggestion for that field */
  readonly emergencySuggestion = input(0);
  readonly saved = output<void>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly values = signal<Record<string, number | null>>({});
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  ngOnInit(): void {
    const start: Record<string, number | null> = {};
    for (const f of this.funds()) {
      start[f.name] = f.emergency ? this.emergencySuggestion() : null;
    }
    this.values.set(start);
  }

  protected fundName(name: string): string {
    return name === PILLAR_3A ? this.translate.instant('savings.pillar3a') : name;
  }

  protected set(name: string, raw: string): void {
    this.values.update((v) => ({ ...v, [name]: raw === '' ? null : +raw }));
  }

  protected async save(): Promise<void> {
    const balances: Record<string, number> = {};
    for (const [name, value] of Object.entries(this.values())) {
      if (value !== null && !Number.isNaN(value)) { balances[name] = value; }
    }
    this.busy.set(true);
    this.error.set(null);
    try {
      await firstValueFrom(this.api.openLedger(balances));
      this.saved.emit();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}
