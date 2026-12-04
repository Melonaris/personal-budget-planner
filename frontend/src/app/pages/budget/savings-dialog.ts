import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { ReactiveFormsModule } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { Account, Scenario, ScenarioBody, Target, TargetBody } from '../../core/models';
import { SavingsRule, percentCheck } from '../../core/savings';
import { Modal } from '../../ui/modal';
import { toBody } from './tax-dialog';

type LimitKind = 'NONE' | 'CHF' | 'MONTHS';

interface PositionState {
  name: string;
  rule: SavingsRule;
  /** CHF per month (primary and fixed positions) */
  amount: number;
  /** share in percent (percent positions) */
  sharePercent: number;
  limitKind: LimitKind;
  limitValue: number;
  startBalance: number | null;
  emergencyFund: boolean;
  accountId: number | null;
}

/**
 * "Sparen konfigurieren": the positions of the Sparen group and how they are filled.
 * Primary = must-save, paid first (e.g. Säule 3a). Fixed = up to an amount per month, from what is left.
 * Percent = share of the rest. Each position can have a limit, a start balance and an account.
 */
@Component({
  selector: 'app-savings-dialog',
  imports: [Modal, ReactiveFormsModule, TranslatePipe],
  template: `
    <app-modal [title]="'savingsDialog.title' | translate" (closed)="closed.emit()">
      <form class="stack" (ngSubmit)="save()">
        @if (removedName()) {
          <div class="banner warn" role="status">{{ 'savingsDialog.removed' | translate: { name: removedName() } }}</div>
        }
        <p class="muted small">{{ 'savingsDialog.help' | translate }}</p>

        @for (p of positions(); track $index) {
          <fieldset class="position stack">
            <div class="row">
              <input class="grow" [value]="p.name" (input)="set($index, 'name', $any($event.target).value)"
                     [attr.aria-label]="'savingsDialog.name' | translate" [placeholder]="'savingsDialog.name' | translate" />
              <select [attr.aria-label]="'savingsDialog.rule' | translate" (change)="set($index, 'rule', $any($event.target).value)">
                <option value="PRIMARY" [selected]="p.rule === 'PRIMARY'">{{ 'savingsDialog.rulePRIMARY' | translate }}</option>
                <option value="FIXED" [selected]="p.rule === 'FIXED'">{{ 'savingsDialog.ruleFIXED' | translate }}</option>
                <option value="PERCENT" [selected]="p.rule === 'PERCENT'">{{ 'savingsDialog.rulePERCENT' | translate }}</option>
              </select>
              <button type="button" class="icon" (click)="remove($index)" [attr.aria-label]="'common.delete' | translate">×</button>
            </div>
            <div class="form-grid">
              @if (p.rule === 'PERCENT') {
                <label>
                  {{ 'savingsDialog.share' | translate }}
                  @if (check().count === 1) {
                    <input type="number" value="100" disabled />
                  } @else {
                    <input type="number" min="0" max="100" step="1" [value]="p.sharePercent" [class.bad-input]="!check().ok"
                           (input)="set($index, 'sharePercent', +$any($event.target).value)" />
                  }
                </label>
              } @else {
                <label>
                  {{ (p.rule === 'PRIMARY' ? 'savingsDialog.amountPrimary' : 'savingsDialog.amountFixed') | translate }}
                  <input type="number" min="0" step="10" [value]="p.amount" (input)="set($index, 'amount', +$any($event.target).value)" />
                </label>
              }
              <label>
                {{ 'savingsDialog.limit' | translate }}
                <select (change)="set($index, 'limitKind', $any($event.target).value)">
                  <option value="NONE" [selected]="p.limitKind === 'NONE'">{{ 'savingsDialog.limitNONE' | translate }}</option>
                  <option value="CHF" [selected]="p.limitKind === 'CHF'">{{ 'savingsDialog.limitCHF' | translate }}</option>
                  <option value="MONTHS" [selected]="p.limitKind === 'MONTHS'">{{ 'savingsDialog.limitMONTHS' | translate }}</option>
                </select>
              </label>
              @if (p.limitKind !== 'NONE') {
                <label>
                  {{ (p.limitKind === 'CHF' ? 'savingsDialog.limitValueChf' : 'savingsDialog.limitValueMonths') | translate }}
                  <input type="number" min="0" step="1" [value]="p.limitValue" (input)="set($index, 'limitValue', +$any($event.target).value)" />
                </label>
              }
              <label>
                {{ 'savingsDialog.startBalance' | translate }}
                <input type="number" min="0" step="10" [value]="p.startBalance ?? ''"
                       (input)="set($index, 'startBalance', $any($event.target).value === '' ? null : +$any($event.target).value)" />
              </label>
              <label>
                {{ 'item.account' | translate }}
                <select (change)="set($index, 'accountId', $any($event.target).value === '' ? null : +$any($event.target).value)">
                  <option value="" [selected]="p.accountId === null">{{ 'item.noAccount' | translate }}</option>
                  @for (a of accounts(); track a.id) { <option [value]="a.id" [selected]="p.accountId === a.id">{{ a.name }}</option> }
                </select>
              </label>
            </div>
          </fieldset>
        }

        <div class="row">
          <button type="button" class="secondary" (click)="add()">{{ 'savingsDialog.add' | translate }}</button>
          <span class="grow"></span>
          @if (check().count >= 2) {
            <span class="chip" [class.ok]="check().ok" [class.bad]="!check().ok">{{ 'scenario.sum' | translate }}: {{ check().sum }} %</span>
          }
        </div>
        @if (!check().ok) { <div class="banner error" role="alert">{{ 'savingsDialog.notHundred' | translate }}</div> }

        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="busy() || !check().ok || !namesOk()">{{ 'common.save' | translate }}</button>
        </div>
      </form>
    </app-modal>
  `,
  styles: `
    .position { border: 1px solid var(--line); border-radius: 8px; padding: .6rem; margin: 0; }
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
  /** The emergency fund is the first non-primary position whose limit is given in months of costs. */
  private readonly emergencyIndex = computed(() =>
    this.positions().findIndex((p) => p.rule !== 'PRIMARY' && p.limitKind === 'MONTHS'));
  protected readonly namesOk = computed(() => {
    const names = this.positions().map((p) => p.name.trim().toLowerCase());
    return names.every((n) => n !== '') && new Set(names).size === names.length;
  });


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

  protected set<K extends keyof PositionState>(index: number, key: K, value: PositionState[K]): void {
    this.positions.update((list) => list.map((p, i) => {
      return i === index ? { ...p, [key]: value } : p;
    }));
  }

  protected add(): void {
    this.positions.update((list) => [...list, {
      name: '', rule: list.length === 0 ? 'PERCENT' : 'FIXED', amount: 0, sharePercent: 0, limitKind: 'NONE', limitValue: 0,
      startBalance: null, emergencyFund: false, accountId: null,
    }]);
  }

  protected remove(index: number): void {
    this.positions.update((list) => list.filter((_, i) => i !== index));
  }

  async save(): Promise<void> {
    const s = this.scenario();
    const emergency = this.emergencyIndex();
    const single = this.check().count === 1;
    const body: ScenarioBody = {
      ...toBody(s),
      emergencyMonths: emergency >= 0 ? Math.round(Number(this.positions()[emergency].limitValue) || 0) : s.emergencyMonths,
      emergencyBalance: emergency >= 0 && !this.emergencyFromLedger()
        ? this.positions()[emergency].startBalance ?? s.emergencyBalance : s.emergencyBalance,
    };
    const targets: TargetBody[] = this.positions().map((p, i) => ({
      name: p.name.trim(),
      kind: p.rule,
      share: p.rule === 'PERCENT' ? (single ? 1 : round6((Number(p.sharePercent) || 0) / 100)) : 0,
      monthlyAmount: p.rule === 'PERCENT' ? 0 : Number(p.amount) || 0,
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
    amount: t.monthlyAmount,
    sharePercent: Math.round(t.share * 10000) / 100,
    limitKind: t.limitAmount !== null ? 'CHF' : t.limitMonths !== null ? 'MONTHS' : 'NONE',
    limitValue: t.limitAmount ?? t.limitMonths ?? 0,
    startBalance: t.startBalance,
    emergencyFund: t.emergencyFund,
    accountId: t.accountId,
  };
}

function round6(n: number): number { return Math.round(n * 1_000_000) / 1_000_000; }
