import { Routes } from '@angular/router';
import { authGuard } from './core/auth.service';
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
      { path: 'budget', loadComponent: () => import('./pages/budget/budget').then((m) => m.BudgetPage) },
      { path: 'kredite', loadComponent: () => import('./pages/credits/credits').then((m) => m.CreditsPage) },
      { path: 'konten', loadComponent: () => import('./pages/accounts/accounts').then((m) => m.AccountsPage) },
      { path: 'lohn', loadComponent: () => import('./pages/salary/salary').then((m) => m.SalaryPage) },
      { path: 'diagramme', loadComponent: () => import('./pages/charts/charts').then((m) => m.ChartsPage) },
      { path: 'aufgaben', loadComponent: () => import('./pages/tasks').then((m) => m.TasksPage) },
      { path: 'vergleich', loadComponent: () => import('./pages/compare').then((m) => m.ComparePage) },
      { path: 'changelog', loadComponent: () => import('./pages/changelog').then((m) => m.ChangelogPage) },
      { path: 'einstellungen', loadComponent: () => import('./pages/settings').then((m) => m.SettingsPage) },
    ],
  },
  { path: '**', redirectTo: '' },
];
