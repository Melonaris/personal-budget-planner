import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { Observable, Subject, of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiService } from '../../core/api.service';
import { Calculation, SavingsChart, Scenario, Target } from '../../core/models';
import { LineSeries } from '../charts/line-chart';
import { PositionDetail } from './position-detail';

const scenario = (isBase: boolean) => ({ id: 7, isBase, name: 'Budget', year: 2026 }) as Scenario;
const target = { name: 'Sparkonto' } as Target;
const calc = {
  result: {
    allocations: { Sparkonto: 200 },
    primaryAmounts: {},
    positions: { Sparkonto: { balance: 1000, limit: null, percent: 0, reached: false, months: null } },
  },
} as unknown as Calculation;

/** A chart whose projection holds the given month-end balances of the Sparkonto. */
const chart = (balances: Record<string, number>): SavingsChart => ({
  started: true, startedOn: '2026-01-01', funds: ['Sparkonto'],
  history: [{ month: '2026-11', partial: false, balances: { Sparkonto: 1000 } }],
  projection: Object.entries(balances).map(([month, v]) => ({ month, balances: { Sparkonto: v } })),
  emergencyTarget: null, emergencyFund: null, projectionError: null, projectionWarnings: [],
});

describe('PositionDetail', () => {
  let savingsChart: ReturnType<typeof vi.fn<(id: number, horizon: string, until?: string) => Observable<SavingsChart>>>;

  beforeEach(() => {
    // jsdom has no modal dialogs
    HTMLDialogElement.prototype.showModal ??= function () { /* nothing to open */ };
    savingsChart = vi.fn(() => of(chart({ '2026-12': 1200, '2031-03': 5000 })));
    TestBed.configureTestingModule({
      providers: [
        provideTranslateService({ lang: 'de', fallbackLang: 'de' }),
        { provide: ApiService, useValue: { ledger: () => of({ state: { started: true }, entries: [] }), savingsChart } },
      ],
    });
  });

  /** Opens the window and waits until the chart answered. */
  async function open(isBase: boolean, forecastMonth: string | null): Promise<ComponentFixture<PositionDetail>> {
    const fixture = TestBed.createComponent(PositionDetail);
    fixture.componentRef.setInput('target', target);
    fixture.componentRef.setInput('scenario', scenario(isBase));
    fixture.componentRef.setInput('calc', calc);
    fixture.componentRef.setInput('forecastMonth', forecastMonth);
    await settle(fixture);
    return fixture;
  }

  async function settle(fixture: ComponentFixture<PositionDetail>): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    // the window loads in two steps (ledger, then chart), each a promise that whenStable does not wait for
    await new Promise((resolve) => setTimeout(resolve, 0));
    fixture.detectChanges();
  }

  const text = (f: ComponentFixture<PositionDetail>) => (f.nativeElement as HTMLElement).textContent ?? '';
  const buttons = (f: ComponentFixture<PositionDetail>) => Array.from((f.nativeElement as HTMLElement).querySelectorAll('button'));

  it('shows today as usual without a forecast month', async () => {
    const f = await open(true, null);
    expect(savingsChart).toHaveBeenCalledWith(7, 'THIS_YEAR', undefined);
    expect(text(f)).toContain('detail.balance');
    expect(text(f)).not.toContain('detail.expected');
    expect((f.nativeElement as HTMLElement).querySelector('form')).not.toBeNull(); // booking is possible
  });

  it('shows the note of the position', async () => {
    const f = await open(true, null);
    expect((f.nativeElement as HTMLElement).querySelector('.note')).toBeNull();
    f.componentRef.setInput('target', { name: 'Sparkonto', note: 'Für die Ferien' } as Target);
    await settle(f);
    expect((f.nativeElement as HTMLElement).querySelector('.note .hint')?.getAttribute('title')).toBe('Für die Ferien');
    expect(text(f)).toContain('Für die Ferien');
  });

  it('shows the expected balance and the growth for a future month', async () => {
    const f = await open(true, '2031-03');
    expect(savingsChart).toHaveBeenCalledWith(7, 'THIS_YEAR', '2031-03');
    expect(text(f)).toContain('detail.expected');
    expect(text(f)).toMatch(/5.000\.00/);      // the balance at the end of 2031-03
    expect(text(f)).toMatch(/\+4.000\.00/);    // 5000 minus today's 1000
    expect(text(f)).not.toContain('detail.balance');
  });

  it('cannot book in the forecast: the Monatsbudget gets a banner with a way back to today', async () => {
    const f = await open(true, '2031-03');
    expect((f.nativeElement as HTMLElement).querySelector('form')).toBeNull();
    expect(text(f)).toContain('detail.forecastReadOnly');
    const back = vi.fn();
    f.componentInstance.backToToday.subscribe(back);
    buttons(f).find((b) => b.textContent?.includes('forecast.backToToday'))!.click();
    expect(back).toHaveBeenCalledTimes(1);
  });

  it('another budget keeps only its read-only note in the forecast', async () => {
    const f = await open(false, '2031-03');
    expect((f.nativeElement as HTMLElement).querySelector('form')).toBeNull();
    expect(text(f)).toContain('detail.readOnly');
    expect(text(f)).not.toContain('detail.forecastReadOnly');
    expect(buttons(f).some((b) => b.textContent?.includes('forecast.backToToday'))).toBe(false);
  });

  it('draws the forecast line even when nothing was booked yet', async () => {
    savingsChart.mockReturnValue(of({ ...chart({ '2026-12': 1200, '2031-03': 5000 }), history: [] }));
    const f = await open(true, '2031-03');
    const dashed = (f.nativeElement as HTMLElement).querySelector('svg path[stroke-dasharray]');
    expect(dashed?.getAttribute('d')).toMatch(/^M [\d.]+ [\d.]+ L/);
  });

  it('starts the line at the balance of today when nothing was booked yet', async () => {
    savingsChart.mockReturnValue(of({ ...chart({ '2026-12': 1200, '2031-03': 5000 }), history: [] }));
    const f = await open(true, '2031-03');
    const [series] = (f.componentInstance as unknown as { chartSeries(): LineSeries[] }).chartSeries();
    expect(series.parts).toHaveLength(1);
    expect(series.parts[0].dashed).toBe(true);
    expect(series.parts[0].points[0].y).toBe(1000);          // today's balance, before the first month-end
    expect(series.parts[0].points[1].y).toBe(1200);
    expect(series.parts[0].points[0].x).toBeLessThan(series.parts[0].points[1].x);
  });

  it('spaces the forecast evenly: the start sits one month before the first month-end', async () => {
    savingsChart.mockReturnValue(of({ ...chart({ '2026-12': 1200, '2027-01': 1400, '2027-02': 1600 }), history: [] }));
    const f = await open(true, '2027-02');
    const [series] = (f.componentInstance as unknown as { chartSeries(): LineSeries[] }).chartSeries();
    const xs = series.parts[0].points.map((p) => p.x);
    const steps = xs.slice(1).map((x, i) => x - xs[i]);
    expect(steps.every((s) => s === 1)).toBe(true);
  });

  it('shows the limit as a line and marks the month it is reached, then stays flat', async () => {
    const limited = {
      result: { ...calc.result, positions: { Sparkonto: { balance: 1000, limit: 1500, percent: 67, reached: false, months: 2 } } },
    } as unknown as Calculation;
    savingsChart.mockReturnValue(of(chart({ '2026-12': 1200, '2027-01': 1500.4, '2027-02': 1500.4, '2027-03': 1500.4 })));
    const f = TestBed.createComponent(PositionDetail);
    f.componentRef.setInput('target', target);
    f.componentRef.setInput('scenario', scenario(true));
    f.componentRef.setInput('calc', limited);
    f.componentRef.setInput('forecastMonth', '2027-03');
    await settle(f);
    expect(text(f)).toContain('detail.limitReachedMark');
    expect((f.nativeElement as HTMLElement).querySelector('svg line.ref')).not.toBeNull();
    const [series] = (f.componentInstance as unknown as { chartSeries(): LineSeries[] }).chartSeries();
    // the dashed forecast from today's balance
    expect(series.parts[0].dashed).toBe(true);
    expect(series.parts[0].points.map((p) => p.y)).toEqual([1000, 1200, 1500.4, 1500.4, 1500.4]);
  });

  it('shows the past of the chosen range today: one month, six months or everything', async () => {
    const day = (monthsAgo: number) => {
      const d = new Date();
      d.setMonth(d.getMonth() - monthsAgo, 1);
      return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-01`;
    };
    const entry = (id: number, monthsAgo: number, amount: number) =>
      ({ id, fund: 'Sparkonto', kind: id === 1 ? 'OPENING' : 'DEPOSIT', entryDate: day(monthsAgo), amount });
    const entries = [entry(1, 12, 100), entry(2, 3, 20), entry(3, 0, 5)];
    TestBed.overrideProvider(ApiService, { useValue: { ledger: () => of({ state: { started: true }, entries }), savingsChart } });
    const f = await open(true, null);
    const view = f.componentInstance as unknown as { chartSeries(): LineSeries[]; range: { set(v: string): void } };
    const shown = () => {
      f.detectChanges();
      const parts = view.chartSeries()[0].parts;
      expect(parts.map((p) => p.dashed)).toEqual([false]); // no forecast today
      return { first: parts[0].points[0].y, rows: (f.nativeElement as HTMLElement).querySelectorAll('.bookings li').length };
    };
    expect(shown()).toEqual({ first: 120, rows: 1 });
    view.range.set('half');
    expect(shown()).toEqual({ first: 100, rows: 2 });
    view.range.set('all');
    expect(shown()).toEqual({ first: 100, rows: 3 });
    expect(buttons(f).filter((b) => b.textContent?.includes('detail.ranges.'))).toHaveLength(3);
  });

  it('starts the axis at the first booking when the history is shorter than the range', async () => {
    const d = new Date();
    d.setDate(d.getDate() - 10);
    const date = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
    const entries = [{ id: 1, fund: 'Sparkonto', kind: 'OPENING', entryDate: date, amount: 100 }];
    TestBed.overrideProvider(ApiService, { useValue: { ledger: () => of({ state: { started: true }, entries }), savingsChart } });
    const f = await open(true, null);
    const view = f.componentInstance as unknown as { chartSeries(): LineSeries[]; axisStart(): number | null; range: { set(v: string): void } };
    const firstX = () => view.chartSeries()[0].parts[0].points[0].x;
    for (const r of ['month', 'half']) {
      view.range.set(r);
      f.detectChanges();
      expect(view.axisStart()).toBe(firstX());
    }
  });

  it('spans the whole range when the history goes back further', async () => {
    const d = new Date();
    d.setMonth(d.getMonth() - 3, 1);
    const date = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-01`;
    const entries = [{ id: 1, fund: 'Sparkonto', kind: 'OPENING', entryDate: date, amount: 100 }];
    TestBed.overrideProvider(ApiService, { useValue: { ledger: () => of({ state: { started: true }, entries }), savingsChart } });
    const f = await open(true, null);
    const view = f.componentInstance as unknown as { chartSeries(): LineSeries[]; axisStart(): number | null; range: { set(v: string): void } };
    view.range.set('month');
    f.detectChanges();
    expect(view.axisStart()).toBe(view.chartSeries()[0].parts[0].points[0].x);  // cut at one month ago
    view.range.set('half');
    f.detectChanges();
    expect(view.axisStart()).toBe(view.chartSeries()[0].parts[0].points[0].x);  // the first booking, three months ago
    expect(view.axisStart()).toBeGreaterThan(view.chartSeries()[0].parts[0].points.at(-1)!.x - 6);
  });

  it('offers no range in a forecast, which starts at the balance of today', async () => {
    const f = await open(true, '2031-03');
    expect(buttons(f).some((b) => b.textContent?.includes('detail.ranges.'))).toBe(false);
    const [series] = (f.componentInstance as unknown as { chartSeries(): LineSeries[] }).chartSeries();
    expect(series.parts.map((p) => p.dashed)).toEqual([true]);
    expect(series.parts[0].points[0].y).toBe(1000);
  });

  it('draws every booking as a step and lists them, newest first', async () => {
    const entry = (id: number, kind: string, amount: number) => ({ id, fund: 'Sparkonto', kind, entryDate: '2026-01-15', amount });
    const entries = [entry(1, 'OPENING', 1000), entry(2, 'DEPOSIT', 300), entry(3, 'WITHDRAWAL', -500), { ...entry(4, 'DEPOSIT', 9), fund: 'Other' }];
    TestBed.overrideProvider(ApiService, { useValue: { ledger: () => of({ state: { started: true }, entries }), savingsChart } });
    const f = await open(true, null);
    (f.componentInstance as unknown as { range: { set(v: string): void } }).range.set('all');
    f.detectChanges();
    const [series] = (f.componentInstance as unknown as { chartSeries(): LineSeries[] }).chartSeries();
    expect(series.parts[0].points.map((p) => p.y)).toEqual([1000, 1000, 1300, 1300, 800, 800]);
    const xs = series.parts[0].points.map((p) => p.x);
    expect(xs.every((x, i) => i === 0 || x > xs[i - 1])).toBe(true);
    const rows = Array.from((f.nativeElement as HTMLElement).querySelectorAll('.bookings li'));
    expect(rows).toHaveLength(3);
    expect(rows[0].textContent).toContain('ledger.kinds.WITHDRAWAL');
  });

  it('names only the years on the axis for a long forecast', async () => {
    const months = Object.fromEntries(Array.from({ length: 61 }, (_, i) => [`${2026 + Math.floor((11 + i) / 12)}-${String(((11 + i) % 12) + 1).padStart(2, '0')}`, 1000 + 100 * i]));
    savingsChart.mockReturnValue(of(chart(months)));
    const f = await open(true, '2031-12');
    const labels = Array.from((f.nativeElement as HTMLElement).querySelectorAll('svg text.tick')).map((t) => t.textContent);
    expect(labels).toContain('2028');
    expect(labels.some((l) => /[a-z]{3}\.? \d\d/.test(l ?? ''))).toBe(false);   // no "Dez. 28" style labels
  });

  it('says that a wealth tax is calculated, not a table value, with the first month and the highest wealth', async () => {
    savingsChart.mockReturnValue(of({ ...chart({ '2026-12': 1200, '2031-03': 5000 }), projectionWarnings: ['WEALTH_TAX_CALCULATED:600000:2029-04'] }));
    const f = await open(true, '2031-03');
    expect(text(f)).toContain('detail.wealthTaxCalculated');
  });

  it('says that the forecast has only the income tax without a wealth table', async () => {
    savingsChart.mockReturnValue(of({ ...chart({ '2026-12': 1200, '2031-03': 5000 }), projectionWarnings: ['WEALTH_TAX_MISSING'] }));
    const f = await open(true, '2031-03');
    expect(text(f)).toContain('detail.wealthTaxMissing');
  });

  it('shows no tax note for today, only for a forecast', async () => {
    savingsChart.mockReturnValue(of({ ...chart({ '2026-12': 1200 }), projectionWarnings: ['WEALTH_TAX_MISSING'] }));
    const f = await open(true, null);
    expect(text(f)).not.toContain('detail.wealthTaxMissing');
  });

  it('says so when no forecast could be calculated', async () => {
    savingsChart.mockReturnValue(of(chart({})));
    const f = await open(true, '2031-03');
    expect(text(f)).toContain('detail.noForecast');
    expect(text(f)).not.toContain('detail.growth');
  });

  it('loads again when the forecast month changes, and back to today brings the booking back', async () => {
    const f = await open(true, '2031-03');
    f.componentRef.setInput('forecastMonth', null);
    await settle(f);
    expect(savingsChart).toHaveBeenLastCalledWith(7, 'THIS_YEAR', undefined);
    expect((f.nativeElement as HTMLElement).querySelector('form')).not.toBeNull();
    expect(text(f)).not.toContain('detail.expected');
  });

  it('only the answer to the latest request counts', async () => {
    const slow = new Subject<SavingsChart>();
    savingsChart.mockReturnValueOnce(slow).mockReturnValueOnce(of(chart({ '2026-12': 1200, '2036-03': 9000 })));
    const f = await open(true, '2031-03');       // first request, not answered yet
    f.componentRef.setInput('forecastMonth', '2036-03');
    await settle(f);                              // second request answered
    slow.next(chart({ '2031-03': 5000 }));        // the old answer arrives late
    slow.complete();
    await settle(f);
    expect(text(f)).toMatch(/9.000\.00/);
    expect(text(f)).not.toMatch(/5.000\.00/);
  });
});
