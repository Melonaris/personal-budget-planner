/** Sum shown on the Sparen group: pillar 3a + split targets + the group's own positions (display only, not used in the calculation). */
export function savingsGroupTotal(pillar3aMonthly: number, allocations: Record<string, number>, ownPositions: number): number {
  return pillar3aMonthly + Object.values(allocations).reduce((sum, v) => sum + v, 0) + ownPositions;
}
