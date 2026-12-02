//! Compare two schedules against an agreed checkpoint. The caller must authenticate both
//! peers and durably agree on that checkpoint. Device IDs and checkpoint IDs are not credentials.

use super::{
    DayOptions, FORMAT_VERSION, Key, Lesson, MAX_BYTES, PendingHomework, RecordId, SchoolData,
};
use serde::{Deserialize, Serialize};
use std::borrow::Cow;
use std::collections::{BTreeMap, BTreeSet};
use std::fmt;

const PROTOCOL: u32 = 1;
const MAX_PACKET: usize = MAX_BYTES + 512;
const MAX_CHECKPOINT: usize = 2 * MAX_BYTES;

#[derive(Debug, PartialEq, Eq)]
pub enum Error {
    InvalidPacket,
    UnsupportedProtocol,
    UnsupportedDataFormat,
    WrongDevices,
    DifferentCheckpoint,
    InvalidSchedule(String),
    MissingDecisions,
    InvalidDecisions,
    ScheduleChanged,
}

impl fmt::Display for Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(match self {
            Self::InvalidPacket => "Неполный или повреждённый пакет синхронизации",
            Self::UnsupportedProtocol => "Несовместимая версия протокола синхронизации",
            Self::UnsupportedDataFormat => "Несовместимый формат расписания",
            Self::WrongDevices => "Этот обмен предназначен для другой пары устройств",
            Self::DifferentCheckpoint => "Устройства опираются на разные подтверждённые версии",
            Self::InvalidSchedule(error) => {
                return write!(f, "Не удалось объединить расписание: {error}");
            }
            Self::MissingDecisions => "Выберите версию каждой конфликтующей записи",
            Self::InvalidDecisions => "Выбор относится к другой версии списка конфликтов",
            Self::ScheduleChanged => "Расписание изменилось. Сравните версии заново",
        })
    }
}

impl std::error::Error for Error {}

#[derive(Clone, PartialEq, Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub struct Snapshot {
    protocol: u32,
    device: RecordId,
    checkpoint: Option<RecordId>,
    document: SchoolData,
}

impl Snapshot {
    /// Project only syncable data. Local bell settings remain in the device's document.
    pub fn new(
        device: RecordId,
        checkpoint: Option<RecordId>,
        schedule: &SchoolData,
    ) -> Result<Self, Error> {
        let mut document = schedule.clone();
        document.bells = None;
        Self {
            protocol: PROTOCOL,
            device,
            checkpoint,
            document,
        }
        .validate()
    }

    pub fn decode(bytes: &[u8]) -> Result<Self, Error> {
        if bytes.len() > MAX_PACKET {
            return Err(Error::InvalidPacket);
        }
        serde_json::from_slice::<Self>(bytes)
            .map_err(|_| Error::InvalidPacket)?
            .validate()
    }

    pub fn encode(&self) -> Result<Vec<u8>, Error> {
        encode(self, MAX_PACKET)
    }

    pub(crate) fn device(&self) -> RecordId {
        self.device
    }

    pub fn checkpoint(&self) -> Option<RecordId> {
        self.checkpoint
    }

    fn validate(mut self) -> Result<Self, Error> {
        if self.protocol != PROTOCOL {
            return Err(Error::UnsupportedProtocol);
        }
        if self.device.is_nil() || self.checkpoint.is_some_and(|id| id.is_nil()) {
            return Err(Error::InvalidPacket);
        }
        self.document = validate_document(self.document)?;
        Ok(self)
    }
}

#[derive(Clone, Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub struct Checkpoint {
    protocol: u32,
    id: RecordId,
    devices: [RecordId; 2],
    document: SchoolData,
    deleted: BTreeSet<Key>,
}

impl Checkpoint {
    pub fn id(&self) -> RecordId {
        self.id
    }

    pub(crate) fn devices(&self) -> [RecordId; 2] {
        self.devices
    }

    pub(crate) fn matches_schedule(&self, schedule: &SchoolData) -> bool {
        self.document.lessons == schedule.lessons
            && self.document.pending_homework == schedule.pending_homework
            && self.document.days == schedule.days
            && self.document.planner == schedule.planner
    }

    pub(crate) fn schedule(&self, local: &SchoolData) -> SchoolData {
        let mut document = self.document.clone();
        document.bells.clone_from(&local.bells);
        document
    }

    pub fn encode(&self) -> Result<Vec<u8>, Error> {
        encode(self, MAX_CHECKPOINT)
    }

    pub fn decode(bytes: &[u8]) -> Result<Self, Error> {
        if bytes.len() > MAX_CHECKPOINT {
            return Err(Error::InvalidPacket);
        }
        let mut state: Self = serde_json::from_slice(bytes).map_err(|_| Error::InvalidPacket)?;
        if state.protocol != PROTOCOL {
            return Err(Error::UnsupportedProtocol);
        }
        if state.id.is_nil() || state.devices[0].is_nil() || state.devices[0] >= state.devices[1] {
            return Err(Error::InvalidPacket);
        }
        state.document = validate_document(state.document)?;
        let live = persistent_ids(&state.document);
        if state.deleted.iter().any(|key| {
            let id = match key {
                Key::Lesson(id) | Key::Task(id) | Key::Plan(id) => id,
                _ => return true,
            };
            id.is_nil() || live.contains(key)
        }) {
            return Err(Error::InvalidPacket);
        }
        Ok(state)
    }
}

fn encode(value: &impl Serialize, limit: usize) -> Result<Vec<u8>, Error> {
    let bytes = serde_json::to_vec(value).map_err(|_| Error::InvalidPacket)?;
    if bytes.len() > limit {
        return Err(Error::InvalidPacket);
    }
    Ok(bytes)
}

fn validate_document(document: SchoolData) -> Result<SchoolData, Error> {
    if document.format_version != FORMAT_VERSION || document.bells.is_some() {
        return Err(Error::UnsupportedDataFormat);
    }
    let bytes = encode(&document, MAX_BYTES)?;
    let (mut document, _) = SchoolData::decode(&bytes).map_err(Error::InvalidSchedule)?;
    document.pending_homework.sort_by_key(|task| task.id);
    Ok(document)
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub enum Side {
    Local,
    Incoming,
}

#[derive(PartialEq)]
enum Record<'a> {
    Lesson(Cow<'a, Lesson>),
    Task(Homework<'a>),
    Day(&'a DayOptions),
    Plan(&'a super::planner::Entry),
}

#[derive(Clone, Copy)]
enum Homework<'a> {
    Pending(&'a PendingHomework),
    Linked(&'a Lesson),
}

impl PartialEq for Homework<'_> {
    fn eq(&self, other: &Self) -> bool {
        match (self, other) {
            (Self::Pending(a), Self::Pending(b)) => a == b,
            (Self::Linked(a), Self::Linked(b)) => {
                a.id == b.id
                    && a.homework == b.homework
                    && a.homework_completed == b.homework_completed
            }
            _ => false,
        }
    }
}

impl Homework<'_> {
    fn same_assignment(pending: &PendingHomework, linked: &Lesson) -> bool {
        pending.title == linked.title
            && pending.date.is_none_or(|date| date == linked.date)
            && pending.body == linked.homework
            && pending.completed == linked.homework_completed
    }

    fn placement(self) -> Option<RecordId> {
        match self {
            Self::Pending(_) => None,
            Self::Linked(lesson) => Some(lesson.id),
        }
    }

    fn pending(self, id: RecordId) -> PendingHomework {
        match self {
            Self::Pending(task) => task.clone(),
            Self::Linked(lesson) => PendingHomework {
                id,
                title: lesson.title.clone(),
                date: Some(lesson.date),
                body: lesson.homework.clone(),
                completed: lesson.homework_completed,
            },
        }
    }
}

fn homework(data: &SchoolData) -> impl Iterator<Item = (RecordId, Homework<'_>)> {
    data.pending_homework
        .iter()
        .map(|task| (task.id, Homework::Pending(task)))
        .chain(
            data.lessons
                .iter()
                .filter_map(|lesson| Some((lesson.homework_id?, Homework::Linked(lesson)))),
        )
}

fn records<'a>(data: &'a SchoolData, moved: &BTreeSet<RecordId>) -> BTreeMap<Key, Record<'a>> {
    data.lessons
        .iter()
        .map(|lesson| {
            let record = if lesson.homework_id.is_some_and(|id| moved.contains(&id)) {
                let mut stripped = lesson.clone();
                stripped.homework_id = None;
                stripped.homework.clear();
                stripped.homework_completed = false;
                Cow::Owned(stripped)
            } else {
                Cow::Borrowed(lesson)
            };
            (Key::Lesson(lesson.id), Record::Lesson(record))
        })
        .chain(
            homework(data)
                .filter(|(id, task)| task.placement().is_none() || moved.contains(id))
                .map(|(id, task)| (Key::Task(id), Record::Task(task))),
        )
        .chain(
            data.days
                .iter()
                .map(|(date, options)| (Key::Day(*date), Record::Day(options))),
        )
        .chain(
            data.planner
                .iter()
                .map(|(id, entry)| (Key::Plan(*id), Record::Plan(entry))),
        )
        .collect()
}

fn persistent_ids(data: &SchoolData) -> BTreeSet<Key> {
    data.lessons
        .iter()
        .flat_map(|lesson| {
            [
                Some(Key::Lesson(lesson.id)),
                lesson.homework_id.map(Key::Task),
            ]
            .into_iter()
            .flatten()
        })
        .chain(data.pending_homework.iter().map(|task| Key::Task(task.id)))
        .chain(data.planner.keys().copied().map(Key::Plan))
        .collect()
}

#[derive(Clone, Copy, Default, Serialize)]
pub struct Delta {
    pub added: usize,
    pub changed: usize,
    pub deleted: usize,
}

impl Delta {
    fn compare(&mut self, from: Option<&Record<'_>>, to: Option<&Record<'_>>) {
        match (from, to) {
            (None, Some(_)) => self.added += 1,
            (Some(_), None) => self.deleted += 1,
            (Some(from), Some(to)) if from != to => self.changed += 1,
            _ => {}
        }
    }
}

pub struct Review {
    pub incoming: Delta,
    pub outgoing: Delta,
    pub matching: usize,
    pub conflicts: usize,
}

struct Entry<'a> {
    local: Option<Record<'a>>,
    incoming: Option<Record<'a>>,
    proposed: Option<Side>,
}

impl<'a> Entry<'a> {
    fn for_side(&self, side: Side) -> Option<&Record<'a>> {
        match side {
            Side::Local => self.local.as_ref(),
            Side::Incoming => self.incoming.as_ref(),
        }
    }
}

pub struct MergePlan<'a> {
    devices: [RecordId; 2],
    base: Option<&'a Checkpoint>,
    local: &'a Snapshot,
    incoming: &'a Snapshot,
    entries: BTreeMap<Key, Entry<'a>>,
    review: Review,
}

impl<'a> MergePlan<'a> {
    pub fn compare(
        base: Option<&'a Checkpoint>,
        local: &'a Snapshot,
        incoming: &'a Snapshot,
    ) -> Result<Self, Error> {
        let mut devices = [local.device, incoming.device];
        devices.sort_unstable();
        if devices[0] == devices[1] || base.is_some_and(|state| state.devices != devices) {
            return Err(Error::WrongDevices);
        }
        let expected = base.map(Checkpoint::id);
        if local.checkpoint != expected || incoming.checkpoint != expected {
            return Err(Error::DifferentCheckpoint);
        }
        let mut placements = BTreeMap::new();
        let mut moved = BTreeSet::new();
        for document in [&local.document, &incoming.document]
            .into_iter()
            .chain(base.map(|state| &state.document))
        {
            for (id, task) in homework(document) {
                let placement = task.placement();
                if placements
                    .insert(id, placement)
                    .is_some_and(|old| old != placement)
                {
                    moved.insert(id);
                }
            }
        }
        let mut left = records(&local.document, &moved);
        let mut right = records(&incoming.document, &moved);
        let previous = base
            .map(|state| records(&state.document, &moved))
            .unwrap_or_default();
        let keys: BTreeSet<_> = left
            .keys()
            .chain(right.keys())
            .chain(previous.keys())
            .cloned()
            .collect();
        let mut review = Review {
            incoming: Delta::default(),
            outgoing: Delta::default(),
            matching: 0,
            conflicts: 0,
        };
        let mut entries = BTreeMap::new();
        let local_snapshot = local;
        let incoming_snapshot = incoming;
        for key in keys {
            let local_record = left.remove(&key);
            let incoming_record = right.remove(&key);
            let local = local_record.as_ref();
            let incoming = incoming_record.as_ref();
            let previous = previous.get(&key);
            let restores_deleted_record = base.is_some_and(|state| {
                state.deleted.contains(&key) ||
                    [local, incoming].into_iter().any(|record| {
                        matches!(record, Some(Record::Lesson(lesson))
                            if lesson.homework_id.is_some_and(|id| state.deleted.contains(&Key::Task(id))))
                    })
            });
            let restores_cancelled_occurrence = match key {
                Key::Lesson(id) if previous.is_none() => {
                    (local.is_some() && incoming_snapshot.document.suppressed(id))
                        || (incoming.is_some() && local_snapshot.document.suppressed(id))
                }
                _ => false,
            };
            let proposed = if restores_deleted_record || restores_cancelled_occurrence {
                None
            } else if local == incoming {
                review.matching += usize::from(local.is_some());
                Some(Side::Local)
            } else if local == previous {
                review.incoming.compare(local, incoming);
                Some(Side::Incoming)
            } else if incoming == previous {
                review.outgoing.compare(incoming, local);
                Some(Side::Local)
            } else if let (Some(Record::Task(a)), Some(Record::Task(b))) = (local, incoming)
                && previous.is_none()
            {
                match (a, b) {
                    (Homework::Pending(pending), Homework::Linked(linked))
                        if Homework::same_assignment(pending, linked) =>
                    {
                        review.incoming.compare(local, incoming);
                        Some(Side::Incoming)
                    }
                    (Homework::Linked(linked), Homework::Pending(pending))
                        if Homework::same_assignment(pending, linked) =>
                    {
                        review.outgoing.compare(incoming, local);
                        Some(Side::Local)
                    }
                    _ => None,
                }
            } else {
                None
            };
            review.conflicts += usize::from(proposed.is_none());
            entries.insert(
                key,
                Entry {
                    local: local_record,
                    incoming: incoming_record,
                    proposed,
                },
            );
        }
        Ok(Self {
            devices,
            base,
            local,
            incoming,
            entries,
            review,
        })
    }

    pub fn review(&self) -> &Review {
        &self.review
    }

    pub fn conflicts(&self) -> impl Iterator<Item = &Key> {
        self.entries
            .iter()
            .filter_map(|(key, entry)| entry.proposed.is_none().then_some(key))
    }

    /// An absent value means that side removed the record.
    pub fn conflict_version(
        &self,
        key: &Key,
        side: Side,
    ) -> Result<Option<serde_json::Value>, Error> {
        let entry = self
            .entries
            .get(key)
            .filter(|entry| entry.proposed.is_none())
            .ok_or(Error::InvalidDecisions)?;
        match entry.for_side(side) {
            Some(Record::Lesson(record)) => serde_json::to_value(record),
            Some(Record::Task(Homework::Pending(task))) => serde_json::to_value(task),
            Some(Record::Task(Homework::Linked(lesson))) => serde_json::to_value(lesson),
            Some(Record::Day(record)) => serde_json::to_value(record),
            Some(Record::Plan(record)) => serde_json::to_value(record),
            None => return Ok(None),
        }
        .map(Some)
        .map_err(|_| Error::InvalidPacket)
    }

    pub fn resolve(&self, choices: &BTreeMap<Key, Side>) -> Result<Prepared<'a>, Error> {
        self.resolve_proposal(choices, RecordId::new_v4())
    }

    pub(crate) fn resolve_proposal(
        &self,
        choices: &BTreeMap<Key, Side>,
        proposal: RecordId,
    ) -> Result<Prepared<'a>, Error> {
        if proposal.is_nil() {
            return Err(Error::InvalidDecisions);
        }
        if choices.keys().any(|key| {
            self.entries
                .get(key)
                .is_none_or(|entry| entry.proposed.is_some())
        }) {
            return Err(Error::InvalidDecisions);
        }
        let mut document = SchoolData::default();
        let mut assignments = Vec::new();
        for (key, entry) in &self.entries {
            let choice = entry
                .proposed
                .or_else(|| choices.get(key).copied())
                .ok_or(Error::MissingDecisions)?;
            match entry.for_side(choice) {
                Some(Record::Lesson(lesson)) => document.lessons.push(lesson.as_ref().clone()),
                Some(Record::Task(task)) => {
                    if let Key::Task(id) = key {
                        assignments.push((*id, *task));
                    }
                }
                Some(Record::Plan(record)) => {
                    if let Key::Plan(id) = key {
                        document.planner.insert(*id, (*record).clone());
                    }
                }
                Some(Record::Day(options)) => {
                    if let Key::Day(day) = key {
                        document.days.insert(*day, **options);
                    }
                }
                None => {}
            }
        }
        let restored: Vec<_> = document
            .lessons
            .iter()
            .filter_map(|lesson| {
                (document.suppressed(lesson.id) && choices.contains_key(&Key::Lesson(lesson.id)))
                    .then_some(lesson.id)
            })
            .collect();
        for id in restored {
            document.suppress_occurrence(id, false);
        }
        let lesson_indices: BTreeMap<_, _> = document
            .lessons
            .iter()
            .enumerate()
            .map(|(index, lesson)| (lesson.id, index))
            .collect();
        for (id, assignment) in assignments {
            let task = assignment.pending(id);
            if let Some(index) = assignment
                .placement()
                .and_then(|id| lesson_indices.get(&id))
                && document.lessons[*index].homework_id.is_none()
            {
                let lesson = &mut document.lessons[*index];
                lesson.homework_id = Some(id);
                lesson.homework = task.body;
                lesson.homework_completed = task.completed;
            } else {
                document.pending_homework.push(task);
            }
        }
        let document = validate_document(document)?;
        let mut deleted = self
            .base
            .map(|state| state.deleted.clone())
            .unwrap_or_default();
        for branch in [self.local, self.incoming] {
            deleted.extend(persistent_ids(&branch.document));
        }
        if let Some(state) = self.base {
            deleted.extend(persistent_ids(&state.document));
        }
        let live = persistent_ids(&document);
        deleted.retain(|key| !live.contains(key));
        let id = match self.base {
            Some(state) if state.document == document && state.deleted == deleted => state.id,
            _ => proposal,
        };
        let checkpoint = Checkpoint {
            protocol: PROTOCOL,
            id,
            devices: self.devices,
            document,
            deleted,
        };
        checkpoint.encode()?;
        Ok(Prepared {
            checkpoint,
            local: self.local,
            incoming: self.incoming,
        })
    }
}

pub struct Prepared<'a> {
    checkpoint: Checkpoint,
    local: &'a Snapshot,
    incoming: &'a Snapshot,
}

impl Prepared<'_> {
    pub fn checkpoint(&self) -> &Checkpoint {
        &self.checkpoint
    }

    /// Call against a fresh snapshot before committing. The caller saves the returned
    /// schedule and the checkpoint together, or records an interrupted commit for recovery.
    /// Replaying an already installed exchange produces no write.
    pub fn schedule_for(
        &self,
        current: &Snapshot,
        current_schedule: &SchoolData,
    ) -> Result<Option<SchoolData>, Error> {
        let reviewed = if current.device == self.local.device {
            self.local
        } else if current.device == self.incoming.device {
            self.incoming
        } else {
            return Err(Error::WrongDevices);
        };
        let fresh = Snapshot::new(current.device, current.checkpoint, current_schedule)?;
        if current != &fresh {
            return Err(Error::ScheduleChanged);
        }
        if current.checkpoint == Some(self.checkpoint.id)
            && current.document == self.checkpoint.document
        {
            return Ok(None);
        }
        if current != reviewed {
            return Err(Error::ScheduleChanged);
        }
        Ok(Some(self.checkpoint.schedule(current_schedule)))
    }
}
