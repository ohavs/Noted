// Earlier versions of a note, as the phone keeps them (data/Versions.kt): users/{uid}/versions/{id}
// = {noteId, at, title, blocks, why}. The rules here are the phone's, so both keep and thin alike;
// what this place writes over is kept first, whether or not the phone is on.
import { collection, doc, query, where, getDocs, onSnapshot, setDoc, deleteDoc } from 'firebase/firestore';
import { fb } from './fb.js';
import { clean } from './rich.js';

const MIN = 60_000, HOUR = 60 * MIN, DAY = 24 * HOUR;
const PAUSE = 20 * MIN, STALE = 6 * HOUR, KEEP_DAYS = 60, MAX_PER_NOTE = 40;
const MEDIA = new Set(['Images', 'Voice', 'Draw', 'Link', 'Place', 'Pdf']);

// ------------------------------------------------------------------ rules (pure)

/** A payload with its keys in one order: the phone and the browser write the same JSON differently. */
const steady = (v) => Array.isArray(v) ? v.map(steady)
  : v && typeof v === 'object' ? Object.fromEntries(Object.keys(v).sort().map((k) => [k, steady(v[k])])) : v;
const payload = (x) => { try { return x ? JSON.stringify(steady(JSON.parse(x))) : ''; } catch { return x; } };
const spansOf = (b) => (b.spans || []).map((s) => `${s.s},${s.e},${s.t}`).sort().join('|');
const sig = (b) => JSON.stringify([b.id, b.type, clean(b.text), !!b.done, b.indent || 0, spansOf(b), payload(b.x)]);
const sameContent = (a, b) => a.title === b.title && a.blocks.length === b.blocks.length && a.blocks.every((x, i) => sig(x) === sig(b.blocks[i]));

const weight = (b) => clean(b.text).trim().length + (MEDIA.has(b.type) ? 40 : 0);
const blank = (c) => !clean(c.title).trim() && c.blocks.every((b) => !weight(b));

/** Why [old] ({title, blocks}) should be kept before it becomes [next]; null = not worth it. */
export function reason(old, next, lastWriteAt, latestAt, now) {
  if (blank(old) || sameContent(old, next)) return null;
  const ids = new Set(next.blocks.map((b) => b.id));
  const gone = old.blocks.filter((b) => !ids.has(b.id) && weight(b) > 0);
  const sum = (l) => l.reduce((s, b) => s + weight(b), 0);
  if (gone.length >= 2 || sum(old.blocks) - sum(next.blocks) >= 60 || gone.some((b) => MEDIA.has(b.type))) return 'delete';
  if (now - lastWriteAt >= PAUSE || latestAt == null || now - latestAt >= STALE) return 'session';
  return null;
}

/** Ids of one note's versions that age out: all of 2 days (20 at most), then one a day, then one a week. */
export function thin(list, now) {
  const drop = [], seen = new Set();
  let recent = 0, kept = 0;
  for (const { id, at } of [...list].sort((a, b) => b.at - a.at)) {
    const age = now - at, d = new Date(at);
    const day = Math.round(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / DAY); // the local date
    const first = (k) => !seen.has(k) && !!seen.add(k);
    const keep = age > KEEP_DAYS * DAY ? false : age <= 2 * DAY ? recent++ < 20 : first(age <= 14 * DAY ? 'd' + day : 'w' + Math.floor(day / 7));
    if (keep && kept < MAX_PER_NOTE) kept++; else drop.push(id);
  }
  return drop;
}

/** Newest first. The same content kept twice in a row (here and on the phone) shows once, at the time it was first kept. */
export function tidy(list) {
  const s = [...list].sort((a, b) => b.at - a.at);
  return s.filter((v, i) => !s[i + 1] || !sameContent(v, s[i + 1]));
}

/** A row of a version against the same row now: 'same' | 'changed' | 'gone'. */
export function diffOf(b, h) {
  if (!h) return weight(b) ? 'gone' : 'same';
  return clean(h.text).trim() === clean(b.text).trim() && h.type === b.type && payload(h.x) === payload(b.x) ? 'same' : 'changed';
}
/** Rows with something in them that [v] doesn't have. */
export const addedSince = (v, blocks) => { const ids = new Set(v.blocks.map((b) => b.id)); return blocks.filter((b) => !ids.has(b.id) && weight(b)); };

// ------------------------------------------------------------------ the phone's JSON (Blocks.serialize / parse)

export const pack = (blocks) => JSON.stringify(blocks.map((b) => {
  const o = { id: b.id, type: b.type, text: b.text || '', done: !!b.done, indent: b.indent || 0 };
  if (b.x) try { o.x = JSON.parse(b.x); } catch { /* */ }
  if (b.spans?.length) o.spans = b.spans.map((s) => ({ s: s.s, e: s.e, t: s.t }));
  return o;
}));
export function unpack(json) {
  try {
    return JSON.parse(json).map((o) => ({
      id: String(o.id), type: o.type || 'P', text: o.text || '', done: !!o.done, indent: o.indent || 0,
      spans: (o.spans || []).map((s) => ({ s: s.s, e: s.e, t: s.t })), x: o.x ? JSON.stringify(o.x) : '',
    }));
  } catch { return []; }
}
const read = (d) => ({ id: d.id, at: Number(d.get('at')) || 0, title: d.get('title') || '', why: d.get('why') || 'session', blocks: unpack(d.get('blocks')) });

// ------------------------------------------------------------------ cloud

const col = (uid) => collection(fb.db, 'users', uid, 'versions');
const of = (uid, noteId) => query(col(uid), where('noteId', '==', noteId));
/** noteId → its versions, fetched once the note is first written here. */
let known = new Map();
/** noteId → the last thing queued for it: one at a time, so a version is compared with the one before it. */
let lines = new Map();
export function forget() { known = new Map(); lines = new Map(); }

function queue(noteId, f) {
  const p = (lines.get(noteId) || Promise.resolve()).then(f).catch(() => {});
  lines.set(noteId, p);
  return p;
}
async function listOf(uid, noteId) {
  const cache = known;
  if (cache.has(noteId)) return cache.get(noteId);
  let l;
  try { l = (await getDocs(of(uid, noteId))).docs.map(read); } catch { return []; }
  cache.set(noteId, l);
  return l;
}
const latest = (l) => l.reduce((a, b) => (!a || b.at > a.at ? b : a), null);

function put(uid, noteId, list, c, why, at) {
  const last = latest(list);
  if (last && sameContent(last, c)) return;
  const v = { id: crypto.randomUUID(), at, title: c.title, blocks: c.blocks, why };
  const blocks = pack(c.blocks);
  if (new Blob([blocks, c.title]).size > 1_000_000) return; // a Firestore document's limit
  // not awaited: offline, the write waits and goes out later
  setDoc(doc(col(uid), v.id), { noteId, at, title: c.title, blocks, why }).catch(() => {});
  age(uid, noteId, [...list, v], at);
}
function age(uid, noteId, list, now) {
  const drop = new Set(thin(list, now));
  drop.forEach((id) => deleteDoc(doc(col(uid), id)).catch(() => {}));
  known.set(noteId, list.filter((v) => !drop.has(v.id)));
}

/** Right before [n] becomes [next] ({title, blocks}): keeps it as it is when the rules say so. */
export function keepBefore(uid, n, next) {
  const now = Date.now(), old = { title: n.title, blocks: n.blocks };
  if (!reason(old, next, n.updatedAt, null, now)) return;
  queue(n.id, async () => {
    const list = await listOf(uid, n.id);
    const why = reason(old, next, n.updatedAt, latest(list)?.at ?? null, now);
    if (why) put(uid, n.id, list, old, why, now);
  });
}
/** Keeps [n] as it is, whatever the rules say (an earlier version is about to replace it). */
export function keepNow(uid, n, why = 'restore') {
  const c = { title: n.title, blocks: n.blocks }, now = Date.now();
  if (!blank(c)) queue(n.id, async () => put(uid, n.id, await listOf(uid, n.id), c, why, now));
}
/** The note is deleted for good: so is its past. */
export function dropVersions(uid, noteId) {
  queue(noteId, async () => {
    (await getDocs(of(uid, noteId))).docs.forEach((d) => deleteDoc(d.ref).catch(() => {}));
    known.delete(noteId);
  });
}

/** Live list for the history sheet: cb(versions | null while the cloud hasn't answered yet). Returns the unsubscribe. */
export function watchVersions(uid, noteId, cb) {
  let aged = false;
  return onSnapshot(of(uid, noteId), { includeMetadataChanges: true }, (s) => {
    const list = s.docs.map(read);
    if (s.metadata.fromCache) { cb(list.length || !navigator.onLine ? tidy(list) : null); return; }
    known.set(noteId, list);
    if (!aged) { aged = true; age(uid, noteId, list, Date.now()); }
    cb(tidy(known.get(noteId)));
  }, () => cb([]));
}
