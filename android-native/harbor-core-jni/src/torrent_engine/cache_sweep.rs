//! Mirrors PC's `src-tauri/src/torrent_engine/cache_sweep.rs`.

use std::fs;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, SystemTime};

const KEEP: &[&str] = &["dht.json", "engine.json", "session.json"];

#[derive(Debug, Default)]
pub struct SweepStats {
    pub scanned: u64,
    pub deleted: u64,
    pub reclaimed_bytes: u64,
    pub errors: u64,
    pub cancelled: bool,
    pub first_error: Option<String>,
}

pub fn run_with_cancel(
    dir: &Path,
    retention_hours: u64,
    max_gb: u64,
    cancelled: &AtomicBool,
    protected: &[String],
) -> SweepStats {
    let mut stats = SweepStats::default();
    let entries = match fs::read_dir(dir) {
        Ok(entries) => entries,
        Err(error) => {
            stats.errors = 1;
            stats.first_error = Some(format!("read_dir {}: {error}", dir.display()));
            return stats;
        }
    };
    let now = SystemTime::now();
    let max_age = Duration::from_secs(retention_hours.saturating_mul(3600));
    let mut kept: Vec<(PathBuf, SystemTime, u64)> = Vec::new();
    for entry in entries {
        if cancelled.load(Ordering::Acquire) {
            stats.cancelled = true;
            return stats;
        }
        let entry = match entry {
            Ok(entry) => entry,
            Err(error) => {
                stats.errors += 1;
                if stats.first_error.is_none() {
                    stats.first_error = Some(format!("read_dir entry {}: {error}", dir.display()));
                }
                continue;
            }
        };
        stats.scanned += 1;
        let path = entry.path();
        let keep_name = path
            .file_name()
            .and_then(|n| n.to_str())
            .map(|n| KEEP.contains(&n))
            .unwrap_or(false);
        if keep_name {
            continue;
        }
        // A torrent that is streaming right now owns this entry; deleting it
        // would pull the bytes out from under the player.
        let name = path.file_name().and_then(|n| n.to_str()).unwrap_or_default();
        if protected.iter().any(|entry| entry == name) {
            continue;
        }
        let modified = entry.metadata().and_then(|m| m.modified()).ok();
        let expired = if retention_hours == 0 {
            true
        } else {
            match modified {
                Some(m) => now
                    .duration_since(m)
                    .map(|age| age >= max_age)
                    .unwrap_or(true),
                None => true,
            }
        };
        if expired {
            let Some(size) = entry_size(&path, cancelled) else {
                stats.cancelled = true;
                return stats;
            };
            record_remove(&path, size, &mut stats);
            continue;
        }
        if max_gb > 0 {
            let Some(size) = entry_size(&path, cancelled) else {
                stats.cancelled = true;
                return stats;
            };
            kept.push((path, modified.unwrap_or(now), size));
        }
    }
    enforce_size_cap(kept, max_gb, cancelled, &mut stats);
    stats
}

/// The sweep for when the engine isn't running: no session is there to drop its own torrents, so the
/// ones whose files are gone also leave `session.json`. Otherwise the next start would look for them
/// again. The caller makes sure the engine can't start meanwhile.
pub fn run_stopped(dir: &Path, retention_hours: u64, max_gb: u64) -> SweepStats {
    let mut stats = run_with_cancel(dir, retention_hours, max_gb, &AtomicBool::new(false), &[]);
    if let Err(error) = forget_swept_torrents(dir) {
        stats.errors += 1;
        stats.first_error.get_or_insert(error);
    }
    stats
}

fn forget_swept_torrents(dir: &Path) -> Result<(), String> {
    let path = dir.join("session.json");
    let raw = match fs::read(&path) {
        Ok(raw) => raw,
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => return Ok(()),
        Err(error) => return Err(error.to_string()),
    };
    let mut value = serde_json::from_slice::<serde_json::Value>(&raw).map_err(|e| e.to_string())?;
    let Some(torrents) = value.get_mut("torrents").and_then(|v| v.as_object_mut()) else {
        return Ok(());
    };
    let mut gone = Vec::new();
    torrents.retain(|_, torrent| {
        let Some(hash) = torrent.get("info_hash").and_then(|v| v.as_str()) else {
            return true;
        };
        // A torrent of several files has a folder of its own; a single file lies in `dir` itself.
        let folder = torrent.get("output_folder").and_then(|v| v.as_str());
        let kept = dir.join(format!("{hash}.torrent")).exists()
            && folder.map_or(true, |folder| Path::new(folder).exists());
        if !kept {
            gone.push(hash.to_string());
        }
        kept
    });
    if gone.is_empty() {
        return Ok(());
    }
    let bytes = serde_json::to_vec(&value).map_err(|e| e.to_string())?;
    let tmp = path.with_extension("json.harbor-sweep.tmp");
    fs::write(&tmp, bytes).map_err(|e| e.to_string())?;
    if let Err(error) = fs::rename(&tmp, &path) {
        let _ = fs::remove_file(&tmp);
        return Err(error.to_string());
    }
    for hash in gone {
        let _ = fs::remove_file(dir.join(format!("{hash}.torrent")));
        let _ = fs::remove_file(dir.join(format!("{hash}.bitv")));
    }
    Ok(())
}

fn enforce_size_cap(
    mut kept: Vec<(PathBuf, SystemTime, u64)>,
    max_gb: u64,
    cancelled: &AtomicBool,
    stats: &mut SweepStats,
) {
    if max_gb == 0 {
        return;
    }
    let cap = max_gb.saturating_mul(1024 * 1024 * 1024);
    let mut total: u64 = kept.iter().map(|(_, _, s)| *s).sum();
    if total <= cap {
        return;
    }
    kept.sort_by_key(|(_, m, _)| *m);
    for (path, _, size) in kept {
        if cancelled.load(Ordering::Acquire) {
            stats.cancelled = true;
            return;
        }
        if total <= cap {
            break;
        }
        if record_remove(&path, size, stats) {
            total = total.saturating_sub(size);
        }
    }
}

fn entry_size(path: &Path, cancelled: &AtomicBool) -> Option<u64> {
    if cancelled.load(Ordering::Acquire) {
        return None;
    }
    if path.is_dir() {
        match fs::read_dir(path) {
            Ok(entries) => {
                let mut total = 0_u64;
                for entry in entries.flatten() {
                    total = total.saturating_add(entry_size(&entry.path(), cancelled)?);
                }
                Some(total)
            }
            Err(_) => Some(0),
        }
    } else {
        Some(fs::metadata(path).map(|m| m.len()).unwrap_or(0))
    }
}

fn record_remove(path: &Path, size: u64, stats: &mut SweepStats) -> bool {
    let result = if path.is_dir() {
        fs::remove_dir_all(path)
    } else {
        fs::remove_file(path)
    };
    match result {
        Ok(()) => {
            stats.deleted += 1;
            stats.reclaimed_bytes = stats.reclaimed_bytes.saturating_add(size);
            true
        }
        Err(error) => {
            stats.errors += 1;
            if stats.first_error.is_none() {
                stats.first_error = Some(format!("remove {}: {error}", path.display()));
            }
            false
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const OLD: &str = "1111111111111111111111111111111111111111";
    const NEW: &str = "2222222222222222222222222222222222222222";

    fn write(path: &Path, bytes: usize, hours_old: u64) {
        fs::write(path, vec![1_u8; bytes]).unwrap();
        let file = fs::File::options().write(true).open(path).unwrap();
        file.set_modified(SystemTime::now() - Duration::from_secs(hours_old * 3600))
            .unwrap();
    }

    /// An old and a new single-file torrent, as the engine leaves them.
    fn cache(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!("harbor-sweep-{}-{name}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        for (hash, file, hours) in [(OLD, "old.mkv", 20), (NEW, "new.mkv", 1)] {
            write(&dir.join(file), 4096, hours);
            write(&dir.join(format!("{hash}.torrent")), 10, hours);
            write(&dir.join(format!("{hash}.bitv")), 10, hours);
        }
        write(&dir.join("dht.json"), 10, 500);
        let entry = |hash: &str| serde_json::json!({ "info_hash": hash, "output_folder": dir });
        let session = serde_json::json!({ "torrents": { "0": entry(OLD), "1": entry(NEW) } });
        fs::write(dir.join("session.json"), session.to_string()).unwrap();
        dir
    }

    fn known(dir: &Path) -> Vec<String> {
        let value: serde_json::Value =
            serde_json::from_slice(&fs::read(dir.join("session.json")).unwrap()).unwrap();
        let torrents = value["torrents"].as_object().unwrap();
        torrents
            .values()
            .map(|t| t["info_hash"].as_str().unwrap().to_string())
            .collect()
    }

    #[test]
    fn a_stopped_engine_forgets_what_expired() {
        let dir = cache("expired");
        run_stopped(&dir, 12, 20);
        assert!(!dir.join("old.mkv").exists());
        assert!(!dir.join(format!("{OLD}.bitv")).exists());
        assert!(dir.join("new.mkv").exists());
        assert!(dir.join("dht.json").exists());
        assert_eq!(known(&dir), vec![NEW.to_string()]);
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn a_stopped_engine_keeps_what_the_settings_keep() {
        let dir = cache("forever");
        let stats = run_stopped(&dir, 876_000, 0);
        assert_eq!((stats.deleted, stats.errors), (0, 0));
        assert_eq!(known(&dir).len(), 2);
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn a_torrent_whose_folder_is_gone_is_forgotten() {
        let dir = cache("folder");
        let entry = serde_json::json!({ "info_hash": NEW, "output_folder": dir.join("Show") });
        let session = serde_json::json!({ "torrents": { "0": entry } });
        fs::write(dir.join("session.json"), session.to_string()).unwrap();
        run_stopped(&dir, 12, 20);
        assert!(known(&dir).is_empty());
        assert!(!dir.join(format!("{NEW}.torrent")).exists());
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn nothing_is_kept_when_keeping_is_off() {
        let dir = cache("off");
        run_stopped(&dir, 0, 20);
        assert!(!dir.join("new.mkv").exists());
        assert!(known(&dir).is_empty());
        fs::remove_dir_all(dir).unwrap();
    }
}
