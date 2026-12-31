package app.harbor.android.player

import app.harbor.android.data.AppSettings
import java.util.Locale

/*
 * The tools of Harbor's Android release (src/lib/player-chrome.ts and components/player), as this
 * player's own: what they are, where each one sits, and the sums behind them. The buttons are in
 * PlayerToolsUi.kt; screenshots, GIFs and clips in PlayerCaptures.kt.
 */

/** Where a tool's button is: on a bar, or in the "Player tools" panel. */
enum class ToolPlace(val id: String, val label: String) {
    Top("top", "Top bar"),
    Bottom("bottom", "Bottom bar"),
    More("more", "Player tools"),
}

/**
 * In the order they stand on a bar: the release's own phone layout (player-chrome.ts, phonePlayerLayout).
 * The bar has the menus every video needs; the rest is in the panel. [id] is what the settings keep.
 */
enum class PlayerTool(val id: String, val label: String, val home: ToolPlace) {
    Edit("edit-layout", "Edit player layout", ToolPlace.More),
    Stats("stats", "Show stats", ToolPlace.More),
    Screenshot("screenshot", "Screenshot", ToolPlace.More),
    Gif("gif-record", "Record GIF", ToolPlace.More),
    Clip("clip-record", "Save video clip", ToolPlace.More),
    Pip("pip", "Picture in picture", ToolPlace.More),
    Volume("volume", "Volume", ToolPlace.More),
    Sources("pick-another", "Sources", ToolPlace.Bottom),
    Audio("audio", "Audio tracks", ToolPlace.Bottom),
    Subtitles("subtitles", "Subtitles", ToolPlace.Bottom),
    Chapters("chapter-menu", "Chapters", ToolPlace.More),
    Shape("aspect-menu", "Picture", ToolPlace.More),
    Speed("speed", "Speed", ToolPlace.Bottom),
    AutoSkip("skip-toggle", "Auto-skip", ToolPlace.More),
    Loop("ab-loop", "A-B loop", ToolPlace.More),
    Lock("screen-lock", "Lock controls", ToolPlace.More),
    Reload("reload-source", "Reload source", ToolPlace.More),
    Cast("cast", "Cast to device", ToolPlace.More),
    Shaders("shader-menu", "Anime4K", ToolPlace.More),
    Processing("processing", "Video processing", ToolPlace.More),
    Queue("queue", "Queue", ToolPlace.More),
    Jump("jump", "Jump to", ToolPlace.More),
    Sleep("sleep", "Sleep timer", ToolPlace.More),
    Dials("picture-dials", "Picture adjustments", ToolPlace.More),
}

internal object ToolLayout {
    /** Where [tool] is: where you put it, else its usual place (the older button switches still count). */
    fun placeOf(tool: PlayerTool, settings: AppSettings): ToolPlace =
        settings.playerToolPlaces[tool.id]?.let { id -> ToolPlace.entries.firstOrNull { it.id == id } } ?: when {
            tool == PlayerTool.Lock && settings.screenLock -> ToolPlace.Top
            tool == PlayerTool.Chapters && settings.chapterMenu -> ToolPlace.Bottom
            else -> tool.home
        }

    fun at(place: ToolPlace, settings: AppSettings): List<PlayerTool> = PlayerTool.entries.filter { placeOf(it, settings) == place }
        // What you pinned comes after the menus that are always there.
        .sortedBy { pinned(it, settings) }

    fun moved(tool: PlayerTool, place: ToolPlace, settings: AppSettings): AppSettings =
        settings.withPlayerTools { it.copy(playerToolPlaces = it.playerToolPlaces + (tool.id to place.id)) }

    /** Back to its usual place, for the older switches in Settings: the last one you touched decides. */
    fun unmoved(tool: PlayerTool, settings: AppSettings): AppSettings =
        settings.withPlayerTools { it.copy(playerToolPlaces = it.playerToolPlaces - tool.id) }

    /** On the bar without being pinned (phoneCore). */
    private val core = setOf(PlayerTool.Sources, PlayerTool.Audio, PlayerTool.Subtitles, PlayerTool.Speed)

    /** With the core menus and the panel's own button, more than this crowds an upright bar. */
    private const val PINS = 2

    /** The panel's order (phonePanelTools), then the tools only this player has. */
    private val panelOrder = listOf(
        PlayerTool.Cast, PlayerTool.Volume, PlayerTool.AutoSkip, PlayerTool.Shaders, PlayerTool.Processing, PlayerTool.Pip, PlayerTool.Screenshot,
        PlayerTool.Clip, PlayerTool.Gif, PlayerTool.Stats, PlayerTool.Edit, PlayerTool.Shape, PlayerTool.Chapters, PlayerTool.Loop, PlayerTool.Lock, PlayerTool.Reload,
    )

    fun pinned(tool: PlayerTool, settings: AppSettings): Boolean = tool !in core && placeOf(tool, settings) == ToolPlace.Bottom

    /** What the panel shows: everything that isn't on a bar, and what you pinned from it. */
    fun panel(settings: AppSettings): List<PlayerTool> = PlayerTool.entries
        .filter { placeOf(it, settings) == ToolPlace.More || pinned(it, settings) }
        .sortedBy { tool -> panelOrder.indexOf(tool).let { if (it < 0) panelOrder.size else it } }

    /** Puts [tool] on the bar or back in the panel; null when the bar has no room for it. */
    fun togglePin(tool: PlayerTool, settings: AppSettings): AppSettings? = when {
        placeOf(tool, settings) == ToolPlace.Bottom -> moved(tool, ToolPlace.More, settings)
        tool !in core && PlayerTool.entries.count { pinned(it, settings) } >= PINS -> null
        else -> moved(tool, ToolPlace.Bottom, settings)
    }

    /** Something stands beside or under the title. */
    fun topRow(settings: AppSettings): Boolean = settings.playerClock || at(ToolPlace.Top, settings).isNotEmpty()

    fun reset(settings: AppSettings): AppSettings = settings.withPlayerTools { it.copy(playerToolPlaces = emptyMap()) }
}

/** A part of the video that plays over and over, from [a] to [b] (null while not chosen). */
data class AbLoop(val a: Long? = null, val b: Long? = null) {
    val active: Boolean get() = a != null && b != null

    /** A new start; an end that is no longer after it goes. */
    fun from(positionMs: Long) = AbLoop(positionMs, b?.takeIf { it > positionMs })

    /** A new end, which needs a start before it. The file's last moment would end the video instead of looping. */
    fun to(positionMs: Long, durationMs: Long): AbLoop {
        val start = a ?: return this
        val end = if (durationMs > 0) positionMs.coerceAtMost(durationMs - END_MARGIN_MS) else positionMs
        return if (end > start) copy(b = end) else this
    }

    /** Where playback goes from [positionMs]: back to the start once the end is reached, else null. */
    fun backFrom(positionMs: Long): Long? = if (a != null && b != null && positionMs >= b - 50) a else null

    private companion object { const val END_MARGIN_MS = 750L }
}

/** "4K", "1080p"… from the picture's own size (resolution-label.ts), which a source's name can get wrong. */
internal fun resolutionLabel(width: Int, height: Int): String? {
    if (width <= 0 && height <= 0) return null
    val frames = listOf(Triple("4K", 3840, 2160), Triple("1440p", 2560, 1440), Triple("1080p", 1920, 1080), Triple("720p", 1280, 720), Triple("480p", 854, 480))
    // Either side is enough: films are cut shorter than 16:9, old shows narrower.
    return frames.firstOrNull { (_, w, h) -> width >= w * 0.95 || height >= h * 0.95 }?.first ?: "SD"
}

/** "HDR", "HDR10+" or "DV" from the picture's transfer curve; the source's text says which kind, and stands in until the curve is known. */
internal fun hdrLabel(transfer: String?, vararg texts: String?): String? {
    if (!transfer.isNullOrBlank() && transfer != "pq" && transfer != "hlg") return null
    val text = texts.filterNotNull().joinToString(" ").lowercase(Locale.ROOT)
    return when {
        DOLBY_VISION.containsMatchIn(text) -> "DV"
        "hdr10+" in text || "hdr10plus" in text -> "HDR10+"
        transfer == "pq" || transfer == "hlg" || HDR.containsMatchIn(text) -> "HDR"
        else -> null
    }
}

private val DOLBY_VISION = Regex("""\b(?:dolby[ ._-]?vision|dovi|dv)\b""")
private val HDR = Regex("""\bhdr(?:10)?\b""")

internal fun bitrateLabel(bitsPerSecond: Double): String =
    if (bitsPerSecond >= 1_000_000) "%.1f Mbps".format(Locale.ROOT, bitsPerSecond / 1_000_000) else "${Math.round(bitsPerSecond / 1000)} kbps"

/** The volume slider rests on 100% when it is close, so past-full is a choice. */
internal fun snappedVolume(level: Float): Float = if (level in 0.96f..1.04f) 1f else level

/** The start, every tenth, and just before the end, as the release's jump keys (0 to 9). */
internal fun jumpTargets(durationMs: Long): List<Pair<Int, Long>> =
    if (durationMs <= 0) emptyList() else (0..9).map { it * 10 to durationMs * it / 10 } + (100 to (durationMs - 10_000).coerceAtLeast(0))

/** What a screenshot, GIF or clip is called (capture-path.ts). */
internal object CaptureNames {
    private val unsafe = Regex("""[<>:"/\\|?*\x00-\x1F]""")

    fun title(name: String, episode: String?): String =
        listOfNotNull(name, episode).joinToString(" ").replace(unsafe, "_").trim().take(80).trim().ifEmpty { "Harbor" }

    /** 725000 is "12m05s". */
    fun position(ms: Long): String {
        val seconds = ms.coerceAtLeast(0) / 1000
        return "%dm%02ds".format(Locale.ROOT, seconds / 60, seconds % 60)
    }

    fun file(title: String, stamp: String, positionMs: Long?, extension: String): String =
        listOfNotNull(title, stamp, positionMs?.let(::position)).joinToString(" - ") + ".$extension"
}

/** The picture inside a [width] x [height] surface that draws its own black bars; [aspect] 0 when it fills it. */
internal fun pictureIn(width: Int, height: Int, aspect: Float): IntArray {
    if (width <= 0 || height <= 0 || aspect <= 0f || !aspect.isFinite()) return intArrayOf(0, 0, width, height)
    val pictureWidth = minOf(width, Math.round(height * aspect)).coerceAtLeast(1)
    val pictureHeight = minOf(height, Math.round(width / aspect)).coerceAtLeast(1)
    val left = (width - pictureWidth) / 2
    val top = (height - pictureHeight) / 2
    return intArrayOf(left, top, left + pictureWidth, top + pictureHeight)
}
