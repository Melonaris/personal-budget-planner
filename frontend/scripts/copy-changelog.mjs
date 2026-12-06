// Copies ../CHANGELOG.md (outside the Angular workspace, which cannot serve it) to public/CHANGELOG.md, so the app
// serves it as /CHANGELOG.md for the changelog page. Run by `npm start` and `npm run build` (pre-scripts); in the
// Docker build the file is at /CHANGELOG.md, next to the workspace /build. public/CHANGELOG.md is not committed.
import { copyFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const source = join(root, '..', 'CHANGELOG.md');
if (existsSync(source)) copyFileSync(source, join(root, 'public', 'CHANGELOG.md'));
else console.warn('copy-changelog: no ../CHANGELOG.md; the changelog page will show "not available".');
