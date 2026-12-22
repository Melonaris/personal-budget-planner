import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { Task } from '../core/models';
import { TabContext } from '../core/tab-context';
import { TaskService, taskLinks, taskParams } from '../core/tasks';

/** "Aufgaben": things the app asks you to do (for example the year-end check on 31 December). */
@Component({
  selector: 'app-tasks',
  imports: [TranslatePipe, RouterLink],
  template: `
    <h1>{{ 'tasks.title' | translate }}</h1>

    <section class="card stack" aria-labelledby="open-h">
      <h2 id="open-h">{{ 'tasks.open' | translate }}</h2>
      @for (t of tasks.overview().open; track t.id) {
        <article class="task stack">
          <h3>{{ 'tasks.' + t.kind + '.title' | translate: params(t) }}</h3>
          <p class="muted small">{{ 'tasks.dueOn' | translate: { date: t.dueOn } }}</p>
          <p>{{ 'tasks.' + t.kind + '.text' | translate: params(t) }}</p>
          <div class="row">
            @for (l of links(t); track l.path) {
              <a class="button secondary" [routerLink]="l.path">{{ l.labelKey | translate }}</a>
            }
            <span class="grow"></span>
            <button type="button" (click)="tasks.setDone(t, true)">{{ 'tasks.markDone' | translate }}</button>
          </div>
        </article>
      } @empty {
        <p class="muted">{{ 'tasks.none' | translate }}</p>
      }
    </section>

    @if (tasks.overview().done.length > 0) {
      <section class="card stack" aria-labelledby="done-h">
        <h2 id="done-h">{{ 'tasks.done' | translate }}</h2>
        @for (t of tasks.overview().done; track t.id) {
          <div class="row done">
            <span class="grow">{{ 'tasks.' + t.kind + '.title' | translate: params(t) }}</span>
            <button type="button" class="secondary" (click)="tasks.setDone(t, false)">{{ 'tasks.reopen' | translate }}</button>
          </div>
        }
      </section>
    }
  `,
  styles: `
    .task { padding: .75rem 0; border-bottom: 1px solid var(--line); }
    .task:last-child { border-bottom: none; }
    .done { padding: .4rem 0; border-bottom: 1px solid var(--line); color: var(--muted); }
    a.button { display: inline-flex; align-items: center; min-height: var(--tap); padding: 0 .9rem; border: 1px solid var(--line); border-radius: 8px; text-decoration: none; color: var(--primary); font-weight: 600; }
  `,
})
export class TasksPage {
  protected readonly tasks = inject(TaskService);
  protected readonly params = taskParams;

  constructor() {
    inject(TabContext).onStale(() => this.tasks.refresh());
    void this.tasks.refresh();
  }

  protected links(t: Task) {
    return taskLinks(t.kind);
  }
}
