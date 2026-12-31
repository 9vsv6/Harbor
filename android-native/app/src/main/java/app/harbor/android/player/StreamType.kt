package app.harbor.android.player

import java.util.Locale

/** DEFAULT leaves container detection to Media3. */
internal enum class StreamType { DEFAULT, HLS, DASH }

private val plainFiles = setOf("mkv", "mp4", "m4v", "webm", "avi", "mov", "ts", "m2ts", "mpg", "mpeg", "flv", "wmv", "ogv", "3gp", "mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "aiff")

internal fun streamTypeFromFilename(filename: String?): StreamType? {
    val extension = filename?.trim()?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)
    return when (extension) {
        "m3u8" -> StreamType.HLS
        "mpd" -> StreamType.DASH
        in plainFiles -> StreamType.DEFAULT
        else -> null
    }
}

internal fun streamTypeFromProbe(contentType: String?, bodyStart: String): StreamType? {
    val mime = contentType.orEmpty().lowercase(Locale.ROOT)
    return when {
        "mpegurl" in mime || bodyStart.trimStart().startsWith("#EXTM3U") -> StreamType.HLS
        "dash+xml" in mime || "<MPD" in bodyStart -> StreamType.DASH
        bodyStart.isNotEmpty() -> StreamType.DEFAULT
        else -> null
    }
}

internal data class StreamProbeKey(val url: String, val headers: Map<String, String>)

/** Bounded per player session. Headers can select a different representation of the same URL. */
internal class StreamTypeCache(private val capacity: Int = 64) {
    private val types = LinkedHashMap<StreamProbeKey, StreamType>(capacity, 0.75f, true)

    operator fun get(key: StreamProbeKey): StreamType? = types[key]

    operator fun set(key: StreamProbeKey, type: StreamType) {
        types[key] = type
        if (types.size > capacity) types.remove(types.keys.first())
    }
}
