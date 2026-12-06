import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { beforeEach, describe, expect, it } from 'vitest';
import { DatePicker } from './date-picker';

describe('DatePicker in month mode with a range', () => {
  let fixture: ComponentFixture<DatePicker>;

  beforeEach(async () => {
    TestBed.configureTestingModule({ providers: [provideTranslateService({ lang: 'de', fallbackLang: 'de' })] });
    fixture = TestBed.createComponent(DatePicker);
    fixture.componentRef.setInput('label', 'Monat');
    fixture.componentRef.setInput('mode', 'month');
    fixture.componentRef.setInput('value', '2027-05');
    fixture.componentRef.setInput('min', '2026-12');
    fixture.componentRef.setInput('max', '2028-03');
    await settle();
  });

  async function settle(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    await new Promise((resolve) => setTimeout(resolve, 0));
    fixture.detectChanges();
  }

  const el = () => fixture.nativeElement as HTMLElement;
  const cells = () => Array.from(el().querySelectorAll<HTMLButtonElement>('.pop .cell'));
  const disabled = () => cells().map((c) => c.disabled);
  const open = async () => { el().querySelector<HTMLButtonElement>('button.field')!.click(); await settle(); };
  const next = async () => { el().querySelectorAll<HTMLButtonElement>('.pop .arrow')[1].click(); await settle(); };
  const previous = async () => { el().querySelectorAll<HTMLButtonElement>('.pop .arrow')[0].click(); await settle(); };

  it('shows only the month and year of the value', () => {
    expect(el().querySelector('button.field')!.textContent).toContain('05.2027');
  });

  it('a year inside the range can be picked in every month', async () => {
    await open();
    expect(disabled()).toEqual(Array(12).fill(false));
  });

  it('months before min cannot be picked', async () => {
    await open();
    await previous();                                   // 2026: only December is allowed
    expect(disabled()).toEqual([...Array(11).fill(true), false]);
  });

  it('months after max cannot be picked', async () => {
    await open();
    await next();                                       // 2028: up to March
    expect(disabled()).toEqual([...Array(3).fill(false), ...Array(9).fill(true)]);
  });

  it('a month outside the range is not taken when clicked', async () => {
    await open();
    await next();
    cells()[5].click();                                 // June 2028
    await settle();
    expect(fixture.componentInstance.value()).toBe('2027-05');
  });

  it('a month inside the range is taken and closes the popup', async () => {
    await open();
    await next();
    cells()[1].click();                                 // February 2028
    await settle();
    expect(fixture.componentInstance.value()).toBe('2028-02');
    expect(el().querySelector('.pop')).toBeNull();
  });

  it('the years view disables years outside the range', async () => {
    await open();
    el().querySelector<HTMLButtonElement>('.pop .heading')!.click();
    await settle();
    // twelve years from 2022 to 2033: before 2026 (4) and after 2028 (5) are out
    expect(cells().filter((c) => c.disabled)).toHaveLength(9);
  });

  it('offers a button to empty the field unless it is switched off', async () => {
    await open();
    expect(el().querySelector('.pop .clear')).not.toBeNull();
    fixture.componentRef.setInput('clearable', false);
    await settle();
    expect(el().querySelector('.pop .clear')).toBeNull();
  });
});
