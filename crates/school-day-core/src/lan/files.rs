use super::{Cancel, Error, Profile, Result, transport::Channel};
use crate::attachments::{FILE_LIMIT, Index, Store};
use crate::lessons::RecordId;
use serde::{Deserialize, Serialize};
use std::collections::BTreeSet;
use std::io::Read;
use std::path::Path;

const CATALOG: u8 = 30;
const FILE: u8 = 31;
const CATALOG_LIMIT: usize = 600 * 1024;

#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
struct Catalog {
    index: Index,
    available: BTreeSet<RecordId>,
    requests: BTreeSet<RecordId>,
}

impl Catalog {
    fn load(store: &Store) -> Result<Self> {
        let index = store.index()?;
        let available = index
            .values()
            .flatten()
            .filter(|file| store.local_path(file).is_some())
            .map(|file| file.id)
            .collect();
        let requests = store
            .requests()
            .filter(|id| index.get(id).is_some_and(Option::is_some))
            .collect();
        Ok(Self {
            index,
            available,
            requests,
        })
    }

    fn send(&self, link: &mut Channel) -> Result<()> {
        let bytes = serde_json::to_vec(self).map_err(|_| Error::InvalidMessage)?;
        link.send(CATALOG, &bytes, CATALOG_LIMIT)
    }
}

pub(super) fn announce(root: &Path, link: &mut Channel, server: bool) {
    if link.supports_files() {
        let store = Store::new(root);
        let _ = share_catalog(&store, link, server)
            .and_then(|(_, remote)| store.merge(remote.index).map_err(Error::from));
    }
}

fn share_catalog(store: &Store, link: &mut Channel, server: bool) -> Result<(Catalog, Catalog)> {
    let local = Catalog::load(store)?;
    if server {
        local.send(link)?;
    }
    let bytes = link.receive(CATALOG, CATALOG_LIMIT)?;
    let remote: Catalog = serde_json::from_slice(&bytes).map_err(|_| Error::InvalidMessage)?;
    if !server {
        local.send(link)?;
    }
    Ok((local, remote))
}

pub(super) fn exchange(root: &Path, link: &mut Channel, server: bool) -> Result<()> {
    let store = Store::new(root);
    let (local, remote) = share_catalog(&store, link, server)?;
    let upload = remote
        .requests
        .intersection(&local.available)
        .next()
        .copied();
    let download = local
        .requests
        .intersection(&remote.available)
        .next()
        .copied();
    store.merge(remote.index)?;
    let index = store.index()?;
    let send = |link: &mut Channel| -> Result<()> {
        let Some(file) = upload.and_then(|id| index.get(&id)?.as_ref()) else {
            return link.send(FILE, &[], FILE_LIMIT as usize);
        };
        let Some(path) = store.local_path(file) else {
            return link.send(FILE, &[], FILE_LIMIT as usize);
        };
        let mut bytes = Vec::new();
        std::fs::File::open(path)?
            .take(file.size + 1)
            .read_to_end(&mut bytes)?;
        if bytes.len() as u64 != file.size {
            bytes.clear();
        }
        link.send(FILE, &bytes, FILE_LIMIT as usize)
    };
    let receive = |link: &mut Channel| -> Result<()> {
        let bytes = link.receive(FILE, FILE_LIMIT as usize)?;
        if !bytes.is_empty()
            && let Some(file) = download.and_then(|id| index.get(&id)?.as_ref())
        {
            store.receive(file, bytes.as_slice())?;
            store.complete_request(file.id);
        }
        Ok(())
    };
    if server {
        send(link)?;
        receive(link)?;
    } else {
        receive(link)?;
        send(link)?;
    }
    Ok(())
}

impl Profile {
    pub fn sync_files(&self, cancel: Cancel) -> Result<()> {
        let _lease = self.session()?;
        let peer = self.peer()?.ok_or(Error::UntrustedDevice)?;
        let mut link = Channel::connect_files(&self.identity, &peer, cancel)?;
        exchange(&self.root, &mut link, false)
    }
}
