import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { of } from 'rxjs';
import { describe, expect, it } from 'vitest';
import { ApiService } from '../../core/api.service';
import { CalcResult, Calculation, Scenario, ScenarioDetail, ShareCheck, ShareTarget } from '../../core/models';
import { BudgetPage } from './budget';

const scenario = { id: 1, isBase: true, name: 'Monatsbudget', year: 2026, yearFollowsCurrent: true } as Scenario;
const wohnen = { id: 3, scenarioId: 1, name: 'Wohnen', active: true, sortOrder: 0, kind: 'NORMAL', hidden: false };
const sparen = { id: 9, scenarioId: 1, name: 'Sparen', active: true, sortOrder: 99, kind: 'SAVINGS', hidden: false };
const item = (id: number, name: string) => ({
  id, groupId: 3, name, amount: 100, timesPerYear: 12, kind: 'FIXED', sharedBy: 1, active: true, essential: false,
  note: null, sortOrder: id, accountId: null, savingsSlot: null, free: false, formula: null,
});

const savingsTarget: ShareTarget = { id: 1, groupId: 9, itemId: null, percent: 20, base: 'NET_AFTER_TAX', mode: 'AT_LEAST', pill: 'ALWAYS' };
const targets: ShareTarget[] = [
  savingsTarget,
  { id: 2, groupId: 3, itemId: null, percent: 30, base: 'GROSS', mode: 'AT_MOST', pill: 'ALWAYS' },
  { id: 3, groupId: null, itemId: 31, percent: 20, base: 'GROSS', mode: 'AT_MOST', pill: 'WARNINGS' },
  { id: 4, groupId: null, itemId: 32, percent: 5, base: 'NET', mode: 'AT_LEAST', pill: 'ALWAYS' },
  { id: 5, groupId: null, itemId: 33, percent: 5, base: 'NET', mode: 'AT_MOST', pill: 'WARNINGS' },
];

function detail(shareTargets: ShareTarget[], hidden = false): ScenarioDetail {
  return {
    scenario, savingsTargets: [], credits: [], variables: [], shareTargets,
    groups: [
      { group: wohnen, items: [item(31, 'Miete'), item(32, 'Strom'), item(33, 'Abo')] },
      { group: { ...sparen, hidden }, items: [] },
    ],
  } as unknown as ScenarioDetail;
}

function calculation(savings: ShareCheck | null, surplusPercent = 48): Calculation {
  return {
    result: {
      allocations: {}, primaryAmounts: {}, groupTotals: { Wohnen: 1855 }, savingsTotal: 0, positions: {},
      surplus: 2288.11, surplusPercent, disposable: 4766.45,
    } as unknown as CalcResult,
    warnings: [], itemMonthly: { 31: 1400, 32: 300, 33: 20 }, emergencyBalance: 0, emergencyFromLedger: false,
    creditsTotal: 0, wealthTaxYearly: 0, formulaResults: {}, formulaProblems: {},
    savingsTarget: savings,
    groupTargets: { 3: { status: 'MISSED', percent: 31 } },
    itemTargets: {
      31: { status: 'MISSED', percent: 24 },
      32: { status: 'MET', percent: 5 },
      33: { status: 'MET', percent: 1 },
    },
  };
}

async function render(d: ScenarioDetail, c: Calculation): Promise<HTMLElement> {
  // jsdom has no modal dialogs
  HTMLDialogElement.prototype.showModal ??= function () { /* nothing to open */ };
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideTranslateService({ lang: 'de', fallbackLang: 'de' }),
      {
        provide: ApiService,
        useValue: {
          scenarios: () => of([scenario]),
          scenario: () => of(d),
          calculation: () => of(c),
          calculationWithoutTax: () => of(c),
          taxStatus: () => of({ state: 'OK', loading: false, queuePosition: null, planned: true, fetched: 31, needed: 31 }),
        },
      },
    ],
  });
  const fixture: ComponentFixture<BudgetPage> = TestBed.createComponent(BudgetPage);
  for (let i = 0; i < 3; i++) {
    fixture.detectChanges();
    await fixture.whenStable();
    await new Promise((resolve) => setTimeout(resolve, 0));
  }
  fixture.detectChanges();
  return fixture.nativeElement as HTMLElement;
}

const text = (e: Element | null | undefined) => e?.textContent?.replace(/\s+/g, ' ').trim() ?? null;
const row = (el: HTMLElement, name: string) =>
  Array.from(el.querySelectorAll('.items li')).find((li) => li.querySelector('.name')?.textContent?.trim() === name)!;

describe('BudgetPage target shares', () => {
  it('a missed group target: a short red pill in the heading and the message under it', async () => {
    const el = await render(detail(targets), calculation({ status: 'MET', percent: 48 }));
    const card = Array.from(el.querySelectorAll('article.card')).find((a) => a.textContent?.includes('Wohnen'))!;
    const chip = card.querySelector('header .target-chip')!;
    expect(text(chip)).toBe('31 %');
    expect(chip.classList).toContain('bad');
    // an "at most" target rounds up: 31 % of gross
    expect(chip.getAttribute('title')).toBe('31 % target.ofGROSS');
    expect(text(card.querySelector('.group-note'))).toBe('target.missed');
  });

  it('positions: "only warnings" shows nothing while met, "always" shows green, a miss shows red with the message', async () => {
    const el = await render(detail(targets), calculation({ status: 'MET', percent: 48 }));
    const miete = row(el, 'Miete');
    expect(text(miete.querySelector('.target-chip'))).toBe('24 %');
    expect(miete.querySelector('.target-chip')!.classList).toContain('bad');
    expect(text(miete.querySelector('.target-note'))).toBe('target.missed');
    const strom = row(el, 'Strom');
    expect(strom.querySelector('.target-chip')!.classList).toContain('ok');
    expect(strom.querySelector('.target-note')).toBeNull();
    const abo = row(el, 'Abo');
    expect(abo.querySelector('.target-chip')).toBeNull();
    expect(abo.querySelector('.target-note')).toBeNull();
  });

  it('the Sparen card keeps its look: the pill only shows the share, the message sits under the heading', async () => {
    let el = await render(detail(targets), calculation({ status: 'MET', percent: 48 }));
    let chip = el.querySelector('#sav-h .chip')!;
    expect(text(chip)).toBe('48 %');
    expect(chip.classList).toContain('ok');
    expect(el.querySelector('.low-note')).toBeNull();

    TestBed.resetTestingModule();
    el = await render(detail(targets), calculation({ status: 'MISSED', percent: 18 }, 18));
    chip = el.querySelector('#sav-h .chip')!;
    expect(text(chip)).toBe('18 %');
    expect(chip.classList).toContain('bad');
    expect(text(el.querySelector('.low-note'))).toBe('target.savingsMissed');
  });

  it('without a savings target the share is shown, neither green nor red', async () => {
    const el = await render(detail(targets.filter((t) => t !== savingsTarget)), calculation(null));
    const chip = el.querySelector('#sav-h .chip')!;
    expect(text(chip)).toBe('48 %');
    expect(chip.classList).not.toContain('ok');
    expect(chip.classList).not.toContain('bad');
  });

  it('with the Sparen group hidden the long pill moves to the overview, with a way to change the target', async () => {
    const el = await render(detail(targets, true), calculation({ status: 'MISSED', percent: 18 }, 18));
    expect(el.querySelector('#sav-h')).toBeNull();
    const summary = el.querySelector('section[aria-labelledby="sum-h"]')!;
    expect(text(summary.querySelector('.chip.bad'))).toBe('18 %: target.savingsMissed');
    expect(text(summary.querySelector('button.link'))).toBe('target.editSavings');
  });
});
