import { Component, DestroyRef, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';

/**
 * Shown when the server names no version: `npm start`, the demo. In production nginx names the container's
 * APP_VERSION in /version.json.
 */
export const DEV_VERSION = 'development-SNAPSHOT';

/** The footer's text: "v" only before a number. */
export function versionLabel(version: string): string {
  return /^\d/.test(version) ? `v${version}` : version;
}

/** The version the server names in /version.json, else {@link DEV_VERSION}. */
export async function serverVersion(load: typeof fetch = fetch): Promise<string> {
  try {
    const body: { version?: unknown } = await (await load('/version.json', { cache: 'no-store' })).json();
    return typeof body.version === 'string' && body.version ? body.version : DEV_VERSION;
  } catch {
    return DEV_VERSION;
  }
}

/** Version and copyright at the bottom of every page. */
@Component({
  selector: 'app-footer',
  imports: [RouterLink, TranslatePipe],
  template: `
    <footer>
      <a class="version" routerLink="/changelog" [attr.title]="'changelog.title' | translate">{{ version() }}</a>
      <span class="copyright">&copy; {{ year() }}</span>
    </footer>
  `,
  styles: `
    :host { display: block; }
    .version { color: inherit; text-decoration: none; }
    .version:hover { text-decoration: underline; }
    footer { display: flex; justify-content: space-between; gap: 1rem; padding: .5rem 1rem; border-top: 1px solid var(--line); color: var(--muted); font-size: .8rem; }
  `,
})
export class AppFooter {
  /** Empty until the server has answered. */
  protected readonly version = signal('');
  protected readonly year = signal(new Date().getFullYear());

  constructor() {
    void serverVersion().then((v) => this.version.set(versionLabel(v)));
    // a tab that stays open over New Year shows the new year too
    const timer = setInterval(() => this.year.set(new Date().getFullYear()), 60_000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }
}
