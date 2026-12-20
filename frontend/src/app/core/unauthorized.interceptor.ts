import { HttpContextToken, HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { Injector, inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';
import { AuthService } from './auth.service';

/** Set on calls whose 401 is an answer, not the end of the session (the session check, the dev login). */
export const NO_SESSION_END = new HttpContextToken<boolean>(() => false);

/** A 401 on any other call means the session ended: the page reloads, and nginx sends it to the SSO service. */
export const unauthorizedInterceptor: HttpInterceptorFn = (req, next) => {
  const injector = inject(Injector);
  return next(req).pipe(
    catchError((err: unknown) => {
      if (err instanceof HttpErrorResponse && err.status === 401 && !req.context.get(NO_SESSION_END)) {
        injector.get(AuthService).sessionEnded();
      }
      return throwError(() => err);
    }),
  );
};
