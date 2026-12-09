use adw::prelude::*;
use gtk::gdk::prelude::GdkCairoContextExt;
use gtk::{gio, glib};
use school_day_core::attachments::{Attachment, Store};
use school_day_core::lessons::RecordId;
use std::cell::{Cell, RefCell};
use std::path::Path;
use std::rc::Rc;

#[derive(Clone)]
struct Selection {
    name: String,
    uri: String,
}

fn store() -> Store {
    Store::new(&crate::storage::data_dir())
}

fn choose(anchor: &impl IsA<gtk::Widget>, selected: impl FnOnce(Selection) + 'static) {
    let parent = anchor.root().and_downcast::<gtk::Window>();
    glib::spawn_future_local(async move {
        let dialog = gtk::FileDialog::builder()
            .title("Добавить вложение")
            .build();
        if let Ok(file) = dialog.open_future(parent.as_ref()).await {
            let name = file
                .basename()
                .map(|name| name.to_string_lossy().into_owned())
                .unwrap_or_else(|| "Файл".into());
            selected(Selection {
                name,
                uri: file.uri().to_string(),
            });
        }
    });
}

async fn add(owner: RecordId, input: Selection) -> Result<(), String> {
    gio::spawn_blocking(move || {
        let file = gio::File::for_uri(&input.uri);
        let stream = file
            .read(gio::Cancellable::NONE)
            .map_err(|e| e.to_string())?;
        store()
            .add(owner, &input.name, stream.into_read())
            .map(|_| ())
            .map_err(|e| e.to_string())
    })
    .await
    .map_err(|_| "Не удалось прочитать файл".to_string())?
}

#[derive(Default)]
struct Edits {
    added: Vec<Selection>,
    removed: Vec<RecordId>,
}

pub struct Draft(Rc<RefCell<Edits>>);

impl Draft {
    pub fn new(container: &gtk::Box, owners: Vec<RecordId>) -> Self {
        let changes = Rc::new(RefCell::new(Edits::default()));
        let staged = crate::column(2);
        staged.set_visible(false);
        let feedback = crate::text("", "form-error");
        feedback.set_visible(false);
        let add_button = gtk::Button::new();
        add_button.set_child(Some(&icon_label("Добавить вложение")));
        add_button.add_css_class("flat");
        add_button.set_halign(gtk::Align::Start);
        if !owners.is_empty() {
            let removed = changes.clone();
            let show = fill(
                &staged,
                &feedback,
                &owners,
                Some(Rc::new(move |id| {
                    removed.borrow_mut().removed.push(id);
                })),
            );
            staged.set_visible(show);
        }
        let (draft, staging) = (changes.clone(), staged.downgrade());
        add_button.connect_clicked(move |anchor| {
            let (draft, staging) = (draft.clone(), staging.clone());
            choose(anchor, move |file| {
                let Some(staging) = staging.upgrade() else {
                    return;
                };
                let uri = file.uri.clone();
                if draft.borrow().added.iter().any(|other| other.uri == uri) {
                    return;
                }
                let row = gtk::Box::new(gtk::Orientation::Horizontal, 4);
                let label = file_label(&file.name);
                label.set_hexpand(true);
                let remove = remove_button("Убрать файл");
                let (row_ref, list_ref) = (row.downgrade(), staging.downgrade());
                let draft_for_remove = draft.clone();
                remove.connect_clicked(move |_| {
                    draft_for_remove
                        .borrow_mut()
                        .added
                        .retain(|file| file.uri != uri);
                    if let (Some(list), Some(row)) = (list_ref.upgrade(), row_ref.upgrade()) {
                        list.remove(&row);
                        list.set_visible(list.first_child().is_some());
                    }
                });
                row.append(&label);
                row.append(&remove);
                draft.borrow_mut().added.push(file);
                staging.append(&row);
                staging.set_visible(true);
            });
        });
        container.append(&staged);
        container.append(&add_button);
        container.append(&feedback);
        Self(changes)
    }

    pub fn save(
        &self,
        owner: Option<RecordId>,
        status: &gtk::Label,
        refresh: impl FnOnce() + 'static,
    ) {
        let Some(owner) = owner else { return };
        let Edits { added, removed } = self.0.take();
        if added.is_empty() && removed.is_empty() {
            return;
        }
        let status = status.downgrade();
        glib::spawn_future_local(async move {
            let mut failed = Vec::new();
            for id in removed {
                if let Err(error) = store().remove(id) {
                    failed.push(error.to_string());
                }
            }
            for file in added {
                let name = file.name.clone();
                if let Err(error) = add(owner, file).await {
                    failed.push(format!("{name}: {error}"));
                }
            }
            refresh();
            if let Some(status) = status.upgrade() {
                let message = if failed.is_empty() {
                    "Вложения сохранены".into()
                } else {
                    failed.join("\n")
                };
                crate::notify(&status, &message);
            }
        });
    }
}

pub fn catalog() -> Vec<Attachment> {
    let mut files: Vec<_> = store()
        .index()
        .unwrap_or_default()
        .into_values()
        .flatten()
        .collect();
    files.sort_by_cached_key(|file| file.name.to_lowercase());
    files
}

pub fn preview(
    container: &gtk::Box,
    catalog: &[Attachment],
    owners: &[RecordId],
    status: &gtk::Label,
) {
    for file in catalog.iter().filter(|file| owners.contains(&file.owner)) {
        let button = gtk::Button::new();
        button.set_child(Some(&icon_label(&file.name)));
        button.add_css_class("flat");
        button.add_css_class("attachment-link");
        button.set_halign(gtk::Align::Start);
        button.set_tooltip_text(Some(if store().local_path(file).is_some() {
            &file.name
        } else {
            "Скачать вложение"
        }));
        let file = file.clone();
        let status = status.downgrade();
        button.connect_clicked(move |anchor| {
            let message = if let Some(path) = store().local_path(&file) {
                open_file(anchor, &file, &path).err()
            } else {
                Some(
                    store()
                        .request(file.id)
                        .map(|()| "Файл скачается при следующей синхронизации".into())
                        .unwrap_or_else(|error| error.to_string()),
                )
            };
            if let Some(message) = message
                && let Some(status) = status.upgrade()
            {
                crate::notify(&status, &message);
            }
        });
        container.append(&button);
    }
}

fn file_label(name: &str) -> gtk::Label {
    let label = gtk::Label::new(Some(name));
    label.set_xalign(0.0);
    label.set_ellipsize(gtk::pango::EllipsizeMode::Middle);
    label.set_max_width_chars(32);
    label
}

fn icon_label(name: &str) -> gtk::Box {
    let row = gtk::Box::new(gtk::Orientation::Horizontal, 6);
    row.append(&gtk::Image::from_icon_name("sd-attachment-symbolic"));
    row.append(&file_label(name));
    row
}

fn remove_button(title: &str) -> gtk::Button {
    let button = gtk::Button::from_icon_name("window-close-symbolic");
    button.add_css_class("flat");
    button.set_tooltip_text(Some(title));
    button
}

fn dialog(title: &str, width: i32, height: i32, content: &gtk::Box) -> adw::Dialog {
    let root = crate::column(0);
    let header = adw::HeaderBar::builder()
        .decoration_layout(":close")
        .build();
    root.append(&header);
    root.append(content);
    crate::forms::form_dialog(title, width, height, &root)
}

fn rows(owners: &[RecordId]) -> std::io::Result<Vec<(Attachment, Option<std::path::PathBuf>)>> {
    let store = store();
    let mut files: Vec<_> = store
        .index()?
        .into_values()
        .flatten()
        .filter(|file| owners.contains(&file.owner))
        .map(|file| {
            let path = store.local_path(&file);
            (file, path)
        })
        .collect();
    files.sort_by_cached_key(|(file, _)| file.name.to_lowercase());
    Ok(files)
}

fn fill(
    list: &gtk::Box,
    feedback: &gtk::Label,
    owners: &[RecordId],
    remove: Option<Rc<dyn Fn(RecordId)>>,
) -> bool {
    while let Some(row) = list.first_child() {
        list.remove(&row);
    }
    let files = match rows(owners) {
        Ok(files) => files,
        Err(error) => {
            crate::notify(feedback, &error.to_string());
            return false;
        }
    };
    for (file, path) in files {
        let row = gtk::Box::new(gtk::Orientation::Horizontal, 4);
        let open = gtk::Button::new();
        open.set_child(Some(&icon_label(&file.name)));
        open.set_hexpand(true);
        open.add_css_class("flat");
        open.set_tooltip_text(Some(&file.name));
        row.append(&open);
        let id = file.id;
        let weak_feedback = feedback.downgrade();
        if let Some(path) = path {
            open.connect_clicked(move |anchor| {
                if let Err(error) = open_file(anchor, &file, &path)
                    && let Some(label) = weak_feedback.upgrade()
                {
                    crate::notify(&label, &error);
                }
            });
        } else {
            open.set_sensitive(false);
            let download = gtk::Button::with_label("Скачать");
            download.connect_clicked(move |_| {
                if let Some(label) = weak_feedback.upgrade() {
                    let result = store().request(id);
                    let message = result
                        .map(|()| "Файл скачается при следующей синхронизации".into())
                        .unwrap_or_else(|error| error.to_string());
                    crate::notify(&label, &message);
                }
            });
            row.append(&download);
        }
        if let Some(remove) = remove.clone() {
            let button = remove_button("Убрать вложение");
            let (list, row_ref) = (list.downgrade(), row.downgrade());
            button.connect_clicked(move |_| {
                remove(id);
                if let (Some(list), Some(row)) = (list.upgrade(), row_ref.upgrade()) {
                    list.remove(&row);
                    list.set_visible(list.first_child().is_some());
                }
            });
            row.append(&button);
        }
        list.append(&row);
    }
    list.first_child().is_some()
}

fn open_file(anchor: &gtk::Button, file: &Attachment, local: &Path) -> Result<(), String> {
    if !file.is_image() {
        let uri = gio::File::for_path(local).uri();
        return gio::AppInfo::launch_default_for_uri(&uri, gio::AppLaunchContext::NONE)
            .map_err(|error| error.to_string());
    }
    let image = gtk::gdk_pixbuf::Pixbuf::from_file_at_scale(local, 1600, 1600, true)
        .map_err(|_| "Не удалось открыть изображение".to_string())?;
    let image = image.apply_embedded_orientation().unwrap_or(image);
    let photo = gtk::DrawingArea::builder()
        .hexpand(true)
        .vexpand(true)
        .build();
    photo.add_css_class("attachment-photo");
    photo.update_property(&[gtk::accessible::Property::Label(&file.name)]);

    let image_size = (f64::from(image.width()), f64::from(image.height()));
    let position = move |widget: &gtk::DrawingArea, zoom: f64, (x, y): (f64, f64)| {
        let width = f64::from(widget.width());
        let height = f64::from(widget.height());
        let scale = zoom * (width / image_size.0).min(height / image_size.1);
        let edge_x = ((image_size.0 * scale - width) / 2.0).max(0.0);
        let edge_y = ((image_size.1 * scale - height) / 2.0).max(0.0);
        (scale, x.clamp(-edge_x, edge_x), y.clamp(-edge_y, edge_y))
    };
    let view = Rc::new(Cell::new((1.0, 0.0, 0.0)));
    let drawing = view.clone();
    photo.set_draw_func(move |widget, context, width, height| {
        let (zoom, x, y) = drawing.get();
        let (scale, x, y) = position(widget, zoom, (x, y));
        if scale <= 0.0 {
            return;
        }
        context.translate(f64::from(width) / 2.0 + x, f64::from(height) / 2.0 + y);
        context.scale(scale, scale);
        context.set_source_pixbuf(&image, -image_size.0 / 2.0, -image_size.1 / 2.0);
        let _ = context.paint();
    });
    let cursor = Rc::new(Cell::new(None::<(f64, f64)>));
    let motion = gtk::EventControllerMotion::new();
    let pointer = cursor.clone();
    motion.connect_motion(move |_, x, y| pointer.set(Some((x, y))));
    let pointer = cursor.clone();
    motion.connect_leave(move |_| pointer.set(None));
    photo.add_controller(motion);
    let wheel = gtk::EventControllerScroll::new(gtk::EventControllerScrollFlags::VERTICAL);
    let (zooming, weak) = (view.clone(), photo.downgrade());
    wheel.connect_scroll(move |_, _, dy| {
        let Some(photo) = weak.upgrade() else {
            return glib::Propagation::Proceed;
        };
        let (zoom, x, y) = zooming.get();
        let next = (zoom * (-0.17 * dy).exp()).clamp(1.0, 6.0);
        let (_, x, y) = position(&photo, zoom, (x, y));
        let center = (
            f64::from(photo.width()) / 2.0,
            f64::from(photo.height()) / 2.0,
        );
        let (px, py) = cursor.get().unwrap_or(center);
        let ratio = next / zoom;
        let (_, x, y) = position(
            &photo,
            next,
            (
                x * ratio + (px - center.0) * (1.0 - ratio),
                y * ratio + (py - center.1) * (1.0 - ratio),
            ),
        );
        zooming.set((next, x, y));
        photo.queue_draw();
        glib::Propagation::Stop
    });
    photo.add_controller(wheel);
    let drag = gtk::GestureDrag::new();
    drag.set_button(gtk::gdk::BUTTON_PRIMARY);
    let origin = Rc::new(Cell::new((0.0, 0.0)));
    let (start, dragging, weak) = (origin.clone(), view.clone(), photo.downgrade());
    drag.connect_drag_begin(move |_, _, _| {
        if let Some(photo) = weak.upgrade() {
            let (zoom, x, y) = dragging.get();
            let (_, x, y) = position(&photo, zoom, (x, y));
            start.set((x, y));
            photo.set_cursor_from_name(Some("grabbing"));
        }
    });
    let (dragging, weak) = (view, photo.downgrade());
    drag.connect_drag_update(move |_, dx, dy| {
        if let Some(photo) = weak.upgrade() {
            let (zoom, _, _) = dragging.get();
            let (x, y) = origin.get();
            let (_, x, y) = position(&photo, zoom, (x + dx, y + dy));
            dragging.set((zoom, x, y));
            photo.queue_draw();
        }
    });
    drag.connect_drag_end(|gesture, _, _| {
        if let Some(widget) = gesture.widget() {
            widget.set_cursor(None);
        }
    });
    photo.add_controller(drag);
    let content = crate::column(0);
    content.append(&photo);
    content.set_vexpand(true);
    dialog(&file.name, 780, 575, &content).present(Some(anchor));
    Ok(())
}
