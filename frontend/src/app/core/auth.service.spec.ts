import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AuthService } from './auth.service';
import { unauthorizedInterceptor } from './unauthorized.interceptor';

describe('login', () => {
  const navigate = vi.fn(async () => true);
  let auth: AuthService;
  let http: HttpTestingController;

  beforeEach(() => {
    navigate.mockClear();
    document.cookie = 'XSRF-TOKEN=test';
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([unauthorizedInterceptor])),
        provideHttpClientTesting(),
        { provide: Router, useValue: { navigate } },
      ],
    });
    auth = TestBed.inject(AuthService);
    http = TestBed.inject(HttpTestingController);
  });

  async function answer(status: number): Promise<string> {
    const result = auth.login('a-test-password');
    await Promise.resolve();
    const request = http.expectOne('/api/auth/login');
    expect(request.request.body).toEqual({ password: 'a-test-password' });
    request.flush(null, { status, statusText: 'x' });
    return result;
  }

  it('sends only the password and is logged in on success', async () => {
    expect(await answer(204)).toBe('ok');
    expect(auth.loggedIn()).toBe(true);
  });

  it('tells a wrong password, too many attempts and other failures apart', async () => {
    expect(await answer(401)).toBe('wrong');
    expect(await answer(429)).toBe('limited');
    expect(await answer(500)).toBe('error');
    expect(auth.loggedIn()).toBe(false);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('asks for the session once', async () => {
    const first = auth.check();
    http.expectOne('/api/auth/session').flush(null, { status: 204, statusText: 'x' });
    expect(await first).toBe(true);
    expect(await auth.check()).toBe(true);
    http.expectNone('/api/auth/session');
  });
});
