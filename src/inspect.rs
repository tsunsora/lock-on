//! Perspective card inspection. Only the image moves; hit testing stays on the flat card.
use crate::App;
use rayon::prelude::*;
use slint::{Color, ComponentHandle, Image, Rgba8Pixel, SharedPixelBuffer};
use std::{cell::RefCell, rc::Rc, time::Instant};

type Pixels = SharedPixelBuffer<Rgba8Pixel>;

#[derive(Default)]
struct Turn {
    target: [f32; 2],
    angle: [f32; 2],
    velocity: [f32; 2],
    last: Option<Instant>,
}

impl Turn {
    // Match the Android viewer. Reach 90% of a step in about 150 ms.
    // Following a new target preserves the current velocity even on a slow frame.
    fn step(&mut self, dt: f32) -> bool {
        let speed = 26.0;
        let decay = (-dt * speed).exp();
        for i in 0..2 {
            let distance = self.angle[i] - self.target[i];
            let impulse = (self.velocity[i] + speed * distance) * dt;
            self.angle[i] = self.target[i] + (distance + impulse) * decay;
            self.velocity[i] = (self.velocity[i] - speed * impulse) * decay;
            if (self.angle[i] - self.target[i]).abs() < 0.001 && self.velocity[i].abs() < 0.025 {
                self.angle[i] = self.target[i];
                self.velocity[i] = 0.0;
            }
        }
        self.target != self.angle || self.velocity != [0.0; 2]
    }
}

// Slint's normal transform rotates in the screen plane. To turn a physical card
// towards the pointer, rotate about X and Y, then project through a pinhole.
// Invert that map for each output pixel so that the face has no gaps or seams.
struct Projection {
    xx: f32,
    xy: f32,
    yy: f32,
    zx: f32,
    zy: f32,
}

impl Projection {
    fn new([x, y]: [f32; 2], height: f32) -> Self {
        let limit = 14.0f32.to_radians();
        let (sx, cx) = (limit * x).sin_cos();
        let (sy, cy) = (limit * y).sin_cos();
        let distance = height * 3.8;
        Self {
            xx: 1.0 / cx,
            xy: sx * sy / (cx * cy),
            yy: 1.0 / cy,
            zx: sx / (cx * distance),
            zy: sy / (cx * cy * distance),
        }
    }

    #[inline]
    fn source(&self, x: f32, y: f32) -> (f32, f32) {
        let scale = 1.0 / (1.0 + self.zx * x + self.zy * y);
        ((self.xx * x + self.xy * y) * scale, self.yy * y * scale)
    }
}

#[inline]
fn sample(src: &Pixels, x: f32, y: f32) -> Rgba8Pixel {
    let w = src.width() as usize;
    let h = src.height() as usize;
    // Round the source coordinates once to eight fractional bits.
    // Float-to-unsigned casts saturate at zero on the left and top edges.
    let x = ((x * 256.0 + 0.5) as u32).min((w as u32 - 1) << 8);
    let y = ((y * 256.0 + 0.5) as u32).min((h as u32 - 1) << 8);
    let (i, j) = ((x >> 8) as usize, (y >> 8) as usize);
    let (u, v) = (x & 255, y & 255);
    let px = src.as_slice();
    let right = (i + 1).min(w - 1);
    let bottom = (j + 1).min(h - 1) * w;
    let a = px[j * w + i];
    let b = px[j * w + right];
    let c = px[bottom + i];
    let d = px[bottom + right];
    let blend = |a: u8, b: u8, c: u8, d: u8| {
        let top = a as u32 * (256 - u) + b as u32 * u;
        let bottom = c as u32 * (256 - u) + d as u32 * u;
        ((top * (256 - v) + bottom * v + 32768) >> 16) as u8
    };
    Rgba8Pixel::new(
        blend(a.r, b.r, c.r, d.r),
        blend(a.g, b.g, c.g, d.g),
        blend(a.b, b.b, c.b, d.b),
        blend(a.a, b.a, c.a, d.a),
    )
}

fn project(src: &Pixels, tilt: [f32; 2], size: f32, density: f32, rim: Color) -> Pixels {
    // Draw at device resolution. Bound the working set on extremely tall monitors.
    let h = (size * density).clamp(1.0, 1920.0);
    let w = h * 63.0 / 88.0;
    let edge = 2.0 * h / size;
    let radius = w * 0.05;
    let (sx, sy) = (src.width() as f32 / w, src.height() as f32 / h);
    let map = Projection::new(tilt, h);
    // At ±14° the projected corners span at most 1.061w and 1.033h.
    // Include an antialiasing guard and match the face's pixel parity so
    // the center stays fixed when switching between the flat and tilted art.
    let padded = |extent: f32, margin: f32| {
        let pixels = extent.round() as u32;
        pixels + 2 * (extent * margin).ceil().max(2.) as u32
    };
    let width = padded(w, 0.04);
    let height = padded(h, 0.025);
    let mut out = Pixels::new(width, height);
    out.make_mut_slice()
        .par_chunks_mut(width as usize)
        .with_min_len(16)
        .enumerate()
        .for_each(|(j, row)| {
            let y = j as f32 + 0.5 - height as f32 * 0.5;
            for (i, pixel) in row.iter_mut().enumerate() {
                let x = i as f32 + 0.5 - width as f32 * 0.5;
                let (u, v) = map.source(x, y);
                let dx = w * 0.5 - u.abs();
                let dy = h * 0.5 - v.abs();
                let inset = if dx < radius && dy < radius {
                    radius - ((radius - dx).powi(2) + (radius - dy).powi(2)).sqrt()
                } else {
                    dx.min(dy)
                };
                if inset < -0.5 {
                    continue;
                }
                if inset <= edge - 0.5 {
                    let alpha = ((inset + 0.5).min(1.0) * 255.0) as u8;
                    *pixel = Rgba8Pixel::new(rim.red(), rim.green(), rim.blue(), alpha);
                } else {
                    *pixel = sample(src, (u + w * 0.5) * sx - 0.5, (v + h * 0.5) * sy - 0.5);
                    if inset < edge + 0.5 {
                        let t = inset - edge + 0.5;
                        let mix = |a: u8, b: u8| (a as f32 * (1. - t) + b as f32 * t) as u8;
                        *pixel = Rgba8Pixel::new(
                            mix(rim.red(), pixel.r),
                            mix(rim.green(), pixel.g),
                            mix(rim.blue(), pixel.b),
                            mix(255, pixel.a),
                        );
                    }
                }
                // Convert the few translucent edge pixels here so the compositor
                // can use the premultiplied fast path for the entire frame.
                if pixel.a != 255 {
                    let scale = |c: u8| ((c as u16 * pixel.a as u16 + 127) / 255) as u8;
                    pixel.r = scale(pixel.r);
                    pixel.g = scale(pixel.g);
                    pixel.b = scale(pixel.b);
                }
            }
        });
    out
}

pub(super) fn bind(app: &App) {
    let turn = Rc::new(RefCell::new(Turn::default()));
    let (weak, state) = (app.as_weak(), turn.clone());
    app.on_aim_card(move |x, y| {
        let Some(app) = weak.upgrade() else { return };
        if app.get_reduce_motion() || app.get_card_menu() != 5 {
            return;
        }
        let mut state = state.borrow_mut();
        let target = [x.clamp(-1.0, 1.0), y.clamp(-1.0, 1.0)];
        if target != state.target {
            state.target = target;
            if state.last.is_none() {
                state.last = Some(Instant::now());
                app.set_moving_card(true);
                app.window().request_redraw();
            }
        }
    });
    let (weak, state) = (app.as_weak(), turn.clone());
    app.on_reset_card(move || {
        let Some(app) = weak.upgrade() else { return };
        *state.borrow_mut() = Turn::default();
        app.set_moving_card(false);
        app.set_projected_card(Image::default());
        app.set_tilt_x(0.);
        app.set_tilt_y(0.);
    });
    let weak = app.as_weak();
    app.on_frame_card(move |size, rim| {
        let Some(app) = weak.upgrade() else { return };
        if size <= 0. || app.get_card_menu() != 5 || app.get_reduce_motion() {
            return;
        }
        let mut turn = turn.borrow_mut();
        let now = Instant::now();
        if let Some(last) = turn.last {
            let moving = turn.step(now.duration_since(last).as_secs_f32());
            turn.last = moving.then_some(now);
            app.set_moving_card(moving);
        }
        let tilt = turn.angle;
        drop(turn);
        if tilt == [0., 0.] {
            app.set_projected_card(Image::default());
        } else if let Some(src) = app
            .get_detail()
            .art
            .to_rgba8()
            .filter(|p| !p.as_slice().is_empty())
        {
            let frame = project(&src, tilt, size, app.window().scale_factor(), rim);
            app.set_projected_card(Image::from_rgba8_premultiplied(frame));
        }
        app.set_tilt_x(tilt[0]);
        app.set_tilt_y(tilt[1]);
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn spring_responds_in_real_time_at_different_refresh_rates() {
        for hz in [30, 60, 120] {
            let mut turn = Turn {
                target: [1., 0.],
                ..Turn::default()
            };
            for _ in 0..hz / 6 {
                turn.step(1. / hz as f32);
            }
            assert!(turn.angle[0] > 0.9);
            turn.target = [0., 0.];
            for _ in 0..(hz * 2 / 5) {
                turn.step(1. / hz as f32);
            }
            assert_eq!(turn.angle, [0., 0.]);
        }
    }

    #[test]
    fn spring_settles_at_pointer_and_returns_without_overshoot() {
        let mut turn = Turn::default();
        for goal in [1., 0.] {
            turn.target = [goal, -goal];
            for _ in 0..120 {
                let moving = turn.step(1. / 60.);
                assert!((0.0..=1.0).contains(&turn.angle[0]));
                assert_eq!(turn.angle[0], -turn.angle[1]);
                if !moving {
                    break;
                }
            }
            assert_eq!(turn.angle, turn.target);
            assert_eq!(turn.velocity, [0.; 2]);
        }
    }

    #[test]
    fn projection_preserves_center_and_brings_near_edge_forward() {
        let flat = Projection::new([0., 0.], 880.);
        assert_eq!(flat.source(200., 120.), (200., 120.));
        let right = Projection::new([1., 0.], 880.);
        assert_eq!(right.source(0., 0.), (0., 0.));
        assert!(right.source(220., 120.).1 < right.source(-220., 120.).1);
        let down = Projection::new([0., 1.], 880.);
        assert!(down.source(200., 220.).0 < down.source(200., -220.).0);
    }

    #[test]
    fn bilinear_sample_blends_four_pixels_and_clamps_the_edges() {
        let mut src = Pixels::new(2, 2);
        src.make_mut_slice().copy_from_slice(&[
            Rgba8Pixel::new(255, 0, 0, 255),
            Rgba8Pixel::new(0, 255, 0, 255),
            Rgba8Pixel::new(0, 0, 255, 255),
            Rgba8Pixel::new(255, 255, 255, 255),
        ]);
        assert_eq!(sample(&src, 0.5, 0.5), Rgba8Pixel::new(128, 128, 128, 255));
        assert_eq!(sample(&src, -0.2, 1.1), src.as_slice()[2]);
    }

    #[test]
    fn sample_rounds_subpixels_and_preserves_alpha_at_the_border() {
        let mut src = Pixels::new(2, 1);
        src.make_mut_slice()[1] = Rgba8Pixel::new(255, 128, 32, 192);
        assert_eq!(sample(&src, -1., 0.), src.as_slice()[0]);
        assert_eq!(sample(&src, 0.499, 0.), Rgba8Pixel::new(128, 64, 16, 96));
        assert_eq!(sample(&src, 0.999, 0.), src.as_slice()[1]);
        assert_eq!(sample(&src, 2., 1.), src.as_slice()[1]);
    }

    #[test]
    fn fully_tilted_face_stays_inside_its_frame() {
        let mut src = Pixels::new(63, 88);
        let face = Rgba8Pixel::new(4, 5, 6, 255);
        src.make_mut_slice().fill(face);
        // The largest projected extents can occur between the extremes.
        for tilt in [-1., -0.5, 0., 0.5, 1.]
            .into_iter()
            .flat_map(|x| [-1., -0.5, 0., 0.5, 1.].map(|y| [x, y]))
        {
            let frame = project(&src, tilt, 176., 1.5, Color::from_rgb_u8(100, 50, 20));
            let width = frame.width() as usize;
            let height = frame.height() as usize;
            assert_eq!(width % 2, 189 % 2);
            assert_eq!(height % 2, 264 % 2);
            assert!(width * height < 205 * 280);
            assert_eq!(frame.as_slice()[(height / 2) * width + width / 2], face);
            for (j, row) in frame.as_slice().chunks_exact(width).enumerate() {
                assert!(row.iter().all(|p| p.r.max(p.g).max(p.b) <= p.a));
                assert_eq!(row[0].a, 0);
                assert_eq!(row[width - 1].a, 0);
                if j == 0 || j == height - 1 {
                    assert!(row.iter().all(|p| p.a == 0));
                }
            }
        }
    }
}
