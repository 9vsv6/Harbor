// Which AniList and MyAnimeList entry a manga is (PC src/lib/manga-match.ts, tracking-anilist.ts, tracking-mal.ts).
package app.harbor.android.data.manga

import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import app.harbor.android.data.TrackerAuth
import app.harbor.android.data.TrackerSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

enum class MangaTracker(val key: String, val label: String) {
    ANILIST("anilist", "AniList"),
    MAL("mal", "MyAnimeList"),
    ;

    val statuses: List<Pair<String, String>> get() = if (this == ANILIST) AniListMangaLists.STATUS_OPTIONS else MalMangaLists.STATUS_OPTIONS

    /** The account signed in here, or null. */
    fun auth(trackers: TrackerSettings): TrackerAuth? =
        (if (this == ANILIST) trackers.anilist else trackers.mal)?.takeIf { !it.accessToken.isNullOrBlank() }

    suspend fun save(auth: TrackerAuth, id: Int, status: String, progress: Int): Boolean =
        (if (this == ANILIST) AniListMangaLists.saveEntry(auth, id, status = status, progress = progress)
        else MalMangaLists.saveEntry(auth, id, status = status, progress = progress)).also { MangaTrackerMatches.forget() }
}

/** An entry a tracker offered, with every name it knows it by. */
data class MangaTrackerHit(val item: MangaTrackerListItem, val names: List<String>, val format: String?) {
    val isNovel: Boolean get() = format == "Novel" || format == "Light novel"
}

/** The tracker takes no more requests for [waitSeconds]; AniList allows 30 a minute for everything on one connection. */
class TrackerBusy(val waitSeconds: Int) : IOException("Tracker is limiting requests")

/** The tracker no longer accepts the saved sign-in. */
class TrackerSignedOut : IOException("Tracker refused the sign-in")

object MangaTrackerMatches {
    /** Saved for a manga the reader chose not to sync. */
    const val NONE = 0

    /** Unlike [titleMatchKey] this keeps every alphabet, so two Arabic titles don't share a key. */
    internal fun key(tracker: MangaTracker, title: String): String = key(tracker.key, title)

    internal fun key(tracker: String, title: String): String =
        tracker + ":" + stripColorTag(title).lowercase(Locale.ROOT).trim()

    /** The first entry that's called exactly [title]; a novel of the same name isn't the manga. */
    internal fun pick(title: String, hits: List<MangaTrackerHit>): MangaTrackerHit? =
        hits.firstOrNull { hit -> !hit.isNovel && hit.names.any { isConfidentTitleMatch(title, it) } }

    /** The entry picked by hand for [title], else the one with the same name, else null. Throws when the tracker can't be reached. */
    suspend fun find(tracker: MangaTracker, auth: TrackerAuth, title: String): MangaTrackerHit? =
        when (val saved = MangaState.trackerMatch(tracker, title)) {
            NONE -> null
            null -> pick(title, search(tracker, auth, title, fresh = true))
            else -> byId(tracker, auth, saved)
        }

    /** The last searches, so opening the search doesn't ask again for what the page just looked up. */
    private class Answer(val hits: List<MangaTrackerHit>, val at: Long)
    private val answers = java.util.concurrent.ConcurrentHashMap<String, Answer>()

    /** An answer up to two minutes old will do unless [fresh]: the page asks anew, since reading moves the chapter. */
    suspend fun search(tracker: MangaTracker, auth: TrackerAuth, name: String, fresh: Boolean = false): List<MangaTrackerHit> {
        val q = stripColorTag(name).trim()
        val key = "${tracker.key}:${auth.accessToken.hashCode()}:$q"
        val now = System.currentTimeMillis()
        if (!fresh) answers[key]?.takeIf { now - it.at < 120_000 }?.let { return it.hits }
        return searchTwice(tracker, name, q) { ask(tracker, auth, it) }.also {
            answers.values.removeIf { a -> now - a.at >= 120_000 }
            answers[key] = Answer(it, now)
        }
    }

    /**
     * Asks for [q], then for the simplified name when nothing is called [name]: a comma or a curly
     * apostrophe can hide an entry (PC tracking-anilist.ts). If the second ask fails, the first answer stands.
     */
    internal suspend fun searchTwice(tracker: MangaTracker, name: String, q: String, ask: suspend (String) -> List<MangaTrackerHit>): List<MangaTrackerHit> {
        val hits = ask(q)
        val plain = mangaSearchTitle(name)
        if (plain.equals(q, ignoreCase = true) || plain.length < (if (tracker == MangaTracker.ANILIST) 2 else 3) || pick(name, hits) != null) return hits
        val more = try {
            ask(plain)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return hits
        }
        return (hits + more).distinctBy { it.item.mediaId }
    }

    /** An entry was changed: what the searches said about it is out of date. */
    fun forget() = answers.clear()

    private suspend fun ask(tracker: MangaTracker, auth: TrackerAuth, q: String): List<MangaTrackerHit> {
        return when {
            q.isEmpty() -> emptyList()
            tracker == MangaTracker.ANILIST -> aniList(auth, "\$q: String", "search: \$q") { put("q", q) }
            q.length < 3 -> emptyList() // MyAnimeList refuses shorter ones
            else -> {
                val json = mal(auth, "manga?q=${URLEncoder.encode(q.take(64), "UTF-8")}&limit=15&nsfw=true&fields=$MAL_FIELDS")
                (json["data"] as? JsonArray).orEmpty().mapNotNull { ((it as? JsonObject)?.get("node") as? JsonObject)?.let(::malHit) }
            }
        }
    }

    private suspend fun byId(tracker: MangaTracker, auth: TrackerAuth, id: Int): MangaTrackerHit? =
        if (tracker == MangaTracker.ANILIST) aniList(auth, "\$id: Int", "id: \$id") { put("id", id) }.firstOrNull()
        else malHit(mal(auth, "manga/$id?fields=$MAL_FIELDS"))

    private suspend fun aniList(auth: TrackerAuth, variable: String, filter: String, vars: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): List<MangaTrackerHit> {
        val query = "query ($variable) { Page(perPage: 15) { media($filter, type: MANGA) { id chapters format countryOfOrigin synonyms startDate { year } " +
            "title { romaji english native userPreferred } coverImage { large } mediaListEntry { status progress score private } } } }"
        val body = buildJsonObject { put("query", query); put("variables", buildJsonObject(vars)) }.toString()
        val json = ask(
            Request.Builder().url("https://graphql.anilist.co").header("Authorization", "Bearer ${auth.accessToken}")
                .post(body.toRequestBody("application/json".toMediaType())).build(),
        )
        val media = ((json["data"] as? JsonObject)?.get("Page") as? JsonObject)?.get("media") as? JsonArray
        return media.orEmpty().mapNotNull { (it as? JsonObject)?.let(::aniListHit) }
    }

    internal fun aniListHit(m: JsonObject): MangaTrackerHit? {
        val id = m.int("id") ?: return null
        val title = m["title"] as? JsonObject
        val names = listOf("english", "userPreferred", "romaji", "native").mapNotNull { title?.text(it) }.distinct()
        val entry = m["mediaListEntry"] as? JsonObject
        val format = when (m.text("format")) {
            "NOVEL" -> "Novel"
            "ONE_SHOT" -> "One-shot"
            else -> when (m.text("countryOfOrigin")) { "KR" -> "Manhwa"; "CN", "TW" -> "Manhua"; else -> "Manga" }
        }
        return MangaTrackerHit(
            MangaTrackerListItem(
                mediaId = id,
                title = names.firstOrNull() ?: return null,
                cover = (m["coverImage"] as? JsonObject)?.text("large"),
                status = entry?.text("status").orEmpty(),
                progress = entry?.int("progress") ?: 0,
                totalChapters = m.int("chapters")?.takeIf { it > 0 },
                year = (m["startDate"] as? JsonObject)?.int("year"),
                score = (entry?.get("score") as? JsonPrimitive)?.doubleOrNull,
                isPrivate = (entry?.get("private") as? JsonPrimitive)?.booleanOrNull == true,
            ),
            names + (m["synonyms"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            format,
        )
    }

    private const val MAL_FIELDS = "id,title,alternative_titles,main_picture,num_chapters,media_type,start_date,my_list_status"

    internal fun malHit(m: JsonObject): MangaTrackerHit? {
        val id = m.int("id") ?: return null
        val title = m.text("title") ?: return null
        val others = m["alternative_titles"] as? JsonObject
        val entry = m["my_list_status"] as? JsonObject
        val cover = m["main_picture"] as? JsonObject
        return MangaTrackerHit(
            MangaTrackerListItem(
                mediaId = id,
                title = title,
                cover = cover?.text("large") ?: cover?.text("medium"),
                status = entry?.text("status").orEmpty(),
                progress = entry?.int("num_chapters_read") ?: 0,
                totalChapters = m.int("num_chapters")?.takeIf { it > 0 },
                year = m.text("start_date")?.take(4)?.toIntOrNull(),
                score = (entry?.get("score") as? JsonPrimitive)?.doubleOrNull,
            ),
            listOfNotNull(title, others?.text("en"), others?.text("ja")) +
                (others?.get("synonyms") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            when (m.text("media_type")) {
                "novel" -> "Novel"
                "light_novel" -> "Light novel"
                "one_shot" -> "One-shot"
                "doujinshi" -> "Doujinshi"
                "manhwa" -> "Manhwa"
                "manhua" -> "Manhua"
                else -> "Manga"
            },
        )
    }

    private suspend fun mal(auth: TrackerAuth, path: String): JsonObject =
        ask(Request.Builder().url("https://api.myanimelist.net/v2/$path").header("Authorization", "Bearer ${auth.accessToken}").build())

    /** What a refusal means. AniList answers a sign-in it doesn't accept with 400 "Invalid token". */
    internal fun failure(code: Int, body: String, retryAfter: String?): IOException = when {
        code == 429 -> TrackerBusy((retryAfter?.trim()?.toIntOrNull() ?: 60).coerceIn(1, 120))
        code == 401 || (code == 400 && body.contains("invalid token", ignoreCase = true)) -> TrackerSignedOut()
        else -> IOException("Tracker answered $code")
    }

    private suspend fun ask(request: Request): JsonObject = withContext(Dispatchers.IO) {
        val text = Net.client.newCall(request).await {
            val body = it.body?.string().orEmpty()
            if (it.isSuccessful) body else throw failure(it.code, body, it.header("Retry-After"))
        }
        try {
            Net.json.parseToJsonElement(text).jsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Unreadable tracker answer", e)
        }
    }

    private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.int(name: String): Int? = (this[name] as? JsonPrimitive)?.intOrNull
}
