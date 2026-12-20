import { EnvironmentProviders, Provider, inject, provideAppInitializer } from '@angular/core';
import { HttpInterceptorFn, HttpResponse } from '@angular/common/http';
import { tap } from 'rxjs';
import { AuthService } from '../core/auth.service';

/**
 * FULL BUILD ONLY (angular.json "full" puts this file in place of session-watch.ts). This page is the full build; when
 * the session is no longer full (leave full mode in another app or tab, the fallback after 30 minutes without use, a
 * normal login in another tab), the page reloads and nginx serves the normal build.
 *
 * The mode comes from X-Sso-Mode, which the gitops nginx (and the dev login) puts on every answer. A missing header
 * counts as "not full" on an API answer while logged in. The watch is off when the page itself came without the
 * header: then nothing in front picks the build (ng serve without the gateway), and a reload would not help.
 */
const MODE_HEADER = 'X-Sso-Mode';
let pickedByProxy = false;

const modeInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  return next(req).pipe(
    tap((event) => {
      if (event instanceof HttpResponse && pickedByProxy && auth.loggedIn() && req.url.startsWith('/api/')
        && event.headers.get(MODE_HEADER) !== 'full') {
        auth.guardedReload();
      }
    }),
  );
};

export const WATCH_INTERCEPTORS: HttpInterceptorFn[] = [modeInterceptor];

export const WATCH_PROVIDERS: (Provider | EnvironmentProviders)[] = [
  provideAppInitializer(async () => {
    try {
      const page = await fetch('/', { method: 'HEAD', cache: 'no-store' });
      pickedByProxy = page.headers.has(MODE_HEADER);
    } catch {
      pickedByProxy = false;
    }
  }),
];
