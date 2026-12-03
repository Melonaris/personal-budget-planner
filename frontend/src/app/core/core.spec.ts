import { ChfPipe, PctPipe } from './chf.pipe';
import { parseTaxRows } from '../pages/budget/tax-dialog';

describe('parseTaxRows', () => {
  it('reads semicolon, tab, space and comma separated rows', () => {
    expect(parseTaxRows('1000;10\n2000\t20\n3000 30\n4000,40')).toEqual([
      { income: 1000, tax: 10 },
      { income: 2000, tax: 20 },
      { income: 3000, tax: 30 },
      { income: 4000, tax: 40 },
    ]);
  });

  it("ignores Swiss thousands separators, blank lines and header text", () => {
    expect(parseTaxRows("Einkommen;Steuer\n\n72'000;5’400.50\r\n")).toEqual([{ income: 72000, tax: 5400.5 }]);
  });

  it('returns nothing for garbage', () => {
    expect(parseTaxRows('abc\n12')).toEqual([]);
  });
});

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
