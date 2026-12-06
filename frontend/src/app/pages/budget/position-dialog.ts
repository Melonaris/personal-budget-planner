import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, input, output, signal } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { Account } from '../../core/models';
import { LimitKind, PositionState, SavingsRule } from '../../core/savings';
import { Modal } from '../../ui/modal';

/**
 * "Position hinzufügen" / "Position bearbeiten": one savings position. A percent position asks for no percentage:
 * the shares are distributed in the list afterwards.
 */
@Component({
  selector: 'app-position-dialog',
  imports: [Modal, TranslatePipe, NgTemplateOutlet],
  template: `
    <app-modal [title]="(initial() ? 'position.editTitle' : 'position.addTitle') | translate" (closed)="cancelled.emit()">
      <form class="stack" (submit)="$event.preventDefault(); submit()">
        <label>
          {{ 'savingsDialog.name' | translate }}
          <input [value]="name()" (input)="name.set($any($event.target).value)" maxlength="200" />
        </label>

        <div class="seg" role="group" [attr.aria-label]="'savingsDialog.rule' | translate">
          @for (r of rules; track r) {
            <button type="button" [class.on]="rule() === r" [attr.aria-pressed]="rule() === r" (click)="rule.set(r)"
                    [attr.title]="'savingsDialog.explain' + r | translate">
              {{ 'savingsDialog.rule' + r | translate }}
            </button>
          }
        </div>

        <p class="muted small">{{ 'savingsDialog.explain' + rule() | translate }}</p>

        @if (rule() !== 'PERCENT') {
          <div class="form-grid">
            <label>
              {{ 'position.amount' | translate }}
              <input type="number" min="0" step="any" [value]="amount()" (input)="amount.set(+$any($event.target).value)" />
            </label>
            <label>
              {{ 'position.interval' | translate }}
              <select (change)="timesPerYear.set(+$any($event.target).value)">
                @for (t of intervals; track t) {
                  <option [value]="t" [selected]="timesPerYear() === t">{{ 'position.interval' + t | translate }}</option>
                }
              </select>
            </label>
          </div>
        } @else {
          <p class="muted small">{{ 'position.percentHelp' | translate }}</p>
        }

        <label class="switch">
          <input type="checkbox" [checked]="limited()" (change)="limited.set($any($event.target).checked)" />{{ 'position.limited' | translate }}
        </label>
        @if (limited()) {
          <div class="sub stack">
            <div class="seg" role="group" [attr.aria-label]="'savingsDialog.limit' | translate">
              <button type="button" [class.on]="limitKind() === 'CHF'" (click)="limitKind.set('CHF')">{{ 'savingsDialog.limitCHF' | translate }}</button>
              <button type="button" [class.on]="limitKind() === 'MONTHS'" (click)="limitKind.set('MONTHS')">{{ 'savingsDialog.limitMONTHS' | translate }}</button>
            </div>
            <div class="form-grid">
              <label>
                {{ (limitKind() === 'CHF' ? 'savingsDialog.limitValueChf' : 'savingsDialog.limitValueMonths') | translate }}
                <input type="number" min="0" step="any" [value]="limitValue()" (input)="limitValue.set(+$any($event.target).value)" />
              </label>
              <!-- no start balance field any more: the account moves up next to the limit -->
              @if (startBalanceLocked()) { <ng-container *ngTemplateOutlet="accountField" /> }
            </div>
          </div>
        }

        @if (!startBalanceLocked()) {
          <div class="form-grid">
            <label>
              {{ 'savingsDialog.startBalance' | translate }}
              <input type="number" min="0" step="any" [value]="startBalance() ?? ''"
                     (input)="startBalance.set($any($event.target).value === '' ? null : +$any($event.target).value)" />
            </label>
            <ng-container *ngTemplateOutlet="accountField" />
          </div>
        } @else if (!limited()) {
          <div class="form-grid"><ng-container *ngTemplateOutlet="accountField" /></div>
        }

        <ng-template #accountField>
          <label>
            {{ 'item.account' | translate }}
            <select (change)="accountId.set($any($event.target).value === '' ? null : +$any($event.target).value)">
              <option value="" [selected]="accountId() === null">{{ 'item.noAccount' | translate }}</option>
              @for (a of accounts(); track a.id) { <option [value]="a.id" [selected]="accountId() === a.id">{{ a.name }}</option> }
            </select>
          </label>
        </ng-template>

        <label>
          {{ 'item.note' | translate }}
          <input [value]="note()" (input)="note.set($any($event.target).value)" maxlength="500" />
        </label>

        @if (rule() === 'PRIMARY') {
          <label class="switch">
            <input type="checkbox" [checked]="essential()" (change)="essential.set($any($event.target).checked)" />{{ 'item.essential' | translate }}
          </label>
          <p class="muted small">{{ 'position.essentialHelp' | translate }}</p>
        }

        @if (problem()) { <div class="banner error" role="alert">{{ problem()! | translate }}</div> }
        <div class="row">
          <span class="grow"></span>
          <button type="button" class="secondary" (click)="cancelled.emit()">{{ 'common.cancel' | translate }}</button>
          <button type="submit">{{ (initial() ? 'common.save' : 'position.add') | translate }}</button>
        </div>
      </form>
    </app-modal>
  `,
  styles: `
    .seg { display: flex; border: 1px solid var(--line); border-radius: 8px; overflow: hidden; }
    .seg button { flex: 1; border: 0; border-radius: 0; background: transparent; color: inherit; min-height: 2.25rem; }
    .seg button.on { background: var(--primary); color: #fff; font-weight: 600; }
    .sub { border-top: 1px solid var(--line); padding-top: .6rem; }
  `,
})
export class PositionDialog {
  /** The position to edit; null = a new one. */
  readonly initial = input<PositionState | null>(null);
  readonly accounts = input<Account[]>([]);
  /** Names of the other positions: a name must be unique. */
  readonly takenNames = input<string[]>([]);
  /** true if an amount was booked for the position: the start balance is hidden and cannot be changed any more */
  readonly startBalanceLocked = input(false);
  readonly done = output<PositionState>();
  readonly cancelled = output<void>();

  protected readonly rules: SavingsRule[] = ['PRIMARY', 'FIXED', 'PERCENT'];
  protected readonly name = signal('');
  protected readonly rule = signal<SavingsRule>('FIXED');
  protected readonly amount = signal(0);
  protected readonly timesPerYear = signal(12);
  protected readonly intervals = [12, 4, 2, 1];
  protected readonly limited = signal(false);
  protected readonly limitKind = signal<Exclude<LimitKind, 'NONE'>>('CHF');
  protected readonly limitValue = signal(0);
  protected readonly startBalance = signal<number | null>(null);
  protected readonly accountId = signal<number | null>(null);
  protected readonly note = signal('');
  protected readonly essential = signal(false);
  protected readonly tried = signal(false);

  protected readonly problem = computed(() => {
    if (!this.tried()) { return null; }
    const n = this.name().trim();
    if (n === '') { return 'position.nameMissing'; }
    if (this.takenNames().some((t) => t.trim().toLowerCase() === n.toLowerCase())) { return 'position.nameTaken'; }
    if (this.limited() && !(this.limitValue() > 0)) { return 'position.limitMissing'; }
    return null;
  });

  constructor() {
    queueMicrotask(() => this.load());
  }

  private load(): void {
    const p = this.initial();
    if (!p) { return; }
    this.name.set(p.name);
    this.rule.set(p.rule);
    this.amount.set(p.amount);
    this.timesPerYear.set(p.timesPerYear);
    this.limited.set(p.limitKind !== 'NONE');
    this.limitKind.set(p.limitKind === 'MONTHS' ? 'MONTHS' : 'CHF');
    this.limitValue.set(p.limitValue);
    this.startBalance.set(p.startBalance);
    this.accountId.set(p.accountId);
    this.note.set(p.note ?? '');
    this.essential.set(p.essential);
  }

  protected submit(): void {
    this.tried.set(true);
    if (this.problem()) { return; }
    const old = this.initial();
    this.done.emit({
      name: this.name().trim(),
      rule: this.rule(),
      amount: this.rule() === 'PERCENT' ? 0 : Number(this.amount()) || 0,
      timesPerYear: this.timesPerYear(),
      sharePercent: old?.rule === 'PERCENT' && this.rule() === 'PERCENT' ? old.sharePercent : 0,
      limitKind: this.limited() ? this.limitKind() : 'NONE',
      limitValue: this.limited() ? Number(this.limitValue()) || 0 : 0,
      startBalance: this.startBalance(),
      emergencyFund: old?.emergencyFund ?? false,
      accountId: this.accountId(),
      roundingSink: old?.roundingSink ?? false,
      note: this.note().trim() === '' ? null : this.note().trim(),
      essential: this.rule() === 'PRIMARY' && this.essential(),
    });
  }
}
