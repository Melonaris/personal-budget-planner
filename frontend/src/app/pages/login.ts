import { Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { AppFooter } from '../ui/app-footer';

@Component({
  selector: 'app-login',
  imports: [AppFooter, ReactiveFormsModule, TranslatePipe],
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
        @if (demo()) {
          <div class="demo">
            <button type="button" class="secondary" (click)="demoLogin(true)" [disabled]="busy()">{{ 'login.demoEmpty' | translate }}</button>
            <button type="button" class="secondary" (click)="demoLogin(false)" [disabled]="busy()">{{ 'login.demoData' | translate }}</button>
          </div>
          <p class="muted small">{{ 'login.demoHint' | translate }}</p>
        }
      </form>
    </main>
    <app-footer />
  `,
  styles: `
    :host { display: flex; flex-direction: column; min-height: 100vh; }
    .wrap { flex: 1; display: grid; place-items: center; padding: 1rem; }
    form { width: min(380px, 100%); }
    .demo { display: grid; grid-template-columns: 1fr 1fr; gap: .5rem; }
  `,
})
export class LoginPage implements OnInit {
  private readonly api = inject(ApiService);
  /** true only when the server runs in demo mode */
  protected readonly demo = signal(false);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  protected readonly failed = signal(false);
  protected readonly busy = signal(false);
  protected readonly form = inject(FormBuilder).nonNullable.group({
    username: ['', Validators.required],
    password: ['', Validators.required],
  });

  async ngOnInit(): Promise<void> {
    try {
      this.demo.set((await firstValueFrom(this.api.authMode())).demo);
    } catch {
      this.demo.set(false);
    }
  }

  async demoLogin(empty: boolean): Promise<void> {
    this.busy.set(true);
    this.failed.set(false);
    try {
      await this.auth.demoLogin(empty);
      await this.router.navigate(['/budget']);
    } catch {
      this.failed.set(true);
    } finally {
      this.busy.set(false);
    }
  }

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
