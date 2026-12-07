import { TestBed } from '@angular/core/testing';
import { bookingSteps, dayX } from './chart-geometry';
import { LineChart } from './line-chart';

describe('LineChart axis labels', () => {
  it('keeps the last label centred under its point, with room to the right', () => {
    const f = TestBed.createComponent(LineChart);
    const x0 = 2026 * 12 + 6;
    f.componentRef.setInput('series', [{ name: 'Stand', color: '#000', parts: [
      { points: [{ x: x0, y: 1 }, { x: x0 + 5, y: 2 }], dashed: false }] }]);
    f.detectChanges();
    const texts = Array.from((f.nativeElement as HTMLElement).querySelectorAll('text.tick'))
      .filter((t) => /\d{2}$/.test(t.textContent ?? '') && !/\d{3}/.test((t.textContent ?? '').replace(/\D+/g, '').slice(0, 3)));
    const anchors = texts.map((t) => t.getAttribute('text-anchor'));
    expect(anchors[anchors.length - 1]).toBe('middle');
  });
});

describe('LineChart hover', () => {
  it('snaps to the balance after a step, never to the corner before it', () => {
    const f = TestBed.createComponent(LineChart);
    // a withdrawal at x = 10: down from 100 to 40
    const { points } = bookingSteps([
      { entryDate: '2026-01-01', amount: 100, kind: 'OPENING' },
      { entryDate: '2026-03-31', amount: -60, kind: 'WITHDRAWAL' },
    ], dayX('2026-03-31'));
    f.componentRef.setInput('series', [{ name: 'Stand', color: '#000', parts: [{ points, dashed: false }] }]);
    const chart = f.componentInstance as unknown as { hover: { set(x: number): void }; hoverValues(): { value: number }[] };
    // just left of the step, where the upper corner is nearest
    chart.hover.set(dayX('2026-03-31') - 0.0001);
    expect(chart.hoverValues().map((v) => v.value)).toEqual([40]);
  });
});
