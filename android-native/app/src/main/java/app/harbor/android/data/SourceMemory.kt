package app.harbor.android.data

/**
 * The source lists of the last few titles, as Harbor PC's picker-cache keeps them: the player's Sources
 * menu opens with what the sources page found, however long ago playback started, instead of asking every
 * addon, plugin and debrid library again.
 */
object SourceMemory {
    /** [complete] false: the search was left before every addon had answered. */
    class Entry internal constructor(val list: List<RankedStream>, val complete: Boolean, internal val asked: Any)

    private val kept = object : LinkedHashMap<String, Entry>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > if (app.harbor.android.perf.Perf.tier == app.harbor.android.perf.DeviceTier.LOW) 2 else 8
    }

    /** Another addon, debrid account or child's profile finds other sources. */
    private fun asked(addons: List<Addon>, accounts: List<DebridAccount>): Any =
        listOf(addons.map { it.transportUrl }, accounts, KidsFilter.activeKidKey, KidsFilter.activeKid)

    fun keep(type: String, id: String, addons: List<Addon>, accounts: List<DebridAccount>, list: List<RankedStream>, complete: Boolean) {
        if (list.isEmpty()) return
        val asked = asked(addons, accounts)
        synchronized(kept) {
            // Half of a new search doesn't take the place of a whole one.
            if (!complete && kept["$type|$id"]?.let { it.complete && it.asked == asked } == true) return
            kept["$type|$id"] = Entry(list, complete, asked)
        }
    }

    fun of(type: String, id: String, addons: List<Addon>, accounts: List<DebridAccount>): Entry? {
        val asked = asked(addons, accounts)
        return synchronized(kept) { kept["$type|$id"] }?.takeIf { it.asked == asked }
    }

    internal fun clear() = synchronized(kept) { kept.clear() }
}
