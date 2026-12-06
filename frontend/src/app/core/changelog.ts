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

/** Loads CHANGELOG.md, which the build serves next to index.html. Rejects if there is none. */
export async function loadChangelog(load: typeof fetch = fetch): Promise<ChangelogVersion[]> {
  const response = await load('/CHANGELOG.md', { cache: 'no-store' });
  const text = await response.text();
  // an unknown path answers index.html (single-page app), which is no changelog
  if (!response.ok || /^\s*<(!doctype|html)/i.test(text)) throw new Error('no changelog');
  return parseChangelog(text);
}
