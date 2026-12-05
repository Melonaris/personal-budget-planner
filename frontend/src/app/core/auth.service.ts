import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiService } from './api.service';

export type LoginResult = 'ok' | 'wrong' | 'limited' | 'error';

/** Login state. The session token lives in an HttpOnly cookie that JavaScript cannot read. */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly api = inject(ApiService);
  private readonly router = inject(Router);

  readonly loggedIn = signal(false);
  private checked = false;

  /** Asks the server once whether the session cookie is still valid. */
  async check(): Promise<boolean> {
    if (!this.checked) {
      try {
        await firstValueFrom(this.api.session());
        this.loggedIn.set(true);
      } catch {
        this.loggedIn.set(false);
      }
      this.checked = true;
    }
    return this.loggedIn();
  }

  async login(password: string): Promise<LoginResult> {
    await this.ensureCsrfCookie();
    try {
      await firstValueFrom(this.api.login(password));
    } catch (e) {
      const status = e instanceof HttpErrorResponse ? e.status : 0;
      return status === 401 ? 'wrong' : status === 429 ? 'limited' : 'error';
    }
    this.started();
    return 'ok';
  }

  /** Demo mode only: log in as a demo user without credentials (empty budget or with demo data). */
  async demoLogin(empty: boolean): Promise<void> {
    await this.ensureCsrfCookie();
    await firstValueFrom(this.api.demoLogin(empty));
    this.started();
  }

  private started(): void {
    this.loggedIn.set(true);
    this.checked = true;
  }

  /** The server hands out the CSRF cookie on any response. Make sure we have it before the first POST. */
  private async ensureCsrfCookie(): Promise<void> {
    if (!document.cookie.includes('XSRF-TOKEN=')) {
      try {
        await firstValueFrom(this.api.session());
      } catch {
        // 401 is expected here; we only need the cookie
      }
    }
  }

  async logout(): Promise<void> {
    try {
      await firstValueFrom(this.api.logout());
    } finally {
      this.expire();
    }
  }

  /** Called when the server answers 401: the session ended. */
  expire(): void {
    this.loggedIn.set(false);
    this.checked = true;
    void this.router.navigate(['/login']);
  }
}

export const authGuard: CanActivateFn = async () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  return (await auth.check()) ? true : router.parseUrl('/login');
};
