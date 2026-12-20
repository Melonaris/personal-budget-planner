import { HttpClient, HttpContext, HttpErrorResponse } from '@angular/common/http';
import { DOCUMENT, Injectable, InjectionToken, inject, signal } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { DEV_LOGIN } from '../sso/dev-login.token';
import { NO_SESSION_END } from './unauthorized.interceptor';

/** Navigation, separate so the tests can watch it. */
export interface Page {
  reload(): void;
  assign(url: string): void;
}

export const PAGE = new InjectionToken<Page>('PAGE', {
  providedIn: 'root',
  factory: () => ({ reload: () => window.location.reload(), assign: (url) => window.location.assign(url) }),
});

/** Reloads within RELOAD_WINDOW_MS, counted in sessionStorage so they survive the reload. */
export const RELOAD_KEY = 'budget_sso_reloads';
export const MAX_RELOADS = 3;
export const RELOAD_WINDOW_MS = 30_000;

/**
 * Logged in means a session at the SSO service (single sign-on). nginx sends anyone without one to the SSO service's
 * login before the page loads, so the app itself only has to notice when it ends: a 401 from the API, or on coming
 * back to the tab. Then it reloads, and nginx takes over.
 *
 * In the dev build with the backend's SSO off, the dev login (DEV_LOGIN, /login) does the SSO service's part.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly devLogin = inject(DEV_LOGIN);
  private readonly page = inject(PAGE);
  private readonly document = inject(DOCUMENT);

  readonly loggedIn = signal(false);
  /** The dev build's own login is on: a session ends at /login, not at the SSO service. */
  readonly devLoginActive = signal(false);
  /** Reloading did not help (the loop guard stopped it): the app shows a message instead of reloading forever. */
  readonly ssoBroken = signal(false);

  private checked: Promise<boolean> | undefined;
  private watching = false;

  /** Asks the server whether this browser is logged in. Runs once; the guard waits for it. */
  check(): Promise<boolean> {
    this.checked ??= this.firstCheck();
    return this.checked;
  }

  private async firstCheck(): Promise<boolean> {
    const status = await this.sessionStatus();
    this.devLoginActive.set(this.devLogin ? await this.devLogin.enabled() : false);
    this.loggedIn.set(status === 'ok');
    if (this.loggedIn()) {
      // the reload count is not cleared here: a page that loads fine and then reloads (a mode that never fits) must
      // still be stopped; it runs out after RELOAD_WINDOW_MS
      this.watchVisibility();
    } else if (!this.devLoginActive()) {
      this.guardedReload();
    }
    return this.loggedIn();
  }

  /** The dev login page logged in: no need to ask the server again. */
  started(): void {
    this.loggedIn.set(true);
    this.checked = Promise.resolve(true);
    this.watchVisibility();
  }

  /** Dev login only; behind the SSO service, Abmelden is a plain form post to /_sso/logout. */
  async devLogout(): Promise<void> {
    try {
      await this.devLogin?.logout();
    } finally {
      this.page.assign('/login');
    }
  }

  /** The session ended (401): load the page anew, so nginx (or the dev login) asks for the password. */
  sessionEnded(): void {
    if (this.devLoginActive()) {
      this.page.assign('/login');
    } else {
      this.guardedReload();
    }
  }

  /**
   * Reloads, unless that already happened MAX_RELOADS times within RELOAD_WINDOW_MS: then nginx lets the page through
   * but the backend refuses the token (wrong audience, a key rotated too early), and reloading would never end.
   */
  guardedReload(): void {
    const now = Date.now();
    let state = this.readReloads();
    if (!state || now - state.first > RELOAD_WINDOW_MS) {
      state = { first: now, count: 0 };
    }
    if (state.count >= MAX_RELOADS) {
      this.ssoBroken.set(true);
      return;
    }
    state.count++;
    try {
      sessionStorage.setItem(RELOAD_KEY, JSON.stringify(state));
    } catch {
      // no storage: reload anyway
    }
    this.page.reload();
  }

  /** Back on the tab: still logged in? Only a 401 counts; a network error is not a logout. */
  private watchVisibility(): void {
    if (this.watching) return;
    this.watching = true;
    this.document.addEventListener('visibilitychange', () => {
      if (this.document.visibilityState === 'visible' && this.loggedIn()) {
        void this.sessionStatus().then((status) => {
          if (status === 'ended') this.sessionEnded();
        });
      }
    });
  }

  private async sessionStatus(): Promise<'ok' | 'ended' | 'error'> {
    try {
      await firstValueFrom(this.http.get('/api/auth/session', { context: new HttpContext().set(NO_SESSION_END, true) }));
      return 'ok';
    } catch (e) {
      return e instanceof HttpErrorResponse && e.status === 401 ? 'ended' : 'error';
    }
  }

  private readReloads(): { first: number; count: number } | null {
    try {
      const value = JSON.parse(sessionStorage.getItem(RELOAD_KEY) ?? 'null');
      return value && typeof value.first === 'number' && typeof value.count === 'number' ? value : null;
    } catch {
      return null;
    }
  }
}

/**
 * Pages need a login. Without one the page is already reloading towards the SSO service (AuthService.check), so there
 * is nothing to show; only the dev login has a page of its own.
 */
export const authGuard: CanActivateFn = async () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  if (await auth.check()) return true;
  return auth.devLoginActive() ? router.parseUrl('/login') : false;
};
