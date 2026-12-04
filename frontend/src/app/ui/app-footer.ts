import { Component, DestroyRef, inject, signal } from '@angular/core';
import { version } from '../../../package.json';

/**
 * The version built into the app (`frontend/package.json`). Shown when the server names none, as with `npm start`;
 * in Docker the server names APP_VERSION from .env in /version.json.
 */
export const APP_VERSION: string = version;

/** The version the server names in /version.json, else the built-in one. */
export async function serverVersion(load: typeof fetch = fetch): Promise<string> {
  try {
    const body: { version?: unknown } = await (await load('/version.json', { cache: 'no-store' })).json();
    return typeof body.version === 'string' && body.version ? body.version : APP_VERSION;
  } catch {
    return APP_VERSION;
  }
}

/** Version and copyright at the bottom of every page. */
@Component({
  selector: 'app-footer',
  template: `
    <footer>
      <span class="version">v{{ version() }}</span>
      <span class="copyright">&copy; {{ year() }}</span>
    </footer>
  `,
  styles: `
    :host { display: block; }
    footer { display: flex; justify-content: space-between; gap: 1rem; padding: .5rem 1rem; border-top: 1px solid var(--line); color: var(--muted); font-size: .8rem; }
  `,
})
export class AppFooter {
  protected readonly version = signal(APP_VERSION);
  protected readonly year = signal(new Date().getFullYear());

  constructor() {
    void serverVersion().then((v) => this.version.set(v));
    // a tab that stays open over New Year shows the new year too
    const timer = setInterval(() => this.year.set(new Date().getFullYear()), 60_000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }
}
