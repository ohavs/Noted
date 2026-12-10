// noted for Windows: the synced app in a window, living in the tray, with desktop widgets and a
// reminder popup. The UI is the web app (desktop/ui + web/src); this side owns the windows.
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod auth;
mod ring;
mod widgets;

use tauri::menu::{CheckMenuItem, Menu, MenuItem, PredefinedMenuItem};
use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
use tauri::{AppHandle, Emitter, Manager, WindowEvent};
use tauri_plugin_autostart::{MacosLauncher, ManagerExt as _};
use tauri_plugin_global_shortcut::{Code, GlobalShortcutExt, Modifiers, Shortcut, ShortcutState};
use tauri_plugin_opener::OpenerExt;
use tauri_plugin_updater::UpdaterExt;

/// Every webview shares one WebView2 environment, so they all need the same browser arguments.
/// No timer throttling: the main window lives hidden in the tray and still has to ring on time.
pub const BROWSER_ARGS: &str =
    "--disable-features=msWebOOUI,msPdfOOUI,msSmartScreenProtection,IntensiveWakeUpThrottling,CalculateNativeWinOcclusion,FluentScrollbar,FluentOverlayScrollbar,OverlayScrollbar,msOverlayScrollbarWinStyle --autoplay-policy=no-user-gesture-required --disable-background-timer-throttling --disable-renderer-backgrounding --disable-backgrounding-occluded-windows";

pub fn show_main(app: &AppHandle) {
    if let Some(w) = app.get_webview_window("main") {
        let _ = w.unminimize();
        let _ = w.show();
        let _ = w.set_focus();
    }
}

fn new_note(app: &AppHandle) {
    show_main(app);
    let _ = app.emit_to("main", "new-note", ());
}

#[tauri::command]
fn main_show(app: AppHandle) {
    show_main(&app);
}

#[tauri::command]
fn main_hide(app: AppHandle) {
    if let Some(w) = app.get_webview_window("main") {
        let _ = w.hide();
    }
}

#[tauri::command]
fn quit(app: AppHandle) {
    app.exit(0);
}

#[tauri::command]
fn open_url(app: AppHandle, url: String) -> Result<(), String> {
    if !(url.starts_with("https://") || url.starts_with("mailto:")) {
        return Err("only https links".into());
    }
    app.opener().open_url(url, None::<&str>).map_err(|e| e.to_string())
}

/// The computer's name: the default name of this linked device on the phone.
#[tauri::command]
fn host_name() -> String {
    std::env::var("COMPUTERNAME").or_else(|_| std::env::var("HOSTNAME")).unwrap_or_default()
}

#[tauri::command]
fn app_version(app: AppHandle) -> String {
    app.package_info().version.to_string()
}

#[tauri::command]
fn autostart_get(app: AppHandle) -> bool {
    app.autolaunch().is_enabled().unwrap_or(false)
}

#[tauri::command]
fn autostart_set(app: AppHandle, on: bool) -> Result<bool, String> {
    let l = app.autolaunch();
    if on { l.enable() } else { l.disable() }.map_err(|e| e.to_string())?;
    sync_tray_autostart(&app);
    Ok(l.is_enabled().unwrap_or(on))
}

/// The newer version on GitHub, if there is one.
#[tauri::command]
async fn update_check(app: AppHandle) -> Result<Option<String>, String> {
    let u = app.updater().map_err(|e| e.to_string())?;
    Ok(u.check().await.map_err(|e| e.to_string())?.map(|u| u.version))
}

/// Downloads, installs (the installer runs quietly) and restarts.
#[tauri::command]
async fn update_install(app: AppHandle) -> Result<(), String> {
    let u = app.updater().map_err(|e| e.to_string())?;
    if let Some(up) = u.check().await.map_err(|e| e.to_string())? {
        let h = app.clone();
        up.download_and_install(
            move |got, total| {
                let _ = h.emit_to("main", "update-progress", (got, total));
            },
            || {},
        )
        .await
        .map_err(|e| e.to_string())?;
        app.restart();
    }
    Ok(())
}

fn sync_tray_autostart(app: &AppHandle) {
    if let Some(item) = app.try_state::<CheckMenuItem<tauri::Wry>>() {
        let _ = item.set_checked(app.autolaunch().is_enabled().unwrap_or(false));
    }
}

fn tray(app: &AppHandle) -> tauri::Result<()> {
    let open = MenuItem::with_id(app, "open", "פתיחת noted", true, None::<&str>)?;
    let new = MenuItem::with_id(app, "new", "פתק חדש   Ctrl+Alt+N", true, None::<&str>)?;
    let today = MenuItem::with_id(app, "today", "וידג'ט תזכורות לשולחן העבודה", true, None::<&str>)?;
    let auto = CheckMenuItem::with_id(
        app,
        "autostart",
        "הפעלה עם המחשב",
        true,
        app.autolaunch().is_enabled().unwrap_or(false),
        None::<&str>,
    )?;
    let quit = MenuItem::with_id(app, "quit", "יציאה", true, None::<&str>)?;
    let menu = Menu::with_items(
        app,
        &[
            &open,
            &new,
            &PredefinedMenuItem::separator(app)?,
            &today,
            &auto,
            &PredefinedMenuItem::separator(app)?,
            &quit,
        ],
    )?;
    app.manage(auto);
    TrayIconBuilder::with_id("tray")
        .icon(app.default_window_icon().cloned().expect("icon"))
        .tooltip("noted")
        .menu(&menu)
        .show_menu_on_left_click(false)
        .on_menu_event(|app, e| match e.id.as_ref() {
            "open" => show_main(app),
            "new" => new_note(app),
            "today" => {
                // never create a window on the event-loop thread (WebView2 deadlock on Windows)
                let h = app.clone();
                tauri::async_runtime::spawn(async move {
                    let _ = widgets::add(&h, "today", None);
                });
            }
            "autostart" => {
                let l = app.autolaunch();
                let _ = if l.is_enabled().unwrap_or(false) { l.disable() } else { l.enable() };
                sync_tray_autostart(app);
                let _ = app.emit_to("main", "autostart-changed", ());
            }
            "quit" => app.exit(0),
            _ => {}
        })
        .on_tray_icon_event(|tray, e| {
            if let TrayIconEvent::Click { button: MouseButton::Left, button_state: MouseButtonState::Up, .. } = e {
                show_main(tray.app_handle());
            }
        })
        .build(app)?;
    Ok(())
}

fn main() {
    let quick = Shortcut::new(Some(Modifiers::CONTROL | Modifiers::ALT), Code::KeyN);
    tauri::Builder::default()
        // a second launch (desktop icon, autostart twice) just brings the window up
        .plugin(tauri_plugin_single_instance::init(|app, _args, _cwd| show_main(app)))
        .plugin(tauri_plugin_autostart::init(MacosLauncher::LaunchAgent, Some(vec!["--hidden"])))
        .plugin(
            tauri_plugin_global_shortcut::Builder::new()
                .with_handler(move |app, sc, ev| {
                    if ev.state() == ShortcutState::Pressed && *sc == quick {
                        new_note(app);
                    }
                })
                .build(),
        )
        .plugin(tauri_plugin_updater::Builder::new().build())
        .plugin(tauri_plugin_process::init())
        .plugin(tauri_plugin_opener::init())
        .manage(ring::Ring::default())
        .setup(move |app| {
            let h = app.handle().clone();
            tray(&h)?;
            // the user asked for it to start with Windows: on by default, once
            let flag = h.path().app_config_dir()?.join("first-run");
            if !flag.exists() {
                let _ = std::fs::create_dir_all(flag.parent().unwrap());
                let _ = std::fs::write(&flag, "1");
                let _ = h.autolaunch().enable();
                sync_tray_autostart(&h);
            }
            let _ = h.global_shortcut().register(quick); // taken by another app → the tray still has it
            if !std::env::args().any(|a| a == "--hidden") {
                show_main(&h);
            }
            widgets::restore(&h);
            Ok(())
        })
        .on_window_event(|w, e| {
            let label = w.label();
            if label == "main" {
                // closing keeps noted in the tray: reminders and widgets keep going
                match e {
                    WindowEvent::CloseRequested { api, .. } => {
                        api.prevent_close();
                        let _ = w.hide();
                    }
                    // back from the tray / another window: the page checks for an update
                    WindowEvent::Focused(true) => {
                        let _ = w.emit("main-focus", ());
                    }
                    _ => {}
                }
            } else if label.starts_with("w-") {
                widgets::track(w, e);
            }
        })
        .invoke_handler(tauri::generate_handler![
            main_show,
            main_hide,
            quit,
            open_url,
            app_version,
            host_name,
            autostart_get,
            autostart_set,
            update_check,
            update_install,
            auth::auth_listen,
            widgets::widget_list,
            widgets::widget_add,
            widgets::widget_remove,
            widgets::widget_update,
            ring::ring_show,
            ring::ring_take,
            ring::ring_dismiss,
            ring::ring_fit,
        ])
        .run(tauri::generate_context!())
        .expect("noted failed to start");
}
