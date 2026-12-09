use crate::lessons::RecordId;
use ring::digest::{Context, SHA256};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;
use std::fs::{self, File, OpenOptions};
use std::io::{self, Read, Write};
use std::path::{Path, PathBuf};

pub const FILE_LIMIT: u64 = 25 * 1024 * 1024;
const INDEX_LIMIT: u64 = 512 * 1024;
const MAX_RECORDS: usize = 1024;

#[derive(Clone, Debug, Eq, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Attachment {
    pub id: RecordId,
    pub owner: RecordId,
    pub name: String,
    pub size: u64,
    pub digest: [u8; 32],
}

impl Attachment {
    pub fn extension(&self) -> &str {
        Path::new(&self.name)
            .extension()
            .and_then(|part| part.to_str())
            .filter(|ext| ext.len() <= 10 && ext.bytes().all(|c| c.is_ascii_alphanumeric()))
            .unwrap_or("")
    }

    pub fn is_image(&self) -> bool {
        ["jpg", "jpeg", "png"]
            .iter()
            .any(|ext| self.extension().eq_ignore_ascii_case(ext))
    }

    fn validate(&self) -> io::Result<()> {
        if self.id.is_nil() || self.owner.is_nil() || self.size == 0 || self.size > FILE_LIMIT {
            return Err(invalid("Некорректное вложение"));
        }
        check_name(&self.name)
    }
}

fn invalid(message: &str) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, message)
}

fn private_dir(path: &Path) -> io::Result<()> {
    let mut builder = fs::DirBuilder::new();
    builder.recursive(true);
    #[cfg(unix)]
    {
        use std::os::unix::fs::DirBuilderExt;
        builder.mode(0o700);
    }
    builder.create(path)
}

fn check_name(name: &str) -> io::Result<()> {
    if name.trim().is_empty()
        || name.len() > 200
        || name
            .chars()
            .any(|c| c.is_control() || matches!(c, '/' | '\\'))
        || matches!(name, "." | "..")
    {
        return Err(invalid("Недопустимое имя файла"));
    }
    Ok(())
}

pub type Index = BTreeMap<RecordId, Option<Attachment>>;

pub struct Store(PathBuf);

impl Store {
    pub fn new(profile: &Path) -> Self {
        Self(profile.join("attachments"))
    }

    pub fn index(&self) -> io::Result<Index> {
        let file = match File::open(self.0.join("index.json")) {
            Ok(file) => file,
            Err(error) if error.kind() == io::ErrorKind::NotFound => return Ok(Index::new()),
            Err(error) => return Err(error),
        };
        let mut bytes = Vec::new();
        file.take(INDEX_LIMIT + 1).read_to_end(&mut bytes)?;
        if bytes.len() as u64 > INDEX_LIMIT {
            return Err(invalid("Список вложений слишком велик"));
        }
        let index = serde_json::from_slice(&bytes)?;
        validate_index(&index)?;
        Ok(index)
    }

    pub fn list(&self, owner: RecordId) -> io::Result<Vec<Attachment>> {
        let mut files: Vec<_> = self
            .index()?
            .into_values()
            .flatten()
            .filter(|file| file.owner == owner)
            .collect();
        files.sort_by_cached_key(|a| a.name.to_lowercase());
        Ok(files)
    }

    fn path(&self, file: &Attachment) -> PathBuf {
        let mut path = self.0.join("files").join(file.id.to_string());
        if !file.extension().is_empty() {
            path.set_extension(file.extension());
        }
        path
    }

    pub fn local_path(&self, file: &Attachment) -> Option<PathBuf> {
        let path = self.path(file);
        fs::metadata(&path)
            .is_ok_and(|metadata| metadata.is_file() && metadata.len() == file.size)
            .then_some(path)
    }

    pub fn add(&self, owner: RecordId, name: &str, input: impl Read) -> io::Result<Attachment> {
        check_name(name)?;
        if owner.is_nil() {
            return Err(invalid("Вложение должно относиться к уроку или заданию"));
        }
        let mut file = Attachment {
            id: RecordId::new_v4(),
            owner,
            name: name.to_owned(),
            size: 0,
            digest: [0; 32],
        };
        let path = self.path(&file);
        let temp = self.write_blob(input, &mut file)?;
        let result = self.change(|index| {
            if index.len() >= MAX_RECORDS {
                return Err(invalid("Слишком много вложений"));
            }
            fs::rename(&temp.path, &path)?;
            index.insert(file.id, Some(file.clone()));
            Ok(())
        });
        if result.is_err() {
            let _ = fs::remove_file(path);
        }
        result.map(|()| file)
    }

    pub fn remove(&self, id: RecordId) -> io::Result<()> {
        self.change(|index| {
            if let Some(slot) = index.get_mut(&id) {
                *slot = None;
            }
            Ok(())
        })
    }

    pub fn request(&self, id: RecordId) -> io::Result<()> {
        let _lock = self.lock()?;
        if !self.index()?.get(&id).is_some_and(Option::is_some) {
            return Err(invalid("Вложение уже удалено"));
        }
        let requests = self.0.join("requests");
        private_dir(&requests)?;
        OpenOptions::new()
            .create(true)
            .truncate(false)
            .write(true)
            .open(requests.join(id.to_string()))?;
        Ok(())
    }

    pub(crate) fn requests(&self) -> impl Iterator<Item = RecordId> {
        fs::read_dir(self.0.join("requests"))
            .into_iter()
            .flatten()
            .filter_map(|entry| entry.ok()?.file_name().to_str()?.parse().ok())
    }

    pub(crate) fn complete_request(&self, id: RecordId) {
        let _ = fs::remove_file(self.0.join("requests").join(id.to_string()));
    }

    pub fn merge(&self, remote: Index) -> io::Result<()> {
        validate_index(&remote)?;
        self.change(|index| {
            for (id, value) in remote {
                match (index.get(&id), value) {
                    (Some(None), _) => {}
                    (Some(Some(local)), Some(remote)) if *local != remote => {
                        return Err(invalid("Вложения с одинаковым идентификатором различаются"));
                    }
                    (_, value) => {
                        index.insert(id, value);
                    }
                }
            }
            Ok(())
        })
    }

    pub fn receive(&self, expected: &Attachment, input: impl Read) -> io::Result<()> {
        expected.validate()?;
        let mut actual = expected.clone();
        let temp = self.write_blob(input, &mut actual)?;
        if actual != *expected {
            return Err(invalid("Полученный файл повреждён"));
        }
        let _lock = self.lock()?;
        if self.index()?.get(&expected.id) != Some(&Some(expected.clone())) {
            return Err(invalid("Вложение уже удалено"));
        }
        fs::rename(&temp.path, self.path(expected))
    }

    fn write_blob(&self, mut input: impl Read, file: &mut Attachment) -> io::Result<Temporary> {
        let files = self.0.join("files");
        private_dir(&files)?;
        let temp = Temporary::new(&files);
        let mut out = temp.open()?;
        let mut hash = Context::new(&SHA256);
        let mut buffer = [0; 32 * 1024];
        let mut size = 0u64;
        loop {
            let n = input.read(&mut buffer)?;
            if n == 0 {
                break;
            }
            size += n as u64;
            if size > FILE_LIMIT {
                return Err(invalid("Размер файла превышает 25 МБ"));
            }
            out.write_all(&buffer[..n])?;
            hash.update(&buffer[..n]);
        }
        if size == 0 {
            return Err(invalid("Файл пуст"));
        }
        out.sync_all()?;
        file.size = size;
        file.digest.copy_from_slice(hash.finish().as_ref());
        Ok(temp)
    }

    fn lock(&self) -> io::Result<File> {
        private_dir(&self.0)?;
        let guard = OpenOptions::new()
            .create(true)
            .truncate(false)
            .write(true)
            .open(self.0.join("lock"))?;
        guard.lock()?;
        Ok(guard)
    }

    fn change(&self, edit: impl FnOnce(&mut Index) -> io::Result<()>) -> io::Result<()> {
        let _lock = self.lock()?;
        let mut index = self.index()?;
        let before = index.clone();
        edit(&mut index)?;
        if index == before {
            return Ok(());
        }
        validate_index(&index)?;
        let data = serde_json::to_vec(&index)?;
        if data.len() as u64 > INDEX_LIMIT {
            return Err(invalid("Список вложений слишком велик"));
        }
        let temp = Temporary::new(&self.0);
        let mut out = temp.open()?;
        out.write_all(&data)?;
        out.sync_all()?;
        drop(out);
        fs::rename(&temp.path, self.0.join("index.json"))?;
        for file in before.into_values().flatten() {
            if index.get(&file.id) == Some(&None) {
                let _ = fs::remove_file(self.path(&file));
                self.complete_request(file.id);
            }
        }
        Ok(())
    }
}

fn validate_index(index: &Index) -> io::Result<()> {
    if index.len() > MAX_RECORDS {
        return Err(invalid("Слишком много вложений"));
    }
    for (id, file) in index {
        if id.is_nil() {
            return Err(invalid("Некорректное вложение"));
        }
        if let Some(file) = file {
            if id != &file.id {
                return Err(invalid("Некорректное вложение"));
            }
            file.validate()?;
        }
    }
    Ok(())
}

struct Temporary {
    path: PathBuf,
}

impl Temporary {
    fn new(parent: &Path) -> Self {
        Self {
            path: parent.join(format!(".{}.tmp", RecordId::new_v4())),
        }
    }

    fn open(&self) -> io::Result<File> {
        let mut options = OpenOptions::new();
        options.create_new(true).write(true);
        #[cfg(unix)]
        {
            use std::os::unix::fs::OpenOptionsExt;
            options.mode(0o600);
        }
        options.open(&self.path)
    }
}

impl Drop for Temporary {
    fn drop(&mut self) {
        let _ = fs::remove_file(&self.path);
    }
}
