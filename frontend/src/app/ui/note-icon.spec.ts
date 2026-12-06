import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { beforeEach, describe, expect, it } from 'vitest';
import { NoteIcon } from './note-icon';

@Component({ imports: [NoteIcon], template: `<p id="other">x</p><app-note-icon [note]="note()" />` })
class Host { note = signal<string | null>('Jährlich im Januar fällig'); }

describe('NoteIcon', () => {
  let fixture: ReturnType<typeof TestBed.createComponent<Host>>;
  const el = () => fixture.nativeElement as HTMLElement;
  const button = () => el().querySelector<HTMLButtonElement>('button');
  const box = () => el().querySelector('[role=tooltip]');
  const shown = () => el().querySelector('app-note-icon')!.classList.contains('shown');

  beforeEach(async () => {
    TestBed.configureTestingModule({ providers: [provideTranslateService({ lang: 'de', fallbackLang: 'de' })] });
    fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
  });

  it('shows a labelled button and the note text', () => {
    expect(button()?.getAttribute('aria-label')).toBe('item.noteIcon');
    expect(box()?.textContent).toBe('Jährlich im Januar fällig');
    expect(button()?.getAttribute('aria-describedby')).toBe(box()?.id);
  });

  it('draws nothing without a note', () => {
    for (const n of [null, '', '   ']) {
      fixture.componentInstance.note.set(n);
      fixture.detectChanges();
      expect(button()).toBeNull();
      expect(box()).toBeNull();
    }
  });

  it('opens and closes by tapping', () => {
    button()!.click();
    fixture.detectChanges();
    expect(shown()).toBe(true);
    expect(button()?.getAttribute('aria-expanded')).toBe('true');
    button()!.click();
    fixture.detectChanges();
    expect(shown()).toBe(false);
  });

  it('closes with Escape, on leaving the button and on a tap elsewhere', () => {
    const host = el().querySelector('app-note-icon')!;
    const reopen = () => { button()!.click(); fixture.detectChanges(); expect(shown()).toBe(true); };
    reopen();
    host.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(shown()).toBe(false);
    reopen();
    button()!.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    fixture.detectChanges();
    expect(shown()).toBe(false);
    reopen();
    el().querySelector<HTMLElement>('#other')!.click();
    fixture.detectChanges();
    expect(shown()).toBe(false);
  });
});
