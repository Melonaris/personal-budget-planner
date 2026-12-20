import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationInitStatus } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AuthService, PAGE } from '../core/auth.service';
import { WATCH_INTERCEPTORS, WATCH_PROVIDERS } from './session-watch.full';

describe('the mode watch of the full build', () => {
  const page = { reload: vi.fn(), assign: vi.fn() };
  let http: HttpTestingController;

  async function setUp(pageHeader: string | null): Promise<void> {
    vi.stubGlobal('fetch', vi.fn(async () =>
      new Response(null, { headers: pageHeader === null ? {} : { 'X-Sso-Mode': pageHeader } })));
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors(WATCH_INTERCEPTORS)),
        provideHttpClientTesting(),
        { provide: PAGE, useValue: page },
        ...WATCH_PROVIDERS,
      ],
    });
    await TestBed.inject(ApplicationInitStatus).donePromise;
    TestBed.inject(AuthService).loggedIn.set(true);
    http = TestBed.inject(HttpTestingController);
  }

  beforeEach(() => {
    page.reload.mockClear();
    sessionStorage.clear();
  });
  afterEach(() => vi.unstubAllGlobals());

  async function answer(headers: Record<string, string>): Promise<void> {
    const call = firstValueFrom(TestBed.inject(HttpClient).get('/api/scenarios'));
    http.expectOne('/api/scenarios').flush([], { headers });
    await call;
  }

  it('reloads when the session is no longer full', async () => {
    await setUp('full');
    await answer({ 'X-Sso-Mode': 'normal' });
    expect(page.reload).toHaveBeenCalledOnce();
  });

  it('counts a missing header as not full', async () => {
    await setUp('full');
    await answer({});
    expect(page.reload).toHaveBeenCalledOnce();
  });

  it('keeps the page while full', async () => {
    await setUp('full');
    await answer({ 'X-Sso-Mode': 'full' });
    expect(page.reload).not.toHaveBeenCalled();
  });

  it('is off when nothing in front picks the build (ng serve)', async () => {
    await setUp(null);
    await answer({});
    expect(page.reload).not.toHaveBeenCalled();
  });
});
