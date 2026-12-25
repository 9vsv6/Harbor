package app.harbor.android.data

import android.content.Context
import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
data class MidwinterItem(
    val imdb: String,
    val title: String,
    val year: Int,
    val type: String = "movie",
) {
    fun toMeta() = Meta(
        id = imdb,
        type = if (type == "series") "series" else "movie",
        name = title,
        poster = "https://images.metahub.space/poster/small/$imdb/img",
        background = "https://images.metahub.space/background/medium/$imdb/img",
        releaseInfo = year.toString(),
    )
}

@Serializable
data class MidwinterRowJson(
    val id: String,
    val items: List<MidwinterItem> = emptyList(),
)

@Serializable
data class MidwinterIndexJson(
    val builtAt: String = "",
    val advent: List<String> = emptyList(),
    val afterChristmas: List<String> = emptyList(),
    val home: List<String> = emptyList(),
    val rows: List<MidwinterRowJson> = emptyList(),
)

@Serializable
data class MidwinterMediaJson(
    val id: String,
    val name: String = "",
    val type: String = "movie",
    val releaseInfo: String? = null,
    val runtime: String? = null,
    val imdbRating: String? = null,
    val genres: List<String> = emptyList(),
)

@Serializable
data class MidwinterPersonJson(
    val name: String,
    val lead: String = "",
    val ids: List<String> = emptyList(),
    val portrait: String? = null,
)

@Serializable
data class MidwinterReadingJson(
    val title: String,
    val author: String = "",
    val year: String = "",
    val cover: String = "",
    val id: String? = null,
    val anilistId: Int? = null,
)

@Serializable
data class MidwinterFestivalJson(
    val media: List<MidwinterMediaJson> = emptyList(),
    val people: List<MidwinterPersonJson> = emptyList(),
    val stars: List<MidwinterPersonJson> = emptyList(),
    val books: List<MidwinterReadingJson> = emptyList(),
    val manga: List<MidwinterReadingJson> = emptyList(),
    val world: List<String> = emptyList(),
    val special: List<String> = emptyList(),
    val shows: List<String> = emptyList(),
)

data class MidwinterRow(
    val id: String,
    val title: String,
    val metas: List<Meta>,
)

data class MidwinterMood(
    val key: String,
    val label: String,
    val metas: List<Meta>,
)

data class MidwinterSpotlight(
    val name: String,
    val lead: Meta?,
    val items: List<Meta>,
    val portrait: String?,
)

data class MidwinterData(
    val rows: List<MidwinterRow> = emptyList(),
    val advent: List<Meta> = emptyList(),
    val afterChristmas: List<Meta> = emptyList(),
    val homePicks: List<Meta> = emptyList(),
    val heroExtras: List<Meta> = emptyList(),
    val creators: List<MidwinterSpotlight> = emptyList(),
    val collections: List<MidwinterRow> = emptyList(),
    val stars: List<MidwinterSpotlight> = emptyList(),
    val shows: List<Meta> = emptyList(),
    val afterDark: Meta? = null,
    val specials: List<Meta> = emptyList(),
    val postcards: List<Pair<String, Meta>> = emptyList(),
    val carols: List<Meta> = emptyList(),
    val books: List<MidwinterReadingJson> = emptyList(),
    val manga: List<MidwinterReadingJson> = emptyList(),
    val moods: List<MidwinterMood> = emptyList(),
) {
    val isEmpty: Boolean get() = rows.isEmpty() && homePicks.isEmpty()
    fun row(id: String): List<Meta> = rows.firstOrNull { it.id == id }?.metas.orEmpty()
}

/**
 * Harbor's seasonal Midwinter / Christmas festival (ported from PC `src/lib/christmas-season.ts`,
 * `src/lib/christmas.ts`, `src/lib/christmas-festival.ts`, and `src/data/christmas*.json`).
 */
object Midwinter {
    val NIGHT_TIME_OPTIONS = listOf(150, 120, 240, 300, 360)

    private val hoursRegex = Regex("""(\d+)\s*h""", RegexOption.IGNORE_CASE)
    private val minutesRegex = Regex("""(\d+)\s*m""", RegexOption.IGNORE_CASE)

    private val rowTitles = mapOf(
        "classics" to "Christmas classics",
        "family" to "Family night",
        "animated" to "Animated favorites",
        "romance" to "Christmas romance",
        "unusual" to "Not your usual Christmas",
        "dark" to "Dark Christmas",
        "series" to "Series and specials",
    )

    private val postcardPlaces = listOf(
        "Japan",
        "Finland",
        "Western Front",
        "Smeerensburg",
        "The far north",
        "London",
    )

    private val heroExtraIds = listOf("tt4729430", "tt3850590", "tt0338348")
    private val carolIds = listOf("tt0096061", "tt0104940", "tt1067106", "tt10999120")
    private val collectionRowIds = listOf("animated", "romance", "unusual", "dark")

    @Volatile
    private var cached: MidwinterData? = null

    /** Local calendar dates: the whole of December, every year (PC `isChristmasSeason`). */
    fun inSeason(date: LocalDate = LocalDate.now()): Boolean = date.monthValue == 12

    /** Doors open so far: one more each December day, all of them from Christmas Eve on. */
    fun adventDoorsOpen(adventCount: Int, date: LocalDate = LocalDate.now()): Int =
        if (date.monthValue == 12) minOf(date.dayOfMonth, adventCount) else 0

    /** Days left until Christmas Day: 24 on 1 Dec, 0 on 25 Dec, null outside 1–25 Dec. */
    fun daysToChristmas(date: LocalDate = LocalDate.now()): Int? =
        if (date.monthValue == 12 && date.dayOfMonth <= 25) 25 - date.dayOfMonth else null

    /** Today's advent door, from 1 to [adventCount], or 0 on a day that has none. */
    fun todaysDoor(adventCount: Int, date: LocalDate = LocalDate.now()): Int {
        val door = adventDoorsOpen(adventCount, date)
        return if (door > 0 && date.dayOfMonth == door) door else 0
    }

    /**
     * Splits a translated countdown around [count] so the number can be drawn large while the
     * surrounding words keep the language's own order and spacing. Null if [count] is absent.
     */
    fun countdownParts(text: String, count: Int): Pair<String, String>? {
        val needle = count.toString()
        val match = Regex("""(^|\D)(${Regex.escape(needle)})(?!\d)""").find(text) ?: return null
        val start = match.range.first + match.groupValues[1].length
        return text.substring(0, start) to text.substring(start + needle.length)
    }

    const val ADVENT_WAVE_STEP_MS = 60
    const val ADVENT_WAVE_MAX_MS = 600
    const val ADVENT_TODAY_PAUSE_MS = 300
    const val ADVENT_UNWRAP_MS = 960

    /** Delay before door [index] begins unwrapping: older doors in a quick wave, today's last. */
    fun adventGiftDelayMs(index: Int, isToday: Boolean): Int {
        val wave = minOf(maxOf(0, index) * ADVENT_WAVE_STEP_MS, ADVENT_WAVE_MAX_MS)
        return if (isToday) wave + ADVENT_TODAY_PAUSE_MS else wave
    }

    /** Visual state of one advent present overlay at [elapsedMs] into the visit. */
    data class GiftWrapFrame(
        val visible: Boolean,
        val paperSplit: Float,
        val verticalRibbonOffset: Float,
        val horizontalRibbonAlpha: Float,
        val bowAlpha: Float,
        val bowScale: Float,
        val bowOffsetY: Float,
    )

    fun giftWrapFrame(elapsedMs: Float, delayMs: Int): GiftWrapFrame {
        val local = elapsedMs - delayMs
        if (local <= 0f) {
            return GiftWrapFrame(
                visible = true,
                paperSplit = 0f,
                verticalRibbonOffset = 0f,
                horizontalRibbonAlpha = 1f,
                bowAlpha = 1f,
                bowScale = 1f,
                bowOffsetY = 0f,
            )
        }
        if (local >= ADVENT_UNWRAP_MS) {
            return GiftWrapFrame(
                visible = false,
                paperSplit = 1.02f,
                verticalRibbonOffset = -1.05f,
                horizontalRibbonAlpha = 0f,
                bowAlpha = 0f,
                bowScale = 0.4f,
                bowOffsetY = -1f,
            )
        }
        val bowT = (local / 420f).coerceIn(0f, 1f)
        val bowScale: Float
        val bowAlpha: Float
        val bowOffsetY: Float
        if (bowT <= 0.35f) {
            val u = bowT / 0.35f
            bowScale = 1f + 0.18f * u
            bowAlpha = 1f
            bowOffsetY = 0f
        } else {
            val u = (bowT - 0.35f) / 0.65f
            val ease = 1f - (1f - u) * (1f - u)
            bowScale = 1.18f + (0.4f - 1.18f) * ease
            bowAlpha = (1f - ease).coerceIn(0f, 1f)
            bowOffsetY = -ease
        }
        val hT = ((local - 180f) / 360f).coerceIn(0f, 1f)
        val hRibbonAlpha = (1f - hT * hT).coerceIn(0f, 1f)
        val vT = ((local - 180f) / 520f).coerceIn(0f, 1f)
        val vRibbonOffset = -(vT * vT * 1.05f)
        val pT = ((local - 300f) / 620f).coerceIn(0f, 1f)
        val pEase = if (pT < 0.5f) 4f * pT * pT * pT else 1f - (-2f * pT + 2f).let { it * it * it } / 2f
        val paperSplit = pEase * 1.02f
        return GiftWrapFrame(
            visible = true,
            paperSplit = paperSplit,
            verticalRibbonOffset = vRibbonOffset,
            horizontalRibbonAlpha = hRibbonAlpha,
            bowAlpha = bowAlpha,
            bowScale = bowScale,
            bowOffsetY = bowOffsetY,
        )
    }

    /** For December: today's door while the calendar runs, then one listed title for each day after. */
    fun todayPick(data: MidwinterData, date: LocalDate = LocalDate.now()): Meta? {
        val door = todaysDoor(data.advent.size, date)
        if (door > 0) return data.advent[door - 1]
        if (data.afterChristmas.isNotEmpty()) {
            val idx = maxOf(0, date.dayOfMonth - 25) % data.afterChristmas.size
            return data.afterChristmas[idx]
        }
        return data.advent.firstOrNull() ?: data.homePicks.firstOrNull()
    }

    /** Up to 3 hero switcher films starting with today's pick (PC `FestivalHero`). */
    fun heroOptions(data: MidwinterData, date: LocalDate = LocalDate.now()): List<Meta> {
        val today = todayPick(data, date) ?: return data.heroExtras.take(3)
        return (listOf(today) + data.heroExtras.filter { it.id != today.id }).take(3)
    }

    fun nightPlanCount(timeIndex: Int): Int =
        when {
            timeIndex >= 3 -> 3
            timeIndex == 2 -> 2
            else -> 1
        }

    /** Parses runtimes like "103 min" or "1h 40m" into minutes (PC `christmas-festival.ts`). */
    fun runtimeMinutes(meta: Meta): Int {
        val value = meta.runtime ?: return 0
        val hours = hoursRegex.find(value)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val minutes = minutesRegex.find(value)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return hours * 60 + minutes
    }

    /** Generate distinct movie nights fitting within `maxMinutes` (PC `christmasNightPlans`). */
    fun nightPlans(candidates: List<Meta>, maxMinutes: Int, count: Int): List<List<Meta>> {
        val seen = HashSet<String>()
        val eligible = candidates.filter { m ->
            val duration = runtimeMinutes(m)
            m.type == "movie" && duration in 1..maxMinutes && seen.add(m.id)
        }
        if (count <= 0 || eligible.isEmpty()) return emptyList()
        if (count >= 3 && eligible.size >= 3) {
            val triples = ArrayList<List<Meta>>()
            val used = HashSet<String>()
            for (firstGap in 1 until eligible.size - 1) {
                for (secondGap in (firstGap + 1) until eligible.size) {
                    for (i in eligible.indices) {
                        val a = eligible[i]
                        val b = eligible[(i + firstGap) % eligible.size]
                        val c = eligible[(i + secondGap) % eligible.size]
                        if (runtimeMinutes(a) + runtimeMinutes(b) + runtimeMinutes(c) > maxMinutes) continue
                        val key = listOf(a.id, b.id, c.id).sorted().joinToString(":")
                        if (used.add(key)) triples.add(listOf(a, b, c))
                    }
                }
            }
            if (triples.isNotEmpty()) return triples
        }
        if (count >= 2 && eligible.size >= 2) {
            val pairs = ArrayList<List<Meta>>()
            val paired = HashSet<String>()
            for (offset in 1 until eligible.size) {
                for (i in eligible.indices) {
                    val a = eligible[i]
                    val b = eligible[(i + offset) % eligible.size]
                    if (runtimeMinutes(a) + runtimeMinutes(b) > maxMinutes) continue
                    val key = if (a.id < b.id) "${a.id}:${b.id}" else "${b.id}:${a.id}"
                    if (paired.add(key)) pairs.add(listOf(a, b))
                }
            }
            if (pairs.isNotEmpty()) return pairs
        }
        return eligible.map { listOf(it) }
    }

    fun planNight(candidates: List<Meta>, maxMinutes: Int, count: Int): List<Meta> =
        nightPlans(candidates, maxMinutes, count).firstOrNull().orEmpty()

    fun load(context: Context): MidwinterData {
        cached?.let { return it }
        val built = runCatching {
            val indexText = context.assets.open("midwinter/christmas.json").bufferedReader().use { it.readText() }
            val index = Net.json.decodeFromString(MidwinterIndexJson.serializer(), indexText)
            val festival = runCatching {
                val festText = context.assets.open("midwinter/christmas-festival.json").bufferedReader().use { it.readText() }
                Net.json.decodeFromString(MidwinterFestivalJson.serializer(), festText)
            }.getOrDefault(MidwinterFestivalJson())

            val extraById = festival.media.associate { m ->
                m.id to Meta(
                    id = m.id,
                    type = if (m.type == "series") "series" else "movie",
                    name = m.name,
                    poster = "https://images.metahub.space/poster/medium/${m.id}/img",
                    background = "https://images.metahub.space/background/large/${m.id}/img",
                    releaseInfo = m.releaseInfo,
                    runtime = m.runtime,
                    imdbRating = m.imdbRating,
                    genres = m.genres.takeIf { it.isNotEmpty() },
                )
            }

            val baseRows = index.rows.map { row ->
                MidwinterRow(
                    id = row.id,
                    title = rowTitles[row.id] ?: row.id.replaceFirstChar { it.uppercase() },
                    metas = row.items.map { item ->
                        val base = item.toMeta()
                        val enriched = extraById[base.id]
                        if (enriched != null) {
                            base.copy(
                                runtime = enriched.runtime,
                                imdbRating = enriched.imdbRating,
                                genres = enriched.genres,
                                poster = enriched.poster,
                                background = enriched.background,
                            )
                        } else {
                            base
                        }
                    },
                )
            }

            val byId = LinkedHashMap<String, Meta>()
            for (row in baseRows) for (m in row.metas) byId[m.id] = m
            for ((id, m) in extraById) byId.putIfAbsent(id, m)

            fun resolve(ids: List<String>): List<Meta> = ids.mapNotNull { byId[it] }

            fun moodMetas(rowIds: List<String>, preferred: List<String> = emptyList()): List<Meta> {
                val ids = LinkedHashSet<String>()
                ids.addAll(preferred)
                for (row in baseRows) if (row.id in rowIds) for (m in row.metas) ids.add(m.id)
                return ids.mapNotNull { byId[it] }.filter { it.type == "movie" && runtimeMinutes(it) >= 60 }
            }

            val moods = listOf(
                MidwinterMood("romance", "Christmas romance", moodMetas(listOf("romance"), listOf("tt0457939", "tt0314331", "tt0114924", "tt8623904", "tt2402927", "tt0098635"))),
                MidwinterMood("family", "Family night", moodMetas(listOf("family", "animated"), listOf("tt4729430", "tt0338348", "tt1430607", "tt0104940", "tt0319343", "tt0111070", "tt0099785"))),
                MidwinterMood("classics", "Christmas classics", moodMetas(listOf("classics"))),
                MidwinterMood("dark", "Dark Christmas", moodMetas(listOf("dark"))),
                MidwinterMood("unusual", "Not your usual Christmas", moodMetas(listOf("unusual"))),
            ).filter { it.metas.isNotEmpty() }

            val postcards = festival.world.mapIndexedNotNull { idx, id ->
                val meta = byId[id] ?: return@mapIndexedNotNull null
                val place = postcardPlaces.getOrNull(idx) ?: return@mapIndexedNotNull null
                place to meta
            }

            val creators = festival.people.mapNotNull { p ->
                val items = resolve(p.ids)
                if (items.isEmpty()) null else MidwinterSpotlight(p.name, byId[p.lead] ?: items.firstOrNull(), items, p.portrait)
            }
            val stars = festival.stars.mapNotNull { p ->
                val items = resolve(p.ids)
                if (items.isEmpty()) null else MidwinterSpotlight(p.name, byId[p.lead] ?: items.firstOrNull(), items, p.portrait)
            }
            val collections = baseRows.filter { it.id in collectionRowIds && it.metas.isNotEmpty() }

            MidwinterData(
                rows = baseRows,
                advent = resolve(index.advent),
                afterChristmas = resolve(index.afterChristmas),
                homePicks = resolve(index.home),
                heroExtras = resolve(heroExtraIds),
                creators = creators,
                collections = collections,
                stars = stars,
                shows = resolve(festival.shows),
                afterDark = byId["tt3850590"],
                specials = resolve(festival.special),
                postcards = postcards,
                carols = resolve(carolIds),
                books = festival.books,
                manga = festival.manga,
                moods = moods,
            )
        }.getOrDefault(MidwinterData())
        if (!built.isEmpty) cached = built
        return built
    }
}
