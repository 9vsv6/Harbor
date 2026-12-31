package app.harbor.android.data

import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

internal enum class WatchlistDirection { Export, Import }

internal data class TransferTitle(
    val name: String,
    val type: String,
    val imdb: String? = null,
    val tmdb: Int? = null,
    val anime: Boolean = false,
) {
    val aliases: Set<String>
        get() = setOfNotNull(
            imdb,
            tmdb?.let { "tmdb:${if (type == "movie") "movie" else "tv"}:$it" },
            tmdb?.takeIf { type == "series" }?.let { "tmdb:series:$it" },
        )
    val bucket get() = if (type == "movie") "movies" else "shows"
    fun toMeta(): Meta = if (imdb != null) Trakt.metahubMeta(imdb, type, name) else Meta(aliases.first(), type, name)
    fun traktWire() = buildJsonObject {
        putJsonObject("ids") {
            if (imdb != null) put("imdb", imdb) else put("tmdb", checkNotNull(tmdb))
        }
    }
}

internal data class WatchlistPreview(
    val direction: WatchlistDirection,
    val additions: List<TransferTitle>,
    val existing: List<String>,
    val skipped: List<String>,
    val skippedAnime: Int,
)

private val TMDB_WATCHLIST_ID = Regex("tmdb:(movie|tv|series):([0-9]+)")
private val ANIME_WATCHLIST_ID = Regex("^(?:kitsu|mal|anilist|anidb):")

internal fun Meta.transferTitle(): TransferTitle {
    val isShow = type in setOf("series", "tv", "channel")
    val tmdb = TMDB_WATCHLIST_ID.matchEntire(id)?.takeIf { (it.groupValues[1] != "movie") == isShow }
        ?.groupValues?.get(2)?.toIntOrNull()?.takeIf { it > 0 }
    return TransferTitle(name.ifBlank { id }, if (isShow) "series" else "movie", imdbTitleId(id), tmdb, ANIME_WATCHLIST_ID.containsMatchIn(id))
}

internal fun parseTraktTransferTitle(row: JsonObject): TransferTitle {
    val kind = row.string("type")
    val node = kind?.takeIf { it == "movie" || it == "show" }?.let(row::transferObject)
    val ids = node?.transferObject("ids")
    return TransferTitle(
        (node ?: kind?.let(row::transferObject))?.string("title").orEmpty(),
        if (kind == "show") "series" else "movie",
        imdbTitleId(ids?.string("imdb")),
        ids?.transferInt("tmdb")?.takeIf { it > 0 },
    )
}

internal fun watchlistPreview(
    direction: WatchlistDirection,
    source: List<TransferTitle>,
    destination: List<TransferTitle>,
): WatchlistPreview {
    val keys = destination.flatMapTo(hashSetOf()) { it.aliases }
    val seen = hashSetOf<String>()
    val additions = mutableListOf<TransferTitle>()
    val existing = mutableListOf<String>()
    val skipped = mutableListOf<String>()
    var skippedAnime = 0
    for (item in source) {
        val aliases = item.aliases
        when {
            aliases.isEmpty() -> {
                skipped += item.name
                if (item.anime) skippedAnime++
            }
            aliases.any { it in keys } -> existing += item.name
            aliases.any { it in seen } -> skipped += item.name
            else -> additions += item
        }
        seen += aliases
    }
    return WatchlistPreview(direction, additions, existing, skipped, skippedAnime)
}

internal data class WatchlistWriteResult(
    val added: Int = 0,
    val existing: Int = 0,
    val unmatched: Int = 0,
    val failed: Int = 0,
    val issue: String? = null,
    val failedTitles: List<String> = emptyList(),
) {
    val processed get() = added + existing + unmatched + failed
}

internal fun traktWatchlistResult(body: JsonObject, kind: String, size: Int): WatchlistWriteResult {
    val added = (body.transferObject("added")?.transferInt(kind) ?: 0).coerceIn(0, size)
    val existing = (body.transferObject("existing")?.transferInt(kind) ?: 0).coerceIn(0, size - added)
    return WatchlistWriteResult(added = added, existing = existing, unmatched = size - added - existing)
}

internal fun stremioBookmark(meta: Meta, existing: JsonObject?, now: String): JsonObject = buildJsonObject {
    if (existing != null) {
        existing.forEach { (key, value) -> put(key, value) }
    } else {
        put("_id", meta.id)
        put("name", meta.name)
        put("type", meta.type)
        put("poster", meta.poster)
        put("posterShape", "poster")
        put("_ctime", now)
        putJsonObject("state") {
            for (key in listOf("timeWatched", "timeOffset", "overallTimeWatched", "timesWatched", "flaggedWatched", "duration")) put(key, 0)
            for (key in listOf("lastWatched", "video_id", "watched", "lastVidReleased")) put(key, kotlinx.serialization.json.JsonNull)
            put("noNotif", false)
        }
        putJsonObject("behaviorHints") {
            put("defaultVideoId", kotlinx.serialization.json.JsonNull)
            put("featuredVideoId", kotlinx.serialization.json.JsonNull)
            put("hasScheduledVideos", false)
        }
    }
    put("removed", false)
    put("temp", false)
    put("_mtime", now)
}

internal class WatchlistTransfer(private val repository: Repository) {
    private val profile = repository.loadedProfileId
    private val trakt = checkNotNull(repository.trackers.value.trakt)
    private val nuvio = repository.accounts.shared.value.provider == "nuvio"
    private val nuvioUser = repository.accounts.nuvio.value.session?.userId
    private val slot = repository.accounts.nuvioSlot.value
    private val stremio = repository.account.value
    private val jsonType = "application/json".toMediaType()

    private fun guard() {
        val currentTrakt = repository.trackers.value.trakt
        check(repository.loadedProfileId == profile && (repository.accounts.shared.value.provider == "nuvio") == nuvio)
        check(currentTrakt?.accessToken != null && currentTrakt.clientId == trakt.clientId)
        check(trakt.user == null || currentTrakt.user == trakt.user)
        if (nuvio) {
            check(repository.accounts.nuvio.value.session?.userId == nuvioUser && repository.accounts.nuvioSlot.value == slot)
        } else check(repository.account.value == stremio)
    }

    suspend fun preview(direction: WatchlistDirection): WatchlistPreview {
        guard()
        val harbor = if (nuvio) repository.accounts.readTransferNuvioWatchlist(checkNotNull(nuvioUser), slot, ::guard)
        else StremioApi.library(checkNotNull(stremio).authKey, strict = true).filterNot { it.removed || it.temp }.map { it.toMeta() }
        val remote = readTraktWatchlist()
        guard()
        return withContext(Net.parseDispatcher) {
            val local = (harbor + repository.myList.value).distinctBy { it.id }.map { it.transferTitle() }
            if (direction == WatchlistDirection.Export) watchlistPreview(direction, local, remote)
            else watchlistPreview(direction, remote, local)
        }
    }

    private suspend fun readTraktWatchlist(): List<TransferTitle> {
        val out = mutableListOf<TransferTitle>()
        val seen = hashSetOf<Pair<String?, Any>>()
        for (page in 1..200) {
            if (page > 1) delay(250)
            guard()
            val response = repository.withTrakt {
                guard()
                val path = "/sync/watchlist?sort_by=added&sort_how=desc&page=$page&limit=250"
                Net.parseElement(traktCall(Trakt.request(it, path).build())) as JsonArray
            }
            val entries = withContext(Net.parseDispatcher) {
                response.mapNotNull { it as? JsonObject }.filter { row ->
                    val kind = row.string("type")
                    seen.add(kind to (kind?.let(row::transferObject)?.transferObject("ids")?.transferInt("trakt") ?: row))
                }.map(::parseTraktTransferTitle)
            }
            out += entries
            if (entries.isEmpty()) break
            if (page == 200) error("Trakt kept paging past 200 pages of your watchlist.")
        }
        return out
    }

    suspend fun write(preview: WatchlistPreview, progress: (WatchlistWriteResult) -> Unit): WatchlistWriteResult {
        guard()
        var result = WatchlistWriteResult()
        val groups = if (preview.direction == WatchlistDirection.Export) preview.additions.groupBy { it.bucket }.values
        else listOf(preview.additions)
        for (batch in groups.flatMap { it.chunked(100) }) {
            if (result.processed > 0) delay(250)
            guard()
            var stop = false
            val outcome = try {
                if (preview.direction == WatchlistDirection.Export) export(batch) else import(batch)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                guard()
                stop = preview.direction == WatchlistDirection.Export && (error as? Net.HttpError)?.code in setOf(401, 403, 420, 423, 429)
                WatchlistWriteResult(
                    failed = batch.size,
                    issue = if (preview.direction == WatchlistDirection.Export) traktTransferError(error) else "Couldn't save to your Harbor watchlist. Try again.",
                    failedTitles = batch.take(8).map { it.name },
                )
            }
            result = WatchlistWriteResult(
                added = result.added + outcome.added,
                existing = result.existing + outcome.existing,
                unmatched = result.unmatched + outcome.unmatched,
                failed = result.failed + outcome.failed,
                issue = result.issue ?: outcome.issue,
                failedTitles = (result.failedTitles + outcome.failedTitles).take(8),
            )
            progress(result)
            if (stop) {
                result = result.copy(failed = result.failed + preview.additions.size - result.processed)
                progress(result)
                break
            }
        }
        return result
    }

    private suspend fun export(batch: List<TransferTitle>): WatchlistWriteResult {
        val bucket = batch.first().bucket
        val body = buildJsonObject { put(bucket, JsonArray(batch.map { it.traktWire() })) }.toString().toRequestBody(jsonType)
        return repository.withTrakt {
            guard()
            val data = Net.parseObject(traktCall(Trakt.request(it, "/sync/watchlist").post(body).build()))
            val result = traktWatchlistResult(data, bucket, batch.size)
            val reportedMissing = data.transferObject("not_found")?.transferArray(bucket).orEmpty().mapNotNull { row ->
                val ids = (row as? JsonObject)?.let { it.transferObject("ids") ?: it } ?: return@mapNotNull null
                imdbTitleId(ids.string("imdb")) ?: ids.transferInt("tmdb")?.let { "tmdb:${if (bucket == "movies") "movie" else "tv"}:$it" }
            }.toSet()
            result.copy(failedTitles = batch.filter { title -> title.aliases.any { it in reportedMissing } }.take(8).map { it.name })
        }
    }

    private suspend fun import(batch: List<TransferTitle>): WatchlistWriteResult {
        val local = (repository.myList.value + if (nuvio) repository.accounts.nuvioLibrary.value else emptyList())
            .flatMapTo(hashSetOf()) { it.transferTitle().aliases }
        val candidates = batch.filterNot { title -> title.aliases.any { it in local } }
        if (candidates.isEmpty()) return WatchlistWriteResult(existing = batch.size)
        if (nuvio) {
            repository.accounts.addTransferredNuvioWatchlist(checkNotNull(nuvioUser), slot, candidates.map { it.toMeta() }, ::guard)
            return WatchlistWriteResult(added = candidates.size, existing = batch.size - candidates.size)
        }

        val authKey = checkNotNull(stremio).authKey
        val aliases = candidates.flatMap { it.aliases }.distinct()
        val previous = StremioApi.libraryItems(authKey, aliases).associateBy { it.string("_id") }
        guard()
        val now = Instant.now().toString()
        val changed = candidates.mapNotNull { title ->
            if (title.aliases.any { previous[it]?.let { row -> row.transferFlag("removed") != true && row.transferFlag("temp") != true } == true }) return@mapNotNull null
            val meta = title.toMeta()
            val old = title.aliases.firstNotNullOfOrNull { previous[it] }
            stremioBookmark(meta, old, now)
        }
        if (changed.isNotEmpty()) {
            StremioApi.putLibraryItems(authKey, changed)
            guard()
            val cached = withContext(Net.parseDispatcher) {
                changed.mapNotNull { row -> runCatching { Net.json.decodeFromJsonElement(LibraryItem.serializer(), row) }.getOrNull() }
            }
            guard()
            repository.cacheWatchlistImport(cached)
        }
        return WatchlistWriteResult(added = changed.size, existing = batch.size - changed.size)
    }
}

private const val TRAKT_CONNECTION_ERROR = "Couldn't reach Trakt. Check your connection and try again."

internal fun traktTransferError(error: Exception): String = when (val code = (error as? Net.HttpError)?.code) {
    401 -> "Trakt sign-in expired. Reconnect Trakt in settings and try again."
    403, 423 -> "Trakt rejected the request (account locked or permission denied)."
    420 -> "Trakt account limit reached. Upgrade to Trakt VIP or trim your watchlist."
    429 -> "Trakt is rate-limiting. Wait a minute and try again."
    in 500..599 -> "Trakt is having server trouble (HTTP $code). Try again shortly."
    null -> TRAKT_CONNECTION_ERROR
    else -> "Trakt rejected the request (HTTP $code)."
}
