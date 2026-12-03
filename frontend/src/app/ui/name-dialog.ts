import { Component, OnInit, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TranslatePipe } from '@ngx-translate/core';
import { Modal } from './modal';

/** Asks for one short text (new group, new scenario, rename...). */
@Component({
  selector: 'app-name-dialog',
  imports: [Modal, FormsModule, TranslatePipe],
  template: `
    <app-modal [title]="title()" (closed)="cancelled.emit()">
      <form class="stack" (ngSubmit)="submit()">
        <label>
          {{ label() }}
          <input name="value" [ngModel]="value()" (ngModelChange)="value.set($event)" maxlength="200" required autofocus />
        </label>
        @if (error()) { <div class="field-error" role="alert">{{ error() }}</div> }
        <div class="row">
          <button type="submit" [disabled]="value().trim().length === 0">{{ 'common.save' | translate }}</button>
        </div>
      </form>
    </app-modal>
  `,
})
export class NameDialog implements OnInit {
  readonly title = input.required<string>();
  readonly label = input.required<string>();
  readonly initial = input('');
  readonly error = input<string | null>(null);
  readonly submitted = output<string>();
  readonly cancelled = output<void>();
  protected readonly value = signal('');

  ngOnInit(): void {
    this.value.set(this.initial());
  }

  submit(): void {
    const v = this.value().trim();
    if (v.length > 0) {
      this.submitted.emit(v);
    }
  }
}
