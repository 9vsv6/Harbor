package app.harbor.android.data

import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable

/** What a catalog needs before it answers at all: the first choice of each required extra. Null when it can't be browsed (search only). */
val CatalogDef.startExtras: Map<String, String>?
    get() {
        val required = (extra.filter { it.isRequired }.map { it.name } + extraRequired).distinct()
        return buildMap {
            for (name in required) put(name, extra.firstOrNull { it.name == name }?.options?.firstOrNull() ?: return null)
        }
    }

val CatalogDef.canPage: Boolean get() = extra.any { it.name == "skip" } || "skip" in extraSupported

/** A catalog you placed on Home, Movies, Shows or Anime (PC's pinned-catalogs.ts). [id] is [AddonCatalogs.Entry.key]. */
@Serializable
data class PinnedCatalog(val id: String, val name: String, val sections: List<String> = emptyList())

/** The catalogs of your installed addons, as Harbor PC lists, loads and merges them (addons.ts, home-rows.ts). */
object AddonCatalogs {
    const val PIN_CAP = 12
    /** The pages a catalog can be shown on, by the page's own id. */
    val SECTIONS = listOf("home", "movies", "shows", "anime")

    /** Addon rows on Home once repeats are out, and with every one shown. */
    private const val MAX_ROWS = 24
    private const val MAX_ALL_ROWS = 200
    private const val TTL_MS = 15 * 60_000L
    private const val TIMEOUT_MS = 20_000L

    data class Entry(val addon: Addon, val catalog: CatalogDef) {
        /** PC's key for the same catalog. */
        val key: String = "${addon.manifest.id}-${catalog.type}-${catalog.id}"
        val name: String get() = catalog.name.orEmpty()
        val addonName: String get() = addon.manifest.name
        val genres: List<String> get() = catalog.extra.firstOrNull { it.name.equals("genre", true) }?.options.orEmpty().filter { it.isNotBlank() }
    }

    /** A catalog's first page; [metas] is null when its addon didn't answer. */
    data class Row(val entry: Entry, val metas: List<Meta>?, val title: String = entry.name)

    /** Every catalog that can be browsed, in install order. */
    fun list(addons: List<Addon>): List<Entry> = addons.flatMap { addon ->
        if (AdultContent.blocks(addon.manifest)) return@flatMap emptyList()
        addon.manifest.catalogs.filter {
            !it.name.isNullOrBlank() && it.type.isNotBlank() && it.id.isNotBlank() && !it.type.equals("addon_catalog", true) &&
                !(AdultContent.hidden && AdultContent.catalog(it)) && it.startExtras != null
        }.map { Entry(addon, it) }
    }.distinctBy { it.key }

    private val stripped = Regex("\\b(?:movies?|series|shows?|tv)\\b")
    private val symbols = Regex("[^a-z0-9]+")

    /** "Popular Movies" and an addon's "Popular" of movies are the same row. */
    fun normalizedName(name: String, type: String): String {
        val lower = name.lowercase(Locale.ROOT)
        val plain = lower.replace(stripped, "").replace(symbols, " ").trim()
        // A name with no Latin letter in it is told apart by itself, or every Arabic row would count as the same one.
        return "${plain.ifEmpty { lower.trim() }}::$type"
    }

    private val animeWords = Regex("\\b(anime|mal|anilist|kitsu|aniworld|crunchyroll|funimation)\\b")

    fun isAnime(type: String, name: String, metas: List<Meta>): Boolean {
        if (type == "anime" || animeWords.containsMatchIn(name.lowercase(Locale.ROOT))) return true
        val sample = metas.take(6)
        return sample.isNotEmpty() && sample.count { it.id.substringBefore(':') in setOf("kitsu", "mal", "anilist") } * 2 >= sample.size
    }

    private val services = listOf(
        "\\bnetflix\\b", "\\bdisney\\s*\\+?\\b", "\\bdisney\\s*plus\\b", "\\bhulu\\b", "\\bprime\\s*video\\b", "\\bamazon\\s*prime\\b",
        "\\bapple\\s*tv\\s*\\+?\\b", "\\bappletv\\b", "\\bhbo\\s*max\\b", "\\bmax\\b", "\\bparamount\\s*\\+?\\b", "\\bpeacock\\b",
        "\\bstarz\\b", "\\bshowtime\\b", "\\bcrunchyroll\\b",
    ).map(::Regex)

    /** Home has Your streaming for these already. */
    fun isStreamingService(name: String): Boolean = name.lowercase(Locale.ROOT).let { n -> services.any { it.containsMatchIn(n) } }

    /**
     * The addon rows that go after a page's [own] ones (title to type): without what the page has already, unless [all] is asked.
     * A name used for two types says which one it is.
     */
    fun merge(own: List<Pair<String, String>>, rows: List<Row>, all: Boolean): List<Row> {
        val types = rows.groupBy({ it.entry.name.trim().lowercase(Locale.ROOT) }, { it.entry.catalog.type }).mapValues { it.value.distinct().size }
        val seen = own.map { (title, type) -> normalizedName(title, type) }.toMutableSet()
        return rows.filter { all || seen.add(normalizedName(it.entry.name, it.entry.catalog.type)) }
            .take(if (all) MAX_ALL_ROWS else MAX_ROWS)
            .map { row ->
                if ((types[row.entry.name.trim().lowercase(Locale.ROOT)] ?: 0) < 2) row
                else row.copy(title = "${row.entry.name}: ${typeName(row.entry.catalog.type)}")
            }
    }

    fun typeName(type: String): String = when (type) {
        "movie" -> "Movies"
        "series" -> "Series"
        "anime" -> "Anime"
        "tv" -> "TV"
        "channel" -> "Channels"
        else -> type.replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

    // ---- Loading ----

    private class Held(val at: Long, val metas: Deferred<List<Meta>>)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lanes = Semaphore(6)
    private val held = object : LinkedHashMap<String, Held>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Held>?) = size > MAX_ALL_ROWS
    }

    /** One page of [entry]: what it needs to answer, your [genre], and the place to go on from. Throws when the addon doesn't answer. */
    suspend fun page(entry: Entry, genre: String? = null, skip: Int = 0): List<Meta> {
        val extra = LinkedHashMap(entry.catalog.startExtras.orEmpty())
        if (genre != null) extra[entry.catalog.extra.firstOrNull { it.name.equals("genre", true) }?.name ?: "genre"] = genre
        if (skip > 0) extra["skip"] = skip.toString()
        return AddonClient.catalog(entry.addon, entry.catalog, extra, filterKids = false).map { meta ->
            // Every episode of every show in the row: the title's own entry brings them when it's opened.
            if (meta.videos != null && entry.addon.manifest.supports("meta", meta.type, meta.id)) meta.copy(videos = null) else meta
        }
    }

    /** [entry]'s first page, kept for a quarter of an hour and shared by the pages that ask; null when its addon didn't answer. */
    suspend fun first(entry: Entry, again: Boolean = false): List<Meta>? {
        val id = "${entry.addon.transportUrl}|${entry.catalog.type}|${entry.catalog.id}|${AdultContent.hidden}"
        val now = System.nanoTime() / 1_000_000
        val request = synchronized(held) {
            held[id]?.takeIf { !again && now - it.at < TTL_MS }
                ?: Held(now, scope.async { lanes.withPermit { withTimeout(TIMEOUT_MS) { page(entry) } } }).also { held[id] = it }
        }
        return try {
            request.metas.await()
        } catch (e: Exception) {
            // Whoever asked may have left; the request goes on for the next one.
            kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]?.let { if (!it.isActive) throw e }
            synchronized(held) { if (held[id] === request) held.remove(id) }
            null
        }
    }

    /** Every catalog's first page, in install order; an empty catalog has no row. */
    suspend fun rows(addons: List<Addon>): List<Row> = coroutineScope {
        list(addons).take(MAX_ALL_ROWS).map { entry -> async { Row(entry, first(entry)) } }.awaitAll().filter { it.metas == null || it.metas.isNotEmpty() }
    }

    // ---- Show in ----

    fun sections(pins: List<PinnedCatalog>, id: String): List<String> = pins.firstOrNull { it.id == id }?.sections.orEmpty()

    /** Puts [entry] on [section] or takes it off; null when there is no room for another catalog. */
    fun toggle(pins: List<PinnedCatalog>, entry: Entry, section: String): List<PinnedCatalog>? {
        val now = pins.firstOrNull { it.id == entry.key } ?: return if (pins.size >= PIN_CAP) null else pins + PinnedCatalog(entry.key, entry.name, listOf(section))
        val next = if (section in now.sections) now.sections - section else SECTIONS.filter { it in now.sections || it == section }
        return pins.mapNotNull { if (it.id != entry.key) it else if (next.isEmpty()) null else it.copy(sections = next) }
    }
}
