package app.harbor.android.data

import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.debounce
import app.harbor.android.data.profilesync.MediaStore
import app.harbor.android.data.profilesync.MediaSyncHost
import app.harbor.android.data.profilesync.ProfileSyncMedia
import app.harbor.android.data.profilesync.QueueState
import app.harbor.android.data.profilesync.LiveTvState
import app.harbor.android.data.profilesync.WatchState
import app.harbor.android.data.profilesync.MangaReading
import app.harbor.android.data.profilesync.MangaMarks
import app.harbor.android.data.profilesync.ReaderChoices
import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private val Context.store by preferencesDataStore(name = "harbor")

/** A resume point on this device, with enough of the title to show it in Continue watching. */
@Serializable
data class Resume(
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val metaId: String? = null,
    val type: String? = null,
    val name: String? = null,
    val poster: String? = null,
    val background: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    /** The title's release info ("2010–2017"), so Library can file it by year. */
    val releaseInfo: String? = null,
)

/** One card in Continue watching, from this device or from the Stremio library. */
data class CwItem(
    val meta: Meta,
    val videoId: String,
    val positionMs: Long,
    val durationMs: Long,
    val season: Int?,
    val episode: Int?,
    val updatedAt: Long,
    /** Progress as a fraction when only that is known (Trakt). */
    val fraction: Float? = null,
    /** Where the card came from when it isn't this device or Stremio: "Trakt". */
    val source: String? = null,
    val altIds: Set<String> = emptySet(),
    val members: List<CwItem> = emptyList(),
    /** The next anime episode after one you finished (PC's resurfaced card). */
    val upNext: Boolean = false,
    /** When that episode airs, from AniList (epoch ms): a countdown until then. */
    val airsAt: Long? = null,
    /** Every aired episode is watched (PC's "Caught up" card, with the Timer and caught-up shows kept). */
    val caughtUp: Boolean = false,
)

/** The anime episode after the one last finished, remembered per profile for Continue watching. */
@kotlinx.serialization.Serializable
data class AnimeNext(
    val metaId: String, val name: String, val poster: String? = null, val background: String? = null,
    val videoId: String, val episode: Int, val finishedAt: Long,
    /** A series' next episode (not anime): its season, and when it airs from the episode list. */
    val season: Int? = null,
    val airsAt: Long? = null,
)

/** The episode a title's Play button continues with, from what this device saved: the newest of a place left and a finished episode's next one. */
internal fun localEpisode(metaId: String, resume: Map<String, Resume>, next: AnimeNext?): Pair<String, Long>? =
    (resume.filterValues { it.metaId == metaId }.map { it.key to it.value.updatedAt } + listOfNotNull(next?.let { it.videoId to it.finishedAt }))
        .maxByOrNull { it.second }

/** When an anime's next episode airs, in ms, if it may show now: AniList's time (seconds), else the episode list's. */
internal fun upNextAirs(scheduled: Long?, listed: Long?, timer: Boolean, now: Long): Long? =
    (scheduled?.let { it * 1000 } ?: listed)?.takeIf { timer || it <= now }

data class Account(val authKey: String, val email: String)

@Serializable
data class Profile(
    val id: String, val name: String, val color: Long, val avatar: String? = null,
    val passwordHash: String? = null,
    val avatarBackground: Long? = null,
    val lockedTabs: Set<String> = emptySet(),
    /** null owns a separate Stremio session; legacy profiles share the original root. */
    val shareStremioWith: String? = MAIN_PROFILE,
    /** PC: lib/profiles.tsx KidConfig; non-null enables kids mode & parental controls. */
    val kid: KidConfig? = null,
)

const val MAIN_PROFILE = "main"

/** Where a Harbor account's own picture is served from. */
private const val ACCOUNT_AVATARS = "https://harborcommunity.site"

/** Harbor's profile colours. */
val PROFILE_COLORS = listOf(0xFFF0A35E, 0xFF5E9CF0, 0xFF6CCB8A, 0xFFE0607E, 0xFFB38BF0, 0xFF4CC3C9, 0xFFE8C547, 0xFF9AA0A6)

/** Player choices that persist between videos, like Harbor's subtitle style bar. */
@Serializable
data class PlayerPrefs(
    /** Language code to turn subtitles on in automatically; empty means off. */
    val subLanguage: String = "",
    val subScale: Float = 1f,
    val subColor: Long = 0xFFFFFFFF,
    /** "outline", "shadow" or "box". */
    val subBackground: String = "shadow",
    /** Distance from the bottom of the picture, as a fraction of its height. */
    val subBottom: Float = 0.08f,
    /** PC's subLiftAboveControls, once chosen here; until then see [liftsSubtitles]. */
    val subRise: Boolean? = null,
    val autoSkipIntro: Boolean = false,
    val speed: Float = 1f,
    /** Ask "Still watching?" after this many episodes in a row; 0 turns it off. */
    val stillWatchingAfter: Int = 0,
    /** Anime4K mode name ("A", "B", …) for mpv; empty is off. */
    val anime4kMode: String = "",
    /** Anime4K's heavier VL networks instead of M. */
    val anime4kHq: Boolean = false,
) {
    /**
     * Subtitles rise above the controls while they show, once you turn that on. Otherwise they keep their
     * place on every device and the controls dim them, so a line never moves as you read it (the user's
     * pick for TV too, unlike Big Picture).
     */
    val liftsSubtitles: Boolean get() = subRise ?: false
}

/**
 * App-wide state: the Stremio account, its addons, its library, resume points and
 * My List. Resume points and My List stay on the device.
 */
class Repository(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundFailures)
    /** For work that must outlive a screen (queuing a season's downloads). */
    val appScope: CoroutineScope get() = scope
    private class PendingProfileWrite(val apply: (androidx.datastore.preferences.core.MutablePreferences) -> Unit)
    private val pendingProfileWrites = java.util.concurrent.ConcurrentHashMap<String, PendingProfileWrite>()
    private val profileSwitchLock = kotlinx.coroutines.sync.Mutex()

    /** Coalesce by the captured profile key, even when the active profile changes before disk IO. */
    private fun queueProfileWrite(name: String, write: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        pendingProfileWrites[name] = PendingProfileWrite(write)
        scope.launch { flushProfileWrite(name) }
    }

    private suspend fun flushProfileWrite(name: String) {
        var applied: PendingProfileWrite? = null
        context.store.edit { prefs ->
            pendingProfileWrites[name]?.let { current -> applied = current; current.apply(prefs) }
        }
        applied?.let { pendingProfileWrites.remove(name, it) }
    }

    private val checkpoints = ResumeCheckpoints(java.io.File(context.filesDir, "resume-checkpoints"))

    private fun queueResumeWrite(key: Preferences.Key<String>, next: Map<String, Resume>) {
        checkpoints.cancel(key.name)
        queueProfileWrite(key.name) {
            checkpoints.keepOnly(key.name, next.keys)
            it[key] = Net.json.encodeToString(resumeSerializer, next)
        }
    }

    private fun readResume(text: String?): Map<String, Resume> =
        text?.let { runCatching { Net.json.decodeFromString(resumeSerializer, it) }.getOrNull() } ?: emptyMap()

    /** Moves every checkpoint into the store, for work that copies the store itself. */
    private suspend fun settleCheckpoints() {
        val names = checkpoints.stores().ifEmpty { return }
        context.store.edit { prefs ->
            for (name in names) {
                val key = stringPreferencesKey(name)
                checkpoints.over(name, prefs[key])?.let { prefs[key] = Net.json.encodeToString(resumeSerializer, readResume(prefs[key]) + it) }
            }
        }
    }


    private val _account = MutableStateFlow<Account?>(null)
    val account: StateFlow<Account?> = _account.asStateFlow()

    private val _addons = MutableStateFlow<List<Addon>>(emptyList())
    /** Every installed addon, on or off: for the Addons page and its order. */
    val allAddons: StateFlow<List<Addon>> = _addons.asStateFlow()

    /** Addons turned off on this device (by transport URL), as Harbor PC's disabled addons: kept installed, but asked for nothing. */
    private val _disabledAddons = MutableStateFlow<Set<String>>(emptySet())
    val disabledAddons: StateFlow<Set<String>> = _disabledAddons.asStateFlow()

    /** The addons that are on: every catalog, stream and subtitle lookup goes through these. */
    val addons: StateFlow<List<Addon>> = combine(_addons, _disabledAddons) { all, off ->
        if (off.isEmpty()) all else all.filter { it.transportUrl !in off }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    fun setAddonEnabled(transportUrl: String, enabled: Boolean) {
        val next = if (enabled) _disabledAddons.value - transportUrl else _disabledAddons.value + transportUrl
        _disabledAddons.value = next
        scope.launch {
            context.store.edit { prefs ->
                if (next.isEmpty()) prefs.remove(KEY_DISABLED_ADDONS) else prefs[KEY_DISABLED_ADDONS] = next.joinToString(" ")
            }
        }
    }

    /** Cinemeta and Kitsu, always available for details and the Anime view, like Harbor's built-ins. */
    private val _builtins = MutableStateFlow<List<Addon>>(emptyList())
    val builtins: StateFlow<List<Addon>> = _builtins.asStateFlow()

    private val _library = MutableStateFlow<List<LibraryItem>>(emptyList())
    val library: StateFlow<List<LibraryItem>> = _library.asStateFlow()

    private val _debrid = MutableStateFlow<DebridAccount?>(null)
    val debrid: StateFlow<DebridAccount?> = _debrid.asStateFlow()

    private val _debridKeys = MutableStateFlow<Map<DebridService, String>>(emptyMap())
    /** Every debrid key saved, one per service, as Harbor's Streaming services page. */
    val debridKeys: StateFlow<Map<DebridService, String>> = _debridKeys.asStateFlow()

    private val _tmdbKey = MutableStateFlow<String?>(null)
    /** The user's own TMDB key; with it, rows and artwork come from TMDB as in Harbor. */
    val tmdbKey: StateFlow<String?> = _tmdbKey.asStateFlow()

    private val _autoPlay = MutableStateFlow(true)
    /** Skip the streams list and play the best source straight away. */
    val autoPlay: StateFlow<Boolean> = _autoPlay.asStateFlow()

    private val _playerPrefs = MutableStateFlow(PlayerPrefs())
    val playerPrefs: StateFlow<PlayerPrefs> = _playerPrefs.asStateFlow()

    private val _myList = MutableStateFlow<List<Meta>>(emptyList())
    val myList: StateFlow<List<Meta>> = _myList.asStateFlow()

    /** Harbor's title-page actions: favourites, your own lists, ratings and "watched" marks. */
    private val _shelves = MutableStateFlow(Shelves())
    val shelves: StateFlow<Shelves> = _shelves.asStateFlow()
    private val _reminders = MutableStateFlow<List<app.harbor.android.data.notifications.Reminder>>(emptyList())
    /** "Remind me" on shows' pages, newest first; each profile has its own. */
    val reminders: StateFlow<List<app.harbor.android.data.notifications.Reminder>> = _reminders.asStateFlow()

    private val _setupStep = MutableStateFlow(SetupProgress.COMPLETE)
    val setupStep: StateFlow<Int> = _setupStep.asStateFlow()
    private val setupLock = kotlinx.coroutines.sync.Mutex()

    /** "Finish later": setup steps aside until Harbor is opened again, at the step it was left on. */
    fun leaveSetupForNow() { _setupStep.value = SetupProgress.COMPLETE }

    /** Persist before leaving a step, so closing the app resumes the setup safely. */
    suspend fun setSetupStep(step: Int) = setupLock.withLock {
        val next = step.coerceIn(0, SetupProgress.COMPLETE)
        context.store.edit { it[KEY_SETUP_STEP] = SetupProgress.save(next) }
        _setupStep.value = next
    }

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _resume = MutableStateFlow<Map<String, Resume>>(emptyMap())
    internal val deviceHistory = _resume.asStateFlow()
    private val _traktWatchlist = MutableStateFlow<List<Meta>>(emptyList())
    internal val traktWatchlist = _traktWatchlist.asStateFlow()
    /** Each title of Simkl's Plan to Watch by its ids: it counts as saved, and has its own Library tab. */
    private val _simklPlanned = MutableStateFlow<List<Set<String>>>(emptyList())
    private val _traktCw = MutableStateFlow<List<CwItem>>(emptyList())

    // Declared early: the Continue watching flow below reads it while the class is still being built.
    private val _settings = MutableStateFlow(AppSettings())
    private val _animeNext = MutableStateFlow<Map<String, AnimeNext>>(emptyMap())
    private val animeNextSerializer = MapSerializer(String.serializer(), AnimeNext.serializer())
    private val _trackers = MutableStateFlow(TrackerSettings())
    /** This profile's tracker sign-ins. */
    val trackers: StateFlow<TrackerSettings> = _trackers.asStateFlow()
    /** Refract's watched-history queue and Plan to Watch sync (personal API key, outbound only). */
    val refract = RefractSync(context.getSharedPreferences("refract-sync", android.content.Context.MODE_PRIVATE), scope) {
        _trackers.value.refract?.takeIf { it.enabled && it.key.isNotBlank() }?.let { profileKey("refract") to it.key }
    }
    private val _dismissed = MutableStateFlow<Set<String>>(emptySet())

    /** The Harbor account, the account provider (Stremio or Nuvio) and PublicMetaDB. */
    val accounts = Accounts(this)
    internal val profilePresence = HarborProfilePresence(this, scope)
    private val resumeSerializer = MapSerializer(String.serializer(), Resume.serializer())
    private val metaListSerializer = ListSerializer(Meta.serializer())
    private val stringSet = SetSerializer(String.serializer())

    /** Newest first; one card per title. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val continueWatching: StateFlow<List<CwItem>> = combine(
        // An episode finished in one sitting changes only what is up next, not the saved places.
        combine(_resume, _animeNext) { resume, _ -> resume }, _library, _dismissed, _traktCw, accounts.externalCw,
    ) { resume, library, dismissed, trakt, external ->
        val local = resume.mapNotNull { (videoId, r) ->
            val metaId = r.metaId ?: return@mapNotNull null
            CwItem(
                Meta(id = metaId, type = r.type ?: "movie", name = r.name.orEmpty(), poster = r.poster, background = r.background, releaseInfo = r.releaseInfo),
                videoId, r.positionMs, r.durationMs, r.season, r.episode, r.updatedAt,
            )
        }
        // As Stremio's own Continue Watching: titles played without adding them to the library
        // are "temp" items, and count too.
        val remote = library.filter { (!it.removed || it.temp) && (it.state?.timeOffset ?: 0) > 0 }.map { item ->
            val state = item.state!!
            val parts = state.videoId?.split(':').orEmpty()
            // An anime video id (kitsu:ID:N) names the played cour and its episode, not a season.
            val animeVideo = parts.size == 3 && parts[0] in setOf("kitsu", "mal", "anilist", "anidb")
            CwItem(
                item.toMeta(),
                state.videoId ?: item.id,
                state.timeOffset,
                state.duration,
                if (animeVideo) 1 else parts.getOrNull(parts.size - 2)?.toIntOrNull()?.takeIf { parts.size >= 3 },
                parts.lastOrNull()?.toIntOrNull()?.takeIf { parts.size >= 3 },
                parseTime(state.lastWatched),
            )
        }
        val since = System.currentTimeMillis() - 45L * 24 * 60 * 60_000
        val upNext = _animeNext.value.values.filter { it.finishedAt > since }.map { n ->
            CwItem(Meta(id = n.metaId, type = "series", name = n.name, poster = n.poster, background = n.background),
                n.videoId, 0, 0, n.season, n.episode, n.finishedAt, upNext = true, airsAt = n.airsAt)
        }
        // An anime episode Trakt paused because it was played here: the same entry as this device's own
        // card, which knows the exact position and the anime it belongs to, so that one stays in front.
        val paused = trakt.map { item ->
            val entry = Trakt.playedAs?.getString(item.videoId, null) ?: return@map item
            val own = (local + remote).filter { ContinueWatching.nativeId(it) == entry }.maxOfOrNull { it.updatedAt }
            item.copy(
                altIds = item.altIds + entry,
                updatedAt = if (own != null && item.updatedAt < own + 10 * 60_000L) minOf(item.updatedAt, own - 1) else item.updatedAt,
            )
        }
        val removed = CwDismissals(dismissed)
        (local + remote + paused + external + upNext).filterNot(removed::hides)
    }.transformLatest { items ->
        val (waiting, ready) = items.partition { it.upNext }
        emit(ContinueWatching.merge(ready))
        // An up-next episode shows only when AniList lists it: with its countdown before it airs.
        val timer = _settings.value.cwEnd == "timer"
        val confirmed = waiting.mapNotNull { item ->
            // A series episode from its own episode list: shown as is (with its air date for a countdown).
            if (item.season != null) return@mapNotNull item
            val aired = runCatching { AniListSchedule.times(item.meta.id) }.getOrDefault(emptyMap())
            // As PC's end mode: Hide (the default) waits until it has aired; Timer counts down to it.
            // AniList keeps no schedule for older shows: then the episode list's own date counts.
            upNextAirs(aired[item.episode ?: -1], item.airsAt, timer, System.currentTimeMillis())?.let { item.copy(airsAt = it) }
        }
        // As PC's advancer: an episode finished elsewhere (Stremio's "1m left" from another device)
        // becomes the next one, Up next, from the show's episode list.
        val trackers = trackerWatched()
        val advancedCards = ready.mapNotNull { item -> advanceFinished(item, trackers) }
            .filterNot(CwDismissals(_dismissed.value)::hides)
        val advanced = advancedCards + resurfaced(advancedCards.map { it.meta.id }.toSet(), _dismissed.value, trackers)
        if (advanced != ready) emit(ContinueWatching.merge(advanced + confirmed))
        val resolved = CwIdentities.resolve(advanced + confirmed, _tmdbKey.value, accounts.pmdb.value)
        // "Repair Continue Watching identities": the offline database's verified aliases for native ids.
        val repaired = if (_settings.value.animeIdentityEnabled && _settings.value.animeIdentityRepairEnabled) resolved.map { item ->
            val native = ContinueWatching.nativeId(item) ?: return@map item
            val aliases = AnimeIdentity.aliases(native).filter { it.substringBefore(':') in setOf("kitsu", "mal", "anilist", "anidb") }
            if (aliases.isEmpty()) item else item.copy(altIds = item.altIds + aliases)
        } else resolved
        emit(ContinueWatching.merge(repaired))
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Episode lists for Continue watching's advancer, per series, with when they were fetched. */
    private val cwEpisodes = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Video>>>()

    private suspend fun cwEpisodeList(metaId: String): List<Video> {
        val now = System.currentTimeMillis()
        cwEpisodes[metaId]?.let { (at, list) ->
            val ttl = if (list.isEmpty()) CwResurface.NEGATIVE_TTL_MS else CwResurface.TTL_MS
            if (now - at < ttl) return list
        }
        val meta = try {
            kotlinx.coroutines.withTimeoutOrNull(8_000L) { AddonClient.meta(metaAddons(), "series", metaId) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        } ?: return cwEpisodes[metaId]?.second.orEmpty() // a failed lookup is tried again next time
        val list: List<Video> = meta.videos.orEmpty().filter { v: Video -> (v.season ?: 0) >= 1 && v.episode != null }
        cwEpisodes[metaId] = now to list
        return list
    }

    /** Your Trakt and Simkl watched shows, kept 10 minutes (PC's traktWatched / simklWatched). */
    private data class TrackerWatched(val trakt: Map<String, TrackedShow>, val simkl: Map<String, TrackedShow>)
    @Volatile private var trackerWatchedCache: Pair<Long, TrackerWatched>? = null

    private suspend fun trackerWatched(): TrackerWatched {
        trackerWatchedCache?.let { (at, value) -> if (System.currentTimeMillis() - at < 10 * 60_000L) return value }
        suspend fun <T> quietly(block: suspend () -> T): T? = try {
            kotlinx.coroutines.withTimeoutOrNull(10_000L) { block() }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
        val trakt = if (_trackers.value.trakt?.accessToken != null) quietly { withTrakt { Trakt.watchedShows(it) } } else emptyMap()
        val simkl = if (_trackers.value.simkl?.accessToken != null) quietly { withSimkl { Simkl.watchedShows(it) } } else emptyMap()
        val value = TrackerWatched(trakt.orEmpty(), simkl.orEmpty())
        trackerWatchedCache = System.currentTimeMillis() to value
        return value
    }

    /**
     * PC's watchedPredicate: an episode is watched when you marked it here, Stremio, Trakt or Simkl has
     * it, the show is marked watched up to the current episode, or Simkl has the show completed.
     */
    private fun cwWatched(
        metaId: String, episodes: List<Video>, season: Int, episode: Int, currentFinished: Boolean, trackers: TrackerWatched,
    ): (Video) -> Boolean {
        val local = _shelves.value.watched
        val item = _library.value.firstOrNull { it.id == metaId }
        val remote = item?.state?.watched
        val stremio = if (remote != null) LibraryProgress.watched(remote, episodes) else emptySet()
        val trakt = trackers.trakt[metaId]?.episodes.orEmpty()
        val simkl = trackers.simkl[metaId]
        val showWatched = currentFinished || (item?.state?.flaggedWatched ?: 0) > 0
        return CwResurface.watchedPredicate(season, episode, currentFinished, showWatched, simkl?.completed == true) { v ->
            val key = "${v.season}:${v.episode}"
            v.id in local || v.id in stremio || key in trakt || key in simkl?.episodes.orEmpty()
        }
    }

    private fun cwMode() = CwResurface.Mode(timer = _settings.value.cwEnd == "timer", hideCaughtUp = _settings.value.cwHideCaughtUp)

    /** The card PC's advancer turns [item] into, or null when it leaves the row. */
    private fun cardFor(item: CwItem, target: CwResurface.Target?, season: Int, episode: Int): CwItem? = when (target) {
        is CwResurface.Target.Episode -> item.copy(
            videoId = target.video.id, positionMs = 0, durationMs = 0, fraction = null,
            season = target.video.season, episode = target.video.episode,
            upNext = true, airsAt = target.airsAt?.takeIf { target.waiting }, caughtUp = false,
        )
        CwResurface.Target.CaughtUp -> item.copy(
            videoId = "${item.meta.id}:$season:$episode", positionMs = 0, durationMs = 0, fraction = null,
            season = season, episode = episode, upNext = true, airsAt = null, caughtUp = true,
        )
        null -> null
    }

    /**
     * Harbor PC's advancer (cw-resurface.ts): a series card whose episode is finished (90%, here or on
     * another device) becomes its next aired, unwatched episode; with none, the card goes.
     * Returns the card unchanged when it isn't a finished series episode.
     */
    private suspend fun advanceFinished(item: CwItem, trackers: TrackerWatched): CwItem? {
        if (!_settings.value.cwAdvanceNext) return item
        if (item.upNext || ContinueWatching.kind(item) != "series") return item
        val season = item.season ?: return item
        val episode = item.episode ?: return item
        if (season < 1 || !item.meta.id.startsWith("tt")) return item
        val done = item.fraction?.toDouble() ?: if (item.durationMs > 0) item.positionMs.toDouble() / item.durationMs else 0.0
        if (done < LibraryProgress.FINISHED) return item
        val now = System.currentTimeMillis()
        if (item.updatedAt > 0 && now - item.updatedAt > CwResurface.RECENT_MS) return null
        val episodes = cwEpisodeList(item.meta.id)
        if (episodes.isEmpty()) return item
        val watched = cwWatched(item.meta.id, episodes, season, episode, currentFinished = true, trackers)
        return cardFor(item, CwResurface.resolve(episodes, season, episode, watched, now, cwMode()), season, episode)
    }

    /** An episode that came out since you last watched its show. */
    internal data class NewEpisode(val show: Meta, val video: Video, val at: Long)

    /** PC lib/new-episodes.ts: the unwatched episodes your library's shows got since you last watched them, newest first. */
    internal suspend fun newEpisodes(): List<NewEpisode> {
        val now = System.currentTimeMillis()
        val shows = _library.value
            .filter { it.type == "series" && it.id.startsWith("tt") && !it.removed && !it.temp && parseTime(it.state?.lastWatched ?: it.mtime) > 0 }
            .sortedByDescending { parseTime(it.state?.lastWatched ?: it.mtime) }.take(CwResurface.BELL_SHOWS)
        if (shows.isEmpty()) return emptyList()
        val trackers = trackerWatched()
        val gate = kotlinx.coroutines.sync.Semaphore(4)
        return kotlinx.coroutines.coroutineScope {
            shows.map { item ->
                async {
                    val episodes = gate.withPermit { cwEpisodeList(item.id) }
                    // Season 0 is no episode's: only what is really marked counts as watched here.
                    val watched = cwWatched(item.id, episodes, 0, 0, currentFinished = false, trackers)
                    CwResurface.since(episodes, parseTime(item.state?.lastWatched ?: item.mtime), now, watched).map { (video, at) -> NewEpisode(item.toMeta(), video, at) }
                }
            }.awaitAll()
        }.flatten().sortedByDescending { it.at }.take(CwResurface.BELL_EPISODES)
    }

    /**
     * PC's resurfaced cards: shows in your library watched in the last 45 days whose current episode is
     * marked watched (so they have no card of their own) come back as their next aired, unwatched episode.
     */
    private suspend fun resurfaced(inRow: Set<String>, dismissed: Set<String>, trackers: TrackerWatched): List<CwItem> {
        if (!_settings.value.cwAdvanceNext) return emptyList()
        val now = System.currentTimeMillis()
        val removed = CwDismissals(dismissed)
        return _library.value.filter { item ->
            val state = item.state ?: return@filter false
            item.type == "series" && item.id.startsWith("tt") && (!item.removed || item.temp) && item.id !in inRow &&
                state.timeOffset <= 0 && now - parseTime(state.lastWatched ?: item.mtime) in 0..CwResurface.RECENT_MS
        }.mapNotNull { item ->
            val state = item.state!!
            val parts = state.videoId?.split(':').orEmpty()
            val season = parts.getOrNull(1)?.toIntOrNull()?.takeIf { parts.size >= 3 } ?: return@mapNotNull null
            val episode = parts.getOrNull(2)?.toIntOrNull() ?: return@mapNotNull null
            val episodes = cwEpisodeList(item.id).ifEmpty { return@mapNotNull null }
            val current = episodes.firstOrNull { it.season == season && it.episode == episode }
            val seen = cwWatched(item.id, episodes, season, episode, currentFinished = false, trackers)
            val finished = state.flaggedWatched > 0 || (current != null && seen(current))
            if (!finished) return@mapNotNull null
            val watched = cwWatched(item.id, episodes, season, episode, currentFinished = true, trackers)
            val base = CwItem(item.toMeta(), "${item.id}:$season:$episode", 0, 0, season, episode, parseTime(state.lastWatched ?: item.mtime))
            cardFor(base, CwResurface.resolve(episodes, season, episode, watched, now, cwMode()), season, episode)
                ?.takeUnless(removed::hides)
        }
    }

    private fun loadProfile(prefs: Preferences) {
        synchronized(mediaLock) { loadedMedia = "" }
        if (!app.harbor.android.perf.Perf.isTv) _account.value = prefs[keyProfileAuth]?.let { Account(it, prefs[keyProfileEmail].orEmpty()) }
        // PC resets tracker notification ownership with the active profile.
        for (service in listOf("AniList", "MyAnimeList", "Trakt", "Simkl")) trackerSyncEvents.tryEmit(TrackerSyncEvent(service, TrackerSyncEvent.Kind.Idle))
        _autoPlay.value = prefs[keyAutoPlay] ?: true // Harbor plays the best source straight away (instantPlay).
        _playerPrefs.value = prefs[keyPlayer]
            ?.let { runCatching { Net.json.decodeFromString(PlayerPrefs.serializer(), it) }.getOrNull() }
            ?.let { it.copy(subLanguage = LanguageCodes.code(it.subLanguage)) }
            ?: PlayerPrefs()
        val resumeKey = keyResume
        val checkpoint = checkpoints.over(resumeKey.name, prefs[resumeKey])
        _resume.value = readResume(prefs[resumeKey]).let { if (checkpoint == null) it else it + checkpoint }
        if (checkpoint != null) queueResumeWrite(resumeKey, _resume.value)
        _myList.value = prefs[keyMyList]?.let { runCatching { Net.json.decodeFromString(metaListSerializer, it) }.getOrNull() } ?: emptyList()
        _shelves.value = prefs[keyShelves]?.let { runCatching { Net.json.decodeFromString(Shelves.serializer(), it) }.getOrNull() } ?: Shelves()
        _reminders.value = prefs[keyReminders]?.let { runCatching { Net.json.decodeFromString(reminderList, it) }.getOrNull() } ?: emptyList()
        _dismissed.value = prefs[keyDismissed]?.let { runCatching { Net.json.decodeFromString(stringSet, it) }.getOrNull() } ?: emptySet()
        _animeNext.value = prefs[stringPreferencesKey(profileKey("animeUpNext"))]?.let { runCatching { Net.json.decodeFromString(animeNextSerializer, it) }.getOrNull() } ?: emptyMap()
        _trackers.value = TrackerCopies.read(prefs[keyTrackers])
        if (TrackerCopies.holdsStremboxd(prefs[keyTrackers])) {
            val key = keyTrackers
            scope.launch { context.store.edit { it[key] = TrackerCopies.write(TrackerCopies.read(it[key])) } }
        }
        _traktCw.value = emptyList()
        _traktWatchlist.value = emptyList()
        _simklPlanned.value = emptyList()
        // Trakt/Simkl watched history belongs to the profile's tracker accounts (PC keys it by owner).
        trackerWatchedCache = null
        val profileSettings = prefs[keySettings]?.let { runCatching { savedSettings(it) }.getOrNull() }
            // Backups restored before names were turned into codes still hold "arabic" and the like.
            ?.let { it.copy(subtitleFallbacks = LanguageCodes.codes(it.subtitleFallbacks), audioLanguages = LanguageCodes.codes(it.audioLanguages), secondarySubLanguage = LanguageCodes.code(it.secondarySubLanguage)) }
            ?: AppSettings()
        // The display language's table is parsed here (off the main thread at launch), before
        // HarborApp's settings collector loads it on the main thread.
        app.harbor.android.i18n.I18n.preload(context, profileSettings.appLanguage)
        AdultContent.choice = profileSettings.adultContent
        _settings.value = profileSettings
        settingsCache[profileId] = profileSettings
        playerPrefsCache[profileId] = _playerPrefs.value
        autoPlayCache[profileId] = _autoPlay.value
        listsCache[profileId] = _shelves.value.lists
        _ebooks.value = prefs[stringPreferencesKey(profileKey("ebooks"))]?.let {
            runCatching { Net.json.decodeFromString(app.harbor.android.data.ebook.EbookState.serializer(), it) }.getOrNull()
        } ?: app.harbor.android.data.ebook.EbookState()
        _lastStreams.value = prefs[keyLastStreams]?.let { runCatching { Net.json.decodeFromString(stringMap, it) }.getOrNull() } ?: emptyMap()
        _titlePosters.value = TitlePosters.decode(titlePostersPrefs.getString(profileKey("titlePosters"), null))
        refract.refresh()
        refract.flush()
        providerClear.flush()
        if (_settings.value.animeIdentityEnabled) AnimeIdentity.refreshIfStale(context)
        scope.launch { refreshTrackers(); runCatching { syncTrackerAvatar() } }
        accounts.load(prefs)
        readPrimaryHarbor(prefs)
        loadedMedia = profileId
        profileLoaded.forEach { it(prefs) }
    }

    // ---- Profiles, like Harbor's: each has its own lists, progress, player settings and trackers ----

    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    private val _activeProfile = MutableStateFlow<Profile?>(null)
    val activeProfile: StateFlow<Profile?> = _activeProfile.asStateFlow()

    private val _profileChosen = MutableStateFlow(false)
    /** False until someone picks a profile on "Who's watching?". */
    val profileChosen: StateFlow<Boolean> = _profileChosen.asStateFlow()

    /** Held while the account's copy is written into a profile, so the profile can't be switched halfway. */
    private val mediaLock = Any()
    private var profileId = MAIN_PROFILE
        set(value) = synchronized(mediaLock) {
            if (value != field) loadedMedia = ""
            field = value
        }
    private val profileList = ListSerializer(Profile.serializer())

    /** Other per-profile state (trackers) reloads through these when the profile changes. */
    internal val profileLoaded = mutableListOf<(Preferences) -> Unit>()

    /** A store key for the active profile. The first profile keeps the plain keys, so data from before profiles stays. */
    internal fun profileKey(name: String): String = profileKeyFor(profileId, name)

    /** The same key for a given profile, for work that must land in the profile it started under. */
    internal fun profileKeyFor(id: String, name: String): String = if (id == MAIN_PROFILE) name else "$name@$id"

    /** The profile whose preferences are loaded now. */
    internal val loadedProfileId: String get() = profileId
    private val stremioOwner: String get() = if (app.harbor.android.perf.Perf.isTv) MAIN_PROFILE
        else _profiles.value.firstOrNull { it.id == profileId }?.shareStremioWith ?: profileId
    private val keyProfileAuth get() = stringPreferencesKey(profileKeyFor(stremioOwner, "authKey"))
    private val keyProfileEmail get() = stringPreferencesKey(profileKeyFor(stremioOwner, "email"))
    private val keyProfileAddons get() = stringPreferencesKey(profileKeyFor(stremioOwner, "localAddons"))

    private val keyResume get() = stringPreferencesKey(profileKey("resume"))
    private val keyMyList get() = stringPreferencesKey(profileKey("myList"))
    private val keyShelves get() = stringPreferencesKey(profileKey("shelves"))
    private val keyReminders get() = stringPreferencesKey(profileKey("reminders"))
    private val reminderList = kotlinx.serialization.builtins.ListSerializer(app.harbor.android.data.notifications.Reminder.serializer())
    private val keyDismissed get() = stringPreferencesKey(profileKey("cwDismissed"))
    private val keyPlayer get() = stringPreferencesKey(profileKey("player"))
    private val keyAutoPlay get() = booleanPreferencesKey(profileKey("autoPlay"))
    private val keyTrackers get() = stringPreferencesKey(profileKey("trackers"))

    /** Trakt refused the renewal: that sign-in is spent, so Settings offers Connect again (as PC). */
    private fun traktSignedOut(spent: TrackerAuth) {
        updateTrackers(byUser = false) { if (it.trakt?.accessToken == spent.accessToken) it.copy(trakt = null) else it }
    }

    /**
     * Runs a Trakt call with a current sign-in: renewed when close to expiring, and once more when
     * Trakt refuses it (401: revoked, or renewed on another device). The renewed sign-in is saved.
     * Only Trakt refusing the renewal (or a sign-in that can't renew) signs you out; a renewal that
     * fails on the network keeps the sign-in and reports the original 401.
     */
    suspend fun <T> withTrakt(block: suspend (TrackerAuth) -> T): T {
        val saved = _trackers.value.trakt?.takeIf { it.accessToken != null } ?: error("Sign in to Trakt in Settings → Trakt.")
        // Leaving the page must not stop a renewal halfway: Trakt has already spent the old token by then.
        val auth = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            runCatching { Trakt.fresh(saved) }.getOrDefault(saved).also { auth ->
                if (auth != saved) updateTrackers(byUser = false) { if (it.trakt?.refreshToken == saved.refreshToken) it.copy(trakt = auth) else it }
            }
        }
        return try { block(auth) } catch (e: Net.HttpError) {
            if (e.code != 401) throw e
            val renewed = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                renew(e, auth, { Trakt.fresh(it, force = true) }, ::traktSignedOut, "Your Trakt sign-in has expired. Connect Trakt again in Settings → Trakt.").also { renewed ->
                    updateTrackers(byUser = false) { if (it.trakt?.refreshToken == auth.refreshToken) it.copy(trakt = renewed) else it }
                }
            }
            block(renewed)
        }
    }

    /** The forced renewal after a 401, decided by [TrackerPolicy.afterRefused]. */
    private suspend fun renew(
        refused: Exception, auth: TrackerAuth, fresh: suspend (TrackerAuth) -> TrackerAuth,
        signOut: (TrackerAuth) -> Unit, expired: String,
    ): TrackerAuth {
        var renewed: TrackerAuth? = null
        val failure = try { renewed = fresh(auth); null } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (r: Exception) { r }
        return when (TrackerPolicy.afterRefused(failure, renewed != null && renewed != auth)) {
            TrackerPolicy.Renewal.Renewed -> renewed!!
            TrackerPolicy.Renewal.SignOut -> { signOut(auth); error(expired) }
            TrackerPolicy.Renewal.KeepAndRethrow -> throw refused
        }
    }

    /**
     * Runs a Simkl call. Simkl answers 401 for more than a dead token, so a 401 asks Simkl about the
     * token with a harmless read and signs out only when Simkl refuses it there (simkl/client.ts).
     */
    suspend fun <T> withSimkl(block: suspend (TrackerAuth) -> T): T {
        val auth = _trackers.value.simkl?.takeIf { it.accessToken != null } ?: error("Sign in to Simkl in Settings → Simkl.")
        Simkl.appVersion = appVersion
        return try { block(auth) } catch (e: Net.HttpError) {
            if (e.code == 401 && Simkl.tokenRejected(auth)) {
                updateTrackers(byUser = false) { if (it.simkl?.accessToken == auth.accessToken) it.copy(simkl = null) else it }
                error("Your Simkl sign-in has expired. Connect Simkl again in Settings → Simkl.")
            }
            throw e
        }
    }

    private val appVersion by lazy {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()?.takeIf { it.isNotBlank() } ?: "1"
    }

    /**
     * Runs a MyAnimeList call with a current sign-in (mal/client.ts): renewed when close to
     * expiring, and on a 401 renewed and tried once more. Only MyAnimeList refusing the renewal
     * signs you out; a network failure keeps the sign-in.
     */
    suspend fun <T> withMal(block: suspend (TrackerAuth) -> T): T {
        val saved = _trackers.value.mal?.takeIf { it.accessToken != null } ?: error("Sign in to MyAnimeList in Settings → MyAnimeList.")
        // Leaving the page must not stop a renewal halfway, as with Trakt.
        val auth = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            runCatching { Mal.fresh(saved) }.getOrDefault(saved).also { auth ->
                if (auth != saved) updateTrackers(byUser = false) { if (it.mal?.accessToken == saved.accessToken) it.copy(mal = auth) else it }
            }
        }
        return try { block(auth) } catch (e: Net.HttpError) {
            if (e.code != 401) throw e
            val renewed = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                renew(e, auth, { Mal.fresh(it, force = true) }, { spent ->
                    updateTrackers(byUser = false) { if (it.mal?.accessToken == spent.accessToken) it.copy(mal = null) else it }
                }, "Your MyAnimeList sign-in has expired. Connect MyAnimeList again in Settings → MyAnimeList.").also { renewed ->
                    updateTrackers(byUser = false) { if (it.mal?.accessToken == auth.accessToken) it.copy(mal = renewed) else it }
                }
            }
            block(renewed)
        }
    }

    /** [byUser]: signed in or out by hand, which the Harbor account's other devices follow; a renewal isn't. */
    fun updateTrackers(byUser: Boolean = true, change: (TrackerSettings) -> TrackerSettings) {
        val before = _trackers.value
        val next = change(before)
        _trackers.value = next
        // A different Refract key starts its own queue; turning sync on sends what waited.
        if (before.refract?.key != next.refract?.key) refract.reset(profileKey("refract"))
        if (next.refract != before.refract) { refract.refresh(); refract.flush() }
        val key = keyTrackers
        queueProfileWrite(key.name) { it[key] = Net.json.encodeToString(TrackerSettings.serializer(), next) }
        if (byUser) for (service in app.harbor.android.data.profilesync.SignInService.entries) {
            val token = next.signIn(service)?.accessToken
            if (token != before.signIn(service)?.accessToken) profileSync.secrets.trackerEdited(service, token != null)
        }
        if (next.trakt?.accessToken == null) _traktCw.value = emptyList()
        if (before.trakt?.accountIdentity != next.trakt?.accountIdentity) _traktWatchlist.value = emptyList()
        if (before.simkl?.accountIdentity != next.simkl?.accountIdentity) _simklPlanned.value = emptyList()
        // A queue belongs to the account that missed the write (pending-sync.ts clearPending…).
        if (before.trakt?.accessToken != null && next.trakt?.accessToken == null) pending.clear("trakt")
        if (before.simkl?.accessToken != null && next.simkl?.accessToken == null) pending.clear("simkl")
        for ((service, signedIn) in listOf("AniList" to next.anilist, "MyAnimeList" to next.mal, "Trakt" to next.trakt, "Simkl" to next.simkl)) {
            if (signedIn?.accessToken == null) trackerSyncEvents.tryEmit(TrackerSyncEvent(service, TrackerSyncEvent.Kind.Idle))
        }
    }

    /**
     * "Use my … avatar as my Harbor avatar", kept true on every device: a profile restored or sent
     * from another device carries the setting, so its tracker's picture is put back here too, and a
     * picture whose file isn't on this device (an upload made elsewhere) falls back to it.
     */
    suspend fun syncTrackerAvatar() {
        val profile = _activeProfile.value ?: return
        val s = _settings.value
        val t = _trackers.value
        val picture = runCatching {
            when {
                s.useAnilistAvatar && t.anilist?.accessToken != null -> AniList.avatar(t.anilist)
                s.useTraktAvatar && t.trakt?.accessToken != null -> Trakt.avatar(t.trakt)
                s.useSimklAvatar && t.simkl?.accessToken != null -> Simkl.avatar(t.simkl)
                s.useMalAvatar && t.mal?.accessToken != null -> Mal.avatar(t.mal)
                else -> null
            }
        }.getOrNull() ?: return
        val missingFile = profile.avatar?.startsWith("file:///data/") == true &&
            !java.io.File(android.net.Uri.parse(profile.avatar).path.orEmpty()).exists()
        if (profile.avatar == null || missingFile || profile.avatar != picture) saveProfile(profile.copy(avatar = picture))
    }

    /**
     * The Harbor account's picture on this profile: when it has none, when its picture is a file that
     * didn't come along to this device, or when it was the account's own (kept current). A picture
     * you uploaded, or a tracker's you chose, stays.
     */
    suspend fun useAccountAvatar(url: String) {
        val profile = _activeProfile.value ?: return
        val s = _settings.value
        if (s.useAnilistAvatar || s.useTraktAvatar || s.useSimklAvatar || s.useMalAvatar) return
        val current = profile.avatar
        val missingFile = current?.startsWith("file:///data/") == true &&
            !java.io.File(android.net.Uri.parse(current).path.orEmpty()).exists()
        val fromAccount = current?.startsWith(ACCOUNT_AVATARS) == true
        if ((current == null || missingFile || fromAccount) && current != url) saveProfile(profile.copy(avatar = url))
    }

    /**
     * Trakt's paused titles join Continue watching; tokens are refreshed when due, and watches a
     * tracker missed earlier are sent again.
     */
    suspend fun refreshTrackers() {
        refreshSignIns()
        runCatching { flushPendingWatches() }
    }

    private suspend fun refreshSignIns() {
        val profile = keyTrackers
        val initial = _trackers.value
        initial.mal?.takeIf { it.accessToken != null }?.let { mal ->
            // As Trakt's below: once renewed, the old key is spent, so the new one must be kept.
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                val fresh = runCatching { Mal.fresh(mal) }.getOrDefault(mal)
                if (fresh != mal && profile == keyTrackers) updateTrackers(byUser = false) { if (it.mal?.accessToken == mal.accessToken) it.copy(mal = fresh) else it }
            }
            if (profile != keyTrackers) return
        }
        val trakt = initial.trakt?.takeIf { it.accessToken != null } ?: return
        if (profile != keyTrackers || _trackers.value.trakt != trakt) return
        val fresh = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            runCatching { Trakt.fresh(trakt) }
                .onFailure { if (TrackerPolicy.keyRefused(it) && profile == keyTrackers) traktSignedOut(trakt) }
                .getOrDefault(trakt).also { fresh ->
                    // Trakt's refresh token works once: the renewed sign-in must be kept, or Trakt is lost
                    // for good. It goes to the profile still holding the old token.
                    if (fresh != trakt && profile == keyTrackers) updateTrackers(byUser = false) { if (it.trakt?.refreshToken == trakt.refreshToken) it.copy(trakt = fresh) else it }
                }
        }
        if (profile != keyTrackers || _trackers.value.trakt != fresh) return
        val playback = if (_settings.value.traktInContinueWatching) runCatching { withTrakt { Trakt.playback(it) } }.getOrDefault(emptyList()) else emptyList()
        if (profile == keyTrackers && _trackers.value.trakt?.accessToken != null) {
            _traktCw.value = if (_settings.value.traktInContinueWatching) playback else emptyList()
        }
    }

    /** "AniList · Episode 5 synced", for the player's sync indicator (sync-indicator-setting.tsx). */
    val syncEvents = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Typed PC sync events for phone/tablet player and app-wide notification hosts. */
    val trackerSyncEvents = kotlinx.coroutines.flow.MutableSharedFlow<TrackerSyncEvent>(extraBufferCapacity = 32)

    /** Mirrors Harbor PC `src/lib/profile-sync/` (revision/queue/status engine + layout/roster sync). */
    val profileSync = app.harbor.android.data.profilesync.ProfileSyncManager(
        context = context,
        scope = scope,
        accounts = accounts,
        activeProfileId = { profileId },
        notifications = trackerSyncEvents,
        isTv = app.harbor.android.perf.Perf.isTv,
    )

    private val settingsCache = java.util.concurrent.ConcurrentHashMap<String, AppSettings>()
    private val playerPrefsCache = java.util.concurrent.ConcurrentHashMap<String, PlayerPrefs>()
    private val autoPlayCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val listsCache = java.util.concurrent.ConcurrentHashMap<String, List<UserList>>()

    internal fun onHarborAccountChanged() {
        profileSync.onAccountChanged()
    }

    /** The primary profile's Harbor account, for when another profile is open. */
    @Volatile private var primaryHarborId = ""

    private fun primaryId() = primaryAmong(accounts.shared.value.primaryProfileId, _profiles.value)

    private fun readPrimaryHarbor(prefs: Preferences) {
        val saved = prefs[stringPreferencesKey(profileKeyFor(primaryId(), "harborAccount"))]
        primaryHarborId = saved?.let { runCatching { Net.json.decodeFromString(HarborSession.serializer(), it) }.getOrNull() }?.user?.id.orEmpty()
    }

    private fun TrackerSettings.signIn(service: app.harbor.android.data.profilesync.SignInService): TrackerAuth? = when (service) {
        app.harbor.android.data.profilesync.SignInService.Trakt -> trakt
        app.harbor.android.data.profilesync.SignInService.Mal -> mal
        app.harbor.android.data.profilesync.SignInService.AniList -> anilist
        app.harbor.android.data.profilesync.SignInService.Simkl -> simkl
    }

    private val secretHost = object : app.harbor.android.data.profilesync.SecretHost {
        override fun profile(): app.harbor.android.data.profilesync.SecretProfile? {
            val id = profileId
            // While a profile is being opened its sign-ins are still the last one's.
            if (_activeProfile.value?.id != id || accounts.nuvioActive) return null
            val primary = id == primaryId()
            val account = accounts.harbor.value?.user?.id.orEmpty()
            return app.harbor.android.data.profilesync.SecretProfile(
                id, primary, if (app.harbor.android.perf.Perf.isTv) !primary else stremioOwner != id, account, if (primary) account else primaryHarborId,
            )
        }

        override fun stremio() = _account.value?.let { app.harbor.android.data.profilesync.StremioSignIn(it.authKey, it.email) }

        override suspend fun stremioOwner(authKey: String): app.harbor.android.data.profilesync.StremioOwner {
            val (id, email) = StremioApi.owner(authKey) ?: throw java.io.IOException("Stremio didn't answer")
            return app.harbor.android.data.profilesync.StremioOwner(id, email)
        }

        override suspend fun installStremio(profileId: String, session: app.harbor.android.data.profilesync.StremioSignIn): Boolean {
            val was = _account.value
            val authPref = keyProfileAuth
            val emailPref = keyProfileEmail
            if (profile()?.id != profileId) return false
            var kept = false
            context.store.edit {
                // Signed in or out by hand in the meantime: that stays.
                if (it[authPref] != was?.authKey) return@edit
                it[authPref] = session.authKey
                it[emailPref] = session.email
                kept = true
            }
            if (!kept || profile()?.id != profileId || _account.value != was) return false
            _account.value = Account(session.authKey, session.email)
            scope.launch { runCatching { refresh() } }
            return true
        }

        override fun tracker(service: app.harbor.android.data.profilesync.SignInService) = _trackers.value.signIn(service)

        override fun installTracker(profileId: String, service: app.harbor.android.data.profilesync.SignInService, was: TrackerAuth?, next: TrackerAuth): Boolean {
            if (profile()?.id != profileId) return false
            var done = false
            updateTrackers(byUser = false) { t ->
                if (t.signIn(service)?.accessToken != was?.accessToken) t
                else {
                    done = true
                    when (service) {
                        app.harbor.android.data.profilesync.SignInService.Trakt -> t.copy(trakt = next)
                        app.harbor.android.data.profilesync.SignInService.Mal -> t.copy(mal = next)
                        app.harbor.android.data.profilesync.SignInService.AniList -> t.copy(anilist = next)
                        app.harbor.android.data.profilesync.SignInService.Simkl -> t.copy(simkl = next)
                    }
                }
            }
            return done
        }

        override fun paidKeys() = PAID_KEYS.entries.associate { (service, name) -> name to _debridKeys.value[service].orEmpty() }

        override fun writePaidKeys(patch: Map<String, String>) {
            val next = _debridKeys.value.toMutableMap()
            for ((service, name) in PAID_KEYS) patch[name]?.let { if (it.isBlank()) next.remove(service) else next[service] = it }
            applyDebridKeys(next)
            scope.launch { saveDebridKeys(next) }
        }
    }

    private fun wireProfileSync() {
        profileSync.configureSecretHost(secretHost)
        profileSync.configureRosterStore(
            object : app.harbor.android.data.profilesync.RosterStore {
                override fun read(): List<app.harbor.android.data.profilesync.LocalProfileLike> {
                    val list = _profiles.value
                    val primary = primaryAmong(accounts.shared.value.primaryProfileId, list)
                    return list.map { p ->
                        app.harbor.android.data.profilesync.LocalProfileLike(
                            id = p.id,
                            name = p.name,
                            avatar = p.avatar,
                            color = app.harbor.android.data.profilesync.ProfileSyncRoster.colorLongToHex(p.color),
                            isPrimary = p.id == primary,
                            kid = p.kid?.let { app.harbor.android.data.profilesync.LocalKid(age = it.age, curfewMinutes = it.curfewMinutes) },
                            // Signing in gives an untouched profile the account's picture, which doesn't make it someone's own.
                            bootstrap = list.size == 1 && p.id == MAIN_PROFILE && p.name == "Me" && (p.avatar == null || p.avatar.startsWith(ACCOUNT_AVATARS)),
                        )
                    }
                }

                override fun apply(plan: app.harbor.android.data.profilesync.RosterApply) {
                    val existingById = _profiles.value.associateBy { it.id }
                    val usedColors = _profiles.value.map { it.color }.toMutableSet()
                    val adopted = plan.replaceWith.map { next ->
                        val prev = existingById[next.id]
                        val fallbackColor = prev?.color
                            ?: PROFILE_COLORS.firstOrNull { it !in usedColors }
                            ?: PROFILE_COLORS.first()
                        val color = app.harbor.android.data.profilesync.ProfileSyncRoster.hexToColorLong(next.color, fallbackColor)
                        usedColors += color
                        // Its PIN, locked tabs and Stremio sharing are this device's own and stay.
                        (prev ?: Profile(id = next.id, name = "Profile", color = color)).let { own ->
                            own.copy(
                                name = next.name.ifBlank { own.name }, color = color, avatar = next.avatar ?: own.avatar,
                                kid = next.kid?.let { KidConfig(age = it.age, curfewMinutes = it.curfewMinutes) } ?: own.kid,
                            )
                        }
                    }
                    if (adopted.isEmpty()) return
                    _profiles.value = adopted
                    val staying = adopted.firstOrNull { it.id == profileId }
                    if (staying != null) _activeProfile.value = staying
                    val drop = plan.dropLocalIds.filterNot { it == MAIN_PROFILE }
                    drop.forEach { droppedId ->
                        pendingProfileWrites.keys.filter { it.endsWith("@$droppedId") }.forEach { pendingProfileWrites.remove(it) }
                        settingsCache.remove(droppedId)
                        playerPrefsCache.remove(droppedId)
                        autoPlayCache.remove(droppedId)
                        listsCache.remove(droppedId)
                        titlePostersPrefs.edit().remove(profileKeyFor(droppedId, "titlePosters")).apply()
                    }
                    scope.launch {
                        context.store.edit { prefs ->
                            prefs[KEY_PROFILES] = Net.json.encodeToString(profileList, adopted)
                            accounts.repairPrimary(prefs, adopted)
                            for (droppedId in drop) {
                                prefs.asMap().keys.filter { it.name.endsWith("@$droppedId") }.forEach { prefs.remove(it) }
                            }
                        }
                        // The profile in use is gone: open another, from a store that already names its primary.
                        if (staying == null) {
                            val next = adopted.firstOrNull { it.passwordHash == null } ?: adopted.first()
                            if (isProfileUnlocked(next)) switchProfile(next.id)
                            else {
                                unlockedProfiles.add(next.id)
                                switchProfile(next.id)
                                unlockedProfiles.remove(next.id)
                                _profileChosen.value = false
                            }
                        } else {
                            val primary = primaryAmong(accounts.shared.value.primaryProfileId, adopted)
                            if (primary != accounts.shared.value.primaryProfileId) accounts.updateShared { it.copy(primaryProfileId = primary) }
                        }
                    }
                }
            },
        )
        profileSync.configureHost(
            object : app.harbor.android.data.profilesync.ProfileSyncHost {
                override val media = syncedMedia

                override fun readSettings(profileId: String): AppSettings? =
                    if (profileId == this@Repository.profileId) _settings.value else settingsCache[profileId]

                override fun writeSettings(profileId: String, change: (AppSettings) -> AppSettings): Boolean {
                    if (profileId == this@Repository.profileId) {
                        val next = change(_settings.value)
                        _settings.value = next
                        settingsCache[profileId] = next
                        val key = keySettings
                        queueProfileWrite(key.name) { it[key] = encodeSettings(next) }
                        return true
                    }
                    val cached = settingsCache[profileId]
                    if (cached != null) settingsCache[profileId] = change(cached)
                    val key = stringPreferencesKey(profileKeyFor(profileId, "settings"))
                    scope.launch {
                        context.store.edit { prefs ->
                            val current = prefs[key]?.let { runCatching { savedSettings(it) }.getOrNull() } ?: AppSettings()
                            val next = change(current)
                            settingsCache[profileId] = next
                            prefs[key] = encodeSettings(next)
                        }
                    }
                    return true
                }

                override fun readPlayerPrefs(profileId: String): PlayerPrefs? =
                    if (profileId == this@Repository.profileId) _playerPrefs.value else playerPrefsCache[profileId]

                override fun writePlayerPrefs(profileId: String, change: (PlayerPrefs) -> PlayerPrefs): Boolean {
                    if (profileId == this@Repository.profileId) {
                        val next = change(_playerPrefs.value)
                        _playerPrefs.value = next
                        playerPrefsCache[profileId] = next
                        val key = keyPlayer
                        queueProfileWrite(key.name) { it[key] = Net.json.encodeToString(PlayerPrefs.serializer(), next) }
                        return true
                    }
                    val cached = playerPrefsCache[profileId]
                    if (cached != null) playerPrefsCache[profileId] = change(cached)
                    val key = stringPreferencesKey(profileKeyFor(profileId, "player"))
                    scope.launch {
                        context.store.edit { prefs ->
                            val current = prefs[key]?.let { runCatching { Net.json.decodeFromString(PlayerPrefs.serializer(), it) }.getOrNull() } ?: PlayerPrefs()
                            val next = change(current)
                            playerPrefsCache[profileId] = next
                            prefs[key] = Net.json.encodeToString(PlayerPrefs.serializer(), next)
                        }
                    }
                    return true
                }

                override fun readAutoPlay(profileId: String): Boolean? =
                    if (profileId == this@Repository.profileId) _autoPlay.value else autoPlayCache[profileId]

                override fun writeAutoPlay(profileId: String, enabled: Boolean): Boolean {
                    autoPlayCache[profileId] = enabled
                    if (profileId == this@Repository.profileId) {
                        _autoPlay.value = enabled
                        val key = keyAutoPlay
                        queueProfileWrite(key.name) { it[key] = enabled }
                        return true
                    }
                    val key = booleanPreferencesKey(profileKeyFor(profileId, "autoPlay"))
                    scope.launch { context.store.edit { it[key] = enabled } }
                    return true
                }

                override fun readLists(profileId: String): List<UserList>? =
                    if (profileId == this@Repository.profileId) _shelves.value.lists else listsCache[profileId]

                override fun primaryId() = this@Repository.primaryId()

                override fun readKeys(): Map<String, String> = buildMap {
                    put("tmdbKey", _tmdbKey.value.orEmpty())
                    put("omdbKey", _omdbKey.value.orEmpty())
                    put("rpdbKey", _rpdbKey.value.orEmpty())
                    for ((name, ours) in SYNCED_PROVIDER_KEYS) put(name, _providerKeys.value[ours].orEmpty())
                    readSettings(primaryId())?.let { put("seekrApiKey", it.seekrApiKey) }
                }

                /** They were checked with their service where they were typed. */
                override fun writeKeys(patch: Map<String, String>) {
                    fun value(name: String) = patch[name]?.takeIf { it.isNotBlank() }
                    if ("tmdbKey" in patch) _tmdbKey.value = value("tmdbKey")
                    if ("omdbKey" in patch) _omdbKey.value = value("omdbKey")
                    if ("rpdbKey" in patch) _rpdbKey.value = value("rpdbKey")
                    val providers = _providerKeys.value.toMutableMap()
                    for ((name, ours) in SYNCED_PROVIDER_KEYS) if (name in patch) value(name)?.let { providers[ours] = it } ?: providers.remove(ours)
                    _providerKeys.value = providers
                    patch["seekrApiKey"]?.let { key -> writeSettings(primaryId()) { it.copy(seekrApiKey = key) } }
                    scope.launch {
                        context.store.edit { prefs ->
                            for ((name, pref) in listOf("tmdbKey" to KEY_TMDB, "omdbKey" to KEY_OMDB, "rpdbKey" to KEY_RPDB)) {
                                if (name in patch) value(name)?.let { prefs[pref] = it } ?: prefs.remove(pref)
                            }
                            prefs[providerKeysPref] = Net.json.encodeToString(stringMap, providers)
                        }
                    }
                }

                override fun writeLists(profileId: String, lists: List<UserList>): Boolean {
                    listsCache[profileId] = lists
                    if (profileId == this@Repository.profileId) {
                        val next = _shelves.value.copy(lists = lists)
                        _shelves.value = next
                        val key = keyShelves
                        queueProfileWrite(key.name) { it[key] = Net.json.encodeToString(Shelves.serializer(), next) }
                        return true
                    }
                    val key = stringPreferencesKey(profileKeyFor(profileId, "shelves"))
                    scope.launch {
                        context.store.edit { prefs ->
                            val current = prefs[key]?.let { runCatching { Net.json.decodeFromString(Shelves.serializer(), it) }.getOrNull() } ?: Shelves()
                            prefs[key] = Net.json.encodeToString(Shelves.serializer(), current.copy(lists = lists))
                        }
                    }
                    return true
                }
            },
        )
    }

    /**
     * "Use my … avatar as my Harbor avatar": the tracker's picture becomes this profile's.
     * Turning it off puts back no picture, as Harbor does, if the tracker's is still in use.
     */
    suspend fun useTrackerAvatar(picture: String?, on: Boolean, previous: String?) {
        val profile = _activeProfile.value ?: return
        when {
            on && picture != null -> saveProfile(profile.copy(avatar = picture))
            !on && profile.avatar != null && profile.avatar == previous -> saveProfile(profile.copy(avatar = null))
        }
    }

    /** Where Trakt says `videoId` was paused, as a fraction, when this device has no position. */
    fun traktFraction(videoId: String): Float? = _traktCw.value.firstOrNull { it.videoId == videoId }?.fraction

    /**
     * One step of a playback session (see [ScrobbleSession]) sent to the signed-in trackers. A
     * "stop" Trakt or Simkl doesn't confirm is written to the watch history instead, and failing
     * that kept and sent again later (trakt/resolve.ts commitWatchedEpisode, simkl/record-watched.ts).
     */
    fun scrobble(step: ScrobbleSession.Step) {
        val trackers = _trackers.value
        val owner = keyTrackers
        val (action, what, progress) = step
        val label = if (what.episode != null && what.type != "movie") "Episode ${what.episode}" else "Movie"
        // A stop past 80% is a watch on Trakt and Simkl, which the player's sync indicator shows.
        fun done(service: String) {
            if (action == "stop" && progress >= TrackerPolicy.TRACKER_COUNTS_PCT) {
                _trackerStatusVersion.update { it + 1 }
                syncEvents.tryEmit("$service · $label synced")
                if (owner == keyTrackers) trackerSyncEvents.tryEmit(TrackerSyncEvent(service, TrackerSyncEvent.Kind.Ok, what.title.orEmpty(), what.episode))
            }
        }
        if (trackers.trakt?.accessToken != null && TrackerPolicy.traktIds(what) != null) scope.launch {
            if (owner != keyTrackers) return@launch
            if (action != "stop") { runCatching { withTrakt { Trakt.scrobble(it, action, what, progress) } }; return@launch }
            // pending-sync.ts beginPendingStop: the watch is kept before the request, so closing the
            // app (or Android ending it) while the stop is in flight can't lose it.
            val watch = beginPending("trakt", PendingWatch(what, progress, System.currentTimeMillis()))
            val committed = commitTrakt(what, progress)
            settlePending("trakt", watch, committed)
            if (committed) {
                done("Trakt")
                // A confirmed finish drops Trakt's paused card: read the list again rather than show it until restart.
                if (progress >= TrackerPolicy.TRACKER_COUNTS_PCT) runCatching { refreshTrackers() }
            } else if (owner == keyTrackers && _trackers.value.trakt?.accessToken != null) {
                pending.add("trakt", PendingWatch(what, progress, System.currentTimeMillis()))
                flushPendingSoon()
            }
        }
        if (_settings.value.simklScrobble && trackers.simkl?.accessToken != null) scope.launch {
            if (owner != keyTrackers) return@launch
            if (action != "stop") { runCatching { withSimkl { Simkl.scrobble(it, action, what, progress) } }; return@launch }
            val watch = if (progress >= TrackerPolicy.WATCHED_PCT) beginPending("simkl", PendingWatch(what, progress, System.currentTimeMillis())) else null
            val committed = commitSimkl(what, progress)
            settlePending("simkl", watch, committed)
            if (committed) done("Simkl")
            else if (progress >= TrackerPolicy.WATCHED_PCT && owner == keyTrackers && _trackers.value.simkl?.accessToken != null) {
                pending.add("simkl", PendingWatch(what, progress, System.currentTimeMillis()))
                flushPendingSoon()
            }
        }
    }

    /** Stops still being sent by the player, by provider and target, which a replay must leave alone (pending-sync.ts liveWrites). */
    private val liveWrites = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun liveKey(provider: String, watch: PendingWatch) =
        "${profileKey("trackerPending")}|$provider|${Net.json.encodeToString(Scrobble.serializer(), watch.target.copy(title = null, year = null))}"

    /** A stop being sent, with the profile it belongs to: that one can be switched before the answer comes. */
    private class LiveWrite(val watch: PendingWatch, val profile: String, val key: String)

    /** Keeps a history-worthy stop before it is sent; null when it is too short to keep. */
    private fun beginPending(provider: String, watch: PendingWatch): LiveWrite? {
        if (watch.progress < TrackerPolicy.HISTORY_FALLBACK_PCT) return null
        val live = LiveWrite(watch, profileKey("trackerPending"), liveKey(provider, watch))
        liveWrites += live.key
        pending.add(provider, watch, live.profile)
        return live
    }

    /** A confirmed stop leaves the queue; an unconfirmed one stays there for the next replay. */
    private fun settlePending(provider: String, live: LiveWrite?, committed: Boolean) {
        live ?: return
        if (committed) pending.remove(provider, live.watch, live.profile)
        liveWrites -= live.key
    }

    /** Trakt's stop, then (from 70%) the history write: true once Trakt has the watch. */
    private suspend fun commitTrakt(what: Scrobble, progress: Double): Boolean = try {
        withTrakt { auth ->
            val outcome = Trakt.scrobble(auth, "stop", what, progress)
            outcome != ScrobbleOutcome.Failed || progress >= TrackerPolicy.HISTORY_FALLBACK_PCT && Trakt.pushWatched(auth, what)
        }
    } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { false }

    /** Simkl's stop, then (from 90%) the history write as its fallback. */
    private suspend fun commitSimkl(what: Scrobble, progress: Double): Boolean = try {
        withSimkl { auth ->
            Simkl.scrobble(auth, "stop", what, progress) ||
                progress >= TrackerPolicy.WATCHED_PCT && Simkl.recordWatched(auth, what)
        }
    } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { false }

    /** Watches Trakt or Simkl didn't confirm, per profile (trakt/simkl pending-sync.ts). */
    private val pending by lazy {
        TrackerPendingStore(context.getSharedPreferences("tracker-pending", android.content.Context.MODE_PRIVATE)) { profileKey("trackerPending") }
    }
    private val flushing = kotlinx.coroutines.sync.Mutex()
    private var soonFlush: kotlinx.coroutines.Job? = null

    /** A freshly queued watch gets a second chance after Simkl's 20 s scrobble lock, not at the next launch. */
    private fun flushPendingSoon() {
        soonFlush?.cancel()
        soonFlush = scope.launch { kotlinx.coroutines.delay(20_000); flushPendingWatches() }
    }

    /** Sends the queued watches again: a confirmed one, or one the tracker will never take, leaves the queue. */
    suspend fun flushPendingWatches() {
        if (!flushing.tryLock()) return
        try {
            val owner = keyTrackers
            for (provider in listOf("trakt", "simkl")) {
                for (watch in pending.list(provider)) {
                    if (owner != keyTrackers) return
                    // The player is still sending this one: replaying it now could write the watch twice.
                    if (liveKey(provider, watch) in liveWrites) continue
                    val signedIn = if (provider == "trakt") _trackers.value.trakt?.accessToken != null else _trackers.value.simkl?.accessToken != null
                    if (!signedIn) break
                    val progress = if (watch.progress >= TrackerPolicy.HISTORY_FALLBACK_PCT) 100.0 else watch.progress
                    val result = runCatching {
                        if (provider == "trakt") withTrakt { auth ->
                            Trakt.scrobble(auth, "stop", watch.target, progress) != ScrobbleOutcome.Failed || Trakt.pushWatched(auth, watch.target)
                        } else withSimkl { auth ->
                            Simkl.scrobble(auth, "stop", watch.target, progress) || Simkl.recordWatched(auth, watch.target)
                        }
                    }
                    if (owner != keyTrackers) return
                    // An answer of "not matched" (false) is final too: the tracker doesn't know the episode,
                    // and asking again every minute won't change that (pending-sync.ts "not-found").
                    if (result.isSuccess || result.exceptionOrNull()?.let(TrackerPolicy::terminal) == true) pending.remove(provider, watch)
                }
            }
        } finally {
            flushing.unlock()
        }
    }

    /** Runs `block`, trying again after 20 s and 60 s when the network (not the tracker) failed. */
    private suspend fun <T> retryingNetwork(owner: Any, block: suspend () -> T): T {
        for (wait in listOf(20_000L, 60_000L)) {
            try { return block() } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (e: Exception) {
                val transient = e is java.io.IOException && (e !is Net.HttpError || e.code >= 500 || e.code == 429)
                if (!transient || owner != keyTrackers) throw e
            }
            kotlinx.coroutines.delay(wait)
            if (owner != keyTrackers) error("The profile changed.")
        }
        return block()
    }

    /** AniList and MyAnimeList: a planned (or unlisted) anime becomes Watching once it has played a while (markAnimeWatching). */
    fun markAnimeWatching(kitsuId: String, title: String = "") {
        val trackers = _trackers.value
        val settings = _settings.value
        val profile = keyTrackers
        val anilist = trackers.anilist?.takeIf { it.accessToken != null }
        if (settings.anilistAutoSync && anilist != null) scope.launch {
            if (profile != keyTrackers) return@launch
            val moved = runCatching { AniList.markWatching(anilist, kitsuId) }.getOrNull() == true
            if (moved && profile == keyTrackers && _trackers.value.anilist?.accessToken == anilist.accessToken) {
                _trackerStatusVersion.update { it + 1 }
                trackerSyncEvents.tryEmit(TrackerSyncEvent("AniList", TrackerSyncEvent.Kind.Watching, title))
            }
        }
        if (settings.malAutoSync && trackers.mal?.accessToken != null) scope.launch {
            if (profile != keyTrackers) return@launch
            val moved = runCatching { withMal { Mal.markWatching(it, "kitsu:$kitsuId") } }.getOrNull() == true
            if (moved && profile == keyTrackers && _trackers.value.mal?.accessToken != null) {
                _trackerStatusVersion.update { it + 1 }
                trackerSyncEvents.tryEmit(TrackerSyncEvent("MyAnimeList", TrackerSyncEvent.Kind.Watching, title))
            }
        }
    }

    /** AniList and MyAnimeList progress for anime (Kitsu ids), once an episode is mostly watched. */
    fun markAnimeWatched(kitsuId: String, episode: Int, title: String = "") {
        val profile = keyTrackers
        val trackers = _trackers.value
        val settings = _settings.value
        val syncingServices = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        fun syncing(service: String, rewatch: Boolean) {
            if (profile == keyTrackers) {
                syncingServices.add(service)
                trackerSyncEvents.tryEmit(TrackerSyncEvent(service, TrackerSyncEvent.Kind.Syncing, title, episode, rewatch = rewatch))
            }
        }
        // "Rewatched on AniList", as Harbor's sync toast words a counted rewatch.
        fun emit(service: String, result: Result<TrackerSync?>) {
            if (profile != keyTrackers) return
            val failure = result.exceptionOrNull()
            val event = when {
                service == "AniList" && _trackers.value.anilist?.accessToken != trackers.anilist?.accessToken -> TrackerSyncEvent(service, TrackerSyncEvent.Kind.Idle)
                service == "MyAnimeList" && _trackers.value.mal?.accessToken == null -> TrackerSyncEvent(service, TrackerSyncEvent.Kind.Idle)
                result.getOrNull() != null -> TrackerSyncEvent(service, TrackerSyncEvent.Kind.Ok, title, episode, rewatch = result.getOrNull() == TrackerSync.Rewatched)
                failure is Net.HttpError && failure.code == 401 -> TrackerSyncEvent(service, TrackerSyncEvent.Kind.Idle)
                failure is kotlinx.coroutines.CancellationException -> TrackerSyncEvent(service, TrackerSyncEvent.Kind.Idle)
                failure != null -> TrackerSyncEvent(service, TrackerSyncEvent.Kind.Error, title, error = if (failure is SyncUpdateNotConfirmed) TrackerSyncEvent.Error.UpdateNotConfirmed else TrackerSyncEvent.Error.Unreachable)
                syncingServices.remove(service) -> TrackerSyncEvent(service, TrackerSyncEvent.Kind.Idle)
                else -> null // Already-synced progress without a write needs no notification.
            }
            event?.let { trackerSyncEvents.tryEmit(it) }
            when (result.getOrNull()) {
                TrackerSync.Synced -> syncEvents.tryEmit("$service · Episode $episode synced")
                TrackerSync.Rewatched -> syncEvents.tryEmit("Rewatched on $service · Episode $episode")
                // As PC's sync indicator: a write that never reached the tracker says so.
                null -> if (result.isFailure) syncEvents.tryEmit("$service · Episode $episode not synced")
            }
            if (result.getOrNull() != null) _trackerStatusVersion.update { it + 1 }
        }
        // "Validate tracker scrobble targets": the online id map must agree with the offline database.
        suspend fun agrees(scheme: String): Boolean {
            if (!settings.animeIdentityEnabled || !settings.animeIdentityLiveScrobbleEnabled) return true
            val offline = AnimeIdentity.idOn("kitsu:$kitsuId", scheme) ?: return true
            val online = runCatching { AnimeInfo.ids("kitsu:$kitsuId") }.getOrNull()?.let { if (scheme == "anilist") it.anilist else it.mal }?.toString() ?: return true
            if (online == offline) return true
            syncEvents.tryEmit("${if (scheme == "anilist") "AniList" else "MyAnimeList"} · not synced: the title didn't match")
            if (profile == keyTrackers) trackerSyncEvents.tryEmit(TrackerSyncEvent(if (scheme == "anilist") "AniList" else "MyAnimeList", TrackerSyncEvent.Kind.Error, title, error = TrackerSyncEvent.Error.TitleMiss))
            return false
        }
        if (settings.anilistAutoSync) trackers.anilist?.takeIf { it.accessToken != null }?.let { auth ->
            val guard = rewatchGuard("anilist")
            scope.launch { if (agrees("anilist")) emit("AniList", runCatching { retryingNetwork(profile) { AniList.markWatched(auth, kitsuId, episode, settings.anilistCountRewatches, guard) { syncing("AniList", it) } } }) }
        }
        if (settings.malAutoSync && trackers.mal?.accessToken != null) {
            val guard = rewatchGuard("mal")
            scope.launch {
                if (!agrees("mal")) return@launch
                emit("MyAnimeList", runCatching { retryingNetwork(profile) { withMal { auth -> Mal.markWatched(auth, "kitsu:$kitsuId", episode, settings.malCountRewatches, guard) { syncing("MyAnimeList", it) } } } })
            }
        }
    }

    // Reached from the player and from background syncs at once.
    private val rewatchGuards = java.util.concurrent.ConcurrentHashMap<String, RewatchGuard>()

    /** This profile's finished-rewatch guard for one tracker. */
    private fun rewatchGuard(tracker: String): RewatchGuard = profileKey(tracker).let { scope ->
        rewatchGuards.getOrPut(scope) { RewatchGuard(context.getSharedPreferences("tracker-rewatch", android.content.Context.MODE_PRIVATE), scope) }
    }

    internal suspend fun editStore(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.store.edit { block(it) }
    }

    suspend fun switchProfile(id: String) = profileSwitchLock.withLock {
        val profile = _profiles.value.firstOrNull { it.id == id } ?: return@withLock
        check(app.harbor.android.perf.Perf.isTv || profile.passwordHash == null || id in unlockedProfiles) { "Enter this profile's PIN first." }
        val prefs = context.store.edit { it[KEY_ACTIVE_PROFILE] = id }
        val previous = profileId
        // Publish the identity only once its local preferences are loaded.
        profileId = id
        loadProfile(prefs)
        _activeProfile.value = profile
        syncKidsFilter()
        switchingFrom = null
        _profileChosen.value = true
        markProfileSelected()
        profileSync.onProfileChanged()
        if (id != previous) {
            // PC rebuilds Home on harbor:active-profile-changed. Without this the last profile's Stremio
            // library (and its Continue watching) and addons stayed until a restart, kids profiles included.
            if (libraryAuth != _account.value?.authKey) { _library.value = emptyList(); libraryAuth = null; libraryMark = null; libraryCopy.clear() }
            libraryLoadedAt = 0L
            traktLoadedAt = 0L
            scope.launch { runCatching { refresh() } }
        }
    }

    /** Shows "Who's watching?" again, as Harbor's Switch profile does. */
    fun showProfilePicker() {
        switchingFrom = _activeProfile.value
        _profileChosen.value = false
    }

    // PC: lib/profiles.tsx timed prompts are checked on return, never over playback.
    private fun markProfileSelected() {
        if (!app.harbor.android.perf.Perf.isTv) accounts.updateShared { it.copy(lastProfileSelectedAt = System.currentTimeMillis()) }
    }
    private val unlockedProfiles = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    fun isProfileUnlocked(profile: Profile): Boolean = profile.passwordHash == null || profile.id in unlockedProfiles
    fun onAccountForeground() {
        if (app.harbor.android.perf.Perf.isTv || !_ready.value || !_profileChosen.value) return
        val minutes = when (accounts.shared.value.profilePromptInterval) { "15m" -> 15; "30m" -> 30; else -> return }
        val count = if (accounts.shared.value.provider == "nuvio") accounts.nuvio.value.profiles.size else _profiles.value.size
        if (count > 1 && System.currentTimeMillis() - accounts.shared.value.lastProfileSelectedAt >= minutes * 60_000L) showProfilePicker()
    }

    suspend fun unlockProfile(id: String, pin: String) {
        val profile = _profiles.value.firstOrNull { it.id == id } ?: error("Profile no longer exists.")
        ProfilePinAttempts.verify("local:$id") {
            check(withContext(Dispatchers.IO) { ProfilePins.verify(pin, profile.passwordHash) }) { "Invalid PIN. Try again." }
        }
        unlockedProfiles.add(id)
    }

    suspend fun setProfilePin(id: String, currentPin: String, pin: String?) = withContext(Dispatchers.IO) {
        val profile = _profiles.value.first { it.id == id }
        check(accounts.isPrimary() || _activeProfile.value?.id == id) { "Only the primary profile can edit other profiles." }
        if (profile.passwordHash != null) check(ProfilePins.verify(currentPin, profile.passwordHash)) { "Invalid current PIN." }
        saveProfile(profile.copy(passwordHash = pin?.let { ProfilePins.hash(it) }))
        unlockedProfiles.remove(id)
    }

    /** PC: lib/profiles.tsx useActiveKid and parent PIN verification for kids profiles. */
    fun activeKidConfig(): KidConfig? {
        if (app.harbor.android.perf.Perf.isTv) return null
        val shared = accounts.shared.value
        return if (shared.provider == "nuvio") {
            val key = "${accounts.nuvio.value.session?.userId}:${accounts.nuvioSlot.value}"
            shared.nuvioKids[key]
        } else {
            _activeProfile.value?.kid
        }
    }

    fun activeKidProfileKey(): String {
        val shared = accounts.shared.value
        return if (shared.provider == "nuvio") "nuvio:${accounts.nuvio.value.session?.userId}:${accounts.nuvioSlot.value}"
        else "local:${_activeProfile.value?.id.orEmpty()}"
    }

    internal fun syncKidsFilter() {
        KidsFilter.loadAges(context)
        KidsFilter.activeKid = activeKidConfig()
        KidsFilter.activeKidKey = activeKidProfileKey()
    }

    suspend fun verifyKidParentPin(pin: String) {
        val hash = accounts.shared.value.kidParentPinHash ?: return
        ProfilePinAttempts.verify("kid-parent") {
            check(withContext(Dispatchers.IO) { ProfilePins.verify(pin, hash) }) { "Wrong PIN" }
        }
    }

    suspend fun setKidParentPin(pin: String) {
        check(accounts.isPrimary()) { "Only the primary profile can change the parent PIN." }
        val hash = withContext(Dispatchers.IO) { ProfilePins.hash(pin) }
        accounts.updateShared { it.copy(kidParentPinHash = hash) }
    }

    /** PC: lib/account/name-sync-state.ts and avatar-sync.ts. Explicit edits only, no pull/push loop. */
    val identitySync by lazy { ProfileIdentitySync(this, context) }
    suspend fun saveIdentity(profile: Profile) {
        val before = if (accounts.shared.value.provider == "nuvio") accounts.nuvio.value.profiles.firstOrNull { it.profileIndex == accounts.nuvioSlot.value }?.let {
            _activeProfile.value?.copy(name = it.name, avatar = it.avatarUrl, color = Nuvio.colorOf(it, it.profileIndex))
        } else _profiles.value.firstOrNull { it.id == profile.id }
        saveProfile(profile)
        identitySync.save(profile, before)
    }

    /** The profile Switch profile was opened from: Back on the picker returns to it, unchanged. */
    @Volatile private var switchingFrom: Profile? = null
    val canLeaveProfilePicker: Boolean get() = switchingFrom != null && switchingFrom?.id == _activeProfile.value?.id

    fun leaveProfilePicker() {
        if (!canLeaveProfilePicker) return
        switchingFrom = null
        _profileChosen.value = true
    }

    fun completeNuvioSelection() {
        switchingFrom = null
        markProfileSelected()
        _profileChosen.value = true
    }

    suspend fun saveProfile(profile: Profile) {
        val current = _profiles.value
        val next = if (current.any { it.id == profile.id }) current.map { if (it.id == profile.id) profile else it } else current + profile
        _profiles.value = next
        if (_activeProfile.value?.id == profile.id) _activeProfile.value = profile
        context.store.edit { it[KEY_PROFILES] = Net.json.encodeToString(profileList, next) }
        profileSync.markSectionDirty("profiles")
    }

    suspend fun newProfile(name: String): Profile {
        val used = _profiles.value.map { it.color }.toSet()
        val profile = Profile(
            id = java.util.UUID.randomUUID().toString().take(8),
            name = name.trim().ifEmpty { "Profile ${_profiles.value.size + 1}" },
            color = PROFILE_COLORS.firstOrNull { it !in used } ?: PROFILE_COLORS.random(),
            shareStremioWith = _profiles.value.firstOrNull { it.id == accounts.shared.value.primaryProfileId }?.let { it.shareStremioWith ?: it.id } ?: MAIN_PROFILE,
        )
        profileSync.noteProfileCreated(profile.id)
        saveProfile(profile)
        return profile
    }

    /** Deletes a profile and everything it kept. The first profile can't be deleted. */
    suspend fun deleteProfile(id: String) {
        val primary = accounts.shared.value.primaryProfileId
        if (id == primary) return
        // Record tombstone before purging local storage, while the sync id map still resolves (PC profiles.tsx).
        profileSync.noteProfileDeleted(id)
        val deletingActive = profileId == id
        if (deletingActive && app.harbor.android.perf.Perf.isTv) switchProfile(primary)
        val next = _profiles.value.filterNot { it.id == id }
        _profiles.value = next
        pendingProfileWrites.keys.filter { it.endsWith("@$id") }.forEach { pendingProfileWrites.remove(it) }
        profileKeyFor(id, "resume").let { checkpoints.cancel(it); checkpoints.keepOnly(it, emptySet()) }
        titlePostersPrefs.edit().remove(profileKeyFor(id, "titlePosters")).apply()
        app.harbor.android.data.plugins.PluginHistory.forget(id)
        val updated = context.store.edit { prefs ->
            prefs[KEY_PROFILES] = Net.json.encodeToString(profileList, next)
            if (deletingActive) prefs[KEY_ACTIVE_PROFILE] = primary
            prefs.asMap().keys.filter { it.name.endsWith("@$id") }.forEach { prefs.remove(it) }
        }
        if (deletingActive && !app.harbor.android.perf.Perf.isTv) {
            profileId = primary
            loadProfile(updated)
            _activeProfile.value = next.first { it.id == primary }
            syncKidsFilter()
            switchingFrom = null
            _profileChosen.value = false
        }
        unlockedProfiles.remove(id)
    }

    /** PC: profiles.tsx setPrimary; the stable profile id and its data stay together. */
    fun transferPrimary(target: String) {
        check(accounts.isPrimary() && accounts.shared.value.provider != "nuvio") { "Only the primary profile can transfer this role." }
        check(_profiles.value.any { it.id == target && it.kid == null }) { "Select an adult profile." }
        accounts.updateShared { it.copy(primaryProfileId = target) }
    }

    /** PC: profile-picker/editor-view.tsx Stremio sharing and profile-import.ts. */
    suspend fun setStremioSharing(id: String, shared: Boolean) {
        check(accounts.isPrimary()) { "Only the primary profile can change account sharing." }
        val profile = _profiles.value.first { it.id == id }
        check(id != accounts.shared.value.primaryProfileId)
        val primary = _profiles.value.first { it.id == accounts.shared.value.primaryProfileId }
        val source = primary.shareStremioWith ?: primary.id
        saveProfile(profile.copy(shareStremioWith = if (shared) source else null))
        if (profileId == id) { loadProfile(context.store.data.first()); refresh() }
    }

    suspend fun importProfileDomains(target: String, domains: Set<String>) {
        check(accounts.isPrimary()) { "Only the primary profile can import profile data." }
        val source = accounts.shared.value.primaryProfileId
        check(target != source && _profiles.value.any { it.id == target })
        val names = domains.flatMap { when (it) {
            "settings" -> listOf("settings", "player")
            "trackers" -> listOf("trackers")
            "library" -> listOf("myList", "shelves")
            "progress" -> listOf("resume", "cwDismissed")
            else -> emptyList()
        } }
        settleCheckpoints()
        // One store transaction: other profiles' credentials are copied only for the selected tracker domain.
        context.store.edit { prefs -> names.forEach { name ->
            val from = stringPreferencesKey(profileKeyFor(source, name))
            val to = stringPreferencesKey(profileKeyFor(target, name))
            val value = prefs[from]
            when {
                name == "trackers" -> if (value != null) {
                    prefs[to] = TrackerCopies.write(TrackerCopies.merge(TrackerCopies.read(prefs[to]), TrackerCopies.forAnother(TrackerCopies.read(value))))
                }
                value != null -> prefs[to] = value
                else -> prefs.remove(to)
            }
        } }
        if (profileId == target) loadProfile(context.store.data.first())
    }

    private val _addonsSyncedAt = MutableStateFlow(0L)
    /** When the addon collection last came from the account (Settings → Stremio's "Last synced"). */
    val addonsSyncedAt: StateFlow<Long> = _addonsSyncedAt.asStateFlow()

    private val refreshLock = kotlinx.coroutines.sync.Mutex()
    /** Whose library [_library] holds, so a failed fetch keeps it only for the same account. */
    private var libraryAuth: String? = null
    @Volatile private var libraryLoadedAt = 0L

    /**
     * Your Stremio library again (only it: no addons), when Harbor comes back to the front, so
     * Continue watching shows where you got to on another device. At most every 30 seconds.
     */
    fun refreshLibraryIfStale(force: Boolean = false) {
        // Trakt's list counts as saved too: a title taken off elsewhere has to go from this one as well.
        if (_trackers.value.trakt?.accessToken != null && (force || System.currentTimeMillis() - traktLoadedAt >= 30_000)) {
            traktLoadedAt = System.currentTimeMillis()
            scope.launch { runCatching { refreshTraktWatchlist() }.onFailure { traktLoadedAt = 0L } }
        }
        // Simkl sends its whole list each time, so it is asked less often.
        if (_trackers.value.simkl?.accessToken != null && System.currentTimeMillis() - simklLoadedAt >= 10 * 60_000) {
            simklLoadedAt = System.currentTimeMillis()
            scope.launch { runCatching { refreshSimklPlanned() }.onFailure { simklLoadedAt = 0L } }
        }
        val account = _account.value.takeUnless { accounts.nuvioActive } ?: return
        if (!force && System.currentTimeMillis() - libraryLoadedAt < 30_000) return
        libraryLoadedAt = System.currentTimeMillis()
        scope.launch {
            // Offline: forget the attempt, so coming back later tries again instead of waiting 30 s.
            if (!loadLibrary(account.authKey)) libraryLoadedAt = 0L
        }
    }

    /** Counts what this device saved and took off, so a library asked for before that doesn't undo it on screen. */
    private val libraryEdits = java.util.concurrent.atomic.AtomicInteger()
    /** Taken off here while Stremio is still being told: a library read meanwhile has them yet. */
    private val leaving: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** Stremio's mark of the library in [_library], and whose it is: the same mark isn't fetched again. */
    @Volatile private var libraryMark: Pair<String, kotlinx.serialization.json.JsonElement>? = null
    /** What Stremio last sent, without what changed here since, so the next read asks only for what is new. */
    private val libraryCopy = LibraryCopy()

    /** The titles that were saved in Stremio when this profile last looked, kept over restarts. */
    private val stremioKnown by lazy { context.getSharedPreferences("harbor-stremio-saved", android.content.Context.MODE_PRIVATE) }
    private fun knownKey(authKey: String) = "$profileId|${authKey.hashCode()}"
    private fun editKnown(authKey: String, change: (Set<String>) -> Set<String>) = synchronized(stremioKnown) {
        val key = knownKey(authKey)
        val before = stremioKnown.getStringSet(key, null).orEmpty()
        val next = change(before)
        if (next != before) stremioKnown.edit().putStringSet(key, next).apply()
        before
    }

    /** What another device took off goes from this one's own list as well. */
    private fun followRemovals(authKey: String, items: List<LibraryItem>) {
        if (accounts.nuvioActive) return
        val known = editKnown(authKey) { items.filter(SavedTitles::bookmarked).mapTo(HashSet()) { it.id } - leaving }
        val gone = SavedTitles.takenOff(known, items) - leaving
        if (gone.isNotEmpty()) _myList.value.filter { SavedTitles.ids(it).any(gone::contains) }.forEach(::toggleMyList)
    }

    private suspend fun loadLibrary(authKey: String): Boolean {
        repeat(3) {
            val edits = libraryEdits.get()
            val seen = libraryMark?.takeIf { it.first == authKey && libraryAuth == authKey }?.second
            val (mark, items) = runCatching { libraryCopy.read(authKey, seen) }.getOrNull() ?: return false
            if (_account.value?.authKey != authKey) return true
            if (edits == libraryEdits.get()) {
                if (items != null) { _library.value = items.map { if (it.id in leaving) it.copy(removed = true, temp = true) else it }; libraryAuth = authKey; followRemovals(authKey, items) }
                libraryMark = authKey to mark
                return true
            }
        }
        return false
    }

    /** Reloads the addon collection and the library for the current account (one refresh at a time). */
    suspend fun refresh() = refreshLock.withLock {
        refreshNow()
        kotlinx.coroutines.supervisorScope {
            launch { runCatching { refreshSimklPlanned() } }
            refreshTraktWatchlist()
        }
    }

    @Volatile private var simklLoadedAt = 0L
    private val simklLock = kotlinx.coroutines.sync.Mutex()

    /** watchlist-sync.tsx: Simkl's Plan to Watch is part of what is saved. */
    internal suspend fun refreshSimklPlanned() = simklLock.withLock {
        val profile = keyTrackers
        val identity = _trackers.value.simkl?.takeIf { it.accessToken != null }?.accountIdentity
        val loaded = if (identity == null) emptyList() else withSimkl { Simkl.listEntries(it, SimklListStatus.Plan) }.map(SavedTitles::ids).filter { it.isNotEmpty() }
        if (profile == keyTrackers && identity == _trackers.value.simkl?.takeIf { it.accessToken != null }?.accountIdentity) {
            simklLoadedAt = System.currentTimeMillis()
            _simklPlanned.value = loaded.filterNot { it.any(leaving::contains) }
        }
    }

    @Volatile private var traktLoadedAt = 0L
    private val traktLock = kotlinx.coroutines.sync.Mutex()

    /** One at a time, so an older answer never lands on a newer one. */
    internal suspend fun refreshTraktWatchlist() = traktLock.withLock {
        val profile = keyTrackers
        val identity = _trackers.value.trakt?.takeIf { it.accessToken != null }?.accountIdentity
        val loaded = if (identity == null) emptyList() else withTrakt { Trakt.watchlist(it) }
        if (profile == keyTrackers && identity == _trackers.value.trakt?.takeIf { it.accessToken != null }?.accountIdentity) {
            _traktWatchlist.value = loaded.filterNot { SavedTitles.ids(it).any(leaving::contains) }
        }
    }

    private suspend fun refreshNow() = withContext(Dispatchers.IO) {
        val account = _account.value
        // With Nuvio as the account provider, the Nuvio profile's addons are the collection.
        val nuvio = if (accounts.nuvioActive) accounts.syncNuvioAddons()?.filter { it.enabled }?.let { list ->
            kotlinx.coroutines.coroutineScope {
                list.map { a -> async { runCatching { entry(a.url, AddonClient.manifestJson(a.url)) }.getOrNull() } }.awaitAll().filterNotNull()
            }
        } else null
        val stremio = if (!accounts.nuvioActive || _settings.value.nuvioAddonMode == "combined") account?.let { runCatching { StremioApi.addonsRaw(it.authKey) }.getOrNull() } else null
        val remote = if (accounts.nuvioActive) {
            if (nuvio == null) null else (nuvio + stremio.orEmpty()).distinctBy { accounts.normalizeAddonUrl(it.string("transportUrl").orEmpty()) }
        } else stremio
        // Offline, the last collection that loaded stands in, so titles and search still work.
        val cache = java.io.File(context.filesDir, if (accounts.nuvioActive) "addons-nuvio-${accounts.nuvio.value.session?.userId}-${accounts.nuvioSlot.value}-${_settings.value.nuvioAddonMode}.json" else if (app.harbor.android.perf.Perf.isTv || stremioOwner == MAIN_PROFILE) "addons-cache.json" else "addons-$stremioOwner.json")
        fun cached() = runCatching { (Net.json.parseToJsonElement(cache.readText()) as kotlinx.serialization.json.JsonArray).mapNotNull { it as? JsonObject } }.getOrDefault(emptyList())
        val signedInOffline = (account != null || accounts.nuvioActive) && remote == null
        val fetched = when {
            !remote.isNullOrEmpty() -> remote
            accounts.nuvioActive -> remote.orEmpty()
            account == null -> localCollection() ?: defaultCollection()
            // Signed in but Stremio didn't answer (offline): your saved collection, not the defaults.
            signedInOffline -> emptyList()
            else -> defaultCollection()
        }
        rawCollection = if (accounts.nuvioActive && remote != null) fetched else fetched.ifEmpty { cached().ifEmpty { if (accounts.nuvioActive) emptyList() else defaultCollection() } }
        // Only a collection that really loaded replaces the saved copy.
        if (fetched.isNotEmpty() || (accounts.nuvioActive && remote != null)) runCatching { cache.writeText(kotlinx.serialization.json.JsonArray(fetched).toString()) }
        _addons.value = decodeCollection(rawCollection)
        // A failed library fetch keeps the library you had (same account), instead of emptying it.
        if (libraryAuth != account?.authKey) { _library.value = emptyList(); libraryAuth = account?.authKey; libraryMark = null; libraryCopy.clear() }
        if (account != null && loadLibrary(account.authKey)) libraryLoadedAt = System.currentTimeMillis()
        if (remote != null) _addonsSyncedAt.value = System.currentTimeMillis()
    }

    // ---- Addon collection, managed like Harbor's Addons page ----

    /** The collection as stored (Stremio's raw entries, or this device's when signed out). */
    private var rawCollection: List<JsonObject> = emptyList()
    private val _addonUndo = MutableStateFlow<List<JsonObject>?>(null)
    /** True right after a change, until it's undone or another change replaces it. */
    val canUndoAddons: StateFlow<Boolean> = _addonUndo.map { it != null }.stateIn(scope, SharingStarted.Eagerly, false)

    private fun decodeCollection(raw: List<JsonObject>): List<Addon> =
        raw.mapNotNull { runCatching { Net.json.decodeFromJsonElement(Addon.serializer(), it) }.getOrNull() }

    private fun entry(transportUrl: String, manifest: JsonObject, flags: JsonObject? = null): JsonObject = buildJsonObject {
        put("transportUrl", transportUrl)
        put("transportName", "")
        put("manifest", manifest)
        put("flags", flags ?: buildJsonObject { put("official", false); put("protected", false) })
    }

    private suspend fun defaultCollection(): List<JsonObject> = kotlinx.coroutines.coroutineScope {
        AddonClient.defaults.map { url -> async { runCatching { entry(url, AddonClient.manifestJson(url)) }.getOrNull() } }
            .awaitAll().filterNotNull()
    }

    private suspend fun localCollection(): List<JsonObject>? =
        context.store.data.first()[keyProfileAddons]
            ?.let { runCatching { Net.json.parseToJsonElement(it) as? kotlinx.serialization.json.JsonArray }.getOrNull() }
            ?.mapNotNull { it as? JsonObject }?.takeIf { it.isNotEmpty() }

    /** Saves to the Stremio account when signed in (so Stremio sees it too), else on this device. */
    private suspend fun saveCollection(next: List<JsonObject>) {
        require(next.isNotEmpty()) { "Keep at least one addon" }
        val previous = rawCollection
        // In Nuvio mode, changes stay on this device rather than rewriting the cloud profile.
        val account = _account.value.takeUnless { accounts.nuvioActive }
        if (account != null) StremioApi.setAddonsRaw(account.authKey, next)
        else context.store.edit { it[keyProfileAddons] = kotlinx.serialization.json.JsonArray(next).toString() }
        rawCollection = next
        _addons.value = decodeCollection(next)
        _addonUndo.value = previous
    }

    fun isProtected(addon: Addon): Boolean =
        rawCollection.firstOrNull { it.string("transportUrl") == addon.transportUrl }
            ?.get("flags")?.let { (it as? JsonObject)?.get("protected") }
            ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content == "true" } == true

    /** Installs from a manifest URL; an addon already installed (same id) is updated in place. */
    suspend fun installAddon(transportUrl: String): Addon {
        val url = transportUrl.trim().replace(Regex("^stremio://"), "https://")
        val manifest = AddonClient.manifestJson(url)
        val id = manifest.string("id") ?: error("That URL isn't a Stremio addon manifest")
        val current = rawCollection
        val existing = current.indexOfFirst { (it["manifest"] as? JsonObject)?.string("id") == id || it.string("transportUrl") == url }
        val next = if (existing >= 0) {
            current.toMutableList().also { it[existing] = entry(url, manifest, current[existing]["flags"] as? JsonObject) }
        } else current + entry(url, manifest)
        saveCollection(next)
        return decodeCollection(listOf(entry(url, manifest))).first()
    }

    suspend fun removeAddon(addon: Addon) {
        if (isProtected(addon)) error("${addon.manifest.name} is a protected Stremio addon and can't be removed")
        saveCollection(rawCollection.filterNot { it.string("transportUrl") == addon.transportUrl })
    }

    /** Moves an addon up (-1) or down (+1); addons earlier in the list answer first, as in Stremio. */
    suspend fun moveAddon(addon: Addon, delta: Int) {
        val list = rawCollection.toMutableList()
        val from = list.indexOfFirst { it.string("transportUrl") == addon.transportUrl }
        // Not in the list (a built-in addon) or nothing to move: an empty list has no range to coerce into.
        if (from < 0) return
        val to = (from + delta).coerceIn(0, list.lastIndex)
        if (from == to) return
        list.add(to, list.removeAt(from))
        saveCollection(list)
    }

    suspend fun undoAddons() {
        val previous = _addonUndo.value ?: return
        saveCollection(previous)
        _addonUndo.value = null
    }

    /** A manifest URL waiting to be installed: from a stremio:// link an addon's configure page opened. */
    val pendingInstall = MutableStateFlow<String?>(null)
    /** A title the player's "More like this" screen handed back: (title, true to play it, false for its page). */
    val pendingOpen = MutableStateFlow<Pair<Meta, Boolean>?>(null)

    fun isInstalled(manifestId: String?, transportUrl: String?): Boolean =
        _addons.value.any { (manifestId != null && it.manifest.id == manifestId) || it.transportUrl == transportUrl }

    // PC src/lib/ebook/{library,reader-state,tracking}.ts: profile-owned state travels in backups.
    private val _ebooks = MutableStateFlow(app.harbor.android.data.ebook.EbookState())
    val ebooks: StateFlow<app.harbor.android.data.ebook.EbookState> = _ebooks.asStateFlow()

    suspend fun updateEbooks(owner: String, change: (app.harbor.android.data.ebook.EbookState) -> app.harbor.android.data.ebook.EbookState) = profileSwitchLock.withLock {
        if (owner != loadedProfileId) return@withLock
        val key = stringPreferencesKey(profileKeyFor(owner, "ebooks"))
        val next = change(_ebooks.value)
        // DataStore runs the edit on the caller's thread, and this holds every book opened: write it out off the UI thread.
        val text = withContext(Dispatchers.Default) { Net.json.encodeToString(app.harbor.android.data.ebook.EbookState.serializer(), next) }
        context.store.edit { it[key] = text }
        if (owner == loadedProfileId) _ebooks.value = next
    }

    // ---- Settings (per profile), and shared keys ----

    /** Harbor's settings that Harbor native acts on, for the active profile. */
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    private val keySettings get() = stringPreferencesKey(profileKey("settings"))

    fun updateSettings(change: (AppSettings) -> AppSettings) {
        val before = _settings.value
        val next = change(before)
        _settings.value = next
        if (before.shareWatchPresence && !next.shareWatchPresence) profilePresence.update()
        if (before.traktInContinueWatching != next.traktInContinueWatching) scope.launch { refreshTrackers() }
        if (before.pmdbInContinueWatching != next.pmdbInContinueWatching) scope.launch { accounts.refreshPmdb() }
        if (before.nuvioAddonMode != next.nuvioAddonMode) scope.launch { runCatching { refresh() } }
        // These writes run on several threads and can land out of order: each saves what's current, so
        // the last to land is never an older value. (After a profile switch, what this change produced.)
        val key = keySettings
        settingsCache[profileId] = next
        queueProfileWrite(key.name) { it[key] = encodeSettings(next) }
        if (before.seekrApiKey != next.seekrApiKey) profileSync.keyEdited("seekrApiKey", next.seekrApiKey.isBlank())
        // PC settings.tsx: mark every synced profile section touched by this change.
        markPrefsChanged(settings = before to next)
    }

    private val _rpdbKey = MutableStateFlow<String?>(null)
    /** RatingPosterDB key: posters with ratings drawn on them, as Harbor offers. */
    val rpdbKey: StateFlow<String?> = _rpdbKey.asStateFlow()

    suspend fun setRpdbKey(key: String?) {
        val clean = key?.trim()?.takeIf { it.isNotEmpty() }
        if (clean != null) {
            // A real key returns a poster for a well-known title.
            Net.call(okhttp3.Request.Builder().url("https://api.ratingposterdb.com/$clean/imdb/poster-default/tt0111161.jpg").head().build())
        }
        context.store.edit { if (clean == null) it.remove(KEY_RPDB) else it[KEY_RPDB] = clean }
        _rpdbKey.value = clean
        profileSync.keyEdited("rpdbKey", clean == null)
    }

    /** Keys for the other metadata providers (TheTVDB, MDBList, Fanart.tv) and the custom poster URL, by name. */
    private val _providerKeys = MutableStateFlow<Map<String, String>>(emptyMap())
    val providerKeys: StateFlow<Map<String, String>> = _providerKeys.asStateFlow()
    private val providerKeysPref = stringPreferencesKey("providerKeys")

    suspend fun setProviderKey(name: String, key: String?) {
        val clean = key?.trim()?.takeIf { it.isNotEmpty() }
        if (clean != null) Providers.verify(name, clean)
        val next = if (clean == null) _providerKeys.value - name else _providerKeys.value + (name to clean)
        context.store.edit { it[providerKeysPref] = Net.json.encodeToString(stringMap, next) }
        _providerKeys.value = next
        SYNCED_PROVIDER_KEYS.entries.firstOrNull { it.value == name }?.let { profileSync.keyEdited(it.key, clean == null) }
    }

    private val _omdbKey = MutableStateFlow<String?>(null)
    /** OMDb key: real IMDb, Rotten Tomatoes and Metacritic scores on title pages, as Harbor offers. */
    val omdbKey: StateFlow<String?> = _omdbKey.asStateFlow()

    suspend fun setOmdbKey(key: String?) {
        val clean = key?.trim()?.takeIf { it.isNotEmpty() }
        if (clean != null) Omdb.verify(clean)
        context.store.edit { if (clean == null) it.remove(KEY_OMDB) else it[KEY_OMDB] = clean }
        _omdbKey.value = clean
        profileSync.keyEdited("omdbKey", clean == null)
    }

    /** The source you last played for each title: "addonId|stream name". */
    private val _lastStreams = MutableStateFlow<Map<String, String>>(emptyMap())
    val lastStreams: StateFlow<Map<String, String>> = _lastStreams.asStateFlow()
    private val keyLastStreams get() = stringPreferencesKey(profileKey("lastStreams"))
    private val stringMap = MapSerializer(String.serializer(), String.serializer())

    /** Custom portrait poster paths picked from TMDB, kept per profile in its own SharedPreferences. */
    private val titlePostersPrefs by lazy { context.getSharedPreferences("harbor_title_posters", Context.MODE_PRIVATE) }
    private val _titlePosters = MutableStateFlow<Map<String, String>>(emptyMap())
    val titlePosters: StateFlow<Map<String, String>> = _titlePosters.asStateFlow()

    /** Saves or clears a title's custom poster for the active profile. Ignored for kids profiles. */
    fun setTitlePoster(metaId: String, posterPath: String?, aliases: Collection<String> = emptyList()) {
        if (activeKidConfig() != null) return
        val next = TitlePosters.update(_titlePosters.value, metaId, posterPath, aliases)
        if (next == _titlePosters.value) return
        _titlePosters.value = next
        val key = profileKey("titlePosters")
        titlePostersPrefs.edit().apply {
            if (next.isEmpty()) remove(key) else putString(key, TitlePosters.encode(next))
        }.apply()
    }

    /** The remembered source for `metaId` as (addon id, stream name). */
    fun preferredSource(metaId: String): Pair<String, String?>? {
        val saved = _lastStreams.value[metaId] ?: return null
        val ref = decodeSource(saved)
        return ref.addonId?.let { it to ref.streamKey.ifEmpty { null } }
    }

    /** Forgets a remembered source that failed to open, if it's still the one remembered for this title. */
    fun forgetStream(metaId: String, addonId: String, streamName: String) {
        if (preferredSource(metaId) != (addonId to streamName)) return
        val next = _lastStreams.value.filterNot { (id, value) ->
            (id == metaId || id.startsWith("$metaId|video:")) && decodeSource(value).let { it.addonId == addonId && it.streamKey == streamName }
        }
        _lastStreams.value = next
        val key = keyLastStreams
        queueProfileWrite(key.name) { it[key] = Net.json.encodeToString(stringMap, next) }
    }

    fun rememberStream(metaId: String, addonId: String, streamName: String) {
        // Taken out first, so a title played again counts as recent and isn't the next to be dropped.
        val next = (_lastStreams.value - metaId + (metaId to "$addonId|$streamName")).entries.toList().takeLast(500).associate { it.key to it.value }
        _lastStreams.value = next
        val key = keyLastStreams
        queueProfileWrite(key.name) { it[key] = Net.json.encodeToString(stringMap, next) }
    }

    private fun decodeSource(value: String): Playback.SourceRef =
        runCatching { Net.json.decodeFromString(Playback.SourceRef.serializer(), value) }.getOrElse {
            Playback.SourceRef(value.substringBefore("|"), 0, null, emptyList(), streamKey = value.substringAfter("|", ""))
        }

    private val seasonSources by lazy { SeasonSources(context.getSharedPreferences("season-sources", android.content.Context.MODE_PRIVATE)) { profileKey("season") } }

    /** The source kept for this episode's season, while "Stay on one source for a season" is on. */
    fun seasonSource(metaId: String, videoId: String): Playback.SourceRef? =
        if (_settings.value.seasonSourceLock) seasonSources.get(metaId, videoId) else null

    /** Tells the season's kept source what an episode played: your own pick, or one that started by itself. */
    fun seasonPlayed(metaId: String, videoId: String, stream: Stream, addonId: String?, picked: Boolean) {
        if (!_settings.value.seasonSourceLock || addonId == null) return
        val ref = Playback.sourceRef(stream, addonId, videoId)
        if (picked) seasonSources.picked(metaId, videoId, ref) else seasonSources.started(metaId, videoId, ref)
    }

    /** The exact choice saved for this episode, else its season's source, else the title's last one. */
    fun preferredRelease(metaId: String, videoId: String): Playback.SourceRef? =
        _lastStreams.value["$metaId|video:$videoId"]?.let(::decodeSource) ?: seasonSource(metaId, videoId) ?: _lastStreams.value[metaId]?.let(::decodeSource)

    fun rememberRelease(metaId: String, videoId: String, stream: Stream, addonId: String) {
        if (!stream.direct && stream.infoHash == null) return
        val value = Net.json.encodeToString(Playback.SourceRef.serializer(), Playback.sourceRef(stream, addonId, videoId))
        val keys = setOf(metaId, "$metaId|video:$videoId")
        val next = (_lastStreams.value - keys + keys.associateWith { value }).entries.toList().takeLast(500).associate { it.key to it.value }
        _lastStreams.value = next
        val key = keyLastStreams
        queueProfileWrite(key.name) { it[key] = Net.json.encodeToString(stringMap, next) }
    }

    /** Forgets this device's watch positions for the profile (Settings → System). */
    fun clearResumeHistory() {
        _resume.value = emptyMap()
        val key = keyResume
        checkpoints.cancel(key.name)
        queueProfileWrite(key.name) { checkpoints.keepOnly(key.name, emptySet()); it.remove(key) }
    }

    /** Cinemeta and Kitsu, from the network or, offline, as they were last time. */
    private suspend fun loadBuiltins() {
        val cache = java.io.File(context.filesDir, "builtins-cache.json")
        val serializer = kotlinx.serialization.builtins.ListSerializer(Addon.serializer())
        val loaded = loadManifests(AddonClient.builtins)
        if (loaded.size == AddonClient.builtins.size) runCatching { cache.writeText(Net.json.encodeToString(serializer, loaded)) }
        _builtins.value = loaded.ifEmpty { runCatching { Net.json.decodeFromString(serializer, cache.readText()) }.getOrDefault(emptyList()) }
    }

    /** When the connection comes back after an offline start, loads what couldn't load then. */
    private var watchingConnection = false

    private fun watchConnection() {
        // Once per run: a backup restore reloads everything and would register a second watcher.
        if (watchingConnection) return
        watchingConnection = true
        val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return
        runCatching {
            connectivity.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    scope.launch {
                        if (_builtins.value.size < AddonClient.builtins.size) loadBuiltins()
                        // "Available" can come before names can be looked up.
                        if (_addons.value.isEmpty()) runCatching { refresh() } else refreshLibraryIfStale()
                    }
                    // pending-sync.ts armOnlineFlush: watches missed while offline go as soon as the connection is back.
                    scope.launch { kotlinx.coroutines.delay(3_000); runCatching { flushPendingWatches() } }
                }
            })
        }
    }

    private suspend fun loadManifests(urls: List<String>): List<Addon> = kotlinx.coroutines.coroutineScope {
        urls.map { url -> async { runCatching { AddonClient.manifest(url) }.getOrNull() } }.awaitAll().filterNotNull()
    }

    /** The account's addons, then any built-in the account doesn't have, for metadata lookups. */
    fun metaAddons(): List<Addon> {
        val installed = _addons.value
        val ids = installed.map { it.manifest.id }.toSet()
        return installed + _builtins.value.filter { it.manifest.id !in ids }
    }

    suspend fun signIn(email: String, password: String) {
        val owner = stremioOwner
        val authPref = keyProfileAuth
        val emailPref = keyProfileEmail
        val login = StremioApi.login(email, password)
        check(stremioOwner == owner) { "The profile changed. Sign in again." }
        context.store.edit {
            it[authPref] = login.authKey
            it[emailPref] = login.email
        }
        _account.value = Account(login.authKey, login.email)
        profileSync.secrets.stremioEdited(true)
        refresh()
    }

    /** A Stremio session made elsewhere (the phone during TV setup): checked with Stremio, then kept. */
    suspend fun signInWithKey(authKey: String, email: String?) {
        val owner = stremioOwner
        val authPref = keyProfileAuth
        val emailPref = keyProfileEmail
        StremioApi.userId(authKey) ?: throw StremioException("Stremio didn't accept that session")
        check(stremioOwner == owner) { "The profile changed. Sign in again." }
        context.store.edit {
            it[authPref] = authKey
            it[emailPref] = email.orEmpty()
        }
        _account.value = Account(authKey, email.orEmpty())
        profileSync.secrets.stremioEdited(true)
        refresh()
    }

    suspend fun signOut() {
        check(app.harbor.android.perf.Perf.isTv || accounts.canSignOutRoot()) { "Only the primary profile can sign out of the root account." }
        // Only this device forgets the session (PC auth.tsx): ending it at Stremio would sign out every device it came along to.
        context.store.edit {
            it.remove(keyProfileAuth)
            it.remove(keyProfileEmail)
        }
        _account.value = null
        profileSync.secrets.stremioEdited(false)
        refresh()
    }

    /** Checks the key with the service first, so a typo fails here and not at play time. */
    suspend fun setDebrid(account: DebridAccount): String {
        val name = Debrid.verify(account)
        saveDebridKeys(_debridKeys.value + (account.service to account.apiKey))
        profileSync.secrets.paidEdited(mapOf(PAID_KEYS.getValue(account.service) to account.apiKey))
        return name
    }

    /** Removes one service's key, or every key with no service named. */
    suspend fun clearDebrid(service: DebridService? = null) {
        val gone = _debridKeys.value.keys.filter { service == null || it == service }
        saveDebridKeys(if (service == null) emptyMap() else _debridKeys.value - service)
        profileSync.secrets.paidEdited(gone.associate { PAID_KEYS.getValue(it) to "" })
    }

    fun debridAccounts(): List<DebridAccount> = DebridService.entries.mapNotNull { service ->
        _debridKeys.value[service]?.takeIf { it.isNotBlank() }?.let { DebridAccount(service, it) }
    }

    private suspend fun saveDebridKeys(keys: Map<DebridService, String>) {
        context.store.edit {
            it.remove(KEY_DEBRID_SERVICE)
            it.remove(KEY_DEBRID_KEY)
            if (keys.isEmpty()) it.remove(KEY_DEBRID_KEYS)
            else it[KEY_DEBRID_KEYS] = Net.json.encodeToString(stringMap, keys.mapKeys { (k, _) -> k.name })
        }
        applyDebridKeys(keys)
    }

    /** Harbor tries the services in its order; the first one with a key plays. */
    private fun applyDebridKeys(keys: Map<DebridService, String>) {
        _debridKeys.value = keys
        _debrid.value = DebridService.entries.firstNotNullOfOrNull { s -> keys[s]?.let { DebridAccount(s, it) } }
    }

    /** Checks the key with TMDB first. */
    suspend fun setTmdbKey(key: String?, verify: Boolean = true) {
        val clean = key?.trim()?.takeIf { it.isNotEmpty() }
        if (clean != null && verify) Tmdb.verify(clean)
        context.store.edit { if (clean == null) it.remove(KEY_TMDB) else it[KEY_TMDB] = clean }
        _tmdbKey.value = clean
        profileSync.keyEdited("tmdbKey", clean == null)
    }

    fun setAutoPlay(enabled: Boolean) {
        val before = _autoPlay.value
        _autoPlay.value = enabled
        autoPlayCache[profileId] = enabled
        val key = keyAutoPlay
        queueProfileWrite(key.name) { it[key] = enabled }
        markPrefsChanged(autoPlay = before to enabled)
    }

    fun updatePlayerPrefs(change: (PlayerPrefs) -> PlayerPrefs) {
        val before = _playerPrefs.value
        val next = change(before)
        _playerPrefs.value = next
        playerPrefsCache[profileId] = next
        val key = keyPlayer
        queueProfileWrite(key.name) { it[key] = Net.json.encodeToString(PlayerPrefs.serializer(), next) }
        markPrefsChanged(player = before to next)
    }

    /** Queues the synced documents a change belongs to, off the main thread: a slider makes many of them. */
    private fun markPrefsChanged(
        settings: Pair<AppSettings, AppSettings> = _settings.value.let { it to it },
        player: Pair<PlayerPrefs, PlayerPrefs> = _playerPrefs.value.let { it to it },
        autoPlay: Pair<Boolean, Boolean> = _autoPlay.value.let { it to it },
    ) {
        if (settings.first == settings.second && player.first == player.second && autoPlay.first == autoPlay.second) return
        val profile = profileId
        scope.launch {
            app.harbor.android.data.profilesync.ProfileSyncPrefs.changed(
                app.harbor.android.data.profilesync.SyncPrefs(settings.first, player.first, autoPlay.first),
                app.harbor.android.data.profilesync.SyncPrefs(settings.second, player.second, autoPlay.second),
                profileSync.adapters.platform,
            ).forEach { profileSync.markSectionDirty(it, profile) }
        }
    }

    // ---- My List (Harbor's watchlist), kept on this device ----

    internal fun cacheWatchlistImport(items: List<LibraryItem>) {
        val ids = items.mapTo(hashSetOf()) { it.id }
        _library.value = items + _library.value.filterNot { it.id in ids }
    }

    /** Goes up when the IMDb id of a saved TMDB title becomes known. */
    private val savedTwins = MutableStateFlow(0)
    internal suspend fun followSavedTwins() = combine(_myList, _tmdbKey) { list, key -> list to key }
        .collect { (list, key) -> if (CardIds.learn(list, key)) savedTwins.update { it + 1 } }

    /** Every id of what is in your library here: your list, what is saved in Stremio, Trakt's watchlist and Simkl's Plan to Watch. */
    val savedIds: StateFlow<Set<String>> by lazy {
        combine(
            combine(_myList, _library, _traktWatchlist, savedTwins) { list, library, trakt, _ -> Triple(list, library, trakt) },
            combine(accounts.nuvioLibrary, accounts.nuvio, accounts.shared) { nuvio, _, _ -> nuvio },
            _simklPlanned,
        ) { (list, library, trakt), nuvio, simkl -> SavedTitles.allIds((if (accounts.nuvioActive) nuvio else list + library.filter(SavedTitles::bookmarked).map { it.toMeta() }) + trakt) + simkl.flatten() }
            .flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptySet())
    }

    /** As the buttons show it, so pressing one never does the opposite. */
    fun isSaved(meta: Meta): Boolean = SavedTitles.has(savedIds.value, meta)

    private val savingLock = kotlinx.coroutines.sync.Mutex()

    /** Saves a title or takes it off everywhere it is kept (watchlist.ts toggleWatchlist), without waiting for the services. */
    fun toggleSaved(meta: Meta) {
        val adding = !isSaved(meta)
        val owner = profileKey("heroAction")
        val changed = setSavedHere(meta, adding)
        scope.launch {
            savingLock.withLock {
                // Another profile by now: its accounts have nothing to do with this.
                if (profileKey("heroAction") == owner) runCatching { HeroTrackerActions.membership(this@Repository, meta, adding, "library", remember = false, changedHere = changed) }
                else savedEverywhere(meta)
            }
        }
    }

    /** What is on this device changes at once; [saveInStremio] follows. True when the title was, or wasn't, in Harbor's own list. */
    internal fun setSavedHere(meta: Meta, adding: Boolean): Boolean {
        val ids = SavedTitles.ids(meta)
        // Decided here now: an older removal elsewhere has no say over it any more.
        _account.value?.authKey?.let { key -> editKnown(key) { it - ids } }
        val mine = (if (accounts.nuvioActive) accounts.nuvioLibrary.value else _myList.value).filter { SavedTitles.ids(it).any(ids::contains) }
        if (adding) { if (mine.isEmpty()) toggleMyList(meta); return mine.isEmpty() }
        mine.forEach(::toggleMyList)
        _traktWatchlist.update { all -> all.filterNot { SavedTitles.ids(it).any(ids::contains) } }
        _simklPlanned.update { all -> all.filterNot { it.any(ids::contains) } }
        if (accounts.nuvioActive) return mine.isNotEmpty()
        leaving += ids
        libraryEdits.incrementAndGet()
        _library.update { all -> all.map { if (it.id in ids && SavedTitles.bookmarked(it)) it.copy(removed = true, temp = true) else it } }
        return mine.isNotEmpty()
    }

    /** Stremio has been told, or refused: what it says about the title counts again. */
    internal fun savedEverywhere(meta: Meta) {
        if (leaving.removeAll(SavedTitles.ids(meta))) libraryEdits.incrementAndGet()
    }

    /** The same change in the Stremio library, so Harbor PC and Stremio have it too. What went wrong, or null. */
    internal suspend fun saveInStremio(meta: Meta, adding: Boolean, validate: () -> Unit): String? {
        val key = _account.value?.authKey ?: return null
        val imdb = CardIds.imdbFor(meta, _tmdbKey.value)
        val own = SavedTitles.cloudId(meta.id, imdb)
        // Off: also under its other id, and an anime Stremio's own apps saved.
        val held = SavedTitles.ids(meta, imdb)
        val ids = if (adding) setOfNotNull(own) else setOfNotNull(own, SavedTitles.cloudId(meta.id, null)) + _library.value.map { it.id }.filter { it in held }
        if (ids.isEmpty()) return "This title cannot be synced to Stremio's watchlist."
        try {
            for (id in ids) {
                val item = StremioSync.bookmark(key, id, meta, adding) { validate(); check(_account.value?.authKey == key) { "Stremio account changed." } } ?: continue
                val saved = Net.json.decodeFromJsonElement(LibraryItem.serializer(), item)
                libraryEdits.incrementAndGet()
                if (adding && _account.value?.authKey == key) editKnown(key) { it + id }
                if (_account.value?.authKey == key) _library.update { all -> listOf(saved) + all.filterNot { it.id == id } }
            }
        } catch (e: Exception) {
            // Nothing may look saved, or gone, that isn't.
            savedEverywhere(meta)
            libraryMark = null
            refreshLibraryIfStale(force = true)
            throw e
        }
        return null
    }

    fun inMyList(id: String): Boolean = if (accounts.nuvioActive) accounts.inNuvioLibrary(id) else _myList.value.any { it.id == id }

    // ---- Favourites, lists, ratings and watched marks (Harbor's hero actions) ----

    /** The profile whose libraries are in memory, "" while they are being read: half a profile must not reach the account. */
    @Volatile private var loadedMedia = ""
    private val syncPrefs by lazy { context.getSharedPreferences("harbor-sync-media", android.content.Context.MODE_PRIVATE) }
    @Volatile private var askingOwner = 0L

    /** PC's mark of the signed-in Stremio account, or null while it isn't known. "guest" without one. */
    private fun syncOwner(): String? {
        val media = ProfileSyncMedia
        val key = _account.value?.authKey ?: return "guest"
        val saved = "owner." + media.hash(key)
        syncPrefs.getString(saved, null)?.let { return it }
        val now = System.currentTimeMillis()
        if (now - askingOwner > 10 * 60_000L) {
            askingOwner = now
            scope.launch {
                val id = runCatching { StremioApi.owner(key)?.first }.getOrNull() ?: return@launch
                syncPrefs.edit().putString(saved, media.hash(id)).apply()
                profileSync.requestSyncPull()
            }
        }
        return null
    }

    /** What the Harbor account keeps of this profile's libraries and progress (see ProfileSyncMedia). */
    private val syncedMedia = object : MediaSyncHost {
        override var waitingTv: Set<String>
            get() = syncPrefs.getStringSet("waitingTv", null)?.toSet().orEmpty()
            set(value) { if (value != waitingTv) syncPrefs.edit().putStringSet("waitingTv", value).apply() }

        private fun ready(profile: String) = profile == profileId && loadedMedia == profile

        @Suppress("UNCHECKED_CAST")
        override fun <T> read(store: MediaStore<T>, profileId: String): T? {
            if (!ready(profileId)) return null
            val value = current(store, profileId)
            // The profile may have been switched while this was read.
            return if (ready(profileId)) value as T? else null
        }

        private fun current(store: MediaStore<*>, id: String): Any? {
            // Kept once for all profiles, or only for the first on PC: one profile carries them.
            val first = id == primaryId()
            val manga = app.harbor.android.data.manga.MangaState
            return when (store) {
                MediaStore.Favorites -> _shelves.value.favorites
                MediaStore.Characters -> CharacterFavorites.observe(context, id).value.values.toList()
                MediaStore.Queue ->
                    if (PlayQueue.owner == id) QueueState(PlayQueue.items.value, PlayQueue.resumeId.value) else null
                MediaStore.Reminders -> _reminders.value.takeIf { first }
                MediaStore.LiveTv -> app.harbor.android.data.iptv.LiveTv.store.takeIf { first && it.ready.value }?.let {
                    LiveTvState(it.sources.value, it.favorites.value, it.pins.value, it.groupPrefs.value, it.countryPrefs.value, it.epgOverrides.value)
                }
                // A profile that shares another's Stremio account shares its places there, and Nuvio keeps its own.
                MediaStore.Watch -> if (accounts.nuvioActive || stremioOwner != id) null else syncOwner()?.let {
                    WatchState(it, _myList.value, _resume.value, _shelves.value.watched)
                }
                MediaStore.Manga ->
                    if (first && manga.loaded) MangaReading(manga.progress.value, manga.readChapters.value) else null
                MediaStore.MangaMarked ->
                    if (first && manga.loaded) MangaMarks(manga.favorites.value, manga.bookmarks.value) else null
                MediaStore.MangaLists -> manga.lists.value.takeIf { first && manga.loaded }
                MediaStore.Books -> _ebooks.value
                MediaStore.Reader ->
                    if (first && manga.loaded) ReaderChoices(manga.prefs.value, _settings.value.ebookReader) else null
            }
        }

        override fun <T> update(store: MediaStore<T>, profileId: String, change: (T) -> T): Boolean = synchronized(mediaLock) {
            val next = change(read(store, profileId) ?: return false)
            val manga = app.harbor.android.data.manga.MangaState
            @Suppress("UNCHECKED_CAST")
            when (store) {
                MediaStore.Favorites -> editShelves { it.copy(favorites = next as List<Meta>) }
                MediaStore.Characters -> CharacterFavorites.replace(context, profileId, next as List<CharacterFavoriteEntry>)
                MediaStore.Queue -> (next as QueueState).let { if (!PlayQueue.replace(profileId, it.items, it.resumeId)) return false }
                MediaStore.Reminders -> editReminders { next as List<app.harbor.android.data.notifications.Reminder> }
                MediaStore.LiveTv -> app.harbor.android.data.iptv.LiveTv.store.replaceChoices(next as LiveTvState)
                MediaStore.Watch -> {
                    next as WatchState
                    if (next.list != _myList.value) {
                        _myList.value = next.list
                        val key = keyMyList
                        queueProfileWrite(key.name) { it[key] = Net.json.encodeToString(metaListSerializer, next.list) }
                        // Another device saved or removed something: Stremio and Trakt have it as well.
                        refreshLibraryIfStale(force = true)
                    }
                    if (next.resume != _resume.value) {
                        _resume.value = next.resume
                        queueResumeWrite(keyResume, next.resume)
                    }
                    if (next.watched != _shelves.value.watched) editShelves { it.copy(watched = next.watched) }
                }
                MediaStore.Manga -> (next as MangaReading).let { manga.replaceReading(it.progress, it.read) }
                MediaStore.MangaMarked -> (next as MangaMarks).let { manga.replaceMarks(it.favorites, it.bookmarks) }
                MediaStore.MangaLists -> manga.replaceLists(next as List<app.harbor.android.data.manga.MangaCustomList>)
                MediaStore.Books -> {
                    next as app.harbor.android.data.ebook.EbookState
                    _ebooks.value = next
                    val key = stringPreferencesKey(profileKeyFor(profileId, "ebooks"))
                    val text = Net.json.encodeToString(app.harbor.android.data.ebook.EbookState.serializer(), next)
                    queueProfileWrite(key.name) { it[key] = text }
                }
                MediaStore.Reader -> {
                    next as ReaderChoices
                    if (next.manga != manga.prefs.value) manga.updatePrefs { next.manga }
                    if (next.books != _settings.value.ebookReader) updateSettings { it.copy(ebookReader = next.books) }
                }
            }
            return true
        }
    }

    /** Sends a change to the account a few seconds after the last one, not at the next look every two minutes. */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    internal suspend fun followSyncedMedia() {
        ready.first { it }
        val manga = app.harbor.android.data.manga.MangaState
        val tv = app.harbor.android.data.iptv.LiveTv.store
        kotlinx.coroutines.flow.merge(
            _shelves, _myList, _resume, _reminders, _ebooks, PlayQueue.items, PlayQueue.resumeId, tv.favorites, tv.pins, tv.groupPrefs, tv.countryPrefs, tv.epgOverrides,
            manga.progress, manga.readChapters, manga.favorites, manga.bookmarks, manga.lists, manga.prefs,
        ).debounce(5_000L).collect { profileSync.contentChanged() }
    }

    fun setReminder(reminder: app.harbor.android.data.notifications.Reminder) = editReminders { list -> listOf(reminder) + list.filterNot { it.id == reminder.id } }

    fun removeReminder(id: String) = editReminders { list -> list.filterNot { it.id == id } }

    private fun editReminders(change: (List<app.harbor.android.data.notifications.Reminder>) -> List<app.harbor.android.data.notifications.Reminder>) {
        val next = change(_reminders.value)
        _reminders.value = next
        val key = keyReminders
        pendingProfileWrites[key.name] = PendingProfileWrite { it[key] = Net.json.encodeToString(reminderList, next) }
        scope.launch { flushProfileWrite(key.name) }
    }

    private fun editShelves(change: (Shelves) -> Shelves) {
        val name = stageShelfWrite(change)
        scope.launch { flushProfileWrite(name) }
    }

    private fun stageShelfWrite(change: (Shelves) -> Shelves): String {
        val before = _shelves.value
        val next = change(before)
        _shelves.value = next
        listsCache[profileId] = next.lists
        val key = keyShelves
        pendingProfileWrites[key.name] = PendingProfileWrite { it[key] = Net.json.encodeToString(Shelves.serializer(), next) }
        if (before.lists != next.lists) profileSync.markSectionDirty("lists")
        return key.name
    }

    private fun slim(meta: Meta) = meta.copy(videos = null, description = null, cast = null, director = null, writer = null, trailers = null)

    fun toggleFavorite(meta: Meta) = editShelves { s ->
        s.copy(favorites = if (s.favorites.any { it.id == meta.id }) s.favorites.filterNot { it.id == meta.id } else listOf(slim(meta)) + s.favorites)
    }

    fun newList(name: String, description: String = ""): String {
        val id = java.util.UUID.randomUUID().toString()
        editShelves { it.copy(lists = it.lists + UserList(id, name.trim().ifEmpty { "My list" }.take(60), description = description.take(240), updatedAt = System.currentTimeMillis())) }
        return id
    }

    fun deleteList(id: String) = editShelves { s -> s.copy(lists = s.lists.filterNot { it.id == id }) }

    /** views/library/history-tab.tsx: clearing a title never removes its bookmark or Trakt history. */
    suspend fun clearLibraryTitleHistory(id: String, expectedProfile: String?, expectedAccount: Account) {
        fun validate() { check(_activeProfile.value?.id == expectedProfile && _account.value == expectedAccount && !accounts.nuvioActive) { "The active profile or Stremio account changed. Reopen the menu." } }
        val resumeKey = keyResume
        StremioSync.clearTitleHistory(expectedAccount.authKey, id, ::validate)
        validate()
        val remaining = _resume.value.filterNot { (videoId, resume) ->
            resume.metaId == id || videoId == id || videoId.startsWith("$id:")
        }
        _resume.value = remaining
        queueResumeWrite(resumeKey, remaining)
        _library.value = _library.value.map { if (it.id == id) it.copy(state = it.state?.copy(timeOffset = 0, timesWatched = 0, flaggedWatched = 0, watched = "", lastWatched = null, videoId = null, season = null, episode = null)) else it }
    }

    /** Library list settings and ordering (views/library/list-detail.tsx). */
    fun renameList(id: String, name: String, description: String) = editShelves { s ->
        s.copy(lists = s.lists.map { if (it.id == id && name.isNotBlank()) it.copy(name = name.trim().take(60), description = description.take(240), updatedAt = System.currentTimeMillis()) else it })
    }

    fun moveList(id: String, delta: Int) = editShelves { s ->
        val index = s.lists.indexOfFirst { it.id == id }
        val target = index + delta
        if (index < 0 || target !in s.lists.indices) s
        else s.copy(lists = s.lists.toMutableList().apply { add(target, removeAt(index)) })
    }

    fun moveListItem(listId: String, id: String, delta: Int) = editShelves { s ->
        s.copy(lists = s.lists.map { l ->
            val index = l.items.indexOfFirst { it.id == id }
            val target = index + delta
            if (l.id != listId || index < 0 || target !in l.items.indices) l
            else l.copy(items = l.items.toMutableList().apply { add(target, removeAt(index)) }, updatedAt = System.currentTimeMillis())
        })
    }

    fun toggleInList(listId: String, meta: Meta) = editShelves { s ->
        s.copy(lists = s.lists.map { l ->
            if (l.id != listId) l
            else l.copy(items = if (l.items.any { it.id == meta.id }) l.items.filterNot { it.id == meta.id } else listOf(slim(meta)) + l.items, updatedAt = System.currentTimeMillis())
        })
    }

    internal suspend fun storeImportedRatings(items: List<MatchedRating>) = flushProfileWrite(stageShelfWrite { shelves ->
        val ratings = shelves.ratings.toMutableMap()
        for (item in items) {
            for (alias in item.aliases) if (alias in ratings) ratings[alias] = item.rating.score
            ratings[item.key] = item.rating.score
            ratings[item.localKey] = item.rating.score
        }
        shelves.copy(ratings = ratings)
    })

    /** Your rating out of 10 (null removes it), sent to Trakt and Simkl when they're connected. */
    fun rate(meta: Meta, rating: Int?) {
        editShelves { s -> s.copy(ratings = if (rating == null) s.ratings - meta.id else s.ratings + (meta.id to rating)) }
        val id = meta.id.substringBefore(':').takeIf { it.startsWith("tt") } ?: Regex("^tmdb:(?:movie|tv|series):\\d+").find(meta.id)?.value ?: return
        val trackers = _trackers.value
        scope.launch {
            if (trackers.trakt?.accessToken != null) runCatching { withTrakt { Trakt.rate(it, id, meta.type, rating) } }
            if (trackers.simkl?.accessToken != null) runCatching { withSimkl { Simkl.rate(it, id, meta.type, rating) } }
        }
    }

    /** Marks episodes (by video id) watched or not: "Mark season as watched". */
    fun setWatched(ids: List<String>, on: Boolean) {
        editShelves { s -> s.copy(watched = if (on) s.watched + ids else s.watched - ids.toSet()) }
        if (on) refractEpisodes(ids)
    }

    /**
     * "Mark as watched" on episodes or a whole season, by hand: kept here, and (as PC's
     * use-mark-season.ts) sent to Simkl's history and PublicMetaDB's, season by season.
     */
    fun markEpisodesWatched(meta: Meta, videos: List<Video>, on: Boolean) {
        setWatched(videos.map { it.id }, on)
        val episodes = videos.filter { it.episode != null && it.season != null }
        if (episodes.isEmpty()) return
        accounts.markEpisodesWatched(meta, episodes.map { it.season!! to it.episode!! }, on)
        if (_trackers.value.simkl?.accessToken == null) return
        val ids = Scrobble.of(meta.id, meta.type, meta.id, null, null)?.let { TrackerPolicy.animeIds(it) ?: TrackerPolicy.traktIds(it) } ?: return
        scope.launch {
            episodes.groupBy({ it.season!! }, { it.episode!! }).forEach { (season, numbers) ->
                runCatching { withSimkl { Simkl.markEpisodes(it, ids, season, numbers, on) } }
            }
        }
    }

    /** Sends episodes ("tt…:season:episode") to Refract, grouped by show. Native anime numbering is left out. */
    private fun refractEpisodes(ids: List<String>) {
        ids.mapNotNull { id ->
            val p = id.split(':')
            if (p.size != 3 || !p[0].startsWith("tt")) return@mapNotNull null
            val season = p[1].toIntOrNull() ?: return@mapNotNull null
            val episode = p[2].toIntOrNull() ?: return@mapNotNull null
            p[0] to (season to episode)
        }.groupBy({ it.first }, { it.second }).forEach { (show, episodes) -> refract.enqueue(show, movie = false, episodes = episodes) }
    }

    // ---- Refract (personal API key, outbound only), as Harbor PC 1.0.4 ----

    /**
     * The player's "Automatic watch threshold": once per video, when the position reaches it.
     * Harbor's own watched state is unchanged. Returns true once it was logged (or can't be).
     */
    fun refractPlayback(metaId: String, type: String, videoId: String, season: Int?, episode: Int?, positionMs: Long, durationMs: Long): Boolean {
        val auth = _trackers.value.refract?.takeIf { it.enabled } ?: return true
        if (!Refract.reached(auth.threshold, positionMs / 1000.0, durationMs / 1000.0)) return false
        val show = metaId.substringBefore(':')
        when {
            type == "movie" -> refract.enqueue(metaId, movie = true)
            // Anime numbered by Kitsu/MAL doesn't line up with IMDb seasons: only IMDb-numbered episodes go.
            show.startsWith("tt") && season != null && episode != null && videoId.startsWith("tt") ->
                refract.enqueue(show, movie = false, episodes = listOf(season to episode))
        }
        return true
    }

    private val _trackerStatusVersion = MutableStateFlow(0)
    internal val trackerStatusVersion = _trackerStatusVersion.asStateFlow()

    internal fun trackerStatusChanged() = _trackerStatusVersion.update { it + 1 }

    /** "Mark watched" on a film: kept here and added to Trakt's and Simkl's history when connected. */
    fun toggleWatched(meta: Meta) {
        val on = meta.id !in _shelves.value.watched
        editShelves { s -> s.copy(watched = if (on) s.watched + meta.id else s.watched - meta.id) }
        accounts.markWatched(meta, on)
        if (!on) {
            _trackerStatusVersion.update { it + 1 }
            return
        }
        if (meta.type == "movie") refract.enqueue(meta.id, movie = true)
        val id = meta.id.substringBefore(':').takeIf { it.startsWith("tt") } ?: Regex("^tmdb:(?:movie|tv|series):\\d+").find(meta.id)?.value
        val trackers = _trackers.value
        if (id == null || (trackers.trakt?.accessToken == null && trackers.simkl?.accessToken == null)) {
            _trackerStatusVersion.update { it + 1 }
            return
        }
        val owner = keyTrackers
        scope.launch {
            if (owner == keyTrackers && trackers.trakt?.accessToken != null) runCatching { withTrakt { Trakt.markWatched(it, id, meta.type) } }
            if (owner == keyTrackers && trackers.simkl?.accessToken != null) runCatching { withSimkl { Simkl.markWatched(it, id, meta.type) } }
            if (owner == keyTrackers) _trackerStatusVersion.update { it + 1 }
        }
    }

    fun toggleMyList(meta: Meta) {
        // Nuvio mode: My List is the Nuvio profile's library.
        if (accounts.nuvioActive) return accounts.toggleNuvioLibrary(meta.copy(videos = null))
        val current = _myList.value
        val adding = current.none { it.id == meta.id }
        val next = if (!adding) current.filterNot { it.id == meta.id }
        else listOf(meta.copy(videos = null, description = null)) + current
        refract.watchlist(meta.id, meta.type, meta.id.substringBefore(':').takeIf { it.startsWith("tt") }, adding)
        _myList.value = next
        val key = keyMyList
        queueProfileWrite(key.name) { it[key] = Net.json.encodeToString(metaListSerializer, next) }
    }

    // ---- Resume points and Continue watching ----

    /**
     * Where to resume `videoId`: the newer of this device's last position and the Stremio
     * library's, as Harbor PC decides (lib/player/resume-start.ts). Watching on another device
     * moves Stremio's place on, and that is where you carry on here.
     */
    fun resumeFor(videoId: String, metaId: String): Long {
        val local = _resume.value[videoId]
        val item = _library.value.firstOrNull { it.id == metaId }
        val remote = item?.state?.takeIf { (it.videoId ?: metaId) == videoId && it.timeOffset > 0 }
        if (local == null || remote == null) return local?.positionMs ?: remote?.timeOffset ?: 0
        return if (parseTime(remote.lastWatched ?: item.mtime) > local.updatedAt) remote.timeOffset else local.positionMs
    }

    /** How far into `videoId` its resume point is, 0 to 1; 0 when there is none or its length isn't known. */
    fun progressFor(videoId: String, metaId: String): Float {
        val at = resumeFor(videoId, metaId)
        val left = remainingFor(videoId, metaId) ?: return 0f
        return at.toFloat() / (at + left)
    }

    /** How long is left from where `videoId` resumes, when its length is known; null otherwise. */
    fun remainingFor(videoId: String, metaId: String): Long? {
        val at = resumeFor(videoId, metaId).takeIf { it > 0 } ?: return null
        val local = _resume.value[videoId]?.durationMs?.takeIf { it > 0 }
        val remote = _library.value.firstOrNull { it.id == metaId }?.state?.takeIf { (it.videoId ?: metaId) == videoId }?.duration?.takeIf { it > 0 }
        val length = local ?: remote ?: return null
        return (length - at).takeIf { it > 0 }
    }

    /**
     * Fetches Stremio's live place in `videoId`. Compare it with current local progress when
     * playback is about to use it, since the request can finish while the player is still preparing.
     */
    internal suspend fun stremioResumeLookup(videoId: String, metaId: String): (() -> Long?)? {
        val account = _account.value.takeUnless { accounts.nuvioActive } ?: return null
        val id = metaId.substringBefore(':').takeIf { it.startsWith("tt") } ?: metaId.takeIf { it.startsWith("tmdb:") } ?: return null
        val item = runCatching { StremioApi.libraryItem(account.authKey, id) }.getOrNull() ?: return null
        val state = item["state"] as? JsonObject ?: return null
        if ((state.string("video_id") ?: id) != videoId) return null
        val offset = (state["timeOffset"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toLong() ?: return null
        if (offset <= 0) return null
        // Within the last 5% counts as finished (as saveResume): don't reopen it in the credits.
        val length = (state["duration"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toLong() ?: 0L
        if (length > 0 && offset >= length * 0.95) return null
        val at = parseTime(state.string("lastWatched") ?: item.string("_mtime"))
        return resume@{
            if (_account.value != account || accounts.nuvioActive) return@resume null
            val local = _resume.value[videoId]
            val cached = _library.value.firstOrNull { it.id == metaId }?.state?.takeIf { (it.videoId ?: metaId) == videoId }
            val known = maxOf(local?.updatedAt ?: 0, cached?.let { parseTime(it.lastWatched) } ?: 0)
            offset.takeIf { at > known }
        }
    }

    /** What this device last played of a title, and when (see [localEpisode]). */
    fun localEpisode(metaId: String): Pair<String, Long>? = localEpisode(metaId, _resume.value, _animeNext.value[metaId])

    /** When the account's library last saw this title played. */
    fun libraryPlayedAt(metaId: String): Long = _library.value.firstOrNull { it.id == metaId }?.state?.let { parseTime(it.lastWatched) } ?: 0L

    fun saveResume(videoId: String, positionMs: Long, durationMs: Long, meta: Meta? = null, video: Video? = null, fileIdentity: FileIdentity? = null) {
        // Within the last 5% counts as finished: start from the beginning next time.
        val finished = durationMs > 0 && positionMs >= durationMs * 0.95
        val coverage = verifiedWatchedVideos(meta, videoId, fileIdentity)
        if (LibraryProgress.finished(positionMs, durationMs) && meta != null && videoId !in _shelves.value.watched) setWatched(listOf(videoId), true)
        if (LibraryProgress.finished(positionMs, durationMs) && meta != null) {
            val covered = coverage.filter { it.id != videoId && it.id !in _shelves.value.watched }
            if (covered.isNotEmpty()) markEpisodesWatched(meta, covered, true)
        }
        // A series episode played to its end: the next one waits in Continue watching, as PC's
        // advancer does. The finished episode's card (Stremio's "1m left") gave way to nothing before.
        if (finished && meta != null && !Regex("^(?:kitsu|mal|anilist):").containsMatchIn(videoId)) {
            val episodes = meta.videos.orEmpty().filter { (it.season ?: 0) >= 1 && it.episode != null }
                .sortedWith(compareBy({ it.season }, { it.episode }))
            val at = episodes.indexOfFirst { it.id == videoId }
            val playedNow = episodes.getOrNull(at)
            playedNow?.let { cur -> CwResurface.target(episodes, cur.season ?: 0, cur.episode ?: 0, { v -> v.id in _shelves.value.watched || v.id == videoId }, System.currentTimeMillis()) }?.let { next ->
                val entry = AnimeNext(
                    meta.id, meta.name, meta.poster, meta.background, next.id, next.episode ?: 0, System.currentTimeMillis(),
                    season = next.season, airsAt = next.released?.let(::parseTime)?.takeIf { it > 0 },
                )
                val updated = (_animeNext.value + (meta.id to entry)).entries.sortedByDescending { it.value.finishedAt }.take(40).associate { it.key to it.value }
                _animeNext.value = updated
                val key = stringPreferencesKey(profileKey("animeUpNext"))
                queueProfileWrite(key.name) { it[key] = Net.json.encodeToString(animeNextSerializer, updated) }
            }
        }
        if (finished && meta != null) Regex("^((?:kitsu|mal|anilist):\\d+):(\\d+)$").matchEntire(videoId)?.let { m ->
            // Native anime IDs use absolute numbers even when metadata episodes restart each season.
            val prefix = "${m.groupValues[1]}:"
            val episode = (coverage.mapNotNull { it.id.takeIf { id -> id.startsWith(prefix) }?.removePrefix(prefix)?.toIntOrNull() }
                .maxOrNull() ?: m.groupValues[2].toInt()) + 1
            val nextId = "${m.groupValues[1]}:$episode"
            val entry = AnimeNext(
                meta.id, meta.name, meta.poster, meta.background, nextId, episode, System.currentTimeMillis(),
                airsAt = meta.videos.orEmpty().firstOrNull { it.id == nextId }?.released?.let(::parseTime)?.takeIf { it > 0 },
            )
            val updated = (_animeNext.value + (meta.id to entry)).entries.sortedByDescending { it.value.finishedAt }.take(40).associate { it.key to it.value }
            _animeNext.value = updated
            val key = stringPreferencesKey(profileKey("animeUpNext"))
            queueProfileWrite(key.name) { it[key] = Net.json.encodeToString(animeNextSerializer, updated) }
        }
        val current = _resume.value
        val previous = current[videoId]
        val next = if (finished || positionMs < 10_000) current - videoId
        else current + (
            videoId to Resume(
                positionMs, durationMs, System.currentTimeMillis(),
                metaId = meta?.id ?: previous?.metaId,
                type = meta?.type ?: previous?.type,
                name = meta?.name ?: previous?.name,
                poster = meta?.poster ?: previous?.poster,
                background = meta?.background ?: previous?.background,
                season = video?.season ?: previous?.season,
                episode = video?.episode ?: previous?.episode,
                releaseInfo = meta?.releaseInfo ?: previous?.releaseInfo,
            )
        )
        _resume.value = next
        accounts.playbackSaved(videoId, positionMs, durationMs, meta, video)
        profileSync.markWatchedBy(meta?.id ?: videoId.substringBefore(':'))
        // Watching it again brings a dismissed card back.
        meta?.let { m ->
            val dismissed = _dismissed.value.filterNot { it.startsWith(m.id + "@") }.toSet()
            if (dismissed != _dismissed.value) {
                _dismissed.value = dismissed
                val dismissedKey = keyDismissed
                queueProfileWrite(dismissedKey.name) { it[dismissedKey] = Net.json.encodeToString(stringSet, dismissed) }
            }
        }
        queueResumeWrite(keyResume, next)
    }

    /**
     * Your place while the player runs, written to disk only (PC use-resume-autosave.ts saves every few
     * seconds). Without it a crash, force-stop or killed process lost the whole session, because
     * [saveResume] runs only when the player stops. It changes nothing on screen and syncs nothing:
     * marking watched, Up next and account sync still wait for [saveResume]. The in-memory map is left
     * alone so Continue watching isn't rebuilt every few seconds; the next [saveResume] writes over it.
     * It goes to [checkpoints] and not the store, which would be rewritten whole each time.
     */
    fun checkpointResume(videoId: String, positionMs: Long, durationMs: Long, meta: Meta? = null, video: Video? = null) {
        if (videoId.isEmpty() || durationMs <= 0 || positionMs < 10_000 || positionMs >= durationMs * 0.95) return
        val previous = _resume.value[videoId]
        val next = Resume(
            positionMs, durationMs, System.currentTimeMillis(),
            metaId = meta?.id ?: previous?.metaId,
            type = meta?.type ?: previous?.type,
            name = meta?.name ?: previous?.name,
            poster = meta?.poster ?: previous?.poster,
            background = meta?.background ?: previous?.background,
            season = video?.season ?: previous?.season,
            episode = video?.episode ?: previous?.episode,
            releaseInfo = meta?.releaseInfo ?: previous?.releaseInfo,
        )
        val key = keyResume
        checkpoints.put(key.name, videoId, next)
        scope.launch {
            flushProfileWrite(key.name)
            checkpoints.flush(key.name, context.store.data.first()[key])
        }
    }

    /** "Also clear provider playback progress": what a dismissed card clears on Trakt, Simkl and PublicMetaDB. */
    private val providerClear by lazy {
        CwProviderClear(
            context.getSharedPreferences("cw-provider-clear", android.content.Context.MODE_PRIVATE), scope,
            owner = { profileKey("cwProviderClear") },
            account = { provider ->
                val t = _trackers.value
                when (provider) {
                    "trakt" -> t.trakt?.takeIf { it.accessToken != null }?.let { it.user ?: it.clientId }
                    "simkl" -> t.simkl?.takeIf { it.accessToken != null }?.let { it.user ?: it.clientId }
                    else -> accounts.pmdb.value?.let { it.username ?: it.apiKey.takeLast(6) }
                }
            },
            withTrakt = { block -> withTrakt(block) }, simkl = { _trackers.value.simkl }, pmdb = { accounts.pmdb.value },
        )
    }

    /** "Copy CW": what fed Continue watching, as JSON safe to paste into a report (see CwSnapshot). */
    fun cwSnapshot(): String {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
        val settings = _settings.value
        val flags = mapOf(
            "accountProvider" to kotlinx.serialization.json.JsonPrimitive(accounts.shared.value.provider),
            "nuvioActive" to kotlinx.serialization.json.JsonPrimitive(accounts.nuvioActive),
            "traktInContinueWatching" to kotlinx.serialization.json.JsonPrimitive(settings.traktInContinueWatching),
            "traktConnected" to kotlinx.serialization.json.JsonPrimitive(_trackers.value.trakt?.accessToken != null),
            "publicMetaDbConnected" to kotlinx.serialization.json.JsonPrimitive(accounts.pmdb.value != null),
            "clearProviderProgress" to kotlinx.serialization.json.JsonPrimitive(settings.cwClearProviderProgress),
        )
        val snapshot = CwSnapshot.build(version, flags, _resume.value, _library.value, _traktCw.value,
            accounts.externalCw.value, _dismissed.value, continueWatching.value)
        return Net.json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), snapshot)
    }

    fun dismissContinueWatching(item: CwItem) {
        if (_settings.value.cwClearProviderProgress) providerClear.enqueue(item)
        val next = CwDismissals.add(_dismissed.value, item, System.currentTimeMillis())
        _dismissed.value = next
        val key = keyDismissed
        queueProfileWrite(key.name) { it[key] = Net.json.encodeToString(stringSet, next) }
    }

    /** A dropped show leaves Continue watching: its cards, and the next episode waiting to come back. */
    internal fun dropContinueWatching(ids: Set<String>) {
        continueWatching.value.filter { card -> (card.members + card).any { it.meta.id in ids || it.altIds.any(ids::contains) } }
            .forEach(::dismissContinueWatching)
        val next = _animeNext.value - ids
        if (next.size == _animeNext.value.size) return
        _animeNext.value = next
        val key = stringPreferencesKey(profileKey("animeUpNext"))
        queueProfileWrite(key.name) { it[key] = Net.json.encodeToString(animeNextSerializer, next) }
    }

    // Last, so every property above exists before the background load reads it.
    init {
        scope.launch {
            // The optional anime identity database opens here, off the main thread, and before the
            // saved progress loads, so Continue watching's first merge already has it.
            AnimeIdentity.init(context)
            Trakt.playedAs = context.getSharedPreferences("trakt-played-as", android.content.Context.MODE_PRIVATE)
            loadAll()
            wireProfileSync()
            profileSync.start()
        }
        scope.launch { settings.collect { AddonClient.streamTimeoutMs = it.addonTimeoutSec * 1_000L } }
        // pending-sync.ts RETRY_INTERVAL_MS: a missed watch is tried again every minute while the app runs,
        // not only at the next launch.
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(60_000)
                if (pending.any("trakt") || pending.any("simkl")) runCatching { flushPendingWatches() }
            }
        }
        scope.launch { kotlinx.coroutines.flow.combine(_activeProfile, accounts.shared, accounts.nuvioSlot, accounts.nuvio) { _, _, _, _ -> Unit }.collect { syncKidsFilter() } }
    }

    /**
     * Everything Harbor keeps (settings, profiles, lists, progress, sign-ins) as JSON, for
     * Harbor-style Backup & restore. It holds account keys, so the file is private to you.
     * [forAnother]: for a device used beside this one, so the tracker sign-ins go as [TrackerCopies.forAnother].
     */
    suspend fun exportBackup(forAnother: Boolean = false): String {
        settleCheckpoints()
        val prefs = context.store.data.first().asMap()
        val entries = buildJsonObject {
            for ((key, value) in prefs) {
                when (value) {
                    is String -> put(key.name, buildJsonObject {
                        put("t", "s")
                        put("v", if (forAnother && TrackerCopies.isKey(key.name)) TrackerCopies.write(TrackerCopies.forAnother(TrackerCopies.read(value))) else value)
                    })
                    is Boolean -> put(key.name, buildJsonObject { put("t", "b"); put("v", value) })
                }
            }
        }
        // Uploaded profile pictures live as files, which the settings only point at: they travel too.
        val pictures = buildJsonObject {
            java.io.File(context.filesDir, "avatars").listFiles().orEmpty().filter { it.isFile && it.length() in 1..(4L * 1024 * 1024) }.forEach { f ->
                put(f.name, android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP))
            }
        }
        return buildJsonObject {
            put("app", "harbor-android")
            put("version", 1)
            put("prefs", entries)
            put("avatars", pictures)
        }.toString()
    }

    private val backupImportLock = kotlinx.coroutines.sync.Mutex()

    /**
     * Restores a backup: this app's own (replacing everything), or one exported from Harbor
     * or Harbor on the desktop (merged in). Returns what was brought over, for the toast.
     */
    suspend fun importBackup(json: String): String = backupImportLock.withLock {
        val root = withContext(Net.parseDispatcher) {
            require(json.length <= MAX_BACKUP_BYTES) { "That backup is too large" }
            requireJsonLimits(json)
            Net.json.parseToJsonElement(json) as? JsonObject ?: error("That file isn't a backup")
        }
        val format = (root["format"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        if (format == "harbor-backup") return@withLock importHarbor(root)
        // This app's own backups, and Lart's (the name it shipped under before), carry the same data.
        val app = (root["app"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        if (app != "harbor-android" && app != "lart-native") error("That file isn't a Harbor backup")
        importNative(root)
        "Backup restored"
    }

    /**
     * Harbor's backup (src/lib/backup.ts): `{format: "harbor-backup", data: {localStorage key: value}}`.
     * Brings over what this app has a place for: API keys, the debrid key, installed addons,
     * the watchlist and recent watch positions. Harbor's tracker sign-ins use Harbor's own
     * app, so they don't carry over; connect the trackers here again.
     */
    private suspend fun importHarbor(root: JsonObject): String = HarborImport(this, context, root).run()

    private suspend fun importNative(root: JsonObject) {
        val entries = root["prefs"] as? JsonObject ?: error("The backup is empty")
        // Validate types and nested JSON before replacing any current preferences.
        val values = entries.mapNotNull { (name, element) ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val value = obj["v"] as? JsonPrimitive ?: return@mapNotNull null
            val type = (obj["t"] as? JsonPrimitive)?.content
            if (type == null || type != nativeBackupPreferenceType(name)) return@mapNotNull null
            val first = value.content.firstOrNull { !it.isWhitespace() }
            if (type == "s" && (first == '{' || first == '[')) {
                requireJsonLimits(value.content)
            }
            name to if (type == "b") (value.content == "true") else value.content
        }
        // Profile pictures first, so the profiles that point at them find them.
        (root["avatars"] as? JsonObject)?.let { pictures ->
            val dir = java.io.File(context.filesDir, "avatars").apply { mkdirs() }
            for ((name, data) in pictures) {
                if (!isBackupAvatarName(name)) continue
                val encoded = (data as? JsonPrimitive)?.contentOrNull ?: continue
                if (encoded.length > MAX_ENCODED_AVATAR) continue
                val bytes = runCatching { android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP) }.getOrNull() ?: continue
                if (bytes.size > MAX_AVATAR_BYTES) continue
                runCatching { java.io.File(dir, name).writeBytes(bytes) }
            }
        }
        pendingProfileWrites.clear()
        checkpoints.clear()
        context.store.edit { prefs ->
            // This device's own tracker sign-ins outlive the replacement (TrackerCopies.merge).
            val own = prefs.asMap().entries.filter { TrackerCopies.isKey(it.key.name) }.associate { it.key.name to it.value as? String }
            prefs.clear()
            for ((name, value) in values) {
                when (value) {
                    is String -> prefs[stringPreferencesKey(name)] = value
                    is Boolean -> prefs[booleanPreferencesKey(name)] = value
                }
            }
            for ((name, mine) in own) {
                val key = stringPreferencesKey(name)
                // The first profile always exists; another one's sign-ins stay only if the profile came along.
                if (name == "trackers" || prefs[key] != null) prefs[key] = TrackerCopies.write(TrackerCopies.merge(TrackerCopies.read(mine), TrackerCopies.read(prefs[key])))
            }
        }
        loadAll()
    }

    /** Reads everything from the store: at start, and again after restoring a backup. */
    private suspend fun loadAll() {
        run {
            val prefs = context.store.data.first()
            val setup = SetupProgress.restore(prefs[KEY_SETUP_STEP], prefs.asMap().isNotEmpty(), app.harbor.android.perf.Perf.isTv)
            context.store.edit { it[KEY_SETUP_STEP] = SetupProgress.save(setup) }
            _setupStep.value = setup
            val authKey = prefs[KEY_AUTH]
            _account.value = authKey?.let { Account(it, prefs[KEY_EMAIL] ?: "") }
            val saved = prefs[KEY_DEBRID_KEYS]?.let { runCatching { Net.json.decodeFromString(stringMap, it) }.getOrNull() }.orEmpty()
                .mapNotNull { (name, key) -> DebridService.entries.firstOrNull { it.name == name }?.let { it to key } }.toMap()
            // Older builds kept one key on its own.
            val legacyService = prefs[KEY_DEBRID_SERVICE]?.let { name -> DebridService.entries.firstOrNull { it.name == name } }
            val legacyKey = prefs[KEY_DEBRID_KEY]
            val legacy = if (legacyService != null && !legacyKey.isNullOrBlank()) mapOf(legacyService to legacyKey) else emptyMap()
            applyDebridKeys(legacy + saved)
            _tmdbKey.value = prefs[KEY_TMDB]?.takeIf { it.isNotBlank() }
            _rpdbKey.value = prefs[KEY_RPDB]?.takeIf { it.isNotBlank() }
            _disabledAddons.value = prefs[KEY_DISABLED_ADDONS]?.split(" ")?.filter { it.isNotBlank() }?.toSet().orEmpty()
            _omdbKey.value = prefs[KEY_OMDB]?.takeIf { it.isNotBlank() }
            _providerKeys.value = prefs[providerKeysPref]?.let { runCatching { Net.json.decodeFromString(stringMap, it) }.getOrNull() } ?: emptyMap()
            val profiles = prefs[KEY_PROFILES]?.let { runCatching { Net.json.decodeFromString(profileList, it) }.getOrNull() }
                ?.takeIf { it.isNotEmpty() } ?: listOf(Profile(MAIN_PROFILE, "Me", PROFILE_COLORS.first()))
            _profiles.value = profiles
            profileId = prefs[KEY_ACTIVE_PROFILE]?.takeIf { id -> profiles.any { it.id == id } } ?: profiles.first().id
            _activeProfile.value = profiles.first { it.id == profileId }
            loadProfile(context.store.edit { accounts.repairPrimary(it, profiles) })
            // Harbor asks "Who's watching?" on launch when there's more than one profile, unless turned off;
            // with one profile it goes straight in (Switch profile still opens the picker to add one).
            if (app.harbor.android.perf.Perf.isTv) {
                _profileChosen.value = profiles.size < 2 || !_settings.value.askProfileOnLaunch
            } else {
                val shared = accounts.shared.value
                val nuvio = shared.provider == "nuvio"
                val default = if (nuvio) null else profiles.firstOrNull { it.id == shared.defaultProfileId && it.passwordHash == null }
                if (default != null) {
                    profileId = default.id
                    val updated = context.store.edit { it[KEY_ACTIVE_PROFILE] = default.id }
                    loadProfile(updated)
                    _activeProfile.value = default
                }
                val cloudDefault = accounts.nuvio.value.profiles.firstOrNull { it.profileIndex.toString() == shared.nuvioDefaultProfileId && !it.pinEnabled }
                if (nuvio && cloudDefault != null) accounts.setNuvioSlot(cloudDefault.profileIndex)
                val count = if (nuvio) accounts.nuvio.value.profiles.size else profiles.size
                val locked = if (nuvio) accounts.nuvio.value.profiles.any { it.profileIndex == accounts.nuvioSlot.value && it.pinEnabled } else _activeProfile.value?.passwordHash != null
                val interval = shared.profilePromptInterval ?: if (_settings.value.askProfileOnLaunch) "launch" else "never"
                val timedMinutes = when (interval) { "15m" -> 15; "30m" -> 30; else -> 0 }
                val recentSelection = timedMinutes > 0 && System.currentTimeMillis() - shared.lastProfileSelectedAt in 0L until timedMinutes * 60_000L
                _profileChosen.value = !locked && (default != null || cloudDefault != null || count < 2 || interval == "never" || recentSelection)
            }
            scope.launch { loadBuiltins() }
            // Local preferences are ready even when a metadata/account server is offline.
            syncKidsFilter()
            _ready.value = true
            scope.launch { runCatching { refresh() } }
            watchConnection()
        }
    }

    private companion object {
        val KEY_SETUP_STEP = intPreferencesKey("setupStep")
        val KEY_AUTH: Preferences.Key<String> = stringPreferencesKey("authKey")
        val KEY_EMAIL: Preferences.Key<String> = stringPreferencesKey("email")
        val KEY_DEBRID_SERVICE: Preferences.Key<String> = stringPreferencesKey("debridService")
        val KEY_DEBRID_KEY: Preferences.Key<String> = stringPreferencesKey("debridKey")
        val KEY_DEBRID_KEYS: Preferences.Key<String> = stringPreferencesKey("debridKeys")
        val KEY_PROFILES: Preferences.Key<String> = stringPreferencesKey("profiles")
        /** Harbor PC's names for the keys kept by provider, and for the debrid keys. */
        val SYNCED_PROVIDER_KEYS = mapOf(
            "tvdbKey" to ProviderKey.TVDB, "mdblistKey" to ProviderKey.MDBLIST, "fanartKey" to ProviderKey.FANART, "subdlApiKey" to ProviderKey.SUBDL,
            "subsourceApiKey" to ProviderKey.SUBSOURCE, "wyzieApiKey" to ProviderKey.WYZIE, "opensubtitlesApiKey" to ProviderKey.OPENSUBTITLES,
            "theIntroDbKey" to ProviderKey.THEINTRODB,
        )
        val PAID_KEYS = mapOf(
            DebridService.RealDebrid to "rdKey", DebridService.TorBox to "tbKey", DebridService.AllDebrid to "adKey",
            DebridService.Premiumize to "pmKey", DebridService.DebridLink to "dlKey",
        )
        val KEY_TMDB: Preferences.Key<String> = stringPreferencesKey("tmdbKey")
        val KEY_RPDB: Preferences.Key<String> = stringPreferencesKey("rpdbKey")
        val KEY_DISABLED_ADDONS: Preferences.Key<String> = stringPreferencesKey("disabledAddons")
        val KEY_OMDB: Preferences.Key<String> = stringPreferencesKey("omdbKey")
        val KEY_LOCAL_ADDONS: Preferences.Key<String> = stringPreferencesKey("localAddons")
        val KEY_ACTIVE_PROFILE: Preferences.Key<String> = stringPreferencesKey("activeProfile")

        fun parseTime(value: String?): Long =
            value?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0
    }
}
