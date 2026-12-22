import { Routes } from '@angular/router';
import { authGuard } from './core/auth.service';
import { PAGES } from './core/tab-layout';
import { DEV_ROUTES } from './sso/dev-login';

export const routes: Routes = [
  // the dev build's login page (/login); none in a release, where the SSO service logs you in
  ...DEV_ROUTES,
  {
    path: '',
    loadComponent: () => import('./pages/shell').then((m) => m.Shell),
    canActivate: [authGuard],
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'budget' },
      // the shell shows them in tabs (Workspace), so there is no component to load here
      ...PAGES.map((path) => ({ path, children: [] })),
    ],
  },
  { path: '**', redirectTo: '' },
];
