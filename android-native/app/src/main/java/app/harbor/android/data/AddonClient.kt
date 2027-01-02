package app.harbor.android.data

import android.net.Uri
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray

/** Tries providers in precedence order, giving each only its share of the total wait. */
internal suspend fun <A, M : Any> firstMetadata(
    addons: List<A>,
    perAddonMs: Long,
    overallMs: Long,
    load: suspend (A) -> M?,
): M? = withTimeoutOrNull(overallMs) {
    for (addon in addons) {
        val meta = withTimeoutOrNull(perAddonMs) { load(addon) }
        if (meta != null) return@withTimeoutOrNull meta
    }
    null
}

/** Talks the Stremio addon protocol to any installed addon. */
object AddonClient {
    /** Used before sign-in, and kept as the metadata source if an account has none. */
    val defaults = listOf(
        "https://v3-cinemeta.strem.io/manifest.json",
        "https://opensubtitles-v3.strem.io/manifest.json",
    )

    /** Always on for details and browsing, whatever the account has installed. */
    val builtins = listOf(
        "https://v3-cinemeta.strem.io/manifest.json",
        KITSU,
    )

    const val CINEMETA_ID = "com.linvo.cinemeta"
    const val KITSU = "https://anime-kitsu.strem.fun/manifest.json"
    const val KITSU_ID = "community.anime.kitsu"

    /** How long a stream addon may take before it's skipped (Settings → Sources → Addon timeout). */
    @Volatile var streamTimeoutMs = 20_000L

    private const val MAX_MANIFEST_BYTES = 1024 * 1024L
    private const val MAX_RESOURCE_BYTES = 16 * 1024 * 1024L
    private val manifestClient by lazy { Net.client.newBuilder().callTimeout(45, java.util.concurrent.TimeUnit.SECONDS).build() }

    private val manifestRequests = ManifestRequests(
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO + BackgroundFailures),
        fetch = { url ->
            val request = okhttp3.Request.Builder().url(url).header("User-Agent", Net.USER_AGENT)
                .header("Accept", "application/json").build()
            with(Net) {
                manifestClient.newCall(request).await { response ->
                    if (response.code == 429) throw ManifestRequests.RateLimited(response.header("Retry-After"))
                    if (!response.isSuccessful) throw java.io.IOException("Manifest fetch failed (HTTP ${response.code}). Check the URL.")
                    val body = response.body?.byteStream()?.readBoundedText(MAX_MANIFEST_BYTES, "Addon manifest is too large").orEmpty()
                    requireJsonLimits(body)
                    body
                }
            }
        },
    )

    // The coroutine enforces this addon's allowance, including settings longer than 60 seconds.
    private val aioClient by lazy { Net.client.newBuilder().readTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS).build() }

    internal fun streamTimeout(addon: Addon): Long =
        if (isAio(addon)) maxOf(60_000L, streamTimeoutMs) else streamTimeoutMs

    private fun isAio(addon: Addon): Boolean = Regex("aiostreams|aio[\\s-]?streams", RegexOption.IGNORE_CASE)
        .containsMatchIn("${addon.manifest.name} ${addon.manifest.id} ${addon.transportUrl}")

    /** The manifest exactly as the addon serves it, for saving into the collection. */
    suspend fun manifestJson(transportUrl: String): JsonObject =
        Net.parseObject(manifestRequests.get(transportUrl))

    suspend fun manifest(transportUrl: String): Addon {
        val body = manifestRequests.get(transportUrl)
        val manifest = withContext(Net.parseDispatcher) { Net.json.decodeFromString(Manifest.serializer(), body) }
        return Addon(transportUrl, manifest)
    }

    /**
     * A short reason for the sources page. Raw messages can hold the addon's link, and a
     * configured addon's link can hold a debrid key, so links never reach the screen.
     */
    fun failureReason(e: Throwable?): String = when (e) {
        null -> "Couldn't be reached"
        is java.net.SocketTimeoutException -> "Timed out"
        is java.net.UnknownHostException, is java.net.ConnectException -> "Couldn't connect"
        is java.net.URISyntaxException -> "Its addon link can't be read. Reinstall the addon."
        else -> e.message?.replace(Regex("[a-zA-Z][a-zA-Z0-9+.-]*://\\S+"), "")?.trim()?.trimEnd(':', ' ')
            ?.takeIf { it.isNotBlank() } ?: "Couldn't be reached"
    }

    private fun path(addon: Addon, resource: String, type: String, id: String, extra: Map<String, String> = emptyMap()): String {
        val extras = if (extra.isEmpty()) "" else "/" + extra.entries.joinToString("&") { (k, v) -> "$k=${Uri.encode(v)}" }
        return addon.resourceUrl("$resource/$type/${Uri.encode(id)}$extras.json")
    }

    /** One retry: the first request on a fresh connection sometimes fails on mobile networks. */
    private suspend fun fetch(url: String, client: okhttp3.OkHttpClient = Net.client): JsonObject {
        val body = try {
            Net.get(url, client, MAX_RESOURCE_BYTES)
        } catch (e: java.io.IOException) {
            if (e.message?.startsWith("HTTP 4") == true) throw e
            kotlinx.coroutines.delay(400)
            Net.get(url, client, MAX_RESOURCE_BYTES)
        }
        return withContext(Net.parseDispatcher) {
            requireJsonLimits(body)
            Net.json.parseToJsonElement(body).jsonObject
        }
    }

    suspend fun catalog(addon: Addon, catalog: CatalogDef, extra: Map<String, String> = emptyMap(), filterKids: Boolean = true): List<Meta> {
        if (AdultContent.hidden && (AdultContent.addon(addon.manifest) || AdultContent.catalog(catalog))) return emptyList()
        val body = fetch(path(addon, "catalog", catalog.type, catalog.id, extra))
        return withContext(Net.parseDispatcher) {
            // Cinemeta lists every episode of every show in a row: most of the row's size, which a TV box then
            // read, compared and saved for nothing. The title's own entry brings them when it's opened.
            fun lean(o: JsonObject) = if (app.harbor.android.perf.Perf.isTv && "videos" in o &&
                addon.manifest.supports("meta", o.string("type") ?: catalog.type, o.string("id").orEmpty())
            ) JsonObject(o - "videos") else o
            val raw = body["metas"].arrayOrNull?.mapNotNull {
                runCatching { Net.json.decodeFromJsonElement(Meta.serializer(), if (it is JsonObject) lean(it) else it) }.getOrNull()
            } ?: emptyList()
            if (filterKids) KidsFilter.filterMetas(raw) else raw
        }
    }

    /**
     * Each addon's answer for a title, shared for two minutes: the title page, the player opened from
     * it and the page shown again on the way back ask for the same (often large) entry within moments
     * of each other, and one request now answers them all. Few are kept, as a long series' entry is big.
     */
    // Generous enough for a long series' entry on a slow TV box; a stuck addon still gives way to the next.
    private const val META_ADDON_TIMEOUT_MS = 6_000L
    private const val META_TIMEOUT_MS = 15_000L
    private val metaRequests = SharedRequests<String, Meta>(max = 8, ttlMs = 2 * 60_000L, cancelWhenUnused = true)

    /** Full metadata from the first addon that has it. */
    suspend fun meta(addons: List<Addon>, type: String, id: String): Meta? = firstMetadata(
        // A plugin's own title: an addon that takes any id would be asked for something it can't know.
        if (id.startsWith("plugin:")) emptyList() else addons.filter { it.manifest.supports("meta", type, id) }, META_ADDON_TIMEOUT_MS, META_TIMEOUT_MS,
    ) { addon ->
        val url = path(addon, "meta", type, id)
        metaRequests.get(url) {
            withTimeoutOrNull(META_ADDON_TIMEOUT_MS) {
                val body = fetch(url)
                withContext(Net.parseDispatcher) {
                    // Episode lists key on the id: an addon that repeats one would crash the title page.
                    body["meta"]?.let { Net.json.decodeFromJsonElement(Meta.serializer(), it) }?.let { m -> m.copy(videos = m.videos?.distinctBy { v -> v.id }) }
                        ?.also { m -> EpisodeCounts.note(id, m.videos) }
                }
            }
        }
    }

    data class AddonStreams(val addon: Addon, val streams: List<Stream>, val error: String? = null)

    /**
     * Each addon's streams for a title, kept a few minutes: the player's source switcher, "try the next
     * source" and the sources page opened again show them at once instead of asking every addon again.
     * Refresh on the sources page forgets them.
     */
    private class CachedStreams(val at: Long, val streams: List<Stream>)
    private val streamCache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, CachedStreams>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedStreams>?): Boolean =
                size > if (app.harbor.android.perf.Perf.tier == app.harbor.android.perf.DeviceTier.LOW) 4 else 40
        }
    )
    private const val STREAM_CACHE_MS = 5 * 60_000L

    fun forgetStreams() = streamCache.clear()

    /** Streams from every addon that offers them, in parallel; a slow addon times out alone. */
    suspend fun streams(addons: List<Addon>, type: String, id: String, onEach: (suspend (AddonStreams) -> Unit)? = null): List<AddonStreams> =
        streams(addons, onEach) { addon -> if (addon.manifest.supports("stream", type, id)) listOf(type to id) else emptyList() }

    /**
     * As above, each addon asked under the (type, id) pairs `pick` chooses for it (anime ids or IMDb).
     * `onEach` hears each addon as it answers, so a list can fill in before the slowest one is done.
     */
    suspend fun streams(
        addons: List<Addon>,
        onEach: (suspend (AddonStreams) -> Unit)? = null,
        pick: (Addon) -> List<Pair<String, String>>,
    ): List<AddonStreams> = withContext(Dispatchers.Default) {
        addons.map { it to pick(it) }.filter { it.second.isNotEmpty() }.map { (addon, ids) ->
            async {
                val result = withTimeoutOrNull(streamTimeout(addon)) {
                    runCatching {
                        // Its own scope: one failed id fails this addon alone, not the others.
                        coroutineScope {
                            ids.map { (type, id) ->
                                async {
                                    val url = path(addon, "stream", type, id)
                                    val now = System.currentTimeMillis()
                                    streamCache[url]?.takeIf { now - it.at < STREAM_CACHE_MS }?.let { return@async KidsFilter.filterStreams(it.streams) }
                                    val list = fetch(url, if (isAio(addon)) aioClient else Net.client)["streams"].arrayOrNull?.mapNotNull {
                                            runCatching { Net.json.decodeFromJsonElement(Stream.serializer(), it) }.getOrNull()
                                        } ?: emptyList()
                                    // Only answers worth keeping; an empty one may be an addon still warming up.
                                    if (list.isNotEmpty()) {
                                        streamCache[url] = CachedStreams(now, list)
                                    }
                                    KidsFilter.filterStreams(list)
                                }
                            }.awaitAll().flatten()
                        }
                    }
                }
                // Left the screen: stop here rather than report the cancellation as the addon's error.
                ensureActive()
                val group = when {
                    result == null -> AddonStreams(addon, emptyList(), "Timed out")
                    result.isFailure -> AddonStreams(addon, emptyList(), failureReason(result.exceptionOrNull()))
                    else -> AddonStreams(addon, result.getOrThrow())
                }
                // A listener that fails mustn't cancel the addons still loading.
                onEach?.let { listener -> runCatching { listener(group) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it } }
                group
            }
        }.awaitAll()
    }

    /**
     * [hints] tell each addon which file is playing. With them, the plain list still follows unless the
     * first answer already has one of [languages]; [plainToo] false asks for the file's own only.
     */
    suspend fun subtitles(
        addons: List<Addon>, type: String, id: String,
        hints: SubtitleHints = SubtitleHints(), languages: List<String> = emptyList(), plainToo: Boolean = true,
    ): List<Subtitle> = coroutineScope {
        addons.filter { it.manifest.supports("subtitles", type, id) }.map { addon ->
            async {
                withTimeoutOrNull(15_000) {
                    suspend fun rows(extra: Map<String, String>): List<Subtitle> = try {
                        val body = fetch(path(addon, "subtitles", type, id, extra))
                        withContext(Net.parseDispatcher) {
                            val perLanguage = HashMap<String, Int>()
                            body["subtitles"].arrayOrNull?.mapNotNull { element ->
                                val sub = runCatching { Net.json.decodeFromJsonElement(Subtitle.serializer(), element) }.getOrNull()
                                    ?: return@mapNotNull null
                                // What Harbor PC reads to name it: the addon's label, the release, the format and the site behind it.
                                val o = element as? JsonObject
                                fun text(key: String) = (o?.get(key) as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
                                val n = perLanguage.merge(sub.lang.lowercase(), 1, Int::plus) ?: 1
                                val hints = listOf(text("provider"), text("source"), text("name"), text("addon"), sub.id, sub.url)
                                sub.copy(
                                    label = text("label"),
                                    release = text("subtitleFileName") ?: text("m") ?: text("release"),
                                    format = text("SubFormat") ?: text("format"),
                                    from = addon.manifest.name,
                                    upstream = SubtitleNames.upstream(hints),
                                    number = n,
                                    downloads = (o?.get("downloads") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 0,
                                    hearingImpaired = (o?.get("hearing_impaired") ?: o?.get("hearingImpaired"))?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content == "true" } == true,
                                    forced = (o?.get("forced") as? kotlinx.serialization.json.JsonPrimitive)?.content == "true",
                                )
                            } ?: emptyList()
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                    val extra = hints.extra()
                    when {
                        extra.isEmpty() -> rows(emptyMap())
                        !plainToo -> rows(extra)
                        else -> hintedThenPlain({ rows(extra) }, { rows(emptyMap()) },
                            enough = { found -> found.any { sub -> languages.any { AudioChoices.sameLanguage(sub.lang, it) } } })
                    }
                } ?: emptyList()
            }
        }.awaitAll().flatten().distinctBy { it.url }
    }
}
