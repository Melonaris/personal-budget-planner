import { Injectable, inject, signal } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiService } from './api.service';
import { Me } from './models';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly api = inject(ApiService);
  private readonly router = inject(Router);

  readonly me = signal<Me | null>(null);
  private checked = false;

  /** Asks the server once whether the session cookie is still valid. */
  async check(): Promise<boolean> {
    if (!this.checked) {
      try {
        this.me.set(await firstValueFrom(this.api.me()));
      } catch {
        this.me.set(null);
      }
      this.checked = true;
    }
    return this.me() !== null;
  }

  async login(username: string, password: string): Promise<void> {
    await this.ensureCsrfCookie();
    this.me.set(await firstValueFrom(this.api.login(username, password)));
    this.checked = true;
  }

  /** Demo mode only: log in as a demo user without credentials (empty budget or with demo data). */
  async demoLogin(empty: boolean): Promise<void> {
    await this.ensureCsrfCookie();
    this.me.set(await firstValueFrom(this.api.demoLogin(empty)));
    this.checked = true;
  }

  /** The server hands out the CSRF cookie on any response. Make sure we have it before the first POST. */
  private async ensureCsrfCookie(): Promise<void> {
    if (!document.cookie.includes('XSRF-TOKEN=')) {
      try {
        await firstValueFrom(this.api.me());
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
    this.me.set(null);
    this.checked = true;
    void this.router.navigate(['/login']);
  }
}

export const authGuard: CanActivateFn = async () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  return (await auth.check()) ? true : router.parseUrl('/login');
};
