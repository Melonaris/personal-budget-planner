import { TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { of } from 'rxjs';
import { beforeEach, describe, expect, it } from 'vitest';
import { ApiService } from '../../core/api.service';
import { Item, ItemBody, ShareTargetBody } from '../../core/models';
import { ItemDialog } from './item-dialog';
import { TargetDialog, TargetSubject } from './target-dialog';

beforeEach(() => {
  HTMLDialogElement.prototype.showModal ??= function () { /* jsdom has no modal dialogs */ };
});

async function openTarget(subject: TargetSubject, initial: ShareTargetBody | null = null) {
  TestBed.configureTestingModule({ providers: [provideTranslateService({ lang: 'de', fallbackLang: 'de' })] });
  const fixture = TestBed.createComponent(TargetDialog);
  fixture.componentRef.setInput('subject', subject);
  fixture.componentRef.setInput('initial', initial);
  const done: (ShareTargetBody | null)[] = [];
  fixture.componentInstance.done.subscribe((t) => done.push(t));
  fixture.detectChanges();
  await fixture.whenStable();
  fixture.detectChanges();
  const el = fixture.nativeElement as HTMLElement;
  const percent = el.querySelector<HTMLInputElement>('input[type="number"]')!;
  const type = (value: string) => {
    percent.value = value;
    percent.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };
  const save = el.querySelector<HTMLButtonElement>('button[type="submit"]')!;
  const submit = () => {
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
  };
  return { el, percent, type, save, submit, done, fixture };
}

describe('TargetDialog', () => {
  it('a new savings target starts at least 20 % of net after taxes, pill always', async () => {
    const d = await openTarget('SAVINGS');
    expect(d.percent.value).toBe('20');
    d.submit();
    expect(d.done).toEqual([{ percent: 20, base: 'NET_AFTER_TAX', mode: 'AT_LEAST', pill: 'ALWAYS' }]);
  });

  it('a new group target starts empty with "only warnings"', async () => {
    const d = await openTarget('GROUP');
    expect(d.percent.value).toBe('');
    expect(d.save.disabled).toBe(true);
    d.type('25');
    d.submit();
    expect(d.done).toEqual([{ percent: 25, base: 'NET_AFTER_TAX', mode: 'AT_MOST', pill: 'WARNINGS' }]);
  });

  it('takes whole percentages only', async () => {
    const d = await openTarget('ITEM');
    d.type('12.5');
    expect(d.save.disabled).toBe(true);
    expect(d.el.querySelector('.field-error')?.textContent).toContain('target.wholePercent');
    d.submit();
    expect(d.done).toEqual([]);
  });

  it('an existing target can be removed', async () => {
    const d = await openTarget('GROUP', { percent: 30, base: 'GROSS', mode: 'AT_MOST', pill: 'ALWAYS' });
    expect(d.percent.value).toBe('30');
    Array.from(d.el.querySelectorAll<HTMLButtonElement>('button.danger'))[0].click();
    expect(d.done).toEqual([null]);
  });
});

describe('ItemDialog target share', () => {
  const rent: Item = {
    id: 7, groupId: 2, name: 'Miete', amount: 1400, timesPerYear: 12, kind: 'FIXED', sharedBy: 1, active: true,
    essential: true, note: null, sortOrder: 0, accountId: null, savingsSlot: null, free: false, formula: null,
  };

  async function open(savings: boolean, target: ShareTargetBody | null) {
    const calls: { kind: string; id: number; body: ShareTargetBody | null }[] = [];
    TestBed.configureTestingModule({
      providers: [
        provideTranslateService({ lang: 'de', fallbackLang: 'de' }),
        {
          provide: ApiService,
          useValue: {
            accounts: () => of([]),
            updateItem: (_id: number, _body: ItemBody) => of(rent),
            saveShareTarget: (kind: string, id: number, body: ShareTargetBody | null) => {
              calls.push({ kind, id, body });
              return of(null);
            },
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(ItemDialog);
    fixture.componentRef.setInput('item', rent);
    fixture.componentRef.setInput('groupId', 2);
    fixture.componentRef.setInput('savings', savings);
    fixture.componentRef.setInput('target', target);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement, calls };
  }

  it('shows the target and saves a changed one with the position', async () => {
    const { fixture, el, calls } = await open(false, { percent: 30, base: 'GROSS', mode: 'AT_MOST', pill: 'WARNINGS' });
    expect(el.querySelector('.target-text')?.textContent).toContain('target.ruleAT_MOST');
    el.querySelector<HTMLButtonElement>('.target-row button')!.click();
    fixture.detectChanges();
    const inner = el.querySelector('app-target-dialog')!;
    const percent = inner.querySelector<HTMLInputElement>('input[type="number"]')!;
    percent.value = '25';
    percent.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    inner.querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(el.querySelector('app-target-dialog')).toBeNull();

    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await fixture.whenStable();
    expect(calls).toEqual([{ kind: 'items', id: 7, body: { percent: 25, base: 'GROSS', mode: 'AT_MOST', pill: 'WARNINGS' } }]);
  });

  it('leaves an unchanged target alone', async () => {
    const { fixture, el, calls } = await open(false, null);
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await fixture.whenStable();
    expect(calls).toEqual([]);
  });

  it('positions inside Sparen have no target share', async () => {
    const { el } = await open(true, null);
    expect(el.querySelector('.target-row')).toBeNull();
  });
});
