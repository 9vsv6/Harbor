package app.harbor.android.data

import android.content.Context
import kotlinx.serialization.Serializable
import java.util.Calendar

/** PC: lib/profiles.tsx KidConfig. */
@Serializable
data class KidConfig(
    val age: Int = 7,
    val curfewMinutes: Int? = 60,
)

/** PC: lib/curfew.ts daily watch-time record per kid profile. */
data class CurfewRecord(val date: String, val seconds: Int, val unlocked: Boolean)

object KidsCurfew {
    private fun todayKey(): String {
        val c = Calendar.getInstance()
        return "${c.get(Calendar.YEAR)}-${c.get(Calendar.MONTH) + 1}-${c.get(Calendar.DAY_OF_MONTH)}"
    }

    fun load(context: Context, profileKey: String): CurfewRecord {
        val today = todayKey()
        val prefs = context.getSharedPreferences("harbor-kids-curfew", Context.MODE_PRIVATE)
        val date = prefs.getString("$profileKey.date", null)
        if (date != today) return CurfewRecord(today, 0, false)
        return CurfewRecord(
            date = today,
            seconds = prefs.getInt("$profileKey.seconds", 0).coerceAtLeast(0),
            unlocked = prefs.getBoolean("$profileKey.unlocked", false),
        )
    }

    fun save(context: Context, profileKey: String, record: CurfewRecord) {
        context.getSharedPreferences("harbor-kids-curfew", Context.MODE_PRIVATE).edit()
            .putString("$profileKey.date", record.date)
            .putInt("$profileKey.seconds", record.seconds.coerceAtLeast(0))
            .putBoolean("$profileKey.unlocked", record.unlocked)
            .apply()
    }

    fun addSeconds(context: Context, profileKey: String, delta: Int): CurfewRecord {
        val cur = load(context, profileKey)
        val next = cur.copy(seconds = (cur.seconds + delta).coerceAtLeast(0))
        save(context, profileKey, next)
        return next
    }

    fun unlockToday(context: Context, profileKey: String): CurfewRecord {
        val cur = load(context, profileKey)
        val next = cur.copy(unlocked = true)
        save(context, profileKey, next)
        return next
    }

    fun isExceeded(context: Context, profileKey: String, kid: KidConfig?): Boolean {
        val limitMin = kid?.curfewMinutes ?: return false
        val rec = load(context, profileKey)
        return !rec.unlocked && rec.seconds >= limitMin * 60
    }
}

/**
 * PC: views/kids/kids-specs.ts & parental maturity filtering.
 * Applies to catalogs, search, detail pages, and streams when a kids profile is active on touch devices.
 */
object KidsFilter {
    @Volatile
    var activeKid: KidConfig? = null

    @Volatile
    var activeKidKey: String = ""

    /** Never for a child, whatever the rating says. */
    private val BLOCKED_GENRES = setOf("horror", "adult", "erotica", "erotic", "hentai", "ecchi", "slasher", "gore")

    /** Not for a child when nothing says who the title is for. */
    private val UNRATED_BLOCKED_GENRES = setOf(
        "action", "biography", "crime", "history", "romance", "thriller", "war", "film-noir", "noir",
    )

    private val YOUNG_BLOCKED_GENRES = setOf("mystery", "drama", "sci-fi", "science fiction")

    private val CHILDRENS_GENRES = setOf("family", "kids", "children")

    private val ADULT_KEYWORDS = listOf(
        "xxx", "18+", "nc-17", "nsfw", "hentai", "porn", "erotic", "unrated",
    )

    /** Maps common US/UK/EU/TV certifications to an approximate minimum age. */
    fun minAgeForRating(raw: String?): Int? {
        val r = raw?.trim()?.uppercase()?.replace("_", "-") ?: return null
        if (r.isEmpty()) return null
        return when {
            r in setOf("G", "TV-Y", "TV-G", "U", "AL", "0", "ALL", "E") -> 0
            r in setOf("TV-Y7", "TV-Y7-FV", "PG", "TV-PG", "6", "7", "7+", "PG-7") -> 7
            r in setOf("12", "12A", "12+") -> 12
            r in setOf("PG-13", "13+") -> 13
            r in setOf("TV-14", "14", "14+") -> 14
            r in setOf("15", "15+", "16", "16+", "M", "MA15+") -> 15
            r in setOf("R", "TV-MA", "NC-17", "X", "XXX", "18", "18+", "R18", "R18+", "ADULT") -> 18
            else -> Regex("""\b(\d{1,2})\+?\b""").find(r)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }
    }

    /** Minimum ages by title id, from pages already opened, so lists know them too (Continue watching has no genres). */
    private val knownAges = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private var ageStore: android.content.SharedPreferences? = null

    @Synchronized
    fun loadAges(context: Context) {
        if (ageStore != null) return
        val store = context.getSharedPreferences("harbor-kids-ages", Context.MODE_PRIVATE)
        ageStore = store
        store.all.forEach { (id, age) -> (age as? Int)?.let { knownAges[id] = it } }
    }

    fun rememberAge(id: String, certification: String?) {
        val age = minAgeForRating(certification) ?: return
        if (knownAges.put(id, age) != age) ageStore?.edit()?.putInt(id, age)?.apply()
    }

    /**
     * A rated title is judged by its rating. Anything else has to be known as a children's title
     * (PC: kids-filter.ts dropUnsafeCinemetaKids); a title nobody described stays hidden.
     */
    fun isAllowed(meta: Meta, kid: KidConfig? = activeKid, certification: String? = null): Boolean {
        if (kid == null || app.harbor.android.perf.Perf.isTv) return true
        val genres = meta.genres.orEmpty().map { it.trim().lowercase() }
        if (genres.any { it in BLOCKED_GENRES }) return false
        val text = "${meta.name} ${meta.description.orEmpty()}".lowercase()
        if (ADULT_KEYWORDS.any { kw -> Regex("""(?<!\w)${Regex.escape(kw)}(?!\w)""").containsMatchIn(text) }) return false
        (minAgeForRating(certification) ?: knownAges[meta.id])?.let { return it <= kid.age }
        if (genres.any { it in UNRATED_BLOCKED_GENRES }) return false
        if (kid.age <= 5 && genres.any { it in YOUNG_BLOCKED_GENRES }) return false
        // Sitcoms are "Family" and adult cartoons are animated comedies, so a series has to be a family cartoon.
        if (meta.type == "series") return "kids" in genres || "children" in genres || ("family" in genres && "animation" in genres)
        return genres.any { it in CHILDRENS_GENRES } || ("animation" in genres && "comedy" in genres)
    }

    /** Pages a child can be on (PC: App.tsx keeps a kids profile to its own page, titles and lists). */
    fun isOpenRoute(route: String): Boolean =
        route.substringBefore('/').substringBefore('?') in setOf("home", "detail", "streams", "catalog", "tmdbrow", "rowgrid", "profile")

    /** PC: kids-specs.ts. TMDB leaves out what's rated above [age]; PC always asks for PG. */
    fun rows(age: Int): List<Tmdb.RowSpec> {
        fun movies(title: String, genres: String, votes: Int, without: String = "27,53") = Tmdb.RowSpec(
            title, "/discover/movie",
            mapOf(
                "with_genres" to genres, "without_genres" to without, "vote_count.gte" to "$votes", "sort_by" to "popularity.desc",
                "certification_country" to "US", "certification.lte" to if (age < 7) "G" else "PG", "include_adult" to "false",
            ), "movie",
        )
        fun shows(title: String, genre: String) = Tmdb.RowSpec(
            title, "/discover/tv",
            mapOf("with_genres" to genre, "without_genres" to "27,53", "sort_by" to "popularity.desc", "include_adult" to "false"), "series",
        )
        return listOf(
            movies("Trending for Kids", "10751,16", 200),
            movies("Animated Movies", "16", 150),
            movies("G and PG Picks", "10751", 100, "16,27,53"),
            shows("Kids TV", "10762"),
            shows("Family TV Nights", "10751"),
            movies("Adventures", "12,10751", 120),
            movies("Sing-Along and Musicals", "10402,10751", 50),
        )
    }

    /** One of [rows]: TMDB already chose its titles for children, and lists them without saying why. */
    fun isKidsRow(spec: Tmdb.RowSpec?): Boolean = spec != null && activeKid?.let { spec in rows(it.age) } == true

    fun filterMetas(metas: List<Meta>): List<Meta> {
        val kid = activeKid ?: return metas
        if (app.harbor.android.perf.Perf.isTv) return metas
        return metas.filter { isAllowed(it, kid) }
    }

    fun isStreamAllowed(stream: Stream, kid: KidConfig? = activeKid): Boolean {
        if (kid == null || app.harbor.android.perf.Perf.isTv) return true
        val text = "${stream.name.orEmpty()} ${stream.title.orEmpty()} ${stream.description.orEmpty()}".lowercase()
        return ADULT_KEYWORDS.none { kw -> Regex("""(?<!\w)${Regex.escape(kw)}(?!\w)""").containsMatchIn(text) }
    }

    fun filterStreams(streams: List<Stream>): List<Stream> {
        val kid = activeKid ?: return streams
        if (app.harbor.android.perf.Perf.isTv) return streams
        return streams.filter { isStreamAllowed(it, kid) }
    }
}
