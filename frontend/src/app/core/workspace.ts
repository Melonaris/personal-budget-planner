import { DestroyRef, Injectable, computed, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router } from '@angular/router';
import { debounceTime, filter, firstValueFrom } from 'rxjs';
import { ApiService } from './api.service';
import { DataChanges } from './data-changes';
import {
  Column, Layout, PAGES, Page, Zone, activate, activeTab, addTab, closeTab, focusColumn, focusedColumn, initialLayout, moveTab, openPage,
  parseLayout, resize, setRef,
} from './tab-layout';

export const TABS_KEY = 'budget.tabs';
/** Up to this width the columns are shown as one with all tabs (the shell has its phone layout there too). */
const NARROW = '(max-width: 900px)';

export interface Named { id: number; name: string }

function pathOf(url: string): string {
  return url.split(/[?#]/)[0].replace(/^\//, '');
}

/**
 * The open tabs. The URL is always the page of the tab used last, so links, the menu and the back button work as if
 * there were no tabs: going to a page's URL shows its tab or opens one.
 */
@Injectable()
export class Workspace {
  private readonly router = inject(Router);
  private readonly api = inject(ApiService);
  readonly layout = signal<Layout>(parseLayout(localStorage.getItem(TABS_KEY)) ?? initialLayout());
  readonly narrow = signal(false);
  /** What the tabs can show, for their titles and the "new tab" menu. */
  readonly budgets = signal<Named[]>([]);
  readonly employers = signal<Named[]>([]);

  /** The columns as shown. */
  readonly columns = computed<Column[]>(() => {
    const l = this.layout();
    if (!this.narrow() || l.columns.length === 1) { return l.columns; }
    const { id, active } = focusedColumn(l);
    return [{ id, active, size: 1, tabs: l.columns.flatMap((c) => c.tabs) }];
  });

  constructor() {
    const media = typeof matchMedia === 'function' ? matchMedia(NARROW) : null;
    if (media) {
      const update = () => this.narrow.set(media.matches);
      update();
      media.addEventListener('change', update);
      inject(DestroyRef).onDestroy(() => media.removeEventListener('change', update));
    }
    effect(() => localStorage.setItem(TABS_KEY, JSON.stringify(this.layout())));

    this.router.events.pipe(filter((e) => e instanceof NavigationEnd), takeUntilDestroyed()).subscribe((e) => {
      const page = pathOf(e.urlAfterRedirects) as Page;
      // the bare address names no page: the tabs stay as they were left
      if (pathOf(e.url) !== '' && PAGES.includes(page)) { this.layout.update((l) => openPage(l, page, this.narrow())); }
      this.syncUrl();
    });

    void this.loadNames();
    inject(DataChanges).changed.pipe(debounceTime(150), takeUntilDestroyed()).subscribe(() => void this.loadNames());
  }

  focus(columnId: number): void { this.change((l) => focusColumn(l, columnId)); }
  activate(tabId: number): void { this.change((l) => activate(l, tabId)); }
  add(columnId: number, page: Page, ref: number | null): void { this.change((l) => addTab(l, columnId, page, ref)); }
  close(tabId: number): void { this.change((l) => closeTab(l, tabId)); }
  move(tabId: number, columnId: number, zone: Zone): void { this.change((l) => moveTab(l, tabId, columnId, zone)); }
  resize(index: number, share: number, minShare: number): void { this.change((l) => resize(l, index, share, minShare)); }
  setRef(tabId: number, ref: number | null): void { this.change((l) => setRef(l, tabId, ref)); }

  private change(f: (l: Layout) => Layout): void {
    this.layout.update(f);
    this.syncUrl();
  }

  private syncUrl(): void {
    const page = activeTab(focusedColumn(this.layout())).page;
    if (pathOf(this.router.url) !== page) { void this.router.navigateByUrl('/' + page, { replaceUrl: true }); }
  }

  private async loadNames(): Promise<void> {
    try {
      const [budgets, employers] = await Promise.all([firstValueFrom(this.api.scenarios()), firstValueFrom(this.api.employers())]);
      this.budgets.set(budgets.map((s) => ({ id: s.id, name: s.name })));
      this.employers.set(employers.map((e) => ({ id: e.employer.id, name: e.employer.name })));
    } catch {
      // the tabs keep the names they have, or show only the kind of page
    }
  }
}
