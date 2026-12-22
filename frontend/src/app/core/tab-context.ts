import { HttpClient } from '@angular/common/http';
import { Injectable, Provider, inject, signal } from '@angular/core';
import { ApiService } from './api.service';
import { SOURCE_TAB } from './data-changes';

/**
 * What a page knows about the tab it is in. Each tab provides its own (see TabHost); the one of the root injector
 * stands for a page outside the tabs, where nothing ever changes.
 */
@Injectable({ providedIn: 'root' })
export class TabContext {
  readonly id = signal<number | null>(null);
  /** The id of the budget or employer to show; the page keeps it up to date with {@link setRef}. */
  readonly ref = signal<number | null>(null);
  /** The tab is the one used last: what is picked here is what other pages start with. */
  readonly focused = signal(true);
  private readonly reloads: (() => unknown)[] = [];

  setRef(ref: number | null): void {
    this.ref.set(ref);
  }

  /** Makes ids unique in the document: the same page can be open twice. */
  uid(name: string): string {
    const id = this.id();
    return id === null ? name : `tab${id}-${name}`;
  }

  /** What to do when the data may be out of date: another tab changed it, or the tab is shown again. */
  onStale(reload: () => unknown): void {
    this.reloads.push(reload);
  }

  reload(): void {
    this.reloads.forEach((f) => f());
  }
}

/** A tab's own context and API: its requests carry its id, so it is not told about its own changes. */
export const TAB_PROVIDERS: Provider[] = [
  TabContext,
  {
    provide: HttpClient,
    useFactory: () => {
      const http = inject(HttpClient, { skipSelf: true });
      const tab = inject(TabContext);
      return new HttpClient({ handle: (req) => http.request(req.clone({ context: req.context.set(SOURCE_TAB, tab.id()) })) });
    },
  },
  ApiService,
];
