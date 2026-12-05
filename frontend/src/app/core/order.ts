/**
 * Moves one entry of a part of `list` (the entries `inPart` picks, counted from 0 among themselves). The other entries
 * keep their places. Returns null if nothing would change.
 */
export function moveWithin<T>(list: T[], inPart: (entry: T) => boolean, from: number, to: number): T[] | null {
  const part = list.filter(inPart);
  if (from === to || from < 0 || to < 0 || from >= part.length || to >= part.length) { return null; }
  part.splice(to, 0, ...part.splice(from, 1));
  let next = 0;
  return list.map((entry) => (inPart(entry) ? part[next++] : entry));
}

/**
 * Saves order changes one after the other, so the last one wins. When none is left, the page reloads: figures that
 * depend on the order are fresh again, and after a failed save the stored order shows.
 */
export class OrderQueue {
  private saves = Promise.resolve();
  private unsaved = 0;

  constructor(private readonly reload: () => Promise<unknown>, private readonly error: (e: unknown) => void) {}

  add(save: () => Promise<unknown>): Promise<void> {
    this.unsaved++;
    this.saves = this.saves.then(async () => {
      await save().catch(this.error);
      if (--this.unsaved === 0) { await this.reload().catch(this.error); }
    });
    return this.saves;
  }
}
