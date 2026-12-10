// Time reminders on the web: the picker (same model as the app), the agenda, and ringing while
// the site is open. Every change goes to users/{uid}/reminders — the phone and watch ring from it.
import { S, setReminder, removeReminder, removePlaceReminder, restorePlaceReminder, doneReminder, advanceReminder, patchReminder, remId } from './model.js';
import { h, $, $$, icon, sheet, toast, haptic, animate, fmtRel, fmtShort, hm, DAYS, DAYS_FULL, MONTHS, dayDiff, settings } from './ui.js';
import { parseRule, repeatText, dueAt, occAt, fromLocal } from './repeat.js';
import { clean } from './rich.js';
import { P } from './platform.js';

export function reminderChip(r, small = false) {
  const due = dueAt(r);
  const late = due != null && due < Date.now();
  const rep = parseRule(r.rule, r.until);
  return h(`span.rem-chip${small ? '.sm' : ''}${late ? '.late' : ''}`, icon(r.sticky ? 'notification' : 'bell-ringing', true),
    due != null ? fmtRel(due) : 'צלצלה', rep.kind !== 'none' ? icon('repeat') : null);
}

/** "When I get to / leave <place>": set on the phone, shown here; tapping offers to remove it. */
export function placeChip(r, small = false) {
  const p = S.places.get(r.placeId);
  const name = p?.name || 'מקום';
  // a Bluetooth device (the car): its name can't take a prefix ("להרכב"), so trigger · name
  const dev = p?.device ? (p.kind === 'car' ? (r.leave ? 'ביציאה · ' : 'בכניסה · ') : (r.leave ? 'בניתוק · ' : 'בחיבור · ')) : null;
  const what = r.fired && !r.always ? 'צלצלה' : dev ? dev + name : (r.leave ? 'ביציאה מ' : 'בהגעה ל') + name;
  return h(`button.rem-chip.place.press${small ? '.sm' : ''}${r.fired && !r.always ? '.spent' : ''}`, {
    'data-scale': '.96',
    title: r.always ? 'בכל פעם' : 'פעם אחת',
    on: {
      click: (e) => {
        e.stopPropagation();
        haptic('light');
        toast(`${r.leave ? 'יציאה מ' : 'הגעה ל'}${name} · נקבע בטלפון`, {
          icon: 'map-pin', action: 'הסרה',
          onAction: () => {
            removePlaceReminder(r.id);
            toast('תזכורת המקום הוסרה', { icon: 'map-pin', action: 'ביטול', onAction: () => restorePlaceReminder(r) });
          },
        });
      },
    },
  }, icon('map-pin', true), what, r.always ? icon('repeat') : null);
}

// ------------------------------------------------------------------ picker

export function openReminder(noteId, blockId = '', line = '') {
  const id = remId(noteId, blockId);
  const ex = S.reminders.get(id);
  const now = new Date();
  const def = () => { const d = new Date(); d.setMinutes(0, 0, 0); d.setHours(d.getHours() + 1); if (d.getHours() < 8) d.setHours(9); return d; };
  const exAt = ex ? occAt(ex) : 0;
  const st = {
    at: ex && exAt > Date.now() ? new Date(exAt) : def(),
    rep: ex ? parseRule(ex.rule, ex.until) : { kind: 'none' },
    sticky: ex?.sticky || false,
    drop: ex?.dropAfter || false,
    on: ex?.ringOn || '', // where it rings: '' both, 'phone', 'pc'
  };
  const n = S.notes.get(noteId);
  const head = blockId ? clean(line).trim() || 'שורה' : clean(n?.title).trim() || 'הפתק';

  const body = h('div.picker');
  const s = sheet(blockId ? 'תזכורת לשורה' : 'תזכורת', body, { wide: false });

  function quick() {
    const at = (dOff, H, M = 0) => { const d = new Date(); d.setDate(d.getDate() + dOff); d.setHours(H, M, 0, 0); return d; };
    const inH = (k) => { const d = new Date(Date.now() + k * 3600e3); d.setSeconds(0, 0); d.setMinutes(Math.ceil(d.getMinutes() / 5) * 5); return d; };
    const evening = now.getHours() < 19 ? at(0, 20) : at(1, 20);
    const list = [['בעוד שעה', inH(1)], [now.getHours() < 19 ? 'הערב' : 'מחר בערב', evening], ['מחר בבוקר', at(1, 9)], ['בעוד שבוע', at(7, 9)]];
    return h('div.quick', ...list.map(([l, d]) => h('button.quick-item.press', { on: { click: () => { st.at = d; haptic('tick'); draw(); } } }, h('b', l), h('small', fmtShort(d)))));
  }

  function days() {
    const strip = h('div.days');
    for (let i = 0; i < 21; i++) {
      const d = new Date(); d.setDate(d.getDate() + i);
      const on = dayDiff(d, st.at) === 0;
      strip.append(h(`button.day.press${on ? '.on' : ''}`, { 'data-scale': '.9', on: { click: () => { st.at = new Date(d.getFullYear(), d.getMonth(), d.getDate(), st.at.getHours(), st.at.getMinutes()); haptic('tick'); draw(); } } },
        h('small', i === 0 ? 'היום' : i === 1 ? 'מחר' : DAYS[d.getDay()]), h('b', d.getDate()), d.getDate() === 1 || i === 0 ? h('i', MONTHS[d.getMonth()]) : null));
    }
    return strip;
  }

  function clock() {
    // ▲▼ / wheel / drag move by [stepv] (minutes snap to the next multiple of 5); the number itself
    // is a field — click and type any value, Enter or leaving it sets it
    const unit = (val, max, stepv, set, label, next) => {
      const by = (d) => (d > 0 ? Math.floor(val / stepv) * stepv + stepv : Math.ceil(val / stepv) * stepv - stepv + max) % max;
      const two = (v) => String(v).padStart(2, '0');
      const field = h('input.wheel-val', { value: two(val), inputmode: 'numeric', maxlength: 2, 'aria-label': label, autocomplete: 'off', spellcheck: 'false' });
      const commit = () => {
        const v = parseInt(field.value, 10);
        if (Number.isNaN(v) || v >= max) { field.value = two(val); if (field.value !== '') haptic('reject'); return; }
        field.value = two(v);
        if (v !== val) set(v);
      };
      field.addEventListener('focus', () => field.select());
      field.addEventListener('input', () => {
        field.value = field.value.replace(/\D/g, '').slice(0, 2);
        const v = parseInt(field.value, 10);
        if (field.value.length === 2 && v < max) { val = v; set(v, true); if (next) { const n = next(); n.focus(); } else field.select(); }
      });
      field.addEventListener('keydown', (e) => {
        if (e.key === 'Enter') { e.preventDefault(); commit(); field.blur(); }
        if (e.key === 'ArrowUp' || e.key === 'ArrowDown') { e.preventDefault(); val = (val + (e.key === 'ArrowUp' ? 1 : -1) + max) % max; set(val, true); field.value = two(val); field.select(); }
      });
      field.addEventListener('blur', commit);
      // ▲▼ while typing: step from what's typed, without the field losing focus first
      const keep = (e) => e.preventDefault();
      const step = (d) => { const t = parseInt(field.value, 10); if (!Number.isNaN(t) && t < max) val = t; set(by(d)); };
      const el = h('div.wheel', { 'aria-label': label },
        h('button.wheel-btn.press', { 'aria-label': 'למעלה', tabindex: -1, on: { pointerdown: keep, click: () => step(1) } }, icon('caret-up')),
        field,
        h('button.wheel-btn.press', { 'aria-label': 'למטה', tabindex: -1, on: { pointerdown: keep, click: () => step(-1) } }, icon('caret-down')));
      el.addEventListener('wheel', (e) => { e.preventDefault(); set(by(e.deltaY < 0 ? 1 : -1)); }, { passive: false });
      // drag up/down: one step per 14px, a tick each; a press that doesn't move = typing
      let y0 = null, v0 = 0, moved = false;
      el.addEventListener('pointerdown', (e) => { if (e.target.closest('button') || e.button) return; y0 = e.clientY; v0 = val; moved = false; });
      el.addEventListener('pointermove', (e) => {
        if (y0 == null) return;
        if (!moved && Math.abs(e.clientY - y0) < 5) return;
        if (!moved) { moved = true; el.setPointerCapture(e.pointerId); field.blur(); }
        const k = Math.round((y0 - e.clientY) / 14); const nv = ((v0 + k * stepv) % max + max) % max;
        if (nv !== val) { val = nv; field.value = two(nv); set(nv, true); }
      });
      el.addEventListener('pointerup', (e) => { if (moved) e.preventDefault(); y0 = null; });
      el.addEventListener('click', (e) => { if (moved) { e.preventDefault(); moved = false; } }, true);
      return el;
    };
    let mins;
    const hours = unit(st.at.getHours(), 24, 1, (v, live) => { st.at = new Date(st.at); st.at.setHours(v); haptic('tick'); draw(live); }, 'שעה', () => $('input', mins));
    mins = unit(st.at.getMinutes(), 60, 5, (v, live) => { st.at = new Date(st.at); st.at.setMinutes(v); haptic('tick'); draw(live); }, 'דקות');
    return h('div.clock', hours, h('span.clock-colon', ':'), mins);
  }

  function repeatRow() {
    const opts = [['none', 'פעם אחת'], ['daily', 'כל יום'], ['days', 'ימים בשבוע'], ['monthly', 'כל חודש']];
    const k = st.rep.kind === 'custom' ? 'none' : st.rep.kind;
    return h('div.stack-8',
      h('div.seg', ...opts.map(([v, l]) => h(`button.seg-item.press${k === v ? '.on' : ''}`, { on: { click: () => {
        st.rep = v === 'days' ? { kind: 'days', days: [st.at.getDay() === 0 ? 7 : st.at.getDay()] } : { kind: v };
        haptic('tick'); draw();
      } } }, l))),
      st.rep.kind === 'days' ? h('div.weekdays', ...[7, 1, 2, 3, 4, 5, 6].map((iso) => h(`button.wd.press${st.rep.days.includes(iso) ? '.on' : ''}`, { on: { click: () => {
        const d = new Set(st.rep.days); d.has(iso) ? d.delete(iso) : d.add(iso); if (!d.size) { haptic('reject'); return; }
        st.rep = { ...st.rep, days: [...d] }; haptic('tick'); draw();
      } } }, DAYS[iso % 7]))) : null,
    );
  }

  function stickyRow() {
    return h(`button.sticky-row.press${st.sticky ? '.on' : ''}`, { 'data-scale': '.98', on: { click: () => { st.sticky = !st.sticky; haptic('tick'); draw(); } } },
      icon(st.sticky ? 'notification' : 'notification', st.sticky),
      P.desktop
        ? h('span.sr-txt', h('b', 'להשאיר על המסך'), h('small', 'אחרי שהיא מצלצלת — החלון נשאר בפינה עד "בוצע" (ובטלפון — בהתראות)'))
        : h('span.sr-txt', h('b', 'להשאיר בהתראות'), h('small', 'אחרי שהיא מצלצלת — נשארת עד שמסירים, גם בטלפון')),
      h(`span.switch${st.sticky ? '.on' : ''}`, h('i')));
  }

  function dropRow() {
    const can = st.rep.kind === 'none';
    const on = st.drop && can;
    return h(`button.sticky-row.drop-row.press${on ? '.on' : ''}${can ? '' : '.off'}`, { 'data-scale': '.98', on: { click: () => {
      if (!can) { haptic('reject'); return; }
      st.drop = !st.drop; haptic('tick'); draw();
    } } },
      icon('trash', on),
      h('span.sr-txt', h('b', 'למחוק אחרי ההתראה'), h('small', can ? 'צלצלה — והתזכורת יורדת מהפתק ומהלוח' : 'תזכורת חוזרת — נשארת לפעם הבאה')),
      h(`span.check-box${on ? '.on' : ''}`));
  }

  function sumText() {
    if (st.at <= new Date()) return 'הזמן הזה כבר עבר';
    return [untilText(st.at), repeatText(st.rep), { phone: 'רק בטלפון', pc: 'רק במחשב' }[st.on]].filter(Boolean).join(' · ');
  }

  // phone / computer: where it rings; both by default, at least one stays on
  function ringOnRow() {
    const phone = st.on !== 'pc', pc = st.on !== 'phone';
    const dev = (ic, label, on, flip) => h(`button.ring-dev.press${on ? '.on' : ''}`, { 'data-scale': '.84', 'aria-label': label, 'aria-pressed': String(on), title: label, on: { click: (e) => {
      const [p, d] = flip();
      if (!p && !d) { haptic('reject'); animate(e.currentTarget, [{ transform: 'translateX(0)' }, { transform: 'translateX(5px)' }, { transform: 'translateX(0)' }], 'touch'); return; }
      st.on = p && d ? '' : p ? 'phone' : 'pc';
      haptic('tick'); draw();
    } } }, icon(ic, on));
    return h('span.ring-on', dev('device-mobile', 'מצלצל בטלפון', phone, () => [!phone, pc]), dev('desktop', 'מצלצל במחשב', pc, () => [phone, !pc]));
  }

  function draw(fromDrag = false) {
    const past = st.at <= new Date();
    if (fromDrag) { // keep the wheels (and the field being typed in) as they are, just refresh the text
      $('.set-btn', body).textContent = `קביעת תזכורת · ${fmtShort(st.at)}`;
      $('.set-btn', body).classList.toggle('off', past);
      $('.picker-sum', body).textContent = sumText();
      return;
    }
    body.replaceChildren(...[
      h('p.picker-for', icon('note-pencil'), head),
      quick(), days(), clock(), repeatRow(), stickyRow(), dropRow(),
      h('div.picker-sum-row', h('p.picker-sum', sumText()), ringOnRow()),
      h(`button.btn.dark.full.press.set-btn${past ? '.off' : ''}`, { on: { click: async (e) => {
        if (st.at <= new Date()) { haptic('reject'); animate(e.currentTarget, [{ transform: 'translateX(0)' }, { transform: 'translateX(8px)' }, { transform: 'translateX(0)' }], 'touch'); return; }
        haptic('confirm');
        s.close();
        await setReminder(noteId, blockId, st.at, st.rep, st.sticky, st.drop, st.on);
        toast(`תזכורת נקבעה · ${fmtRel(st.at.getTime())}`, { icon: 'bell-ringing' });
        askNotify();
      } } }, `קביעת תזכורת · ${fmtShort(st.at)}`),
      ex ? h('button.btn.quiet.full.press', { on: { click: async () => {
        s.close(); await removeReminder(id);
        toast('התזכורת הוסרה', { icon: 'bell-slash', action: 'ביטול', onAction: () => patchReminder(ex, { deleted: false }) });
      } } }, icon('bell-slash'), 'הסרת התזכורת') : null,
    ].filter(Boolean)); // replaceChildren would print a null as the word "null"
    const on = $('.day.on', body); if (on) on.scrollIntoView({ inline: 'center', block: 'nearest' });
  }
  draw();
}

function untilText(d) {
  const m = Math.round((d - Date.now()) / 60000);
  if (m < 60) return `בעוד ${m} דק׳`;
  const hrs = Math.round(m / 60);
  if (hrs < 24) return `בעוד ${hrs} שע׳`;
  const dd = dayDiff(d, new Date());
  return dd === 1 ? 'מחר' : `בעוד ${dd} ימים`;
}

function askNotify() {
  if (P.desktop) return;
  if (!('Notification' in window) || Notification.permission !== 'default' || settings.get('askedNotify')) return;
  settings.set('askedNotify', true);
  toast('שהתזכורת תצלצל גם בדפדפן?', { icon: 'bell', action: 'לאשר', ms: 7000, onAction: () => Notification.requestPermission() });
}

// ------------------------------------------------------------------ agenda

export function agenda() {
  const list = [...S.reminders.values()].map((r) => ({ r, due: dueAt(r) })).filter((x) => x.due != null && S.notes.get(x.r.noteId) && !S.notes.get(x.r.noteId).trashedAt).sort((a, b) => a.due - b.due);
  if (!list.length) return h('div.empty', h('div.empty-ico', icon('bell-ringing')), h('h3', 'אין תזכורות קרובות'), h('p', 'קובעים תזכורת מתוך פתק — כאן או בטלפון.'));
  const groups = new Map();
  for (const x of list) {
    const d = new Date(x.due), dd = dayDiff(d, new Date());
    const key = dd < 0 ? 'עבר' : dd === 0 ? 'היום' : dd === 1 ? 'מחר' : dd < 7 ? `יום ${DAYS_FULL[d.getDay()]}` : `${d.getDate()} ב${MONTHS[d.getMonth()]}`;
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push(x);
  }
  return h('div.agenda', ...[...groups].map(([k, xs]) => h('section.ag-group', h('h3.ag-day', k), ...xs.map(({ r, due }) => {
    const n = S.notes.get(r.noteId);
    const line = r.blockId ? n.blocks.find((b) => b.id === r.blockId) : null;
    const rep = parseRule(r.rule, r.until);
    const el = h('div.ag-item', { style: { '--c': `var(--n-${n.color.toLowerCase()})` } },
      h('span.ag-time', hm(new Date(due))),
      h('button.ag-main.press', { 'data-scale': '.98', on: { click: () => import('./editor.js').then((m) => m.openEditor(n.id, el.getBoundingClientRect())) } },
        h('b', clean(line?.text || n.title).trim() || 'פתק'), h('small', [line ? clean(n.title) : '', repeatText(rep)].filter(Boolean).join(' · ') || ' ')),
      r.sticky ? h('span.ag-flag', { title: 'נשאר בהתראות' }, icon('notification', true)) : null,
      h('button.icon-btn.press', { 'aria-label': 'בוצע', title: 'בוצע', on: { click: async () => { haptic('confirm'); await doneReminder(r); toast('סומן כבוצע', { icon: 'check-circle' }); } } }, icon('check-circle')),
      h('button.icon-btn.press', { 'aria-label': 'עריכה', title: 'עריכה', on: { click: () => openReminder(r.noteId, r.blockId, line?.text || '') } }, icon('pencil-simple')),
    );
    return el;
  }))));
}

// ------------------------------------------------------------------ ringing (while the site is open)

const rung = new Set();
let audio = null;
const TONES = { system: 'tone_bell', bell: 'tone_bell', glass: 'tone_glass', soft: 'tone_soft', marimba: 'tone_marimba', drop: 'tone_drop', pop: 'tone_pop' };

// ------------------------------------------------------------------ sound (settings): per device, like the phone's
const TONE_LIST = [['bell', 'פעמון'], ['glass', 'זכוכית'], ['soft', 'אקורד רך'], ['marimba', 'מרימבה'], ['drop', 'טיפה'], ['pop', 'נקישה'], ['silent', 'שקט · בלי צליל']];
export const toneVol = () => Math.max(0, Math.min(1, settings.get('toneVol', 0.8)));
let preview = null;
function play(tone, vol) {
  try {
    preview = preview || new Audio();
    preview.pause();
    if (tone === 'silent' || !vol) return;
    preview.src = `${P.desktop ? './' : '/'}tones/${TONES[tone] || 'tone_bell'}.ogg`;
    preview.volume = vol;
    preview.currentTime = 0;
    preview.play().catch(() => {});
  } catch { /* */ }
}
export function soundSettings() {
  const box = h('section.set-card.tones');
  const paint = () => {
    const cur = settings.get('tone', 'bell') === 'system' ? 'bell' : settings.get('tone', 'bell');
    const vol = toneVol();
    const slider = h('input.vol-range', { type: 'range', min: 0, max: 100, step: 5, value: Math.round(vol * 100), 'aria-label': 'עוצמה', style: { '--p': Math.round(vol * 100) + '%' } });
    const pct = h('b.vol-pct', `${Math.round(vol * 100)}%`);
    slider.addEventListener('input', () => {
      const v = Number(slider.value) / 100;
      settings.set('toneVol', v);
      slider.style.setProperty('--p', slider.value + '%');
      pct.textContent = `${slider.value}%`;
      $('.vol-ic', box).className = `vol-ic ph ph-${v === 0 ? 'speaker-slash' : v < 0.5 ? 'speaker-low' : 'speaker-high'}`;
      haptic('tick');
    });
    slider.addEventListener('change', () => play(settings.get('tone', 'bell'), toneVol()));
    box.replaceChildren(
      h('div.tone-list', ...TONE_LIST.map(([id, name]) => h(`button.tone-row.press${cur === id ? '.on' : ''}`, { 'data-scale': '.98', 'aria-pressed': String(cur === id), on: { click: () => {
        settings.set('tone', id); haptic('tick'); play(id, toneVol()); paint();
      } } }, icon(id === 'silent' ? 'bell-slash' : cur === id ? 'speaker-high' : 'music-note', cur === id), h('span', name), h(`span.radio${cur === id ? '.on' : ''}`)))),
      h(`div.vol-row${cur === 'silent' ? '.off' : ''}`,
        h('i', { class: `vol-ic ph ph-${vol === 0 ? 'speaker-slash' : vol < 0.5 ? 'speaker-low' : 'speaker-high'}`, 'aria-hidden': 'true' }),
        slider, pct),
      h('p.set-text', P.desktop ? 'הצליל והעוצמה של חלון התזכורת במחשב הזה. בטלפון — בהגדרות שבטלפון.' : 'הצליל כשתזכורת מצלצלת באתר הפתוח. בטלפון — בהגדרות שבטלפון.'),
    );
  };
  paint();
  return [h('h3.set-sec', 'צליל התזכורת'), box];
}


export function startRinging() {
  setInterval(check, 15000);
  setTimeout(check, 2500);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) check(); });
  S.listeners.add((what) => { if (what === 'reminders') check(); });
}

// The phone rings on the dot and moves the reminder on (fired / next occurrence) right away, so by
// the time this side looks, the cloud may no longer say it's due. Keep the last pending time seen for
// each one: if it was due (or about to be) when it changed, it rang elsewhere — ring here too.
const seen = new Map(); // id → { r, due }
let timer = 0;
function check() {
  if (!S.user) return;
  const now = Date.now();
  const fire = (r, due) => {
    const key = `${r.id}@${due}`;
    if (rung.has(key)) return false;
    rung.add(key);
    // long overdue (the app was closed): just move it on, the phone already rang
    if (now - due < 10 * 60e3) ring(r);
    return true;
  };
  for (const [id, { r, due }] of seen) {
    const cur = S.reminders.get(id);
    if (cur && dueAt(cur) === due) continue;
    seen.delete(id);
    if (due <= now + 20e3) fire(r, due); // changed at (or a moment before) its time: it rang on another device
  }
  let soonest = Infinity;
  for (const r of S.reminders.values()) {
    const due = dueAt(r);
    if (due == null) continue;
    if (due > now + 1000) { seen.set(r.id, { r, due }); soonest = Math.min(soonest, due); continue; }
    seen.delete(r.id);
    fire(r, due);
    // the phone moves it on when it rings; only if it hasn't within 45 s (off, no signal) does this
    // side — moving it on first would cancel the phone's alarm before it goes off
    if (now - due >= 45e3) advanceReminder(r, now).catch(() => {});
    else soonest = Math.min(soonest, due + 45e3);
  }
  // on the second, not on the next 15 s tick
  clearTimeout(timer);
  if (soonest - now < 15000) timer = setTimeout(check, Math.max(0, soonest - now + 50));
}

function ring(r) {
  const n = S.notes.get(r.noteId);
  if (!n || n.trashedAt) return;
  const line = r.blockId ? n.blocks.find((b) => b.id === r.blockId) : null;
  if (line?.done && parseRule(r.rule).kind === 'none') return;
  if (r.ringOn === 'phone') return;
  const title = clean(line?.text || n.title).trim() || 'תזכורת';
  if (P.ring?.({ id: r.id, noteId: n.id, title, body: line ? clean(n.title) : '', sticky: !!r.sticky, color: n.color })) return;
  const tone = settings.get('tone', 'bell');
  if (tone !== 'silent') try { audio = audio || new Audio(); audio.src = `/tones/${TONES[tone] || 'tone_bell'}.ogg`; audio.volume = toneVol(); audio.play().catch(() => {}); } catch { /* */ }
  if ('Notification' in window && Notification.permission === 'granted' && document.hidden) {
    const nt = new Notification(title, { body: line ? clean(n.title) : '', tag: r.id, icon: '/icon-192.png', requireInteraction: !!r.sticky });
    nt.onclick = () => { focus(); import('./editor.js').then((m) => m.openEditor(n.id)); nt.close(); };
  }
  toast(title, { icon: 'bell-ringing', action: 'בוצע', ms: r.sticky ? 600000 : 12000, onAction: () => doneReminder(S.reminders.get(r.id) || r) });
}
