/** A warning code of the backend, optionally with a parameter ("TAX_ESTIMATED:2025"), as translation key + params. */
export function warningParts(code: string): { key: string; params: Record<string, string> } {
  const [name, param] = code.split(':', 2);
  // an amount of money reads better with the Swiss thousands separator: 600’000
  const value = name === 'WEALTH_TAX_CALCULATED' && param !== undefined ? Number(param).toLocaleString('de-CH') : param;
  return { key: 'warning.' + name, params: value === undefined ? {} : { value } };
}
