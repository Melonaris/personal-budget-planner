import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Scenario } from '../../core/models';
import { BudgetPage } from './budget';
import { TaxSection } from './tax-dialog';
import { TaxTableDialog } from './tax-table-dialog';

const scenario = {
  id: 1, isBase: true, name: 'Monatsbudget', year: 2026, municipalityId: 7, taxCivilStatus: 'LEDIG',
  taxDenomination: 'KONFESSIONSLOS', taxChildren: 0, taxWealth: null,
} as Scenario;
const LOADING = { state: 'MISSING', loading: true, queuePosition: null, fetched: 3, needed: 31, age: null, error: null, wealthTable: null };
const FAILED = { ...LOADING, loading: false, error: 'HTTP' };
const DONE = { ...LOADING, state: 'OK', loading: false, fetched: 31 };

/** Requests the page makes by itself carry X-Background, so the SSO service does not count them as use. */
describe('requests without the user', () => {
  let http: HttpTestingController;
  let status: object;

  beforeEach(() => {
    vi.useFakeTimers();
    localStorage.clear();
    HTMLDialogElement.prototype.showModal ??= function () { /* jsdom has no modal dialogs */ };
    status = LOADING;
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        provideTranslateService({ lang: 'de', fallbackLang: 'de' }),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => {
    TestBed.resetTestingModule();
    vi.useRealTimers();
    localStorage.clear();
  });

  function answer(url: string): unknown {
    if (url.includes('/tax-status/retry')) { return null; }
    if (url.includes('/tax-status')) { return status; }
    if (url.endsWith('/tax-table/preview')) { return { rows: [{ income: 65000, tax: 5000 }], estimatedFrom: null }; }
    if (url.startsWith('/api/wealth')) { return { taxYear: 2026, asOf: '2025-12-31', exact: 0, rounded: 0, source: 'MANUAL' }; }
    if (url === '/api/municipalities') { return [{ id: 7, name: 'Mels', canton: 'SG', estvId: '1' }]; }
    if (url === '/api/scenarios') { return [scenario]; }
    if (url === '/api/scenarios/1') { return { scenario, groups: [], savingsTargets: [], credits: [] }; }
    if (url.endsWith('/without-tax')) { return { result: {}, warnings: [], itemMonthly: {} }; }
    throw new Error('unexpected ' + url);
  }

  /** Answers everything asked until nothing more comes: "bg /url" with the header, "user /url" without. */
  async function requests(f: ComponentFixture<unknown>): Promise<string[]> {
    const seen: string[] = [];
    for (let quiet = 0; quiet < 3;) {
      f.detectChanges();
      await vi.advanceTimersByTimeAsync(0);
      const open: TestRequest[] = http.match(() => true);
      quiet = open.length ? 0 : quiet + 1;
      for (const r of open) {
        const { url, headers } = r.request;
        seen.push(`${headers.get('X-Background') === '1' ? 'bg' : 'user'} ${url}`);
        if (url.endsWith('/calculation')) {
          r.flush({ detail: 'NO_TAX_TABLE' }, { status: 409, statusText: 'Conflict' });
        } else {
          r.flush(answer(url) as object | null);
        }
      }
    }
    return seen;
  }
  async function afterPoll(f: ComponentFixture<unknown>): Promise<string[]> {
    await vi.advanceTimersByTimeAsync(3000);
    return requests(f);
  }

  const STATUS = '/api/scenarios/1/tax-status/preview';
  const TABLE = '/api/scenarios/1/tax-table/preview';

  describe('the tax table window', () => {
    function open(): ComponentFixture<TaxTableDialog> {
      const f = TestBed.createComponent(TaxTableDialog);
      f.componentRef.setInput('scenarioId', 1);
      f.componentRef.setInput('municipalityName', 'Mels');
      f.componentRef.setInput('saved', true);
      f.componentRef.setInput('query', { municipalityId: 7, year: 2026 });
      return f;
    }

    it('counts opening as use, but not the timer, and stops once the table is complete', async () => {
      const f = open();
      expect(await requests(f)).toEqual([`user ${STATUS}`, `user ${TABLE}`]);
      expect(await afterPoll(f)).toEqual([`bg ${STATUS}`, `bg ${TABLE}`]);
      status = DONE;
      expect(await afterPoll(f)).toEqual([`bg ${STATUS}`, `bg ${TABLE}`]);
      await vi.advanceTimersByTimeAsync(60_000);
      expect(await requests(f)).toEqual([]);
    });

    it('asks only once when the table is complete from the start', async () => {
      status = DONE;
      const f = open();
      expect(await requests(f)).toHaveLength(2);
      expect(await afterPoll(f)).toEqual([]);
    });

    it('counts "try again" as use and keeps asking after it', async () => {
      status = FAILED;
      const f = open();
      await requests(f);
      Array.from((f.nativeElement as HTMLElement).querySelectorAll('button')).find((b) => b.textContent?.includes('tax.retry'))!.click();
      expect(await requests(f)).toEqual(['user /api/scenarios/1/tax-status/retry']);
      status = LOADING;
      expect(await afterPoll(f)).toEqual([`bg ${STATUS}`, `bg ${TABLE}`]);
    });

    it('keeps asking after an error, and stops when it is closed', async () => {
      const f = open();
      f.detectChanges();
      http.expectOne(STATUS).flush(null, { status: 502, statusText: 'Bad Gateway' });
      expect(await requests(f)).toEqual([]);
      await vi.advanceTimersByTimeAsync(3000);
      const pending = http.expectOne(STATUS);
      f.destroy();
      pending.flush(LOADING);
      await vi.advanceTimersByTimeAsync(0);
      http.match(TABLE).forEach((r) => r.flush({ rows: [], estimatedFrom: null }));
      await vi.advanceTimersByTimeAsync(10_000);
      http.expectNone(STATUS);
    });
  });

  it('the tax inputs: the timer and a reload behind the dialog are background, a changed field or year is not', async () => {
    const f = TestBed.createComponent(TaxSection);
    f.componentRef.setInput('scenario', scenario);
    f.componentRef.setInput('year', 2026);
    expect(await requests(f)).toEqual([`user ${STATUS}`, 'user /api/wealth/2026', 'user /api/municipalities']);
    expect(await afterPoll(f)).toEqual([`bg ${STATUS}`]);
    f.componentInstance.form.patchValue({ taxChildren: 2 });
    expect(await requests(f)).toEqual([`user ${STATUS}`]);
    f.componentRef.setInput('year', 2027);
    expect(await requests(f)).toEqual([`user ${STATUS}`, 'user /api/wealth/2027']);
    f.componentRef.setInput('scenario', { ...scenario });
    expect(await requests(f)).toEqual([`bg ${STATUS}`]);
  });

  it('the budget: opening counts, waiting for the tax data and the reload after it do not, the next change does', async () => {
    const all = (by: string) => ['', '/calculation', '/calculation/without-tax', '/tax-status'].map((p) => `${by} /api/scenarios/1${p}`);
    const f = TestBed.createComponent(BudgetPage);
    expect(await requests(f)).toEqual(['user /api/scenarios', ...all('user')]);
    expect(await afterPoll(f)).toEqual(['bg /api/scenarios/1/tax-status']);
    status = DONE;
    expect(await afterPoll(f)).toEqual(['bg /api/scenarios/1/tax-status', ...all('bg')]);
    expect(await afterPoll(f)).toEqual([]);

    const select = (f.nativeElement as HTMLElement).querySelector('select')!;
    select.dispatchEvent(new Event('change'));
    expect(await requests(f)).toEqual(all('user'));
  });
});
