//! Use the same surface and ink for the Windows caption as the Kotlin title bar.
//! Keep the system frame so Snap, keyboard commands and resize handles stay native.

// A busy renderer may deliver the first test timer callback several frames late.
// Timestamp the same signal that starts the launch hold and dissolve.
pub(super) static FIRST_PAINT: std::sync::OnceLock<std::time::Instant> = std::sync::OnceLock::new();
fn launch_painted(a: &super::App) {
    FIRST_PAINT.get_or_init(std::time::Instant::now);
    a.set_launch_painted(true);
}

// The caption can be forced light or dark by the user's app preference. In that
// case winit stops sending theme events. Read the app preference directly on
// the existing housekeeping tick, and only rebuild a palette if its seed changes.
pub(super) fn poll(state: &mut super::State, app: &super::App) -> super::Result<()> {
    use super::{catalog, panels, theme};
    if app.get_motion() == 0 {
        let reduce = panels::system_reduces_motion();
        if app.get_reduce_motion() != reduce {
            app.set_reduce_motion(reduce);
        }
    }
    let c = &mut state.display;
    let mut changed = false;
    #[cfg(windows)]
    if c.theme == "SYSTEM"
        && let Ok(light) = windows_registry::CURRENT_USER
            .open(r"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize")
            .and_then(|key| key.get_u32("AppsUseLightTheme"))
        && c.system_light != (light != 0)
    {
        c.system_light = light != 0;
        changed = true;
    }
    if app.get_system_colors() {
        let accent = catalog::system_accent();
        if (accent.is_some() && accent != c.colors.seed())
            || app.get_usable_accent() != accent.is_some()
        {
            // Ignore an incomplete edit in the color field. Reuse the committed theme.
            let v = catalog::prefs(&state.db)?;
            c.colors = theme::Colors::from_preferences(&v, || accent);
            changed = true;
        }
    }
    if changed {
        c.colors.apply(
            app,
            c.theme == "LIGHT" || c.theme == "SYSTEM" && c.system_light,
            c.black,
        );
        state.settings(app)?;
    }
    Ok(())
}

#[cfg(windows)]
mod placement;

// Hide only the native caption icon. Clearing the icon itself lets Windows
// substitute the taskbar icon or its default application icon.
#[cfg(windows)]
fn hide_caption_icon(window: &slint::winit_030::winit::window::Window) {
    use slint::winit_030::winit::raw_window_handle::{HasWindowHandle, RawWindowHandle};
    use windows_sys::Win32::UI::Controls::{
        SetWindowThemeAttribute, WTA_NONCLIENT, WTA_OPTIONS, WTNCA_NODRAWICON, WTNCA_NOSYSMENU,
    };

    let Ok(handle) = window.window_handle() else {
        return;
    };
    let RawWindowHandle::Win32(win) = handle.as_raw() else {
        return;
    };
    // Also release the icon's menu hit target so the title moves left.
    // The native WS_SYSMENU and Alt+Space shortcut remain available.
    let flags = WTNCA_NODRAWICON | WTNCA_NOSYSMENU;
    let options = WTA_OPTIONS {
        dwFlags: flags,
        dwMask: flags,
    };
    // SAFETY: winit owns this live HWND on the UI thread. The options
    // structure remains valid for the duration of the synchronous call.
    unsafe {
        SetWindowThemeAttribute(
            win.hwnd.get() as _,
            WTA_NONCLIENT,
            std::ptr::from_ref(&options).cast(),
            size_of::<WTA_OPTIONS>() as u32,
        );
    }
}

#[cfg(windows)]
pub(super) fn bind(
    app: &super::App,
    trace_frames: bool,
    db: Option<&super::Store>,
) -> impl FnOnce() + use<> {
    use super::Palette;
    use slint::ComponentHandle;
    use slint::winit_030::{
        EventResult, WinitWindowAccessor,
        winit::{
            event::{ElementState, WindowEvent},
            keyboard::{Key, ModifiersState, NamedKey},
            platform::{
                modifier_supplement::KeyEventExtModifierSupplement,
                windows::{Color, IconExtWindows, WindowExtWindows},
            },
            window::{Icon, Theme},
        },
    };

    let placement = db.map(|db| placement::Placement::restore(app.window(), db));
    let pending = placement.clone();
    app.set_sync_card_redraw(true);
    // The Skia CPU surface accepts a rendering notifier but has no graphics
    // API to pass to it. Sample once after winit finishes each redraw instead.
    let app_weak = app.as_weak();
    let mut previous = None;
    let mut modifiers = ModifiersState::empty();
    // The HWND doesn't necessarily exist at App::new(). Apply on the first
    // paint and when preferences change, without disturbing the frame notifier.
    app.window().on_winit_window_event(move |window, event| {
        if let Some(placement) = &pending {
            match event {
                WindowEvent::RedrawRequested if previous.is_none() => {
                    window.with_winit_window(|w| placement.first_frame(w));
                }
                WindowEvent::Moved(_) | WindowEvent::Resized(_) | WindowEvent::CloseRequested => {
                    window.with_winit_window(|w| placement.observe(w));
                }
                _ => (),
            }
        }
        // A deliberate action finishes the reveal without consuming the input.
        // The key used to start the app can still be down when it gets focus.
        let deliberate = match event {
            WindowEvent::MouseInput {
                state: ElementState::Pressed,
                ..
            }
            | WindowEvent::MouseWheel { .. } => true,
            WindowEvent::KeyboardInput {
                event,
                is_synthetic: false,
                ..
            } => event.state == ElementState::Pressed && !event.repeat,
            _ => false,
        };
        if deliberate
            && let Some(a) = app_weak.upgrade()
            && a.get_show_launch()
        {
            a.set_show_launch(false);
        }
        // Like Compose's preview key handler, shortcuts work while a text field
        // owns focus. Do not intercept editing keys, AltGr or system shortcuts.
        match event {
            WindowEvent::ScaleFactorChanged { scale_factor, .. }
                if std::env::var_os("SLINT_SCALE_FACTOR").is_none() =>
            {
                // Slint first handles the monitor DPI. Apply the user's zoom on top.
                let dpi = *scale_factor as f32;
                let _ = app_weak.upgrade_in_event_loop(move |a| a.invoke_monitor_scale(dpi));
            }
            WindowEvent::ModifiersChanged(m) => modifiers = m.state(),
            WindowEvent::Focused(false) => modifiers = ModifiersState::empty(),
            WindowEvent::KeyboardInput {
                event,
                is_synthetic: false,
                ..
            } if event.state == ElementState::Pressed
                && !modifiers.alt_key()
                && !modifiers.super_key()
                && let Some(app) = app_weak.upgrade() =>
            {
                if app.get_card_closing() {
                    return EventResult::PreventDefault;
                }
                let key = event.key_without_modifiers();
                let ctrl =
                    modifiers.control_key() && app.get_dialog() == 0 && app.get_card_menu() != 5;
                match key.as_ref() {
                    Key::Named(NamedKey::Escape) => {
                        if !event.repeat {
                            app.invoke_dismiss();
                        }
                    }
                    Key::Character("f") if ctrl => app.invoke_focus_search(),
                    Key::Character("w") if ctrl && app.get_screen() == 2 => {
                        if !event.repeat {
                            app.invoke_act("closeTab".into(), 0);
                        }
                    }
                    Key::Named(NamedKey::Tab) if ctrl => {
                        app.invoke_act("cycle".into(), if modifiers.shift_key() { -1 } else { 1 })
                    }
                    _ => return EventResult::Propagate,
                }
                return EventResult::PreventDefault;
            }
            _ => (),
        }
        if matches!(event, WindowEvent::RedrawRequested)
            && let Some(app) = app_weak.upgrade()
        {
            // Winit establishes the monitor scale when it creates the window.
            // App::new() can still report 1.0. Keep the actual base DPI so a
            // theme change cannot reset the layout to the pre-show scale.
            if previous.is_none() {
                let dpi = if std::env::var_os("SLINT_SCALE_FACTOR").is_some() {
                    app.window().scale_factor()
                } else {
                    window
                        .with_winit_window(|w| w.scale_factor() as f32)
                        .unwrap_or_else(|| app.window().scale_factor())
                };
                app.invoke_monitor_scale(dpi);
            }
            // Consume the latest pointer position once per actual draw. Winit
            // clears the pending redraw during draw(), so queue the next one
            // only after this frame and only while the spring is still active.
            if app.get_moving_card() {
                app.invoke_draw_card();
                if app.get_moving_card() {
                    let _ = app_weak.upgrade_in_event_loop(|a| {
                        if a.get_moving_card() {
                            a.window().request_redraw();
                        }
                    });
                }
            }
            let show_results = app.get_defer_results();
            // Arm the dissolve only after the first real frame, including on
            // slow GPU initialization. No timer runs while the window is hidden.
            let launch = previous.is_none() && app.get_show_launch();
            if trace_frames || show_results || launch {
                // Yield to the actual deck paint, even on the CPU renderer.
                // A timer can fire before a slow first redraw has begun.
                let painted_screen = app.get_screen();
                let _ = app_weak.upgrade_in_event_loop(move |a| {
                    // An earlier redraw can complete after navigation. Do not
                    // count it as the destination's first frame.
                    if trace_frames && a.get_screen() == painted_screen {
                        a.invoke_frame_presented();
                    }
                    if launch {
                        launch_painted(&a);
                    }
                    if show_results {
                        a.set_defer_results(false);
                    }
                });
            }
            let palette = app.global::<Palette>();
            let colors = (
                palette.get_surface(),
                palette.get_ink(),
                palette.get_light(),
            );
            if previous != Some(colors) {
                window.with_winit_window(|native| {
                    // Slint sets the small window icon. Load the large taskbar
                    // icon directly from the multi-resolution EXE resource.
                    if previous.is_none()
                        && let Ok(icon) = Icon::from_resource(1, Some((256, 256).into()))
                    {
                        native.set_taskbar_icon(Some(icon));
                    }
                    let (surface, ink, light) = colors;
                    let rgb = |c: slint::Color| Color::from_rgb(c.red(), c.green(), c.blue());
                    // Older Windows versions still honor the light/dark preference
                    // even where the specific Windows 11 colors aren't supported.
                    native.set_theme(Some(if light { Theme::Light } else { Theme::Dark }));
                    hide_caption_icon(native);
                    native.set_title_background_color(Some(rgb(surface)));
                    // Match TitleBar's 78% text on the opaque caption.
                    native.set_title_text_color(rgb(ink.mix(&surface, 0.78)));
                    native.set_border_color(Some(rgb(ink.mix(&surface, 0.1))));
                    previous = Some(colors);
                });
            }
        }
        EventResult::Propagate
    });
    move || {
        if let Some(placement) = placement {
            placement.save();
        }
    }
}

#[cfg(not(windows))]
pub(super) fn bind(
    app: &super::App,
    trace_frames: bool,
    _db: Option<&super::Store>,
) -> impl FnOnce() + use<> {
    use slint::ComponentHandle;
    let weak = app.as_weak();
    slint::Timer::single_shot(std::time::Duration::ZERO, move || {
        if let Some(a) = weak.upgrade() {
            launch_painted(&a);
        }
    });
    if trace_frames {
        let weak = app.as_weak();
        let _ = app.window().set_rendering_notifier(move |event, _| {
            if matches!(event, slint::RenderingState::AfterRendering)
                && let Some(a) = weak.upgrade()
            {
                a.invoke_frame_presented();
            }
        });
    }
    || {}
}

#[cfg(all(test, windows))]
#[test]
fn executable_embeds_windows_icon() {
    use slint::winit_030::winit::{platform::windows::IconExtWindows, window::Icon};

    for size in [16, 32, 256] {
        Icon::from_resource(1, Some((size, size).into())).expect("missing Lock On icon");
    }
}
