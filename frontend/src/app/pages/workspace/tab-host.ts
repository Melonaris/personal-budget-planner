import { CdkScrollable } from '@angular/cdk/scrolling';
import { NgComponentOutlet } from '@angular/common';
import { Component, OnInit, Type, effect, inject, input, output, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { TranslatePipe } from '@ngx-translate/core';
import { debounceTime, filter } from 'rxjs';
import { DataChanges } from '../../core/data-changes';
import { TAB_PROVIDERS, TabContext } from '../../core/tab-context';
import { Page, Tab } from '../../core/tab-layout';

const LOADERS: Record<Page, () => Promise<Type<unknown>>> = {
  budget: () => import('../budget/budget').then((m) => m.BudgetPage),
  kredite: () => import('../credits/credits').then((m) => m.CreditsPage),
  lohn: () => import('../salary/salary').then((m) => m.SalaryPage),
  aufgaben: () => import('../tasks').then((m) => m.TasksPage),
  konten: () => import('../accounts/accounts').then((m) => m.AccountsPage),
  diagramme: () => import('../charts/charts').then((m) => m.ChartsPage),
  vergleich: () => import('../compare').then((m) => m.ComparePage),
  changelog: () => import('../changelog').then((m) => m.ChangelogPage),
  einstellungen: () => import('../settings').then((m) => m.SettingsPage),
};

/**
 * The page of one tab. It is made when the tab is first shown and then stays, so folded groups or the forecast month
 * are still there when you come back or move the tab to another column.
 */
@Component({
  selector: 'app-tab-host',
  imports: [NgComponentOutlet, TranslatePipe],
  providers: TAB_PROVIDERS,
  // next to others the column scrolls (workspace.scss): dragging a row must follow that
  hostDirectives: [CdkScrollable],
  template: `
    <div class="inner">
      @if (page(); as p) { <ng-container *ngComponentOutlet="p" /> }
      @if (failed()) { <p class="banner error" role="alert">{{ 'tabs.loadFailed' | translate }}</p> }
    </div>
  `,
  styles: `
    /* pages lay themselves out by the width of their column (@container), not of the window */
    :host { display: block; min-width: 0; container-type: inline-size; isolation: isolate; }
    :host([hidden]) { display: none; }
    .inner { max-width: 1120px; margin: 0 auto; padding: 1rem; }
  `,
})
export class TabHost implements OnInit {
  readonly tab = input.required<Tab>();
  readonly shown = input.required<boolean>();
  readonly focused = input.required<boolean>();
  readonly refChange = output<number | null>();

  protected readonly page = signal<Type<unknown> | null>(null);
  protected readonly failed = signal(false);
  private readonly context = inject(TabContext);
  private loading = false;

  constructor() {
    effect(() => this.context.focused.set(this.focused()));
    effect(() => {
      const ref = this.context.ref();
      if (ref !== null) { untracked(() => this.refChange.emit(ref)); }
    });
    effect(() => {
      if (!this.shown()) { return; }
      untracked(() => {
        // like opening the page anew: other windows or devices may have changed something meanwhile
        if (this.page()) { this.context.reload(); } else { void this.load(); }
      });
    });
    inject(DataChanges).changed.pipe(
      filter((source) => source !== this.tab().id), debounceTime(150), filter(() => this.shown()), takeUntilDestroyed(),
    ).subscribe(() => this.context.reload());
  }

  ngOnInit(): void {
    this.context.id.set(this.tab().id);
    this.context.ref.set(this.tab().ref);
    this.context.focused.set(this.focused());
  }

  private async load(): Promise<void> {
    if (this.loading) { return; }
    this.loading = true;
    this.failed.set(false);
    try {
      this.page.set(await LOADERS[this.tab().page]());
    } catch {
      this.failed.set(true);
    }
    this.loading = false;
  }
}
