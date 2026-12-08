import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it } from 'vitest';
import { ApiService } from '../../core/api.service';
import { Item, ItemBody } from '../../core/models';
import { FormulaVariable } from '../../core/formula-suggest';
import { ItemDialog } from './item-dialog';

const rent: Item = {
  id: 7, groupId: 2, name: 'Miete', amount: 120, timesPerYear: 1, kind: 'FIXED', sharedBy: 1, active: true,
  essential: false, note: null, sortOrder: 0, accountId: null, savingsSlot: null, free: false, formula: null,
};

describe('ItemDialog formulas', () => {
  let sent: { id: number | null; body: ItemBody }[];
  let refuse: HttpErrorResponse | null;

  beforeEach(() => {
    HTMLDialogElement.prototype.showModal ??= function () { /* jsdom has no modal dialogs */ };
    sent = [];
    refuse = null;
    const answer = (id: number | null, body: ItemBody) => {
      sent.push({ id, body });
      return refuse ? throwError(() => refuse) : of(rent);
    };
    TestBed.configureTestingModule({
      providers: [
        provideTranslateService({ lang: 'de', fallbackLang: 'de' }),
        {
          provide: ApiService,
          useValue: {
            accounts: () => of([]),
            addItem: (_group: number, body: ItemBody) => answer(null, body),
            updateItem: (id: number, body: ItemBody) => answer(id, body),
          },
        },
      ],
    });
  });

  const variables: FormulaVariable[] = [
    { variable: 'wohnen', type: 'GROUP', label: 'Wohnen', id: 2, groupId: 2, value: 1500 },
    { variable: 'miete', type: 'ITEM', label: 'Miete', id: 7, groupId: 2, value: 10 },
    { variable: 'abos', type: 'GROUP', label: 'Abos', id: 3, groupId: 3, value: 40 },
    { variable: 'handy_abo', type: 'ITEM', label: 'Handy Abo', id: 8, groupId: 3, value: 25 },
    { variable: 'netto', type: 'INCOME', label: 'item.variable.netto', id: null, groupId: null, value: 7000 },
  ];

  async function open(item: Item | null, savings = false) {
    const fixture = TestBed.createComponent(ItemDialog);
    fixture.componentRef.setInput('item', item);
    fixture.componentRef.setInput('groupId', 2);
    fixture.componentRef.setInput('savings', savings);
    fixture.componentRef.setInput('variables', variables);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const amount = () => el.querySelector<HTMLInputElement>('#item-amount')!;
    const type = (text: string) => {
      amount().value = text;
      amount().dispatchEvent(new Event('input'));
      fixture.detectChanges();
    };
    const mode = (label: 'item.modeAmount' | 'item.modeFormula') => {
      Array.from(el.querySelectorAll<HTMLButtonElement>('[role="radio"]'))
        .find((b) => b.textContent!.trim() === label)!.click();
      fixture.detectChanges();
    };
    const selects = () => Array.from(el.querySelectorAll<HTMLSelectElement>('select'));
    const submit = async () => {
      el.querySelector('form')!.dispatchEvent(new Event('submit'));
      await fixture.whenStable();
      fixture.detectChanges();
    };
    return { fixture, el, amount, type, mode, selects, submit };
  }

  it('shows "=" in front of a formula, and switching back keeps each text', async () => {
    const { el, amount, type, mode } = await open(rent);
    expect(el.querySelector('.equals')).toBeNull();
    expect(amount().value).toBe('120');

    mode('item.modeFormula');
    expect(el.querySelector('.equals')!.textContent).toBe('=');
    expect(amount().value).toBe('');
    type('200 - abos');

    mode('item.modeAmount');
    expect(amount().value).toBe('120');
    mode('item.modeFormula');
    expect(amount().value).toBe('200 - abos');
  });

  it('suggests variables for the word at the cursor and puts the chosen one in', async () => {
    const { el, amount, type, mode, fixture } = await open(rent);
    mode('item.modeFormula');
    const options = () => Array.from(el.querySelectorAll<HTMLElement>('[role="option"] .var')).map((o) => o.textContent);
    const key = (k: string, extra: KeyboardEventInit = {}) => {
      amount().dispatchEvent(new KeyboardEvent('keydown', { key: k, bubbles: true, cancelable: true, ...extra }));
      fixture.detectChanges();
    };

    type('200 - ab');
    // the position itself (miete) and its own group (wohnen) are left out
    expect(options()).toEqual(['abos', 'handy_abo']);
    expect(amount().getAttribute('aria-expanded')).toBe('true');

    key('ArrowDown');
    expect(el.querySelector('[role="option"][aria-selected="true"] .var')!.textContent).toBe('handy_abo');
    key('Enter');
    expect(amount().value).toBe('200 - handy_abo');
    expect(options()).toEqual([]);

    type('200 - mie');
    expect(options()).toEqual([]);

    // Ctrl+Space shows everything that can be used
    type('200 - ');
    key(' ', { ctrlKey: true });
    expect(options()).toEqual(['abos', 'handy_abo', 'netto']);
    key('Escape');
    // more than eight: all of them
    fixture.componentRef.setInput('variables', [...variables,
      ...Array.from({ length: 10 }, (_, n) => ({ ...variables[3], variable: 'extra_' + n, id: 100 + n }))]);
    key(' ', { ctrlKey: true });
    expect(options().length).toBe(13);
    key('Escape');
    expect(options()).toEqual([]);
  });

  it('puts "Aufgeteilt auf" next to the kind and Zahlung next to Konto, without the help line of Geteilter Betrag', async () => {
    const { el, selects, fixture } = await open(rent);
    const kind = selects()[0];
    kind.value = 'SHARED';
    kind.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    const rows = Array.from(el.querySelectorAll('.form-grid'));
    const shared = rows.find((r) => r.textContent!.includes('item.sharedBy'))!;
    expect(shared.textContent!.indexOf('item.kind')).toBeLessThan(shared.textContent!.indexOf('item.sharedBy'));
    const account = rows.find((r) => r.textContent!.includes('item.account'))!;
    expect(account.textContent!.indexOf('item.interval')).toBeLessThan(account.textContent!.indexOf('item.account'));
    expect(el.textContent).not.toContain('kindHelp.SHARED');
    kind.value = 'FIXED';
    kind.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(el.textContent).not.toContain('kindHelp.FIXED');
    kind.value = 'PER_WEEK';
    kind.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(el.textContent).toContain('kindHelp.PER_WEEK');
  });

  it('puts Zahlung and Konto on one line', async () => {
    const { el } = await open(rent);
    const row = Array.from(el.querySelectorAll('.form-grid')).find((r) => r.textContent!.includes('item.account'))!;
    expect(row.querySelectorAll('select').length).toBe(2);
    // the slider and the field use the same columns as the row below
    expect(el.querySelector('.amount-row')!.classList.contains('form-grid')).toBe(true);
  });

  it('locks a formula to monthly and offers only Fester and Geteilter Betrag', async () => {
    const { el, mode, selects } = await open(rent);
    const [kind, interval] = selects();
    expect(interval.value).toBe('YEARLY');
    expect(interval.disabled).toBe(false);

    mode('item.modeFormula');
    expect(interval.value).toBe('MONTHLY');
    expect(interval.disabled).toBe(true);
    expect(Array.from(kind.options).map((o) => o.value)).toEqual(['FIXED', 'SHARED']);
    // "always monthly" is the tooltip of the locked field, not a line of its own
    expect(interval.getAttribute('title')).toBe('item.formulaMonthly');
    expect(el.textContent).not.toContain('item.formulaMonthly');
    expect(el.textContent).not.toContain('kindHelp.FIXED');

    // back to a number: the payment can be changed again, and stays monthly until then
    mode('item.modeAmount');
    expect(interval.disabled).toBe(false);
    expect(interval.value).toBe('MONTHLY');
    expect(interval.getAttribute('title')).toBeNull();
    expect(kind.options.length).toBe(4);
  });

  it('sends a formula as formula, monthly, with amount 0', async () => {
    const { type, mode, submit } = await open(rent);
    mode('item.modeFormula');
    type(' = 200 - abos ');
    await submit();
    expect(sent[0]).toEqual({ id: 7, body: expect.objectContaining({ formula: '200 - abos', amount: 0, timesPerYear: 12 }) });
  });

  it('sends a number as amount with an empty formula', async () => {
    const { type, submit } = await open(null);
    type('12,50');
    await submit();
    expect(sent[0].body).toEqual(expect.objectContaining({ amount: 12.5, formula: '' }));
  });

  it('shows the stored formula in the field, and all of it in the hover box', async () => {
    const { el, amount, selects, type } = await open({ ...rent, timesPerYear: 12, formula: 'netto / 10' });
    const tip = () => Array.from(el.querySelectorAll('.formula-tip .part')).map((d) => d.textContent);
    expect(amount().value).toBe('netto / 10');
    expect(amount().getAttribute('title')).toBeNull();
    expect(tip()).toEqual(['= netto / 10']);
    type('netto / 10 - miete + abos * 2');
    expect(tip()).toEqual(['= netto / 10', '- miete', '+ abos * 2']);
    // while suggestions are open, they take the box's place
    type('netto / 10 - ab');
    expect(el.querySelector('.formula-tip')).toBeNull();
    expect(el.querySelector('[role="radio"][aria-checked="true"]')!.textContent!.trim()).toBe('item.modeFormula');
    expect(selects()[1].disabled).toBe(true);
  });

  it('takes no formula in Sparen and only numbers as an amount', async () => {
    const { el, type } = await open(null, true);
    expect(el.querySelector('app-segmented')).toBeNull();
    type('abos');
    expect(el.querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(true);
  });

  it('shows the message of a refused formula with its values', async () => {
    refuse = new HttpErrorResponse({
      status: 400, error: { detail: 'FORMULA_CIRCLE', params: { chain: 'handy → abos → handy' } },
    });
    const { el, type, mode, submit } = await open(rent);
    mode('item.modeFormula');
    type('abos * 0.1');
    await submit();
    expect(el.querySelector('[role="alert"]')!.textContent).toContain('error.FORMULA_CIRCLE');
  });
});
