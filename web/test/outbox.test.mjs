import test from 'node:test';
import assert from 'node:assert';
import { makeOutbox } from '../src/outbox.js';

/** The browser's store, in memory: survives a "restart" (a new outbox over the same map). */
const disk = () => {
  const m = new Map();
  const s = {
    put: (v, k) => { m.set(k, v); }, delete: (k) => { m.delete(k); },
    get: (k) => ({ result: m.get(k) }), getAllKeys: () => ({ result: [...m.keys()] }),
  };
  return { m, kv: async (_, fn) => fn(s)?.result };
};
const wait = (ms) => new Promise((r) => setTimeout(r, ms));

test('sent at once: nothing is left behind', async () => {
  const d = disk();
  const sent = [];
  const o = makeOutbox({ me: () => 'a', send: async (n) => { sent.push(n); }, show: () => {}, kv: d.kv });
  assert.equal(await o.add('x', 'blob'), true);
  assert.deepEqual([sent, d.m.size, o.size], [['x'], 0, 0]);
});

test('no connection: it goes on trying by itself', async () => {
  const d = disk();
  let n = 0;
  const o = makeOutbox({ me: () => 'a', send: async () => { if (++n < 3) throw new Error('off'); }, show: () => {}, waits: [5], kv: d.kv });
  assert.equal(await o.add('x', 'blob'), false);
  assert.equal(d.m.size, 1);
  await wait(60);
  assert.deepEqual([n, d.m.size, o.size], [3, 0, 0]);
});

test('closed before it was up: shown and sent after a restart, only for whoever added it', async () => {
  const d = disk();
  let open = true;
  const off = makeOutbox({ me: () => (open ? 'a' : null), send: async () => { throw new Error('off'); }, show: () => {}, waits: [20], kv: d.kv });
  await off.add('x', 'blob');
  open = false;
  const seen = [];
  const other = makeOutbox({ me: () => 'b', send: async (n) => { seen.push('b:' + n); }, show: () => {}, kv: d.kv });
  await other.resume();
  assert.deepEqual([seen, d.m.size], [[], 1]);
  const back = makeOutbox({ me: () => 'a', send: async (n, b) => { seen.push(n + b); }, show: (n) => { seen.push('show ' + n); }, kv: d.kv });
  await back.resume();
  assert.deepEqual([seen, d.m.size], [['show x', 'xblob'], 0]);
  await wait(40);
  assert.equal(d.m.size, 0);
});

test('a browser without storage still sends', async () => {
  const o = makeOutbox({ me: () => 'a', send: async () => {}, show: () => {}, kv: async () => undefined });
  assert.equal(await o.add('x', 'blob'), true);
  await o.resume();
});
