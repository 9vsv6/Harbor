//! External audio sync & probing for Android (`app.harbor.android.player.ExternalAudioNative`).
//!
//! Mirrors Harbor PC's `src-tauri/src/external_audio.rs` using `audio_align.rs` for the analysis,
//! cut probing, piece generation, and waveform verification, and a headless `libmpv.so` instance
//! (loaded via `dlopen`, as in `subsync.rs`) to probe files and decode audio to PCM without
//! bundling a separate FFmpeg binary.

use std::collections::HashMap;
use std::ffi::{c_char, c_double, c_int, c_void, CStr, CString};
use std::fs::File;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant};

use jni::objects::{JClass, JObject, JString, JValue};
use jni::sys::{jboolean, jdouble, jint, jstring};
use jni::JNIEnv;
use serde::{Deserialize, Serialize};
use serde_json::Value;

use crate::audio_align::{
    self, Alignment, FeatureExtractor, Features, Follows, PcmTap, Piece, RefClip, Segment,
    TapRecorder, Verdict, VerifyStats,
};

const NETWORK_CLIPS: usize = 16;
const NETWORK_CLIP_SEC: f64 = 30.0;
const WIDE_CLIP_SEC: f64 = 62.0;
const MAX_WIDENED: usize = 4;
const PROBE_SEC: f64 = 12.0;
const PINNED_SEC: f64 = 48.0;
const MAX_DIRECT_SEC: f64 = 96.0;
const MAX_PROBES: usize = 8;
const MAX_PROBED_CUTS: usize = 4;
const PROGRESS_STEP: f64 = 0.005;
const PROGRESS_INTERVAL: Duration = Duration::from_millis(100);

static CANCEL: AtomicBool = AtomicBool::new(false);

// ---- Headless libmpv loader (extended from subsync.rs) ----

#[repr(C)]
struct MpvEvent {
    event_id: c_int,
    error: c_int,
    reply_userdata: u64,
    data: *mut c_void,
}

const MPV_EVENT_SHUTDOWN: c_int = 1;
const MPV_EVENT_END_FILE: c_int = 7;
const MPV_EVENT_FILE_LOADED: c_int = 8;
const MPV_END_FILE_REASON_EOF: c_int = 0;

struct Mpv {
    create: unsafe extern "C" fn() -> *mut c_void,
    set_option_string: unsafe extern "C" fn(*mut c_void, *const c_char, *const c_char) -> c_int,
    get_property_string: unsafe extern "C" fn(*mut c_void, *const c_char) -> *mut c_char,
    free: unsafe extern "C" fn(*mut c_void),
    initialize: unsafe extern "C" fn(*mut c_void) -> c_int,
    command: unsafe extern "C" fn(*mut c_void, *mut *const c_char) -> c_int,
    wait_event: unsafe extern "C" fn(*mut c_void, c_double) -> *mut MpvEvent,
    terminate_destroy: unsafe extern "C" fn(*mut c_void),
}

#[cfg(unix)]
extern "C" {
    fn dlopen(filename: *const c_char, flag: c_int) -> *mut c_void;
    fn dlsym(handle: *mut c_void, symbol: *const c_char) -> *mut c_void;
}

#[cfg(not(unix))]
fn load_mpv() -> Result<Mpv, String> {
    Err("needs libmpv".into())
}

#[cfg(unix)]
fn load_mpv() -> Result<Mpv, String> {
    unsafe {
        let lib = dlopen(c"libmpv.so".as_ptr(), 2);
        if lib.is_null() {
            return Err("libmpv not found".into());
        }
        let sym = |name: &CStr| -> Result<*mut c_void, String> {
            let p = dlsym(lib, name.as_ptr());
            if p.is_null() {
                Err(format!("libmpv lacks {}", name.to_string_lossy()))
            } else {
                Ok(p)
            }
        };
        Ok(Mpv {
            create: std::mem::transmute(sym(c"mpv_create")?),
            set_option_string: std::mem::transmute(sym(c"mpv_set_option_string")?),
            get_property_string: std::mem::transmute(sym(c"mpv_get_property_string")?),
            free: std::mem::transmute(sym(c"mpv_free")?),
            initialize: std::mem::transmute(sym(c"mpv_initialize")?),
            command: std::mem::transmute(sym(c"mpv_command")?),
            wait_event: std::mem::transmute(sym(c"mpv_wait_event")?),
            terminate_destroy: std::mem::transmute(sym(c"mpv_terminate_destroy")?),
        })
    }
}

struct MpvGuard<'a>(&'a Mpv, *mut c_void);

impl Drop for MpvGuard<'_> {
    fn drop(&mut self) {
        unsafe { (self.0.terminate_destroy)(self.1) }
    }
}

impl Mpv {
    fn get_string(&self, handle: *mut c_void, name: &str) -> Option<String> {
        let key = CString::new(name).ok()?;
        let ptr = unsafe { (self.get_property_string)(handle, key.as_ptr()) };
        if ptr.is_null() {
            return None;
        }
        let s = unsafe { CStr::from_ptr(ptr) }.to_string_lossy().into_owned();
        unsafe { (self.free)(ptr as *mut c_void) };
        Some(s)
    }

    fn set_opt(&self, handle: *mut c_void, k: &str, v: &str) -> Result<(), String> {
        let k = CString::new(k).map_err(|e| e.to_string())?;
        let v = CString::new(v).map_err(|e| e.to_string())?;
        let r = unsafe { (self.set_option_string)(handle, k.as_ptr(), v.as_ptr()) };
        if r < 0 {
            Err(format!("option {} failed ({r})", k.to_string_lossy()))
        } else {
            Ok(())
        }
    }
}

// ---- Progress throttling (mirrors ProgressGate in external_audio.rs) ----

struct ProgressGate(Mutex<Option<(String, f64, Instant)>>);

impl ProgressGate {
    fn new() -> Self {
        ProgressGate(Mutex::new(None))
    }

    fn pass(&self, stage: &str, progress: f64, now: Instant) -> bool {
        let Ok(mut last) = self.0.lock() else {
            return true;
        };
        let send = match last.as_ref() {
            None => true,
            Some((last_stage, last_progress, at)) => {
                last_stage != stage
                    || (progress >= 1.0 && *last_progress < 1.0)
                    || ((progress - last_progress).abs() >= PROGRESS_STEP
                        && now.duration_since(*at) >= PROGRESS_INTERVAL)
            }
        };
        if send {
            *last = Some((stage.to_string(), progress, now));
        }
        send
    }
}

// ---- Data types (JSON across JNI, matching PC's camelCase) ----

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
struct AudioStreamInfo {
    ordinal: u32,
    codec: String,
    channels: u32,
    sample_rate: u32,
    language: Option<String>,
    title: Option<String>,
    default: bool,
}

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
struct AudioFileInfo {
    duration_sec: f64,
    streams: Vec<AudioStreamInfo>,
    guessed_language: Option<String>,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
struct PieceDto {
    ref_start: f64,
    ref_end: f64,
    ext_start: f64,
    speed: f64,
}

impl From<&Piece> for PieceDto {
    fn from(p: &Piece) -> Self {
        Self {
            ref_start: p.ref_start,
            ref_end: p.ref_end,
            ext_start: p.ext_start,
            speed: p.speed,
        }
    }
}

impl From<&PieceDto> for Piece {
    fn from(p: &PieceDto) -> Self {
        Self {
            ref_start: p.ref_start,
            ref_end: p.ref_end,
            ext_start: p.ext_start,
            speed: p.speed,
        }
    }
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct AnalyzeOut {
    verdict: String,
    offset_sec: f64,
    speed: f64,
    segments: usize,
    matched: usize,
    windows: usize,
    confidence: f32,
    cuts_unverified: bool,
    ext_duration_sec: f64,
    pieces: Vec<PieceDto>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct VerifyOut {
    precise: bool,
    windows: usize,
    median_ms: f64,
    p95_ms: f64,
    score: f64,
    coarse_score: f64,
    corrected_pieces: Option<Vec<PieceDto>>,
}

struct SyncSession {
    clips: Vec<RefClip>,
    taps: Vec<PcmTap>,
    ref_duration: f64,
}

fn sessions() -> &'static Mutex<HashMap<String, Arc<SyncSession>>> {
    static MAP: OnceLock<Mutex<HashMap<String, Arc<SyncSession>>>> = OnceLock::new();
    MAP.get_or_init(|| Mutex::new(HashMap::new()))
}

// ---- Language guessing (exact mirror of external_audio.rs guess_language) ----

fn guess_language(display_name: &str) -> Option<String> {
    let stem = Path::new(display_name).file_stem()?.to_string_lossy().to_lowercase();
    const LANGUAGES: &[(&[&str], &str, &str)] = &[
        (&["ara", "arb", "arabic"], "ar", "ara"),
        (&["eng", "english"], "en", "eng"),
        (&["fre", "fra", "french", "vf", "vff"], "fr", "fre"),
        (&["spa", "spanish", "latino", "castellano"], "es", "spa"),
        (&["ger", "deu", "german", "deutsch"], "de", "ger"),
        (&["ita", "italian"], "it", "ita"),
        (&["por", "portuguese", "dublado"], "pt", "por"),
        (&["rus", "russian"], "ru", "rus"),
        (&["tur", "turkish"], "tr", "tur"),
        (&["hin", "hindi"], "hi", "hin"),
        (&["jpn", "japanese"], "ja", "jpn"),
        (&["kor", "korean"], "ko", "kor"),
    ];
    let tokens: Vec<&str> = stem
        .split(|c: char| !c.is_alphanumeric())
        .filter(|t| !t.is_empty())
        .collect();
    let last = tokens.last().copied();
    let named = LANGUAGES
        .iter()
        .find(|(words, short, _)| tokens.iter().any(|t| words.contains(t)) || last == Some(*short));
    if let Some((_, _, code)) = named {
        return Some(code.to_string());
    }
    let arabic_script = stem.chars().any(|c| ('\u{0600}'..='\u{06FF}').contains(&c));
    let persian_or_urdu = stem.chars().any(|c| {
        matches!(
            c,
            'پ' | 'چ' | 'ژ' | 'گ' | 'ک' | 'ی' | 'ٹ' | 'ڈ' | 'ڑ' | 'ں' | 'ہ' | 'ے'
        )
    });
    (arabic_script && !persian_or_urdu).then(|| "ara".to_string())
}

// ---- Probing via headless libmpv ----

fn probe_file(path: &str, display_name: &str) -> Result<AudioFileInfo, String> {
    let mpv = load_mpv()?;
    let handle = unsafe { (mpv.create)() };
    if handle.is_null() {
        return Err("This file could not be read".into());
    }
    let _guard = MpvGuard(&mpv, handle);
    for (k, v) in [
        ("config", "no"),
        ("terminal", "no"),
        ("msg-level", "all=no"),
        ("load-scripts", "no"),
        ("ytdl", "no"),
        ("vid", "no"),
        ("vo", "null"),
        ("ao", "null"),
        ("pause", "yes"),
        ("sid", "no"),
        ("sub-auto", "no"),
        ("audio-file-auto", "no"),
        ("audio-display", "no"),
    ] {
        mpv.set_opt(handle, k, v)?;
    }
    if unsafe { (mpv.initialize)(handle) } < 0 {
        return Err("This file could not be read".into());
    }
    let cmd = [
        CString::new("loadfile").unwrap(),
        CString::new(path).map_err(|_| "This file could not be read".to_string())?,
    ];
    let mut args: Vec<*const c_char> = cmd
        .iter()
        .map(|c| c.as_ptr())
        .chain(std::iter::once(std::ptr::null()))
        .collect();
    if unsafe { (mpv.command)(handle, args.as_mut_ptr()) } < 0 {
        return Err("This file could not be read".into());
    }
    let started = Instant::now();
    loop {
        if started.elapsed() > Duration::from_secs(20) {
            return Err("This file could not be read".into());
        }
        let ev = unsafe { &*(mpv.wait_event)(handle, 0.2) };
        match ev.event_id {
            MPV_EVENT_FILE_LOADED => break,
            MPV_EVENT_SHUTDOWN | MPV_EVENT_END_FILE => {
                return Err("This file could not be read".into());
            }
            _ => {}
        }
    }
    let list_json = mpv
        .get_string(handle, "track-list")
        .ok_or("This file could not be read")?;
    let list: Value =
        serde_json::from_str(&list_json).map_err(|_| "This file could not be read".to_string())?;
    let duration_sec = mpv
        .get_string(handle, "duration")
        .and_then(|s| s.parse::<f64>().ok())
        .filter(|d| d.is_finite() && *d > 0.0)
        .unwrap_or(0.0);

    let text = |v: &Value, key: &str| {
        v.get(key)
            .and_then(Value::as_str)
            .map(str::trim)
            .filter(|s| !s.is_empty() && !s.eq_ignore_ascii_case("und"))
            .map(str::to_string)
    };
    let streams: Vec<AudioStreamInfo> = list
        .as_array()
        .map(|items| {
            items
                .iter()
                .filter(|t| t.get("type").and_then(Value::as_str) == Some("audio"))
                .enumerate()
                .map(|(i, t)| AudioStreamInfo {
                    ordinal: i as u32,
                    codec: t
                        .get("codec")
                        .and_then(Value::as_str)
                        .unwrap_or("")
                        .to_string(),
                    channels: t
                        .get("demux-channel-count")
                        .and_then(Value::as_u64)
                        .unwrap_or(2) as u32,
                    sample_rate: t
                        .get("demux-samplerate")
                        .and_then(Value::as_u64)
                        .unwrap_or(48000) as u32,
                    language: text(t, "lang"),
                    title: text(t, "title"),
                    default: t.get("default").and_then(Value::as_bool).unwrap_or(false),
                })
                .collect()
        })
        .unwrap_or_default();
    if streams.is_empty() {
        return Err("This file has no audio".into());
    }
    let name_for_lang = if display_name.is_empty() {
        path
    } else {
        display_name
    };
    Ok(AudioFileInfo {
        duration_sec,
        streams,
        guessed_language: guess_language(name_for_lang),
    })
}

// ---- PCM decoding via headless libmpv ----

fn is_http(url: &str) -> bool {
    let lower = url.to_ascii_lowercase();
    lower.starts_with("http://") || lower.starts_with("https://")
}

#[allow(clippy::too_many_arguments)]
fn decode_pcm_to_file(
    url: &str,
    headers: &str,
    aid: &str,
    start_sec: f64,
    len_sec: f64,
    sample_rate: u32,
    channels: &str,
    format: &str,
    af: &str,
    out_path: &str,
    ca_file: &str,
    timeout: Duration,
    on_bytes: Option<&dyn Fn(u64)>,
) -> Result<(), String> {
    let mpv = load_mpv()?;
    let handle = unsafe { (mpv.create)() };
    if handle.is_null() {
        return Err("mpv_create failed".into());
    }
    let _guard = MpvGuard(&mpv, handle);
    for (k, v) in [
        ("config", "no"),
        ("terminal", "no"),
        ("msg-level", "all=no"),
        ("load-scripts", "no"),
        ("ytdl", "no"),
        ("vid", "no"),
        ("vo", "null"),
        ("sid", "no"),
        ("sub-auto", "no"),
        ("audio-file-auto", "no"),
        ("audio-display", "no"),
        ("ao", "pcm"),
        ("ao-pcm-waveheader", "no"),
        ("audio-format", format),
        ("audio-channels", channels),
        ("audio-samplerate", &sample_rate.to_string()),
        ("hr-seek", "yes"),
        ("network-timeout", "25"),
        ("demuxer-max-bytes", "16MiB"),
        ("demuxer-readahead-secs", "5"),
    ] {
        mpv.set_opt(handle, k, v)?;
    }
    mpv.set_opt(handle, "tls-verify", "yes")?;
    if !ca_file.is_empty() {
        mpv.set_opt(handle, "tls-ca-file", ca_file)?;
    }
    mpv.set_opt(handle, "ao-pcm-file", out_path)?;
    mpv.set_opt(handle, "aid", if aid.is_empty() { "auto" } else { aid })?;
    // From the very start no `start` option, keeping an AAC track's encoder delay (PC commit 7c078f7c4).
    if start_sec > 0.0 {
        mpv.set_opt(handle, "start", &format!("{start_sec:.6}"))?;
    }
    if len_sec > 0.0 {
        mpv.set_opt(handle, "length", &format!("{len_sec:.6}"))?;
    }
    if !headers.is_empty() {
        mpv.set_opt(handle, "http-header-fields", headers)?;
    }
    if !af.is_empty() {
        // Best-effort: if an older libmpv rejects an optional lavfi filter, proceed cleanly.
        let _ = mpv.set_opt(handle, "af", af);
    }
    if unsafe { (mpv.initialize)(handle) } < 0 {
        return Err("mpv_initialize failed".into());
    }
    let cmd = [
        CString::new("loadfile").unwrap(),
        CString::new(url).map_err(|e| e.to_string())?,
    ];
    let mut args: Vec<*const c_char> = cmd
        .iter()
        .map(|c| c.as_ptr())
        .chain(std::iter::once(std::ptr::null()))
        .collect();
    if unsafe { (mpv.command)(handle, args.as_mut_ptr()) } < 0 {
        return Err("loadfile failed".into());
    }
    let started = Instant::now();
    let out = Path::new(out_path);
    loop {
        if CANCEL.load(Ordering::SeqCst) {
            return Err("cancelled".into());
        }
        if started.elapsed() > timeout {
            return Err("timed out".into());
        }
        let ev = unsafe { &*(mpv.wait_event)(handle, 0.12) };
        if let Some(cb) = on_bytes {
            if let Ok(meta) = std::fs::metadata(out) {
                cb(meta.len());
            }
        }
        match ev.event_id {
            MPV_EVENT_SHUTDOWN => return Err("mpv shut down".into()),
            MPV_EVENT_END_FILE => {
                let reason = if ev.data.is_null() {
                    -1
                } else {
                    unsafe { *(ev.data as *const c_int) }
                };
                return if reason == MPV_END_FILE_REASON_EOF {
                    Ok(())
                } else {
                    Err(format!("ended early ({reason})"))
                };
            }
            _ => {}
        }
    }
}

struct TempFile(PathBuf);
impl Drop for TempFile {
    fn drop(&mut self) {
        let _ = std::fs::remove_file(&self.0);
    }
}

fn unique_temp(dir: &Path, prefix: &str) -> PathBuf {
    static SEQ: AtomicUsize = AtomicUsize::new(1);
    let n = SEQ.fetch_add(1, Ordering::Relaxed);
    dir.join(format!("{prefix}-{n}.pcm"))
}

/// Decodes one audio stream (or window) to mono 8 kHz f32 PCM and feeds `FeatureExtractor` and
/// optional `TapRecorder`.
#[allow(clippy::too_many_arguments)]
fn decode_features(
    url: &str,
    headers: &str,
    aid: &str,
    ca_file: &str,
    window: Option<(f64, f64)>,
    mut taps: Option<&mut TapRecorder>,
    temp_dir: &Path,
    timeout: Duration,
    on_seconds: &dyn Fn(f64),
) -> Result<Features, String> {
    let pcm_path = unique_temp(temp_dir, "harbor-ext-feat");
    let _guard = TempFile(pcm_path.clone());
    let (start_sec, len_sec) = window.unwrap_or((0.0, 0.0));
    let af = if start_sec <= 0.0 {
        format!("lavfi=[aresample={}:async=1:first_pts=0]", audio_align::PCM_RATE)
    } else {
        String::new()
    };
    let bytes_per_sec = (audio_align::PCM_RATE as f64) * 4.0;
    decode_pcm_to_file(
        url,
        headers,
        aid,
        start_sec,
        len_sec,
        audio_align::PCM_RATE,
        "mono",
        "float",
        &af,
        &pcm_path.to_string_lossy(),
        ca_file,
        timeout,
        Some(&|bytes| on_seconds(bytes as f64 / bytes_per_sec)),
    )?;
    if CANCEL.load(Ordering::SeqCst) {
        return Err("cancelled".into());
    }
    let mut file = File::open(&pcm_path).map_err(|_| "Could not read this audio track".to_string())?;
    let mut extractor = FeatureExtractor::new();
    let mut buf = vec![0u8; 1 << 16];
    let mut carry = Vec::<u8>::with_capacity(1 << 16);
    let mut samples = Vec::<f32>::with_capacity(1 << 14);
    let mut total = 0usize;
    loop {
        if CANCEL.load(Ordering::SeqCst) {
            return Err("cancelled".into());
        }
        let n = file
            .read(&mut buf)
            .map_err(|_| "Could not read this audio track".to_string())?;
        if n == 0 {
            break;
        }
        carry.extend_from_slice(&buf[..n]);
        let whole = carry.len() / 4 * 4;
        samples.clear();
        samples.extend(
            carry[..whole]
                .chunks_exact(4)
                .map(|b| f32::from_le_bytes([b[0], b[1], b[2], b[3]])),
        );
        carry.drain(..whole);
        extractor.push(&samples);
        if let Some(rec) = taps.as_deref_mut() {
            rec.push(&samples);
        }
        total += samples.len();
    }
    if total < audio_align::PCM_RATE as usize * 2 {
        return Err("Could not read this audio track".into());
    }
    Ok(extractor.finish())
}

// ---- Reference clip & bounded cut probing (mirrors external_audio.rs) ----

struct Reference<'a> {
    url: &'a str,
    headers: &'a str,
    aid: &'a str,
    ca_file: &'a str,
    duration_sec: f64,
    temp_dir: &'a Path,
}

fn recorder_for(start: f64, len: f64) -> (Vec<f64>, TapRecorder) {
    let starts = audio_align::fine_tap_starts(start, len);
    let ranges: Vec<(f64, f64)> = starts
        .iter()
        .map(|&s| (s - start, audio_align::FINE_TAP_SEC))
        .collect();
    (starts, TapRecorder::new(&ranges))
}

fn collect_taps(starts: Vec<f64>, recorder: TapRecorder) -> Vec<PcmTap> {
    starts
        .into_iter()
        .zip(recorder.finish())
        .filter_map(|(start_sec, pcm)| Some(PcmTap { start_sec, pcm: pcm? }))
        .collect()
}

fn decode_clip(reference: &Reference<'_>, start: f64, len: f64) -> Result<(RefClip, Vec<PcmTap>), String> {
    let start = (start.max(0.0) * 1000.0).round() / 1000.0;
    let (starts, mut recorder) = recorder_for(start, len);
    let features = decode_features(
        reference.url,
        reference.headers,
        reference.aid,
        reference.ca_file,
        Some((start, len)),
        Some(&mut recorder),
        reference.temp_dir,
        Duration::from_secs(75),
        &|_| {},
    )?;
    Ok((
        RefClip {
            start_sec: start,
            features,
        },
        collect_taps(starts, recorder),
    ))
}

fn network_clip_starts(duration: f64) -> Vec<f64> {
    (0..NETWORK_CLIPS)
        .map(|i| {
            (duration * (0.04 + 0.92 * i as f64 / (NETWORK_CLIPS - 1) as f64) * 1000.0).round()
                / 1000.0
        })
        .filter(|s| s + NETWORK_CLIP_SEC <= duration)
        .collect()
}

fn reference_clips(
    reference: &Reference<'_>,
    progress: &(dyn Fn(f64) + Sync),
) -> Result<(Vec<RefClip>, Vec<PcmTap>), String> {
    let duration = reference.duration_sec.max(1.0);
    if !is_http(reference.url) {
        let (starts, mut recorder) = recorder_for(0.0, duration);
        let features = decode_features(
            reference.url,
            reference.headers,
            reference.aid,
            reference.ca_file,
            None,
            Some(&mut recorder),
            reference.temp_dir,
            Duration::from_secs(600),
            &|sec| progress((sec / duration).min(1.0)),
        )?;
        return Ok((
            vec![RefClip {
                start_sec: 0.0,
                features,
            }],
            collect_taps(starts, recorder),
        ));
    }
    let starts = network_clip_starts(duration);
    let done = AtomicUsize::new(0);
    let results: Vec<Result<(RefClip, Vec<PcmTap>), String>> = std::thread::scope(|scope| {
        let handles: Vec<_> = starts
            .chunks(starts.len().div_ceil(4).max(1))
            .map(|chunk| {
                let done = &done;
                let total = starts.len();
                scope.spawn(move || {
                    chunk
                        .iter()
                        .map(|&start| {
                            let clip = decode_clip(reference, start, NETWORK_CLIP_SEC)?;
                            let finished = done.fetch_add(1, Ordering::SeqCst) + 1;
                            progress(finished as f64 / total as f64);
                            Ok(clip)
                        })
                        .collect::<Vec<_>>()
                })
            })
            .collect();
        handles
            .into_iter()
            .flat_map(|h| h.join().unwrap_or_default())
            .collect()
    });
    if CANCEL.load(Ordering::SeqCst) {
        return Err("cancelled".into());
    }
    let (clips, taps): (Vec<RefClip>, Vec<Vec<PcmTap>>) =
        results.into_iter().filter_map(Result::ok).unzip();
    if clips.len() < 3 {
        return Err("Could not read enough of this film's audio".into());
    }
    Ok((clips, taps.into_iter().flatten().collect()))
}

fn widened_spans(clips: &[RefClip], strays: &[f64], duration: f64) -> Vec<(usize, f64, f64)> {
    let end_of = |c: &RefClip| c.start_sec + c.features.duration_sec();
    let mut out: Vec<(usize, f64, f64)> = Vec::new();
    for &t in strays {
        let Some(i) = clips
            .iter()
            .position(|c| (c.start_sec..end_of(c)).contains(&t))
        else {
            continue;
        };
        let clip = &clips[i];
        if out.iter().any(|w| w.0 == i) || end_of(clip) - clip.start_sec >= WIDE_CLIP_SEC {
            continue;
        }
        let floor = clips
            .iter()
            .map(end_of)
            .filter(|&e| e <= clip.start_sec)
            .fold(0.0, f64::max);
        let ceil = clips
            .iter()
            .map(|c| c.start_sec)
            .filter(|&s| s >= end_of(clip))
            .fold(duration, f64::min);
        let mid = (clip.start_sec + end_of(clip)) / 2.0;
        out.push((
            i,
            (mid - WIDE_CLIP_SEC / 2.0).max(floor),
            (mid + WIDE_CLIP_SEC / 2.0).min(ceil),
        ));
        if out.len() == MAX_WIDENED {
            break;
        }
    }
    out
}

fn widen_stray_clips(
    reference: &Reference<'_>,
    clips: &mut [RefClip],
    taps: &mut Vec<PcmTap>,
    strays: &[f64],
) -> Result<usize, String> {
    let mut widened = 0;
    for (i, lo, hi) in widened_spans(clips, strays, reference.duration_sec) {
        let old = clips[i].start_sec..clips[i].start_sec + clips[i].features.duration_sec();
        match decode_clip(reference, lo, hi - lo) {
            Ok((clip, wider)) => {
                taps.retain(|t| !old.contains(&t.start_sec));
                taps.extend(wider);
                clips[i] = clip;
                widened += 1;
            }
            Err(e) if e == "cancelled" => return Err(e),
            Err(_) => {}
        }
    }
    Ok(widened)
}

fn uncovered_around(clips: &[RefClip], t: f64) -> Option<(f64, f64)> {
    let mut spans: Vec<(f64, f64)> = clips
        .iter()
        .map(|c| (c.start_sec, c.start_sec + c.features.duration_sec()))
        .collect();
    spans.sort_by(|a, b| a.0.total_cmp(&b.0));
    spans
        .windows(2)
        .map(|w| (w[0].1, w[1].0))
        .find(|&(lo, hi)| hi - lo > 3.0 && (lo - 3.0..=hi + 3.0).contains(&t))
}

fn cuts_to_probe(clips: &[RefClip], segments: &[Segment]) -> (Vec<(usize, f64, f64)>, bool) {
    let mut out = Vec::new();
    for (i, segment) in segments
        .iter()
        .enumerate()
        .take(segments.len().saturating_sub(1))
    {
        let Some((lo, hi)) = uncovered_around(clips, segment.end_sec) else {
            continue;
        };
        if out.len() == MAX_PROBED_CUTS {
            return (out, true);
        }
        out.push((i, lo, hi));
    }
    (out, false)
}

#[derive(Default)]
struct CutProbes {
    clips: Vec<RefClip>,
    taps: Vec<PcmTap>,
    unpinned: bool,
}

fn probe_cuts(
    reference: &Reference<'_>,
    clips: &[RefClip],
    ext: &Features,
    segments: &[Segment],
    progress: &dyn Fn(f64),
) -> Result<CutProbes, String> {
    let (todo, capped) = cuts_to_probe(clips, segments);
    let mut found = CutProbes {
        unpinned: capped,
        ..CutProbes::default()
    };
    let cuts = todo.len().max(1);
    for (i, &(index, mut lo, mut hi)) in todo.iter().enumerate() {
        let (first, second) = (&segments[index], &segments[index + 1]);
        let lacking = second.start_sec - first.end_sec > 0.5;
        let mut probes = 0;
        while hi - lo > PINNED_SEC && probes < MAX_PROBES {
            if CANCEL.load(Ordering::SeqCst) {
                return Err("cancelled".into());
            }
            let start = (lo + hi) / 2.0 - PROBE_SEC / 2.0;
            let Ok((clip, taps)) = decode_clip(reference, start, PROBE_SEC) else {
                break;
            };
            probes += 1;
            let side = audio_align::follows(&clip, ext, first, second);
            let start = clip.start_sec;
            found.clips.push(clip);
            found.taps.extend(taps);
            match side {
                Follows::First => lo = start + PROBE_SEC,
                Follows::Second => hi = start,
                Follows::Across => (lo, hi) = (start, start + PROBE_SEC),
                Follows::Neither if lacking => hi = start,
                Follows::Neither => break,
            }
            progress((i as f64 + probes as f64 / MAX_PROBES as f64) / cuts as f64);
        }
        if hi - lo > MAX_DIRECT_SEC {
            found.unpinned = true;
            continue;
        }
        let start = (lo - 3.0).max(0.0);
        let end = (hi + 3.0).min(reference.duration_sec);
        match decode_clip(reference, start, end - start) {
            Ok((clip, taps)) => {
                let span = clip.start_sec..=clip.start_sec + clip.features.duration_sec();
                let (inside, kept): (Vec<RefClip>, Vec<RefClip>) =
                    std::mem::take(&mut found.clips).into_iter().partition(|c| {
                        span.contains(&c.start_sec)
                            && span.contains(&(c.start_sec + c.features.duration_sec()))
                    });
                found.clips = kept;
                found.taps.retain(|t| {
                    !inside.iter().any(|c| {
                        (c.start_sec..c.start_sec + c.features.duration_sec()).contains(&t.start_sec)
                    })
                });
                found.clips.push(clip);
                found.taps.extend(taps);
            }
            Err(e) if e == "cancelled" => return Err(e),
            Err(_) => found.unpinned = true,
        }
    }
    Ok(found)
}

#[allow(clippy::too_many_arguments)]
fn run_analyze(
    job_id: &str,
    reference: &Reference<'_>,
    ext_path: &str,
    ext_aid: &str,
    ext_duration_sec: f64,
    emit: &(dyn Fn(&str, f64) + Sync),
) -> Result<AnalyzeOut, String> {
    emit("decode", 0.04);
    let ext_progress = Mutex::new(0f64);
    let ref_progress = Mutex::new(0f64);
    let report_decode = || {
        let e = *ext_progress.lock().unwrap_or_else(|p| p.into_inner());
        let r = *ref_progress.lock().unwrap_or_else(|p| p.into_inner());
        emit("decode", 0.04 + (e * 0.5 + r * 0.5) * 0.42);
    };
    let ext_dur = ext_duration_sec.max(reference.duration_sec).max(1.0);
    let (ext_res, ref_res) = std::thread::scope(|scope| {
        let ext_h = scope.spawn(|| {
            decode_features(
                ext_path,
                "",
                ext_aid,
                "",
                None,
                None,
                reference.temp_dir,
                Duration::from_secs(600),
                &|sec| {
                    if let Ok(mut p) = ext_progress.lock() {
                        *p = (sec / ext_dur).min(1.0);
                    }
                    report_decode();
                },
            )
        });
        let ref_h = scope.spawn(|| {
            reference_clips(reference, &|p| {
                if let Ok(mut rp) = ref_progress.lock() {
                    *rp = p;
                }
                report_decode();
            })
        });
        (
            ext_h.join().unwrap_or_else(|_| Err("decode panicked".into())),
            ref_h.join().unwrap_or_else(|_| Err("decode panicked".into())),
        )
    });
    if CANCEL.load(Ordering::SeqCst) {
        return Err("cancelled".into());
    }
    let ext = ext_res?;
    let (mut clips, mut taps) = ref_res?;

    emit("analyze", 0.46);
    let mut alignment: Alignment =
        audio_align::analyze(&clips, reference.duration_sec, &ext, &mut |p| {
            emit("analyze", 0.46 + p as f64 * 0.12);
        });
    if CANCEL.load(Ordering::SeqCst) {
        return Err("cancelled".into());
    }

    let streamed = is_http(reference.url);
    if streamed && alignment.verdict != Verdict::Mismatch {
        let strays = alignment.stray_anchors();
        if !strays.is_empty() && widen_stray_clips(reference, &mut clips, &mut taps, &strays)? > 0 {
            clips.sort_by(|a, b| a.start_sec.total_cmp(&b.start_sec));
            alignment = audio_align::reanalyze(
                &clips,
                reference.duration_sec,
                &ext,
                &alignment,
                &mut |p| emit("analyze", 0.59 + p as f64 * 0.03),
            );
        }
    }
    let mut cuts_unverified = false;
    if streamed && alignment.verdict != Verdict::Mismatch && alignment.segments.len() > 1 {
        let probed = probe_cuts(reference, &clips, &ext, &alignment.segments, &|p| {
            emit("analyze", 0.62 + p * 0.04);
        })?;
        cuts_unverified = probed.unpinned;
        if !probed.clips.is_empty() {
            clips.extend(probed.clips);
            taps.extend(probed.taps);
            clips.sort_by(|a, b| a.start_sec.total_cmp(&b.start_sec));
            alignment = audio_align::reanalyze(
                &clips,
                reference.duration_sec,
                &ext,
                &alignment,
                &mut |p| emit("analyze", 0.66 + p as f64 * 0.02),
            );
        }
    }
    if streamed && alignment.verdict != Verdict::Mismatch && !alignment.stray_anchors().is_empty() {
        cuts_unverified = true;
    }

    let headline = alignment.headline_offset(reference.duration_sec);
    let speed = alignment
        .segments
        .iter()
        .max_by_key(|s| s.anchors)
        .map(|s| s.speed)
        .unwrap_or(alignment.ratio);
    let verdict = match alignment.verdict {
        Verdict::Match => "match",
        Verdict::Partial => "partial",
        Verdict::Mismatch => "mismatch",
    }
    .to_string();
    let ext_length = if ext_duration_sec > 0.0 {
        ext_duration_sec
    } else {
        ext.duration_sec()
    };
    let pieces = if alignment.verdict == Verdict::Mismatch {
        Vec::new()
    } else {
        let p = audio_align::pieces(&alignment, reference.duration_sec, ext_length);
        // Keep clips & waveform taps for closed-loop verification of the rendered file.
        if let Ok(mut map) = sessions().lock() {
            map.clear();
            map.insert(
                job_id.to_string(),
                Arc::new(SyncSession {
                    clips,
                    taps,
                    ref_duration: reference.duration_sec,
                }),
            );
        }
        p.iter().map(PieceDto::from).collect()
    };

    Ok(AnalyzeOut {
        verdict,
        offset_sec: headline,
        speed,
        segments: alignment.segments.len(),
        matched: alignment.matched,
        windows: alignment.windows,
        confidence: (alignment.matched as f32 / alignment.windows.max(1) as f32).clamp(0.0, 1.0),
        cuts_unverified,
        ext_duration_sec: ext_length,
        pieces,
    })
}

fn run_verify(
    job_id: &str,
    rendered_path: &str,
    pieces_json: &str,
    temp_dir: &Path,
) -> Result<VerifyOut, String> {
    let pieces_dto: Vec<PieceDto> =
        serde_json::from_str(pieces_json).map_err(|e| format!("pieces: {e}"))?;
    let pieces: Vec<Piece> = pieces_dto.iter().map(Piece::from).collect();
    let session = {
        let map = sessions().lock().map_err(|_| "session lock")?;
        Arc::clone(map.get(job_id).ok_or("session not found")?)
    };
    let mut recorder = TapRecorder::new(&audio_align::rendered_tap_ranges(&session.taps));
    let rendered = decode_features(
        rendered_path,
        "",
        "1",
        "",
        None,
        Some(&mut recorder),
        temp_dir,
        Duration::from_secs(600),
        &|_| {},
    )?;
    let coarse: VerifyStats = audio_align::verify(&session.clips, session.ref_duration, &rendered);
    let fine: VerifyStats = audio_align::verify_fine(&session.taps, &recorder.finish());
    let precise = fine.windows >= audio_align::FINE_MIN_WINDOWS;
    let reported = if precise { &fine } else { &coarse };
    let corrected = audio_align::correct_pieces(&pieces, &fine.samples, &coarse.samples)
        .map(|v| v.iter().map(PieceDto::from).collect());
    Ok(VerifyOut {
        precise,
        windows: reported.windows,
        median_ms: reported.median_ms,
        p95_ms: reported.p95_ms,
        score: reported.score(),
        coarse_score: coarse.score(),
        corrected_pieces: corrected,
    })
}

// ---- JNI exports: app.harbor.android.player.ExternalAudioNative ----

fn read_str(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(|v| v.into()).unwrap_or_default()
}

fn json_out<T: Serialize>(env: &mut JNIEnv, result: Result<T, String>) -> jstring {
    let s = match result {
        Ok(v) => serde_json::to_string(&v)
            .unwrap_or_else(|e| serde_json::json!({ "error": e.to_string() }).to_string()),
        Err(e) => serde_json::json!({ "error": e }).to_string(),
    };
    env.new_string(s)
        .map(|j| j.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_player_ExternalAudioNative_nativeCancel<'l>(
    _env: JNIEnv<'l>,
    _class: JClass<'l>,
    cancel: jboolean,
) {
    CANCEL.store(cancel != 0, Ordering::SeqCst);
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_player_ExternalAudioNative_nativeProbe<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    path: JString<'l>,
    display_name: JString<'l>,
) -> jstring {
    let path = read_str(&mut env, &path);
    let display_name = read_str(&mut env, &display_name);
    let res = std::panic::catch_unwind(|| probe_file(&path, &display_name))
        .unwrap_or_else(|_| Err("This file could not be read".into()));
    json_out(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_player_ExternalAudioNative_nativeDecodePcm<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    url: JString<'l>,
    headers: JString<'l>,
    aid: JString<'l>,
    start_sec: jdouble,
    len_sec: jdouble,
    sample_rate: jint,
    channels: JString<'l>,
    format: JString<'l>,
    af: JString<'l>,
    out_path: JString<'l>,
    ca_file: JString<'l>,
    timeout_sec: jdouble,
) -> jstring {
    let url = read_str(&mut env, &url);
    let headers = read_str(&mut env, &headers);
    let aid = read_str(&mut env, &aid);
    let channels = read_str(&mut env, &channels);
    let format = read_str(&mut env, &format);
    let af = read_str(&mut env, &af);
    let out_path = read_str(&mut env, &out_path);
    let ca_file = read_str(&mut env, &ca_file);
    let sr = sample_rate.max(8000) as u32;
    let timeout = Duration::from_secs_f64(timeout_sec.max(5.0));
    let res = std::panic::catch_unwind(|| {
        decode_pcm_to_file(
            &url, &headers, &aid, start_sec, len_sec, sr, &channels, &format, &af, &out_path,
            &ca_file, timeout, None,
        )
    })
    .unwrap_or_else(|_| Err("panicked".into()));
    match res {
        Ok(()) => std::ptr::null_mut(),
        Err(e) => env
            .new_string(e)
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut()),
    }
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_player_ExternalAudioNative_nativeAnalyze<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    job_id: JString<'l>,
    ref_url: JString<'l>,
    ref_headers: JString<'l>,
    ref_aid: JString<'l>,
    ref_duration_sec: jdouble,
    ext_path: JString<'l>,
    ext_aid: JString<'l>,
    ext_duration_sec: jdouble,
    ca_file: JString<'l>,
    temp_dir: JString<'l>,
    progress_cb: JObject<'l>,
) -> jstring {
    let job_id = read_str(&mut env, &job_id);
    let ref_url = read_str(&mut env, &ref_url);
    let ref_headers = read_str(&mut env, &ref_headers);
    let ref_aid = read_str(&mut env, &ref_aid);
    let ext_path = read_str(&mut env, &ext_path);
    let ext_aid = read_str(&mut env, &ext_aid);
    let ca_file = read_str(&mut env, &ca_file);
    let temp_dir = PathBuf::from(read_str(&mut env, &temp_dir));

    let jvm = env.get_java_vm().ok();
    let cb_global = if !progress_cb.is_null() {
        env.new_global_ref(&progress_cb).ok()
    } else {
        None
    };

    let gate = ProgressGate::new();
    let emit = |stage: &str, progress: f64| {
        if !gate.pass(stage, progress, Instant::now()) {
            return;
        }
        let (Some(vm), Some(cb)) = (&jvm, &cb_global) else {
            return;
        };
        if let Ok(mut guard) = vm.attach_current_thread() {
            if let Ok(jstage) = guard.new_string(stage) {
                let _ = guard.call_method(
                    cb.as_obj(),
                    "onProgress",
                    "(Ljava/lang/String;D)V",
                    &[JValue::Object(&jstage), JValue::Double(progress)],
                );
            }
        }
    };

    let reference = Reference {
        url: &ref_url,
        headers: &ref_headers,
        aid: &ref_aid,
        ca_file: &ca_file,
        duration_sec: ref_duration_sec,
        temp_dir: &temp_dir,
    };
    let res = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        run_analyze(&job_id, &reference, &ext_path, &ext_aid, ext_duration_sec, &emit)
    }))
    .unwrap_or_else(|_| Err("Something went wrong with this audio.".into()));
    json_out(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_player_ExternalAudioNative_nativeVerify<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    job_id: JString<'l>,
    rendered_path: JString<'l>,
    pieces_json: JString<'l>,
    temp_dir: JString<'l>,
) -> jstring {
    let job_id = read_str(&mut env, &job_id);
    let rendered_path = read_str(&mut env, &rendered_path);
    let pieces_json = read_str(&mut env, &pieces_json);
    let temp_dir = PathBuf::from(read_str(&mut env, &temp_dir));
    let res = std::panic::catch_unwind(|| {
        run_verify(&job_id, &rendered_path, &pieces_json, &temp_dir)
    })
    .unwrap_or_else(|_| Err("verify panicked".into()));
    json_out(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_player_ExternalAudioNative_nativeReleaseSession<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    job_id: JString<'l>,
) {
    let job_id = read_str(&mut env, &job_id);
    if let Ok(mut map) = sessions().lock() {
        map.remove(&job_id);
    }
}

/// Returns PC's exact `audio_align::speed_stages(speed)` as JSON `[[native, played], ...]`.
#[no_mangle]
pub extern "system" fn Java_app_harbor_android_player_ExternalAudioNative_nativeSpeedStages<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    speed: jdouble,
) -> jstring {
    let stages = audio_align::speed_stages(speed);
    json_out(&mut env, Ok(stages))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn language_guess_ignores_everyday_two_letter_words_and_persian() {
        assert_eq!(guess_language("It.2017.1080p.mkv"), None);
        assert_eq!(guess_language("La.Casa.de.Papel.mkv"), None);
        assert_eq!(guess_language("Film.2020.ar.mka").as_deref(), Some("ara"));
        assert_eq!(guess_language("Film [AR].ac3").as_deref(), Some("ara"));
        assert_eq!(guess_language("دوبله فارسی.mka"), None);
        assert_eq!(guess_language("مدبلج عربي.mka").as_deref(), Some("ara"));
    }

    #[test]
    fn cuts_to_probe_caps_and_flags_unpinned() {
        let clip = |start: f64, len: f64| RefClip {
            start_sec: start,
            features: Features {
                data: vec![0.0; (len * audio_align::FPS) as usize * audio_align::BANDS],
            },
        };
        let seg = |s: f64, e: f64| Segment {
            start_sec: s,
            end_sec: e,
            speed: 1.0,
            intercept: 0.0,
            anchors: 5,
            rms_ms: 0.0,
        };
        let clips = [clip(0.0, 30.0), clip(100.0, 30.0), clip(200.0, 30.0), clip(300.0, 30.0), clip(400.0, 30.0), clip(500.0, 30.0)];
        let segs = [seg(0.0, 60.0), seg(60.0, 160.0), seg(160.0, 260.0), seg(260.0, 360.0), seg(360.0, 460.0), seg(460.0, 560.0)];
        let (todo, capped) = cuts_to_probe(&clips, &segs);
        assert_eq!(todo.len(), MAX_PROBED_CUTS);
        assert!(capped);
    }
}
