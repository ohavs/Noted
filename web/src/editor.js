// The note editor: a panel in the note's colour that opens out of its card. Blocks are edited in
// place (contenteditable per text block); every change is written per block, like the app does,
// and changes from other devices flow in live without touching the line being typed.
import { S, isHidden, canEdit, setMeta, writeBlocks, sameBlock, uuid, between, sinkChecked, doneLists, doneRows, keptRows, clearedText, reorder, TEXT_TYPES, pdfLabel, deleteForever, mediaURL, remId, uploadMedia, showMedia, newMediaName, primeURL } from './model.js';
import { h, $, $$, icon, animate, toast, haptic, sheet, fmtRel } from './ui.js';
import { toHTML, fromDOM, clean, esc, INKS, INK_NAMES } from './rich.js';
import { noteMenu, CHECK_SVG, longPress, clearButton } from './main.js';
import { openReminder, reminderChip, placeChip } from './reminders.js';

let ed = null;

addEventListener('keydown', (e) => {
  // Esc closes the editor once no sheet is open above it (sheets handle their own Esc first)
  if (e.key === 'Escape' && ed && !document.querySelector('#overlay .layer:not(.ed-layer)')) { e.preventDefault(); closeEditor(); }
});

export function openEditor(id, from, { fresh = false, replace = false } = {}) {
  if (ed) closeEditor();
  const n = S.notes.get(id);
  if (!n && !fresh) return;
  const readOnly = n ? !canEdit(n) : false;
  const panel = h('div.editor', { role: 'dialog', 'aria-modal': 'true', on: { dragover: onDragOver, dragleave: onDragLeave, drop: onDrop } });
  const scrim = h('div.scrim.ed-scrim', { on: { click: () => closeEditor() } });
  const layer = h('div.layer.ed-layer', scrim, panel);
  $('#overlay').append(layer);
  ed = { id, panel, layer, scrim, from, fresh, readOnly, blocks: [], saved: new Map(), dirty: new Set(), removed: new Set(), title: '', titleDirty: false, timer: 0, focusId: null, waiting: new Map(), sinkTimer: 0, doneOpen: false };
  const me = ed;
  const until = Date.now() + 8000;
  const wait = () => {
    if (ed !== me) return;
    const nn = S.notes.get(id);
    if (!nn) {
      if (Date.now() < until && !isHidden(id)) { setTimeout(wait, 60); return; }
      closeEditor();
      toast(isHidden(id) ? 'הפתק בקטגוריה נעולה במחשב הזה' : 'הפתק לא נפתח — נסו שוב', { icon: 'warning-circle' });
      return;
    }
    load(nn);
    build();
    openAnim();
    if (fresh) setTimeout(() => $('.ed-title', panel)?.focus(), 80);
  };
  wait();
  S.listeners.add(onRemote);
  if (replace) history.replaceState({ editor: id }, '', location.pathname); else history.pushState({ editor: id }, '', location.pathname);
  addEventListener('popstate', onPop);
}

function onPop() { if (ed) closeEditor({ fromHistory: true }); }

function load(n) {
  ed.n = n;
  ed.blocks = n.blocks.map((b) => ({ ...b }));
  if (!ed.blocks.some((b) => TEXT_TYPES.has(b.type))) ed.blocks.push({ id: uuid(), type: 'P', text: '', done: false, indent: 0, spans: [], x: '', o: (ed.blocks.at(-1)?.o ?? 0) + 1, _new: true });
  ed.saved = new Map(n.blocks.map((b) => [b.id, { ...b }]));
  ed.title = n.title;
}

function openAnim() {
  const { panel, scrim, from } = ed;
  animate(scrim, [{ opacity: 0 }, { opacity: 1 }], 'glide');
  const r = panel.getBoundingClientRect();
  if (from && from.width) {
    const sx = from.width / r.width, sy = from.height / r.height;
    const dx = from.left + from.width / 2 - (r.left + r.width / 2), dy = from.top + from.height / 2 - (r.top + r.height / 2);
    animate(panel, [{ transform: `translate(${dx}px, ${dy}px) scale(${sx}, ${sy})`, borderRadius: '30px', opacity: 0.6 }, { transform: 'none', opacity: 1 }], 'glide');
    animate($('.ed-inner', panel), [{ opacity: 0 }, { opacity: 0, offset: 0.3 }, { opacity: 1 }], 'glide');
  } else animate(panel, [{ transform: 'translateY(30px) scale(.97)', opacity: 0 }, { transform: 'none', opacity: 1 }], 'touch');
}

export async function closeEditor({ fromHistory = false } = {}) {
  if (!ed) return;
  const e = ed;
  ed = null;
  S.listeners.delete(onRemote);
  removeEventListener('popstate', onPop);
  if (!fromHistory && history.state?.editor) history.back();
  sinkWaiting(e);
  dropEmptyLists(e);
  await flush(e).catch(() => {});
  const n = S.all.get(e.id);
  // a new note closed with nothing in it is gone, like in the app
  const blank = n && !clean(n.title).trim() && n.blocks.every((b) => TEXT_TYPES.has(b.type) && !clean(b.text).trim());
  if (e.fresh && blank) deleteForever(n).catch(() => {});
  const card = document.querySelector(`.card[data-id="${e.id}"]`);
  const to = card?.getBoundingClientRect();
  animate(e.scrim, [{ opacity: 1 }, { opacity: 0 }], 'glide');
  const r = e.panel.getBoundingClientRect();
  const frames = to && to.width && to.bottom > 0 && to.top < innerHeight
    ? [{ transform: 'none', opacity: 1 }, { transform: `translate(${to.left + to.width / 2 - (r.left + r.width / 2)}px, ${to.top + to.height / 2 - (r.top + r.height / 2)}px) scale(${to.width / r.width}, ${to.height / r.height})`, opacity: 0.4 }]
    : [{ transform: 'none', opacity: 1 }, { transform: 'translateY(30px) scale(.96)', opacity: 0 }];
  const inner = $('.ed-inner', e.panel); // not there when it closed before it loaded
  if (inner) animate(inner, [{ opacity: 1 }, { opacity: 0 }], 'glide', { duration: 160 });
  animate(e.panel, frames, 'glide').finished.then(() => e.layer.remove()).catch(() => e.layer.remove());
}

// ------------------------------------------------------------------ build

function build() {
  const { panel, n, readOnly } = ed;
  panel.style.background = `var(--n-${n.color.toLowerCase()})`; panel.style.setProperty('--paper', `var(--n-${n.color.toLowerCase()})`);
  const rem = S.reminders.get(remId(n.id));
  const prem = S.placeRems.get(remId(n.id));
  panel.replaceChildren(h('div.ed-inner',
    h('header.ed-head',
      h('button.icon-btn.press.ink', { 'aria-label': 'חזרה', on: { click: () => closeEditor() } }, icon('caret-right')),
      h('div.ed-head-mid', readOnly ? h('span.ed-ro', icon('eye'), 'צפייה בלבד') : null, h('span.ed-status')),
      h('button.icon-btn.press.ink', { 'aria-label': 'תזכורת', on: { click: () => openReminder(n.id) } }, icon(rem ? 'bell-ringing' : 'bell', !!rem)),
      h('button.icon-btn.press.ink', { 'aria-label': 'עוד', on: { click: () => noteMenu(S.notes.get(n.id) || n) } }, icon('dots-three-vertical')),
    ),
    h('div.ed-scroll',
      h('div.ed-title', { contenteditable: readOnly ? 'false' : 'true', 'data-ph': 'כותרת', spellcheck: 'true', on: { input: onTitle, keydown: titleKeys }, html: esc(clean(n.title)) }),
      readOnly || !ed.fresh ? null : h('div.ed-twin'),
      h('div.ed-meta', rem ? reminderChip(rem) : null, prem ? placeChip(prem) : null, peopleLine(n), h('span.ed-when', n.updatedAt ? 'נערך ' + fmtRel(n.updatedAt) : '')),
      h('div.ed-blocks', ...ed.blocks.map(row)),
      h('div.ed-tail', { on: { click: tailClick } }),
    ),
    readOnly ? null : toolbar(),
  ));
  layRooms();
}

function peopleLine(n) {
  if (!n.shared) return null;
  const names = Object.keys(n.members).map((u) => n.people[u]?.n).filter(Boolean);
  return h('span.ed-people', icon('users-three', true), names.slice(0, 3).join(', ') + (names.length > 3 ? ` ועוד ${names.length - 3}` : ''));
}

function numberOf(b) {
  const list = ed.blocks;
  const i = list.indexOf(b);
  let k = 1;
  for (let j = i - 1; j >= 0 && list[j].type === 'Num' && (list[j].indent || 0) >= (b.indent || 0); j--) if ((list[j].indent || 0) === (b.indent || 0)) k++;
  return k;
}

function row(b) {
  const r = h(`div.ed-row.t-${b.type.toLowerCase()}${b.done ? '.done' : ''}`, { dataset: { id: b.id }, style: { paddingInlineStart: (b.indent || 0) * 22 + 'px' } });
  if (TEXT_TYPES.has(b.type)) {
    if (b.type === 'Bullet') r.append(h('span.lead.dot', { class: `lead dot${(b.indent || 0) % 2 ? ' ring' : ''}` }));
    if (b.type === 'Num') r.append(h('span.lead.num', numberOf(b) + '.'));
    if (b.type === 'Check') {
      const c = h('button.lead.chk.press', { 'aria-label': 'סימון', 'data-scale': '.8', html: CHECK_SVG });
      longPress(c, () => removeBlock(b, true), () => tick(b));
      r.append(c);
    }
    const t = h('div.ed-text', {
      contenteditable: ed.readOnly ? 'false' : 'true', spellcheck: 'true', 'data-ph': b === ed.blocks[0] && b.type === 'P' ? 'כותבים…' : '',
      html: toHTML(clean(b.text), b.spans),
      on: { input: () => onInput(b, t), keydown: (e) => keys(e, b, t), focus: () => { ed.focusId = b.id; }, blur: () => { if (ed?.focusId === b.id) ed.focusId = null; leftRow(b); }, paste: (e) => paste(e, b, t) },
    });
    r.append(t);
    // a ticked line offers its own × (always visible, also on touch where row-tools stay hidden)
    if (b.type === 'Check' && !ed.readOnly) r.append(h('button.done-x.press', { 'aria-label': 'מחיקת השורה', 'data-scale': '.8', on: { click: () => removeBlock(b, true) } }, icon('x')));
    // the line's pictures: at its far edge, one column for every line (past a ticked line's ×)
    const lp = linePics(b);
    if (lp) r.append(lp);
    if (!ed.readOnly) r.append(h('div.row-tools',
      h('button.row-tool.press', { 'aria-label': 'מחיקת השורה', title: 'מחיקת השורה', on: { click: () => removeBlock(b, true) } }, icon('x')),
    ));
    const rr = S.reminders.get(remId(ed.n.id, b.id));
    const pr = S.placeRems.get(remId(ed.n.id, b.id));
    if (pr) t.after(placeChip(pr, true));
    if (rr) t.after(reminderChip(rr, true));
  } else {
    r.append(media(b));
    if (!ed.readOnly) r.append(h('div.row-tools', h('button.row-tool.press', { 'aria-label': 'מחיקה', on: { click: () => removeBlock(b, true) } }, icon('x'))));
  }
  return r;
}

function media(b) {
  let x = {};
  try { x = b.x ? JSON.parse(b.x) : {}; } catch { /* */ }
  const n = ed.n;
  switch (b.type) {
    case 'Divider': return h('hr.ed-hr');
    case 'Images': {
      const strip = h('div.ed-imgs');
      (x.pics || []).forEach((p, i) => {
        const img = h('img.ed-img', { alt: '', loading: 'lazy', draggable: 'false', style: { aspectRatio: String(p.r || 1) } });
        const box = h('button.ed-img-box.press', {
          'data-scale': '.97', draggable: ed.readOnly ? 'false' : 'true', title: ed.readOnly ? '' : 'גוררים לשורה כדי לצרף אליה',
          on: { click: () => gallery(b, i), dragstart: (e) => dragPic(e, b, i), dragend: dragDone },
        }, img);
        showMedia(img, box, n, b, p.f);
        strip.append(box);
      });
      return strip;
    }
    case 'Voice': {
      const audio = h('audio', { preload: 'none' });
      const bars = (x.wave || []).slice(0, 48);
      const wave = h('div.wave', ...bars.map((v) => h('i', { style: { height: Math.max(12, Math.min(100, v)) + '%' } })));
      const btn = h('button.voice-play.press', { 'aria-label': 'נגינה' }, icon('play', true));
      const time = h('span.voice-time', fmtDur(x.ms || 0));
      btn.addEventListener('click', async () => {
        if (!audio.src) { const u = await mediaURL(n, b, x.f); if (!u) { toast('ההקלטה עוד לא הועלתה מהטלפון', { icon: 'cloud-slash' }); return; } audio.src = u; }
        if (audio.paused) { audio.play(); btn.replaceChildren(icon('pause', true)); } else { audio.pause(); btn.replaceChildren(icon('play', true)); }
      });
      audio.addEventListener('timeupdate', () => {
        const p = audio.currentTime / (audio.duration || 1);
        $$('i', wave).forEach((el, i) => el.classList.toggle('on', i / bars.length <= p));
        time.textContent = fmtDur(audio.currentTime * 1000);
      });
      audio.addEventListener('ended', () => { btn.replaceChildren(icon('play', true)); time.textContent = fmtDur(x.ms || 0); });
      return h('div.ed-voice', h('div.voice', btn, wave, time, audio), x.text ? h('p.voice-text', x.text) : null);
    }
    case 'Link': {
      let host = x.url || ''; try { host = new URL(x.url).hostname.replace(/^www\./, ''); } catch { /* */ }
      return h('a.ed-link.press', { href: x.url, target: '_blank', rel: 'noopener', 'data-scale': '.98' },
        h('span.lc-ico', (host[0] || '•').toUpperCase()), h('span.lc-txt', h('b', x.title || host), h('small', x.desc || host)), icon('arrow-square-out'));
    }
    case 'Place': return h('a.ed-link.press', { href: `https://www.google.com/maps/search/?api=1&query=${x.lat},${x.lng}`, target: '_blank', rel: 'noopener', 'data-scale': '.98' },
      h('span.lc-ico.place', icon('map-pin', true)), h('span.lc-txt', h('b', x.name || 'מקום'), h('small', x.address || '')), icon('arrow-square-out'));
    case 'Pdf': {
      const cover = h('span.pdf-page', { style: { aspectRatio: String(Math.min(1.5, Math.max(0.6, x.r || 0.707))) } }, icon('file-pdf'));
      if (x.img) mediaURL(n, b, x.img).then((u) => { if (u) cover.replaceChildren(h('img', { src: u, alt: '', draggable: 'false' })); });
      const a = h('a.ed-link.ed-pdf.press', { target: '_blank', rel: 'noopener', role: 'link', tabindex: '0', 'data-scale': '.98' },
        cover, h('span.lc-txt', h('b', h('bdi', pdfLabel(x))), h('small', pdfMeta(x))), icon('arrow-square-out'));
      // a real link once the address is known, so the click opens it without a popup blocker in the way
      const find = () => mediaURL(n, b, x.f).then((u) => { if (u) a.href = u; return u; });
      find();
      a.addEventListener('click', async (e) => {
        if (a.href) return;
        e.preventDefault();
        if (await find()) toast('הקובץ מוכן — אפשר לפתוח', { icon: 'file-pdf' }); else toast('הקובץ עוד לא הועלה מהטלפון', { icon: 'cloud-slash' });
      });
      a.addEventListener('keydown', (e) => { if (e.key === 'Enter' && !a.href) a.click(); });
      return a;
    }
    case 'Draw': return h('div.ed-draw', icon('pen-nib'), h('span', 'ציור — נפתח באפליקציה בטלפון'));
    default: return h('div');
  }
}
const pdfMeta = (x) => ['PDF\u200F', x.pages === 1 ? 'עמוד אחד' : x.pages > 1 ? `${x.pages} עמודים` : '', x.size ? fmtSize(x.size) : ''].filter(Boolean).join(' · ');
const fmtSize = (n) => { const mb = n / 1048576; return mb >= 10 ? `${Math.round(mb)}MB` : mb >= 1 ? `${mb.toFixed(1)}MB` : `${Math.max(1, Math.floor(n / 1024))}KB`; };
const fmtDur = (ms) => { const s = Math.round(ms / 1000); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`; };

/** Full size, paging through the block's / line's pictures (arrows, ← →). */
function gallery(b, at) {
  const pics = picsOf(b);
  if (!pics.length) return;
  const n = ed.n;
  let i = Math.max(0, Math.min(at, pics.length - 1));
  const img = h('img.lightbox', { alt: '' });
  const count = h('span.lb-count');
  const show = (k) => {
    i = (k + pics.length) % pics.length;
    count.textContent = pics.length > 1 ? `${i + 1} / ${pics.length}` : '';
    img.removeAttribute('src'); // never the previous picture under this one's number
    showMedia(img, img, n, b, pics[i].f);
    animate(img, [{ opacity: 0.4, transform: 'scale(.98)' }, { opacity: 1, transform: 'none' }], 'glide');
  };
  const nav = (d, ic, label) => pics.length > 1 ? h('button.lb-nav.press', { 'aria-label': label, on: { click: () => { haptic('tick'); show(i + d); } } }, icon(ic, true)) : null;
  const s = sheet(null, h('div.lb-wrap', nav(-1, 'caret-right', 'הקודמת'), img, nav(1, 'caret-left', 'הבאה'), count), { wide: true });
  s.card.classList.add('lightbox-card');
  const key = (e) => {
    if (!s.card.isConnected) { removeEventListener('keydown', key, true); return; }
    if (e.key === 'ArrowLeft') { e.preventDefault(); show(i + 1); } else if (e.key === 'ArrowRight') { e.preventDefault(); show(i - 1); }
  };
  addEventListener('keydown', key, true);
  show(i);
}

// ------------------------------------------------------------------ pictures: a line's own, paste, drop, drag between lines

const MAX_LINE_PICS = 8;
const xOf = (b) => { try { return b.x ? JSON.parse(b.x) : {}; } catch { return {}; } };
const picsOf = (b) => (Array.isArray(xOf(b).pics) ? xOf(b).pics : []);

/** Sets a block's pictures; a line keeps its other payload (quantity, department) and loses `pics` when none are left. */
function setPics(b, pics) {
  const o = xOf(b);
  if (pics.length) o.pics = pics.slice(0, TEXT_TYPES.has(b.type) ? MAX_LINE_PICS : 99); else delete o.pics;
  b.x = Object.keys(o).length ? JSON.stringify(o) : '';
  markDirty(b);
}

/** A line's pictures: a little fanned stack at its end; hover spreads them, each can be dragged to another line. */
function linePics(b) {
  const pics = picsOf(b);
  if (!pics.length) return null;
  const box = h('div.line-pics', { style: { '--n': pics.length } });
  pics.forEach((p, i) => {
    const img = h('img', { alt: '', draggable: 'false', loading: 'lazy' });
    const th = h('div.line-pic', {
      draggable: ed.readOnly ? 'false' : 'true', role: 'button', tabindex: '0', 'aria-label': 'תמונה של השורה',
      title: ed.readOnly ? '' : 'גוררים לשורה אחרת כדי להעביר',
      style: { '--i': i },
      on: { click: () => gallery(b, i), keydown: (e) => { if (e.key === 'Enter') gallery(b, i); }, dragstart: (e) => dragPic(e, b, i), dragend: dragDone },
    }, img, ed.readOnly ? null : h('button.line-pic-x.press', { 'aria-label': 'הסרת התמונה מהשורה', 'data-scale': '.8', on: { click: (e) => { e.stopPropagation(); takePic(b, i); } } }, icon('x')));
    showMedia(img, th, ed.n, b, p.f);
    box.append(th);
  });
  return box;
}

function rowOf(b) { return ed.panel.querySelector(`.ed-row[data-id="${b.id}"]`); }

/** Redraws only the pictures of a line (keeps the caret where it is). */
function redrawPics(b) {
  const r = rowOf(b);
  if (!r) return;
  r.querySelector(':scope > .line-pics')?.remove();
  const lp = linePics(b);
  if (lp) r.insertBefore(lp, r.querySelector(':scope > .row-tools'));
  return lp;
}

function takePic(b, i) {
  const before = picsOf(b);
  setPics(b, before.filter((_, k) => k !== i));
  redrawPics(b);
  haptic('medium');
  toast('התמונה הוסרה מהשורה', { icon: 'image', action: 'ביטול', onAction: () => { if (!ed || !blockOf(b.id)) return; setPics(b, before); redrawPics(b); } });
}

/** An image file → WebP (or PNG where the browser can't), at most [max] px on its long side. */
async function encode(file, max) {
  const bmp = await createImageBitmap(file);
  const k = Math.min(1, max / Math.max(bmp.width, bmp.height));
  const w = Math.max(1, Math.round(bmp.width * k)), hh = Math.max(1, Math.round(bmp.height * k));
  const c = document.createElement('canvas');
  c.width = w; c.height = hh;
  c.getContext('2d').drawImage(bmp, 0, 0, w, hh);
  bmp.close?.();
  let blob = await new Promise((res) => c.toBlob(res, 'image/webp', 0.78));
  if (!blob || blob.type !== 'image/webp') blob = await new Promise((res) => c.toBlob(res, 'image/png'));
  return { blob, r: Math.round((w / hh) * 1000) / 1000, ext: blob.type === 'image/webp' ? 'webp' : 'png' };
}

const imagesIn = (dt) => [...(dt?.files || [])].filter((f) => f.type.startsWith('image/'));

/**
 * Pictures into a line (small at its end) or, with no line, into an image block at the end of
 * the note. Shown at once from memory; the upload runs on (also after the editor closes).
 */
async function addPics(target, files, at = null) {
  if (!ed || !files.length) return;
  if (ed.readOnly) { toast('יש לך הרשאת צפייה בפתק הזה', { icon: 'eye' }); return; }
  const line = target && TEXT_TYPES.has(target.type) ? target : null;
  const room = line ? MAX_LINE_PICS - picsOf(line).length : 12;
  if (room <= 0) { haptic('reject'); toast(`לשורה יש כבר ${MAX_LINE_PICS} תמונות`, { icon: 'images' }); return; }
  const e = ed;
  let made;
  try {
    made = await Promise.all(files.slice(0, room).map(async (f) => {
      const { blob, r, ext } = await encode(f, line ? 1280 : 1920);
      const name = newMediaName(ext);
      primeURL(name, URL.createObjectURL(blob));
      return { name, blob, pic: { f: name, r, doc: false } };
    }));
  } catch { toast('לא הצלחתי לקרוא את התמונה', { icon: 'warning-circle' }); return; }
  if (ed !== e) return;
  const pics = made.map((m) => m.pic);
  if (line) {
    setPics(line, [...picsOf(line), ...pics]);
    const lp = redrawPics(line);
    lp?.querySelectorAll('.line-pic').forEach((el, k, all) => { if (k >= all.length - pics.length) flyIn(el, at); });
  } else {
    const last = ed.blocks.at(-1);
    const nb = { id: uuid(), type: 'Images', text: '', spans: [], indent: 0, done: false, x: JSON.stringify({ pics }), o: (last?.o ?? 0) + 1 };
    ed.blocks.push(nb);
    const r = row(nb);
    $('.ed-blocks', ed.panel).append(r);
    animate(r, [{ opacity: 0, transform: 'translateY(8px) scale(.98)' }, { opacity: 1, transform: 'none' }], 'touch');
    r.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
    markDirty(nb);
  }
  haptic('confirm');
  const sent = await Promise.all(made.map((m) => uploadMedia(m.name, m.blob)));
  if (sent.includes(false)) toast('התמונה עוד לא עלתה. היא תעלה לבד כשיהיה חיבור', { icon: 'cloud-slash' });
}

function pickPics() {
  if (ed?.readOnly) { toast('יש לך הרשאת צפייה בפתק הזה', { icon: 'eye' }); return; }
  const target = current();
  const inp = h('input', { type: 'file', accept: 'image/*', multiple: true, style: { display: 'none' } });
  inp.addEventListener('change', () => { addPics(target && blockOf(target.id), [...inp.files]); inp.remove(); });
  document.body.append(inp);
  inp.click();
}

// drag: a picture (of a line or an image block) onto another line; image files from outside onto any line
let dragging = null;
function dragPic(e, b, i) {
  if (ed.readOnly) { e.preventDefault(); return; }
  dragging = { from: b.id, i };
  e.dataTransfer.effectAllowed = 'move';
  e.dataTransfer.setData('text/x-noted-pic', `${b.id}:${i}`);
  const img = e.currentTarget.querySelector('img');
  if (img?.complete && img.naturalWidth) e.dataTransfer.setDragImage(img, 24, 24);
  ed.panel.classList.add('dragging-pic');
  haptic('light');
}
function dragDone() { dragging = null; ed?.panel.classList.remove('dragging-pic'); $$('.drop-on', ed?.panel).forEach((el) => el.classList.remove('drop-on')); }

function dropRow(e) {
  const r = e.target.closest?.('.ed-row');
  const b = r && blockOf(r.dataset.id);
  return b && TEXT_TYPES.has(b.type) ? r : null;
}
const hasFiles = (e) => [...(e.dataTransfer?.types || [])].includes('Files');

function onDragOver(e) {
  if (!ed || ed.readOnly || (!dragging && !hasFiles(e))) return;
  e.preventDefault();
  const r = dropRow(e);
  e.dataTransfer.dropEffect = dragging ? (r && r.dataset.id !== dragging.from ? 'move' : 'none') : 'copy';
  $$('.drop-on', ed.panel).forEach((el) => { if (el !== r) el.classList.remove('drop-on'); });
  if (r && !r.classList.contains('drop-on') && (!dragging || r.dataset.id !== dragging.from)) { r.classList.add('drop-on'); haptic('tick'); }
}
function onDragLeave(e) { if (ed && !ed.panel.contains(e.relatedTarget)) $$('.drop-on', ed.panel).forEach((el) => el.classList.remove('drop-on')); }

function onDrop(e) {
  if (!ed || ed.readOnly) return;
  const r = dropRow(e);
  const to = r && blockOf(r.dataset.id);
  if (dragging) {
    e.preventDefault();
    const { from, i } = dragging;
    dragDone();
    const src = blockOf(from);
    if (!src || !to || to.id === from) return;
    movePic(src, i, to, { x: e.clientX, y: e.clientY });
    return;
  }
  const files = imagesIn(e.dataTransfer);
  if (!files.length) return;
  e.preventDefault();
  $$('.drop-on', ed.panel).forEach((el) => el.classList.remove('drop-on'));
  // on a line: into it; anywhere else in the note: an image block at the bottom
  addPics(to, files, to ? { x: e.clientX, y: e.clientY } : null);
}

function movePic(src, i, to, at = null) {
  const pics = picsOf(src);
  const p = pics[i];
  if (!p) return;
  if (picsOf(to).length >= MAX_LINE_PICS) { haptic('reject'); toast(`לשורה יש כבר ${MAX_LINE_PICS} תמונות`, { icon: 'images' }); return; }
  setPics(to, [...picsOf(to), p]);
  const rest = pics.filter((_, k) => k !== i);
  if (TEXT_TYPES.has(src.type)) { setPics(src, rest); redrawPics(src); } else if (rest.length) { setPics(src, rest); rowOf(src)?.replaceWith(row(src)); } else removeBlock(src, false);
  const lp = redrawPics(to);
  const el = lp?.querySelector('.line-pic:last-child');
  if (el) flyIn(el, at);
  haptic('confirm');
}

/** A picture landing in its line: from where it was dropped (big, tilted) down into its small place. */
function flyIn(el, at) {
  const r = el.getBoundingClientRect();
  const from = at ? `translate(${at.x - (r.left + r.width / 2)}px, ${at.y - (r.top + r.height / 2)}px) scale(2.2) rotate(-6deg)` : 'scale(.4) rotate(-8deg)';
  animate(el, [{ opacity: at ? 0.85 : 0, transform: from }, { opacity: 1, transform: 'none' }], 'touch');
}

// image files dropped anywhere else must not open in the window instead of the app
addEventListener('dragover', (e) => { if (hasFiles(e) && !e.defaultPrevented) { e.preventDefault(); e.dataTransfer.dropEffect = 'none'; } });
addEventListener('drop', (e) => { if (hasFiles(e) && !e.defaultPrevented) e.preventDefault(); });

// a picture pasted with no line taking it (caret in the title, or nowhere): an image block at the end
addEventListener('paste', (e) => {
  if (!ed || ed.readOnly || e.defaultPrevented || document.querySelector('#overlay .layer:not(.ed-layer)')) return;
  if (e.target.closest?.('.ed-text')) return;
  const files = imagesIn(e.clipboardData);
  if (!files.length || (e.clipboardData.getData('text/plain') || '').trim()) return;
  e.preventDefault();
  addPics(null, files);
});

function toolbar() {
  const t = (ic, label, f) => h('button.tool.press', { 'aria-label': label, title: label, 'data-scale': '.86', on: { mousedown: (e) => e.preventDefault(), click: f } }, icon(ic));
  return h('div.ed-tools',
    h('div.tools-group',
      t('check-square', 'רשימת סימון', () => setType('Check')),
      t('list-bullets', 'תבליטים', () => setType('Bullet')),
      t('list-numbers', 'מספור', () => setType('Num')),
      t('text-h-one', 'כותרת', () => setType('H1')),
      t('text-h-two', 'כותרת משנה', () => setType('H2')),
      t('quotes', 'ציטוט', () => setType('Quote')),
      t('minus', 'קו מפריד', addDivider),
    ),
    h('span.tools-sep'),
    h('div.tools-group',
      t('text-b', 'מודגש', () => inline('bold')),
      t('text-italic', 'נטוי', () => inline('italic')),
      t('text-underline', 'קו תחתון', () => inline('underline')),
      t('text-strikethrough', 'קו חוצה', () => inline('strikeThrough')),
      t('highlighter', 'מרקר', () => paintPick('h')),
      t('palette', 'צבע טקסט', () => paintPick('c')),
    ),
    h('span.tools-sep'),
    h('div.tools-group',
      t('image', 'תמונה לשורה (או הדבקה / גרירה)', pickPics),
    ),
  );
}

// ------------------------------------------------------------------ editing

const textEl = (id) => ed?.panel.querySelector(`.ed-row[data-id="${id}"] .ed-text`);
const blockOf = (id) => ed.blocks.find((b) => b.id === id);
const current = () => (ed.focusId ? blockOf(ed.focusId) : null);

function onTitle(e) { ed.title = e.target.innerText.replace(/\n/g, ' '); ed.titleDirty = true; schedule(); dupCheck(); }

// ------------------------------------------------------------------ a new note with a title that's already taken

const norm = (t) => clean(t || '').normalize('NFKD').replace(/[\u0591-\u05C7\u0300-\u036f]/g, '').toLowerCase().replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
function lev(a, b) {
  let prev = Array.from({ length: b.length + 1 }, (_, j) => j);
  for (let i = 1; i <= a.length; i++) {
    const cur = [i];
    for (let j = 1; j <= b.length; j++) cur[j] = Math.min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
    prev = cur;
  }
  return prev[b.length];
}
/** Another live note whose title is the same as, or close enough to, [title]. */
export function twinOf(title, selfId) {
  const a = norm(title);
  if (a.length < 2) return null;
  let best = null, bestD = Infinity;
  for (const n of S.notes.values()) {
    if (n.id === selfId || n.trashedAt) continue;
    const b = norm(n.title);
    if (!b) continue;
    let d = a === b ? 0 : Infinity;
    if (d && a.length >= 4 && b.length >= 4) {
      const k = lev(a, b);
      if (k <= Math.max(1, Math.floor(Math.max(a.length, b.length) / 5))) d = k;
    }
    if (d < bestD) { best = n; bestD = d; }
  }
  return best;
}
const bodyBlank = () => ed.blocks.every((b) => TEXT_TYPES.has(b.type) && !clean(b.text).trim());
function dupCheck() {
  if (!ed?.fresh || ed.readOnly) return;
  const box = $('.ed-twin', ed.panel);
  if (!box) return;
  const t = ed.twinOff === norm(ed.title) ? null : bodyBlank() ? twinOf(ed.title, ed.id) : null;
  if ((t?.id || '') === box.dataset.id) return;
  box.dataset.id = t?.id || '';
  if (!t) { if (box.firstChild) animate(box, [{ opacity: 1 }, { opacity: 0 }], 'glide', { duration: 140 }).finished.then(() => { if (!box.dataset.id) box.replaceChildren(); }).catch(() => {}); return; }
  const go = h('button.twin-go.press', { 'data-scale': '.98', on: { click: () => jumpToTwin(t.id) } },
    h('span.twin-ico', icon('copy-simple', true)),
    h('span.twin-txt', h('small', 'כבר יש פתק כזה'), h('b', clean(t.title))),
    icon('caret-left'));
  const x = h('button.twin-x.press', { 'aria-label': 'להמשיך בפתק חדש', title: 'להמשיך בפתק חדש', 'data-scale': '.8', on: { click: () => { ed.twinOff = norm(ed.title); haptic('light'); dupCheck(); } } }, icon('x'));
  box.replaceChildren(h('div.twin', go, x));
  haptic('tick');
  animate(box, [{ opacity: 0, transform: 'translateY(-6px)' }, { opacity: 1, transform: 'none' }], 'touch');
}
async function jumpToTwin(id) {
  if (!ed) return;
  const e = ed;
  haptic('confirm');
  const card = document.querySelector(`.card[data-id="${id}"]`)?.getBoundingClientRect();
  // the new note was only a second copy: nothing of it is kept
  clearTimeout(e.timer); e.dirty.clear(); e.removed.clear(); e.titleDirty = false; e.fresh = false;
  // its history entry is taken over by the note it leads to
  await closeEditor({ fromHistory: true });
  const n = S.notes.get(e.id);
  if (n) deleteForever(n).catch(() => {});
  openEditor(id, card, { replace: true });
}

/** A list line left empty (focus moved to another line, or out of the note) goes away. */
const LISTS = new Set(['Bullet', 'Num', 'Check']);
function leftRow(b) {
  const e = ed;
  setTimeout(() => {
    if (!e || ed !== e || e.readOnly || !document.hasFocus()) return;
    if (!LISTS.has(b.type) || clean(b.text).trim() || !e.blocks.includes(b) || e.focusId === b.id) return;
    if (S.reminders.get(remId(e.n.id, b.id)) || S.placeRems.get(remId(e.n.id, b.id))) return;
    if (e.blocks.filter((x) => TEXT_TYPES.has(x.type)).length < 2) return;
    removeBlock(b, false);
  }, 0);
}
function dropEmptyLists(e) {
  if (e.readOnly) return;
  for (const b of [...e.blocks]) {
    if (!LISTS.has(b.type) || clean(b.text).trim()) continue;
    if (S.reminders.get(remId(e.n.id, b.id)) || S.placeRems.get(remId(e.n.id, b.id))) continue;
    e.blocks.splice(e.blocks.indexOf(b), 1);
    e.dirty.delete(b.id);
    if (e.saved.has(b.id)) e.removed.add(b.id);
  }
}
function titleKeys(e) {
  if (e.key === 'Enter') { e.preventDefault(); const f = ed.blocks.find((b) => TEXT_TYPES.has(b.type)); if (f) focusBlock(f.id, 0); }
}

function onInput(b, el) {
  const { text, spans } = fromDOM(el);
  if (ed.fresh) queueMicrotask(dupCheck);
  // markdown-ish starts: "- " "* " "[] " "1. " "# " "## " "> "
  if (b.type === 'P') {
    const m = /^(- |\* |\[\] |\[ \] |1\. |# |## |> )/.exec(text);
    if (m) {
      const type = { '- ': 'Bullet', '* ': 'Bullet', '[] ': 'Check', '[ ] ': 'Check', '1. ': 'Num', '# ': 'H1', '## ': 'H2', '> ': 'Quote' }[m[1]];
      Object.assign(b, { type, text: text.slice(m[1].length), spans: shift(spans, -m[1].length) });
      markDirty(b); rerow(b, 0); return;
    }
  }
  b.text = text; b.spans = spans;
  el.dataset.empty = text ? '' : '1';
  markDirty(b);
}

function paste(e, b, el) {
  // a picture (and no text with it — a spreadsheet's cells come with a picture of themselves): onto this line
  const files = imagesIn(e.clipboardData);
  if (files.length && !(e.clipboardData.getData('text/plain') || '').trim()) { e.preventDefault(); addPics(b, files); return; }
  const txt = e.clipboardData?.getData('text/plain');
  if (txt == null) return;
  e.preventDefault();
  const lines = txt.replace(/\r/g, '').split('\n');
  document.execCommand('insertText', false, lines[0]);
  if (lines.length > 1) {
    let after = b;
    for (const line of lines.slice(1)) after = insertAfter(after, { type: b.type === 'Check' || b.type === 'Bullet' || b.type === 'Num' ? b.type : 'P', text: line, indent: b.indent || 0 });
    focusBlock(after.id, after.text.length);
  }
}

function keys(e, b, el) {
  const off = caret(el);
  const sel = getSelection();
  const collapsed = sel.isCollapsed;
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault();
    sync(b, el);
    const list = ['Bullet', 'Num', 'Check'].includes(b.type);
    if (list && !b.text.trim()) { // empty list item: out of the list
      if ((b.indent || 0) > 0) b.indent--; else b.type = 'P';
      markDirty(b); rerow(b, 0); return;
    }
    const tail = { text: b.text.slice(off), spans: clip(b.spans, off, b.text.length, -off) };
    b.spans = clip(b.spans, 0, off, 0); b.text = b.text.slice(0, off);
    markDirty(b); rerow(b, null, true);
    if (b.type === 'Check' && b.done) {
      // at the end of a done row: the new one is still to do, so it goes above the done rows; cut in two, both stay done
      const seam = tail.text ? null : seamAbove(b);
      if (seam) { focusBlock(insertAt(ed.blocks.indexOf(seam), { type: 'Check', indent: seam.indent || 0 }).id, 0); return; }
    }
    const nb = insertAfter(b, { type: list ? b.type : 'P', done: b.type === 'Check' && b.done && !!tail.text, text: tail.text, spans: tail.spans, indent: b.indent || 0 });
    focusBlock(nb.id, 0);
    return;
  }
  if (e.key === 'Backspace' && collapsed && off === 0) {
    sync(b, el);
    if (b.type !== 'P') { e.preventDefault(); b.type = 'P'; b.indent = 0; markDirty(b); rerow(b, 0); return; }
    const i = ed.blocks.indexOf(b);
    const prev = ed.blocks.slice(0, i).reverse().find((x) => TEXT_TYPES.has(x.type));
    const prevAdj = ed.blocks[i - 1];
    if (prev && prevAdj === prev) {
      e.preventDefault();
      const at = prev.text.length;
      prev.spans = [...prev.spans, ...shift(b.spans, at)];
      prev.text += b.text;
      markDirty(prev); rerow(prev);
      removeBlock(b, false);
      focusBlock(prev.id, at);
    }
    return;
  }
  if (e.key === 'Tab' && ['Bullet', 'Num', 'Check'].includes(b.type)) {
    e.preventDefault();
    b.indent = Math.max(0, Math.min(3, (b.indent || 0) + (e.shiftKey ? -1 : 1)));
    markDirty(b); rerow(b, off);
    return;
  }
  if ((e.key === 'ArrowUp' && off === 0) || (e.key === 'ArrowDown' && off === el.innerText.replace(/\n$/, '').length)) {
    const hide = folded(), texts = ed.blocks.filter((x) => TEXT_TYPES.has(x.type) && !hide.has(x.id));
    const k = texts.indexOf(b) + (e.key === 'ArrowUp' ? -1 : 1);
    if (texts[k]) { e.preventDefault(); focusBlock(texts[k].id, e.key === 'ArrowUp' ? texts[k].text.length : 0); }
  }
  if ((e.ctrlKey || e.metaKey) && !e.altKey) {
    const k = e.key.toLowerCase();
    if (k === 'b' || k === 'נ') { e.preventDefault(); inline('bold'); }
    if (k === 'i' || k === 'ן') { e.preventDefault(); inline('italic'); }
    if (k === 'u' || k === 'ו') { e.preventDefault(); inline('underline'); }
    // by physical key, so they work in Hebrew too
    const BY_CODE = e.shiftKey
      ? { KeyX: () => inline('strikeThrough'), Digit7: () => setType('Num'), Digit8: () => setType('Bullet'), Digit9: () => setType('Check'), Period: () => setType('Quote') }
      : {};
    if (BY_CODE[e.code]) { e.preventDefault(); BY_CODE[e.code](); }
  }
  if ((e.ctrlKey || e.metaKey) && e.altKey && !e.shiftKey) {
    const t = { Digit0: 'P', Digit1: 'H1', Digit2: 'H2', Digit3: 'H3' }[e.code];
    if (t) { e.preventDefault(); if (t === 'P') { if (b.type !== 'P') setType(b.type); } else setType(t); }
  }
}

function sync(b, el) { const { text, spans } = fromDOM(el); b.text = text; b.spans = spans; }
const shift = (spans, d) => spans.map((s) => ({ ...s, s: s.s + d, e: s.e + d })).filter((s) => s.e > 0);
const clip = (spans, a, z, d) => spans.map((s) => ({ ...s, s: Math.max(s.s, a) + d, e: Math.min(s.e, z) + d })).filter((s) => s.e > s.s);

const insertAfter = (b, v) => insertAt(ed.blocks.indexOf(b) + 1, v);

function insertAt(i, { type = 'P', text = '', spans = [], indent = 0, done = false }) {
  const prev = ed.blocks[i - 1];
  const nb = { id: uuid(), type, text, spans, indent, done, x: '', o: between(prev?.o, ed.blocks[i]?.o) };
  ed.blocks.splice(i, 0, nb);
  const r = row(nb);
  if (prev) rowOf(prev).after(r); else $('.ed-blocks', ed.panel).prepend(r);
  layRooms();
  animate(r, [{ opacity: 0, transform: 'translateY(-6px)' }, { opacity: 1, transform: 'none' }], 'glide');
  markDirty(nb);
  return nb;
}

function removeBlock(b, undoable) {
  if (ed.readOnly) { toast('יש לך הרשאת צפייה בפתק הזה', { icon: 'eye' }); return; }
  const i = ed.blocks.indexOf(b);
  if (i < 0) return;
  ed.blocks.splice(i, 1);
  if (!ed.blocks.some((x) => TEXT_TYPES.has(x.type))) insertAfter(ed.blocks.at(-1) || { o: 0 }, {});
  ed.dirty.delete(b.id);
  if (ed.saved.has(b.id)) ed.removed.add(b.id);
  const r = ed.panel.querySelector(`.ed-row[data-id="${b.id}"]`);
  if (r) animate(r, [{ opacity: 1, height: r.offsetHeight + 'px' }, { opacity: 0, height: '0px' }], 'glide').finished.then(() => r.remove()).catch(() => r.remove());
  renumber();
  schedule();
  if (undoable) {
    haptic('medium');
    toast('השורה נמחקה', { icon: 'trash', action: 'ביטול', onAction: () => {
      if (!ed) return;
      const at = Math.min(i, ed.blocks.length);
      ed.blocks.splice(at, 0, b);
      ed.removed.delete(b.id);
      markDirty(b);
      const before = ed.blocks[at - 1];
      const nr = row(b);
      if (before) ed.panel.querySelector(`.ed-row[data-id="${before.id}"]`)?.after(nr); else ed.panel.querySelector('.ed-blocks').prepend(nr);
      animate(nr, [{ opacity: 0 }, { opacity: 1 }], 'glide');
      renumber();
    } });
  }
}

function tick(b) {
  if (ed.readOnly) { haptic('reject'); toast('יש לך הרשאת צפייה בפתק הזה', { icon: 'eye' }); return; }
  if (ed.waiting.has(b.id)) ed.waiting.delete(b.id); else ed.waiting.set(b.id, b.done);
  b.done = !b.done;
  haptic(b.done ? 'confirm' : 'light');
  const r = ed.panel.querySelector(`.ed-row[data-id="${b.id}"]`);
  r?.classList.toggle('done', b.done);
  // sink it below the open lines of its list (after a beat, so the tick is seen)
  markDirty(b);
  clearTimeout(ed.sinkTimer);
  const e = ed;
  ed.sinkTimer = setTimeout(() => {
    if (ed !== e) return;
    gliding(() => {
      if (sinkWaiting(ed)) schedule();
      const box = $('.ed-blocks', ed.panel);
      ed.blocks.forEach((x) => { const el = rowOf(x); if (el) box.append(el); });
      renumber();
    });
  }, 380);
}

/** Sinks every row ticked since the last time, in that order (the rows keep their identity — the page's handlers hold them). */
function sinkWaiting(e) {
  clearTimeout(e.sinkTimer);
  const ids = [...e.waiting.keys()];
  e.waiting.clear();
  let list = e.blocks;
  for (const id of ids) list = sinkChecked(list, list.findIndex((b) => b.id === id));
  if (list === e.blocks) return false;
  const own = new Map(e.blocks.map((b) => [b.id, b]));
  reorder(list).forEach((b) => { own.get(b.id).o = b.o; e.dirty.add(b.id); });
  e.blocks = list.map((b) => own.get(b.id));
  return true;
}

// ---- the free room above a list's done rows: a click there starts the list's next row

/** The done rows (and what's under them) while they're folded: closed when a note opens, like the shopping list's cart on the phone. */
const folded = () => new Set(ed.readOnly || ed.doneOpen ? [] : doneRows(ed.blocks, (b) => ed.waiting.get(b.id) ?? b.done).map((b) => b.id));
const parts = () => (ed.readOnly ? [] : doneLists(ed.blocks, (b) => ed.waiting.get(b.id) ?? b.done));
const seams = () => parts().map((p) => p.seam).filter(Boolean);

function layRooms() {
  const box = $('.ed-blocks', ed.panel);
  if (!box) return;
  const old = $$('.ed-room', box);
  for (const b of seams()) {
    const r = rowOf(b);
    if (!r) continue;
    let p = r.previousElementSibling;
    while (p && !p.classList.contains('ed-room') && !blockOf(p.dataset.id)) p = p.previousElementSibling; // past a row folding away
    if (p?.classList.contains('ed-room')) { old.splice(old.indexOf(p), 1); continue; }
    // the caret stays put until the click, so an empty row above isn't dropped on the way
    r.before(h('div.ed-room', { title: 'שורה חדשה', on: { mousedown: (e) => e.preventDefault(), click: (e) => roomClick(e.currentTarget) } }));
  }
  old.forEach((el) => el.remove());
  // the line that counts the done rows and clears them: right over them (under the list when only deeper rows are done)
  $$('.ed-done', box).forEach((el) => el.remove());
  for (const p of parts()) {
    const k = p.rows.filter((b) => b.done).length;
    const bar = h('div.ed-done',
      h('button.ed-done-fold.press', { 'aria-expanded': String(ed.doneOpen), 'data-scale': '.98', on: { mousedown: (e) => e.preventDefault(), click: toggleDone } }, icon('checks'), h('span', `בוצעו · ${k}`), icon('caret-down')),
      clearButton(() => clearRows(p.rows)));
    if (p.seam) rowOf(p.seam)?.before(bar); else rowOf(p.rows.at(-1))?.after(bar);
  }
  const hide = folded();
  $$('.ed-row', box).forEach((el) => el.classList.toggle('folded', hide.has(el.dataset.id)));
}

function toggleDone() {
  haptic('tick');
  gliding(() => { ed.doneOpen = !ed.doneOpen; layRooms(); });
  const carets = $$('.ed-done-fold .ph-caret-down', ed.panel);
  carets.forEach((el) => animate(el, [{ transform: `rotate(${ed.doneOpen ? 0 : 180}deg)` }, { transform: `rotate(${ed.doneOpen ? 180 : 0}deg)` }], 'glide'));
}

/**
 * Runs [change] and lets every row (and done bar) still here glide from where it was; a row that got
 * folded away slides into its bar, one that came out of it fades in.
 */
function gliding(change) {
  const box = $('.ed-blocks', ed.panel);
  const seen = () => new Map([...$$('.ed-row:not(.folded)', box).map((el) => [el.dataset.id, el]), ...$$('.ed-done', box).map((el, k) => ['bar' + k, el])]);
  const tops = new Map([...seen()].map(([k, el]) => [k, el.getBoundingClientRect().top]));
  change();
  const now = seen(), origin = box.getBoundingClientRect().top;
  for (const [k, el] of now) {
    const d = tops.has(k) ? tops.get(k) - el.getBoundingClientRect().top : 0;
    if (!tops.has(k)) animate(el, [{ opacity: 0, transform: 'translateY(-8px)' }, { opacity: 1, transform: 'none' }], 'glide');
    else if (d) animate(el, [{ transform: `translateY(${d}px)` }, { transform: 'none' }], 'glide');
  }
  for (const el of $$('.ed-row.folded', box)) {
    if (!tops.has(el.dataset.id)) continue;
    let bar = el; // the bar over it, else the next one (only deeper rows are done)
    while (bar && !bar.classList.contains('ed-done')) bar = bar.previousElementSibling;
    if (!bar) { bar = el; while (bar && !bar.classList.contains('ed-done')) bar = bar.nextElementSibling; }
    const from = tops.get(el.dataset.id) - origin, to = bar ? bar.offsetTop : from;
    const ghost = el.cloneNode(true);
    ghost.removeAttribute('data-id');
    ghost.inert = true;
    ghost.className = el.className.replace('ed-row', 'ed-row ghost').replace('folded', '');
    box.append(ghost);
    animate(ghost, [{ transform: `translateY(${from}px)`, opacity: 1 }, { transform: `translateY(${to}px)`, opacity: 0 }], 'glide').finished.then(() => ghost.remove()).catch(() => ghost.remove());
  }
}

function clearRows(rows) {
  rows = rows.map((b) => blockOf(b.id)).filter(Boolean);
  const gone = rows.filter((b) => b.done);
  if (!gone.length) return;
  const e = ed;
  const was = [...e.blocks];
  const lifted = keptRows(rows).filter(([b, lvl]) => (b.indent || 0) !== lvl).map(([b, lvl]) => [b, b.indent || 0, lvl]);
  haptic('medium');
  gliding(() => {
    gone.forEach((b) => { e.waiting.delete(b.id); e.dirty.delete(b.id); if (e.saved.has(b.id)) e.removed.add(b.id); rowOf(b)?.remove(); });
    e.blocks = e.blocks.filter((b) => !gone.includes(b));
    lifted.forEach(([b, , lvl]) => { b.indent = lvl; markDirty(b); rowOf(b).style.paddingInlineStart = lvl * 22 + 'px'; });
    if (!e.blocks.some((x) => TEXT_TYPES.has(x.type))) insertAt(e.blocks.length, {});
    renumber();
  });
  schedule();
  toast(clearedText(gone.length), { icon: 'broom', action: 'ביטול', onAction: () => {
    if (ed !== e) { // the note was closed meanwhile
      const n = S.notes.get(e.id);
      if (n) writeBlocks(n, [...gone, ...lifted.flatMap(([b, lvl]) => { const x = n.blocks.find((y) => y.id === b.id); return x ? [{ ...x, indent: lvl }] : []; })]);
      return;
    }
    gliding(() => {
      for (const b of gone) {
        if (blockOf(b.id)) continue;
        // back under the nearest row that came before it and is still here
        let k = was.indexOf(b) - 1;
        while (k >= 0 && !e.blocks.includes(was[k])) k--;
        const at = k < 0 ? 0 : e.blocks.indexOf(was[k]) + 1;
        const prev = e.blocks[at - 1];
        e.blocks.splice(at, 0, b);
        const r = row(b);
        if (prev) rowOf(prev).after(r); else $('.ed-blocks', e.panel).prepend(r);
        animate(r, [{ opacity: 0 }, { opacity: 1 }], 'glide');
        markDirty(b);
      }
      lifted.forEach(([b, lvl]) => { if (!e.blocks.includes(b)) return; b.indent = lvl; markDirty(b); rowOf(b).style.paddingInlineStart = lvl * 22 + 'px'; });
      renumber();
    });
  } });
}

function roomClick(el) {
  let r = el.nextElementSibling;
  while (r && !blockOf(r.dataset.id)) r = r.nextElementSibling;
  if (r) tapRoom(blockOf(r.dataset.id));
}

function tapRoom(b) {
  const i = ed.blocks.indexOf(b);
  const prev = ed.blocks[i - 1];
  if (prev && !clean(prev.text) && (prev.type === 'P' || (prev.type === 'Check' && !prev.done))) {
    if (prev.type === 'P') { prev.type = 'Check'; prev.indent = b.indent || 0; markDirty(prev); rerow(prev); }
    focusBlock(prev.id, 0);
    return;
  }
  focusBlock(insertAt(i, { type: 'Check', indent: b.indent || 0 }).id, 0);
}

/** The start of the done part [b] is in. */
function seamAbove(b) {
  const s = new Set(seams());
  for (let k = ed.blocks.indexOf(b); k >= 0 && ed.blocks[k].type === 'Check'; k--) if (s.has(ed.blocks[k])) return ed.blocks[k];
  return null;
}

function setType(type) {
  const b = current();
  if (!b) { const hide = folded(), last = ed.blocks.filter((x) => TEXT_TYPES.has(x.type) && !hide.has(x.id)).at(-1); if (last) { focusBlock(last.id, last.text.length); setTimeout(() => setType(type), 30); } return; }
  const el = textEl(b.id); sync(b, el);
  const off = caret(el);
  b.type = b.type === type ? 'P' : type;
  if (!['Bullet', 'Num', 'Check'].includes(b.type)) b.indent = 0;
  haptic('tick');
  markDirty(b); rerow(b, off);
}

function addDivider() {
  const b = current() || ed.blocks.at(-1);
  const d = insertAfter(b, { type: 'Divider' });
  const p = insertAfter(d, {});
  focusBlock(p.id, 0);
}

function inline(cmd) {
  const b = current(); if (!b) return;
  document.execCommand('styleWithCSS', false, false);
  document.execCommand(cmd, false, null);
  haptic('tick');
  onInput(b, textEl(b.id));
}

function paintPick(kind) {
  const b = current(); if (!b) { toast('קודם מסמנים טקסט', { icon: 'hand-tap' }); return; }
  const sel = getSelection();
  if (sel.isCollapsed) { toast('קודם מסמנים טקסט', { icon: 'hand-tap' }); return; }
  const range = sel.getRangeAt(0).cloneRange();
  const s = sheet(kind === 'h' ? 'מרקר' : 'צבע טקסט', h('div.inks',
    ...INKS.map((k) => h('button.ink-dot.press', { dataset: { k, kind }, 'aria-label': INK_NAMES[k], on: { click: () => { s.close(); paint(b, range, kind, k); } } }, h('span', INK_NAMES[k]))),
    h('button.ink-dot.none.press', { on: { click: () => { s.close(); paint(b, range, kind, null); } } }, h('span', 'בלי')),
  ));
}

function paint(b, range, kind, ink) {
  const el = textEl(b.id);
  if (!el) return;
  sync(b, el);
  const pre = document.createRange(); pre.selectNodeContents(el); pre.setEnd(range.startContainer, range.startOffset);
  const a = pre.toString().length, z = a + range.toString().length;
  b.spans = b.spans.flatMap((sp) => {
    if (!sp.t.startsWith(kind + ':') || sp.e <= a || sp.s >= z) return [sp];
    return [sp.s < a ? { ...sp, e: a } : null, sp.e > z ? { ...sp, s: z } : null].filter(Boolean);
  });
  if (ink) b.spans.push({ s: a, e: z, t: `${kind}:${ink}` });
  haptic('tick');
  markDirty(b); rerow(b, z);
}

/** Re-renders one row in place (type / indent / content changed); keeps the caret at [off]. */
function rerow(b, off = null, keepFocus = false) {
  const old = ed.panel.querySelector(`.ed-row[data-id="${b.id}"]`);
  if (!old) return;
  const nr = row(b);
  old.replaceWith(nr);
  renumber();
  if (off != null) focusBlock(b.id, off);
  else if (keepFocus) { /* focus moves on to the next row */ }
}

function renumber() { layRooms(); $$('.ed-row.t-num', ed.panel).forEach((el) => { const b = blockOf(el.dataset.id); if (b) el.querySelector('.num').textContent = numberOf(b) + '.'; }); }

function tailClick() {
  if (ed.readOnly) return;
  const last = ed.blocks.at(-1);
  // a note that ends with done rows goes on above them (an empty line after them doesn't count)
  const end = last?.type === 'P' && !clean(last.text) ? ed.blocks.at(-2) : last;
  const seam = end?.type === 'Check' && end.done ? seamAbove(end) : null;
  if (seam) { tapRoom(seam); return; }
  if (last && TEXT_TYPES.has(last.type) && !last.text) { focusBlock(last.id, 0); return; }
  const nb = insertAfter(last, {});
  focusBlock(nb.id, 0);
}

// ------------------------------------------------------------------ caret

function caret(el) {
  const s = getSelection();
  if (!s.rangeCount || !el.contains(s.anchorNode)) return 0;
  const r = s.getRangeAt(0).cloneRange();
  const pre = document.createRange(); pre.selectNodeContents(el); pre.setEnd(r.startContainer, r.startOffset);
  return pre.toString().length;
}
function focusBlock(id, off) {
  const el = textEl(id);
  if (!el) return;
  if (el.closest('.folded')) { ed.doneOpen = true; layRooms(); }
  el.focus();
  const walker = document.createTreeWalker(el, NodeFilter.SHOW_TEXT);
  let left = off ?? 0, node, set = false;
  const range = document.createRange();
  while ((node = walker.nextNode())) {
    if (left <= node.length) { range.setStart(node, left); set = true; break; }
    left -= node.length;
  }
  if (!set) { range.selectNodeContents(el); range.collapse(false); }
  range.collapse(true);
  const s = getSelection(); s.removeAllRanges(); s.addRange(range);
}

// ------------------------------------------------------------------ saving + live changes

function markDirty(b) { delete b._new; ed.dirty.add(b.id); ed.removed.delete(b.id); schedule(); }
function schedule() { clearTimeout(ed.timer); status('saving'); const e = ed; ed.timer = setTimeout(() => flush(e).catch(() => status('error')), 550); }
function status(s) {
  const el = ed?.panel.querySelector('.ed-status');
  if (!el) return;
  el.textContent = { saving: 'שומר…', saved: 'נשמר', error: 'לא נשמר — אין חיבור?' }[s] || '';
  el.dataset.s = s;
}

async function flush(e) {
  clearTimeout(e.timer);
  const n = S.notes.get(e.id);
  if (!n || e.readOnly) return;
  const changedBlocks = e.blocks.filter((b) => e.dirty.has(b.id) && !(e.saved.has(b.id) && sameBlock(e.saved.get(b.id), b)));
  const removed = [...e.removed];
  e.dirty.clear(); e.removed.clear();
  const tasks = [];
  if (changedBlocks.length || removed.length) {
    changedBlocks.forEach((b) => e.saved.set(b.id, { ...b }));
    removed.forEach((id) => e.saved.delete(id));
    tasks.push(writeBlocks(n, changedBlocks, removed));
  }
  if (e.titleDirty && e.title !== n.title) { e.titleDirty = false; tasks.push(setMeta(n, { title: e.title })); }
  await Promise.all(tasks);
  if (ed === e) status('saved');
}

/** Everything typed so far goes out and the caret leaves, so the note can be changed from outside the editor (history.js). */
export function settleEditor() {
  if (!ed) return;
  if (ed.panel.contains(document.activeElement)) document.activeElement.blur();
  flush(ed).catch(() => status('error'));
}

/** Another device changed the note: take in every line not being edited here. */
function onRemote(what) {
  if (!ed || !ed.n || (what !== 'notes' && what !== 'reminders')) return;
  const n = S.notes.get(ed.id);
  if (!n) {
    const locked = isHidden(ed.id);
    closeEditor();
    toast(locked ? 'הקטגוריה ננעלה במחשב הזה' : 'הפתק נמחק ממכשיר אחר', { icon: locked ? 'lock-simple' : 'trash' });
    return;
  }
  const prevRole = ed.readOnly;
  ed.n = n;
  ed.readOnly = !canEdit(n);
  if (what === 'reminders' || prevRole !== ed.readOnly) { const f = ed.focusId; build(); if (f) focusBlock(f, 0); return; }
  ed.panel.style.background = `var(--n-${n.color.toLowerCase()})`; ed.panel.style.setProperty('--paper', `var(--n-${n.color.toLowerCase()})`);
  if (!ed.titleDirty && document.activeElement !== $('.ed-title', ed.panel) && n.title !== ed.title) { ed.title = n.title; $('.ed-title', ed.panel).innerHTML = esc(clean(n.title)); }
  const remote = new Map(n.blocks.map((b) => [b.id, b]));
  let structure = false;
  const touched = new Set();
  const next = [];
  for (const b of ed.blocks) {
    const r = remote.get(b.id);
    if (!r) {
      // gone elsewhere: drop it unless it's new here / being typed
      if (ed.saved.has(b.id) && !ed.dirty.has(b.id) && ed.focusId !== b.id) { structure = true; ed.saved.delete(b.id); continue; }
      next.push(b); continue;
    }
    if (!ed.dirty.has(b.id) && ed.focusId !== b.id && !sameBlock(r, b)) {
      const moved = r.o !== b.o;
      Object.assign(b, { ...r }); ed.saved.set(b.id, { ...r });
      if (moved) { structure = true; touched.add(b.id); }
      const el = ed.panel.querySelector(`.ed-row[data-id="${b.id}"]`);
      if (el && !moved) { const nr = row(b); el.replaceWith(nr); animate(nr, [{ backgroundColor: 'color-mix(in srgb, var(--accent) 22%, transparent)' }, { backgroundColor: 'transparent' }], 'glide', { duration: 900 }); }
    }
    next.push(b);
  }
  const fresh = [];
  for (const [id, r] of remote) if (!next.some((b) => b.id === id)) { next.push({ ...r }); ed.saved.set(id, { ...r }); structure = true; fresh.push(id); }
  if (structure) {
    next.sort((a, b) => a.o - b.o || (a.id < b.id ? -1 : 1));
    ed.blocks = next;
    const box = $('.ed-blocks', ed.panel);
    const keep = new Map($$('.ed-row', box).map((el) => [el.dataset.id, el]));
    box.replaceChildren(...ed.blocks.map((b) => (b.id === ed.focusId && keep.get(b.id)) || (!touched.has(b.id) && keep.get(b.id)) || row(b)));
    renumber();
    for (const id of fresh) { const el = box.querySelector(`.ed-row[data-id="${id}"]`); if (el) animate(el, [{ opacity: 0, transform: 'translateY(-6px)', backgroundColor: 'color-mix(in srgb, var(--accent) 22%, transparent)' }, { opacity: 1, transform: 'none', backgroundColor: 'transparent' }], 'glide', { duration: 900 }); }
  }
}
