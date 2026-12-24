package app.harbor.android.data

import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Simkl community scores for poster cards, as Harbor PC (lib/simkl/ratings.ts): every card on screen
 * asks, and the asks are gathered for 60 ms and sent as one request to Harbor's ratings proxy, at most
 * 120 titles a time. No key needed.
 */
object SimklCards {
    private const val PROXY = "https://harborcommunity.site/api/simkl/ratings"
    private const val MAX_BATCH = 120

    /** spec ("imdb:tt…") → score; a title Simkl has no score for is cached as NaN. */
    private val cache = ConcurrentHashMap<String, Double>()
    private val pending = LinkedHashMap<String, MutableList<CompletableDeferred<Double?>>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundFailures)
    private var scheduled = false

    fun cached(imdb: String): Double? = cache["imdb:${imdb.lowercase()}"]?.takeUnless { it.isNaN() }

    suspend fun score(imdb: String): Double? {
        val spec = "imdb:${imdb.lowercase()}"
        cache[spec]?.let { return it.takeUnless(Double::isNaN) }
        val wait = CompletableDeferred<Double?>()
        synchronized(pending) {
            pending.getOrPut(spec) { mutableListOf() } += wait
            if (!scheduled) {
                scheduled = true
                scope.launch { delay(60); flush() }
            }
        }
        return wait.await()
    }

    private suspend fun flush() {
        val batch = synchronized(pending) {
            val specs = pending.keys.take(MAX_BATCH)
            val taken = specs.map { it to pending.remove(it).orEmpty() }
            scheduled = pending.isNotEmpty()
            if (scheduled) scope.launch { delay(60); flush() }
            taken
        }
        if (batch.isEmpty()) return
        val ratings = runCatching {
            val body = Net.get("$PROXY?ids=${Uri.encode(batch.joinToString(",") { it.first })}")
            Net.json.parseToJsonElement(body).jsonObject["ratings"]?.jsonObject
        }.getOrNull()
        for ((spec, waits) in batch) {
            val value = runCatching { ratings?.get(spec)?.jsonObject?.get("rating")?.jsonPrimitive?.doubleOrNull }.getOrNull()
            // A failed request isn't remembered, so the card asks again next time.
            if (ratings != null) cache[spec] = value ?: Double.NaN
            waits.forEach { it.complete(value) }
        }
    }
}

internal enum class SimklListKind(val apiName: String, val label: String, val detailPath: String) {
    Movies("movies", "Movies", "movies"),
    Shows("shows", "TV Shows", "tv"),
    Anime("anime", "Anime", "anime");

    val statuses: List<SimklListStatus> get() = when (this) {
        Movies -> listOf(SimklListStatus.Plan, SimklListStatus.Completed, SimklListStatus.Dropped)
        else -> SimklListStatus.entries
    }
}

internal enum class SimklListStatus(val apiName: String, val label: String) {
    Watching("watching", "Watching"),
    Plan("plantowatch", "Plan to Watch"),
    Completed("completed", "Completed"),
    Hold("hold", "On Hold"),
    Dropped("dropped", "Dropped"),
}

internal data class SimklListIds(
    val simkl: Long?,
    val imdb: String?,
    val tmdb: Long?,
    val kitsu: Long?,
    val mal: Long?,
    val anilist: Long?,
    val anidb: Long?,
) {
    val isAnime: Boolean get() = kitsu != null || mal != null || anilist != null || anidb != null

    fun playableId(movie: Boolean, anime: Boolean): String? {
        val tmdbId = tmdb?.let { "tmdb:${if (movie) "movie" else "tv"}:$it" }
        return if (anime) kitsu?.let { "kitsu:$it" } ?: imdb ?: mal?.let { "mal:$it" } ?: anilist?.let { "anilist:$it" } ?: tmdbId
        else imdb ?: tmdbId
    }

    companion object {
        fun read(json: JsonObject?): SimklListIds {
            fun positive(key: String) = json?.text(key)?.toLongOrNull()?.takeIf { it > 0 }
            return SimklListIds(
                positive("simkl") ?: positive("simkl_id"),
                json?.text("imdb")?.takeIf { it.matches(imdbPattern) },
                positive("tmdb"), positive("kitsu"), positive("mal"), positive("anilist"), positive("anidb"),
            )
        }

        private val imdbPattern = Regex("tt[0-9]+")
    }
}

internal data class SimklListEntry(
    val kind: SimklListKind,
    val movie: Boolean,
    val ids: SimklListIds,
    val title: String,
    val year: Int?,
    val status: SimklListStatus,
    val at: Instant?,
    val poster: String?,
) {
    val isAnime: Boolean get() = kind == SimklListKind.Anime || ids.isAnime
    val section: SimklListKind get() = if (isAnime) SimklListKind.Anime else kind
    val id: String? get() = ids.simkl?.let { "simkl:$it" } ?: ids.playableId(movie, isAnime)

    fun meta(): Meta? {
        val id = (if (isAnime) id else ids.playableId(movie, false) ?: id) ?: return null
        return Meta(id, if (movie) "movie" else "series", title.ifBlank { "Unknown Title" },
            poster = poster ?: ids.imdb?.let { "https://images.metahub.space/poster/medium/$it/img" },
            releaseInfo = year?.toString())
    }
}

internal data class SimklLibraryCard(val key: String, val meta: Meta, val at: Instant?)

internal class SimklAnimeFranchise(val key: String, entries: List<SimklListEntry>) {
    val entries = entries.sortedBy { it.year ?: Int.MAX_VALUE }
    private val years = this.entries.mapNotNull { it.year }
    val name = this.entries.filter { it.title.isNotBlank() }.minByOrNull { it.title.length }?.title ?: "Unknown Title"
    val statuses = this.entries.mapTo(mutableSetOf()) { it.status }

    fun card(home: Boolean = false): SimklLibraryCard? {
        val representative = entries.filter { it.status == SimklListStatus.Watching }.maxByOrNull { it.at ?: Instant.MIN }
            ?: entries.first()
        val meta = representative.meta() ?: return null
        val start = years.firstOrNull()
        val end = years.lastOrNull()
        val release = if (!home && start != end) "$start-$end" else start?.toString()
        return SimklLibraryCard(
            key,
            meta.copy(name = name, releaseInfo = release, poster = representative.poster ?: entries.firstNotNullOfOrNull { it.poster } ?: meta.poster),
            entries.mapNotNull { it.at }.maxOrNull(),
        )
    }
}

internal object SimklFranchises {
    private val seasonSuffix = Regex(
        """\s+(?:season\s*\d+|s\d+|\d+(?:st|nd|rd|th)\s+season|part\s*\d+|cour\s*\d+|ii|iii|iv|v|vi|vii|viii|ix|x|\d+(?:st|nd|rd|th)|(?:final\s+)?season|the\s+final|final|shippuden|gaiden|side\s+story|tv|porori\s+hen|enchousen|hen)$""",
    )
    private val formatSuffix = Regex("""\s*[\[(](?:tv|movie|ova|ona|specials?)[\])]$""")
    private val trailingPunctuation = Regex("""[.°'\u0060:!?,_\-#]+$""")
    private val whitespace = Regex("""\s+""")
    private val apostrophes = Regex("['’]")
    private val separators = Regex("""[^\p{L}\p{M}\p{N}]+""")

    fun readList(data: JsonObject, requestedStatus: SimklListStatus? = null): List<SimklListEntry> = buildList {
        for (kind in listOf(SimklListKind.Anime, SimklListKind.Shows, SimklListKind.Movies)) {
            for (value in data[kind.apiName].arrayOrNull.orEmpty()) {
                val item = value.objectOrNull ?: continue
                val node = when (kind) {
                    SimklListKind.Anime -> item["anime"].objectOrNull ?: item["show"].objectOrNull ?: item["movie"].objectOrNull
                    SimklListKind.Shows -> item["show"].objectOrNull
                    SimklListKind.Movies -> item["movie"].objectOrNull
                } ?: continue
                val ids = SimklListIds.read(node["ids"].objectOrNull)
                val movie = kind == SimklListKind.Movies || item["movie"].objectOrNull == node || node.text("anime_type") == "movie"
                val status = SimklListStatus.entries.firstOrNull { it.apiName == item.text("status") }
                    ?: requestedStatus ?: SimklListStatus.Plan
                if (requestedStatus != null && status != requestedStatus) continue
                val date = item.text("added_to_watchlist_at") ?: item.text("last_watched_at")
                val entry = SimklListEntry(kind, movie, ids, node.text("title").orEmpty(), node.text("year")?.toIntOrNull(),
                    status, date?.let { runCatching { Instant.parse(it) }.getOrNull() }, simklPoster(node.text("poster")))
                if (entry.id != null) add(entry)
            }
        }
    }.distinctBy { it.id to it.status }

    fun group(entries: List<SimklListEntry>): List<SimklAnimeFranchise> = entries.filter { it.isAnime }
        .groupBy { entry -> titleKey(entry.title).ifEmpty { entry.id.orEmpty() } }
        .map { (key, titles) -> SimklAnimeFranchise(key, titles) }
        .sortedBy { it.name.lowercase() }

    private fun titleKey(title: String): String {
        fun trimSuffixes(value: String): String {
            var current = value
            while (true) {
                val next = current.replace(formatSuffix, "").replace(trailingPunctuation, "")
                    .replace(seasonSuffix, "").trim()
                if (next == current) return next
                current = next
            }
        }
        val lower = title.lowercase().trim().replace(whitespace, " ")
        // A colon can introduce a named arc or be part of an unrelated title. Only use the
        // prefix on its own when it explicitly names a season or cour.
        val prefix = lower.substringBefore(':').trimEnd()
        val root = trimSuffixes(prefix)
        val normalized = if (root != prefix) root else trimSuffixes(lower)
        return normalized.replace(apostrophes, "").replace(separators, " ").trim()
    }

    fun directRelations(detail: JsonObject): Set<Long> = detail["relations"].arrayOrNull.orEmpty().mapNotNullTo(mutableSetOf()) {
        val relation = it.objectOrNull ?: return@mapNotNullTo null
        if (relation.text("is_direct") == "false") null else SimklListIds.read(relation["ids"].objectOrNull).simkl
    }

    fun merge(groups: List<SimklAnimeFranchise>, relations: Map<Long, Set<Long>>): List<SimklAnimeFranchise> {
        if (relations.isEmpty()) return groups
        val index = buildMap {
            groups.forEachIndexed { i, group -> group.entries.forEach { entry -> entry.ids.simkl?.let { put(it, i) } } }
        }
        val parents = IntArray(groups.size) { it }
        fun root(index: Int): Int {
            var i = index
            while (parents[i] != i) {
                parents[i] = parents[parents[i]]
                i = parents[i]
            }
            return i
        }
        for ((id, connected) in relations) {
            val from = index[id] ?: continue
            for (related in connected) {
                val to = index[related] ?: continue
                parents[root(from)] = root(to)
            }
        }
        return groups.indices.groupBy(::root).values.map { members ->
            val first = groups[members.first()]
            if (members.size == 1) first
            else SimklAnimeFranchise(first.key, members.flatMap { groups[it].entries })
        }.sortedBy { it.name.lowercase() }
    }
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

internal fun simklPoster(path: String?): String? = path?.takeIf { it.isNotBlank() }
    ?.let { "https://wsrv.nl/?url=https://simkl.in/posters/${it}_m.jpg" }
