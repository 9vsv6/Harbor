package app.harbor.android.data.notifications

import app.harbor.android.data.Net
import kotlinx.serialization.Serializable

/** Decides which episodes are news: each is told once, and only if it aired after its show was first seen here. */
internal object EpisodeNews {
    data class Released(val id: String, val showId: String, val at: Long)

    @Serializable
    data class Log(
        /** When each show was first looked at: what aired before that is not news. */
        val since: Map<String, Long> = emptyMap(),
        /** Episodes already told, by when they aired. */
        val told: Map<String, Long> = emptyMap(),
    )

    /** An episode older than this is left out, however late its date appeared. */
    const val WINDOW_MS = 3 * 86_400_000L
    private const val KEEP_TOLD_MS = 30 * 86_400_000L
    private const val MAX_SHOWS = 1000

    fun step(log: Log, shows: Set<String>, released: List<Released>, now: Long): Pair<Log, List<Released>> {
        // Shows are kept while missing: a library that didn't load must not start them over.
        val since = log.since + shows.filter { it !in log.since }.associateWith { now }
        val kept = if (since.size <= MAX_SHOWS) since else since.entries
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.key in shows }.thenByDescending { it.value })
            .take(MAX_SHOWS).associate { it.key to it.value }
        val fresh = released.distinctBy { it.id }.filter { e ->
            val from = since[e.showId]
            from != null && e.at > from && e.at <= now && e.at > now - WINDOW_MS && e.id !in log.told
        }
        val told = (log.told + fresh.associate { it.id to it.at }).filterValues { it > now - KEEP_TOLD_MS }
        return Log(kept, told) to fresh
    }
}

/** What Harbor's server had last time, per source; a source's first answer is only remembered. */
internal object SocialNews {
    @Serializable
    data class Log(val seen: Map<String, List<String>> = emptyMap())

    private const val MAX_SEEN = 500

    fun step(log: Log, source: String, keys: List<String>): Pair<Log, Set<String>> {
        val before = log.seen[source]
        val next = Log(log.seen + (source to (keys + before.orEmpty()).distinct().take(maxOf(MAX_SEEN, keys.size))))
        return next to if (before == null) emptySet() else keys.toSet() - before.toSet()
    }

    /** Starts a source over, so turning it back on doesn't tell what came in between. */
    fun forget(log: Log, source: String) = Log(log.seen - source)
}

/** Where a tapped notification leads. It travels in the intent, so what comes back is checked. */
@Serializable
internal data class NotificationTarget(
    val page: String,
    /** The profile it was for: another profile's messages are not opened. */
    val profile: String,
    val id: String? = null,
    val type: String? = null,
    val name: String? = null,
    val poster: String? = null,
) {
    fun encode(): String = Net.json.encodeToString(serializer(), this)

    companion object {
        const val TITLE = "title"
        const val CHAT = "chat"
        const val BELL = "bell"
        const val UPDATE = "update"
        private const val MAX_LENGTH = 4096

        fun decode(value: String?): NotificationTarget? {
            if (value == null || value.length > MAX_LENGTH) return null
            val target = runCatching { Net.json.decodeFromString(serializer(), value) }.getOrNull() ?: return null
            return target.takeIf {
                when (it.page) {
                    TITLE -> !it.id.isNullOrBlank() && it.type in listOf("movie", "series")
                    CHAT -> !it.id.isNullOrBlank()
                    BELL, UPDATE -> true
                    else -> false
                }
            }
        }
    }
}
