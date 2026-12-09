use std::cell::Cell;
use std::rc::Rc;

use adw::prelude::*;
fn clear_drag_style(rows: &[gtk::Box]) {
    for row in rows {
        row.remove_css_class("dragged");
        row.remove_css_class("drop-target");
    }
}

fn closest_row(rows: &[gtk::Box], list: &gtk::Box, y: f64) -> Option<usize> {
    rows.iter()
        .enumerate()
        .filter_map(|(index, row)| {
            let bounds = row.compute_bounds(list)?;
            let distance = (f64::from(bounds.y() + bounds.height() / 2.0) - y).abs();
            Some((index, distance))
        })
        .min_by(|left, right| left.1.total_cmp(&right.1))
        .map(|(index, _)| index)
}

pub(crate) fn connect_drag(
    list: &gtk::Box,
    rows: Vec<gtk::Box>,
    moved: impl Fn(usize, usize) + 'static,
) -> Option<gtk::GestureDrag> {
    if rows.len() < 2 {
        return None;
    }
    for row in &rows {
        row.add_css_class("lesson-reorderable");
        row.set_cursor_from_name(Some("grab"));
    }
    let rows = Rc::new(rows);
    let drag = gtk::GestureDrag::new();
    drag.set_propagation_phase(gtk::PropagationPhase::Capture);
    let from = Rc::new(Cell::new(None));
    let (begin_rows, begin_list, begin_from) =
        (Rc::clone(&rows), list.downgrade(), Rc::clone(&from));
    drag.connect_drag_begin(move |gesture, x, y| {
        let Some(list) = begin_list.upgrade() else {
            return;
        };
        let mut hit = list.pick(x, y, gtk::PickFlags::DEFAULT);
        while let Some(widget) = hit {
            if widget.is::<gtk::Button>() {
                break;
            }
            if let Some(index) = begin_rows
                .iter()
                .position(|row| row.upcast_ref::<gtk::Widget>() == &widget)
            {
                begin_from.set(Some((index, y)));
                return;
            }
            hit = widget.parent();
        }
        begin_from.set(None);
        gesture.set_state(gtk::EventSequenceState::Denied);
    });
    let (update_rows, update_list, update_from) =
        (Rc::clone(&rows), list.downgrade(), Rc::clone(&from));
    drag.connect_drag_update(move |gesture, _, dy| {
        let (Some(list), Some((source, y))) = (update_list.upgrade(), update_from.get()) else {
            return;
        };
        clear_drag_style(&update_rows);
        if dy.abs() > 5.0 {
            gesture.set_state(gtk::EventSequenceState::Claimed);
            update_rows[source].add_css_class("dragged");
            if let Some(target) = closest_row(&update_rows, &list, y + dy).filter(|&i| i != source)
            {
                update_rows[target].add_css_class("drop-target");
            }
        }
    });
    let (end_rows, end_list, end_from) = (Rc::clone(&rows), list.downgrade(), Rc::clone(&from));
    drag.connect_drag_end(move |_, _, dy| {
        clear_drag_style(&end_rows);
        let (Some(list), Some((source, y))) = (end_list.upgrade(), end_from.take()) else {
            return;
        };
        if let Some(target) = closest_row(&end_rows, &list, y + dy).filter(|&i| i != source) {
            moved(source, target);
        }
    });
    drag.connect_cancel(move |_, _| {
        from.set(None);
        clear_drag_style(&rows);
    });
    list.add_controller(drag.clone());
    Some(drag)
}

pub(crate) fn animate_drop(widget: &impl IsA<gtk::Widget>) {
    let weak = widget.downgrade();
    let animation = adw::TimedAnimation::new(
        widget,
        0.6,
        1.0,
        170,
        adw::CallbackAnimationTarget::new(move |opacity| {
            if let Some(widget) = weak.upgrade() {
                widget.set_opacity(opacity);
            }
        }),
    );
    animation.play();
}
