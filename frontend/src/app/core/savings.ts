/** Sum shown on the Sparen group: pillar 3a + split targets + the group's own positions (display only, not used in the calculation). */
export function savingsGroupTotal(pillar3aMonthly: number, allocations: Record<string, number>, ownPositions: number): number {
  return pillar3aMonthly + Object.values(allocations).reduce((sum, v) => sum + v, 0) + ownPositions;
}

export type SavingsRule = 'PRIMARY' | 'FIXED' | 'PERCENT';

/**
 * Do the percentages of the PERCENT positions work? None: nothing to check. One: it is automatically 100 %.
 * Two or more: they must add up to exactly 100.
 */
export function percentCheck(rows: { rule: SavingsRule; sharePercent: number }[]): { sum: number; count: number; ok: boolean } {
  const percent = rows.filter((r) => r.rule === 'PERCENT');
  const sum = Math.round(percent.reduce((s, r) => s + (Number(r.sharePercent) || 0), 0) * 100) / 100;
  return { sum, count: percent.length, ok: percent.length <= 1 || sum === 100 };
}
