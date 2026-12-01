use super::{Lesson, Lessons, RecordId, SchoolData, check_slot, same_subject};
use crate::forms::{ROOM_LIMIT, SUBJECT_LIMIT, length_error};
use chrono::{Datelike, Days, NaiveDate, NaiveTime};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

#[cfg(test)]
mod tests {
    use super::*;
    use crate::lessons::LessonOptions;

    #[test]
    fn copies_a_selected_week_without_repeating_homework() {
        let date = |day| NaiveDate::from_ymd_opt(2026, 12, day).unwrap();
        let start = NaiveTime::from_hms_opt(9, 0, 0).unwrap();
        let end = NaiveTime::from_hms_opt(9, 45, 0).unwrap();
        let model = Lessons::new(SchoolData::default());
        let mut source = Lesson::new("Алгебра", date(2), start, end, "43").unwrap();
        source.homework = "§ 14".into();
        model.store_lesson(source, None).unwrap();
        let mut cancelled = Lesson::new("История", date(3), start, end, "44").unwrap();
        cancelled.options.cancelled = true;
        model.store_lesson(cancelled, None).unwrap();
        model.repeat_week(date(6), date(7)).unwrap();

        let upcoming = &model.on_date(date(9))[0];
        assert_eq!(upcoming.title, "Алгебра");
        assert_eq!(upcoming.room, "43");
        assert!(upcoming.homework.is_empty());
        assert_eq!(model.on_date(date(2))[0].homework, "§ 14");
        assert!(model.on_date(date(10)).is_empty());
        assert_eq!(model.on_date(date(16)).len(), 1);
    }

    #[test]
    fn recurring_lessons_keep_date_exceptions_and_backpack_marks() {
        let date = |day| NaiveDate::from_ymd_opt(2026, 12, day).unwrap();
        let time = |hour| NaiveTime::from_hms_opt(hour, 0, 0).unwrap();
        let model = Lessons::new(SchoolData::default());
        let today = date(7);
        let weekly = WeeklyLesson {
            weekday: 1,
            title: "Физика".into(),
            time: time(8),
            end: time(9),
            room: "12".into(),
        };
        model
            .save_plan(None, Entry::Weekly { lesson: weekly }, today)
            .unwrap();
        assert_eq!(model.on_date(date(8)).len(), 1);
        assert_eq!(model.on_date(date(15)).len(), 1);
        let old = model.on_date(date(8))[0].clone();
        let later = model.on_date(date(15))[0].id;
        let mut changed = old.clone();
        changed.options = LessonOptions {
            replacement: "Физкультура".into(),
            ..LessonOptions::default()
        };
        model.store_lesson(changed, Some(old.id)).unwrap();
        model.delete_lesson(later).unwrap();
        for (label, scope) in [
            ("Форма", PackScope::Subject("Физкультура".into())),
            ("форма", PackScope::Date(date(8))),
            ("Учебник", PackScope::Subject("Физика".into())),
        ] {
            model
                .save_plan(
                    None,
                    Entry::Pack {
                        item: PackItem {
                            label: label.into(),
                            scope,
                        },
                    },
                    today,
                )
                .unwrap();
        }
        let bag = model.data().backpack(date(8));
        assert_eq!(bag.lessons[0].title, "Физкультура");
        assert!(model.data().backpack(date(9)).items.is_empty());
        assert_eq!(bag.items.len(), 1);
        model.mark_packed(date(8), "Форма", true).unwrap();
        model
            .store_lesson(
                Lesson::new("Физкультура", date(8), time(10), time(11), "").unwrap(),
                None,
            )
            .unwrap();
        model.mark_lesson_packed(date(8), old.id, true).unwrap();
        assert!(model.mark_lesson_packed(date(9), old.id, true).is_err());
        let bytes = serde_json::to_vec(&*model.data()).unwrap();
        let reopened = Lessons::new(SchoolData::decode(&bytes).unwrap().0);
        reopened.refresh_week(today).unwrap();
        assert!(reopened.on_date(date(15)).is_empty());
        assert_eq!(reopened.on_date(date(8))[0].id, old.id);
        let bag = reopened.data().backpack(date(8));
        assert!(bag.items[0].done);
        assert!(bag.lessons[0].done);
        assert!(!bag.lessons[1].done);
        reopened.mark_lesson_packed(date(8), old.id, false).unwrap();
        assert!(!reopened.data().backpack(date(8)).lessons[0].done);
        assert!(reopened.data().suppressed(later));
    }
}

pub const WEEKDAYS: [&str; 7] = [
    "Понедельник",
    "Вторник",
    "Среда",
    "Четверг",
    "Пятница",
    "Суббота",
    "Воскресенье",
];
const ITEM_LIMIT: usize = 100;

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct WeeklyLesson {
    /// Monday is zero.
    pub weekday: u8,
    pub title: String,
    pub time: NaiveTime,
    pub end: NaiveTime,
    pub room: String,
}

impl WeeklyLesson {
    fn validate(&self) -> Result<(), String> {
        if self.weekday > 6 {
            return Err("Выберите день недели".into());
        }
        let date = NaiveDate::default();
        Lesson::new(&self.title, date, self.time, self.end, &self.room)?;
        if let Some(error) = length_error(&self.title, "", SUBJECT_LIMIT)
            .or_else(|| length_error(&self.room, "", ROOM_LIMIT))
        {
            return Err(error);
        }
        Ok(())
    }

    fn lesson(&self, id: RecordId, date: NaiveDate) -> Result<Lesson, String> {
        let mut lesson = Lesson::new(&self.title, date, self.time, self.end, &self.room)?;
        lesson.id = id;
        Ok(lesson)
    }

    fn matches(&self, date: NaiveDate, lesson: &Lesson) -> bool {
        lesson.date == date
            && lesson.title == self.title.trim()
            && lesson.room == self.room.trim()
            && lesson.time == self.time
            && lesson.end == self.end
            && lesson.note.is_empty()
            && lesson.options == Default::default()
    }
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "scope", content = "value", rename_all = "snake_case")]
pub enum PackScope {
    Always,
    Subject(String),
    Date(NaiveDate),
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct PackItem {
    pub label: String,
    pub scope: PackScope,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum Entry {
    Weekly {
        lesson: WeeklyLesson,
    },
    Pack {
        item: PackItem,
    },
    Occurrence {
        template: RecordId,
        date: NaiveDate,
        original: WeeklyLesson,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        suppressed: bool,
    },
    Mark {
        date: NaiveDate,
        label: String,
        #[serde(default = "packed_by_default")]
        done: bool,
    },
    LessonMark {
        date: NaiveDate,
        lesson: RecordId,
        title: String,
        done: bool,
    },
}

#[derive(Serialize)]
pub struct PackView {
    pub lessons: Vec<PackLesson>,
    pub items: Vec<PackRow>,
}

#[derive(Serialize)]
pub struct PackLesson {
    pub id: RecordId,
    pub done: bool,
    pub title: String,
    pub time: NaiveTime,
    pub end: NaiveTime,
    pub cancelled: bool,
}

#[derive(Serialize)]
pub struct PackRow {
    pub label: String,
    pub done: bool,
}

fn packed_by_default() -> bool {
    true
}

fn label_key(label: &str) -> String {
    label
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
        .to_lowercase()
}

fn stable_id(key: &str) -> RecordId {
    let digest = ring::digest::digest(&ring::digest::SHA256, key.as_bytes());
    let mut bytes = [0; 16];
    bytes.copy_from_slice(&digest.as_ref()[..16]);
    bytes[6] = (bytes[6] & 15) | 128;
    bytes[8] = (bytes[8] & 63) | 128;
    RecordId::from_bytes(bytes)
}

fn occurrence_id(template: RecordId, date: NaiveDate) -> RecordId {
    stable_id(&format!("school-day/weekly/{template}/{date}"))
}

fn mark_id(date: NaiveDate, label: &str) -> RecordId {
    stable_id(&format!("school-day/pack/{date}/{}", label_key(label)))
}

fn lesson_mark_id(date: NaiveDate, lesson: RecordId) -> RecordId {
    stable_id(&format!("school-day/pack-lesson/{date}/{lesson}"))
}

fn validate_label(label: &str, max: usize) -> Result<(), String> {
    if label.trim().is_empty() || label.chars().any(char::is_control) {
        return Err("Заполните название".into());
    }
    length_error(label, "", max).map_or(Ok(()), Err)
}

impl SchoolData {
    pub(super) fn suppress_occurrence(&mut self, id: RecordId, remove: bool) {
        if let Some(Entry::Occurrence { suppressed, .. }) = self.planner.get_mut(&id) {
            *suppressed = remove;
        }
    }

    pub(super) fn cancel_occurrence_for(&mut self, lesson: &Lesson) {
        self.suppress_occurrence(lesson.id, true);
        let covered: Vec<_> = self
            .planner
            .iter()
            .filter_map(|(&id, entry)| {
                if let Entry::Weekly { lesson: slot } = entry
                    && u32::from(slot.weekday) == lesson.date.weekday().num_days_from_monday()
                    && slot.time < lesson.end
                    && lesson.time < slot.end
                {
                    Some((id, slot.clone()))
                } else {
                    None
                }
            })
            .collect();
        for (template, original) in covered {
            let id = occurrence_id(template, lesson.date);
            if !self.lessons.iter().any(|other| other.id == id) {
                self.planner.entry(id).or_insert(Entry::Occurrence {
                    template,
                    date: lesson.date,
                    original,
                    suppressed: true,
                });
            }
        }
    }

    pub(super) fn suppressed(&self, id: RecordId) -> bool {
        matches!(
            self.planner.get(&id),
            Some(Entry::Occurrence {
                suppressed: true,
                ..
            })
        )
    }

    pub fn planner(&self) -> &BTreeMap<RecordId, Entry> {
        &self.planner
    }

    pub(super) fn validate_planner(&self) -> Result<(), String> {
        let mut slots: [Vec<&WeeklyLesson>; 7] = Default::default();
        for (id, entry) in &self.planner {
            if id.is_nil() {
                return Err("Пустой идентификатор записи планировщика".into());
            }
            match entry {
                Entry::Weekly { lesson } => {
                    lesson.validate()?;
                    slots[usize::from(lesson.weekday)].push(lesson);
                }
                Entry::Pack { item } => {
                    validate_label(&item.label, ITEM_LIMIT)?;
                    if let PackScope::Subject(subject) = &item.scope {
                        validate_label(subject, SUBJECT_LIMIT)?;
                    }
                }
                Entry::Occurrence {
                    template,
                    date,
                    original,
                    ..
                } => {
                    original.validate()?;
                    if template.is_nil()
                        || *id != occurrence_id(*template, *date)
                        || u32::from(original.weekday) != date.weekday().num_days_from_monday()
                    {
                        return Err("Повреждена запись о повторяющемся уроке".into());
                    }
                }
                Entry::Mark { date, label, .. } => {
                    validate_label(label, ITEM_LIMIT)?;
                    if *id != mark_id(*date, label) {
                        return Err("Повреждена отметка рюкзака".into());
                    }
                }
                Entry::LessonMark {
                    date,
                    lesson,
                    title,
                    ..
                } => {
                    if lesson.is_nil() || *id != lesson_mark_id(*date, *lesson) {
                        return Err("Повреждена отметка об уроке".into());
                    }
                    if title.trim().is_empty() || title.contains('\0') {
                        return Err("Некорректное название урока".into());
                    }
                }
            }
        }
        for day in &mut slots {
            day.sort_by_key(|lesson| lesson.time);
            if day.windows(2).any(|pair| pair[0].end > pair[1].time) {
                return Err("Уроки в недельном шаблоне пересекаются по времени".into());
            }
        }
        Ok(())
    }

    pub fn backpack(&self, date: NaiveDate) -> PackView {
        let options = self.days.get(&date).copied().unwrap_or_default();
        let lessons: Vec<_> = self
            .lessons
            .iter()
            .filter(|lesson| lesson.date == date)
            .map(|lesson| PackLesson {
                id: lesson.id,
                done: matches!(
                    self.planner.get(&lesson_mark_id(date, lesson.id)),
                    Some(Entry::LessonMark { done: true, .. })
                ),
                title: if lesson.options.replacement.trim().is_empty() {
                    lesson.title.clone()
                } else {
                    lesson.options.replacement.trim().to_owned()
                },
                time: lesson.time,
                end: options.end_time(lesson),
                cancelled: lesson.options.cancelled,
            })
            .collect();
        let mut items = BTreeMap::new();
        for entry in self.planner.values() {
            if let Entry::Pack { item } = entry {
                let applies = match &item.scope {
                    PackScope::Always => true,
                    PackScope::Subject(subject) => lessons
                        .iter()
                        .any(|lesson| !lesson.cancelled && same_subject(&lesson.title, subject)),
                    PackScope::Date(wanted) => date == *wanted,
                };
                if applies {
                    items
                        .entry(label_key(&item.label))
                        .or_insert_with(|| PackRow {
                            done: matches!(
                                self.planner.get(&mark_id(date, &item.label)),
                                Some(Entry::Mark { done: true, .. })
                            ),
                            label: item.label.clone(),
                        });
                }
            }
        }
        PackView {
            lessons,
            items: items.into_values().collect(),
        }
    }

    fn populate(&mut self, today: NaiveDate) -> Result<(), String> {
        let templates: BTreeMap<_, _> = self
            .planner
            .iter()
            .filter_map(|(id, entry)| {
                if let Entry::Weekly { lesson } = entry {
                    Some((*id, lesson.clone()))
                } else {
                    None
                }
            })
            .collect();

        // A modified or deleted occurrence is a date-specific exception. Retain the
        // receipt even when the lesson disappears, including across imports and sync.
        let mut removed_by_template = Vec::new();
        self.lessons.retain(|lesson| {
            let Some(Entry::Occurrence {
                template,
                date,
                original,
                ..
            }) = self.planner.get(&lesson.id)
            else {
                return true;
            };
            let keep = *date < today
                || !original.matches(*date, lesson)
                || !lesson.homework.is_empty()
                || templates
                    .get(template)
                    .is_some_and(|t| t.weekday == original.weekday);
            if !keep {
                removed_by_template.push(lesson.id);
            }
            keep
        });
        for id in removed_by_template {
            self.planner.remove(&id);
        }

        let days = 14 - u64::from(today.weekday().num_days_from_monday());
        for date in (0..days).filter_map(|offset| today.checked_add_days(Days::new(offset))) {
            for (&template, weekly) in &templates {
                if date.weekday().num_days_from_monday() != u32::from(weekly.weekday) {
                    continue;
                }
                let id = occurrence_id(template, date);
                let current = self.lessons.iter().position(|lesson| lesson.id == id);
                let candidate = match (self.planner.get(&id), current) {
                    (
                        Some(Entry::Occurrence {
                            original,
                            suppressed: false,
                            ..
                        }),
                        Some(index),
                    ) if original != weekly && original.matches(date, &self.lessons[index]) => {
                        let mut lesson = weekly.lesson(id, date)?;
                        let previous = &self.lessons[index];
                        lesson.homework.clone_from(&previous.homework);
                        lesson.homework_id = previous.homework_id;
                        lesson.homework_completed = previous.homework_completed;
                        lesson
                    }
                    (None, None) => weekly.lesson(id, date)?,
                    _ => continue,
                };
                if check_slot(&self.lessons, &candidate).is_err() {
                    continue;
                }
                if let Some(index) = current {
                    self.lessons[index] = candidate;
                } else {
                    self.lessons.push(candidate);
                }
                self.planner.insert(
                    id,
                    Entry::Occurrence {
                        template,
                        date,
                        original: weekly.clone(),
                        suppressed: false,
                    },
                );
            }
        }
        self.lessons
            .sort_by_key(|lesson| (lesson.date, lesson.time));
        Ok(())
    }
}

impl Lessons {
    pub fn refresh_week(&self, today: NaiveDate) -> Result<(), String> {
        let data = self.data();
        let mut next = data.clone();
        next.populate(today)?;
        if *data != next {
            drop(data);
            self.commit(next)?;
        }
        Ok(())
    }

    pub fn save_plan(
        &self,
        id: Option<RecordId>,
        entry: Entry,
        today: NaiveDate,
    ) -> Result<(), String> {
        let mut next = self.data().clone();
        if !matches!(entry, Entry::Weekly { .. } | Entry::Pack { .. }) {
            return Err("Эта запись создаётся автоматически".into());
        }
        if let Some(id) = id {
            let old = next.planner.get(&id).ok_or("Запись удалена")?;
            if std::mem::discriminant(old) != std::mem::discriminant(&entry) {
                return Err("Неверный тип записи".into());
            }
        }
        next.planner
            .insert(id.unwrap_or_else(RecordId::new_v4), entry);
        next.validate_planner()?;
        next.populate(today)?;
        self.replace(next)
    }

    pub fn repeat_week(&self, selected: NaiveDate, today: NaiveDate) -> Result<(), String> {
        let start = selected
            .checked_sub_days(Days::new(u64::from(
                selected.weekday().num_days_from_monday(),
            )))
            .ok_or("Неверная дата недели")?;
        let mut next = self.data().clone();
        let lessons: Vec<_> = next
            .lessons
            .iter()
            .filter(|lesson| {
                let offset = lesson.date.signed_duration_since(start).num_days();
                (0..7).contains(&offset) && !lesson.options.cancelled
            })
            .map(|lesson| WeeklyLesson {
                weekday: lesson.date.weekday().num_days_from_monday() as u8,
                title: if lesson.options.replacement.trim().is_empty() {
                    lesson.title.clone()
                } else {
                    lesson.options.replacement.clone()
                },
                time: lesson.time,
                end: lesson.end,
                room: lesson.room.clone(),
            })
            .collect();
        if lessons.is_empty() {
            return Err("В выбранной неделе нет уроков".into());
        }
        let existing: BTreeMap<_, _> = next
            .planner
            .iter()
            .filter_map(|(&id, entry)| {
                if let Entry::Weekly { lesson } = entry {
                    Some(((lesson.weekday, lesson.time), id))
                } else {
                    None
                }
            })
            .collect();
        next.planner
            .retain(|_, entry| !matches!(entry, Entry::Weekly { .. }));
        for lesson in lessons {
            let id = existing
                .get(&(lesson.weekday, lesson.time))
                .copied()
                .unwrap_or_else(RecordId::new_v4);
            next.planner.insert(id, Entry::Weekly { lesson });
        }
        next.validate_planner()?;
        next.populate(today)?;
        self.replace(next)
    }

    pub fn delete_plan(&self, id: RecordId, today: NaiveDate) -> Result<(), String> {
        let mut next = self.data().clone();
        if !matches!(
            next.planner.get(&id),
            Some(Entry::Weekly { .. } | Entry::Pack { .. })
        ) {
            return Err("Запись удалена".into());
        }
        next.planner.remove(&id);
        next.populate(today)?;
        self.replace(next)
    }

    pub fn mark_lesson_packed(
        &self,
        date: NaiveDate,
        id: RecordId,
        done: bool,
    ) -> Result<(), String> {
        let mut next = self.data().clone();
        let lesson = next
            .lessons
            .iter()
            .find(|lesson| lesson.id == id && lesson.date == date && !lesson.options.cancelled)
            .ok_or("Урок недоступен на эту дату")?;
        next.planner.insert(
            lesson_mark_id(date, id),
            Entry::LessonMark {
                date,
                lesson: id,
                title: if lesson.options.replacement.trim().is_empty() {
                    lesson.title.clone()
                } else {
                    lesson.options.replacement.trim().to_owned()
                },
                done,
            },
        );
        self.replace(next)
    }

    pub fn mark_packed(&self, date: NaiveDate, label: &str, done: bool) -> Result<(), String> {
        validate_label(label, ITEM_LIMIT)?;
        let mut next = self.data().clone();
        let id = mark_id(date, label);
        next.planner.insert(
            id,
            Entry::Mark {
                date,
                label: label_key(label),
                done,
            },
        );
        self.replace(next)
    }
}
