// The app window: the desktop hooks first, then the shared web app, then the keyboard.
// main.js boots Firebase as soon as it runs, so it loads only after setup.js has filled in P
// (a static import would let the bundler run it first — then it fetched the site's config and never connected).
import './setup.js';

await import('../../web/src/main.js');
await import('./keys.js');
