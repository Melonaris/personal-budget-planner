import { followHue, tabIconUrl } from './tab-icon';

describe('tab icon', () => {
  const svg = (hue: string) => decodeURIComponent(tabIconUrl(hue));

  it('takes the hue', () => {
    expect(svg(' 155')).toContain('fill="oklch(54% 0.13 155)"');
    expect(svg('0')).toContain('fill="oklch(54% 0.13 0)"');
  });

  it('is grey without a valid hue', () => {
    for (const hue of ['', 'green', '-1', '361']) {
      expect(svg(hue)).toContain('fill="oklch(54% 0 0)"');
    }
  });

  it('replaces the icon links, and again once theme.css is there', () => {
    const doc = document.implementation.createHTMLDocument();
    doc.head.innerHTML = '<link rel="icon" href="favicon.ico"><link rel="stylesheet" href="/_sso/theme.css">';
    followHue(doc);
    doc.querySelector('link[rel="stylesheet"]')!.dispatchEvent(new Event('load'));
    const icons = doc.querySelectorAll('link[rel="icon"]');
    expect(icons.length).toBe(1);
    expect(icons[0].getAttribute('href')).toContain('data:image/svg+xml,');
  });
});
