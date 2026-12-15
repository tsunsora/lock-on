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
