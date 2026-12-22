/**
 * Who may read a media file. Files sit at `users/{uploader}/media/{name}` and storage.rules can't see
 * which note a file is in, so each file has `files/{name}` (server only), kept from the notes:
 *
 *   notes: noteId → { o: owner, who: [members], ok }   every note that ever held it (an earlier version may bring it back)
 *   who:   everyone on a note that counts (`ok`), plus `keep`
 *   note:  one note that counts — the rules look at its live members, so joining opens its files right away
 *   own:   owner → everyone on that owner's notes with it: enough for that owner's own upload
 *   keep:  owners who had it, so a note deleted and brought back still counts
 *
 * Knowing a file's name isn't enough to open it by putting it in a note of one's own: a note counts only
 * if it is the first one seen with the file, or its owner could already read it.
 */
const { onDocumentWritten } = require('firebase-functions/v2/firestore');
const { getFirestore } = require('firebase-admin/firestore');

/** 20 hex chars + extension(s), as the app names them (Media.NAME). */
const NAME = /[0-9a-f]{20}\.[a-z][a-z0-9]*(?:\.[a-z]+)?/g;
const namesIn = (blocks) => [...new Set((typeof blocks === 'string' ? blocks : JSON.stringify(blocks || {})).match(NAME) || [])];

const uniq = (a) => [...new Set(a)].sort();
const same = (a = [], b = []) => a.length === b.length && a.every((x) => b.includes(x));

/** [doc] (or null) once note [id] is as [note] says (null = deleted). [trust]: files from before this index. */
function next(doc, id, note, trust = false) {
  const notes = { ...(doc?.notes || {}) };
  const keep = [...(doc?.keep || [])];
  if (note) {
    const ok = trust || !doc || !!notes[id]?.ok || (doc.who || []).includes(note.owner);
    notes[id] = { o: note.owner, who: uniq(note.memberIds || [note.owner]), ok };
    if (ok) keep.push(note.owner);
  } else delete notes[id];
  return settle(notes, keep);
}

function settle(notes, keep) {
  const own = {};
  for (const n of Object.values(notes)) own[n.o] = uniq([...(own[n.o] || []), ...n.who]);
  const ok = Object.keys(notes).filter((k) => notes[k].ok);
  // the note with the most people: that's where someone may join
  const note = ok.sort((a, b) => notes[b].who.length - notes[a].who.length || (a < b ? -1 : 1))[0] || '';
  return { notes, in: Object.keys(notes).sort(), note, own, keep: uniq(keep), who: uniq([...ok.flatMap((k) => notes[k].who), ...keep]) };
}

/** Brings `files/{name}` up to date with note [id] as it is now (events may come late or twice). */
function track(db, id, name, trust = false) {
  const ref = db.doc(`files/${name}`);
  return db.runTransaction(async (tx) => {
    const [f, n] = await tx.getAll(ref, db.doc(`notes/${id}`));
    if (!f.exists && !n.exists) return;
    tx.set(ref, next(f.exists ? f.data() : null, id, n.exists ? n.data() : null, trust));
  });
}

async function each(list, fn, width = 10) {
  const q = [...list];
  await Promise.all(Array.from({ length: Math.min(width, q.length) }, async () => { while (q.length) await fn(q.shift()); }));
}

/** An account is being deleted: it stops counting anywhere (its notes go by themselves). */
async function forget(db, uid) {
  const s = await db.collection('files').where('keep', 'array-contains', uid).get();
  await each(s.docs, (d) => db.runTransaction(async (tx) => {
    const f = await tx.get(d.ref);
    if (f.exists) tx.set(d.ref, settle(f.get('notes') || {}, (f.get('keep') || []).filter((u) => u !== uid)));
  }));
}

exports.mediaIndex = onDocumentWritten({ document: 'notes/{id}', retry: true }, async (ev) => {
  if (Date.now() - Date.parse(ev.time) > 60 * 60 * 1000) return; // gave up on it
  const id = ev.params.id;
  const before = ev.data.before.exists ? ev.data.before.data() : null;
  const after = ev.data.after.exists ? ev.data.after.data() : null;
  const had = namesIn(before?.blocks);
  const names = new Set(namesIn(after?.blocks).filter((f) => !had.includes(f)));
  const db = getFirestore();
  if (before && (!after || !same(before.memberIds, after.memberIds))) {
    had.forEach((f) => names.add(f));
    const s = await db.collection('files').where('in', 'array-contains', id).select().get();
    s.docs.forEach((d) => names.add(d.id));
  }
  await each(names, (f) => track(db, id, f));
});

// for the scripts and the other functions; not Cloud Functions themselves
Object.defineProperty(exports, 'lib', { enumerable: false, value: { namesIn, next, settle, track, each, forget } });
