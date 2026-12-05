import { Directive, Injector, inject } from '@angular/core';

/**
 * Hands out the injector of its element, for `ngTemplateOutlet`: directives inside the template (a drag handle) then
 * find the directives of the place where it is shown (the draggable around it), not of the place where it is written.
 */
@Directive({ selector: '[appElementInjector]', exportAs: 'appElementInjector' })
export class ElementInjector {
  readonly injector = inject(Injector);
}
