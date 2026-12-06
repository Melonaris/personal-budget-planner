import { ChfPipe, PctPipe } from './chf.pipe';

describe('ChfPipe / PctPipe', () => {
  it('formats money with two decimals', () => {
    expect(new ChfPipe().transform(5)).toMatch(/^5\.00$/);
    expect(new ChfPipe().transform(1234.5)).toContain('234.50');
  });

  it('returns empty text for null', () => {
    expect(new ChfPipe().transform(null)).toBe('');
    expect(new PctPipe().transform(undefined)).toBe('');
  });

  it('formats a fraction as percent', () => {
    expect(new PctPipe().transform(0.053)).toBe('5.3 %');
  });
});
