// The reminder popup: a small window in the corner of the screen, over everything, that shows the
// reminders ringing right now (Done / Snooze / Open). The app window owns the data and the actions.
use std::sync::Mutex;

use serde_json::Value;
use tauri::{AppHandle, Emitter, LogicalPosition, LogicalSize, Manager, WebviewUrl, WebviewWindowBuilder};

const W: f64 = 380.0;

#[derive(Default)]
pub struct Ring(Mutex<Vec<Value>>);

fn place(app: &AppHandle, h: f64) {
    let Some(win) = app.get_webview_window("ring") else { return };
    let _ = win.set_size(LogicalSize::new(W, h));
    if let Ok(Some(m)) = win.current_monitor().or_else(|_| app.primary_monitor()) {
        let sc = m.scale_factor();
        let s = m.size().to_logical::<f64>(sc);
        let p = m.position().to_logical::<f64>(sc);
        // bottom left of the screen in a right-to-left UI would hide under the Start button: bottom right, above the taskbar
        let _ = win.set_position(LogicalPosition::new(p.x + s.width - W - 16.0, p.y + s.height - h - 64.0));
    }
}

/// A reminder rang in the app window: show it (or add it to the popup).
/// Async: it may create the window, which deadlocks from a sync command on Windows (see widgets.rs).
#[tauri::command]
pub async fn ring_show(app: AppHandle, item: Value) -> Result<(), String> {
    let id = item.get("id").and_then(|v| v.as_str()).unwrap_or_default().to_string();
    {
        let st = app.state::<Ring>();
        let mut list = st.0.lock().unwrap();
        list.retain(|x| x.get("id").and_then(|v| v.as_str()) != Some(id.as_str()));
        list.push(item.clone());
    }
    if let Some(win) = app.get_webview_window("ring") {
        let _ = app.emit_to("ring", "ring-item", item);
        let _ = win.show();
    } else {
        WebviewWindowBuilder::new(&app, "ring", WebviewUrl::App("ring.html".into()))
            .title("noted")
            .decorations(false)
            .transparent(true)
            .shadow(false)
            .skip_taskbar(true)
            .resizable(false)
            .always_on_top(true)
            .focused(false)
            .visible(false)
            .inner_size(W, 180.0)
            .additional_browser_args(crate::BROWSER_ARGS)
            .build()
            .map_err(|e| e.to_string())?;
        place(&app, 180.0);
    }
    Ok(())
}

/// The popup page loaded: everything that is ringing.
#[tauri::command]
pub fn ring_take(app: AppHandle) -> Vec<Value> {
    app.state::<Ring>().0.lock().unwrap().clone()
}

/// One left the popup (done / snoozed / closed); the window hides when none are left.
#[tauri::command]
pub fn ring_dismiss(app: AppHandle, id: String) {
    let empty = {
        let st = app.state::<Ring>();
        let mut list = st.0.lock().unwrap();
        list.retain(|x| x.get("id").and_then(|v| v.as_str()) != Some(id.as_str()));
        list.is_empty()
    };
    if empty {
        if let Some(win) = app.get_webview_window("ring") {
            let _ = win.hide();
        }
    }
}

/// The popup measured its content.
#[tauri::command]
pub fn ring_fit(app: AppHandle, height: f64) {
    place(&app, height.clamp(120.0, 640.0));
    if let Some(win) = app.get_webview_window("ring") {
        let _ = win.show();
    }
}
