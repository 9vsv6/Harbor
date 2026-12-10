//! Mirrors PC's `src-tauri/src/torrent_engine/trackers.rs`.

use std::collections::HashSet;

pub const FALLBACK: &[&str] = &[
    "udp://tracker.opentrackr.org:1337/announce",
    "http://tracker.opentrackr.org:1337/announce",
    "udp://open.stealth.si:80/announce",
    "udp://tracker.torrent.eu.org:451/announce",
    "udp://open.demonii.com:1337/announce",
    "udp://explodie.org:6969/announce",
    "udp://tracker.dler.org:6969/announce",
    "udp://exodus.desync.com:6969/announce",
    "udp://tracker-udp.gbitt.info:80/announce",
    "https://tracker.gcrenwp.top:443/announce",
    "https://tr.zukizuki.org:443/announce",
    "https://tracker.qu.ax:6969/announce",
];

pub fn fallback_trackers() -> Vec<String> {
    FALLBACK.iter().map(|tracker| tracker.to_string()).collect()
}

/// Session-wide fallback set for the Android engine (mirrors PC's `p2p_android.rs`).
pub fn fallback_url_set() -> HashSet<url::Url> {
    FALLBACK
        .iter()
        .filter_map(|tracker| url::Url::parse(tracker).ok())
        .collect()
}

pub fn with_fallback(trackers: Vec<String>) -> Vec<String> {
    let mut seen = HashSet::new();
    let mut cleaned = Vec::new();
    for tracker in trackers {
        let tracker = tracker.trim();
        if !tracker.is_empty() && seen.insert(tracker.to_string()) {
            cleaned.push(tracker.to_string());
        }
    }
    if cleaned.is_empty() {
        fallback_trackers()
    } else {
        cleaned
    }
}

pub fn embed_into_magnet(magnet: &str, extra: &[String]) -> String {
    if !magnet.starts_with("magnet:") {
        return magnet.to_string();
    }
    let existing: HashSet<String> = url::Url::parse(magnet)
        .map(|u| {
            u.query_pairs()
                .filter(|(k, _)| k == "tr")
                .map(|(_, v)| v.into_owned())
                .collect()
        })
        .unwrap_or_default();
    let mut seen = existing;
    let mut out = magnet.to_string();
    let sep = if out.contains('?') { '&' } else { '?' };
    let mut first = true;
    for t in extra {
        let t = t.trim();
        if t.is_empty() || !seen.insert(t.to_string()) {
            continue;
        }
        out.push(if first { sep } else { '&' });
        first = false;
        out.push_str("tr=");
        out.push_str(&pct_encode(t));
    }
    out
}

fn pct_encode(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for &b in s.as_bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'.' | b'_' | b'~' => {
                out.push(b as char)
            }
            _ => out.push_str(&format!("%{b:02X}")),
        }
    }
    out
}
