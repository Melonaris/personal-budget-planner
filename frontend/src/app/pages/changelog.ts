import { Component, signal } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { ChangelogVersion, loadChangelog } from '../core/changelog';

/** "Änderungen": what is new in each version, from CHANGELOG.md (the footer's version links here). */
@Component({
  selector: 'app-changelog',
  imports: [TranslatePipe],
  template: `
    <h1>{{ 'changelog.title' | translate }}</h1>
    @if (failed()) {
      <p class="muted">{{ 'changelog.unavailable' | translate }}</p>
    }
    @for (v of versions(); track v.version) {
      <section class="card stack" [attr.aria-labelledby]="'v-' + v.version">
        <h2 id="v-{{ v.version }}">v{{ v.version }} <span class="muted small">{{ v.date }}</span></h2>
        @for (s of v.sections; track s.title) {
          <h3>{{ s.title }}</h3>
          <ul>
            @for (item of s.items; track $index) {
              <li>{{ item }}</li>
            }
          </ul>
        }
      </section>
    }
  `,
})
export class ChangelogPage {
  protected readonly versions = signal<ChangelogVersion[]>([]);
  protected readonly failed = signal(false);

  constructor() {
    loadChangelog().then(
      (v) => this.versions.set(v),
      () => this.failed.set(true),
    );
  }
}
