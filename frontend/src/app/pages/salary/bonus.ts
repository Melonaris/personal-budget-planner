/** A monthly bonus from a day on (ISO date); "" while a new employer has no entry date yet. */
export interface BonusValue { validFrom: string; amount: number }

/** The versions with the changes on top: a change on the date of a version replaces it. Oldest first. */
export function mergeBonuses(saved: BonusValue[], changes: BonusValue[]): BonusValue[] {
  const byDate = new Map<string, BonusValue>();
  for (const b of [...saved, ...changes]) { byDate.set(b.validFrom, { validFrom: b.validFrom, amount: b.amount }); }
  return [...byDate.values()].sort((a, b) => a.validFrom.localeCompare(b.validFrom));
}

/** The version valid on a day, null before the first one. versions sorted oldest first. */
export function bonusOn(versions: BonusValue[], day: string): BonusValue | null {
  return versions.filter((b) => b.validFrom <= day).at(-1) ?? null;
}

/** The first version that starts after the day. versions sorted oldest first. */
export function nextBonus(versions: BonusValue[], day: string): BonusValue | null {
  return versions.find((b) => b.validFrom > day) ?? null;
}
