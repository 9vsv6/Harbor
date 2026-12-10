//! Mirrors PC's `src-tauri/src/torrent_engine/lifecycle.rs`.

use std::future::Future;
use std::sync::Mutex;

use tokio::sync::{Mutex as AsyncMutex, MutexGuard};
use tokio_util::sync::CancellationToken;

pub const DISABLED: &str = "torrents disabled in settings";
pub const STOPPED: &str = "torrent engine stopped";

#[derive(Clone, Copy)]
pub struct Change {
    revision: u64,
    enabled: bool,
}

struct Policy {
    enabled: bool,
    desired: bool,
    revision: u64,
    cancellation: CancellationToken,
}

pub struct Lifecycle {
    policy: Mutex<Policy>,
    transition: AsyncMutex<()>,
}

impl Lifecycle {
    pub fn new(enabled: bool) -> Self {
        let cancellation = CancellationToken::new();
        if !enabled {
            cancellation.cancel();
        }
        Self {
            policy: Mutex::new(Policy {
                enabled,
                desired: enabled,
                revision: 0,
                cancellation,
            }),
            transition: AsyncMutex::new(()),
        }
    }

    pub async fn lock(&self) -> MutexGuard<'_, ()> {
        self.transition.lock().await
    }

    pub fn is_enabled(&self) -> bool {
        self.policy.lock().unwrap().enabled
    }

    pub fn request(&self, enabled: bool) -> Change {
        let mut policy = self.policy.lock().unwrap();
        policy.revision += 1;
        policy.desired = enabled;
        if !enabled {
            policy.enabled = false;
            policy.cancellation.cancel();
        }
        Change {
            revision: policy.revision,
            enabled,
        }
    }

    pub fn is_current(&self, change: Change) -> bool {
        let policy = self.policy.lock().unwrap();
        policy.revision == change.revision && policy.desired == change.enabled
    }

    pub fn enable(&self, change: Change) -> bool {
        let mut policy = self.policy.lock().unwrap();
        if !change.enabled || policy.revision != change.revision || !policy.desired {
            return false;
        }
        if !policy.enabled {
            policy.cancellation = CancellationToken::new();
            policy.enabled = true;
        }
        true
    }

    pub fn token(&self) -> Result<CancellationToken, String> {
        let policy = self.policy.lock().unwrap();
        if !policy.enabled || policy.cancellation.is_cancelled() {
            return Err(DISABLED.to_string());
        }
        Ok(policy.cancellation.clone())
    }
}

pub async fn run<T>(
    cancellation: CancellationToken,
    future: impl Future<Output = Result<T, String>>,
) -> Result<T, String> {
    tokio::select! {
        biased;
        _ = cancellation.cancelled() => Err(STOPPED.to_string()),
        result = future => {
            if cancellation.is_cancelled() {
                Err(STOPPED.to_string())
            } else {
                result
            }
        },
    }
}
