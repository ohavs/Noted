// "גרסאות קודמות": what the note held before each round of editing, big deletion and outside change
// (60 days). A timeline beside the version itself, on the note's own paper, held against the note
// now: gone and changed rows stand out, each a click away from coming back — or the whole version.
import { S, canEdit, pdfLabel, restoreVersion, restoreRow } from './model.js';
import { h, $, icon, sheet, toast, haptic, animate, hm, dayDiff, DAYS_FULL, MONTHS } from './ui.js';
import { toHTML, clean } from './rich.js';
import { watchVersions, diffOf, addedSince } from './versions.js';
import { settleEditor } from './editor.js';

/** "היום · 14:20", "אתמול · 09:05", "יום שלישי · 12:40", "3 בדצמבר · 18:10". */
function whenOf(at) {
  const d = new Date(at), ago = dayDiff(new Date(), d);
  const day = ago <= 0 ? 'היום' : ago === 1 ? 'אתמול' : ago < 7 ? 'יום ' + DAYS_FULL[d.getDay()] : `${d.getDate()} ב${MONTHS[d.getMonth()]}`;
  return `${day} · ${hm(d)}`;
}
const WHY = { delete: 'לפני מחיקה', sync: 'לפני שינוי ממכשיר אחר', restore: 'לפני שחזור' };
const rows = (n, one, many) => (n === 1 ? one : `${n}\u00A0${many}`);

/** How a row reads here: a glyph for its kind and its text (media by what it is). */
function lineOf(b) {
  let x = {}; try { x = b.x ? JSON.parse(b.x) : {}; } catch { /* */ }
  const html = toHTML(clean(b.text), b.spans);
  switch (b.type) {
    case 'Check': return { lead: h(`span.hr-box${b.done ? '.on' : ''}`, b.done ? icon('check') : null), html, cls: b.done ? 'done' : '' };
    case 'Bullet': return { lead: h('span.hr-dot'), html };
    case 'Num': return { lead: '–', html };
    case 'Quote': return { html, cls: 'quote' };
    case 'H1': case 'H2': case 'H3': return { html, cls: 'head' };
    case 'Divider': return { hr: true };
    case 'Images': return { ic: 'image', text: (x.pics || []).length > 1 ? `${x.pics.length} תמונות` : 'תמונה' };
    case 'Voice': return { ic: 'waveform', text: clean(x.text).trim() || 'הקלטה' };
    case 'Draw': return { ic: 'pen-nib', text: 'ציור' };
    case 'Link': return { ic: 'link', text: x.title || x.url || 'קישור' };
    case 'Place': return { ic: 'map-pin', text: x.name || 'מקום' };
    case 'Pdf': return { ic: 'file-pdf', text: pdfLabel(x) };
    default: return { html };
  }
}

export function openHistory(id) {
  const n0 = S.notes.get(id);
  if (!n0) return;
  settleEditor();
  const wide = matchMedia('(min-width: 721px)');
  let list = null, open = null, all = false, busy = false;
  const rail = h('div.hist-rail'), pane = h('div.hist-pane');
  const body = h('div.hist', rail, pane);

  const note = () => S.notes.get(id);
  const compare = (v) => {
    const n = note(), now = new Map(n.blocks.map((b) => [b.id, b]));
    const diffs = v.blocks.map((b) => [b, diffOf(b, now.get(b.id)), now.get(b.id)]);
    return { diffs, gone: diffs.filter((d) => d[1] === 'gone').length, changed: diffs.filter((d) => d[1] === 'changed').length,
      added: addedSince(v, n.blocks).length, title: !!v.title.trim() && v.title.trim() !== n.title.trim() };
  };
  const failed = () => toast('לא שוחזר — אין חיבור?', { icon: 'warning-circle' });
  const undoable = (msg, ic, { done, undo }) => {
    done.catch(failed);
    toast(msg, { icon: ic, action: 'ביטול', ms: 5000, onAction: () => undo().catch(failed) });
  };

  function backRow(v, b) {
    haptic('confirm');
    const here = note().blocks.some((x) => x.id === b.id);
    undoable(here ? 'השורה חזרה לנוסח הקודם' : 'השורה חזרה לפתק', 'arrow-u-up-left', restoreRow(id, b, v));
  }
  function backAll(v) {
    if (busy) return;
    busy = true;
    haptic('confirm');
    const r = restoreVersion(id, v);
    s.close();
    undoable(`הפתק חזר לגרסה של ${whenOf(v.at)}`, 'clock-counter-clockwise', r);
  }

  function line(v, [b, d, now], editable) {
    const l = lineOf(b), lit = d !== 'same';
    if (l.hr && !lit) return h('hr.hr-rule');
    const was = d === 'changed' && now && clean(now.text).trim() !== clean(b.text).trim() ? clean(now.text).trim() : null;
    return h(`div.hr${lit ? '.lit' : ''}${l.cls ? '.' + l.cls : ''}`, { style: { marginInlineStart: (b.indent || 0) * 18 + 'px' } },
      l.ic ? icon(l.ic, true) : l.lead ? h('span.hr-lead', l.lead) : null,
      h('div.hr-txt',
        l.html != null ? h('div.hr-line', { html: l.html || '&nbsp;' }) : h('div.hr-line', h('bdi', l.text || 'קו מפריד')),
        d === 'changed' ? h('small', was ? ['עכשיו: ', h('bdi', was)] : was === '' ? 'עכשיו ריקה' : 'השתנתה מאז') : d === 'gone' ? h('small', 'נמחקה מאז') : null),
      lit && editable ? h('button.hr-back.press', { on: { click: () => backRow(v, b) } }, icon('arrow-u-up-left'), 'החזרה') : null);
  }

  function page(v) {
    const n = note(), c = compare(v), editable = canEdit(n);
    const out = [];
    let same = 0;
    const flush = () => {
      if (same) out.push(h('button.hr-fold.press', { 'data-scale': '.98', on: { click: () => { all = true; haptic('tick'); draw(); } } }, icon('dots-three'), rows(same, 'שורה אחת ללא שינוי', 'שורות ללא שינוי')));
      same = 0;
    };
    for (const d of c.diffs) {
      if (d[1] === 'same' && !all && c.diffs.length > 6) { same++; continue; }
      flush();
      out.push(line(v, d, editable));
    }
    flush();
    const identical = !c.gone && !c.changed && !c.added && !c.title;
    return [
      h('div.hist-paper', { style: { '--paper': `var(--n-${n.color.toLowerCase()})` } },
        v.title.trim() ? h(`h3.hist-name${c.title ? '' : '.same'}`, clean(v.title)) : null, ...out),
      h('div.hist-foot',
        !editable ? h('p.hist-note', icon('eye'), 'רק לצפייה — הפתק משותף איתך לקריאה')
          : identical ? h('p.hist-note', icon('check'), 'זהה לפתק עכשיו')
            : [c.added ? h('p.hist-note', rows(c.added, 'שורה שנוספה מאז תרד', 'שורות שנוספו מאז ירדו'), ' — הפתק של עכשיו נשמר כגרסה') : null,
              h('button.btn.dark.press.full', { on: { click: () => backAll(v) } }, icon('clock-counter-clockwise'), 'החזרת כל הגרסה הזו')]),
    ];
  }

  function entry(v) {
    const c = compare(v);
    const what = [WHY[v.why] || 'לפני עריכה',
      c.gone && rows(c.gone, 'שורה שנמחקה מאז', 'שורות שנמחקו מאז'), c.changed && rows(c.changed, 'שורה ששונתה', 'שורות ששונו'),
      !c.gone && !c.changed && (c.title ? 'כותרת אחרת' : c.added ? rows(c.added, 'שורה נוספה מאז', 'שורות נוספו מאז') : 'זהה לפתק עכשיו')].filter(Boolean).join(' · ');
    return h(`div.hv${open === v.id ? '.on' : ''}`, { dataset: { v: v.id } },
      h('button.hv-row.press', { 'data-scale': '.98', 'aria-expanded': String(open === v.id), on: { click: () => pick(v.id) } }, h('b', whenOf(v.at)), h('small', what)));
  }

  function pick(vid) {
    haptic('light');
    if (wide.matches) { if (vid === open) return; open = vid; } else open = open === vid ? null : vid;
    all = false;
    draw(true);
    if (!wide.matches && open) setTimeout(() => $('.hv.on', rail)?.scrollIntoView({ block: 'nearest', behavior: 'smooth' }), 60);
  }

  /** [turned]: another version was picked (it moves in); otherwise the same one, up to date, where it was scrolled. */
  function draw(turned = false) {
    if (!note()) { s.close(); return; }
    if (!list?.length) {
      body.classList.add('bare');
      pane.replaceChildren();
      rail.replaceChildren(list ? h('div.empty.hist-empty', h('div.empty-ico', icon('clock-counter-clockwise')), h('h3', 'עוד אין גרסאות קודמות'),
        h('p', 'noted שומר את הפתק לפני כל סבב עריכה, לפני מחיקה גדולה ולפני שינוי ממכשיר אחר — ל־60 יום.')) : h('div.hist-wait', h('div.qr-spin')));
      return;
    }
    body.classList.remove('bare');
    if (open && !list.some((v) => v.id === open)) open = null;
    if (!open && wide.matches) open = list[0].id;
    const v = list.find((x) => x.id === open);
    const at = [rail.scrollTop, $('.hist-paper', body)?.scrollTop || 0];
    rail.replaceChildren(...list.map(entry));
    pane.replaceChildren();
    if (v) {
      const parts = page(v);
      if (wide.matches) pane.replaceChildren(...parts);
      else {
        const fold = h('div.hist-fold', ...parts);
        $('.hv.on', rail).append(fold);
        if (turned) animate(fold, [{ height: '0px', opacity: 0 }, { height: fold.offsetHeight + 'px', opacity: 1 }], 'glide').finished.then((a) => a.cancel()).catch(() => {});
      }
      if (turned && wide.matches) animate(parts[0], [{ opacity: 0, transform: 'translateY(10px)' }, { opacity: 1, transform: 'none' }], 'glide');
      if (!turned) parts[0].scrollTop = at[1];
    }
    rail.scrollTop = at[0];
  }

  const onNotes = (what) => { if (what === 'notes') draw(); };
  const onWide = () => draw();
  const off = watchVersions(S.user.uid, id, (l) => { list = l; draw(); });
  S.listeners.add(onNotes);
  wide.addEventListener('change', onWide);
  const s = sheet('גרסאות קודמות', body, { wide: true, onClose: () => { off(); S.listeners.delete(onNotes); wide.removeEventListener('change', onWide); } });
  s.card.classList.add('hist-card');
  draw();
}
