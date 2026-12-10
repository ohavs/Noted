// The reminder popup in the corner: one card per reminder ringing now, in the note's colour.
// Done / 10 more minutes / open; the app window carries them out.
import { h, icon, applyMotion, animate } from '../../web/src/ui.js';
import { invoke, listen, emitTo } from './tauri.js';

const root = document.getElementById('r');
const shown = new Map();
const TONES = { system: 'tone_bell', bell: 'tone_bell', glass: 'tone_glass', soft: 'tone_soft', marimba: 'tone_marimba', drop: 'tone_drop', pop: 'tone_pop' };
const audio = new Audio();

applyMotion();
invoke('ring_take').then((list) => (list || []).forEach(add));
listen('ring-item', ({ payload }) => add(payload));

function add(x) {
  if (x.theme) Object.assign(document.documentElement.dataset, x.theme);
  shown.get(x.id)?.remove();
  const act = (a) => { emitTo('main', 'ring-action', { id: x.id, act: a }); leave(x.id); };
  const el = h('div.r-card', { style: { background: `var(--n-${(x.color || 'Butter').toLowerCase()})` } },
    h('div.r-top', h('span.r-bell', icon('bell-ringing', true)), h('span.r-kind', x.repeat || 'תזכורת'),
      h('button.icon-btn.sm.ink.press', { 'aria-label': 'סגירה', on: { click: () => leave(x.id) } }, icon('x'))),
    h('h1.r-title', x.title),
    x.body ? h('p.r-body', x.body) : null,
    h('div.r-acts',
      h('button.r-btn.main.press', { on: { click: () => act('done') } }, icon('check'), 'בוצע'),
      h('button.r-btn.press', { on: { click: () => act('snooze') } }, icon('clock-clockwise'), 'עוד 10 דק׳'),
      h('button.r-btn.press', { on: { click: () => act('open') } }, icon('arrow-square-out'), 'פתיחה'),
    ),
  );
  shown.set(x.id, el);
  root.prepend(el);
  fit();
  animate(el, [{ opacity: 0, transform: 'translateY(30px) scale(.94)' }, { opacity: 1, transform: 'none' }], 'touch');
  if (x.tone !== 'silent') try { audio.src = `./tones/${TONES[x.tone] || 'tone_bell'}.ogg`; audio.volume = Math.max(0, Math.min(1, x.vol ?? 0.8)); audio.play().catch(() => {}); } catch { /* */ }
  // a sticky one waits for an answer; the rest step aside after two minutes
  if (!x.sticky) setTimeout(() => { if (shown.get(x.id) === el) leave(x.id); }, 120e3);
}

function leave(id) {
  const el = shown.get(id);
  if (!el) return;
  shown.delete(id);
  animate(el, [{ opacity: 1, transform: 'none' }, { opacity: 0, transform: 'translateX(40px) scale(.96)' }], 'glide').finished.finally(() => {
    el.remove();
    invoke('ring_dismiss', { id });
    if (shown.size) fit();
  });
}

function fit() {
  requestAnimationFrame(() => invoke('ring_fit', { height: Math.ceil(root.getBoundingClientRect().height) + 2 }));
}
