import { Component, inject, input } from '@angular/core';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { approxDuration } from '../../core/duration';
import { TaxStatus } from '../../core/models';

/**
 * Where the tax tables of a budget stand in the background fetch: loading (rows so far, when it is done), waiting
 * (position in the queue, when it starts) and a pause (the limit per hour, or the Bund asked to slow down).
 * The income table and the wealth table are two lines. Everything is an estimate and says so ("ca.").
 */
@Component({
  selector: 'app-tax-queue',
  imports: [TranslatePipe],
  template: `
    @let st = status();
    @if (compact()) {
      <!-- the banner only says what is being fetched right now; the queue position stays in the tax dialog -->
      @if (st.loading) {
        <span class="line income" role="status">{{ 'tax.queue.compactIncome' | translate: { fetched: st.fetched, needed: st.needed, done: when(st.doneInSeconds) } }}</span>
        <progress [value]="st.fetched" [max]="st.needed" [attr.aria-label]="'tax.progress' | translate"></progress>
      } @else if (st.wealthTable?.loading) {
        <span class="line wealth" role="status">{{ 'tax.queue.compactWealth' | translate: { fetched: st.wealthTable!.fetched, needed: st.wealthTable!.needed, done: when(st.wealthTable!.doneInSeconds) } }}</span>
        <progress [value]="st.wealthTable!.fetched" [max]="st.wealthTable!.needed" [attr.aria-label]="'tax.progress' | translate"></progress>
      }
    } @else if (st.loading) {
      <span class="line income" role="status">{{ 'tax.queue.loading' | translate: { fetched: st.fetched, needed: st.needed, done: when(st.doneInSeconds) } }}</span>
      <progress [value]="st.fetched" [max]="st.needed" [attr.aria-label]="'tax.progress' | translate"></progress>
    } @else if (st.queuePosition !== null) {
      <span class="line income" role="status">{{ 'tax.queue.waiting' | translate: { position: st.queuePosition, length: st.queueLength, start: when(st.startsInSeconds) } }}</span>
    }
    @if (!compact() && st.wealthTable; as wt) {
      @if (wt.state !== 'OK') {
        @if (wt.loading) {
          <span class="line wealth" role="status">{{ 'tax.queue.wealthLoading' | translate: { fetched: wt.fetched, needed: wt.needed, done: when(wt.doneInSeconds) } }}</span>
          <progress [value]="wt.fetched" [max]="wt.needed" [attr.aria-label]="'tax.progress' | translate"></progress>
        } @else if (wt.queuePosition !== null) {
          <span class="line wealth" role="status">{{ 'tax.queue.wealthWaiting' | translate: { position: wt.queuePosition, length: st.queueLength, start: when(wt.startsInSeconds) } }}</span>
        }
      }
    }
    @if (st.pausedUntil && st.pauseReason) {
      <span class="line pause muted" role="status">{{ 'tax.queue.paused.' + st.pauseReason | translate: { time: time(st.pausedUntil) } }}</span>
    }
  `,
  styles: `
    :host { display: flex; flex-direction: column; gap: .25rem; }
    progress { width: 100%; height: .6rem; accent-color: var(--primary); }
  `,
})
export class TaxQueue {
  readonly status = input.required<TaxStatus>();
  /** Only what is being fetched right now, not the position in the queue (for the small banner). */
  readonly compact = input(false);
  private readonly translate = inject(TranslateService);

  /** "ca. 38 Minuten" for a number of seconds. */
  protected when(seconds: number | null): string {
    const d = approxDuration(seconds ?? 0);
    return this.translate.instant(d.key, d.params);
  }

  /** The clock time of an instant, e.g. "14:35". */
  protected time(iso: string): string {
    return new Date(iso).toLocaleTimeString('de-CH', { hour: '2-digit', minute: '2-digit' });
  }
}
