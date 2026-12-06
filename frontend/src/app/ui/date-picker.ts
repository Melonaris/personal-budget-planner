import { Component, ElementRef, HostListener, Injector, OnDestroy, afterNextRender, computed, forwardRef, inject, input, model, output, signal, viewChild } from '@angular/core';
import { ControlValueAccessor, NG_VALIDATORS, NG_VALUE_ACCESSOR, ValidationErrors, Validator } from '@angular/forms';
import { TranslatePipe } from '@ngx-translate/core';
import { dateText, isoDate, monthDays, monthText, parseDate } from '../core/month';

type View = 'days' | 'months' | 'years';

let nextId = 0;

/**
 * A field for a day ("2029-01-15") or, with mode "month", for a month ("2029-01"); "" is empty.
 * A day can be typed or picked, a month is picked. A click on the heading of the calendar goes from the days
 * to the months and on to twelve years.
 * Our own because no page can style the calendar of the browser's date and month inputs.
 */
@Component({
  selector: 'app-date-picker',
  imports: [TranslatePipe],
  providers: [
    { provide: NG_VALUE_ACCESSOR, useExisting: forwardRef(() => DatePicker), multi: true },
    { provide: NG_VALIDATORS, useExisting: forwardRef(() => DatePicker), multi: true },
  ],
  template: `
    <label [for]="id" [class.hidden-visually]="hideLabel()">{{ label() }}</label>
    <div class="control">
      @if (mode() === 'date') {
        <input #field [id]="id" type="text" inputmode="decimal" autocomplete="off" [value]="text()" [disabled]="disabled()"
               [placeholder]="'date.placeholder' | translate" [attr.aria-invalid]="invalid()"
               (input)="type($any($event.target).value)" (change)="commitText($any($event.target).value)" (blur)="blur()" />
        <button type="button" class="toggle" aria-haspopup="dialog" [attr.aria-expanded]="open()" [disabled]="disabled()"
                [attr.aria-label]="('date.open' | translate) + ': ' + label()" (click)="toggle()">
          <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 5h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM3 10h18M8 3v4M16 3v4" /></svg>
        </button>
      } @else {
        <button #field [id]="id" type="button" class="field" aria-haspopup="dialog" [attr.aria-expanded]="open()" [disabled]="disabled()"
                [attr.aria-label]="label() + ' ' + monthText(value())" (click)="toggle()">
          <span class="grow" [class.empty]="!value()">{{ value() ? monthText(value()) : ('month.placeholder' | translate) }}</span>
          <span class="icon-box"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 5h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM3 10h18M8 3v4M16 3v4" /></svg></span>
        </button>
      }
    </div>
    @if (invalid()) { <span class="field-error" role="alert">{{ 'date.invalid' | translate }}</span> }
    @if (open()) {
      <div class="pop" popover="manual" role="dialog" [attr.aria-label]="label()" [class.narrow]="mode() === 'month'">
        <div class="nav">
          <button type="button" class="arrow" [attr.aria-label]="arrowKey(-1) | translate" (click)="move(-1)">
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 5l-7 7 7 7" /></svg>
          </button>
          <button type="button" class="heading" [disabled]="view() === 'years'" (click)="zoomOut()">
            @switch (view()) {
              @case ('days') { {{ 'employer.month.' + month() | translate }} {{ year() }} }
              @case ('months') { {{ year() }} }
              @default { {{ years()[0] }} – {{ years()[11] }} }
            }
          </button>
          <button type="button" class="arrow" [attr.aria-label]="arrowKey(1) | translate" (click)="move(1)">
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 5l7 7-7 7" /></svg>
          </button>
        </div>
        <div class="cells" [class.days]="view() === 'days'" (keydown)="onArrowKey($event)">
          @switch (view()) {
            @case ('days') {
              @for (w of weekdays; track w) { <span class="weekday" [class.weekend]="w > 5" aria-hidden="true">{{ 'date.weekday.' + w | translate }}</span> }
              @for (d of days(); track d; let i = $index) {
                <button type="button" class="cell" [class.weekend]="i % 7 > 4" [class.other]="+d.slice(5, 7) !== month()" [class.now]="d === today"
                        [class.chosen]="d === value()" [disabled]="isTooLate(d)" [attr.aria-pressed]="d === value()"
                        [attr.aria-label]="dateText(d)" (click)="choose(d)">{{ +d.slice(8) }}</button>
              }
            }
            @case ('months') {
              @for (m of months; track m) {
                <button type="button" class="cell" [class.now]="monthKey(m) === today.slice(0, 7)" [class.chosen]="value().startsWith(monthKey(m))"
                        [disabled]="monthOutOfRange(m)" [attr.aria-pressed]="value().startsWith(monthKey(m))" (click)="chooseMonth(m)">{{ 'employer.month.' + m | translate }}</button>
              }
            }
            @default {
              @for (y of years(); track y) {
                <button type="button" class="cell" [class.now]="y === year()" [class.chosen]="value().startsWith(y + '-')"
                        [disabled]="yearOutOfRange(y)" [attr.aria-pressed]="value().startsWith(y + '-')" (click)="chooseYear(y)">{{ y }}</button>
              }
            }
          }
        </div>
        @if (clearable()) {
          <button type="button" class="clear" (click)="choose('')">{{ 'month.clear' | translate }}</button>
        }
      </div>
    }
  `,
  styles: `
    :host { position: relative; display: flex; flex-direction: column; justify-content: flex-end; gap: .25rem; font-size: .9rem; font-weight: 600; }
    svg { width: 18px; height: 18px; flex: none; fill: none; stroke: currentColor; stroke-width: 2; stroke-linecap: round; stroke-linejoin: round; }
    .control { position: relative; }
    input { padding-right: var(--tap); }
    input[aria-invalid='true'] { border-color: var(--danger); }
    /* the highlighted area behind the icon fills the field up to the inner side of its 1px border (radius 8px) */
    .toggle, .icon-box { position: absolute; width: var(--tap); display: flex; align-items: center; justify-content: center; border-radius: 0 7px 7px 0; color: var(--primary); }
    .toggle { top: 1px; bottom: 1px; right: 1px; min-height: 0; padding: 0; border: none; background: none; }
    /* inside a button the position counts from the inner side of the border already */
    .icon-box { top: 0; bottom: 0; right: 0; }
    .toggle:hover:not(:disabled), .field:hover:not(:disabled) .icon-box { background: var(--primary-soft); color: var(--primary-dark); }
    .field { position: relative; width: 100%; font-size: 1rem; font-weight: 400; padding: .4rem var(--tap) .4rem .6rem; border: 1px solid #98a3b3; border-radius: 8px; background: #fff; color: var(--text); text-align: left; }
    .field:hover:not(:disabled) { background: #fff; border-color: var(--primary); }
    .empty { color: var(--muted); }
    /* a popover lies above everything, also above a dialog and its edges; place() puts it beside the field */
    .pop { position: fixed; inset: auto; margin: 0; width: 300px; max-width: calc(100vw - 16px); max-height: calc(100vh - 16px); overflow-y: auto; color: var(--text); padding: .75rem; background: var(--card); border: 1px solid var(--line); border-radius: var(--radius); box-shadow: 0 8px 24px rgba(20, 30, 45, .15); }
    .pop button { min-height: 36px; padding: 0; border: 1px solid transparent; border-radius: 8px; background: none; color: var(--text); font-size: .9rem; font-weight: 500; }
    .pop button:hover:not(:disabled) { background: var(--primary-soft); color: var(--primary-dark); }
    /* three columns of months need less room than a week */
    .pop.narrow { width: 248px; }
    .nav { display: flex; align-items: center; justify-content: space-between; margin-bottom: .5rem; }
    .pop .arrow { width: 36px; color: var(--primary); }
    .pop .heading { padding: 0 .75rem; font-size: 1rem; font-weight: 700; color: var(--primary); }
    .pop .heading:disabled { opacity: 1; cursor: default; }
    .cells { display: grid; grid-template-columns: repeat(3, 1fr); gap: 2px; margin-bottom: .5rem; }
    .cells.days { grid-template-columns: repeat(7, 1fr); }
    .weekday { text-align: center; font-size: .75rem; color: var(--muted); padding: .2rem 0; }
    .pop .cell { height: 44px; font-variant-numeric: tabular-nums; }
    .pop .days .cell { height: 36px; }
    .pop .cell.other { color: var(--muted); font-weight: 400; }
    /* Saturday and Sunday in the primary colour; in the neighbouring months faded like the other days there */
    .weekday.weekend, .pop .cell.weekend { color: var(--primary); }
    .pop .cell.weekend.other { opacity: .55; }
    .pop .cell.now { border-color: var(--primary); font-weight: 700; }
    .pop .cell:disabled { opacity: .35; cursor: default; }
    .pop .cell.chosen, .pop .cell.chosen:hover:not(:disabled) { background: var(--primary); color: #fff; }
    .pop .clear { padding: 0 .5rem; color: var(--primary); }
    @media (pointer: coarse) { .pop .arrow { width: 44px; } .pop button, .pop .days .cell { min-height: 44px; } }
  `,
})
export class DatePicker implements ControlValueAccessor, Validator, OnDestroy {
  readonly label = input.required<string>();
  readonly hideLabel = input(false);
  readonly mode = input<'date' | 'month'>('date');
  /** The latest day (or month) that can be entered, "" for no limit. */
  readonly max = input('');
  /** The earliest day (or month) whose month and year can be picked, "" for no limit. Days are not limited by it. */
  readonly min = input('');
  /** false: no button to empty the field (a field that always has a value). */
  readonly clearable = input(true);
  readonly value = model('');
  /** Something was typed that cannot be taken: not a date, or after max. The value is unchanged. */
  readonly rejected = output<void>();

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly field = viewChild.required<ElementRef<HTMLElement>>('field');
  protected readonly id = `date-picker-${nextId++}`;
  protected readonly monthText = monthText;
  protected readonly dateText = dateText;
  protected readonly months = Array.from({ length: 12 }, (_, i) => i + 1);
  protected readonly weekdays = Array.from({ length: 7 }, (_, i) => i + 1);
  protected readonly today = new Date().toLocaleDateString('sv').slice(0, 10);

  /** What is being typed; null while the field shows the value. */
  private readonly draft = signal<string | null>(null);
  protected readonly text = computed(() => this.draft() ?? dateText(this.value()));
  protected readonly invalid = signal(false);
  protected readonly open = signal(false);
  protected readonly disabled = signal(false);
  protected readonly view = signal<View>('days');
  protected readonly year = signal(0);
  protected readonly month = signal(1);
  /** The first of the twelve years shown. The year they were opened from is the sixth. */
  private readonly firstYear = signal(0);
  protected readonly years = computed(() => Array.from({ length: 12 }, (_, i) => this.firstYear() + i));
  protected readonly days = computed(() => monthDays(this.year(), this.month()));

  private changed: (value: string) => void = () => undefined;
  private touched: () => void = () => undefined;
  private revalidate: () => void = () => undefined;

  writeValue(value: string | null): void {
    this.value.set(value ?? '');
    this.draft.set(null);
    this.invalid.set(false);
  }
  registerOnChange(fn: (value: string) => void): void { this.changed = fn; }
  registerOnTouched(fn: () => void): void { this.touched = fn; }
  registerOnValidatorChange(fn: () => void): void { this.revalidate = fn; }
  setDisabledState(disabled: boolean): void { this.disabled.set(disabled); }
  validate(): ValidationErrors | null { return this.invalid() ? { date: true } : null; }

  /** A complete date counts at once, so that the form does not wait for the field to be left. */
  protected type(text: string): void {
    this.draft.set(text);
    const date = parseDate(text);
    if (date && !this.isTooLate(date)) { this.take(date); }
  }

  /** Enter or leaving the field: now an unfinished date is an error. */
  protected commitText(text: string): void {
    const date = text.trim() === '' ? '' : parseDate(text);
    if (date === null || this.isTooLate(date)) {
      this.invalid.set(true);
      this.revalidate();
      this.rejected.emit();
      return;
    }
    this.draft.set(null);
    this.take(date);
  }

  protected blur(): void { this.touched(); }

  protected isTooLate(date: string): boolean {
    return this.max() !== '' && date > this.max();
  }

  protected monthKey(month: number): string {
    return isoDate(this.year(), month, 1).slice(0, 7);
  }

  /** A month of the shown year before min or after max cannot be picked. */
  protected monthOutOfRange(month: number): boolean {
    const key = this.monthKey(month);
    return (this.min() !== '' && key < this.min().slice(0, 7)) || (this.max() !== '' && key > this.max().slice(0, 7));
  }

  protected yearOutOfRange(year: number): boolean {
    return (this.min() !== '' && year < +this.min().slice(0, 4)) || (this.max() !== '' && year > +this.max().slice(0, 4));
  }

  protected toggle(): void {
    if (this.open()) { this.close(); return; }
    const shown = this.value() || this.today;
    this.year.set(+shown.slice(0, 4));
    this.month.set(+shown.slice(5, 7));
    this.view.set(this.mode() === 'date' ? 'days' : 'months');
    this.open.set(true);
    this.focusCell();
    // a fixed calendar does not move by itself with the field when the page or the dialog scrolls
    document.addEventListener('scroll', this.place, true);
    window.addEventListener('resize', this.place);
  }

  /** From the days to the months, from the months to the years. */
  protected zoomOut(): void {
    if (this.view() === 'days') {
      this.view.set('months');
    } else {
      this.firstYear.set(this.year() - 5);
      this.view.set('years');
    }
    this.focusCell();
  }

  protected chooseYear(year: number): void {
    this.year.set(year);
    this.view.set('months');
    this.focusCell();
  }

  protected chooseMonth(month: number): void {
    if (this.mode() === 'month') { this.choose(this.monthKey(month)); return; }
    this.month.set(month);
    this.view.set('days');
    this.focusCell();
  }

  /** The arrow keys move between the days, months or years that are shown. */
  protected onArrowKey(event: KeyboardEvent): void {
    const row = this.view() === 'days' ? 7 : 3;
    const step = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -row, ArrowDown: row }[event.key];
    if (step === undefined) { return; }
    event.preventDefault();
    const cells = this.cells();
    cells[cells.indexOf(event.target as HTMLButtonElement) + step]?.focus();
  }

  /** The arrows beside the heading: one month, one year or twelve years. */
  protected move(step: 1 | -1): void {
    if (this.view() === 'years') {
      this.firstYear.set(this.firstYear() + 12 * step);
    } else if (this.view() === 'months') {
      this.year.set(this.year() + step);
    } else {
      const next = isoDate(this.year(), this.month() + step, 1);
      this.year.set(+next.slice(0, 4));
      this.month.set(+next.slice(5, 7));
    }
  }

  protected arrowKey(step: 1 | -1): string {
    const keys = {
      days: ['date.previousMonth', 'date.nextMonth'],
      months: ['month.previousYear', 'month.nextYear'],
      years: ['month.earlierYears', 'month.laterYears'],
    }[this.view()];
    return keys[step === -1 ? 0 : 1];
  }

  /** A day or month, or "" to empty the field. */
  protected choose(value: string): void {
    this.draft.set(null);
    this.take(value);
    this.close();
    this.field().nativeElement.focus();
  }

  @HostListener('document:click', ['$event'])
  protected onDocumentClick(event: Event): void {
    if (this.open() && !event.composedPath().includes(this.host.nativeElement)) { this.close(); }
  }

  /** Escape closes only the picker, not the dialog it is in. */
  @HostListener('keydown.escape', ['$event'])
  protected onEscape(event: Event): void {
    if (!this.open()) { return; }
    event.preventDefault();
    event.stopPropagation();
    this.close();
    this.field().nativeElement.focus();
  }

  private take(value: string): void {
    const wasInvalid = this.invalid();
    this.invalid.set(false);
    // after a rejected entry also an unchanged value is passed on: whoever dropped it gets it back
    if (value !== this.value() || wasInvalid) {
      this.value.set(value);
      this.changed(value);
    }
    if (wasInvalid) { this.revalidate(); }
  }

  private cells(): HTMLButtonElement[] {
    return [...this.host.nativeElement.querySelectorAll<HTMLButtonElement>('.cell')];
  }

  /** Below the field, above it if only there is room, and always inside the window. */
  private readonly place = (): void => {
    const pop = this.host.nativeElement.querySelector<HTMLElement>('.pop');
    if (!pop) { return; }
    if (!pop.matches('[data-shown]')) {
      pop.showPopover?.();
      pop.setAttribute('data-shown', '');
    }
    const field = this.host.nativeElement.querySelector('.control')!.getBoundingClientRect();
    const { clientWidth, clientHeight } = document.documentElement;
    const gap = 4;
    const edge = 8;
    const height = pop.offsetHeight;
    let top = field.bottom + gap;
    if (top + height > clientHeight - edge) {
      const above = field.top - gap - height;
      top = above >= edge ? above : Math.max(edge, clientHeight - edge - height);
    }
    pop.style.top = `${top}px`;
    pop.style.left = `${Math.max(edge, Math.min(field.left, clientWidth - edge - pop.offsetWidth))}px`;
  };

  private stopFollowing(): void {
    document.removeEventListener('scroll', this.place, true);
    window.removeEventListener('resize', this.place);
  }

  ngOnDestroy(): void { this.stopFollowing(); }

  /**
   * Shows the calendar and puts the focus into it: on what is chosen, else on today or the first cell of what
   * is shown. Called whenever other cells are shown, because that can change the height.
   */
  private focusCell(): void {
    afterNextRender(() => {
      this.place();
      const cells = this.cells();
      const has = (name: string) => cells.find((c) => c.classList.contains(name));
      (has('chosen') ?? has('now') ?? cells.find((c) => !c.classList.contains('other')))?.focus();
    }, { injector: this.injector });
  }

  private close(): void {
    this.stopFollowing();
    this.open.set(false);
    this.touched();
  }
}
