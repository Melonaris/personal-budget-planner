import { describe, expect, it } from 'vitest';
import { approxDuration } from './duration';

describe('approxDuration', () => {
  it('says "less than a minute" under a minute and for nothing', () => {
    expect(approxDuration(0).key).toBe('duration.underMinute');
    expect(approxDuration(59).key).toBe('duration.underMinute');
    expect(approxDuration(-5).key).toBe('duration.underMinute');
  });

  it('rounds to whole minutes up to an hour', () => {
    expect(approxDuration(60)).toEqual({ key: 'duration.oneMinute', params: { n: 1 } });
    expect(approxDuration(2280)).toEqual({ key: 'duration.minutes', params: { n: 38 } });
    expect(approxDuration(89)).toEqual({ key: 'duration.oneMinute', params: { n: 1 } });
  });

  it('switches to hours when the rounded minutes reach 60', () => {
    expect(approxDuration(3570)).toEqual({ key: 'duration.hours', params: { h: 1, m: 0 } });
  });

  it('names hours and the minutes left', () => {
    expect(approxDuration(3600)).toEqual({ key: 'duration.hours', params: { h: 1, m: 0 } });
    expect(approxDuration(7500)).toEqual({ key: 'duration.hoursMinutes', params: { h: 2, m: 5 } });
  });
});
