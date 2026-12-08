import { describe, expect, it } from 'vitest';
import { ShareTargetBody } from './models';
import { parsePercent, percentText, ruleText, targetPill } from './share-target';

const always: ShareTargetBody = { percent: 20, base: 'NET_AFTER_TAX', mode: 'AT_LEAST', pill: 'ALWAYS' };
const warnings: ShareTargetBody = { percent: 30, base: 'GROSS', mode: 'AT_MOST', pill: 'WARNINGS' };
const tr = (key: string, params?: Record<string, unknown>) => (params ? `${key}${JSON.stringify(params)}` : key);

describe('targetPill', () => {
  it('"always" shows green when met and red when missed', () => {
    expect(targetPill(always, { status: 'MET', percent: 48 })).toEqual({ tone: 'ok', percent: 48, missed: false });
    expect(targetPill(always, { status: 'MISSED', percent: 18 })).toEqual({ tone: 'bad', percent: 18, missed: true });
  });

  it('"only warnings" shows nothing while the target is kept or not known yet', () => {
    expect(targetPill(warnings, { status: 'MET', percent: 29 })).toBeNull();
    expect(targetPill(warnings, { status: 'PENDING', percent: null })).toBeNull();
    expect(targetPill(warnings, { status: 'MISSED', percent: 31 })).toEqual({ tone: 'bad', percent: 31, missed: true });
  });

  it('waits for the tax with "always", and shows nothing without a target, a check or necessary positions', () => {
    expect(targetPill(always, { status: 'PENDING', percent: null })).toEqual({ tone: 'pending', percent: null, missed: false });
    expect(targetPill(always, { status: 'UNCHECKED', percent: null })).toBeNull();
    expect(targetPill(null, { status: 'MISSED', percent: 1 })).toBeNull();
    expect(targetPill(always, undefined)).toBeNull();
  });

  it('a missed target without a share still carries the message', () => {
    expect(targetPill(always, { status: 'MISSED', percent: null })).toEqual({ tone: 'bad', percent: null, missed: true });
  });
});

describe('percentText', () => {
  it('reads "<1" for a share rounded down to 0, but 0 for one rounded up', () => {
    expect(percentText(0, tr, 'AT_LEAST')).toBe('calc.lessThanOne');
    expect(percentText(0, tr, 'AT_MOST')).toBe('0');
    expect(percentText(31, tr, 'AT_MOST')).toBe('31');
    expect(percentText(-5, tr)).toBe('-5');
  });
});

describe('ruleText', () => {
  it('names mode, percentage and base', () => {
    expect(ruleText(warnings, tr)).toBe('target.ruleAT_MOST{"percent":30,"base":"target.ofGROSS"}');
  });
});

describe('parsePercent', () => {
  it('takes whole numbers from 0 to 999 only', () => {
    expect(parsePercent('20')).toBe(20);
    expect(parsePercent(' 0 ')).toBe(0);
    expect(parsePercent('999')).toBe(999);
    expect(parsePercent('12.5')).toBeNull();
    expect(parsePercent('1000')).toBeNull();
    expect(parsePercent('-1')).toBeNull();
    expect(parsePercent('')).toBeNull();
  });
});
