import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { Observable, of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiService } from '../../core/api.service';
import { CalcResult, Calculation, SavingsChart, Scenario, ScenarioDetail, Target } from '../../core/models';
import { BudgetPage } from './budget';

const scenario = {
  id: 1, isBase: true, name: 'Monatsbudget', year: 2026, yearFollowsCurrent: true,
} as Scenario;
const sparkonto = { id: 5, scenarioId: 1, name: 'Sparkonto', kind: 'FIXED', amount: 200 } as Target;
const sparen = { id: 9, scenarioId: 1, name: 'Sparen', active: true, sortOrder: 99, kind: 'SAVINGS', hidden: false };
const detail = {
  scenario, groups: [{ group: sparen, items: [] }], savingsTargets: [sparkonto], credits: [],
} as unknown as ScenarioDetail;
const calculation = {
  result: {
    allocations: { Sparkonto: 200 }, primaryAmounts: {}, groupTotals: {}, savingsTotal: 200,
    positions: { Sparkonto: { balance: 1000, limit: null, percent: 0, reached: false, months: null } },
  } as unknown as CalcResult,
  warnings: [], itemMonthly: {}, emergencyBalance: 0, emergencyFromLedger: false, creditsTotal: 0, wealthTaxYearly: 0,
  formulaResults: { 2: 20 }, formulaProblems: { 2: 'FORMULA_NEGATIVE' },
  savingsTarget: null, groupTargets: {}, itemTargets: {},
} as Calculation;
const chart: SavingsChart = {
  started: true, startedOn: '2026-01-01', funds: ['Sparkonto'], history: [], projection: [],
  emergencyTarget: null, emergencyFund: null, projectionError: null, projectionWarnings: [],
};

describe('BudgetPage forecast picker', () => {
  const now = new Date();
  const pad = (n: number) => String(n).padStart(2, '0');
  let savingsChart: ReturnType<typeof vi.fn<(id: number, horizon: string, until?: string) => Observable<SavingsChart>>>;
  let fixture: ComponentFixture<BudgetPage>;

  beforeEach(async () => {
    // jsdom has no modal dialogs
    HTMLDialogElement.prototype.showModal ??= function () { /* nothing to open */ };
    savingsChart = vi.fn(() => of(chart));
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideTranslateService({ lang: 'de', fallbackLang: 'de' }),
        {
          provide: ApiService,
          useValue: {
            scenarios: () => of([scenario]),
            scenario: () => of(detail),
            calculation: () => of(calculation),
            calculationWithoutTax: () => of(calculation),
            taxStatus: () => of({ state: 'OK', loading: false, queuePosition: null, planned: true, fetched: 31, needed: 31 }),
            ledger: () => of({ state: { started: true }, entries: [] }),
            savingsChart,
          },
        },
      ],
    });
    fixture = TestBed.createComponent(BudgetPage);
    await settle();
  });

  afterEach(() => localStorage.clear());

  async function settle(): Promise<void> {
    for (let i = 0; i < 3; i++) {
      fixture.detectChanges();
      await fixture.whenStable();
      await new Promise((resolve) => setTimeout(resolve, 0));
    }
    fixture.detectChanges();
  }

  const el = () => fixture.nativeElement as HTMLElement;
  const field = () => el().querySelector<HTMLButtonElement>('.forecast button.field')!;
  const note = () => el().querySelector('.forecast-note');
  const backButton = () => el().querySelector<HTMLButtonElement>('.forecast-note button');
  const cells = () => Array.from(el().querySelectorAll<HTMLButtonElement>('.forecast .pop .cell'));
  const arrow = (next: boolean) => el().querySelectorAll<HTMLButtonElement>('.forecast .pop .arrow')[next ? 1 : 0];
  const monthLabel = (year: number, month: number) => `${pad(month)}.${year}`;

  async function click(button: HTMLElement | undefined | null): Promise<void> {
    button!.click();
    await settle();
  }

  /** Opens the picker and goes to a later year (the months view of that year is shown). */
  async function openAt(yearsAhead: number): Promise<void> {
    await click(field());
    for (let i = 0; i < yearsAhead; i++) { await click(arrow(true)); }
  }

  it('sits in the toolbar after the budget select and before the buttons, showing the month of today', () => {
    const picker = el().querySelector('.picker')!;
    const order = Array.from(picker.children).map((c) => c.tagName.toLowerCase() + (c.classList.contains('forecast') ? '.forecast' : ''));
    expect(order.slice(0, 3)).toEqual(['label', 'div.forecast', 'button']);
    expect(field().textContent).toContain(monthLabel(now.getFullYear(), now.getMonth() + 1));
    expect(note()).toBeNull();
  });

  it('offers months only, no days, and not the months before this one', async () => {
    await click(field());
    expect(cells()).toHaveLength(12);
    expect(el().querySelector('.forecast .pop .weekday')).toBeNull();
    expect(cells().filter((c) => c.disabled)).toHaveLength(now.getMonth()); // the months of this year that are over
  });

  it('a later month starts the forecast with the note and the way back', async () => {
    await openAt(5);
    await click(cells()[2]); // March
    expect(note()?.textContent).toContain('forecast.note');
    expect(backButton()).not.toBeNull();
    expect(field().textContent).toContain(monthLabel(now.getFullYear() + 5, 3));
  });

  it('choosing this month is today again', async () => {
    await openAt(2);
    await click(cells()[0]);
    expect(note()).not.toBeNull();
    await click(field());                 // opens at the year of the chosen month
    await click(arrow(false));
    await click(arrow(false));            // back to this year
    await click(cells()[now.getMonth()]);
    expect(note()).toBeNull();
  });

  it('the button in the note goes back to today', async () => {
    await openAt(5);
    await click(cells()[2]);
    await click(backButton());
    expect(note()).toBeNull();
    expect(field().textContent).toContain(monthLabel(now.getFullYear(), now.getMonth() + 1));
  });

  it('stops 50 years ahead: later months of that year cannot be picked', async () => {
    await openAt(50);
    expect(cells().filter((c) => c.disabled)).toHaveLength(12 - (now.getMonth() + 1));
  });

  it('the years view starts at this year: earlier years cannot be picked', async () => {
    await click(field());
    await click(el().querySelector<HTMLButtonElement>('.forecast .pop .heading'));
    const years = cells();
    expect(years).toHaveLength(12);
    expect(years.filter((y) => y.disabled)).toHaveLength(5); // the five years before this one
  });

  it('has no button to empty the field', async () => {
    await click(field());
    expect(el().querySelector('.forecast .pop .clear')).toBeNull();
  });

  it('a savings position opened in the forecast loads the chart up to the chosen month', async () => {
    await openAt(5);
    await click(cells()[2]);
    await click(el().querySelector<HTMLButtonElement>('.item-main'));
    expect(savingsChart).toHaveBeenLastCalledWith(1, 'THIS_YEAR', `${now.getFullYear() + 5}-03`);
  });

  it('a position opened today loads the usual chart', async () => {
    await click(el().querySelector<HTMLButtonElement>('.item-main'));
    expect(savingsChart).toHaveBeenLastCalledWith(1, 'THIS_YEAR', undefined);
  });
});

describe('BudgetPage notes of savings positions', () => {
  it('a Sparen row with a note carries the note icon, one without has none', async () => {
    HTMLDialogElement.prototype.showModal ??= function () { /* jsdom has no modal dialogs */ };
    const withNote = { ...sparkonto, note: 'Für die Ferien' } as Target;
    const other = { ...sparkonto, id: 6, name: 'Fonds', note: null } as Target;
    const both = { ...detail, savingsTargets: [withNote, other] } as unknown as ScenarioDetail;
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideTranslateService({ lang: 'de', fallbackLang: 'de' }),
        {
          provide: ApiService,
          useValue: {
            scenarios: () => of([scenario]), scenario: () => of(both), calculation: () => of(calculation),
            calculationWithoutTax: () => of(calculation),
            taxStatus: () => of({ state: 'OK', loading: false, queuePosition: null, planned: true, fetched: 31, needed: 31 }),
            ledger: () => of({ state: { started: true }, entries: [] }), savingsChart: () => of(chart),
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(BudgetPage);
    for (let i = 0; i < 3; i++) {
      fixture.detectChanges();
      await fixture.whenStable();
      await new Promise((resolve) => setTimeout(resolve, 0));
    }
    fixture.detectChanges();
    const notes = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('app-note-icon .note-box'));
    expect(notes.map((n) => n.textContent?.trim())).toEqual(['Für die Ferien']);
  });
});

describe('BudgetPage while the tax data loads', () => {
  const loading = {
    state: 'ESTIMATE', estimatedFrom: 2025, loading: false, planned: true, fetched: 0, needed: 31, age: 36, wealth: 0,
    wealthSource: 'MANUAL', error: null, lastAttemptAt: null, queuePosition: 2, queueLength: 4, startsInSeconds: 2280,
    doneInSeconds: 2500, pausedUntil: null, pauseReason: null, wealthTable: null,
  };

  async function page(status: object): Promise<HTMLElement> {
    HTMLDialogElement.prototype.showModal ??= function () { /* jsdom has no modal dialogs */ };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideTranslateService({ lang: 'de', fallbackLang: 'de' }),
        {
          provide: ApiService,
          useValue: {
            scenarios: () => of([scenario]), scenario: () => of(detail), calculation: () => of(calculation),
            calculationWithoutTax: () => of(calculation), taxStatus: () => of(status),
            ledger: () => of({ state: { started: true }, entries: [] }), savingsChart: () => of(chart),
          },
        },
      ],
    });
    const f = TestBed.createComponent(BudgetPage);
    for (let i = 0; i < 4; i++) { f.detectChanges(); await f.whenStable(); await new Promise((r) => setTimeout(r, 0)); }
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }

  afterEach(() => localStorage.clear());

  it('names what is being fetched under the loading note, not the place in the queue', async () => {
    const el = await page({ ...loading, loading: true, fetched: 16, needed: 31, doneInSeconds: 120 });
    expect(el.textContent).toContain('tax.loadingData');
    expect(el.textContent).toContain('tax.queue.compactIncome');
    expect(el.textContent).not.toContain('tax.queue.waiting');
  });

  it('shows only the loading note while the table waits in the queue', async () => {
    const el = await page(loading);
    expect(el.textContent).toContain('tax.loadingData');
    expect(el.textContent).not.toContain('tax.queue.waiting');
  });

  it('shows no loading note once the data is there', async () => {
    const el = await page({ ...loading, state: 'OK', queuePosition: null, queueLength: null });
    expect(el.textContent).not.toContain('tax.loadingData');
    expect(el.textContent).not.toContain('tax.queue.waiting');
  });

  it('lists income tax, wealth tax and the total in the card of the yearly tax', async () => {
    const result = calculation.result as unknown as { taxYearly: number; taxMonthly: number };
    Object.assign(result, { taxYearly: 9862, taxMonthly: 821.85 });
    calculation.wealthTaxYearly = 862;
    try {
      const el = await page({ ...loading, state: 'OK', queuePosition: null, queueLength: null });
      const card = el.querySelector('.tax-card');
      expect(card).not.toBeNull();
      const lines = Array.from(card!.querySelectorAll('.line')).map((l) => l.textContent ?? '');
      expect(lines).toHaveLength(3);
      expect(lines[0]).toContain('calc.taxIncome');
      expect(lines[0]).toMatch(/9.?000/);
      expect(lines[1]).toContain('calc.taxWealth');
      expect(lines[1]).toContain('862');
      expect(lines[2]).toContain('calc.taxTotal');
      expect(lines[2]).toMatch(/9.?862/);
    } finally {
      calculation.wealthTaxYearly = 0;
    }
  });
});

describe('BudgetPage "Notwendige" highlight', () => {
  let fixture: ComponentFixture<BudgetPage>;
  const el = () => fixture.nativeElement as HTMLElement;
  const rent = { id: 1, groupId: 2, name: 'Miete', amount: 1800, timesPerYear: 12, kind: 'EXPENSE', sharedBy: 1, active: true, essential: true, note: null, sortOrder: 1, accountId: null, savingsSlot: null };
  const streaming = { ...rent, id: 2, name: 'Streaming', amount: 0, essential: false, sortOrder: 2, formula: 'netto / 100' };
  const wohnen = { id: 2, scenarioId: 1, name: 'Wohnen', active: true, sortOrder: 1, kind: 'NORMAL', hidden: false };
  const withItems = {
    scenario, groups: [{ group: wohnen, items: [rent, streaming] }, { group: sparen, items: [] }], savingsTargets: [], credits: [],
  } as unknown as ScenarioDetail;

  beforeEach(async () => {
    HTMLDialogElement.prototype.showModal ??= function () { /* nothing to open */ };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideTranslateService({ lang: 'de', fallbackLang: 'de' }),
        {
          provide: ApiService,
          useValue: {
            scenarios: () => of([scenario]),
            scenario: () => of(withItems),
            calculation: () => of(calculation),
            calculationWithoutTax: () => of(calculation),
            taxStatus: () => of({ state: 'OK', loading: false, queuePosition: null, planned: true, fetched: 31, needed: 31 }),
            ledger: () => of({ state: { started: true }, entries: [] }),
            savingsChart: () => of(chart),
          },
        },
      ],
    });
    fixture = TestBed.createComponent(BudgetPage);
    for (let i = 0; i < 3; i++) {
      fixture.detectChanges();
      await fixture.whenStable();
      await new Promise((resolve) => setTimeout(resolve, 0));
    }
    fixture.detectChanges();
  });

  const rows = () => Array.from(el().querySelectorAll<HTMLElement>('.items li'));
  const button = () => el().querySelector<HTMLButtonElement>('.picker button.highlight')!;

  it('shows the result of a formula, not the formula, and marks one that counts 0', () => {
    const [plain, formula] = rows();
    expect(plain.querySelector('.formula-problem')).toBeNull();
    expect(formula.textContent).not.toContain('netto / 100');
    expect(formula.querySelector('.meta')!.textContent).toContain('20.00');
    expect(formula.querySelector('.formula-problem')!.getAttribute('title')).toBe('formulaProblem.FORMULA_NEGATIVE');
  });

  it('is off at first and marks no row', () => {
    expect(button().getAttribute('aria-pressed')).toBe('false');
    expect(rows().some((r) => r.classList.contains('hl') || r.classList.contains('dim'))).toBe(false);
  });

  it('lights up the essential positions and greys out the others while it is on', () => {
    button().click();
    fixture.detectChanges();
    expect(button().getAttribute('aria-pressed')).toBe('true');
    const [essential, other] = rows();
    expect(essential.classList.contains('hl')).toBe(true);
    expect(other.classList.contains('dim')).toBe(true);
    button().click();
    fixture.detectChanges();
    expect(rows().some((r) => r.classList.contains('hl') || r.classList.contains('dim'))).toBe(false);
  });
});
