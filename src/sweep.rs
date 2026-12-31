//! Desktop comparison only. One position outstanding until the renderer completes its draw.
use super::*;
use std::time::Instant;

// Settings and Sync share the same sidebar. Aim for the center of each row.
pub(super) fn sidebar_row(index: usize) -> f32 {
    92. + index as f32 * 44.
}

#[derive(Default)]
struct Sweep {
    start: Option<Instant>,
    frames: Vec<(u128, i32, i32, usize)>,
}

fn advance(a: &App, n: usize) {
    let pixels = 20 * n.min(240 - n);
    a.set_scroll_y(-(pixels as f32));
}

pub(super) fn install(a: &App, state: Rc<RefCell<State>>, tick: &Timer, dir: PathBuf) {
    let marker = dir.join("route");
    let sweep = Rc::new(RefCell::new(Sweep::default()));
    let shared = sweep.clone();
    let weak = a.as_weak();
    a.on_frame_presented(move || {
        let mut s = shared.borrow_mut();
        let Some(t) = s.start else { return };
        let a = weak.unwrap();
        let n = s.frames.len() + 1;
        let y = -a.get_scroll_y() as i32;
        if y != (20 * n.min(240 - n)) as i32 {
            return;
        }
        let row = a.get_top_row();
        assert_eq!(row, (y as f32 / a.get_pitch()).floor() as i32);
        let missing = a
            .get_cards()
            .iter()
            .filter(|v| {
                !v.filled
                    && !v.id.is_empty()
                    && v.row >= row
                    && v.row as f32 * a.get_pitch() < y as f32 + a.get_card_viewport()
            })
            .count();
        s.frames.push((t.elapsed().as_micros(), y, row, missing));
        if n == 240 {
            s.start = None;
        } else {
            weak.upgrade_in_event_loop(move |a| advance(&a, n + 1))
                .unwrap();
        }
    });
    let weak = a.as_weak();
    let mut stage = 0;
    let mut since = Instant::now();
    tick.start(
        slint::TimerMode::Repeated,
        Duration::from_millis(10),
        move || {
            let a = weak.unwrap();
            let signal = |value: &str| fs::write(&marker, value).unwrap();
            let received = |value: &str| fs::read_to_string(&marker).unwrap_or_default() == value;
            let pass = if stage < 6 { "cold" } else { "warm" };
            match stage {
                0 => signal("ready"),
                1 if received("start") => {
                    state.borrow_mut().navigate(&a, 1);
                    since = Instant::now();
                }
                2 | 6
                    if since.elapsed()
                        >= Duration::from_millis(if stage == 2 { 1600 } else { 400 })
                        && !a.get_loading() =>
                {
                    assert_eq!(a.get_matches(), 1300);
                    assert!(a.get_cards().iter().all(|v| v.id.is_empty() || v.filled));
                    assert_eq!(a.get_scroll_y(), 0.);
                    signal(pass);
                }
                3 | 7 if received(&format!("go-{pass}")) => {
                    let mut s = sweep.borrow_mut();
                    s.frames = Vec::with_capacity(240);
                    s.start = Some(Instant::now());
                    advance(&a, 1);
                }
                4 | 8 if sweep.borrow().frames.len() == 240 && !a.get_loading() => {
                    use std::fmt::Write;
                    let mut text = "Step,ElapsedUs,Position,Row,MissingVisible\n".to_string();
                    for (i, (us, y, row, m)) in sweep.borrow().frames.iter().enumerate() {
                        writeln!(text, "{},{us},{y},{row},{m}", i + 1).unwrap();
                    }
                    fs::write(dir.join(format!("{pass}.csv")), text).unwrap();
                    signal(&format!("end-{pass}"));
                }
                5 | 9 if received(&format!("next-{pass}")) => {
                    since = Instant::now();
                }
                10 => signal("done"),
                _ => return,
            }
            stage += 1;
        },
    );
}

// Drive the same hit regions as the mouse, including the spaces between numbers.
fn check_filter_controls(a: &App, capture: impl Fn(&str)) {
    use slint::platform::{PointerEventButton, WindowEvent};
    let pane = a.get_card_width();
    let stacked = a.get_stacked_stats();
    let left = 24. + 12.;
    let inner = pane - 24.;
    let top = a.get_filters_top() + 12.;
    let y = top + 16.;
    let row = if stacked { inner } else { (inner - 20.) / 2. };
    let slots = || a.get_card_strips().row_data(0).unwrap().cells;
    let x = |i: usize| left + 46. + (i as f32 + 0.5) * (row - 44.) / slots().row_count() as f32;
    let chosen = || {
        slots()
            .iter()
            .enumerate()
            .filter(|(_, cell)| !cell.action.is_empty())
            .map(|(i, _)| i)
            .collect::<Vec<_>>()
    };
    let window = a.window();
    if slots().row_count() >= 8 {
        let button = PointerEventButton::Left;
        let position = slint::LogicalPosition::new(x(4), y);
        pointer(a, x(4), y, false);
        window.dispatch_event(WindowEvent::PointerPressed { position, button });
        pointer(a, x(7), y, false);
        assert_eq!(chosen(), [4, 5, 6, 7], "drag picked adjacent levels");
        capture("filters-range");
        pointer(a, x(4), y, false);
        window.dispatch_event(WindowEvent::PointerReleased { position, button });
        assert_eq!(chosen(), [4], "returning to the first level should keep it");
        pointer(a, x(4), y, true);
        assert!(chosen().is_empty());
        let last = slots().row_count() - 1;
        pointer(a, x(0), y, true);
        pointer(a, x(last), y, true);
        assert_eq!(chosen(), [0, last]);
        pointer(a, x(0), y, true);
        pointer(a, x(last), y, true);
    }
    let value_y = a.get_filters_top() + a.get_filters_height() - 32.;
    let choice_step = a.get_choice_step();
    for (index, name) in [(3, "filters-sets"), (4, "filters-rarities")] {
        let menu_x = left + 44. + if index == 3 { 0. } else { choice_step };
        pointer(a, menu_x, value_y, true);
        assert_eq!(a.get_card_menu(), index);
        capture(name);
        a.invoke_dismiss();
        let action = if index == 3 {
            "card-set"
        } else {
            "card-rarity"
        };
        a.invoke_act(action.into(), 0);
        assert!(a.get_filtered());
    }
    capture("filters-choices");
    let query = a.get_query();
    pointer(a, left + inner - 32., value_y, true);
    assert!(!a.get_filtered() && !a.get_only() && a.get_query() == query);
    assert!(a.get_card_set_caption().is_empty() && a.get_card_rarity_caption().is_empty());
    a.invoke_act("deck-colors".into(), 0);
}

// Exercise the live tab targets, including a replacement at the same index.
// Capture just the controls so encoding a frame doesn't consume the next cue.
pub(super) fn tab_review(app: &App, timer: &Timer, dir: PathBuf) {
    use slint::platform::{PointerEventButton, WindowEvent};
    let weak = app.as_weak();
    let mut step = 0;
    let mut since = Instant::now();
    let mut drawer_cards = None;
    timer.start(slint::TimerMode::Repeated, Duration::from_millis(24), move || {
        let a = weak.unwrap();
        let window = a.window();
        let scale = window.scale_factor();
        let width = window.size().to_logical(scale).width;
        let left = if a.get_sync_shown() {424.} else {337.};
        let x = |i: usize| left + a.get_tab_offset() + a.get_tab_width() * i as f32;
        let open = |i: usize| a.invoke_open_deck(format!("prototype-{i}").into());
        let active = |i: usize| {
            assert_eq!(a.get_editing_id(),format!("prototype-{i}"), "step {step}");
            let tab = a.get_open_tabs().row_data(a.get_active_tab() as usize).unwrap();
            assert_eq!(tab.action, a.get_editing_id());
        };
        let capture = |name: &str| {
            let frame = window.take_snapshot().unwrap();
            let h = (if matches!(name, "filters-sets" | "filters-rarities") { 680. }
                else if name.starts_with("filters-") { 530. } else { 94. } * scale) as u32;
            let h = h.min(frame.height());
            image::save_buffer(dir.join(format!("tabs-{name}.png")),
                &frame.as_bytes()[..(frame.width()*h*4) as usize],frame.width(),h,image::ColorType::Rgba8).unwrap();
        };
        let filters = || pointer(&a, a.get_filter_pos()+24., a.get_search_top()+20., true);
        let delay = if matches!(step, 1 | 3 | 6 | 8 | 10 | 17 | 20 | 24 | 27) {40} else {300};
        if since.elapsed() < Duration::from_millis(delay) { return; }
        match step {
            0 => {a.set_reduce_motion(false); open(0);}
            1 => capture("opening"),
            2 => {
                active(0);
                a.set_query("Gundam".into());
                a.invoke_refresh();
                open(1);
                assert!(a.get_tab_swap()>0.);
            }
            3 => capture("second"),
            4 => {open(2);}
            5 => {
                capture("three");
                pointer(&a,x(1)+28.,28.,true);
                active(1);
                assert!(a.get_tab_swap()>0.);
            }
            6 => capture("switch"),
            7 => {
                capture("selected");
                pointer(&a,x(2)-20.,28.,true);
                active(2);
                assert_eq!(a.get_active_tab(),1);
                assert!(a.get_tab_exit()>0. && a.get_tab_swap()>0.);
            }
            8 => capture("closing"),
            9 => {
                capture("closed");
                let position=slint::LogicalPosition::new(x(0)+28.,28.);
                let button=PointerEventButton::Middle;
                window.dispatch_event(WindowEvent::PointerMoved{position});
                window.dispatch_event(WindowEvent::PointerPressed{position,button});
                window.dispatch_event(WindowEvent::PointerReleased{position,button});
                active(2);
                assert_eq!(a.get_active_tab(),0);
                assert!(a.get_tab_exit()>0.);
                assert_eq!(a.get_tab_swap(),0.);
            }
            10 => capture("inactive-close"),
            11 => {
                a.invoke_act("closeTab".into(),0);
                assert_eq!(a.get_screen(),0);
                assert_eq!(a.get_open_tabs().row_count(),0);
            }
            12 => {
                capture("empty");
                for i in 0..6 {open(i);}
            }
            13 => {
                active(5);
                assert!(x(6)<=width-11.);
                capture("last");
                open(0);
                a.set_query("Gundam".into());
                a.invoke_refresh();
                for i in [2,1,4,3,5,0] {open(i);}
                active(0);
                assert_eq!(a.get_query(),"Gundam");
            }
            14 => {
                assert!(x(0)>=left-1.);
                assert_eq!(a.get_tab_swap(),0.);
                capture("first");
                a.set_editor_section(1);
                pointer(&a,x(0)+28.,28.,true);
                assert_eq!(a.get_editor_section(),1);
                a.set_reduce_motion(true);
            }
            15 => {
                a.invoke_act("cycle".into(),1);
                active(1);
                a.invoke_act("closeTab".into(),0);
                active(2);
                assert_eq!((a.get_tab_exit(),a.get_tab_swap()),(0.,0.));
                capture("reduced");
                a.invoke_act("cycle".into(),-1);
                active(0);
                assert_eq!(a.get_query(),"Gundam");
                a.set_reduce_motion(false);
                if !a.get_only() {a.invoke_act("deck-colors".into(),0);}
            }
            16 => {
                assert!(a.get_only() && !a.get_filtered() && !a.get_show_filters());
                capture("filters-default");
                drawer_cards = Some(a.get_cards());
                filters();
            }
            17 => capture("filters-opening"),
            18 => {
                assert!(a.get_show_filters() && !a.get_filtered());
                assert_eq!(a.get_drawer_progress(), 1.);
                assert_eq!(drawer_cards.as_ref(), Some(&a.get_cards()), "drawer rebuilt the grid");
                capture("filters-open");
                a.invoke_act("types".into(),1);
            }
            19 => {
                assert!(a.get_filtered());
                capture("filters-active");
                filters();
            }
            20 => capture("filters-closing"),
            21 => {
                assert!(!a.get_show_filters() && a.get_filtered());
                assert_eq!(a.get_drawer_progress(), 0.);
                capture("filters-closed");
                a.set_reduce_motion(true);
                a.invoke_act("types".into(),1);
                filters();
            }
            22 => {
                assert!(a.get_only() && !a.get_filtered() && a.get_show_filters());
                capture("filters-reduced");
                check_filter_controls(&a, &capture);
                assert_eq!(a.get_drawer_progress(), 1.);
                a.invoke_dismiss();
                assert_eq!(a.get_drawer_progress(), 0.);
                a.set_reduce_motion(false);
                a.set_editor_width(width - 546.);
                a.set_card_list(true);
                a.set_query("".into());
                a.invoke_refresh();
            }
            23 => {
                drawer_cards = Some(a.get_cards());
                filters();
            }
            24 => {
                let before = a.get_drawer_progress();
                a.invoke_dismiss();
                assert!((a.get_drawer_progress() - before).abs() < 0.001, "drawer jumped on reversal");
            }
            25 => {
                assert_eq!(a.get_drawer_progress(), 0.);
                filters();
            }
            26 => {
                assert_eq!(a.get_drawer_progress(), 1.);
                assert_eq!(drawer_cards.as_ref(), Some(&a.get_cards()), "drawer rebuilt the list");
                capture("filters-stacked");
                a.invoke_turn(a.get_pages());
                drawer_cards = Some(a.get_cards());
                filters();
            }
            27 => capture("filters-end"),
            28 => {
                assert_eq!(a.get_drawer_progress(), 0.);
                assert_eq!(drawer_cards.as_ref(), Some(&a.get_cards()));
                let bottom = (a.get_matches() as f32 * a.get_pitch() + 52. - a.get_card_viewport()).max(0.);
                assert!((a.get_scroll_y() + bottom).abs() < 1., "end of list shifted");
                filters();
                open(3);
                assert_eq!(a.get_drawer_progress(), 0.);
                open(0);
                assert_eq!(a.get_drawer_progress(), 1.);
                fs::write(dir.join("tab-checks.txt"),"Open, select, close, middle-click, last tab, reveal, rapid switches, per-deck search, reselection, cycling, drawer reversal, tab restoration, grid and list reuse, end scroll, additional filters, range dragging, menus, clearing and Reduced Motion passed.").unwrap();
                slint::quit_event_loop().unwrap();
            }
            _ => unreachable!()
        }
        step+=1;
        since=Instant::now();
    });
}

// Sample the first narrow frame, before a pixel-width animation could settle.
pub(super) fn resize_review(app: &App, timer: &Timer, dir: PathBuf) {
    use slint::platform::{PointerEventButton, WindowEvent};
    let weak = app.as_weak();
    let mut step = 0;
    let mut changed = Instant::now();
    timer.start(
        slint::TimerMode::Repeated,
        Duration::from_millis(100),
        move || {
            let a = weak.unwrap();
            let window = a.window();
            // Encoding a high-DPI capture can outlast the timer. Let the previous
            // count change settle before dragging, then sample the drag immediately.
            if step > 0
                && (changed.elapsed() < Duration::from_millis(300)
                    || window.has_active_animations())
            {
                assert!(
                    changed.elapsed() < Duration::from_secs(8),
                    "Gauge did not settle"
                );
                return;
            }
            let scale = window.scale_factor();
            let width = window.size().to_logical(scale).width;
            let cap = a.get_cap();
            let cases = [
                ("full", cap),
                ("half", cap / 2),
                ("over", cap + 1),
                ("empty", 0),
            ];
            let wide = slint::LogicalPosition::new(524., 350.);
            if step == 0 {
                a.invoke_open_deck("prototype-0".into());
                a.set_deck_grid(true);
                a.set_editor_width(width - 546.);
                a.set_reduce_motion(false);
            } else {
                if step == 1 {
                    pointer(&a, wide.x, wide.y, false);
                    window.dispatch_event(WindowEvent::PointerPressed {
                        position: wide,
                        button: PointerEventButton::Left,
                    });
                }
                pointer(&a, width - 408., wide.y, false);
                assert!(
                    (a.get_editor_width() - 386.).abs() < 1.,
                    "Drag to minimum deck width"
                );
                let pixels = window.take_snapshot().unwrap();
                let (name, count) = cases[step - 1];
                image::save_buffer(
                    dir.join(format!("gauge-{name}.png")),
                    pixels.as_bytes(),
                    pixels.width(),
                    pixels.height(),
                    image::ColorType::Rgba8,
                )
                .unwrap();
                let sample = |right: f32, y: f32| {
                    let x = ((width - right) * scale) as usize;
                    pixels.as_slice()[(y * scale) as usize * pixels.width() as usize + x]
                };
                assert_eq!(
                    sample(107., 127.),
                    sample(107., 116.),
                    "Gauge crossed into the Export gap"
                );
                assert_eq!(
                    sample(274., 127.) == sample(125., 127.),
                    count == 0 || count >= cap,
                    "Gauge proportion"
                );
                pointer(&a, wide.x, wide.y, false);
                assert!(
                    (a.get_editor_width() - (width - 546.)).abs() < 1.,
                    "Drag to maximum deck width"
                );
            }
            if step == cases.len() {
                window.dispatch_event(WindowEvent::PointerReleased {
                    position: wide,
                    button: PointerEventButton::Left,
                });
                slint::quit_event_loop().unwrap();
            } else {
                a.set_main_count(cases[step].1);
                changed = Instant::now();
                step += 1;
            }
        },
    );
}

// Exercise startup with the same first-paint signal used in a normal window.
pub(super) fn launch_review(app: &App, timer: &Timer, dir: PathBuf, app_start: Instant) {
    let weak = app.as_weak();
    let started = Instant::now();
    let mut captured_start = false;
    let mut middle = false;
    timer.start(
        slint::TimerMode::Repeated,
        Duration::from_millis(16),
        move || {
            let a = weak.unwrap();
            let capture = |name: &str| {
                let frame = a.window().take_snapshot().unwrap();
                image::save_buffer(
                    dir.join(format!("launch-{name}.png")),
                    frame.as_bytes(),
                    frame.width(),
                    frame.height(),
                    image::ColorType::Rgba8,
                )
                .unwrap();
            };
            assert!(
                started.elapsed() < Duration::from_secs(8),
                "Launch failed to settle"
            );
            if a.get_reduce_motion() {
                assert!(!a.get_show_launch());
                capture("reduced");
            } else {
                if !a.get_launch_painted() {
                    return;
                }
                let elapsed = window::FIRST_PAINT
                    .get()
                    .expect("Missing launch timestamp")
                    .elapsed();
                if a.get_show_launch() {
                    if !captured_start {
                        capture("start");
                        captured_start = true;
                    } else if !middle && elapsed >= Duration::from_millis(410) {
                        capture("reveal");
                        middle = true;
                    }
                    return;
                }
                eprintln!(
                    "Launch settled in {:?}, including {:?} since first paint",
                    app_start.elapsed(),
                    elapsed
                );
                assert!(middle, "Launch ended before a transition frame");
                assert!(
                    elapsed >= Duration::from_millis(620),
                    "Desktop launch skipped the hold or cut the fade short"
                );
                capture("end");
            }
            slint::quit_event_loop().unwrap();
        },
    );
}

// Exercise the actual event-loop timer, including identical notifications.
pub(super) fn toast_review(app: &App, timer: &Timer, dir: PathBuf) {
    let weak = app.as_weak();
    let mut step = 0;
    timer.start(slint::TimerMode::Repeated, Duration::from_millis(450), move || {
        let a = weak.unwrap();
        let size = a.window().size().to_logical(a.window().scale_factor());
        let saved = || a.invoke_show_toast("Saved".into(), ToastKind::Success);
        let click = |offset| pointer(&a,size.width/2.+offset,size.height-52.,true);
        let capture = |name: &str| {
            let pixels = a.window().take_snapshot().unwrap();
            image::save_buffer(dir.join(format!("toast-{name}.png")), pixels.as_bytes(), pixels.width(),pixels.height(), image::ColorType::Rgba8).unwrap();
        };
        let gone = || {
            assert!(!a.get_toast_active() && a.get_toast_opacity() == 0., "Toast stuck at {step}");
        };
        match step {
            0 => saved(),
            1 => { assert!(a.get_toast_active()); capture("saved"); }
            6 => { gone(); capture("clear"); saved(); }
            9 => saved(),
            12 => { assert!(a.get_toast_active(), "Identical save did not renew the timeout"); }
            15 => {
                gone();
                a.invoke_act("new-folder".into(),0);
                a.set_first("Toast review".into());
                a.invoke_act("folder".into(),0);
            }
            22 => {
                assert!(a.get_undoable());
                capture("undo");
                click(56.);
                assert_eq!(a.get_toast_text(),"Restored");
                assert!(!a.get_undoable());
            }
            23 => {
                capture("restored");
                click(64.);
                assert!(!a.get_toast_active(),"Dismiss button");
            }
            24 => {
                gone();
                a.set_reduce_motion(true);
                a.invoke_show_toast("Could not save this deck. Check that the destination folder is available and try again.".into(),ToastKind::Error);
            }
            32 => { assert!(!a.get_error().is_empty()); capture("error"); }
            39 => {
                gone();
                capture("end");
                slint::quit_event_loop().unwrap();
            }
            _ => {}
        }
        step+=1;
    });
}

// Drive real hit testing, including the path from the editor dialog to the
// enlarged artwork. This check is opt-in and uses the isolated review profile.
pub(super) fn motion_review(app: &App, timer: &Timer, dir: PathBuf) {
    let weak = app.as_weak();
    let mut step = 0;
    let mut moving = false;
    let mut interrupted = 0.;
    let mut jump_started = Instant::now();
    let mut faces: Vec<Vec<[u8; 3]>> = Vec::new();
    let mut card = Tile::default();
    use slint::platform::{Key, PointerEventButton, WindowEvent};
    let mut waits = 0;
    timer.start(slint::TimerMode::Repeated, Duration::from_millis(105), move || {
        let a = weak.unwrap();
        let size = a.window().size().to_logical(a.window().scale_factor());
        let (x, y) = (size.width / 2., size.height / 2.);
        let point = |x,y,click| pointer(&a,x,y,click);
        let capture = |name: &str| {
            let pixels = a.window().take_snapshot().unwrap();
            image::save_buffer(dir.join(format!("motion-{name}.png")), pixels.as_bytes(), pixels.width(),pixels.height(), image::ColorType::Rgba8).unwrap();
        };
        let jump = || point(24. + a.get_card_width() - 18., a.get_search_top() + 64., true);
        let viewport = a.get_card_viewport();
        let thumb = slint::LogicalPosition::new(24. + a.get_card_width() - 7., size.height - viewport + 29.);
        let button = PointerEventButton::Left;
        // Sample inside the first catalog tile, clear of its rounded edge.
        let face = || {
            let scale = a.window().scale_factor();
            let pixels = a.window().take_snapshot().unwrap();
            let (x, y) = (44. * scale, (size.height - viewport + 40.) * scale);
            let mut sample = Vec::new();
            for row in y as usize..(y + 80. * scale) as usize {
                for col in x as usize..(x + 60. * scale) as usize {
                    let p = pixels.as_slice()[row * pixels.width() as usize + col];
                    sample.push([p.r, p.g, p.b]);
                }
            }
            sample
        };
        let window = || -> Vec<[u8; 3]> {
            let pixels = a.window().take_snapshot().unwrap();
            pixels.as_slice().iter().map(|p| [p.r, p.g, p.b]).collect()
        };
        // A cached layer can round a channel differently from a direct draw.
        let same = |a: &[[u8; 3]], b: &[[u8; 3]]| {
            a.iter().flatten().zip(b.iter().flatten()).all(|(a, b)| a.abs_diff(*b) <= 2)
        };
        if step == 18 && a.get_moving_card() {
            waits += 1;
            assert!(waits < 24, "Return spring did not settle");
            return;
        }
        match step {
            0 => {a.set_reduce_motion(false); a.invoke_open_deck("prototype-0".into());}
            1 => { moving = a.get_page_drift().abs() > 0.; capture("enter"); }
            4 => {
                assert_eq!(a.get_page_drift(), 0.);
                a.invoke_inspect(a.get_rows().row_data(0).unwrap().id);
            }
            8 => {
                assert_eq!(a.get_dialog(),3);
                point(x-200.,y,true);
                assert_eq!(a.get_card_menu(),5);
            }
            11 => {point(x,y-22.,false); capture("face");}
            12 => point(x+0.22*(size.height-112.),y-0.29*(size.height-112.),false),
            15 => {
                assert!(a.get_tilt_x()>0.1 && a.get_tilt_y()< -0.1, "Mouse did not turn the card");
                assert!(a.get_projected_card().size().width>0);
                capture("turned");
                point(32.,y,false);
            }
            18 => {
                assert_eq!((a.get_tilt_x(),a.get_tilt_y()),(0.,0.));
                assert_eq!(a.get_projected_card().size().width,0);
                capture("returned");
                a.invoke_dismiss();
                assert_eq!(a.get_dialog(),3);
                assert_eq!(a.get_card_menu(),0);
                a.set_reduce_motion(true);
            }
            19 => point(x-200.,y,true),
            20 => point(x+115.,y-95.,false),
            22 => {
                assert_eq!(a.get_card_menu(),5);
                assert!(!a.get_moving_card());
                assert_eq!((a.get_tilt_x(),a.get_tilt_y()),(0.,0.));
                capture("reduced");
                point(32.,y,true);
                assert_eq!(a.get_card_menu(),0);
                assert!(!a.get_card_closing(), "Reduced artwork dismissal");
                a.invoke_dismiss();
                assert!(!a.get_card_closing() && a.get_dialog() == 0, "Reduced inspector dismissal");
                a.invoke_navigate(1);
            }
            23 => {
                assert_eq!(a.get_page_drift(),0.);
                // A late full-size preview must never replace a newer hover.
                let cards = a.get_cards();
                a.invoke_request_preview(cards.row_data(0).unwrap().id);
                a.invoke_request_preview(cards.row_data(1).unwrap().id);
                a.set_preview_slot(1);
            }
            25 => {
                let preview = a.get_preview_item();
                assert_eq!(preview.id, a.get_cards().row_data(1).unwrap().id);
                assert!(preview.art.size().width > 256, "Hover art did not finish loading");
                a.set_preview_slot(-1);
                a.invoke_inspect("ST01-001".into());
            }
            28 => {
                assert!(a.get_show_detail());
                // Aim inside the artwork, clear of the gutter and the stats column.
                point(size.width - 304.,218.,true);
                assert_eq!(a.get_card_menu(),5,"Browser inspection");
                capture("browser");
                let initial = a.window().scale_factor();
                a.invoke_monitor_scale(1.5);
                assert!((a.window().scale_factor()-1.5).abs()<0.01);
                a.invoke_monitor_scale(initial);
                a.invoke_dismiss();
                a.set_reduce_motion(false);
            }
            30 => a.set_scroll_y(-4. * viewport),
            // Encoding a wide PNG can consume a whole timer interval. Keep the
            // click separate and sample after the animation has had a frame.
            32 => capture("jump-ready"),
            34 => {
                jump();
                jump_started = Instant::now();
                assert_eq!(a.get_scroll_y(), -viewport, "Bound a deep return to one viewport");
            }
            35 => {
                if jump_started.elapsed() < Duration::from_millis(40) { return; }
                assert!(a.get_scroll_y() > -viewport, "Back to top did not advance");
                assert!(a.get_scroll_y() < 0. || jump_started.elapsed() >= Duration::from_millis(190),
                    "Back to top jumped immediately");
                capture("jump-return");
            }
            38 => {
                assert_eq!(a.get_scroll_y(), 0.);
                assert_eq!(a.get_top_row(), 0);
                capture("jump-end");
                a.set_scroll_y(-0.75 * viewport);
            }
            41 => {
                jump();
                a.window().dispatch_event(slint::platform::WindowEvent::PointerScrolled {
                    position: slint::LogicalPosition::new(100.,size.height - 80.),
                    delta_x: 0.,delta_y: -68.,
                });
                interrupted = a.get_scroll_y();
                assert!(interrupted < -0.75 * viewport);
            }
            44 => {
                assert_eq!(a.get_scroll_y(),interrupted,"Return overrode wheel input");
                // Grab the thumb without moving it. Its saved anchor must not
                // race the next frame of the return.
                jump();
                interrupted = a.get_scroll_y();
                point(thumb.x, thumb.y, false);
                a.window().dispatch_event(WindowEvent::PointerPressed {position:thumb, button});
                assert_eq!(a.get_scroll_y(), interrupted, "Missed the thumb");
            }
            47 => {
                assert_eq!(a.get_scroll_y(), interrupted, "Return moved the held thumb");
                a.window().dispatch_event(WindowEvent::PointerReleased {position:thumb, button});
                a.set_reduce_motion(true);
                a.set_card_list(true);
                a.invoke_move_grid(-1);
            }
            49 => a.set_scroll_y(-2. * viewport),
            50 => {
                let press = |key: Key| {
                    let text: slint::SharedString = key.into();
                    a.window().dispatch_event(WindowEvent::KeyPressed { text: text.clone() });
                    a.window().dispatch_event(WindowEvent::KeyReleased { text });
                };
                a.invoke_focus_search();
                for _ in 0..40 {
                    if a.get_jump_focused() {break;}
                    press(Key::Tab);
                }
                assert!(a.get_jump_focused(),"Back to top must be keyboard accessible");
                capture("jump-focus");
                press(Key::Return);
                assert_eq!(a.get_scroll_y(),0.,"Reduced motion must jump immediately");
            }
            52 => {
                assert_eq!(a.get_top_row(),0);
                assert!(!a.get_jump_focused());
                a.invoke_focus_search();
                a.window().dispatch_event(WindowEvent::KeyPressed { text: Key::Return.into() });
                a.window().dispatch_event(WindowEvent::KeyReleased { text: Key::Return.into() });
            }
            53 => {
                for key in [Key::End, Key::Home, Key::DownArrow, Key::Return] {
                    a.window().dispatch_event(WindowEvent::KeyPressed { text: key.into() });
                    a.window().dispatch_event(WindowEvent::KeyReleased { text: key.into() });
                }
                assert!(a.get_show_detail());
                assert_eq!(a.get_detail().id, a.get_cards().row_data(1).unwrap().id);
                capture("result-focus");
                a.set_card_menu(1);
            }
            54 => {
                for key in [Key::Home, Key::DownArrow, Key::Return] {
                    a.window().dispatch_event(WindowEvent::KeyPressed { text: key.into() });
                    a.window().dispatch_event(WindowEvent::KeyReleased { text: key.into() });
                }
                assert_eq!(a.get_card_menu(), 0);
                assert_eq!(a.get_card_sort(), 6, "Newest is second in the sort menu");
                a.set_card_list(false);
                a.invoke_move_grid(-1);
                a.set_scroll_y(0.);
                a.set_reduce_motion(false);
            }
            59 => {
                assert!(!a.get_grid_loading());
                card = a.get_cards().row_data(0).unwrap();
                assert!(card.filled);
                faces.push(face());
                a.get_cards().set_row_data(0, Tile {filled: false, art: Image::default(), ..card.clone()});
            }
            60 => {
                faces.push(face());
                assert!(!same(&faces[0], &faces[1]), "Card back missing");
                a.get_cards().set_row_data(0, card.clone());
            }
            61 => {
                let middle = face();
                assert!(!same(&middle, &faces[0]) && !same(&middle, &faces[1]), "Artwork did not fade");
                // Anything outside both faces is the page showing through.
                for ((art, back), now) in faces[0].iter().zip(&faces[1]).zip(&middle) {
                    for c in 0..3 {
                        let (low, high) = (art[c].min(back[c]), art[c].max(back[c]));
                        assert!((low.saturating_sub(3)..=high.saturating_add(3)).contains(&now[c]), "Page showed through the fade");
                    }
                }
                capture("art-fade");
            }
            64 => {
                assert!(same(&face(), &faces[0]), "Artwork did not settle");
                a.set_reduce_motion(true);
                a.get_cards().set_row_data(0, Tile {filled: false, art: Image::default(), ..card.clone()});
            }
            65 => {
                assert!(same(&face(), &faces[1]), "Card back did not return at once");
                a.get_cards().set_row_data(0, card.clone());
                assert!(same(&face(), &faces[0]), "Reduced motion must show artwork at once");
                a.set_reduce_motion(false);
                a.invoke_navigate(0);
            }
            // Repeat with a library cover, in the gallery and in compact rows.
            70 | 80 => {
                assert!(!a.get_page_loading());
                card = a.get_library_cards().row_data(0).unwrap();
                assert!(card.filled);
                faces = vec![window()];
                a.get_library_cards().set_row_data(0, Tile {filled: false, art: Image::default(), ..card.clone()});
            }
            71 | 81 => {
                faces.push(window());
                assert!(!same(&faces[0], &faces[1]), "Cover did not clear");
                a.get_library_cards().set_row_data(0, card.clone());
            }
            72 | 82 => {
                let middle = window();
                assert!(!same(&middle, &faces[0]) && !same(&middle, &faces[1]), "Cover did not fade");
                capture(if step == 72 {"cover-fade"} else {"cover-fade-row"});
            }
            75 => {
                assert!(same(&window(), &faces[0]), "Cover did not settle");
                a.invoke_act("library-view".into(), 1);
            }
            86 => {
                assert!(same(&window(), &faces[0]), "Compact cover did not settle");
                a.invoke_open_deck("prototype-0".into());
            }
            90 => a.invoke_inspect(a.get_rows().row_data(0).unwrap().id),
            94 => point(x-200.,y,true),
            98 => {
                assert_eq!(a.get_card_menu(),5);
                faces = vec![window()];
            }
            100 => {
                // Native Escape is intercepted by winit before Slint dispatches to focus.
                a.invoke_dismiss();
                assert_eq!(a.get_card_menu(),0);
                assert!(a.get_card_closing(), "Artwork must remain visible during dismissal");
                a.invoke_dismiss();
                assert_eq!(a.get_dialog(),3,"Repeat dismissal must leave the inspector open");
            }
            101 | 105 => {
                assert!(a.get_card_closing(), "Missing intermediate card frame");
                faces.push(window());
                capture(if step == 101 {"art-closing"} else {"inspector-closing"});
            }
            103 | 107 => {
                assert!(!a.get_card_closing());
                let settled = window();
                assert!(!same(&faces[0], &faces[1]) && !same(&faces[1], &settled), "Missing fade");
                if step == 103 {
                    assert_eq!((a.get_card_menu(),a.get_dialog()),(0,3));
                    faces = vec![settled];
                }
            }
            104 => {
                point(x + a.get_inspector_width()/2. - 59., y - a.get_inspector_height()/2. + 40.,true);
                assert!(a.get_card_closing());
            }
            108 => {
                assert_eq!((a.get_dialog(), a.get_screen()), (0,2));
                fs::write(dir.join("motion-checks.txt"),format!("Page drift sampled: {moving}. Editor and browser enlarged views, pointer tilt, return, reduced motion, hover replacement, animated card dismissal, DPI change, bounded Back to top, wheel and thumb interruption, keyboard return, inspection, sorting, artwork and cover fades passed.")).unwrap();
                slint::quit_event_loop().unwrap();
            }
            _ => {}
        }
        step+=1;
    });
}

pub(super) fn pointer(a: &App, x: f32, y: f32, click: bool) {
    use slint::platform::{PointerEventButton, WindowEvent};
    let position = slint::LogicalPosition::new(x, y);
    let button = PointerEventButton::Left;
    a.window()
        .dispatch_event(WindowEvent::PointerMoved { position });
    if click {
        a.window()
            .dispatch_event(WindowEvent::PointerPressed { position, button });
        a.window()
            .dispatch_event(WindowEvent::PointerReleased { position, button });
    }
}

// The first card in the review deck has multiple copies. Click just below
// the art, then scroll to the final group for the deck-end capture.
pub(super) fn check_deck_grid(a: &App, width: f32) {
    let pane = (width * 0.375).max(386.);
    let span = pane - 36.;
    let art = span / (span / 116.).floor() - 10.;
    let left = width - pane + 1.;
    let y = 252. + art * 88. / 63. + 26.;
    let first = || a.get_rows().row_data(0).unwrap();
    let card = first();
    if card.count > 1 && card.count <= card.limit {
        pointer(a, left + art / 6., y, true);
        assert_eq!(first().count, card.count - 1, "Deck grid minus");
        pointer(a, left + art * 5. / 6., y, true);
        assert_eq!(first().count, card.count, "Deck grid plus");
        assert_eq!(first().id, card.id);
    }
    a.window()
        .dispatch_event(slint::platform::WindowEvent::PointerScrolled {
            position: slint::LogicalPosition::new(left + art / 2., 320.),
            delta_x: 0.,
            delta_y: -5000.,
        });
}

// Exercise the scrollbar through the same hit testing as a physical mouse.
pub(super) fn check_scrollbar(a: &App, x: f32, y: f32) {
    use slint::platform::{PointerEventButton, WindowEvent};
    let position = slint::LogicalPosition::new(x, y);
    let button = PointerEventButton::Left;
    let view = a.get_card_viewport();
    let window = a.window();
    window.dispatch_event(WindowEvent::PointerPressed { position, button });
    pointer(a, x, y + view * 0.5, false);
    assert!(-a.get_scroll_y() > view, "Dragging did not move the grid");
    pointer(a, x, y, false);
    window.dispatch_event(WindowEvent::PointerReleased { position, button });
    assert!(
        a.get_scroll_y().abs() < 1.,
        "Drag did not return to the top"
    );
    window.dispatch_event(WindowEvent::PointerScrolled {
        position,
        delta_x: 0.,
        delta_y: -48.,
    });
    assert!(a.get_scroll_y() < 0., "Wheel over scrollbar");
    pointer(a, x, y + view * 0.75, true);
    assert!(-a.get_scroll_y() >= view, "Track click did not page down");
}

// Local-only redraw timing, no snapshots.
pub(super) fn editor_timing(app: &App, timer: &Timer, dir: PathBuf) {
    use std::cell::Cell;
    use std::fmt::Write;
    let mut stages = vec!["first-open", "next-open", "third-open", "prime"];
    for _ in 0..6 {
        stages.extend(["swap1", "swap2", "swap0"]);
    }
    for _ in 0..3 {
        stages.extend(["G", "Gu", "Gun", "Gundam", ""]);
    }
    for _ in 0..7 {
        stages.extend(["remove", "add"]);
    }
    stages.push("browser");
    for _ in 0..3 {
        stages.extend([
            "jump1", "jump2", "jump3", "jump4", "jump5", "jump6", "jump7", "jump8",
        ]);
    }
    let samples = Rc::new(RefCell::new(String::from(
        "Op,Step,HandlerUs,DrawUs,Missing,Loading,ResultsShown\n",
    )));
    let phase = Rc::new(Cell::new((0usize, Instant::now(), 0u128)));
    let (log, clock, actions, weak) = (
        samples.clone(),
        phase.clone(),
        stages.clone(),
        app.as_weak(),
    );
    app.on_frame_presented(move || {
        let (step, began, cost) = clock.get();
        if step == 0 {
            return;
        }
        let us = began.elapsed().as_micros();
        let a = weak.unwrap();
        let row = a.get_top_row();
        let end = -a.get_scroll_y() + a.get_card_viewport();
        let pitch = a.get_pitch();
        let missing = a
            .get_cards()
            .iter()
            .filter(|v| !v.filled && !v.id.is_empty() && v.row >= row && v.row as f32 * pitch < end)
            .count();
        writeln!(
            log.borrow_mut(),
            "{},{step},{cost},{us},{missing},{},{}",
            actions[step - 1],
            a.get_loading(),
            !a.get_defer_results()
        )
        .unwrap();
    });
    let weak = app.as_weak();
    let mut jump = 3;
    let mut card = slint::SharedString::default();
    timer.start(
        slint::TimerMode::Repeated,
        Duration::from_millis(6),
        move || {
            let (n, t, _) = phase.get();
            let wait = if n == 0 {
                700
            } else if stages[n - 1].starts_with("jump") && !stages[n - 1].ends_with("8") {
                36
            } else if n <= 4 {
                450
            } else {
                285
            };
            if t.elapsed().as_millis() < wait {
                return;
            }
            if n == stages.len() {
                fs::write(dir.join("actions.csv"), samples.borrow().as_bytes()).unwrap();
                slint::quit_event_loop().unwrap();
                return;
            }
            let a = weak.unwrap();
            let op = stages[n];
            assert!(!a.get_defer_results(), "catalog did not follow first paint");
            if op == "remove" && card.is_empty() {
                card = a
                    .get_rows()
                    .iter()
                    .find(|r| r.count > 1 && !r.in_side)
                    .unwrap()
                    .id;
            }
            let count = || {
                a.get_rows()
                    .iter()
                    .find(|r| r.id == card && !r.in_side)
                    .unwrap()
                    .count
            };
            let prev = if matches!(op, "add" | "remove") {
                count()
            } else {
                0
            };
            let deck_rows = a.get_rows();
            let tiles = a.get_cards();
            let begin = Instant::now();
            match op {
                "first-open" | "prime" | "swap0" => a.invoke_open_deck("prototype-0".into()),
                "next-open" | "swap1" => a.invoke_open_deck("prototype-1".into()),
                "third-open" | "swap2" => a.invoke_open_deck("prototype-2".into()),
                "remove" | "add" => {
                    a.invoke_adjust(card.clone(), if op == "remove" { -1 } else { 1 })
                }
                "browser" => a.invoke_navigate(1),
                s if s.starts_with("jump") => {
                    // Cross more than a viewport and wrap around the catalog.
                    a.set_scroll_y(-(((jump * 7) % 24 + 1) as f32 * 5. * a.get_pitch()));
                    jump += 1;
                }
                s => {
                    a.set_query(s.into());
                    a.invoke_refresh();
                }
            }
            let spent = begin.elapsed().as_micros();
            phase.set((n + 1, begin, spent));
            if matches!(op, "G" | "Gu" | "Gun" | "Gundam" | "") {
                assert!(a.get_rows() == deck_rows, "Search replaced the deck pane");
            }
            if matches!(op, "add" | "remove") {
                assert_eq!(count(), prev + if op == "add" { 1 } else { -1 });
                assert!(
                    a.get_rows() == deck_rows && a.get_cards() == tiles,
                    "Quantity edit rebuilt the model"
                );
                assert_eq!(
                    a.get_main_count(),
                    a.get_rows()
                        .iter()
                        .filter(|r| !r.in_side)
                        .map(|r| r.count)
                        .sum::<i32>()
                );
                assert_eq!(
                    a.get_main_count(),
                    a.get_deck_groups()
                        .iter()
                        .filter(|g| g.label != "Side")
                        .map(|g| g.count)
                        .sum::<i32>()
                );
                if let Some(tile) = tiles.iter().find(|tile| tile.id == card) {
                    assert_eq!(tile.count, count());
                }
            }
        },
    );
}

// Measure completed redraws without taking screenshots or writing during motion.
// Each phase has its own clock so idle gaps don't inflate the frame intervals.
pub(super) fn frames(app: &App, timer: &Timer, dir: PathBuf) {
    use std::cell::Cell;
    use std::fmt::Write;
    let stage = Rc::new(Cell::new((0, Instant::now())));
    let samples = Rc::new(RefCell::new(Vec::with_capacity(1200)));
    let mut handlers = [0u128; 21];
    let (weak, clock, log) = (app.as_weak(), stage.clone(), samples.clone());
    app.on_frame_presented(move || {
        let (phase, start) = clock.get();
        let a = weak.unwrap();
        log.borrow_mut().push((
            phase,
            start.elapsed().as_micros(),
            a.get_page_drift(),
            a.get_tilt_x(),
            a.get_tilt_y(),
            a.get_frame_left(),
        ));
    });
    // Settings reloads motion from storage. Use the review profile's preference
    // for both passes so opening Settings cannot silently change the test.
    let original_motion = app.get_motion();
    app.invoke_act("pref-motion".into(), 2);
    let weak = app.as_weak();
    timer.start(
        slint::TimerMode::Repeated,
        Duration::from_millis(6),
        move || {
            let (phase, start) = stage.get();
            let elapsed = start.elapsed().as_millis();
            let a = weak.unwrap();
            let size = a.window().size().to_logical(a.window().scale_factor());
            let (x, y) = (size.width / 2., size.height / 2.);
            if phase == 9 && elapsed < 3000 {
                let (s, c) = (start.elapsed().as_secs_f32() * 5.).sin_cos();
                pointer(
                    &a,
                    x + 0.22 * (size.height - 112.) * c,
                    y - 22. + 0.32 * (size.height - 112.) * s,
                    false,
                );
                return;
            }
            if phase == 10 {
                // Include the last, flat redraw even if the spring went idle
                // before winit delivered its frame-presented callback.
                let flat = samples
                    .borrow()
                    .last()
                    .is_some_and(|&(p, _, _, x, y, _)| p == 10 && x == 0. && y == 0.);
                if a.get_moving_card() || !flat {
                    assert!(elapsed < 3000, "The card did not return to rest");
                    return;
                }
            } else if elapsed < if matches!(phase, 16 | 17) { 45 } else { 550 } {
                return;
            }
            if phase >= 11 && !matches!(phase, 16 | 17) {
                assert_eq!(a.get_page_drift(), 0.);
                assert_eq!(
                    a.get_frame_left(),
                    if a.get_screen() == 1 { 0. } else { 218. }
                );
            }
            let began = Instant::now();
            stage.set((phase + 1, began));
            match phase {
                0..=5 => a.invoke_navigate(1 - phase % 2),
                6 => a.invoke_open_deck("prototype-0".into()),
                7 => a.invoke_inspect(a.get_rows().row_data(0).unwrap().id),
                8 => {
                    pointer(&a, x - 200., y, true);
                    assert_eq!(a.get_card_menu(), 5);
                    pointer(&a, x + 100., y, false);
                }
                9 => {
                    assert!(a.get_projected_card().size().width > 0);
                    pointer(&a, 32., y, false);
                }
                // Switch between shared sidebars and full-width Cards. Interrupt
                // two transitions, then repeat both layouts with motion off.
                10 => {
                    a.invoke_dismiss();
                    a.invoke_navigate(0);
                }
                11 | 17 => a.invoke_navigate(4),
                12 | 14 | 19 => a.invoke_navigate(3),
                13 | 16 => a.invoke_navigate(1),
                15 => a.invoke_navigate(0),
                18 => {
                    a.invoke_act("pref-motion".into(), 1);
                    assert!(a.get_reduce_motion());
                    a.invoke_navigate(1);
                }
                _ => {
                    assert!(a.get_reduce_motion());
                    let mut text =
                        String::from("Phase,ElapsedUs,Drift,TiltX,TiltY,FrameLeft,HandlerUs\n");
                    for (p, us, d, x, y, left) in samples.borrow().iter() {
                        match p {
                            12 | 13 => assert_eq!(*left, 218., "Shared sidebar moved"),
                            19 | 20 => {
                                assert_eq!(*d, 0., "Reduced Motion shifted the page");
                                assert_eq!(*left, if *p == 19 { 0. } else { 218. });
                            }
                            _ => {}
                        }
                        writeln!(
                            text,
                            "{p},{us},{d},{x},{y},{left},{}",
                            handlers[*p as usize]
                        )
                        .unwrap();
                    }
                    a.invoke_act("pref-motion".into(), original_motion);
                    fs::write(dir.join("frames.csv"), text).unwrap();
                    slint::quit_event_loop().unwrap();
                    return;
                }
            }
            handlers[(phase + 1) as usize] = began.elapsed().as_micros();
        },
    );
}

// Exercise the real Settings controls against the isolated review profile. Only
// replace the native Save As destination, never the handlers that write the files.
pub(super) fn settings_review(
    app: &App,
    state: Rc<RefCell<State>>,
    timer: &Timer,
    dir: PathBuf,
    online: bool,
) {
    use slint::platform::{Key, WindowEvent};
    let weak = app.as_weak();
    let mut step = 0;
    let mut scale = 1.;
    let mut backup_scroll_started = false;
    let mut arriving = None;
    state.borrow_mut().panels.review_exports = Some(dir.clone());
    timer.start(
        slint::TimerMode::Repeated,
        Duration::from_millis(235),
        move || {
            let a = weak.unwrap();
            let window = a.window();
            let size = window.size().to_logical(window.scale_factor());
            let rail = if size.width >= 840. { 218. } else { 0. };
            // Each of these steps opens a fresh modal. A slow frame can put
            // the first timer tick before the arrival animation even starts.
            if (58..=61).contains(&step) && arriving.replace(step) != Some(step) {
                return;
            }
            let center = (size.width + rail) / 2.;
            let right = center + 364_f32.min((size.width - rail) / 2. - 32.) - 18.;
            let click = |x, y| pointer(&a, x, y, true);
            let row = |y| click(right - 70., y);
            let section = |i| click(84., sidebar_row(i));
            let segment = |i: i32, y| click(right - 257. + i as f32 * 101., y);
            let press = |key: Key| {
                let text: slint::SharedString = key.into();
                window.dispatch_event(WindowEvent::KeyPressed { text: text.clone() });
                window.dispatch_event(WindowEvent::KeyReleased { text });
            };
            let capture = |name: &str| {
                let frame = window.take_snapshot().unwrap();
                image::save_buffer(
                    dir.join(format!("settings-{name}.png")),
                    frame.as_bytes(),
                    frame.width(),
                    frame.height(),
                    image::ColorType::Rgba8,
                )
                .unwrap();
            };
            let scroll = |delta_y| {
                window.dispatch_event(WindowEvent::PointerScrolled {
                    position: slint::LogicalPosition::new(center, 350.),
                    delta_x: 0.,
                    delta_y,
                })
            };
            eprintln!("Settings step {step}");
            assert!(a.get_error().is_empty(), "{}", a.get_error());
            match step {
                0 => {
                    scale = window.scale_factor();
                    a.invoke_open_deck("prototype-0".into());
                    a.invoke_act("editor-width".into(), 420);
                    a.set_editor_width(420.);
                    a.invoke_act("settings".into(), 0);
                }
                1 => {
                    capture("general");
                    for i in [2, 1, 0] {
                        segment(i, 150.);
                        assert_eq!(a.get_start_choice(), i);
                    }
                    row(210.);
                    assert_eq!(a.get_settings_menu(), 1);
                }
                2 => {
                    capture("sort");
                    a.invoke_dismiss();
                    assert_eq!((a.get_settings_menu(), a.get_screen()), (0, 3));
                }
                3 => row(210.),
                4 => {
                    press(Key::DownArrow);
                    press(Key::Return);
                    assert_eq!(a.get_default_sort(), 6);
                    assert_eq!(a.get_settings_menu(), 0);
                }
                5..=18 if step % 2 == 1 => row(210.),
                6..=18 => {
                    let i = (step - 6) / 2;
                    row(262. + i as f32 * 40.);
                    assert_eq!(a.get_default_sort(), [0, 6, 1, 2, 4, 5, 3][i]);
                }
                19 => {
                    row(406.);
                    assert_eq!(a.get_dialog(), 32);
                }
                20 => {
                    a.set_first("  ".into());
                    press(Key::Return);
                    assert_eq!(a.get_dialog(), 32);
                    assert!(!a.get_error().is_empty());
                    a.invoke_dismiss_toast();
                    a.set_first("Review PC".into());
                    click(size.width / 2. + 150., size.height / 2. + 62.);
                    assert_eq!(a.get_device_name(), "Review PC");
                    assert_eq!(a.get_dialog(), 0);
                }
                21 => {
                    row(466.);
                    assert!(!a.get_sync_shown());
                }
                22 => {
                    row(526.);
                    assert_eq!(a.get_screen(), 4);
                }
                23 => a.invoke_act("settings".into(), 0),
                24 => {
                    row(466.);
                    assert!(a.get_sync_shown());
                    section(1);
                }
                25 => {
                    assert_eq!(a.get_settings_section(), 1);
                    assert!(!a.get_system_colors());
                    assert_eq!(a.get_swatch(), 0);
                    segment(1, 150.);
                    assert!(a.global::<Palette>().get_light());
                }
                26 => {
                    assert_eq!(
                        a.global::<Palette>().get_accent(),
                        Color::from_argb_encoded(0xff2257cf)
                    );
                    let palette = a.global::<Palette>();
                    assert_eq!(palette.get_fill(), Color::from_argb_encoded(0xff2257cf));
                    assert_eq!(palette.get_on_fill(), Color::from_argb_encoded(0xffffffff));
                    capture("sky");
                    segment(2, 150.);
                    assert!(!a.global::<Palette>().get_light());
                }
                27 => {
                    let palette = a.global::<Palette>();
                    assert_eq!(palette.get_accent(), Color::from_argb_encoded(0xff99c8ff));
                    assert_eq!(palette.get_fill(), Color::from_argb_encoded(0xff65a4ff));
                    assert_eq!(palette.get_on_fill(), Color::from_argb_encoded(0xff081b36));
                    assert_eq!(palette.get_selected(), Color::from_argb_encoded(0xff233f6e));
                    assert_eq!(palette.get_thumb(), palette.get_selected());
                    assert_eq!(
                        a.global::<Palette>().get_surface(),
                        Color::from_argb_encoded(0xff14171d)
                    );
                    capture("twilight");
                    for i in 0..7 {
                        click(center + (right - center - 24.) * (i as f32 / 3. - 1.), 298.);
                        assert_eq!(a.get_swatch(), i);
                    }
                    a.set_theme_hex("bad".into());
                    row(354.);
                    assert_eq!(a.get_swatch(), 6);
                    assert!(!a.get_error().is_empty());
                    click(right - 24., 298.);
                    assert_eq!(a.get_theme_hex(), a.get_saved_hex());
                    assert!(!a.get_toast_active(), "Swatch clears invalid color");
                    a.set_theme_hex("bad".into());
                    row(354.);
                    assert!(!a.get_error().is_empty());
                    a.set_theme_hex("#3271aa".into());
                    row(354.);
                    assert_eq!(a.get_swatch(), -1);
                    assert_eq!(a.get_theme_hex(), a.get_saved_hex());
                    assert!(!a.get_toast_active(), "Color feedback belongs on Apply");
                }
                28 => {
                    capture("color");
                    row(410.);
                    assert_eq!(a.get_settings_menu(), 2);
                }
                29 => {
                    press(Key::UpArrow);
                    press(Key::Return);
                    assert_eq!(a.get_color_style(), 3);
                    let black = a.get_pure_black();
                    row(470.);
                    assert_ne!(black, a.get_pure_black());
                    row(470.);
                    row(210.);
                    assert!(a.get_system_colors());
                }
                30 => {
                    // The custom color row is also available without a Windows accent.
                    if !a.get_usable_accent() {
                        scroll(-5000.);
                    }
                }
                31 => {
                    let y = if a.get_usable_accent() {
                        526.
                    } else {
                        666_f32.min(size.height - 118.)
                    };
                    let art = a.get_show_artwork();
                    row(y + 60.);
                    assert_ne!(a.get_show_artwork(), art);
                    row(y + 60.);
                    for i in [1, 2, 0] {
                        segment(i, y);
                        assert_eq!(a.get_motion(), i);
                        if i != 0 {
                            assert_eq!(a.get_reduce_motion(), i == 1);
                        }
                    }
                    scroll(5000.);
                }
                32 => {
                    if a.get_usable_accent() {
                        click(right - 42., 466.);
                        assert_eq!(a.get_interface_size(), 3);
                    } else {
                        a.invoke_act("pref-size".into(), 3);
                    }
                }
                33 => {
                    assert!((window.scale_factor() - scale * 1.25).abs() < 0.02);
                    capture("large");
                    if a.get_usable_accent() {
                        click(right - 194., if rail == 0. { 526. } else { 466. });
                        assert_eq!(
                            a.get_interface_size(),
                            1,
                            "Default must remain reachable after zoom"
                        );
                    } else {
                        a.invoke_act("pref-size".into(), 1);
                    }
                }
                34 => {
                    assert!((window.scale_factor() - scale).abs() < 0.02);
                    section(2);
                }
                35 => {
                    assert_eq!(a.get_settings_section(), 2);
                    capture("editor");
                    let grid = a.get_deck_grid();
                    row(150.);
                    assert_ne!(a.get_deck_grid(), grid);
                    row(210.);
                    assert!(!a.get_auto_colors());
                    row(270.);
                    assert_eq!(a.get_editor_width(), 0.);
                    if a.get_rule_names().row_count() > 1 {
                        row(330.);
                        assert_eq!(a.get_settings_menu(), 3);
                    }
                }
                36 => {
                    if a.get_settings_menu() == 3 {
                        press(Key::DownArrow);
                        press(Key::Return);
                        assert_eq!(a.get_rule_index(), 1);
                    }
                    capture("reset-width");
                    a.invoke_open_deck("prototype-0".into());
                    assert!(!a.get_only());
                    a.invoke_act("settings".into(), 0);
                }
                37 => {
                    row(210.);
                    assert!(a.get_auto_colors());
                    section(3);
                }
                38 => {
                    assert_eq!(a.get_settings_section(), 3);
                    capture("updates");
                    click(right - 325., 212.);
                    assert!(!a.get_daily_updates() && !a.get_automatic_updates());
                    click(right - 65., 212.);
                    assert!(a.get_automatic_updates() && a.get_daily_updates());
                    click(right - 325., 212.);
                    assert!(!a.get_daily_updates() && !a.get_automatic_updates());
                    click(right - 195., 212.);
                    assert!(a.get_daily_updates() && !a.get_automatic_updates());
                    row(468.);
                    assert!(!a.get_weekly_checks());
                    row(468.);
                    // Open Manage from the title side of the row.
                    click(center - 120., 408.);
                    assert_eq!(a.get_dialog(), 21);
                }
                39 => {
                    click(size.width / 2., size.height / 2. + 42.);
                    assert!(a.get_catalog_link_open());
                }
                40 => {
                    capture("sources");
                    a.set_first(" ".into());
                    click(size.width / 2. + 200., size.height / 2. + 64.);
                    assert!(!a.get_error().is_empty());
                    a.invoke_dismiss_toast();
                    a.invoke_dismiss();
                }
                41 => {
                    // Give the wheel event a frame after the modal releases focus.
                    if !backup_scroll_started {
                        pointer(&a, center, 350., false);
                        backup_scroll_started = true;
                        return;
                    }
                    scroll(-5000.);
                }
                42 => {
                    capture("backups");
                    row(a.get_reset_center());
                    assert_eq!(a.get_dialog(), 52);
                    a.invoke_dismiss();
                }
                43 => {
                    let reset = a.get_reset_center();
                    click(center - 120., reset - 160.);
                    assert!(dir.join("private-archive.json").is_file());
                    click(center - 120., reset - 280.);
                    assert!(dir.join("backup.json").is_file());
                    row(reset - 220.);
                    assert_eq!(a.get_dialog(), 18);
                    a.invoke_dismiss();
                    row(reset - 100.);
                    assert_eq!(a.get_dialog(), 29);
                    assert!(a.get_import_archive());
                }
                44 => {
                    capture("restore");
                    let before = state.borrow().lib.decks.len();
                    a.invoke_act("choose".into(), 0);
                    assert_eq!(a.get_dialog(), 0);
                    assert!(state.borrow().lib.decks.len() > before);
                }
                45 => {
                    a.invoke_dismiss_toast();
                    a.invoke_open_deck("prototype-0".into());
                }
                46 => {
                    // Keep the first visible card and partial row when changing layout.
                    if !a.get_deck_grid() {
                        a.invoke_act("toggle-view".into(), 0);
                    }
                    let columns = a.get_deck_columns();
                    let y = a.get_deck_step() * 1.25;
                    a.set_deck_scroll(-y);
                    a.invoke_act("toggle-view".into(), 0);
                    let expected =
                        ((columns as f32 + 0.25) * a.get_deck_step()).min(a.get_deck_limit());
                    assert!(expected > 0. && (a.get_deck_scroll() + expected).abs() < 1.);
                    if expected < a.get_deck_limit() {
                        a.invoke_act("toggle-view".into(), 0);
                        assert!((a.get_deck_scroll() + y).abs() < 1.);
                    }
                    let pane = (size.width * 0.375).max(386.);
                    click(size.width - pane - 16. + 1.5 * (pane - 24.) / 5., 172.);
                }
                47 => {
                    assert_eq!(a.get_editor_section(), 1);
                    assert!(
                        a.get_analysis_links()
                            .iter()
                            .any(|row| row.pilots.is_empty())
                    );
                    click(size.width - 80., 257.);
                }
                48 => {
                    capture("links");
                    click(size.width - 110., 383.);
                }
                49 => {
                    capture("pilots");
                    click(size.width - 200., 430.);
                }
                50 => {
                    assert_eq!(a.get_dialog(), 3);
                    let row = a.get_analysis_links().row_data(0).unwrap();
                    assert!(
                        a.invoke_find_pilots(row.condition)
                            .iter()
                            .any(|c| c.action == a.get_detail().id)
                    );
                    a.invoke_dismiss();
                    a.invoke_act("settings".into(), 0);
                    section(3);
                    scroll(5000.);
                }
                51 if online => {
                    row(150.);
                    assert!(a.get_update_busy());
                }
                52 if online => {
                    let mut s = state.borrow_mut();
                    let State { updates, db, .. } = &mut *s;
                    updates.poll(db, &a).unwrap();
                    if a.get_update_busy() {
                        return;
                    }
                    capture("checked");
                    eprintln!("Update response {}", a.get_update_status());
                }
                51 | 52 => (),
                // Exercise the editor at the user's largest scale before restoring it.
                53 => a.invoke_act("pref-size".into(), 3),
                54 => {
                    assert!((window.scale_factor() - scale * 1.25).abs() < 0.02);
                    a.invoke_open_deck("prototype-0".into());
                    a.set_editor_section(0);
                }
                55 => {
                    if a.get_page_drift() != 0. {
                        return;
                    }
                    capture("large-editor");
                    assert!(
                        a.get_pitch() - 12. <= a.get_card_viewport(),
                        "First row Add clipped"
                    );
                    click(a.get_filter_pos() + 24., a.get_search_top() + 20.);
                }
                56 => {
                    assert!(a.get_show_filters());
                    // Snapshot encoding can consume the next timer interval.
                    // Wait for the controls to reach their actual hit positions.
                    if a.get_drawer_progress() < 1. {
                        return;
                    }
                    assert_eq!(a.get_card_strips().row_count(), 4);
                    capture("large-filters");
                    let left = 36. + 2. * a.get_choice_step();
                    let bottom = a.get_filters_top() + a.get_filters_height();
                    // In the wider pane this hits the search glyph, not the text.
                    click(left + 20., bottom - 32.);
                    for event in [
                        WindowEvent::KeyPressed { text: "g".into() },
                        WindowEvent::KeyReleased { text: "g".into() },
                    ] {
                        window.dispatch_event(event);
                    }
                    assert_eq!(a.get_card_trait(), "g", "Trait field must accept input");
                    click(24. + a.get_card_width() - 38., bottom - 32.);
                    assert!(a.get_card_trait().is_empty());
                    if a.get_filters_cover_results() {
                        click(24. + a.get_card_width() / 2., bottom + 22.);
                    } else {
                        click(a.get_filter_pos() + 24., a.get_search_top() + 20.);
                    }
                    assert!(!a.get_show_filters());
                    a.set_card_list(true);
                    a.invoke_move_grid(-1);
                }
                57 => {
                    if a.get_drawer_progress() > 0. {
                        return;
                    }
                    capture("large-list");
                    let id = a.get_rows().row_data(0).unwrap().id;
                    a.invoke_inspect(id);
                }
                58 | 59 => {
                    assert_eq!(a.get_dialog(), 3);
                    let width = a.get_inspector_width();
                    let height = a.get_inspector_height();
                    assert!(width <= size.width && height <= size.height);
                    if step == 59 {
                        assert!(a.get_print_count() > 1);
                    }
                    capture(if step == 58 {
                        "large-detail"
                    } else {
                        "large-prints"
                    });
                    click(
                        (size.width + width) / 2. - 59.,
                        (size.height - height) / 2. + 40.,
                    );
                    assert_eq!(a.get_dialog(), 0);
                    if step == 58 {
                        a.invoke_inspect("GD06-069".into());
                    } else {
                        a.invoke_act("export".into(), 0);
                    }
                }
                60 => {
                    assert_eq!(a.get_dialog(), 19);
                    capture("large-export");
                    a.invoke_dismiss();
                    a.invoke_act("organize".into(), 0);
                }
                61 => {
                    assert_eq!(a.get_dialog(), 6);
                    // Tab from Notes to Save details, then save with the keyboard.
                    a.set_first("Keyboard review".into());
                    click(size.width / 2., size.height / 2. + 130.);
                    press(Key::Tab);
                    capture("large-organize");
                    press(Key::Return);
                    assert_eq!(a.get_dialog(), 0);
                    assert_eq!(a.get_current(), "Keyboard review");
                    a.invoke_focus_search();
                    a.set_query("GD06-069".into());
                    a.invoke_refresh();
                }
                62 => {
                    assert_eq!(a.get_matches(), 1);
                    capture("large-search");
                    a.invoke_navigate(1);
                    a.set_query("GD06-069".into());
                    a.invoke_refresh();
                    a.invoke_inspect("GD06-069".into());
                }
                63 => {
                    if a.get_page_drift() != 0. || a.get_detail_loading() {
                        return;
                    }
                    assert!(a.get_show_detail());
                    assert_eq!(a.get_matches(), 1);
                    capture("large-catalog");
                    a.invoke_act("settings".into(), 0);
                }
                64 => a.invoke_act("pref-size".into(), 1),
                _ => {
                    assert!(a.get_error().is_empty());
                    fs::write(
                        dir.join("settings-checks.txt"),
                        "Settings interactions passed",
                    )
                    .unwrap();
                    slint::quit_event_loop().unwrap();
                }
            }
            step += 1;
        },
    );
}

// Replay from Settings with real controls after the first-run walkthrough.
pub(super) fn check_tour(a: &App, step: usize, click: impl Fn(f32, f32)) {
    use slint::platform::{Key, WindowEvent};
    let press = |key: Key| {
        let text: slint::SharedString = key.into();
        a.window()
            .dispatch_event(WindowEvent::KeyPressed { text: text.clone() });
        a.window().dispatch_event(WindowEvent::KeyReleased { text });
    };
    let size = a.window().size().to_logical(a.window().scale_factor());
    let (x, y) = (size.width / 2., size.height / 2.);
    let stop = |n| assert_eq!((a.get_dialog(), a.get_tour_stop()), (31, n));
    match step {
        0 => {
            assert_eq!(a.get_screen(), 3);
            click(x + 109. + 364_f32.min(x - 141.) - 90., 270.);
        }
        1 => {
            stop(0);
            press(Key::RightArrow);
        }
        2 => {
            stop(1);
            click(x, y - 51.);
        }
        3 => {
            assert_eq!(a.get_dialog(), 21);
            // Close sits 44 px above the bottom of the centered Card list.
            let height = (size.height - 24.).min(544.);
            click(x + 212., y + height / 2. - 44.);
        }
        4 => {
            stop(1);
            press(Key::Return);
        }
        5 => {
            stop(2);
            assert_eq!(a.get_practice_copies(), 3);
            click(x + 139., y - 94.);
        }
        6 => {
            assert_eq!(a.get_practice_copies(), 4);
            click(x + 110., y + 196.);
        }
        7 => {
            stop(1);
            press(Key::LeftArrow);
            stop(0);
            click(x - 139., y + 196.);
        }
        8 => {
            stop(5);
            click(x, y - 126.);
        }
        9 => {
            stop(5);
            assert_eq!(a.get_theme_choice(), 1);
            click(x + 160., y - 126.);
        }
        10 => {
            stop(5);
            assert_eq!(a.get_theme_choice(), 2);
            click(x - 289., y + 196.);
        }
        11 => {
            stop(0);
            click(x + 274., y - 215.);
            assert_eq!((a.get_dialog(), a.get_screen()), (0, 0));
            assert_eq!(a.get_tour_cards().row_count(), 0);
            slint::quit_event_loop().unwrap();
        }
        _ => unreachable!(),
    }
}
