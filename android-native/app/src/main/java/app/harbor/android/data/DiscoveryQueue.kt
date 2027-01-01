package app.harbor.android.data

import android.content.Context
import java.time.LocalDate
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/** What one profile likes, put off and never wants to see (PC's feed/preferences.ts). */
@Serializable
internal data class TasteBook(
    val liked: Map<String, Like> = emptyMap(),
    /** Skipped titles, with the time each may come back. */
    val snoozed: Map<String, Long> = emptyMap(),
    val blocked: Set<String> = emptySet(),
) {
    @Serializable
    data class Like(val name: String, val type: String, val genres: List<String> = emptyList(), val year: Int? = null, val poster: String? = null)

    fun toggleLike(meta: Meta): TasteBook = copy(
        liked = if (meta.id in liked) liked - meta.id else liked + (meta.id to Like(meta.name, meta.type, meta.genres.orEmpty(), yearOf(meta), meta.poster)),
    )

    fun snooze(id: String, now: Long): TasteBook = copy(snoozed = snoozed.filterValues { it > now } + (id to now + SNOOZE_MS))
    fun block(id: String): TasteBook = copy(blocked = blocked + id)

    /** Whether the queue may show it: not blocked, not put off, and not one already voted on. */
    fun allows(id: String, now: Long): Boolean = id !in blocked && id !in liked && (snoozed[id] ?: 0L) <= now

    /** How close a title is to what this profile likes: shared genres count most, the decade a little. */
    fun affinity(meta: Meta): Double {
        if (liked.isEmpty()) return 0.0
        val genres = liked.values.flatMap { it.genres }.groupingBy { it }.eachCount()
        val decades = liked.values.mapNotNull { it.year }.groupingBy { it / 10 }.eachCount()
        val own = meta.genres.orEmpty()
        val genre = if (own.isEmpty()) 0.0 else own.sumOf { (genres[it] ?: 0).toDouble() } / own.size / liked.size
        val decade = yearOf(meta)?.let { (decades[it / 10] ?: 0).toDouble() / liked.size } ?: 0.0
        return genre * 4 + decade * 1.5
    }

    companion object {
        const val SNOOZE_MS = 14L * 24 * 60 * 60 * 1000
        fun yearOf(meta: Meta): Int? = meta.releaseInfo?.take(4)?.toIntOrNull()
    }
}

internal class TasteStore(context: Context, private val profile: String) {
    private val prefs = context.applicationContext.getSharedPreferences("discovery-taste", Context.MODE_PRIVATE)

    fun load(): TasteBook = prefs.getString(profile, null)
        ?.let { runCatching { Net.json.decodeFromString(TasteBook.serializer(), it) }.getOrNull() } ?: TasteBook()

    fun save(book: TasteBook) = prefs.edit().putString(profile, Net.json.encodeToString(TasteBook.serializer(), book)).apply()

    fun update(change: (TasteBook) -> TasteBook): TasteBook = synchronized(lock) { change(load()).also(::save) }

    private companion object { val lock = Any() }
}

/** One pick, with why it is there ("Hidden Gem", "From the 90s"). */
internal data class QueueEntry(val meta: Meta, val tag: String)

/** Big Picture's Discovery Queue: the day's list (feed/pool.ts), less what was put off, closest to your taste first. */
internal object DiscoveryQueue {
    private val movieGenres = linkedMapOf(
        "Action" to 28, "Adventure" to 12, "Animation" to 16, "Comedy" to 35, "Crime" to 80, "Documentary" to 99, "Drama" to 18, "Family" to 10751,
        "Fantasy" to 14, "History" to 36, "Horror" to 27, "Mystery" to 9648, "Romance" to 10749, "Sci-Fi" to 878, "Thriller" to 53, "War" to 10752, "Western" to 37,
    )
    private val decades = listOf("70s" to 1970, "80s" to 1980, "90s" to 1990, "2000s" to 2000, "2010s" to 2010)

    private data class Ask(val tag: String, val spec: Tmdb.RowSpec, val page: Int = 1)

    private val lock = Mutex()
    private var kept: Triple<Long, String, List<QueueEntry>>? = null

    private fun day(): Long = LocalDate.now().toEpochDay()

    private fun discover(vararg params: Pair<String, String>) = Tmdb.RowSpec("", "/discover/movie", mapOf(*params), "movie")

    private fun row(path: String, type: String) = Tmdb.RowSpec("", path, type = type)

    private fun genre(name: String) = Ask(name, discover("with_genres" to "${movieGenres[name]}", "vote_average.gte" to "6.8", "vote_count.gte" to "200", "with_runtime.gte" to "70", "sort_by" to "vote_average.desc"))

    private fun decade(label: String, from: Int) = Ask(
        "From the $label",
        discover("primary_release_date.gte" to "$from-01-01", "primary_release_date.lte" to "${from + 9}-12-31", "vote_average.gte" to "7.0", "vote_count.gte" to "200", "with_runtime.gte" to "70", "sort_by" to "vote_average.desc"),
    )

    private fun asks(page: Int): List<Ask> {
        val random = Random(day() + page)
        val some = movieGenres.keys.shuffled(random).take(if (page == 1) 4 else 3).map(::genre)
        val eras = decades.shuffled(random).take(if (page == 1) 3 else 2).map { decade(it.first, it.second) }
        val trending = listOf(Ask("Trending", row("/trending/movie/week", "movie")), Ask("Trending", row("/trending/tv/week", "series")), Ask("Trending", row("/movie/popular", "movie")))
        val rated = listOf(Ask("Top Rated", row("/movie/top_rated", "movie")), Ask("Series", row("/tv/top_rated", "series")))
        if (page > 1) return (trending + some + eras).map { it.copy(page = page) } + rated.map { it.copy(page = page + 2) }
        return trending + rated + rated.map { it.copy(page = 2) } + some + eras + listOf(
            Ask("Hidden Gem", discover("vote_average.gte" to "7.2", "vote_count.gte" to "300", "vote_count.lte" to "3500", "with_runtime.gte" to "70", "sort_by" to "vote_average.desc")),
            Ask("Acclaimed", discover("vote_average.gte" to "8.0", "vote_count.gte" to "1000", "with_runtime.gte" to "70", "sort_by" to "vote_average.desc")),
            Ask("Cult Classic", discover("primary_release_date.lte" to "1999-12-31", "vote_average.gte" to "7.4", "vote_count.gte" to "300", "vote_count.lte" to "5000", "with_runtime.gte" to "70", "sort_by" to "vote_average.desc")),
        )
    }

    private suspend fun fetch(asks: List<Ask>, key: String): List<QueueEntry> = coroutineScope {
        asks.map { ask ->
            async {
                try { Tmdb.row(key, ask.spec, ask.page).map { QueueEntry(it, ask.tag) } }
                catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
            }
        }.awaitAll().flatten()
    }

    private fun tidy(items: List<QueueEntry>, seed: Long): List<QueueEntry> =
        items.filter { it.meta.poster != null || it.meta.background != null }.distinctBy { it.meta.id }.shuffled(Random(seed))

    /** The day's list: the same one, in the same order, until tomorrow. Empty when TMDB can't be reached. */
    suspend fun pool(key: String): List<QueueEntry> = lock.withLock {
        val profile = KidsFilter.activeKidKey
        val today = day()
        kept?.takeIf { it.first == today && it.second == key + profile }?.third?.let { return@withLock it }
        tidy(fetch(asks(1), key), today).also { if (it.size >= 40) kept = Triple(today, key + profile, it) }
    }

    /** More of the same, for when the day's list runs low. */
    suspend fun more(key: String, page: Int): List<QueueEntry> = tidy(fetch(asks(page), key), day() + page)

    /** What is left to go through, closest to the profile's taste first; equals keep the day's order. */
    fun line(pool: List<QueueEntry>, book: TasteBook, now: Long = System.currentTimeMillis()): List<QueueEntry> =
        pool.filter { book.allows(it.meta.id, now) && KidsFilter.isAllowed(it.meta) }.sortedByDescending { book.affinity(it.meta) }
}

/** The setup's "What do you like?" titles (use-bp-taste-titles.ts). */
internal object TasteTitles {
    private const val CAP = 40
    private val genreIds = listOf(28, 35, 18, 878, 27, 53, 10749, 16, 14, 80, 37, 12, 9648, 99, 10752)
    private val cinemetaGenres = listOf("Western", "Documentary", "Animation", "Crime", "Comedy")

    /** One from each list in turn, so the first page has a bit of everything. */
    fun mix(lists: List<List<Meta>>, cap: Int = CAP): List<Meta> {
        val out = LinkedHashMap<String, Meta>()
        for (i in 0 until (lists.maxOfOrNull { it.size } ?: 0)) for (list in lists) {
            val meta = list.getOrNull(i)?.takeIf { it.poster != null } ?: continue
            out.putIfAbsent(meta.id, meta)
            if (out.size >= cap) return out.values.toList()
        }
        return out.values.toList()
    }

    suspend fun load(key: String?, metaAddons: List<Addon>): List<Meta> = coroutineScope {
        suspend fun quietly(block: suspend () -> List<Meta>): List<Meta> =
            try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        if (key != null) {
            val week = listOf(Tmdb.RowSpec("", "/trending/movie/week", type = "movie"), Tmdb.RowSpec("", "/trending/tv/week", type = "series"))
                .map { async { quietly { Tmdb.row(key, it) } } }
            val genres = genreIds.map { id ->
                val spec = Tmdb.RowSpec("", "/discover/movie", mapOf("with_genres" to "$id", "sort_by" to "popularity.desc", "vote_count.gte" to "800", "vote_average.gte" to "6.4"), "movie")
                async { quietly { Tmdb.row(key, spec).take(2) } }
            }
            val mixed = mix((week + genres).awaitAll())
            if (mixed.size >= 16) return@coroutineScope mixed
        }
        val asks = listOf("movie" to null, "series" to null) + cinemetaGenres.map { "movie" to it }
        mix(asks.map { (type, genre) -> async { quietly { Discover.load(Shelf("taste", "", null, null, type to genre), null, metaAddons) } } }.awaitAll())
    }
}
