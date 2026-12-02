mod lan;

use chrono::NaiveDate;
use jni::JNIEnv;
use jni::objects::{JByteArray, JObject};
use jni::sys::jbyteArray;
use school_day_core::bells::{BellSchedule, suggested_time};
use school_day_core::lessons::planner::Entry;
use school_day_core::lessons::{
    DayOptions, HomeworkId, Lesson, Lessons, MAX_BYTES, RecordId, SchoolData,
};
use serde::Deserialize;
use serde_json::{Value, json};

#[derive(Deserialize)]
#[serde(tag = "op", rename_all = "snake_case")]
enum Command {
    Open,
    RefreshWeek,
    Backpack {
        date: NaiveDate,
    },
    RepeatWeek {
        date: NaiveDate,
    },
    SavePlan {
        id: Option<RecordId>,
        entry: Entry,
    },
    DeletePlan {
        id: RecordId,
    },
    MarkLessonPacked {
        date: NaiveDate,
        id: RecordId,
        done: bool,
    },
    MarkPacked {
        date: NaiveDate,
        label: String,
        done: bool,
    },
    SuggestLessonTime {
        config: BellSchedule,
        lessons: Vec<Lesson>,
    },
    SaveLesson {
        lesson: Lesson,
        id: Option<RecordId>,
        homework: Option<String>,
    },
    DeleteLesson {
        id: RecordId,
    },
    Day {
        date: NaiveDate,
        options: DayOptions,
    },
    SaveTask {
        id: Option<RecordId>,
        title: String,
        date: Option<NaiveDate>,
        body: String,
        target: Option<RecordId>,
    },
    LinkedText {
        id: RecordId,
        body: String,
    },
    Complete {
        id: RecordId,
        linked: bool,
        done: bool,
    },
    ClearCompleted {
        expected: usize,
    },
    SetBells {
        bells: BellSchedule,
    },
    DeleteTask {
        id: RecordId,
        linked: bool,
    },
}
fn task_id(id: RecordId, linked: bool) -> HomeworkId {
    if linked {
        HomeworkId::Linked(id)
    } else {
        HomeworkId::Pending(id)
    }
}

fn execute(document: &[u8], command: &[u8]) -> Result<Value, String> {
    if command.len() > MAX_BYTES {
        return Err("Слишком большой запрос".into());
    }
    let (data, migrated) = SchoolData::decode(document)?;
    let lessons = Lessons::new(data);
    let today = chrono::Local::now().date_naive();
    match serde_json::from_slice(command).map_err(|e| e.to_string())? {
        Command::Open => {}
        Command::RefreshWeek => lessons.refresh_week(today)?,
        Command::Backpack { date } => {
            return serde_json::to_value(lessons.data().backpack(date)).map_err(|e| e.to_string());
        }
        Command::RepeatWeek { date } => lessons.repeat_week(date, today)?,
        Command::SavePlan { id, entry } => lessons.save_plan(id, entry, today)?,
        Command::DeletePlan { id } => lessons.delete_plan(id, today)?,
        Command::MarkLessonPacked { date, id, done } => {
            lessons.mark_lesson_packed(date, id, done)?
        }
        Command::MarkPacked { date, label, done } => lessons.mark_packed(date, &label, done)?,
        Command::SuggestLessonTime { config, lessons } => {
            let slots = config.slots()?;
            let (index, time, end) = suggested_time(&lessons, &slots, config.lesson_minutes);
            return Ok(json!({"index":index,"time":time,"end":end}));
        }
        Command::SaveLesson {
            mut lesson,
            id,
            homework,
        } => {
            if let Some(homework) = &homework {
                lesson.homework = homework.trim().to_owned();
            }
            if let Some(id) = id {
                let items = lessons.borrow();
                let old = items.iter().find(|l| l.id == id).ok_or("Урок удалён")?;
                if homework.is_none() {
                    lesson.homework.clone_from(&old.homework);
                }
                lesson.homework_completed =
                    old.homework_completed && old.homework == lesson.homework;
            }
            lessons.store_lesson(lesson, id)?;
        }
        Command::DeleteLesson { id } => {
            lessons.delete_lesson(id)?;
        }
        Command::Day { date, options } => lessons.set_day_options(date, options)?,
        Command::SaveTask {
            id,
            title,
            date,
            body,
            target,
        } => {
            lessons.save_pending(id, &title, date, &body, target)?;
        }
        Command::LinkedText { id, body } => lessons.set_homework_text(id, &body, false)?,
        Command::Complete { id, linked, done } => {
            lessons.set_homework_completed(task_id(id, linked), done)?
        }
        Command::ClearCompleted { expected } => lessons.clear_completed_homework(expected)?,
        Command::SetBells { bells } => lessons.set_bells(bells)?,
        Command::DeleteTask { id, linked } => {
            lessons.delete_homework(task_id(id, linked))?;
        }
    }
    let tasks:Vec<_> = lessons.homework().iter().map(|h| {
        let (id,linked) = match h.id {HomeworkId::Linked(id)=>(id,true),HomeworkId::Pending(id)=>(id,false)};
        json!({"id":id,"linked":linked,"title":h.title,"body":h.body,"date":h.date,"completed":h.completed})
    }).collect();
    let data = lessons.data();
    let encoded = serde_json::to_vec(&*data).map_err(|e| e.to_string())?;
    if encoded.len() > MAX_BYTES {
        return Err("Расписание превышает 32 МиБ".into());
    }
    let bells = data.bells.clone().unwrap_or_default();
    let slots = bells
        .slots()?
        .into_iter()
        .map(|b| json!({"time":b.start,"end":b.end}))
        .collect::<Vec<_>>();
    let short_ends: std::collections::BTreeMap<_, _> = lessons
        .borrow()
        .iter()
        .filter_map(|lesson| {
            let end = lessons.day_options(lesson.date).end_time(lesson);
            (end != lesson.end).then_some((lesson.id, end))
        })
        .collect();
    Ok(
        json!({"document":*data,"tasks":tasks,"migrated":migrated,"changed":lessons.revision() != 0,"bells":slots,"bells_config":bells,"short_ends":short_ends}),
    )
}

fn bounded_array(env: &JNIEnv<'_>, array: JByteArray<'_>) -> Result<Vec<u8>, &'static str> {
    let size = env
        .get_array_length(&array)
        .map_err(|_| "Ошибка чтения данных")?;
    if size as usize > MAX_BYTES {
        return Err("Файл или запрос превышает 32 МиБ");
    }
    env.convert_byte_array(array)
        .map_err(|_| "Ошибка чтения данных")
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_sqeezy53_schoolday_Core_execute(
    env: JNIEnv,
    _this: JObject,
    document: JByteArray,
    command: JByteArray,
) -> jbyteArray {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let bytes = bounded_array(&env, document)?;
        let command = bounded_array(&env, command)?;
        execute(&bytes, &command)
    }));
    let reply = match result {
        Ok(Ok(data)) => data,
        Ok(Err(error)) => json!({"error":error}),
        Err(_) => json!({"error":"Ошибка обработки данных"}),
    };
    env.byte_array_from_slice(reply.to_string().as_bytes())
        .map_or(std::ptr::null_mut(), |v| v.into_raw())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn mobile_crud_survives_reopen() {
        let lesson = json!({"title":"Физика","date":"2027-01-10","time":"08:00:00","end":"08:40:00","homework":"Тест"});
        let get = |doc: &[u8], cmd: Value| execute(doc, cmd.to_string().as_bytes()).unwrap();
        let first = get(b"[]", json!({"op":"save_lesson","lesson":lesson}));
        let bytes = first["document"].to_string();
        let id = &first["tasks"][0]["id"];
        let second = get(
            bytes.as_bytes(),
            json!({"op":"complete","id":id,"linked":true,"done":true}),
        );
        let open = get(
            second["document"].to_string().as_bytes(),
            json!({"op":"open"}),
        );
        assert_eq!(open["tasks"][0]["completed"], true);
        assert_eq!(open["tasks"][0]["id"], *id);
        assert!(execute(bytes.as_bytes(), br#"{"op":"unknown"}"#).is_err());
    }

    #[test]
    fn mobile_lesson_suggestion_matches_configured_bells() {
        let config = json!({"lesson_minutes":45,"first_start":"08:30:00","breaks":[10,20]});
        let lesson =
            json!({"title":"Физика","date":"2027-01-10","time":"09:25:00","end":"10:10:00"});
        let request = json!({"op":"suggest_lesson_time","config":config,"lessons":[lesson]});
        let result = execute(b"[]", request.to_string().as_bytes()).unwrap();
        assert_eq!(
            result,
            json!({"index":2,"time":"10:30:00","end":"11:15:00"})
        );
    }

    #[test]
    fn mobile_lesson_suggestion_uses_gap_or_custom_interval_when_needed() {
        let config = json!({"lesson_minutes":40,"first_start":"08:00:00","breaks":[10]});
        let first =
            json!({"title":"Физика","date":"2027-01-10","time":"08:00:00","end":"08:40:00"});
        let second =
            json!({"title":"Химия","date":"2027-01-10","time":"08:50:00","end":"09:30:00"});
        let request =
            json!({"op":"suggest_lesson_time","config":config,"lessons":[second.clone()]});
        let gap = execute(b"[]", request.to_string().as_bytes()).unwrap();
        assert_eq!(gap, json!({"index":0,"time":"08:00:00","end":"08:40:00"}));
        let request = json!({"op":"suggest_lesson_time","config":config,"lessons":[first,second]});
        let custom = execute(b"[]", request.to_string().as_bytes()).unwrap();
        assert_eq!(
            custom,
            json!({"index":null,"time":"09:40:00","end":"10:20:00"})
        );
    }

    #[test]
    fn editing_lesson_homework_preserves_identity_and_only_resets_changed_completion() {
        let lesson =
            json!({"title":"Физика","date":"2027-01-10","time":"08:00:00","end":"08:40:00"});
        let get = |doc: &Value, cmd: Value| {
            execute(doc.to_string().as_bytes(), cmd.to_string().as_bytes()).unwrap()
        };
        let original = get(
            &json!([]),
            json!({"op":"save_lesson","lesson":lesson,"homework":"Тест"}),
        );
        let saved_lesson = &original["document"]["lessons"][0];
        let id = &saved_lesson["id"];
        let homework_id = &saved_lesson["homework_id"];
        let completed = get(
            &original["document"],
            json!({"op":"complete","id":id,"linked":true,"done":true}),
        );
        let without_edit = get(
            &completed["document"],
            json!({"op":"save_lesson","id":id,"lesson":lesson}),
        );
        assert_eq!(without_edit["tasks"][0]["body"], "Тест");
        assert_eq!(without_edit["tasks"][0]["completed"], true);
        let changed = get(
            &without_edit["document"],
            json!({"op":"save_lesson","id":id,"lesson":lesson,"homework":"  Параграф 2  "}),
        );
        assert_eq!(changed["tasks"][0]["body"], "Параграф 2");
        assert_eq!(changed["tasks"][0]["completed"], false);
        assert_eq!(
            changed["document"]["lessons"][0]["homework_id"],
            *homework_id
        );
        let cleared = get(
            &changed["document"],
            json!({"op":"save_lesson","id":id,"lesson":lesson,"homework":"  "}),
        );
        assert_eq!(cleared["tasks"], json!([]));
        assert!(cleared["document"]["lessons"][0]["homework_id"].is_null());
    }
}
