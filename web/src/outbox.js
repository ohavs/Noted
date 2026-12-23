/**
 * Pictures added here that the cloud doesn't have yet. They are shown from memory at once, so without this a
 * failed upload looked fine until the page was reloaded, and then the picture was gone for everyone, its
 * uploader included. Kept in IndexedDB until they're up, and tried again, also after a restart.
 */
const DB = 'noted-outbox';
const WAITS = [3e3, 10e3, 30e3, 120e3, 600e3];

/** Runs [fn] on the store; anything wrong with the browser's storage only means no safety net. */
function store(mode, fn) {
  return new Promise((res) => {
    let open;
    try { open = indexedDB.open(DB, 1); } catch { res(undefined); return; }
    open.onupgradeneeded = () => open.result.createObjectStore('f');
    open.onerror = () => res(undefined);
    open.onsuccess = () => {
      const db = open.result;
      let r;
      try { const t = db.transaction('f', mode); r = fn(t.objectStore('f')); t.oncomplete = () => { db.close(); res(r?.result); }; t.onabort = t.onerror = () => { db.close(); res(undefined); }; } catch { db.close(); res(undefined); }
    };
  });
}

/**
 * [send](name, blob) uploads one file, [me]() is who is signed in, [show](name, blob) shows a kept file from memory.
 */
export function makeOutbox({ send, me, show, waits = WAITS, kv = store }) {
  const busy = new Map(); // name → { uid, blob, tries, timer }
  async function go(name) {
    const j = busy.get(name);
    if (!j || j.uid !== me()) { busy.delete(name); return false; }
    clearTimeout(j.timer);
    try {
      await send(name, j.blob);
      busy.delete(name);
      await kv('readwrite', (s) => s.delete(name));
      return true;
    } catch {
      j.timer = setTimeout(() => go(name), waits[Math.min(j.tries++, waits.length - 1)]);
      return false;
    }
  }
  return {
    /** Keeps the file, then sends it. False when the first try didn't make it (it goes on trying). */
    async add(name, blob) {
      const uid = me();
      busy.set(name, { uid, blob, tries: 0, timer: 0 });
      await kv('readwrite', (s) => s.put({ uid, blob }, name));
      return go(name);
    },
    /** After signing in: what was left from last time. */
    async resume() {
      const names = (await kv('readonly', (s) => s.getAllKeys())) || [];
      for (const name of names) {
        if (busy.has(name)) continue;
        const j = await kv('readonly', (s) => s.get(name));
        if (!j || j.uid !== me() || busy.has(name)) continue;
        show(name, j.blob);
        busy.set(name, { uid: j.uid, blob: j.blob, tries: 0, timer: 0 });
        await go(name);
      }
    },
    /** The connection is back: don't sit out the wait. */
    kick() { for (const name of [...busy.keys()]) if (busy.get(name).tries) go(name); },
    get size() { return busy.size; },
  };
}
