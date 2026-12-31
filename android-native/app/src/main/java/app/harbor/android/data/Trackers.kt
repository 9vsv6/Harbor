package app.harbor.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * A tracker sign-in. The client id (and Trakt's secret) come from an app the user
 * registers with the tracker themselves, the same way debrid keys are pasted.
 */
@Serializable
data class TrackerAuth(
    val clientId: String,
    val clientSecret: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val expiresAt: Long = 0,
    val user: String? = null,
    /** When you signed in (0 for sign-ins from before it was kept), for "Authorized 3 days ago". */
    val createdAt: Long = 0,
) {
    /** Token renewal must not change the identity of an account's UI or in-flight actions. */
    val accountIdentity: Pair<String, String?> get() = clientId to user
}

@Serializable
data class TrackerSettings(
    val trakt: TrackerAuth? = null,
    val simkl: TrackerAuth? = null,
    val anilist: TrackerAuth? = null,
    val mal: TrackerAuth? = null,
    /** Refract, with a personal API key (outbound only). */
    val refract: RefractAuth? = null,
    /** Metron, for comics, with a token from the account's page. */
    val metron: app.harbor.android.data.manga.MetronAuth? = null,
    /** Comic Vine's API key, for the issues of a comic. */
    val comicVine: app.harbor.android.data.manga.ComicVineAuth? = null,
)

/** What a device sign-in shows the user: a code to type on the tracker's site. */
data class DeviceCode(val userCode: String, val url: String, val deviceCode: String, val intervalS: Int, val expiresInS: Int)

/**
 * What's playing, in the terms the trackers use: the title's IMDb or TMDB id, or for anime its
 * Kitsu/MAL/AniList/AniDB entry, plus the episode for a series.
 */
@Serializable
data class Scrobble(
    val imdb: String?,
    val kitsu: String?,
    val type: String,
    val season: Int?,
    val episode: Int?,
    val tmdb: Int? = null,
    val mal: Int? = null,
    val anilist: Int? = null,
    val anidb: Int? = null,
    val title: String? = null,
    val year: Int? = null,
    /** An anime episode's place in its IMDb show (Kitsu addon imdbSeason/imdbEpisode), which Trakt numbers by. */
    val imdbSeason: Int? = null,
    val imdbEpisode: Int? = null,
    /** What finds that episode on Trakt when Trakt numbers the show another way ([TrackerPolicy.traktPlace]). */
    val absoluteEpisode: Int? = null,
    val episodeTitle: String? = null,
    val released: String? = null,
) {
    val isEpisode: Boolean get() = type != "movie" && season != null && episode != null

    companion object {
        private val imdbId = Regex("^tt\\d+$")

        /**
         * The scrobble target for `videoId` of `metaId` (trakt/ids.ts stremioIdToTraktTarget and
         * simkl/scrobble-body.ts): `tt…`, `tmdb:movie:N`/`tmdb:tv:N`, or an anime entry id. The
         * episode comes from the video's own numbers, else from the id's trailing `:season:episode`
         * (`:episode` for anime). Null when the title has no id a tracker knows.
         */
        fun of(
            metaId: String, type: String, videoId: String, season: Int?, episode: Int?, title: String? = null, year: Int? = null,
            videoImdb: String? = null, imdbSeason: Int? = null, imdbEpisode: Int? = null,
            absoluteEpisode: Int? = null, episodeTitle: String? = null, released: String? = null,
        ): Scrobble? {
            val parts = metaId.split(':')
            val movie = type == "movie"
            val v = videoId.split(':')
            fun trailing(from: Int): Pair<Int?, Int?> {
                val rest = v.drop(from)
                return if (rest.size >= 2) rest[rest.size - 2].toIntOrNull() to rest.last().toIntOrNull() else null to null
            }
            val base = Scrobble(null, null, if (movie) "movie" else "series", null, null, title = title?.takeIf { it.isNotBlank() }, year = year)
            val target = when {
                imdbId.matches(parts[0]) -> {
                    val (s, e) = if (v.firstOrNull() == parts[0]) trailing(1) else null to null
                    base.copy(imdb = parts[0], season = season ?: s, episode = episode ?: e)
                }
                parts[0] == "tmdb" -> {
                    val kind = parts.getOrNull(1)
                    val id = (if (kind == "movie" || kind == "tv" || kind == "series") parts.getOrNull(2) else kind)?.toIntOrNull()?.takeIf { it > 0 } ?: return null
                    val skip = if (kind == "movie" || kind == "tv" || kind == "series") 3 else 2
                    val (s, e) = if (v.firstOrNull() == "tmdb") trailing(skip) else null to null
                    base.copy(tmdb = id, season = season ?: s, episode = episode ?: e)
                }
                parts[0] in setOf("kitsu", "mal", "anilist", "anidb") -> {
                    val id = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 } ?: return null
                    // An anime video id is `kitsu:{entry}:{episode}`: its last part is the episode.
                    val e = episode ?: v.takeIf { it.size >= 3 && it[0] == parts[0] }?.last()?.toIntOrNull()
                    // trakt/ids.ts: an anime episode reaches Trakt through the IMDb show and numbering
                    // the Kitsu addon maps it to; Simkl, AniList and MAL keep using the entry's own ids.
                    val mappedImdb = videoImdb?.trim()?.lowercase(java.util.Locale.ROOT)?.takeIf { imdbId.matches(it) }
                    val withEpisode = base.copy(
                        season = season, episode = e, imdb = mappedImdb,
                        imdbSeason = imdbSeason?.takeIf { mappedImdb != null && it >= 0 },
                        imdbEpisode = imdbEpisode?.takeIf { mappedImdb != null && it > 0 },
                        absoluteEpisode = absoluteEpisode?.takeIf { mappedImdb != null && it > 0 },
                        episodeTitle = episodeTitle?.takeIf { mappedImdb != null },
                        released = released?.takeIf { mappedImdb != null },
                    )
                    when (parts[0]) {
                        "kitsu" -> withEpisode.copy(kitsu = id.toString())
                        "mal" -> withEpisode.copy(mal = id)
                        "anilist" -> withEpisode.copy(anilist = id)
                        else -> withEpisode.copy(anidb = id)
                    }
                }
                else -> return null
            }
            return if (movie) target.copy(
                season = null, episode = null, imdbSeason = null, imdbEpisode = null, absoluteEpisode = null, episodeTitle = null, released = null,
            ) else target
        }
    }
}

private val jsonType = "application/json".toMediaType()

// ---------------- Trakt ----------------

/** Runs a Trakt request; a 429 waits as long as Trakt asks (1–30 s) and tries once more (trakt/client.ts). */
internal suspend fun traktCall(request: Request): String = try {
    Net.call(request)
} catch (e: Net.HttpError) {
    if (e.code != 429) throw e
    delay(TrackerPolicy.traktRetryDelayMs(e.retryAfter))
    Net.call(request)
}

/** How a scrobble went (trakt/scrobble.ts ScrobbleOutcome). */
enum class ScrobbleOutcome { Recorded, AlreadyRecorded, Failed }

object Trakt {
    private const val API = "https://api.trakt.tv"
    /** Harbor's own Trakt app (lib/trakt/config.ts); its secret stays on Harbor's token proxy. */
    const val HARBOR_CLIENT = "wL17DxIVWSRSKgCXLJGnRvwT2c8vUcqUtxSo5u4Mt7Q"
    private const val PROXY = "https://harborcommunity.site/api/trakt"
    private fun builtIn(auth: TrackerAuth) = auth.clientId == HARBOR_CLIENT && auth.clientSecret.isNullOrBlank()

    internal fun request(auth: TrackerAuth, path: String) = Request.Builder().url(API + path)
        .header("trakt-api-version", "2")
        .header("trakt-api-key", auth.clientId)
        .header("Content-Type", "application/json")
        .apply { auth.accessToken?.let { header("Authorization", "Bearer $it") } }

    suspend fun deviceCode(clientId: String): DeviceCode {
        val body = buildJsonObject { put("client_id", clientId) }.toString().toRequestBody(jsonType)
        val json = Net.json.parseToJsonElement(Net.call(Request.Builder().url("$API/oauth/device/code").post(body).build())).jsonObject
        return DeviceCode(
            json.string("user_code")!!,
            json.string("verification_url") ?: "https://trakt.tv/activate",
            json.string("device_code")!!,
            json["interval"]?.jsonPrimitive?.intOrNull ?: 5,
            json["expires_in"]?.jsonPrimitive?.intOrNull ?: 600,
        )
    }

    /** Polls until the user approves the code on trakt.tv (or it expires). */
    suspend fun awaitToken(clientId: String, secret: String, code: DeviceCode): TrackerAuth {
        val deadline = System.currentTimeMillis() + code.expiresInS * 1000L
        var interval = code.intervalS * 1000L
        var networkFailures = 0
        while (System.currentTimeMillis() < deadline) {
            delay(interval)
            val proxied = secret.isBlank()
            val body = buildJsonObject {
                put("code", code.deviceCode)
                if (!proxied) { put("client_id", clientId); put("client_secret", secret) }
            }.toString().toRequestBody(jsonType)
            try {
                val url = if (proxied) "$PROXY/device-token" else "$API/oauth/device/token"
                val json = Net.json.parseToJsonElement(Net.call(Request.Builder().url(url).post(body).build())).jsonObject
                val auth = tokens(TrackerAuth(clientId, secret.ifBlank { null }), json)
                return auth.copy(user = runCatching { username(auth) }.getOrNull())
            } catch (e: Net.HttpError) {
                networkFailures = 0
                when (e.code) {
                    400 -> continue // Waiting for the user.
                    429 -> interval += 1000 // Polling too fast.
                    404 -> error("Trakt didn't recognise the code. Try again.")
                    409 -> error("That code was already used.")
                    410 -> error("The code expired. Try again.")
                    418 -> error("You denied the request on trakt.tv.")
                    else -> throw e
                }
            } catch (e: java.io.IOException) {
                // A dropped connection or a failed lookup while the user is still typing the code
                // shouldn't end the sign-in: keep polling, and only give up after a run of failures.
                if (++networkFailures >= TRAKT_POLL_NETWORK_FAILURES) error(TrackerPolicy.traktPollNetworkMessage(e, proxied))
                continue
            }
        }
        error("The code expired. Try again.")
    }

    /** Polls in a row that may fail on the network before the sign-in gives up (about 20 s at Trakt's 5 s interval). */
    private const val TRAKT_POLL_NETWORK_FAILURES = 4

    private fun tokens(base: TrackerAuth, json: JsonObject) = base.copy(
        accessToken = json.string("access_token"),
        refreshToken = json.string("refresh_token"),
        expiresAt = System.currentTimeMillis() + (json["expires_in"]?.jsonPrimitive?.longOrNull ?: 7_776_000) * 1000,
    )

    private suspend fun username(auth: TrackerAuth): String? =
        Net.json.parseToJsonElement(traktCall(request(auth, "/users/settings").build())).jsonObject["user"].objectOrNull?.string("username")

    /** Set where the sign-in is shared with other devices, which then renew it in turns. */
    @Volatile var renewal: (suspend (TrackerAuth, suspend () -> TrackerAuth) -> TrackerAuth)? = null

    private val refreshing = kotlinx.coroutines.sync.Mutex()
    private var lastRefresh: Pair<String, TrackerAuth>? = null

    /**
     * Renews the sign-in in its last hour ([TrackerPolicy.traktDue]), or now (force) after Trakt
     * refused it. A refresh token works once, so renewals run one at a time and a second
     * caller gets the first one's result instead of spending the token again.
     */
    suspend fun fresh(auth: TrackerAuth, force: Boolean = false): TrackerAuth {
        val refreshToken = auth.refreshToken ?: return auth
        if (!builtIn(auth) && auth.clientSecret == null) return auth
        if (!force && !TrackerPolicy.traktDue(auth.expiresAt)) return auth
        refreshing.lock()
        try {
            lastRefresh?.takeIf { it.first == refreshToken }?.let { return it.second }
            val renewed = renewal?.invoke(auth) { exchange(auth, refreshToken) } ?: exchange(auth, refreshToken)
            return renewed.also { lastRefresh = refreshToken to it }
        } finally {
            refreshing.unlock()
        }
    }

    private suspend fun exchange(auth: TrackerAuth, refreshToken: String): TrackerAuth {
        val body = buildJsonObject {
            put("refresh_token", refreshToken)
            put("grant_type", "refresh_token")
            if (!builtIn(auth)) {
                put("client_id", auth.clientId)
                put("client_secret", auth.clientSecret)
                put("redirect_uri", "urn:ietf:wg:oauth:2.0:oob")
            }
        }.toString().toRequestBody(jsonType)
        val url = if (builtIn(auth)) "$PROXY/token" else "$API/oauth/token"
        val json = Net.json.parseToJsonElement(Net.call(Request.Builder().url(url).post(body).build())).jsonObject
        return tokens(auth, json)
    }

    /**
     * trakt/scrobble.ts send: a "stop" is tried twice, 800 ms apart, and a 409 on it means Trakt
     * already recorded the watch. A 401 is thrown so `withTrakt` can renew the sign-in and retry.
     */
    suspend fun scrobble(auth: TrackerAuth, action: String, what: Scrobble, progress: Double): ScrobbleOutcome {
        val body = TrackerPolicy.traktScrobbleBody(place(auth, what), progress)?.toString() ?: return ScrobbleOutcome.Failed
        for (attempt in 0..1) {
            try {
                val text = traktCall(request(auth, "/scrobble/$action").post(body.toRequestBody(jsonType)).build())
                // A "stop" Trakt saved as a pause (under 80%) wrote no history: let the history fallback run.
                if (action == "stop" && !TrackerPolicy.traktStopRecorded(runCatching { Net.json.parseToJsonElement(text) as? JsonObject }.getOrNull())) {
                    return ScrobbleOutcome.Failed
                }
                return ScrobbleOutcome.Recorded
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (e: Exception) {
                if (e is Net.HttpError && e.code == 401) throw e
                if (action == "stop" && e is Net.HttpError && e.code == 409) return ScrobbleOutcome.AlreadyRecorded
                if (attempt == 0 && action == "stop") { delay(800); continue }
                return ScrobbleOutcome.Failed
            }
        }
        return ScrobbleOutcome.Failed
    }

    /**
     * Adds one finished movie or episode to the watch history (trakt/history.ts pushWatched):
     * true when Trakt matched it (added, or already there). Errors are thrown.
     */
    suspend fun pushWatched(auth: TrackerAuth, what: Scrobble): Boolean {
        val body = TrackerPolicy.traktHistoryBody(place(auth, what))?.toString() ?: return false
        val text = traktCall(request(auth, "/sync/history").post(body.toRequestBody(jsonType)).build())
        // Only a real answer may say "not matched", which ends the retries.
        return TrackerPolicy.traktHistoryWritten(Net.json.parseToJsonElement(text).jsonObject)
    }

    private val placing = kotlinx.coroutines.sync.Mutex()
    private val placed = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Int>>()

    /** Which anime entry a Trakt episode was played as here ("tt1:1:49" to "kitsu:5"), kept across restarts. */
    @Volatile var playedAs: android.content.SharedPreferences? = null

    /**
     * An anime episode as Trakt numbers it (trakt/resolve.ts): the IMDb season and number when Trakt
     * has them, else the same episode found in Trakt's own list. Trakt keeps shows like Frieren in
     * one long season that IMDb splits, and answers 404 to IMDb's numbers.
     */
    private suspend fun place(auth: TrackerAuth, what: Scrobble): Scrobble {
        val imdb = what.imdb ?: return what
        if (TrackerPolicy.animeIds(what) == null) return what
        val (season, number) = TrackerPolicy.traktEpisode(what) ?: return what
        val key = "$imdb:$season:$number"
        val spot = placed[key] ?: placing.withLock {
            placed[key] ?: run {
                val found = try {
                    traktCall(request(auth, "/shows/$imdb/seasons/$season/episodes/$number").build())
                    season to number
                } catch (c: kotlinx.coroutines.CancellationException) {
                    throw c
                } catch (e: Exception) {
                    if (e is Net.HttpError && e.code == 401) throw e
                    // Only Trakt saying it has no such episode starts the search; a lost connection tries again later.
                    if (e !is Net.HttpError || e.code != 404) return what
                    try {
                        TrackerPolicy.traktPlace(what, parseSeasons(Net.json.parseToJsonElement(traktCall(request(auth, "/shows/$imdb/seasons?extended=full,episodes").build()))))
                    } catch (c: kotlinx.coroutines.CancellationException) {
                        throw c
                    } catch (e: Exception) {
                        if (e is Net.HttpError && e.code == 401) throw e
                        if (e !is Net.HttpError || e.code != 404) return what
                        null
                    } ?: (season to number)
                }
                found.also { placed[key] = it }
            }
        }
        what.kitsu?.let { playedAs?.edit()?.putString("$imdb:${spot.first}:${spot.second}", "kitsu:$it")?.apply() }
        return what.copy(imdbSeason = spot.first, imdbEpisode = spot.second)
    }

    internal fun parseSeasons(json: kotlinx.serialization.json.JsonElement): List<TrackerPolicy.TraktEpisode> =
        (json as? JsonArray).orEmpty().flatMap { s -> (s.objectOrNull?.get("episodes") as? JsonArray).orEmpty() }.mapNotNull { e ->
            val o = e.objectOrNull ?: return@mapNotNull null
            TrackerPolicy.TraktEpisode(
                season = o["season"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null,
                number = o["number"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null,
                title = o.string("title"),
                aired = o.string("first_aired"),
            )
        }

    /** Paused titles on Trakt, for Continue watching ("Paused on Trakt" in Harbor). */
    suspend fun playback(auth: TrackerAuth): List<CwItem> {
        val list = Net.json.parseToJsonElement(traktCall(request(auth, "/sync/playback?limit=30").build())) as? JsonArray ?: return emptyList()
        return parsePlayback(list)
    }

    internal fun parsePlayback(list: JsonArray): List<CwItem> = list.mapNotNull { element ->
            val item = element.jsonObject
            val progress = (item["progress"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null) / 100.0
            val paused = item.string("paused_at")?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0
            when (item.string("type")) {
                "movie" -> {
                    val movie = item["movie"].objectOrNull ?: return@mapNotNull null
                    val ids = playbackIds(movie["ids"].objectOrNull, "movie")
                    val id = ids.firstOrNull() ?: return@mapNotNull null
                    CwItem(playbackMeta(id, "movie", movie.string("title").orEmpty()), id, 0, 0, null, null, paused, progress.toFloat(), "Trakt", altIds = ids - id)
                }
                "episode" -> {
                    val show = item["show"].objectOrNull ?: return@mapNotNull null
                    val episode = item["episode"].objectOrNull ?: return@mapNotNull null
                    val ids = playbackIds(show["ids"].objectOrNull, "tv")
                    val id = ids.firstOrNull() ?: return@mapNotNull null
                    val season = episode["season"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                    val number = episode["number"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                    CwItem(playbackMeta(id, "series", show.string("title").orEmpty()), "$id:$season:$number", 0, 0, season, number, paused, progress.toFloat(), "Trakt", altIds = ids - id)
                }
                else -> null
            }
    }

    private fun playbackIds(ids: JsonObject?, kind: String): Set<String> = setOfNotNull(
        ids?.string("imdb")?.trim()?.lowercase(java.util.Locale.ROOT)?.takeIf { Regex("^tt\\d+$").matches(it) },
        ids?.get("tmdb")?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }?.let { "tmdb:$kind:$it" },
    )

    private fun playbackMeta(id: String, type: String, name: String) =
        if (id.startsWith("tt")) metahubMeta(id, type, name) else Meta(id, type, name)

    private fun normalizeAvatarUrl(raw: String?): String? {
        val url = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            url.startsWith("//") -> "https:$url"
            url.startsWith("http://") -> "https://${url.removePrefix("http://")}"
            url.startsWith("https://") || url.startsWith("data:image/") -> url
            Regex("""^[a-z0-9.-]+\.[a-z]{2,}/""", RegexOption.IGNORE_CASE).containsMatchIn(url) -> "https://$url"
            else -> null
        }
    }

    /** The profile picture on Trakt, for "Use my Trakt avatar" (PC: trakt/profile.ts). */
    suspend fun avatar(auth: TrackerAuth): String? = runCatching {
        val me = runCatching {
            Net.json.parseToJsonElement(traktCall(request(auth, "/users/me?extended=full").build())).jsonObject
                .get("images").objectOrNull?.get("avatar").objectOrNull?.string("full")
        }.getOrNull()
        val settings = if (me == null) {
            Net.json.parseToJsonElement(traktCall(request(auth, "/users/settings?extended=full").build())).jsonObject["user"].objectOrNull
                ?.get("images").objectOrNull?.get("avatar").objectOrNull?.string("full")
        } else null
        normalizeAvatarUrl(me ?: settings)
    }.getOrNull()

    /** The Trakt watchlist, as titles (watchlist-sync.tsx's import). */
    suspend fun watchlist(auth: TrackerAuth): List<Meta> {
        return homeRail(auth, "/sync/watchlist?sort=added,desc", kind = "", wrapped = true)
    }

    /** Adds titles to the Trakt watchlist (watchlist-sync.tsx's export); returns how many Trakt took. */
    suspend fun addToWatchlist(auth: TrackerAuth, metas: List<Meta>): Int {
        val withImdb = metas.filter { it.id.startsWith("tt") }
        if (withImdb.isEmpty()) return 0
        val body = buildJsonObject {
            put("movies", JsonArray(withImdb.filter { it.type == "movie" }.map { buildJsonObject { putJsonObject("ids") { put("imdb", it.id) } } }))
            put("shows", JsonArray(withImdb.filter { it.type != "movie" }.map { buildJsonObject { putJsonObject("ids") { put("imdb", it.id) } } }))
        }.toString().toRequestBody(jsonType)
        val added = Net.json.parseToJsonElement(traktCall(request(auth, "/sync/watchlist").post(body).build())).jsonObject["added"].objectOrNull
        return (added?.get("movies")?.jsonPrimitive?.intOrNull ?: 0) + (added?.get("shows")?.jsonPrimitive?.intOrNull ?: 0)
    }

    internal fun metahubMeta(imdb: String, type: String, name: String) = Meta(
        id = imdb,
        type = type,
        name = name,
        poster = "https://images.metahub.space/poster/medium/$imdb/img",
        background = "https://images.metahub.space/background/medium/$imdb/img",
    )
}

// ---------------- Simkl ----------------

object Simkl {
    private const val API = "https://api.simkl.com"
    /** Harbor's own Simkl app (lib/simkl/config.ts). */
    const val HARBOR_CLIENT = "9609ef0a6051b6fdcf3290fd962fd65e0f8e969c942555410cffd37afca91997"

    suspend fun pin(clientId: String): DeviceCode {
        val json = Net.json.parseToJsonElement(Net.get("$API/oauth/pin?client_id=$clientId&redirect=urn:ietf:wg:oauth:2.0:oob")).jsonObject
        return DeviceCode(
            json.string("user_code") ?: error(json.string("message") ?: "Simkl didn't give a code"),
            json.string("verification_url") ?: "https://simkl.com/pin",
            json.string("device_code").orEmpty(),
            json["interval"]?.jsonPrimitive?.intOrNull ?: 5,
            json["expires_in"]?.jsonPrimitive?.intOrNull ?: 900,
        )
    }

    suspend fun awaitToken(clientId: String, code: DeviceCode): TrackerAuth {
        val deadline = System.currentTimeMillis() + code.expiresInS * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(code.intervalS * 1000L)
            val json = runCatching { Net.json.parseToJsonElement(Net.get("$API/oauth/pin/${code.userCode}?client_id=$clientId")).jsonObject }.getOrNull()
                ?: continue
            val token = json.string("access_token")
            if (json.string("result") == "OK" && token != null) {
                val auth = TrackerAuth(clientId, accessToken = token, expiresAt = Long.MAX_VALUE)
                return auth.copy(user = runCatching { user(auth) }.getOrNull())
            }
        }
        error("The code expired. Try again.")
    }

    /** The app's version, for the `app-version` parameter and User-Agent Simkl asks every app to send. */
    @Volatile var appVersion: String = "1"

    /** simkl/config.ts SIMKL_USER_AGENT. */
    val userAgent: String get() = "Harbor/$appVersion (+https://harborcommunity.site)"

    /** Every API call names the app: `client_id`, `app-name` and `app-version` (simkl/client.ts). */
    internal fun url(clientId: String, path: String): String =
        API + path + (if ('?' in path) "&" else "?") + "client_id=$clientId&app-name=harbor&app-version=${java.net.URLEncoder.encode(appVersion, "UTF-8")}"

    internal fun request(auth: TrackerAuth, path: String) = Request.Builder().url(url(auth.clientId, path))
        .header("simkl-api-key", auth.clientId)
        .header("User-Agent", userAgent)
        .header("Authorization", "Bearer ${auth.accessToken}")
        .header("Content-Type", "application/json")

    // simkl/client.ts: one request at a time, GETs 110 ms and writes 1.05 s apart, so Harbor stays
    // inside Simkl's limits; a quota error or a long outage pauses calls rather than hammering on.
    private val queue = kotlinx.coroutines.sync.Mutex()
    private var lastGetAt = 0L
    private var lastPostAt = 0L
    private var appCooldown: Pair<Long, Net.HttpError>? = null
    private val userCooldowns = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Net.HttpError>>()
    private val retryStatuses = setOf(429, 500, 502, 503)

    /** Sends a Simkl request with Simkl's spacing, retries and cooldowns; non-2xx answers throw [Net.HttpError]. */
    suspend fun send(request: Request): String {
        val token = request.header("Authorization").orEmpty()
        queue.lock()
        try {
            var attempt = 0
            while (true) {
                val now = System.currentTimeMillis()
                appCooldown?.let { (until, e) -> if (until > now) throw e else appCooldown = null }
                userCooldowns[token]?.let { (until, e) -> if (until > now) throw e else userCooldowns.remove(token) }
                val get = request.method == "GET"
                val wait = (if (get) 110L else 1050L) - (now - if (get) lastGetAt else lastPostAt)
                if (wait > 0) delay(wait)
                if (get) lastGetAt = System.currentTimeMillis() else lastPostAt = System.currentTimeMillis()
                try {
                    return Net.call(request, ownUserAgent = true)
                } catch (e: Net.HttpError) {
                    // 412 client_id_failed: over the app's limit. Simkl says stop, not keep draining.
                    if (e.code == 412) { appCooldown = System.currentTimeMillis() + 60_000 to e; throw e }
                    if (e.code !in retryStatuses) throw e
                    val policy = TrackerPolicy.simklRetry(e.code, e.body, e.retryAfter, attempt)
                    if (policy.cooldown != null) {
                        val blocked = System.currentTimeMillis() + policy.delayMs to e
                        if (policy.cooldown == "app") appCooldown = blocked else userCooldowns[token] = blocked
                        throw e
                    }
                    if (attempt >= 5) throw e
                    delay(policy.delayMs)
                    attempt++
                }
            }
        } finally {
            queue.unlock()
        }
    }

    /**
     * Whether Simkl itself refuses this token (client.ts tokenIsRejected): Simkl answers 401 for
     * more than a dead token, so only a refused read of the account settings signs you out.
     * A network failure proves nothing.
     */
    suspend fun tokenRejected(auth: TrackerAuth): Boolean = try {
        send(request(auth, "/users/settings").post("{}".toRequestBody(jsonType)).build())
        false
    } catch (e: Net.HttpError) {
        // A 403 is Simkl (or its firewall) turning the request away, not the sign-in.
        e.code == 401
    } catch (c: kotlinx.coroutines.CancellationException) {
        throw c
    } catch (_: Exception) {
        false
    }

    private suspend fun user(auth: TrackerAuth): String? =
        Net.json.parseToJsonElement(send(request(auth, "/users/settings").post("{}".toRequestBody(jsonType)).build()))
            .jsonObject["user"].objectOrNull?.string("name")

    /** Harbor's own Simkl app, for reads that need no sign-in (community scores, trending). */
    const val PUBLIC_CLIENT = "9609ef0a6051b6fdcf3290fd962fd65e0f8e969c942555410cffd37afca91997"

    suspend fun avatar(auth: TrackerAuth): String? = runCatching {
        val raw = Net.json.parseToJsonElement(send(request(auth, "/users/settings").post("{}".toRequestBody(jsonType)).build()))
            .jsonObject["user"].objectOrNull?.string("avatar")?.trim()?.takeIf { it.isNotEmpty() }
        when {
            raw == null -> null
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("http://") -> "https://${raw.removePrefix("http://")}"
            else -> raw
        }
    }.getOrNull()

    private data class PublicTitle(val ids: SimklListIds, val relations: Set<Long>, val poster: String?)
    private val titleDetails = SharedRequests<Pair<SimklListKind, Long>, PublicTitle>(256, 30 * 60_000L, cancelWhenUnused = true)
    private val listIdentities = android.util.LruCache<Long, SimklListEntry>(512)

    /** A single read keeps anime movies, status and dates available for grouping before creating cards. */
    internal suspend fun listEntries(auth: TrackerAuth, status: SimklListStatus? = null): List<SimklListEntry> {
        val body = send(request(auth, "/sync/all-items/all/${status?.apiName ?: "all"}?extended=full").build())
        return withContext(Net.parseDispatcher) {
            SimklFranchises.readList(Net.json.parseToJsonElement(body).jsonObject, status).also { entries ->
                entries.forEach { entry -> entry.ids.simkl?.let { listIdentities.put(it, entry) } }
            }
        }
    }

    private suspend fun publicTitle(kind: SimklListKind, id: Long): PublicTitle? =
        withTimeoutOrNull(8_000) {
            titleDetails.get(kind to id) {
                val request = Request.Builder().url(url(PUBLIC_CLIENT, "/${kind.detailPath}/$id"))
                    .header("simkl-api-key", PUBLIC_CLIENT).header("User-Agent", userAgent).build()
                val detail = Net.parseObject(send(request))
                PublicTitle(SimklListIds.read(detail["ids"].objectOrNull), SimklFranchises.directRelations(detail), simklPoster(detail.string("poster")))
            }
        }

    internal suspend fun enhanceFranchises(groups: List<SimklAnimeFranchise>): List<SimklAnimeFranchise> {
        if (groups.size < 2) return groups
        val relations = mutableMapOf<Long, Set<Long>>()
        for (batch in groups.take(50).chunked(10)) {
            val found = coroutineScope {
                batch.map { group ->
                    async {
                        val entry = group.entries.firstOrNull { it.ids.simkl != null } ?: return@async null
                        val id = checkNotNull(entry.ids.simkl)
                        publicTitle(entry.kind, id)?.relations?.takeIf { it.isNotEmpty() }?.let { id to it }
                    }
                }.awaitAll()
            }
            for ((id, links) in found.filterNotNull()) relations[id] = links
        }
        return withContext(Net.parseDispatcher) { SimklFranchises.merge(groups, relations) }
    }

    internal suspend fun franchiseRail(groups: List<SimklAnimeFranchise>, limit: Int): List<Meta> = coroutineScope {
        groups.take(limit).map { group ->
            async {
                val meta = group.card(home = true)?.meta ?: return@async null
                if (group.entries.any { it.poster != null }) return@async meta
                val representative = group.entries.firstOrNull { it.id == meta.id }
                val first = group.entries.first()
                val poster = representative?.ids?.simkl?.let { publicTitle(representative.kind, it)?.poster }
                    ?: first.ids.simkl?.takeIf { first != representative }?.let { publicTitle(first.kind, it)?.poster }
                meta.copy(poster = poster ?: meta.poster)
            }
        }.awaitAll().filterNotNull()
    }

    /** Open the exact representative under an ID the metadata and stream addons can use. */
    internal suspend fun resolveCard(meta: Meta): Meta {
        val id = meta.id.takeIf { it.startsWith("simkl:") }?.substringAfter(':')?.toLongOrNull() ?: return meta
        val known = listIdentities.get(id)
        val movie = meta.type == "movie"
        val alias = withContext(Dispatchers.IO) { AnimeIdentity.idOn(meta.id, "kitsu") }
        if (alias != null) return meta.copy(id = "kitsu:$alias")
        val knownTarget = known?.let { it.ids.playableId(movie, it.isAnime) }
        val detail = if (knownTarget != null) null else {
            if (known != null) publicTitle(known.kind, id)
            else if (movie) publicTitle(SimklListKind.Movies, id) ?: publicTitle(SimklListKind.Anime, id)
            else publicTitle(SimklListKind.Anime, id) ?: publicTitle(SimklListKind.Shows, id)
        }
        val ids = detail?.ids ?: known?.ids ?: return meta
        val anime = known?.isAnime ?: ids.isAnime
        val kitsu = if (anime && ids.kitsu == null && ids.mal != null) AnimeInfo.ids("mal:${ids.mal}")?.kitsu else null
        val target = kitsu?.let { "kitsu:$it" } ?: ids.playableId(movie, anime) ?: return meta
        return meta.copy(id = target, poster = meta.poster ?: detail?.poster)
    }

    /** Simkl's Trending Today (home-rails/cdn.ts), shows, movies and anime taken in turn. */
    suspend fun trending(): List<Meta> {
        val json = Net.json.parseToJsonElement(Net.get("https://data.simkl.in/discover/trending/today_100.json?client_id=$PUBLIC_CLIENT&app-name=harbor&app-version=1")).jsonObject
        fun of(key: String, type: String) = (json[key] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e.jsonObject
            val imdb = o["ids"].objectOrNull?.string("imdb")?.takeIf { it.startsWith("tt") } ?: return@mapNotNull null
            Meta(id = imdb, type = type, name = o.string("title").orEmpty(), poster = "https://images.metahub.space/poster/medium/$imdb/img")
        }
        val lists = listOf(of("tv", "series"), of("movies", "movie"), of("anime", "series"))
        return (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }.distinctBy { it.id }
    }

    /** Simkl's community score for an IMDb title (the details-page badge). */
    suspend fun communityRating(imdb: String): Pair<Double, Int>? = runCatching {
        val json = Net.json.parseToJsonElement(Net.get("$API/ratings?imdb=$imdb&fields=simkl&client_id=$PUBLIC_CLIENT")).jsonObject
        val simkl = json["simkl"].objectOrNull ?: return@runCatching null
        val rating = simkl["rating"]?.jsonPrimitive?.doubleOrNull ?: return@runCatching null
        rating to (simkl["votes"]?.jsonPrimitive?.intOrNull ?: 0)
    }.getOrNull()

    /**
     * simkl/scrobble.ts post: true when Simkl took it. A 409 on "stop" means the watch is already
     * recorded. A 401 is thrown, for `withSimkl` to check the sign-in; other failures are false.
     */
    suspend fun scrobble(auth: TrackerAuth, action: String, what: Scrobble, progress: Double): Boolean {
        val body = TrackerPolicy.simklScrobbleBody(what, progress)?.toString() ?: return false
        return try {
            send(request(auth, "/scrobble/$action").post(body.toRequestBody(jsonType)).build())
            true
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (e: Exception) {
            if (e is Net.HttpError && e.code == 401) throw e
            action == "stop" && e is Net.HttpError && e.code == 409
        }
    }

    /**
     * Writes a finished title or episode to the watch history (record-watched.ts), the fallback
     * for a lost "stop": true when Simkl matched it (Simkl ignores items already there).
     */
    suspend fun recordWatched(auth: TrackerAuth, what: Scrobble): Boolean {
        val (body, bucket) = TrackerPolicy.simklHistoryBody(what) ?: return false
        val text = send(request(auth, "/sync/history").post(body.toString().toRequestBody(jsonType)).build())
        return TrackerPolicy.simklHistoryLanded(Net.json.parseToJsonElement(text).jsonObject, bucket)
    }

    /** Marks (or unmarks) episodes of one season watched, as "Mark season as watched" does (simkl/history.ts). */
    suspend fun markEpisodes(auth: TrackerAuth, ids: JsonObject, season: Int, episodes: List<Int>, watched: Boolean) {
        if (episodes.isEmpty()) return
        val body = TrackerPolicy.simklEpisodesBody(ids, season, episodes, if (watched) java.time.Instant.now().toString() else null)
        send(request(auth, if (watched) "/sync/history" else "/sync/history/remove").post(body.toString().toRequestBody(jsonType)).build())
    }
}

// ---------------- AniList ----------------

object AniList {
    private const val API = "https://graphql.anilist.co"

    /** Harbor's own AniList app (lib/anilist/config.ts): AniList shows a code, which Harbor's server trades for the sign-in. */
    const val HARBOR_CLIENT = "54032"
    private const val PIN_PAGE = "https://anilist.co/api/v2/oauth/pin"

    /**
     * Harbor's app asks for a code (auth.ts buildAuthorizeUrl). A self-made app uses the implicit
     * sign-in: with its redirect set to the PIN page, AniList shows the token itself.
     */
    fun authorizeUrl(clientId: String) = "https://anilist.co/api/v2/oauth/authorize?client_id=$clientId" +
        if (clientId == HARBOR_CLIENT) "&redirect_uri=${android.net.Uri.encode(PIN_PAGE)}&response_type=code" else "&response_type=token"

    /** The code from the text AniList shows, or from a pasted page address (auth.ts extractAnilistCode). */
    internal fun extractCode(input: String): String =
        Regex("[?&#]code=([^&\\s#]+)").find(input)?.groupValues?.get(1)
            ?.let { runCatching { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrDefault(it) }
            ?: input.trim { it.isWhitespace() || it == '"' || it == '\'' }

    /** Signs in with Harbor's own app, from the code AniList showed (auth.ts completeAuthorization). */
    suspend fun signInWithCode(pasted: String): TrackerAuth {
        val code = extractCode(pasted).ifEmpty { error("Paste the code from AniList to continue") }
        val body = buildJsonObject { put("code", code) }.toString().toRequestBody(jsonType)
        val request = Request.Builder().url("${AdSkip.BUGS_BASE}/v1/anilist/token").header("Accept", "application/json").post(body).build()
        val text = try { Net.call(request) } catch (e: Net.HttpError) {
            error(if (e.code in 400..499) "AniList rejected that code. Authorize again and paste the newest one." else "AniList sign-in isn't answering right now. Try again in a moment.")
        }
        val token = Net.json.parseToJsonElement(text).jsonObject.string("access_token") ?: error("AniList did not return a token. Try authorizing again.")
        return signIn(HARBOR_CLIENT, token)
    }

    /** The profile picture on AniList, for "Use my AniList avatar". */
    suspend fun avatar(auth: TrackerAuth): String? = runCatching {
        query(auth, "query { Viewer { avatar { large } } }")["Viewer"].objectOrNull?.get("avatar").objectOrNull?.string("large")
    }.getOrNull()

    /** A forum thread about an anime (anilist/threads.ts), for the detail page's AniList comments. */
    data class Thread(val title: String, val body: String, val user: String, val avatar: String?, val replies: Int, val url: String, val createdAt: Long)

    suspend fun threads(mediaId: Int): List<Thread> {
        val data = query(
            null,
            "query (\$mediaId: Int) { Page(page: 1, perPage: 20) { threads(mediaCategoryId: \$mediaId, sort: [ID_DESC]) { title body(asHtml: false) replyCount createdAt siteUrl user { name avatar { medium } } } } }",
            buildJsonObject { put("mediaId", mediaId) },
        )
        return (data["Page"].objectOrNull?.get("threads") as? JsonArray).orEmpty().mapNotNull { e ->
            val t = e.jsonObject
            Thread(
                title = t.string("title") ?: return@mapNotNull null,
                body = t.string("body").orEmpty().replace(Regex("~!|!~|__|\\*\\*|<[^>]+>|img\\d*\\([^)]*\\)|webm\\([^)]*\\)|youtube\\([^)]*\\)"), "").trim(),
                user = t["user"].objectOrNull?.string("name").orEmpty(),
                avatar = t["user"].objectOrNull?.get("avatar").objectOrNull?.string("medium"),
                replies = t["replyCount"]?.jsonPrimitive?.intOrNull ?: 0,
                url = t.string("siteUrl").orEmpty(),
                createdAt = (t["createdAt"]?.jsonPrimitive?.longOrNull ?: 0) * 1000,
            )
        }
    }

    private suspend fun query(auth: TrackerAuth?, query: String, variables: JsonObject = JsonObject(emptyMap())): JsonObject {
        val body = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }.toString().toRequestBody(jsonType)
        val request = Request.Builder().url(API).post(body)
            .apply { auth?.accessToken?.let { header("Authorization", "Bearer $it") } }
            .header("Accept", "application/json")
            .build()
        val json = Net.json.parseToJsonElement(Net.call(request)).jsonObject
        (json["errors"] as? JsonArray)?.firstOrNull().objectOrNull?.string("message")?.let { error(it) }
        return json["data"].objectOrNull ?: error("AniList returned nothing")
    }

    suspend fun signIn(clientId: String, token: String): TrackerAuth {
        val auth = TrackerAuth(clientId, accessToken = token.trim(), expiresAt = System.currentTimeMillis() + 365L * 86_400_000)
        val name = query(auth, "query { Viewer { name } }")["Viewer"].objectOrNull?.string("name")
        return auth.copy(user = name)
    }

    private val kitsuToAniList = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /**
     * Kitsu id to AniList id (anime-mapping.ts kitsuToAnilist): the offline anime database, then the
     * id service MyAnimeList uses, then Kitsu's own mappings. Only a found id is remembered, so a
     * lookup that failed on the network is tried again next time instead of never syncing the show.
     */
    private suspend fun anilistId(kitsuId: String): Int? {
        kitsuToAniList[kitsuId]?.let { return it }
        val id = withContext(Dispatchers.IO) { runCatching { AnimeIdentity.idOn("kitsu:$kitsuId", "anilist")?.toIntOrNull() }.getOrNull() }
            ?: runCatching { AnimeInfo.ids("kitsu:$kitsuId")?.anilist }.getOrNull()
            ?: runCatching {
                Net.json.parseToJsonElement(Net.get("https://kitsu.io/api/edge/anime/$kitsuId/mappings")).jsonObject["data"]
                    .let { it as? JsonArray }.orEmpty()
                    .map { it.jsonObject["attributes"].objectOrNull }
                    .firstOrNull { it?.string("externalSite") == "anilist/anime" }
                    ?.string("externalId")?.toIntOrNull()
            }.getOrNull()
        if (id != null && id > 0) kitsuToAniList[kitsuId] = id
        return id?.takeIf { it > 0 }
    }

    /** One AniList entry with the parts sync needs, and its sequel when [withSequel]. */
    internal data class Entry(val id: Int, val episodes: Int, val status: String?, val listStatus: String?, val progress: Int, val repeat: Int, val sequel: Entry?)

    private const val ENTRY_FIELDS = "id episodes status mediaListEntry { progress status repeat }"

    private suspend fun entry(auth: TrackerAuth, mediaId: Int): Entry? {
        val media = query(
            auth,
            "query(\$id: Int) { Media(id: \$id, type: ANIME) { $ENTRY_FIELDS relations { edges { relationType node { $ENTRY_FIELDS } } } } }",
            buildJsonObject { put("id", mediaId) },
        )["Media"].objectOrNull ?: return null
        val sequel = (media["relations"].objectOrNull?.get("edges") as? JsonArray).orEmpty()
            .map { it.jsonObject }
            .firstOrNull { it.string("relationType") == "SEQUEL" && it["node"].objectOrNull?.get("id")?.jsonPrimitive?.intOrNull != null }
            ?.get("node").objectOrNull
        return readEntry(media, sequel?.let { readEntry(it, null) })
    }

    private fun readEntry(node: JsonObject, sequel: Entry?): Entry? {
        val list = node["mediaListEntry"] as? JsonObject
        return Entry(
            id = node["id"]?.jsonPrimitive?.intOrNull ?: return null,
            episodes = node["episodes"]?.jsonPrimitive?.intOrNull ?: 0,
            status = node.string("status"),
            listStatus = list?.string("status"),
            progress = list?.get("progress")?.jsonPrimitive?.intOrNull ?: 0,
            repeat = list?.get("repeat")?.jsonPrimitive?.intOrNull ?: 0,
            sequel = sequel,
        )
    }

    /**
     * anilist/sync.ts resolveSplitEntry: AniList splits some franchises into one entry per cour
     * (JoJo, Bleach TYBW) where Kitsu keeps one. When the mapped entry is finished and can't hold
     * the episode, walk its sequels, taking off each entry's episodes, to the cour that aired it.
     * Returns that entry and the episode within it, or null.
     */
    internal suspend fun splitEntry(start: Entry, episode: Int, fetch: suspend (Int) -> Entry?): Pair<Entry, Int>? {
        val seen = mutableSetOf(start.id)
        var current = start
        var remaining = episode
        repeat(4) {
            val total = current.episodes
            // Only a finished entry is a safe hop: an airing one may not list all its episodes yet.
            if (current.status != "FINISHED" || total <= 0 || remaining <= total) return null
            remaining -= total
            val sequel = current.sequel ?: return null
            if (!seen.add(sequel.id)) return null
            if (sequel.episodes > 0 && remaining <= sequel.episodes) return sequel to remaining
            current = fetch(sequel.id) ?: return null
        }
        return null
    }

    /**
     * Started watching (anilist/sync.ts markAnimeWatching): an anime not on the list, or only
     * Planning, becomes Current. Anything else the user set is left alone. True when it was set.
     */
    suspend fun markWatching(auth: TrackerAuth, kitsuId: String): Boolean {
        val mediaId = anilistId(kitsuId) ?: return false
        val media = query(auth, "query(\$id: Int) { Media(id: \$id) { episodes mediaListEntry { progress status } } }", buildJsonObject { put("id", mediaId) })["Media"].objectOrNull
        val entry = media?.get("mediaListEntry") as? JsonObject
        if (entry != null && entry.string("status") != "PLANNING") return false
        val total = media?.get("episodes")?.jsonPrimitive?.intOrNull ?: 0
        if (entry != null && total > 0 && (entry["progress"]?.jsonPrimitive?.intOrNull ?: 0) >= total) return false
        query(auth, "mutation(\$id: Int, \$status: MediaListStatus) { SaveMediaListEntry(mediaId: \$id, status: \$status) { id } }", buildJsonObject { put("id", mediaId); put("status", "CURRENT") })
        return true
    }

    /**
     * Marks episode `episode` watched (sync.ts syncAnimeProgress), never moving progress backwards.
     * A title already Completed or Re-watching is rewatched instead when [countRewatches] is on:
     * the entry goes to REPEATING, and the finale completes it with `repeat` bumped.
     * Returns what AniList took, or null when nothing was written.
     */
    suspend fun markWatched(auth: TrackerAuth, kitsuId: String, episode: Int, countRewatches: Boolean, guard: RewatchGuard, onSyncing: (Boolean) -> Unit = {}): TrackerSync? {
        val mediaId = anilistId(kitsuId) ?: return null
        val key = "kitsu:$kitsuId"
        val media = entry(auth, mediaId) ?: return null
        val entryStatus = media.listStatus
        val current = media.progress
        val total = media.episodes
        if (total > 0 && episode > total) {
            // A split franchise: the episode aired in a later cour, which gets the progress instead.
            val (cour, inCour) = splitEntry(media, episode) { entry(auth, it) } ?: return null
            if (cour.listStatus == "COMPLETED" || cour.listStatus == "REPEATING") return null
            if (inCour <= cour.progress) return null
            onSyncing(false)
            val status = if (cour.episodes > 0 && inCour >= cour.episodes) "COMPLETED" else "CURRENT"
            val saved = query(
                auth,
                "mutation(\$id: Int, \$progress: Int, \$status: MediaListStatus) { SaveMediaListEntry(mediaId: \$id, progress: \$progress, status: \$status) { progress } }",
                buildJsonObject { put("id", cour.id); put("progress", inCour); put("status", status) },
            )
            if (saved["SaveMediaListEntry"].objectOrNull?.get("progress")?.jsonPrimitive?.intOrNull != inCour) throw SyncUpdateNotConfirmed()
            return TrackerSync.Synced
        }

        suspend fun save(progress: Int, status: String, repeat: Int? = null): Boolean {
            // anilist/sync.ts starts the pending indicator only for a real mutation.
            onSyncing(entryStatus == "COMPLETED" || entryStatus == "REPEATING")
            val saved = query(
                auth,
                "mutation(\$id: Int, \$progress: Int, \$status: MediaListStatus, \$repeat: Int) { SaveMediaListEntry(mediaId: \$id, progress: \$progress, status: \$status, repeat: \$repeat) { progress } }",
                buildJsonObject {
                    put("id", mediaId)
                    put("progress", progress)
                    put("status", status)
                    repeat?.let { put("repeat", it) }
                },
            )
            if (saved["SaveMediaListEntry"].objectOrNull?.get("progress")?.jsonPrimitive?.intOrNull != progress) throw SyncUpdateNotConfirmed()
            return true
        }

        if (entryStatus == "COMPLETED" || entryStatus == "REPEATING") {
            // Rewatch recording is off: leave the finished entry exactly as the user set it.
            if (!countRewatches) return null
            // Replaying the finale of a pass that was just counted is not a new rewatch.
            val doneAt = guard.done(key)
            if (doneAt != null && entryStatus == "COMPLETED" && episode >= doneAt) return null
            // The finale of a rewatch finishes the pass: Completed, with the counter (a plain field) bumped.
            if (entryStatus == "REPEATING" && total > 0 && episode >= total) {
                val repeat = media.repeat + 1
                if (!save(total, "COMPLETED", repeat)) return null
                guard.remember(key, episode)
                return TrackerSync.Rewatched
            }
            // Starting a rewatch ignores the completed progress; continuing one is forward only.
            if (entryStatus == "REPEATING" && episode <= current) return null
            guard.forget(key)
            return if (save(episode, "REPEATING")) TrackerSync.Rewatched else null
        }

        if (episode <= current) return null
        val status = if (total > 0 && episode >= total) "COMPLETED" else "CURRENT"
        if (!save(episode, status)) return null
        // A first watch that completes the title must not read as a finished rewatch next time.
        if (status == "COMPLETED") guard.remember(key, episode)
        return TrackerSync.Synced
    }
}

/** What a tracker took from a watched episode, for the player's sync indicator. */
enum class TrackerSync { Synced, Rewatched }

/**
 * Where a finished pass was counted (sync.ts rewatch-done), per tracker and profile, so replaying
 * the finale cannot flip a completed entry into a phantom rewatch. Multi-episode titles persist
 * across restarts; a movie's single episode stays for this session only, where a replay is
 * indistinguishable from the pass that just ended.
 */
class RewatchGuard(private val prefs: android.content.SharedPreferences, private val scope: String) {
    private val session = mutableMapOf<String, Int>()

    fun done(id: String): Int? = session[id] ?: prefs.getInt("$scope|$id", 0).takeIf { it > 0 }

    fun remember(id: String, episode: Int) {
        session[id] = episode
        if (episode > 1) prefs.edit().putInt("$scope|$id", episode).apply()
    }

    fun forget(id: String) {
        session.remove(id)
        prefs.edit().remove("$scope|$id").apply()
    }
}

private fun JsonArray?.orEmpty(): List<kotlinx.serialization.json.JsonElement> = this ?: emptyList()

/**
 * `{"movies": [{"ids": {"imdb": …}, "rating": n}]}`, the body Trakt's and Simkl's sync endpoints
 * share. `id` is an IMDb id, or Harbor's `tmdb:movie:N` / `tmdb:tv:N` (sent as a TMDB id).
 */
internal fun syncBodyJson(id: String, type: String, rating: Int? = null) = buildJsonObject {
    val tmdb = Regex("^tmdb:(?:(?:movie|tv|series):)?(\\d+)").find(id)?.groupValues?.get(1)?.toIntOrNull()
    put(if (type == "movie") "movies" else "shows", JsonArray(listOf(buildJsonObject {
        putJsonObject("ids") { if (tmdb != null) put("tmdb", tmdb) else put("imdb", id.substringBefore(':')) }
        rating?.let { put("rating", it) }
    })))
}

private fun syncBody(id: String, type: String, rating: Int? = null) = syncBodyJson(id, type, rating).toString().toRequestBody(jsonType)

/** Rates a title out of 10 on Trakt, or removes the rating. */
suspend fun Trakt.rate(auth: TrackerAuth, imdb: String, type: String, rating: Int?) =
    traktCall(traktRequest(auth, if (rating == null) "/sync/ratings/remove" else "/sync/ratings").post(syncBody(imdb, type, rating)).build())

/** Adds a title to Trakt's watch history. */
suspend fun Trakt.markWatched(auth: TrackerAuth, id: String, type: String) =
    traktCall(traktRequest(auth, "/sync/history").post(syncBody(id, type)).build())

suspend fun Simkl.rate(auth: TrackerAuth, imdb: String, type: String, rating: Int?) =
    Simkl.send(simklRequest(auth, if (rating == null) "/sync/ratings/remove" else "/sync/ratings").post(syncBody(imdb, type, rating)).build())

suspend fun Simkl.markWatched(auth: TrackerAuth, id: String, type: String) =
    Simkl.send(simklRequest(auth, "/sync/history").post(syncBody(id, type)).build())

private fun traktRequest(auth: TrackerAuth, path: String) = Request.Builder().url("https://api.trakt.tv$path")
    .header("trakt-api-version", "2")
    .header("trakt-api-key", auth.clientId)
    .header("Content-Type", "application/json")
    .header("Authorization", "Bearer ${auth.accessToken}")

private fun simklRequest(auth: TrackerAuth, path: String) = Simkl.request(auth, path)

/** trakt-tab.tsx: what you've watched on Trakt, most recent first. */
suspend fun Trakt.watched(auth: TrackerAuth): List<Meta> {
    val halves = listOf("movies" to "movie", "shows" to "show").map { (kind, key) -> runCatching {
        (Net.json.parseToJsonElement(traktCall(traktRequest(auth, "/sync/watched/$kind").build())) as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e.jsonObject
            val entry = o[key].objectOrNull ?: return@mapNotNull null
            val imdb = entry["ids"].objectOrNull?.string("imdb") ?: return@mapNotNull null
            (o.string("last_watched_at") ?: "") to metahubMeta(imdb, if (kind == "movies") "movie" else "series", entry.string("title").orEmpty()).copy(releaseInfo = entry["year"]?.jsonPrimitive?.intOrNull?.toString())
        }
    } }
    if (halves.all { it.isFailure }) throw halves.first().exceptionOrNull()!!
    return halves.flatMap { it.getOrDefault(emptyList()) }.sortedByDescending { it.first }.map { it.second }
}

/** Whether a title is on your Trakt watchlist. */
suspend fun Trakt.inWatchlist(auth: TrackerAuth, imdb: String, type: String): Boolean {
    val kind = if (type == "movie") "movies" else "shows"
    val key = if (type == "movie") "movie" else "show"
    val list = Net.json.parseToJsonElement(traktCall(traktRequest(auth, "/sync/watchlist/$kind").build())) as? JsonArray ?: return false
    return list.any { it.jsonObject[key].objectOrNull?.get("ids").objectOrNull?.string("imdb") == imdb }
}

/** Adds a title to (or removes it from) your Trakt watchlist only. */
suspend fun Trakt.setWatchlist(auth: TrackerAuth, imdb: String, type: String, add: Boolean) =
    traktCall(traktRequest(auth, if (add) "/sync/watchlist" else "/sync/watchlist/remove").post(syncBody(imdb, type)).build())

// ---------------- Playback records (Continue watching: "Also clear provider playback progress") ----------------

/** One saved playback position on Trakt or Simkl, with the id that deletes it. */
data class PlaybackRecord(val id: String, val type: String, val ids: Set<String>, val season: Int?, val episode: Int?)

/** The ids a Trakt/Simkl node carries, as Harbor writes them ("tt…", "tmdb:movie:N", "mal:N", "kitsu:N"). */
internal fun playbackRecordIds(ids: JsonObject?, movie: Boolean): Set<String> {
    ids ?: return emptySet()
    fun num(key: String) = ids[key]?.jsonPrimitive?.contentOrNull?.toLongOrNull()?.takeIf { it > 0 }
    return setOfNotNull(
        ids.string("imdb")?.trim()?.lowercase(java.util.Locale.ROOT)?.takeIf { Regex("""^tt\d+$""").matches(it) },
        num("tmdb")?.let { "tmdb:${if (movie) "movie" else "tv"}:$it" },
        num("mal")?.let { "mal:$it" },
        num("kitsu")?.let { "kitsu:$it" },
        num("anilist")?.let { "anilist:$it" },
    )
}

internal fun parsePlaybackRecords(list: JsonArray): List<PlaybackRecord> = list.mapNotNull { element ->
    val item = element as? JsonObject ?: return@mapNotNull null
    val id = item["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
    val movie = item["movie"].objectOrNull
    if (movie != null) return@mapNotNull PlaybackRecord(id, "movie", playbackRecordIds(movie["ids"].objectOrNull, true), null, null)
    val show = (item["show"] ?: item["anime"]).objectOrNull ?: return@mapNotNull null
    val episode = item["episode"].objectOrNull ?: return@mapNotNull null
    val season = (episode["season"] ?: episode["tvdb_season"])?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
    val number = (episode["number"] ?: episode["episode"] ?: episode["tvdb_number"])?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
    PlaybackRecord(id, "series", playbackRecordIds(show["ids"].objectOrNull, false), season, number)
}

/** Trakt's saved positions; `complete` is false when the list may go on past what was read. */
suspend fun Trakt.playbackRecords(auth: TrackerAuth): Pair<List<PlaybackRecord>, Boolean> {
    val all = mutableListOf<PlaybackRecord>()
    for (page in 1..5) {
        val list = Net.json.parseToJsonElement(traktCall(traktRequest(auth, "/sync/playback?limit=100&page=$page").build())) as? JsonArray
            ?: error("Trakt playback response was not a list")
        all += parsePlaybackRecords(list)
        if (list.size < 100) return all to true
    }
    return all to false
}

/** Simkl's saved positions (hide_watched=false: a finished title's position may still be there). */
suspend fun Simkl.playbackRecords(auth: TrackerAuth): Pair<List<PlaybackRecord>, Boolean> {
    val list = Net.json.parseToJsonElement(Simkl.send(simklRequest(auth, "/sync/playback?hide_watched=false&limit=40").build())) as? JsonArray
        ?: error("Simkl playback response was not a list")
    return parsePlaybackRecords(list) to (list.size < 40)
}

/** Deletes one saved position. A record already gone (404) counts as deleted. */
suspend fun Trakt.deletePlayback(auth: TrackerAuth, id: String) {
    try { traktCall(traktRequest(auth, "/sync/playback/${java.net.URLEncoder.encode(id, "UTF-8")}").delete().build()) }
    catch (e: Net.HttpError) { if (e.code != 404) throw e }
}

suspend fun Simkl.deletePlayback(auth: TrackerAuth, id: String) {
    try { Simkl.send(simklRequest(auth, "/sync/playback/${java.net.URLEncoder.encode(id, "UTF-8")}").delete().build()) }
    catch (e: Net.HttpError) { if (e.code != 404) throw e }
}

// ---------------- Watched episodes (Continue watching's advancer, as PC's watchedPredicate) ----------------

/** A show's watched episodes on a tracker ("season:episode"), and whether the tracker has it as completed. */
data class TrackedShow(val episodes: Set<String>, val completed: Boolean = false)

private fun seasonEpisodes(seasons: JsonArray?): Set<String> = seasons.orEmpty().flatMap { s ->
    val o = s as? JsonObject ?: return@flatMap emptyList()
    val number = o["number"]?.jsonPrimitive?.intOrNull ?: return@flatMap emptyList()
    (o["episodes"] as? JsonArray).orEmpty().mapNotNull { e -> (e as? JsonObject)?.get("number")?.jsonPrimitive?.intOrNull?.let { "$number:$it" } }
}.toSet()

/** Every show you've watched on Trakt, by IMDb id, with its watched episodes (/sync/watched/shows). */
suspend fun Trakt.watchedShows(auth: TrackerAuth): Map<String, TrackedShow> =
    (Net.json.parseToJsonElement(traktCall(traktRequest(auth, "/sync/watched/shows").build())) as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        val imdb = o["show"].objectOrNull?.get("ids").objectOrNull?.string("imdb")?.takeIf { it.startsWith("tt") } ?: return@mapNotNull null
        imdb to TrackedShow(seasonEpisodes(o["seasons"] as? JsonArray))
    }.toMap()

/** Simkl's shows you're watching, have completed or put on hold, by IMDb id, with their watched episodes. */
suspend fun Simkl.watchedShows(auth: TrackerAuth): Map<String, TrackedShow> {
    val out = HashMap<String, TrackedShow>()
    for (status in listOf("watching", "completed", "hold")) {
        val json = runCatching { Net.json.parseToJsonElement(send(request(auth, "/sync/all-items/shows/$status?extended=full").build())) as? JsonObject }
            .getOrNull() ?: continue
        (json["shows"] as? JsonArray).orEmpty().forEach { e ->
            val o = e as? JsonObject ?: return@forEach
            val imdb = o["show"].objectOrNull?.get("ids").objectOrNull?.string("imdb")?.takeIf { it.startsWith("tt") } ?: return@forEach
            out[imdb] = TrackedShow(seasonEpisodes(o["seasons"] as? JsonArray), completed = status == "completed")
        }
    }
    return out
}
