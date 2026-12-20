import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe } from '@ngx-translate/core';
import { AuthService } from '../core/auth.service';
import { AppFooter } from '../ui/app-footer';
import { DEV_LOGIN } from './dev-login.token';

/** DEV BUILD ONLY (dev-login.dev.ts): the dev login's page. Production logs in at the SSO service. */
@Component({
  selector: 'app-dev-login',
  imports: [AppFooter, ReactiveFormsModule, TranslatePipe],
  template: `
    <main class="wrap">
      <form class="card stack" [formGroup]="form" (ngSubmit)="submit()">
        <h1>{{ 'app.title' | translate }}</h1>
        <label>
          {{ 'login.password' | translate }}
          <input type="password" formControlName="password" autocomplete="current-password" autofocus />
        </label>
        @if (error(); as e) { <div class="banner error" role="alert">{{ 'login.' + e | translate }}</div> }
        <button type="submit" [disabled]="form.invalid || busy()">{{ 'login.submit' | translate }}</button>
        <p class="muted small">Dev login: demo-normal / demo-full</p>
      </form>
    </main>
    <app-footer />
  `,
  styles: `
    :host { display: flex; flex-direction: column; min-height: 100vh; }
    .wrap { flex: 1; display: grid; place-items: center; padding: 1rem; }
    form { width: min(380px, 100%); }
  `,
})
export class DevLoginPage {
  private readonly devLogin = inject(DEV_LOGIN);
  private readonly auth = inject(AuthService);
  protected readonly error = signal<'wrong' | 'error' | null>(null);
  protected readonly busy = signal(false);
  protected readonly form = inject(FormBuilder).nonNullable.group({
    password: ['', Validators.required],
  });

  async submit(): Promise<void> {
    this.busy.set(true);
    this.error.set(null);
    try {
      if (await this.devLogin?.login(this.form.controls.password.value)) {
        // a full page load: the local proxy then serves the build of the session's mode, like nginx in production
        window.location.assign('/budget');
        this.auth.started();
      } else {
        this.error.set('wrong');
        this.form.reset();
      }
    } catch {
      this.error.set('error');
    } finally {
      this.busy.set(false);
    }
  }
}
