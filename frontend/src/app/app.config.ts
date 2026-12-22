import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { provideTranslateHttpLoader } from '@ngx-translate/http-loader';
import { routes } from './app.routes';
import { unauthorizedInterceptor } from './core/unauthorized.interceptor';
import { dataChangeInterceptor } from './core/data-changes';
import { DEV_PROVIDERS } from './sso/dev-login';
import { buildCheckInterceptor } from './sso/build-check';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    ...DEV_PROVIDERS,
    provideRouter(routes),
    // XSRF: Angular reads the XSRF-TOKEN cookie and sends X-XSRF-TOKEN on changing requests by default.
    provideHttpClient(withInterceptors([unauthorizedInterceptor, buildCheckInterceptor, dataChangeInterceptor])),
    // Texts live in public/i18n/<lang>.json. A second language = one more file.
    provideTranslateService({
      loader: provideTranslateHttpLoader({ prefix: '/i18n/', suffix: '.json' }),
      fallbackLang: 'de',
      lang: 'de',
    }),
  ],
};
