import { Component, OnInit, computed, input, output, signal } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { ShareBase, ShareCheck, ShareMode, SharePill, ShareTargetBody } from '../../core/models';
import { DEFAULT_SAVINGS_TARGET, NEW_TARGET, parsePercent } from '../../core/share-target';
import { Modal } from '../../ui/modal';
import { Segmented, SegmentedOption } from '../../ui/segmented';

/** What the target measures: the Sparen group (the surplus), another group (its sum) or one position (its amount). */
export type TargetSubject = 'SAVINGS' | 'GROUP' | 'ITEM';

/**
 * "Zielanteil" / "Sparziel": the target share of a group or position. It only hands the result back (done: the
 * target, or null to remove it); saving is the caller's job.
 */
@Component({
  selector: 'app-target-dialog',
  imports: [Modal, Segmented, TranslatePipe],
  template: `
    <app-modal [title]="(subject() === 'SAVINGS' ? 'target.titleSavings' : 'target.title') | translate" (closed)="cancelled.emit()">
      <form class="stack" (submit)="$event.preventDefault(); submit()">
        <p class="muted small">{{ 'target.measures' + subject() | translate: { name: name() } }}</p>
        <div class="form-grid">
          <label>
            {{ 'target.percent' | translate }}
            <input type="number" inputmode="numeric" min="0" max="999" step="1" [value]="percent()"
                   (input)="percent.set($any($event.target).value)" [attr.aria-invalid]="percentError()" />
          </label>
          <label>
            {{ 'target.base' | translate }}
            <select [value]="base()" (change)="base.set($any($event.target).value)">
              @for (b of bases; track b) { <option [value]="b" [selected]="b === base()">{{ 'target.base' + b | translate }}</option> }
            </select>
          </label>
        </div>
        @if (percentError()) { <p class="field-error small" role="alert">{{ 'target.wholePercent' | translate }}</p> }
        <div class="field">
          <span class="label">{{ 'target.mode' | translate }}</span>
          <app-segmented class="fill" [options]="modes" [label]="'target.mode' | translate" [value]="mode()" (valueChange)="mode.set($any($event))" />
        </div>
        <div class="field">
          <span class="label">{{ 'target.pill' | translate }}</span>
          <app-segmented class="fill" [options]="pills" [label]="'target.pill' | translate" [value]="pill()" (valueChange)="pill.set($any($event))" />
          <p class="muted small">{{ 'target.pillHelp' | translate }}</p>
        </div>
        @if (check()?.status === 'UNCHECKED' && base() === initial()?.base) {
          <div class="banner warn small" role="status">{{ 'target.unchecked' | translate }}</div>
        }
        <div class="row">
          <button type="submit" [disabled]="percentInvalid()">{{ 'common.save' | translate }}</button>
          @if (initial()) {
            <span class="grow"></span>
            <button type="button" class="danger" (click)="done.emit(null)">{{ 'target.remove' | translate }}</button>
          }
        </div>
      </form>
    </app-modal>
  `,
  styles: `
    .field { display: flex; flex-direction: column; gap: .25rem; }
    .field .label { font-size: .9rem; font-weight: 600; }
    .field p { margin: 0; }
    .field-error { margin: -.5rem 0 0; color: var(--danger); }
  `,
})
export class TargetDialog implements OnInit {
  /** The target as it is; null = none yet. */
  readonly initial = input<ShareTargetBody | null>(null);
  readonly subject = input.required<TargetSubject>();
  /** Name of the group or position, for the explanation. */
  readonly name = input('');
  /** How the target stands now, to explain a target that cannot be checked. */
  readonly check = input<ShareCheck | null>(null);
  readonly done = output<ShareTargetBody | null>();
  readonly cancelled = output<void>();

  protected readonly bases: ShareBase[] = ['NET_AFTER_TAX', 'NET', 'GROSS', 'NECESSARY'];
  protected readonly modes: SegmentedOption[] = [
    { value: 'AT_LEAST', labelKey: 'target.modeAT_LEAST' }, { value: 'AT_MOST', labelKey: 'target.modeAT_MOST' },
  ];
  protected readonly pills: SegmentedOption[] = [
    { value: 'ALWAYS', labelKey: 'target.pillALWAYS' }, { value: 'WARNINGS', labelKey: 'target.pillWARNINGS' },
  ];

  protected readonly percent = signal('');
  protected readonly base = signal<ShareBase>('NET_AFTER_TAX');
  protected readonly mode = signal<ShareMode>('AT_MOST');
  protected readonly pill = signal<SharePill>('WARNINGS');
  /** Only whole percentages; an empty field is not an error yet, but cannot be saved. */
  protected readonly percentInvalid = computed(() => parsePercent(this.percent()) === null);
  protected readonly percentError = computed(() => this.percent().trim() !== '' && this.percentInvalid());

  ngOnInit(): void {
    const t = this.initial()
      ?? (this.subject() === 'SAVINGS' ? DEFAULT_SAVINGS_TARGET : { ...NEW_TARGET, percent: null });
    this.percent.set(t.percent === null ? '' : String(t.percent));
    this.base.set(t.base);
    this.mode.set(t.mode);
    this.pill.set(t.pill);
  }

  protected submit(): void {
    const percent = parsePercent(this.percent());
    if (percent === null) { return; }
    this.done.emit({ percent, base: this.base(), mode: this.mode(), pill: this.pill() });
  }
}
