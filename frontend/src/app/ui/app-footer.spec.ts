import { describe, expect, it } from 'vitest';
import { APP_VERSION, serverVersion } from './app-footer';

describe('app version', () => {
  const answer = (body: string) => (async () => new Response(body)) as typeof fetch;

  it('is a release number from package.json', () => {
    expect(APP_VERSION).toMatch(/^\d+\.\d+\.\d+$/);
  });

  it('is what the server names', async () => {
    expect(await serverVersion(answer('{"version":"2.3.4"}'))).toBe('2.3.4');
  });

  it('stays the built-in one without a server version', async () => {
    expect(await serverVersion(answer('{"version":""}'))).toBe(APP_VERSION);
    expect(await serverVersion(answer('<!doctype html>'))).toBe(APP_VERSION);
  });
});
