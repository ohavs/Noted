// A desktop widget: a note (tick lines, add a line, open it) or the coming reminders (done /
// snooze / open). It only draws: the data comes from the app window, actions go back to it.
import { h, icon, applyMotion, animate } from '../../web/src/ui.js';
import { toHTML, clean } from '../../web/src/rich.js';
import { CHECK_SVG } from './shared.js';
import { invoke, listen, emitTo, win } from './tauri.js';

const id = location.hash.slice(1);
const root = document.getElementById('w');
const act = (a) => emitTo('main', 'widget-action', a);
let data = null;
let adding = ''; // the line being typed survives updates

applyMotion();
// every widget hears every widget-data: keep only ours
listen('widget-data', ({ payload }) => { if (payload?.id !== id) return; data = payload; paint(); });
emitTo('main', 'widget-ready', { id });

function theme(t) {
  if (!t) return;
  const d = document.documentElement.dataset;
  d.theme = t.theme; d.accent = t.accent; d.font = t.font;
}

function paint() {
  theme(data.theme);
  const focusAdd = document.activeElement?.classList.contains('w-add-in');
  root.replaceChildren(frame());
  if (focusAdd) { const i = root.querySelector('.w-add-in'); i?.focus(); i?.setSelectionRange(adding.length, adding.length); }
}

function frame() {
  let color = 'butter', title = '', body;
  if (data.state === 'signed-out') {
    body = quiet('sign-in', 'מתחברים ב־noted', 'הווידג׳ט יתמלא אחרי ההתחברות.', h('button.btn.dark.press.w-cta', { on: { click: () => act({ type: 'signin' }) } }, 'פתיחת noted'));
  } else if (data.state === 'loading') {
    body = h('div.w-load', h('i.w-spin'));
  } else if (data.kind === 'today') {
    color = null; title = 'קרוב';
    body = today(data.items);
  } else if (data.note?.locked) {
    body = quiet('lock-simple', 'נעול במחשב הזה', 'הקטגוריה של הפתק נעולה כאן. פותחים אותה ב־noted.', h('button.btn.quiet.press.w-cta', { on: { click: () => act({ type: 'open', noteId: data.note.id }) } }, icon('lock-simple-open'), 'פתיחה'));
  } else if (data.note?.missing) {
    body = quiet('note-blank', 'הפתק לא נמצא', 'אולי נמחק או הועבר לסל.', h('button.btn.quiet.press.w-cta', { on: { click: () => invoke('widget_remove', { id }) } }, icon('x'), 'הסרת הווידג׳ט'));
  } else {
    const n = data.note;
    color = n.color.toLowerCase(); title = n.title;
    body = note(n);
  }
  return h(`div.w-card${color ? '' : '.plain'}`, { style: color ? { background: `var(--n-${color})` } : {} },
    h('header.w-head', { 'data-tauri-drag-region': '' },
      data.kind === 'today' ? icon('bell-ringing', true) : null,
      h('h1.w-title', { 'data-tauri-drag-region': '' }, title || (data.kind === 'note' ? 'פתק' : '')),
      h('div.w-tools',
        data.kind === 'note' && data.note && !data.note.missing ? h('button.icon-btn.sm.ink.press', { title: 'פתיחה ב־noted', on: { click: () => act({ type: 'open', noteId: data.note.id }) } }, icon('arrow-square-out')) : null,
        h('button.icon-btn.sm.ink.press', { title: 'אפשרויות', on: { click: (e) => menu(e.currentTarget) } }, icon('dots-three')),
      ),
    ),
    h('div.w-body', body),
    h('i.w-grip', { title: 'שינוי גודל', on: { pointerdown: (e) => { e.preventDefault(); win()?.startResizeDragging('SouthWest'); } } }),
  );
}

function quiet(ic, title, text, cta) {
  return h('div.w-quiet', h('div.w-quiet-ico', icon(ic)), h('b', title), h('p', text), cta);
}

// ------------------------------------------------------------------ note
function note(n) {
  const out = [];
  let num = 0;
  for (const b of n.blocks) {
    num = b.type === 'Num' ? num + 1 : 0;
    const html = toHTML(clean(b.text), b.spans);
    switch (b.type) {
      case 'H1': case 'H2': case 'H3': out.push(h('div.cb-h', { html })); break;
      case 'Quote': out.push(h('div.cb-quote', { html })); break;
      case 'Bullet': out.push(h('div.cb-li', { style: { paddingInlineStart: 14 + b.indent * 16 + 'px' }, html: `<i class="dot"></i>${html}` })); break;
      case 'Num': out.push(h('div.cb-li.num', { style: { paddingInlineStart: b.indent * 16 + 'px' }, html: `<b class="n">${num}.</b> ${html}` })); break;
      case 'Divider': out.push(h('hr.cb-hr')); break;
      case 'Check': {
        const row = h(`button.cb-check.w-check.press${b.done ? '.done' : ''}`, { 'data-scale': '.98', style: { paddingInlineStart: b.indent * 18 + 'px' }, disabled: !n.canEdit },
          h('i.chk', { html: CHECK_SVG }), h('span', { html }));
        row.addEventListener('click', () => {
          row.classList.toggle('done');
          animate(row.querySelector('.chk'), [{ scale: .7 }, { scale: 1 }], 'touch');
          act({ type: 'toggle', noteId: n.id, blockId: b.id });
        });
        out.push(row);
        break;
      }
      default: if (clean(b.text).trim()) out.push(h('div.cb-p', { html }));
    }
  }
  if (n.media) out.push(h('div.cb-media', icon('paperclip'), n.media === 1 ? 'עוד פריט אחד בפתק' : `עוד ${n.media} פריטים בפתק`));
  if (!out.length) out.push(h('p.w-empty', 'פתק ריק'));
  const list = h('div.card-body.w-note', { on: { dblclick: (e) => { if (!e.target.closest('.w-check')) act({ type: 'open', noteId: n.id }); } } }, ...out);
  if (!n.canEdit) return list;
  const input = h('input.w-add-in', {
    placeholder: n.blocks.some((b) => b.type === 'Check') ? 'שורה חדשה' : 'להוסיף לפתק', value: adding,
    on: {
      input: (e) => { adding = e.target.value; },
      keydown: (e) => {
        if (e.key === 'Enter' && adding.trim()) { act({ type: 'add', noteId: n.id, text: adding }); adding = ''; e.target.value = ''; }
        if (e.key === 'Escape') { adding = ''; e.target.value = ''; e.target.blur(); }
      },
    },
  });
  return [list, h('label.w-add', icon('plus'), input)];
}

// ------------------------------------------------------------------ coming reminders
function today(items) {
  if (!items.length) return quiet('bell-simple', 'אין תזכורות קרובות', 'מה שנקבע בטלפון או כאן יופיע כאן.', null);
  const groups = new Map();
  for (const x of items) { if (!groups.has(x.day)) groups.set(x.day, []); groups.get(x.day).push(x); }
  return h('div.w-today', ...[...groups].map(([day, xs]) => h('section',
    h('h2.w-day', day),
    ...xs.map((x) => h(`div.w-rem${x.late ? '.late' : ''}`, { style: { '--c': `var(--n-${x.color.toLowerCase()})` } },
      h('span.w-time', x.time),
      h('button.w-rem-main.press', { 'data-scale': '.98', on: { click: () => act({ type: 'open', noteId: x.noteId }) } }, h('b', x.title), x.sub ? h('small', x.sub) : null),
      h('div.w-rem-acts',
        h('button.icon-btn.sm.press', { title: 'עוד 10 דקות', on: { click: () => act({ type: 'snooze', remId: x.id }) } }, icon('clock-clockwise')),
        h('button.icon-btn.sm.press', { title: 'בוצע', on: { click: () => act({ type: 'done', remId: x.id }) } }, icon('check-circle')),
      ),
    )),
  )));
}

// ------------------------------------------------------------------ options
let pop = null;
function menu(anchor) {
  if (pop) { pop.remove(); pop = null; return; }
  const layer = data.layer || 'desk';
  const opt = (v, ic, label) => h(`button.w-opt.press${layer === v ? '.on' : ''}`, { on: { click: async () => { close(); await invoke('widget_update', { id, layer: v }); data.layer = v; } } }, icon(ic), h('span', label), layer === v ? icon('check') : null);
  pop = h('div.w-pop',
    opt('desk', 'stack-simple', 'מתחת לחלונות'),
    opt('top', 'push-pin', 'תמיד למעלה'),
    opt('normal', 'browsers', 'כמו חלון רגיל'),
    h('hr'),
    data.kind === 'note' ? h('button.w-opt.press', { on: { click: () => { close(); act({ type: 'new' }); } } }, icon('plus'), h('span', 'פתק חדש')) : null,
    h('button.w-opt.press.danger', { on: { click: () => invoke('widget_remove', { id }) } }, icon('x'), h('span', 'הסרה מהשולחן')),
  );
  const out = (e) => { if (!pop?.contains(e.target) && !anchor.contains(e.target)) close(); };
  const close = () => { pop?.remove(); pop = null; removeEventListener('pointerdown', out, true); };
  root.querySelector('.w-card').append(pop);
  animate(pop, [{ opacity: 0, transform: 'translateY(-6px) scale(.96)' }, { opacity: 1, transform: 'none' }], 'touch');
  setTimeout(() => addEventListener('pointerdown', out, true), 0);
}

// right click anywhere = options (not the browser's menu)
addEventListener('contextmenu', (e) => { if (!e.target.closest('input')) { e.preventDefault(); const b = root.querySelector('.w-tools .icon-btn:last-child'); if (b) menu(b); } });
