import { Scenario } from './models';

/** Same key the budget page uses, so every page shows the scenario you picked last. */
export const SELECTED_KEY = 'budget.selectedScenario';

/** The remembered scenario if it still exists, else the base scenario, else the first one. */
export function pickScenario(list: Scenario[]): Scenario | null {
  const stored = Number(localStorage.getItem(SELECTED_KEY));
  return list.find((s) => s.id === stored) ?? list.find((s) => s.isBase) ?? list[0] ?? null;
}

export function rememberScenario(id: number): void {
  localStorage.setItem(SELECTED_KEY, String(id));
}
