use std::collections::BTreeMap;

use chrono::{Days, NaiveDate, NaiveTime};
use school_day_core::bells::{BellSchedule, suggested_time};
use school_day_core::lessons::sync::{MergePlan, Snapshot};
use school_day_core::lessons::{DayOptions, DaySlot, Lessons, RecordId, SchoolData};
use serde_json::json;

fn date() -> NaiveDate {
    "2031-09-01".parse().unwrap()
}

fn time(value: &str) -> NaiveTime {
    value.parse().unwrap()
}

fn fixture() -> SchoolData {
    let source = json!({
        "format_version": 1,
        "pending_homework": [],
        "lessons": [
            {
                "id": RecordId::from_u128(1), "title": "Алгебра", "date": date(),
                "time": "08:00:00", "end": "08:40:00", "room": "7", "note": "Принести тетрадь",
                "homework": "Номер 10", "homework_id": RecordId::from_u128(11), "homework_completed": true
            },
            {
                "id": RecordId::from_u128(2), "title": "Биология", "date": date(),
                "time": "08:50:00", "end": "09:20:00", "room": "8",
                "options": {"replacement": "История"}
            },
            {
                "id": RecordId::from_u128(3), "title": "Физика", "date": date(),
                "time": "09:40:00", "end": "10:25:00"
            },
            {
                "id": RecordId::from_u128(4), "title": "Музыка", "date": date() + Days::new(1),
                "time": "08:00:00", "end": "08:40:00"
            }
        ]
    });
    SchoolData::decode(&serde_json::to_vec(&source).unwrap())
        .unwrap()
        .0
}

fn slots(model: &Lessons, date: NaiveDate) -> Vec<DaySlot> {
    model.on_date(date).iter().map(DaySlot::from).collect()
}

fn ids(slots: &[DaySlot]) -> Vec<RecordId> {
    slots.iter().map(|slot| slot.id).collect()
}

fn shift_first(
    model: &Lessons,
    date: NaiveDate,
    new_start: NaiveTime,
) -> Result<Vec<RecordId>, String> {
    let mut first = model.on_date(date)[0].clone();
    let expected = DaySlot::from(&first);
    first.end += new_start - first.time;
    first.time = new_start;
    model.edit_first_lesson(first, expected)
}

#[test]
fn reorder_preserves_lesson_details_and_backpack() {
    let model = Lessons::new(fixture());
    let original = slots(&model, date());
    let mut order = ids(&original);
    order.rotate_left(1);
    model
        .mark_lesson_packed(date(), original[0].id, true)
        .unwrap();
    model.reorder_day(date(), &original, &order).unwrap();

    let day = model.on_date(date());
    assert_eq!(
        day.iter().map(|lesson| lesson.id).collect::<Vec<_>>(),
        order
    );
    assert_eq!(day[0].options.replacement, "История");
    assert_eq!(day[2].room, "7");
    assert_eq!(day[2].note, "Принести тетрадь");
    assert_eq!(day[2].homework, "Номер 10");
    assert_eq!(day[2].homework_id, Some(RecordId::from_u128(11)));
    assert!(day[2].homework_completed);
    assert_eq!(day[2].time, original[2].time);
    assert!(
        model
            .data()
            .backpack(date())
            .lessons
            .iter()
            .any(|lesson| { lesson.id == original[0].id && lesson.done })
    );
}

#[test]
fn shift_keeps_durations_breaks_and_other_dates() {
    let model = Lessons::new(fixture());
    let before = slots(&model, date());
    let next = slots(&model, date() + Days::new(1));
    for first in ["07:25:00", "09:10:00"] {
        shift_first(&model, date(), time(first)).unwrap();
        let actual = slots(&model, date());
        assert_eq!(actual[0].time, time(first));
        for (old, new) in before.iter().zip(actual) {
            assert_eq!(new.time - time(first), old.time - before[0].time);
            assert_eq!(new.end - new.time, old.end - old.time);
        }
        assert_eq!(slots(&model, date() + Days::new(1)), next);
    }
}

#[test]
fn day_edit_is_one_undo_redo_operation() {
    let model = Lessons::new(fixture());
    let before = slots(&model, date());
    shift_first(&model, date(), time("10:30:00")).unwrap();
    let after = slots(&model, date());
    assert!(model.travel(false).unwrap());
    assert_eq!(slots(&model, date()), before);
    assert!(model.travel(true).unwrap());
    assert_eq!(slots(&model, date()), after);
}

#[test]
fn invalid_order_stale_schedule_and_midnight_are_atomic() {
    let model = Lessons::new(fixture());
    let before = slots(&model, date());
    let order = ids(&before);
    let mut stale = before.clone();
    stale[0].end = time("08:41:00");
    assert!(model.reorder_day(date(), &stale, &order).is_err());
    let foreign = RecordId::from_u128(4);
    for invalid in [
        vec![order[0]],
        vec![order[0], order[0], order[2]],
        vec![order[0], order[1], foreign],
    ] {
        assert!(model.reorder_day(date(), &before, &invalid).is_err());
    }
    assert!(shift_first(&model, date(), time("21:35:00")).is_err());
    assert!(model.reorder_day(date() + Days::new(5), &[], &[]).is_err());
    assert_eq!(model.revision(), 0);
    assert_eq!(slots(&model, date()), before);
}

#[test]
fn failed_write_does_not_change_schedule_and_noop_does_not_write() {
    let model = Lessons::with_writer(fixture(), |_| Err("Ошибка записи".into()));
    let before = slots(&model, date());
    let order = ids(&before);
    model.reorder_day(date(), &before, &order).unwrap();
    assert!(shift_first(&model, date(), time("10:00:00")).is_err());
    assert_eq!(model.revision(), 0);
    assert_eq!(slots(&model, date()), before);
}

#[test]
fn weekly_template_keeps_its_times_on_other_occurrences() {
    let model = Lessons::new(fixture());
    model.repeat_week(date(), date()).unwrap();
    let next_date = date() + Days::new(7);
    let before = slots(&model, next_date);
    assert_eq!(before.len(), 3);
    let mut order = ids(&before);
    order.reverse();
    model.reorder_day(next_date, &before, &order).unwrap();
    shift_first(&model, next_date, time("09:00:00")).unwrap();
    let edited = slots(&model, next_date);
    model.refresh_week(next_date).unwrap();
    assert_eq!(slots(&model, next_date), edited);
    let following = slots(&model, date() + Days::new(14));
    assert_eq!(following[0].time, before[0].time);
}

#[test]
fn rescheduled_day_round_trips_and_syncs_both_directions() {
    let original = fixture();
    let left = RecordId::from_u128(20);
    let right = RecordId::from_u128(21);
    let first = Snapshot::new(left, None, &original).unwrap();
    let second = Snapshot::new(right, None, &original).unwrap();
    let baseline = MergePlan::compare(None, &first, &second)
        .unwrap()
        .resolve(&BTreeMap::new())
        .unwrap()
        .checkpoint()
        .clone();
    let model = Lessons::new(original.clone());
    let before = slots(&model, date());
    let mut order = ids(&before);
    order.swap(0, 1);
    model.reorder_day(date(), &before, &order).unwrap();

    shift_first(&model, date(), time("08:20:00")).unwrap();
    let bytes = serde_json::to_vec(&*model.data()).unwrap();
    let saved = SchoolData::decode(&bytes).unwrap().0;
    for (sender, receiver) in [(left, right), (right, left)] {
        let updated = Snapshot::new(sender, Some(baseline.id()), &saved).unwrap();
        let old = Snapshot::new(receiver, Some(baseline.id()), &original).unwrap();
        let plan = MergePlan::compare(Some(&baseline), &old, &updated).unwrap();
        let prepared = plan.resolve(&BTreeMap::new()).unwrap();
        let merged = prepared.schedule_for(&old, &original).unwrap().unwrap();
        assert_eq!(slots(&Lessons::new(merged), date()), slots(&model, date()));
    }
}

#[test]
fn edit_keeps_first_lesson_metadata_and_rejects_a_stale_first_slot() {
    let model = Lessons::new(fixture());
    let mut first = model.on_date(date())[0].clone();
    let expected = DaySlot::from(&first);
    first.title = "Геометрия".into();
    first.time = time("09:00:00");
    first.end = time("09:40:00");
    model.edit_first_lesson(first.clone(), expected).unwrap();
    let after = model.on_date(date()).to_vec();
    assert_eq!(after[0].title, "Геометрия");
    assert_eq!(after[0].homework_id, Some(RecordId::from_u128(11)));
    assert!(after[0].homework_completed);
    assert_eq!(after[1].time, time("09:50:00"));
    assert!(model.edit_first_lesson(first, expected).is_err());
    assert_eq!(&*model.on_date(date()), after.as_slice());
}

#[test]
fn changing_a_later_lesson_only_changes_that_lesson() {
    let model = Lessons::new(fixture());
    let before = slots(&model, date());
    let mut later = model.on_date(date())[1].clone();
    later.time = time("08:55:00");
    later.end = time("09:25:00");
    assert!(model.edit_first_lesson(later.clone(), before[1]).is_err());
    model.store_lesson(later, Some(before[1].id)).unwrap();
    let after = slots(&model, date());
    assert_eq!(before[0], after[0]);
    assert_eq!(before[2], after[2]);
    assert_eq!(after[1].time, time("08:55:00"));
}

#[test]
fn lengthening_the_shifted_first_lesson_cannot_overlap_the_second() {
    let model = Lessons::new(fixture());
    let before = slots(&model, date());
    let mut first = model.on_date(date())[0].clone();
    first.time = time("09:00:00");
    first.end = time("09:51:00");
    assert!(model.edit_first_lesson(first, before[0]).is_err());
    assert_eq!(slots(&model, date()), before);
    assert_eq!(model.revision(), 0);
}

#[test]
fn short_bells_keep_breaks_and_use_short_length_in_fallback() {
    let bells = BellSchedule::default();
    let normal = bells.slots().unwrap();
    let short = DayOptions {
        short_minutes: Some(25),
        remote: false,
    };
    let slots = bells.slots_for_day(short).unwrap();
    assert_eq!(slots[0].start, normal[0].start);
    assert_eq!(slots[1].start, time("08:35:00"));
    for slot in &slots {
        assert_eq!((slot.end - slot.start).num_minutes(), 25);
    }
    for (pair, minutes) in slots.windows(2).zip(&bells.breaks) {
        assert_eq!(
            (pair[1].start - pair[0].end).num_minutes(),
            i64::from(*minutes)
        );
    }
    let five = DayOptions {
        short_minutes: Some(5),
        remote: false,
    };
    let slots_five = bells.slots_for_day(five).unwrap();
    assert_eq!(slots_five[1].start, time("08:15:00"));
    assert_eq!(slots_five[1].end, time("08:20:00"));
    let long = DayOptions {
        short_minutes: Some(70),
        remote: true,
    };
    assert_eq!(bells.slots_for_day(long).unwrap(), normal);
    assert!(
        bells
            .slots_for_day(DayOptions {
                short_minutes: Some(0),
                remote: false
            })
            .is_err()
    );

    let model = Lessons::new(fixture());
    let day = model.on_date(date());
    let (index, start, end) = suggested_time(&day, &slots[..1], bells.minutes_for_day(short));
    assert_eq!(index, None);
    assert_eq!(start, time("10:35:00"));
    assert_eq!(end, time("11:00:00"));
}
