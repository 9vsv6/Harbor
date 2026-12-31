package app.harbor.android.player

import app.harbor.android.data.AppSettings

internal object PlayerEngineChoice {
    const val AUTOMATIC_DESCRIPTION = "Android's own player (Media3) for films and shows: hardware decoding, battery and surround passthrough. mpv for anime and styled subtitles. Moves to the other engine when a video won't play."
    const val AUTOMATIC_DESCRIPTION_TV = "Android's own player (Media3) for everything: smooth hardware decoding and surround passthrough. mpv only for videos it can't play, and for Anime4K when you turn it on."
    const val SWITCH_ON_ERROR = "Move to the other engine when a video fails to play, whichever engine is selected."

    fun needsShaders(settings: AppSettings, mode: String, anime: Boolean, chosenHere: Boolean, lowEnd: Boolean): Boolean {
        if (lowEnd && !chosenHere) return false
        val anime4k = Anime4K.Mode.entries.any { it.name == mode } && (!settings.anime4kAnimeOnly || anime)
        val more = MoreShaders.CATALOG.any { it.id in settings.moreShaders && (it.content != "anime" || anime) }
        return settings.smartPicture && settings.mpvQuality != "performance" || anime4k || more
    }

    /**
     * Automatic sends anime (styled subtitles, Anime4K) to mpv up front, films and shows to Media3.
     * On a TV anime starts on Media3 too: a TV box's graphics can't keep up with mpv (7 frames a second
     * at 1080p on a 1.5 GB one). There mpv is for shaders you turn on and for what Media3 can't open.
     */
    fun startsOnMpv(engine: String, tv: Boolean, shaders: Boolean, anime: Boolean = false) = when (engine) {
        "auto" -> shaders || anime && !tv
        "media3" -> false
        else -> !tv
    }

    /** Automatic moves to mpv for the styled subtitles you're watching: on phones and tablets only. */
    fun movesForStyled(tv: Boolean, codecs: List<String?>): Boolean = !tv && styledSubtitles(codecs)

    /** ASS/SSA subtitle tracks: Media3 can't draw their styling (fonts, signs, positions); mpv can. */
    fun styledSubtitles(codecs: List<String?>): Boolean =
        codecs.any { c -> c != null && Regex("""(^|[^a-z])(x-)?(ssa|ass)($|[^a-z])""").containsMatchIn(c.lowercase()) }

    fun label(engine: String) = when (engine) {
        "auto" -> "Automatic"
        "mpv" -> "mpv"
        else -> "Media3"
    }
}
