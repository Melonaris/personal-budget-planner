import { Provider } from '@angular/core';
import { Routes } from '@angular/router';

// Release build: no login of its own, the SSO service does it. The "development" and "local" configurations replace
// this file with dev-login.dev.ts (angular.json, fileReplacements); the frontend Dockerfile fails if the dev login ends
// up in a release.
export const DEV_ROUTES: Routes = [];
export const DEV_PROVIDERS: Provider[] = [];
