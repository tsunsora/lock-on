//! Bind Slint callbacks to the desktop state.
use super::*;

// The channel owns the result. A failed wake or a nested event loop can
// leave it there safely until the next housekeeping tick.
pub(super) fn worker_finished(a: &App) -> impl FnOnce() + Send + 'static {
    let weak = a.as_weak();
    move || {
        let _ = weak.upgrade_in_event_loop(|a| a.invoke_poll_background(false));
    }
}

pub(super) fn wire(a: &App, state: State) -> Rc<RefCell<State>> {
    a.on_active(active);
    a.on_same_folder(|left, right| left.trim().eq_ignore_ascii_case(right.trim()));
    a.on_deck_positions(|groups, columns, step| {
        let mut offsets = vec![0.0];
        let mut pos = 0.0;
        for (i, group) in groups.iter().enumerate() {
            if i > 0 {
                pos += 34.;
            }
            pos += (group.size as usize).div_ceil(columns.max(1) as usize) as f32 * step;
            offsets.push(pos);
        }
        items(offsets)
    });
    a.on_current_group(|positions, y| {
        (positions
            .iter()
            .take(positions.row_count().saturating_sub(1))
            .take_while(|p| *p <= y + 1.)
            .count() as i32
            - 1)
        .max(0)
    });
    let state = Rc::new(RefCell::new(state));
    let (shared, weak) = (state.clone(), a.as_weak());
    a.on_poll_background(move |maintenance| {
        let Some(a) = weak.upgrade() else { return };
        let Ok(mut s) = shared.try_borrow_mut() else {
            return;
        };
        if s.reset_requested {
            return;
        }
        let result = if maintenance {
            window::poll(&mut s, &a)
        } else {
            Ok(())
        };
        // A persistent background failure should only notify once per outage.
        let error = result.and_then(|_| s.poll(&a)).err();
        if s.panels.last_poll_error != error {
            if let Some(e) = &error {
                a.invoke_show_toast(e.as_str().into(), ToastKind::Error);
            }
            s.panels.last_poll_error = error;
        }
    });
    macro_rules! wire{
        ($handler:ident,|$s:ident,$app:ident $(,$arg:ident)*| $body:block)=>{{
            let weak=a.as_weak();let shared=state.clone();
            a.$handler(move|$($arg),*|{
                let $app=&weak.unwrap();
                let $s=&mut *shared.borrow_mut();
                let result:Result<()>=$body;
                if let Err(e)=result{$app.invoke_show_toast(e.into(), ToastKind::Error)}
            });
        }};
    }
    let (shared, weak) = (state.clone(), a.as_weak());
    a.on_monitor_scale(move |scale| {
        if let Some(a) = weak.upgrade() {
            let mut state = shared.borrow_mut();
            state.panels.scale = scale;
            state.apply_scale(&a);
        }
    });
    wire!(on_navigate, |s, a, screen| {
        s.navigate(a, screen);
        Ok(())
    });
    wire!(on_refresh, |s, a| {
        if matches!(a.get_screen(), 1 | 2) {
            s.render_results(a, 0.);
        } else {
            s.render(a, 0);
        }
        Ok(())
    });
    {
        let weak = a.as_weak();
        let shared = state.clone();
        a.on_drain_art(move || {
            let a = weak.unwrap();
            let s = shared.borrow();
            s.drain_view_art(&a);
            s.drain_warmup(&a, false);
            if a.get_grid_loading() {
                s.drain_art(&a);
            }
        });
        let weak = a.as_weak();
        let shared = state.clone();
        a.on_move_grid(move |top| shared.borrow().move_grid(&weak.unwrap(), top));
    }
    wire!(on_prepare_editor, |s, a, id| {
        s.prepare_editor(a, &id);
        Ok(())
    });
    wire!(on_request_preview, |s, a, id| {
        s.preview_card(a, &id);
        Ok(())
    });
    wire!(on_pick_stat, |s, a, field, anchor, to, dragged| {
        s.pick_stat(a, field, anchor, to, dragged);
        Ok(())
    });
    wire!(on_turn, |s, a, d| {
        let page = a.get_page() + d;
        if a.get_screen() == 0 {
            s.render(a, page);
        } else {
            s.turn_grid(a, page);
        }
        Ok(())
    });
    wire!(on_open_deck, |s, a, id| {
        s.open(a, &id);
        Ok(())
    });
    wire!(on_edit_name, |s, a, name, new| {
        let name = name.trim().to_string();
        if new {
            let folder = a.get_new_folder().trim().to_string();
            s.create(
                a,
                Deck {
                    name: if name.is_empty() {
                        "Untitled deck".into()
                    } else {
                        name
                    },
                    folder: (!folder.is_empty()).then(|| {
                        s.folder_list()
                            .into_iter()
                            .find(|v| v.eq_ignore_ascii_case(&folder))
                            .unwrap_or(folder)
                    }),
                    ..Default::default()
                },
            )
        } else if name.is_empty() {
            Err("Enter a deck name.".into())
        } else {
            let mut d = s.deck().clone();
            d.name = name;
            s.save(a, d).map(|()| a.set_dialog(0))
        }
    });
    wire!(on_adjust, |s, a, id, d| { s.adjust(a, &id, d) });
    let shared = state.clone();
    a.on_find_pilots(move |condition| {
        let state = shared.borrow();
        items(
            rules::matching_pilots(&state.catalog, &condition)
                .map(|c| ui::OptionRow {
                    label: format!("{} · {}", c.name, c.card_number).into(),
                    action: c.card_number.as_str().into(),
                })
                .collect(),
        )
    });
    wire!(on_inspect, |s, a, id| {
        s.inspect(a, &id, None);
        Ok(())
    });
    wire!(on_act, |s, a, cmd, i| { s.act(a, &cmd, i) });
    state
}
