import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiService } from '../../core/api.service';
import { Scenario, TaxStatus } from '../../core/models';
import { TaxSection } from './tax-dialog';
import { TaxTableDialog } from './tax-table-dialog';

const status = (over: Partial<TaxStatus> = {}): TaxStatus => ({
  state: 'MISSING', estimatedFrom: null, fetched: 0, needed: 31, error: null, lastAttemptAt: null, age: 36, wealth: 0,
  wealthSource: 'LEDGER', loading: false, planned: true, queuePosition: null, queueLength: null, startsInSeconds: null,
  doneInSeconds: null, pausedUntil: null, pauseReason: null,
  wealthTable: { state: 'OK', fetched: 30, needed: 30, error: null, loading: false, queuePosition: null, startsInSeconds: null, doneInSeconds: null },
  ...over,
});

const scenario = {
  id: 1, isBase: true, name: 'Monatsbudget', year: 2026, municipalityId: 7, taxCivilStatus: 'LEDIG',
  taxDenomination: 'KONFESSIONSLOS', taxChildren: 0, taxWealth: null,
} as Scenario;

describe('tax dialogs', () => {
  let current: TaxStatus;
  const retry = vi.fn(() => of(undefined));

  beforeEach(() => {
    HTMLDialogElement.prototype.showModal ??= function () { /* jsdom has no modal dialogs */ };
    current = status();
    retry.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideTranslateService({ lang: 'de', fallbackLang: 'de' }),
        {
          provide: ApiService,
          useValue: {
            municipalities: () => of([{ id: 7, name: 'Mels', canton: 'SG', estvId: '1' }]),
            wealth: () => of({ taxYear: 2026, asOf: '2025-12-31', exact: 0, rounded: 0, source: 'MANUAL' }),
            previewTaxStatus: () => of(current),
            previewTaxTable: () => of({ rows: [{ income: 65000, tax: 5000 }], estimatedFrom: null }),
            retryTaxFetch: retry,
          },
        },
      ],
    });
  });

  async function settle(f: ComponentFixture<unknown>): Promise<void> {
    for (let i = 0; i < 3; i++) {
      f.detectChanges();
      await f.whenStable();
      await new Promise((resolve) => setTimeout(resolve, 0));
    }
    f.detectChanges();
  }
  const text = (f: ComponentFixture<unknown>) => (f.nativeElement as HTMLElement).textContent ?? '';

  async function section(): Promise<ComponentFixture<TaxSection>> {
    const f = TestBed.createComponent(TaxSection);
    f.componentRef.setInput('scenario', scenario);
    f.componentRef.setInput('year', 2026);
    await settle(f);
    return f;
  }

  async function tableDialog(saved = true): Promise<ComponentFixture<TaxTableDialog>> {
    const f = TestBed.createComponent(TaxTableDialog);
    f.componentRef.setInput('scenarioId', 1);
    f.componentRef.setInput('municipalityName', 'Mels');
    f.componentRef.setInput('saved', saved);
    f.componentRef.setInput('query', { municipalityId: 7, year: 2026, taxCivilStatus: 'LEDIG', taxDenomination: 'KONFESSIONSLOS', taxChildren: 0, taxWealth: null });
    await settle(f);
    return f;
  }

  describe('the tax inputs of a scenario', () => {
    it('has no partner income any more and does not send it', async () => {
      const f = await section();
      expect((f.nativeElement as HTMLElement).querySelector('[formControlName="taxPartnerIncome"]')).toBeNull();
      expect(Object.keys(f.componentInstance.values())).not.toContain('taxPartnerIncome');
      expect(Object.keys(f.componentInstance.values())).toEqual(
        ['municipalityId', 'taxCivilStatus', 'taxDenomination', 'taxChildren', 'taxWealth']);
    });

    it('says the data is ready when both tables are there', async () => {
      current = status({ state: 'OK', fetched: 31 });
      expect(text(await section())).toContain('tax.dataReady');
    });

    it('shows the place in the queue instead of a plain "incomplete"', async () => {
      current = status({ queuePosition: 2, queueLength: 4, startsInSeconds: 2280, doneInSeconds: 2500 });
      const t = text(await section());
      expect(t).toContain('tax.queue.waiting');
      expect(t).not.toContain('tax.dataIncomplete');
    });

    it('shows the rows so far while loading', async () => {
      current = status({ loading: true, fetched: 12, queuePosition: 1, queueLength: 1, doneInSeconds: 180 });
      const f = await section();
      expect(text(f)).toContain('tax.queue.loading');
      expect((f.nativeElement as HTMLElement).querySelector('.spinner')).not.toBeNull();
    });

    it('still shows a waiting wealth table when the income table is complete', async () => {
      current = status({ state: 'OK', fetched: 31, wealthTable: { state: 'MISSING', fetched: 0, needed: 30, error: null, loading: false, queuePosition: 1, startsInSeconds: 0, doneInSeconds: 600 } });
      expect(text(await section())).toContain('tax.queue.wealthWaiting');
    });

    it('says until when it is paused, also when the income table is complete', async () => {
      current = status({ state: 'OK', fetched: 31, pausedUntil: '2026-12-06T13:35:00Z', pauseReason: 'BUDGET' });
      expect(text(await section())).toContain('tax.queue.paused.BUDGET');
    });
  });

  describe('the tax table window', () => {
    it('has no manual import any more', async () => {
      const f = await tableDialog();
      const el = f.nativeElement as HTMLElement;
      expect(el.querySelector('textarea')).toBeNull();
      expect(text(f)).not.toContain('tax.import');
    });

    it('shows the table and the queue state', async () => {
      current = status({ queuePosition: 1, queueLength: 2, startsInSeconds: 0, doneInSeconds: 120 });
      const f = await tableDialog();
      expect(text(f)).toContain('tax.queue.waiting');
      expect((f.nativeElement as HTMLElement).querySelectorAll('table.grid tbody tr')).toHaveLength(1);
    });

    it('offers "try again" only when nothing is loading or waiting, and only for saved inputs', async () => {
      const buttons = (f: ComponentFixture<unknown>) => Array.from((f.nativeElement as HTMLElement).querySelectorAll('button')).filter((b) => b.textContent?.includes('tax.retry'));
      expect(buttons(await tableDialog())).toHaveLength(1);
      current = status({ queuePosition: 1, queueLength: 1, startsInSeconds: 0, doneInSeconds: 5 });
      expect(buttons(await tableDialog())).toHaveLength(0);
      current = status();
      expect(buttons(await tableDialog(false))).toHaveLength(0);
    });

    it('asks for a new fetch when "try again" is pressed', async () => {
      const f = await tableDialog();
      Array.from((f.nativeElement as HTMLElement).querySelectorAll('button')).find((b) => b.textContent?.includes('tax.retry'))!.click();
      await settle(f);
      expect(retry).toHaveBeenCalledWith(1);
      expect(text(f)).toContain('tax.retryAsked');
    });
  });
});
