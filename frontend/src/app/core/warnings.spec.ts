import { warningParts } from './warnings';

describe('warningParts', () => {
  it('uses the code as key when there is no parameter', () => {
    expect(warningParts('TAX_ABOVE_TABLE')).toEqual({ key: 'warning.TAX_ABOVE_TABLE', params: {} });
  });

  it('splits the parameter after the colon', () => {
    expect(warningParts('TAX_ESTIMATED:2025')).toEqual({ key: 'warning.TAX_ESTIMATED', params: { value: '2025' } });
  });
});
