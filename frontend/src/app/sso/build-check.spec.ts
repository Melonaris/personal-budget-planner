import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { PAGE } from '../core/auth.service';
import { buildCheckInterceptor } from './build-check';
import { BUILD_ID } from './build-id';
import { BUILD_ID as FULL_ID } from './build-id.full';

describe('the build check', () => {
  const page = { reload: vi.fn(), assign: vi.fn() };
  let http: HttpTestingController;

  beforeEach(() => {
    page.reload.mockClear();
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([buildCheckInterceptor])),
        provideHttpClientTesting(),
        { provide: PAGE, useValue: page },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  async function answer(headers: Record<string, string>): Promise<void> {
    const call = firstValueFrom(TestBed.inject(HttpClient).get('/api/scenarios'));
    http.expectOne('/api/scenarios').flush([], { headers });
    await call;
  }

  it('keeps the page while the answer names this build', async () => {
    await answer({ 'X-Build': BUILD_ID });
    expect(page.reload).not.toHaveBeenCalled();
  });

  it('reloads when the answer names the other build', async () => {
    await answer({ 'X-Build': FULL_ID });
    expect(page.reload).toHaveBeenCalledOnce();
  });

  it('does nothing without the header', async () => {
    await answer({});
    expect(page.reload).not.toHaveBeenCalled();
  });

  it('the two builds have different ids', () => {
    expect(FULL_ID).not.toBe(BUILD_ID);
  });
});
