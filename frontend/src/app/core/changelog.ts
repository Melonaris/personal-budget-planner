import { CHANGELOG_EXTRA_URL } from '../sso/changelog-extra';

/** One version of CHANGELOG.md: its heading and the bullets under each "###" section. */
export interface ChangelogVersion {
  version: string;
  date: string;
  sections: { title: string; items: string[] }[];
}

/**
 * Reads the format of CHANGELOG.md: "## [x.y.z] - date", "### Added|Changed|Removed|Fixed", "- entry".
 * "Unreleased" and versions without entries are left out; a line that does not start with "- " continues the
 * entry above it.
 */
export function parseChangelog(text: string): ChangelogVersion[] {
  const versions: ChangelogVersion[] = [];
  let version: ChangelogVersion | undefined;
  let section: ChangelogVersion['sections'][number] | undefined;
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trimEnd();
    const heading = /^## \[([^\]]+)\](?:\s*-\s*(.+))?$/.exec(line);
    if (heading) {
      version = { version: heading[1], date: heading[2]?.trim() ?? '', sections: [] };
      section = undefined;
      if (version.version.toLowerCase() !== 'unreleased') versions.push(version);
      else version = undefined;
    } else if (!version) {
      continue;
    } else if (line.startsWith('### ')) {
      section = { title: line.slice(4).trim(), items: [] };
      version.sections.push(section);
    } else if (line.startsWith('- ') && section) {
      section.items.push(line.slice(2).trim());
    } else if (line.trim() && section && section.items.length) {
      section.items[section.items.length - 1] += ' ' + line.trim();
    }
  }
  return versions.map((v) => ({ ...v, sections: v.sections.filter((s) => s.items.length) })).filter((v) => v.sections.length);
}

/**
 * Puts the entries of a second changelog (same format) under the same versions and sections of the first. A version or
 * section only the second one has is added, the versions stay newest first.
 */
export function mergeChangelogs(main: ChangelogVersion[], extra: ChangelogVersion[]): ChangelogVersion[] {
  const merged = main.map((v) => ({ ...v, sections: v.sections.map((s) => ({ ...s, items: [...s.items] })) }));
  for (const ev of extra) {
    let v = merged.find((m) => m.version === ev.version);
    if (!v) {
      v = { ...ev, sections: [] };
      merged.push(v);
    }
    for (const es of ev.sections) {
      const s = v.sections.find((m) => m.title === es.title);
      if (s) s.items.push(...es.items);
      else v.sections.push({ ...es, items: [...es.items] });
    }
  }
  const order = (x: string) => x.split('.').map((n) => n.padStart(6, '0')).join('.');
  return merged.sort((a, b) => order(b.version).localeCompare(order(a.version)));
}

/**
 * Loads CHANGELOG.md, which the build serves next to index.html, and the build's extra changelog if it has one (a
 * missing extra file is ignored). Rejects if there is no CHANGELOG.md.
 */
export async function loadChangelog(load: typeof fetch = fetch, extraUrl: string | null = CHANGELOG_EXTRA_URL):
  Promise<ChangelogVersion[]> {
  const main = parseChangelog(await fetchText(load, '/CHANGELOG.md'));
  if (!extraUrl) return main;
  try {
    return mergeChangelogs(main, parseChangelog(await fetchText(load, extraUrl)));
  } catch {
    return main;
  }
}

async function fetchText(load: typeof fetch, url: string): Promise<string> {
  const response = await load(url, { cache: 'no-store' });
  const text = await response.text();
  // an unknown path answers index.html (single-page app), which is no changelog
  if (!response.ok || /^\s*<(!doctype|html)/i.test(text)) throw new Error('no changelog');
  return text;
}
