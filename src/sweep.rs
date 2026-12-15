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

// Drive real hit testing, including the path from the editor dialog to the
// enlarged artwork. This check is opt-in and uses the isolated review profile.
pub(super) fn motion_review(app: &App, timer: &Timer, dir: PathBuf) {
    use slint::platform::{PointerEventButton, WindowEvent};
    let weak = app.as_weak();
    let mut step = 0;
    let mut moving = false;
    let mut waits = 0;
    timer.start(slint::TimerMode::Repeated, Duration::from_millis(105), move || {
        let a = weak.unwrap();
        let size = a.window().size().to_logical(a.window().scale_factor());
        let (x, y) = (size.width / 2., size.height / 2.);
        let point = |x, y, click| {
            let position = slint::LogicalPosition::new(x,y);
            let button = PointerEventButton::Left;
            a.window().dispatch_event(WindowEvent::PointerMoved{position});
            if click {
                a.window().dispatch_event(WindowEvent::PointerPressed{position,button});
                a.window().dispatch_event(WindowEvent::PointerReleased{position,button});
            }
        };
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
                a.invoke_inspect("ST01-001".into());
            }
            26 => {
                assert!(a.get_show_detail());
                point(size.width - 215.,218.,true);
                assert_eq!(a.get_card_menu(),5,"Browser inspection");
                capture("browser");
                let initial = a.window().scale_factor();
                a.invoke_monitor_scale(1.5);
                assert!((a.window().scale_factor()-1.5).abs()<0.01);
                a.invoke_monitor_scale(initial);
                fs::write(dir.join("motion-checks.txt"),format!("Page drift sampled: {moving}. Editor and browser enlarged views, pointer tilt, return, reduced motion, dismissal and DPI change passed.")).unwrap();
                slint::quit_event_loop().unwrap();
            }
            _ => {}
        }
        step+=1;
    });
}
