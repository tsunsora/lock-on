//! Desktop counterpart of SystemColors.kt. Compute once per preference reload, never per card.
use super::{App, Color, ComponentHandle, Palette};
use material_colors::{
    color::Rgb,
    dynamic_color::{DynamicScheme, Platform, SpecVersion, Variant},
    scheme::Scheme,
};

#[derive(Default)]
pub struct Colors(Option<[Scheme; 2]>, Option<u32>);

pub fn system_colors(prefs: &serde_json::Value) -> bool {
    prefs["settings.systemColors"] == "true"
}

pub fn theme_color(prefs: &serde_json::Value) -> &str {
    prefs["settings.themeColor"].as_str().unwrap_or_default()
}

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
    pub fn from_preferences(
        prefs: &serde_json::Value,
        system_accent: impl FnOnce() -> Option<u32>,
    ) -> Self {
        let seed = system_colors(prefs)
            .then(system_accent)
            .flatten()
            .or_else(|| u32::from_str_radix(theme_color(prefs), 16).ok());
        Self::new(
            seed,
            prefs["settings.colorStyle"].as_str().unwrap_or_default(),
        )
    }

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
                [0x2257cf, 0x56657f, 0xd2e1ff]
            } else {
                [0x99c8ff, 0xb7c6e2, 0x233f6e]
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
            p.set_fill(c(s.primary));
            p.set_on_fill(c(s.on_primary));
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
            let [accent, _, selected] = self.swatch(light);
            p.set_accent(accent);
            // Bright blue controls need dark labels in Twilight.
            p.set_fill(pair(0x2257cf, 0x65a4ff));
            p.set_on_fill(pair(0xffffff, 0x081b36));
            // Neutrals lean toward the blue accent so greys and highlights read as one set.
            p.set_surface(pair(0xf5f7fb, 0x14171d));
            p.set_ink(pair(0x1a2130, 0xf1f4fa));
            p.set_muted(pair(0x515b6d, 0xb3bccb));
            p.set_bar(pair(0xedf1f7, 0x1f242d));
            p.set_panel(pair(0xffffff, 0x1f242d));
            p.set_control(pair(0xe6ebf3, 0x2e3541));
            p.set_selected(selected);
            p.set_thumb(if light {
                Color::from_rgb_u8(255, 255, 255)
            } else {
                selected
            });
            p.set_thumb_ink(accent);
            p.set_tile(pair(0xffffff, 0x1f242d));
            p.set_sky_top(pair(0xf8fafd, 0x191d24));
            p.set_sky_bottom(pair(0xe9eef6, 0x10131a));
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
    fn system_colors_are_opt_in_and_fall_back_to_the_saved_swatch() {
        use serde_json::json;
        let seed = |prefs, accent| Colors::from_preferences(&prefs, || accent).seed();
        let system = Some(0x0061a4);
        assert_eq!(seed(json!({}), system), None);
        let mut prefs = json!({"settings.systemColors":"false","settings.themeColor":""});
        assert_eq!(seed(prefs.clone(), system), None);
        prefs["settings.themeColor"] = json!("6750A4");
        assert_eq!(seed(prefs.clone(), system), Some(0x6750a4));
        prefs["settings.systemColors"] = json!("true");
        assert_eq!(seed(prefs.clone(), system), system);
        assert_eq!(seed(prefs.clone(), None), Some(0x6750a4));
        prefs["settings.themeColor"] = json!("");
        assert_eq!(seed(prefs, None), None);
    }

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
