import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { beforeEach, describe, expect, it } from 'vitest';
import { TaxStatus } from '../../core/models';
import { TaxQueue } from './tax-queue';

const base: TaxStatus = {
  state: 'MISSING', estimatedFrom: null, fetched: 0, needed: 31, error: null, lastAttemptAt: null, age: 27, wealth: 0,
  wealthSource: 'LEDGER', loading: false, planned: true, queuePosition: null, queueLength: null, startsInSeconds: null,
  doneInSeconds: null, pausedUntil: null, pauseReason: null, wealthTable: null,
};

describe('TaxQueue', () => {
  let fixture: ComponentFixture<TaxQueue>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideTranslateService({ lang: 'de', fallbackLang: 'de' })],
    });
    fixture = TestBed.createComponent(TaxQueue);
  });

  function show(status: Partial<TaxStatus>): string {
    fixture.componentRef.setInput('status', { ...base, ...status });
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('says nothing for a table that is neither waiting nor loading', () => {
    expect(show({}).trim()).toBe('');
  });

  it('names the position in the queue and when it starts', () => {
    const text = show({ queuePosition: 2, queueLength: 4, startsInSeconds: 2280, doneInSeconds: 4000 });
    expect(text).toContain('tax.queue.waiting');
    expect((fixture.nativeElement as HTMLElement).querySelector('progress')).toBeNull();
  });

  it('shows the rows so far and a progress bar while loading', () => {
    show({ loading: true, fetched: 12, needed: 31, queuePosition: 1, queueLength: 1, doneInSeconds: 180 });
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('tax.queue.loading');
    expect(el.textContent).not.toContain('tax.queue.waiting');
    const bar = el.querySelector('progress')!;
    expect(bar.getAttribute('value')).toBe('12');
    expect(bar.getAttribute('max')).toBe('31');
  });

  it('shows the wealth table as its own line', () => {
    const wealthTable = { state: 'MISSING' as const, fetched: 0, needed: 30, error: null, loading: false, queuePosition: 2, startsInSeconds: 300, doneInSeconds: 480 };
    const text = show({ queuePosition: 1, queueLength: 2, startsInSeconds: 0, doneInSeconds: 300, wealthTable });
    expect(text).toContain('tax.queue.waiting');
    expect(text).toContain('tax.queue.wealthWaiting');
  });

  it('does not mention a complete wealth table', () => {
    const wealthTable = { state: 'OK' as const, fetched: 30, needed: 30, error: null, loading: false, queuePosition: null, startsInSeconds: null, doneInSeconds: null };
    expect(show({ wealthTable }).trim()).toBe('');
  });

  it('says until when everything is paused and why', () => {
    expect(show({ pausedUntil: '2026-12-06T13:35:00Z', pauseReason: 'BUDGET' })).toContain('tax.queue.paused.BUDGET');
    expect(show({ pausedUntil: '2026-12-06T13:35:00Z', pauseReason: 'TOO_MANY_REQUESTS' })).toContain('tax.queue.paused.TOO_MANY_REQUESTS');
  });

  describe('compact', () => {
    function showCompact(status: Partial<TaxStatus>): string {
      fixture.componentRef.setInput('compact', true);
      return show(status);
    }

    it('shows only the table that is being fetched, not the queue position', () => {
      const text = showCompact({
        loading: true, fetched: 16, needed: 31, queuePosition: 1, queueLength: 2, doneInSeconds: 120,
        wealthTable: { state: 'MISSING', fetched: 0, needed: 5, loading: false, queuePosition: 2, startsInSeconds: 120, doneInSeconds: 240 },
      } as Partial<TaxStatus>);
      expect(text).toContain('tax.queue.compactIncome');
      expect(text).not.toContain('Wealth');
      expect(text).not.toContain('tax.queue.waiting');
      expect(text).not.toContain('tax.queue.wealthWaiting');
    });

    it('shows nothing while a table only waits in the queue', () => {
      expect(showCompact({ queuePosition: 2, queueLength: 2, startsInSeconds: 120 }).trim()).toBe('');
    });
  });
});
