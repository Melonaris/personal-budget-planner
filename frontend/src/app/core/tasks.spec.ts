import { taskLinks, taskParams } from './tasks';

describe('tasks', () => {
  it('gives the year and the following year (the tax year) as parameters', () => {
    const task = { id: 1, userId: 1, kind: 'YEAR_END_CHECK', year: 2026, dueOn: '2026-12-31', doneAt: null };
    expect(taskParams(task)).toEqual({ year: 2026, next: 2027 });
  });

  it('links the year-end check to the ledger and to the wealth settings', () => {
    expect(taskLinks('YEAR_END_CHECK').map((l) => l.path)).toEqual(['/diagramme', '/einstellungen']);
  });

  it('has no links for an unknown kind of task', () => {
    expect(taskLinks('SOMETHING_NEW')).toEqual([]);
  });
});
