/** A warning code of the backend, optionally with a parameter ("TAX_ESTIMATED:2025"), as translation key + params. */
export function warningParts(code: string): { key: string; params: Record<string, string> } {
  const [name, param] = code.split(':', 2);
  return { key: 'warning.' + name, params: param === undefined ? {} : { value: param } };
}
