package app.harbor.android.data

import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock

/** A stream ready to hand to the player: where it came from and the URL to open. */
data class Ready(val stream: Stream, val url: String, val addonId: String? = null, /** Harbor chose it, not you (PC's autoFired). */ val auto: Boolean = false)

data class RankedStream(val addon: Addon, val stream: Stream, val selection: StreamSelection = StreamSelection())

/** Finding, ranking and resolving streams, shared by the streams list and the player. */
object Playback {
    /**
     * Every addon's streams, filtered and ordered by the Sources settings.
     * `prefer` is an addon id and stream name to put first (the remembered source,
     * or the one the current episode came from), when one still matches.
     */
    suspend fun ranked(
        addons: List<Addon>,
        type: String,
        id: String,
        debrid: DebridAccount?,
        settings: AppSettings = AppSettings(),
        media3: Boolean = settings.engine in setOf("media3", "auto") || app.harbor.android.perf.Perf.isTv,
        prefer: Pair<String, String?>? = null,
        preferred: SourceRef? = null,
        /** Told which addons failed, as (addon name, reason). */
        onFailures: ((List<Pair<String, String>>) -> Unit)? = null,
        /** The list so far, each time another addon or plugin answers (on the caller's thread). */
        onPartial: (suspend (List<RankedStream>) -> Unit)? = null,
        accounts: List<DebridAccount> = listOfNotNull(debrid),
    ): List<RankedStream> {
        // An anime episode is asked for under its anime and IMDb ids, and must match its episode.
        val anime = AnimeStreams.request(id, settings)
        val arrived = ArrayList<AddonClient.AddonStreams>()
        val lock = kotlinx.coroutines.sync.Mutex()
        var ranked = 0
        // Re-ranks what has arrived so far off the main thread, and hands it over on the caller's thread.
        val caller = kotlinx.coroutines.currentCoroutineContext()[kotlin.coroutines.ContinuationInterceptor] ?: kotlinx.coroutines.Dispatchers.Main
        val partial: (suspend (List<AddonClient.AddonStreams>) -> Unit)? = onPartial?.let { deliver ->
            { groups ->
                synchronized(arrived) { arrived += groups }
                lock.withLock {
                    // Answers that came while the last list was being ordered go into one new list, not one each.
                    val snapshot = synchronized(arrived) { arrived.toList() }
                    if (snapshot.size == ranked) return@withLock
                    ranked = snapshot.size
                    val ordered = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        order(snapshot, addons, type, debrid, settings, media3, anime, prefer, preferred, accounts, id)
                    }
                    SourceMemory.keep(type, id, addons, accounts, ordered, complete = false)
                    kotlinx.coroutines.withContext(caller) { deliver(ordered) }
                }
            }
        }
        // Installed plugins (Settings → Plugins) are asked beside the addons, each a source group of its own.
        val groups = kotlinx.coroutines.coroutineScope {
            val title = async {
                if (accounts.isEmpty() && !app.harbor.android.data.plugins.Plugins.hasEnabled) null
                else app.harbor.android.data.plugins.Plugins.titleFor(type, id)
            }
            // Which number S2E75 has in the whole show, when no page has loaded the title; only the debrid library waits a moment for it.
            val counting = if (type == "movie" || !EpisodeCounts.needed(id) || EpisodeCounts.knows(id)) null
                else launch { runCatching { AddonClient.meta(addons, "series", id.substringBefore(':')) } }
            val fromLibrary = async {
                val name = title.await()
                if (accounts.isNotEmpty()) kotlinx.coroutines.withTimeoutOrNull(3_000) { counting?.join() }
                val query = (name?.name ?: anime?.titles?.firstOrNull())?.let {
                    DebridLibrary.query(type, id, it, name?.year).let { q ->
                        if (anime == null) q else q.copy(season = anime.season, episode = anime.episode, aliases = anime.titles)
                    }.let { q ->
                        q.copy(absolute = EpisodeCounts.absolute(id))
                    }
                }
                if (accounts.isEmpty() || query == null) emptyList()
                else DebridLibrary.streams(accounts, query) { partial?.invoke(listOf(it)) }
            }
            val fromPlugins = async {
                if (!app.harbor.android.data.plugins.Plugins.hasEnabled) return@async emptyList<AddonClient.AddonStreams>()
                runCatching {
                    app.harbor.android.data.plugins.Plugins.streams(type, id, title.await())
                }.getOrDefault(emptyList()).also { if (it.isNotEmpty()) partial?.invoke(it) }
            }
            val each: (suspend (AddonClient.AddonStreams) -> Unit)? = partial?.let { p -> { group -> if (group.streams.isNotEmpty()) p(listOf(group)) } }
            val fromAddons = if (anime != null) AddonClient.streams(addons, each) { anime.idsFor(it, type) } else AddonClient.streams(addons, type, id, each)
            (fromAddons + fromPlugins.await() + fromLibrary.await()).also { counting?.cancel() }
        }
        onFailures?.invoke(groups.filter { it.error != null }.map { it.addon.manifest.name to it.error!! })
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            order(groups, addons, type, debrid, settings, media3, anime, prefer, preferred, accounts, id)
                .also { SourceMemory.keep(type, id, addons, accounts, it, complete = true) }
        }
    }

    /** Filters and orders the streams of these groups, addons in your order and plugins after. */
    private fun order(
        groups: List<AddonClient.AddonStreams>,
        addons: List<Addon>,
        type: String,
        debrid: DebridAccount?,
        settings: AppSettings,
        media3: Boolean,
        anime: AnimeStreams.Request?,
        prefer: Pair<String, String?>?,
        preferred: SourceRef?,
        accounts: List<DebridAccount>,
        videoId: String,
    ): List<RankedStream> {
        val rank = addons.withIndex().associate { it.value to it.index }
        // An addon can list a source twice (asked under two ids for anime, say): one row each, as lists key on it.
        val absolute = if (type == "movie") null else EpisodeCounts.absolute(videoId)
        val all = groups.sortedBy { rank[it.addon] ?: Int.MAX_VALUE }.flatMap { group -> group.streams.map { RankedStream(group.addon, if (it.fileIdentity == null) it else it.copy(fileIdentity = null), StreamSelection.forVideo(type, videoId).copy(absolute = absolute).let { request ->
            if (anime == null) request else request.copy(series = true, scope = SelectionScope.Episode, expected = anime.season?.let { season -> anime.episode?.let { episode -> EpisodeSpan(season, episode) } }, alternateEpisodes = anime.coordinates.drop(1).map { (season, episode) -> EpisodeSpan(season, episode) })
        }) } }.distinctBy(::rowKey)
        val kept = all.filter { allowed(it.stream, settings) }
        val localTorrent = TorrentEngine.canPlay(settings)
        val playable = { s: Stream -> s.playable(debrid != null || accounts.isNotEmpty(), localTorrent) }
        // Harbor's own core (the PC app's Rust ranking) when it's here; the Kotlin one otherwise.
        val core = HarborCore.rank(kept, addons, type, settings, (accounts.map { it.service } + listOfNotNull(debrid?.service)).distinct(), anime)
        val best = if (core != null && core.order.isNotEmpty()) {
            // Indices from the core are checked: a bad one is skipped rather than crashing the sources list.
            val top = core.primary?.let { kept.getOrNull(it) }
            val scored = core.order.mapNotNull { kept.getOrNull(it) }
            val listed = core.order.toHashSet()
            // Cloud references have no URL until Play. The core's transport gate cannot resolve them.
            val list = scored + kept.filterIndexed { i, it -> it.stream.library != null && i !in listed && core.rejected[i] == "no-playable-source" }
            // The desktop opens on its top pick; then playable sources before ones that can't play here.
            (listOfNotNull(top) + (list - setOfNotNull(top))).sortedByDescending { playable(it.stream) }
        } else if (settings.streamSort == "addon") {
            // As the addons list them, addons in your order; ones that can't play go last.
            kept.sortedByDescending { playable(it.stream) }
        } else {
            val hi10p = if (media3) 500.0 else 100.0 // mpv can decode Hi10P in software, slowly.
            kept.map { it to Ranking.score(it.stream, playable(it.stream), hi10p, settings.streamLanguages) }
                .sortedByDescending { it.second }
                .map { it.first }
        }
        // What this TV has no decoder for goes after what it plays, before what can't play at all.
        val ranked = if (!StreamFit.constrainedTv) best
            else best.sortedBy { if (!playable(it.stream)) 2 else if (!StreamFit.decodes(it.stream)) 1 else 0 }
        // The same order as the desktop on every device: Harbor's ranking, or your addons' own order.
        val ordered = if (settings.streamSort in Ranking.sourceSorts) Ranking.sourceOrder(ranked, settings.streamSort) else ranked
        if (settings.streamSort in Ranking.sourceSorts) return ordered
        if (preferred != null) return preferRemembered(ordered, preferred, debrid != null || accounts.isNotEmpty(), videoId, localTorrent)
        if (prefer == null) return ordered
        val match = ordered.firstOrNull { it.addon.manifest.id == prefer.first && playable(it.stream) && StreamFit.decodes(it.stream) && (prefer.second == null || streamKey(it.stream) == prefer.second) }
            ?: ordered.firstOrNull { it.addon.manifest.id == prefer.first && playable(it.stream) && StreamFit.decodes(it.stream) }.takeIf { prefer.second == null }
            ?: return ordered
        return listOf(match) + (ordered - match)
    }

    /** The source you chose, as Harbor remembers it for the next episode (playback-history.ts). */
    @kotlinx.serialization.Serializable
    data class SourceRef(
        val addonId: String?,
        val resolution: Int,
        val releaseGroup: String?,
        val languages: List<String>,
        val infoHash: String? = null,
        val fileIdx: Int? = null,
        val urlFingerprint: String? = null,
        val bingeGroup: String? = null,
        val source: String? = null,
        val streamKey: String = "",
        val videoId: String? = null,
    )

    private val DUB_LANGUAGES = listOf("en", "fr", "de", "es", "it", "pt", "ru", "ja", "ko", "zh", "hi", "ar", "pl", "tr", "nl")

    // By name: the language tags are keyed "English", "Japanese"… ("en" alone never matched them).
    private val dubNames by lazy { DUB_LANGUAGES.map { it to java.util.Locale(it).getDisplayLanguage(java.util.Locale.ENGLISH) } }

    /** What tells a release from others, each part read when first asked for and kept with the stream. */
    internal class ReleaseRef(stream: Stream) {
        val group by lazy(LazyThreadSafetyMode.PUBLICATION) { releaseGroup(stream) }
        val languages by lazy(LazyThreadSafetyMode.PUBLICATION) {
            val text = SourceText(stream)
            dubNames.filter { Ranking.mentions(text, it.second) }.map { it.first }
        }
        val fingerprint by lazy(LazyThreadSafetyMode.PUBLICATION) { stream.url?.let(::fingerprint) }
    }

    private fun release(stream: Stream) = stream.notes.ref ?: ReleaseRef(stream).also { stream.notes.ref = it }

    internal fun fingerprint(url: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return buildString(digest.size * 2) { digest.forEach { b -> append("0123456789abcdef"[(b.toInt() shr 4) and 15]).append("0123456789abcdef"[b.toInt() and 15]) } }
    }

    fun sourceRef(stream: Stream, addonId: String?, videoId: String? = null): SourceRef = SourceRef(
        addonId,
        Ranking.traits(stream).resolution,
        release(stream).group,
        release(stream).languages,
        stream.infoHash?.lowercase(), stream.fileIdx,
        release(stream).fingerprint,
        stream.behaviorHints?.bingeGroup,
        Ranking.traits(stream).let { when { it.remux -> "remux"; it.bluray -> "bluray"; it.web -> "web"; else -> null } },
        streamKey(stream), videoId,
    )

    private fun same(a: String?, b: String?) = !a.isNullOrBlank() && a == b

    /** Whether [item] is another episode of the release [ref] came from. */
    private fun lineage(item: RankedStream, ref: SourceRef): Boolean {
        val s = item.stream
        val r = release(s)
        val resolution = Ranking.traits(s).resolution
        if (ref.resolution > 0 && resolution > 0 && ref.resolution != resolution) return false
        if (!same(s.infoHash?.lowercase(), ref.infoHash) && !same(s.behaviorHints?.bingeGroup, ref.bingeGroup) && !same(r.group, ref.releaseGroup)) return false
        return ref.languages.isEmpty() || r.languages.isEmpty() || ref.languages.any { it in r.languages }
    }

    private fun lineageScore(item: RankedStream, ref: SourceRef): Int {
        val r = release(item.stream)
        return (if (item.addon.manifest.id == ref.addonId) 4 else 0) +
            (if (same(r.group, ref.releaseGroup)) 2 else 0) +
            (if (ref.languages.any { it in r.languages }) 2 else 0) +
            (if (ref.resolution > 0 && ref.resolution == Ranking.traits(item.stream).resolution) 1 else 0)
    }

    /** Exact file from its serving addon, then its release lineage, before aggregator copies. */
    fun preferRemembered(ordered: List<RankedStream>, ref: SourceRef, debrid: Boolean, videoId: String? = ref.videoId, localTorrent: Boolean = false): List<RankedStream> {
        val playable = ordered.filter { it.stream.playable(debrid, localTorrent) && StreamFit.decodes(it.stream) }
        fun exact(item: RankedStream): Boolean {
            if (ref.videoId != null && videoId != ref.videoId) return false
            val s = item.stream
            if (same(s.infoHash?.lowercase(), ref.infoHash)) return ref.fileIdx == null || s.fileIdx == null || ref.fileIdx == s.fileIdx
            return !ref.urlFingerprint.isNullOrBlank() && release(s).fingerprint == ref.urlFingerprint
        }
        fun lineage(item: RankedStream) = lineage(item, ref)
        fun score(item: RankedStream) = lineageScore(item, ref)
        val served = playable.filter { it.addon.manifest.id == ref.addonId }
        val pick = served.firstOrNull(::exact) ?: served.filter(::lineage).maxByOrNull(::score)
            ?: playable.firstOrNull(::exact) ?: playable.filter(::lineage).maxByOrNull(::score)
            // Old saves have only the addon and display name.
            ?: served.firstOrNull { ref.infoHash == null && ref.urlFingerprint == null && ref.releaseGroup == null && ref.bingeGroup == null && streamKey(it.stream) == ref.streamKey }
            ?: return ordered
        return listOf(pick) + (ordered - pick)
    }

    /**
     * Whether automatic play can start while other addons are still answering, as PC's use-auto-fire.ts: at once when
     * the source you last chose came back from its own addon, else after [AUTO_WAIT_MS], unless that addon is still out.
     */
    fun autoReady(list: List<RankedStream>, ref: SourceRef?, debrid: Boolean, videoId: String?, localTorrent: Boolean, waited: Boolean): Boolean {
        if (list.none { it.stream.playable(debrid, localTorrent) }) return false
        val own = ref?.addonId ?: return waited
        val matched = preferRemembered(list, ref, debrid, videoId, localTorrent)
        if (matched !== list && matched.first().addon.manifest.id == own) return true
        return waited && list.any { it.addon.manifest.id == own }
    }

    const val AUTO_WAIT_MS = 10_000L

    private val groupInFront = Regex("""^\[([^\]]{2,30})\]""")
    private val groupAtEnd = Regex("""-([A-Za-z0-9]{2,20})(?:\.(?:mkv|mp4|avi|ts|m4v))?\s*$""")

    /** The release group: "[SubsPlease] …" or "….1080p.WEB-DL-NTb.mkv". */
    fun releaseGroup(stream: Stream): String? {
        val line = (stream.title ?: stream.description ?: "").lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: return null
        groupInFront.find(line)?.let { return it.groupValues[1].lowercase() }
        return groupAtEnd.find(line)?.groupValues?.get(1)?.lowercase()
    }

    /**
     * Harbor's keep-same-source for Next (findPreferredSourceMatch, streamMatchesPreferredSource):
     * the chosen addon's stream at the chosen quality, the same release group and dub winning ties;
     * else another stream at that quality, the addon's first. The rest keep their order.
     */
    fun preferSource(ordered: List<RankedStream>, ref: SourceRef, debrid: Boolean, localTorrent: Boolean = false): List<RankedStream> {
        val matched = preferRemembered(ordered, ref.copy(videoId = "previous"), debrid, videoId = null, localTorrent = localTorrent)
        if (matched !== ordered) return matched
        val playable = ordered.filter { it.stream.playable(debrid, localTorrent) && StreamFit.decodes(it.stream) }
        fun refs(s: RankedStream) = sourceRef(s.stream, s.addon.manifest.id)
        val matches = playable.filter { s ->
            val r = refs(s)
            ref.addonId != null && s.addon.manifest.id == ref.addonId &&
                // The quality you picked: a 4K episode isn't a match for a 1080p choice.
                !(ref.resolution > 0 && r.resolution > 0 && r.resolution != ref.resolution) &&
                // A dub is part of the source; unlabelled releases stay eligible.
                !(ref.languages.isNotEmpty() && r.languages.isNotEmpty() && ref.languages.none { it in r.languages }) &&
                !(ref.releaseGroup != null && r.releaseGroup != null && r.releaseGroup != ref.releaseGroup)
        }
        val score = { s: RankedStream ->
            val r = refs(s)
            (if (ref.releaseGroup != null && r.releaseGroup == ref.releaseGroup) 2 else 0) +
                (if (ref.languages.any { it in r.languages }) 2 else 0) +
                (if (ref.resolution > 0 && r.resolution == ref.resolution) 1 else 0)
        }
        val pick = matches.maxByOrNull(score)
            ?: playable.firstOrNull { ref.resolution > 0 && it.addon.manifest.id == ref.addonId && refs(it).resolution == ref.resolution }
            ?: playable.firstOrNull { ref.resolution > 0 && refs(it).resolution == ref.resolution }
            ?: return ordered
        return listOf(pick) + (ordered - pick)
    }

    /**
     * What [preferSource] is bound to pick once every addon has answered, or null while that can't be told from
     * [partial]. Its own addon's release comes before anything from elsewhere, so the rest can only change the
     * pick where two of the addon's own match equally well: their order is then up to the whole list.
     */
    suspend fun settledSource(
        partial: List<RankedStream>, ref: SourceRef, addons: List<Addon>, type: String, videoId: String, debrid: Boolean, settings: AppSettings, localTorrent: Boolean = false,
        accepted: suspend (RankedStream) -> Boolean = { HarborCore.rank(listOf(it), addons, type, settings, emptyList(), AnimeStreams.request(videoId, settings))?.order?.isEmpty() != true },
    ): RankedStream? {
        // Two addons can share an id, and the other one could still be out.
        if (addons.count { it.manifest.id == ref.addonId } != 1) return null
        // The place in the whole show finds the file in a pack, and is still being looked up.
        if (type != "movie" && EpisodeCounts.needed(videoId) && !EpisodeCounts.knows(videoId)) return null
        val own = partial.filter { it.addon.manifest.id == ref.addonId && it.stream.playable(debrid, localTorrent) && StreamFit.decodes(it.stream) && lineage(it, ref) }
        val best = own.maxOfOrNull { lineageScore(it, ref) } ?: return null
        val pick = own.singleOrNull { lineageScore(it, ref) == best } ?: return null
        if (pick.selection.absolute != EpisodeCounts.absolute(videoId) && type != "movie") return null
        if (app.harbor.android.player.DeadSources.has(pick.stream)) return null
        // Sources the core refuses are still listed when it refuses them all, but not once another addon has a good one.
        return pick.takeIf { accepted(it) }
    }

    /**
     * Opens what [settled] finds in the answers so far, without waiting for the slowest addon. Nothing settled, or
     * it doesn't open: [finish] gets the whole list. [search] runs in [scope], so giving it up never waits for it.
     */
    internal suspend fun startEarly(
        scope: kotlinx.coroutines.CoroutineScope,
        search: suspend (onPartial: suspend (List<RankedStream>) -> Unit) -> List<RankedStream>,
        settled: suspend (List<RankedStream>) -> RankedStream?,
        open: suspend (RankedStream) -> Ready?,
        finish: suspend (List<RankedStream>) -> Ready?,
    ): Ready? {
        val early = kotlinx.coroutines.CompletableDeferred<RankedStream?>()
        val all = scope.async {
            try {
                search { list -> if (!early.isCompleted) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { settled(list) }?.let { early.complete(it) } }
            } finally {
                early.complete(null)
            }
        }
        try {
            val ready = early.await()?.let { pick ->
                try { open(pick) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            }
            return ready ?: finish(all.await())
        } finally {
            all.cancel()
        }
    }

    /** One source's identity within a list. Unique in what `ranked` returns, so lists can key on it. */
    fun rowKey(item: RankedStream): String =
        item.addon.manifest.id + "|" + (item.stream.library?.let { "${it.kind}:${it.itemId}:${it.fileId}" } ?: item.stream.url ?: item.stream.infoHash ?: item.stream.ytId) + "|" + item.stream.fileIdx + "|" + item.stream.name + "|" + item.stream.title

    /** What identifies a source between visits: its name line, which carries quality and service. */
    fun streamKey(stream: Stream): String = (stream.name ?: stream.title ?: "").replace('\n', ' ').trim().take(80)

    private fun allowed(stream: Stream, s: AppSettings): Boolean {
        val t = Ranking.traits(stream)
        val torrent = stream.p2p
        if (s.torrentsDisabled && torrent) return false
        when (s.safetyFilter) {
            "balanced" -> if (t.cam) return false
            "strict" -> if (t.cam || (t.sizeBytes != null && t.sizeBytes < 150L shl 20)) return false
        }
        val f = s.streamFilter
        if (f.resolutions.isNotEmpty()) {
            val bucket = when {
                t.resolution >= 2160 -> 2160
                t.resolution >= 1080 -> 1080
                t.resolution >= 720 -> 720
                t.resolution > 0 -> 480
                else -> return false
            }
            if (bucket !in f.resolutions) return false
        }
        if (f.sources.isNotEmpty()) {
            val ok = ("remux" in f.sources && t.remux) || ("bluray" in f.sources && t.bluray && !t.remux) || ("web" in f.sources && t.web)
            if (!ok) return false
        }
        if (f.codecs.isNotEmpty()) {
            val h264 = !t.hevc && !t.av1
            val ok = ("hevc" in f.codecs && t.hevc) || ("av1" in f.codecs && t.av1) || ("h264" in f.codecs && h264)
            if (!ok) return false
        }
        if (f.requireHdr && !t.hdr && !t.dolbyVision) return false
        if (f.cachedOnly && torrent && !t.cached) return false
        if (f.maxSizeGb > 0 && t.sizeBytes != null && t.sizeBytes > f.maxSizeGb.toLong() shl 30) return false
        if (s.requireStreamLanguage && s.streamLanguages.isNotEmpty() && !Ranking.mentionsLanguage(stream, s.streamLanguages)) return false
        return true
    }

    suspend fun resolve(stream: Stream, debrid: DebridAccount?, addonId: String? = null, accounts: List<DebridAccount> = listOfNotNull(debrid), selection: StreamSelection = StreamSelection(), settings: AppSettings = AppSettings(), userPicked: Boolean = false): Ready {
        if (selection.scope == SelectionScope.File && stream.library == null && stream.infoHash == null) throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
        if (stream.library != null) {
            val service = stream.library.service
            val account = accounts.firstOrNull { it.service == service } ?: throw ResolveFailure("unauthorized", AttemptStage.Provider,
                message = "Connect ${service.label} in Streaming services to play this library file.")
            val result = try {
                Debrid.resolveLibrary(account, stream, selection)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                throw providerFailure(e)
            }
            return Ready(stream.copy(fileIdentity = result.identity), result.url, addonId)
        }
        if (selection.scope != SelectionScope.File) {
            if (stream.direct) return Ready(stream.copy(fileIdentity = null), stream.url!!, addonId)
            if (!stream.ytId.isNullOrBlank()) return Ready(stream.copy(fileIdentity = null), Trailers.stream(stream.ytId)
                ?: throw ResolveFailure("link-failure", AttemptStage.Link), addonId)
        }
        if (stream.infoHash != null) {
            val services = (listOfNotNull(debrid) + accounts).distinctBy { it.service }
            if (services.isEmpty()) {
                // No debrid service: Harbor's built-in torrent engine streams it locally (PC local P2P).
                if (TorrentEngine.canPlay(settings)) return Ready(stream.copy(fileIdentity = null), TorrentEngine.resolve(stream, settings, selection), addonId)
                throw ResolveFailure("unauthorized", AttemptStage.Provider, message = "Enable Local P2P streaming or add a debrid account in Settings.")
            }
            val failures = mutableListOf<ResolveFailure>()
            for (account in services) {
                try {
                    val result = Debrid.resolve(account, stream, selection)
                    return Ready(stream.copy(fileIdentity = result.identity), result.url, addonId)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures += providerFailure(e)
                }
            }
            // PC resolve.ts allowP2pFallback: when you picked the source yourself and no debrid had it ready,
            // Harbor's own engine streams it, as long as Local P2P is on. Automatic play moves on to the next
            // source instead (PC "uncached-not-committed"), and a source listed as cached isn't retried over P2P.
            if (userPicked && TorrentEngine.canPlay(settings) && !Ranking.traits(stream).cached) {
                try {
                    return Ready(stream.copy(fileIdentity = null), TorrentEngine.resolve(stream, settings, selection), addonId)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: ResolveFailure) {
                    failures += e
                } catch (e: Exception) {
                    // The debrid answers say more than an engine error does; keep them.
                }
            }
            throw chooseResolveFailure(failures, selection)
        }
        throw ResolveFailure("provider-failure", AttemptStage.Provider)
    }

    /** Mirrors PC use-auto-retry.ts: identity stays atomic; addon labels never fill its gaps. */
    suspend fun retryExact(stream: Stream, debrid: DebridAccount?, addonId: String?, accounts: List<DebridAccount>, settings: AppSettings = AppSettings()): Ready {
        val selection = exactSelection(stream)
        val identity = requireNotNull(selection.file)
        val hash = identity.infoHash?.takeIf { it.isNotBlank() }
        return resolve(stream.copy(url = null, infoHash = hash ?: stream.infoHash), debrid, addonId, accounts, selection, settings)
    }

    internal fun exactSelection(stream: Stream): StreamSelection {
        val identity = stream.fileIdentity ?: throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
        val hash = identity.infoHash?.trim()?.takeIf { it.isNotEmpty() }
        if (stream.library == null && hash == null) throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
        if (hash != null && !stream.infoHash.isNullOrBlank() && !hash.equals(stream.infoHash, true)) throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
        if (identity.path() == null && identity.providerFileId.isNullOrBlank()) throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
        return StreamSelection.exact(identity)
    }

    /**
     * The best stream that actually opens: tries the top few playable ones in rank
     * order, so one uncached torrent doesn't stop auto-play.
     */
    suspend fun best(ranked: List<RankedStream>, debrid: DebridAccount?, attempts: Int = 3, accounts: List<DebridAccount> = listOfNotNull(debrid), addons: List<Addon> = ranked.map { it.addon }.distinct(), preferred: SourceRef? = null, videoId: String? = preferred?.videoId, settings: AppSettings = AppSettings()): Ready? {
        val localTorrent = TorrentEngine.canPlay(settings)
        // Picker sorting changes the rows, never the remembered first choice for automatic play.
        val alive = ranked.filterNot { app.harbor.android.player.DeadSources.has(it.stream) }.ifEmpty { ranked }
        val candidates = autoCandidates(alive, preferred, debrid != null || accounts.isNotEmpty(), videoId, localTorrent)
        val failures = mutableListOf<ResolveFailure>()
        for (candidate in candidates.filter { it.stream.playable(debrid != null || accounts.isNotEmpty(), localTorrent) }.take(attempts)) {
            // Cancelled (you picked another source meanwhile): stop, rather than open the next candidate too.
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            runCatching { resolve(candidate.stream, debrid, candidate.addon.manifest.id, accounts, candidate.selection, settings) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it else failures += providerFailure(it as Exception) }
                .getOrNull()?.let { ready -> return redirected(ready, addons).copy(auto = true) }
        }
        if (failures.isNotEmpty()) throw chooseResolveFailure(failures, candidates.firstOrNull()?.selection ?: StreamSelection.forVideo(null, videoId))
        return null
    }

    /**
     * PC's playback redirect step (playback-redirect.ts), for every source that opens: picked by hand,
     * from the player's source list or by a stall switch, not only automatic play. An addon link that
     * redirects to the file is swapped for the file's own link, which seeks faster.
     */
    suspend fun redirected(ready: Ready, addons: List<Addon>): Ready =
        ready.copy(url = PlaybackRedirect.resolve(ready.url, ready.stream.behaviorHints?.proxyHeaders?.request.orEmpty(), addons))

    internal fun autoCandidates(ranked: List<RankedStream>, preferred: SourceRef?, debrid: Boolean, videoId: String? = preferred?.videoId, localTorrent: Boolean = false): List<RankedStream> =
        if (preferred == null) ranked else preferRemembered(ranked, preferred, debrid, videoId, localTorrent)
}
