/**
 * Who can open a media file: storage.rules + media.js, against the emulators.
 *   firebase emulators:exec --only firestore,storage --project demo-noted 'npm test --prefix functions'
 */
const test = require('node:test');
const assert = require('node:assert');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
const { lib: { track, forget, namesIn } } = require('../media');
const { index } = require('../media-admin');

const project = process.env.GCLOUD_PROJECT || 'demo-noted';
initializeApp({ projectId: project });
const db = getFirestore();
const host = process.env.FIREBASE_STORAGE_EMULATOR_HOST || '127.0.0.1:9199';
const bucket = `${project}.appspot.com`;

let k = 0;
const newFile = () => (++k).toString(16).padStart(20, '0') + '.webp';
const b64 = (o) => Buffer.from(JSON.stringify(o)).toString('base64url');
const token = (uid, dev) => `${b64({ alg: 'none', typ: 'JWT' })}.${b64({ sub: uid, user_id: uid, aud: project, iss: `https://securetoken.google.com/${project}`, iat: 1, exp: 4e9, ...(dev ? { dev } : {}) })}.`;
const auth = (t) => (t ? { Authorization: `Bearer ${t}` } : {});
const at = (u, f) => encodeURIComponent(`users/${u}/media/${f}`);
const get = async (t, u, f) => (await fetch(`http://${host}/v0/b/${bucket}/o/${at(u, f)}?alt=media`, { headers: auth(t) })).status;
const put = async (t, u, f) => (await fetch(`http://${host}/v0/b/${bucket}/o?uploadType=media&name=${at(u, f)}`, { method: 'POST', headers: { ...auth(t), 'Content-Type': 'image/webp' }, body: 'x' })).status;
const del = async (t, u, f) => (await fetch(`http://${host}/v0/b/${bucket}/o/${at(u, f)}`, { method: 'DELETE', headers: auth(t) })).status;
const note = (id, files, ...members) => db.doc(`notes/${id}`).set({
  owner: members[0], memberIds: members, blocks: { a: { type: 'Images', x: JSON.stringify(files.map((f) => ({ f }))) } },
});

test('names of every kind of file the app makes', () => {
  const id = '0123456789abcdef0123';
  for (const ext of ['webp', 'm4a', 'pdf', 'strokes.json', 'jpg']) {
    assert.deepEqual(namesIn({ a: { x: JSON.stringify({ f: `${id}.${ext}` }) } }), [`${id}.${ext}`]);
  }
});

test('my own files, no index', async () => {
  const f = newFile();
  assert.equal(await put(token('ana'), 'ana', f), 200);
  assert.equal(await get(token('ana'), 'ana', f), 200);
  assert.equal(await get(token('bob'), 'ana', f), 403);
  assert.equal(await get(null, 'ana', f), 403);
  assert.equal(await put(token('bob'), 'ana', newFile()), 403);
  assert.equal(await del(token('bob'), 'ana', f), 403);
  assert.equal(await del(token('ana'), 'ana', f), 204);
});

test('a linked computer, until it is disconnected', async () => {
  const f = newFile();
  await put(token('ana'), 'ana', f);
  const t = token('ana', 'pc1');
  assert.equal(await get(t, 'ana', f), 403);
  await db.doc('users/ana/linked/pc1').set({ name: 'pc' });
  assert.equal(await get(t, 'ana', f), 200);
  assert.equal(await put(t, 'ana', newFile()), 200);
  await db.doc('users/ana/linked/pc1').delete();
  assert.equal(await get(t, 'ana', f), 403);
  assert.equal(await put(t, 'ana', newFile()), 403);
});

test('a shared note: member in, member out, linked computer of a member', async () => {
  const f = newFile();
  await put(token('ana'), 'ana', f);
  await note('n1', [f], 'ana');
  await track(db, 'n1', f);
  assert.equal(await get(token('bob'), 'ana', f), 403);
  await note('n1', [f], 'ana', 'bob');
  assert.equal(await get(token('bob'), 'ana', f), 200, 'right after joining, before the index');
  await track(db, 'n1', f);
  assert.equal(await get(token('bob'), 'ana', f), 200);
  // app versions look in every member's folder and stop at anything but "not found"
  assert.equal(await get(token('bob'), 'bob', f), 404);
  assert.equal(await get(token('ana'), 'bob', f), 404);
  await db.doc('users/bob/linked/pc').set({ name: 'pc' });
  assert.equal(await get(token('bob', 'pc'), 'ana', f), 200);
  assert.equal(await get(token('bob', 'gone'), 'ana', f), 403);
  // taken out of the note but an earlier version may bring it back
  await note('n1', [], 'ana', 'bob');
  await track(db, 'n1', f);
  assert.equal(await get(token('bob'), 'ana', f), 200);
  await note('n1', [f], 'ana');
  await track(db, 'n1', f);
  assert.equal(await get(token('bob'), 'ana', f), 403);
});

test("a member's upload in the owner's note, also after they left", async () => {
  const f = newFile();
  await put(token('bob'), 'bob', f);
  await note('n2', [f], 'ana', 'bob', 'cat');
  await track(db, 'n2', f);
  assert.equal(await get(token('ana'), 'bob', f), 200);
  assert.equal(await get(token('cat'), 'bob', f), 200);
  await note('n2', [f], 'ana', 'cat');
  await track(db, 'n2', f);
  assert.equal(await get(token('cat'), 'bob', f), 200);
});

test('knowing the name is not enough', async () => {
  const f = newFile();
  await put(token('ana'), 'ana', f);
  await note('n3', [f], 'ana');
  await track(db, 'n3', f);
  await note('evil', [f], 'eve', 'ana');
  await track(db, 'evil', f);
  assert.equal(await get(token('eve'), 'ana', f), 403);
  await db.doc('notes/n3').delete();
  await track(db, 'n3', f);
  await track(db, 'evil', f);
  assert.equal(await get(token('eve'), 'ana', f), 403, 'the real note is gone, theirs still does not count');
  assert.equal(await get(token('ana'), 'ana', f), 200);
});

test('a copy of a note, and a note deleted and brought back', async () => {
  const f = newFile();
  await put(token('ana'), 'ana', f);
  await note('n4', [f], 'ana');
  await track(db, 'n4', f);
  await note('n5', [f], 'ana', 'bob');
  await track(db, 'n5', f);
  assert.equal(await get(token('bob'), 'ana', f), 200);
  for (const n of ['n4', 'n5']) { await db.doc(`notes/${n}`).delete(); await track(db, n, f); }
  assert.equal(await get(token('bob'), 'ana', f), 403);
  await note('n5', [f], 'ana', 'bob');
  await track(db, 'n5', f);
  assert.equal(await get(token('bob'), 'ana', f), 200);
});

test('a backup restored into another account can be shared from there', async () => {
  const f = newFile();
  await note('n6', [f], 'ana');
  await track(db, 'n6', f);
  await put(token('dan'), 'dan', f);
  await note('n7', [f], 'dan', 'bob');
  await track(db, 'n7', f);
  assert.equal(await get(token('bob'), 'dan', f), 200);
  assert.equal(await get(token('bob'), 'ana', f), 403);
});

test('a deleted account stops counting', async () => {
  const f = newFile();
  await note('n8', [f], 'zed');
  await track(db, 'n8', f);
  await db.doc('notes/n8').delete();
  await forget(db, 'zed');
  await track(db, 'n8', f);
  assert.deepEqual((await db.doc(`files/${f}`).get()).get('who'), []);
});

test('first index trusts what is there, a second run does not', async () => {
  const [f, old, late] = [newFile(), newFile(), newFile()];
  await put(token('ana'), 'ana', f);
  await put(token('ana'), 'ana', old);
  await put(token('ana'), 'ana', late);
  await note('n9', [f], 'ana', 'bob');
  await note('n10', [f], 'cat');
  await db.doc('users/bob/versions/v1').set({ noteId: 'n9', blocks: JSON.stringify([{ x: `{"f":"${old}"}` }]) });
  await index(db);
  assert.equal(await get(token('bob'), 'ana', f), 200);
  assert.equal(await get(token('bob'), 'ana', old), 200);
  assert.equal(await get(token('cat'), 'ana', f), 200);
  await note('n11', [late], 'ana');
  await track(db, 'n11', late);
  await note('n12', [late], 'eve');
  await index(db);
  assert.equal(await get(token('eve'), 'ana', late), 403);
});
