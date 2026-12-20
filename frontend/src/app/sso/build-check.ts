import { HttpInterceptorFn, HttpResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { tap } from 'rxjs';
import { AuthService } from '../core/auth.service';
import { BUILD_ID } from './build-id';

/** The backend puts on every answer to a logged-in request the id of the frontend build that fits the session. */
export const BUILD_HEADER = 'X-Build';

/**
 * Reloads the page when an answer names another build: the session changed (another tab, the SSO service), and nginx
 * then serves the fitting one. Without the header (no login) nothing happens. The reload is guarded (AuthService), so
 * a build that never fits (ng serve on the port of the other build) ends in a message, not in a loop.
 */
export const buildCheckInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  return next(req).pipe(
    tap((event) => {
      if (!(event instanceof HttpResponse)) return;
      const id = event.headers.get(BUILD_HEADER);
      if (id !== null && id !== BUILD_ID) auth.guardedReload();
    }),
  );
};
