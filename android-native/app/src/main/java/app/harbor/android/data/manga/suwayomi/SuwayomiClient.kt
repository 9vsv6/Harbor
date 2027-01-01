package app.harbor.android.data.manga.suwayomi

import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class SuwayomiClient(
    base: String,
    private val authHeader: String? = null,
) {
    val base: String = base.trimEnd('/')

    private val parsedBase: HttpUrl? = this.base.toHttpUrlOrNull()

    private val http: OkHttpClient = Net.client.newBuilder()
        .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val permits = Semaphore(MAX_CONCURRENT_REQUESTS)
    private val transportLock = Mutex()
    @Volatile private var cachedTransport: Transport? = null

    private val sourcesLock = Mutex()
    @Volatile private var cachedSources: CachedSources? = null
    private val sourcesRevision = AtomicLong(0L)

    internal val sourcesGeneration: Long get() = sourcesRevision.get()

    private enum class Transport { REST, GRAPHQL }

    private data class CachedSources(val at: Long, val list: List<SuwayomiSource>)

    /** Server-side refusal whose cleaned message is suitable to show to the user. */
    private class SuwayomiServerError(message: String) : IllegalStateException(message)

    private class HttpResult(val code: Int, val body: String)

    internal fun authHeadersFor(url: String): Map<String, String>? {
        val auth = authHeader ?: return null
        val target = url.toHttpUrlOrNull() ?: return null
        return if (isUnderBase(target)) mapOf("Authorization" to auth) else null
    }

    internal fun clearSourcesCache() {
        cachedSources = null
        sourcesRevision.incrementAndGet()
    }

    private fun isUnderBase(target: HttpUrl): Boolean {
        val origin = parsedBase ?: return false
        if (target.scheme != origin.scheme) return false
        if (!target.host.equals(origin.host, ignoreCase = true)) return false
        if (target.port != origin.port) return false
        val basePath = origin.encodedPath.trimEnd('/')
        if (basePath.isEmpty()) return true
        val targetPath = target.encodedPath
        return targetPath == basePath || targetPath.startsWith("$basePath/")
    }

    private fun isSameHostRedirect(current: HttpUrl, next: HttpUrl): Boolean {
        if (!next.host.equals(current.host, ignoreCase = true)) return false
        if (next.port != current.port) return false
        return next.scheme == current.scheme || (current.scheme == "http" && next.scheme == "https")
    }

    private suspend fun execute(
        method: String,
        path: String,
        body: RequestBody? = null,
    ): HttpResult = withContext(Dispatchers.IO) {
        val initialUrl = "$base$path".toHttpUrlOrNull()
            ?: throw IOException("Invalid Suwayomi request URL")
        permits.withPermit {
            var currentUrl = initialUrl
            var currentMethod = method
            var currentBody = body
            repeat(MAX_REDIRECTS + 1) { hop ->
                val builder = Request.Builder()
                    .url(currentUrl)
                    .header("User-Agent", Net.USER_AGENT)
                val auth = authHeader
                if (auth != null && isUnderBase(currentUrl)) {
                    builder.header("Authorization", auth)
                }
                when (currentMethod) {
                    "GET" -> builder.get()
                    "DELETE" -> builder.delete(currentBody)
                    "POST" -> builder.post(currentBody ?: EMPTY_BODY)
                    "PATCH" -> builder.patch(currentBody ?: EMPTY_BODY)
                    else -> builder.method(currentMethod, currentBody)
                }
                val response = http.newCall(builder.build()).await { resp ->
                    val code = resp.code
                    val location = if (code in REDIRECT_CODES) resp.header("Location") else null
                    if (location != null && hop < MAX_REDIRECTS) {
                        RedirectOrResult(code = code, nextLocation = location, result = null)
                    } else {
                        val text = readBoundedUtf8(resp)
                        RedirectOrResult(code = code, nextLocation = null, result = HttpResult(code, text))
                    }
                }
                val result = response.result
                if (result != null) return@withPermit result
                val nextUrl = response.nextLocation?.let { currentUrl.resolve(it) }
                if (nextUrl == null || !isSameHostRedirect(currentUrl, nextUrl)) {
                    throw IOException("Refused cross-host redirect")
                }
                currentUrl = nextUrl
                if (response.code == 303 || (currentMethod == "POST" && (response.code == 301 || response.code == 302))) {
                    currentMethod = "GET"
                    currentBody = null
                }
            }
            throw IOException("Too many redirects")
        }
    }

    private class RedirectOrResult(val code: Int, val nextLocation: String?, val result: HttpResult?)

    private fun readBoundedUtf8(response: Response): String {
        val body = response.body ?: return ""
        val declared = body.contentLength()
        if (declared > MAX_BODY_BYTES) throw IOException("Response exceeds $MAX_BODY_BYTES bytes")
        val stream = body.byteStream()
        val initialCap = if (declared in 1L..65_536L) declared.toInt() else 4_096
        val out = ByteArrayOutputStream(initialCap)
        val buf = ByteArray(8_192)
        var total = 0
        while (true) {
            val read = stream.read(buf)
            if (read < 0) break
            total += read
            if (total > MAX_BODY_BYTES) throw IOException("Response exceeds $MAX_BODY_BYTES bytes")
            out.write(buf, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private suspend fun getJson(path: String): JsonElement? = try {
        val res = execute("GET", path)
        if (res.code !in 200..299 || res.body.isBlank()) null else Net.json.parseToJsonElement(res.body)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun getOk(path: String): Boolean = try {
        execute("GET", path).code in 200..299
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private suspend fun deleteOk(path: String): Boolean = try {
        execute("DELETE", path).code in 200..299
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private suspend fun postJson(path: String, payload: JsonObject): JsonElement? = try {
        val res = execute("POST", path, payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        if (res.code !in 200..299 || res.body.isBlank()) null else Net.json.parseToJsonElement(res.body)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun probeStatus(path: String): Int? = try {
        execute("GET", path).code
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun probeGqlStatus(): Int? = try {
        val payload = buildJsonObject {
            put("query", "query { aboutServer { version } }")
            put("variables", buildJsonObject {})
        }
        execute("POST", GQL_PATH, payload.toString().toRequestBody(JSON_MEDIA_TYPE)).code
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    // ---- Transport selection and fallback (mirrors transport.ts) ----

    private suspend fun pickTransport(): Transport {
        cachedTransport?.let { return it }
        return transportLock.withLock {
            cachedTransport?.let { return@withLock it }
            val restList = restSourceList()
            if (restList != null && restList.isNotEmpty()) {
                cachedTransport = Transport.REST
                return@withLock Transport.REST
            }
            if (gqlAvailable()) {
                cachedTransport = Transport.GRAPHQL
                return@withLock Transport.GRAPHQL
            }
            if (restList != null) {
                cachedTransport = Transport.REST
                return@withLock Transport.REST
            }
            Transport.REST
        }
    }

    private suspend fun <T> withTransportFallback(
        preferred: Transport? = null,
        run: suspend (Transport) -> T,
    ): T {
        val first = preferred ?: pickTransport()
        try {
            return run(first)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SuwayomiServerError) {
            // The server understood and refused this mutation; never retry on another transport.
            throw e
        } catch (err: Exception) {
            val alt = if (first == Transport.REST) Transport.GRAPHQL else Transport.REST
            val altOk = if (alt == Transport.REST) restSourceListOk() else gqlAvailable()
            if (!altOk) throw err
            cachedTransport = alt
            return run(alt)
        }
    }

    // ---- GraphQL primitives (mirrors graphql.ts) ----

    private suspend fun gql(query: String, variables: JsonObject = EMPTY_OBJECT): JsonObject? {
        val payload = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }
        val res = postJson(GQL_PATH, payload) as? JsonObject ?: return null
        return res["data"] as? JsonObject
    }

    private suspend fun gqlData(query: String, variables: JsonObject = EMPTY_OBJECT): JsonObject =
        gql(query, variables) ?: throw IOException("suwayomi_graphql_error")

    /** Throws [IOException] if unreachable, or [SuwayomiServerError] if the server refused the mutation. */
    private suspend fun gqlMutation(query: String, variables: JsonObject = EMPTY_OBJECT): JsonObject {
        val payload = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }
        val res = postJson(GQL_PATH, payload) as? JsonObject
            ?: throw IOException(ERR_GQL_UNREACHABLE)
        val errors = res["errors"] as? JsonArray
        if (errors != null && errors.isNotEmpty()) {
            val firstMsg = jsonString((errors[0] as? JsonObject)?.get("message")).orEmpty()
            val cleaned = SuwayomiIds.cleanServerMessage(firstMsg)
            if (cleaned.isNotEmpty()) throw SuwayomiServerError(cleaned)
            throw SuwayomiServerError("suwayomi_graphql_error")
        }
        return res["data"] as? JsonObject ?: throw IOException("suwayomi_graphql_error")
    }

    private suspend fun gqlAvailable(): Boolean =
        gql("query { aboutServer { version } }") != null

    // ---- Public API ----

    suspend fun testConnection(): ProbeResult {
        try {
            val transport = pickTransport()
            if (transport == Transport.REST) {
                val about = restAbout()
                if (about != null) return ProbeResult(ok = true, name = about.first, version = about.second)
                if (restSourceListOk()) return ProbeResult(ok = true)
            } else {
                val info = gqlAbout()
                if (info != null) return ProbeResult(ok = true, name = info.first, version = info.second)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Fall through to status classification.
        }
        return classifyFailure()
    }

    private suspend fun classifyFailure(): ProbeResult {
        val status = probeStatus("/api/v1/settings/about")
            ?: return ProbeResult(ok = false, reason = ProbeReason.Unreachable)
        if (status == 401 || status == 403) return ProbeResult(ok = false, reason = ProbeReason.Auth)
        if (status == 404) {
            val info = try {
                gqlAbout()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (info != null) return ProbeResult(ok = true, name = info.first, version = info.second)
            val gqlStatus = probeGqlStatus()
            if (gqlStatus == 401 || gqlStatus == 403) return ProbeResult(ok = false, reason = ProbeReason.Auth)
            return ProbeResult(ok = false, reason = ProbeReason.NotFound)
        }
        return ProbeResult(ok = false, reason = ProbeReason.Unsupported)
    }

    suspend fun sources(force: Boolean = false): List<SuwayomiSource> {
        val now = System.currentTimeMillis()
        if (!force) {
            cachedSources?.takeIf { now - it.at < SOURCES_CACHE_TTL_MS }?.let { return it.list }
        }
        return sourcesLock.withLock {
            val again = System.currentTimeMillis()
            if (!force) {
                cachedSources?.takeIf { again - it.at < SOURCES_CACHE_TTL_MS }?.let { return@withLock it.list }
            }
            val list = withTransportFallback { t ->
                if (t == Transport.REST) restSources() else gqlSources()
            }
            cachedSources = CachedSources(System.currentTimeMillis(), list)
            list
        }
    }

    suspend fun browse(
        sourceId: String,
        kind: BrowseKind,
        page: Int,
        query: String? = null,
    ): RawPage = withTransportFallback { t ->
        if (t == Transport.REST) {
            if (kind == BrowseKind.Search) restSearch(sourceId, query.orEmpty(), page)
            else restBrowse(sourceId, kind, page)
        } else {
            gqlBrowse(sourceId, kind, page, if (kind == BrowseKind.Search) query else null)
        }
    }

    suspend fun library(): List<JsonObject> = withTransportFallback { t ->
        if (t == Transport.REST) restLibrary() else gqlLibrary()
    }

    suspend fun categories(): List<JsonObject> = withTransportFallback { t ->
        if (t == Transport.REST) restCategories() else gqlCategories()
    }

    suspend fun categoryManga(id: String): List<JsonObject> = withTransportFallback { t ->
        if (t == Transport.REST) restCategoryManga(id) else gqlCategoryManga(id)
    }

    suspend fun manga(mangaId: String): JsonObject? = withTransportFallback { t ->
        if (t == Transport.REST) restMangaFull(mangaId) else gqlManga(mangaId)
    }

    suspend fun chapters(mangaId: String, refresh: Boolean = false): List<RawChapter> =
        withTransportFallback { t ->
            if (t == Transport.REST) restChapters(mangaId, refresh) else gqlChapters(mangaId, refresh)
        }

    suspend fun pageUrls(mangaId: String, key: String): List<String> = withTransportFallback { t ->
        if (t == Transport.REST) {
            restPageUrls(mangaId, key)
        } else {
            gqlPageUrls(gqlChapterIdForIndex(mangaId, key))
        }
    }

    /** The chapter on the site it comes from, or its manga there. The REST API doesn't say. */
    suspend fun chapterUrl(mangaId: String, key: String): String? {
        if (!SuwayomiIds.isDigits(mangaId) || !SuwayomiIds.isDigits(key)) return null
        val data = gql("query { chapters(condition: { mangaId: $mangaId, sourceOrder: $key }) { nodes { realUrl manga { realUrl } } } }") ?: return null
        val node = ((data["chapters"] as? JsonObject)?.get("nodes") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        return jsonString(node["realUrl"])?.ifBlank { null } ?: jsonString((node["manga"] as? JsonObject)?.get("realUrl"))?.ifBlank { null }
    }

    /** The chapters read last, the newest first. Only over GraphQL: the REST API has no such list, and then it's empty. */
    suspend fun history(): List<RawRead> {
        val fields = "nodes { id sourceOrder name chapterNumber pageCount isRead lastPageRead lastReadAt manga { id title author artist status sourceId } }"
        val filter = "filter: { lastReadAt: { greaterThan: \"0\" } }, first: $HISTORY_SIZE"
        val data = gql("query { chapters($filter, order: [{ by: LAST_READ_AT, byType: DESC }]) { $fields } }")
            // Servers from before a list could be ordered by several things.
            ?: gql("query { chapters($filter, orderBy: LAST_READ_AT, orderByType: DESC) { $fields } }")
            ?: return emptyList()
        val nodes = (data["chapters"] as? JsonObject)?.get("nodes") as? JsonArray ?: return emptyList()
        return nodes.filterIsInstance<JsonObject>().mapNotNull { node ->
            val seconds = jsonString(node["lastReadAt"])?.toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            val manga = node["manga"] as? JsonObject ?: return@mapNotNull null
            RawRead(mapGqlChapters(JsonArray(listOf(node))).firstOrNull() ?: return@mapNotNull null, manga, seconds * 1_000)
        }
    }

    suspend fun setInLibrary(mangaId: String, inLibrary: Boolean) {
        withTransportFallback { t ->
            val ok = if (t == Transport.REST) {
                restSetMangaInLibrary(mangaId, inLibrary)
            } else {
                gqlSetMangaInLibrary(mangaId, inLibrary)
            }
            if (!ok) throw IOException("suwayomi_library_update_failed")
        }
    }

    /** Pushes 0-based reading progress; never sends `isRead = false` so completed chapters stay read. */
    suspend fun pushProgress(
        mangaId: String,
        key: String,
        page: Int,
        finished: Boolean,
    ): Boolean {
        val lastPageRead = page.coerceAtLeast(0)
        val chapterId = try {
            gqlChapterIdForIndex(mangaId, key)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (chapterId != null && gqlUpdateProgress(chapterId, finished, lastPageRead)) {
            return true
        }
        return restUpdateProgress(mangaId, key, finished, lastPageRead)
    }

    suspend fun extensions(refresh: Boolean = false): List<SuwayomiExtension> {
        if (refresh) {
            try {
                gqlFetchExtensions()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // REST-only servers have no separate fetchExtensions mutation.
            }
        }
        return withTransportFallback { t ->
            if (t == Transport.REST) restExtensions() else gqlExtensions()
        }
    }

    suspend fun installExtension(pkg: String) = mutateExtension(
        pkg = pkg,
        action = "install",
        rest = { restInstallExtension(it) },
        graphql = { gqlUpdateExtension(it, "install") },
    )

    suspend fun updateExtension(pkg: String) = mutateExtension(
        pkg = pkg,
        action = "update",
        rest = { restUpdateExtension(it) },
        graphql = { gqlUpdateExtension(it, "update") },
    )

    suspend fun uninstallExtension(pkg: String) = mutateExtension(
        pkg = pkg,
        action = "uninstall",
        rest = { restUninstallExtension(it) },
        graphql = { gqlUpdateExtension(it, "uninstall") },
    )

    private suspend fun mutateExtension(
        pkg: String,
        action: String,
        rest: suspend (String) -> Boolean,
        graphql: suspend (String) -> Boolean,
    ) {
        try {
            withTransportFallback { t ->
                val ok = if (t == Transport.REST) rest(pkg) else graphql(pkg)
                if (!ok) throw IOException("Extension $action failed")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            val cleaned = SuwayomiIds.cleanServerMessage(e.message.orEmpty())
            throw IllegalStateException(cleaned.ifEmpty { "Extension $action failed" })
        } catch (e: Exception) {
            val cleaned = SuwayomiIds.cleanServerMessage(e.message.orEmpty())
            throw IllegalStateException(cleaned.ifEmpty { "Extension $action failed" })
        }
        clearSourcesCache()
    }

    /** Returns null when the server does not support extension repositories. */
    suspend fun extensionRepos(): List<ExtensionRepo>? {
        val data = gql("query { extensionStores { nodes { name indexUrl isLegacy } } }")
            ?: return null
        val storeObj = data["extensionStores"] as? JsonObject ?: return null
        val nodes = storeObj["nodes"] as? JsonArray ?: return emptyList()
        return nodes.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val indexUrl = jsonString(obj["indexUrl"])?.ifBlank { null } ?: return@mapNotNull null
            val name = jsonString(obj["name"])?.ifBlank { null } ?: indexUrl
            ExtensionRepo(
                name = name,
                indexUrl = indexUrl,
                isLegacy = jsonBool(obj["isLegacy"]),
            )
        }.distinctBy { it.indexUrl }
    }

    suspend fun addExtensionRepo(raw: String) {
        val indexUrls = SuwayomiIds.extensionRepoUrls(raw)
        if (indexUrls.isEmpty()) throw IllegalArgumentException("Invalid repository URL")
        if (!gqlReposSupported()) throw IllegalStateException("Extension repositories are not supported")
        var added = false
        var lastRefusal: String? = null
        for (indexUrl in indexUrls) {
            val result = gqlAddExtensionRepo(indexUrl)
            if (result.added) {
                added = true
                break
            }
            if (result.refusal != null) lastRefusal = result.refusal
        }
        if (!added) throw IllegalStateException(lastRefusal ?: "Repository rejected")
        gqlFetchExtensions()
        clearSourcesCache()
    }

    suspend fun removeExtensionRepo(url: String) {
        if (!gqlReposSupported()) return
        gqlRemoveExtensionRepo(url)
        gqlFetchExtensions()
        clearSourcesCache()
    }

    // ---- REST implementations (mirrors rest.ts) ----

    private suspend fun restSourceList(): JsonArray? =
        getJson("/api/v1/source/list") as? JsonArray

    private suspend fun restSourceListOk(): Boolean = restSourceList() != null

    private suspend fun restAbout(): Pair<String?, String?>? {
        val res = getJson("/api/v1/settings/about") as? JsonObject ?: return null
        return jsonString(res["name"])?.ifBlank { null } to jsonString(res["version"])?.ifBlank { null }
    }

    private suspend fun restSources(): List<SuwayomiSource> {
        val list = restSourceList() ?: throw IOException("suwayomi_rest_sources_unavailable")
        return list.mapNotNull { el ->
            val s = el as? JsonObject ?: return@mapNotNull null
            val id = jsonString(s["id"]) ?: return@mapNotNull null
            val lang = jsonString(s["lang"]) ?: "en"
            val icon = jsonStrictString(s["iconUrl"])?.let { resolveServerUrl(it) }
            SuwayomiSource(
                id = id,
                name = jsonString(s["name"]) ?: jsonString(s["displayName"]) ?: id,
                lang = lang,
                iconUrl = icon,
                supportsLatest = jsonBool(s["supportsLatest"]),
                isNsfw = jsonBool(s["isNsfw"]),
                isLocal = jsonBool(s["isLocal"]) || id == "0" || lang.equals("localsourcelang", ignoreCase = true),
            )
        }
    }

    private fun parseRestPage(res: JsonElement): RawPage {
        if (res is JsonObject) {
            val items = (res["mangaList"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            return RawPage(items = items, hasNextPage = jsonBool(res["hasNextPage"]))
        }
        if (res is JsonArray) {
            return RawPage(items = res.mapNotNull { it as? JsonObject }, hasNextPage = false)
        }
        return RawPage(items = emptyList(), hasNextPage = false)
    }

    private suspend fun restBrowse(sourceId: String, kind: BrowseKind, page: Int): RawPage {
        val res = getJson("/api/v1/source/$sourceId/${kind.restSegment}/$page")
            ?: throw IOException("suwayomi_rest_error")
        return parseRestPage(res)
    }

    private suspend fun restSearch(sourceId: String, query: String, page: Int): RawPage {
        val encoded = urlEncode(query)
        val res = getJson("/api/v1/source/$sourceId/search?searchTerm=$encoded&pageNum=$page")
            ?: throw IOException("suwayomi_rest_error")
        return parseRestPage(res)
    }

    private suspend fun restLibrary(): List<JsonObject> {
        val direct = getJson("/api/v1/library")
        if (direct is JsonArray) return direct.mapNotNull { it as? JsonObject }
        if (direct is JsonObject) {
            val list = direct["mangaList"] as? JsonArray
            if (list != null) return list.mapNotNull { it as? JsonObject }
        }
        val cats = getJson("/api/v1/category") as? JsonArray
        if (cats == null) {
            if (direct == null) throw IOException("Suwayomi server did not respond")
            return emptyList()
        }
        val merged = ArrayList<JsonObject>()
        val seen = HashSet<String>()
        for (catEl in cats) {
            val cat = catEl as? JsonObject ?: continue
            val catId = jsonString(cat["id"]) ?: continue
            val catRes = getJson("/api/v1/category/$catId")
            val arr = when (catRes) {
                is JsonArray -> catRes
                is JsonObject -> catRes["manga"] as? JsonArray
                else -> null
            } ?: continue
            for (mEl in arr) {
                val m = mEl as? JsonObject ?: continue
                val id = jsonString(m["id"])?.ifEmpty { null } ?: continue
                if (seen.add(id)) merged.add(m)
            }
        }
        return merged
    }

    private suspend fun restCategories(): List<JsonObject> {
        val list = getJson("/api/v1/category") as? JsonArray
            ?: throw IOException("suwayomi_categories_unavailable")
        return list.mapNotNull { it as? JsonObject }
    }

    private suspend fun restCategoryManga(id: String): List<JsonObject> {
        val list = getJson("/api/v1/category/${urlEncode(id)}") as? JsonArray
            ?: throw IOException("suwayomi_category_unavailable")
        return list.mapNotNull { it as? JsonObject }
    }

    private suspend fun restSetMangaInLibrary(mangaId: String, inLibrary: Boolean): Boolean {
        val path = "/api/v1/manga/$mangaId/library"
        return if (inLibrary) getOk(path) else deleteOk(path)
    }

    private suspend fun restMangaFull(mangaId: String): JsonObject {
        val full = getJson("/api/v1/manga/$mangaId/full") as? JsonObject
        if (full != null) return full
        return getJson("/api/v1/manga/$mangaId") as? JsonObject
            ?: throw IOException("suwayomi_rest_error")
    }

    private suspend fun restChapters(mangaId: String, refresh: Boolean): List<RawChapter> {
        val path = "/api/v1/manga/$mangaId/chapters"
        val list = if (refresh) {
            getJson("$path?onlineFetch=true") ?: getJson(path)
        } else {
            getJson(path)
        } ?: throw IOException("suwayomi_rest_error")
        if (list !is JsonArray) return emptyList()
        return list.mapNotNull { el ->
            val ch = el as? JsonObject ?: return@mapNotNull null
            val key = jsonString(ch["index"]) ?: return@mapNotNull null
            val cn = jsonDouble(ch["chapterNumber"])?.takeIf { it.isFinite() && it >= 0.0 }
            RawChapter(
                key = key,
                chapterNumber = cn,
                name = jsonString(ch["name"])?.ifEmpty { null },
                scanlator = jsonString(ch["scanlator"])?.ifEmpty { null },
                uploadDate = SuwayomiIds.toDateIso(ch["uploadDate"]),
                pageCount = jsonInt(ch["pageCount"])?.coerceAtLeast(0) ?: 0,
                downloaded = jsonBool(ch["downloaded"]),
                isRead = jsonBool(ch["read"]),
                lastPageRead = jsonInt(ch["lastPageRead"]),
            )
        }
    }

    private suspend fun restPageUrls(mangaId: String, index: String): List<String> {
        val chapter = getJson("/api/v1/manga/$mangaId/chapter/$index") as? JsonObject
            ?: throw IOException("suwayomi_rest_error")
        val count = jsonInt(chapter["pageCount"]) ?: 0
        if (count <= 0) return emptyList()
        return (0 until count).map { p -> "$base/api/v1/manga/$mangaId/chapter/$index/page/$p" }
    }

    private suspend fun restUpdateProgress(
        mangaId: String,
        index: String,
        isRead: Boolean,
        lastPageRead: Int,
    ): Boolean {
        if (!SuwayomiIds.isDigits(mangaId) || !SuwayomiIds.isDigits(index)) return false
        val bodyStr = buildString {
            append("lastPageRead=").append(lastPageRead.coerceAtLeast(0))
            if (isRead) append("&read=true")
        }
        return try {
            val res = execute(
                "PATCH",
                "/api/v1/manga/$mangaId/chapter/$index",
                bodyStr.toRequestBody(FORM_MEDIA_TYPE),
            )
            res.code in 200..299
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun restExtensions(): List<SuwayomiExtension> {
        val res = getJson("/api/v1/extension/list") ?: throw IOException("suwayomi_rest_error")
        if (res !is JsonArray) return emptyList()
        return res.mapNotNull { el ->
            val e = el as? JsonObject ?: return@mapNotNull null
            val pkgName = jsonString(e["pkgName"])?.ifBlank { null } ?: return@mapNotNull null
            SuwayomiExtension(
                pkgName = pkgName,
                apkName = jsonString(e["apkName"])?.ifBlank { null },
                name = jsonString(e["name"])?.ifBlank { null } ?: pkgName,
                lang = jsonString(e["lang"]) ?: "en",
                iconUrl = jsonStrictString(e["iconUrl"])?.let { resolveServerUrl(it) },
                versionName = jsonString(e["versionName"])?.ifBlank { null },
                installed = jsonBool(e["installed"]),
                hasUpdate = jsonBool(e["hasUpdate"]),
                obsolete = jsonBool(e["obsolete"]),
                isNsfw = jsonBool(e["isNsfw"]),
                repo = jsonString(e["repo"])?.ifBlank { null },
            )
        }
    }

    private suspend fun restInstallExtension(pkgName: String): Boolean =
        getOk("/api/v1/extension/install/${urlEncode(pkgName)}")

    private suspend fun restUninstallExtension(pkgName: String): Boolean =
        getOk("/api/v1/extension/uninstall/${urlEncode(pkgName)}")

    private suspend fun restUpdateExtension(pkgName: String): Boolean =
        getOk("/api/v1/extension/update/${urlEncode(pkgName)}")

    // ---- GraphQL implementations (mirrors graphql.ts & sync.ts) ----

    private suspend fun gqlAbout(): Pair<String?, String?>? {
        val data = gql("query { aboutServer { name version } }") ?: return null
        val v = data["aboutServer"] as? JsonObject ?: return null
        return jsonString(v["name"])?.ifBlank { null } to jsonString(v["version"])?.ifBlank { null }
    }

    private suspend fun gqlSources(): List<SuwayomiSource> {
        val data = gql("query { sources { nodes { id name lang iconUrl supportsLatest isNsfw } } }")
        val nodes = (data?.get("sources") as? JsonObject)?.get("nodes") as? JsonArray
            ?: throw IOException("suwayomi_graphql_sources_unavailable")
        return nodes.mapNotNull { el ->
            val s = el as? JsonObject ?: return@mapNotNull null
            val id = jsonString(s["id"]) ?: return@mapNotNull null
            val lang = jsonString(s["lang"]) ?: "en"
            SuwayomiSource(
                id = id,
                name = jsonString(s["name"]) ?: id,
                lang = lang,
                iconUrl = jsonStrictString(s["iconUrl"])?.let { resolveServerUrl(it) },
                supportsLatest = jsonBool(s["supportsLatest"]),
                isNsfw = jsonBool(s["isNsfw"]),
                isLocal = id == "0" || lang.equals("localsourcelang", ignoreCase = true),
            )
        }
    }

    private suspend fun gqlBrowse(
        sourceId: String,
        kind: BrowseKind,
        page: Int,
        query: String?,
    ): RawPage {
        if (!SuwayomiIds.isDigits(sourceId)) return RawPage(emptyList(), false)
        val q = """
            mutation(${'$'}page: Int!, ${'$'}query: String) {
              fetchSourceManga(input: { source: "$sourceId", type: ${kind.gqlEnum}, page: ${'$'}page, query: ${'$'}query }) {
                hasNextPage
                mangas { id title thumbnailUrl author artist status description }
              }
            }
        """.trimIndent()
        val vars = buildJsonObject {
            put("page", page)
            if (query != null) put("query", query) else put("query", JsonNull)
        }
        val data = gqlData(q, vars)
        val payload = data["fetchSourceManga"] as? JsonObject ?: throw IOException("suwayomi_graphql_shape")
        val items = (payload["mangas"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        return RawPage(items = items, hasNextPage = jsonBool(payload["hasNextPage"]))
    }

    private suspend fun gqlManga(mangaId: String): JsonObject? {
        if (!SuwayomiIds.isDigits(mangaId)) return null
        val q = """
            query {
              manga(id: $mangaId) { id title thumbnailUrl author artist status description sourceId initialized }
            }
        """.trimIndent()
        val data = gql(q)
        val cached = data?.get("manga") as? JsonObject
        if (cached != null && (cached["initialized"] as? JsonPrimitive)?.booleanOrNull != false) {
            return cached
        }
        val fq = """
            mutation {
              fetchMangaAndChapters(input: { id: $mangaId, fetchManga: true, fetchChapters: false }) {
                manga { id title thumbnailUrl author artist status description sourceId }
              }
            }
        """.trimIndent()
        val fdata = gql(fq)
        if (data == null && fdata == null) throw IOException("suwayomi_graphql_error")
        return (fdata?.get("fetchMangaAndChapters") as? JsonObject)?.get("manga") as? JsonObject ?: cached
    }

    private fun mapGqlChapters(chapters: JsonArray): List<RawChapter> = chapters.mapNotNull { el ->
        val ch = el as? JsonObject ?: return@mapNotNull null
        val order = jsonString(ch["sourceOrder"]) ?: return@mapNotNull null
        if (!SuwayomiIds.isDigits(order)) return@mapNotNull null
        val cn = jsonDouble(ch["chapterNumber"])?.takeIf { it.isFinite() && it >= 0.0 }
        RawChapter(
            // REST indexes and GraphQL sourceOrder describe the same chapter position.
            key = order,
            chapterNumber = cn,
            name = jsonString(ch["name"])?.ifEmpty { null },
            scanlator = jsonString(ch["scanlator"])?.ifEmpty { null },
            uploadDate = SuwayomiIds.toDateIso(ch["uploadDate"]),
            pageCount = jsonInt(ch["pageCount"])?.coerceAtLeast(0) ?: 0,
            downloaded = jsonBool(ch["isDownloaded"]),
            isRead = jsonBool(ch["isRead"]),
            lastPageRead = jsonInt(ch["lastPageRead"]),
        )
    }

    private suspend fun gqlChapters(mangaId: String, refresh: Boolean): List<RawChapter> {
        if (!SuwayomiIds.isDigits(mangaId)) return emptyList()
        val q = """
            query {
              chapters(condition: { mangaId: $mangaId }) {
                nodes { id sourceOrder name chapterNumber scanlator uploadDate pageCount isDownloaded isRead lastPageRead }
              }
            }
        """.trimIndent()
        val data = gql(q)
        val cachedNodes = (data?.get("chapters") as? JsonObject)?.get("nodes") as? JsonArray
        if (!refresh && cachedNodes != null && cachedNodes.isNotEmpty()) {
            return mapGqlChapters(cachedNodes)
        }
        val fq = """
            mutation {
              fetchChapters(input: { mangaId: $mangaId }) {
                chapters { id sourceOrder name chapterNumber scanlator uploadDate pageCount isDownloaded isRead lastPageRead }
              }
            }
        """.trimIndent()
        val fdata = gql(fq)
        if (data == null && fdata == null) throw IOException("suwayomi_graphql_error")
        val fetched = (fdata?.get("fetchChapters") as? JsonObject)?.get("chapters") as? JsonArray
        if (fetched != null) return mapGqlChapters(fetched)
        if (cachedNodes != null) return mapGqlChapters(cachedNodes)
        throw IOException("suwayomi_graphql_shape")
    }

    /** Resolves a REST-compatible manga-scoped index to its GraphQL database ID. */
    private suspend fun gqlChapterIdForIndex(mangaId: String, index: String): String {
        if (!SuwayomiIds.isDigits(mangaId) || !SuwayomiIds.isDigits(index)) {
            throw IOException("suwayomi_chapter_identity")
        }
        val data = gqlData(
            """
            query { chapters(condition: { mangaId: $mangaId, sourceOrder: $index }) {
              nodes { id mangaId sourceOrder }
            } }
            """.trimIndent(),
        )
        val nodes = (data["chapters"] as? JsonObject)?.get("nodes") as? JsonArray
        if (nodes == null || nodes.size != 1) throw IOException("suwayomi_chapter_identity")
        val chapter = nodes[0] as? JsonObject ?: throw IOException("suwayomi_chapter_identity")
        val id = jsonString(chapter["id"])
        if (
            jsonString(chapter["mangaId"]) != mangaId ||
            jsonString(chapter["sourceOrder"]) != index ||
            id == null ||
            !SuwayomiIds.isDigits(id)
        ) {
            throw IOException("suwayomi_chapter_identity")
        }
        return id
    }

    private suspend fun gqlPageUrls(chapterId: String): List<String> {
        if (!SuwayomiIds.isDigits(chapterId)) return emptyList()
        val q = """
            mutation {
              fetchChapterPages(input: { chapterId: $chapterId }) { pages }
            }
        """.trimIndent()
        val data = gqlData(q)
        val pages = (data["fetchChapterPages"] as? JsonObject)?.get("pages") as? JsonArray
            ?: throw IOException("suwayomi_graphql_shape")
        return pages.mapNotNull { el ->
            val p = jsonStrictString(el)?.ifBlank { null } ?: return@mapNotNull null
            resolveServerUrl(p)
        }
    }

    private suspend fun gqlLibrary(): List<JsonObject> {
        val data = gql(
            """
            query { mangas(condition: { inLibrary: true }) {
              nodes { id title thumbnailUrl author artist status description sourceId }
            } }
            """.trimIndent(),
        ) ?: throw IOException("Suwayomi server did not respond")
        val nodes = (data["mangas"] as? JsonObject)?.get("nodes") as? JsonArray
        return nodes?.mapNotNull { it as? JsonObject }.orEmpty()
    }

    private suspend fun gqlCategories(): List<JsonObject> {
        val data = gqlData("query { categories { nodes { id name order } } }")
        val nodes = (data["categories"] as? JsonObject)?.get("nodes") as? JsonArray
            ?: throw IOException("suwayomi_categories_unavailable")
        return nodes.mapNotNull { it as? JsonObject }
    }

    private suspend fun gqlCategoryManga(id: String): List<JsonObject> {
        val numId = id.toIntOrNull() ?: throw IOException("suwayomi_category_unavailable")
        val q = """
            query(${'$'}id: Int!) {
              category(id: ${'$'}id) { mangas { nodes {
                id title thumbnailUrl author artist status description sourceId
              } } }
            }
        """.trimIndent()
        val data = gqlData(q, buildJsonObject { put("id", numId) })
        val nodes = ((data["category"] as? JsonObject)?.get("mangas") as? JsonObject)?.get("nodes") as? JsonArray
            ?: throw IOException("suwayomi_category_unavailable")
        return nodes.mapNotNull { it as? JsonObject }
    }

    private suspend fun gqlSetMangaInLibrary(mangaId: String, inLibrary: Boolean): Boolean {
        val numId = mangaId.toIntOrNull() ?: return false
        val q = """
            mutation(${'$'}id: Int!, ${'$'}inLibrary: Boolean!) {
              updateManga(input: { id: ${'$'}id, patch: { inLibrary: ${'$'}inLibrary } }) {
                manga { id }
              }
            }
        """.trimIndent()
        val data = gql(q, buildJsonObject { put("id", numId); put("inLibrary", inLibrary) })
        val mangaObj = (data?.get("updateManga") as? JsonObject)?.get("manga") as? JsonObject
        return mangaObj?.get("id") != null && mangaObj["id"] !is JsonNull
    }

    private suspend fun gqlUpdateProgress(
        chapterId: String,
        isRead: Boolean,
        lastPageRead: Int,
    ): Boolean {
        val numId = chapterId.toIntOrNull() ?: return false
        val patch = if (isRead) "isRead: true, lastPageRead: ${'$'}last" else "lastPageRead: ${'$'}last"
        val q = """
            mutation(${'$'}id: Int!, ${'$'}last: Int!) {
              updateChapter(input: { id: ${'$'}id, patch: { $patch } }) {
                chapter { id isRead lastPageRead }
              }
            }
        """.trimIndent()
        val payload = buildJsonObject {
            put("query", q)
            put("variables", buildJsonObject { put("id", numId); put("last", lastPageRead.coerceAtLeast(0)) })
        }
        val res = postJson(GQL_PATH, payload) as? JsonObject ?: return false
        val errors = res["errors"] as? JsonArray
        if (errors != null && errors.isNotEmpty()) return false
        val ch = ((res["data"] as? JsonObject)?.get("updateChapter") as? JsonObject)?.get("chapter") as? JsonObject
        return ch?.get("id") != null && ch["id"] !is JsonNull
    }

    private suspend fun gqlExtensions(): List<SuwayomiExtension> {
        val data = gql(
            """
            query { extensions { nodes {
              pkgName apkName name lang iconUrl versionName isInstalled hasUpdate isObsolete isNsfw repo
            } } }
            """.trimIndent(),
        ) ?: throw IOException("suwayomi_graphql_error")
        val nodes = (data["extensions"] as? JsonObject)?.get("nodes") as? JsonArray ?: return emptyList()
        return nodes.mapNotNull { el ->
            val e = el as? JsonObject ?: return@mapNotNull null
            val pkgName = jsonString(e["pkgName"])?.ifBlank { null } ?: return@mapNotNull null
            SuwayomiExtension(
                pkgName = pkgName,
                apkName = jsonString(e["apkName"])?.ifBlank { null },
                name = jsonString(e["name"])?.ifBlank { null } ?: pkgName,
                lang = jsonString(e["lang"]) ?: "en",
                iconUrl = jsonStrictString(e["iconUrl"])?.let { resolveServerUrl(it) },
                versionName = jsonString(e["versionName"])?.ifBlank { null },
                installed = jsonBool(e["isInstalled"]),
                hasUpdate = jsonBool(e["hasUpdate"]),
                obsolete = jsonBool(e["isObsolete"]),
                isNsfw = jsonBool(e["isNsfw"]),
                repo = jsonString(e["repo"])?.ifBlank { null },
            )
        }
    }

    private suspend fun gqlUpdateExtension(pkgName: String, patch: String): Boolean {
        val q = """
            mutation(${'$'}id: String!) {
              updateExtension(input: { id: ${'$'}id, patch: { $patch: true } }) {
                extension { pkgName isInstalled }
              }
            }
        """.trimIndent()
        val data = gqlMutation(q, buildJsonObject { put("id", pkgName) })
        val ext = (data["updateExtension"] as? JsonObject)?.get("extension") as? JsonObject ?: return false
        return if (patch == "uninstall") !jsonBool(ext["isInstalled"]) else jsonBool(ext["isInstalled"])
    }

    private data class AddRepoOutcome(val added: Boolean, val refusal: String?)

    /** Returns added=false on server refusal; rethrows IOException when unanswered so callers do not retry another URL. */
    private suspend fun gqlAddExtensionRepo(indexUrl: String): AddRepoOutcome {
        val q = """
            mutation(${'$'}url: String!) {
              addExtensionStore(input: { indexUrl: ${'$'}url }) { extensionStore { indexUrl } }
            }
        """.trimIndent()
        val data = try {
            gqlMutation(q, buildJsonObject { put("url", indexUrl) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: SuwayomiServerError) {
            return AddRepoOutcome(added = false, refusal = e.message)
        } catch (e: IOException) {
            if (e.message == ERR_GQL_UNREACHABLE) throw e
            return AddRepoOutcome(added = false, refusal = null)
        }
        val store = (data["addExtensionStore"] as? JsonObject)?.get("extensionStore") as? JsonObject
        return AddRepoOutcome(added = store != null, refusal = null)
    }

    private suspend fun gqlRemoveExtensionRepo(indexUrl: String): Boolean {
        val q = """
            mutation(${'$'}url: String!) {
              removeExtensionStore(input: { indexUrl: ${'$'}url }) { clientMutationId }
            }
        """.trimIndent()
        return gql(q, buildJsonObject { put("url", indexUrl) }) != null
    }

    private suspend fun gqlFetchExtensions(): Boolean =
        gql("mutation { fetchExtensions(input: {}) { clientMutationId } }") != null

    private suspend fun gqlReposSupported(): Boolean {
        val data = gql("query { extensionStores { totalCount } }") ?: return false
        return data["extensionStores"] is JsonObject
    }

    private fun resolveServerUrl(pathOrUrl: String): String =
        if (pathOrUrl.startsWith("http://", ignoreCase = true) || pathOrUrl.startsWith("https://", ignoreCase = true)) {
            pathOrUrl
        } else {
            "$base$pathOrUrl"
        }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private companion object {
        const val GQL_PATH = "/api/graphql"
        const val ERR_GQL_UNREACHABLE = "suwayomi_graphql_unreachable"
        const val CONNECT_SECONDS = 10L
        /** Installing an extension or reading the stores again is slow on a small server. */
        const val TIMEOUT_SECONDS = 60L
        const val MAX_BODY_BYTES = 8 * 1024 * 1024
        const val MAX_CONCURRENT_REQUESTS = 4
        const val MAX_REDIRECTS = 5
        /** Chapters, not titles: a long evening with one manga is many of them. */
        const val HISTORY_SIZE = 300
        const val SOURCES_CACHE_TTL_MS = 5 * 60_000L
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        val FORM_MEDIA_TYPE = "application/x-www-form-urlencoded; charset=utf-8".toMediaType()
        val EMPTY_BODY: RequestBody = ByteArray(0).toRequestBody(null)
        val EMPTY_OBJECT: JsonObject = buildJsonObject {}
    }
}
