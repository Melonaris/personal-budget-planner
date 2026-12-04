import { Component, inject } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter } from 'rxjs';
import { TranslatePipe } from '@ngx-translate/core';
import { AuthService } from '../core/auth.service';
import { TaskService } from '../core/tasks';

/** Frame around all pages: top bar on desktop, bottom tab bar on phones. */
@Component({
  selector: 'app-shell',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, TranslatePipe],
  template: `
    <header class="top">
      <a class="brand" routerLink="/budget">{{ 'app.title' | translate }}</a>
      <nav class="desktop-nav" [attr.aria-label]="'nav.main' | translate">
        <a routerLink="/budget" routerLinkActive="active">{{ 'nav.budget' | translate }}</a>
        <a routerLink="/kredite" routerLinkActive="active">{{ 'nav.credits' | translate }}</a>
        <a routerLink="/konten" routerLinkActive="active">{{ 'nav.accounts' | translate }}</a>
        <a routerLink="/lohn" routerLinkActive="active">{{ 'nav.salary' | translate }}</a>
        <a routerLink="/diagramme" routerLinkActive="active">{{ 'nav.charts' | translate }}</a>
        <a routerLink="/vergleich" routerLinkActive="active">{{ 'nav.compare' | translate }}</a>
        <a routerLink="/aufgaben" routerLinkActive="active">{{ 'nav.tasks' | translate }}@if (tasks.openCount() > 0) { <span class="badge" [attr.aria-label]="'nav.openTasks' | translate: { count: tasks.openCount() }">{{ tasks.openCount() }}</span> }</a>
        <a routerLink="/einstellungen" routerLinkActive="active">{{ 'nav.settings' | translate }}</a>
      </nav>
      <span class="grow"></span>
      <span class="user muted small">{{ auth.me()?.username }}</span>
      <button class="secondary" type="button" (click)="auth.logout()">{{ 'nav.logout' | translate }}</button>
    </header>
    <main><router-outlet /></main>
    <nav class="tabbar" [attr.aria-label]="'nav.main' | translate">
      <a routerLink="/budget" routerLinkActive="active">{{ 'nav.budget' | translate }}</a>
      <a routerLink="/kredite" routerLinkActive="active">{{ 'nav.credits' | translate }}</a>
      <a routerLink="/konten" routerLinkActive="active">{{ 'nav.accounts' | translate }}</a>
      <a routerLink="/lohn" routerLinkActive="active">{{ 'nav.salary' | translate }}</a>
      <a routerLink="/diagramme" routerLinkActive="active">{{ 'nav.chartsShort' | translate }}</a>
      <a routerLink="/vergleich" routerLinkActive="active">{{ 'nav.compare' | translate }}</a>
      <a routerLink="/aufgaben" routerLinkActive="active">{{ 'nav.tasks' | translate }}@if (tasks.openCount() > 0) { <span class="badge" [attr.aria-label]="'nav.openTasks' | translate: { count: tasks.openCount() }">{{ tasks.openCount() }}</span> }</a>
      <a routerLink="/einstellungen" routerLinkActive="active">{{ 'nav.settingsShort' | translate }}</a>
    </nav>
  `,
  styles: `
    :host { display: block; min-height: 100vh; }
    .top { display: flex; align-items: center; gap: 1rem; padding: .5rem 1rem; background: var(--primary); color: #fff; position: sticky; top: 0; z-index: 5; }
    .brand { color: #fff; font-weight: 700; text-decoration: none; font-size: 1.1rem; }
    .desktop-nav { display: flex; gap: .1rem; min-width: 0; }
    .desktop-nav a { color: #fff; text-decoration: none; padding: .55rem .6rem; border-radius: 8px; white-space: nowrap; font-size: .95rem; min-height: var(--tap); display: inline-flex; align-items: center; }
    .desktop-nav a:hover { background: rgba(255, 255, 255, .12); }
    .desktop-nav a.active { background: rgba(255, 255, 255, .2); font-weight: 600; }
    .top button { background: transparent; color: #fff; border-color: rgba(255, 255, 255, .7); }
    .top button:hover:not(:disabled) { background: rgba(255, 255, 255, .15); }
    .user { color: #dbe6f2; }
    .badge { display: inline-block; min-width: 1.3rem; margin-left: .35rem; padding: 0 .35rem; border-radius: 999px; background: #c0392b; color: #fff; font-size: .75rem; font-weight: 700; line-height: 1.3rem; text-align: center; }
    main { max-width: 1120px; margin: 0 auto; padding: 1rem; padding-bottom: 5.5rem; }
    .tabbar { display: none; }
    @media (max-width: 1050px) { .user { display: none; } }
    @media (max-width: 900px) {
      .desktop-nav, .user { display: none; }
      .tabbar { display: grid; grid-template-columns: repeat(8, 1fr); position: fixed; bottom: 0; left: 0; right: 0; background: #fff; border-top: 1px solid var(--line); z-index: 5; }
      .tabbar a { display: flex; align-items: center; justify-content: center; min-height: 56px; text-decoration: none; color: var(--muted); font-weight: 600; font-size: .66rem; text-align: center; padding: 0 1px; }
      .tabbar a.active { color: var(--primary); border-top: 3px solid var(--primary); }
    }
  `,
})
export class Shell {
  protected readonly auth = inject(AuthService);
  protected readonly tasks = inject(TaskService);

  constructor() {
    // load once and again after every navigation, so a task that appeared at midnight shows up soon
    void this.tasks.refresh();
    inject(Router).events.pipe(filter((e) => e instanceof NavigationEnd), takeUntilDestroyed())
      .subscribe(() => void this.tasks.refresh());
  }
}
