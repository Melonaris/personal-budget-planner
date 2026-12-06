import { TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { afterEach, describe, expect, it } from 'vitest';
import { NoteHint } from './note-hint';

describe('NoteHint', () => {
  afterEach(() => TestBed.resetTestingModule());

  function render(note: string | null) {
    TestBed.configureTestingModule({ providers: [provideTranslateService({ lang: 'de', fallbackLang: 'de' })] });
    const fixture = TestBed.createComponent(NoteHint);
    fixture.componentRef.setInput('note', note);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the note as a tooltip', () => {
    expect(render('Für die Ferien').querySelector('.hint')?.getAttribute('title')).toBe('Für die Ferien');
  });

  it('renders nothing without a note', () => {
    expect(render(null).querySelector('.hint')).toBeNull();
    TestBed.resetTestingModule();
    expect(render('').querySelector('.hint')).toBeNull();
  });
});
