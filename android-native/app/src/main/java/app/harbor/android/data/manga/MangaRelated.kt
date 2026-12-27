package app.harbor.android.data.manga

import app.harbor.android.data.Net
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/** The anime made from a manga (PC lib/manga/related.ts). [score] is out of 10. */
data class MangaAdaptation(
    val anilistId: Int, val title: String, val cover: String?, val banner: String?,
    val format: String?, val episodes: Int?, val year: Int?, val score: Double?,
)

data class SimilarManga(val title: String, val cover: String?)

/** What AniList knows around a manga: its anime, and what its readers also liked. */
data class MangaRelated(val anime: MangaAdaptation?, val similar: List<SimilarManga>)

object MangaRelations {
    private const val TITLE = "title{english romaji}"
    private val QUERY = """
        query(${'$'}s:String){Page(perPage:1){media(search:${'$'}s,type:MANGA){
          $TITLE synonyms
          relations{edges{relationType node{id type format episodes seasonYear averageScore bannerImage startDate{year} $TITLE coverImage{extraLarge large}}}}
          recommendations(sort:RATING_DESC,perPage:14){nodes{mediaRecommendation{$TITLE coverImage{large}}}}
        }}}
    """.trimIndent()
    private val JUNK = Regex("""\b(cm|pv|commercial|promo|promotion|trailer|teaser|recap|special)\b""")
    private val SEQUEL = Regex("""season\s*[2-9]|[2-9](nd|rd|th)\s*season|part\s*[2-9]|final season|\bii+\b|arise from""")
    private val cache = ConcurrentHashMap<String, MangaRelated>()

    private fun key(title: String) = title.trim().lowercase()
    fun known(title: String?): MangaRelated? = title?.let { cache[key(it)] }

    /** Null when AniList didn't answer; empty when it doesn't have the title. */
    suspend fun of(title: String): MangaRelated? = withContext(Dispatchers.IO) {
        val clean = stripColorTag(title).trim()
        if (clean.isEmpty()) return@withContext null
        cache[key(title)]?.let { return@withContext it }
        val body = buildJsonObject {
            put("query", QUERY)
            put("variables", buildJsonObject { put("s", clean) })
        }.toString()
        try {
            parse(clean, Net.parseObject(Net.postJson("https://graphql.anilist.co", body))).also { cache[key(title)] = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    internal fun parse(title: String, root: JsonObject): MangaRelated {
        val media = root.child("data")?.child("Page")?.list("media")?.firstOrNull() as? JsonObject
        val names = media?.child("title")?.let { t -> listOfNotNull(t.text("english"), t.text("romaji")) }.orEmpty()
        val others = (media?.get("synonyms") as? JsonArray).orEmpty().mapNotNull { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
        // AniList answers with its nearest title: for a comic, some unrelated manga.
        if (media == null || names.isEmpty() || !isConfidentTitleMatch(title, names.first(), names.drop(1) + others)) return MangaRelated(null, emptyList())

        val anime = media.child("relations")?.list("edges").orEmpty().mapNotNull { it as? JsonObject }
            .filter { it.child("node")?.text("type") == "ANIME" }
            .minWithOrNull(compareBy({ rank(it) }, { it.child("node")?.let(::year) ?: 9999 }))
            ?.child("node")?.let { node ->
                MangaAdaptation(
                    anilistId = node.number("id") ?: return@let null,
                    title = name(node) ?: "Adaptation",
                    cover = node.child("coverImage")?.let { it.text("extraLarge") ?: it.text("large") },
                    banner = node.text("bannerImage"), format = node.text("format"), episodes = node.number("episodes"),
                    year = node.number("seasonYear") ?: year(node), score = node.number("averageScore")?.let { it / 10.0 },
                )
            }
        val own = names.map { it.trim().lowercase() } + title.lowercase()
        val similar = media.child("recommendations")?.list("nodes").orEmpty().mapNotNull { (it as? JsonObject)?.child("mediaRecommendation") }
            .mapNotNull { m -> name(m)?.let { SimilarManga(it, m.child("coverImage")?.text("large")) } }
            .filter { it.title.trim().lowercase() !in own }.distinctBy { it.title.trim().lowercase() }.take(12)
        return MangaRelated(anime, similar)
    }

    /** The main series first: sequels, films and promos after it, as PC. */
    private fun rank(edge: JsonObject): Int {
        val node = edge.child("node") ?: return 99
        val name = name(node).orEmpty().lowercase()
        val base = when (node.text("format")) { "TV" -> 0; "TV_SHORT" -> 1; "ONA" -> 2; "MOVIE" -> 3; "OVA", "SPECIAL" -> 4; else -> 6 }
        return base + (if (edge.text("relationType") != "ADAPTATION") 5 else 0) + (if (SEQUEL.containsMatchIn(name)) 8 else 0) + (if (JUNK.containsMatchIn(name)) 20 else 0)
    }

    private fun year(node: JsonObject) = node.child("startDate")?.number("year") ?: node.number("seasonYear")
    private fun name(node: JsonObject) = node.child("title")?.let { it.text("english") ?: it.text("romaji") }
    private fun JsonObject.child(name: String) = this[name] as? JsonObject
    private fun JsonObject.list(name: String): List<JsonElement>? = this[name] as? JsonArray
    private fun JsonObject.text(name: String) = runCatching { this[name]?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
    private fun JsonObject.number(name: String) = runCatching { this[name]?.jsonPrimitive?.intOrNull }.getOrNull()
}
