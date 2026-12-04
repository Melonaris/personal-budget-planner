import { NgTemplateOutlet } from '@angular/common';
import { Component, DestroyRef, HostListener, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { ChfPipe, PctPipe } from '../../core/chf.pipe';
import { BudgetCredit, Calculation, Group, GroupView, Item, ItemBody, Scenario, ScenarioDetail, TaxStatus } from '../../core/models';
import { NameDialog } from '../../ui/name-dialog';
import { monthText } from '../../core/month';
import { CreditInfo } from './credit-info';
import { CreditPicker } from './credit-picker';
import { ItemDialog } from './item-dialog';
import { savingsGroupTotal } from '../../core/savings';
import { PositionDetail } from './position-detail';
import { SavingsDialog } from './savings-dialog';
import { ScenarioDialog } from './scenario-dialog';
import { toBody } from './tax-dialog';
import { warningParts } from '../../core/warnings';

type NameAction = { kind: 'newGroup' } | { kind: 'renameGroup'; group: Group };

const SELECTED_KEY = 'budget.selectedScenario';
const TAX_POLL_MS = 3000;
/** Stands for the Kredite group, which is not a stored group and so has no id. */
const CREDITS_ID = 0;

/** Main page: pick a scenario, edit groups and items, see the monthly result. */
@Component({
  selector: 'app-budget',
  imports: [RouterLink, NgTemplateOutlet, TranslatePipe, ChfPipe, PctPipe, ItemDialog, ScenarioDialog, SavingsDialog, PositionDetail, NameDialog, CreditPicker, CreditInfo],
  templateUrl: './budget.html',
  styleUrl: './budget.scss',
})
export class BudgetPage {
  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);

  protected readonly warningParts = warningParts;
  protected readonly monthText = monthText;
  protected readonly CREDITS_ID = CREDITS_ID;
  protected readonly loading = signal(true);
  protected readonly scenarios = signal<Scenario[]>([]);
  protected readonly selectedId = signal<number | null>(null);
  protected readonly detail = signal<ScenarioDetail | null>(null);
  protected readonly calc = signal<Calculation | null>(null);
  protected readonly calcError = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  /** The calculation failed because there is nothing to calculate the taxes with. */
  protected readonly taxDataMissing = computed(() => ['NO_TAX_TABLE', 'NO_MUNICIPALITY'].includes(this.calcError() ?? ''));

  private readonly taxStatus = signal<{ scenarioId: number; status: TaxStatus } | null>(null);
  /** The tax status while the table of the selected scenario is loading or waiting for it, else null. */
  protected readonly taxLoading = computed(() => {
    const t = this.taxStatus();
    return t && t.scenarioId === this.selectedId() && (t.status.loading || t.status.queued) ? t.status : null;
  });
  private taxTimer: ReturnType<typeof setTimeout> | undefined;
  /** only the answer to the latest status request counts */
  private taxRequest = 0;

  protected readonly itemDialog = signal<{ item: Item | null; groupId: number; savings: boolean } | null>(null);
  /** Groups that are folded to their title and sum (all groups start expanded). */
  protected readonly collapsedGroups = signal<ReadonlySet<number>>(new Set());
  /** The scenario dialog: settings of the selected scenario, or a new copy of it. */
  protected readonly scenarioDialog = signal<{ create: boolean } | null>(null);
  protected readonly savingsOpen = signal(false);
  protected readonly creditPicker = signal(false);
  protected readonly creditInfo = signal<BudgetCredit | null>(null);
  /** name of the Sparen position whose detail view is open */
  protected readonly detailName = signal<string | null>(null);
  protected readonly detailTarget = computed(() => {
    const name = this.detailName();
    return name === null || !this.calc() ? null : this.detail()?.savingsTargets.find((t) => t.name === name) ?? null;
  });
  /** a Sparen position the user wants to remove: the dialog opens without it and shows what is left */
  protected readonly removeName = signal<string | null>(null);
  protected readonly nameAction = signal<NameAction | null>(null);
  protected readonly nameError = signal<string | null>(null);
  /** Id of the group whose "⋯" menu is open (at most one). */
  protected readonly openMenu = signal<number | null>(null);

  protected readonly scenario = computed(() => this.detail()?.scenario ?? null);
  /** The base scenario shows what is real: its entries are added and deleted, not switched on and off. */
  protected readonly isBase = computed(() => this.scenario()?.isBase ?? false);
  protected readonly result = computed(() => this.calc()?.result ?? null);
  /** Set instead of `calc` while the tax data is missing: only what does not depend on the tax. */
  private readonly partial = signal<Calculation | null>(null);
  /** What can be shown: the full calculation (`result()` is set), else the part without tax. */
  protected readonly shown = computed(() => this.calc() ?? this.partial());
  /** The Sparen group of this scenario; hidden = also no Sparen card. */
  protected readonly savingsGroup = computed(() => this.detail()?.groups.find((g) => g.group.kind === 'SAVINGS') ?? null);
  protected readonly savingsHidden = computed(() => this.savingsGroup()?.group.hidden ?? false);
  /** Sum of the members of the Sparen group: pillar 3a, the split targets and its own positions (display only). */
  protected readonly savingsTotal = computed(() => {
    const r = this.result();
    const g = this.savingsGroup();
    if (!r || !g) { return 0; }
    return savingsGroupTotal(r.pillar3aMonthly, r.allocations ?? {}, r.groupTotals[g.group.name] ?? 0);
  });
  protected readonly primaryRows = computed(() => Object.entries(this.shown()?.result.primaryAmounts ?? {}));
  protected readonly allocations = computed(() => Object.entries(this.result()?.allocations ?? {}));

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      this.taxRequest++;
      clearTimeout(this.taxTimer);
    });
    void this.loadAll();
  }

  // ---- loading ----

  protected async loadAll(selectId?: number): Promise<void> {
    this.loading.set(true);
    const list = await firstValueFrom(this.api.scenarios());
    this.scenarios.set(list);
    const stored = Number(localStorage.getItem(SELECTED_KEY));
    const wanted = selectId ?? this.selectedId() ?? (stored || null);
    const pick = list.find((s) => s.id === wanted) ?? list.find((s) => s.isBase) ?? list[0] ?? null;
    this.selectedId.set(pick?.id ?? null);
    if (pick) {
      await this.loadSelected();
    }
    this.loading.set(false);
  }

  /** Reloads the selected scenario and its calculation (after every change). */
  protected async loadSelected(): Promise<void> {
    const id = this.selectedId();
    if (id === null) { return; }
    localStorage.setItem(SELECTED_KEY, String(id));
    const [detail, calc] = await Promise.all([
      firstValueFrom(this.api.scenario(id)),
      firstValueFrom(this.api.calculation(id)).then(
        (c) => ({ ok: c as Calculation | null, error: null as string | null }),
        (e) => ({ ok: null, error: errorCode(e) }),
      ),
    ]);
    const partial = ['NO_TAX_TABLE', 'NO_MUNICIPALITY'].includes(calc.error ?? '')
      ? await firstValueFrom(this.api.calculationWithoutTax(id)).catch(() => null)
      : null;
    this.detail.set(detail);
    this.partial.set(partial);
    this.calc.set(calc.ok);
    this.calcError.set(calc.error);
    this.scenarios.update((list) => list.map((s) => (s.id === detail.scenario.id ? detail.scenario : s)));
    void this.checkTax(id);
  }

  /** Asks for the state of the tax table and keeps asking while it loads; then the result is calculated again. */
  private async checkTax(id: number): Promise<void> {
    clearTimeout(this.taxTimer);
    const request = ++this.taxRequest;
    let status: TaxStatus | null = null;
    try {
      status = await firstValueFrom(this.api.taxStatus(id));
    } catch {
      // only a hint: without an answer the page stays as it is, and a running load is asked about again
    }
    if (request !== this.taxRequest) { return; }
    const wasLoading = this.taxLoading() !== null;
    if (status) { this.taxStatus.set({ scenarioId: id, status }); }
    if (this.taxLoading()) {
      this.taxTimer = setTimeout(() => void this.checkTax(id), TAX_POLL_MS);
    } else if (wasLoading) {
      await this.loadSelected();
    }
  }

  protected async refreshAfterChange(): Promise<void> {
    this.itemDialog.set(null);
    this.scenarioDialog.set(null);
    this.creditPicker.set(false);
    this.creditInfo.set(null);
    await this.loadAll();
  }

  protected async onSelect(value: string): Promise<void> {
    this.selectedId.set(Number(value));
    this.loading.set(true);
    await this.loadSelected();
    this.loading.set(false);
  }

  // ---- scenarios ----

  protected async submitName(name: string): Promise<void> {
    const action = this.nameAction();
    if (!action) { return; }
    this.nameError.set(null);
    try {
      if (action.kind === 'newGroup') {
        await firstValueFrom(this.api.addGroup(this.selectedId()!, name));
        this.nameAction.set(null);
        await this.loadSelected();
      } else {
        await firstValueFrom(this.api.updateGroup(action.group.id, name, action.group.active));
        this.nameAction.set(null);
        await this.loadSelected();
      }
    } catch (e) {
      this.nameError.set(this.translate.instant('error.' + errorCode(e)));
    }
  }

  protected async onScenarioCreated(id: number): Promise<void> {
    this.scenarioDialog.set(null);
    await this.loadAll(id);
  }

  protected async deleteScenario(): Promise<void> {
    const s = this.scenario();
    if (!s || s.isBase || !confirm(this.translate.instant('scenario.confirmDelete', { name: s.name }))) { return; }
    await this.run(async () => {
      await firstValueFrom(this.api.deleteScenario(s.id));
      this.selectedId.set(null);
      await this.loadAll();
    });
  }

  // ---- groups and items ----

  protected slotItems(gv: GroupView, slot: 'PRIMARY' | 'SECONDARY'): Item[] {
    return gv.items.filter((i) => (i.savingsSlot ?? 'PRIMARY') === slot);
  }

  protected toggleMenu(groupId: number): void {
    this.openMenu.set(this.openMenu() === groupId ? null : groupId);
  }

  /** A click outside the "⋯" menu or Escape closes it. */
  @HostListener('document:click', ['$event'])
  protected onDocumentClick(event: Event): void {
    if (this.openMenu() !== null && !(event.target as Element).closest('.menu')) {
      this.openMenu.set(null);
    }
  }

  @HostListener('document:keydown.escape')
  protected onEscape(): void {
    this.openMenu.set(null);
  }

  protected async toggleGroup(g: Group): Promise<void> {
    await this.run(async () => {
      await firstValueFrom(this.api.updateGroup(g.id, g.name, !g.active));
      await this.loadSelected();
    });
  }

  protected async deleteGroup(g: Group): Promise<void> {
    if (!confirm(this.translate.instant('group.confirmDelete', { name: g.name }))) { return; }
    await this.run(async () => {
      await firstValueFrom(this.api.deleteGroup(g.id));
      await this.loadSelected();
    });
  }

  protected async toggleItem(i: Item, field: 'active' | 'essential'): Promise<void> {
    const body: ItemBody = {
      name: i.name, amount: i.amount, timesPerYear: i.timesPerYear, kind: i.kind, sharedBy: i.sharedBy,
      note: i.note, active: i.active, essential: i.essential, accountId: i.accountId,
    };
    body[field] = !i[field];
    await this.run(async () => {
      await firstValueFrom(this.api.updateItem(i.id, body));
      await this.loadSelected();
    });
  }

  /** From the first switch on, the credit no longer follows its dates in this scenario. */
  protected async toggleCredit(c: BudgetCredit): Promise<void> {
    await this.run(async () => {
      await firstValueFrom(this.api.switchCredit(this.selectedId()!, c.credit.id, !c.countsNow));
      await this.loadSelected();
    });
  }

  /** "ab 01.2029" before the repayment starts, then "bis 12.2033". */
  protected creditMeta(c: BudgetCredit): { key: string; params: { month: string } } {
    const started = c.credit.repaymentStart.slice(0, 7) <= new Date().toLocaleDateString('sv').slice(0, 7);
    return started
      ? { key: 'credit.until', params: { month: monthText(c.lastPayment) } }
      : { key: 'credit.from', params: { month: monthText(c.credit.repaymentStart) } };
  }

  protected creditIds(): number[] {
    return this.detail()?.credits.map((c) => c.credit.id) ?? [];
  }

  // ---- savings positions ----

  protected isCollapsed(groupId: number): boolean {
    return this.collapsedGroups().has(groupId);
  }

  protected toggleCollapsed(groupId: number): void {
    this.collapsedGroups.update((s) => {
      const next = new Set(s);
      if (!next.delete(groupId)) { next.add(groupId); }
      return next;
    });
  }

  protected openScenario(): void {
    this.scenarioDialog.set({ create: false });
  }

  protected newScenario(): void {
    this.scenarioDialog.set({ create: true });
  }

  protected openDetail(name: string): void {
    if (!this.calc()) { return; } // the detail view needs the full calculation
    this.detailName.set(name);
  }

  /** Runs a change and shows a readable message if the server refuses it. */
  private async run(action: () => Promise<void>): Promise<void> {
    this.actionError.set(null);
    try {
      await action();
    } catch (e) {
      this.actionError.set(errorCode(e));
    }
  }

  /** Translation key for the short "how often" label of an item. */
  protected intervalKey(i: Item): string {
    if (i.kind === 'PER_WEEK' || i.kind === 'PER_WORKDAY') { return 'interval.short.' + i.kind; }
    const names: Record<number, string> = { 12: 'MONTHLY', 4: 'QUARTERLY', 1: 'YEARLY' };
    return 'interval.short.' + (names[i.timesPerYear] ?? 'CUSTOM');
  }

  protected nameDialogTitle(): string {
    const a = this.nameAction();
    return a?.kind === 'renameGroup' ? 'group.rename' : 'group.new';
  }

  protected nameDialogInitial(): string {
    const a = this.nameAction();
    return a?.kind === 'renameGroup' ? a.group.name : '';
  }
}
