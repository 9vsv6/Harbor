package app.harbor.android.data

import android.content.Context
import app.harbor.android.perf.Perf

/**
 * Whether a source suits this TV: no taller than its screen, and no heavier than its connection
 * has been seen to carry. A 4K remux on a 1080p box over Wi-Fi can't be shown in 4K and can't
 * arrive fast enough either: it plays a few seconds, stalls, and plays a few more.
 */
object StreamFit {
    /** The tallest picture this TV's screen can show (1080 on a Full HD panel); 0 until known. */
    @Volatile var screenHeight: Int = 0
        private set

    /** What playback has measured this connection carrying, in bits a second; 0 until measured. */
    @Volatile var networkBps: Long = 0L
        private set

    /** Playback stalled at [networkBps]: the connection's real limit, not only the most a light file asked of it. */
    @Volatile var networkLimited: Boolean = false
        private set

    /** The screen shows HDR10, and Dolby Vision, by itself. */
    @Volatile var screenHdr: Boolean = false
        private set
    @Volatile var screenDolbyVision: Boolean = false
        private set

    /**
     * A TV box with little memory or a 32-bit system (a 1.5 GB Realtek TV, say). Its decoder may
     * claim 4K, but a 4K HDR remux froze the whole box until its watchdog rebooted it.
     */
    @Volatile var constrainedTv: Boolean = false
        private set

    /**
     * This TV has no AV1 decoder chip: 1080p AV1 then plays at a third of its speed on the processor
     * alone. Such sources go after the ones the TV can decode, and are never picked by themselves.
     */
    @Volatile var av1InSoftware: Boolean = false
        private set

    /** "Put first: Best quality" in Settings: you asked for 4K and HDR first, so no warning either. */
    @Volatile var allowHeavy: Boolean = false

    private const val PREFS = "harbor_stream_fit"
    private var prefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        val app = context.applicationContext
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // A reading under the floor came from a paused or idle stretch, not the connection: forget it.
        networkBps = (prefs?.getLong("networkBps", 0L) ?: 0L).takeIf { it >= FLOOR } ?: 0L
        networkLimited = networkBps > 0 && prefs?.getBoolean("networkLimited", false) == true
        screenHeight = runCatching {
            val display = app.getSystemService(android.hardware.display.DisplayManager::class.java)
                .getDisplay(android.view.Display.DEFAULT_DISPLAY)
            @Suppress("DEPRECATION")
            val hdr = display.hdrCapabilities?.supportedHdrTypes
            screenHdr = hdr?.contains(android.view.Display.HdrCapabilities.HDR_TYPE_HDR10) == true
            screenDolbyVision = hdr?.contains(android.view.Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) == true
            // The best mode the screen offers, not the one the menus run in (a 4K TV often draws its UI at 1080p).
            display.supportedModes.maxOf { minOf(it.physicalWidth, it.physicalHeight) }
        }.getOrDefault(0)
        constrainedTv = Perf.isTv && runCatching {
            val am = app.getSystemService(android.app.ActivityManager::class.java)
            am.isLowRamDevice || !android.os.Process.is64Bit()
        }.getOrDefault(false)
        av1InSoftware = constrainedTv && runCatching {
            android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.none { codec ->
                !codec.isEncoder && !codec.name.startsWith("OMX.google.", true) && !codec.name.startsWith("c2.android.", true) &&
                    codec.supportedTypes.any { it.equals("video/av01", true) }
            }
        }.getOrDefault(false)
    }

    /**
     * False for a source this TV can only decode in slow motion: AV1 (see [av1InSoftware]) and 10-bit H.264,
     * which no TV chip plays. Up to 720p the processor keeps up: measured at full speed on a 1.5 GB Realtek
     * TV, where 1080p dropped half its frames.
     */
    fun decodes(stream: Stream): Boolean {
        if (!constrainedTv) return true
        val t = Ranking.traits(stream)
        return t.resolution in 1..720 || !(av1InSoftware && t.av1 || t.tenBitH264)
    }

    /**
     * Why this source may be too much for this TV (4K, Dolby Vision or HDR on a weak box); null when it's fine.
     * Nothing is blocked: the player warns as one starts, and moves to one by itself only after the rest.
     */
    fun tooHeavy(stream: Stream): String? {
        if (!decodes(stream)) return "This TV has no decoder for ${if (Ranking.traits(stream).av1) "AV1" else "10-bit H.264"}, so this source will stutter. Pick another 1080p one, or a 720p one."
        if (!constrainedTv || allowHeavy) return null
        val t = Ranking.traits(stream)
        val what = when {
            t.resolution > 1080 -> "4K"
            t.dolbyVision -> "Dolby Vision"
            t.hdr -> "HDR"
            else -> return null
        }
        return "$what on this TV: if it stutters or the TV freezes, pick a 1080p source."
    }

    /** For a switch Harbor makes by itself: what this TV plays comfortably first, otherwise in the same order. */
    fun <T> comfortableFirst(sources: List<T>, stream: (T) -> Stream): List<T> =
        if (!constrainedTv) sources else sources.sortedBy { tooHeavy(stream(it)) != null }

    /** Media3's measured throughput after a stretch of playback; kept for the next source list. */
    fun remember(bitsPerSecond: Long, stalled: Boolean = false) {
        if (bitsPerSecond <= 0) return
        // A light file only arrives as fast as it's needed, so a lower reading means nothing unless
        // playback actually stalled: then it's the connection's real limit.
        if (!stalled && (bitsPerSecond <= networkBps || bitsPerSecond < FLOOR)) return
        networkBps = bitsPerSecond
        networkLimited = stalled
        prefs?.edit()?.putLong("networkBps", bitsPerSecond)?.putBoolean("networkLimited", stalled)?.apply()
    }

    /** For tests: a screen and a connection without a device. */
    internal fun setForTest(screen: Int, bps: Long, constrained: Boolean = false, softwareAv1: Boolean = false) {
        screenHeight = screen; networkBps = bps; constrainedTv = constrained; av1InSoftware = softwareAv1
    }

    private val duration = Regex("""(\d{1,2})\s*h\s*[:\s]?\s*(\d{1,2})\s*m""", RegexOption.IGNORE_CASE)

    /** The source's average bitrate in bits a second, from its size and running time; null if unknown. */
    fun bitrate(stream: Stream, type: String): Long? {
        val size = Ranking.traits(stream).sizeBytes ?: return null
        val text = listOfNotNull(stream.name, stream.title, stream.description).joinToString("\n")
        val seconds = duration.find(text)?.let { it.groupValues[1].toLong() * 3600 + it.groupValues[2].toLong() * 60 }
            ?.takeIf { it >= 600 }
            // Unlabelled: a typical film or episode. Season packs give a size for many episodes, so no guess.
            ?: if (type == "movie") 7_200L else return null
        return size * 8 / seconds
    }

    private const val FLOOR = 2_000_000L

    /** True when this TV's screen can show the source at its size (no 4K on a Full HD panel). */
    fun fitsScreen(stream: Stream): Boolean = !(screenHeight in 1..1100 && Ranking.traits(stream).resolution >= 1440)

    /** True when the connection has been seen to carry the source. Unknowns count as fitting. */
    fun fitsNetwork(stream: Stream, type: String): Boolean {
        val needs = bitrate(stream, type) ?: return true
        return networkBps <= 0 || needs <= networkBps
    }

    /** True when this TV can show the source at its size and get it fast enough. Unknowns count as fitting. */
    fun fits(stream: Stream, type: String): Boolean = fitsScreen(stream) && fitsNetwork(stream, type)
}
