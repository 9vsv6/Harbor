package app.harbor.android.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable

/**
 * Cards' TMDB title and poster in your languages, kept between launches as Harbor PC keeps its
 * TMDB lookups in local storage. Without it every poster was looked up again on each launch and
 * swapped in moments after the card showed. Entries are refreshed after a week.
 */
object CardLocalStore {
    private const val PREFS = "harbor_card_local"
    private const val TTL_MS = 7L * 24 * 60 * 60 * 1000
    private const val MAX = 4000

    @Serializable
    private data class Entry(val t: String? = null, val p: String? = null, val at: Long = 0)

    @Volatile private var prefs: SharedPreferences? = null
    private val memory = java.util.concurrent.ConcurrentHashMap<String, Entry>()
    @Volatile private var loaded = false

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Read and decoded off the main thread at launch; the first poster drawn would otherwise do it.
        Thread({ load() }, "harbor-card-local").apply { isDaemon = true }.start()
    }

    private fun load() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val now = System.currentTimeMillis()
            prefs?.all?.forEach { (key, raw) ->
                val entry = (raw as? String)?.let { runCatching { Net.json.decodeFromString(Entry.serializer(), it) }.getOrNull() }
                if (entry != null && now - entry.at < TTL_MS) memory[key] = entry
            }
            loaded = true
        }
    }

    fun get(key: String): Pair<String?, String?>? {
        load()
        val entry = memory[key] ?: return null
        if (System.currentTimeMillis() - entry.at >= TTL_MS) return null
        return entry.t to entry.p
    }

    fun put(key: String, value: Pair<String?, String?>) {
        load()
        val entry = Entry(value.first, value.second, System.currentTimeMillis())
        memory[key] = entry
        val store = prefs ?: return
        val edit = store.edit().putString(key, Net.json.encodeToString(Entry.serializer(), entry))
        // Oldest entries go first once the store is full.
        if (memory.size > MAX) {
            memory.entries.sortedBy { it.value.at }.take(memory.size - MAX).forEach { (old, _) ->
                memory.remove(old); edit.remove(old)
            }
        }
        edit.apply()
    }
}
