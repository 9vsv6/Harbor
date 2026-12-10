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

    private val BLOCKED_GENRES = setOf(
        "horror", "thriller", "crime", "adult", "erotica", "erotic", "hentai", "ecchi",
        "slasher", "gore", "film-noir", "noir", "war",
    )

    private val YOUNG_BLOCKED_GENRES = setOf("mystery", "action", "drama", "sci-fi", "science fiction")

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

    fun isAllowed(meta: Meta, kid: KidConfig? = activeKid, certification: String? = null): Boolean {
        if (kid == null || app.harbor.android.perf.Perf.isTv) return true
        val genres = meta.genres.orEmpty().map { it.trim().lowercase() }
        if (genres.any { it in BLOCKED_GENRES }) return false
        if (kid.age <= 5 && genres.any { it in YOUNG_BLOCKED_GENRES }) return false
        val certAge = minAgeForRating(certification)
        if (certAge != null && certAge > kid.age) return false
        val text = "${meta.name} ${meta.description.orEmpty()}".lowercase()
        if (ADULT_KEYWORDS.any { kw -> Regex("""(?<!\w)${Regex.escape(kw)}(?!\w)""").containsMatchIn(text) }) return false
        return true
    }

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
