import { Component, DestroyRef, ElementRef, HostListener, afterRenderEffect, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { Column, MAX_COLUMNS, MIN_COLUMN_PX, Page, Tab, Zone, dropZone } from '../../core/tab-layout';
import { Workspace } from '../../core/workspace';
import { TabHost } from './tab-host';

interface Drag { tabId: number; title: string; x: number; y: number; target: { column: number; zone: Zone } | null }
interface Choice { page: Page; ref: number | null; title: string }

/** So far the pointer has to move before a click on a tab becomes a drag. */
const DRAG_START_PX = 6;
/** The parts of a column at its left and right where a dropped tab gets a column of its own. */
const SIDE = 0.3;
/** What the "new tab" menu offers besides the budgets and employers. */
const SINGLE_PAGES: Page[] = ['kredite', 'aufgaben', 'konten', 'einstellungen'];
const TITLES: Record<Page, string> = {
  budget: 'nav.budget', kredite: 'nav.credits', lohn: 'nav.salary', aufgaben: 'nav.tasks', konten: 'nav.accounts',
  diagramme: 'nav.charts', vergleich: 'nav.compare', changelog: 'changelog.title', einstellungen: 'nav.settings',
};

/** The tab strips and, below them, the shown page of each column. */
@Component({
  selector: 'app-workspace',
  imports: [TranslatePipe, TabHost],
  template: `
    <div class="strips" [style.grid-template-columns]="template()">
      @for (c of columns(); track c.id; let i = $index) {
        <div class="strip" role="group" [style.grid-column]="2 * i + 1" [attr.data-column]="c.id" [attr.aria-label]="'tabs.column' | translate: { n: i + 1 }">
          <ul>
            @for (t of c.tabs; track t.id) {
              <li [class.on]="t.id === c.active" [class.focused]="c.id === ws.layout().focus" [class.dragged]="drag()?.tabId === t.id">
                <button type="button" class="tab" [attr.aria-current]="t.id === c.active ? 'true' : null" [title]="titleOf(t)"
                        [class.draggable]="!ws.narrow()" (pointerdown)="startDrag($event, t)" (click)="pick(t)">{{ titleOf(t) }}</button>
                <button type="button" class="close" [attr.aria-label]="'tabs.close' | translate: { name: titleOf(t) }"
                        [title]="'tabs.close' | translate: { name: titleOf(t) }" (click)="ws.close(t.id)"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 5l14 14M19 5L5 19" /></svg></button>
              </li>
            }
          </ul>
          <div class="new">
            <button type="button" class="tool" aria-haspopup="menu" [attr.aria-expanded]="menu() === c.id"
                    [attr.aria-label]="'tabs.new' | translate" [title]="'tabs.new' | translate" (click)="toggleMenu($event, c.id)"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5v14M5 12h14" /></svg></button>
            @if (menu() === c.id) {
              <div class="menu" role="menu" [style.left.px]="menuAt().left" [style.top.px]="menuAt().top">
                @for (choice of choices(); track choice.title + choice.ref) {
                  <button type="button" role="menuitem" (click)="ws.add(c.id, choice.page, choice.ref)">{{ choice.title }}</button>
                }
              </div>
            }
          </div>
          <span class="grow"></span>
          @if (!ws.narrow() && c.tabs.length > 1 && columns().length < max) {
            <button type="button" class="tool" [attr.aria-label]="'tabs.split' | translate" [title]="'tabs.split' | translate"
                    (click)="ws.move(c.active, c.id, 'right')"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="4" width="18" height="16" rx="2" /><path d="M12 4v16" /></svg></button>
          }
        </div>
      }
    </div>

    <div class="bodies" [class.split]="columns().length > 1" [style.grid-template-columns]="template()">
      @for (p of placed(); track p.tab.id) {
        <app-tab-host [tab]="p.tab" [shown]="p.shown" [focused]="p.shown && p.column === ws.layout().focus" [hidden]="!p.shown"
                      [style.grid-column]="2 * p.index + 1" (refChange)="ws.setRef(p.tab.id, $event)"
                      (pointerdown)="ws.focus(p.column)" (focusin)="ws.focus(p.column)" />
      }
      @for (c of columns(); track c.id; let i = $index) {
        @if (i > 0) {
          <div class="divider" role="separator" tabindex="0" aria-orientation="vertical" [style.grid-column]="2 * i"
               [attr.aria-label]="'tabs.resize' | translate" [title]="'tabs.resize' | translate"
               aria-valuemin="0" aria-valuemax="100" [attr.aria-valuenow]="borderAt(i)"
               (pointerdown)="startResize($event, i)" (keydown.arrowleft)="nudge($event, i, -1)" (keydown.arrowright)="nudge($event, i, 1)"><span></span></div>
        }
        @if (drag()?.target; as t) {
          @if (t.column === c.id) {
            <div class="drop" [class.left]="t.zone === 'left'" [class.right]="t.zone === 'right'" [style.grid-column]="2 * i + 1">
              <span>{{ 'tabs.drop.' + t.zone | translate }}</span>
            </div>
          }
        }
      }
    </div>

    @if (drag(); as d) { <div class="ghost" [style.left.px]="d.x + 10" [style.top.px]="d.y + 10">{{ d.title }}</div> }
  `,
  styleUrl: './workspace.scss',
})
export class WorkspaceView {
  protected readonly ws = inject(Workspace);
  /** a signal, because the texts may arrive after the first titles are made */
  private readonly texts = toSignal<Record<string, string>>(inject(TranslateService).stream(Object.values(TITLES)));
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  protected readonly max = MAX_COLUMNS;
  protected readonly columns = this.ws.columns;

  /** The columns, with the borders between them. */
  protected readonly template = computed(() => this.columns().map((c) => `minmax(0, ${c.size}fr)`).join(' 12px '));
  /** Every tab with its place. One flat list, so a page keeps its state when its tab goes to another column. */
  protected readonly placed = computed(() => this.columns().flatMap((c: Column, index) =>
    c.tabs.map((tab) => ({ tab, index, column: this.ws.narrow() ? this.homeOf(tab) : c.id, shown: tab.id === c.active }))));

  protected readonly menu = signal<number | null>(null);
  protected readonly menuAt = signal({ left: 0, top: 0 });
  protected readonly choices = computed<Choice[]>(() => [
    ...this.ws.budgets().map((b): Choice => ({ page: 'budget', ref: b.id, title: this.title('budget', b.name) })),
    ...this.ws.employers().map((e): Choice => ({ page: 'lohn', ref: e.id, title: this.title('lohn', e.name) })),
    ...SINGLE_PAGES.map((page): Choice => ({ page, ref: null, title: this.title(page) })),
  ]);

  protected readonly drag = signal<Drag | null>(null);
  /** A drag ends with a click on the tab, which must not count as one. */
  private justDragged = false;
  private stopTracking: (() => void) | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.stopTracking?.());
    // more tabs than fit: the shown one is in view
    afterRenderEffect(() => {
      this.columns();
      this.choices(); // the names make the tabs wider when they arrive
      for (const tab of Array.from(this.host.nativeElement.querySelectorAll<HTMLElement>('li.on'))) {
        const list = tab.parentElement!;
        const [t, l] = [tab.getBoundingClientRect(), list.getBoundingClientRect()];
        if (t.left < l.left) { list.scrollLeft -= l.left - t.left; } else if (t.right > l.right) { list.scrollLeft += t.right - l.right; }
      }
    });
  }

  /** On narrow screens all tabs are in one strip, but each still belongs to its column. */
  private homeOf(tab: Tab): number {
    return this.ws.layout().columns.find((c) => c.tabs.some((t) => t.id === tab.id))!.id;
  }

  // ---- titles ----

  /** "Budget: Monatsbudget", "Lohn: Muster AG", or just "Kredite". */
  protected titleOf(tab: Tab): string {
    const names = tab.page === 'budget' ? this.ws.budgets() : tab.page === 'lohn' ? this.ws.employers() : [];
    return this.title(tab.page, names.find((n) => n.id === tab.ref)?.name);
  }

  private title(page: Page, name?: string): string {
    const kind = this.texts()?.[TITLES[page]] ?? '';
    return name ? `${kind}: ${name}` : kind;
  }

  // ---- "new tab" menu ----

  protected toggleMenu(event: MouseEvent, columnId: number): void {
    event.stopPropagation();
    const r = (event.currentTarget as HTMLElement).getBoundingClientRect();
    // the menu is 240px wide and must not leave the window
    this.menuAt.set({ left: Math.max(8, Math.min(r.left, innerWidth - 248)), top: r.bottom + 4 });
    this.menu.update((open) => (open === columnId ? null : columnId));
  }

  @HostListener('document:click')
  @HostListener('document:keydown.escape')
  protected closeMenu(): void {
    this.menu.set(null);
  }

  // ---- dragging a tab ----

  protected pick(tab: Tab): void {
    if (!this.justDragged) { this.ws.activate(tab.id); }
  }

  protected startDrag(event: PointerEvent, tab: Tab): void {
    if (event.button !== 0 || this.ws.narrow()) { return; }
    const { clientX, clientY } = event;
    this.justDragged = false;
    this.track((e) => {
      if (!this.drag() && Math.hypot(e.clientX - clientX, e.clientY - clientY) < DRAG_START_PX) { return; }
      this.closeMenu();
      this.drag.set({ tabId: tab.id, title: this.titleOf(tab), x: e.clientX, y: e.clientY, target: this.targetAt(tab.id, e.clientX, e.clientY) });
    }, (dropped) => {
      const d = this.drag();
      if (!d) { return; }
      this.drag.set(null);
      this.justDragged = true;
      setTimeout(() => (this.justDragged = false));
      if (dropped && d.target) { this.ws.move(d.tabId, d.target.column, d.target.zone); }
    });
  }

  private targetAt(tabId: number, x: number, y: number): Drag['target'] {
    for (const strip of Array.from(this.host.nativeElement.querySelectorAll('.strip'))) {
      const r = strip.getBoundingClientRect();
      if (x < r.left || x > r.right) { continue; }
      if (y < r.top) { return null; }
      const column = Number(strip.getAttribute('data-column'));
      const at = (x - r.left) / r.width;
      const own = this.ws.layout().columns.find((c) => c.id === column)?.tabs.some((t) => t.id === tabId);
      // over its own column a tab can only go to one of the halves: it is in there already
      const wanted: Zone = y <= r.bottom ? 'in' : own ? (at < 0.5 ? 'left' : 'right') : at < SIDE ? 'left' : at > 1 - SIDE ? 'right' : 'in';
      const zone = dropZone(this.ws.layout(), tabId, column, wanted);
      return zone && { column, zone };
    }
    return null;
  }

  // ---- column widths ----

  protected startResize(event: PointerEvent, index: number): void {
    if (event.button !== 0) { return; }
    event.preventDefault();
    const width = this.width();
    let x = event.clientX;
    this.track((e) => {
      // from the border itself, so it stays under the pointer after it was held at the minimum
      const before = this.borderShare(index);
      this.ws.resize(index, (e.clientX - x) / width, MIN_COLUMN_PX / width);
      x += (this.borderShare(index) - before) * width;
    }, () => undefined);
  }

  protected nudge(event: Event, index: number, direction: 1 | -1): void {
    event.preventDefault();
    this.ws.resize(index, direction * 0.03, MIN_COLUMN_PX / this.width());
  }

  private width(): number {
    return this.host.nativeElement.getBoundingClientRect().width;
  }

  private borderShare(index: number): number {
    const sizes = this.columns().map((c) => c.size);
    const sum = (list: number[]) => list.reduce((a, b) => a + b, 0);
    return sum(sizes.slice(0, index)) / sum(sizes);
  }

  protected borderAt(index: number): number {
    return Math.round(this.borderShare(index) * 100);
  }

  /** Follows the pointer until it is released (true), or Escape or the system ends it (false). */
  private track(move: (e: PointerEvent) => void, end: (released: boolean) => void): void {
    this.stopTracking?.();
    const stop = (released: boolean) => {
      this.stopTracking?.();
      end(released);
    };
    const up = () => stop(true);
    const cancel = () => stop(false);
    const key = (e: KeyboardEvent) => { if (e.key === 'Escape') { cancel(); } };
    window.addEventListener('pointermove', move);
    window.addEventListener('pointerup', up);
    window.addEventListener('pointercancel', cancel);
    window.addEventListener('keydown', key);
    this.stopTracking = () => {
      window.removeEventListener('pointermove', move);
      window.removeEventListener('pointerup', up);
      window.removeEventListener('pointercancel', cancel);
      window.removeEventListener('keydown', key);
      this.stopTracking = null;
    };
  }
}
