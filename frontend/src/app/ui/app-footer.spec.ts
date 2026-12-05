import { describe, expect, it } from 'vitest';
import { DEV_VERSION, serverVersion, versionLabel } from './app-footer';

describe('app version', () => {
  const answer = (body: string) => (async () => new Response(body)) as typeof fetch;

  it('puts a "v" before a number only', () => {
    expect(versionLabel('2.3.4')).toBe('v2.3.4');
    expect(versionLabel(DEV_VERSION)).toBe('development-SNAPSHOT');
  });

  it('is what the server names', async () => {
    expect(await serverVersion(answer('{"version":"2.3.4"}'))).toBe('2.3.4');
  });

  it('is development-SNAPSHOT without a server version', async () => {
    expect(await serverVersion(answer('{"version":""}'))).toBe(DEV_VERSION);
    expect(await serverVersion(answer('<!doctype html>'))).toBe(DEV_VERSION);
  });
});
