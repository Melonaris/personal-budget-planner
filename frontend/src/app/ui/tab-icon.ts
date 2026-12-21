import { LOGO_RADIUS, LOGO_SYMBOL_TRANSFORM, WALLET_PATH } from './wallet';

/**
 * The tab icon in the app's color: the logo, a white wallet on a rounded square filled from --hue (/_sso/theme.css),
 * grey without one. favicon.ico is the static, grey version of it; a file cannot follow the hue.
 */
export function tabIconUrl(hue: string): string {
  const n = hue.trim() === '' ? NaN : Number(hue);
  const fill = n >= 0 && n <= 360 ? `oklch(54% 0.13 ${n})` : 'oklch(54% 0 0)';
  const svg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256">'
    + `<rect width="256" height="256" rx="${LOGO_RADIUS}" fill="${fill}"/>`
    + `<path fill="#fff" transform="${LOGO_SYMBOL_TRANSFORM}" d="${WALLET_PATH}"/></svg>`;
  return 'data:image/svg+xml,' + encodeURIComponent(svg);
}

function setTabIcon(doc: Document): void {
  const link = doc.createElement('link');
  link.rel = 'icon';
  link.type = 'image/svg+xml';
  link.href = tabIconUrl(getComputedStyle(doc.documentElement).getPropertyValue('--hue'));
  doc.querySelectorAll('link[rel~="icon"]').forEach((old) => old.remove());
  doc.head.appendChild(link);
}

/** Sets the icon now, and again when theme.css has loaded or failed, if it was still on its way. */
export function followHue(doc: Document = document): void {
  const theme = doc.querySelector('link[href="/_sso/theme.css"]');
  theme?.addEventListener('load', () => setTabIcon(doc));
  theme?.addEventListener('error', () => setTabIcon(doc));
  setTabIcon(doc);
}
