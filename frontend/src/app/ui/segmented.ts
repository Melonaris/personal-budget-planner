import { Component, computed, input, model } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';

/** labelKey is a key of the translation file. */
export interface SegmentedOption { value: string; labelKey: string }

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
                (click)="value.set(o.value)">{{ o.labelKey | translate }}</button>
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
      background: transparent; color: var(--primary); font-weight: 600; white-space: nowrap; transition: color .25s ease;
    }
    button:hover:not(:disabled) { color: var(--primary-dark); }
    button.on, button.on:hover:not(:disabled) { color: #fff; }
  `,
})
export class Segmented {
  readonly options = input.required<SegmentedOption[]>();
  readonly label = input('');
  readonly value = model.required<string>();
  protected readonly index = computed(() => Math.max(0, this.options().findIndex((o) => o.value === this.value())));
}
