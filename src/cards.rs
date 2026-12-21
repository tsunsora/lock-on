//! Card browser presentation and live filters. Keep gallery actions separate from deck edits.
use super::*;
use ui::{Ability, CardStrip};

const TYPE_LABELS: [&str; 10] = [
    "",
    "Unit",
    "Pilot",
    "Command",
    "Base",
    "Resource",
    "Unit token",
    "Base token",
    "EX Base",
    "EX Resource",
];

// Normalize only presentation. Imported text also feeds rules and search.
fn readable_effect(raw: &str) -> String {
    let mut text = String::with_capacity(raw.len());
    let mut previous = None;
    for ch in raw.chars() {
        if matches!(previous, Some('】' | ']' | '>'))
            && (ch.is_alphanumeric() || matches!(ch, '【' | '[' | '<' | '('))
        {
            text.push(' ');
        }
        text.push(ch);
        previous = Some(ch);
    }
    text
}

fn abilities(raw: &str) -> Vec<Ability> {
    if raw.trim() == "-" {
        return Vec::new();
    }
    raw.lines()
        .map(str::trim)
        .filter(|line| !line.is_empty())
        .map(ability)
        .collect()
}

// Only promote prefixes. Inline keywords and bracketed card names are part
// of the sentence, and an incomplete prefix must remain readable as text.
fn ability(mut body: &str) -> Ability {
    let mut titles = Vec::new();
    while let Some((tag, rest)) = body.strip_prefix('【').and_then(|s| s.split_once('】')) {
        if tag.trim().is_empty() || tag.contains('【') {
            break;
        }
        titles.push(tag.trim());
        body = rest.trim_start();
    }
    let limit = if titles.len() > 1 && titles.last() == Some(&"Once per Turn") {
        titles.pop().unwrap()
    } else {
        ""
    };
    if let Some((keyword, rest)) = body.strip_prefix('<').and_then(|s| s.split_once('>'))
        && !keyword.trim().is_empty()
        && !keyword.contains('<')
    {
        titles.push(keyword.trim());
        body = rest.trim_start();
        if let Some(reminder) = body.strip_prefix('(').and_then(|s| s.strip_suffix(')'))
            && !reminder.contains(['(', ')'])
        {
            body = reminder;
        }
    }
    // Keep combined costs such as "①, rest 1 Unit：" together in the body.
    let mut cost = String::new();
    if !titles.is_empty()
        && let Some(n @ '①'..='⑳') = body.chars().next()
        && let Some(rest) = body[n.len_utf8()..].trim_start().strip_prefix(['：', ':'])
        && !rest.trim().is_empty()
    {
        cost = (n as u32 - '①' as u32 + 1).to_string();
        body = rest.trim_start();
    }
    Ability {
        title: titles.join(" · ").replace(['･', '・'], " · ").into(),
        limit: limit.into(),
        cost: cost.into(),
        body: readable_effect(body).into(),
    }
}

#[cfg(test)]
mod display_tests {
    #[test]
    fn sumo_silver_type_separates_timing_limit_and_cost() {
        let rows = super::abilities(
            "<Blocker> (Rest this Unit to change the attack target to it.)\n\
             【Activate･Action】【Once per Turn】①：Choose 1 of your damaged (Dianna Counter) Units. It recovers 1 HP.",
        );
        assert_eq!(rows.len(), 2);
        assert_eq!(rows[0].title, "Blocker");
        assert_eq!(
            rows[0].body,
            "Rest this Unit to change the attack target to it."
        );
        assert_eq!(rows[1].title, "Activate · Action");
        assert_eq!(rows[1].limit, "Once per Turn");
        assert_eq!(rows[1].cost, "1");
        assert_eq!(
            rows[1].body,
            "Choose 1 of your damaged (Dianna Counter) Units. It recovers 1 HP."
        );
    }

    #[test]
    fn clauses_inline_references_and_nonstandard_text_survive() {
        let rows = super::abilities(
            "【During Link】【Activate・Main】【Once per Turn】①, rest 1 Unit：Choose one.\r\n\r\n\
             ■Deploy 1 [Gundam] Unit token. It gains <Blocker>.\n(Rest it.)\n【unfinished",
        );
        assert_eq!(rows.len(), 4);
        assert_eq!(rows[0].title, "During Link · Activate · Main");
        assert_eq!(rows[0].limit, "Once per Turn");
        assert!(rows[0].cost.is_empty());
        assert_eq!(rows[0].body, "①, rest 1 Unit：Choose one.");
        assert_eq!(
            rows[1].body,
            "■Deploy 1 [Gundam] Unit token. It gains <Blocker>."
        );
        assert_eq!(rows[2].body, "(Rest it.)");
        assert_eq!(rows[3].body, "【unfinished");
        assert!(super::abilities(" - ").is_empty());
    }

    #[test]
    fn adjacent_effect_keywords_keep_punctuation_and_line_breaks() {
        let raw = "【Deploy】【Once per Turn】Choose [Clan].\n<Blocker>(Rest.) 【End】, then draw.";
        assert_eq!(
            super::readable_effect(raw),
            "【Deploy】 【Once per Turn】 Choose [Clan].\n<Blocker> (Rest.) 【End】, then draw."
        );
    }
}

impl Card {
    pub(super) fn browser_tile(&self, art: Image) -> Tile {
        let number = |n: Option<i32>| n.map(|v| v.to_string().into()).unwrap_or_default();
        let colors = self
            .colors
            .iter()
            .filter_map(|v| match v.as_str() {
                "BLUE" => Some("Blue"),
                "GREEN" => Some("Green"),
                "RED" => Some("Red"),
                "WHITE" => Some("White"),
                "PURPLE" => Some("Purple"),
                _ => None,
            })
            .collect::<Vec<_>>()
            .join("/");
        let kind = TYPES
            .iter()
            .position(|t| *t == self.kind)
            .map(|i| TYPE_LABELS[i])
            .unwrap_or(&self.kind);
        Tile {
            id: self.card_number.as_str().into(),
            title: self.name.as_str().into(),
            kind: kind.into(),
            colors: colors.into(),
            cost: number(self.cost),
            level: number(self.level),
            ap: number(self.ap),
            hp: number(self.hp),
            tint: tint(self.colors.first().map_or("", String::as_str)),
            filled: art.size().width > 0,
            art,
            ..Default::default()
        }
    }
}

fn toggle(filter: &mut String, value: &str) {
    let mut parts: Vec<_> = filter.split(',').filter(|s| !s.is_empty()).collect();
    if let Some(i) = parts.iter().position(|s| *s == value) {
        parts.remove(i);
    } else {
        parts.push(value);
    }
    *filter = parts.join(",");
}

fn choices<'a>(values: impl Iterator<Item = &'a str>, filter: &str) -> ModelRc<OptionRow> {
    items(
        values
            .map(|value| {
                row(
                    value,
                    if !filter.is_empty() && matches_value(filter, value) {
                        "checked"
                    } else {
                        ""
                    },
                )
            })
            .collect(),
    )
}

fn caption(filter: &str) -> slint::SharedString {
    let mut parts = filter.split(',');
    let first = parts.next().unwrap_or_default();
    match parts.count() {
        0 => first.into(),
        n => format!("{first} +{n}").into(),
    }
}

impl State {
    /// Keep the selection in Cards independent of the currently open deck and its chosen printing.
    pub(super) fn show_browser_card(&self, a: &App, c: &Card, index: usize) {
        let index = index % c.variants.len().max(1);
        let key = c.variants.get(index).map(|variant| &variant.1);
        let mut images = Batch::default();
        a.set_detail(c.browser_tile(images.image(self, key, Slot::Face)));
        a.set_detail_thumbnail(
            key.filter(|_| self.catalog.art)
                .and_then(|k| self.images.borrow_mut().cached(k, art::Kind::Preview))
                .unwrap_or_default(),
        );
        a.set_print_index(index as i32);
        a.set_print_count(c.variants.len() as i32);
        a.set_card_abilities(items(abilities(c.display())));
        a.set_card_errata(if c.corrected_text.is_some() {
            format!(
                "Shows corrected text. Printed: {}",
                readable_effect(&c.text)
            )
            .into()
        } else {
            Default::default()
        });
        a.set_card_numbers(items(
            [
                ("Cost", c.cost),
                ("Level", c.level),
                ("AP", c.ap),
                ("HP", c.hp),
            ]
            .into_iter()
            .filter_map(|(label, value)| value.map(|v| row(label, &v.to_string())))
            .collect(),
        ));
        let set = [c.set_code.as_str(), &c.rarity]
            .into_iter()
            .filter(|v| !v.is_empty())
            .collect::<Vec<_>>()
            .join(" · ");
        let reprint = c
            .variants
            .get(index)
            .and_then(|(id, _)| self.catalog.printing_labels.get(id))
            .and_then(|name| name.strip_prefix("Reprint: "))
            .unwrap_or_default();
        a.set_card_metadata(items(
            [
                ("Traits", c.traits.join(", ")),
                ("Zones", c.zones.join(", ")),
                ("Link", c.link.clone().unwrap_or_default()),
                ("Set", set),
                ("Reprint", reprint.to_owned()),
            ]
            .into_iter()
            .filter(|(_, v)| !v.is_empty())
            .map(|(label, v)| row(label, &v))
            .collect(),
        ));
        a.set_card_prints(items(
            c.variants
                .iter()
                .filter(|_| c.variants.len() > 1)
                .enumerate()
                .map(|(i, (id, key))| {
                    let mut tile = c.browser_tile(images.image(self, Some(key), Slot::Printing(i)));
                    let label = self
                        .catalog
                        .printing_labels
                        .get(id)
                        .filter(|s| !s.is_empty())
                        .unwrap_or(id)
                        .as_str();
                    tile.caption = label.into();
                    // Keep the full edition accessible even in the narrow art rail.
                    tile.tag = if label.starts_with("Reprint: ") {
                        "Reprint"
                    } else {
                        label
                    }
                    .into();
                    tile
                })
                .collect(),
        ));
        self.detail_art(a, images);
    }

    pub(super) fn card_controls(&self, a: &App, deck_colors: &BTreeSet<&str>) {
        let editing = a.get_screen() == 2;
        a.set_card_sort(self.browsing_order as i32);
        a.set_deck_colors(
            COLORS
                .iter()
                .enumerate()
                .filter(|(_, c)| deck_colors.contains(**c))
                .fold(0, |mask, (index, _)| mask | (1 << index)),
        );
        let options = self.catalog.filter_options(editing);
        let mut kinds = 0;
        for kind in &options.kinds {
            if let Some(i) = TYPES.iter().position(|&t| t == kind.as_str()) {
                kinds |= 1 << i;
            }
        }
        a.set_card_types(kinds);
        if !editing && a.get_show_detail() && self.catalog.card(&a.get_detail().id).is_none() {
            if let Some(c) = self.catalog.cards.iter().min_by_key(|c| &c.card_number) {
                self.show_browser_card(a, c, 0);
            } else {
                self.detail_art(a, Batch::default());
                a.set_detail(Tile::default());
            }
        }
        if !a.get_show_filters() {
            return;
        }
        let [set, rarity, level, cost, ap, hp, traits] = &self.filters;
        a.set_card_sets(choices(options.sets.iter().map(String::as_str), set));
        a.set_card_rarities(choices(options.rarities.iter().map(String::as_str), rarity));
        a.set_card_set_caption(caption(set));
        a.set_card_rarity_caption(caption(rarity));
        if a.get_card_trait().as_str() != traits {
            a.set_card_trait(traits.as_str().into());
        }
        let strip = |label: &str, labels: &[String], filter: &str| CardStrip {
            title: label.into(),
            cells: choices(labels.iter().map(String::as_str), filter),
        };
        let [levels, costs, aps, hps] = &options.stats;
        a.set_card_strips(items(vec![
            strip("Level", levels, level),
            strip("Cost", costs, cost),
            strip("AP", aps, ap),
            strip("HP", hps, hp),
        ]));
    }

    pub(super) fn pick_stat(&mut self, a: &App, field: i32, anchor: i32, to: i32, dragged: bool) {
        let Some(strip) = a.get_card_strips().row_data(field as usize) else {
            return;
        };
        let first = anchor.min(to) as usize;
        let last = anchor.max(to) as usize;
        if last >= strip.cells.row_count() {
            return;
        }
        let filter = &mut self.filters[field as usize + 2];
        // A drag back to its anchor replaces the range with just that number.
        if first == last && !dragged {
            toggle(filter, &strip.cells.row_data(first).unwrap().label);
        } else {
            *filter = (first..=last)
                .map(|i| strip.cells.row_data(i).unwrap().label.to_string())
                .collect::<Vec<_>>()
                .join(",");
        }
        self.render_results(a, 0.);
    }

    pub(super) fn card_action(&mut self, a: &App, command: &str, i: usize) {
        match command {
            "filters" => {
                a.invoke_toggle_filters();
                self.card_controls(a, &rules::colors(self.deck(), &self.catalog));
                self.move_grid(a, -1);
                return;
            }
            "card-sort" if i < 7 => self.browsing_order = i,
            "card-trait" => self.filters[6] = a.get_card_trait().to_string(),
            "card-set" | "card-rarity" => {
                let rarity = command == "card-rarity";
                let options = if rarity {
                    a.get_card_rarities()
                } else {
                    a.get_card_sets()
                };
                if let Some(value) = options.row_data(i) {
                    toggle(&mut self.filters[usize::from(rarity)], &value.label);
                }
            }
            "deck-colors" => {
                self.only = !self.only;
                a.set_color_index(0);
            }
            "colors" if i < COLORS.len() => {
                let selected =
                    a.get_color_index() | if self.only { a.get_deck_colors() } else { 0 };
                self.only = false;
                a.set_color_index(if i == 0 { 0 } else { selected ^ (1 << i) });
            }
            "types" if i < TYPES.len() => {
                a.set_type_index(if i == 0 {
                    0
                } else {
                    a.get_type_index() ^ (1 << i)
                });
            }
            "clear" => {
                self.only = false;
                self.browsing_order = a.get_default_sort() as usize;
                self.filters = Default::default();
                a.set_color_index(0);
                a.set_type_index(0);
            }
            _ => return,
        }
        self.render_results(a, 0.);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn multi_select_and_clear_individual_values() {
        let mut selected = String::new();
        for value in ["ST01", "ST02", "ST03", "ST02"] {
            toggle(&mut selected, value);
        }
        assert_eq!(selected, "ST01,ST03");
        assert_eq!(caption(""), "");
        assert_eq!(caption("ST01"), "ST01");
        assert_eq!(caption(&selected), "ST01 +1");
        assert_eq!(
            choices(["ST01", "ST02", "ST03"].into_iter(), &selected)
                .row_data(1)
                .unwrap()
                .action,
            ""
        );
    }
}
