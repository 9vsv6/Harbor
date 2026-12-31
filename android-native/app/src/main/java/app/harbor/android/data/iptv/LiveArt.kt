package app.harbor.android.data.iptv

import android.content.Context
import app.harbor.android.data.Net
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.net.URLEncoder

/** A film's or series' artwork for what a channel is showing; all empty when nothing matched. */
@Serializable
data class LiveArtwork(val id: String? = null, val type: String? = null, val name: String? = null, val poster: String? = null, val background: String? = null, val at: Long = 0)

/** Harbor PC's channel-hydration.ts: a programme's title looked up in Cinemeta, an exact match only, kept for a week. */
object LiveArt {
    private const val TTL_MS = 7 * 24 * 60 * 60_000L
    private const val MAX = 3000
    private val BRANDS = setOf(
        "discovery", "paramount", "legend", "history", "national", "geographic", "cinema", "cinemax", "showtime", "starz", "bravo", "syfy", "universal",
        "disney", "nickelodeon", "cartoon", "comedy", "drama", "action", "family", "kids", "movies", "movie", "series", "hits", "classics", "westerns",
        "horror", "thriller", "romance", "documentary", "entertainment", "max", "epic", "pluto", "peacock", "crackle", "tubi", "roku", "fandango",
    )
    private val ser = MapSerializer(String.serializer(), LiveArtwork.serializer())
    private val kept = LinkedHashMap<String, LiveArtwork>(64, 0.75f, true)
    private val lock = Mutex()
    private val asking = Semaphore(3)
    private var file: File? = null
    private var savedAt = 0L

    private suspend fun ready(context: Context) = lock.withLock {
        if (file != null) return@withLock
        val f = File(context.cacheDir, "iptv/art.json")
        runCatching { Net.json.decodeFromString(ser, f.readText()) }.getOrNull()?.let { saved ->
            val now = System.currentTimeMillis()
            synchronized(kept) { saved.forEach { (k, v) -> if (now - v.at < TTL_MS) kept[k] = v } }
        }
        file = f
    }

    private fun worthAsking(query: String): Boolean {
        val words = query.split(' ').filter { it.isNotEmpty() }
        return query.length >= 4 && !(words.size == 1 && (query.length < 8 || query in BRANDS)) && !words.all { it in BRANDS }
    }

    /** [title] is a programme's title or the channel's name. Null when there's nothing to show for it. */
    suspend fun find(context: Context, title: String): LiveArtwork? = withContext(Dispatchers.IO) {
        val query = IptvLogic.titleFromName(title)?.first?.lowercase()?.trim() ?: return@withContext null
        if (!worthAsking(query)) return@withContext null
        ready(context)
        synchronized(kept) { kept[query] }?.let { return@withContext it.takeIf { a -> a.id != null } }
        asking.withPermit {
            synchronized(kept) { kept[query] }?.let { return@withPermit it.takeIf { a -> a.id != null } }
            val found = try { look(query) } catch (e: CancellationException) { throw e } catch (_: Exception) { return@withPermit null }
            val art = (found ?: LiveArtwork()).copy(at = System.currentTimeMillis())
            synchronized(kept) { kept[query] = art; while (kept.size > MAX) kept.remove(kept.keys.first()) }
            save()
            art.takeIf { it.id != null }
        }
    }

    private suspend fun look(query: String): LiveArtwork? {
        for (type in listOf("series", "movie")) {
            val body = Net.parseObject(Net.get("https://v3-cinemeta.strem.io/catalog/$type/top/search=${URLEncoder.encode(query, "UTF-8").replace("+", "%20")}.json"))
            val match = (body["metas"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.firstOrNull { it.text("name")?.lowercase()?.trim() == query } ?: continue
            val id = match.text("id") ?: continue
            return LiveArtwork(id, type, match.text("name"), match.text("poster"), match.text("background") ?: "https://images.metahub.space/background/medium/$id/img")
        }
        return null
    }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.ifBlank { null }

    private suspend fun save() = lock.withLock {
        val now = System.currentTimeMillis()
        if (now - savedAt < 5_000) return@withLock
        savedAt = now
        val all = synchronized(kept) { LinkedHashMap(kept) }
        runCatching { file?.apply { parentFile?.mkdirs(); writeText(Net.json.encodeToString(ser, all)) } }
    }
}
