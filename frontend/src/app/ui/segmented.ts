import { Component, computed, input, model } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';

/** labelKey is a key of the translation file. With an icon, the label is only the tooltip and accessible name. */
export interface SegmentedOption { value: string; labelKey: string; icon?: 'list' | 'graph' }

/**
 * A switch between a few options. The chosen one is highlighted by a thumb that slides to it
 * (the global rule for reduced motion turns the animation off).
 */
@Component({
  selector: 'app-segmented',
  imports: [TranslatePipe],
  template: `
    <div class="seg" role="radiogroup" [attr.aria-label]="label()" [style.--n]="options().length" [style.--i]="index()">
      <span class="thumb" aria-hidden="true"></span>
      @for (o of options(); track o.value) {
        <button type="button" role="radio" [attr.aria-checked]="o.value === value()" [class.on]="o.value === value()"
                [attr.aria-label]="o.icon ? (o.labelKey | translate) : null" [attr.title]="o.icon ? (o.labelKey | translate) : null"
                (click)="value.set(o.value)">
          @if (o.icon) {
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path [attr.d]="icons[o.icon]" />
            </svg>
          } @else { {{ o.labelKey | translate }} }
        </button>
      }
    </div>
  `,
  styles: `
    .seg {
      position: relative; display: inline-grid; grid-template-columns: repeat(var(--n), minmax(0, 1fr));
      padding: 3px; border: 1px solid var(--line); border-radius: 10px; background: var(--primary-soft);
    }
    .thumb {
      position: absolute; top: 3px; bottom: 3px; left: 3px; width: calc((100% - 6px) / var(--n));
      border-radius: 8px; background: var(--primary);
      transform: translateX(calc(var(--i) * 100%)); transition: transform .25s ease;
    }
    button, button:hover:not(:disabled) {
      position: relative; min-height: 38px; padding: 0 1rem; border: none; border-radius: 8px;
      background: transparent; color: var(--primary-dark); font-weight: 600; white-space: nowrap; transition: color .25s ease;
    }
    button:hover:not(:disabled) { color: var(--primary-dark); }
    button.on, button.on:hover:not(:disabled) { color: #fff; }
    /* class "fill": as wide and as high as the place it is given, e.g. next to an input of the same size */
    :host(.fill) .seg { display: grid; box-sizing: border-box; width: 100%; height: 100%; }
    :host(.fill) button, :host(.fill) button:hover:not(:disabled) { min-height: 0; }
    svg { width: 20px; height: 20px; fill: none; stroke: currentColor; stroke-width: 2; stroke-linecap: round; stroke-linejoin: round; }
  `,
})
export class Segmented {
  protected readonly icons = {
    list: 'M9 6h12M9 12h12M9 18h12M4 6h.01M4 12h.01M4 18h.01',
    graph: 'M3 3v18h18M7 15l4-5 3 3 5-7',
  };
  readonly options = input.required<SegmentedOption[]>();
  readonly label = input('');
  readonly value = model.required<string>();
  protected readonly index = computed(() => Math.max(0, this.options().findIndex((o) => o.value === this.value())));
}
