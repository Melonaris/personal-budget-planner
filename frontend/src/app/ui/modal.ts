import { Component, ElementRef, afterNextRender, input, output, viewChild } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';

/**
 * Modal dialog on top of the native <dialog> element (focus trap, Esc to close, backdrop for free).
 * It is open as long as it exists: put it inside an @if in the parent.
 */
@Component({
  selector: 'app-modal',
  imports: [TranslatePipe],
  template: `
    <dialog #dlg (close)="closed.emit()" (click)="onBackdrop($event)" [attr.aria-label]="title()">
      <div class="box">
        <header class="row">
          <h2 class="grow">{{ title() }}</h2>
          <button type="button" class="icon" (click)="dlg.close()" [attr.aria-label]="'common.close' | translate"><svg class="x" viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg></button>
        </header>
        <ng-content />
      </div>
    </dialog>
  `,
  styles: `
    .box { padding: 1rem 1.25rem 1.25rem; overflow-y: auto; max-height: calc(100vh - 2rem); }
    header { margin-bottom: .75rem; }
    h2 { margin: 0; }
  `,
})
export class Modal {
  readonly title = input.required<string>();
  readonly closed = output<void>();
  private readonly dlg = viewChild.required<ElementRef<HTMLDialogElement>>('dlg');

  constructor() {
    afterNextRender(() => this.dlg().nativeElement.showModal());
  }

  close(): void {
    this.dlg().nativeElement.close();
  }

  onBackdrop(event: MouseEvent): void {
    if (event.target === this.dlg().nativeElement) {
      this.close();
    }
  }
}
