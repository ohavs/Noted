// Desktop widgets: small borderless windows (a note, or the coming reminders) that sit under the
// other windows, on top of them, or like any window. Kept per computer in widgets.json.
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Emitter, LogicalPosition, LogicalSize, Manager, WebviewUrl, WebviewWindowBuilder, Window, WindowEvent};

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Widget {
    pub id: String,
    /// "note" | "today"
    pub kind: String,
    #[serde(default)]
    pub note_id: Option<String>,
    pub x: f64,
    pub y: f64,
    pub w: f64,
    pub h: f64,
    /// "desk" (under the windows) | "top" (over everything) | "normal"
    #[serde(default = "desk")]
    pub layer: String,
}
fn desk() -> String {
    "desk".into()
}

#[derive(Default)]
pub struct Store {
    list: Mutex<Vec<Widget>>,
    dirty: AtomicBool,
}

fn file(app: &AppHandle) -> Option<PathBuf> {
    app.path().app_config_dir().ok().map(|d| d.join("widgets.json"))
}

fn save(app: &AppHandle) {
    let st = app.state::<Arc<Store>>();
    let Some(f) = file(app) else { return };
    let json = serde_json::to_string_pretty(&*st.list.lock().unwrap()).unwrap_or_default();
    let _ = std::fs::create_dir_all(f.parent().unwrap());
    let _ = std::fs::write(f, json);
}

fn changed(app: &AppHandle) {
    save(app);
    let _ = app.emit_to("main", "widgets-changed", ());
}

fn open(app: &AppHandle, w: &Widget) {
    let label = format!("w-{}", w.id);
    if let Some(win) = app.get_webview_window(&label) {
        let _ = win.show();
        return;
    }
    let b = WebviewWindowBuilder::new(app, &label, WebviewUrl::App(format!("widget.html#{}", w.id).into()))
        .title("noted")
        .decorations(false)
        .transparent(true)
        .shadow(false)
        .skip_taskbar(true)
        .resizable(true)
        .focused(false)
        .inner_size(w.w, w.h)
        .min_inner_size(220.0, 140.0)
        .position(w.x, w.y)
        .always_on_bottom(w.layer == "desk")
        .always_on_top(w.layer == "top")
        .additional_browser_args(crate::BROWSER_ARGS);
    let _ = b.build();
}

/// Opens the saved widgets and starts the saver (positions are written a moment after they settle).
pub fn restore(app: &AppHandle) {
    let list: Vec<Widget> = file(app)
        .and_then(|f| std::fs::read_to_string(f).ok())
        .and_then(|s| serde_json::from_str(&s).ok())
        .unwrap_or_default();
    let st = Arc::new(Store { list: Mutex::new(list.clone()), dirty: AtomicBool::new(false) });
    app.manage(st.clone());
    for w in &list {
        open(app, w);
    }
    let h = app.clone();
    std::thread::spawn(move || loop {
        std::thread::sleep(Duration::from_millis(1200));
        if st.dirty.swap(false, Ordering::SeqCst) {
            save(&h);
        }
    });
}

/// Moves and resizes of a widget window go into its record.
pub fn track(win: &Window, e: &WindowEvent) {
    let app = win.app_handle();
    let Some(st) = app.try_state::<Arc<Store>>() else { return };
    let id = &win.label()[2..];
    let scale = win.scale_factor().unwrap_or(1.0);
    let mut list = st.list.lock().unwrap();
    let Some(w) = list.iter_mut().find(|w| w.id == id) else { return };
    match e {
        WindowEvent::Moved(p) => {
            let p: LogicalPosition<f64> = p.to_logical(scale);
            w.x = p.x;
            w.y = p.y;
        }
        WindowEvent::Resized(s) => {
            if s.width == 0 || s.height == 0 {
                return; // minimised (Win+D)
            }
            let s: LogicalSize<f64> = s.to_logical(scale);
            w.w = s.width;
            w.h = s.height;
        }
        _ => return,
    }
    st.dirty.store(true, Ordering::SeqCst);
}

pub fn add(app: &AppHandle, kind: &str, note_id: Option<String>) -> Result<Widget, String> {
    let st = app.state::<Arc<Store>>();
    // one widget per note, one "today": a second ask just brings it up
    let existing = st.list.lock().unwrap().iter().find(|w| w.kind == kind && w.note_id == note_id).cloned();
    if let Some(w) = existing {
        if let Some(win) = app.get_webview_window(&format!("w-{}", w.id)) {
            let _ = win.show();
            let _ = win.set_focus();
        }
        return Ok(w);
    }
    let (ww, wh) = if kind == "today" { (320.0, 380.0) } else { (300.0, 320.0) };
    let n = st.list.lock().unwrap().len() as f64;
    // top right of the main screen, each new one a step lower
    let (mut x, mut y) = (60.0, 60.0);
    if let Ok(Some(m)) = app.primary_monitor() {
        let s = m.size().to_logical::<f64>(m.scale_factor());
        let p = m.position().to_logical::<f64>(m.scale_factor());
        x = p.x + s.width - ww - 40.0 - (n % 6.0) * 28.0;
        y = p.y + 40.0 + (n % 6.0) * 28.0;
    }
    let id = format!("{:x}", SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_millis());
    let w = Widget { id, kind: kind.into(), note_id, x, y, w: ww, h: wh, layer: "desk".into() };
    st.list.lock().unwrap().push(w.clone());
    open(app, &w);
    changed(app);
    Ok(w)
}

#[tauri::command]
pub fn widget_list(app: AppHandle) -> Vec<Widget> {
    app.try_state::<Arc<Store>>().map(|s| s.list.lock().unwrap().clone()).unwrap_or_default()
}

// Async on purpose: on Windows, creating a window from a sync command (they run on the main
// thread) deadlocks WebView2 — the whole app froze: no widget, no tray, no exit.
#[tauri::command]
pub async fn widget_add(app: AppHandle, kind: String, note_id: Option<String>) -> Result<Widget, String> {
    if kind != "note" && kind != "today" {
        return Err("kind".into());
    }
    add(&app, &kind, note_id)
}

#[tauri::command]
pub async fn widget_remove(app: AppHandle, id: String) {
    let st = app.state::<Arc<Store>>();
    st.list.lock().unwrap().retain(|w| w.id != id);
    if let Some(win) = app.get_webview_window(&format!("w-{id}")) {
        let _ = win.destroy();
    }
    changed(&app);
}

#[tauri::command]
pub fn widget_update(app: AppHandle, id: String, layer: String) -> Result<(), String> {
    if !["desk", "top", "normal"].contains(&layer.as_str()) {
        return Err("layer".into());
    }
    let st = app.state::<Arc<Store>>();
    if let Some(w) = st.list.lock().unwrap().iter_mut().find(|w| w.id == id) {
        w.layer = layer.clone();
    }
    if let Some(win) = app.get_webview_window(&format!("w-{id}")) {
        let _ = win.set_always_on_top(layer == "top");
        let _ = win.set_always_on_bottom(layer == "desk");
    }
    changed(&app);
    Ok(())
}
