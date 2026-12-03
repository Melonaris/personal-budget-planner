import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { AuthService } from '../core/auth.service';

@Component({
  selector: 'app-login',
  imports: [ReactiveFormsModule, TranslatePipe],
  template: `
    <main class="wrap">
      <form class="card stack" [formGroup]="form" (ngSubmit)="submit()">
        <h1>{{ 'app.title' | translate }}</h1>
        <label>
          {{ 'login.username' | translate }}
          <input formControlName="username" autocomplete="username" autofocus />
        </label>
        <label>
          {{ 'login.password' | translate }}
          <input type="password" formControlName="password" autocomplete="current-password" />
        </label>
        @if (failed()) { <div class="banner error" role="alert">{{ 'login.failed' | translate }}</div> }
        <button type="submit" [disabled]="form.invalid || busy()">{{ 'login.submit' | translate }}</button>
      </form>
    </main>
  `,
  styles: `
    .wrap { min-height: 100vh; display: grid; place-items: center; padding: 1rem; }
    form { width: min(380px, 100%); }
  `,
})
export class LoginPage {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  protected readonly failed = signal(false);
  protected readonly busy = signal(false);
  protected readonly form = inject(FormBuilder).nonNullable.group({
    username: ['', Validators.required],
    password: ['', Validators.required],
  });

  async submit(): Promise<void> {
    this.busy.set(true);
    this.failed.set(false);
    try {
      await this.auth.login(this.form.controls.username.value, this.form.controls.password.value);
      await this.router.navigate(['/budget']);
    } catch {
      this.failed.set(true);
    } finally {
      this.busy.set(false);
    }
  }
}
