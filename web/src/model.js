// The cloud as the app keeps it (see app/.../sync/Sync.kt): notes/{id} with a `blocks` map,
// my categories, my time reminders, my TV screens. Live listeners feed `S`; writes follow the
// app's shapes exactly so the phone merges them like any other device.
import {
  collection, doc, query, where, onSnapshot, setDoc, updateDoc, deleteDoc, serverTimestamp,
  deleteField, FieldPath, getDoc,
} from 'firebase/firestore';
import { ref as sref, getDownloadURL, uploadBytes } from 'firebase/storage';
import { httpsCallable } from 'firebase/functions';
import { fb } from './fb.js';
import { sameSpans } from './rich.js';
import { keepBefore, keepNow, dropVersions, forget } from './versions.js';
import { makeOutbox } from './outbox.js';
import { toLocal, parseRule, next, fromLocal } from './repeat.js';

export const S = {
  user: null,
  /** What this place may show now: [all] minus the notes the phone locked here (devlock.js). */
  notes: new Map(),
  all: new Map(),
  cats: [],
  reminders: new Map(),
  places: new Map(),
  placeRems: new Map(),
  screens: [],
  /** Media file name → the text the phone read in it; filled from the first search on ([wantOcr]). */
  ocr: new Map(),
  ready: { notes: false, cats: false },
  listeners: new Set(),
};
export const changed = (what) => S.listeners.forEach((f) => f(what));

let hidden = () => false;
function refilter() {
  S.notes = new Map([...S.all].filter(([, n]) => !hidden(n)));
}
/** In [S.all] but kept off this screen (a category locked on this computer). */
export const isHidden = (id) => { const n = S.all.get(id); return !!n && hidden(n); };
/** Keeps notes for which [fn] is true out of [S.notes] (and so out of every list, search and widget here). */
export function setHidden(fn) {
  hidden = fn;
  refilter();
  if (S.ready.notes) changed('notes');
}

export const COLORS = ['Butter', 'Peach', 'Rose', 'Lilac', 'Sky', 'Mint', 'Sage', 'Sand'];
export const COLOR_NAMES = { Butter: 'חמאה', Peach: 'אפרסק', Rose: 'ורד', Lilac: 'לילך', Sky: 'שמיים', Mint: 'מנטה', Sage: 'מרווה', Sand: 'חול' };
export const TEXT_TYPES = new Set(['P', 'H1', 'H2', 'H3', 'Quote', 'Bullet', 'Num', 'Check']);
const PERSONAL = new Set(['categoryId', 'pinned', 'pinCat', 'favorite', 'archived', 'trashedAt', 'position']);
export const uuid = () => crypto.randomUUID();

let unsub = [];

export function start(user) {
  stop();
  S.user = user;
  const me = user.uid;
  outbox.resume();
  const db = fb.db;
  unsub.push(onSnapshot(query(collection(db, 'notes'), where('memberIds', 'array-contains', me)), (s) => {
    for (const ch of s.docChanges()) {
      if (ch.type === 'removed') S.all.delete(ch.doc.id);
      else { const n = parse(ch.doc, me); if (n) S.all.set(n.id, n); else S.all.delete(ch.doc.id); }
    }
    refilter();
    S.ready.notes = true;
    changed('notes');
  }, (e) => changed({ error: e })));
  unsub.push(onSnapshot(collection(db, 'users', me, 'categories'), (s) => {
    S.cats = s.docs.map((d) => ({ id: d.id, ...d.data() })).filter((c) => !c.deleted)
      .map((c) => ({ id: c.id, name: c.name || '', icon: c.icon || 'folder', position: c.position ?? 0, parent: c.parent || '' }))
      .sort((a, b) => a.position - b.position);
    S.ready.cats = true;
    refilter(); // a locked category's family follows the tree
    changed('cats');
  }));
  unsub.push(onSnapshot(collection(db, 'users', me, 'reminders'), (s) => {
    S.reminders = new Map(s.docs.filter((d) => !d.get('deleted')).map((d) => [d.id, { id: d.id, ...d.data() }]));
    changed('reminders');
  }));
  // place reminders are set on the phone (geofences); the site shows them and can remove them
  unsub.push(onSnapshot(collection(db, 'users', me, 'places'), (s) => {
    S.places = new Map(s.docs.filter((d) => !d.get('deleted')).map((d) => [d.id, { id: d.id, ...d.data() }]));
    changed('reminders');
  }));
  unsub.push(onSnapshot(collection(db, 'users', me, 'placeReminders'), (s) => {
    S.placeRems = new Map(s.docs.filter((d) => !d.get('deleted')).map((d) => [d.id, { id: d.id, ...d.data() }]));
    changed('reminders');
  }));
  unsub.push(onSnapshot(query(collection(db, 'screens'), where('owner', '==', me)), (s) => {
    S.screens = s.docs.map((d) => ({ id: d.id, ...d.data() }));
    changed('screens');
  }));
  setDoc(doc(db, 'users', me), { name: user.displayName || '', email: user.email || '', photo: user.photoURL || null, seenAt: serverTimestamp() }, { merge: true }).catch(() => {});
}

let ocrOn = false;
/** What pictures and PDFs say, read by the phone: fetched only once someone searches. */
export function wantOcr() {
  if (ocrOn || !S.user) return;
  ocrOn = true;
  unsub.push(onSnapshot(collection(fb.db, 'users', S.user.uid, 'ocr'), (s) => {
    for (const ch of s.docChanges()) {
      if (ch.type === 'removed') S.ocr.delete(ch.doc.id);
      else S.ocr.set(ch.doc.id, String(ch.doc.get('t') || '').replace(/\s+/g, ' '));
    }
    changed('ocr');
  }, () => {}));
}

export function stop() {
  unsub.forEach((u) => u());
  unsub = [];
  forget();
  S.notes.clear(); S.all.clear(); S.cats = []; S.reminders.clear(); S.places.clear(); S.placeRems.clear(); S.screens = []; S.ocr.clear(); ocrOn = false;
  S.ready = { notes: false, cats: false };
}

/** A note document as [me] sees it (my personal fields if it's someone else's). */
function parse(d, me) {
  const x = d.data();
  if (!x.owner) return null;
  const mine = x.owner === me;
  const my = mine ? null : (x.u?.[me] || {});
  const pick = (k, def) => (mine ? (x[k] ?? def) : (my[k] ?? def));
  if (!mine && x.trashedAt) return null; // the owner binned it
  const blocks = Object.entries(x.blocks || {}).map(([id, b]) => ({
    id, o: Number(b.o) || 0, type: b.type || 'P', text: b.text || '', done: !!b.done, indent: b.indent || 0,
    spans: (b.spans || []).map((s) => ({ s: s.s, e: s.e, t: s.t })), x: b.x || '', by: b.by || '',
  })).sort((a, b) => a.o - b.o || (a.id < b.id ? -1 : 1));
  const members = x.members || { [x.owner]: 'owner' };
  return {
    id: d.id, owner: x.owner, mine, role: members[me] || (mine ? 'owner' : 'viewer'),
    title: x.title || '', color: x.color || 'Butter',
    categoryId: pick('categoryId', x.folder || ''), pinned: !!pick('pinned', false), pinCat: pick('pinCat', '') || '', favorite: !!pick('favorite', false),
    archived: !!pick('archived', false), trashedAt: pick('trashedAt', null), position: Number(pick('position', 0)) || 0,
    createdAt: x.createdAt || 0, updatedAt: x.updatedAt || 0,
    members, people: x.people || {}, folder: x.folder || '', blocks,
    shared: Object.keys(members).length > 1,
  };
}

export const canEdit = (n) => n.role !== 'viewer';
const me = () => S.user.uid;
const person = () => ({ n: S.user.displayName || (S.user.email || '').split('@')[0], p: S.user.photoURL || null });
const blockMap = (b) => ({ o: b.o, type: b.type, text: b.text, done: !!b.done, indent: b.indent || 0, spans: b.spans || [], x: b.x || '', by: me() });

/** Personal / shared meta fields (category, pin, …, title, colour). */
/** Pinned on top in a view ('all', 'cat:<id>', …): pinned everywhere, or in that one category (pinned from inside it). */
export const pinnedIn = (n, view) => n.pinned || (!!n.pinCat && view === 'cat:' + n.pinCat);
/** The fields that pin / unpin [n] as seen from [view]: from a category, only there; unpinning clears both. */
export const pinFields = (n, view) => pinnedIn(n, view) ? { pinned: false, pinCat: '' }
  : view.startsWith('cat:') ? { pinCat: view.slice(4) } : { pinned: true, pinCat: '' };

export async function setMeta(n, fields, { keep = true } = {}) {
  if (keep && 'title' in fields && canEdit(n)) keepBefore(me(), n, { title: fields.title, blocks: n.blocks });
  const args = [];
  let content = false;
  for (const [k, v] of Object.entries(fields)) {
    if (PERSONAL.has(k)) args.push(n.mine ? new FieldPath(k) : new FieldPath('u', me(), k), v);
    else if (canEdit(n)) { args.push(new FieldPath(k), v); content = true; }
  }
  if (content || n.mine) args.push(new FieldPath('updatedAt'), Date.now(), new FieldPath('by'), me(), new FieldPath('at'), serverTimestamp());
  if (args.length) await updateDoc(doc(fb.db, 'notes', n.id), ...args);
}

/** Changed blocks (and removed ids) of one note, in one write; [keep]: what it replaces may become an earlier version. */
export async function writeBlocks(n, changedBlocks, removedIds = [], { keep = true } = {}) {
  if (!canEdit(n) || (!changedBlocks.length && !removedIds.length)) return;
  if (keep) {
    const set = new Map(changedBlocks.map((b) => [b.id, b])), had = new Set(n.blocks.map((b) => b.id));
    const after = [...n.blocks.filter((b) => !removedIds.includes(b.id)).map((b) => set.get(b.id) || b), ...changedBlocks.filter((b) => !had.has(b.id))];
    keepBefore(me(), n, { title: n.title, blocks: after.sort((a, b) => a.o - b.o || (a.id < b.id ? -1 : 1)) });
  }
  const args = [];
  for (const b of changedBlocks) args.push(new FieldPath('blocks', b.id), blockMap(b));
  for (const id of removedIds) args.push(new FieldPath('blocks', id), deleteField());
  args.push(new FieldPath('updatedAt'), Date.now(), new FieldPath('by'), me(), new FieldPath('at'), serverTimestamp());
  await updateDoc(doc(fb.db, 'notes', n.id), ...args);
}

export const sameBlock = (a, b) => a.type === b.type && a.text === b.text && !!a.done === !!b.done && (a.indent || 0) === (b.indent || 0) && sameSpans(a.spans, b.spans) && (a.x || '') === (b.x || '') && a.o === b.o;

export async function createNote({ title = '', blocks = null, color = null, categoryId = '' } = {}) {
  const id = uuid();
  const now = Date.now();
  const list = blocks || [{ id: uuid(), type: 'P', text: '', done: false, indent: 0, spans: [], x: '' }];
  list.forEach((b, i) => { b.o = i + 1; });
  const minPos = Math.min(0, ...[...S.all.values()].map((x) => x.position));
  // no category asked for ("all notes"): "בית", else the first — the phone's rule (CatTree.home). Never
  // one locked here, or the new note would vanish the moment it lands
  if (!categoryId) {
    const open = S.cats.filter((c) => !hidden({ categoryId: c.id }));
    const tops = open.filter((c) => !c.parent);
    categoryId = (tops.find((c) => c.name.trim() === 'בית') || tops.find((c) => c.id === 'home') || tops[0] || open[0])?.id || '';
  }
  const cat = S.cats.find((c) => c.id === categoryId);
  await setDoc(doc(fb.db, 'notes', id), {
    title, color: color || COLORS[Math.floor(Math.random() * COLORS.length)], categoryId,
    pinned: false, favorite: false, archived: false, trashedAt: null, position: minPos - 1, updatedAt: now,
    owner: me(), memberIds: [me()], members: { [me()]: 'owner' }, people: { [me()]: person() }, createdAt: now,
    blocks: Object.fromEntries(list.map((b) => [b.id, blockMap(b)])), by: me(), at: serverTimestamp(),
    ...(cat && !cat.parent && isFolder(cat.id) ? { folder: cat.id } : {}),
  });
  return id;
}
const isFolder = () => false; // shared folders are set up from the phone app

export async function deleteForever(n) {
  if (n.mine) { dropVersions(me(), n.id); await deleteDoc(doc(fb.db, 'notes', n.id)); }
  else await updateDoc(doc(fb.db, 'notes', n.id), new FieldPath('u', me(), 'trashedAt'), Date.now());
}

// ------------------------------------------------------------------ order + checklists

/** An order key between [a] and [b] (either may be missing). */
export function between(a, b) {
  if (a == null && b == null) return 1;
  if (a == null) return b - 1;
  if (b == null) return a + 1;
  return (a + b) / 2;
}

/** Port of sinkChecked (data/Blocks.kt): a ticked row sinks below the open ones of its list. */
export function sinkChecked(list, i) {
  const isC = (b) => b.type === 'Check';
  if (i < 0 || i >= list.length || !isC(list[i])) return list;
  const lvl = list[i].indent || 0;
  let s = i; while (s > 0 && isC(list[s - 1]) && (list[s - 1].indent || 0) >= lvl) s--;
  let e = i; while (e < list.length - 1 && isC(list[e + 1]) && (list[e + 1].indent || 0) >= lvl) e++;
  let k = s; while (k <= e && (list[k].indent || 0) > lvl) k++;
  const head = list.slice(s, k);
  const units = [];
  while (k <= e) { const st = k++; while (k <= e && (list[k].indent || 0) > lvl) k++; units.push([st, k]); }
  const mine = units.find(([a, b]) => i >= a && i < b);
  if (!mine) return list;
  const others = units.filter((u) => u !== mine);
  let at = list[i].done ? others.length : others.findIndex(([a]) => list[a].done);
  if (at < 0) at = others.length;
  const ordered = [...others]; ordered.splice(at, 0, mine);
  return [...list.slice(0, s), ...head, ...ordered.flatMap(([a, b]) => list.slice(a, b)), ...list.slice(e + 1)];
}

/** Port of doneLists: lists with something done → { rows, seam } (seam: the first done row at the list's own indent, or null). */
export function doneLists(list, done = (b) => b.done) {
  const out = [];
  for (let i = 0; i < list.length;) {
    if (list[i].type !== 'Check') { i++; continue; }
    const s = i; while (i < list.length && list[i].type === 'Check') i++;
    const rows = list.slice(s, i), lvl = Math.min(...rows.map((b) => b.indent || 0));
    if (rows.some(done)) out.push({ rows, seam: rows.find((x) => (x.indent || 0) === lvl && done(x)) || null });
  }
  return out;
}

/** Port of doneRows: every ticked row and whatever sits under it — folded away together. */
export function doneRows(list, done = (b) => b.done) {
  let under = -1;
  return list.filter((r) => {
    const lvl = r.indent || 0;
    if (r.type !== 'Check') { under = -1; return false; }
    if (under >= 0 && lvl > under) return true;
    under = done(r) ? lvl : -1;
    return under >= 0;
  });
}

/** Port of keptRows: clearing the done ones → [row, its indent then] for each that stays (an open row under a cleared one moves up a level). */
export function keptRows(rows) {
  let gone = [];
  const out = [];
  for (const r of rows) {
    const lvl = r.indent || 0;
    if (r.type !== 'Check') { gone = []; out.push([r, lvl]); continue; }
    while (gone.length && gone.at(-1) >= lvl) gone.pop();
    if (r.done) gone.push(lvl); else out.push([r, lvl - gone.length]);
  }
  return out;
}
export const clearedText = (n) => (n === 1 ? 'שורה אחת נוקתה' : `${n} שורות נוקו`);

/** Removes a note's ticked rows (from its card). → { count, undo } */
export async function clearDone(n) {
  const gone = n.blocks.filter((b) => b.type === 'Check' && b.done);
  const lifted = keptRows(n.blocks).filter(([b, lvl]) => (b.indent || 0) !== lvl);
  await writeBlocks(n, lifted.map(([b, indent]) => ({ ...b, indent })), gone.map((b) => b.id));
  return {
    count: gone.length,
    undo: () => {
      const now = S.notes.get(n.id) || n;
      const back = lifted.flatMap(([b]) => { const x = now.blocks.find((y) => y.id === b.id); return x ? [{ ...x, indent: b.indent || 0 }] : []; });
      return writeBlocks(now, [...gone, ...back]);
    },
  };
}

/** Port of Orders.assign: keeps the longest run of keys already in order, gives the rest new keys between their neighbours; returns those. */
export function reorder(list) {
  const n = list.length;
  const keys = list.map((b) => b.o);
  const tails = [], prev = new Array(n).fill(-1);
  for (let i = 0; i < n; i++) {
    let lo = 0, hi = tails.length;
    while (lo < hi) { const m = (lo + hi) >> 1; if (keys[tails[m]] < keys[i]) lo = m + 1; else hi = m; }
    if (lo > 0) prev[i] = tails[lo - 1];
    if (lo === tails.length) tails.push(i); else tails[lo] = i;
  }
  const keep = new Array(n).fill(false);
  let k = tails.length ? tails[tails.length - 1] : -1;
  while (k >= 0) { keep[k] = true; k = prev[k]; }
  const out = [];
  for (let i = 0; i < n; i++) {
    if (keep[i]) continue;
    let j = i; while (j < n && !keep[j]) j++;
    const a = i > 0 ? list[i - 1].o : null, b = j < n ? list[j].o : null, cnt = j - i;
    for (let t = 0; t < cnt; t++) {
      const o = a == null && b == null ? t + 1 : a == null ? b - (cnt - t) : b == null ? a + t + 1 : a + ((b - a) * (t + 1)) / (cnt + 1);
      list[i + t] = { ...list[i + t], o };
      out.push(list[i + t]);
    }
    i = j - 1;
  }
  return out;
}

export async function toggleCheck(n, blockId, to) {
  const list = n.blocks.map((b) => ({ ...b }));
  const i = list.findIndex((b) => b.id === blockId);
  if (i < 0) return;
  list[i].done = to ?? !list[i].done;
  const sunk = sinkChecked(list, i);
  const moved = reorder(sunk);
  const me2 = sunk.find((b) => b.id === blockId);
  const set = new Map([[me2.id, me2], ...moved.map((b) => [b.id, b])]);
  await writeBlocks(n, [...set.values()], [], { keep: false }); // like the phone: a tick isn't a round of editing
}

// ------------------------------------------------------------------ earlier versions (history.js)

/** [blocks] of a version with order keys that fit the note now: rows still here keep theirs where they can. */
function arrange(blocks, now) {
  const at = new Map(now.map((b) => [b.id, b.o]));
  const here = blocks.filter((b) => at.has(b.id)).map((b) => ({ ...b, o: at.get(b.id) }));
  reorder(here);
  const key = new Map(here.map((b) => [b.id, b.o]));
  const out = blocks.map((b) => ({ ...b, o: key.get(b.id) ?? null }));
  for (let i = 0; i < out.length; i++) {
    if (out[i].o != null) continue;
    let j = i; while (j < out.length && out[j].o == null) j++;
    const a = i ? out[i - 1].o : null, z = j < out.length ? out[j].o : null, cnt = j - i;
    for (let t = 0; t < cnt; t++) out[i + t].o = a == null ? (z ?? cnt + 1) - (cnt - t) : z == null ? a + t + 1 : a + ((z - a) * (t + 1)) / (cnt + 1);
    i = j - 1;
  }
  return out;
}

/** Title and rows of the note become exactly these. */
async function putContent(id, title, blocks) {
  const n = S.notes.get(id);
  if (!n || !canEdit(n)) throw new Error('read only');
  const have = new Map(n.blocks.map((b) => [b.id, b])), next = arrange(blocks, n.blocks), ids = new Set(next.map((b) => b.id));
  await Promise.all([
    writeBlocks(n, next.filter((b) => !have.has(b.id) || !sameBlock(have.get(b.id), b)), n.blocks.filter((b) => !ids.has(b.id)).map((b) => b.id), { keep: false }),
    title !== n.title ? setMeta(n, { title }, { keep: false }) : null,
  ]);
}
/** The whole version back (the note as it was is kept first). → { done, undo } */
export function restoreVersion(id, v) {
  const n = S.notes.get(id);
  keepNow(me(), n);
  return { done: putContent(id, v.title, v.blocks), undo: () => putContent(id, n.title, n.blocks) };
}
/** One row of a version back: its old content if it's still here, else under the row it used to follow. → { done, undo } */
export function restoreRow(id, b, v) {
  const n = S.notes.get(id);
  const now = () => S.notes.get(id) || n;
  const was = n.blocks.find((x) => x.id === b.id);
  if (was) return { done: writeBlocks(n, [{ ...b, o: was.o }]), undo: () => writeBlocks(now(), [was], [], { keep: false }) };
  const k = v.blocks.findIndex((x) => x.id === b.id), pos = (x) => n.blocks.findIndex((y) => y.id === x.id);
  const before = v.blocks.slice(0, k).reverse().map(pos).find((i) => i >= 0);
  const after = v.blocks.slice(k + 1).map(pos).find((i) => i >= 0);
  const i = before != null ? before + 1 : after ?? n.blocks.length;
  return { done: writeBlocks(n, [{ ...b, o: between(n.blocks[i - 1]?.o, n.blocks[i]?.o) }]), undo: () => writeBlocks(now(), [], [b.id], { keep: false }) };
}

// ------------------------------------------------------------------ categories

export async function createCategory(name, icon = 'folder', parent = '') {
  const id = uuid();
  const pos = Math.max(-1, ...S.cats.map((c) => c.position)) + 1;
  await setDoc(doc(fb.db, 'users', me(), 'categories', id), { name, icon, position: pos, parent, deleted: false });
  return id;
}

// ------------------------------------------------------------------ reminders

export const remId = (noteId, blockId = '') => (blockId ? `${noteId}:${blockId}` : noteId);

export async function setReminder(noteId, blockId, at, rep, sticky, dropAfter = false, ringOn = '') {
  const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  let first = at;
  if (rep.kind === 'days' && !rep.days.includes(at.getDay() === 0 ? 7 : at.getDay())) first = next(rep, at, new Date(at.getTime() - 1000)) || at;
  await setDoc(doc(fb.db, 'users', me(), 'reminders', remId(noteId, blockId)), {
    noteId, blockId, anchor: toLocal(at), occ: toLocal(first), zone, rule: ruleOfRep(rep),
    until: rep.until ? toLocal(rep.until).slice(0, 10) : null, fired: false, snoozeAt: null, sticky: !!sticky,
    dropAfter: !!dropAfter && rep.kind === 'none', ringOn: ringOn || '', at: Date.now(), deleted: false, by: 'web',
  });
}
import { ruleOf as ruleOfRep } from './repeat.js';

export async function removeReminder(id) {
  await setDoc(doc(fb.db, 'users', me(), 'reminders', id), { deleted: true, at: Date.now(), by: 'web' });
}

export async function removePlaceReminder(id) {
  await setDoc(doc(fb.db, 'users', me(), 'placeReminders', id), { deleted: true, at: Date.now(), by: 'web' });
}

export async function restorePlaceReminder(r) {
  const { id, ...rest } = r;
  await setDoc(doc(fb.db, 'users', me(), 'placeReminders', id), { ...rest, deleted: false, at: Date.now(), by: 'web' });
}

export async function patchReminder(r, fields) {
  await setDoc(doc(fb.db, 'users', me(), 'reminders', r.id), { ...strip(r), ...fields, at: Date.now(), by: 'web' });
}
const strip = (r) => { const { id, ...x } = r; return x; };

/** "Done": a one-shot goes (its line gets ticked); a series just quiets. */
export async function doneReminder(r) {
  if (parseRule(r.rule).kind !== 'none') return patchReminder(r, { snoozeAt: null });
  if (r.blockId) { const n = S.notes.get(r.noteId); if (n) await toggleCheck(n, r.blockId, true); }
  return removeReminder(r.id);
}

/** After ringing here: a series moves to its next occurrence, a one-shot is marked rung. */
export async function advanceReminder(r, now = Date.now()) {
  const rep = parseRule(r.rule, r.until);
  const fields = {};
  if (r.snoozeAt && r.snoozeAt <= now + 2000) fields.snoozeAt = null;
  const occ = fromLocal(r.occ, r.zone);
  if (!r.fired && occ && occ.getTime() <= now + 2000) {
    const anchor = fromLocal(r.anchor, r.zone) || occ;
    const nx = next(rep, anchor, new Date(Math.max(occ.getTime(), now)));
    if (nx) fields.occ = toLocal(nx); else fields.fired = true;
  }
  // "delete after it rings": nothing left pending → it goes (on every device)
  if (r.dropAfter && fields.fired && !(r.snoozeAt && r.snoozeAt > now + 2000)) return removeReminder(r.id);
  if (Object.keys(fields).length) await patchReminder(r, fields);
}

// ------------------------------------------------------------------ media

const urls = new Map();
/** Download URL of a media file: in the folder of whoever added it, else the owner's, else any member's. */
export async function mediaURL(n, b, name) {
  const key = name;
  if (urls.has(key)) return urls.get(key);
  if (!fb.storage) return null;
  const tries = [...new Set([b.by, n.owner, ...Object.keys(n.members)].filter(Boolean))];
  const p = (async () => {
    // refused in someone else's note: it only just opened to me (functions/media.js), so once more in a moment
    for (const wait of [0, 2500, 6000]) {
      if (wait) await new Promise((r) => setTimeout(r, wait));
      let refused = false;
      for (const u of tries) {
        try { return await getDownloadURL(sref(fb.storage, `users/${u}/media/${name}`)); } catch (e) { refused ||= e?.code === 'storage/unauthorized' && u !== me(); }
      }
      if (!refused || tries.length < 2) break;
    }
    urls.delete(key); // not there yet (still on its way from the phone): ask again next time
    return null;
  })();
  urls.set(key, p);
  return p;
}

/** An attached PDF's name without its extension. */
export const pdfLabel = (x) => String(x?.name || '').trim().replace(/\.pdf$/i, '').trim() || 'מסמך';

/** A media file name like the app's: 20 hex chars + extension. */
export const newMediaName = (ext) => [...crypto.getRandomValues(new Uint8Array(10))].map((x) => x.toString(16).padStart(2, '0')).join('') + '.' + ext;
/** Shows a file just made here from memory until (and after) it's uploaded. */
export const primeURL = (name, url) => urls.set(name, Promise.resolve(url));
const outbox = makeOutbox({
  me: () => S.user?.uid,
  // into my media folder, where the app looks for whatever I added
  send: async (name, blob) => {
    if (!fb.storage || !S.user) throw new Error('no storage');
    await uploadBytes(sref(fb.storage, `users/${me()}/media/${name}`), blob, { contentType: blob.type });
  },
  show: (name, blob) => primeURL(name, URL.createObjectURL(blob)),
});
/** Sends a file made here; false = not yet, it keeps trying (also after a restart). */
export const uploadMedia = (name, blob) => outbox.add(name, blob);
globalThis.addEventListener?.('online', () => outbox.kick());

/**
 * Shows media file [name] of block [b] in [img] and stays with it: a file still on its way, or one whose
 * address went stale (it was uploaded again), comes in by itself, not only the next time the note is opened.
 * [box] is marked `missing` meanwhile.
 */
export function showMedia(img, box, n, b, name) {
  let tries = 0;
  let timer = 0;
  // another picture took this place (the full-screen viewer pages in one <img>)
  const ours = () => img.dataset.f === name;
  img.dataset.f = name;
  const later = () => {
    if (!ours()) return;
    box?.classList.add('missing');
    clearTimeout(timer);
    if (tries < 8) timer = setTimeout(() => { if (img.isConnected && ours()) load(); }, Math.min(2000 * 2 ** tries++, 120e3));
  };
  const load = async () => {
    const u = await mediaURL(n, b, name);
    if (!ours()) return;
    if (!u) { later(); return; }
    img.onload = () => { if (ours()) box?.classList.remove('missing'); };
    img.onerror = () => { if (!ours()) return; if (!u.startsWith('blob:')) urls.delete(name); later(); };
    img.src = u;
  };
  return load();
}

// ------------------------------------------------------------------ screens (TV)

export function screenCopy(n) {
  return {
    t: (n.title || '').trim(), c: n.color, u: n.updatedAt || Date.now(),
    b: n.blocks.filter((b) => TEXT_TYPES.has(b.type) || b.type === 'Divider')
      .map((b) => ({ type: b.type, text: b.text, done: b.done, indent: b.indent || 0, spans: b.spans || [] })),
  };
}

export async function saveScreen(code, { name, noteIds, theme }) {
  const notes = {};
  noteIds.forEach((id) => { const n = S.notes.get(id); if (n) notes[id] = screenCopy(n); });
  const ex = await getDoc(doc(fb.db, 'screens', code)).catch(() => null);
  if (ex?.exists() && ex.get('owner') !== me()) throw new Error('taken');
  await setDoc(doc(fb.db, 'screens', code), { owner: me(), name: name || 'מסך', noteIds, notes, theme: theme || 'auto', at: Date.now() });
}
export const deleteScreen = (code) => deleteDoc(doc(fb.db, 'screens', code));

// ------------------------------------------------------------------ account

export async function deleteAccount() {
  await httpsCallable(fb.fns, 'deleteAccount', { timeout: 300000 })();
}
