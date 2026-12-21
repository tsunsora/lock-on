//! Keep window geometry local to this Windows profile, outside synced preferences.
use crate::Store;
use slint::winit_030::winit::{
    dpi::{PhysicalPosition, PhysicalSize},
    platform::windows::MonitorHandleExtWindows,
    raw_window_handle::{HasWindowHandle, RawWindowHandle},
    window::Window,
};
use std::{cell::Cell, rc::Rc};
use windows_sys::Win32::{
    Foundation::RECT,
    Graphics::Gdi::{GetMonitorInfoW, MONITOR_DEFAULTTONULL, MONITORINFO, MonitorFromRect},
    UI::WindowsAndMessaging::{GetWindowPlacement, SW_SHOWMAXIMIZED, WINDOWPLACEMENT},
};

const KEY: &str = "appWindow";

#[derive(Clone, Copy, Debug, Default, PartialEq, serde::Serialize, serde::Deserialize)]
struct Geometry {
    normal: Option<[f32; 2]>,
    // Signed desktop pixels, independent of both monitor DPI and app zoom.
    position: Option<[i32; 2]>,
    maximized: bool,
}

impl Geometry {
    fn decode(value: &str) -> Self {
        let Ok(saved) = serde_json::from_str::<Self>(value) else {
            return Self::default();
        };
        // Reject broken sizes before allocating a rendering surface.
        if let Some([w, h]) = saved.normal
            && (!(1.0..=16384.0).contains(&w) || !(1.0..=16384.0).contains(&h))
        {
            return Self::default();
        }
        saved
    }

    fn observe(
        &mut self,
        size: PhysicalSize<u32>,
        scale: f64,
        maximized: bool,
        position: Option<[i32; 2]>,
    ) {
        if size.width == 0 || size.height == 0 {
            return;
        }
        self.maximized = maximized;
        if let Some(position) = position {
            self.position = Some(position);
        }
        if !maximized {
            let logical = size.to_logical::<f32>(scale);
            self.normal = Some([logical.width, logical.height]);
        }
    }
}

pub(super) struct Placement {
    db: Store,
    initial: Geometry,
    current: Cell<Geometry>,
    scale_override: Option<f64>,
}

impl Placement {
    pub(super) fn restore(window: &slint::Window, db: &Store) -> Rc<Self> {
        let initial = Geometry::decode(&db.get(KEY, "").unwrap_or_default());
        // Give Windows the normal size first so Restore Down works on relaunch.
        if let Some([w, h]) = initial.normal {
            window.set_size(slint::LogicalSize::new(w, h));
        }
        // Set the outer origin before maximizing. If that monitor disappeared,
        // let Windows pick a new location instead of launching off screen.
        if let Some([x, y]) = initial.position.filter(|&p| title_on_screen(p)) {
            window.set_position(slint::PhysicalPosition::new(x, y));
        }
        if initial.maximized {
            window.set_maximized(true);
        }
        Rc::new(Self {
            db: db.clone(),
            initial,
            current: Cell::new(initial),
            scale_override: std::env::var("SLINT_SCALE_FACTOR")
                .ok()
                .and_then(|s| s.parse::<f64>().ok())
                .filter(|s| s.is_finite() && *s > 0.),
        })
    }

    pub(super) fn first_frame(&self, window: &Window) {
        if self.initial.normal.is_some()
            && !window.is_maximized()
            && window.is_minimized() != Some(true)
        {
            fit_to_work_area(window);
        }
        self.observe(window);
    }

    pub(super) fn observe(&self, window: &Window) {
        if window.is_minimized() == Some(true) {
            return;
        }
        // Slint's scale includes in-app zoom. Use the monitor DPI for window size.
        let scale = self.scale_override.unwrap_or_else(|| window.scale_factor());
        let mut geometry = self.current.get();
        let (maximized, position) = native_placement(window);
        geometry.observe(window.inner_size(), scale, maximized, position);
        self.current.set(geometry);
    }

    pub(super) fn save(&self) {
        let current = self.current.get();
        if current != self.initial
            && let Ok(value) = serde_json::to_string(&current)
        {
            let _ = self.db.set(KEY, &value);
        }
    }
}

fn title_on_screen([x, y]: [i32; 2]) -> bool {
    // Include a strip of the caption since the invisible resize border of a
    // snapped window may place the outer corner just outside the display.
    let title = RECT {
        left: x,
        top: y,
        right: x.saturating_add(96),
        bottom: y.saturating_add(32),
    };
    // SAFETY: title lives for the duration of this synchronous call.
    !unsafe { MonitorFromRect(&title, MONITOR_DEFAULTTONULL) }.is_null()
}

fn monitor_info(window: &Window) -> Option<MONITORINFO> {
    let monitor = window.current_monitor()?;
    let mut info = MONITORINFO {
        cbSize: size_of::<MONITORINFO>() as u32,
        ..Default::default()
    };
    // SAFETY: the monitor comes from winit and info is writable for cbSize bytes.
    (unsafe { GetMonitorInfoW(monitor.hmonitor() as _, &mut info) } != 0).then_some(info)
}

// Moved can arrive before Resized updates winit's cached maximized flag.
// Read the native state so maximizing never saves the full-screen dimensions
// as the normal size, even if the window changes screens while maximized.
fn native_placement(window: &Window) -> (bool, Option<[i32; 2]>) {
    let mut placement = WINDOWPLACEMENT {
        length: size_of::<WINDOWPLACEMENT>() as u32,
        ..Default::default()
    };
    if let Ok(handle) = window.window_handle()
        && let RawWindowHandle::Win32(win) = handle.as_raw()
        // SAFETY: the window owns this live HWND and placement is writable.
        && unsafe { GetWindowPlacement(win.hwnd.get() as _, &mut placement) } != 0
    {
        if placement.showCmd == SW_SHOWMAXIMIZED as u32 {
            // Windows reports Restore Down in workspace coordinates. Account
            // for a taskbar along the top or left of this monitor.
            let rect = placement.rcNormalPosition;
            let position = monitor_info(window).map(|info| {
                [
                    rect.left + (info.rcWork.left - info.rcMonitor.left),
                    rect.top + (info.rcWork.top - info.rcMonitor.top),
                ]
            });
            return (true, position);
        }
    } else if window.is_maximized() {
        return (true, None);
    }
    (false, window.outer_position().ok().map(|p| [p.x, p.y]))
}

// The launch monitor may be smaller than the one used last time. Wait until
// Windows has chosen a monitor so we can account for its taskbar and frame.
fn fit_to_work_area(window: &Window) {
    let Some(info) = monitor_info(window) else {
        return;
    };
    let area = info.rcWork;
    let outer = window.outer_size();
    let inner = window.inner_size();
    let width = (area.right - area.left) as u32;
    let height = (area.bottom - area.top) as u32;
    if outer.width > width || outer.height > height {
        let _ = window.request_inner_size(PhysicalSize::new(
            inner
                .width
                .saturating_sub(outer.width.saturating_sub(width))
                .max(1),
            inner
                .height
                .saturating_sub(outer.height.saturating_sub(height))
                .max(1),
        ));
    }
    if let Ok(pos) = window.outer_position() {
        let adjusted = PhysicalPosition::new(
            pos.x.min(area.right - outer.width as i32).max(area.left),
            pos.y.min(area.bottom - outer.height as i32).max(area.top),
        );
        if pos != adjusted {
            window.set_outer_position(adjusted);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn maximize_and_minimize_keep_the_last_normal_size() {
        let mut g = Geometry::default();
        g.observe(PhysicalSize::new(1727, 951), 1.25, false, Some([-1800, 54]));
        let normal = g.normal;
        assert_eq!(normal, Some([1381.6, 760.8]));
        g.observe(PhysicalSize::new(1920, 1008), 1.25, true, None);
        g.observe(PhysicalSize::new(0, 0), 1.25, false, Some([-32000, -32000]));
        let reloaded = Geometry::decode(&serde_json::to_string(&g).unwrap());
        assert!(reloaded.maximized);
        assert_eq!(reloaded.normal, normal);
        assert_eq!(reloaded.position, Some([-1800, 54]));
        g.observe(PhysicalSize::new(1800, 1200), 1.5, false, Some([42, -1040]));
        assert_eq!(g.normal, Some([1200., 800.]));
        assert_eq!(g.position, Some([42, -1040]));
        assert!(!g.maximized);
    }

    #[test]
    fn legacy_sizes_survive_and_position_only_changes_are_saved() {
        let mut g = Geometry::decode(r#"{"normal":[1280,720],"maximized":true}"#);
        assert_eq!(g.normal, Some([1280., 720.]));
        assert!(g.maximized);
        assert_eq!(g.position, None);
        for position in [[80, 42], [-1420, 60]] {
            g.observe(PhysicalSize::new(1600, 900), 1.25, false, Some(position));
            let saved = Geometry::decode(&serde_json::to_string(&g).unwrap());
            assert_eq!(saved.position, Some(position));
            assert_eq!(saved.normal, Some([1280., 720.]));
        }
    }

    #[test]
    fn missing_or_invalid_geometry_uses_the_default_window() {
        for saved in [
            "",
            "invalid",
            r#"{"normal":[0,780],"maximized":true}"#,
            r#"{"normal":[1320,-1],"maximized":false}"#,
            r#"{"normal":[1000000,1000000],"maximized":false}"#,
        ] {
            assert_eq!(Geometry::decode(saved), Geometry::default());
        }
    }
}
