import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Modal } from './modal';

describe('Modal', () => {
  const close = vi.fn();
  beforeEach(() => {
    close.mockClear();
    HTMLDialogElement.prototype.showModal = function () { /* jsdom has no modal dialogs */ };
    HTMLDialogElement.prototype.close = close;
    TestBed.configureTestingModule({
      providers: [provideRouter([{ path: '**', children: [] }]), provideTranslateService({ lang: 'de', fallbackLang: 'de' })],
    });
    const fixture = TestBed.createComponent(Modal);
    fixture.componentRef.setInput('title', 'Titel');
    fixture.detectChanges();
  });

  it('closes when a link leads to another page', async () => {
    await TestBed.inject(Router).navigateByUrl('/kredite');
    expect(close).toHaveBeenCalled();
  });

  it('stays open when only the URL follows the column in use', async () => {
    await TestBed.inject(Router).navigateByUrl('/budget', { replaceUrl: true });
    expect(close).not.toHaveBeenCalled();
  });
});
