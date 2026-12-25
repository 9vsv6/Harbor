package app.harbor.android.data

import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * "Stay on one source for a season" (PC lib/season-lock.ts): the source you picked is the one tried
 * first for the season's other episodes, even after an episode had to start from another one. It is let
 * go once it loses the automatic start on a second, different episode.
 */
internal class SeasonSources(private val prefs: SharedPreferences, private val profile: () -> String) {
    @Serializable
    data class Kept(val ref: Playback.SourceRef, val savedAt: Long, val lostOn: String? = null)

    private fun key(metaId: String, videoId: String) = "${profile()}|$metaId|${seasonOf(videoId)}"

    fun get(metaId: String, videoId: String, now: Long = System.currentTimeMillis()): Playback.SourceRef? = read(metaId, videoId, now)?.ref

    private fun read(metaId: String, videoId: String, now: Long): Kept? =
        prefs.getString(key(metaId, videoId), null)?.let { runCatching { Json.decodeFromString(Kept.serializer(), it) }.getOrNull() }
            ?.takeIf { now - it.savedAt < TTL_MS }

    private fun write(metaId: String, videoId: String, kept: Kept?) {
        val edit = prefs.edit()
        if (kept == null) edit.remove(key(metaId, videoId)) else edit.putString(key(metaId, videoId), Json.encodeToString(Kept.serializer(), kept))
        val all = prefs.all
        if (all.size > MAX) all.entries.sortedBy { (_, v) -> runCatching { Json.decodeFromString(Kept.serializer(), v as String).savedAt }.getOrDefault(0) }
            .take(all.size - MAX).forEach { edit.remove(it.key) }
        edit.apply()
    }

    /** You chose this source for an episode. */
    fun picked(metaId: String, videoId: String, played: Playback.SourceRef, now: Long = System.currentTimeMillis()) {
        if (seasonOf(videoId) != null) write(metaId, videoId, Kept(played, now))
    }

    /** An episode started by itself from [played]. */
    fun started(metaId: String, videoId: String, played: Playback.SourceRef, now: Long = System.currentTimeMillis()) {
        if (seasonOf(videoId) == null) return
        write(metaId, videoId, afterStart(read(metaId, videoId, now), videoId, played, now))
    }

    companion object {
        private const val TTL_MS = 120L * 24 * 3600_000
        private const val MAX = 300
        private val anime = Regex("^(?:kitsu|mal|anilist|anidb):")

        /** "tt1:2:5" is season 2; an anime entry is one run of episodes; a film has none. */
        fun seasonOf(videoId: String): String? {
            val parts = videoId.split(':')
            if (anime.containsMatchIn(videoId)) return "all".takeIf { parts.size >= 3 }
            return parts.takeIf { it.size >= 3 }?.let { "s${it[it.size - 2]}" }
        }

        fun same(a: Playback.SourceRef, b: Playback.SourceRef): Boolean {
            fun eq(x: String?, y: String?) = !x.isNullOrBlank() && x == y
            if (a.resolution > 0 && b.resolution > 0 && a.resolution != b.resolution) return false
            if (eq(a.infoHash, b.infoHash) || eq(a.bingeGroup, b.bingeGroup)) return true
            if (a.addonId != b.addonId) return false
            return eq(a.releaseGroup, b.releaseGroup) || (a.releaseGroup == null && b.releaseGroup == null && eq(a.streamKey, b.streamKey))
        }

        fun afterStart(kept: Kept?, videoId: String, played: Playback.SourceRef, now: Long): Kept? = when {
            kept == null -> Kept(played, now)
            same(kept.ref, played) -> kept.copy(savedAt = now)
            kept.lostOn != null && kept.lostOn != videoId -> Kept(played, now)
            else -> kept.copy(lostOn = videoId)
        }
    }
}
