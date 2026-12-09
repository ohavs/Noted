// Full keyboard control of the app window. The web app already has Esc (sheets, editor), Enter on a
// card, "n" and "/"; these add the desktop ones. Nothing here fires while typing, except Ctrl+N/F.
import { S, setMeta } from '../../web/src/model.js';
import { toast, sheet, haptic } from '../../web/src/ui.js';
import { go, noteMenu } from '../../web/src/main.js';
import { invoke } from './tauri.js';
import { keysList } from './setup.js';

const $ = (s) => document.querySelector(s);
const typing = (t) => t.closest?.('input, textarea, [contenteditable=true], [contenteditable=""]');
const editorOpen = () => !!document.querySelector('#overlay .ed-layer');
const layerOpen = () => !!document.querySelector('#overlay .layer');
const cards = () => [...document.querySelectorAll('#view .card[data-id]')];
const focused = () => document.activeElement?.closest?.('.card[data-id]');
const noteOf = (el) => el && S.notes.get(el.dataset.id);

/** The nearest card in a screen direction (dx, dy), by the cards' centres. */
function nearest(from, dx, dy) {
  const r0 = from.getBoundingClientRect();
  const c0 = { x: r0.left + r0.width / 2, y: r0.top + r0.height / 2 };
  let best = null, bestScore = Infinity;
  for (const el of cards()) {
    if (el === from) continue;
    const r = el.getBoundingClientRect();
    const vx = r.left + r.width / 2 - c0.x, vy = r.top + r.height / 2 - c0.y;
    const along = vx * dx + vy * dy;
    if (along <= 4) continue;
    const across = Math.abs(vx * dy) + Math.abs(vy * dx);
    const score = along + across * 2.2;
    if (score < bestScore) { bestScore = score; best = el; }
  }
  return best;
}
function focusCard(el) {
  if (!el) return;
  el.focus({ preventScroll: true });
  el.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
  haptic('tick');
}

addEventListener('keydown', (e) => {
  const ctrl = e.ctrlKey || e.metaKey;
  const k = e.key.toLowerCase();
  const code = e.code;

  // anywhere, even while typing
  if (ctrl && !e.shiftKey && code === 'KeyN') { e.preventDefault(); if (!editorOpen()) $('#new')?.click(); return; }
  if (ctrl && (code === 'KeyF' || code === 'KeyK')) {
    if (editorOpen()) return;
    e.preventDefault(); const q = $('#q'); q?.focus(); q?.select(); return;
  }
  if (ctrl && code === 'KeyW') { e.preventDefault(); invoke('main_hide'); return; }
  if (ctrl && code === 'KeyQ' && e.shiftKey) { e.preventDefault(); invoke('quit'); return; }
  if (ctrl && (code === 'Slash' || k === '/')) { e.preventDefault(); sheet('קיצורי מקלדת', keysList()); return; }
  if (e.key === 'F1') { e.preventDefault(); sheet('קיצורי מקלדת', keysList()); return; }

  // in the search box: ↓ goes into the notes, Esc clears
  if (e.target.id === 'q') {
    if (e.key === 'ArrowDown' || e.key === 'Enter') { e.preventDefault(); focusCard(cards()[0]); }
    if (e.key === 'Escape' && e.target.value) { e.preventDefault(); e.target.value = ''; e.target.dispatchEvent(new Event('input')); }
    return;
  }
  if (typing(e.target) || editorOpen()) return;
  if (layerOpen()) return;

  // categories: Ctrl+1…9 (1 = all notes), Ctrl+0 = reminders, Ctrl+, = settings
  if (ctrl && /^Digit[0-9]$/.test(code)) {
    e.preventDefault();
    const d = Number(code.slice(5));
    if (d === 0) return go('reminders');
    const views = ['all', ...S.cats.filter((c) => !c.parent).map((c) => 'cat:' + c.id)];
    if (views[d - 1]) go(views[d - 1]);
    return;
  }
  if (ctrl && code === 'Comma') { e.preventDefault(); go('settings'); return; }

  const el = focused();
  const arrows = { ArrowRight: [1, 0], ArrowLeft: [-1, 0], ArrowDown: [0, 1], ArrowUp: [0, -1] };
  if (arrows[e.key]) {
    e.preventDefault();
    if (!el) return focusCard(cards()[0]);
    return focusCard(nearest(el, ...arrows[e.key]));
  }
  if (e.key === 'Home') { e.preventDefault(); return focusCard(cards()[0]); }
  if (e.key === 'End') { e.preventDefault(); return focusCard(cards().at(-1)); }
  const n = noteOf(el);
  if (!n) return;
  if (e.key === 'Delete') {
    e.preventDefault();
    const next = nearest(el, 0, 1) || nearest(el, 0, -1);
    setMeta(n, { trashedAt: Date.now() });
    toast('הפתק הועבר לסל', { icon: 'trash', action: 'ביטול', onAction: () => setMeta(n, { trashedAt: null }) });
    setTimeout(() => focusCard(next && document.contains(next) ? next : cards()[0]), 200);
    return;
  }
  if (ctrl && code === 'KeyP') { e.preventDefault(); setMeta(n, { pinned: !n.pinned }); toast(n.pinned ? 'שוחרר מהראש' : 'ננעץ בראש', { icon: 'push-pin' }); return; }
  if (ctrl && code === 'KeyD') { e.preventDefault(); invoke('widget_add', { kind: 'note', noteId: n.id }).then(() => toast('הפתק על שולחן העבודה', { icon: 'app-window' })); return; }
  if (e.key === 'ContextMenu' || (e.shiftKey && e.key === 'F10')) { e.preventDefault(); noteMenu(n); }
});

// focus comes back to the note that was open, so the arrows carry on from there
new MutationObserver(() => {
  if (editorOpen() || document.activeElement !== document.body) return;
  const id = sessionStorage.getItem('noted.lastCard');
  const el = id && document.querySelector(`#view .card[data-id="${CSS.escape(id)}"]`);
  if (el) el.focus({ preventScroll: true });
}).observe(document.querySelector('#overlay'), { childList: true });
addEventListener('focusin', (e) => { const c = e.target.closest?.('.card[data-id]'); if (c) sessionStorage.setItem('noted.lastCard', c.dataset.id); });
