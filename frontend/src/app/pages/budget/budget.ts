import { DecimalPipe, NgTemplateOutlet } from '@angular/common';
import { Component, HostListener, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../../core/api.service';
import { ChfPipe, PctPipe } from '../../core/chf.pipe';
import { Calculation, Group, GroupView, Item, ItemBody, RequiredGross, Scenario, ScenarioDetail } from '../../core/models';
import { NameDialog } from '../../ui/name-dialog';
import { ItemDialog } from './item-dialog';
import { savingsGroupTotal } from '../../core/savings';
import { SavingsDialog } from './savings-dialog';
import { ScenarioDialog } from './scenario-dialog';
import { TaxDialog, toBody } from './tax-dialog';
import { warningParts } from '../../core/warnings';

type NameAction = { kind: 'newScenario' } | { kind: 'newGroup' } | { kind: 'renameGroup'; group: Group };

const SELECTED_KEY = 'budget.selectedScenario';

/** Main page: pick a scenario, edit groups and items, see the monthly result. */
@Component({
  selector: 'app-budget',
  imports: [RouterLink, DecimalPipe, NgTemplateOutlet, TranslatePipe, ChfPipe, PctPipe, ItemDialog, TaxDialog, ScenarioDialog, SavingsDialog, NameDialog],
  templateUrl: './budget.html',
  styleUrl: './budget.scss',
})
export class BudgetPage {
  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);

  protected readonly warningParts = warningParts;
  protected readonly loading = signal(true);
  protected readonly scenarios = signal<Scenario[]>([]);
  protected readonly selectedId = signal<number | null>(null);
  protected readonly detail = signal<ScenarioDetail | null>(null);
  protected readonly calc = signal<Calculation | null>(null);
  protected readonly calcError = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);

  protected readonly itemDialog = signal<{ item: Item | null; groupId: number; savings: boolean } | null>(null);
  protected readonly taxOpen = signal(false);
  protected readonly scenarioOpen = signal(false);
  protected readonly savingsOpen = signal(false);
  /** a Sparen position the user wants to remove: the dialog opens without it and shows what is left */
  protected readonly removeName = signal<string | null>(null);
  protected readonly nameAction = signal<NameAction | null>(null);
  protected readonly nameError = signal<string | null>(null);
  protected readonly editBalance = signal<number | null>(null);
  /** Id of the group whose "⋯" menu is open (at most one). */
  protected readonly openMenu = signal<number | null>(null);

  protected readonly requiredTarget = signal<number | null>(null);
  protected readonly required = signal<RequiredGross | null>(null);
  protected readonly requiredError = signal<string | null>(null);

  protected readonly scenario = computed(() => this.detail()?.scenario ?? null);
  protected readonly result = computed(() => this.calc()?.result ?? null);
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
  protected readonly primaryRows = computed(() => Object.entries(this.result()?.primaryAmounts ?? {}));
  protected readonly allocations = computed(() => Object.entries(this.result()?.allocations ?? {}));
  protected readonly emergencyPercent = computed(() => {
    const r = this.result();
    const balance = this.calc()?.emergencyBalance;
    if (!r || balance === undefined || r.emergencyTarget <= 0) { return 0; }
    return Math.min(100, Math.round((balance / r.emergencyTarget) * 100));
  });

  constructor() {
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
    this.detail.set(detail);
    this.calc.set(calc.ok);
    this.calcError.set(calc.error);
    this.required.set(null);
    this.scenarios.update((list) => list.map((s) => (s.id === detail.scenario.id ? detail.scenario : s)));
  }

  protected async refreshAfterChange(): Promise<void> {
    this.itemDialog.set(null);
    this.scenarioOpen.set(false);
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
      if (action.kind === 'newScenario') {
        const created = await firstValueFrom(this.api.createScenario(name, this.selectedId()));
        this.nameAction.set(null);
        await this.loadAll(created.id);
      } else if (action.kind === 'newGroup') {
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

  // ---- savings: quick edit of the emergency fund balance ----

  protected removeSavings(name: string): void {
    this.removeName.set(name);
    this.savingsOpen.set(true);
  }

  protected startEditBalance(): void {
    this.editBalance.set(this.calc()?.emergencyBalance ?? this.scenario()?.emergencyBalance ?? 0);
  }

  protected async saveBalance(): Promise<void> {
    const s = this.scenario();
    const value = this.editBalance();
    if (!s || value === null || value < 0) { return; }
    await this.run(async () => {
      if (this.calc()?.emergencyFromLedger) {
        // the ledger is the source: the new stand is booked as a correction
        await firstValueFrom(this.api.setEmergencyBalance(value));
      } else {
        await firstValueFrom(this.api.updateScenario(s.id, { ...toBody(s), emergencyBalance: value }));
      }
      this.editBalance.set(null);
      await this.loadSelected();
    });
  }

  // ---- required gross ----

  protected async computeRequired(): Promise<void> {
    const id = this.selectedId();
    if (id === null) { return; }
    this.requiredError.set(null);
    try {
      this.required.set(await firstValueFrom(this.api.requiredGross(id, this.requiredTarget())));
    } catch (e) {
      this.required.set(null);
      this.requiredError.set(errorCode(e));
    }
  }

  protected setRequiredTarget(value: string): void {
    this.requiredTarget.set(value.trim() === '' ? null : Number(value));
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
    return a?.kind === 'newScenario' ? 'scenario.new' : a?.kind === 'renameGroup' ? 'group.rename' : 'group.new';
  }

  protected nameDialogLabel(): string {
    return this.nameAction()?.kind === 'newScenario' ? 'scenario.name' : 'group.name';
  }

  protected nameDialogInitial(): string {
    const a = this.nameAction();
    return a?.kind === 'renameGroup' ? a.group.name : '';
  }
}
