import { Component, ElementRef, computed, inject, input, signal } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';

let nextId = 0;

/**
 * A small note icon; hovering it, focusing it with the keyboard or tapping it shows the note in a box.
 * Without a note (empty or only blanks) nothing is drawn. Long notes wrap inside a limited width.
 */
@Component({
  selector: 'app-note-icon',
  imports: [TranslatePipe],
  host: {
    '[class.shown]': 'open()',
    '(document:click)': 'outside($event)',
    '(focusout)': 'open.set(false)',
    '(keydown.escape)': 'open.set(false)',
  },
  template: `
    @if (text(); as t) {
      <button type="button" class="note-btn" [attr.aria-label]="'item.noteIcon' | translate"
              [attr.aria-describedby]="id" [attr.aria-expanded]="open()" (click)="open.set(!open())">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <path d="M5 3h14a1 1 0 0 1 1 1v12l-5 5H5a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zm9 18v-4a1 1 0 0 1 1-1h4M8 8h8M8 12h8" />
        </svg>
      </button>
      <span class="note-box" role="tooltip" [id]="id">{{ t }}</span>
    }
  `,
  styles: `
    :host { position: relative; display: inline-flex; flex: none; }
    .note-btn { display: inline-flex; padding: .2rem; background: none; border: none; border-radius: 6px; color: var(--muted); cursor: help; }
    .note-btn:hover, .note-btn:focus-visible { color: var(--text, #1f2933); background: none; }
    svg { width: 1.1rem; height: 1.1rem; fill: none; stroke: currentColor; stroke-width: 1.8; stroke-linecap: round; stroke-linejoin: round; }
    .note-box {
      display: none; position: absolute; right: 0; top: 100%; z-index: 10; margin-top: .25rem;
      width: max-content; max-width: min(18rem, 70vw); padding: .5rem .75rem;
      background: #fff; color: var(--text, #1f2933); border: 1px solid var(--line); border-radius: 10px;
      box-shadow: 0 4px 14px rgba(0, 0, 0, .12); font-size: .875rem; font-weight: 400; line-height: 1.35; text-align: left;
      white-space: pre-line; overflow-wrap: anywhere; text-decoration: none; cursor: default;
    }
    :host(:hover) .note-box, :host(:focus-within) .note-box, :host(.shown) .note-box { display: block; }
  `,
})
export class NoteIcon {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly note = input<string | null | undefined>(null);
  protected readonly text = computed(() => this.note()?.trim() ?? '');
  protected readonly open = signal(false);
  protected readonly id = `note-${nextId++}`;

  protected outside(e: Event) {
    if (this.open() && !this.host.nativeElement.contains(e.target as Node)) this.open.set(false);
  }
}
