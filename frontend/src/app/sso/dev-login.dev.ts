import { HttpClient, HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Injectable, Provider, inject } from '@angular/core';
import { CanActivateFn, Router, Routes } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { AuthService } from '../core/auth.service';
import { NO_SESSION_END } from '../core/unauthorized.interceptor';
import { DEV_LOGIN, DevLogin } from './dev-login.token';

// DEV BUILD ONLY ("development" and "local" put this file in place of dev-login.ts): the login page for a backend
// built with -Pdev and run with app.sso.enabled=false (passwords demo-normal and demo-full). Never part of a release.

@Injectable()
class HttpDevLogin implements DevLogin {
  private readonly http = inject(HttpClient);
  private readonly context = new HttpContext().set(NO_SESSION_END, true);

  async enabled(): Promise<boolean> {
    try {
      await firstValueFrom(this.http.get('/api/dev/login-enabled', { context: this.context }));
      return true;
    } catch {
      return false;
    }
  }

  async login(password: string): Promise<boolean> {
    try {
      await firstValueFrom(this.http.post('/api/dev/login', { password }, { context: this.context }));
      return true;
    } catch (e) {
      if (e instanceof HttpErrorResponse && e.status === 401) return false;
      throw e;
    }
  }

  async logout(): Promise<void> {
    await firstValueFrom(this.http.post('/api/dev/logout', null, { context: this.context }));
  }

  formAction(name: string): string {
    return `/api/dev/${name}`;
  }
}

/** The login page itself: nothing to do there with a session. */
const guestGuard: CanActivateFn = async () => !(await inject(AuthService).check()) || inject(Router).parseUrl('/');

export const DEV_ROUTES: Routes = [
  {
    path: 'login',
    canActivate: [guestGuard],
    loadComponent: () => import('./dev-login-page').then((m) => m.DevLoginPage),
  },
];

export const DEV_PROVIDERS: Provider[] = [{ provide: DEV_LOGIN, useClass: HttpDevLogin }];
