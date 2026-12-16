// Categories the phone locked on this computer (users/{uid}/linked/{dev}.lock — set from the phone's
// "linked devices" → settings of this device). Their notes stay out of everything here — lists,
// search, widgets, reminders — until the category is opened with the phone's app code, or with a
// fingerprint on the phone (a request the phone answers). Leaving the category, or hiding the
// window, locks it again.
//
// A screen-level lock, like the phone's own note lock: it keeps the notes off this screen.
import { collection, doc, addDoc, onSnapshot, deleteDoc } from 'firebase/firestore';
import { fb } from './fb.js';
import { S, setHidden } from './model.js';
import { h, icon, haptic, animate } from './ui.js';

const L = { cats: new Set(), code: '', bio: false, name: '', uid: '', dev: '' };
/** Lock keys (a locked category id) opened for this visit. */
const open = new Set();
let fails = 0;
let waitUntil = 0;
let pendingOpen = null; // a note asked for while its category was locked: opened once it unlocks
let onOpened = null;

const parentOf = (id) => S.cats.find((c) => c.id === id)?.parent || '';

/** The locked category that holds [catId] (the highest one locked), or ''. */
export function lockOf(catId) {
  let key = '';
  for (let id = catId, guard = 0; id && guard < 12; id = parentOf(id), guard++) if (L.cats.has(id)) key = id;
  return key;
}
export const isLocked = (catId) => { const k = catId && lockOf(catId); return !!k && !open.has(k); };
export const anyLocks = () => L.cats.size > 0;
const hides = (n) => !!n.categoryId && isLocked(n.categoryId);
const apply = () => setHidden(L.cats.size ? hides : () => false);

/** From the linked-device record (link.js): what the phone set for this computer. */
export function setLock(lock, uid, dev, name) {
  L.uid = uid; L.dev = dev; L.name = name || '';
  const cats = new Set(Array.isArray(lock?.cats) ? lock.cats.filter((x) => typeof x === 'string') : []);
  L.code = typeof lock?.code === 'string' ? lock.code : '';
  L.bio = !!lock?.bio;
  const same = cats.size === L.cats.size && [...cats].every((x) => L.cats.has(x));
  L.cats = cats;
  for (const k of [...open]) if (!cats.has(k)) open.delete(k);
  if (!same) apply();
}

/** The view moved to [view]: every category but the one shown there locks again. */
export function relockFor(view) {
  if (!open.size) return;
  const keep = view.startsWith('cat:') ? lockOf(view.slice(4)) : '';
  let changedAny = false;
  for (const k of [...open]) if (k !== keep) { open.delete(k); changedAny = true; }
  if (changedAny) apply();
}
export function relockAll() { if (open.size) { open.clear(); apply(); } }
document.addEventListener('visibilitychange', () => { if (document.hidden) relockAll(); });

/** [fn] runs with the note id once a locked note asked for is opened. */
export function whenOpened(fn) { onOpened = fn; }
export function askFor(noteId) { pendingOpen = noteId; }

function unlock(key) {
  open.add(key);
  fails = 0;
  apply();
  haptic('confirm');
  const id = pendingOpen;
  pendingOpen = null;
  if (id && S.notes.get(id)) setTimeout(() => onOpened?.(id), 260);
}

// ------------------------------------------------------------------ the code (same hash as the phone's Privacy)

const b64 = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));
async function codeOk(code) {
  const [s, hsh] = L.code.split(':');
  if (!s || !hsh) return false;
  const key = await crypto.subtle.importKey('raw', new TextEncoder().encode(code), 'PBKDF2', false, ['deriveBits']);
  const bits = new Uint8Array(await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-1', salt: b64(s), iterations: 20000 }, key, 256));
  const want = b64(hsh);
  let diff = bits.length ^ want.length;
  for (let i = 0; i < Math.min(bits.length, want.length); i++) diff |= bits[i] ^ want[i];
  return diff === 0;
}

// ------------------------------------------------------------------ the panel in place of the stack

const CODE_LEN = 4;

export function lockPanel(catId, catName) {
  const key = lockOf(catId);
  let code = '';
  let busy = false;
  let req = null; // { ref, unsub, timer }
  const dots = h('div.lk-dots', ...Array.from({ length: CODE_LEN }, () => h('i.lk-dot')));
  const msg = h('p.lk-msg', { 'aria-live': 'polite' });
  const input = h('input.lk-input', {
    type: 'password', inputmode: 'numeric', autocomplete: 'off', maxlength: CODE_LEN, 'aria-label': 'הקוד של noted בטלפון',
    on: {
      input: () => {
        input.value = input.value.replace(/\D/g, '').slice(0, CODE_LEN);
        if (input.value.length > code.length) haptic('tick');
        code = input.value;
        paintDots();
        if (code.length === CODE_LEN) check();
      },
    },
  });
  const paintDots = () => [...dots.children].forEach((d, i) => d.classList.toggle('on', i < code.length));
  const say = (t, bad = false) => { msg.textContent = t; msg.classList.toggle('bad', bad); };

  async function check() {
    if (busy) return;
    const left = waitUntil - Date.now();
    if (left > 0) { reject(`יותר מדי ניסיונות. אפשר שוב בעוד ${Math.ceil(left / 1000)} שנ׳`); return; }
    if (!L.code) { reject('בטלפון עוד אין קוד לנעילה — קובעים אותו שם'); return; }
    busy = true;
    const ok = await codeOk(code).catch(() => false);
    busy = false;
    if (ok) { stopReq(); unlock(key); return; }
    fails++;
    if (fails >= 5) { fails = 0; waitUntil = Date.now() + 30_000; reject('יותר מדי ניסיונות. אפשר שוב בעוד 30 שנ׳'); }
    else reject('קוד שגוי');
  }
  function reject(t) {
    haptic('reject');
    say(t, true);
    code = ''; input.value = ''; paintDots();
    animate(dots, [{ transform: 'translateX(0)' }, { transform: 'translateX(-10px)' }, { transform: 'translateX(8px)' }, { transform: 'translateX(-4px)' }, { transform: 'none' }], 'touch');
  }

  // a fingerprint on the phone: a request it answers (a notification there)
  const bioBtn = L.bio ? h('button.btn.quiet.press.lk-bio', { on: { click: () => (req ? stopReq(true) : askPhone()) } }) : null;
  const paintBio = () => bioBtn?.replaceChildren(icon(req ? 'x' : 'fingerprint'), req ? 'ביטול הבקשה' : 'פתיחה בטביעת אצבע בטלפון');
  paintBio();
  async function askPhone() {
    haptic('medium');
    try {
      const ref = await addDoc(collection(fb.db, 'users', L.uid, 'unlocks'), {
        dev: L.dev, devName: L.name, cat: key, catName: S.cats.find((c) => c.id === key)?.name || catName, at: Date.now(), status: 'waiting',
      });
      req = { ref };
      req.unsub = onSnapshot(ref, (s) => {
        const st = s.get('status');
        if (st === 'approved') { stopReq(); unlock(key); }
        else if (st === 'denied') { stopReq(); say('הבקשה נדחתה בטלפון', true); haptic('reject'); }
      }, () => {});
      req.timer = setTimeout(() => { stopReq(true); say('הטלפון לא ענה — נסו שוב, או הקלידו את הקוד', true); }, 120_000);
      say('נשלחה בקשה לטלפון — מאשרים שם בטביעת אצבע');
      paintBio();
    } catch {
      req = null;
      say('הבקשה לא נשלחה — בדקו את החיבור', true);
    }
  }
  function stopReq(remove = false) {
    if (!req) return;
    req.unsub?.(); clearTimeout(req.timer);
    if (remove) deleteDoc(req.ref).catch(() => {});
    else setTimeout(() => deleteDoc(req.ref).catch(() => {}), 0);
    req = null;
    paintBio();
    if (remove) say('');
  }

  const panel = h('div.lk', { dataset: { cat: catId } },
    h('div.lk-ico', icon('lock-simple', true)),
    h('h3', `${catName} נעולה במחשב הזה`),
    h('p.lk-sub', 'מקלידים את הקוד של noted בטלפון'),
    h('label.lk-field', dots, input),
    msg,
    bioBtn,
  );
  // focus once it's on screen; leaving the view drops a request still waiting
  requestAnimationFrame(() => input.focus({ preventScroll: true }));
  const obs = new MutationObserver(() => { if (!panel.isConnected) { stopReq(true); obs.disconnect(); } });
  requestAnimationFrame(() => panel.parentNode && obs.observe(panel.parentNode, { childList: true }));
  return panel;
}

/** A locked category's mark in lists. */
export const lockMark = () => h('span.nav-lock', { title: 'נעולה במחשב הזה' }, icon('lock-simple', true));
