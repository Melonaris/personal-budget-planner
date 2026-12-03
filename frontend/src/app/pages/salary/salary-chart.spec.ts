import { stepChart } from './salary-chart';

describe('stepChart', () => {
  it('returns nothing for an empty log', () => {
    expect(stepChart([], 600, 220)).toBeNull();
  });

  it('puts the lowest gross at the bottom and the highest at the top', () => {
    const g = stepChart([{ date: '2024-01-01', gross: 5000 }, { date: '2025-01-01', gross: 6000 }], 600, 220)!;
    expect(g.min).toBe(5000);
    expect(g.max).toBe(6000);
    expect(g.points[0].y).toBeGreaterThan(g.points[1].y); // SVG y grows downwards
    expect(g.points[0].x).toBeLessThan(g.points[1].x);
  });

  it('draws a step line: horizontal first, then vertical at the change', () => {
    const g = stepChart([{ date: '2024-01-01', gross: 5000 }, { date: '2025-01-01', gross: 6000 }], 600, 220)!;
    expect(g.path.startsWith('M ')).toBe(true);
    expect(g.path).toContain(' H ');
    expect(g.path).toContain(' V ');
  });

  it('keeps a single entry in the middle of the height', () => {
    const g = stepChart([{ date: '2024-01-01', gross: 5000 }], 600, 220)!;
    expect(g.points[0].y).toBe(110);
  });
});
