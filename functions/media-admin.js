/**
 * CI side of media access (firebase-backend.yml), with the owner's FIREBASE_TOKEN:
 *   node media-admin.js index   `files/{name}` for every note in the cloud. The first run trusts what it
 *                               finds (files from before the index), later ones only fill in what's missing.
 *   node media-admin.js check   runs functions/check.js in the real project and prints what it found.
 */
const { execSync } = require('child_process');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { initializeApp, applicationDefault } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
const { namesIn, track, each } = require('./media').lib;

const P = 'noted-ce451';
/** Raise it to go over everything again as in the first run (2: recordings, .m4a, were missed). */
const VERSION = 2;

function connect() {
  if (process.env.FIRESTORE_EMULATOR_HOST) return getFirestore(initializeApp({ projectId: process.env.GCLOUD_PROJECT || P }));
  const api = require(path.join(execSync('npm root -g').toString().trim(), 'firebase-tools/lib/api'));
  const f = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'adc-')), 'adc.json');
  fs.writeFileSync(f, JSON.stringify({
    type: 'authorized_user', client_id: api.clientId(), client_secret: api.clientSecret(), refresh_token: process.env.FIREBASE_TOKEN, quota_project_id: P,
  }), { mode: 0o600 });
  process.env.GOOGLE_APPLICATION_CREDENTIALS = f;
  process.on('exit', () => fs.rmSync(path.dirname(f), { recursive: true, force: true }));
  return getFirestore(initializeApp({ credential: applicationDefault(), projectId: P }));
}

async function index(db) {
  const mark = db.doc('meta/mediaIndex');
  const seen = await mark.get();
  const trust = !seen.exists || (seen.get('v') || 1) < VERSION;
  const [notes, versions] = await Promise.all([db.collection('notes').get(), db.collectionGroup('versions').get()]);
  const files = new Map(notes.docs.map((n) => [n.id, new Set(namesIn(n.get('blocks')))]));
  const members = new Map(notes.docs.map((n) => [n.id, n.get('memberIds') || []]));
  // an earlier version may bring back a file the note no longer has
  if (trust) for (const v of versions.docs) {
    const id = v.get('noteId');
    if (members.get(id)?.includes(v.ref.parent.parent?.id)) namesIn(v.get('blocks')).forEach((f) => files.get(id).add(f));
  }
  const jobs = [...files].flatMap(([id, s]) => [...s].map((f) => [id, f]));
  await each(jobs, ([id, f]) => track(db, id, f, trust), 20);
  if (trust) {
    // version 1 cut .m4a names short
    if (seen.exists) await each((await db.collection('files').select().get()).docs.filter((d) => d.id.endsWith('.m')), (d) => d.ref.delete());
    await mark.set({ at: Date.now(), v: VERSION });
  }
  console.log(`media index: ${notes.size} notes, ${new Set(jobs.map((j) => j[1])).size} files${trust ? ' (all trusted)' : ''}`);
}

async function check(db) {
  const cfg = await (await fetch(`https://${P}.web.app/__/firebase/init.json`)).json();
  const ref = await db.collection('checks').add({ key: cfg.apiKey, at: Date.now() });
  let d;
  for (let i = 0; i < 125 && !d?.done; i++) {
    await new Promise((r) => setTimeout(r, 2000));
    d = (await ref.get()).data();
  }
  await ref.delete();
  if (!d?.done) throw new Error('no answer from accessCheck');
  for (const x of d.out) console.log(`${x.ok ? 'ok  ' : 'FAIL'} ${x.what}${x.want ? ` → ${x.got} (want ${x.want})` : ''}, ${x.ms}ms`);
  if (d.error) console.log('error:', d.error);
  if (!d.ok) process.exitCode = 1;
}

if (require.main === module) {
  const cmd = { index, check }[process.argv[2]];
  if (!cmd) { console.error('index | check'); process.exit(2); }
  cmd(connect()).then(() => process.exit()).catch((e) => { console.error(`::error::${e.message}`); process.exit(1); });
}
module.exports = { index };
