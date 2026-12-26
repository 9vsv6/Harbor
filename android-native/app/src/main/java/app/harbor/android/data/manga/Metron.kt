// Metron (metron.cloud), the comics tracker: which series a title is, and its issues marked read.
package app.harbor.android.data.manga

import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

/** A Metron API token, made on the account's own page there. */
@Serializable
data class MetronAuth(val token: String, val user: String? = null) {
    /** Names the account in saved files without writing the token there. */
    val account: String get() = java.security.MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).take(6).joinToString("") { "%02x".format(it) }
}

data class MetronSeries(val id: Int, val name: String, val year: Int?, val issues: Int, val publisher: String?, val type: String?) {
    /** A book that collects issues, or a yearly special: its numbers aren't the series' own. */
    val isCollection: Boolean get() = COLLECTIONS.any { type?.contains(it, ignoreCase = true) == true }

    private companion object {
        val COLLECTIONS = listOf("annual", "hardcover", "paperback", "graphic novel", "omnibus", "digital chapter")
    }
}

data class MetronIssue(val id: Int, val number: String, val series: Int? = null, val cover: String? = null)

/** An issue read on Metron. [itemId] is its place in the account's collection. */
data class MetronRead(val itemId: Int, val issueId: Int, val number: String, val rating: Int?)

data class MetronProgress(val issues: List<MetronIssue>, val read: List<MetronRead>)

/** Metron won't take this request however often it's sent. */
class MetronRefused(code: Int) : IOException("Metron answered $code")

object Metron {
    const val KEY = "metron"
    const val SITE = "https://metron.cloud"
    const val TOKENS = "$SITE/accounts/tokens/"
    private const val API = "$SITE/api/"
    private val jsonType = "application/json".toMediaType()

    // The token only ever goes to Metron.
    private val client by lazy { Net.client.newBuilder().followRedirects(false).followSslRedirects(false).build() }

    /** When Metron takes requests again: 20 a minute and 5,000 a day for one account. */
    @Volatile private var restUntil = 0L

    /** Checks the token. The account's name when Metron tells it, which takes an issue in the collection. */
    suspend fun verify(token: String): MetronAuth {
        restUntil = 0
        val auth = MetronAuth(token.trim())
        val first = results(get(auth, "collection/")).firstOrNull()
        return auth.copy(user = (first?.get("user") as? JsonObject)?.text("username"))
    }

    private class Kept<T>(val value: T, val at: Long)
    private val searches = ConcurrentHashMap<String, Kept<Pair<List<MetronSeries>, Boolean>>>()

    /** Series called something like [name], and whether that's all of them. The nearest names come first. */
    private suspend fun look(auth: MetronAuth, name: String, year: Int?, pages: Int): Pair<List<MetronSeries>, Boolean> {
        val words = searchWords(name)
        if (words.isEmpty()) return emptyList<MetronSeries>() to true
        val key = "${auth.account}:$year:$pages:$words"
        val now = System.currentTimeMillis()
        searches[key]?.takeIf { now - it.at < 600_000 }?.let { return it.value }
        val found = mutableListOf<MetronSeries>()
        var page = 1
        while (true) {
            val json = get(auth, "series/", "q" to words, "year_began" to year?.toString(), "page" to page.takeIf { it > 1 }?.toString())
            found += results(json).mapNotNull(::series)
            if (json["next"].isNothing()) { page = 0; break }
            if (++page > pages) break
        }
        val answer = found.distinctBy { it.id }.sortedByDescending { nearness(name, it) } to (page == 0)
        searches.values.removeIf { now - it.at >= 600_000 }
        searches[key] = Kept(answer, now)
        return answer
    }

    suspend fun search(auth: MetronAuth, typed: String): List<MetronSeries> {
        val (name, year) = splitYear(stripColorTag(typed))
        val hits = look(auth, name, year, 3).first
        if (hits.isNotEmpty()) return hits
        // "Batman 2016", without the brackets.
        val (bare, loose) = Regex("^(.+?)\\s+((?:19|20)\\d{2})$").find(name)?.destructured?.let { (n, y) -> n to y.toInt() } ?: return hits
        return look(auth, bare, loose, 3).first
    }

    private val _covers = MutableStateFlow<Map<Int, String>>(emptyMap())

    /** A series' own first cover, by its id. */
    val covers: StateFlow<Map<Int, String>> = _covers.asStateFlow()

    private fun keepCovers(issues: List<MetronIssue>) {
        val found = firstCovers(issues)
        if (found.isNotEmpty()) _covers.update { found + it }
    }

    /** The first issue with a picture of each series. */
    internal fun firstCovers(issues: List<MetronIssue>): Map<Int, String> =
        issues.filter { it.series != null && it.cover != null }.groupBy { it.series!! }
            .mapValues { (_, own) -> own.minBy { it.number.toDoubleOrNull() ?: Double.MAX_VALUE }.cover!! }

    /**
     * Pictures for the series a search found. Series have none on Metron, but every first issue by those
     * names comes in one request. Only a few of the rest are asked for: an account gets 20 requests a minute.
     */
    suspend fun findCovers(auth: MetronAuth, typed: String, hits: List<MetronSeries>) {
        fun missing() = hits.filter { it.issues > 0 && it.id !in _covers.value }
        if (missing().isEmpty()) return
        val words = searchWords(splitYear(stripColorTag(typed)).first)
        if (words.isNotEmpty() && missing().size > 1) for (page in 1..2) {
            val json = get(auth, "issue/", "series_q" to words, "number" to "1", "page" to page.takeIf { it > 1 }?.toString())
            keepCovers(results(json).mapNotNull(::issue))
            if (json["next"].isNothing() || missing().isEmpty()) break
        }
        for (series in missing().take(3)) keepCovers(results(get(auth, "issue/", "series_id" to "${series.id}")).mapNotNull(::issue))
    }

    /** The series picked by hand for [title], else the only one with its name (and year), else null. */
    suspend fun find(auth: MetronAuth, title: String): MetronSeries? = when (val saved = MangaState.trackerMatch(KEY, title)) {
        MangaTrackerMatches.NONE -> null
        null -> {
            val (name, year) = splitYear(stripColorTag(title))
            val (hits, all) = look(auth, name, year, 1)
            if (all) pick(name, hits) else null
        }
        else -> series(get(auth, "series/$saved/"))
    }

    /** Many comics share a name, so one is taken only when nothing else could be meant. */
    internal fun pick(name: String, hits: List<MetronSeries>): MetronSeries? =
        hits.filter { !it.isCollection && isConfidentTitleMatch(name, it.name) }.singleOrNull()

    suspend fun readCount(auth: MetronAuth, series: Int): Int =
        get(auth, "collection/", "issue__series" to "$series", "is_read" to "true").int("count") ?: 0

    suspend fun progress(auth: MetronAuth, series: Int): MetronProgress = MetronProgress(
        all(auth, "issue/", "series_id" to "$series").mapNotNull(::issue).also(::keepCovers),
        all(auth, "collection/", "issue__series" to "$series", "is_read" to "true").mapNotNull(::read),
    )

    suspend fun isRead(auth: MetronAuth, series: Int, number: String): Boolean =
        all(auth, "collection/", "issue__series" to "$series", "issue_number" to number, "is_read" to "true")
            .mapNotNull(::read).any { sameNumber(it.number, number) }

    suspend fun issue(auth: MetronAuth, series: Int, number: String): MetronIssue? =
        results(get(auth, "issue/", "series_id" to "$series", "number" to number)).firstNotNullOfOrNull(::issue)

    /** Metron keeps every reading, so sending an issue twice counts it as read twice. */
    suspend fun markRead(auth: MetronAuth, issue: Int, at: Long) {
        val body = buildJsonObject { put("issue_id", issue); put("date_read", Instant.ofEpochMilli(at).toString()) }
        call(auth, url("collection/scrobble/")) { post(body.toString().toRequestBody(jsonType)) }
    }

    suspend fun rate(auth: MetronAuth, item: Int, stars: Int) {
        call(auth, url("collection/$item/")) { patch(buildJsonObject { put("rating", stars) }.toString().toRequestBody(jsonType)) }
    }

    // ---- Names and numbers ----

    /** "Batman (2016)" or "Batman (2016-2020)" as its name and first year. */
    internal fun splitYear(title: String): Pair<String, Int?> {
        val m = Regex("^(.+?)\\s*\\(((?:19|20)\\d{2})(?:\\s*[-–—]\\s*(?:(?:19|20)\\d{2}|present)?)?\\)\\s*$", RegexOption.IGNORE_CASE).find(title.trim())
            ?: return title.trim() to null
        return m.groupValues[1] to m.groupValues[2].toInt()
    }

    /** Metron looks for each word as written, so a colon the name there doesn't have would find nothing. */
    internal fun searchWords(name: String): String =
        name.replace('’', '\'').split(Regex("[^\\p{L}\\p{N}\\p{M}'&.-]+")).map { it.trim('-', '.', '\'') }.filter { it.isNotEmpty() }.joinToString(" ")

    private fun nearness(name: String, s: MetronSeries): Int = when {
        isConfidentTitleMatch(name, s.name) -> 4
        s.name.startsWith(name, ignoreCase = true) -> 2
        else -> 0
    } + if (s.isCollection) 0 else 1

    private val SPECIAL = Regex("\\b(annual|special|tpb|omnibus|hardcover|one[- ]shot|fcbd|free comic book day)\\b", RegexOption.IGNORE_CASE)

    /**
     * The number of the issue a chapter is: "0", "12", "1.5". Null when it has none, or when it's an
     * annual or a collection listed among the issues, whose number is another issue's.
     */
    internal fun issueNumber(title: String, chapter: MangaChapter): String? {
        val special = SPECIAL.find(chapter.title.orEmpty())
        if (special != null && !title.contains(special.value, ignoreCase = true)) return null
        return chapterNumberKey(chapter.chapter)
    }

    internal fun sameNumber(a: String, b: String): Boolean {
        val x = a.trim().toDoubleOrNull()
        val y = b.trim().toDoubleOrNull()
        return if (x != null && y != null) x == y else a.trim().equals(b.trim(), ignoreCase = true)
    }

    // ---- Answers ----

    internal fun series(m: JsonObject): MetronSeries? {
        val id = m.int("id") ?: return null
        val year = m.int("year_began")
        // Lists call it "Saga TPB (2012)", its own page "Saga".
        val name = m.text("series")?.let { splitYear(it).first } ?: m.text("name") ?: return null
        return MetronSeries(id, name, year, m.int("issue_count") ?: 0, (m["publisher"] as? JsonObject)?.text("name"), (m["series_type"] as? JsonObject)?.text("name"))
    }

    internal fun issue(m: JsonObject): MetronIssue? {
        return MetronIssue(
            m.int("id") ?: return null, m.text("number") ?: return null,
            (m["series"] as? JsonObject)?.int("id"), m.text("image")?.takeIf { it.startsWith("https://") },
        )
    }

    internal fun read(m: JsonObject): MetronRead? {
        val issue = (m["issue"] as? JsonObject)?.let(::issue) ?: return null
        return MetronRead(m.int("id") ?: return null, issue.id, issue.number, m.int("rating"))
    }

    private fun results(json: JsonObject): List<JsonObject> = (json["results"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private suspend fun all(auth: MetronAuth, path: String, vararg query: Pair<String, String?>): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        for (page in 1..15) {
            val json = get(auth, path, *query, "page" to page.takeIf { it > 1 }?.toString())
            out += results(json)
            if (json["next"].isNothing()) break
        }
        return out
    }

    private fun url(path: String, vararg query: Pair<String, String?>): HttpUrl =
        (API + path).toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> if (v != null) addQueryParameter(k, v) } }.build()

    private suspend fun get(auth: MetronAuth, path: String, vararg query: Pair<String, String?>): JsonObject = call(auth, url(path, *query)) { this }

    private suspend fun call(auth: MetronAuth, url: HttpUrl, method: Request.Builder.() -> Request.Builder): JsonObject = withContext(Dispatchers.IO) {
        val rest = restUntil - System.currentTimeMillis()
        if (rest > 0) throw TrackerBusy((rest / 1000).toInt() + 1)
        val request = try {
            Request.Builder().url(url).header("Accept", "application/json").header("Authorization", "Bearer ${auth.token}").method().build()
        } catch (_: IllegalArgumentException) {
            throw TrackerSignedOut() // A token with characters no token has.
        }
        val text = client.newCall(request).await {
            val body = it.body?.string().orEmpty()
            val wait = restSeconds(it)
            if (wait > 0) restUntil = System.currentTimeMillis() + wait * 1000L
            when {
                it.isSuccessful -> body
                it.code == 429 -> throw TrackerBusy(wait.coerceAtLeast(1))
                it.code == 401 -> throw TrackerSignedOut()
                it.code in 400..499 -> throw MetronRefused(it.code)
                else -> throw IOException("Metron answered ${it.code}")
            }
        }
        try {
            Net.json.parseToJsonElement(text).jsonObject
        } catch (e: IllegalArgumentException) {
            throw IOException("Unreadable Metron answer", e)
        }
    }

    private fun restSeconds(response: Response): Int {
        if (response.code == 429) response.header("Retry-After")?.trim()?.toIntOrNull()?.let { return it.coerceIn(1, 86_400) }
        // By Metron's clock, since the device's may be wrong.
        val now = response.header("Date")?.let { runCatching { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond() }.getOrNull() }
            ?: (System.currentTimeMillis() / 1000)
        val waits = listOf("Burst", "Sustained").mapNotNull { window ->
            if (response.header("X-RateLimit-$window-Remaining")?.toIntOrNull() != 0) return@mapNotNull null
            response.header("X-RateLimit-$window-Reset")?.toLongOrNull()?.let { (it - now).coerceIn(1, 86_400).toInt() }
        }
        return waits.maxOrNull() ?: if (response.code == 429) 60 else 0
    }

    private fun JsonElement?.isNothing() = (this as? JsonPrimitive)?.contentOrNull.isNullOrBlank()
    private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.int(name: String): Int? = (this[name] as? JsonPrimitive)?.intOrNull
}

/** Sends the issues you finish. They're saved first, so one read offline goes out later. */
object MetronSync {
    @Serializable
    data class Pending(val account: String, val title: String, val number: String, val at: Long, val issueId: Int? = null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sending = Mutex()
    private lateinit var file: File
    private val _pending = MutableStateFlow<List<Pending>>(emptyList())
    val pending: StateFlow<List<Pending>> = _pending.asStateFlow()

    /** Issues Metron has already, so turning back a page doesn't ask again. */
    private val done: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Known unread and not tried yet, so these go without asking Metron first. */
    private val untried: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun Pending.key() = "$account|${title.lowercase()}|$number"

    internal fun init(dir: File) {
        file = File(dir, "metron_pending.json")
        _pending.value = runCatching { Net.json.decodeFromString(ListSerializer(Pending.serializer()), file.readText()) }.getOrDefault(emptyList())
    }

    @Synchronized
    private fun change(edit: (List<Pending>) -> List<Pending>) {
        _pending.update(edit)
        if (!::file.isInitialized) return
        runCatching {
            val fresh = File(file.path + ".new")
            fresh.writeText(Net.json.encodeToString(ListSerializer(Pending.serializer()), _pending.value))
            check(fresh.renameTo(file))
        }
    }

    private fun add(items: List<Pending>) = change { now ->
        val have = now.mapTo(HashSet()) { it.key() }
        now + items.filter { it.key() !in done && have.add(it.key()) }
    }

    fun finished(auth: MetronAuth?, title: String, chapter: MangaChapter) {
        if (auth == null || MangaState.prefs.value.privateReading) return
        if (MangaState.trackerMatch(Metron.KEY, title) == MangaTrackerMatches.NONE) return
        val number = Metron.issueNumber(title, chapter) ?: return
        val item = Pending(auth.account, title, number, System.currentTimeMillis())
        if (item.key() in done) return
        add(listOf(item))
        send(auth)
    }

    /** Issues picked from the series itself, unread on Metron a moment ago. */
    fun markAll(auth: MetronAuth, title: String, issues: List<MetronIssue>) {
        val now = System.currentTimeMillis()
        val items = issues.map { Pending(auth.account, title, it.number, now, it.id) }
        items.forEach { done.remove(it.key()); untried += it.key() }
        add(items)
        send(auth)
    }

    /** The title is another series now, or none: what was meant for the old one doesn't go out. */
    fun forget(auth: MetronAuth, title: String? = null) {
        fun mine(p: Pending) = p.account == auth.account && (title == null || p.title.equals(title, ignoreCase = true))
        change { now -> now.filterNot(::mine) }
        done.removeIf { it.startsWith("${auth.account}|" + (title?.let { t -> t.lowercase() + "|" } ?: "")) }
    }

    fun send(auth: MetronAuth) {
        if (_pending.value.none { it.account == auth.account }) return
        scope.launch {
            sending.withLock {
                val sent = mutableListOf<Pending>()
                while (true) {
                    val next = _pending.value.firstOrNull { it.account == auth.account } ?: break
                    try {
                        if (deliver(auth, next)) sent += next
                    } catch (busy: TrackerBusy) {
                        // Longer than this is the day's limit: the next opening tries again.
                        if (busy.waitSeconds > 120) break
                        delay(busy.waitSeconds * 1000L)
                        continue
                    } catch (_: MetronRefused) {
                        // It never will be taken.
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: IOException) {
                        break
                    }
                    done += next.key()
                    change { now -> now - next }
                }
                when (sent.size) {
                    0 -> Unit
                    1 -> MangaState.emitToast("Issue #${sent[0].number} marked read on Metron")
                    else -> MangaState.emitToast("${sent.size} issues marked read on Metron")
                }
            }
        }
    }

    /** False when there was nothing to send: no such issue, or Metron has it as read. */
    private suspend fun deliver(auth: MetronAuth, item: Pending): Boolean {
        val series = MangaState.trackerMatch(Metron.KEY, item.title) ?: Metron.find(auth, item.title)?.id ?: return false
        if (series == MangaTrackerMatches.NONE) return false
        // Also catches one that arrived although the answer got lost.
        if (!untried.remove(item.key()) && Metron.isRead(auth, series, item.number)) return false
        val issue = item.issueId ?: Metron.issue(auth, series, item.number)?.id ?: return false
        Metron.markRead(auth, issue, item.at)
        return true
    }
}
