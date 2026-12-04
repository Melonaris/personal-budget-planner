import { Component, ElementRef, HostListener, Injector, afterNextRender, computed, forwardRef, inject, input, signal, viewChild } from '@angular/core';
import { ControlValueAccessor, NG_VALUE_ACCESSOR } from '@angular/forms';
import { TranslatePipe } from '@ngx-translate/core';
import { monthText } from '../core/month';

/**
 * A field like the date input, but for a month: opens a year with its twelve months, and a click on the year
 * opens twelve years to choose from. The value is "2029-01" or "".
 * Our own because not every browser has a picker for <input type="month">. Sizes and colours are those of the
 * calendar that Firefox opens for a date field, which no page can change.
 */
@Component({
  selector: 'app-month-picker',
  imports: [TranslatePipe],
  providers: [{ provide: NG_VALUE_ACCESSOR, useExisting: forwardRef(() => MonthPicker), multi: true }],
  template: `
    <span>{{ label() }}</span>
    <button #field type="button" class="field" aria-haspopup="dialog" [attr.aria-expanded]="open()" [disabled]="disabled()"
            [attr.aria-label]="label() + ' ' + monthText(value())" (click)="toggle()">
      <span class="grow">{{ value() ? monthText(value()) : ('month.placeholder' | translate) }}</span>
      <!-- the calendar icon of the date fields in Firefox (datetimebox.js, Mozilla Public License 2.0) -->
      <svg viewBox="0 0 16 16" width="1em" height="1em" fill="currentColor" aria-hidden="true">
        <path d="M13.5 2H13V1c0-.6-.4-1-1-1s-1 .4-1 1v1H5V1c0-.6-.4-1-1-1S3 .4 3 1v1h-.5C1.1 2 0 3.1 0 4.5v9C0 14.9 1.1 16 2.5 16h11c1.4 0 2.5-1.1 2.5-2.5v-9C16 3.1 14.9 2 13.5 2zm0 12.5h-11c-.6 0-1-.4-1-1V6h13v7.5c0 .6-.4 1-1 1z" />
      </svg>
    </button>
    @if (open()) {
      <div class="pop" role="dialog" [attr.aria-label]="label()">
        <div class="nav">
          <button type="button" class="arrow" [attr.aria-label]="(years() ? 'month.earlierYears' : 'month.previousYear') | translate" (click)="move(-1)">
            <svg viewBox="0 0 16 16" width="16" height="16" aria-hidden="true"><path d="M10.5 2.5L5 8l5.5 5.5" /></svg>
          </button>
          <button type="button" class="box" [attr.aria-expanded]="years() !== null" [title]="'month.chooseYear' | translate" (click)="toggleYears()">
            @if (years(); as list) { {{ list[0] }} – {{ list[11] }} } @else { {{ year() }} }
            <svg viewBox="0 0 16 16" width="16" height="16" aria-hidden="true"><path [attr.d]="years() ? 'M2.5 10.5L8 5l5.5 5.5' : 'M2.5 5.5L8 11l5.5-5.5'" /></svg>
          </button>
          <button type="button" class="arrow" [attr.aria-label]="(years() ? 'month.laterYears' : 'month.nextYear') | translate" (click)="move(1)">
            <svg viewBox="0 0 16 16" width="16" height="16" aria-hidden="true"><path d="M5.5 2.5L11 8l-5.5 5.5" /></svg>
          </button>
        </div>
        <div class="cells" (keydown)="onArrowKey($event)">
          @if (years(); as list) {
            @for (y of list; track y) {
              <button type="button" class="cell" [class.now]="y === year()" [class.chosen]="value().startsWith(y + '-')"
                      [attr.aria-pressed]="value().startsWith(y + '-')" (click)="chooseYear(y)">{{ y }}</button>
            }
          } @else {
            @for (m of months; track m) {
              <button type="button" class="cell" [class.now]="key(m) === thisMonth" [class.chosen]="key(m) === value()"
                      [attr.aria-pressed]="key(m) === value()" (click)="choose(key(m))">{{ 'employer.month.' + m | translate }}</button>
            }
          }
        </div>
        <button type="button" class="box" (click)="choose('')">{{ 'month.clear' | translate }}</button>
      </div>
    }
  `,
  styles: `
    :host { position: relative; display: flex; flex-direction: column; justify-content: flex-end; gap: .25rem; font-size: .9rem; font-weight: 600; }
    .field { width: 100%; font-size: 1rem; font-weight: 400; padding: .4rem .6rem; border: 1px solid #98a3b3; border-radius: 8px; background: #fff; color: var(--text); text-align: left; }
    .field:hover:not(:disabled) { background: #fff; }
    .field svg { opacity: .65; }
    .field:hover svg, .field[aria-expanded='true'] svg { opacity: 1; }
    /* the same border as a focused field, for as long as the calendar is in use */
    .field[aria-expanded='true'] { outline: 3px solid #f2a900; outline-offset: 2px; }
    .pop { --edge: rgba(0, 0, 0, .65); position: absolute; top: 100%; left: 0; z-index: 5; width: 272px; padding: 20px; background: #fff; border: 1px solid #c4c4c4; border-radius: 24px; box-shadow: 0 4px 12px rgba(0, 0, 0, .2); }
    .pop button { min-height: 0; padding: 0; border: 1px solid transparent; border-radius: 3px; background: none; color: #000; font-size: 13px; font-weight: 400; }
    .pop button:focus-visible, .pop .cell:focus { outline: 2px solid SelectedItem; outline-offset: 2px; }
    .pop svg { fill: none; stroke: currentColor; stroke-width: 1.5; stroke-linecap: round; stroke-linejoin: round; opacity: .5; }
    .nav { display: flex; align-items: center; justify-content: space-between; margin-bottom: 8px; }
    .pop .arrow { width: 24px; height: 24px; }
    .pop .arrow:hover:not(:disabled) { background: none; }
    .pop .arrow:hover svg { opacity: .8; }
    .pop .box { height: 24px; padding: 0 12px; background: rgba(0, 0, 0, .1); border-color: var(--edge); }
    .pop .nav .box { padding-right: 5px; }
    .pop .box:hover:not(:disabled), .pop .cell:hover:not(:disabled) { background: rgba(0, 0, 0, .2); border-color: var(--edge); }
    .cells { display: grid; grid-template-columns: repeat(3, 1fr); gap: 4px; margin-bottom: 10px; }
    .pop .cell { height: 44px; }
    .pop .cell.now { background: rgba(0, 0, 0, .3); font-weight: 600; }
    .pop .cell.chosen, .pop .cell.chosen:hover:not(:disabled) { background: SelectedItem; color: SelectedItemText; }
    @media (pointer: coarse) { .pop .arrow { width: 44px; height: 44px; } .pop .box { height: 44px; } }
  `,
})
export class MonthPicker implements ControlValueAccessor {
  readonly label = input.required<string>();

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly field = viewChild.required<ElementRef<HTMLButtonElement>>('field');
  protected readonly monthText = monthText;
  protected readonly months = Array.from({ length: 12 }, (_, i) => i + 1);
  protected readonly value = signal('');
  protected readonly year = signal(new Date().getFullYear());
  /** Set while the years are shown: the first of the twelve. The year they were opened from is the sixth. */
  protected readonly firstYear = signal<number | null>(null);
  protected readonly years = computed(() => {
    const first = this.firstYear();
    return first === null ? null : Array.from({ length: 12 }, (_, i) => first + i);
  });
  protected readonly open = signal(false);
  protected readonly disabled = signal(false);
  private changed: (value: string) => void = () => undefined;
  private touched: () => void = () => undefined;

  writeValue(value: string | null): void { this.value.set(value ?? ''); }
  registerOnChange(fn: (value: string) => void): void { this.changed = fn; }
  registerOnTouched(fn: () => void): void { this.touched = fn; }
  setDisabledState(disabled: boolean): void { this.disabled.set(disabled); }

  protected key(month: number): string {
    return `${this.year()}-${String(month).padStart(2, '0')}`;
  }

  protected readonly thisMonth = new Date().toLocaleDateString('sv').slice(0, 7);

  protected toggle(): void {
    if (this.open()) { this.close(); return; }
    this.year.set(this.value() ? +this.value().slice(0, 4) : new Date().getFullYear());
    this.firstYear.set(null);
    this.open.set(true);
    this.focusCell();
  }

  protected toggleYears(): void {
    this.firstYear.set(this.firstYear() === null ? this.year() - 5 : null);
    this.focusCell();
  }

  protected chooseYear(year: number): void {
    this.year.set(year);
    this.firstYear.set(null);
    this.focusCell();
  }

  /** The arrow keys move between the months or years that are shown. */
  protected onArrowKey(event: KeyboardEvent): void {
    const step = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -3, ArrowDown: 3 }[event.key];
    if (step === undefined) { return; }
    event.preventDefault();
    const cells = this.cells();
    cells[cells.indexOf(event.target as HTMLButtonElement) + step]?.focus();
  }

  /** The arrows: one year, or twelve while the years are shown. */
  protected move(step: 1 | -1): void {
    const first = this.firstYear();
    if (first === null) { this.year.set(this.year() + step); } else { this.firstYear.set(first + 12 * step); }
  }

  /** A month, or "" to empty the field. */
  protected choose(value: string): void {
    this.value.set(value);
    this.changed(value);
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

  private cells(): HTMLButtonElement[] {
    return [...this.host.nativeElement.querySelectorAll<HTMLButtonElement>('.cell')];
  }

  /** Puts the focus into the calendar: on what is chosen, else on today's month or the year shown. */
  private focusCell(): void {
    afterNextRender(() => {
      const cells = this.cells();
      const has = (name: string) => cells.find((c) => c.classList.contains(name));
      (has('chosen') ?? has('now') ?? cells[0])?.focus();
    }, { injector: this.injector });
  }

  private close(): void {
    this.open.set(false);
    this.touched();
  }
}
