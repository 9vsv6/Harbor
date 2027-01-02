package app.harbor.android.data

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap

/**
 * What a poster card needs that a row doesn't always carry, as Harbor PC's pick-card: the IMDb id of a
 * TMDB title (tmdbImdbId) and the IMDb score from Cinemeta when the row has none (useCinemetaRating).
 * Both cached for the run; a few lookups at a time.
 */
object CardIds {
    private val ids = ConcurrentHashMap<String, String>()
    /** Every read goes through here, so no look misses a pair that is saved but not read yet (see [ensureLoaded]). */
    private val imdb: ConcurrentHashMap<String, String> get() { ensureLoaded(); return ids }
    private val rating = ConcurrentHashMap<String, String>()
    private val gate = Semaphore(4)

    private var kept: android.content.SharedPreferences? = null

    /** The pairs of your own saved titles outlive the app, so a TMDB title and its IMDb twin stay one. */
    fun init(context: android.content.Context) {
        kept = context.getSharedPreferences("harbor-card-ids", android.content.Context.MODE_PRIVATE)
        // Read off the main thread at launch; a card that asks sooner waits for it.
        Thread({ ensureLoaded() }, "harbor-card-ids").apply { isDaemon = true }.start()
    }

    @Volatile private var loaded = false

    private fun ensureLoaded() {
        if (loaded) return
        val saved = kept ?: return
        synchronized(ids) {
            if (loaded) return
            saved.all.forEach { (id, tt) -> (tt as? String)?.let { ids[id] = it } }
            loaded = true
        }
    }

    /** Learns the IMDb ids of [saved] titles that have none yet. True when there was something new. */
    suspend fun learn(saved: List<Meta>, tmdbKey: String?): Boolean {
        val found = saved.filter { it.id.startsWith("tmdb:") && kept?.contains(it.id) != true }.mapNotNull { meta -> imdbFor(meta, tmdbKey)?.let { meta.id to it } }
        if (found.isEmpty()) return false
        kept?.edit()?.apply { found.forEach { (id, tt) -> putString(id, tt) } }?.apply()
        return true
    }

    /** Grows with each id learned: [knownImdb] can only answer differently once it has. */
    val learned: Int get() = imdb.size

    fun knownImdb(meta: Meta): String? =
        meta.id.substringBefore(':').takeIf { it.startsWith("tt") } ?: imdb[meta.id]?.ifEmpty { null }

    /** The title's IMDb id: its own, or a TMDB title's through TMDB (needs the key). */
    suspend fun imdbFor(meta: Meta, tmdbKey: String?): String? {
        knownImdb(meta)?.let { return it }
        if (!meta.id.startsWith("tmdb:") || tmdbKey.isNullOrBlank() || imdb.containsKey(meta.id)) return null
        // No answer isn't "it has none": the next look asks again.
        val found = gate.withPermit { runCatching { Tmdb.imdbId(tmdbKey, meta) }.getOrElse { return null } }
        imdb[meta.id] = found.orEmpty()
        return found
    }

    fun knownRating(tt: String): String? = rating[tt]?.ifEmpty { null }

    /** Cinemeta's IMDb score for a title. */
    suspend fun cinemetaRating(tt: String, type: String): String? {
        rating[tt]?.let { return it.ifEmpty { null } }
        val value = gate.withPermit {
            runCatching {
                val kind = if (type == "series") "series" else "movie"
                // A series' full entry (every episode) can be large: parsed off the main thread, which
                // is where a poster tile's LaunchedEffect resumes.
                val meta = Net.parseObject(Net.get("https://v3-cinemeta.strem.io/meta/$kind/$tt.json"))["meta"] as? JsonObject
                meta?.get("imdbRating")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() && it != "0" }
            }.getOrNull()
        }
        rating[tt] = value.orEmpty()
        return value
    }
}
