/**
 * Live check of who can open a media file (storage.rules + functions/media.js), run by CI after a deploy:
 * writing `checks/{id}` (server only, no client can) plays it out with throwaway accounts and files, cleans
 * up, and puts the outcome on the same document. The rules look things up in Firestore, which the emulator
 * can't prove works in the real project (it needs a role), hence this.
 */
const crypto = require('crypto');
const { onDocumentCreated } = require('firebase-functions/v2/firestore');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
const { getAuth } = require('firebase-admin/auth');
const { getStorage } = require('firebase-admin/storage');

const wait = (ms) => new Promise((r) => setTimeout(r, ms));

exports.accessCheck = onDocumentCreated({ document: 'checks/{id}', timeoutSeconds: 240, maxInstances: 1 }, async (ev) => {
  const key = ev.data.get('key');
  const db = getFirestore();
  const bucket = getStorage().bucket();
  const run = crypto.randomBytes(6).toString('hex');
  const [a, b, c] = ['a', 'b', 'c'].map((x) => `check-${run}-${x}`);
  const file = crypto.randomBytes(10).toString('hex') + '.webp';
  const note = db.doc(`notes/check-${run}`);
  const theirs = db.doc(`notes/check-${run}-c`);
  const out = [];
  let error = null;

  const signIn = async (uid, claims) => {
    const token = await getAuth().createCustomToken(uid, claims);
    const r = await fetch(`https://identitytoolkit.googleapis.com/v1/accounts:signInWithCustomToken?key=${key}`, {
      method: 'POST', headers: { 'Content-Type': 'application/json', Referer: 'https://noted-ce451.web.app/' },
      body: JSON.stringify({ token, returnSecureToken: true }),
    });
    const j = await r.json();
    if (!j.idToken) throw new Error(`sign-in ${r.status} ${j.error?.message || ''}`);
    return j.idToken;
  };
  const url = `https://firebasestorage.googleapis.com/v0/b/${bucket.name}/o`;
  const path = `users/${a}/media/${file}`;
  const get = async (t) => (await fetch(`${url}/${encodeURIComponent(path)}?alt=media`, { headers: { Authorization: `Firebase ${t}` } })).status;
  const put = async (t) => (await fetch(`${url}?uploadType=media&name=${encodeURIComponent(path)}`, {
    method: 'POST', headers: { Authorization: `Firebase ${t}`, 'Content-Type': 'image/webp' }, body: 'check',
  })).status;
  /** Expects [want] within [secs] (the index follows the note by a moment). */
  const expect = async (what, fn, want, secs = 0) => {
    const t0 = Date.now();
    let got = await fn();
    while (got !== want && Date.now() - t0 < secs * 1000) { await wait(1000); got = await fn(); }
    out.push({ what, want, got, ok: got === want, ms: Date.now() - t0 });
  };
  const doc = (owner) => ({
    owner, memberIds: [owner], members: { [owner]: 'owner' }, people: {}, title: '', color: 'Butter', trashedAt: 1, updatedAt: Date.now(),
    blocks: { x: { o: 1, type: 'Images', text: '', x: JSON.stringify([{ f: file }]), by: owner } },
  });

  try {
    const [ta, tb, tc, td] = await Promise.all([signIn(a), signIn(b), signIn(c), signIn(a, { dev: 'checkdev' })]);
    await expect('uploader writes', () => put(ta), 200);
    await expect('uploader reads', () => get(ta), 200);
    await expect('unlinked computer reads', () => get(td), 403);
    await expect('unlinked computer writes', () => put(td), 403);
    await db.doc(`users/${a}/linked/checkdev`).set({ name: 'check' });
    await expect('linked computer reads', () => get(td), 200, 20);
    await note.set(doc(a));
    const t0 = Date.now();
    while (!(await db.doc(`files/${file}`).get()).exists && Date.now() - t0 < 60000) await wait(500);
    out.push({ what: 'indexed', ok: (await db.doc(`files/${file}`).get()).exists, ms: Date.now() - t0 });
    await expect('stranger reads', () => get(tb), 403);
    await note.update({ memberIds: FieldValue.arrayUnion(b), [`members.${b}`]: 'viewer' });
    await expect('new member reads', () => get(tb), 200, 5);
    await theirs.set(doc(c));
    await wait(8000);
    await expect('stranger who put the name in their own note reads', () => get(tc), 403);
    await note.update({ memberIds: FieldValue.arrayRemove(b), [`members.${b}`]: FieldValue.delete() });
    await expect('removed member reads', () => get(tb), 403, 40);
    await expect('uploader still reads', () => get(ta), 200);
  } catch (e) {
    error = String(e.message || e).slice(0, 300);
  }
  // leave nothing behind
  const tidy = [note.delete(), theirs.delete(), db.recursiveDelete(db.doc(`users/${a}`)), bucket.file(path).delete({ ignoreNotFound: true }),
    ...[a, b, c].map((u) => getAuth().deleteUser(u))];
  await Promise.allSettled(tidy);
  await wait(5000);
  await Promise.allSettled([db.doc(`files/${file}`).delete(), db.doc(`pending/${note.id}`).delete()]);
  await ev.data.ref.update({ done: true, ok: !error && out.length > 0 && out.every((x) => x.ok), error, out, key: FieldValue.delete() });
});
