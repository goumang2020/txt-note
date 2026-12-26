import { cp, mkdir, rm } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const root = fileURLToPath(new URL('..', import.meta.url));
const dest = path.join(root, 'dist');
await rm(dest, {recursive: true, force: true});
await cp(path.join(root, 'src'), dest, {recursive: true});
await mkdir(path.join(dest, 'vendor'), {recursive: true});

const modules = [
  ['@mozilla/readability/Readability.js', 'Readability.js'],
  ['@mozilla/readability/LICENSE.md', 'readability-LICENSE.md'],
  ['turndown/dist/turndown.js', 'turndown.js'],
  ['turndown/LICENSE', 'turndown-LICENSE'],
  ['turndown-plugin-gfm/dist/turndown-plugin-gfm.js', 'turndown-plugin-gfm.js'],
  ['turndown-plugin-gfm/LICENSE', 'turndown-plugin-gfm-LICENSE']
];
for (const [source, name] of modules) {
  await cp(path.join(root, 'node_modules', source), path.join(dest, 'vendor', name));
}
console.log('Built txtNote Web Clipper to browser-extension/dist (bundled locally; no CDN).');
