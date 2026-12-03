import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ApiService } from './api.service';
import { Task, TaskOverview } from './models';

/** Where a task sends the user: a page and the translation key of the link text. */
export interface TaskLink { path: string; labelKey: string }

/** Links per kind of task. A new kind of task only needs an entry here and texts in the translation file. */
const LINKS: Record<string, TaskLink[]> = {
  YEAR_END_CHECK: [
    { path: '/diagramme', labelKey: 'tasks.linkLedger' },
    { path: '/einstellungen', labelKey: 'tasks.linkWealth' },
  ],
};

export function taskLinks(kind: string): TaskLink[] {
  return LINKS[kind] ?? [];
}

/** Translation parameters of a task: its year and the year after (the tax year that uses the year-end values). */
export function taskParams(task: Task): { year: number; next: number } {
  return { year: task.year, next: task.year + 1 };
}

/** The task list, shared by the task page and the badge in the navigation. */
@Injectable({ providedIn: 'root' })
export class TaskService {
  private readonly api = inject(ApiService);
  readonly overview = signal<TaskOverview>({ open: [], done: [] });
  readonly openCount = computed(() => this.overview().open.length);

  async refresh(): Promise<void> {
    try {
      this.overview.set(await firstValueFrom(this.api.tasks()));
    } catch {
      // not logged in or backend down: the badge simply stays as it was
    }
  }

  async setDone(task: Task, done: boolean): Promise<void> {
    await firstValueFrom(done ? this.api.completeTask(task.id) : this.api.reopenTask(task.id));
    await this.refresh();
  }
}
