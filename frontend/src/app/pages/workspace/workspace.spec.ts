import { HttpErrorResponse, HttpRequest, HttpResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { dataChangeInterceptor } from '../../core/data-changes';
import { PAGES } from '../../core/tab-layout';
import { TABS_KEY, Workspace } from '../../core/workspace';
import { WorkspaceView } from './workspace';

@Component({ imports: [WorkspaceView], providers: [Workspace], template: '<app-workspace />' })
class Frame {
  constructor(readonly ws: Workspace) {}
}

const employer = (id: number, name: string) => ({
  employer: { id, name, startDate: '2020-01-01', endDate: null, hasThirteenthSalary: false, thirteenthMonths: [] }, deductions: [],
});

/** The backend: answers by URL and keeps what was asked. */
class Backend {
  readonly calls: string[] = [];
  names: Record<number, string> = { 1: 'Monatsbudget', 2: 'Neue Wohnung' };

  handle(req: HttpRequest<unknown>): Observable<HttpResponse<unknown>> {
    this.calls.push(`${req.method} ${req.url}`);
    const body = this.answer(req);
    return body === undefined ? throwError(() => new HttpErrorResponse({ status: 404, url: req.url })) : of(new HttpResponse({ body }));
  }

  private scenario(id: number) { return { id, isBase: id === 1, name: this.names[id], year: 2026, yearFollowsCurrent: true }; }

  private answer(req: HttpRequest<unknown>): unknown {
    const url = req.url;
    if (req.method !== 'GET') { return {}; }
    if (url === '/api/scenarios') { return [this.scenario(1), this.scenario(2)]; }
    const one = /^\/api\/scenarios\/(\d+)$/.exec(url);
    if (one) { return { scenario: this.scenario(+one[1]), groups: [{ group: { id: +one[1] * 10, name: 'Wohnen', kind: 'NORMAL', active: true, hidden: false }, items: [] }], savingsTargets: [], credits: [] }; }
    if (url.endsWith('/tax-status')) { return { state: 'OK', loading: false, queuePosition: null }; }
    if (url === '/api/employers') { return [employer(7, 'Muster AG'), employer(8, 'Beispiel GmbH')]; }
    if (url === '/api/salary-changes' || url === '/api/credits') { return []; }
    if (url === '/api/tasks') { return { open: [], done: [] }; }
    if (url === '/api/settings') { return { birthday: null }; }
    return undefined;
  }
}

describe('Workspace', () => {
  let backend: Backend;
  let harness: RouterTestingHarness;
  let ws: Workspace;

  const el = () => harness.routeNativeElement as HTMLElement;
  /** The strips: "Budget: A* · Lohn | Kredite*". */
  const strips = () => Array.from(el().querySelectorAll('.strip')).map((s) => Array.from(s.querySelectorAll('.tab'))
    .map((t) => t.textContent!.trim() + (t.getAttribute('aria-current') ? '*' : '')).join(' · ')).join(' | ');
  const shown = () => Array.from(el().querySelectorAll<HTMLElement>('app-tab-host')).filter((h) => !h.hidden);

  async function settle(ms = 0): Promise<void> {
    for (let i = 0; i < 4; i++) {
      harness.detectChanges();
      await new Promise((r) => setTimeout(r, i === 0 ? ms : 5));
    }
    harness.detectChanges();
  }
  async function until(ok: () => boolean): Promise<void> {
    for (let i = 0; i < 100 && !ok(); i++) { await settle(10); }
    expect(ok()).toBe(true);
  }
  async function open(url: string): Promise<void> {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '', component: Frame, children: [{ path: '', pathMatch: 'full', redirectTo: 'budget' }, ...PAGES.map((path) => ({ path, children: [] }))] }]),
        provideHttpClient(withInterceptors([dataChangeInterceptor, (req) => backend.handle(req)])),
        provideTranslateService({ lang: 'de', fallbackLang: 'de' }),
      ],
    });
    harness = await RouterTestingHarness.create();
    ws = (await harness.navigateByUrl(url, Frame)).ws;
    await until(() => shown().length > 0 && shown().every((h) => h.querySelector('app-budget .toolbar, app-salary .picker, app-credits h1, app-tasks h1') !== null));
  }

  beforeEach(() => {
    localStorage.clear();
    HTMLDialogElement.prototype.showModal ??= function () { /* nothing to open */ };
    backend = new Backend();
  });
  afterEach(() => localStorage.clear());

  it('names the tabs after what they show, and the menu opens pages as tabs', async () => {
    await open('/budget');
    expect(strips()).toBe('nav.budget: Monatsbudget*');
    await TestBed.inject(Router).navigateByUrl('/lohn');
    await until(() => strips() === 'nav.budget: Monatsbudget · nav.salary: Muster AG*');
    await TestBed.inject(Router).navigateByUrl('/kredite');
    await settle();
    expect(strips()).toBe('nav.budget: Monatsbudget · nav.salary: Muster AG · nav.credits*');
  });

  it('two budgets side by side each keep their own selection; the title follows it', async () => {
    await open('/budget');
    ws.add(1, 'budget', 2);
    await until(() => strips().endsWith('Neue Wohnung*'));
    ws.move(ws.layout().columns[0].active, 1, 'right');
    await until(() => shown().length === 2);
    expect(strips()).toBe('nav.budget: Monatsbudget* | nav.budget: Neue Wohnung*');
    expect(el().querySelectorAll('.divider')).toHaveLength(1);

    const select = shown()[0].querySelector('select')!;
    select.value = '2';
    select.dispatchEvent(new Event('change'));
    await until(() => strips() === 'nav.budget: Neue Wohnung* | nav.budget: Neue Wohnung*');
    const ids = Array.from(el().querySelectorAll('[id]')).map((e) => e.id);
    expect(new Set(ids).size).toBe(ids.length);
  });

  it('a page keeps its state when its tab moves to another column', async () => {
    await open('/budget');
    const page = el().querySelector('app-budget')!;
    page.querySelector<HTMLButtonElement>('.group-title')!.click();
    await TestBed.inject(Router).navigateByUrl('/lohn');
    await settle();
    ws.move(ws.layout().columns[0].tabs[0].id, 1, 'right');
    await until(() => shown().length === 2);
    expect(el().querySelector('app-budget')).toBe(page);
    expect(page.querySelector('.group-title')!.getAttribute('aria-expanded')).toBe('false');
  });

  it('a change in one tab loads the other shown tabs again, not itself', async () => {
    await open('/budget');
    ws.add(1, 'budget', 2);
    ws.move(ws.layout().columns[0].active, 1, 'right');
    await until(() => shown().length === 2 && shown()[1].querySelector('.count-toggle') !== null);
    await settle(200);
    backend.calls.length = 0;
    shown()[1].querySelector<HTMLButtonElement>('.count-toggle')!.click(); // the eye of the group in budget 2
    await settle(300);
    expect(backend.calls.filter((c) => c.startsWith('PUT'))).toEqual(['PUT /api/groups/20']);
    expect(backend.calls.filter((c) => c === 'GET /api/scenarios/1')).toHaveLength(1);
    expect(backend.calls.filter((c) => c === 'GET /api/scenarios/2')).toHaveLength(1); // its own reload after the change
  });

  it('the URL is the page of the tab used last', async () => {
    await open('/budget');
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/lohn');
    await settle();
    const [budget, lohn] = ws.layout().columns[0].tabs;
    ws.activate(budget.id);
    await settle();
    expect(router.url).toBe('/budget');
    ws.move(lohn.id, 1, 'right');
    await settle();
    expect(router.url).toBe('/lohn');
    ws.close(lohn.id);
    await settle();
    expect(router.url).toBe('/budget');
    expect(strips()).toBe('nav.budget: Monatsbudget*');
  });

  it('the bare address brings back the tabs as they were left', async () => {
    localStorage.setItem(TABS_KEY, JSON.stringify({
      columns: [{ id: 1, size: 1, active: 2, tabs: [{ id: 2, page: 'budget', ref: 2 }] }, { id: 3, size: 1, active: 4, tabs: [{ id: 4, page: 'lohn', ref: 8 }] }],
      focus: 3, next: 5,
    }));
    await open('/');
    await settle();
    expect(strips()).toBe('nav.budget: Neue Wohnung* | nav.salary: Beispiel GmbH*');
    expect(TestBed.inject(Router).url).toBe('/lohn');
  });

  it('a tab of a budget that no longer exists shows the main budget', async () => {
    localStorage.setItem(TABS_KEY, JSON.stringify({ columns: [{ id: 1, size: 1, active: 2, tabs: [{ id: 2, page: 'budget', ref: 99 }] }], focus: 1, next: 3 }));
    await open('/');
    expect(strips()).toBe('nav.budget: Monatsbudget*');
  });
});
