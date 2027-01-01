//! Local P2P torrent engine for Harbor Android, exposed over JNI to
//! `app.harbor.android.data.TorrentEngine`.
//!
//! Mirrors PC's `src-tauri/src/torrent_engine.rs` and `src-tauri/src/p2p_android.rs`.

mod cache_sweep;
mod dht_boot;
mod lifecycle;
mod stream_route;
mod trackers;

use std::collections::HashSet;
use std::net::SocketAddr;
use std::num::NonZeroU32;
use std::ops::Range;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;

use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jlong, jstring};
use jni::JNIEnv;
use librqbit::api::TorrentIdOrHash;
use librqbit::dht::{Dht, PersistentDhtConfig};
use librqbit::limits::LimitsConfig;
use librqbit::{
    AddTorrent, AddTorrentOptions, AddTorrentResponse, ManagedTorrent, PeerConnectionOptions,
    Session, SessionOptions, SessionPersistenceConfig,
};
use serde::{Deserialize, Serialize};
use tokio::io::{AsyncReadExt, AsyncSeekExt};
use tokio::net::TcpListener;
use tokio::runtime::Runtime;
use tokio::time::timeout;
use tokio_util::sync::CancellationToken;

/// Mirrors PC's `p2p_android.rs`: subdirectory under Android `filesDir` (not `cacheDir`).
const ENGINE_SUBDIR: &str = "engine";
const LISTEN_PORT_RANGE: Range<u16> = 16881..16931;
/// Mirrors PC's `p2p_android::DHT_QUERIES_PER_SECOND` (avoids saturating home router NAT tables).
const DHT_QUERIES_PER_SECOND: &str = "100";
/// Mirrors PC's `p2p_android::MAX_UPLOAD_BPS` (512 KiB/s default for Wi-Fi half-duplex airtime).
const DEFAULT_MAX_UPLOAD_BPS: u32 = 512 * 1024;
const PEER_CONNECT_TIMEOUT: Duration = Duration::from_secs(4);
const PEER_READ_WRITE_TIMEOUT: Duration = Duration::from_secs(10);

const CACHE_SWEEP_INITIAL_DELAY_SECS: u64 = 60;
const CACHE_SWEEP_INTERVAL_SECS: u64 = 30 * 60;
const FILE_SELECTION_TIMEOUT_SECS: u64 = 12;
const INIT_STALL_TIMEOUT: Duration = Duration::from_secs(45);
const SIDE_DHT_SEED_BUDGET: Duration = Duration::from_millis(250);
// Head (8 MiB) + tail (2 MiB) prefetch so MP4 moov atoms and MKV cues overlap player startup.
const PRIME_HEAD_BYTES: u64 = 8 * 1024 * 1024;
const PRIME_TAIL_BYTES: u64 = 2 * 1024 * 1024;
const PRIME_READ_BUF: usize = 64 * 1024;
const PRIME_TIMEOUT: Duration = Duration::from_secs(30);

static CACHE_SWEEP_RUNNING: AtomicBool = AtomicBool::new(false);

struct CacheSweepGuard;

impl Drop for CacheSweepGuard {
    fn drop(&mut self) {
        CACHE_SWEEP_RUNNING.store(false, Ordering::Release);
    }
}

struct CacheSweeper {
    task: tokio::task::JoinHandle<()>,
    cancelled: Arc<AtomicBool>,
}

impl CacheSweeper {
    fn cancel(self) {
        self.cancelled.store(true, Ordering::Release);
        self.task.abort();
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
struct EngineConfig {
    retention_hours: u64,
    max_gb: u64,
    upload_limit_bps: u32,
    disable_upload: bool,
}

impl Default for EngineConfig {
    fn default() -> Self {
        Self {
            retention_hours: 12,
            max_gb: 20,
            upload_limit_bps: DEFAULT_MAX_UPLOAD_BPS,
            disable_upload: false,
        }
    }
}

struct EngineState {
    data_dir: Option<PathBuf>,
    config: EngineConfig,
    session: Option<Arc<Session>>,
    side_dht: Option<Dht>,
    port: Option<u16>,
    dht_tier: u8,
    ready: bool,
    last_error: Option<String>,
    server: Option<tokio::task::JoinHandle<()>>,
    sweeper: Option<CacheSweeper>,
}

fn runtime() -> &'static Runtime {
    static RT: OnceLock<Runtime> = OnceLock::new();
    RT.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(4)
            .thread_name("harbor-torrent")
            .enable_all()
            .build()
            .expect("failed to build torrent tokio runtime")
    })
}

fn lifecycle() -> &'static lifecycle::Lifecycle {
    static LIFECYCLE: OnceLock<lifecycle::Lifecycle> = OnceLock::new();
    LIFECYCLE.get_or_init(|| lifecycle::Lifecycle::new(false))
}

fn engine() -> &'static Mutex<EngineState> {
    static S: OnceLock<Mutex<EngineState>> = OnceLock::new();
    S.get_or_init(|| {
        Mutex::new(EngineState {
            data_dir: None,
            config: EngineConfig::default(),
            session: None,
            side_dht: None,
            port: None,
            dht_tier: 0,
            ready: false,
            last_error: None,
            server: None,
            sweeper: None,
        })
    })
}

fn engine_dir() -> Result<PathBuf, String> {
    let st = engine().lock().unwrap();
    let root = st
        .data_dir
        .as_ref()
        .ok_or_else(|| "torrent engine not configured".to_string())?;
    Ok(root.join(ENGINE_SUBDIR))
}

fn current_config() -> EngineConfig {
    engine().lock().unwrap().config.clone()
}

pub(crate) fn current_session() -> Option<Arc<Session>> {
    if !lifecycle().is_enabled() {
        return None;
    }
    engine()
        .lock()
        .unwrap()
        .session
        .clone()
        .filter(|session| !session.cancellation_token().is_cancelled())
}

fn current_side_dht() -> Option<Dht> {
    if !lifecycle().is_enabled() {
        return None;
    }
    engine()
        .lock()
        .unwrap()
        .side_dht
        .clone()
        .filter(|dht| !dht.cancellation_token().is_cancelled())
}

fn current_port() -> Option<u16> {
    current_session()?;
    engine().lock().unwrap().port
}

pub(crate) async fn run_session<T>(
    session: &Arc<Session>,
    future: impl std::future::Future<Output = Result<T, String>>,
) -> Result<T, String> {
    let current = current_session().ok_or_else(|| lifecycle::STOPPED.to_string())?;
    if !Arc::ptr_eq(&current, session) {
        return Err(lifecycle::STOPPED.to_string());
    }
    lifecycle::run(session.cancellation_token().clone(), future).await
}

#[derive(Serialize)]
pub struct EngineStatusDto {
    ready: bool,
    port: Option<u16>,
    active_torrents: usize,
    last_error: Option<String>,
    dht_tier: u8,
    dht_nodes: usize,
}

#[derive(Serialize)]
pub struct EngineFile {
    pub idx: usize,
    pub name: String,
    pub path: String,
    pub length: u64,
}

impl EngineFile {
    fn new(idx: usize, relative: &Path, length: u64) -> Self {
        let path = relative
            .components()
            .map(|c| c.as_os_str().to_string_lossy())
            .collect::<Vec<_>>()
            .join("/");
        let name = relative
            .file_name()
            .map(|s| s.to_string_lossy().to_string())
            .unwrap_or_else(|| path.clone());
        EngineFile {
            idx,
            name,
            path,
            length,
        }
    }
}

#[derive(Serialize)]
pub struct AddResult {
    info_hash: String,
    files: Vec<EngineFile>,
    stream_base: String,
    already_managed: bool,
}

#[derive(Serialize)]
pub struct TorrentEngineStats {
    peers: usize,
    unchoked: usize,
    downloaded: u64,
    #[serde(rename = "downloadSpeed")]
    download_speed: u64,
    #[serde(rename = "streamProgress")]
    stream_progress: u64,
    #[serde(rename = "streamLen")]
    stream_len: u64,
    #[serde(rename = "peerSearchRunning")]
    peer_search_running: bool,
    finished: bool,
    state: String,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct TorrentListItem {
    pub info_hash: String,
    pub name: String,
    pub downloaded: u64,
    pub total: u64,
    pub download_speed: u64,
    pub finished: bool,
    pub paused: bool,
    pub state: String,
}

fn newest_mtime(paths: &[PathBuf]) -> Option<std::time::SystemTime> {
    paths
        .iter()
        .filter_map(|p| std::fs::metadata(p).and_then(|m| m.modified()).ok())
        .max()
}

fn active_cache_roots() -> Vec<String> {
    let Some(session) = current_session() else {
        return Vec::new();
    };
    session.with_torrents(|torrents| {
        torrents
            .filter(|(_id, handle)| !handle.is_paused())
            .flat_map(|(_id, handle)| {
                handle
                    .with_metadata(|metadata| {
                        metadata
                            .file_infos
                            .iter()
                            .filter_map(|file| {
                                file.relative_filename
                                    .iter()
                                    .next()
                                    .map(|part| part.to_string_lossy().into_owned())
                            })
                            .collect::<Vec<_>>()
                    })
                    .unwrap_or_default()
            })
            .collect::<Vec<_>>()
    })
}

async fn expire_session_torrents(dir: &Path, retention_hours: u64) -> u64 {
    let Some(session) = current_session() else {
        return 0;
    };
    let now = std::time::SystemTime::now();
    let max_age = Duration::from_secs(retention_hours.saturating_mul(3600));
    let live: Vec<(String, bool, Vec<PathBuf>)> = session.with_torrents(|torrents| {
        torrents
            .map(|(_id, handle)| {
                let info_hash = format!("{:?}", handle.info_hash());
                let paused = handle.is_paused();
                let paths = handle
                    .with_metadata(|m| {
                        m.file_infos
                            .iter()
                            .map(|fi| dir.join(&fi.relative_filename))
                            .collect::<Vec<_>>()
                    })
                    .unwrap_or_default();
                (info_hash, paused, paths)
            })
            .collect()
    });

    let mut expired = 0_u64;
    for (info_hash, paused, paths) in live {
        if !paused || paths.is_empty() {
            continue;
        }
        let stale = if retention_hours == 0 {
            true
        } else {
            match newest_mtime(&paths) {
                Some(m) => now
                    .duration_since(m)
                    .map(|age| age >= max_age)
                    .unwrap_or(false),
                None => false,
            }
        };
        if !stale {
            continue;
        }
        let Ok(id) = TorrentIdOrHash::parse(&info_hash) else {
            continue;
        };
        if session.delete(id, true).await.is_ok() {
            expired += 1;
        }
    }
    expired
}

fn spawn_cache_sweeper() -> CacheSweeper {
    let cancelled = Arc::new(AtomicBool::new(false));
    let cancelled_for_task = cancelled.clone();
    let task = tokio::spawn(async move {
        tokio::time::sleep(Duration::from_secs(CACHE_SWEEP_INITIAL_DELAY_SECS)).await;
        loop {
            if cancelled_for_task.load(Ordering::Acquire) {
                break;
            }
            let cfg = current_config();
            if let Ok(dir) = engine_dir() {
                let retention = cfg.retention_hours;
                let max_gb = cfg.max_gb;
                let _ = expire_session_torrents(&dir, retention).await;
                let cancelled_for_sweep = cancelled_for_task.clone();
                let protected = active_cache_roots();
                let _ = tokio::task::spawn_blocking(move || {
                    if CACHE_SWEEP_RUNNING
                        .compare_exchange(false, true, Ordering::AcqRel, Ordering::Acquire)
                        .is_err()
                    {
                        return;
                    }
                    let _guard = CacheSweepGuard;
                    let _ = cache_sweep::run_with_cancel(
                        &dir,
                        retention,
                        max_gb,
                        &cancelled_for_sweep,
                        &protected,
                    );
                })
                .await;
            }
            tokio::time::sleep(Duration::from_secs(CACHE_SWEEP_INTERVAL_SECS)).await;
        }
    });
    CacheSweeper { task, cancelled }
}

/// Clears old cached files while the engine isn't running (P2P turned off, or not started yet), when
/// there is no session with a sweeper of its own. Started once for the life of the app.
fn spawn_stopped_sweeper() {
    static STARTED: AtomicBool = AtomicBool::new(false);
    if STARTED.swap(true, Ordering::AcqRel) {
        return;
    }
    runtime().spawn(async {
        tokio::time::sleep(Duration::from_secs(CACHE_SWEEP_INITIAL_DELAY_SECS)).await;
        loop {
            sweep_while_stopped().await;
            tokio::time::sleep(Duration::from_secs(CACHE_SWEEP_INTERVAL_SECS)).await;
        }
    });
}

async fn sweep_while_stopped() {
    // Held throughout, so the engine can't start on files that are being deleted.
    let _transition = lifecycle().lock().await;
    if current_session().is_some() {
        return;
    }
    let Some(dir) = engine_dir().ok().filter(|dir| dir.is_dir()) else {
        return;
    };
    let cfg = current_config();
    let _ = tokio::task::spawn_blocking(move || {
        cache_sweep::run_stopped(&dir, cfg.retention_hours, cfg.max_gb)
    })
    .await;
}

async fn new_session(
    dir: &Path,
    cfg: &EngineConfig,
    full: bool,
    dht: bool,
    persist_dht: bool,
    cancellation: CancellationToken,
) -> Result<Arc<Session>, String> {
    let guard = cancellation.clone().drop_guard();
    let upload_bps = if cfg.disable_upload {
        None
    } else {
        NonZeroU32::new(cfg.upload_limit_bps)
    };
    let options = SessionOptions {
        cancellation_token: Some(cancellation),
        fastresume: true,
        persistence: Some(SessionPersistenceConfig::Json {
            folder: Some(dir.to_path_buf()),
        }),
        disable_dht: !dht,
        disable_dht_persistence: !persist_dht,
        // Mirrors p2p_android.rs: config_filename must be a FILE, not a folder.
        dht_config: persist_dht.then(|| PersistentDhtConfig {
            config_filename: Some(dir.join("dht.json")),
            dump_interval: None,
        }),
        trackers: trackers::fallback_url_set(),
        listen_port_range: full.then(|| LISTEN_PORT_RANGE),
        enable_upnp_port_forwarding: full,
        peer_opts: Some(PeerConnectionOptions {
            connect_timeout: Some(PEER_CONNECT_TIMEOUT),
            read_write_timeout: Some(PEER_READ_WRITE_TIMEOUT),
            keep_alive_interval: None,
        }),
        ratelimits: LimitsConfig {
            upload_bps,
            download_bps: None,
        },
        disable_upload: cfg.disable_upload,
        ..Default::default()
    };
    let session = Session::new_with_opts(dir.to_path_buf(), options)
        .await
        .map_err(|e| format!("{e:#}"))?;
    let _ = guard.disarm();
    Ok(session)
}

async fn pause_all_torrents(session: &Arc<Session>) {
    let handles = session.with_torrents(|torrents| {
        torrents
            .map(|(_id, handle)| handle.clone())
            .collect::<Vec<_>>()
    });
    for handle in handles {
        if handle.is_paused() {
            continue;
        }
        let _ = session.pause(&handle).await;
    }
}

fn mark_persisted_torrents_paused(dir: &Path) -> Result<usize, String> {
    let path = dir.join("session.json");
    let raw = match std::fs::read(&path) {
        Ok(raw) => raw,
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => return Ok(0),
        Err(error) => return Err(error.to_string()),
    };
    let mut value = serde_json::from_slice::<serde_json::Value>(&raw).map_err(|e| e.to_string())?;
    let Some(torrents) = value.get_mut("torrents").and_then(|v| v.as_object_mut()) else {
        return Ok(0);
    };
    let mut changed = 0usize;
    for torrent in torrents.values_mut() {
        let Some(record) = torrent.as_object_mut() else {
            continue;
        };
        if record.get("is_paused").and_then(|v| v.as_bool()) == Some(true) {
            continue;
        }
        record.insert("is_paused".to_string(), serde_json::Value::Bool(true));
        changed += 1;
    }
    if changed == 0 {
        return Ok(0);
    }
    let bytes = serde_json::to_vec(&value).map_err(|e| e.to_string())?;
    let tmp = path.with_extension("json.harbor-pause.tmp");
    std::fs::write(&tmp, bytes).map_err(|e| e.to_string())?;
    if let Err(error) = std::fs::rename(&tmp, &path) {
        let _ = std::fs::remove_file(&tmp);
        return Err(error.to_string());
    }
    Ok(changed)
}

async fn init(cancellation: CancellationToken) -> Result<(), String> {
    let cancellation = cancellation.child_token();
    let guard = cancellation.clone().drop_guard();
    std::env::set_var("DHT_QUERIES_PER_SECOND", DHT_QUERIES_PER_SECOND);
    #[cfg(unix)]
    {
        let _ = librqbit::try_increase_nofile_limit();
    }
    let cfg = current_config();
    let dir = engine_dir()?;
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let _ = mark_persisted_torrents_paused(&dir);
    let (session, dht_tier) =
        match new_session(&dir, &cfg, true, true, true, cancellation.child_token()).await {
            Ok(s) => (s, 1u8),
            Err(_) => {
                match new_session(&dir, &cfg, false, true, true, cancellation.child_token()).await {
                    Ok(s) => (s, 2u8),
                    Err(_) => {
                        match new_session(&dir, &cfg, false, true, false, cancellation.child_token())
                            .await
                        {
                            Ok(s) => (s, 3u8),
                            Err(_) => (
                                new_session(
                                    &dir,
                                    &cfg,
                                    false,
                                    false,
                                    false,
                                    cancellation.child_token(),
                                )
                                .await?,
                                4u8,
                            ),
                        }
                    }
                }
            }
        };
    pause_all_torrents(&session).await;
    let side_dht = dht_boot::build(session.cancellation_token().child_token()).await;
    let listener = TcpListener::bind(SocketAddr::from(([127, 0, 0, 1], 0)))
        .await
        .map_err(|e| e.to_string())?;
    let port = listener.local_addr().map_err(|e| e.to_string())?.port();
    let server_cancellation = session.cancellation_token().clone();
    let router = stream_route::router(session.clone());
    let server = tokio::spawn(async move {
        let _ = axum::serve(listener, router)
            .with_graceful_shutdown(server_cancellation.cancelled_owned())
            .await;
    });
    let sweeper = spawn_cache_sweeper();
    let mut st = engine().lock().unwrap();
    if let Some(old) = st.server.take() {
        old.abort();
    }
    if let Some(old) = st.sweeper.take() {
        old.cancel();
    }
    st.session = Some(session);
    st.side_dht = side_dht;
    st.port = Some(port);
    st.dht_tier = dht_tier;
    st.ready = true;
    st.last_error = None;
    st.server = Some(server);
    st.sweeper = Some(sweeper);
    let _ = guard.disarm();
    Ok(())
}

async fn ensure_session_locked() -> Result<Arc<Session>, String> {
    let cancellation = lifecycle().token()?;
    if let Some(session) = current_session() {
        return Ok(session);
    }
    lifecycle::run(cancellation.clone(), init(cancellation)).await?;
    current_session().ok_or_else(|| lifecycle::STOPPED.to_string())
}

async fn ensure_session() -> Result<Arc<Session>, String> {
    let _transition = lifecycle().lock().await;
    ensure_session_locked().await
}

fn take_session_for_stop() -> Option<Arc<Session>> {
    let mut st = engine().lock().unwrap();
    if let Some(server) = st.server.take() {
        server.abort();
    }
    if let Some(sweeper) = st.sweeper.take() {
        sweeper.cancel();
    }
    let session = st.session.take();
    if let Some(session) = &session {
        session.cancellation_token().cancel();
    }
    if let Some(dht) = st.side_dht.take() {
        dht.cancellation_token().cancel();
    }
    st.port = None;
    st.dht_tier = 0;
    st.ready = false;
    session
}

async fn stop_locked() {
    if let Some(session) = take_session_for_stop() {
        pause_all_torrents(&session).await;
        session.stop().await;
    }
}

fn status_dto() -> EngineStatusDto {
    let (port, ready, last_error, dht_tier) = {
        let st = engine().lock().unwrap();
        (st.port, st.ready, st.last_error.clone(), st.dht_tier)
    };
    let ready = ready && current_session().is_some();
    let port = ready.then_some(port).flatten();
    let active_torrents = current_session()
        .map(|s| s.with_torrents(|t| t.count()))
        .unwrap_or(0);
    let dht_nodes = current_side_dht()
        .map(|d| dht_boot::node_count(&d))
        .unwrap_or(0);
    EngineStatusDto {
        ready,
        port,
        active_torrents,
        last_error,
        dht_tier,
        dht_nodes,
    }
}

async fn seed_side_dht(magnet: &str) -> Vec<SocketAddr> {
    let Some(dht) = current_side_dht() else {
        return Vec::new();
    };
    if dht_boot::node_count(&dht) == 0 {
        return Vec::new();
    }
    dht_boot::seed_peers(&dht, magnet, 40, SIDE_DHT_SEED_BUDGET).await
}

async fn wait_while_progressing<E: std::fmt::Display>(
    init: impl std::future::Future<Output = Result<(), E>>,
    progress: impl Fn() -> u64,
    window: Duration,
) -> Result<(), String> {
    tokio::pin!(init);
    let mut checked = progress();
    loop {
        match timeout(window, &mut init).await {
            Ok(Ok(())) => return Ok(()),
            Ok(Err(error)) => return Err(format!("{error:#}")),
            Err(_) => {
                let now = progress();
                if now == checked {
                    return Err("torrent init timed out".to_string());
                }
                checked = now;
            }
        }
    }
}

async fn wait_for_torrent_initialization(
    session: &Arc<Session>,
    handle: &Arc<ManagedTorrent>,
    discard_on_failure: bool,
) -> Result<(), String> {
    let result = wait_while_progressing(
        handle.wait_until_initialized(),
        || handle.stats().progress_bytes,
        INIT_STALL_TIMEOUT,
    )
    .await;
    if result.is_err() && discard_on_failure {
        let _ = session
            .delete(TorrentIdOrHash::Hash(handle.info_hash()), true)
            .await;
    }
    result
}

async fn update_only_files_bounded(
    session: &Arc<Session>,
    handle: &Arc<ManagedTorrent>,
    only: &HashSet<usize>,
) -> Result<(), String> {
    timeout(
        Duration::from_secs(FILE_SELECTION_TIMEOUT_SECS),
        session.update_only_files(handle, only),
    )
    .await
    .map_err(|_| "torrent file selection timed out".to_string())?
    .map_err(|error| format!("{error:#}"))
}

async fn add_result_from_handle(
    session: &Arc<Session>,
    handle: Arc<ManagedTorrent>,
    already_managed: bool,
    file_idx: Option<usize>,
) -> Result<AddResult, String> {
    wait_for_torrent_initialization(session, &handle, !already_managed).await?;
    let files = handle
        .with_metadata(|m| {
            m.file_infos
                .iter()
                .enumerate()
                .map(|(idx, fi)| EngineFile::new(idx, &fi.relative_filename, fi.len))
                .collect::<Vec<_>>()
        })
        .map_err(|e| format!("{e:#}"))?;
    let narrow_idx = file_idx
        .filter(|&i| i < files.len())
        .or_else(|| files.iter().max_by_key(|f| f.length).map(|f| f.idx));
    if let Some(idx) = narrow_idx {
        let only: HashSet<usize> = HashSet::from([idx]);
        let _ = update_only_files_bounded(session, &handle, &only).await;
    }
    let port = current_port().ok_or_else(|| "engine port unavailable".to_string())?;
    Ok(AddResult {
        info_hash: format!("{:?}", handle.info_hash()),
        files,
        stream_base: format!("http://127.0.0.1:{port}/stream"),
        already_managed,
    })
}

async fn add_torrent(
    magnet: String,
    trackers_in: Vec<String>,
    file_idx: Option<usize>,
) -> Result<AddResult, String> {
    let session = ensure_session().await?;
    run_session(&session, async {
        if let Some(info_hash) = dht_boot::info_hash_from_magnet(&magnet) {
            if let Some(handle) = session.get(TorrentIdOrHash::Hash(info_hash)) {
                return add_result_from_handle(&session, handle, true, file_idx).await;
            }
        }
        let seed = seed_side_dht(&magnet).await;
        let resolved_trackers = trackers::with_fallback(trackers_in);
        let magnet = trackers::embed_into_magnet(&magnet, &resolved_trackers);
        let opts = AddTorrentOptions {
            overwrite: true,
            paused: true,
            only_files: file_idx.map(|i| vec![i]),
            trackers: Some(resolved_trackers),
            initial_peers: (!seed.is_empty()).then_some(seed),
            peer_opts: Some(PeerConnectionOptions {
                connect_timeout: Some(PEER_CONNECT_TIMEOUT),
                read_write_timeout: Some(PEER_READ_WRITE_TIMEOUT),
                keep_alive_interval: None,
            }),
            force_tracker_interval: Some(Duration::from_secs(120)),
            ..Default::default()
        };
        let added = timeout(
            Duration::from_secs(60),
            session.add_torrent(AddTorrent::from_url(magnet.as_str()), Some(opts)),
        )
        .await
        .map_err(|_| "metadata timed out: no peers reached in 60s".to_string())?
        .map_err(|e| format!("{e:#}"))?;
        let (handle, already_managed) = match added {
            AddTorrentResponse::AlreadyManaged(_, handle) => (handle, true),
            AddTorrentResponse::Added(_, handle) => (handle, false),
            AddTorrentResponse::ListOnly(_) => {
                return Err("torrent added as list-only".to_string());
            }
        };
        add_result_from_handle(&session, handle, already_managed, file_idx).await
    })
    .await
}

pub(crate) async fn ensure_added(
    session: &Arc<Session>,
    hash: &str,
    trackers_in: Vec<String>,
    file_idx: Option<usize>,
) -> Result<(String, Vec<EngineFile>), String> {
    run_session(session, async {
        let id = TorrentIdOrHash::parse(hash).map_err(|e| e.to_string())?;
        let handle = match session.get(id) {
            Some(h) => h,
            None => {
                let resolved_trackers = trackers::with_fallback(trackers_in);
                let magnet = trackers::embed_into_magnet(
                    &format!("magnet:?xt=urn:btih:{hash}"),
                    &resolved_trackers,
                );
                let seed = seed_side_dht(&magnet).await;
                let opts = AddTorrentOptions {
                    overwrite: true,
                    paused: true,
                    only_files: file_idx.map(|i| vec![i]),
                    trackers: Some(resolved_trackers),
                    initial_peers: (!seed.is_empty()).then_some(seed),
                    peer_opts: Some(PeerConnectionOptions {
                        connect_timeout: Some(PEER_CONNECT_TIMEOUT),
                        read_write_timeout: Some(PEER_READ_WRITE_TIMEOUT),
                        keep_alive_interval: None,
                    }),
                    force_tracker_interval: Some(Duration::from_secs(120)),
                    ..Default::default()
                };
                let added = timeout(
                    Duration::from_secs(60),
                    session.add_torrent(AddTorrent::from_url(magnet.as_str()), Some(opts)),
                )
                .await
                .map_err(|_| "metadata timed out: no peers reached in 60s".to_string())?
                .map_err(|e| format!("{e:#}"))?;
                let (h, already_managed) = match added {
                    AddTorrentResponse::AlreadyManaged(_, handle) => (handle, true),
                    AddTorrentResponse::Added(_, handle) => (handle, false),
                    AddTorrentResponse::ListOnly(_) => {
                        return Err("torrent added as list-only".to_string());
                    }
                };
                wait_for_torrent_initialization(session, &h, !already_managed).await?;
                h
            }
        };
        let info_hash = format!("{:?}", handle.info_hash());
        let files = handle
            .with_metadata(|m| {
                m.file_infos
                    .iter()
                    .enumerate()
                    .map(|(idx, fi)| EngineFile::new(idx, &fi.relative_filename, fi.len))
                    .collect::<Vec<_>>()
            })
            .map_err(|e| format!("{e:#}"))?;
        if let Some(idx) = file_idx.filter(|&i| i < files.len()) {
            let only: HashSet<usize> = HashSet::from([idx]);
            let _ = update_only_files_bounded(session, &handle, &only).await;
        }
        Ok((info_hash, files))
    })
    .await
}

async fn prime_range(
    handle: &Arc<ManagedTorrent>,
    file_idx: usize,
    from_end: bool,
    bytes: u64,
) -> Result<(), String> {
    let mut stream = handle
        .clone()
        .stream(file_idx)
        .map_err(|error| format!("{error:#}"))?;
    let len = stream.len();
    if len == 0 {
        return Ok(());
    }
    let (offset, want) = if from_end {
        let want = bytes.min(len);
        (len - want, want)
    } else {
        (0, bytes.min(len))
    };
    if offset > 0 {
        stream
            .seek(std::io::SeekFrom::Start(offset))
            .await
            .map_err(|error| error.to_string())?;
    }
    let mut buf = vec![0u8; PRIME_READ_BUF];
    let mut read = 0_u64;
    while read < want {
        let step = (want - read).min(PRIME_READ_BUF as u64) as usize;
        let n = stream
            .read(&mut buf[..step])
            .await
            .map_err(|error| error.to_string())?;
        if n == 0 {
            break;
        }
        read += n as u64;
    }
    Ok(())
}

fn spawn_stream_prime(handle: Arc<ManagedTorrent>, file_idx: usize) {
    tokio::spawn(async move {
        let head = prime_range(&handle, file_idx, false, PRIME_HEAD_BYTES);
        let tail = prime_range(&handle, file_idx, true, PRIME_TAIL_BYTES);
        let _ = timeout(PRIME_TIMEOUT, async move {
            let _ = tokio::join!(head, tail);
        })
        .await;
    });
}

async fn select_file(info_hash: String, file_idx: usize) -> Result<(), String> {
    let session = current_session().ok_or_else(|| "engine not ready".to_string())?;
    run_session(&session, async {
        let id = TorrentIdOrHash::parse(&info_hash).map_err(|e| e.to_string())?;
        let handle = session.get(id).ok_or_else(|| "no torrent".to_string())?;
        let only: HashSet<usize> = HashSet::from([file_idx]);
        update_only_files_bounded(&session, &handle, &only).await?;
        if handle.is_paused() {
            session
                .unpause(&handle)
                .await
                .map_err(|error| format!("{error:#}"))?;
        }
        spawn_stream_prime(handle.clone(), file_idx);
        Ok(())
    })
    .await
}

fn torrent_stats(info_hash: &str, file_idx: Option<usize>) -> Result<TorrentEngineStats, String> {
    let session = current_session().ok_or_else(|| "engine not ready".to_string())?;
    let id = TorrentIdOrHash::parse(info_hash).map_err(|e| e.to_string())?;
    let handle = session.get(id).ok_or_else(|| "no torrent".to_string())?;
    let s = handle.stats();
    let (peers, download_speed, peer_search_running) = match &s.live {
        Some(live) => (
            live.snapshot.peer_stats.live,
            (live.download_speed.mbps * 1024.0 * 1024.0) as u64,
            true,
        ),
        None => (0, 0, false),
    };
    let stream_progress = match file_idx {
        Some(i) => s.file_progress.get(i).copied().unwrap_or(s.progress_bytes),
        None => s.progress_bytes,
    };
    let stream_len = match file_idx {
        Some(i) => handle
            .with_metadata(|m| m.file_infos.get(i).map(|fi| fi.len))
            .ok()
            .flatten()
            .unwrap_or(s.total_bytes),
        None => s.total_bytes,
    };
    Ok(TorrentEngineStats {
        peers,
        unchoked: peers,
        downloaded: s.progress_bytes,
        download_speed,
        stream_progress,
        stream_len,
        peer_search_running,
        finished: s.finished,
        state: format!("{:?}", s.state),
    })
}

fn list_torrents() -> Vec<TorrentListItem> {
    let Some(session) = current_session() else {
        return Vec::new();
    };
    session.with_torrents(|torrents| {
        torrents
            .map(|(_id, handle)| {
                let s = handle.stats();
                let info_hash = format!("{:?}", handle.info_hash());
                let name = handle
                    .with_metadata(|m| {
                        m.file_infos.iter().max_by_key(|fi| fi.len).map(|fi| {
                            fi.relative_filename
                                .file_name()
                                .map(|s| s.to_string_lossy().to_string())
                                .unwrap_or_else(|| {
                                    fi.relative_filename.to_string_lossy().to_string()
                                })
                        })
                    })
                    .ok()
                    .flatten()
                    .unwrap_or_else(|| info_hash.clone());
                let download_speed = s
                    .live
                    .as_ref()
                    .map(|l| (l.download_speed.mbps * 1024.0 * 1024.0) as u64)
                    .unwrap_or(0);
                let state = format!("{:?}", s.state);
                let paused = state.contains("Paused");
                TorrentListItem {
                    info_hash,
                    name,
                    downloaded: s.progress_bytes,
                    total: s.total_bytes,
                    download_speed,
                    finished: s.finished,
                    paused,
                    state,
                }
            })
            .collect()
    })
}

// ---------------- JNI bindings (app.harbor.android.data.TorrentEngine) ----------------

fn read_str(env: &mut JNIEnv, s: &JString) -> Result<String, String> {
    env.get_string(s).map(|v| v.into()).map_err(|e| e.to_string())
}

fn return_json(env: &mut JNIEnv, result: Result<String, String>) -> jstring {
    let out = match result {
        Ok(json) => json,
        Err(e) => serde_json::json!({ "error": e }).to_string(),
    };
    env.new_string(out)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn ok_json() -> Result<String, String> {
    Ok(r#"{"ok":true}"#.to_string())
}

fn catch_json(env: &mut JNIEnv, f: impl FnOnce(&mut JNIEnv) -> Result<String, String>) -> jstring {
    let out = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| f(env)));
    match out {
        Ok(res) => return_json(env, res),
        Err(_) => return_json(env, Err("torrent engine panicked".to_string())),
    }
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_data_TorrentEngine_nativeConfigure<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    data_dir: JString<'l>,
    enabled: jboolean,
    defer_start: jboolean,
    retention_hours: jlong,
    max_gb: jlong,
    upload_limit_kbps: jint,
    disable_upload: jboolean,
) -> jstring {
    catch_json(&mut env, |env| {
        let dir = read_str(env, &data_dir)?;
        let enabled = enabled != 0;
        let defer_start = defer_start != 0;
        let disable_upload = disable_upload != 0;
        let upload_bps = if upload_limit_kbps <= 0 {
            0
        } else {
            (upload_limit_kbps as u32).saturating_mul(1024)
        };
        {
            let mut st = engine().lock().unwrap();
            st.data_dir = Some(PathBuf::from(dir));
            st.config = EngineConfig {
                retention_hours: retention_hours.max(0) as u64,
                max_gb: max_gb.max(0) as u64,
                upload_limit_bps: upload_bps,
                disable_upload: disable_upload || upload_bps == 0,
            };
        }
        spawn_stopped_sweeper();
        let change = lifecycle().request(enabled);
        if enabled {
            lifecycle().enable(change);
            if !defer_start {
                runtime().spawn(async {
                    if let Err(error) = ensure_session().await {
                        if lifecycle().is_enabled() {
                            engine().lock().unwrap().last_error = Some(error);
                        }
                    }
                });
            }
        } else {
            runtime().block_on(async {
                let _transition = lifecycle().lock().await;
                stop_locked().await;
            });
        }
        serde_json::to_string(&status_dto()).map_err(|e| e.to_string())
    })
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_data_TorrentEngine_nativeSetEnabled<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    enabled: jboolean,
) -> jstring {
    catch_json(&mut env, |_env| {
        let enabled = enabled != 0;
        runtime().block_on(async {
            let change = lifecycle().request(enabled);
            let _transition = lifecycle().lock().await;
            let has_cancelled = engine()
                .lock()
                .unwrap()
                .session
                .as_ref()
                .is_some_and(|s| s.cancellation_token().is_cancelled());
            if has_cancelled || (!enabled && lifecycle().is_current(change)) {
                stop_locked().await;
            }
            if enabled {
                lifecycle().enable(change);
            }
            if !lifecycle().is_enabled() {
                engine().lock().unwrap().last_error = None;
            }
        });
        serde_json::to_string(&status_dto()).map_err(|e| e.to_string())
    })
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_data_TorrentEngine_nativeStatus<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
) -> jstring {
    catch_json(&mut env, |_env| {
        serde_json::to_string(&status_dto()).map_err(|e| e.to_string())
    })
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_data_TorrentEngine_nativeAdd<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    magnet: JString<'l>,
    trackers_json: JString<'l>,
    file_idx: jint,
) -> jstring {
    catch_json(&mut env, |env| {
        let magnet = read_str(env, &magnet)?;
        let trackers_raw = read_str(env, &trackers_json)?;
        let trackers: Vec<String> = serde_json::from_str(&trackers_raw).unwrap_or_default();
        let file_idx = if file_idx >= 0 {
            Some(file_idx as usize)
        } else {
            None
        };
        let added = runtime().block_on(add_torrent(magnet, trackers, file_idx))?;
        serde_json::to_string(&added).map_err(|e| e.to_string())
    })
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_data_TorrentEngine_nativeSelect<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    info_hash: JString<'l>,
    file_idx: jint,
) -> jstring {
    catch_json(&mut env, |env| {
        let info_hash = read_str(env, &info_hash)?;
        if file_idx < 0 {
            return Err("invalid file index".to_string());
        }
        runtime().block_on(select_file(info_hash, file_idx as usize))?;
        ok_json()
    })
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_data_TorrentEngine_nativeStats<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    info_hash: JString<'l>,
    file_idx: jint,
) -> jstring {
    catch_json(&mut env, |env| {
        let info_hash = read_str(env, &info_hash)?;
        let file_idx = if file_idx >= 0 {
            Some(file_idx as usize)
        } else {
            None
        };
        let stats = torrent_stats(&info_hash, file_idx)?;
        serde_json::to_string(&stats).map_err(|e| e.to_string())
    })
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_data_TorrentEngine_nativeList<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
) -> jstring {
    catch_json(&mut env, |_env| {
        serde_json::to_string(&list_torrents()).map_err(|e| e.to_string())
    })
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_data_TorrentEngine_nativePause<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    info_hash: JString<'l>,
) -> jstring {
    catch_json(&mut env, |env| {
        let info_hash = read_str(env, &info_hash)?;
        runtime().block_on(async {
            let session = current_session().ok_or_else(|| "engine not ready".to_string())?;
            let id = TorrentIdOrHash::parse(&info_hash).map_err(|e| e.to_string())?;
            let handle = session.get(id).ok_or_else(|| "no torrent".to_string())?;
            session.pause(&handle).await.map_err(|e| format!("{e:#}"))?;
            Ok::<(), String>(())
        })?;
        ok_json()
    })
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_data_TorrentEngine_nativeResume<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    info_hash: JString<'l>,
) -> jstring {
    catch_json(&mut env, |env| {
        let info_hash = read_str(env, &info_hash)?;
        runtime().block_on(async {
            let session = current_session().ok_or_else(|| "engine not ready".to_string())?;
            run_session(&session, async {
                let id = TorrentIdOrHash::parse(&info_hash).map_err(|e| e.to_string())?;
                let handle = session.get(id).ok_or_else(|| "no torrent".to_string())?;
                session
                    .unpause(&handle)
                    .await
                    .map_err(|e| format!("{e:#}"))?;
                Ok(())
            })
            .await
        })?;
        ok_json()
    })
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_data_TorrentEngine_nativeRemove<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    info_hash: JString<'l>,
    delete_files: jboolean,
) -> jstring {
    catch_json(&mut env, |env| {
        let info_hash = read_str(env, &info_hash)?;
        let delete_files = delete_files != 0;
        runtime().block_on(async {
            let session = current_session().ok_or_else(|| "engine not ready".to_string())?;
            let id = TorrentIdOrHash::parse(&info_hash).map_err(|e| e.to_string())?;
            session
                .delete(id, delete_files)
                .await
                .map_err(|e| format!("{e:#}"))?;
            Ok::<(), String>(())
        })?;
        ok_json()
    })
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_data_TorrentEngine_nativeSetOptions<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    retention_hours: jlong,
    max_gb: jlong,
    upload_limit_kbps: jint,
    disable_upload: jboolean,
    restart: jboolean,
) -> jstring {
    catch_json(&mut env, |_env| {
        let disable_upload = disable_upload != 0;
        let restart = restart != 0;
        let upload_bps = if upload_limit_kbps <= 0 {
            0
        } else {
            (upload_limit_kbps as u32).saturating_mul(1024)
        };
        runtime().block_on(async {
            let _transition = lifecycle().lock().await;
            {
                let mut st = engine().lock().unwrap();
                st.config = EngineConfig {
                    retention_hours: retention_hours.max(0) as u64,
                    max_gb: max_gb.max(0) as u64,
                    upload_limit_bps: upload_bps,
                    disable_upload: disable_upload || upload_bps == 0,
                };
            }
            if restart {
                stop_locked().await;
                tokio::time::sleep(Duration::from_millis(600)).await;
                if lifecycle().is_enabled() {
                    if let Err(error) = ensure_session_locked().await {
                        engine().lock().unwrap().last_error = Some(error);
                    }
                }
            }
        });
        serde_json::to_string(&status_dto()).map_err(|e| e.to_string())
    })
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_data_TorrentEngine_nativeRestart<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
) -> jstring {
    catch_json(&mut env, |_env| {
        runtime().block_on(async {
            let _transition = lifecycle().lock().await;
            stop_locked().await;
            if lifecycle().is_enabled() {
                tokio::time::sleep(Duration::from_millis(600)).await;
                if lifecycle().is_enabled() {
                    ensure_session_locked().await?;
                }
            }
            Ok::<(), String>(())
        })?;
        serde_json::to_string(&status_dto()).map_err(|e| e.to_string())
    })
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_data_TorrentEngine_nativeHardReset<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
) -> jstring {
    catch_json(&mut env, |_env| {
        runtime().block_on(async {
            let _transition = lifecycle().lock().await;
            stop_locked().await;
            tokio::time::sleep(Duration::from_millis(800)).await;
            if let Ok(dir) = engine_dir() {
                let _ = std::fs::remove_dir_all(&dir);
            }
            engine().lock().unwrap().last_error = None;
            if lifecycle().is_enabled() {
                ensure_session_locked().await?;
            }
            Ok::<(), String>(())
        })?;
        serde_json::to_string(&status_dto()).map_err(|e| e.to_string())
    })
}

#[no_mangle]
pub extern "system" fn Java_app_harbor_android_data_TorrentEngine_nativeStop<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
) -> jstring {
    catch_json(&mut env, |_env| {
        runtime().block_on(async {
            lifecycle().request(false);
            let _transition = lifecycle().lock().await;
            stop_locked().await;
        });
        ok_json()
    })
}
