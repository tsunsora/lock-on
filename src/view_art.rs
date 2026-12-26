//! Artwork for the current page and the independently changeable card details.
//! Keep images and models on the UI thread. Only pixel decoding runs on workers.
use super::*;
use std::collections::VecDeque;

pub(super) enum Slot {
    Cover(usize),
    Tour(usize),
    Banner,
    Row(usize),
    Face,
    Printing(usize),
}

impl Slot {
    fn kind(&self, state: &State) -> art::Kind {
        match self {
            Self::Cover(_) if !state.prefs.grid => art::Kind::Cover,
            Self::Face => art::Kind::Full,
            _ => art::Kind::Preview,
        }
    }

    fn cached(&self, cache: &mut art::Cache, state: &State, key: &str) -> Option<Image> {
        let scale = state.panels.scale * state.catalog.scale;
        match self {
            Self::Row(_) if !state.prefs.deck_grid => cache.thumbnail(key, 30. * scale),
            Self::Printing(_) => cache.thumbnail(key, 56. * scale),
            _ => cache.cached(key, self.kind(state)),
        }
    }

    fn apply(self, a: &App, image: Image) {
        let (model, index) = match self {
            Self::Cover(i) => (a.get_library_cards(), i),
            Self::Tour(i) => (a.get_tour_cards(), i),
            Self::Row(i) => (a.get_rows(), i),
            Self::Printing(i) => (a.get_card_prints(), i),
            Self::Banner => return a.set_deck_cover(image),
            Self::Face => {
                let mut tile = a.get_detail();
                tile.art = image;
                tile.filled = true;
                a.set_detail(tile);
                // A card may already be held still at an angle when the full
                // image replaces its thumbnail. Moving cards redraw naturally.
                if a.get_card_menu() == 5 && !a.get_moving_card() {
                    a.invoke_draw_card();
                }
                return;
            }
        };
        if let Some(mut tile) = model.row_data(index) {
            tile.art = image;
            tile.filled = true;
            model.set_row_data(index, tile);
        }
    }
}

// Limit each request to a few rows so a large library can paint progressively
// and cancelling a search doesn't leave a backlog of stale decodes.
const CHUNK: usize = 24;

#[derive(Default)]
pub(super) struct Batch {
    jobs: VecDeque<(String, Slot)>,
    pending: Option<art::Pending>,
}

impl Batch {
    pub fn image(&mut self, state: &State, key: Option<&String>, slot: Slot) -> Image {
        let Some(key) = key.filter(|_| state.catalog.art) else {
            return Image::default();
        };
        let mut cache = state.images.borrow_mut();
        let full = matches!(slot, Slot::Face);
        if let Some(image) = slot.cached(&mut cache, state, key) {
            return image;
        }
        self.jobs.push_back((key.clone(), slot));
        if full {
            cache.cached(key, art::Kind::Preview).unwrap_or_default()
        } else {
            Image::default()
        }
    }

    fn start(&mut self, state: &State) -> bool {
        if self.jobs.is_empty() {
            return false;
        }
        // A selected face is queued before the strip of printings. The full
        // request therefore also supplies the selected printing's thumbnail.
        let keys = self
            .jobs
            .iter()
            .take(CHUNK)
            .map(|(k, s)| (k, s.kind(state)));
        self.pending = Some(state.images.borrow_mut().request(&state.art_dir, keys));
        true
    }

    fn drain(&mut self, state: &State, a: &App) -> bool {
        let Some(pending) = &self.pending else {
            return false;
        };
        let mut cache = state.images.borrow_mut();
        if !cache.drain(pending) {
            return true;
        }
        self.pending = None;
        // Missing files retain the placeholder. Each job is consumed once.
        for (key, slot) in self.jobs.drain(..CHUNK.min(self.jobs.len())) {
            if let Some(image) = slot.cached(&mut cache, state, &key) {
                if matches!(slot, Slot::Face) {
                    a.set_detail_thumbnail(
                        cache.cached(&key, art::Kind::Preview).unwrap_or_default(),
                    );
                }
                slot.apply(a, image);
            }
        }
        drop(cache);
        self.start(state)
    }
}

impl State {
    // While the library is idle, prepare one screen of small images, with
    // the likely deck first. Only the cache receives these speculative jobs.
    pub(super) fn prepare_editor(&self, a: &App, id: &str) {
        if !self.catalog.art || a.get_screen() != 0 {
            return;
        }
        let Some(record) = self.lib.decks.iter().find(|r| r.id == id) else {
            return;
        };
        self.drain_warmup(a, true);
        let deck = &record.deck;
        let rows = self.editor_rows(deck);
        let entries = rows.iter().take(16).filter_map(|e| {
            let card = self.catalog.card(&e.card_number)?;
            Some((card, e.section == "CONSIDERING"))
        });
        let colors = rules::colors(deck, &self.catalog);
        let restrict = self.catalog.auto_colors
            && !colors.is_empty()
            && colors.len() >= self.catalog.rules.max_colors;
        let results = self
            .catalog
            .by_release
            .iter()
            .map(|&i| &self.catalog.cards[i])
            .filter(|c| {
                c.playable()
                    && c.kind != "RESOURCE"
                    && (!restrict || c.colors.iter().all(|v| colors.contains(v.as_str())))
            })
            .take(if a.get_default_sort() == 0 { 20 } else { 0 })
            .map(|c| (c, false));
        let keys = entries.chain(results).filter_map(|(c, side)| {
            let print = self.preferred_in(c, deck, side);
            c.variants
                .get(print)
                .map(|v| &v.1)
                .or(c.art.as_ref())
                .map(|key| (key, art::Kind::Preview))
        });
        let pending = self.images.borrow_mut().request(&self.art_dir, keys);
        self.editor_warmup.replace(Some(pending));
        a.set_warming(true);
    }

    pub(super) fn drain_warmup(&self, a: &App, cancel: bool) {
        let mut request = self.editor_warmup.borrow_mut();
        if let Some(pending) = request.as_ref()
            && (self.images.borrow_mut().drain(pending) || cancel)
        {
            *request = None;
            a.set_warming(false);
        }
    }

    // Replacing a model replaces its receiver, so a late result cannot be
    // delivered to a reused index after navigation or a printing change.
    pub(super) fn page_art(&self, a: &App, mut batch: Batch) {
        a.set_page_loading(batch.start(self));
        self.page_images.replace(batch);
    }

    // List rows use small thumbnails. On a layout switch, keep the deck
    // model and its scroll anchor, but bind the image size for the new view.
    pub(super) fn refresh_deck_art(&self, a: &App) {
        if !self.catalog.art || a.get_screen() != 2 {
            return;
        }
        let deck = self.deck();
        let rows = a.get_rows();
        let mut images = Batch::default();
        if a.get_page_loading() && a.get_deck_cover().size().width == 0 {
            a.set_deck_cover(images.image(
                self,
                self.cover(deck).and_then(|c| self.art_key(c, deck)),
                Slot::Banner,
            ));
        }
        for (i, mut tile) in rows.iter().enumerate() {
            let Some(c) = self.catalog.card(&tile.id) else {
                continue;
            };
            let print = self.preferred_in(c, deck, tile.in_side);
            let key = c.variants.get(print).map(|v| &v.1).or(c.art.as_ref());
            let image = images.image(self, key, Slot::Row(i));
            // Keep a displayed thumbnail while fetching an evicted preview.
            if image.size().width > 0 && image != tile.art {
                tile.art = image;
                tile.filled = true;
                rows.set_row_data(i, tile);
            }
        }
        self.page_art(a, images);
    }

    pub(super) fn detail_art(&self, a: &App, mut batch: Batch) {
        a.set_detail_loading(batch.start(self));
        self.detail_images.replace(batch);
    }

    // The tour stays open while the page behind it changes. Give it a
    // separate receiver so navigation cannot cancel its three illustrations.
    pub(super) fn tour_art(&self, a: &App, open: bool) {
        let mut batch = Batch::default();
        let mut cards = Vec::new();
        if open {
            for (i, card) in self.sample_cards().into_iter().cycle().take(3).enumerate() {
                let image = batch.image(self, self.art_key(card, self.deck()), Slot::Tour(i));
                cards.push(self.tile_with_art(card, None, image));
            }
            cards.resize_with(3, Tile::default);
        }
        a.set_tour_cards(items(cards));
        a.set_tour_loading(batch.start(self));
        self.tour_images.replace(batch);
    }

    pub(super) fn drain_view_art(&self, a: &App) {
        if a.get_tour_loading() {
            a.set_tour_loading(self.tour_images.borrow_mut().drain(self, a));
        }
        if a.get_detail_loading() {
            a.set_detail_loading(self.detail_images.borrow_mut().drain(self, a));
        }
        if a.get_page_loading() {
            a.set_page_loading(self.page_images.borrow_mut().drain(self, a));
        }
    }

    // --verify runs without the UI timer. Exercise real worker completions
    // after replacing both the page and the selected printing in flight.
    pub(super) fn verify_view_art(&mut self, a: &App) {
        let finish = |state: &State| {
            let started = std::time::Instant::now();
            while a.get_page_loading() || a.get_detail_loading() {
                assert!(
                    started.elapsed() < Duration::from_secs(15),
                    "View artwork timed out"
                );
                state.drain_view_art(a);
                std::thread::sleep(Duration::from_millis(2));
            }
        };
        self.navigate(a, 0);
        self.open(a, "prototype-0");
        self.navigate(a, 0);
        finish(self);
        for tile in a.get_library_cards().iter() {
            let deck = &self
                .lib
                .decks
                .iter()
                .find(|r| r.id == tile.id.as_str())
                .unwrap()
                .deck;
            let key = self.cover(deck).and_then(|c| self.art_key(c, deck));
            if self.catalog.art && key.is_some_and(|k| self.art_dir.join(k).is_file()) {
                assert!(tile.filled && tile.art.size().width > 0);
            }
        }
        self.open(a, "prototype-0");
        finish(self);
        let rows = a.get_rows();
        let widths: Vec<_> = rows.iter().map(|tile| tile.art.size().width).collect();
        self.act(a, "toggle-view", 0).unwrap();
        finish(self);
        assert!(rows == a.get_rows());
        if 30. * self.panels.scale * self.catalog.scale <= 72. {
            assert!(rows.iter().all(|tile| tile.art.size().width <= 72));
        }
        self.act(a, "toggle-view", 0).unwrap();
        finish(self);
        assert!(rows == a.get_rows());
        assert!(rows.iter().map(|tile| tile.art.size().width).eq(widths));
        self.navigate(a, 1);
        if let Some(card) = self.catalog.cards.iter().find(|c| c.variants.len() >= 2) {
            self.show_browser_card(a, card, 0);
            self.show_browser_card(a, card, 1);
            finish(self);
            let detail = a.get_detail();
            assert_eq!(detail.id, card.card_number);
            assert_eq!(a.get_print_index(), 1);
            let expected = self.art(Some(&card.variants[1].1), true);
            assert_eq!(detail.art.size(), expected.size());
            if detail.filled {
                assert_eq!(
                    detail.art.to_rgba8().unwrap().as_bytes(),
                    expected.to_rgba8().unwrap().as_bytes()
                );
            }
        }
    }
}
