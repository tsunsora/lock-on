//! The scroll view owns pixel movement. Only crossing a row boundary changes the model.
use super::*;

#[derive(Default)]
pub(super) struct Grid {
    pub results: Vec<usize>,
    layout: Layout,
    window: std::ops::Range<usize>,
    pending: Option<art::Pending>,
    preview: Option<(String, art::Pending)>,
    requested: usize,
    // Keep absolute result positions here. A scrolled-out slot may already
    // contain another card when the background decoder finishes.
    missing: Vec<(usize, String)>,
}

impl Grid {
    pub fn reset(&mut self, a: &App) {
        a.invoke_cancel_return();
        a.set_preview_slot(-1);
        self.results.clear();
        self.window = 0..0;
        self.missing.clear();
        self.requested = 0;
        self.pending = None;
        self.preview = None;
        a.set_grid_loading(false);
        self.layout = Layout::default();
        a.set_scroll_y(0.);
        a.set_top_row(0);
    }

    fn replace_window(&mut self, next: std::ops::Range<usize>) -> std::ops::Range<usize> {
        let old = std::mem::replace(&mut self.window, next);
        // Pending work is a prefix. Only surviving entries from that prefix
        // have already been requested. Newly visible slots need their own batch.
        let mut left = self.requested;
        self.requested = 0;
        self.missing.retain(|(position, _)| {
            let keep = old.contains(position) && self.window.contains(position);
            if left > 0 {
                left -= 1;
                if keep {
                    self.requested += 1;
                }
            }
            keep
        });
        // A jump, search or tab change may replace the entire request. Let
        // the next viewport start work immediately, even before the next tick.
        if self.requested == 0 {
            self.pending = None;
        }
        old
    }

    fn prioritize(&mut self, visible: std::ops::Range<usize>) {
        if self.pending.is_some() {
            let (active, waiting) = self.missing.split_at(self.requested);
            if active.iter().any(|(i, _)| visible.contains(i))
                || !waiting.iter().any(|(i, _)| visible.contains(i))
            {
                return;
            }
            // Only offscreen work remains in flight and a newly exposed
            // row needs images. Return those jobs to the back of the queue.
            self.pending = None;
            self.requested = 0;
        }
        self.missing.sort_by_key(|(i, _)| !visible.contains(i));
    }

    fn request(&mut self, state: &State, a: &App) {
        if !self.missing.is_empty() {
            let first = a.get_top_row().max(0) as usize;
            let end =
                ((-a.get_scroll_y() + self.layout.viewport) / self.layout.pitch).ceil() as usize;
            self.prioritize(first * self.layout.columns..end * self.layout.columns);
        }
        if self.pending.is_some() {
            return;
        }
        self.requested = 0;
        if !self.missing.is_empty() {
            self.requested = self.missing.len().min(64);
            self.pending = Some(
                state.images.borrow_mut().request(
                    &state.art_dir,
                    self.missing[..self.requested]
                        .iter()
                        .map(|(_, key)| (key, art::Kind::Preview)),
                ),
            );
        }
        a.set_grid_loading(self.pending.is_some() || self.preview.is_some());
    }
}

#[derive(Default, Clone, Copy, PartialEq)]
struct Layout {
    columns: usize,
    pitch: f32,
    viewport: f32,
    pool_height: f32,
}

impl Layout {
    fn read(a: &App) -> Self {
        Self {
            columns: a.get_card_columns().max(1) as usize,
            pitch: a.get_pitch().max(1.),
            viewport: a.get_card_viewport().max(1.),
            pool_height: a.get_card_area().max(60.),
        }
    }
    fn max_scroll(self, count: usize) -> f32 {
        if count == 0 {
            0.
        } else {
            // Keep the last tile above the Back to top button.
            (count.div_ceil(self.columns) as f32 * self.pitch + 52. - self.viewport).max(0.)
        }
    }
    fn capacity(self, count: usize) -> usize {
        // Keep enough tiles for the closed drawer plus partial and spare rows.
        (((self.pool_height / self.pitch).ceil() as usize + 3) * self.columns).min(count)
    }
    fn position(self, a: &App, count: usize, distance: f32) -> i32 {
        let limit = self.max_scroll(count);
        let distance = distance.clamp(0., limit);
        let steps = limit / (self.page_rows() as f32 * self.pitch);
        a.set_pages(steps.ceil() as i32 + 1);
        if a.get_scroll_y() != -distance {
            a.set_scroll_y(-distance);
        }
        (distance / self.pitch).floor() as i32
    }
    fn page_rows(self) -> usize {
        ((self.viewport / self.pitch).floor() as usize).max(1)
    }
}

impl State {
    fn grid_art(&self, a: &App, cache: &mut art::Cache, key: &str) -> Option<Image> {
        if a.get_card_list() {
            cache.thumbnail(key, 48. * self.panels.scale * self.catalog.scale)
        } else {
            cache.cached(key, art::Kind::Preview)
        }
    }

    pub(super) fn turn_grid(&self, a: &App, page: i32) {
        let layout = Layout::read(a);
        self.scroll_to(a, page as f32 * layout.page_rows() as f32 * layout.pitch);
    }

    pub(super) fn scroll_to(&self, a: &App, distance: f32) {
        a.invoke_cancel_return();
        a.set_preview_slot(-1);
        let layout = Layout::read(a);
        let mut grid = self.grid.borrow_mut();
        let top = layout.position(a, grid.results.len(), distance);
        grid.window = 0..0;
        grid.layout = layout;
        drop(grid);
        self.move_grid(a, top);
    }

    pub(super) fn move_grid(&self, a: &App, top: i32) {
        if !matches!(a.get_screen(), 1 | 2) {
            return;
        }
        let mut grid = self.grid.borrow_mut();
        let layout = Layout::read(a);
        let cols = layout.columns;
        let top = if grid.layout == layout {
            top
        } else if grid.layout.columns == cols
            && grid.layout.pitch == layout.pitch
            && grid.layout.pool_height == layout.pool_height
        {
            // Only the drawer moved. Keep the current tiles and in-flight art.
            // Near the bottom, clamp scroll as the last rows come into view.
            grid.layout = layout;
            layout.position(a, grid.results.len(), -a.get_scroll_y())
        } else {
            // A resize, side panel or grid/list change may alter both axes.
            // Anchor the first visible card instead of reusing the old pixel offset.
            let first = a.get_top_row().max(0) as usize * grid.layout.columns;
            let offset = if cols == grid.layout.columns && layout.pitch == grid.layout.pitch {
                -a.get_scroll_y()
            } else {
                (first / cols) as f32 * layout.pitch
            };
            drop(grid);
            self.scroll_to(a, offset);
            return;
        };
        if top < 0 {
            return;
        }
        let last = (layout.max_scroll(grid.results.len()) / layout.pitch).floor() as usize;
        let top = (top as usize).min(last);
        a.set_top_row(top as i32);
        a.set_page(if top == last {
            a.get_pages() - 1
        } else {
            (top / layout.page_rows()) as i32
        });
        let capacity = layout.capacity(grid.results.len());
        let start = top.saturating_sub(1) * cols;
        let end = (start + capacity).min(grid.results.len());
        if grid.window == (start..end) && (start < end || a.get_cards().row_count() == 0) {
            return;
        }
        let old = grid.replace_window(start..end);
        // Keep the same Slint repeater and image resources when returning
        // to a page with the same geometry. Clear unused slots at the end
        // of a short final page so an earlier query cannot leak into it.
        let cards = a.get_cards();
        let cards = if cards.row_count() != capacity {
            let model = items(vec![Tile::default(); capacity]);
            a.set_cards(model.clone());
            model
        } else {
            for i in end..start + capacity {
                cards.set_row_data(i % capacity, Tile::default());
            }
            cards
        };
        let editing = a.get_screen() == 2;
        let colors = editing.then(|| rules::colors(self.deck(), &self.catalog));
        let mut cache = self.images.borrow_mut();
        for i in start..end {
            // Placeholders (including disabled or unavailable art) are valid
            // tiles too. Only materialize rows that entered the viewport.
            if old.contains(&i) {
                continue;
            }
            let slot = i % capacity;
            let c = &self.catalog.cards[grid.results[i]];
            let mut art = Image::default();
            if self.catalog.art
                && let Some(key) = (if editing {
                    self.art_key(c, self.deck())
                } else {
                    c.art.as_ref()
                })
            {
                if let Some(image) = self.grid_art(a, &mut cache, key) {
                    art = image;
                } else {
                    grid.missing.push((i, key.clone()));
                }
            }
            let mut tile = if let Some(colors) = &colors {
                self.editor_tile(c, None, art, colors)
            } else {
                c.browser_tile(art)
            };
            tile.row = (i / cols) as i32;
            // A warm return often has identical tiles. Avoid invalidating
            // Slint's cached images and text in unchanged slots.
            if !old.is_empty() || cards.row_data(slot).as_ref() != Some(&tile) {
                cards.set_row_data(slot, tile);
            }
        }
        drop(cache);
        grid.request(self, a);
    }

    pub(super) fn preview_card(&self, a: &App, id: &str) {
        let Some(card) = self.catalog.card(id) else {
            return;
        };
        let key = if a.get_screen() == 2 {
            self.art_key(card, self.deck())
        } else {
            card.art.as_ref()
        };
        let mut grid = self.grid.borrow_mut();
        let mut cache = self.images.borrow_mut();
        grid.preview = None;
        // Show the existing thumbnail immediately. Replacing the receiver drops
        // any late result from a previous hover, even for another printing.
        let image = key.filter(|_| self.catalog.art).and_then(|key| {
            if let Some(full) = cache.cached(key, art::Kind::Full) {
                return Some(full);
            }
            let pending = cache.request(&self.art_dir, std::iter::once((key, art::Kind::Full)));
            grid.preview = Some((key.clone(), pending));
            cache.cached(key, art::Kind::Preview)
        });
        a.set_preview_item(card.browser_tile(image.unwrap_or_default()));
        a.set_grid_loading(grid.pending.is_some() || grid.preview.is_some());
    }

    pub(super) fn drain_art(&self, a: &App) {
        let mut grid = self.grid.borrow_mut();
        let mut cache = self.images.borrow_mut();
        if let Some((key, pending)) = &grid.preview
            && cache.drain(pending)
        {
            if a.get_preview_slot() >= 0
                && let Some(image) = cache.cached(key, art::Kind::Full)
            {
                let mut tile = a.get_preview_item();
                tile.art = image;
                tile.filled = true;
                a.set_preview_item(tile);
            }
            grid.preview = None;
            a.set_grid_loading(grid.pending.is_some());
        }
        let Some(batch) = grid.pending.as_ref() else {
            return;
        };
        let done = cache.drain(batch);
        let cards = a.get_cards();
        let capacity = cards.row_count();
        if capacity == 0 {
            grid.missing.clear();
        }
        let requested = grid.requested;
        let mut visited = 0;
        let mut unresolved = 0;
        grid.missing.retain(|(index, key)| {
            visited += 1;
            let Some(art) = self.grid_art(a, &mut cache, key) else {
                if visited <= requested {
                    // Failed files keep their placeholder and must not trigger a retry loop.
                    if done {
                        return false;
                    }
                    unresolved += 1;
                }
                return true;
            };
            let slot = *index % capacity;
            if let Some(mut tile) = cards.row_data(slot) {
                tile.filled = true;
                tile.art = art;
                cards.set_row_data(slot, tile);
            }
            false
        });
        drop(cache);
        grid.requested = unresolved;
        if done {
            grid.pending = None;
            grid.request(self, a);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn pending() -> art::Pending {
        art::Cache::default().request(std::path::Path::new("."), std::iter::empty())
    }

    #[test]
    fn new_visible_rows_can_preempt_overscan_without_losing_slots() {
        let mut grid = Grid {
            window: 0..8,
            requested: 1,
            pending: Some(pending()),
            missing: vec![(1, "old".into()), (6, "next".into()), (4, "shown".into())],
            ..Default::default()
        };
        grid.prioritize(0..3);
        assert!(grid.pending.is_some());
        assert_eq!(grid.requested, 1);
        grid.prioritize(3..6);
        assert!(grid.pending.is_none());
        assert_eq!(grid.requested, 0);
        assert_eq!(grid.missing[0].1, "shown");
        assert_eq!(grid.missing.len(), 3);
    }

    #[test]
    fn large_jump_drops_the_pending_batch_immediately() {
        let mut grid = Grid {
            window: 0..8,
            requested: 1,
            pending: Some(pending()),
            missing: vec![(0, "old".into())],
            ..Default::default()
        };
        grid.replace_window(80..88);
        assert!(grid.pending.is_none());
        assert!(grid.missing.is_empty());
        assert_eq!(grid.requested, 0);
    }

    #[test]
    fn pending_images_follow_positions_when_slots_wrap() {
        let mut grid = Grid {
            window: 12..20,
            requested: 2,
            pending: Some(pending()),
            missing: vec![(12, "gone".into()), (18, "kept".into())],
            ..Default::default()
        };
        grid.replace_window(16..24);
        assert_eq!(grid.requested, 1);
        assert!(grid.pending.is_some());
        // Index 20 reuses the slot for 12. It must never receive 12's image.
        assert_eq!(grid.missing, [(18, "kept".to_string())]);
        grid.replace_window(11..19);
        assert_eq!(grid.missing.len(), 1);
        // A new search can have the same coordinates and different results.
        grid.window = 0..0;
        grid.replace_window(11..19);
        assert!(grid.missing.is_empty());
        assert_eq!(grid.requested, 0);
        assert!(grid.pending.is_none());
    }

    #[test]
    fn drawer_keeps_tile_slots_stable_while_changing_scroll_limits() {
        for (columns, pitch) in [(1, 83.), (3, 210.)] {
            let closed = Layout {
                columns,
                pitch,
                viewport: 640.,
                pool_height: 640.,
            };
            for shift in [8., 70., 132., 212.] {
                let partial = Layout {
                    viewport: closed.viewport - shift,
                    ..closed
                };
                assert_eq!(partial.capacity(1300), closed.capacity(1300));
                assert_eq!(partial.max_scroll(1300), closed.max_scroll(1300) + shift);
            }
        }
    }

    #[test]
    fn viewport_pool_covers_partial_rows_and_last_card() {
        for (columns, pitch, viewport) in [
            (1, 83., 627.),
            (3, 247.5, 352.),
            (5, 223., 901.),
            (20, 212.5, 1680.),
        ] {
            let layout = Layout {
                columns,
                pitch,
                viewport,
                pool_height: viewport,
            };
            assert_eq!(layout.max_scroll(0), 0.);
            for len in [1, 20, 35, 70, 1299, 1300] {
                let bottom = layout.max_scroll(len);
                assert!(bottom + viewport >= len.div_ceil(columns) as f32 * pitch);
                let capacity = layout.capacity(len);
                assert!(capacity <= len);
                for y in [0., bottom / 2., bottom] {
                    let row = (y / pitch).floor() as usize;
                    let start = row.saturating_sub(1) * columns;
                    let end = (((y + viewport) / pitch).ceil() as usize * columns).min(len);
                    assert!(start + capacity >= end);
                }
            }
        }
    }
}
