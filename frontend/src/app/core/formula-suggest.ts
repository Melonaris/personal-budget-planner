/**
 * Suggestions for the formula field: the variables of the budget that fit the word at the cursor.
 * How a name becomes a variable is decided by the backend (calc/Formula.java); here only what is typed is matched.
 */

/** A variable a formula can use. id and groupId are set for groups and positions; value is per month (null = unknown). */
export interface FormulaVariable {
  variable: string;
  type: 'GROUP' | 'ITEM' | 'INCOME';
  /** the name as written ("Handy Abo"), or the translation key of an income variable */
  label: string;
  id: number | null;
  groupId: number | null;
  value: number | null;
}

/** Like the backend: lowercase, ä ö ü ß as ae oe ue ss, accents dropped, other characters as one "_". */
export function toVariable(text: string): string {
  return text.toLowerCase()
    .replaceAll('ä', 'ae').replaceAll('ö', 'oe').replaceAll('ü', 'ue').replaceAll('ß', 'ss')
    .normalize('NFD').replace(/\p{M}/gu, '')
    .replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '');
}

const WORD = /[\p{L}\p{N}_]/u;

/** The word around the cursor: where it starts and ends in the text. Empty when the cursor is not at a word. */
export function wordAt(text: string, caret: number): { start: number; end: number; word: string } {
  let start = caret;
  while (start > 0 && WORD.test(text[start - 1])) { start--; }
  let end = caret;
  while (end < text.length && WORD.test(text[end])) { end++; }
  return { start, end, word: text.slice(start, end) };
}

/**
 * The variables that fit a typed word: those that start with it first, then those that contain it, each in the
 * order given. A word of digits only is a number, which gets no suggestions; an empty word gets all of them.
 */
export function suggest(variables: FormulaVariable[], word: string, limit = 8): FormulaVariable[] {
  if (/^[0-9]+$/.test(word)) { return []; }
  const typed = toVariable(word);
  const starts = variables.filter((v) => v.variable.startsWith(typed));
  const contains = typed === '' ? [] : variables.filter((v) => !v.variable.startsWith(typed) && v.variable.includes(typed));
  // a word that already is a whole variable needs no list (unless a longer one starts with it)
  const result = [...starts, ...contains].slice(0, limit);
  return result.length === 1 && result[0].variable === typed ? [] : result;
}

/** The text with the word from start to end replaced by the variable, and where the cursor goes: right after it. */
export function insertVariable(text: string, start: number, end: number, variable: string): { text: string; caret: number } {
  return { text: text.slice(0, start) + variable + text.slice(end), caret: start + variable.length };
}

/**
 * A formula as lines for its tooltip: a new line before every + and − that is not inside brackets, so each part
 * that is added or taken away stands on its own line. A sign at the start or after another operator stays (−5).
 */
export function formulaLines(text: string): string[] {
  const lines: string[] = [];
  let depth = 0;
  let current = '';
  let operand = false; // the last thing was a number, a name or ")"
  for (const ch of text) {
    if (ch === '(') { depth++; }
    if (ch === ')') { depth = Math.max(0, depth - 1); }
    if ((ch === '+' || ch === '-' || ch === '−') && depth === 0 && operand && current.trim() !== '') {
      lines.push(current.trim());
      current = '';
    }
    current += ch;
    if (!/\s/.test(ch)) { operand = /[\p{L}\p{N}_.)]/u.test(ch); }
  }
  if (current.trim() !== '') { lines.push(current.trim()); }
  return lines;
}
