// The Windows side of the shared web app: sign-in through the browser, reminders in the corner
// popup, desktop widgets fed from here, settings for the computer. Loaded before main.js.
import { GoogleAuthProvider, signInWithCredential } from 'firebase/auth';
import { P } from '../../web/src/platform.js';
import { S, writeBlocks, toggleCheck, doneReminder, patchReminder, uuid, canEdit, between } from '../../web/src/model.js';
import { h, $, icon, toast, haptic, animate, settings, hm, dayDiff, DAYS_FULL } from '../../web/src/ui.js';
import { clean } from '../../web/src/rich.js';
import { askFor } from '../../web/src/devlock.js';
import { dueAt, parseRule, repeatText } from '../../web/src/repeat.js';
import { invoke, listen, emitTo, SITE } from './tauri.js';

P.desktop = true;
P.platform = 'windows';
P.host = () => invoke('host_name');
document.documentElement.classList.add('desktop');
P.config = async () => (await fetch('./firebase.json')).json();

const editor = () => import('../../web/src/editor.js');
const openNote = async (id) => {
  await invoke('main_show');
  // in a category the phone locked here: its lock first, then the note
  const n = S.all.get(id);
  if (!S.notes.get(id) && n) { askFor(id); (await import('../../web/src/main.js')).go('cat:' + n.categoryId); return; }
  (await editor()).openEditor(id);
};

// ------------------------------------------------------------------ sign-in (browser → 127.0.0.1 → here)
P.signIn = async (auth) => {
  const state = [...crypto.getRandomValues(new Uint8Array(24))].map((b) => b.toString(36).padStart(2, '0')).join('').replace(/[^a-z0-9]/gi, '').slice(0, 32);
  const port = await invoke('auth_listen', { state });
  const got = new Promise((resolve) => {
    const un = listen('auth-token', (e) => { if (e.payload?.state === state) { un.then((f) => f()); resolve(e.payload); } });
  });
  await invoke('open_url', { url: `${SITE}/desktop-login.html?port=${port}&state=${state}` });
  toast('ממשיכים בדפדפן — אחרי ההתחברות חוזרים לכאן', { icon: 'globe-simple', ms: 15000 });
  const t = await got;
  await signInWithCredential(auth, GoogleAuthProvider.credential(t.id, t.at || null));
  toast('מחובר', { icon: 'check-circle' });
};

// links to the site open in the browser
addEventListener('click', (e) => {
  const a = e.target.closest?.('a[href]');
  if (!a) return;
  const href = a.getAttribute('href');
  if (href.startsWith('#') || href.startsWith('blob:')) return;
  e.preventDefault();
  invoke('open_url', { url: href.startsWith('/') ? SITE + href : a.href }).catch(() => {});
}, true);

// ------------------------------------------------------------------ reminders → corner popup
P.ring = (x) => {
  const r = S.reminders.get(x.id);
  const rep = r ? parseRule(r.rule, r.until) : { kind: 'none' };
  invoke('ring_show', { item: { ...x, repeat: rep.kind === 'none' ? '' : repeatText(rep), tone: settings.get('tone', 'bell'), vol: settings.get('toneVol', 0.8), theme: themeOf() } }).catch(() => {});
  return true;
};
listen('ring-action', async ({ payload: { id, act } }) => {
  const r = S.reminders.get(id);
  if (act === 'open') { const noteId = r?.noteId || id.split(':')[0]; openNote(noteId); return; }
  if (!r) return;
  if (act === 'done') await doneReminder(r);
  if (act === 'snooze') await patchReminder(r, { snoozeAt: Date.now() + 10 * 60e3 });
});

const themeOf = () => ({ theme: document.documentElement.dataset.theme, accent: document.documentElement.dataset.accent, font: document.documentElement.dataset.font });

// ------------------------------------------------------------------ widgets: data goes out from here
let widgets = [];
const refreshWidgets = async () => { widgets = await invoke('widget_list').catch(() => []); pushAll(); };
listen('widgets-changed', refreshWidgets);
listen('widget-ready', ({ payload }) => { const w = widgets.find((x) => x.id === payload?.id); if (w) push(w); else refreshWidgets(); });
refreshWidgets();

const TEXTY = new Set(['P', 'H1', 'H2', 'H3', 'Quote', 'Bullet', 'Num', 'Check', 'Divider']);
function noteData(id) {
  const n = S.notes.get(id);
  if (!n && S.all.get(id) && !S.all.get(id).trashedAt) return { id, locked: true };
  if (!n || n.trashedAt) return { missing: true };
  return {
    id: n.id, title: clean(n.title), color: n.color, canEdit: canEdit(n), shared: n.shared, pinned: n.pinned,
    blocks: n.blocks.filter((b) => TEXTY.has(b.type)).map((b) => ({ id: b.id, type: b.type, text: b.text, spans: b.spans, done: b.done, indent: b.indent })),
    media: n.blocks.filter((b) => !TEXTY.has(b.type)).length,
  };
}
function todayData() {
  const now = new Date();
  const list = [...S.reminders.values()].map((r) => ({ r, due: dueAt(r) }))
    .filter((x) => x.due != null && S.notes.get(x.r.noteId) && !S.notes.get(x.r.noteId).trashedAt)
    .sort((a, b) => a.due - b.due).slice(0, 30);
  return list.map(({ r, due }) => {
    const n = S.notes.get(r.noteId);
    const line = r.blockId ? n.blocks.find((b) => b.id === r.blockId) : null;
    const d = new Date(due), dd = dayDiff(d, now);
    const rep = parseRule(r.rule, r.until);
    return {
      id: r.id, noteId: n.id, color: n.color, due, late: due < now.getTime(),
      title: clean(line?.text || n.title).trim() || 'פתק',
      sub: [line ? clean(n.title) : '', repeatText(rep)].filter(Boolean).join(' · '),
      day: dd < 0 ? 'עבר' : dd === 0 ? 'היום' : dd === 1 ? 'מחר' : dd < 7 ? `יום ${DAYS_FULL[d.getDay()]}` : `${d.getDate()}/${d.getMonth() + 1}`,
      time: hm(d),
    };
  });
}
function push(w) {
  const base = { id: w.id, theme: themeOf(), layer: w.layer, kind: w.kind };
  let data;
  if (!S.user) data = { ...base, state: 'signed-out' };
  else if (!S.ready.notes) data = { ...base, state: 'loading' };
  else data = { ...base, state: 'ok', ...(w.kind === 'note' ? { note: noteData(w.noteId) } : { items: todayData() }) };
  emitTo(`w-${w.id}`, 'widget-data', data).catch(() => {});
}
let pushT = 0;
function pushAll() { clearTimeout(pushT); pushT = setTimeout(() => widgets.forEach(push), 120); }
P.onChange.push(pushAll);
// the theme can change from settings or from Windows
new MutationObserver(pushAll).observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme', 'data-accent', 'data-font'] });
setInterval(pushAll, 60e3); // "in 5 min" / "late" move with the clock

listen('widget-action', async ({ payload: a }) => {
  const n = a.noteId ? S.notes.get(a.noteId) : null;
  switch (a.type) {
    case 'toggle': if (n) await toggleCheck(n, a.blockId); break;
    case 'add': {
      if (!n || !canEdit(n) || !a.text?.trim()) break;
      // after the last open line: ticked ones stay sunk at the bottom
      const list = n.blocks;
      let i = list.length - 1;
      while (i >= 0 && list[i].type === 'Check' && list[i].done) i--;
      const type = list.some((b) => b.type === 'Check') ? 'Check' : 'P';
      await writeBlocks(n, [{ id: uuid(), o: between(list[i]?.o ?? null, list[i + 1]?.o ?? null), type, text: a.text.trim(), spans: [], done: false, indent: 0 }]);
      break;
    }
    case 'open': if (a.noteId) openNote(a.noteId); break;
    case 'new': await invoke('main_show'); document.querySelector('#new')?.click(); break;
    case 'done': { const r = S.reminders.get(a.remId); if (r) await doneReminder(r); break; }
    case 'snooze': { const r = S.reminders.get(a.remId); if (r) await patchReminder(r, { snoozeAt: Date.now() + 10 * 60e3 }); break; }
    case 'signin': await invoke('main_show'); break;
  }
});

// ------------------------------------------------------------------ note menu: put it on the desktop
P.noteRows.push((n, row) => [row('app-window', 'וידג׳ט על שולחן העבודה', async () => {
  await addWidget('note', n.id);
})]);
export async function addWidget(kind, noteId = null) {
  try {
    await invoke('widget_add', { kind, noteId });
    toast(kind === 'note' ? 'הפתק על שולחן העבודה' : 'התזכורות על שולחן העבודה', { icon: 'app-window' });
  } catch (e) {
    toast('הווידג׳ט לא נפתח — נסו שוב', { icon: 'warning-circle' });
  }
}

// ------------------------------------------------------------------ settings → "this computer"
const KEYS = [
  ['Ctrl + Alt + N', 'פתק חדש מכל מקום'],
  ['Ctrl + N', 'פתק חדש'],
  ['Ctrl + F', 'חיפוש'],
  ['Ctrl + 1…9', 'מעבר בין קטגוריות'],
  ['חיצים', 'מעבר בין פתקים'],
  ['Enter', 'פתיחת הפתק'],
  ['Delete', 'העברה לסל'],
  ['Ctrl + P', 'נעיצה'],
  ['Ctrl + D', 'וידג׳ט על שולחן העבודה'],
  ['Esc', 'סגירה'],
  ['Ctrl + B / I / U', 'מודגש / נטוי / קו תחתון'],
  ['Ctrl + Shift + X', 'קו חוצה'],
  ['Ctrl + Shift + 7 / 8 / 9', 'ממוספר / תבליטים / סימון'],
  ['Ctrl + Alt + 1…3', 'כותרת'],
  ['Ctrl + Alt + 0', 'טקסט רגיל'],
  ['Tab / Shift + Tab', 'הזחה ברשימה'],
  ['Ctrl + W', 'הסתרה למגש'],
  ['Ctrl + /', 'כל הקיצורים'],
];
export const keysList = () => h('div.keys', ...KEYS.map(([k, t]) => h('div.key-row', h('span', t), h('kbd', k))));

P.settings.push(() => {
  const auto = h('div.seg');
  const paintAuto = (on) => auto.replaceChildren(...[[true, 'מופעל'], [false, 'כבוי']].map(([v, l]) => h(`button.seg-item.press${on === v ? '.on' : ''}`, {
    on: { click: async () => { haptic('tick'); paintAuto(await invoke('autostart_set', { on: v }).catch(() => on)); } },
  }, l)));
  invoke('autostart_get').then(paintAuto).catch(() => {});
  listen('autostart-changed', () => invoke('autostart_get').then(paintAuto));

  const wlist = h('div.w-list');
  const paintW = async () => {
    const list = await invoke('widget_list').catch(() => []);
    const name = (w) => (w.kind === 'today' ? 'תזכורות קרובות' : clean(S.notes.get(w.noteId)?.title) || 'פתק');
    wlist.replaceChildren(...list.map((w) => h('div.w-row', icon(w.kind === 'today' ? 'bell-ringing' : 'note'), h('span', name(w)),
      h('button.icon-btn.sm.press', { 'aria-label': 'הסרה', title: 'הסרה מהשולחן', on: { click: async () => { await invoke('widget_remove', { id: w.id }); paintW(); } } }, icon('x')))),
    ...(list.length ? [] : [h('p.set-text', 'אין עדיין. מוסיפים פתק מהתפריט שלו (קליק ימני) → "וידג׳ט על שולחן העבודה".')]));
  };
  paintW();

  const ver = h('span.ver');
  invoke('app_version').then((v) => { ver.textContent = 'גרסה ' + v; });
  const upd = h('button.btn.dark.press', { on: { click: () => checkUpdate(true) } }, icon('arrows-clockwise'), 'בדיקת עדכונים');

  return [
    h('h3.set-sec', 'המחשב הזה'),
    h('section.set-card',
      h('div.set-line', h('div', h('b', 'הפעלה עם Windows'), h('small', 'noted נפתח במגש, כדי שתזכורות ווידג׳טים יעבדו')), auto),
      h('div.set-line', h('div', h('b', 'סגירת החלון'), h('small', 'noted ממשיך לרוץ במגש ליד השעון. יציאה מלאה — מהמגש.'))),
    ),
    h('h3.set-sec', 'וידג׳טים על שולחן העבודה'),
    h('section.set-card', wlist,
      h('button.btn.quiet.press', { on: { click: async () => { await addWidget('today'); paintW(); } } }, icon('plus'), 'וידג׳ט תזכורות קרובות')),
    h('h3.set-sec', 'קיצורי מקלדת'),
    h('section.set-card', keysList()),
    h('h3.set-sec', 'עדכונים'),
    h('section.set-card', h('div.set-line', h('div', h('b', 'noted למחשב'), ver), upd)),
  ];
});

// ------------------------------------------------------------------ updates: a banner on the main screen
let banner = null;
function hideBanner() {
  const el = banner; banner = null;
  if (!el) return;
  animate(el, [{ opacity: 1, transform: 'none' }, { opacity: 0, transform: 'translateY(-16px) scale(.97)' }], 'glide').finished.finally(() => el.remove());
}
function showBanner(v) {
  if (banner?.dataset.v === v) return;
  banner?.remove();
  const bar = h('i.upd-bar');
  const msg = h('small', 'ייסגר לרגע ויחזור מעודכן');
  const go = h('button.btn.dark.press.upd-go', { on: { click: () => install(go, msg, bar) } }, 'עדכון');
  banner = h('div.upd-banner', { role: 'status', dataset: { v } },
    h('span.upd-ic', icon('arrow-circle-down', true)),
    h('div.upd-txt', h('b', `גרסה ${v} מוכנה`), msg),
    go,
    h('button.icon-btn.press', { 'aria-label': 'אחר כך', title: 'אחר כך', on: { click: () => { settings.set('updLater', v); haptic('light'); hideBanner(); } } }, icon('x')),
    bar,
  );
  document.body.append(banner);
  animate(banner, [{ opacity: 0, transform: 'translateY(-24px) scale(.97)' }, { opacity: 1, transform: 'none' }], 'touch');
}
let lastCheck = 0;
export async function checkUpdate(manual = false) {
  lastCheck = Date.now();
  try {
    const v = await invoke('update_check');
    if (!v) { if (manual) toast('זו הגרסה האחרונה', { icon: 'check-circle' }); hideBanner(); return; }
    if (!manual && settings.get('updLater', '') === v) return;
    showBanner(v);
  } catch (e) {
    if (manual) toast('הבדיקה לא הצליחה — נסו שוב מאוחר יותר', { icon: 'warning-circle' });
  }
}
async function install(btn, msg, bar) {
  haptic('confirm');
  btn.classList.add('off');
  btn.textContent = 'מוריד…';
  banner?.classList.add('busy');
  try { await invoke('update_install'); } catch {
    btn.classList.remove('off'); btn.textContent = 'נסו שוב'; banner?.classList.remove('busy');
    msg.textContent = 'העדכון נכשל — בדקו את החיבור ונסו שוב';
    bar.style.transform = 'scaleX(0)';
    haptic('reject');
  }
}
listen('update-progress', ({ payload: [got, total] }) => {
  if (!banner) return;
  const p = total ? Math.min(1, got / total) : 0;
  $('.upd-bar', banner).style.transform = `scaleX(${p})`;
  $('.upd-go', banner).textContent = total ? `${Math.round(p * 100)}%` : 'מוריד…';
  if (p >= 1) $('.upd-txt small', banner).textContent = 'מתקין ומפעיל מחדש…';
});
// at start, every 30 min, and whenever the window comes back (tray, alt-tab) — at most every 3 min
setTimeout(() => checkUpdate(), 20e3);
setInterval(() => checkUpdate(), 30 * 60e3);
const onBack = () => { if (Date.now() - lastCheck > 3 * 60e3) checkUpdate(); };
listen('main-focus', onBack);
window.addEventListener('focus', onBack);
document.addEventListener('visibilitychange', () => { if (!document.hidden) onBack(); });

listen('new-note', () => document.querySelector('#new')?.click());
