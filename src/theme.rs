//! Desktop counterpart of SystemColors.kt. Compute once per preference reload, never per card.
use super::{App, Color, ComponentHandle, Palette};
use material_colors::{
    color::Rgb,
    dynamic_color::{DynamicScheme, Platform, SpecVersion, Variant},
    scheme::Scheme,
};

#[derive(Default)]
pub struct Colors(Option<[Scheme; 2]>, Option<u32>);

pub fn usable_seed(rgb: u32) -> bool {
    // Oklab chroma, using the same grey cutoff as the Compose theme.
    let linear = |v: u8| {
        let c = f64::from(v) / 255.;
        if c <= 0.04045 {
            c / 12.92
        } else {
            ((c + 0.055) / 1.055).powf(2.4)
        }
    };
    let [_, r, g, b] = rgb.to_be_bytes().map(linear);
    let l = (0.41222147 * r + 0.53633254 * g + 0.05144599 * b).cbrt();
    let m = (0.21190350 * r + 0.68069955 * g + 0.10739696 * b).cbrt();
    let s = (0.08830246 * r + 0.28171884 * g + 0.62997870 * b).cbrt();
    (1.97799850 * l - 2.42859221 * m + 0.45059371 * s)
        .hypot(0.02590404 * l + 0.78277177 * m - 0.80867577 * s)
        >= 0.035
}

impl Colors {
    pub fn new(seed: Option<u32>, style: &str) -> Self {
        let variant = match style {
            "NEUTRAL" => Variant::Neutral,
            "VIBRANT" => Variant::Vibrant,
            "EXPRESSIVE" => Variant::Expressive,
            _ => Variant::TonalSpot,
        };
        Self(
            seed.map(|rgb| {
                [false, true].map(|dark| {
                    Scheme::from(DynamicScheme::from_spec(
                        Rgb::from_u32(rgb).into(),
                        variant,
                        dark,
                        None,
                        Platform::Phone,
                        SpecVersion::Spec2025,
                    ))
                })
            }),
            seed,
        )
    }

    pub(super) fn seed(&self) -> Option<u32> {
        self.1
    }

    pub fn swatch(&self, light: bool) -> [Color; 3] {
        if let Some(schemes) = &self.0 {
            let s = &schemes[usize::from(!light)];
            [s.primary, s.secondary, s.primary_container]
                .map(|rgb| Color::from_rgb_u8(rgb.red, rgb.green, rgb.blue))
        } else {
            let rgb = if light {
                [0x087581, 0x2f6fd6, 0xc6f1f3]
            } else {
                [0x5ee0e6, 0x93b9ff, 0x0f4e57]
            };
            rgb.map(|v| Color::from_argb_encoded(0xff000000 | v))
        }
    }

    pub fn apply(&self, a: &App, light: bool, black: bool) {
        let p = a.global::<Palette>();
        p.set_light(light);
        p.set_black(black && !light);
        let c = |rgb: Rgb| Color::from_rgb_u8(rgb.red, rgb.green, rgb.blue);
        let pair = |day: u32, night: u32| {
            Color::from_argb_encoded(0xff000000 | if light { day } else { night })
        };
        if let Some(schemes) = &self.0 {
            let s = &schemes[usize::from(!light)];
            p.set_accent(c(s.primary));
            p.set_on_accent(c(s.on_primary));
            p.set_ink(c(s.on_surface));
            p.set_muted(c(s.on_surface_variant));
            p.set_surface(c(s.surface));
            p.set_bar(c(s.surface_container));
            p.set_panel(c(s.surface_container_high));
            p.set_control(c(s.surface_container_highest));
            p.set_selected(c(s.secondary_container));
            p.set_thumb(c(s.secondary_container));
            p.set_thumb_ink(c(s.on_secondary_container));
            p.set_tile(c(if light {
                s.surface_container_lowest
            } else {
                s.surface_container_high
            }));
            p.set_sky_top(c(s.surface_container_low));
            p.set_sky_bottom(c(if light {
                s.surface_container_low
            } else {
                s.surface_container_lowest
            }));
        } else {
            p.set_accent(pair(0x087581, 0x5ee0e6));
            p.set_on_accent(pair(0xffffff, 0x00323a));
            p.set_surface(pair(0xf7fbff, 0x1a1f2d));
            p.set_ink(pair(0x1c2742, 0xeef2fb));
            p.set_muted(pair(0x4f5b74, 0xb4bdd2));
            p.set_bar(pair(0xedf4fb, 0x232836));
            p.set_panel(pair(0xe8eef5, 0x232836));
            p.set_control(pair(0xe0e7ee, 0x2d3241));
            p.set_selected(pair(0xc6f1f3, 0x0f4e57));
            p.set_thumb(pair(0xffffff, 0x3e4868));
            p.set_thumb_ink(p.get_accent());
            p.set_tile(pair(0xffffff, 0x232836));
            p.set_sky_top(pair(0xf4f9fe, 0x1e2331));
            p.set_sky_bottom(pair(0xe4ebf2, 0x171b28));
        }
        if p.get_black() {
            let black = pair(0, 0);
            p.set_surface(black);
            p.set_sky_top(black);
            p.set_sky_bottom(black);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn grey_system_accents_yield_to_the_theme_color() {
        assert!(!usable_seed(0x86888b));
        assert!(usable_seed(0x0061a4));
        for style in ["TONAL_SPOT", "VIBRANT", "EXPRESSIVE", "NEUTRAL"] {
            let [light, dark] = Colors::new(Some(0x6750a4), style).0.unwrap();
            assert!(light.surface.red > light.on_surface.red);
            assert!(dark.surface.red < dark.on_surface.red);
        }
    }
}
