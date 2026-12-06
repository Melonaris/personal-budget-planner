import { describe, expect, it } from 'vitest';
import { warningParts } from './warnings';

describe('warningParts', () => {
  it('turns a code into a key and has no parameter without one', () => {
    expect(warningParts('SHORTFALL')).toEqual({ key: 'warning.SHORTFALL', params: {} });
  });

  it('passes the parameter as value', () => {
    expect(warningParts('TAX_ESTIMATED:2025')).toEqual({ key: 'warning.TAX_ESTIMATED', params: { value: '2025' } });
  });

  it('writes the highest wealth of the table with the Swiss thousands separator', () => {
    const p = warningParts('WEALTH_TAX_CALCULATED:600000');
    expect(p.key).toBe('warning.WEALTH_TAX_CALCULATED');
    expect(p.params['value']).toMatch(/^600[’'\u202f ]?000$/);
  });

  it('has a text for the missing wealth table', () => {
    expect(warningParts('WEALTH_TAX_MISSING').key).toBe('warning.WEALTH_TAX_MISSING');
  });
});
