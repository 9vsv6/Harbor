package app.harbor.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.Locale
import app.harbor.android.data.Net.await
import java.io.IOException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/**
 * Harbor's own subtitle sources (src/lib/subtitles: SubDL, Subsource, Wyzie, OpenSubtitles),
 * each with the user's key. Results come back as local files, ready for the player, so a
 * zipped subtitle is opened here. Only a few per language: each is a download.
 */
object SubtitleSources {
    data class Query(val imdb: String, val series: Boolean, val season: Int?, val episode: Int?, val languages: List<String>)

    private const val PER_LANGUAGE = 2

    suspend fun search(cache: File, q: Query, settings: AppSettings, keys: Map<String, String>): List<Subtitle> = coroutineScope {
        val dir = File(cache, "subs").apply { mkdirs() }
        val langs = q.languages.map { it.substringBefore('-').lowercase() }.distinct().take(4)
        if (langs.isEmpty()) return@coroutineScope emptyList()
        listOfNotNull<kotlinx.coroutines.Deferred<List<Subtitle>>>(
            keys[ProviderKey.SUBDL]?.takeIf { settings.subdlEnabled }?.let { key -> async { runCatching { subdl(dir, q, langs, key) }.getOrDefault(emptyList()) } },
            keys[ProviderKey.SUBSOURCE]?.takeIf { settings.subsourceEnabled }?.let { key -> async { runCatching { subsource(dir, q, langs, key) }.getOrDefault(emptyList()) } },
            // PC b847871b8: Wyzie answers only with a key, so without one it isn't asked at all.
            keys[ProviderKey.WYZIE]?.trim()?.takeIf { settings.wyzieEnabled && it.isNotEmpty() }?.let { key ->
                async { runCatching { wyzie(q, langs, key) }.getOrDefault(emptyList()) }
            },
            keys[ProviderKey.OPENSUBTITLES]?.takeIf { settings.openSubtitlesEnabled }?.let { key -> async { runCatching { openSubtitles(dir, q, langs, key) }.getOrDefault(emptyList()) } },
        ).awaitAll().flatten()
    }

    // ---- SubDL (api.subdl.com): zips from dl.subdl.com ----

    private suspend fun subdl(dir: File, q: Query, langs: List<String>, key: String): List<Subtitle> {
        val url = buildString {
            append("https://api.subdl.com/api/v1/subtitles?subs_per_page=30&api_key=").append(key)
            append("&imdb_id=").append(q.imdb).append("&type=").append(if (q.series) "tv" else "movie")
            append("&languages=").append(langs.joinToString(",") { it.uppercase() })
            q.season?.let { append("&season_number=").append(it) }
            q.episode?.let { append("&episode_number=").append(it) }
        }
        val body = Net.json.parseToJsonElement(Net.get(url)).jsonObject
        val rows = (body["subtitles"] as? JsonArray).orEmptyObjects()
        return langs.flatMap { lang ->
            rows.filter { code(it.string("language") ?: it.string("lang")) == lang }.take(PER_LANGUAGE).mapNotNull { row ->
                val path = row.string("url") ?: return@mapNotNull null
                val file = unzip(dir, "subdl-" + path.substringAfterLast('/').substringBefore('.'), Request.Builder().url("https://dl.subdl.com$path").build(), q) ?: return@mapNotNull null
                Subtitle("SubDL · " + (row.string("release_name") ?: row.string("name") ?: lang), release = row.string("release_name") ?: row.string("name"), from = "SubDL", url = file, lang = lang)
            }
        }
    }

    // ---- Subsource (api.subsource.net): the title, then its subtitles, as zips ----

    private suspend fun subsource(dir: File, q: Query, langs: List<String>, key: String): List<Subtitle> {
        val base = "https://api.subsource.net/api/v1"
        fun get(url: String) = Request.Builder().url(url).header("X-API-Key", key).build()
        val search = "$base/movies/search?searchType=imdb&imdb=${q.imdb}&type=${if (q.series) "series" else "movie"}" + (q.season?.let { "&season=$it" } ?: "")
        val movies = (Net.json.parseToJsonElement(Net.call(get(search))).jsonObject["data"] as? JsonArray).orEmptyObjects()
        val movieId = movies.firstOrNull()?.let { it["movieId"]?.jsonPrimitive?.content } ?: return emptyList()
        return langs.flatMap { lang ->
            val name = Locale(lang).getDisplayLanguage(Locale.ENGLISH).lowercase().replace(' ', '_')
            val rows = try {
                (Net.json.parseToJsonElement(Net.call(get("$base/subtitles?movieId=$movieId&limit=30&sort=rating&language=$name"))).jsonObject["data"] as? JsonArray).orEmptyObjects()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                return@flatMap emptyList()
            }
            rows.filter { r -> q.episode == null || r.string("releaseInfo").orEmpty().contains(episodeTag(q), true) || rows.size == 1 }
                .ifEmpty { rows }.take(PER_LANGUAGE).mapNotNull { row ->
                    val id = row["subtitleId"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val file = try {
                        unzip(dir, "subsource-$id", get("$base/subtitles/$id/download"), q)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    } ?: return@mapNotNull null
                    Subtitle("Subsource · " + (row.string("releaseInfo")?.lines()?.firstOrNull() ?: lang), release = row.string("releaseInfo")?.lines()?.firstOrNull(), from = "Subsource", url = file, lang = lang)
                }
        }
    }

    // ---- Wyzie (sub.wyzie.io): plain subtitle URLs ----

    private suspend fun wyzie(q: Query, langs: List<String>, key: String): List<Subtitle> {
        val url = buildString {
            append("https://sub.wyzie.io/search?source=all&id=").append(q.imdb).append("&language=").append(langs.joinToString(","))
            q.season?.let { append("&season=").append(it) }
            q.episode?.let { append("&episode=").append(it) }
            append("&key=").append(java.net.URLEncoder.encode(key, "UTF-8"))
        }
        val rows = (Net.json.parseToJsonElement(Net.get(url)) as? JsonArray).orEmptyObjects()
        // PC wyzie.ts: the language code when it's a known one, else the display name; rows without a
        // release name are numbered per language.
        fun langOf(row: JsonObject) = code(row.string("language"))?.takeIf { it.length == 2 } ?: code(row.string("display"))
        return langs.flatMap { lang ->
            rows.filter { langOf(it) == lang }.take(PER_LANGUAGE).mapIndexedNotNull { i, row ->
                val release = row.string("release") ?: row.string("fileName")
                Subtitle("Wyzie · " + (release ?: "Wyzie #${i + 1}"), release = release, from = "Wyzie", url = row.string("url") ?: return@mapIndexedNotNull null, lang = lang)
            }
        }
    }

    // ---- OpenSubtitles (api.opensubtitles.com): search, then ask for each file's link ----

    private suspend fun openSubtitles(dir: File, q: Query, langs: List<String>, key: String): List<Subtitle> {
        val base = "https://api.opensubtitles.com/api/v1"
        fun headers(b: Request.Builder) = b.header("Api-Key", key).header("User-Agent", "Harbor v0.8").header("Accept", "application/json")
        val url = "$base/subtitles?imdb_id=${q.imdb.removePrefix("tt").trimStart('0')}&languages=${langs.joinToString(",")}" +
            (q.season?.let { "&season_number=$it" } ?: "") + (q.episode?.let { "&episode_number=$it" } ?: "")
        val rows = (Net.json.parseToJsonElement(Net.call(headers(Request.Builder().url(url)).build())).jsonObject["data"] as? JsonArray).orEmptyObjects()
        return langs.flatMap { lang ->
            rows.mapNotNull { it["attributes"] as? JsonObject }.filter { code(it.string("language")) == lang }.take(PER_LANGUAGE).mapNotNull { attrs ->
                val fileId = ((attrs["files"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("file_id")?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                val target = File(dir, "opensubtitles-$fileId.srt")
                if (!target.isFile || target.length() == 0L) try {
                    val body = buildJsonObject { put("file_id", fileId) }.toString().toRequestBody("application/json".toMediaType())
                    val link = Net.json.parseToJsonElement(Net.call(headers(Request.Builder().url("$base/download").post(body)).build())).jsonObject.string("link") ?: return@mapNotNull null
                    withContext(Dispatchers.IO) {
                        val bytes = fetchSubtitle(Request.Builder().url(link).build()) ?: return@withContext
                        coroutineContext.ensureActive()
                        saveSubtitle(target, bytes)
                    }
                    if (!target.isFile || target.length() == 0L) return@mapNotNull null
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A download limit or one broken file: skip this one, keep the others.
                    return@mapNotNull null
                }
                Subtitle("OpenSubtitles · " + (attrs.string("release") ?: lang), release = attrs.string("release"), from = "OpenSubtitles", url = target.toURI().toString(), lang = lang)
            }
        }
    }

    // ---- Helpers ----

    private fun episodeTag(q: Query) = "S%02dE%02d".format(java.util.Locale.US, q.season ?: 1, q.episode ?: 1)

    /** A language name or code ("english", "EN", "eng") as its two-letter code. */
    private fun code(raw: String?): String? {
        val v = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        if (v.length == 2) return v
        Locale.getAvailableLocales().firstOrNull { it.getDisplayLanguage(Locale.ENGLISH).equals(v.replace('_', ' '), true) }?.let { return it.language }
        return runCatching { Locale.getAvailableLocales().firstOrNull { it.isO3Language == v }?.language }.getOrNull() ?: v
    }

    /** Downloads a zip and keeps its subtitle (the one for this episode, if it holds several). */
    private suspend fun unzip(dir: File, name: String, request: Request, q: Query): String? = withContext(Dispatchers.IO) {
        val cacheName = SubtitleArchive.cacheName(name, q.season, q.episode)
        dir.listFiles()?.firstOrNull { it.name.startsWith("$cacheName.") && it.isFile && it.length() > 0 }
            ?.let { return@withContext it.toURI().toString() }
        val bytes = fetchSubtitle(request) ?: return@withContext null
        coroutineContext.ensureActive()
        val selected = SubtitleArchive.pick(bytes, q.season, q.episode) ?: return@withContext null
        val file = File(dir, "$cacheName." + selected.name.substringAfterLast('.', "srt").lowercase())
        coroutineContext.ensureActive()
        saveSubtitle(file, selected.bytes)
        file.toURI().toString()
    }
    private suspend fun fetchSubtitle(request: Request): ByteArray? = Net.client.newCall(request).await { response ->
        if (!response.isSuccessful) return@await null
        val body = response.body ?: return@await null
        if (body.contentLength() > SubtitleArchive.MAX_BYTES) throw IOException("Subtitle file is too large")
        body.byteStream().use { SubtitleArchive.readLimited(it) }.takeIf { it.isNotEmpty() }
    }

    private fun saveSubtitle(target: File, bytes: ByteArray) {
        val temp = File.createTempFile("subtitle-", ".part", target.parentFile)
        try {
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) throw IOException("Couldn't save subtitle")
        } finally { temp.delete() }
    }
}

private fun JsonArray?.orEmptyObjects(): List<JsonObject> = this?.mapNotNull { it as? JsonObject }.orEmpty()
