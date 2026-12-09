use std::collections::{HashMap, HashSet};

use super::{Lesson, Lessons, NaiveDate, NaiveTime, RecordId, validate_sorted_lessons};

#[derive(Clone, Copy, Debug, PartialEq, Eq, serde::Deserialize)]
pub struct DaySlot {
    pub id: RecordId,
    pub time: NaiveTime,
    pub end: NaiveTime,
}

impl From<&Lesson> for DaySlot {
    fn from(lesson: &Lesson) -> Self {
        Self {
            id: lesson.id,
            time: lesson.time,
            end: lesson.end,
        }
    }
}

impl super::SchoolData {
    pub(super) fn shift_following_lessons(
        &mut self,
        date: NaiveDate,
        expected_first: DaySlot,
        new_start: NaiveTime,
    ) -> Result<(), String> {
        let start = self.lessons.partition_point(|lesson| lesson.date < date);
        let first = self.lessons.get(start).filter(|lesson| lesson.date == date);
        if first.map(DaySlot::from) != Some(expected_first) {
            return Err("Первый урок изменился. Откройте редактор урока заново".into());
        }
        let shift = new_start - expected_first.time;
        for lesson in self.lessons[start + 1..]
            .iter_mut()
            .take_while(|lesson| lesson.date == date)
        {
            let (time, start_overflow) = lesson.time.overflowing_add_signed(shift);
            let (end, end_overflow) = lesson.end.overflowing_add_signed(shift);
            if start_overflow != 0 || end_overflow != 0 {
                return Err("Все уроки должны начинаться и заканчиваться в пределах дня".into());
            }
            lesson.time = time;
            lesson.end = end;
        }
        Ok(())
    }
}

impl Lessons {
    /// Move records into the existing slots of this date.
    pub fn reorder_day(
        &self,
        date: NaiveDate,
        expected: &[DaySlot],
        order: &[RecordId],
    ) -> Result<(), String> {
        let today = self.on_date(date);
        if today.is_empty() {
            return Err("На эту дату уроков нет".into());
        }
        if today.iter().map(DaySlot::from).ne(expected.iter().copied()) {
            return Err("Расписание изменилось. Повторите перестановку".into());
        }
        let by_id: HashMap<_, _> = today.iter().map(|lesson| (lesson.id, lesson)).collect();
        let unique: HashSet<_> = order.iter().collect();
        if order.len() != today.len()
            || unique.len() != today.len()
            || order.iter().any(|id| !by_id.contains_key(id))
        {
            return Err("Укажите каждый урок дня ровно один раз".into());
        }
        if today
            .iter()
            .map(|lesson| lesson.id)
            .eq(order.iter().copied())
        {
            return Ok(());
        }
        let changed: Vec<Lesson> = today
            .iter()
            .zip(order)
            .map(|(slot, id)| {
                let mut lesson = by_id[id].clone();
                lesson.time = slot.time;
                lesson.end = slot.end;
                lesson
            })
            .collect();
        drop(today);

        validate_sorted_lessons(&changed)?;
        let mut data = self.data().clone();
        let start = data.lessons.partition_point(|lesson| lesson.date < date);
        data.lessons.splice(start..start + changed.len(), changed);
        self.replace(data)
    }
}
