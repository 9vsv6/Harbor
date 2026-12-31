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
