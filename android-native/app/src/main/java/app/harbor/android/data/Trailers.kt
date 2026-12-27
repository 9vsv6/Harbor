package app.harbor.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.StreamInfo

/**
 * Harbor's trailers (src/lib/trailer.ts, which asks yt-dlp): a YouTube trailer as a direct
 * video URL the app can play muted in a hero, through NewPipeExtractor.
 */
data class TrailerVideo(val youtubeId: String, val title: String, val type: String = "Trailer", val season: Int? = null, val official: Boolean = false)
data class TrailerStream(val video: String, val audio: String? = null, val videoMime: String? = null, val audioMime: String? = null)

object Trailers {
    @Volatile private var ready = false

    /** Its own client: YouTube sets cookies along its redirects, and they must come back. */
    private val client by lazy {
        val jar = object : okhttp3.CookieJar {
            private val store = mutableMapOf<String, MutableMap<String, okhttp3.Cookie>>()
            override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
                synchronized(store) { cookies.forEach { store.getOrPut(it.domain) { mutableMapOf() }[it.name] = it } }
            }
            override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> =
                synchronized(store) { store.filterKeys { url.host.endsWith(it) }.values.flatMap { it.values } }
        }
        okhttp3.OkHttpClient.Builder().cookieJar(jar)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build()
    }

    private object OkDownloader : Downloader() {
        override fun execute(request: org.schabi.newpipe.extractor.downloader.Request): Response {
            val body = request.dataToSend()?.toRequestBody()
            val builder = Request.Builder().url(request.url()).method(request.httpMethod(), body)
            request.headers().forEach { (name, values) -> builder.removeHeader(name); values.forEach { builder.addHeader(name, it) } }
            // YouTube's consent page otherwise redirects in a loop.
            if (request.url().contains("youtube.com")) {
                val existing = request.headers()["Cookie"]?.joinToString("; ").orEmpty()
                builder.header("Cookie", listOf(existing, "SOCS=CAE=; CONSENT=YES+").filter { it.isNotBlank() }.joinToString("; "))
            }
            if (request.headers()["User-Agent"].isNullOrEmpty()) {
                builder.header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0")
            }
            client.newCall(builder.build()).execute().use { r ->
                return Response(r.code, r.message, r.headers.toMultimap(), r.body?.string(), r.request.url.toString())
            }
        }
    }

    private fun init() {
        if (ready) return
        synchronized(this) {
            if (!ready) {
                NewPipe.init(OkDownloader)
                ready = true
            }
        }
    }

    private val idCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** The YouTube trailer id for a title: TMDB's videos with a key, else the addon's (Cinemeta) trailers. */
    suspend fun youtubeId(meta: Meta, tmdbKey: String?, metaAddons: List<Addon>): String? {
        idCache[meta.id]?.let { return it }
        meta.trailerYouTube?.let { idCache[meta.id] = it; return it }
        val found = runCatching {
            if (tmdbKey != null) Tmdb.trailerKey(tmdbKey, meta)?.let { return@runCatching it }
            if (meta.id.startsWith("tt")) AddonClient.meta(metaAddons, meta.type, meta.id)?.trailerYouTube else null
        }.getOrNull()
        if (found != null) idCache[meta.id] = found
        return found
    }

    private val playableCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, TrailerStream>>()

    fun invalidate(id: String, height: Int) { playableCache.remove("$id@$height") }

    suspend fun playable(id: String, height: Int = 720): TrailerStream? = withContext(Dispatchers.IO) {
        val key = "$id@$height"
        // One at a time: a press while the button's own preparation runs takes that answer instead of asking again.
        extracting.withLock {
        playableCache[key]?.takeIf { System.currentTimeMillis() - it.first < 300_000 }?.let { return@withContext it.second }
        val found = runCatching {
            init()
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$id")
            val muxed = info.videoStreams.filter { !it.isVideoOnly && it.content.isNotBlank() }
            val videos = (muxed + info.videoOnlyStreams.filter { it.content.isNotBlank() }).sortedWith(
                lightest(height, hardware = ::hardware) { Format(it.height, it.fps, it.codec) })
            val audio = info.audioStreams.filter { it.content.isNotBlank() }.maxByOrNull { it.averageBitrate }
            val video = videos.firstOrNull { !it.isVideoOnly || audio != null } ?: return@runCatching null
            TrailerStream(video.content, if (video.isVideoOnly) audio?.content else null,
                if (video.deliveryMethod.toString() == "HLS") androidx.media3.common.MimeTypes.APPLICATION_M3U8 else null,
                if (audio?.deliveryMethod.toString() == "HLS") androidx.media3.common.MimeTypes.APPLICATION_M3U8 else null)
        }.getOrNull()
        if (found != null) playableCache[key] = System.currentTimeMillis() to found
        found
        }
    }

    private val extracting = kotlinx.coroutines.sync.Mutex()

    /** The height "Trailer quality" asks for. */
    fun height(quality: String): Int = when (quality) { "360p" -> 360; "1080p", "best" -> 1080; else -> 720 }

    /** Looks the trailer up ahead (its button has the ring), so a press starts it at once. */
    suspend fun prepare(meta: Meta, key: String?, addons: List<Addon>, season: Int?, height: Int) {
        candidates(meta, key, addons, season).firstOrNull()?.let { playable(it.youtubeId, height) }
    }

    internal data class Format(val height: Int, val fps: Int, val codec: String?)

    /**
     * The format that plays smoothest: one this device's video chip decodes, nearest the height asked for,
     * at 30 frames rather than 60, H.264 before VP9 before AV1. A slow box decoding AV1 in software stutters.
     */
    internal fun <T> lightest(height: Int, hardware: (String) -> Boolean, of: (T) -> Format): Comparator<T> =
        compareBy<T> { if (mimeOf(of(it).codec)?.let(hardware) != false) 0 else 1 }
            .thenBy { kotlin.math.abs(of(it).height - height) }
            .thenBy { if (of(it).fps > 30) 1 else 0 }
            .thenBy { when (mimeOf(of(it).codec)) { "video/avc", null -> 0; "video/x-vnd.on2.vp9" -> 1; else -> 2 } }

    private fun mimeOf(codec: String?): String? = when {
        codec == null -> null
        codec.startsWith("avc") -> "video/avc"
        codec.startsWith("vp9") || codec.startsWith("vp09") -> "video/x-vnd.on2.vp9"
        codec.startsWith("av01") -> "video/av01"
        else -> null
    }

    private val hardwareDecoders = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun hardware(mime: String): Boolean = hardwareDecoders.getOrPut(mime) {
        runCatching { androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(mime, false, false).any { it.hardwareAccelerated } }.getOrDefault(mime == "video/avc")
    }

    /** A trailer is two minutes: a short buffer starts sooner and takes little memory. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun loadControl(): androidx.media3.exoplayer.LoadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
        .setBufferDurationsMs(12_000, 24_000, 1_000, 2_500)
        .setTargetBufferBytes(16 * 1024 * 1024)
        .build()

    /** The live stream behind a channel's page or a video's, or null when it isn't live. Throws when YouTube can't be read. */
    suspend fun liveStream(page: String, videoId: String?): String? = withContext(Dispatchers.IO) {
        init()
        val id = videoId ?: LIVE_VIDEO.find(NewPipe.getDownloader().get(page).responseBody())?.groupValues?.get(1) ?: return@withContext null
        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$id")
        if (info.streamType != org.schabi.newpipe.extractor.stream.StreamType.LIVE_STREAM) return@withContext null
        info.hlsUrl?.takeIf { it.isNotBlank() } ?: throw java.io.IOException("No live stream")
    }

    /** A channel's /live page names the video that's on as its own address. */
    private val LIVE_VIDEO = Regex("rel=\"canonical\" href=\"https://www\\.youtube\\.com/watch\\?v=([A-Za-z0-9_-]{11})\"")

    suspend fun stream(youtubeId: String, height: Int = 720): String? = withContext(Dispatchers.IO) {
        // Existing single-URL consumers need a muxed stream, not silent video-only content.
        runCatching {
            init()
            StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$youtubeId").videoStreams
                .filter { !it.isVideoOnly && it.content.isNotBlank() }.minByOrNull { kotlin.math.abs(it.height - height) }?.content
        }.getOrNull()
    }

    private val candidateCache = java.util.concurrent.ConcurrentHashMap<String, List<TrailerVideo>>()

    suspend fun candidates(meta: Meta, key: String?, addons: List<Addon>, season: Int? = null): List<TrailerVideo> {
        val known = "${meta.id}|$season|${key != null}"
        return candidateCache[known] ?: lookUp(meta, key, addons, season).also { if (it.isNotEmpty()) { if (candidateCache.size > 60) candidateCache.clear(); candidateCache[known] = it } }
    }

    private suspend fun lookUp(meta: Meta, key: String?, addons: List<Addon>, season: Int?): List<TrailerVideo> {
        val local = (meta.trailers as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { element ->
            val o = element as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            val id = o.string("source") ?: o.string("ytId") ?: return@mapNotNull null
            id.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }?.let { TrailerVideo(it, o.string("name") ?: meta.name, o.string("type") ?: "Trailer") }
        }
        val title = key?.let { runCatching { Tmdb.trailerVideos(it, meta) }.getOrDefault(emptyList()) }.orEmpty()
        val seasons = if (season != null && key != null) runCatching { Tmdb.trailerVideos(key, meta, season) }.getOrDefault(emptyList()) else emptyList()
        val fallback = if (local.isEmpty() && title.isEmpty()) youtubeId(meta, key, addons)?.let { listOf(TrailerVideo(it, meta.name)) }.orEmpty() else emptyList()
        return (seasons + title + local + fallback).distinctBy { it.youtubeId }
    }
}
