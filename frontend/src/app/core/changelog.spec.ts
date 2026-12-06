import { describe, expect, it } from 'vitest';
import { loadChangelog, parseChangelog } from './changelog';

const TEXT = `# Changelog

Intro text.

## [Unreleased]

## [3.1.0] - 2026-12-06

### Added
- First entry that
  goes on a second line.
- Second entry.

### Fixed
- A fix.

## [3.0.0] - 2026-12-05

### Changed
- Only one.
`;

describe('parseChangelog', () => {
  it('reads versions, dates, sections and entries and skips Unreleased', () => {
    const v = parseChangelog(TEXT);
    expect(v.map((x) => x.version)).toEqual(['3.1.0', '3.0.0']);
    expect(v[0].date).toBe('2026-12-06');
    expect(v[0].sections.map((s) => s.title)).toEqual(['Added', 'Fixed']);
    expect(v[0].sections[0].items).toEqual(['First entry that goes on a second line.', 'Second entry.']);
  });

  it('leaves out versions without entries', () => {
    expect(parseChangelog('## [1.0.0] - 2026-01-01\n\n### Added\n')).toEqual([]);
  });
});

describe('loadChangelog', () => {
  const answer = (body: string, status = 200) => (async () => new Response(body, { status })) as typeof fetch;

  it('parses what the server serves', async () => {
    expect((await loadChangelog(answer(TEXT))).length).toBe(2);
  });

  it('rejects when the server answers the app instead of the file', async () => {
    await expect(loadChangelog(answer('<!doctype html><html></html>'))).rejects.toThrow();
    await expect(loadChangelog(answer('', 404))).rejects.toThrow();
  });
});
