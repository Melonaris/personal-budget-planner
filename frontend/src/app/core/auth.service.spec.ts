import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DEV_LOGIN, DevLogin } from '../sso/dev-login.token';
import { AuthService, MAX_RELOADS, PAGE, RELOAD_KEY, RELOAD_WINDOW_MS } from './auth.service';
import { unauthorizedInterceptor } from './unauthorized.interceptor';

describe('the SSO session', () => {
  const page = { reload: vi.fn(), assign: vi.fn() };
  let auth: AuthService;
  let http: HttpTestingController;

  function setUp(devLogin: DevLogin | null = null): void {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([unauthorizedInterceptor])),
        provideHttpClientTesting(),
        { provide: PAGE, useValue: page },
        { provide: DEV_LOGIN, useValue: devLogin },
      ],
    });
    auth = TestBed.inject(AuthService);
    http = TestBed.inject(HttpTestingController);
  }

  beforeEach(() => {
    page.reload.mockClear();
    page.assign.mockClear();
    sessionStorage.clear();
  });

  afterEach(() => vi.useRealTimers());

  async function check(status: number): Promise<boolean> {
    const result = auth.check();
    http.expectOne('/api/auth/session').flush(null, { status, statusText: 'x' });
    return result;
  }

  it('asks for the session once', async () => {
    setUp();
    expect(await check(204)).toBe(true);
    expect(await auth.check()).toBe(true);
    http.expectNone('/api/auth/session');
    expect(page.reload).not.toHaveBeenCalled();
  });

  it('reloads without a session, so nginx sends the browser to the SSO service', async () => {
    setUp();
    expect(await check(401)).toBe(false);
    expect(page.reload).toHaveBeenCalledOnce();
    expect(auth.ssoBroken()).toBe(false);
  });

  it('reloads when another call answers 401', async () => {
    setUp();
    await check(204);
    const call = firstValueFrom(TestBed.inject(HttpClient).get('/api/scenarios')).catch(() => undefined);
    http.expectOne('/api/scenarios').flush(null, { status: 401, statusText: 'x' });
    await call;
    expect(page.reload).toHaveBeenCalledOnce();
  });

  it('stops reloading after a few tries and shows a message instead', () => {
    setUp();
    for (let i = 0; i < MAX_RELOADS + 2; i++) auth.guardedReload();
    expect(page.reload).toHaveBeenCalledTimes(MAX_RELOADS);
    expect(auth.ssoBroken()).toBe(true);
  });

  it('counts reloads only within the time window', () => {
    vi.useFakeTimers();
    setUp();
    for (let i = 0; i < MAX_RELOADS; i++) auth.guardedReload();
    vi.advanceTimersByTime(RELOAD_WINDOW_MS + 1);
    auth.guardedReload();
    expect(page.reload).toHaveBeenCalledTimes(MAX_RELOADS + 1);
    expect(auth.ssoBroken()).toBe(false);
  });

  it('keeps counting reloads of pages that loaded fine, so a loop after the login stops too', async () => {
    setUp();
    for (let i = 0; i < MAX_RELOADS; i++) auth.guardedReload();
    await check(204);
    expect(sessionStorage.getItem(RELOAD_KEY)).not.toBeNull();
    auth.guardedReload();
    expect(page.reload).toHaveBeenCalledTimes(MAX_RELOADS);
    expect(auth.ssoBroken()).toBe(true);
  });

  it('a network error is no logout', async () => {
    setUp();
    expect(await check(0)).toBe(false);
    expect(page.reload).toHaveBeenCalledOnce(); // nothing to show without a session; the reload is guarded
  });

  describe('with the dev login on', () => {
    const devLogin: DevLogin = {
      enabled: async () => true,
      login: async () => true,
      logout: vi.fn(async () => undefined),
      formAction: (name) => `/api/dev/${name}`,
    };

    it('goes to /login instead of reloading', async () => {
      setUp(devLogin);
      expect(await check(401)).toBe(false);
      expect(auth.devLoginActive()).toBe(true);
      expect(page.reload).not.toHaveBeenCalled();
      auth.sessionEnded();
      expect(page.assign).toHaveBeenCalledWith('/login');
    });

    it('logs out through the dev login', async () => {
      setUp(devLogin);
      await auth.devLogout();
      expect(devLogin.logout).toHaveBeenCalled();
      expect(page.assign).toHaveBeenCalledWith('/login');
    });
  });
});
