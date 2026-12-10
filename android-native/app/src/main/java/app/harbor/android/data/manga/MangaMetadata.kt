// Mirrors PC src/lib/manga/mangaupdates.ts, src/lib/manga/collections.ts, src/lib/manga/universes.ts,
// src/lib/manga/tracking-anilist.ts, src/lib/manga/tracking-mal.ts, src/lib/manga/book-physics.ts,
// src/lib/manga/book-spread-layout.ts, src/lib/manga/spread-layout.ts, and src/lib/manga/border-crop.ts.
package app.harbor.android.data.manga

import android.graphics.Bitmap
import android.graphics.Color
import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import app.harbor.android.data.TrackerAuth
import app.harbor.android.data.TrackerSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ---- MangaUpdates API (mirrors src/lib/manga/mangaupdates.ts) ----

@Serializable
data class MangaUpdatesAuthor(val name: String, val role: String = "Author")

@Serializable
data class MangaUpdatesRelated(val id: Long, val title: String, val relation: String? = null)

@Serializable
data class MangaUpdatesInfo(
    val seriesId: Long,
    val url: String = "",
    val title: String,
    val altTitles: List<String> = emptyList(),
    val description: String? = null,
    val image: String? = null,
    val type: String? = null,
    val year: String? = null,
    val rating: Double? = null,
    val ratingVotes: Int? = null,
    val rankYear: Int? = null,
    val genres: List<String> = emptyList(),
    val categories: List<String> = emptyList(),
    val status: String? = null,
    val completed: Boolean? = null,
    val licensed: Boolean? = null,
    val latestChapter: Int? = null,
    val authors: List<MangaUpdatesAuthor> = emptyList(),
    val publishers: List<String> = emptyList(),
    val animeStart: String? = null,
    val animeEnd: String? = null,
    val related: List<MangaUpdatesRelated> = emptyList(),
    val recommendations: List<MangaUpdatesRelated> = emptyList(),
)

object MangaUpdatesApi {
    private const val BASE = "https://api.mangaupdates.com/v1"
    private val cache = ConcurrentHashMap<String, MangaUpdatesInfo>()

    private fun stripHtml(s: String?): String? = s
        ?.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        ?.replace(Regex("<[^>]+>"), "")
        ?.replace("&nbsp;", " ")
        ?.replace("&amp;", "&")
        ?.replace("&quot;", "\"")
        ?.replace("&#039;", "'")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    suspend fun lookup(title: String): MangaUpdatesInfo? = withContext(Dispatchers.IO) {
        val clean = stripColorTag(title).trim()
        if (clean.length < 2) return@withContext null
        val key = clean.lowercase(Locale.ROOT)
        cache[key]?.let { return@withContext it }

        runCatching {
            val payload = buildJsonObject {
                put("search", clean)
                put("perpage", 5)
            }.toString()
            val req = Request.Builder()
                .url("$BASE/series/search")
                .header("User-Agent", Net.USER_AGENT)
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
            val searchBody = Net.client.newCall(req).await { resp ->
                if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
            val results = (Net.json.parseToJsonElement(searchBody).jsonObject["results"] as? JsonArray).orEmpty()
            val bestId = results.mapNotNull { el ->
                val rec = (el as? JsonObject)?.get("record") as? JsonObject ?: return@mapNotNull null
                val sid = rec["series_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
                val t = rec["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                sid to t
            }.firstOrNull { (_, t) -> isConfidentTitleMatch(clean, t) }?.first
                ?: results.firstOrNull()?.let { el ->
                    ((el as? JsonObject)?.get("record") as? JsonObject)?.get("series_id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                }
                ?: return@withContext null

            val detailBody = Net.get("$BASE/series/$bestId", maxBytes = 2L * 1024 * 1024)
            val r = Net.json.parseToJsonElement(detailBody).jsonObject
            val info = parseSeries(r) ?: return@withContext null
            cache[key] = info
            info
        }.getOrNull()
    }

    private fun parseSeries(r: JsonObject): MangaUpdatesInfo? {
        val sid = r["series_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return null
        val title = r["title"]?.jsonPrimitive?.contentOrNull ?: return null
        val imgObj = (r["image"] as? JsonObject)?.get("url") as? JsonObject
        val animeObj = r["anime"] as? JsonObject
        val rankPos = (r["rank"] as? JsonObject)?.get("position") as? JsonObject
        return MangaUpdatesInfo(
            seriesId = sid,
            url = r["url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            title = title,
            altTitles = (r["associated"] as? JsonArray).orEmpty().mapNotNull {
                (it as? JsonObject)?.get("title")?.jsonPrimitive?.contentOrNull
            },
            description = stripHtml(r["description"]?.jsonPrimitive?.contentOrNull),
            image = imgObj?.get("original")?.jsonPrimitive?.contentOrNull
                ?: imgObj?.get("thumb")?.jsonPrimitive?.contentOrNull,
            type = r["type"]?.jsonPrimitive?.contentOrNull,
            year = r["year"]?.jsonPrimitive?.contentOrNull,
            rating = r["bayesian_rating"]?.jsonPrimitive?.doubleOrNull,
            ratingVotes = r["rating_votes"]?.jsonPrimitive?.intOrNull,
            rankYear = rankPos?.get("year")?.jsonPrimitive?.intOrNull,
            genres = (r["genres"] as? JsonArray).orEmpty().mapNotNull {
                (it as? JsonObject)?.get("genre")?.jsonPrimitive?.contentOrNull
            },
            categories = (r["categories"] as? JsonArray).orEmpty()
                .mapNotNull { it as? JsonObject }
                .sortedByDescending { it["votes"]?.jsonPrimitive?.intOrNull ?: 0 }
                .take(12)
                .mapNotNull { it["category"]?.jsonPrimitive?.contentOrNull },
            status = r["status"]?.jsonPrimitive?.contentOrNull,
            completed = r["completed"]?.jsonPrimitive?.booleanOrNull,
            licensed = r["licensed"]?.jsonPrimitive?.booleanOrNull,
            latestChapter = r["latest_chapter"]?.jsonPrimitive?.intOrNull,
            authors = (r["authors"] as? JsonArray).orEmpty().mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val name = o["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                MangaUpdatesAuthor(name, o["type"]?.jsonPrimitive?.contentOrNull ?: "Author")
            },
            publishers = (r["publishers"] as? JsonArray).orEmpty().mapNotNull {
                (it as? JsonObject)?.get("publisher_name")?.jsonPrimitive?.contentOrNull
            },
            animeStart = animeObj?.get("start")?.jsonPrimitive?.contentOrNull,
            animeEnd = animeObj?.get("end")?.jsonPrimitive?.contentOrNull,
            related = (r["related_series"] as? JsonArray).orEmpty().mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val id = o["related_series_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
                val t = o["related_series_name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                MangaUpdatesRelated(id, t, o["relation_type"]?.jsonPrimitive?.contentOrNull)
            },
            recommendations = (r["recommendations"] as? JsonArray).orEmpty().mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val id = o["series_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
                val t = o["series_name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                MangaUpdatesRelated(id, t)
            },
        )
    }

    /** Extracts the manga chapter number where the anime adaptation ends (mirrors PC anime-coverage.tsx). */
    fun animeEndChapter(info: MangaUpdatesInfo?): Int? {
        val raw = info?.animeEnd ?: return null
        val match = Regex("(?:Ch(?:ap(?:ter)?)?\\.?\\s*)(\\d+)", RegexOption.IGNORE_CASE).find(raw)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()
    }
}

// ---- Curated Manga Collections (mirrors src/lib/manga/collections.ts) ----

data class MangaCollection(
    val id: String,
    val name: String,
    val subtitle: String,
    val badge: String,
    val award: Boolean = false,
    val titles: List<String>,
)

val MANGA_COLLECTIONS: List<MangaCollection> = listOf(
    MangaCollection(
        id = "popular",
        name = "Most Popular",
        subtitle = "What everyone is reading",
        badge = "Most Popular",
        titles = listOf(
            "One Piece", "Jujutsu Kaisen", "My Dress-Up Darling", "Bleach", "Black Clover",
            "The Apothecary Diaries", "Naruto", "My Hero Academia", "Kaiju No. 8", "Chainsaw Man",
            "Spy x Family", "Blue Lock", "Sakamoto Days", "One Punch Man", "Solo Leveling",
            "Dandadan", "Oshi no Ko", "Hell's Paradise", "Wind Breaker", "Kagurabachi",
        ),
    ),
    MangaCollection(
        id = "acclaimed",
        name = "Critically Acclaimed",
        subtitle = "Beloved by readers and critics",
        badge = "Critically Acclaimed",
        titles = listOf(
            "Vinland Saga", "Berserk", "Monster", "20th Century Boys", "Pluto", "Vagabond",
            "Slam Dunk", "Fullmetal Alchemist", "Frieren: Beyond Journey's End", "Chainsaw Man",
            "Goodnight Punpun", "A Silent Voice", "Blade of the Immortal", "Nausicaa of the Valley of the Wind",
            "Fire Punch", "Dorohedoro", "Made in Abyss", "Witch Hat Atelier", "Delicious in Dungeon",
            "A Bride's Story", "Golden Kamuy", "March Comes in Like a Lion", "Kingdom", "Akira",
            "Death Note", "Mushishi", "Solanin", "Planetes", "Real", "Homunculus", "The Climber",
            "Uzumaki", "Ping Pong", "Nana", "Beastars", "Look Back", "Medalist", "Hirayasumi",
        ),
    ),
    MangaCollection(
        id = "anime-expo",
        name = "Featured at Anime Expo",
        subtitle = "Spotlighted at the show",
        badge = "Anime Expo",
        titles = listOf(
            "Jujutsu Kaisen", "Haikyu!!", "Attack on Titan", "The Apothecary Diaries",
            "Bungo Stray Dogs", "My Dress-Up Darling", "My Hero Academia", "Black Clover",
            "The Seven Deadly Sins", "Fire Force", "Tokyo Revengers", "Lycoris Recoil",
        ),
    ),
    MangaCollection(
        id = "eisner",
        name = "Eisner Award Winners",
        subtitle = "The comics industry's highest honor",
        badge = "Eisner Winner",
        award = true,
        titles = listOf(
            "Old Boy", "Tekkonkinkreet", "Dororo", "A Drifting Life", "20th Century Boys",
            "Onward Towards Our Noble Deaths", "Showa: A History of Japan", "My Brother's Husband",
            "Tokyo Tarareba Girls", "Cats of the Louvre", "Witch Hat Atelier", "Remina",
            "Lovesickness", "Shuna's Journey", "My Picture Diary", "Tokyo These Days",
        ),
    ),
    MangaCollection(
        id = "harvey",
        name = "Harvey Award Winners",
        subtitle = "Best Manga honorees",
        badge = "Harvey Winner",
        award = true,
        titles = listOf(
            "Attack on Titan", "My Lesbian Experience with Loneliness", "My Hero Academia",
            "Witch Hat Atelier", "Chainsaw Man", "Delicious in Dungeon",
        ),
    ),
    MangaCollection(
        id = "seiun",
        name = "Seiun Award Winners",
        subtitle = "Japan's top science-fiction comic honor",
        badge = "Seiun Winner",
        award = true,
        titles = listOf(
            "To Terra...", "Domu: A Child's Dream", "Appleseed", "Urusei Yatsura", "Mermaid Saga",
            "Nausicaa of the Valley of the Wind", "Parasyte", "Cardcaptor Sakura", "Planetes",
            "Yokohama Kaidashi Kikou", "20th Century Boys", "Trigun Maximum", "Pluto",
            "Fullmetal Alchemist", "Knights of Sidonia", "Girls' Last Tour",
            "Orb: On the Movements of the Earth", "Delicious in Dungeon", "Land of the Lustrous",
        ),
    ),
)

/** Collections by normalized title, built once: cover cards look this up for every manga they show. */
private val collectionsByTitleKey: Map<String, List<MangaCollection>> by lazy {
    buildMap<String, MutableList<MangaCollection>> {
        for (col in MANGA_COLLECTIONS) for (t in col.titles.map(::titleMatchKey).filter { it.isNotEmpty() }.toSet()) {
            getOrPut(t) { mutableListOf() }.add(col)
        }
    }
}

fun collectionsForTitle(title: String): List<MangaCollection> =
    titleMatchKey(title).takeIf { it.isNotEmpty() }?.let { collectionsByTitleKey[it] }.orEmpty()

/** Mirrors PC src/views/manga/collection-badge.tsx asset lookup. */
fun badgeAssetForCollection(id: String): String? = when (id) {
    "popular", "acclaimed", "anime-expo", "eisner", "harvey", "seiun" ->
        "file:///android_asset/manga-badges/$id.png"
    else -> null
}

// ---- Curated Manga Universes (mirrors src/lib/manga/universes.ts) ----

data class MangaUniverse(
    val id: String,
    val name: String,
    val query: String,
    val accentHue: Float,
    val backdrop: String,
    val logo: String? = null,
)

private const val TVDB = "https://artworks.thetvdb.com/banners"
private const val ANI_BANNER = "https://s4.anilist.co/file/anilistcdn/media/anime/banner"

val MANGA_UNIVERSES: List<MangaUniverse> = listOf(
    MangaUniverse("one-piece", "One Piece", "One Piece", 28f, "$TVDB/fanart/original/81797-1.jpg", "$TVDB/v4/series/81797/clearlogo/611b8b4986d6a.png"),
    MangaUniverse("naruto", "Naruto", "Naruto", 32f, "$TVDB/fanart/original/78857-1.jpg", "$TVDB/v4/series/78857/clearlogo/611b76f97bb32.png"),
    MangaUniverse("bleach", "Bleach", "Bleach", 215f, "$TVDB/fanart/original/74796-1.jpg", "$TVDB/v4/series/74796/clearlogo/611b91e078c08.png"),
    MangaUniverse("jujutsu-kaisen", "Jujutsu Kaisen", "Jujutsu Kaisen", 265f, "$TVDB/v4/series/377543/backgrounds/6075e8c26c164.jpg", "$TVDB/v4/series/377543/clearlogo/611c7d09c44ce.png"),
    MangaUniverse("attack-on-titan", "Attack on Titan", "Attack on Titan", 15f, "$TVDB/fanart/original/267440-1.jpg", "$TVDB/v4/series/267440/clearlogo/611bb6c4166d1.png"),
    MangaUniverse("demon-slayer", "Demon Slayer", "Demon Slayer", 175f, "$TVDB/v4/series/348545/backgrounds/621276775a811.jpg", "$TVDB/v4/series/348545/clearlogo/611c56d99a312.png"),
    MangaUniverse("chainsaw-man", "Chainsaw Man", "Chainsaw Man", 8f, "$TVDB/v4/series/397934/backgrounds/62f7545a78181.jpg", "$TVDB/v4/series/397934/clearlogo/6346d92034848.png"),
    MangaUniverse("hunter-x-hunter", "Hunter x Hunter", "Hunter x Hunter", 135f, "$TVDB/fanart/original/79076-1.jpg", "$TVDB/v4/series/79076/clearlogo/611bd1a41c0d3.png"),
    MangaUniverse("dragon-ball", "Dragon Ball", "Dragon Ball", 65f, "$TVDB/fanart/original/76666-2.jpg", "$TVDB/v4/series/76666/clearlogo/611b6f5db10ae.png"),
    MangaUniverse("berserk", "Berserk", "Berserk", 350f, "$TVDB/fanart/original/73752-1.jpg", "$TVDB/v4/series/73752/clearlogo/611b9d7ba58fb.png"),
    MangaUniverse("spy-x-family", "Spy x Family", "Spy x Family", 330f, "$TVDB/v4/series/405920/backgrounds/6181af0258553.jpg", "$TVDB/v4/series/405920/clearlogo/6a13086a2a311.png"),
    MangaUniverse("fullmetal-alchemist", "Fullmetal Alchemist", "Fullmetal Alchemist", 45f, "$ANI_BANNER/5114-q0V5URebphSG.jpg", "$TVDB/v4/series/85249/clearlogo/65d55fa6168c7.png"),
    MangaUniverse("death-note", "Death Note", "Death Note", 0f, "$ANI_BANNER/1535.jpg", "$TVDB/v4/series/79481/clearlogo/689f8d7181f1d.png"),
    MangaUniverse("tokyo-ghoul", "Tokyo Ghoul", "Tokyo Ghoul", 275f, "$ANI_BANNER/20605-RCJ7M71zLmrh.jpg", "$TVDB/v4/series/281249/clearlogo/611ba41336564.png"),
    MangaUniverse("one-punch-man", "One Punch Man", "One Punch-Man", 50f, "$ANI_BANNER/21087-sHb9zUZFsHe1.jpg", "$TVDB/v4/series/293088/clearlogo/611bb0fee38ac.png"),
    MangaUniverse("jojo", "JoJo's Bizarre Adventure", "JoJo's Bizarre Adventure", 300f, "$ANI_BANNER/666-emK2J3PsdHb2.jpg", "$TVDB/v4/series/262954/clearlogo/611bf2a856cb3.png"),
    MangaUniverse("vinland-saga", "Vinland Saga", "Vinland Saga", 30f, "$ANI_BANNER/101348-pivKKffCAwAY.jpg", "$TVDB/v4/series/359274/clearlogo/611d013a43e48.png"),
    MangaUniverse("black-clover", "Black Clover", "Black Clover", 340f, "$ANI_BANNER/97940-1URQdQ4U1a0b.jpg", "$TVDB/v4/series/331753/clearlogo/611c1abd9aca1.png"),
    MangaUniverse("blue-lock", "Blue Lock", "Blue Lock", 230f, "$ANI_BANNER/137822-oevspckMGLuY.jpg", "$TVDB/v4/series/408629/clearlogo/6693f3da9b416.png"),
    MangaUniverse("solo-leveling", "Solo Leveling", "Solo Leveling", 260f, "$ANI_BANNER/151807-37yfQA3ym8PA.jpg", "$TVDB/v4/series/389597/clearlogo/6749c5054f0aa.png"),
    MangaUniverse("frieren", "Frieren", "Frieren", 115f, "$ANI_BANNER/154587-ivXNJ23SM1xB.jpg", "$TVDB/v4/series/424536/clearlogo/65d798fbd2f61.png"),
    MangaUniverse("vagabond", "Vagabond", "Vagabond", 35f, "https://s4.anilist.co/file/anilistcdn/media/manga/banner/30656-XYzvRlsc3iK4.jpg"),
)

// ---- AniList & MAL Manga Lists (mirrors src/lib/anilist/manga-lists.ts & use-anilist-manga-rails.ts) ----

data class MangaTrackerListItem(
    val mediaId: Int,
    val title: String,
    val altTitle: String? = null,
    val cover: String? = null,
    val status: String,
    val progress: Int = 0,
    val totalChapters: Int? = null,
    val year: Int? = null,
    val score: Double? = null,
    val isPrivate: Boolean = false,
) {
    fun toSummary(prefix: String = "anilist"): MangaSummary = MangaSummary(
        id = "$prefix:$mediaId",
        title = title,
        altTitle = altTitle,
        cover = cover,
        year = year,
        lastChapter = totalChapters?.toString(),
    )
}

data class MangaTrackerListRail(
    val key: String,
    val title: String,
    val items: List<MangaTrackerListItem>,
)

object AniListMangaLists {
    private val cache = ConcurrentHashMap<String, List<MangaTrackerListRail>>()

    private val RAIL_ORDER = listOf(
        Triple("reading", "Reading", setOf("CURRENT", "REPEATING")),
        Triple("planning", "Plan to Read", setOf("PLANNING")),
        Triple("completed", "Completed", setOf("COMPLETED")),
        Triple("paused", "On Hold", setOf("PAUSED")),
        Triple("dropped", "Dropped", setOf("DROPPED")),
    )

    val STATUS_OPTIONS = listOf(
        "CURRENT" to "Reading",
        "PLANNING" to "Plan to Read",
        "COMPLETED" to "Completed",
        "REPEATING" to "Rereading",
        "PAUSED" to "On Hold",
        "DROPPED" to "Dropped",
    )

    fun cached(auth: TrackerAuth?): List<MangaTrackerListRail>? {
        val key = auth?.accountIdentity?.toString() ?: return null
        return cache[key]
    }

    fun invalidate() {
        cache.clear()
    }

    suspend fun fetchRails(auth: TrackerAuth, forceRefresh: Boolean = false): List<MangaTrackerListRail> = withContext(Dispatchers.IO) {
        val token = auth.accessToken?.takeIf { it.isNotBlank() } ?: return@withContext emptyList()
        val key = auth.accountIdentity.toString()
        if (!forceRefresh) cache[key]?.let { return@withContext it }

        runCatching {
            val viewerBody = buildJsonObject {
                put("query", "query { Viewer { id } }")
            }.toString()
            val viewerReq = Request.Builder()
                .url("https://graphql.anilist.co")
                .header("Authorization", "Bearer $token")
                .header("Content-Type", "application/json")
                .post(viewerBody.toRequestBody("application/json".toMediaType()))
                .build()
            val viewerText = Net.client.newCall(viewerReq).await { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
            val userId = (Net.json.parseToJsonElement(viewerText).jsonObject["data"] as? JsonObject)
                ?.get("Viewer")?.let { it as? JsonObject }?.get("id")?.jsonPrimitive?.intOrNull
                ?: return@runCatching cache[key].orEmpty()

            val collectionQuery = """
                query (${'$'}userId: Int) {
                  MediaListCollection(userId: ${'$'}userId, type: MANGA) {
                    lists {
                      status
                      name
                      isCustomList
                      entries {
                        id
                        status
                        progress
                        score
                        private
                        media {
                          id
                          idMal
                          title { romaji english native userPreferred }
                          coverImage { extraLarge large medium }
                          format
                          chapters
                          seasonYear
                        }
                      }
                    }
                  }
                }
            """.trimIndent()
            val colBody = buildJsonObject {
                put("query", collectionQuery)
                put("variables", buildJsonObject { put("userId", userId) })
            }.toString()
            val colReq = Request.Builder()
                .url("https://graphql.anilist.co")
                .header("Authorization", "Bearer $token")
                .header("Content-Type", "application/json")
                .post(colBody.toRequestBody("application/json".toMediaType()))
                .build()
            val colText = Net.client.newCall(colReq).await { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
            val lists = (Net.json.parseToJsonElement(colText).jsonObject["data"] as? JsonObject)
                ?.get("MediaListCollection")?.let { it as? JsonObject }
                ?.get("lists") as? JsonArray ?: return@runCatching cache[key].orEmpty()

            val byStatus = LinkedHashMap<String, MutableList<MangaTrackerListItem>>()
            val customRails = mutableListOf<MangaTrackerListRail>()
            val seen = HashSet<Int>()

            for (rawGroup in lists) {
                val g = rawGroup as? JsonObject ?: continue
                val isCustom = g["isCustomList"]?.jsonPrimitive?.booleanOrNull == true
                val gStatus = g["status"]?.jsonPrimitive?.contentOrNull
                val gName = g["name"]?.jsonPrimitive?.contentOrNull?.trim()
                val rawEntries = g["entries"] as? JsonArray ?: continue

                val parsed = rawEntries.mapNotNull { el ->
                    val entry = el as? JsonObject ?: return@mapNotNull null
                    val media = entry["media"] as? JsonObject ?: return@mapNotNull null
                    if (media["format"]?.jsonPrimitive?.contentOrNull == "NOVEL") return@mapNotNull null
                    val id = media["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                    val titleObj = media["title"] as? JsonObject
                    val title = titleObj?.get("english")?.jsonPrimitive?.contentOrNull
                        ?: titleObj?.get("userPreferred")?.jsonPrimitive?.contentOrNull
                        ?: titleObj?.get("romaji")?.jsonPrimitive?.contentOrNull
                        ?: return@mapNotNull null
                    val alt = titleObj?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it != title }
                    val coverObj = media["coverImage"] as? JsonObject
                    val cover = coverObj?.get("extraLarge")?.jsonPrimitive?.contentOrNull
                        ?: coverObj?.get("large")?.jsonPrimitive?.contentOrNull
                        ?: coverObj?.get("medium")?.jsonPrimitive?.contentOrNull
                    MangaTrackerListItem(
                        mediaId = id,
                        title = title,
                        altTitle = alt,
                        cover = cover,
                        status = entry["status"]?.jsonPrimitive?.contentOrNull ?: gStatus ?: "CURRENT",
                        progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0,
                        totalChapters = media["chapters"]?.jsonPrimitive?.intOrNull,
                        year = media["seasonYear"]?.jsonPrimitive?.intOrNull,
                        score = entry["score"]?.jsonPrimitive?.doubleOrNull,
                        isPrivate = entry["private"]?.jsonPrimitive?.booleanOrNull == true,
                    )
                }

                if (isCustom) {
                    if (!gName.isNullOrBlank() && parsed.isNotEmpty()) {
                        customRails += MangaTrackerListRail("custom:$gName", gName, parsed)
                    }
                    continue
                }
                if (gStatus != null) {
                    val bucket = byStatus.getOrPut(gStatus) { mutableListOf() }
                    for (item in parsed) {
                        if (seen.add(item.mediaId)) bucket += item
                    }
                }
            }

            val ordered = mutableListOf<MangaTrackerListRail>()
            for ((rKey, rTitle, statuses) in RAIL_ORDER) {
                val items = statuses.flatMap { byStatus[it].orEmpty() }
                if (items.isNotEmpty()) ordered += MangaTrackerListRail(rKey, rTitle, items)
            }
            ordered += customRails
            cache[key] = ordered
            ordered
        }.getOrElse { cache[key].orEmpty() }
    }

    suspend fun findByTitle(auth: TrackerAuth, title: String): MangaTrackerListItem? = withContext(Dispatchers.IO) {
        val token = auth.accessToken?.takeIf { it.isNotBlank() } ?: return@withContext null
        runCatching {
            val q = """
                query (${'$'}q: String) {
                  Page(perPage: 5) {
                    media(search: ${'$'}q, type: MANGA) {
                      id
                      chapters
                      seasonYear
                      format
                      title { romaji english native userPreferred }
                      coverImage { extraLarge large }
                      mediaListEntry { status progress score private }
                    }
                  }
                }
            """.trimIndent()
            val body = buildJsonObject {
                put("query", q)
                put("variables", buildJsonObject { put("q", stripColorTag(title)) })
            }.toString()
            val req = Request.Builder()
                .url("https://graphql.anilist.co")
                .header("Authorization", "Bearer $token")
                .header("Content-Type", "application/json")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            val text = Net.client.newCall(req).await { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
            val list = (Net.json.parseToJsonElement(text).jsonObject["data"] as? JsonObject)
                ?.get("Page")?.let { it as? JsonObject }?.get("media") as? JsonArray ?: return@runCatching null
            val hit = list.mapNotNull { it as? JsonObject }.firstOrNull { m ->
                if (m["format"]?.jsonPrimitive?.contentOrNull == "NOVEL") return@firstOrNull false
                val t = m["title"] as? JsonObject
                listOfNotNull(
                    t?.get("english")?.jsonPrimitive?.contentOrNull,
                    t?.get("userPreferred")?.jsonPrimitive?.contentOrNull,
                    t?.get("romaji")?.jsonPrimitive?.contentOrNull,
                    t?.get("native")?.jsonPrimitive?.contentOrNull,
                ).any { isConfidentTitleMatch(title, it) }
            } ?: return@runCatching null
            val id = hit["id"]?.jsonPrimitive?.intOrNull ?: return@runCatching null
            val t = hit["title"] as? JsonObject
            val entry = hit["mediaListEntry"] as? JsonObject
            val coverObj = hit["coverImage"] as? JsonObject
            MangaTrackerListItem(
                mediaId = id,
                title = t?.get("english")?.jsonPrimitive?.contentOrNull
                    ?: t?.get("userPreferred")?.jsonPrimitive?.contentOrNull
                    ?: t?.get("romaji")?.jsonPrimitive?.contentOrNull ?: title,
                cover = coverObj?.get("extraLarge")?.jsonPrimitive?.contentOrNull ?: coverObj?.get("large")?.jsonPrimitive?.contentOrNull,
                status = entry?.get("status")?.jsonPrimitive?.contentOrNull ?: "",
                progress = entry?.get("progress")?.jsonPrimitive?.intOrNull ?: 0,
                totalChapters = hit["chapters"]?.jsonPrimitive?.intOrNull,
                year = hit["seasonYear"]?.jsonPrimitive?.intOrNull,
                score = entry?.get("score")?.jsonPrimitive?.doubleOrNull,
                isPrivate = entry?.get("private")?.jsonPrimitive?.booleanOrNull == true,
            )
        }.getOrNull()
    }

    suspend fun saveEntry(
        auth: TrackerAuth,
        mediaId: Int,
        status: String? = null,
        progress: Int? = null,
        isPrivate: Boolean? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val token = auth.accessToken?.takeIf { it.isNotBlank() } ?: return@withContext false
        val ok = runCatching {
            val doc = """
                mutation (${'$'}id: Int, ${'$'}status: MediaListStatus, ${'$'}progress: Int, ${'$'}private: Boolean) {
                  SaveMediaListEntry(mediaId: ${'$'}id, status: ${'$'}status, progress: ${'$'}progress, private: ${'$'}private) {
                    id status progress
                  }
                }
            """.trimIndent()
            val vars = buildJsonObject {
                put("id", mediaId)
                status?.let { put("status", it) }
                progress?.let { put("progress", it) }
                isPrivate?.let { put("private", it) }
            }
            val req = Request.Builder()
                .url("https://graphql.anilist.co")
                .header("Authorization", "Bearer $token")
                .header("Content-Type", "application/json")
                .post(buildJsonObject { put("query", doc); put("variables", vars) }.toString().toRequestBody("application/json".toMediaType()))
                .build()
            Net.client.newCall(req).await { it.isSuccessful }
        }.getOrDefault(false)
        if (ok) invalidate()
        ok
    }
}

object MalMangaLists {
    private val cache = ConcurrentHashMap<String, List<MangaTrackerListRail>>()

    private val RAIL_ORDER = listOf(
        Triple("reading", "Reading", setOf("reading")),
        Triple("planning", "Plan to Read", setOf("plan_to_read")),
        Triple("completed", "Completed", setOf("completed")),
        Triple("paused", "On Hold", setOf("on_hold")),
        Triple("dropped", "Dropped", setOf("dropped")),
    )

    val STATUS_OPTIONS = listOf(
        "reading" to "Reading",
        "plan_to_read" to "Plan to Read",
        "completed" to "Completed",
        "on_hold" to "On Hold",
        "dropped" to "Dropped",
    )

    fun cached(auth: TrackerAuth?): List<MangaTrackerListRail>? {
        val key = auth?.accountIdentity?.toString() ?: return null
        return cache[key]
    }

    fun invalidate() {
        cache.clear()
    }

    suspend fun fetchRails(auth: TrackerAuth, forceRefresh: Boolean = false): List<MangaTrackerListRail> = withContext(Dispatchers.IO) {
        val token = auth.accessToken?.takeIf { it.isNotBlank() } ?: return@withContext emptyList()
        val key = auth.accountIdentity.toString()
        if (!forceRefresh) cache[key]?.let { return@withContext it }

        runCatching {
            val req = Request.Builder()
                .url("https://api.myanimelist.net/v2/users/@me/mangalist?fields=list_status,num_chapters,start_date,media_type&limit=250&nsfw=true")
                .header("Authorization", "Bearer $token")
                .build()
            val text = Net.client.newCall(req).await { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
            val data = Net.json.parseToJsonElement(text).jsonObject["data"] as? JsonArray ?: return@runCatching cache[key].orEmpty()
            val byStatus = LinkedHashMap<String, MutableList<MangaTrackerListItem>>()
            for (el in data) {
                val obj = el as? JsonObject ?: continue
                val node = obj["node"] as? JsonObject ?: continue
                val mediaType = node["media_type"]?.jsonPrimitive?.contentOrNull
                if (mediaType == "light_novel" || mediaType == "novel") continue
                val id = node["id"]?.jsonPrimitive?.intOrNull ?: continue
                val title = node["title"]?.jsonPrimitive?.contentOrNull ?: continue
                val pic = node["main_picture"] as? JsonObject
                val cover = pic?.get("large")?.jsonPrimitive?.contentOrNull ?: pic?.get("medium")?.jsonPrimitive?.contentOrNull
                val ls = obj["list_status"] as? JsonObject
                val status = ls?.get("status")?.jsonPrimitive?.contentOrNull ?: "reading"
                val progress = ls?.get("num_chapters_read")?.jsonPrimitive?.intOrNull ?: 0
                val score = ls?.get("score")?.jsonPrimitive?.doubleOrNull
                val year = node["start_date"]?.jsonPrimitive?.contentOrNull?.take(4)?.toIntOrNull()
                val item = MangaTrackerListItem(
                    mediaId = id,
                    title = title,
                    cover = cover,
                    status = status,
                    progress = progress,
                    totalChapters = node["num_chapters"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 },
                    year = year,
                    score = score,
                )
                byStatus.getOrPut(status) { mutableListOf() } += item
            }
            val ordered = RAIL_ORDER.mapNotNull { (rKey, rTitle, statuses) ->
                val items = statuses.flatMap { byStatus[it].orEmpty() }
                if (items.isNotEmpty()) MangaTrackerListRail(rKey, rTitle, items) else null
            }
            cache[key] = ordered
            ordered
        }.getOrElse { cache[key].orEmpty() }
    }

    suspend fun saveEntry(auth: TrackerAuth, mediaId: Int, status: String? = null, progress: Int? = null): Boolean = withContext(Dispatchers.IO) {
        val token = auth.accessToken?.takeIf { it.isNotBlank() } ?: return@withContext false
        val ok = runCatching {
            val form = FormBody.Builder().apply {
                status?.let { add("status", it) }
                progress?.let { add("num_chapters_read", it.toString()) }
            }.build()
            val req = Request.Builder()
                .url("https://api.myanimelist.net/v2/manga/$mediaId/my_list_status")
                .header("Authorization", "Bearer $token")
                .patch(form)
                .build()
            Net.client.newCall(req).await { it.isSuccessful }
        }.getOrDefault(false)
        if (ok) invalidate()
        ok
    }
}

// ---- AniList & MAL Manga Progress Sync (mirrors tracking-anilist.ts, tracking-mal.ts, sync.ts) ----

object MangaTrackerSync {
    suspend fun syncChapter(
        trackers: TrackerSettings,
        title: String,
        chapterNumber: Int,
    ): List<String> = withContext(Dispatchers.IO) {
        if (MangaState.prefs.value.privateReading || chapterNumber <= 0) return@withContext emptyList()
        val synced = mutableListOf<String>()
        trackers.anilist?.accessToken?.takeIf { it.isNotBlank() }?.let { token ->
            if (pushAniList(token, title, chapterNumber)) {
                AniListMangaLists.invalidate()
                synced += "AniList"
            }
        }
        trackers.mal?.accessToken?.takeIf { it.isNotBlank() }?.let { token ->
            if (pushMal(token, title, chapterNumber)) {
                MalMangaLists.invalidate()
                synced += "MyAnimeList"
            }
        }
        if (synced.isNotEmpty()) {
            MangaState.emitToast("Synced Ch. $chapterNumber to ${synced.joinToString(" & ")}")
        }
        synced
    }

    private suspend fun pushAniList(token: String, title: String, chapter: Int): Boolean = runCatching {
        val searchQuery = """
            query (${'$'}q: String) {
              Page(perPage: 5) {
                media(search: ${'$'}q, type: MANGA) {
                  id
                  chapters
                  title { romaji english native }
                  mediaListEntry { progress }
                }
              }
            }
        """.trimIndent()
        val body = buildJsonObject {
            put("query", searchQuery)
            put("variables", buildJsonObject { put("q", stripColorTag(title)) })
        }.toString()
        val req = Request.Builder()
            .url("https://graphql.anilist.co")
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val respText = Net.client.newCall(req).await { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
        val mediaList = (Net.json.parseToJsonElement(respText).jsonObject["data"] as? JsonObject)
            ?.get("Page")?.jsonObject?.get("media") as? JsonArray ?: return false
        val hit = mediaList.mapNotNull { it as? JsonObject }.firstOrNull { m ->
            val t = m["title"] as? JsonObject
            val names = listOfNotNull(
                t?.get("english")?.jsonPrimitive?.contentOrNull,
                t?.get("romaji")?.jsonPrimitive?.contentOrNull,
                t?.get("native")?.jsonPrimitive?.contentOrNull,
            )
            names.any { isConfidentTitleMatch(title, it) }
        } ?: return false
        val mediaId = hit["id"]?.jsonPrimitive?.intOrNull ?: return false
        val existing = (hit["mediaListEntry"] as? JsonObject)?.get("progress")?.jsonPrimitive?.intOrNull ?: 0
        if (chapter <= existing) return false
        val total = hit["chapters"]?.jsonPrimitive?.intOrNull ?: 0
        val status = if (total > 0 && chapter >= total) "COMPLETED" else "CURRENT"
        val saveQuery = """
            mutation (${'$'}id: Int, ${'$'}progress: Int, ${'$'}status: MediaListStatus) {
              SaveMediaListEntry(mediaId: ${'$'}id, progress: ${'$'}progress, status: ${'$'}status) { progress }
            }
        """.trimIndent()
        val saveBody = buildJsonObject {
            put("query", saveQuery)
            put("variables", buildJsonObject {
                put("id", mediaId)
                put("progress", chapter)
                put("status", status)
            })
        }.toString()
        val saveReq = Request.Builder()
            .url("https://graphql.anilist.co")
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .post(saveBody.toRequestBody("application/json".toMediaType()))
            .build()
        Net.client.newCall(saveReq).await { it.isSuccessful }
    }.getOrDefault(false)

    private suspend fun pushMal(token: String, title: String, chapter: Int): Boolean = runCatching {
        val q = URLEncoder.encode(stripColorTag(title).take(64), "UTF-8")
        val searchReq = Request.Builder()
            .url("https://api.myanimelist.net/v2/manga?q=$q&limit=5&fields=id,title,num_chapters,my_list_status")
            .header("Authorization", "Bearer $token")
            .build()
        val text = Net.client.newCall(searchReq).await { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
        val data = Net.json.parseToJsonElement(text).jsonObject["data"] as? JsonArray ?: return false
        val node = data.mapNotNull { (it as? JsonObject)?.get("node") as? JsonObject }.firstOrNull {
            isConfidentTitleMatch(title, it["title"]?.jsonPrimitive?.contentOrNull.orEmpty())
        } ?: return false
        val id = node["id"]?.jsonPrimitive?.intOrNull ?: return false
        val existing = (node["my_list_status"] as? JsonObject)?.get("num_chapters_read")?.jsonPrimitive?.intOrNull ?: 0
        if (chapter <= existing) return false
        val total = node["num_chapters"]?.jsonPrimitive?.intOrNull ?: 0
        val status = if (total > 0 && chapter >= total) "completed" else "reading"
        val form = FormBody.Builder()
            .add("status", status)
            .add("num_chapters_read", chapter.toString())
            .build()
        val patchReq = Request.Builder()
            .url("https://api.myanimelist.net/v2/manga/$id/my_list_status")
            .header("Authorization", "Bearer $token")
            .patch(form)
            .build()
        Net.client.newCall(patchReq).await { it.isSuccessful }
    }.getOrDefault(false)
}

// ---- Reader Math: Book Physics, Spread Layout & Border Crop ----

/** Mirrors PC src/lib/manga/book-physics.ts */
object BookPhysics {
    fun paperReturnProgress(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    fun physicalTurnDelta(logicalNext: Boolean, rtl: Boolean): Int =
        if (rtl) (if (logicalNext) -1 else 1) else (if (logicalNext) 1 else -1)
}

/** Mirrors PC src/lib/manga/spread-layout.ts & book-spread-layout.ts */
object SpreadLayout {
    fun buildSpreads(
        pageCount: Int,
        widePages: Set<Int>,
        singleCover: Boolean,
        smartSpreads: Boolean,
    ): List<List<Int>> {
        if (pageCount <= 0) return emptyList()
        val out = mutableListOf<List<Int>>()
        var i = 0
        if (singleCover && pageCount > 0) {
            out += listOf(0)
            i = 1
        }
        while (i < pageCount) {
            if (smartSpreads && i in widePages) {
                out += listOf(i)
                i++
            } else if (i + 1 < pageCount && !(smartSpreads && (i + 1) in widePages)) {
                out += listOf(i, i + 1)
                i += 2
            } else {
                out += listOf(i)
                i++
            }
        }
        return out
    }

    fun spreadIndexForPage(spreads: List<List<Int>>, page: Int): Int {
        val idx = spreads.indexOfFirst { page in it }
        return if (idx < 0) 0 else idx
    }
}

/** Mirrors PC src/lib/manga/border-crop.ts on Android Bitmap. */
data class BorderCropRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

object BorderCrop {
    fun detect(bitmap: Bitmap, preserveVerticalGaps: Boolean = false): BorderCropRect? {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 48 || h < 48) return null
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        fun classify(x: Int, y: Int): Int {
            val c = pixels[y * w + x]
            if (Color.alpha(c) < 8) return 1
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            val lo = min(r, min(g, b))
            val hi = max(r, max(g, b))
            return when {
                lo >= 238 && hi - lo <= 12 -> 1
                hi <= 18 -> -1
                else -> 0
            }
        }

        fun scanSide(horizontal: Boolean, reverse: Boolean): Float {
            val axis = if (horizontal) h else w
            val cross = if (horizontal) w else h
            fun at(line: Int, p: Int): Int {
                val v = if (reverse) axis - 1 - line else line
                return if (horizontal) classify(p, v) else classify(v, p)
            }
            val kind = at(0, cross / 2)
            if (kind == 0) return 0f
            val maxLines = floor(axis * 0.12).toInt()
            val minimum = max(6, ceil(axis * 0.008).toInt())
            val safety = max(2, ceil(axis * 0.002).toInt())
            for (line in 0..maxLines) {
                for (p in 0 until cross step 2) {
                    if (at(line, p) != kind) {
                        return if (line >= minimum) max(0, line - safety).toFloat() / axis else 0f
                    }
                }
            }
            return 0f
        }

        val keepRows = preserveVerticalGaps || (h.toFloat() / w.toFloat() > 2.25f)
        val rect = BorderCropRect(
            left = scanSide(false, false),
            right = scanSide(false, true),
            top = if (keepRows) 0f else scanSide(true, false),
            bottom = if (keepRows) 0f else scanSide(true, true),
        )
        return if (rect.left > 0f || rect.right > 0f || rect.top > 0f || rect.bottom > 0f) rect else null
    }

    fun applyCrop(bitmap: Bitmap, crop: BorderCropRect): Bitmap {
        val x = (bitmap.width * crop.left).roundToInt().coerceIn(0, bitmap.width - 1)
        val y = (bitmap.height * crop.top).roundToInt().coerceIn(0, bitmap.height - 1)
        val w = (bitmap.width - x - (bitmap.width * crop.right).roundToInt()).coerceAtLeast(1)
        val h = (bitmap.height - y - (bitmap.height * crop.bottom).roundToInt()).coerceAtLeast(1)
        return Bitmap.createBitmap(bitmap, x, y, w.coerceAtMost(bitmap.width - x), h.coerceAtMost(bitmap.height - y))
    }
}
