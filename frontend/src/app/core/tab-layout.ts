/** The open tabs and the columns they are in. Pure functions: each one returns the new layout. */

/** Every page a tab can show: its path is also its URL. */
export const PAGES = ['budget', 'kredite', 'lohn', 'aufgaben', 'konten', 'diagramme', 'vergleich', 'changelog', 'einstellungen'] as const;
export type Page = (typeof PAGES)[number];

/** Pages that show one of several things (a budget, an employer) can be open more than once, the others only once. */
const SEVERAL: readonly Page[] = ['budget', 'lohn'];

export const MAX_COLUMNS = 3;
/** The narrowest a column can be dragged: the pages are made for phones of about this width. */
export const MIN_COLUMN_PX = 340;

/** ref: the id of the budget or employer the tab shows; null until its page has picked one. */
export interface Tab { id: number; page: Page; ref: number | null }
/** size: the width in relation to the other columns. active: the id of the tab that is shown. */
export interface Column { id: number; size: number; active: number; tabs: Tab[] }
/** focus: the id of the column used last; pages of the menu open there. next: the next free id. */
export interface Layout { columns: Column[]; focus: number; next: number }
/** Where a dragged tab is dropped: into the column, or as a new column on one side of it. */
export type Zone = 'in' | 'left' | 'right';

export function initialLayout(): Layout {
  return { columns: [{ id: 1, size: 1, active: 2, tabs: [{ id: 2, page: 'budget', ref: null }] }], focus: 1, next: 3 };
}

export function focusedColumn(l: Layout): Column {
  return l.columns.find((c) => c.id === l.focus) ?? l.columns[0];
}

export function activeTab(c: Column): Tab {
  return c.tabs.find((t) => t.id === c.active) ?? c.tabs[0];
}

function columnOf(l: Layout, tabId: number): Column | undefined {
  return l.columns.find((c) => c.tabs.some((t) => t.id === tabId));
}

function change(l: Layout, columnId: number, f: (c: Column) => Column): Layout {
  return { ...l, columns: l.columns.map((c) => (c.id === columnId ? f(c) : c)) };
}

const even = (columns: Column[]): Column[] => columns.map((c) => ({ ...c, size: 1 }));

export function focusColumn(l: Layout, columnId: number): Layout {
  return l.focus === columnId || !l.columns.some((c) => c.id === columnId) ? l : { ...l, focus: columnId };
}

export function activate(l: Layout, tabId: number): Layout {
  const col = columnOf(l, tabId);
  return col ? { ...change(l, col.id, (c) => ({ ...c, active: tabId })), focus: col.id } : l;
}

/** Opens a tab at the end of a column. A page that can only be open once is shown where it already is. */
export function addTab(l: Layout, columnId: number, page: Page, ref: number | null = null): Layout {
  const open = SEVERAL.includes(page) ? undefined : l.columns.flatMap((c) => c.tabs).find((t) => t.page === page);
  if (open) { return activate(l, open.id); }
  const tab: Tab = { id: l.next, page, ref };
  return { ...change(l, columnId, (c) => ({ ...c, active: tab.id, tabs: [...c.tabs, tab] })), focus: columnId, next: l.next + 1 };
}

/**
 * A page picked in the menu (or by a link): shows its tab in the column used last, else opens one there.
 * merged: the columns are shown as one (narrow screens), so a tab of any column will do.
 */
export function openPage(l: Layout, page: Page, merged = false): Layout {
  const col = focusedColumn(l);
  if (activeTab(col).page === page) { return l; }
  const tabs = merged ? [...col.tabs, ...l.columns.flatMap((c) => c.tabs)] : col.tabs;
  const open = tabs.find((t) => t.page === page);
  return open ? activate(l, open.id) : addTab(l, col.id, page);
}

/** Closes a tab, and its column when it was the last one there. The very last tab gives way to the budget. */
export function closeTab(l: Layout, tabId: number): Layout {
  const col = columnOf(l, tabId);
  if (!col) { return l; }
  const at = col.tabs.findIndex((t) => t.id === tabId);
  const tabs = col.tabs.filter((t) => t.id !== tabId);
  if (tabs.length > 0) {
    const active = col.active === tabId ? tabs[Math.min(at, tabs.length - 1)].id : col.active;
    return change(l, col.id, (c) => ({ ...c, tabs, active }));
  }
  const columns = l.columns.filter((c) => c !== col);
  if (columns.length === 0) { return initialLayout(); }
  const neighbour = columns[Math.max(0, l.columns.indexOf(col) - 1)];
  return { ...l, columns: even(columns), focus: l.focus === col.id ? neighbour.id : l.focus };
}

/** What dropping a tab there would do; null when nothing would change or there is no room for another column. */
export function dropZone(l: Layout, tabId: number, columnId: number, wanted: Zone): Zone | null {
  const from = columnOf(l, tabId);
  if (!from) { return null; }
  const alone = from.tabs.length === 1;
  const own = from.id === columnId;
  if (own && alone) { return null; }
  const zone = l.columns.length - (alone ? 1 : 0) >= MAX_COLUMNS ? 'in' : wanted;
  return own && zone === 'in' ? null : zone;
}

/** Moves a tab. The columns are equally wide again when their number changes, and keep their widths when not. */
export function moveTab(l: Layout, tabId: number, columnId: number, wanted: Zone): Layout {
  const zone = dropZone(l, tabId, columnId, wanted);
  const from = columnOf(l, tabId);
  if (!zone || !from || !l.columns.some((c) => c.id === columnId)) { return l; }
  const tab = from.tabs.find((t) => t.id === tabId)!;
  const rest = closeTab(l, tabId).columns;
  if (zone === 'in') {
    return { ...l, columns: rest.map((c) => (c.id === columnId ? { ...c, active: tabId, tabs: [...c.tabs, tab] } : c)), focus: columnId };
  }
  const sameNumber = from.tabs.length === 1;
  const columns = sameNumber ? l.columns.filter((c) => c !== from) : even(rest);
  const at = columns.findIndex((c) => c.id === columnId) + (zone === 'right' ? 1 : 0);
  const column: Column = { id: l.next, size: sameNumber ? from.size : 1, active: tabId, tabs: [tab] };
  return { columns: [...columns.slice(0, at), column, ...columns.slice(at)], focus: column.id, next: l.next + 1 };
}

/**
 * Moves the border between column index - 1 and column index by a share of the whole width. minShare: the narrowest a
 * column can get; where there is no room for that, both are equally wide.
 */
export function resize(l: Layout, index: number, share: number, minShare = 0): Layout {
  const a = l.columns[index - 1];
  const b = l.columns[index];
  if (!a || !b) { return l; }
  const total = l.columns.reduce((sum, c) => sum + c.size, 0);
  const both = a.size + b.size;
  const min = Math.min(total * minShare, both / 2);
  const size = Math.min(both - min, Math.max(min, a.size + share * total));
  return { ...l, columns: l.columns.map((c) => (c === a ? { ...c, size } : c === b ? { ...c, size: both - size } : c)) };
}

export function setRef(l: Layout, tabId: number, ref: number | null): Layout {
  const col = columnOf(l, tabId);
  if (!col || col.tabs.find((t) => t.id === tabId)!.ref === ref) { return l; }
  return change(l, col.id, (c) => ({ ...c, tabs: c.tabs.map((t) => (t.id === tabId ? { ...t, ref } : t)) }));
}

/** The stored layout, or null if it cannot be used. Ids are given anew. */
export function parseLayout(text: string | null): Layout | null {
  try {
    const raw = JSON.parse(text ?? 'null') as Layout | null;
    if (!raw || !Array.isArray(raw.columns)) { return null; }
    let next = 1;
    let focus = 0;
    const columns: Column[] = [];
    for (const c of raw.columns.slice(0, MAX_COLUMNS)) {
      const id = next++;
      let active = 0;
      const tabs: Tab[] = [];
      for (const t of c.tabs) {
        if (!PAGES.includes(t.page)) { continue; }
        const tab: Tab = { id: next++, page: t.page, ref: typeof t.ref === 'number' ? t.ref : null };
        if (t.id === c.active) { active = tab.id; }
        tabs.push(tab);
      }
      if (tabs.length === 0) { continue; }
      if (c.id === raw.focus) { focus = id; }
      columns.push({ id, size: c.size > 0 && Number.isFinite(c.size) ? c.size : 1, active: active || tabs[0].id, tabs });
    }
    return columns.length ? { columns, focus: focus || columns[0].id, next } : null;
  } catch {
    return null;
  }
}
