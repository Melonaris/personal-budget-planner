import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { ChfPipe } from '../../core/chf.pipe';
import { Account, AccountKind, AccountTransfer, Scenario } from '../../core/models';
import { pickScenario, rememberScenario } from '../../core/selected-scenario';
import { Modal } from '../../ui/modal';

const KINDS: AccountKind[] = ['SALARY', 'EXPENSES', 'SAVINGS', 'EMERGENCY', 'INVESTMENT'];

/** Bank accounts, and what has to be transferred to each of them every month. */
@Component({
  selector: 'app-accounts',
  imports: [TranslatePipe, ChfPipe, ReactiveFormsModule, Modal],
  template: `
    <h1>{{ 'account.title' | translate }}</h1>

    <section class="card stack">
      <div class="row">
        <h2 class="grow">{{ 'account.list' | translate }}</h2>
        <button type="button" (click)="open(null)">{{ 'account.new' | translate }}</button>
      </div>
      @for (a of accounts(); track a.id) {
        <div class="row account">
          <div class="grow">
            <strong>{{ a.name }}</strong>
            <div class="muted small">{{ 'accountKind.' + a.kind | translate }}@if (a.bank) { · {{ a.bank }} }</div>
          </div>
          <button type="button" class="secondary" (click)="open(a)">{{ 'account.edit' | translate }}</button>
        </div>
      } @empty {
        <p class="muted">{{ 'account.none' | translate }}</p>
      }
    </section>

    <section class="card stack">
      <h2>{{ 'account.transfers' | translate }}</h2>
      <label>
        {{ 'scenario.select' | translate }}
        <select (change)="onSelect($any($event.target).value)">
          @for (s of scenarios(); track s.id) { <option [value]="s.id" [selected]="s.id === selectedId()">{{ s.name }}</option> }
        </select>
      </label>
      <p class="muted small">{{ 'account.transfersHelp' | translate }}</p>
      @if (transfersError()) { <div class="banner warn" role="alert">{{ 'error.' + transfersError() | translate }}</div> }
      @for (t of transfers(); track $index) {
        <div class="transfer">
          <div class="row">
            <strong class="grow">{{ t.name ?? ('account.unassigned' | translate) }}</strong>
            <strong class="num">{{ t.total | chf }}</strong>
          </div>
          <table class="kv">
            <tbody>
              @for (l of t.lines; track $index) {
                <tr class="sub"><th>{{ lineLabel(l.kind, l.label) }}</th><td>{{ l.amount | chf }}</td></tr>
              }
            </tbody>
          </table>
        </div>
      }
    </section>

    @if (dialog(); as d) {
      <app-modal [title]="(d.account ? 'account.edit' : 'account.new') | translate" (closed)="dialog.set(null)">
        <form class="stack" [formGroup]="form" (ngSubmit)="save()">
          <label>
            {{ 'account.name' | translate }}
            <input formControlName="name" maxlength="200" />
          </label>
          <label>
            {{ 'account.bank' | translate }}
            <input formControlName="bank" maxlength="200" />
          </label>
          <label>
            {{ 'account.kind' | translate }}
            <select formControlName="kind">
              @for (k of kinds; track k) { <option [value]="k">{{ 'accountKind.' + k | translate }}</option> }
            </select>
          </label>
          @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
          <div class="row">
            <button type="submit" [disabled]="form.invalid || busy()">{{ 'common.save' | translate }}</button>
            @if (d.account) {
              <span class="grow"></span>
              <button type="button" class="danger" (click)="remove(d.account)" [disabled]="busy()">{{ 'common.delete' | translate }}</button>
            }
          </div>
        </form>
      </app-modal>
    }
  `,
  styles: `
    section { margin-bottom: 1rem; }
    .account { border-top: 1px solid var(--line); padding-top: .5rem; }
    .transfer { border-top: 1px solid var(--line); padding-top: .5rem; }
  `,
})
export class AccountsPage {
  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);

  protected readonly kinds = KINDS;
  protected readonly accounts = signal<Account[]>([]);
  protected readonly scenarios = signal<Scenario[]>([]);
  protected readonly selectedId = signal<number | null>(null);
  protected readonly transfers = signal<AccountTransfer[]>([]);
  protected readonly transfersError = signal<string | null>(null);
  protected readonly dialog = signal<{ account: Account | null } | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(200)]],
    bank: [''],
    kind: ['EXPENSES' as AccountKind],
  });

  constructor() {
    void this.init();
  }

  private async init(): Promise<void> {
    const list = await firstValueFrom(this.api.scenarios());
    this.scenarios.set(list);
    this.selectedId.set(pickScenario(list)?.id ?? null);
    await this.loadAll();
  }

  private async loadAll(): Promise<void> {
    this.accounts.set(await firstValueFrom(this.api.accounts()));
    await this.loadTransfers();
  }

  private async loadTransfers(): Promise<void> {
    const id = this.selectedId();
    this.transfersError.set(null);
    if (id === null) { return; }
    try {
      this.transfers.set(await firstValueFrom(this.api.transfers(id)));
    } catch (e) {
      this.transfers.set([]);
      this.transfersError.set(errorCode(e));
    }
  }

  protected async onSelect(value: string): Promise<void> {
    this.selectedId.set(Number(value));
    rememberScenario(Number(value));
    await this.loadTransfers();
  }

  protected lineLabel(kind: string, label: string): string {
    return kind === 'PILLAR3A' ? this.translate.instant('account.pillar3a') : label;
  }

  protected open(account: Account | null): void {
    this.error.set(null);
    this.form.setValue({ name: account?.name ?? '', bank: account?.bank ?? '', kind: account?.kind ?? 'EXPENSES' });
    this.dialog.set({ account });
  }

  protected async save(): Promise<void> {
    const v = this.form.getRawValue();
    const body = { name: v.name.trim(), bank: v.bank.trim() === '' ? null : v.bank.trim(), kind: v.kind };
    const existing = this.dialog()?.account;
    await this.run(() => existing
      ? firstValueFrom(this.api.updateAccount(existing.id, body))
      : firstValueFrom(this.api.addAccount(body)));
  }

  protected async remove(account: Account): Promise<void> {
    if (confirm(this.translate.instant('account.confirmDelete', { name: account.name }))) {
      await this.run(() => firstValueFrom(this.api.deleteAccount(account.id)));
    }
  }

  private async run(action: () => Promise<unknown>): Promise<void> {
    this.busy.set(true);
    this.error.set(null);
    try {
      await action();
      this.dialog.set(null);
      await this.loadAll();
    } catch (e) {
      this.error.set(this.translate.instant('error.' + errorCode(e)));
    } finally {
      this.busy.set(false);
    }
  }
}
