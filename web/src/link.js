// Linked computers (like WhatsApp Web). Signed out: a QR code that the phone scans and approves —
// nothing about the account is typed here. Signed in: this computer is users/{uid}/linked/{dev};
// it stamps lastSeen, and the moment the phone disconnects it (deletes that record) it signs out
// and wipes its local copy. See functions/linked.js and the rules.
import { httpsCallable } from 'firebase/functions';
import { signInWithCustomToken, signOut } from 'firebase/auth';
import { doc, onSnapshot, updateDoc, deleteDoc, terminate, clearIndexedDbPersistence } from 'firebase/firestore';
import { setLock } from './devlock.js';
import qrcode from 'qrcode-generator';
import { fb } from './fb.js';
import { P } from './platform.js';
import { h, icon, toast, animate, settings } from './ui.js';

const call = (name, data) => httpsCallable(fb.fns, name)(data).then((r) => r.data);
export const LINK_URL = 'https://noted-ce451.web.app/link#';

function agent() {
  const ua = navigator.userAgent;
  const b = /Edg\//.test(ua) ? 'Edge' : /Firefox\//.test(ua) ? 'Firefox' : /OPR\//.test(ua) ? 'Opera' : /Chrome\//.test(ua) ? 'Chrome' : /Safari\//.test(ua) ? 'Safari' : 'דפדפן';
  const os = /Windows/.test(ua) ? 'Windows' : /Mac OS/.test(ua) ? 'Mac' : /Android/.test(ua) ? 'Android' : /iPhone|iPad/.test(ua) ? 'iPhone' : /Linux/.test(ua) ? 'Linux' : '';
  return os ? `${b} · ${os}` : b;
}
const about = async () => ({ platform: P.platform, host: (await P.host?.().catch(() => '')) || '', agent: agent() });

// ------------------------------------------------------------------ the QR on the sign-in screen

// The first code is asked for as soon as the app starts on a computer that was signed out, while
// sign-in state still loads: the server call (often a cold start) runs alongside instead of after it.
let early = null;
export function prefetchPair() {
  early = { at: Date.now(), p: about().then((a) => call('pairStart', a)) };
  early.p.catch(() => {});
}
function takeEarly() {
  const e = early;
  early = null;
  return e && Date.now() - e.at < 60e3 ? e.p : null;
}

/** The QR panel; it renews its code by itself a few times, then waits for a click. */
export function qrPanel() {
  const box = h('div.qr-box');
  const note = h('p.qr-state');
  const el = h('div.qr',
    box,
    h('ol.qr-steps',
      h('li', 'פותחים את ', h('b', 'noted'), ' בטלפון'),
      h('li', h('b', 'הגדרות'), ' ← ', h('b', 'מכשירים מקושרים')),
      h('li', h('b', 'קישור מכשיר'), ' וסורקים את הקוד')),
    note,
  );
  let stopped = false, unsub = null, timer = 0, rounds = 0;
  const clear = () => { unsub?.(); unsub = null; clearTimeout(timer); };

  async function round() {
    if (stopped) return;
    clear();
    rounds++;
    box.className = 'qr-box';
    box.replaceChildren(h('i.qr-spin'));
    note.textContent = '';
    let pair;
    try { pair = await (takeEarly() || call('pairStart', await about())); } catch {
      box.replaceChildren(retry('לנסות שוב'));
      note.textContent = 'אין חיבור לשרת כרגע';
      return;
    }
    if (stopped) return;
    const q = qrcode(0, 'M');
    q.addData(LINK_URL + pair.id);
    q.make();
    const code = h('div.qr-code', { html: q.createSvgTag({ cellSize: 4, margin: 0, scalable: true }) });
    box.replaceChildren(code, h('span.qr-mark', 'n'));
    animate(code, [{ opacity: 0, transform: 'scale(.94)' }, { opacity: 1, transform: 'none' }], 'touch');
    unsub = onSnapshot(doc(fb.db, 'pairs', pair.id), async (s) => {
      const st = s.get('status');
      if (st === 'approving') { box.classList.add('busy'); note.textContent = 'מאשרים בטלפון…'; }
      if (st !== 'approved') return;
      clear();
      box.classList.add('busy', 'ok');
      note.textContent = 'אושר בטלפון — מתחבר…';
      try {
        const r = await call('pairClaim', { id: pair.id, secret: pair.secret });
        if (!r.token) throw new Error('no token');
        await signInWithCustomToken(fb.auth, r.token);
      } catch {
        note.textContent = 'החיבור לא הושלם — סורקים קוד חדש';
        round();
      }
    }, () => {});
    timer = setTimeout(() => (rounds < 6 ? round() : stale()), Math.max(20e3, pair.exp - Date.now() - 4000));
  }
  function stale() {
    clear();
    box.classList.add('stale');
    box.append(retry('קוד חדש'));
    rounds = 0;
  }
  const retry = (label) => h('button.qr-retry.press', { on: { click: round } }, icon('arrow-clockwise'), label);

  round();
  return { el, stop() { stopped = true; clear(); } };
}

// ------------------------------------------------------------------ this computer, once signed in

let me = null; // { uid, dev, unsub, beat }
let leaving = false;

/**
 * Signed in with Google here: become a linked device too (so the phone lists it and can cut it
 * off). Resolves once the session is the linked one; when the server can't, it stays as it was.
 */
export async function ensureLinked(user) {
  if (!P.linkSessions) return;
  const t = await user.getIdTokenResult();
  if (t.claims.dev) return;
  try {
    const r = await call('linkSession', await about());
    if (r?.token) await signInWithCustomToken(fb.auth, r.token);
  } catch { /* functions not there yet: stay signed in as before */ }
}

/** Keeps lastSeen fresh and signs out the moment the record goes. */
export async function watchDevice(user) {
  stopWatch();
  const dev = (await user.getIdTokenResult()).claims.dev;
  if (!dev) return;
  const ref = doc(fb.db, 'users', user.uid, 'linked', dev);
  const stamp = () => updateDoc(ref, { lastSeen: Date.now() }).catch(() => {});
  stamp();
  me = { uid: user.uid, dev, beat: setInterval(stamp, 20 * 60e3) };
  me.unsub = onSnapshot(ref, (s) => {
    if (!s.exists()) { cut(); return; }
    setLock(s.get('lock'), user.uid, dev, s.get('name')); // categories the phone locked here
  }, (e) => { if (String(e?.code).includes('permission-denied')) cut(); });
}
function stopWatch() {
  if (!me) return;
  me.unsub?.();
  clearInterval(me.beat);
  me = null;
}
export const linkedDev = () => me?.dev || null;

/** Disconnected from the phone: out, and nothing of the account stays on this computer. */
async function cut() {
  if (leaving) return;
  stopWatch();
  settings.set('cutNotice', true);
  await wipe();
}

/** Sign-out from here: off the phone's list first. */
export async function leave() {
  leaving = true;
  if (me) { const ref = doc(fb.db, 'users', me.uid, 'linked', me.dev); stopWatch(); await deleteDoc(ref).catch(() => {}); }
  await wipe();
}

async function wipe() {
  await signOut(fb.auth).catch(() => {});
  try { indexedDB.deleteDatabase('noted-outbox'); } catch { /* */ }
  try { await terminate(fb.db); await clearIndexedDbPersistence(fb.db); } catch { /* */ }
  location.reload();
}

/** After a reload that followed a remote disconnect. */
export function cutNotice() {
  if (!settings.get('cutNotice', false)) return;
  settings.set('cutNotice', false);
  setTimeout(() => toast('המחשב הזה נותק מהחשבון דרך הטלפון', { icon: 'link-break', ms: 9000 }), 600);
}
