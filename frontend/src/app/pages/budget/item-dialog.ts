import { Component, ElementRef, OnInit, inject, input, output, signal, viewChild } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode, errorParams } from '../../core/api.service';
import { ChfPipe } from '../../core/chf.pipe';
import { FormulaVariable, formulaLines, insertVariable, suggest, wordAt } from '../../core/formula-suggest';
import { Account, Item, ItemBody, Kind, ShareCheck, ShareTargetBody } from '../../core/models';
import { ruleText } from '../../core/share-target';
import { TargetDialog } from './target-dialog';
import { Modal } from '../../ui/modal';
import { Segmented, SegmentedOption } from '../../ui/segmented';

type IntervalChoice = 'MONTHLY' | 'QUARTERLY' | 'YEARLY' | 'CUSTOM';

const TIMES: Record<Exclude<IntervalChoice, 'CUSTOM'>, number> = { MONTHLY: 12, QUARTERLY: 4, YEARLY: 1 };

/** A plain amount: digits with an optional decimal point (or comma). */
const NUMBER = /^\s*\d+([.,]\d+)?\s*$/;

/** Whether the amount is typed as a number or as a formula. */
type AmountMode = 'AMOUNT' | 'FORMULA';

/** Kinds a formula can have: it is a monthly amount, so only Fester and Geteilter Betrag. */
const FORMULA_KINDS: Kind[] = ['FIXED', 'SHARED'];

/** Create or edit one budget item. */
@Component({
  selector: 'app-item-dialog',
  imports: [ChfPipe, Modal, ReactiveFormsModule, Segmented, TargetDialog, TranslatePipe],
  template: `
    <app-modal [title]="(item() ? 'item.edit' : 'item.new') | translate" (closed)="closed.emit()">
      <form class="stack" [formGroup]="form" (ngSubmit)="save()">
        <label>
          {{ 'item.name' | translate }}
          <input formControlName="name" maxlength="200" autofocus />
        </label>
        <div class="amount">
          <label for="item-amount">{{ amountLabel() | translate }}</label>
          <div class="form-grid amount-row">
            @if (!savings()) {
              <app-segmented class="fill" [options]="modes" [label]="'item.amountMode' | translate" [value]="mode()"
                             (valueChange)="setMode($any($event))" />
            }
            @if (formula()) {
              <!-- the "=" says that this is a formula; it is not part of the text and cannot be deleted -->
              <div class="formula-field">
                <span class="equals" aria-hidden="true">=</span>
                <input #formulaInput id="item-amount" formControlName="formula" autocomplete="off" spellcheck="false"
                       autocapitalize="off" [attr.aria-description]="'item.formulaHelp' | translate"
                       role="combobox" aria-autocomplete="list" aria-controls="formula-suggestions"
                       [attr.aria-expanded]="suggestions().length > 0"
                       [attr.aria-activedescendant]="suggestions().length ? 'formula-option-' + active() : null"
                       (input)="refreshSuggestions()" (click)="refreshSuggestions()" (keydown)="onFormulaKey($event)"
                       (keyup)="onFormulaKeyUp($event)" (blur)="suggestions.set([])" />
              </div>
              <!-- hovering the field shows the whole formula; a line breaks only before an added or subtracted part
                   that no longer fits. It is the field's own text again, so screen readers skip it. The suggestions
                   take its place while open. -->
              @if (formulaTip().length && !suggestions().length) {
                <div class="formula-tip" aria-hidden="true">
                  @for (part of formulaTip(); track $index) {
                    <span class="part"><span class="op">{{ part.op }}</span> {{ part.text }}</span>{{ ' ' }}
                  }
                </div>
              }
              @if (suggestions().length) {
                <!-- mousedown, not click: the field keeps its focus and its cursor -->
                <ul id="formula-suggestions" class="suggestions" role="listbox"
                    [attr.aria-label]="'item.suggestions' | translate">
                  @for (v of suggestions(); track v.variable; let n = $index) {
                    <li role="option" [id]="'formula-option-' + n" [attr.aria-selected]="n === active()"
                        [class.active]="n === active()" (mousedown)="$event.preventDefault(); pick(v)"
                        (mousemove)="active.set(n)">
                      <span class="var">{{ v.variable }}</span>
                      <span class="what">{{ describe(v) }}</span>
                      <span class="value">{{ v.value === null ? '–' : (v.value | chf) }}</span>
                    </li>
                  }
                </ul>
              }
            } @else {
              <input id="item-amount" inputmode="decimal" autocomplete="off" formControlName="amount" />
            }
          </div>
        </div>
        @if (formula()) { <p class="muted small">{{ 'item.formulaHelp' | translate }}</p> }

        <!-- Art der Berechnung, with "Aufgeteilt auf" next to it for Geteilter Betrag -->
        <div class="form-grid">
          <label>
            {{ 'item.kind' | translate }}
            <select formControlName="kind">
              @for (k of kindChoices(); track k) { <option [value]="k">{{ 'kind.' + k | translate }}</option> }
            </select>
          </label>
          @if (form.controls.kind.value === 'SHARED') {
            <label>
              {{ 'item.sharedBy' | translate }}
              <input type="number" min="1" max="20" formControlName="sharedBy" />
            </label>
          }
        </div>
        <!-- only Pro Woche and Pro Arbeitstag need their conversion explained; the other kinds explain themselves -->
        @if (form.controls.kind.value === 'PER_WEEK' || form.controls.kind.value === 'PER_WORKDAY') {
          <p class="muted small">{{ 'kindHelp.' + form.controls.kind.value | translate }}</p>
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

        <!-- Zahlung (and its own count per year) and Konto share a line; Pro Woche and Pro Arbeitstag have no Zahlung -->
        <div class="form-grid">
          @if (usesInterval()) {
            <!-- a disabled field gets no hover of its own, so the tooltip sits on the label around it too -->
            <label [attr.title]="formula() ? ('item.formulaMonthly' | translate) : null">
              {{ 'item.interval' | translate }}
              <select formControlName="interval" [attr.title]="formula() ? ('item.formulaMonthly' | translate) : null"
                      [attr.aria-description]="formula() ? ('item.formulaMonthly' | translate) : null">
                <option value="MONTHLY">{{ 'interval.MONTHLY' | translate }}</option>
                <option value="QUARTERLY">{{ 'interval.QUARTERLY' | translate }}</option>
                <option value="YEARLY">{{ 'interval.YEARLY' | translate }}</option>
                <option value="CUSTOM">{{ 'interval.CUSTOM' | translate }}</option>
              </select>
            </label>
          }
          @if (usesInterval() && form.controls.interval.value === 'CUSTOM' && !formula()) {
            <label>
              {{ 'item.timesPerYear' | translate }}
              <input type="number" min="1" max="366" formControlName="times" />
            </label>
          }
          <label>
            {{ 'item.account' | translate }}
            <select formControlName="accountId">
              <option [ngValue]="null">{{ 'item.noAccount' | translate }}</option>
              @for (a of accounts(); track a.id) { <option [ngValue]="a.id">{{ a.name }}</option> }
            </select>
          </label>
        </div>
        <label>
          {{ 'item.note' | translate }}
          <input formControlName="note" />
        </label>
        <div class="row">
          <!-- the base scenario has no switches; what is still off there can be switched on -->
          @if (!base() || item()?.active === false) {
            <label class="switch"><input type="checkbox" formControlName="active" />{{ 'item.active' | translate }}</label>
          }
          <label class="switch"><input type="checkbox" formControlName="essential" />{{ 'item.essential' | translate }}</label>
        </div>
        <p class="muted small">{{ 'item.essentialHelp' | translate }}</p>

        <!-- positions inside Sparen have no target share: only the savings as a whole have one -->
        @if (!savings()) {
          <div class="row target-row">
            <span class="grow target-text">
              <span class="label">{{ 'target.title' | translate }}</span>
              <span class="muted small">{{ targetText() }}</span>
            </span>
            <button type="button" class="secondary" (click)="targetOpen.set(true)">{{ (targetDraft() ? 'target.change' : 'target.set') | translate }}</button>
          </div>
        }

        @if (error()) { <div class="banner error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="form.invalid || busy()">{{ 'common.save' | translate }}</button>
          @if (item()) {
            <span class="grow"></span>
            <button type="button" class="danger" (click)="remove()" [disabled]="busy()">{{ 'common.delete' | translate }}</button>
          }
        </div>
      </form>
      @if (targetOpen()) {
        <app-target-dialog [initial]="targetDraft()" subject="ITEM" [name]="form.controls.name.value" [check]="targetCheck()"
                           (done)="setTarget($event)" (cancelled)="targetOpen.set(false)" />
      }
    </app-modal>
  `,
  styles: `
    .amount { display: flex; flex-direction: column; gap: .25rem; }
    .target-text { display: flex; flex-direction: column; min-width: 0; }
    .target-text .label { font-size: .9rem; font-weight: 600; }
    .amount > label { font-size: .9rem; font-weight: 600; }
    /* slider and field in the same columns as Art der Berechnung and Zahlung below (form-grid), equally high */
    .amount-row { position: relative; align-items: stretch; min-height: var(--tap); }
    .amount-row > app-segmented, .amount-row > input, .formula-field { min-width: 0; }
    .amount-row app-segmented { display: flex; }
    .formula-field input { height: 100%; }
    .formula-field { position: relative; }
    .formula-field input { padding-left: 1.9rem; font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; }
    /* as wide as slider and field together, so names and amounts fit */
    .suggestions {
      position: absolute; z-index: 10; left: 0; right: 0; top: calc(100% + 4px); margin: 0; padding: .25rem;
      list-style: none; background: #fff; border: 1px solid var(--line); border-radius: 8px;
      box-shadow: 0 6px 20px rgba(0, 0, 0, .12); max-height: 16rem; overflow-y: auto; overflow-x: hidden;
    }
    .suggestions li {
      display: grid; grid-template-columns: auto minmax(0, 1fr) auto; gap: .75rem; align-items: baseline;
      padding: .45rem .6rem; border-radius: 6px; cursor: pointer; font-size: .9rem; font-weight: 400;
    }
    .suggestions li.active { background: var(--primary-soft); }
    .suggestions .var { font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; color: var(--primary-dark); }
    .suggestions .what { color: var(--muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .suggestions .value { font-variant-numeric: tabular-nums; }
    /* the payment is locked while the amount is a formula: grey, so it reads as not changeable */
    select:disabled {
      background-color: var(--excluded); color: var(--muted); border-color: var(--line); cursor: not-allowed;
      background-image: none; opacity: 1;
    }
    /* the formula on hover: like the suggestion list, appearing after a short pause */
    .formula-tip {
      position: absolute; z-index: 10; left: 0; right: 0; top: calc(100% + 4px); padding: .5rem .75rem;
      background: #fff; border: 1px solid var(--line); border-radius: 8px; box-shadow: 0 6px 20px rgba(0, 0, 0, .12);
      font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; font-size: .9rem; line-height: 1.6;
      overflow-wrap: anywhere; pointer-events: none;
      opacity: 0; visibility: hidden; transform: translateY(-2px);
      transition: opacity .15s, transform .15s, visibility 0s .15s;
    }
    .formula-field:hover ~ .formula-tip {
      opacity: 1; visibility: visible; transform: none; transition: opacity .15s .4s, transform .15s .4s, visibility 0s .4s;
    }
    /* a part stays on one line as long as it fits; only one longer than the box breaks inside */
    .formula-tip .part { display: inline-block; max-width: 100%; }
    .formula-tip .op { color: var(--primary); font-weight: 700; }
    .equals {
      position: absolute; left: .75rem; top: 50%; transform: translateY(-50%); pointer-events: none;
      color: var(--primary); font-weight: 700; font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    }
  `,
})
export class ItemDialog implements OnInit {
  readonly item = input<Item | null>(null);
  /** What a formula can use, with today's monthly values; the position itself and its group are left out. */
  readonly variables = input<FormulaVariable[]>([]);
  readonly groupId = input.required<number>();
  /** True for the Sparen group: the item gets a slot (primary/secondary) and Gebunden/Freiverfügbar. */
  readonly savings = input(false);
  /** True in the base scenario, where positions are not switched on and off. */
  readonly base = input(false);
  /** The position's target share, and how it stands now. */
  readonly target = input<ShareTargetBody | null>(null);
  readonly targetCheck = input<ShareCheck | null>(null);
  readonly saved = output<void>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly translate = inject(TranslateService);
  protected readonly kinds: Kind[] = ['FIXED', 'SHARED', 'PER_WEEK', 'PER_WORKDAY'];
  protected readonly modes: SegmentedOption[] = [
    { value: 'AMOUNT', labelKey: 'item.modeAmount' }, { value: 'FORMULA', labelKey: 'item.modeFormula' },
  ];
  protected readonly mode = signal<AmountMode>('AMOUNT');
  /** True while the amount is a formula: then the payment is monthly and only two kinds fit. */
  protected readonly formula = signal(false);
  private readonly formulaInput = viewChild<ElementRef<HTMLInputElement>>('formulaInput');
  /** The open list of variables for the word at the cursor, and the one that Enter or Tab would take. */
  protected readonly suggestions = signal<FormulaVariable[]>([]);
  protected readonly active = signal(0);
  /** Where the word that a suggestion replaces starts and ends. */
  private word = { start: 0, end: 0 };
  protected readonly accounts = signal<Account[]>([]);
  /** The target as it will be saved with the position; changed only in the target dialog. */
  protected readonly targetDraft = signal<ShareTargetBody | null>(null);
  private readonly targetChanged = signal(false);
  protected readonly targetOpen = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(200)]],
    amount: ['0', [Validators.required, Validators.pattern(NUMBER)]],
    /** Used instead of amount in the mode "Formel", e.g. "200 - abos" (without the "=" in front). */
    formula: [{ value: '', disabled: true }, [Validators.required, Validators.pattern(/\S/)]],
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
    this.targetDraft.set(this.target());
    const i = this.item();
    if (i) {
      const known = (Object.keys(TIMES) as (keyof typeof TIMES)[]).find((k) => TIMES[k] === i.timesPerYear);
      this.form.patchValue({
        name: i.name, amount: i.formula ? '0' : String(i.amount), formula: i.formula ?? '', kind: i.kind,
        interval: known ?? 'CUSTOM', times: i.timesPerYear, sharedBy: i.sharedBy, note: i.note ?? '',
        accountId: i.accountId, active: i.active, essential: i.essential, savingsSlot: i.savingsSlot ?? 'PRIMARY',
        free: i.free,
      });
      if (i.formula) { this.setMode('FORMULA', false); }
    }
    this.accounts.set(await firstValueFrom(this.api.accounts()));
  }

  /**
   * Betrag or Formel. A formula is always per month: the payment is set to monthly and locked, and a kind that does
   * not fit becomes Fester Betrag. Back to Betrag, the payment can be changed again (it stays on monthly until then).
   * Each mode keeps its own text, so switching back and forth loses nothing.
   */
  protected setMode(mode: AmountMode, focus = true): void {
    if (this.savings()) { return; }
    this.mode.set(mode);
    const formula = mode === 'FORMULA';
    this.formula.set(formula);
    const c = this.form.controls;
    if (formula) {
      c.amount.disable();
      c.formula.enable();
      c.interval.setValue('MONTHLY');
      c.times.setValue(12);
      c.interval.disable();
      if (!FORMULA_KINDS.includes(c.kind.value)) { c.kind.setValue('FIXED'); }
      if (focus) { setTimeout(() => this.formulaInput()?.nativeElement.focus()); }
    } else {
      c.formula.disable();
      c.amount.enable();
      c.interval.enable();
    }
  }

  // ---- suggestions ----

  /** The variables of the budget without the position itself and its own group: using them would go in a circle. */
  private usable(): FormulaVariable[] {
    const self = this.item()?.id;
    return this.variables().filter((v) => !(v.type === 'ITEM' && v.id === self)
      && !(v.type === 'GROUP' && v.id === this.groupId()));
  }

  /** Opens the list for the word at the cursor; all = also without a word (Ctrl+Space). */
  protected refreshSuggestions(all = false): void {
    const field = this.formulaInput()?.nativeElement;
    if (!field) { return; }
    const w = wordAt(field.value, field.selectionStart ?? field.value.length);
    this.word = w;
    // typing shows the best few; Ctrl+Space on no word shows every one (the list scrolls)
    const list = w.word === '' && !all ? [] : suggest(this.usable(), w.word, w.word === '' ? Infinity : 8);
    this.suggestions.set(list);
    this.active.set(0);
  }

  protected onFormulaKey(e: KeyboardEvent): void {
    if (e.ctrlKey && e.key === ' ') {
      e.preventDefault();
      this.refreshSuggestions(true);
      return;
    }
    const list = this.suggestions();
    if (list.length === 0) { return; }
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      const step = e.key === 'ArrowDown' ? 1 : -1;
      this.active.set((this.active() + step + list.length) % list.length);
    } else if (e.key === 'Enter' || e.key === 'Tab') {
      e.preventDefault(); // Enter would save the form
      this.pick(list[this.active()]);
    } else if (e.key === 'Escape') {
      e.preventDefault();
      e.stopPropagation(); // closes the list, not the window
      this.suggestions.set([]);
    }
  }

  /** Moving the cursor to another word shows that word's suggestions. */
  protected onFormulaKeyUp(e: KeyboardEvent): void {
    if (['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(e.key)) { this.refreshSuggestions(); }
  }

  /** Puts the variable in place of the word at the cursor and the cursor right after it. */
  protected pick(v: FormulaVariable): void {
    const field = this.formulaInput()?.nativeElement;
    const c = this.form.controls.formula;
    const done = insertVariable(c.value, this.word.start, this.word.end, v.variable);
    c.setValue(done.text);
    this.suggestions.set([]);
    if (field) {
      field.value = done.text;
      field.setSelectionRange(done.caret, done.caret);
      field.focus();
    }
  }

  /** The formula in parts for its hover box: "=" before the first, then each part's + or − in front. */
  protected formulaTip(): { op: string; text: string }[] {
    return formulaLines(this.form.controls.formula.value.trim()).map((line, n) =>
      n === 0 ? { op: '=', text: line } : { op: line[0], text: line.slice(1).trim() });
  }

  protected describe(v: FormulaVariable): string {
    return v.type === 'INCOME' ? this.translate.instant(v.label)
      : this.translate.instant(v.type === 'GROUP' ? 'item.variableGroup' : 'item.variableItem', { name: v.label });
  }

  protected kindChoices(): Kind[] {
    return this.formula() ? FORMULA_KINDS : this.kinds;
  }

  protected usesInterval(): boolean {
    const k = this.form.controls.kind.value;
    return k === 'FIXED' || k === 'SHARED';
  }

  protected amountLabel(): string {
    const k = this.form.controls.kind.value;
    if (this.formula()) { return 'item.formula'; }
    return k === 'PER_WEEK' ? 'item.amountPerWeek' : k === 'PER_WORKDAY' ? 'item.amountPerWorkday' : 'item.amount';
  }

  protected targetText(): string {
    const t = this.targetDraft();
    const tr = (key: string, params?: Record<string, unknown>) => this.translate.instant(key, params);
    return t ? ruleText(t, tr) : tr('target.none');
  }

  protected setTarget(t: ShareTargetBody | null): void {
    this.targetDraft.set(t);
    this.targetChanged.set(true);
    this.targetOpen.set(false);
  }

  async save(): Promise<void> {
    const v = this.form.getRawValue();
    const formula = this.formula();
    const body: ItemBody = {
      name: v.name.trim(),
      amount: formula ? 0 : Number(v.amount.trim().replace(',', '.')),
      // an "=" typed by habit in front is the same as the one shown
      formula: formula ? v.formula.trim().replace(/^=\s*/, '') : '',
      kind: v.kind,
      timesPerYear: v.interval === 'CUSTOM' ? v.times : TIMES[v.interval],
      sharedBy: v.kind === 'SHARED' ? v.sharedBy : 1,
      note: v.note.trim() === '' ? null : v.note.trim(),
      active: v.active,
      essential: v.essential,
      accountId: v.accountId,
      savingsSlot: this.savings() ? v.savingsSlot : null,
      free: this.savings() ? v.free : false,
    };
    await this.run(async () => {
      const i = this.item();
      const saved = i ? await firstValueFrom(this.api.updateItem(i.id, body)) : await firstValueFrom(this.api.addItem(this.groupId(), body));
      // the target goes with the position: a new one only gets it once it exists
      if (this.targetChanged() && !this.savings() && (i || this.targetDraft())) {
        await firstValueFrom(this.api.saveShareTarget('items', saved.id, this.targetDraft()));
      }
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
      this.error.set(this.translate.instant('error.' + errorCode(e), errorParams(e)));
    } finally {
      this.busy.set(false);
    }
  }
}
