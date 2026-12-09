// Sign-in for the Windows app. The app opens this page in the browser with a loopback port and a
// one-time state; Google sign-in happens here (an authorised domain), and the Google tokens go back
// to the app on 127.0.0.1 only. The app then signs in to Firebase with them.
import { initializeApp } from 'firebase/app';
import { getAuth, GoogleAuthProvider, signInWithPopup, signInWithRedirect, getRedirectResult, inMemoryPersistence, setPersistence } from 'firebase/auth';

const q = new URLSearchParams(location.search);
const port = Number(q.get('port'));
const state = q.get('state') || '';
const ok = Number.isInteger(port) && port > 1023 && port < 65536 && /^[A-Za-z0-9]{16,64}$/.test(state);
const $ = (s) => document.querySelector(s);
const say = (title, text) => { $('#t').textContent = title; $('#x').textContent = text; };

if (!ok) {
  say('הקישור לא תקין', 'פותחים את ההתחברות מתוך האפליקציה במחשב.');
  $('#go').hidden = true;
} else {
  const cfg = await (await fetch('/__/firebase/init.json')).json();
  const auth = getAuth(initializeApp(cfg));
  await setPersistence(auth, inMemoryPersistence); // nothing of this sign-in stays in the browser
  const send = (res) => {
    const c = GoogleAuthProvider.credentialFromResult(res);
    if (!c?.idToken) throw new Error('no token');
    say('מחובר ✓', 'חוזרים לאפליקציה…');
    $('#go').hidden = true;
    const u = new URL(`http://127.0.0.1:${port}/cb`);
    u.searchParams.set('state', state);
    u.searchParams.set('id', c.idToken);
    if (c.accessToken) u.searchParams.set('at', c.accessToken);
    location.replace(u.toString());
  };
  const fail = () => say('ההתחברות לא הושלמה', 'אפשר לנסות שוב.');
  getRedirectResult(auth).then((r) => { if (r) send(r); }).catch(fail);
  $('#go').addEventListener('click', async () => {
    const p = new GoogleAuthProvider();
    p.setCustomParameters({ prompt: 'select_account' });
    try { send(await signInWithPopup(auth, p)); } catch (e) {
      if (String(e?.code).includes('popup-blocked')) await signInWithRedirect(auth, p); else fail();
    }
  });
}
