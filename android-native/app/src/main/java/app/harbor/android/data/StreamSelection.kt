package app.harbor.android.data

import kotlinx.serialization.Serializable
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max

@Serializable
data class FileIdentity(
    val infoHash: String? = null,
    val provider: DebridService? = null,
    val providerFileId: String? = null,
    val torrentPath: String? = null,
    val sizeBytes: Long? = null,
    val name: String? = null,
) {
    fun path(): String? = FileSelection.normalizedPath(torrentPath) ?: FileSelection.normalizedPath(name)
}

enum class IdentityMatch { Match, Mismatch, Unknown }
enum class SelectionScope { Title, Episode, File }
data class StreamSelection(val scope: SelectionScope = SelectionScope.Title, val series: Boolean = false, val expected: EpisodeSpan? = null, val file: FileIdentity? = null, val alternateEpisodes: List<EpisodeSpan> = emptyList(),
    /** The episode's number across the whole show, for files that name no season ("Show - 133"). */
    val absolute: Int? = null,
) {
    fun episodeMatch(path: String): IdentityMatch {
        val matches = (listOfNotNull(expected) + alternateEpisodes).map { EpisodeSpans.match(path, it) }
        return when {
            IdentityMatch.Match in matches -> IdentityMatch.Match
            IdentityMatch.Mismatch in matches -> IdentityMatch.Mismatch
            else -> IdentityMatch.Unknown
        }
    }
    companion object {
        fun forVideo(type: String?, videoId: String?): StreamSelection {
            val parts = videoId.orEmpty().split(':')
            val series = type == "series" || type == "anime" || (type == null && parts.size >= 3)
            val episode = parts.lastOrNull()?.toIntOrNull()
            val season = parts.getOrNull(parts.size - 2)?.toIntOrNull()
            val expected = if (series && season != null && episode != null) EpisodeSpan(season, episode) else null
            return StreamSelection(if (series) SelectionScope.Episode else SelectionScope.Title, series, expected)
        }
        fun exact(file: FileIdentity) = StreamSelection(SelectionScope.File, file = file)
    }
}

data class SelectionFile(val id: String?, val path: String, val size: Long)

/** Mirrors PC src/lib/streams/selection.ts and episode-file.ts; evidence must agree. */
object FileSelection {
    fun normalizedPath(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }?.let {
        Normalizer.normalize(it, Normalizer.Form.NFC).replace('\\', '/').removePrefix("./").trim('/').replace(Regex("/+"), "/")
    }?.takeIf { it.isNotEmpty() }

    fun compare(requested: FileIdentity, candidate: FileIdentity, paths: List<String> = emptyList()): IdentityMatch {
        val aHash = requested.infoHash?.trim()?.takeIf { it.isNotEmpty() }
        val bHash = candidate.infoHash?.trim()?.takeIf { it.isNotEmpty() }
        if (aHash != null && bHash != null && !aHash.equals(bHash, true)) return IdentityMatch.Mismatch
        val aSize = requested.sizeBytes?.takeIf { it > 0 }
        val bSize = candidate.sizeBytes?.takeIf { it > 0 }
        if (aSize != null && bSize != null && abs(aSize.toDouble() - bSize) > max(aSize, bSize) * 0.01) return IdentityMatch.Mismatch
        var matched = false
        val aId = requested.providerFileId?.trim()?.takeIf { it.isNotEmpty() }
        val bId = candidate.providerFileId?.trim()?.takeIf { it.isNotEmpty() }
        if (requested.provider != null && requested.provider == candidate.provider && aId != null && bId != null) {
            if (aId != bId) return IdentityMatch.Mismatch
            matched = true
        }
        val a = requested.path()
        val b = candidate.path()
        if (a != null && b != null) {
            if (a == b) matched = true
            else {
                if (a.substringAfterLast('/') != b.substringAfterLast('/') || ('/' in a) == ('/' in b)) return IdentityMatch.Mismatch
                if ('/' !in a || paths.count { normalizedPath(it)?.substringAfterLast('/') == b } == 1) matched = true
            }
        }
        return if (matched) IdentityMatch.Match else IdentityMatch.Unknown
    }

    fun video(path: String): Boolean = Regex("""\.(mkv|mp4|avi|mov|m4v|webm|ts|flv|wmv|m2ts|mpg|mpeg|ogv|3gp)(?:[?#]|$)""", RegexOption.IGNORE_CASE).containsMatchIn(path)

    fun pick(files: List<SelectionFile>, index: Int?, declaredName: String?, selection: StreamSelection, provider: DebridService?, hash: String?): SelectionFile {
        val videos = files.filter { video(it.path) }
        if (selection.scope == SelectionScope.File) {
            val wanted = selection.file ?: throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
            return videos.filter { compare(wanted, FileIdentity(hash, provider, it.id, it.path, it.size), files.map { f -> f.path }) == IdentityMatch.Match }
                .singleOrNull() ?: throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
        }
        val name = normalizedPath(declaredName)
        val named = if (name == null) null else files.filter { f -> normalizedPath(f.path)?.let { it == name || it.endsWith("/$name") || name.endsWith("/$it") } == true }.singleOrNull()
        val indexed = named ?: index?.takeIf { name == null || !selection.series }?.let(files::getOrNull)
        val expected = selection.expected
        if (!selection.series) return indexed ?: videos.maxByOrNull { it.size } ?: throw ResolveFailure("no-video-file", AttemptStage.Select)
        if (expected == null) throw ResolveFailure("episode-unconfirmed", AttemptStage.Select)
        if (indexed != null && indexed in videos && selection.episodeMatch(indexed.path) == IdentityMatch.Match) return indexed
        videos.firstOrNull { selection.episodeMatch(it.path) == IdentityMatch.Match }?.let { return it }
        val unnumbered = videos.size == 1 || videos.all { selection.episodeMatch(it.path) == IdentityMatch.Unknown }
        if (unnumbered) {
            (indexed?.takeIf { it in videos } ?: videos.singleOrNull())?.takeIf { selection.episodeMatch(it.path) == IdentityMatch.Unknown }?.let { return it }
        }
        // Two files with the number (two qualities, say) are as good as each other; the bigger one is the episode, not a sample.
        selection.absolute?.let { number ->
            videos.filter { selection.episodeMatch(it.path) == IdentityMatch.Unknown && EpisodeSpans.showNumber(it.path) == number }.maxByOrNull { it.size }?.let { return it }
        }
        throw ResolveFailure("episode-unconfirmed", AttemptStage.Select)
    }
}

enum class AttemptStage { Select, Provider, Link, Validate }
class ResolveFailure(val code: String, val stage: AttemptStage, val providerCode: String? = null, message: String = messageFor(code)) : Exception(message) {
    companion object {
        fun messageFor(code: String): String = app.harbor.android.i18n.I18n.tr(when (code) {
            "episode-unconfirmed" -> "Harbor couldn't find this episode's file in this source. Pick another source."
            "exact-file-unavailable" -> "Your debrid couldn't serve the selected file from this source. Pick another source."
            "no-video-file" -> "No video file found."
            "not-cached" -> "This source is not cached. Try another source."
            "link-failure" -> "Your debrid couldn't produce a playable link for this file. Pick a different source or try again."
            "rate-limited" -> "The debrid service is rate-limiting us. Try again in a moment."
            "unauthorized" -> "Your debrid key was rejected. Check it in Settings."
            "not-premium" -> "Your debrid subscription has expired."
            "traffic-limit" -> "Your debrid download limit has been reached. Try again later or use another service."
            "stub-or-error-video" -> "This source returned a placeholder or error video."
            else -> "Your debrid had a problem with this torrent. Pick a different source or try again."
        })
    }
}

/** Mirrors PC src/lib/streams/resolve.ts chooseResolveFailure; stage outranks recency. */
fun chooseResolveFailure(failures: List<ResolveFailure>, selection: StreamSelection): ResolveFailure {
    failures.firstOrNull { it.stage == AttemptStage.Validate && it.code == "stub-or-error-video" }?.let { return it }
    val actionable = setOf("unauthorized", "rate-limited", "not-premium", "traffic-limit")
    val links = failures.filter { it.stage == AttemptStage.Link }
    links.firstOrNull { it.providerCode !in actionable }?.let { return ResolveFailure("link-failure", AttemptStage.Link) }
    links.firstOrNull()?.let { return ResolveFailure(it.providerCode ?: it.code, AttemptStage.Link) }
    if (selection.scope == SelectionScope.File && failures.any { it.stage == AttemptStage.Select }) return ResolveFailure("exact-file-unavailable", AttemptStage.Select)
    if (selection.series && failures.any { it.code == "episode-unconfirmed" }) return ResolveFailure("episode-unconfirmed", AttemptStage.Select)
    failures.lastOrNull { it.stage == AttemptStage.Provider && it.code in actionable }?.let { return it }
    val providers = failures.filter { it.stage == AttemptStage.Provider }
    return providers.firstOrNull()?.takeIf { providers.map { f -> f.code }.distinct().size == 1 } ?: ResolveFailure("provider-failure", AttemptStage.Provider)
}


data class ResolvedFile(val url: String, val identity: FileIdentity)

internal fun verifyTorrentHash(requested: String, observed: String?) {
    if (!observed.isNullOrBlank() && !requested.trim().equals(observed.trim(), true)) {
        throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
    }
}

internal fun providerFailure(error: Exception): ResolveFailure = when (error) {
    is ResolveFailure -> error
    is Debrid.NotCached -> ResolveFailure("not-cached", AttemptStage.Provider)
    is Net.HttpError -> ResolveFailure(when (error.code) {
        401, 403 -> if (Regex("subscription|premium", RegexOption.IGNORE_CASE).containsMatchIn(error.body)) "not-premium" else "unauthorized"
        402 -> "not-premium"
        509 -> "traffic-limit"
        429 -> "rate-limited"
        else -> "provider-failure"
    }, AttemptStage.Provider)
    else -> ResolveFailure("provider-failure", AttemptStage.Provider)
}

/** Mirrors PC src/lib/debrid provider error mappings; never display a provider's raw response. */
internal fun providerApiFailure(code: String?): Nothing {
    val normalized = code.orEmpty().lowercase(java.util.Locale.ROOT)
    throw ResolveFailure(when {
        "premium" in normalized || "subscription" in normalized -> "not-premium"
        "auth" in normalized || "token" in normalized || "api_key" in normalized || "apikey" in normalized -> "unauthorized"
        Regex("""(?:^|[^a-z])rate(?:[^a-z]|$)|ratelimit|too[_ ]many""").containsMatchIn(normalized) -> "rate-limited"
        "traffic" in normalized || "quota" in normalized || "limit_reached" in normalized -> "traffic-limit"
        else -> "provider-failure"
    }, AttemptStage.Provider)
}
