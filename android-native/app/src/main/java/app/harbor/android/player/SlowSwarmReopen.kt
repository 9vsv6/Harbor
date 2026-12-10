package app.harbor.android.player

import app.harbor.android.data.TorrentEngine

/**
 * Keeps reopening a manually picked local P2P torrent after startup timeouts while THAT selected
 * file keeps gaining bytes, within a fixed budget. Other files in the same torrent do not count.
 *
 * Mirrors PC's `src/views/player/hooks/use-auto-retry.ts` (commits `f63fb0316` and `d1e258c08`,
 * merged in `a64cdf7ea`).
 */
internal class SlowSwarmReopen {
    companion object {
        /**
         * The local torrent HTTP server fails a cold request after 12 s without a first byte
         * (`stream_route.rs:FIRST_BYTE_WAIT`). An error sooner than 10 s after the last open is
         * not that timeout, so it falls through to normal error handling.
         */
        const val ENGINE_LOAD_ERROR_GRACE_MS = 10_000L

        /** About ten engine timeouts: a slow swarm can take ~15 s per piece to reach a usable header. */
        const val ENGINE_REOPEN_BUDGET_MS = 120_000L
    }

    private var urlAtMs = 0L
    private var reopenedAtMs = 0L
    private var reopenedProgressBytes = 0L
    private var isLocalP2p = false
    private var instantPlay = false

    fun reset(url: String, instantPlay: Boolean, nowMs: Long = System.currentTimeMillis()) {
        isLocalP2p = TorrentEngine.isLocalEngineUrl(url)
        this.instantPlay = instantPlay
        urlAtMs = nowMs
        reopenedAtMs = 0L
        reopenedProgressBytes = 0L
    }

    /**
     * Returns true when the player should reopen the same local torrent URL instead of giving up.
     *
     * @param fileProgressBytes Strictly the selected file's `streamProgress` (not total torrent
     *   `downloaded` or `downloadSpeed`, so progress in other files of a multi-file pack never
     *   extends the budget).
     * @param engineFailure True when the engine itself is unreachable / reported an error.
     */
    fun shouldReopen(
        fileProgressBytes: Long,
        engineFailure: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!isLocalP2p || engineFailure || instantPlay) return false
        if (nowMs - urlAtMs >= ENGINE_REOPEN_BUDGET_MS) return false
        if (nowMs - maxOf(urlAtMs, reopenedAtMs) < ENGINE_LOAD_ERROR_GRACE_MS) return false
        if (fileProgressBytes <= reopenedProgressBytes) return false
        reopenedAtMs = nowMs
        reopenedProgressBytes = fileProgressBytes
        return true
    }
}
