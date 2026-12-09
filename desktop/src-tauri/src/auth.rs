// Google sign-in through the browser: the app listens once on 127.0.0.1, the sign-in page on the
// site sends the Google tokens back here, and they go to the app window (which signs in to Firebase).
use std::io::{Read, Write};
use std::net::{TcpListener, TcpStream};
use std::time::{Duration, Instant};

use tauri::{AppHandle, Emitter};

const PAGE: &str = r#"<!doctype html><html lang="he" dir="rtl"><head><meta charset="utf-8"><title>noted</title>
<style>body{margin:0;height:100vh;display:grid;place-items:center;background:#F5F1EA;color:#1B1915;font:16px/1.5 system-ui,'Segoe UI',sans-serif}
@media (prefers-color-scheme:dark){body{background:#12110F;color:#F3EEE6}.c{background:#1A1916!important}}
.c{background:#fff;border-radius:28px;padding:40px 48px;text-align:center;box-shadow:0 20px 60px -20px rgba(0,0,0,.25)}
b{display:block;font-size:34px;font-weight:800;letter-spacing:-.02em;margin-bottom:6px}
i{display:inline-grid;place-items:center;width:56px;height:56px;border-radius:50%;background:#E0542C;color:#fff;font-style:normal;font-size:28px;margin-bottom:14px}</style></head>
<body><div class="c"><i>✓</i><b>מחובר</b>אפשר לסגור את הלשונית ולחזור ל־noted.</div><script>setTimeout(()=>close(),1500)</script></body></html>"#;

fn decode(s: &str) -> String {
    let b = s.as_bytes();
    let mut out = Vec::with_capacity(b.len());
    let mut i = 0;
    while i < b.len() {
        match b[i] {
            b'+' => out.push(b' '),
            b'%' if i + 2 < b.len() => {
                let hex = |c: u8| (c as char).to_digit(16);
                match (hex(b[i + 1]), hex(b[i + 2])) {
                    (Some(h), Some(l)) => {
                        out.push((h * 16 + l) as u8);
                        i += 2;
                    }
                    _ => out.push(b'%'),
                }
            }
            c => out.push(c),
        }
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

fn param(query: &str, key: &str) -> Option<String> {
    query.split('&').find_map(|kv| {
        let (k, v) = kv.split_once('=')?;
        (k == key).then(|| decode(v))
    })
}

fn reply(s: &mut TcpStream, code: &str, body: &str) {
    let _ = write!(
        s,
        "HTTP/1.1 {code}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n{body}",
        body.len()
    );
    let _ = s.flush();
}

/// Starts the one-time listener; returns its port. It stops after a sign-in or ten minutes.
#[tauri::command]
pub fn auth_listen(app: AppHandle, state: String) -> Result<u16, String> {
    if state.len() < 16 || !state.chars().all(|c| c.is_ascii_alphanumeric()) {
        return Err("bad state".into());
    }
    let l = TcpListener::bind("127.0.0.1:0").map_err(|e| e.to_string())?;
    l.set_nonblocking(true).map_err(|e| e.to_string())?;
    let port = l.local_addr().map_err(|e| e.to_string())?.port();
    std::thread::spawn(move || {
        let end = Instant::now() + Duration::from_secs(600);
        while Instant::now() < end {
            let mut s = match l.accept() {
                Ok((s, _)) => s,
                Err(_) => {
                    std::thread::sleep(Duration::from_millis(150));
                    continue;
                }
            };
            let _ = s.set_nonblocking(false);
            let _ = s.set_read_timeout(Some(Duration::from_secs(5)));
            let mut buf = vec![0u8; 32 * 1024];
            let mut n = 0;
            while n < buf.len() {
                match s.read(&mut buf[n..]) {
                    Ok(0) | Err(_) => break,
                    Ok(k) => {
                        n += k;
                        if buf[..n].windows(4).any(|w| w == b"\r\n\r\n") {
                            break;
                        }
                    }
                }
            }
            let head = String::from_utf8_lossy(&buf[..n]);
            let target = head.lines().next().and_then(|l| l.split(' ').nth(1)).unwrap_or("");
            let Some(query) = target.strip_prefix("/cb?") else {
                reply(&mut s, "404 Not Found", "");
                continue;
            };
            if param(query, "state").as_deref() != Some(state.as_str()) {
                reply(&mut s, "400 Bad Request", "");
                continue;
            }
            let Some(id) = param(query, "id") else {
                reply(&mut s, "400 Bad Request", "");
                continue;
            };
            reply(&mut s, "200 OK", PAGE);
            let at = param(query, "at");
            let _ = app.emit_to("main", "auth-token", serde_json::json!({ "state": state, "id": id, "at": at }));
            crate::show_main(&app);
            break;
        }
    });
    Ok(port)
}
