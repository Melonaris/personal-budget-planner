import { NgComponentOutlet } from '@angular/common';
import { Component, HostListener, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive } from '@angular/router';
import { filter } from 'rxjs';
import { TranslatePipe } from '@ngx-translate/core';
import { AuthService } from '../core/auth.service';
import { TaskService } from '../core/tasks';
import { Workspace } from '../core/workspace';
import { AppFooter } from '../ui/app-footer';
import { LOGO_RADIUS, LOGO_SYMBOL_TRANSFORM, WALLET_PATH } from '../ui/wallet';
import { HEADER_EXTRAS } from '../sso/header-extras';
import { WorkspaceView } from './workspace/workspace';

/**
 * Frame around all pages: top bar on desktop, bottom tab bar on phones; the pages are in tabs (WorkspaceView).
 * "Diagramme" and "Vergleich" are not in the menu for now (see future-feature.md); their routes still work.
 */
@Component({
  selector: 'app-shell',
  imports: [AppFooter, NgComponentOutlet, RouterLink, RouterLinkActive, TranslatePipe, WorkspaceView],
  providers: [Workspace],
  template: `
    <header class="top">
      <a class="brand" routerLink="/budget">
        <svg class="logo" viewBox="0 0 256 256" aria-hidden="true">
          <rect width="256" height="256" [attr.rx]="logo.radius" />
          <path [attr.transform]="logo.transform" [attr.d]="logo.path" />
        </svg>
        {{ 'app.title' | translate }}
      </a>
      <nav class="desktop-nav" [attr.aria-label]="'nav.main' | translate">
        <a routerLink="/budget" routerLinkActive="active">{{ 'nav.budget' | translate }}</a>
        <a routerLink="/kredite" routerLinkActive="active">{{ 'nav.credits' | translate }}</a>
        <a routerLink="/lohn" routerLinkActive="active">{{ 'nav.salary' | translate }}</a>
        <a routerLink="/aufgaben" routerLinkActive="active">{{ 'nav.tasks' | translate }}@if (tasks.openCount() > 0) { <span class="badge" [attr.aria-label]="'nav.openTasks' | translate: { count: tasks.openCount() }">{{ tasks.openCount() }}</span> }</a>
        <div class="more">
          <button type="button" class="more-btn" [class.active]="moreActive()" aria-haspopup="menu" [attr.aria-expanded]="menuOpen()"
                  [attr.aria-label]="'nav.more' | translate" (click)="toggleMenu($event)">⋯</button>
          @if (menuOpen()) {
            <div class="menu" role="menu">
              <a role="menuitem" routerLink="/konten" routerLinkActive="active">{{ 'nav.accounts' | translate }}</a>
              <a role="menuitem" routerLink="/einstellungen" routerLinkActive="active">{{ 'nav.settings' | translate }}</a>
            </div>
          }
        </div>
      </nav>
      <span class="grow"></span>
      @if (extras) { <ng-container *ngComponentOutlet="extras" /> }
      <!-- A plain form post to the SSO service (ngNoForm: Angular must not cancel it); its login then brings you back to
           this page. The dev login (SSO off) logs out through its own API instead. -->
      <form ngNoForm class="logout" method="post" action="/_sso/logout" (submit)="logout($event)">
        <button class="secondary" type="submit">{{ 'nav.logout' | translate }}</button>
      </form>
    </header>
    <main><app-workspace /></main>
    <app-footer />
    <nav class="tabbar" [attr.aria-label]="'nav.main' | translate">
      <a routerLink="/budget" routerLinkActive="active">{{ 'nav.budget' | translate }}</a>
      <a routerLink="/kredite" routerLinkActive="active">{{ 'nav.credits' | translate }}</a>
      <a routerLink="/lohn" routerLinkActive="active">{{ 'nav.salary' | translate }}</a>
      <a routerLink="/aufgaben" routerLinkActive="active">{{ 'nav.tasks' | translate }}@if (tasks.openCount() > 0) { <span class="badge" [attr.aria-label]="'nav.openTasks' | translate: { count: tasks.openCount() }">{{ tasks.openCount() }}</span> }</a>
      <div class="more">
        <button type="button" class="more-btn" [class.active]="moreActive()" aria-haspopup="menu" [attr.aria-expanded]="mobileMenuOpen()"
                [attr.aria-label]="'nav.more' | translate" (click)="toggleMobileMenu($event)">⋯</button>
        @if (mobileMenuOpen()) {
          <div class="menu up" role="menu">
            <a role="menuitem" routerLink="/konten" routerLinkActive="active">{{ 'nav.accounts' | translate }}</a>
            <a role="menuitem" routerLink="/einstellungen" routerLinkActive="active">{{ 'nav.settings' | translate }}</a>
          </div>
        }
      </div>
    </nav>
  `,
  styles: `
    :host { display: flex; flex-direction: column; min-height: 100vh; }
    .top { display: flex; align-items: center; gap: 1rem; padding: .5rem 1rem; background: var(--primary); color: #fff; position: sticky; top: 0; z-index: 5; }
    .brand { color: #fff; font-weight: 700; text-decoration: none; font-size: 1.1rem; display: inline-flex; align-items: center; gap: .5rem; }
    .logo { flex: none; width: 28px; height: 28px; }
    .logo rect { fill: #fff; }
    .logo path { fill: var(--primary); }
    .desktop-nav { display: flex; gap: .1rem; min-width: 0; }
    .desktop-nav a { color: #fff; text-decoration: none; padding: .55rem .6rem; border-radius: 8px; white-space: nowrap; font-size: .95rem; min-height: var(--tap); display: inline-flex; align-items: center; }
    .desktop-nav a:hover { background: var(--primary-dark); }
    .desktop-nav a.active { background: var(--primary-dark); font-weight: 600; }
    .logout { display: contents; }
    .top button { background: transparent; color: #fff; border-color: rgba(255, 255, 255, .7); }
    .top button:hover:not(:disabled) { background: var(--primary-dark); }
    .badge { display: inline-block; min-width: 1.3rem; margin-left: .35rem; padding: 0 .35rem; border-radius: 999px; background: #c0392b; color: #fff; font-size: .75rem; font-weight: 700; line-height: 1.3rem; text-align: center; }
    main { flex: 1; display: flex; flex-direction: column; min-width: 0; }
    .tabbar { display: none; }
    .more { position: relative; display: inline-flex; }
    .more-btn { min-height: var(--tap); padding: .3rem .8rem; font-size: 1.3rem; line-height: 1; border-radius: 8px; border: none; }
    .desktop-nav .more-btn { background: transparent; color: #fff; border: none; }
    .desktop-nav .more-btn:hover:not(:disabled) { background: var(--primary-dark); }
    .desktop-nav .more-btn.active { background: var(--primary-dark); }
    .menu { position: absolute; top: 100%; right: 0; margin-top: .3rem; min-width: 11rem; background: #fff; border: 1px solid var(--line); border-radius: 10px; box-shadow: 0 6px 20px rgba(0, 0, 0, .15); padding: .3rem; display: flex; flex-direction: column; z-index: 10; }
    .menu.up { top: auto; bottom: 100%; margin: 0 0 .3rem; }
    .menu a { color: var(--text); text-decoration: none; padding: .6rem .8rem; border-radius: 8px; white-space: nowrap; }
    .menu a:hover { background: var(--primary-soft); color: var(--primary-dark); }
    .menu a.active { font-weight: 600; color: var(--primary); }
    @media (max-width: 900px) {
      .desktop-nav { display: none; }
      /* the footer stays readable above the fixed tab bar */
      app-footer { padding-bottom: 60px; }
      .tabbar { display: flex; position: fixed; bottom: 0; left: 0; right: 0; background: #fff; border-top: 1px solid var(--line); z-index: 5; }
      /* each tab is as wide as its label needs, so long labels fit on a narrow phone too */
      .tabbar > * { flex: 1 1 auto; }
      .tabbar a { display: flex; align-items: center; justify-content: center; min-height: 56px; text-decoration: none; color: var(--muted); font-weight: 600; font-size: .66rem; text-align: center; padding: 0 1px; }
      .tabbar a.active { color: var(--primary); border-top: 3px solid var(--primary); }
      .tabbar .more { display: flex; align-items: stretch; justify-content: center; }
      .tabbar .more-btn { background: none; color: var(--muted); width: 100%; min-height: 56px; border-radius: 0; font-weight: 700; }
      .tabbar .more-btn:hover:not(:disabled) { background: none; color: var(--primary); }
      .tabbar .more-btn.active { color: var(--primary); border-top: 3px solid var(--primary); }
      .tabbar .menu { right: 0; }
    }
  `,
})
export class Shell {
  protected readonly auth = inject(AuthService);
  protected readonly logo = { path: WALLET_PATH, radius: LOGO_RADIUS, transform: LOGO_SYMBOL_TRANSFORM };
  /** Buttons only some builds have; none in this one means nothing at all in the page. */
  protected readonly extras = HEADER_EXTRAS;
  protected readonly tasks = inject(TaskService);

  protected readonly menuOpen = signal(false);
  protected readonly mobileMenuOpen = signal(false);
  private readonly router = inject(Router);

  /** Behind the SSO service the browser posts the form; only the dev login logs out here. */
  protected logout(event: Event): void {
    if (this.auth.devLoginActive()) {
      event.preventDefault();
      void this.auth.devLogout();
    }
  }

  /** The "more" button is highlighted while one of its pages is open. */
  protected moreActive(): boolean {
    return ['/konten', '/einstellungen'].some((p) => this.router.url.startsWith(p));
  }

  protected toggleMenu(e: Event): void {
    e.stopPropagation();
    this.menuOpen.update((o) => !o);
  }

  protected toggleMobileMenu(e: Event): void {
    e.stopPropagation();
    this.mobileMenuOpen.update((o) => !o);
  }

  @HostListener('document:click')
  @HostListener('document:keydown.escape')
  protected closeMenus(): void {
    this.menuOpen.set(false);
    this.mobileMenuOpen.set(false);
  }

  constructor() {
    // here and not only in its view: it must see the end of the navigation that shows this frame
    inject(Workspace);
    // load once and again after every navigation, so a task that appeared at midnight shows up soon
    void this.tasks.refresh();
    inject(Router).events.pipe(filter((e) => e instanceof NavigationEnd), takeUntilDestroyed())
      .subscribe(() => void this.tasks.refresh());
  }
}
