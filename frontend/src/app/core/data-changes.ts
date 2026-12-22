import { HttpContextToken, HttpInterceptorFn, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Subject, tap } from 'rxjs';

/** The id of the tab a request comes from; null outside the tabs. */
export const SOURCE_TAB = new HttpContextToken<number | null>(() => null);

/** Tells who shows data that some tab has just changed it. The value is that tab's id. */
@Injectable({ providedIn: 'root' })
export class DataChanges {
  readonly changed = new Subject<number | null>();
}

/** Requests that send data but change nothing another page shows. */
const CHANGES_NOTHING = /\/preview$|\/tax-status\/retry$/;

/** Reports every successful request that changes data. */
export const dataChangeInterceptor: HttpInterceptorFn = (req, next) => {
  const changes = inject(DataChanges);
  if (req.method === 'GET' || req.method === 'HEAD' || CHANGES_NOTHING.test(req.url)) { return next(req); }
  return next(req).pipe(tap((event) => {
    if (event instanceof HttpResponse) { changes.changed.next(req.context.get(SOURCE_TAB)); }
  }));
};
