package app.harbor.android.data

/**
 * Cards removed from Continue watching (PC cw-dismiss.ts). A removal covers the whole title until it is
 * watched again after it, so its next episode, or another service's copy, doesn't bring it straight back.
 *
 * Saved as "id@#time". Older entries, "id@videoId", still hide just that episode.
 */
internal class CwDismissals(private val saved: Set<String>) {
    private val times: Map<String, Long> = HashMap<String, Long>().apply {
        for (entry in saved) {
            val at = entry.lastIndexOf(MARK).takeIf { it > 0 } ?: continue
            val time = entry.substring(at + MARK.length).toLongOrNull() ?: continue
            merge(entry.substring(0, at), time, ::maxOf)
        }
    }

    fun hides(item: CwItem): Boolean {
        if (saved.isEmpty()) return false
        if ("${item.meta.id}@${item.videoId}" in saved) return true
        if (times.isEmpty()) return false
        val at = (item.altIds + item.meta.id).mapNotNull(times::get).maxOrNull() ?: return false
        return item.updatedAt <= at
    }

    companion object {
        private const val MARK = "@#"
        private const val KEEP = 400
        /** How far ahead of this device a service's clock is believed. */
        private const val CLOCK_SLACK_MS = 26L * 3600_000

        fun add(saved: Set<String>, card: CwItem, now: Long): Set<String> {
            val parts = card.members + card
            val ids = parts.flatMap { it.altIds + it.meta.id }.toSet()
            // A copy stamped slightly in the future is the one being removed, not a newer watch.
            val time = maxOf(now, parts.maxOf { it.updatedAt }.coerceAtMost(now + CLOCK_SLACK_MS))
            val rest = saved.filterNot { entry -> entry.contains(MARK) && entry.substringBeforeLast(MARK) in ids }
            return (rest + ids.map { "$it$MARK$time" }).takeLast(KEEP).toSet()
        }
    }
}
