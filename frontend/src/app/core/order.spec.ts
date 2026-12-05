import { describe, expect, it } from 'vitest';
import { OrderQueue, moveWithin } from './order';

describe('moveWithin', () => {
  const all = () => true;
  it('moves an entry up and down', () => {
    expect(moveWithin(['a', 'b', 'c'], all, 2, 0)).toEqual(['c', 'a', 'b']);
    expect(moveWithin(['a', 'b', 'c'], all, 0, 1)).toEqual(['b', 'a', 'c']);
  });
  it('moves only within its part, the others keep their places', () => {
    const upper = (e: string) => e === e.toUpperCase();
    expect(moveWithin(['p', 'A', 'q', 'B', 'C'], upper, 2, 0)).toEqual(['p', 'C', 'q', 'A', 'B']);
  });
  it('is null when nothing changes or the target is outside the part', () => {
    expect(moveWithin(['a', 'b'], all, 1, 1)).toBeNull();
    expect(moveWithin(['a', 'b'], all, 0, -1)).toBeNull();
    expect(moveWithin(['a', 'b'], all, 1, 2)).toBeNull();
  });
});

describe('OrderQueue', () => {
  it('saves one after the other and reloads once at the end, also after a failed save', async () => {
    const log: string[] = [];
    const queue = new OrderQueue(async () => log.push('reload'), (e) => log.push('error ' + e));
    void queue.add(async () => { await Promise.resolve(); throw 'x'; });
    await queue.add(async () => log.push('second'));
    expect(log).toEqual(['error x', 'second', 'reload']);
  });
});
