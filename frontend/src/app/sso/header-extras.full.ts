import { Component, Type, inject } from '@angular/core';
import { AuthService } from '../core/auth.service';
import { DEV_LOGIN } from './dev-login.token';

/**
 * FULL BUILD ONLY (angular.json "full" puts this file in place of header-extras.ts). Leaves full mode: a plain form
 * post (ngNoForm, or Angular would cancel it) to the SSO service through nginx. It answers 303 back to this page, which
 * then loads as normal, and nginx serves the normal build. With the dev login on, the dev login answers the same way.
 */
@Component({
  selector: 'app-leave-full',
  template: `
    <form ngNoForm method="post" [action]="action()">
      <button class="secondary" type="submit">Vollzugriff beenden</button>
    </form>
  `,
  styles: `
    :host, form { display: contents; }
    button { background: transparent; color: #fff; border-color: rgba(255, 255, 255, .7); }
    button:hover:not(:disabled) { background: rgba(255, 255, 255, .15); }
  `,
})
class LeaveFull {
  private readonly auth = inject(AuthService);
  private readonly devLogin = inject(DEV_LOGIN);

  protected action(): string {
    return this.auth.devLoginActive() && this.devLogin ? this.devLogin.formAction('leave-full') : '/_sso/leave-full';
  }
}

export const HEADER_EXTRAS: Type<unknown> | null = LeaveFull;
