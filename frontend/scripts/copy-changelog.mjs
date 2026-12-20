// Copies ../CHANGELOG.md (outside the Angular workspace, which cannot serve it) to public/CHANGELOG.md, so the app
// serves it as /CHANGELOG.md for the changelog page, and ../CHANGELOG.full.md (entries about full mode) to
// public-full/CHANGELOG.full.md, which only the "full" build serves (angular.json). Run by the npm start and build
// scripts (pre-scripts); in the Docker build the files are at /, next to the workspace /build. Neither copy is
// committed.
import { copyFileSync, existsSync, mkdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
for (const [name, dir] of [['CHANGELOG.md', 'public'], ['CHANGELOG.full.md', 'public-full']]) {
  const source = join(root, '..', name);
  if (existsSync(source)) {
    mkdirSync(join(root, dir), { recursive: true });
    copyFileSync(source, join(root, dir, name));
  } else {
    console.warn(`copy-changelog: no ../${name}; the changelog page will miss it.`);
  }
}
