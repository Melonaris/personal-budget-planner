import { TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { beforeEach, describe, expect, it } from 'vitest';
import { PositionState } from '../../core/savings';
import { PositionDialog } from './position-dialog';

const state: PositionState = {
  name: 'Reise', rule: 'FIXED', amount: 100, timesPerYear: 12, sharePercent: 0, limitKind: 'NONE', limitValue: 0,
  startBalance: null, emergencyFund: false, accountId: null, roundingSink: false, note: 'alt', essential: false,
};

describe('PositionDialog note', () => {
  beforeEach(() => {
    HTMLDialogElement.prototype.showModal ??= function () { /* jsdom has no modal dialogs */ };
    TestBed.configureTestingModule({ providers: [provideTranslateService({ lang: 'de', fallbackLang: 'de' })] });
  });

  async function open(initial: PositionState | null) {
    const fixture = TestBed.createComponent(PositionDialog);
    fixture.componentRef.setInput('initial', initial);
    fixture.detectChanges();
    await Promise.resolve();
    fixture.detectChanges();
    const saved: PositionState[] = [];
    fixture.componentInstance.done.subscribe((s) => saved.push(s));
    return { fixture, saved, el: fixture.nativeElement as HTMLElement };
  }

  function noteInput(el: HTMLElement): HTMLInputElement {
    return el.querySelector<HTMLInputElement>('input[maxlength="500"]')!;
  }

  it('loads the note and saves an edited one trimmed', async () => {
    const { fixture, saved, el } = await open(state);
    expect(noteInput(el).value).toBe('alt');
    noteInput(el).value = '  neu  ';
    noteInput(el).dispatchEvent(new Event('input'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(saved[0].note).toBe('neu');
  });

  it('saves an empty note as null', async () => {
    const { saved, el } = await open(state);
    noteInput(el).value = '   ';
    noteInput(el).dispatchEvent(new Event('input'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    expect(saved[0].note).toBeNull();
  });

  it('hides the start balance field when locked', async () => {
    const { fixture, el } = await open({ ...state, startBalance: 300 });
    const numbers = () => el.querySelectorAll('input[type="number"][step="any"]').length;
    const before = numbers();
    fixture.componentRef.setInput('startBalanceLocked', true);
    fixture.detectChanges();
    expect(numbers()).toBe(before - 1);
    expect(el.querySelector('select')).not.toBeNull();
  });

  it('saves the notwendig switch', async () => {
    const { fixture, saved, el } = await open({ ...state, rule: 'PRIMARY', essential: true });
    const box = el.querySelector<HTMLInputElement>('label.switch:last-of-type input[type="checkbox"]')!;
    expect(box.checked).toBe(true);
    box.checked = false;
    box.dispatchEvent(new Event('change'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(saved[0].essential).toBe(false);
  });

  it('offers the notwendig switch only for a Fixbetrag and does not save it otherwise', async () => {
    const { fixture, saved, el } = await open({ ...state, rule: 'FIXED', essential: true });
    expect(el.querySelectorAll('label.switch input[type="checkbox"]').length).toBe(1); // only "begrenzen"
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(saved[0].essential).toBe(false);
  });
});
