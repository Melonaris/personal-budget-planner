import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { AuthService } from '../core/auth.service';
import { DEV_LOGIN, DevLogin } from './dev-login.token';
import { HEADER_EXTRAS } from './header-extras.full';
import { HEADER_EXTRAS as NORMAL } from './header-extras';

describe('the header of the full build', () => {
  function render(devLoginActive: boolean): HTMLFormElement {
    const devLogin: DevLogin = {
      enabled: async () => devLoginActive, login: async () => true, logout: async () => undefined,
      formAction: (name) => `/api/dev/${name}`,
    };
    TestBed.configureTestingModule({ providers: [{ provide: DEV_LOGIN, useValue: devLogin }] });
    TestBed.inject(AuthService).devLoginActive.set(devLoginActive);
    const fixture = TestBed.createComponent(HEADER_EXTRAS!);
    fixture.detectChanges();
    return fixture.nativeElement.querySelector('form');
  }

  it('leaves full mode with a plain form post to the SSO service', () => {
    const form = render(false);
    expect(form.getAttribute('method')).toBe('post');
    expect(form.getAttribute('action')).toBe('/_sso/leave-full');
    expect(form.textContent).toContain('Vollzugriff beenden');
  });

  it('posts to the dev login when it is on', () => {
    expect(render(true).getAttribute('action')).toBe('/api/dev/leave-full');
  });

  it('the normal build has nothing there', () => {
    expect(NORMAL).toBeNull();
  });
});
