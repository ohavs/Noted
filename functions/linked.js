/**
 * Linked devices (like WhatsApp Web): a computer signs in by showing a QR code that the phone scans
 * and approves — no password or Google account is typed on that computer. Each linked computer is
 * `users/{uid}/linked/{dev}` and signs in with a custom token carrying `dev`; the rules let such a
 * session in only while its record exists, so the phone can rename or disconnect it at any time.
 *
 *   pairStart   (signed out)   → { id, secret, exp }   id goes in the QR, secret stays on the computer
 *   pairApprove (the phone)    { id, name }            makes the device + token, marks the pair approved
 *   pairClaim   (signed out)   { id, secret } → { token } once approved
 *   linkSession (Google sign-in on a computer, no `dev` yet) → { token } so it is listed and can be cut off too
 */
const crypto = require('crypto');
const { onCall, HttpsError } = require('firebase-functions/v2/https');
const { logger } = require('firebase-functions/v2');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
const { getAuth } = require('firebase-admin/auth');

const TTL = 3 * 60 * 1000;
const hash = (s) => crypto.createHash('sha256').update(String(s)).digest('hex');
const rnd = (n) => crypto.randomBytes(n).toString('base64url');
const PLATFORMS = ['windows', 'web'];
const str = (s, n) => String(s || '').replace(/[\u0000-\u001f]/g, '').trim().slice(0, n);
const opts = { maxInstances: 3, timeoutSeconds: 20 };

function about(d) {
  const platform = PLATFORMS.includes(d?.platform) ? d.platform : 'web';
  return { platform, host: str(d?.host, 60), agent: str(d?.agent, 80) };
}

async function newDevice(uid, info, name, how) {
  const db = getFirestore();
  const dev = rnd(12);
  await db.doc(`users/${uid}/linked/${dev}`).set({
    name: str(name, 40) || (info.platform === 'windows' ? `מחשב Windows${info.host ? ` · ${info.host}` : ''}` : info.agent || 'דפדפן'),
    ...info, how, createdAt: Date.now(), lastSeen: Date.now(),
  });
  const token = await getAuth().createCustomToken(uid, { dev });
  return { dev, token };
}

exports.pairStart = onCall(opts, async (req) => {
  const db = getFirestore();
  const id = rnd(18);
  const secret = rnd(24);
  const exp = Date.now() + TTL;
  await db.doc(`pairs/${id}`).set({ status: 'waiting', secret: hash(secret), ...about(req.data), exp });
  // tidy up old ones as we go
  db.collection('pairs').where('exp', '<', Date.now() - 10 * 60 * 1000).limit(20).get()
    .then((s) => Promise.all(s.docs.map((d) => d.ref.delete()))).catch(() => {});
  return { id, secret, exp };
});

exports.pairApprove = onCall(opts, async (req) => {
  const uid = req.auth?.uid;
  if (!uid) throw new HttpsError('unauthenticated', 'sign in first');
  if (req.auth.token.dev) throw new HttpsError('permission-denied', 'link from the phone');
  const id = str(req.data?.id, 40);
  if (!id) throw new HttpsError('invalid-argument', 'id');
  const db = getFirestore();
  const ref = db.doc(`pairs/${id}`);
  const p = await db.runTransaction(async (tx) => {
    const s = await tx.get(ref);
    if (!s.exists) throw new HttpsError('not-found', 'gone');
    const d = s.data();
    if (d.status !== 'waiting') throw new HttpsError('failed-precondition', 'used');
    if (d.exp < Date.now()) throw new HttpsError('deadline-exceeded', 'expired');
    tx.update(ref, { status: 'approving' });
    return d;
  });
  try {
    const { dev, token } = await newDevice(uid, about(p), req.data?.name, 'qr');
    await db.doc(`pairSecrets/${id}`).set({ token, uid, dev, exp: Date.now() + 2 * 60 * 1000 });
    const u = await getAuth().getUser(uid).catch(() => null);
    await ref.update({ status: 'approved', by: str((u?.displayName || '').split(' ')[0], 30) });
    return { dev };
  } catch (e) {
    logger.error('pairApprove', e);
    await ref.update({ status: 'waiting' }).catch(() => {});
    throw new HttpsError('internal', 'could not link');
  }
});

exports.pairClaim = onCall(opts, async (req) => {
  const id = str(req.data?.id, 40);
  const db = getFirestore();
  const ref = db.doc(`pairs/${id}`);
  const p = await ref.get();
  if (!p.exists || p.get('secret') !== hash(req.data?.secret)) throw new HttpsError('permission-denied', 'no');
  if (p.get('status') !== 'approved') return { status: p.get('status') };
  const sref = db.doc(`pairSecrets/${id}`);
  const s = await sref.get();
  if (!s.exists || s.get('exp') < Date.now()) throw new HttpsError('deadline-exceeded', 'expired');
  await Promise.all([sref.delete(), ref.delete()]);
  return { status: 'ok', token: s.get('token') };
});

exports.linkSession = onCall(opts, async (req) => {
  const uid = req.auth?.uid;
  if (!uid) throw new HttpsError('unauthenticated', 'sign in first');
  if (req.auth.token.dev) return { token: null };
  const { token } = await newDevice(uid, about(req.data), req.data?.name, 'google');
  return { token };
});
