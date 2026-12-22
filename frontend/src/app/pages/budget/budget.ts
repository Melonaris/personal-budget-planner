import { CdkDrag, CdkDragDrop, CdkDragHandle, CdkDropList } from '@angular/cdk/drag-drop';
import { NgTemplateOutlet } from '@angular/common';
import { Component, DestroyRef, ElementRef, HostListener, Injector, afterNextRender, computed, effect, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { Observable, firstValueFrom } from 'rxjs';
import { ApiService, errorCode, errorParams } from '../../core/api.service';
import { ChfPipe } from '../../core/chf.pipe';
import { TargetDialog, TargetSubject } from './target-dialog';
import { BudgetCredit, Calculation, Group, GroupView, Item, ItemBody, Scenario, ScenarioDetail, ShareCheck, ShareTargetBody, Target, TaxStatus } from '../../core/models';
import { TargetPill, percentText, ruleText, targetPill } from '../../core/share-target';
import { NameDialog } from '../../ui/name-dialog';
import { currentMonth, forecastChoice, forecastLast } from '../../core/forecast';
import { monthText } from '../../core/month';
import { CreditInfo } from './credit-info';
import { CreditPicker } from './credit-picker';
import { DatePicker } from '../../ui/date-picker';
import { ItemDialog } from './item-dialog';
import { OrderQueue, moveWithin } from '../../core/order';
import { SELECTED_KEY, rememberScenario } from '../../core/selected-scenario';
import { TabContext } from '../../core/tab-context';
import { NoteIcon } from '../../ui/note-icon';
import { ElementInjector } from '../../ui/element-injector';
import { PositionDetail } from './position-detail';
import { SavingsDialog } from './savings-dialog';
import { ScenarioDialog } from './scenario-dialog';
import { toBody } from './tax-dialog';
import { warningParts } from '../../core/warnings';
import { FormulaVariable } from '../../core/formula-suggest';
import { TaxQueue } from './tax-queue';

type NameAction = { kind: 'newGroup' } | { kind: 'renameGroup'; group: Group };

const TAX_POLL_MS = 3000;
/** Stands for the Kredite group, which is not a stored group and so has no id. */
const CREDITS_ID = 0;

/** Main page: pick a scenario, edit groups and items, see the monthly result. */
@Component({
  selector: 'app-budget',
  imports: [RouterLink, NgTemplateOutlet, TranslatePipe, ChfPipe, ItemDialog, ScenarioDialog, SavingsDialog, PositionDetail, TargetDialog, TaxQueue, NameDialog, DatePicker, CreditPicker, CreditInfo, CdkDropList, CdkDrag, CdkDragHandle, ElementInjector, NoteIcon],
  templateUrl: './budget.html',
  styleUrl: './budget.scss',
})
export class BudgetPage {
  private readonly api = inject(ApiService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly translate = inject(TranslateService);
  private readonly injector = inject(Injector);
  protected readonly tab = inject(TabContext);
  private readonly orders = new OrderQueue(() => this.loadSelected(), (e) => this.actionError.set(errorCode(e)));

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
  /** Values for the message of actionError, e.g. the formulas that block a delete. */
  protected readonly actionParams = signal<Record<string, string>>({});
  /** The calculation failed because there is nothing to calculate the taxes with. */
  protected readonly taxDataMissing = computed(() => ['NO_TAX_TABLE', 'NO_MUNICIPALITY'].includes(this.calcError() ?? ''));

  private readonly taxStatus = signal<{ scenarioId: number; status: TaxStatus } | null>(null);
  /** The tax status while the table of the selected scenario is loading or waiting for it, else null. */
  protected readonly taxLoading = computed(() => {
    const t = this.taxStatus();
    return t && t.scenarioId === this.selectedId() && (t.status.loading || t.status.queuePosition !== null) ? t.status : null;
  });
  private taxTimer: ReturnType<typeof setTimeout> | undefined;
  /** only the answer to the latest status request counts */
  private taxRequest = 0;

  protected readonly itemDialog = signal<{ item: Item | null; groupId: number; savings: boolean } | null>(null);
  /** Groups that are folded to their title and sum (all groups start expanded). */
  protected readonly collapsedGroups = signal<ReadonlySet<number>>(new Set());
  /** lights up the positions marked "notwendig" and greys out the others; only changes how the page looks */
  protected readonly highlightEssential = signal(false);
  /** The scenario dialog: settings of the selected scenario, or a new copy of it. */
  protected readonly scenarioDialog = signal<{ create: boolean } | null>(null);
  protected readonly savingsOpen = signal(false);
  protected readonly creditPicker = signal(false);
  protected readonly creditInfo = signal<BudgetCredit | null>(null);
  /** The month of the savings forecast ("2031-03"); null = today, everything as usual. */
  protected readonly forecastMonth = signal<string | null>(null);
  /** The month picker's range: from this month to the same month 50 years ahead. */
  protected readonly thisMonth = currentMonth(new Date());
  protected readonly lastForecastMonth = forecastLast(new Date());
  /** What the picker shows: the forecast month, today's month while there is none. */
  protected readonly forecastValue = computed(() => this.forecastMonth() ?? this.thisMonth);
  protected readonly forecastLabel = computed(() => {
    const m = this.forecastMonth();
    return m ? new Date(+m.slice(0, 4), +m.slice(5, 7) - 1, 1).toLocaleDateString('de-CH', { month: 'long', year: 'numeric' }) : '';
  });
  protected onForecast(month: string): void {
    this.forecastMonth.set(forecastChoice(month, new Date()));
  }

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

  /** What a formula can use, with the monthly values of the budget as shown (null while unknown, e.g. without tax). */
  protected readonly formulaVariables = computed<FormulaVariable[]>(() => {
    const d = this.detail();
    if (!d) { return []; }
    const c = this.shown();
    const groups = new Map(d.groups.map((g) => [g.group.id, g.group.name]));
    const items = new Map(d.groups.flatMap((g) => g.items.map((i) => [i.id, i.name] as const)));
    const value = (v: number | null | undefined) => (v === undefined || v === null ? null : v);
    const own: FormulaVariable[] = (d.variables ?? []).map((v) => v.type === 'GROUP'
      ? { ...v, label: groups.get(v.id) ?? '', value: value(c?.result?.groupTotals?.[groups.get(v.id) ?? '']) }
      : { ...v, label: items.get(v.id) ?? '', value: value(c?.itemMonthly?.[v.id]) });
    const income = (variable: string, v: number | null | undefined): FormulaVariable =>
      ({ variable, type: 'INCOME', label: 'item.variable.' + variable, id: null, groupId: null, value: value(v) });
    return [...own, income('brutto', c?.result?.grossMonthly), income('netto', c?.result?.net),
      income('netto_nach_steuern', c?.result?.disposable)];
  });
  /** The Sparen group of this scenario; hidden = also no Sparen card. */
  protected readonly savingsGroup = computed(() => this.detail()?.groups.find((g) => g.group.kind === 'SAVINGS') ?? null);
  private readonly tr = (key: string, params?: Record<string, unknown>): string => this.translate.instant(key, params);

  /** The share as shown: rounded down for "at least" (below 1 % it reads "<1"), up for "at most". */
  protected percentText(p: number, target?: ShareTargetBody | null): string {
    return percentText(p, this.tr, target?.mode);
  }

  // ---- target shares ----

  /** The group or Sparen group whose target dialog is open. */
  protected readonly targetGroup = signal<Group | null>(null);

  /** The stored target of a group (of the Sparen group: the savings target). */
  protected groupTarget(groupId: number): ShareTargetBody | null {
    return this.detail()?.shareTargets?.find((t) => t.groupId === groupId) ?? null;
  }

  protected itemTarget(itemId: number): ShareTargetBody | null {
    return this.detail()?.shareTargets?.find((t) => t.itemId === itemId) ?? null;
  }

  /** The pill of a group; the Sparen group's is on the Sparen card. */
  protected groupPill(g: Group): TargetPill | null {
    return g.kind === 'SAVINGS' ? null : targetPill(this.groupTarget(g.id), this.shown()?.groupTargets?.[g.id]);
  }

  protected itemPill(i: Item): TargetPill | null {
    return targetPill(this.itemTarget(i.id), this.shown()?.itemTargets?.[i.id]);
  }

  /** "Ziel nicht eingehalten: höchstens 30 % vom Bruttolohn." */
  protected missedText(target: ShareTargetBody | null): string {
    return target ? this.tr('target.missed', { rule: ruleText(target, this.tr) }) : '';
  }

  /** The tooltip of a pill: what the share is of, "31 % vom Bruttolohn". */
  protected pillTitle(p: TargetPill, target: ShareTargetBody | null): string {
    return p.percent === null || !target ? '' : this.percentText(p.percent, target) + ' % ' + this.tr('target.of' + target.base);
  }

  /** The savings target (the Sparen group's); null when it was removed. */
  protected readonly savingsTarget = computed(() => {
    const sg = this.savingsGroup();
    return sg ? this.groupTarget(sg.group.id) : null;
  });

  /**
   * The pill of the savings: from the savings target, or a neutral share of net after taxes without one. While the
   * tax is missing the share is pending.
   */
  protected readonly savingsPill = computed<(TargetPill & { neutral: boolean }) | null>(() => {
    const target = this.savingsTarget();
    if (target) {
      const p = targetPill(target, this.shown()?.savingsTarget);
      return p && { ...p, neutral: false };
    }
    if (!this.result()) { return { tone: 'pending', percent: null, missed: false, neutral: true }; }
    const percent = this.result()!.surplusPercent;
    return percent === null ? null : { tone: 'ok', percent, missed: false, neutral: true };
  });

  /** What the savings share is of: the target's base, else net after taxes. */
  protected savingsOfText(): string {
    return this.tr('target.of' + (this.savingsTarget()?.base ?? 'NET_AFTER_TAX'));
  }

  /** The message under the Sparen heading, where the pill only shows the share. */
  protected savingsMissedText(): string {
    const t = this.savingsTarget();
    return t ? this.tr('target.savingsMissed', { rule: ruleText(t, this.tr) }) : '';
  }

  /** The red pill where there is room for it (Sparen group hidden): the share and that the target is missed. */
  protected savingsLongText(p: TargetPill): string {
    const text = this.savingsMissedText();
    return p.percent === null ? text : this.percentText(p.percent, this.savingsTarget()) + ' %: ' + text;
  }

  protected targetSubject(g: Group): TargetSubject {
    return g.kind === 'SAVINGS' ? 'SAVINGS' : 'GROUP';
  }

  protected targetCheck(g: Group): ShareCheck | null {
    const c = this.shown();
    return (g.kind === 'SAVINGS' ? c?.savingsTarget : c?.groupTargets?.[g.id]) ?? null;
  }

  protected async saveGroupTarget(g: Group, body: ShareTargetBody | null): Promise<void> {
    this.targetGroup.set(null);
    await this.run(async () => {
      await firstValueFrom(this.api.saveShareTarget('groups', g.id, body));
      await this.loadSelected();
    });
  }

  protected readonly savingsHidden = computed(() => this.savingsGroup()?.group.hidden ?? false);
  /** Sum of the members of the Sparen group: primary amounts, the split and its own positions. */
  protected readonly savingsTotal = computed(() => this.result()?.savingsTotal ?? 0);
  /** The groups that can be reordered: all but the Sparen group, which stays last. */
  protected readonly normalGroups = computed(() => this.detail()?.groups.filter((g) => g.group.kind !== 'SAVINGS') ?? []);
  protected readonly primaryRows = computed(() => this.targetRows('PRIMARY', this.shown()?.result.primaryAmounts));
  protected readonly fixedRows = computed(() => this.targetRows('FIXED', this.result()?.allocations));
  protected readonly percentRows = computed(() => this.targetRows('PERCENT', this.result()?.allocations));
  protected readonly splitRows = computed(() => [...this.fixedRows(), ...this.percentRows()]);

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      this.taxRequest++;
      clearTimeout(this.taxTimer);
    });
    effect(() => {
      const id = this.selectedId();
      if (id === null) { return; }
      this.tab.setRef(id);
      if (this.tab.focused()) { rememberScenario(id); }
    });
    this.tab.onStale(() => this.loadAll());
    void this.loadAll();
  }

  // ---- loading ----

  protected async loadAll(selectId?: number): Promise<void> {
    this.loading.set(true);
    const list = await firstValueFrom(this.api.scenarios());
    this.scenarios.set(list);
    const stored = Number(localStorage.getItem(SELECTED_KEY));
    const wanted = selectId ?? this.selectedId() ?? this.tab.ref() ?? (stored || null);
    const pick = list.find((s) => s.id === wanted) ?? list.find((s) => s.isBase) ?? list[0] ?? null;
    this.selectedId.set(pick?.id ?? null);
    if (pick) {
      await this.loadSelected();
    }
    this.loading.set(false);
  }

  /** Reloads the selected scenario and its calculation (after every change). `background`: not because of the user. */
  protected async loadSelected(background = false): Promise<void> {
    const id = this.selectedId();
    if (id === null) { return; }
    const [detail, calc] = await Promise.all([
      firstValueFrom(this.api.scenario(id, background)),
      firstValueFrom(this.api.calculation(id, background)).then(
        (c) => ({ ok: c as Calculation | null, error: null as string | null }),
        (e) => ({ ok: null, error: errorCode(e) }),
      ),
    ]);
    const partial = ['NO_TAX_TABLE', 'NO_MUNICIPALITY'].includes(calc.error ?? '')
      ? await firstValueFrom(this.api.calculationWithoutTax(id, background)).catch(() => null)
      : null;
    if (this.selectedId() !== id) { return; } // another budget was picked meanwhile
    this.detail.set(detail);
    this.partial.set(partial);
    this.calc.set(calc.ok);
    this.calcError.set(calc.error);
    this.scenarios.update((list) => list.map((s) => (s.id === detail.scenario.id ? detail.scenario : s)));
    void this.checkTax(id, background);
  }

  /** Asks for the state of the tax table and keeps asking while it loads; then the result is calculated again. */
  private async checkTax(id: number, background: boolean): Promise<void> {
    clearTimeout(this.taxTimer);
    const request = ++this.taxRequest;
    let status: TaxStatus | null = null;
    try {
      status = await firstValueFrom(this.api.taxStatus(id, background));
    } catch {
      // only a hint: without an answer the page stays as it is, and a running load is asked about again
    }
    if (request !== this.taxRequest) { return; }
    const wasLoading = this.taxLoading() !== null;
    if (status) { this.taxStatus.set({ scenarioId: id, status }); }
    if (this.taxLoading()) {
      this.taxTimer = setTimeout(() => void this.checkTax(id, true), TAX_POLL_MS);
    } else if (wasLoading) {
      await this.loadSelected(true);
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
      this.nameError.set(this.translate.instant('error.' + errorCode(e), errorParams(e)));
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

  /** The savings positions of one rule in their stored order, with the amounts of the calculation. */
  private targetRows(rule: Target['kind'], amounts: Record<string, number> | undefined) {
    return (this.detail()?.savingsTargets ?? [])
      .filter((t) => t.kind === rule && amounts?.[t.name] !== undefined)
      .map((t) => ({ id: t.id, name: t.name, note: t.note, essential: t.essential, amount: amounts![t.name] }));
  }

  // ---- order (drag and drop, or the arrow keys on a handle) ----

  protected moveGroup(from: number, to: number): void {
    const d = this.detail()!;
    const groups = moveWithin(d.groups, (g) => g.group.kind !== 'SAVINGS', from, to);
    if (!groups) { return; }
    this.detail.set({ ...d, groups });
    const ids = groups.filter((g) => g.group.kind !== 'SAVINGS').map((g) => g.group.id);
    this.saveOrder(() => this.api.orderGroups(d.scenario.id, ids));
  }

  /** slot: in the Sparen group positions only move within primary or secondary; null in the other groups. */
  protected moveItem(gv: GroupView, slot: 'PRIMARY' | 'SECONDARY' | null, from: number, to: number): void {
    const d = this.detail()!;
    const items = moveWithin(gv.items, (i) => slot === null || (i.savingsSlot ?? 'PRIMARY') === slot, from, to);
    if (!items) { return; }
    this.detail.set({ ...d, groups: d.groups.map((g) => (g.group.id === gv.group.id ? { ...g, items } : g)) });
    this.saveOrder(() => this.api.orderItems(gv.group.id, items.map((i) => i.id)));
  }

  protected moveTarget(rule: Target['kind'], from: number, to: number): void {
    const d = this.detail()!;
    const savingsTargets = moveWithin(d.savingsTargets, (t) => t.kind === rule, from, to);
    if (!savingsTargets) { return; }
    this.detail.set({ ...d, savingsTargets });
    this.saveOrder(() => this.api.orderTargets(d.scenario.id, savingsTargets.map((t) => t.id)));
  }

  protected dropped(event: CdkDragDrop<unknown>, move: (from: number, to: number) => void): void {
    move(event.previousIndex, event.currentIndex);
  }

  /** Moving a row takes the focus from its handle: give it back, so the arrow key can be pressed again. */
  protected arrowMove(event: Event, move: () => void): void {
    event.preventDefault();
    const handle = event.target as HTMLElement;
    move();
    afterNextRender(() => handle.focus(), { injector: this.injector });
  }

  /** The list already shows the new order. */
  private saveOrder(save: () => Observable<void>): void {
    this.actionError.set(null);
    void this.orders.add(() => firstValueFrom(save()));
  }

  protected toggleMenu(groupId: number): void {
    this.openMenu.set(this.openMenu() === groupId ? null : groupId);
  }

  /** Not one of the same page in another column. */
  private inOwnMenu(target: Element): boolean {
    return target.closest('.menu') !== null && this.host.nativeElement.contains(target);
  }

  /** A click outside the "⋯" menu or Escape closes it. */
  @HostListener('document:click', ['$event'])
  protected onDocumentClick(event: Event): void {
    if (this.openMenu() !== null && !this.inOwnMenu(event.target as Element)) {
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

  /** Switches to the Monatsbudget and opens the same position there, where balances can be changed. */
  protected async openInBase(name: string): Promise<void> {
    const base = this.scenarios().find((s) => s.isBase);
    if (!base) { return; }
    this.detailName.set(null);
    await this.onSelect(String(base.id));
    this.openDetail(name);
  }

  /** Runs a change and shows a readable message if the server refuses it. */
  private async run(action: () => Promise<void>): Promise<void> {
    this.actionError.set(null);
    this.actionParams.set({});
    try {
      await action();
    } catch (e) {
      this.actionParams.set(errorParams(e));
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
