import { Component, OnInit, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { Account, Item, ItemBody, Kind } from '../../core/models';
import { Modal } from '../../ui/modal';

type IntervalChoice = 'MONTHLY' | 'QUARTERLY' | 'YEARLY' | 'CUSTOM';

const TIMES: Record<Exclude<IntervalChoice, 'CUSTOM'>, number> = { MONTHLY: 12, QUARTERLY: 4, YEARLY: 1 };

/** Create or edit one budget item. */
@Component({
  selector: 'app-item-dialog',
  imports: [Modal, ReactiveFormsModule, TranslatePipe],
  template: `
    <app-modal [title]="(item() ? 'item.edit' : 'item.new') | translate" (closed)="closed.emit()">
      <form class="stack" [formGroup]="form" (ngSubmit)="save()">
        <label>
          {{ 'item.name' | translate }}
          <input formControlName="name" maxlength="200" autofocus />
        </label>
        <div class="form-grid">
          <label>
            {{ amountLabel() | translate }}
            <input type="number" inputmode="decimal" step="0.05" min="0" formControlName="amount" />
          </label>
          <label>
            {{ 'item.kind' | translate }}
            <select formControlName="kind">
              @for (k of kinds; track k) { <option [value]="k">{{ 'kind.' + k | translate }}</option> }
            </select>
          </label>
        </div>
        <p class="muted small">{{ 'kindHelp.' + form.controls.kind.value | translate }}</p>

        @if (usesInterval()) {
          <div class="form-grid">
            <label>
              {{ 'item.interval' | translate }}
              <select formControlName="interval">
                <option value="MONTHLY">{{ 'interval.MONTHLY' | translate }}</option>
                <option value="QUARTERLY">{{ 'interval.QUARTERLY' | translate }}</option>
                <option value="YEARLY">{{ 'interval.YEARLY' | translate }}</option>
                <option value="CUSTOM">{{ 'interval.CUSTOM' | translate }}</option>
              </select>
            </label>
            @if (form.controls.interval.value === 'CUSTOM') {
              <label>
                {{ 'item.timesPerYear' | translate }}
                <input type="number" min="1" max="366" formControlName="times" />
              </label>
            }
          </div>
        }
        @if (form.controls.kind.value === 'SHARED' || splitItems()) {
          <label>
            {{ 'item.sharedBy' | translate }}
            <input type="number" min="1" max="20" formControlName="sharedBy" />
          </label>
        }

        @if (savings()) {
          <div class="form-grid">
            <label>
              {{ 'savings.slot' | translate }}
              <select formControlName="savingsSlot">
                <option value="PRIMARY">{{ 'savings.primary' | translate }}</option>
                <option value="SECONDARY">{{ 'savings.secondary' | translate }}</option>
              </select>
            </label>
            <label>
              {{ 'savings.binding' | translate }}
              <select formControlName="free">
                <option [ngValue]="false">{{ 'savings.bound' | translate }}</option>
                <option [ngValue]="true">{{ 'savings.free' | translate }}</option>
              </select>
            </label>
          </div>
          <p class="muted small">{{ 'savings.bindingHelp' | translate }}</p>
        }

        <label>
          {{ 'item.account' | translate }}
          <select formControlName="accountId">
            <option [ngValue]="null">{{ 'item.noAccount' | translate }}</option>
            @for (a of accounts(); track a.id) { <option [ngValue]="a.id">{{ a.name }}</option> }
          </select>
        </label>
        <label>
          {{ 'item.note' | translate }}
          <input formControlName="note" />
        </label>
        <div class="row">
          <label class="switch"><input type="checkbox" formControlName="active" />{{ 'item.active' | translate }}</label>
          <label class="switch"><input type="checkbox" formControlName="essential" />{{ 'item.essential' | translate }}</label>
        </div>
        <p class="muted small">{{ 'item.essentialHelp' | translate }}</p>

        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="form.invalid || busy()">{{ 'common.save' | translate }}</button>
          @if (item()) {
            <span class="grow"></span>
            <button type="button" class="danger" (click)="remove()" [disabled]="busy()">{{ 'common.delete' | translate }}</button>
          }
        </div>
      </form>
    </app-modal>
  `,
})
export class ItemDialog implements OnInit {
  readonly item = input<Item | null>(null);
  readonly groupId = input.required<number>();
  /** True for the Sparen group: the item gets a slot (primary/secondary) and Gebunden/Freiverfügbar. */
  readonly savings = input(false);
  readonly saved = output<void>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly kinds: Kind[] = ['FIXED', 'SHARED', 'PER_WEEK', 'PER_WORKDAY'];
  protected readonly accounts = signal<Account[]>([]);
  /** Personal setting: every item offers "Aufgeteilt auf" (default 1). */
  protected readonly splitItems = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(200)]],
    amount: [0, [Validators.required, Validators.min(0)]],
    kind: ['FIXED' as Kind],
    interval: ['MONTHLY' as IntervalChoice],
    times: [12, [Validators.min(1), Validators.max(366)]],
    sharedBy: [1, [Validators.min(1), Validators.max(20)]],
    note: [''],
    accountId: [null as number | null],
    active: [true],
    essential: [false],
    savingsSlot: ['PRIMARY' as 'PRIMARY' | 'SECONDARY'],
    free: [false],
  });

  async ngOnInit(): Promise<void> {
    const [personal, accounts] = await Promise.all([
      firstValueFrom(this.api.personalSettings()), firstValueFrom(this.api.accounts()),
    ]);
    this.splitItems.set(personal.splitItems);
    this.accounts.set(accounts);
    const i = this.item();
    if (i) {
      const known = (Object.keys(TIMES) as (keyof typeof TIMES)[]).find((k) => TIMES[k] === i.timesPerYear);
      this.form.setValue({
        name: i.name, amount: i.amount, kind: i.kind, interval: known ?? 'CUSTOM', times: i.timesPerYear,
        sharedBy: i.sharedBy, note: i.note ?? '', accountId: i.accountId, active: i.active, essential: i.essential,
        savingsSlot: i.savingsSlot ?? 'PRIMARY', free: i.free,
      });
    }
  }

  protected usesInterval(): boolean {
    const k = this.form.controls.kind.value;
    return k === 'FIXED' || k === 'SHARED';
  }

  protected amountLabel(): string {
    const k = this.form.controls.kind.value;
    return k === 'PER_WEEK' ? 'item.amountPerWeek' : k === 'PER_WORKDAY' ? 'item.amountPerWorkday' : 'item.amount';
  }

  async save(): Promise<void> {
    const v = this.form.getRawValue();
    const body: ItemBody = {
      name: v.name.trim(),
      amount: v.amount,
      kind: v.kind,
      timesPerYear: v.interval === 'CUSTOM' ? v.times : TIMES[v.interval],
      sharedBy: v.kind === 'SHARED' || this.splitItems() ? v.sharedBy : 1,
      note: v.note.trim() === '' ? null : v.note.trim(),
      active: v.active,
      essential: v.essential,
      accountId: v.accountId,
      savingsSlot: this.savings() ? v.savingsSlot : null,
      free: this.savings() ? v.free : false,
    };
    await this.run(() => {
      const i = this.item();
      return i ? firstValueFrom(this.api.updateItem(i.id, body)) : firstValueFrom(this.api.addItem(this.groupId(), body));
    });
  }

  async remove(): Promise<void> {
    const i = this.item();
    if (i && confirm(this.translate.instant('item.confirmDelete', { name: i.name }))) {
      await this.run(() => firstValueFrom(this.api.deleteItem(i.id)));
    }
  }

  private async run(action: () => Promise<unknown>): Promise<void> {
    this.busy.set(true);
    this.error.set(null);
    try {
      await action();
      this.saved.emit();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}
