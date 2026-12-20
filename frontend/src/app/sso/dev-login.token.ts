import { InjectionToken } from '@angular/core';

/**
 * The dev build's own login, for a backend built with -Pdev and run with app.sso.enabled=false. Release builds have
 * none (null): there the SSO service logs you in, and nginx sends you there. Provided by dev-login.dev.ts, which
 * angular.json puts in place of dev-login.ts for "development" and "local".
 */
export interface DevLogin {
  /** Whether the backend runs the dev login. False behind the SSO service. */
  enabled(): Promise<boolean>;
  /** true for one of the dev passwords, false for a wrong one. */
  login(password: string): Promise<boolean>;
  logout(): Promise<void>;
  /** Where a form post goes instead of the SSO service's /_sso/<name> while the dev login is on. */
  formAction(name: string): string;
}

export const DEV_LOGIN = new InjectionToken<DevLogin | null>('DEV_LOGIN', {
  providedIn: 'root',
  factory: () => null,
});
