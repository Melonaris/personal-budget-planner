import { bootstrapApplication } from '@angular/platform-browser';
import { appConfig } from './app/app.config';
import { App } from './app/app';
import { followHue } from './app/ui/tab-icon';

followHue();

bootstrapApplication(App, appConfig)
  .catch((err) => console.error(err));
