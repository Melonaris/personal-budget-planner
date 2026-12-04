import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { Account, Scenario, ScenarioBody, Target, TargetBody } from '../../core/models';
import { PositionState, RULE_ORDER, SavingsRule, percentCheck } from '../../core/savings';
import { Modal } from '../../ui/modal';
import { PositionDialog } from './position-dialog';
import { toBody } from './tax-dialog';

/**
 * "Sparen konfigurieren": the positions of the Sparen group and how they are filled.
 * Primary = must-save, paid first (e.g. Säule 3a). Fixed = up to an amount per month, from what is left.
 * Percent = share of the rest. Each position can have a limit, a start balance and an account.
 */
@Component({
  selector: 'app-savings-dialog',
  imports: [Modal, TranslatePipe, PositionDialog],
  template: `
    <app-modal [title]="'savingsDialog.title' | translate" (closed)="closed.emit()">
      <form class="stack" (submit)="$event.preventDefault(); save()">
        @if (removedName()) {
          <div class="banner warn" role="status">{{ 'savingsDialog.removed' | translate: { name: removedName() } }}</div>
        }
        <p class="muted small">{{ 'savingsDialog.help' | translate }}</p>

        @for (r of ruleOrder; track r) {
          @if (inGroup(r).length > 0) {
            <section class="group" [attr.aria-label]="'savingsDialog.group' + r | translate">
              <p class="sec" [attr.title]="'savingsDialog.explain' + r | translate">
                <span>{{ 'savingsDialog.group' + r | translate }}</span>
                @if (r === 'PERCENT' && check().count >= 2) {
                  <span class="chip" [class.ok]="check().ok" [class.bad]="!check().ok">{{ check().sum }} %</span>
                }
              </p>
              @for (e of inGroup(r); track e.p.name) {
                <div class="pos">
                  <button type="button" class="name" (click)="editIndex.set(e.i)">
                    {{ e.p.name }}
                    @if (e.p.limitKind !== 'NONE') { <span class="pill">{{ 'position.limitedPill' | translate }}</span> }
                  </button>
                  @if (r === 'PERCENT') {
                    <span class="pct">
                      @if (check().count === 1) {
                        <span class="num">100</span>
                      } @else {
                        <input class="share" type="number" min="0" max="100" step="any" [value]="e.p.sharePercent"
                               [class.bad-input]="!check().ok" [attr.aria-label]="'savingsDialog.share' | translate"
                               (input)="setShare(e.i, +$any($event.target).value)" />
                      }
                      <span>%</span>
                    </span>
                  } @else {
                    <span class="num amt">{{ 'position.every' + e.p.timesPerYear | translate: { amount: e.p.amount } }}</span>
                  }
                  <button type="button" class="icon" (click)="remove(e.i)" [attr.aria-label]="'common.delete' | translate"><svg class="x" viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg></button>
                </div>
              }
            </section>
          }
        }

        <div class="row">
          <button type="button" class="secondary" (click)="adding.set(true)">{{ 'position.add' | translate }}</button>
        </div>
        @if (!check().ok) { <div class="banner error" role="alert">{{ 'savingsDialog.notHundred' | translate }}</div> }

        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="busy() || !check().ok">{{ 'common.save' | translate }}</button>
        </div>
      </form>
    </app-modal>
    @if (adding()) {
      <app-position-dialog [accounts]="accounts()" [takenNames]="names()" (done)="added($event)" (cancelled)="adding.set(false)" />
    }
    @if (editing(); as ed) {
      <app-position-dialog [initial]="ed" [accounts]="accounts()" [takenNames]="otherNames()" (done)="edited($event)" (cancelled)="editIndex.set(null)" />
    }
  `,
  styles: `
    .sec { display: flex; justify-content: space-between; align-items: center; margin: .6rem 0 .1rem; font-size: .75rem; color: var(--muted); text-transform: uppercase; letter-spacing: .03em; }
    .pos { display: flex; align-items: center; gap: .5rem; padding: .45rem .5rem .45rem 1rem; border-bottom: 1px solid var(--line); border-radius: 6px; }
    .name { background: transparent; border: 0; padding: .25rem 0; min-height: 0; font: inherit; font-weight: 600; color: inherit; text-align: left; justify-content: flex-start; gap: .5rem; cursor: pointer; flex: 1 1 auto; align-self: stretch; }
    .name:hover:not(:disabled), .name:focus-visible { background: transparent; color: inherit; }
    /* hovering a row tints the whole row (including the percentage field); the field and the delete button
       light up on their own when the pointer is on them */
    .pos:hover:not(:has(.share:hover, .icon:hover)) { background: color-mix(in srgb, var(--primary) 12%, transparent); }
    .pos:hover:not(:has(.share:hover, .icon:hover)) .share { background: color-mix(in srgb, var(--primary) 12%, var(--surface, #fff)); }
    .share:hover { background: color-mix(in srgb, var(--primary) 18%, var(--surface, #fff)); border-color: var(--primary); }
    .pos .icon:hover { background: color-mix(in srgb, var(--primary) 18%, transparent); color: inherit; }
    .pill { font-size: .72rem; padding: .1rem .5rem; border-radius: 999px; background: var(--warn-bg, #fdf0d5); color: var(--warn-text, #7a5200); }
    .amt { color: var(--muted); white-space: nowrap; }
    .pct { display: inline-flex; align-items: center; gap: .25rem; }
    .share { width: 4.5rem; text-align: right; }
    .bad-input { border-color: var(--bad, #b3261e); outline: 2px solid var(--bad, #b3261e); }
  `,
})
export class SavingsDialog implements OnInit {
  readonly scenario = input.required<Scenario>();
  readonly savedTargets = input.required<Target[]>();
  /** true if the savings ledger tracks the emergency fund: the value there wins, so the field is locked */
  readonly emergencyFromLedger = input(false);
  /** A position that was removed from the list: it is left out here; nothing is saved until "Speichern". */
  readonly removeName = input<string | null>(null);
  readonly saved = output<void>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly accounts = signal<Account[]>([]);
  protected readonly positions = signal<PositionState[]>([]);
  protected readonly removedName = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly check = computed(() => percentCheck(this.positions()));

  async ngOnInit(): Promise<void> {
    const s = this.scenario();
    const removed = this.removeName();
    this.removedName.set(removed);
    this.positions.set(this.savedTargets().filter((t) => t.name !== removed).map((t) => {
      const state = toState(t);
      // the emergency fund: its limit is the scenario's months of costs, its start balance the tracked balance
      if (t.emergencyFund) {
        state.limitKind = 'MONTHS';
        state.limitValue = s.emergencyMonths;
        state.startBalance = this.emergencyFromLedger() ? state.startBalance : s.emergencyBalance;
      }
      return state;
    }));
    this.accounts.set(await firstValueFrom(this.api.accounts()));
  }

  protected readonly ruleOrder: SavingsRule[] = RULE_ORDER;
  protected readonly adding = signal(false);
  protected readonly editIndex = signal<number | null>(null);
  protected readonly editing = computed(() => {
    const i = this.editIndex();
    return i === null ? null : this.positions()[i] ?? null;
  });
  protected readonly names = computed(() => this.positions().map((p) => p.name));
  protected readonly otherNames = computed(() => this.positions().filter((_, i) => i !== this.editIndex()).map((p) => p.name));

  /** The positions of one group with their index in the flat list. */
  protected inGroup(rule: SavingsRule): { p: PositionState; i: number }[] {
    return this.positions().map((p, i) => ({ p, i })).filter((e) => e.p.rule === rule);
  }

  protected setShare(index: number, value: number): void {
    this.positions.update((list) => list.map((p, i) => (i === index ? { ...p, sharePercent: value } : p)));
  }

  protected added(p: PositionState): void {
    this.positions.update((list) => [...list, p]);
    this.adding.set(false);
  }

  protected edited(p: PositionState): void {
    const index = this.editIndex();
    this.positions.update((list) => list.map((old, i) => (i === index ? p : old)));
    this.editIndex.set(null);
  }

  protected remove(index: number): void {
    this.positions.update((list) => list.filter((_, i) => i !== index));
  }

  async save(): Promise<void> {
    const s = this.scenario();
    const list = RULE_ORDER.flatMap((r) => this.positions().filter((p) => p.rule === r));
    const emergency = list.findIndex((p) => p.rule !== 'PRIMARY' && p.limitKind === 'MONTHS');
    const single = this.check().count === 1;
    const body: ScenarioBody = {
      ...toBody(s),
      emergencyMonths: emergency >= 0 ? Math.round(Number(list[emergency].limitValue) || 0) : s.emergencyMonths,
      emergencyBalance: emergency >= 0 && !this.emergencyFromLedger()
        ? list[emergency].startBalance ?? s.emergencyBalance : s.emergencyBalance,
    };
    const targets: TargetBody[] = list.map((p, i) => ({
      name: p.name.trim(),
      kind: p.rule,
      share: p.rule === 'PERCENT' ? (single ? 1 : round6((Number(p.sharePercent) || 0) / 100)) : 0,
      amount: p.rule === 'PERCENT' ? 0 : Number(p.amount) || 0,
      timesPerYear: p.timesPerYear,
      limitAmount: p.limitKind === 'CHF' ? Number(p.limitValue) || 0 : null,
      limitMonths: p.limitKind === 'MONTHS' ? Math.round(Number(p.limitValue) || 0) : null,
      startBalance: p.startBalance,
      emergencyFund: i === emergency,
      accountId: p.accountId,
    }));
    this.busy.set(true);
    this.error.set(null);
    try {
      await firstValueFrom(this.api.updateScenario(s.id, body));
      await firstValueFrom(this.api.saveTargets(s.id, targets));
      this.saved.emit();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}

function toState(t: Target): PositionState {
  return {
    name: t.name,
    rule: t.kind,
    amount: t.amount,
    timesPerYear: t.timesPerYear,
    sharePercent: Math.round(t.share * 10000) / 100,
    limitKind: t.limitAmount !== null ? 'CHF' : t.limitMonths !== null ? 'MONTHS' : 'NONE',
    limitValue: t.limitAmount ?? t.limitMonths ?? 0,
    startBalance: t.startBalance,
    emergencyFund: t.emergencyFund,
    accountId: t.accountId,
  };
}

function round6(n: number): number { return Math.round(n * 1_000_000) / 1_000_000; }
