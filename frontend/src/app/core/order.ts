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
