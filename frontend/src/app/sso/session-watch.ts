import { EnvironmentProviders, Provider } from '@angular/core';
import { HttpInterceptorFn } from '@angular/common/http';

/** Extra checks on the API's answers. This build has none. */
export const WATCH_INTERCEPTORS: HttpInterceptorFn[] = [];
export const WATCH_PROVIDERS: (Provider | EnvironmentProviders)[] = [];
