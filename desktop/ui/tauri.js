// The bits of Tauri the pages use (withGlobalTauri). Outside the app (a plain browser) they do nothing.
const T = window.__TAURI__;
const none = () => Promise.resolve(null);
export const invoke = T ? (cmd, args) => T.core.invoke(cmd, args) : none;
export const listen = T ? (ev, f) => T.event.listen(ev, f) : () => Promise.resolve(() => {});
export const emitTo = T ? (target, ev, payload) => T.event.emitTo(target, ev, payload) : none;
export const win = () => T?.window.getCurrentWindow();
export const SITE = 'https://noted-ce451.web.app';
