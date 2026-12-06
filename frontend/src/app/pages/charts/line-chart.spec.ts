import { TestBed } from '@angular/core/testing';
import { LineChart } from './line-chart';

describe('LineChart axis labels', () => {
  it('ends the last label at the right edge instead of cutting it off', () => {
    const f = TestBed.createComponent(LineChart);
    const x0 = 2026 * 12 + 6;
    f.componentRef.setInput('series', [{ name: 'Stand', color: '#000', parts: [
      { points: [{ x: x0, y: 1 }, { x: x0 + 5, y: 2 }], dashed: false }] }]);
    f.detectChanges();
    const texts = Array.from((f.nativeElement as HTMLElement).querySelectorAll('text.tick'))
      .filter((t) => /\d{2}$/.test(t.textContent ?? '') && !/\d{3}/.test((t.textContent ?? '').replace(/\D+/g, '').slice(0, 3)));
    const anchors = texts.map((t) => t.getAttribute('text-anchor'));
    expect(anchors[anchors.length - 1]).toBe('end');
  });
});
