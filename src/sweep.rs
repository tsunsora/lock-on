//! Desktop comparison only. One position outstanding until the renderer completes its draw.
use super::*;
use std::time::Instant;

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

// Exercise the live tab targets, including a replacement at the same index.
// Capture just the controls so encoding a frame doesn't consume the next cue.
pub(super) fn tab_review(app: &App, timer: &Timer, dir: PathBuf) {
    use slint::platform::{PointerEventButton, WindowEvent};
    let weak = app.as_weak();
    let mut step = 0;
    let mut since = Instant::now();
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
            let h = (if name.starts_with("filters-") { 270. } else { 94. } * scale) as u32;
            image::save_buffer(dir.join(format!("tabs-{name}.png")),
                &frame.as_bytes()[..(frame.width()*h*4) as usize],frame.width(),h,image::ColorType::Rgba8).unwrap();
        };
        let filters = || pointer(&a, a.get_filter_pos()+24., a.get_search_top()+20., true);
        let delay = if matches!(step, 1 | 3 | 6 | 8 | 10 | 17 | 20) {40} else {300};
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
                filters();
            }
            17 => capture("filters-opening"),
            18 => {
                assert!(a.get_show_filters() && !a.get_filtered());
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
                capture("filters-closed");
                a.set_reduce_motion(true);
                a.invoke_act("types".into(),1);
                filters();
            }
            22 => {
                assert!(a.get_only() && !a.get_filtered() && a.get_show_filters());
                capture("filters-reduced");
                fs::write(dir.join("tab-checks.txt"),"Open, select, close, middle-click, last tab, reveal, rapid switches, per-deck search, reselection, cycling, additional filters and Reduced Motion passed.").unwrap();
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
                a.invoke_dismiss();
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
                fs::write(dir.join("motion-checks.txt"),format!("Page drift sampled: {moving}. Editor and browser enlarged views, pointer tilt, return, reduced motion, hover replacement, dismissal and DPI change passed.")).unwrap();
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
            stage.set((phase + 1, Instant::now()));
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
                    let mut text = String::from("Phase,ElapsedUs,Drift,TiltX,TiltY,FrameLeft\n");
                    for (p, us, d, x, y, left) in samples.borrow().iter() {
                        match p {
                            12 | 13 => assert_eq!(*left, 218., "Shared sidebar moved"),
                            19 | 20 => {
                                assert_eq!(*d, 0., "Reduced Motion shifted the page");
                                assert_eq!(*left, if *p == 19 { 0. } else { 218. });
                            }
                            _ => {}
                        }
                        writeln!(text, "{p},{us},{d},{x},{y},{left}").unwrap();
                    }
                    a.invoke_act("pref-motion".into(), original_motion);
                    fs::write(dir.join("frames.csv"), text).unwrap();
                    slint::quit_event_loop().unwrap();
                }
            }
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
            click(x + 109. + 364_f32.min(x - 141.) - 67., 310.);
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
            click(x + 220., y + 207.);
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
