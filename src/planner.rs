use adw::prelude::*;
use chrono::{Datelike, Days, Local, NaiveDate, NaiveTime};
use school_day_core::lessons::planner::{Entry, PackItem, PackScope, WEEKDAYS, WeeklyLesson};

use crate::lessons::{Lessons, RecordId};
use crate::schedule::{date_button, select_date, selected_date};
use crate::{column, margins, notify, text};

pub fn refresh(items: &Lessons, status: &gtk::Label) {
    if let Err(error) = items.refresh_week(Local::now().date_naive()) {
        notify(status, &error);
    }
}

pub fn buttons(items: &Lessons, calendar: &gtk::Calendar, status: &gtk::Label) -> [gtk::Button; 2] {
    let week_button = planner_button("Неделя", "sd-flex-calendar-symbolic");
    let backpack_button = planner_button("Рюкзак", "sd-flex-backpack-symbolic");
    crate::tutorial::Anchor::Backpack.mark(&backpack_button);
    let planner = Planner {
        items: items.clone(),
        calendar: calendar.downgrade(),
    };
    let feedback = status.downgrade();
    let week = planner.clone();
    week_button.connect_clicked(move |button| {
        if let (Some(calendar), Some(status)) = (week.calendar.upgrade(), feedback.upgrade()) {
            refresh(&week.items, &status);
            week.open_week(button, selected_date(&calendar));
        }
    });
    let feedback = status.downgrade();
    backpack_button.connect_clicked(move |button| {
        if let Some(status) = feedback.upgrade() {
            refresh(&planner.items, &status);
        }
        if let Some(calendar) = planner.calendar.upgrade() {
            planner.open_backpack(button, selected_date(&calendar));
        }
    });
    [week_button, backpack_button]
}

fn planner_button(label: &str, icon_name: &str) -> gtk::Button {
    let content = adw::ButtonContent::builder()
        .label(label)
        .icon_name(icon_name)
        .build();
    let button = gtk::Button::builder().child(&content).build();
    button.update_property(&[gtk::accessible::Property::Label(label)]);
    button
}

#[derive(Clone)]
struct Planner {
    items: Lessons,
    calendar: gtk::glib::WeakRef<gtk::Calendar>,
}

fn dialog(title: &str, width: i32, height: i32) -> (adw::Dialog, gtk::Box) {
    let dialog = adw::Dialog::builder()
        .title(title)
        .content_width(width)
        .content_height(height)
        .build();
    crate::forms::dismiss_outside(&dialog);
    let content = column(10);
    margins(&content, 14);
    let scroll = gtk::ScrolledWindow::builder()
        .hscrollbar_policy(gtk::PolicyType::Never)
        .child(&content)
        .build();
    let frame = adw::ToolbarView::new();
    let header = adw::HeaderBar::new();
    if title == "Рюкзак" {
        header.set_show_end_title_buttons(true);
        header.set_show_start_title_buttons(false);
        header.set_decoration_layout(Some(":close"));
    }
    frame.add_top_bar(&header);
    frame.set_content(Some(&scroll));
    dialog.set_child(Some(&frame));
    (dialog, content)
}

fn clear(body: &gtk::Box) {
    while let Some(child) = body.first_child() {
        body.remove(&child);
    }
}

impl Planner {
    fn changed(&self) {
        if let Some(calendar) = self.calendar.upgrade() {
            calendar.notify("date");
        }
    }

    fn open_week(&self, parent: &impl IsA<gtk::Widget>, selected: NaiveDate) {
        let (window, body) = dialog("Неделя", 620, 480);
        self.render_week(&body, &window, selected);
        window.present(Some(parent));
    }

    fn render_week(&self, body: &gtk::Box, window: &adw::Dialog, selected: NaiveDate) {
        clear(body);
        let Some(monday) = selected.checked_sub_days(Days::new(u64::from(
            selected.weekday().num_days_from_monday(),
        ))) else {
            return;
        };
        let buttons = adw::WrapBox::new();
        buttons.set_child_spacing(8);
        buttons.set_line_spacing(8);
        for (icon, next, tooltip) in [
            (
                "sd-flex-previous-symbolic",
                selected.checked_sub_days(Days::new(7)),
                "Предыдущая неделя",
            ),
            (
                "sd-flex-next-symbolic",
                selected.checked_add_days(Days::new(7)),
                "Следующая неделя",
            ),
        ] {
            let button = gtk::Button::from_icon_name(icon);
            button.set_tooltip_text(Some(tooltip));
            let (weak_body, weak_window, planner) =
                (body.downgrade(), window.downgrade(), self.clone());
            button.connect_clicked(move |_| {
                if let (Some(body), Some(window), Some(next)) =
                    (weak_body.upgrade(), weak_window.upgrade(), next)
                {
                    planner.render_week(&body, &window, next);
                }
            });
            buttons.append(&button);
            if icon == "sd-flex-previous-symbolic" {
                let choose = gtk::Calendar::new();
                select_date(&choose, selected);
                let pick = date_button(&choose);
                pick.set_tooltip_text(Some("Выберите дату нужной недели"));
                let (body, dialog, planner, pop) = (
                    body.downgrade(),
                    window.downgrade(),
                    self.clone(),
                    pick.downgrade(),
                );
                choose.connect_date_notify(move |calendar| {
                    let date = selected_date(calendar);
                    let (Some(body), Some(dialog), Some(pop)) =
                        (body.upgrade(), dialog.upgrade(), pop.upgrade())
                    else {
                        return;
                    };
                    pop.popdown();
                    gtk::glib::idle_add_local_once({
                        let planner = planner.clone();
                        move || planner.render_week(&body, &dialog, date)
                    });
                });
                buttons.append(&pick);
            }
        }
        let setup = gtk::Button::with_label("Шаблон недели");
        let (planner, weak_body, week_dialog) =
            (self.clone(), body.downgrade(), window.downgrade());
        setup.connect_clicked(move |button| {
            let setup = planner.open_config(
                button,
                PlannerView::Weekly(selected.weekday().num_days_from_monday() as u8),
            );
            let (planner, body, week) = (planner.clone(), weak_body.clone(), week_dialog.clone());
            setup.connect_closed(move |_| {
                if let (Some(body), Some(week)) = (body.upgrade(), week.upgrade()) {
                    planner.render_week(&body, &week, selected);
                }
            });
        });
        buttons.append(&setup);
        let repeat = gtk::Button::with_label("Повторять эту неделю");
        let (planner, parent, weak_body) = (self.clone(), window.downgrade(), body.downgrade());
        repeat.connect_clicked(move |_| {
            let Some(window) = parent.upgrade() else {
                return;
            };
            let confirm = adw::AlertDialog::builder()
                .heading("Повторять эту неделю?")
                .body("Уроки выбранной недели заменят текущий шаблон.")
                .build();
            confirm.add_response("cancel", "Отмена");
            confirm.add_response("repeat", "Сохранить шаблон");
            confirm.set_close_response("cancel");
            let (planner, window, body) = (planner.clone(), window.downgrade(), weak_body.clone());
            confirm.connect_response(Some("repeat"), move |_, _| {
                let (Some(window), Some(body)) = (window.upgrade(), body.upgrade()) else {
                    return;
                };
                match planner
                    .items
                    .repeat_week(selected, Local::now().date_naive())
                {
                    Ok(()) => {
                        planner.changed();
                        planner.render_week(&body, &window, selected);
                        body.append(&text("Шаблон сохранён", "section"));
                    }
                    Err(error) => body.append(&text(&error, "section")),
                }
            });
            if let Some(window) = parent.upgrade() {
                confirm.present(Some(&window));
            }
        });
        buttons.append(&repeat);
        body.append(&buttons);

        let grid = adw::WrapBox::new();
        grid.set_child_spacing(8);
        grid.set_line_spacing(8);
        for (index, label) in WEEKDAYS.iter().enumerate() {
            let Some(date) = monday.checked_add_days(Days::new(index as u64)) else {
                break;
            };
            let day = column(4);
            margins(&day, 4);
            day.set_width_request(165);
            let open = gtk::Button::with_label(&format!("{label} {}", date.format("%d.%m")));
            open.add_css_class("flat");
            let (calendar, week) = (self.calendar.clone(), window.downgrade());
            open.connect_clicked(move |_| {
                if let Some(calendar) = calendar.upgrade() {
                    select_date(&calendar, date);
                }
                if let Some(week) = week.upgrade() {
                    week.close();
                }
            });
            day.append(&open);
            let lessons = self.items.on_date(date);
            for lesson in lessons.iter() {
                let name = lesson.options.replacement.trim();
                let name = if name.is_empty() { &lesson.title } else { name };
                let title = format!("{}  {name}", lesson.time.format("%H:%M"));
                let row = if lesson.options.cancelled {
                    text(&format!("{title} (отменён)"), "muted")
                } else {
                    text(&title, "section")
                };
                row.set_max_width_chars(24);
                day.append(&row);
            }
            if lessons.is_empty() {
                day.append(&text("Нет уроков", "muted"));
            }
            grid.append(&day);
        }
        body.append(&grid);
    }

    fn open_backpack(&self, parent: &gtk::Button, date: NaiveDate) {
        let (window, body) = dialog("Рюкзак", 420, 470);
        self.render_backpack(&body, &window, date);
        window.present(Some(parent));
    }

    fn render_backpack(&self, body: &gtk::Box, window: &adw::Dialog, date: NaiveDate) {
        clear(body);
        let date_picker = gtk::Calendar::new();
        select_date(&date_picker, date);
        let day = date_button(&date_picker);
        let controls = gtk::Box::new(gtk::Orientation::Horizontal, 6);
        for (icon, target, tooltip) in [
            (
                "sd-flex-previous-symbolic",
                date.pred_opt(),
                "Предыдущий день",
            ),
            ("sd-flex-next-symbolic", date.succ_opt(), "Следующий день"),
        ] {
            let arrow = gtk::Button::from_icon_name(icon);
            arrow.set_tooltip_text(Some(tooltip));
            arrow.set_sensitive(target.is_some());
            let picker = date_picker.clone();
            arrow.connect_clicked(move |_| {
                if let Some(target) = target {
                    select_date(&picker, target);
                }
            });
            controls.append(&arrow);
            if icon == "sd-flex-previous-symbolic" {
                controls.append(&day);
            }
        }
        let manage = gtk::Button::with_label("Вещи");
        let context = EditContext::new(self, body, window, PlannerView::Backpack(date));
        let refresh = context.clone();
        manage.connect_clicked(move |button| {
            let settings = refresh
                .planner
                .open_config(button, PlannerView::Items(date));
            let refresh = refresh.clone();
            settings.connect_closed(move |_| refresh.refresh());
        });
        controls.append(&manage);
        body.append(&controls);
        let planner = self.clone();
        let (weak_body, weak_window) = (body.downgrade(), window.downgrade());
        date_picker.connect_date_notify(move |picker| {
            let target = selected_date(picker);
            if target == date {
                return;
            }
            let (planner, body, window) = (planner.clone(), weak_body.clone(), weak_window.clone());
            gtk::glib::idle_add_local_once(move || {
                if let (Some(body), Some(window)) = (body.upgrade(), window.upgrade()) {
                    planner.render_backpack(&body, &window, target);
                }
            });
        });

        let bag = self.items.data().backpack(date);
        body.append(&text("Уроки", "settings-title"));
        let feedback = text("", "muted");
        if bag.lessons.is_empty() {
            body.append(&text("Нет уроков", "muted"));
        }
        for lesson in bag.lessons {
            let cancelled = if lesson.cancelled {
                " (отменён)"
            } else {
                ""
            };
            let label = format!(
                "{}–{}  {}{cancelled}",
                lesson.time.format("%H:%M"),
                lesson.end.format("%H:%M"),
                lesson.title
            );
            let model = self.items.clone();
            body.append(&backpack_check(
                &label,
                lesson.done && !lesson.cancelled,
                !lesson.cancelled,
                &feedback,
                move |done| model.mark_lesson_packed(date, lesson.id, done),
            ));
        }
        body.append(&gtk::Separator::new(gtk::Orientation::Horizontal));
        body.append(&text("Что взять", "settings-title"));
        if bag.items.is_empty() {
            body.append(&text("Список пуст", "muted"));
        }
        for item in bag.items {
            let model = self.items.clone();
            let label = item.label.clone();
            body.append(&backpack_check(
                &item.label,
                item.done,
                true,
                &feedback,
                move |done| model.mark_packed(date, &label, done),
            ));
        }
        body.append(&feedback);
        let actions = gtk::Box::new(gtk::Orientation::Horizontal, 6);
        actions.set_halign(gtk::Align::End);
        let add = gtk::Button::with_label("Добавить вещь");
        add.connect_clicked(move |_| context.open(None));
        actions.append(&add);
        body.append(&actions);
    }

    fn open_config(&self, parent: &impl IsA<gtk::Widget>, view: PlannerView) -> adw::Dialog {
        let title = if view.weekly() {
            "Шаблон недели"
        } else {
            "Вещи"
        };
        let (window, body) = dialog(title, 400, 420);
        self.render_config(&body, &window, view);
        window.present(Some(parent));
        window
    }

    fn render_config(&self, body: &gtk::Box, window: &adw::Dialog, view: PlannerView) {
        clear(body);
        let weekly = view.weekly();
        if let PlannerView::Weekly(weekday) = view {
            let switch = gtk::DropDown::from_strings(&WEEKDAYS);
            switch.set_selected(u32::from(weekday));
            switch.set_hexpand(true);
            switch.set_tooltip_text(Some("День недели"));
            let (body_ref, window_ref, planner) =
                (body.downgrade(), window.downgrade(), self.clone());
            switch.connect_selected_notify(move |switch| {
                let (Some(body), Some(window), Ok(day)) = (
                    body_ref.upgrade(),
                    window_ref.upgrade(),
                    u8::try_from(switch.selected()),
                ) else {
                    return;
                };
                let planner = planner.clone();
                gtk::glib::idle_add_local_once(move || {
                    planner.render_config(&body, &window, PlannerView::Weekly(day));
                });
            });
            body.append(&switch);
        }
        let add = gtk::Button::with_label(if weekly {
            "Добавить урок"
        } else {
            "Добавить вещь"
        });
        add.set_halign(gtk::Align::Start);
        let context = EditContext::new(self, body, window, view);
        add.connect_clicked(move |_| context.open(None));
        body.append(&add);
        let data = self.items.data();

        let mut entries: Vec<_> = data
            .planner()
            .iter()
            .filter_map(|(&id, entry)| match entry {
                Entry::Weekly { lesson } if matches!(view, PlannerView::Weekly(day) if day == lesson.weekday) => Some((
                    id,
                    entry.clone(),
                    lesson.weekday,
                    lesson.time,
                    lesson.title.as_str(),
                )),
                Entry::Pack { item } if !weekly => Some((
                    id,
                    entry.clone(),
                    0,
                    NaiveTime::default(),
                    item.label.as_str(),
                )),
                _ => None,
            })
            .collect();
        entries.sort_by(|a, b| (a.2, a.3, a.4).cmp(&(b.2, b.3, b.4)));
        if entries.is_empty() {
            body.append(&text(
                if weekly {
                    "На этот день уроков пока нет"
                } else {
                    "Список пуст"
                },
                "muted",
            ));
            return;
        }
        let group = adw::PreferencesGroup::new();
        for (id, entry, _, _, label) in entries {
            let subtitle = match &entry {
                Entry::Weekly { lesson } => format!(
                    "{}–{}",
                    lesson.time.format("%H:%M"),
                    lesson.end.format("%H:%M")
                ),
                Entry::Pack { item } => match &item.scope {
                    PackScope::Always => "Всегда".into(),
                    PackScope::Subject(subject) => subject.clone(),
                    PackScope::Date(date) => date.format("%d.%m.%Y").to_string(),
                },
                _ => continue,
            };
            let row = adw::ActionRow::builder()
                .use_markup(false)
                .title(label)
                .subtitle(&subtitle)
                .build();
            let edit = gtk::Button::from_icon_name("sd-flex-edit-symbolic");
            edit.set_tooltip_text(Some("Изменить"));
            edit.add_css_class("flat");
            edit.set_valign(gtk::Align::Center);
            let context = EditContext::new(self, body, window, view);
            edit.connect_clicked(move |_| context.open(Some((id, &entry))));
            let remove = gtk::Button::from_icon_name("sd-flex-delete-symbolic");
            remove.set_tooltip_text(Some("Удалить"));
            remove.add_css_class("flat");
            remove.set_valign(gtk::Align::Center);
            let context = EditContext::new(self, body, window, view);
            remove.connect_clicked(move |_| context.delete(id));
            row.add_suffix(&edit);
            row.add_suffix(&remove);
            group.add(&row);
        }
        body.append(&group);
    }
}

#[derive(Copy, Clone)]
enum PlannerView {
    Weekly(u8),
    Items(NaiveDate),
    Backpack(NaiveDate),
}

impl PlannerView {
    fn weekly(self) -> bool {
        matches!(self, Self::Weekly(_))
    }

    fn date(self) -> Option<NaiveDate> {
        match self {
            Self::Items(date) | Self::Backpack(date) => Some(date),
            Self::Weekly(_) => None,
        }
    }
}

#[derive(Clone)]
struct EditContext {
    planner: Planner,
    body: gtk::glib::WeakRef<gtk::Box>,
    window: gtk::glib::WeakRef<adw::Dialog>,
    view: PlannerView,
}

impl EditContext {
    fn new(planner: &Planner, body: &gtk::Box, window: &adw::Dialog, view: PlannerView) -> Self {
        Self {
            planner: planner.clone(),
            body: body.downgrade(),
            window: window.downgrade(),
            view,
        }
    }

    fn refresh(&self) {
        self.planner.changed();
        if let (Some(body), Some(window)) = (self.body.upgrade(), self.window.upgrade()) {
            match self.view {
                PlannerView::Backpack(date) => self.planner.render_backpack(&body, &window, date),
                view => self.planner.render_config(&body, &window, view),
            }
        }
    }

    fn delete(&self, id: RecordId) {
        let Some(parent) = self.window.upgrade() else {
            return;
        };
        let confirm = adw::AlertDialog::builder()
            .heading("Удалить запись?")
            .build();
        confirm.add_response("cancel", "Отмена");
        confirm.add_response("delete", "Удалить");
        confirm.set_response_appearance("delete", adw::ResponseAppearance::Destructive);
        confirm.set_close_response("cancel");
        let context = self.clone();
        let parent_weak = parent.downgrade();
        confirm.connect_response(Some("delete"), move |_, _| {
            match context
                .planner
                .items
                .delete_plan(id, Local::now().date_naive())
            {
                Ok(()) => context.refresh(),
                Err(error) => {
                    let message = adw::AlertDialog::builder()
                        .heading("Не удалось удалить")
                        .body(error)
                        .build();
                    message.add_response("close", "Закрыть");
                    if let Some(parent) = parent_weak.upgrade() {
                        message.present(Some(&parent));
                    }
                }
            }
        });
        confirm.present(Some(&parent));
    }

    fn open(&self, existing: Option<(RecordId, &Entry)>) {
        let Some(parent) = self.window.upgrade() else {
            return;
        };
        let weekly = self.view.weekly();
        let (editor, form) = dialog(
            if weekly {
                "Урок в шаблоне"
            } else {
                "Вещь для рюкзака"
            },
            350,
            370,
        );
        let name = entry(
            &form,
            if weekly {
                "Предмет"
            } else {
                "Название"
            },
            "",
        );
        let choices = if weekly {
            WEEKDAYS.as_slice()
        } else {
            &["Всегда", "По предмету", "На дату"]
        };
        let choice = gtk::DropDown::from_strings(choices);
        if let PlannerView::Weekly(day) = self.view {
            choice.set_selected(u32::from(day));
        }
        crate::forms::guard_wheel(&choice);
        form.append(&choice);
        let time_fields = weekly.then(|| {
            (
                entry(&form, "Начало", "08:00"),
                entry(&form, "Конец", "08:40"),
                entry(&form, "Кабинет", ""),
            )
        });
        if let Some((start, end, _)) = &time_fields
            && let Ok(bells) = self
                .planner
                .items
                .data()
                .bells
                .clone()
                .unwrap_or_default()
                .slots()
        {
            let lesson_day = choice.selected() as u8;
            let data = self.planner.items.data();
            let last_end = data
                .planner()
                .values()
                .filter_map(|entry| match entry {
                    Entry::Weekly { lesson } if lesson.weekday == lesson_day => Some(lesson.end),
                    _ => None,
                })
                .max();
            if let Some(bell) = bells
                .iter()
                .find(|bell| last_end.is_none_or(|end| bell.start >= end))
            {
                start.set_text(&bell.start.format("%H:%M").to_string());
                end.set_text(&bell.end.format("%H:%M").to_string());
            }
        }
        let pack_fields = (!weekly).then(|| {
            let subject = entry(&form, "Для какого предмета", "");
            let calendar = gtk::Calendar::new();
            if let Some(date) = self
                .view
                .date()
                .or_else(|| Local::now().date_naive().succ_opt())
            {
                select_date(&calendar, date);
            }
            let date = date_button(&calendar);
            form.append(&date);
            subject.set_visible(false);
            date.set_visible(false);
            let (subject_ref, date_ref) = (subject.downgrade(), date.downgrade());
            choice.connect_selected_notify(move |choice| {
                if let Some(subject) = subject_ref.upgrade() {
                    subject.set_visible(choice.selected() == 1);
                }
                if let Some(date) = date_ref.upgrade() {
                    date.set_visible(choice.selected() == 2);
                }
            });
            (subject, calendar)
        });
        if let Some((_, entry)) = existing {
            match entry {
                Entry::Weekly { lesson } => {
                    name.set_text(&lesson.title);
                    choice.set_selected(u32::from(lesson.weekday));
                    if let Some((start, end, room)) = &time_fields {
                        start.set_text(&lesson.time.format("%H:%M").to_string());
                        end.set_text(&lesson.end.format("%H:%M").to_string());
                        room.set_text(&lesson.room);
                    }
                }
                Entry::Pack { item } => {
                    name.set_text(&item.label);
                    if let Some((subject, calendar)) = &pack_fields {
                        match &item.scope {
                            PackScope::Always => {}
                            PackScope::Subject(value) => {
                                choice.set_selected(1);
                                subject.set_text(value);
                            }
                            PackScope::Date(date) => {
                                choice.set_selected(2);
                                select_date(calendar, *date);
                            }
                        }
                    }
                }
                _ => return,
            }
        }
        let feedback = text("", "muted");
        form.append(&feedback);
        let save = crate::primary("Сохранить");
        form.append(&save);
        let weak = editor.downgrade();
        let context = self.clone();
        let id = existing.map(|(id, _)| id);
        save.connect_clicked(move |_| {
            let result = (|| {
                let title = name.text().trim().to_owned();
                let date = Local::now().date_naive();
                let entry = if let Some((start, end, room)) = &time_fields {
                    let parse = |value: &gtk::Entry| {
                        NaiveTime::parse_from_str(value.text().trim(), "%H:%M")
                            .map_err(|_| "Укажите время в формате ЧЧ:ММ")
                    };
                    Entry::Weekly {
                        lesson: WeeklyLesson {
                            weekday: choice.selected() as u8,
                            title,
                            time: parse(start)?,
                            end: parse(end)?,
                            room: room.text().trim().to_owned(),
                        },
                    }
                } else if let Some((subject, calendar)) = &pack_fields {
                    let scope = match choice.selected() {
                        1 => PackScope::Subject(subject.text().trim().to_owned()),
                        2 => PackScope::Date(selected_date(calendar)),
                        _ => PackScope::Always,
                    };
                    Entry::Pack {
                        item: PackItem {
                            label: title,
                            scope,
                        },
                    }
                } else {
                    return Err("Не удалось открыть форму".to_owned());
                };
                context.planner.items.save_plan(id, entry, date)
            })();
            match result {
                Ok(()) => {
                    context.refresh();
                    if let Some(editor) = weak.upgrade() {
                        editor.close();
                    }
                }
                Err(error) => feedback.set_text(&error),
            }
        });
        editor.present(Some(&parent));
    }
}

fn backpack_check(
    label: &str,
    done: bool,
    enabled: bool,
    feedback: &gtk::Label,
    set: impl Fn(bool) -> Result<(), String> + 'static,
) -> gtk::CheckButton {
    let check = gtk::CheckButton::new();
    check.set_child(Some(&text(label, "section")));
    check.update_property(&[gtk::accessible::Property::Label(label)]);
    check.set_active(done);
    check.set_sensitive(enabled);
    let feedback = feedback.downgrade();
    check.connect_toggled(move |check| {
        if check.is_sensitive()
            && let Err(error) = set(check.is_active())
        {
            check.set_sensitive(false);
            check.set_active(!check.is_active());
            if let Some(feedback) = feedback.upgrade() {
                feedback.set_text(&error);
            }
        }
    });
    check
}

fn entry(form: &gtk::Box, label: &str, value: &str) -> gtk::Entry {
    let field = gtk::Entry::new();
    field.set_placeholder_text(Some(label));
    field.update_property(&[gtk::accessible::Property::Label(label)]);
    field.set_text(value);
    form.append(&field);
    field
}
