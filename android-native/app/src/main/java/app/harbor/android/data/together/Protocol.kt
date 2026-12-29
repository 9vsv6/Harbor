package app.harbor.android.data.together

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/*
 * Watch Together's messages, as Harbor PC's src/lib/together/protocol.ts. They're read leniently: a
 * number may arrive as 12 or 12.0 (JavaScript makes no difference), and what isn't understood is left out.
 */

/** Which show of a series is playing. The other ids help a viewer whose addons number it differently. */
data class EpisodeRef(
    val season: Int,
    val episode: Int,
    val name: String? = null,
    val kitsuStreamId: String? = null,
    val absoluteNumber: Int? = null,
) {
    fun json(): JsonObject = buildJsonObject {
        put("season", season)
        put("episode", episode)
        putIfSet("name", name)
        putIfSet("kitsuStreamId", kitsuStreamId)
        absoluteNumber?.let { put("absoluteNumber", it) }
    }

    companion object {
        fun read(raw: JsonElement?): EpisodeRef? {
            val o = raw as? JsonObject ?: return null
            return EpisodeRef(o.int("season") ?: return null, o.int("episode") ?: return null, o.text("name"), o.text("kitsuStreamId"), o.int("absoluteNumber"))
        }
    }
}

/** The file the host plays, so a guest can be given the same release. */
data class SourceDescriptor(
    val title: String? = null,
    val resolution: String? = null,
    val sizeBytes: Long? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val durationSec: Double? = null,
) {
    fun json(): JsonObject = buildJsonObject {
        putIfSet("title", title?.take(200))
        putIfSet("resolution", resolution?.take(16))
        sizeBytes?.takeIf { it > 0 }?.let { put("sizeBytes", it) }
        putIfSet("infoHash", infoHash?.lowercase()?.takeIf { HASH.matches(it) })
        fileIdx?.takeIf { it >= 0 }?.let { put("fileIdx", it) }
        durationSec?.takeIf { it > 0 }?.let { put("durationSec", it) }
    }

    companion object {
        private val HASH = Regex("^[0-9a-f]{16,64}$")
        fun read(raw: JsonElement?): SourceDescriptor? {
            val o = raw as? JsonObject ?: return null
            return SourceDescriptor(
                o.text("title"), o.text("resolution"), o.number("sizeBytes")?.toLong(),
                o.text("infoHash")?.lowercase()?.takeIf { HASH.matches(it) }, o.int("fileIdx"), o.number("durationSec"),
            )
        }
    }
}

enum class PlaybackAction(val wire: String) {
    Play("play"), Pause("pause"), Seek("seek");
    companion object { fun of(raw: String?) = entries.firstOrNull { it.wire == raw } }
}

/** A playback change someone made on purpose; [id] grows with each change from one host. */
data class PlaybackCause(val by: String, val action: PlaybackAction, val id: Long)

/** The host's timeline. Times are relay time on the wire and this device's time in the app. */
data class SyncState(
    val mediaId: String?,
    val mediaTitle: String? = null,
    val episode: EpisodeRef? = null,
    val posterUrl: String? = null,
    val positionSeconds: Double = 0.0,
    val playing: Boolean = false,
    val speed: Double? = null,
    val source: SourceDescriptor? = null,
    val guestPick: Boolean = false,
    /** Null from a host too old to say. */
    val buffering: Boolean? = null,
    val sampledAt: Long? = null,
    val playAt: Long? = null,
    val waitOnDrop: Boolean = false,
    val hostOnly: Boolean = false,
    val cause: PlaybackCause? = null,
    val updatedAt: Long = 0,
    val updatedBy: String = "",
) {
    val mediaKey: String? get() = mediaId?.let { mediaKey(it, episode?.season, episode?.episode) }

    fun json(): JsonObject = buildJsonObject {
        put("mediaId", mediaId)
        put("mediaTitle", mediaTitle)
        put("episode", episode?.json() ?: JsonNull)
        put("posterUrl", posterUrl)
        put("positionSeconds", positionSeconds)
        put("playing", playing)
        speed?.let { put("speed", it) }
        source?.let { put("source", it.json()) }
        if (guestPick) put("guestPick", true)
        buffering?.let { put("buffering", it) }
        sampledAt?.let { put("sampledAt", it) }
        playAt?.let { put("playAt", it) }
        if (waitOnDrop) put("waitOnDrop", true)
        if (hostOnly) put("hostOnly", true)
        cause?.let { c -> put("cause", buildJsonObject { put("by", c.by); put("action", c.action.wire); put("id", c.id) }) }
        put("updatedAt", updatedAt)
        put("updatedBy", updatedBy)
        put("hostClientId", JsonNull)
    }

    companion object {
        fun read(raw: JsonElement?): SyncState? {
            val o = raw as? JsonObject ?: return null
            return SyncState(
                mediaId = o.text("mediaId"),
                mediaTitle = o.text("mediaTitle"),
                episode = EpisodeRef.read(o["episode"]),
                posterUrl = o.text("posterUrl"),
                positionSeconds = o.number("positionSeconds")?.takeIf { it >= 0 } ?: return null,
                playing = o.flag("playing") ?: return null,
                speed = o.number("speed"),
                source = SourceDescriptor.read(o["source"]),
                guestPick = o.flag("guestPick") == true,
                buffering = o.flag("buffering"),
                sampledAt = o.number("sampledAt")?.toLong(),
                playAt = o.number("playAt")?.toLong(),
                waitOnDrop = o.flag("waitOnDrop") == true,
                hostOnly = o.flag("hostOnly") == true,
                cause = (o["cause"] as? JsonObject)?.let { c ->
                    PlaybackCause(c.text("by") ?: return@let null, PlaybackAction.of(c.text("action")) ?: return@let null, c.number("id")?.toLong() ?: return@let null)
                },
                updatedAt = o.number("updatedAt")?.toLong() ?: return null,
                updatedBy = o.text("updatedBy") ?: return null,
            )
        }
    }
}

/** "Come and watch this": what a host opens, sent to everyone in the room. */
data class PlayInvite(
    val mediaId: String,
    val series: Boolean,
    val mediaTitle: String,
    val releaseInfo: String? = null,
    val posterUrl: String? = null,
    val backgroundUrl: String? = null,
    val logoUrl: String? = null,
    val episode: EpisodeRef? = null,
    val guestPick: Boolean = false,
    val source: SourceDescriptor? = null,
) {
    val mediaKey: String get() = mediaKey(mediaId, episode?.season, episode?.episode)

    fun json(): JsonObject = buildJsonObject {
        put("mediaId", mediaId)
        put("mediaType", if (series) "series" else "movie")
        put("mediaTitle", mediaTitle.take(300))
        putIfSet("releaseInfo", releaseInfo)
        // The relay drops an invite whose pictures have longer addresses than this.
        putIfSet("posterUrl", posterUrl?.takeIf { it.length <= 2000 })
        putIfSet("backgroundUrl", backgroundUrl?.takeIf { it.length <= 2000 })
        putIfSet("logoUrl", logoUrl?.takeIf { it.length <= 2000 })
        episode?.let { put("episode", it.json()) }
        put("proto", PROTO)
        if (guestPick) put("guestPick", true)
        source?.let { put("source", it.json()) }
    }

    companion object {
        const val PROTO = 2
        fun read(raw: JsonElement?): PlayInvite? {
            val o = raw as? JsonObject ?: return null
            return PlayInvite(
                mediaId = o.text("mediaId")?.takeIf { it.isNotEmpty() && it.length <= 256 } ?: return null,
                series = o.text("mediaType") == "series",
                mediaTitle = o.text("mediaTitle").orEmpty(),
                releaseInfo = o.text("releaseInfo"),
                posterUrl = o.text("posterUrl"),
                backgroundUrl = o.text("backgroundUrl"),
                logoUrl = o.text("logoUrl"),
                episode = EpisodeRef.read(o["episode"]),
                guestPick = o.flag("guestPick") == true,
                source = SourceDescriptor.read(o["source"]),
            )
        }

        /** What someone who joins late is told: the room's own state holds the same facts. */
        fun of(state: SyncState): PlayInvite? = state.mediaId?.let {
            PlayInvite(it, state.episode != null, state.mediaTitle.orEmpty(), posterUrl = state.posterUrl, episode = state.episode, guestPick = state.guestPick, source = state.source)
        }
    }
}

data class RoomCommand(val action: PlaybackAction, val positionSeconds: Double? = null, val seq: Long? = null, val at: Long? = null) {
    fun json(): JsonObject = buildJsonObject {
        put("action", action.wire)
        positionSeconds?.let { put("positionSeconds", it) }
        seq?.let { put("seq", it) }
        at?.let { put("at", it) }
    }

    companion object {
        fun read(raw: JsonElement?): RoomCommand? {
            val o = raw as? JsonObject ?: return null
            val action = PlaybackAction.of(o.text("action")) ?: return null
            val position = o.number("positionSeconds")?.takeIf { it >= 0 }
            if (action == PlaybackAction.Seek && position == null) return null
            return RoomCommand(action, position, o.number("seq")?.toLong(), o.number("at")?.toLong())
        }
    }
}

data class Participant(
    val id: String,
    val name: String,
    val joinedAt: Long = 0,
    val ready: Boolean = false,
    val avatar: String? = null,
    val color: String? = null,
    /** Their connection dropped and the relay (v12 and up) is keeping their place. */
    val away: Boolean = false,
) {
    companion object {
        fun read(raw: JsonElement?): Participant? {
            val o = raw as? JsonObject ?: return null
            return Participant(
                o.text("id") ?: return null, o.text("name") ?: "Guest", o.number("joinedAt")?.toLong() ?: 0,
                o.flag("ready") == true, o.text("avatar"), o.text("color"), o.flag("away") == true,
            )
        }
    }
}

fun mediaKey(id: String, season: Int?, episode: Int?) = "$id|${season ?: ""}|${episode ?: ""}"

object RoomCodes {
    /** No I, O, 0 or 1: a code is often read out loud. */
    const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    const val LENGTH = 6
    private val random = java.security.SecureRandom()

    fun generate(): String = buildString { repeat(LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    fun normalize(input: String): String = input.uppercase(java.util.Locale.ROOT).filter { it in 'A'..'Z' || it in '0'..'9' }.take(LENGTH)
}

/** The reactions the relay passes on; it drops anything else. */
val ROOM_REACTIONS = listOf("😂", "😮", "😍", "😢", "🔥", "👏", "💀", "👍")

internal fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
internal fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
internal fun JsonObject.int(key: String): Int? = number(key)?.toInt()
internal fun JsonObject.flag(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
internal fun JsonObject.list(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()
private fun JsonObjectBuilder.putIfSet(key: String, value: String?) { if (!value.isNullOrEmpty()) put(key, value) }
