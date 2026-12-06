import { Component, input } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';

/**
 * A small note icon; the note shows as a tooltip on hover or focus. Renders nothing without a note.
 * The host element is a plain inline box, so a list can fade it in on row hover with a CSS rule.
 */
@Component({
  selector: 'app-note-hint',
  imports: [TranslatePipe],
  template: `
    @if (note()) {
      <span class="hint" role="img" tabindex="0" [attr.title]="note()"
            [attr.aria-label]="('note.label' | translate) + ': ' + note()">
        <svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true" focusable="false">
          <path d="M5 3h10l4 4v14H5z M15 3v4h4 M8 12h8 M8 16h6" fill="none" stroke="currentColor" stroke-width="2"
                stroke-linejoin="round" stroke-linecap="round" />
        </svg>
      </span>
    }
  `,
  styles: `
    :host { display: inline-flex; align-items: center; }
    .hint { display: inline-flex; color: var(--muted); cursor: help; }
  `,
})
export class NoteHint {
  readonly note = input<string | null | undefined>(null);
}
