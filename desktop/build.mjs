// Builds desktop/dist: the app window, widgets and reminder popup (desktop/ui + the shared
// web/src), plus the site's styles, icons, fonts and tones. Firebase resolves from web/node_modules,
// so the app and the shared sources use one copy of it.
import { build } from 'esbuild';
import { cpSync, mkdirSync, rmSync, existsSync } from 'node:fs';

const out = 'dist';
rmSync(out, { recursive: true, force: true });
mkdirSync(out, { recursive: true });
const pub = '../web/public';
for (const f of ['tokens.css', 'app.css', 'icon.svg', 'icon-192.png', 'vendor', 'tones']) cpSync(`${pub}/${f}`, `${out}/${f}`, { recursive: true });
for (const f of ['index.html', 'widget.html', 'ring.html', 'desktop.css']) cpSync(`ui/${f}`, `${out}/${f}`);
if (existsSync('ui/firebase.json')) cpSync('ui/firebase.json', `${out}/firebase.json`);
else console.warn('ui/firebase.json is missing — the app cannot reach the cloud (CI fetches it from the site)');

await build({
  entryPoints: { app: 'ui/app.js', widget: 'ui/widget.js', ring: 'ui/ring.js' },
  outdir: out,
  bundle: true,
  format: 'esm',
  splitting: true,
  chunkNames: 'chunks/[name]-[hash]',
  minify: !process.argv.includes('--dev'),
  target: ['es2022', 'chrome120'],
  nodePaths: ['../web/node_modules'],
  legalComments: 'none',
});
console.log('built desktop/dist');
