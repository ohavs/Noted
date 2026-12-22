// The site's copy of the phone's version rules (data/Versions.kt). Run: npm test
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { reason, thin, tidy, diffOf, pack, unpack } from '../src/versions.js';

const MIN = 60e3, HOUR = 60 * MIN, DAY = 24 * HOUR, now = new Date(2026, 11, 22, 12).getTime();
const b = (id, text, o = {}) => ({ id, type: 'P', text, done: false, indent: 0, spans: [], x: '', ...o });
const note = (...blocks) => ({ title: 'קניות', blocks });

test('why a note is kept', () => {
  const old = note(b('a', 'חלב'), b('b', 'לחם'), b('c', 'ביצים'));
  const why = (next, wrote = now - MIN, last = now - HOUR) => reason(old, next, wrote, last, now);
  assert.equal(why(old), null);
  assert.equal(why(note(b('a', 'חלב 3%'), b('b', 'לחם'), b('c', 'ביצים'))), null);
  assert.equal(why(note(b('a', 'חלב'), b('b', 'לחם'))), null);
  assert.equal(why(note(b('a', 'חלב'))), 'delete');
  assert.equal(why(note(b('a', 'חלב 3%')), now - HOUR), 'delete');
  const small = note(b('a', 'חלב!'), b('b', 'לחם'), b('c', 'ביצים'));
  assert.equal(why(small, now - 20 * MIN), 'session');
  assert.equal(why(small, now - MIN, null), 'session');
  assert.equal(why(small, now - MIN, now - 6 * HOUR), 'session');
  assert.equal(reason(note(b('a', 'x'), b('p', '', { type: 'Images', x: '{"pics":[]}' })), note(b('a', 'x')), now, now, now), 'delete');
  assert.equal(reason({ title: '', blocks: [b('a', ' ')] }, old, 0, null, now), null);
});

test('thinning: 20 of the last 2 days, then daily, weekly, gone after 60 days', () => {
  const at = (id, ago) => ({ id, at: now - ago });
  const many = Array.from({ length: 25 }, (_, i) => at('r' + i, i * HOUR));
  assert.deepEqual(thin(many, now), ['r20', 'r21', 'r22', 'r23', 'r24']);
  assert.deepEqual(thin([at('d1', 5 * DAY), at('d2', 5 * DAY + HOUR), at('d3', 6 * DAY)], now), ['d2']);
  assert.deepEqual(thin([at('old', 61 * DAY), at('ok', 59 * DAY)], now), ['old']);
  const weekly = Array.from({ length: 40 }, (_, i) => at('w' + i, (15 + i) * DAY));
  assert.ok([6, 7].includes(40 - thin(weekly, now).length));
});

test('the phone and the site writing the same content is one version', () => {
  const pic = (x) => [b('a', 'x', { x })];
  const l = [{ id: 'phone', at: 2, title: 't', blocks: pic('{"r":1,"f":"a\\/b"}') }, { id: 'web', at: 1, title: 't', blocks: pic('{"f":"a/b","r":1}') }, { id: 'z', at: 0, title: 't', blocks: [b('a', 'y')] }];
  assert.deepEqual(tidy(l).map((v) => v.id), ['web', 'z']);
  assert.equal(diffOf(l[0].blocks[0], l[1].blocks[0]), 'same');
});

test('the phone\'s JSON, there and back', () => {
  const blocks = [b('a', 'שלום', { spans: [{ s: 0, e: 2, t: 'b' }] }), b('c', 'סמן', { type: 'Check', done: true, indent: 1 }), b('i', '', { type: 'Images', x: '{"pics":[{"f":"q.webp","r":1.5}]}' })];
  assert.deepEqual(unpack(pack(blocks)), blocks);
  assert.equal(pack([b('a', 'x')]), '[{"id":"a","type":"P","text":"x","done":false,"indent":0}]');
  assert.deepEqual(unpack('broken'), []);
});
