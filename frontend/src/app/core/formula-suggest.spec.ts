import { describe, expect, it } from 'vitest';
import { FormulaVariable, formulaLines, insertVariable, suggest, toVariable, wordAt } from './formula-suggest';

const v = (variable: string, type: FormulaVariable['type'] = 'ITEM'): FormulaVariable =>
  ({ variable, type, label: variable, id: 1, groupId: 1, value: 10 });
const all = [v('abos', 'GROUP'), v('handy_abo'), v('miete'), v('mobilitaet', 'GROUP'), v('netto', 'INCOME')];

describe('formula suggestions', () => {
  it('turns typed text into the spelling of variables', () => {
    expect(toVariable('Mobilität')).toBe('mobilitaet');
    expect(toVariable('Handy Abo')).toBe('handy_abo');
    expect(toVariable('Café')).toBe('cafe');
  });

  it('finds the word at the cursor', () => {
    expect(wordAt('200 - ab', 8)).toEqual({ start: 6, end: 8, word: 'ab' });
    expect(wordAt('miete + abo', 2)).toEqual({ start: 0, end: 5, word: 'miete' });
    expect(wordAt('200 - ', 6)).toEqual({ start: 6, end: 6, word: '' });
    expect(wordAt('Mobilit', 7).word).toBe('Mobilit');
  });

  it('lists names that start with the word first, then those that contain it', () => {
    expect(suggest(all, 'ab').map((x) => x.variable)).toEqual(['abos', 'handy_abo']);
    expect(suggest(all, 'Mobilit').map((x) => x.variable)).toEqual(['mobilitaet']);
    expect(suggest(all, 'net').map((x) => x.variable)).toEqual(['netto']);
    expect(suggest(all, '').length).toBe(5);
    expect(suggest(all, 'x')).toEqual([]);
  });

  it('offers nothing for numbers and for a name that is complete', () => {
    expect(suggest(all, '200')).toEqual([]);
    expect(suggest(all, 'miete')).toEqual([]);
    expect(suggest(all, 'abo').map((x) => x.variable)).toEqual(['abos', 'handy_abo']);
  });

  it('puts the variable in place of the word', () => {
    expect(insertVariable('200 - ab * 2', 6, 8, 'abos')).toEqual({ text: '200 - abos * 2', caret: 10 });
  });

  it('breaks a formula before every + and − outside brackets', () => {
    expect(formulaLines('netto_nach_steuern * 0.1 - miete / 4 + abo'))
      .toEqual(['netto_nach_steuern * 0.1', '- miete / 4', '+ abo']);
    expect(formulaLines('(miete + abo) * 2 - -5')).toEqual(['(miete + abo) * 2', '- -5']);
    expect(formulaLines('-5 + abo')).toEqual(['-5', '+ abo']);
    expect(formulaLines('abos')).toEqual(['abos']);
  });
});
