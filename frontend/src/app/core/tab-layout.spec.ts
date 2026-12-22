import { describe, expect, it } from 'vitest';
import { Layout, activeTab, addTab, closeTab, dropZone, focusedColumn, initialLayout, moveTab, openPage, parseLayout, resize, setRef } from './tab-layout';

/** "budget lohn* | kredite*": the tabs of each column, the shown one with a star. */
const text = (l: Layout) => l.columns.map((c) => c.tabs.map((t) => t.page + (t.ref ?? '') + (t.id === c.active ? '*' : '')).join(' ')).join(' | ');
const sizes = (l: Layout) => l.columns.map((c) => c.size);
const id = (l: Layout, page: string, ref: number | null = null) =>
  l.columns.flatMap((c) => c.tabs).find((t) => t.page === page && (ref === null || t.ref === ref))!.id;

/** budget1, budget2 and lohn7 in one column. */
function three(): Layout {
  let l = setRef(initialLayout(), 2, 1);
  l = addTab(l, 1, 'budget', 2);
  return addTab(l, 1, 'lohn', 7);
}

describe('tab layout', () => {
  it('a menu page opens once per column and is shown again after that', () => {
    let l = openPage(initialLayout(), 'lohn');
    expect(text(l)).toBe('budget lohn*');
    l = openPage(l, 'budget');
    expect(text(l)).toBe('budget* lohn');
    expect(openPage(l, 'budget')).toBe(l);
  });

  it('stays on the shown budget when "Budget" is picked, even if it is not the first', () => {
    const l = moveTab(three(), id(three(), 'lohn'), 1, 'right');
    const back = { ...l, focus: 1 };
    expect(text(openPage(back, 'budget'))).toBe('budget1 budget2* | lohn7*');
  });

  it('Kredite and Aufgaben are never open twice, budgets can be', () => {
    let l = addTab(three(), 1, 'kredite');
    l = moveTab(l, id(l, 'kredite'), 1, 'right');
    l = addTab(l, 1, 'kredite');
    expect(text(l)).toBe('budget1 budget2 lohn7* | kredite*');
    expect(activeTab(focusedColumn(l)).page).toBe('kredite');
    expect(text(addTab(l, 1, 'budget', 1))).toBe('budget1 budget2 lohn7 budget1* | kredite*');
  });

  it('a tab dropped on a side opens an equally wide column', () => {
    let l = three();
    l = moveTab(l, id(l, 'budget', 2), 1, 'right');
    expect(text(l)).toBe('budget1 lohn7* | budget2*');
    l = resize(l, 1, 0.2);
    l = moveTab(l, id(l, 'lohn'), 1, 'left');
    expect(text(l)).toBe('lohn7* | budget1* | budget2*');
    expect(sizes(l)).toEqual([1, 1, 1]);
  });

  it('allows three columns: a fourth tab can only join one', () => {
    let l = addTab(three(), 1, 'kredite');
    l = moveTab(l, id(l, 'budget', 2), 1, 'right');
    l = moveTab(l, id(l, 'lohn'), 1, 'right');
    const target = l.columns[2].id;
    expect(dropZone(l, id(l, 'kredite'), target, 'right')).toBe('in');
    l = moveTab(l, id(l, 'kredite'), target, 'right');
    expect(l.columns).toHaveLength(3);
    expect(text(l)).toBe('budget1* | lohn7* | budget2 kredite*');
  });

  it('changing only the order of the columns keeps their widths', () => {
    let l = three();
    l = moveTab(l, id(l, 'budget', 2), 1, 'right');
    l = moveTab(l, id(l, 'lohn'), 1, 'right');
    l = resize(l, 1, 0.1);
    const wide = l.columns[0].size;
    l = moveTab(l, id(l, 'budget', 1), l.columns[2].id, 'right');
    expect(text(l)).toBe('lohn7* | budget2* | budget1*');
    expect(l.columns[2].size).toBe(wide);
  });

  it('dropping a tab where it already is changes nothing', () => {
    const l = initialLayout();
    expect(moveTab(l, 2, 1, 'right')).toBe(l);
    expect(moveTab(three(), id(three(), 'lohn'), 1, 'in')).toEqual(three());
  });

  it('closing the last tab of a column closes the column, closing the very last one shows the budget', () => {
    let l = three();
    l = moveTab(l, id(l, 'lohn'), 1, 'right');
    l = resize(l, 1, 0.1);
    l = closeTab(l, id(l, 'lohn'));
    expect(text(l)).toBe('budget1 budget2*');
    expect(sizes(l)).toEqual([1]);
    expect(l.focus).toBe(1);
    l = closeTab(l, id(l, 'budget', 2));
    l = closeTab(l, id(l, 'budget', 1));
    expect(text(l)).toBe('budget*');
  });

  it('columns cannot be dragged narrower than the minimum', () => {
    let l = three();
    l = moveTab(l, id(l, 'lohn'), 1, 'right');
    expect(sizes(resize(l, 1, 5, 0.25))[1]).toBeCloseTo(0.5);
    expect(sizes(resize(l, 1, 0.3, 0.6))).toEqual([1, 1]); // no room: equally wide
    expect(sizes(resize(l, 1, -5, 0.25))[0]).toBeCloseTo(0.5);
  });

  it('on narrow screens a page is found in every column', () => {
    let l = three();
    l = moveTab(l, id(l, 'lohn'), 1, 'right');
    l = openPage({ ...l, focus: 1 }, 'lohn', true);
    expect(l.columns.flatMap((c) => c.tabs)).toHaveLength(3);
    expect(activeTab(focusedColumn(l)).page).toBe('lohn');
  });

  it('is read back from its stored form, without pages that no longer exist', () => {
    let l = three();
    l = resize(moveTab(l, id(l, 'lohn'), 1, 'right'), 1, 0.1);
    const back = parseLayout(JSON.stringify(l))!;
    expect(text(back)).toBe(text(l));
    expect(sizes(back)).toEqual(sizes(l));
    expect(activeTab(focusedColumn(back)).page).toBe('lohn');
    expect(text(parseLayout(JSON.stringify(l).replaceAll('"lohn"', '"weg"'))!)).toBe('budget1 budget2*');
    for (const bad of [null, '', '{', '{}', '[]', '{"columns":[]}', '{"columns":[{}]}']) { expect(parseLayout(bad)).toBeNull(); }
  });
});
