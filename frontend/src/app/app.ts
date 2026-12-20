import { Component, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { AuthService } from './core/auth.service';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, TranslatePipe],
  template: `
    @if (auth.ssoBroken()) {
      <main class="sso-broken" role="alert"><p>{{ 'sso.broken' | translate }}</p></main>
    } @else {
      <router-outlet />
    }
  `,
  styles: `.sso-broken { display: grid; place-items: center; min-height: 100vh; padding: 1rem; }`,
})
export class App {
  protected readonly auth = inject(AuthService);
}
