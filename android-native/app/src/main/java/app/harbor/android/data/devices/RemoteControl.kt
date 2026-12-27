package app.harbor.android.data.devices

import app.harbor.android.data.Meta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** What a paired device's remote shows (the parts of PC's RemoteSnapshot this app uses). */
data class RemoteNow(
    val title: String? = null,
    val poster: String? = null,
    val mediaId: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeName: String? = null,
    val source: String? = null,
    val positionSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val playing: Boolean = false,
    val volume: Double = 1.0,
    val muted: Boolean = false,
    val speed: Double = 1.0,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val subtitlesOn: Boolean = false,
    val canToggleSubtitles: Boolean = false,
    /** Set while a text field on that device waits for typing. */
    val typing: String? = null,
    val placeholder: String = "",
    val resolution: String? = null,
    /** Where it plays: that device itself ([castId] null), or something it casts to. */
    val target: String = "",
    val castId: String? = null,
    val casts: List<Cast> = emptyList(),
    val searchingCasts: Boolean = false,
    /** Its Harbor's version. */
    val version: String? = null,
    /** The manga open on that device. */
    val reading: RemoteReading? = null,
    /** What its music player plays. */
    val music: RemoteMusic? = null,
) {
    data class Cast(val id: String, val name: String, val kind: String, val model: String? = null, val audioOnly: Boolean = false)

    val idle: Boolean get() = title == null

    /** What leaves this device: no keys, profiles or library. */
    fun encode(now: Long): JsonObject = buildJsonObject {
        put("proto", 1)
        put("idle", idle)
        put("mediaId", mediaId)
        put("mediaTitle", title)
        put("posterUrl", poster?.takeIf { it.startsWith("http") })
        put(
            "episode",
            if (season == null || episode == null) JsonNull
            else buildJsonObject { put("season", season); put("episode", episode); episodeName?.let { put("name", it) } },
        )
        put(
            "source",
            if (source == null) JsonNull
            else buildJsonObject { put("label", source); put("resolution", resolution); put("quality", JsonNull); put("releaseGroup", JsonNull) },
        )
        put("positionSec", positionSec)
        put("durationSec", durationSec)
        put("rate", speed)
        put("playing", playing)
        put("volume", volume)
        put("muted", muted)
        put(
            "target",
            buildJsonObject {
                put("kind", if (castId == null) "local" else "cast")
                castId?.let { put("deviceId", it); put("castKind", "chromecast") }
                put("label", target)
            },
        )
        put(
            "castDevices",
            JsonArray(casts.map { buildJsonObject { put("id", it.id); put("name", it.name); put("kind", it.kind); put("host", ""); put("port", 0); put("model", it.model); put("audioOnly", it.audioOnly) } }),
        )
        put("castDiscovering", searchingCasts)
        put("hasPrevEpisode", hasPrevious)
        put("hasNextEpisode", hasNext)
        put("subtitlesOn", subtitlesOn)
        put("canToggleSubtitles", canToggleSubtitles)
        put("textEntry", if (typing == null) JsonNull else buildJsonObject { put("value", typing); put("placeholder", placeholder) })
        version?.let { put("hostVersion", it) }
        put("profile", JsonNull)
        put("profiles", JsonArray(emptyList()))
        put("manga", JsonNull)
        put("music", JsonNull)
        put("updatedAt", now)
    }

    companion object {
        fun read(raw: JsonElement?): RemoteNow? {
            val o = raw as? JsonObject ?: return null
            fun value(key: String) = o[key] as? JsonPrimitive
            if (value("proto")?.intOrNull != 1) return null
            val idle = value("idle")?.booleanOrNull == true
            val episode = o["episode"] as? JsonObject
            return RemoteNow(
                title = if (idle) null else o.text("mediaTitle") ?: "",
                poster = o.text("posterUrl")?.takeIf { it.startsWith("https://") || it.startsWith("http://") },
                mediaId = o.text("mediaId"),
                season = (episode?.get("season") as? JsonPrimitive)?.intOrNull,
                episode = (episode?.get("episode") as? JsonPrimitive)?.intOrNull,
                episodeName = episode?.text("name"),
                source = (o["source"] as? JsonObject)?.text("label"),
                resolution = (o["source"] as? JsonObject)?.text("resolution"),
                positionSec = value("positionSec")?.doubleOrNull ?: 0.0,
                durationSec = value("durationSec")?.doubleOrNull ?: 0.0,
                playing = value("playing")?.booleanOrNull == true,
                volume = value("volume")?.doubleOrNull ?: 1.0,
                muted = value("muted")?.booleanOrNull == true,
                speed = value("rate")?.doubleOrNull ?: 1.0,
                hasNext = value("hasNextEpisode")?.booleanOrNull == true,
                hasPrevious = value("hasPrevEpisode")?.booleanOrNull == true,
                subtitlesOn = value("subtitlesOn")?.booleanOrNull == true,
                canToggleSubtitles = value("canToggleSubtitles")?.booleanOrNull == true,
                typing = (o["textEntry"] as? JsonObject)?.let { it.text("value").orEmpty() },
                placeholder = (o["textEntry"] as? JsonObject)?.text("placeholder").orEmpty(),
                target = (o["target"] as? JsonObject)?.text("label").orEmpty(),
                castId = (o["target"] as? JsonObject)?.takeIf { it.text("kind") == "cast" }?.text("deviceId"),
                casts = (o["castDevices"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().take(50).mapNotNull {
                    Cast(it.text("id") ?: return@mapNotNull null, it.text("name").orEmpty(), it.text("kind").orEmpty(), it.text("model"), (it["audioOnly"] as? JsonPrimitive)?.booleanOrNull == true)
                }.distinctBy { it.id },
                searchingCasts = value("castDiscovering")?.booleanOrNull == true,
                version = o.text("hostVersion"),
                reading = RemoteReading.read(o["manga"] as? JsonObject),
                music = RemoteMusic.read(o["music"] as? JsonObject),
            )
        }
    }
}

/** The player on screen, for a paired device's remote. Called on the main thread. */
interface RemotePlayer {
    fun now(): RemoteNow
    fun play()
    fun pause()
    fun toggle()
    fun seek(positionMs: Long)
    fun setVolume(volume: Float)
    fun setMuted(muted: Boolean)
    fun next()
    fun previous()
    fun toggleSubtitles()
    fun setSpeed(speed: Float)
    fun setSleep(minutes: Int?)
}

/** Cast devices this one can play on. Called on the main thread. */
interface RemoteCasting {
    val searching: Boolean
    fun search()
    fun found(): List<RemoteNow.Cast>
    fun current(): RemoteNow.Cast?
    /** null plays here again. */
    fun choose(id: String?)
}

/** A title or section another device asked this one to open. */
sealed interface RemoteOpen {
    data class Title(val meta: Meta, val play: Boolean, val season: Int? = null, val episode: Int? = null) : RemoteOpen
    data class Section(val name: String) : RemoteOpen
    /** A streaming service's page. */
    data class Service(val key: String) : RemoteOpen
    data object Search : RemoteOpen
}

/** The other end of a paired device's remote (PC lib/devices/remote-host.ts and remote/session.ts). */
object RemoteControl {
    @Volatile var player: RemotePlayer? = null
    /** Presses a direction, OK or Back on the screen in front. */
    @Volatile var press: ((keyCode: Int) -> Unit)? = null
    /** Ends the screensaver, which would cover the page or text asked for. Arrows end it as a real remote's do, and Search and the rest go through here. */
    @Volatile var wake: (() -> Unit)? = null
    /** Leaves the player, so the page asked for can show. */
    @Volatile var showPages: (() -> Unit)? = null
    val open = MutableStateFlow<RemoteOpen?>(null)
    @Volatile var version: String? = null
    /** What this device can cast to. */
    @Volatile var casting: RemoteCasting? = null

    fun isLocal(id: String) = LOCAL_ID.containsMatchIn(id)

    private val LOCAL_ID = Regex("^(?:local|magnet|file|content|https?|iptv|download|torrent|plugin):", RegexOption.IGNORE_CASE)
    private val KEYS = mapOf(
        "up" to android.view.KeyEvent.KEYCODE_DPAD_UP,
        "down" to android.view.KeyEvent.KEYCODE_DPAD_DOWN,
        "left" to android.view.KeyEvent.KEYCODE_DPAD_LEFT,
        "right" to android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
        "select" to android.view.KeyEvent.KEYCODE_DPAD_CENTER,
        "back" to android.view.KeyEvent.KEYCODE_BACK,
    )

    /** Typed text: PC calls it "value"; Harbor for Android up to 1.0.24.1 sent only "text". */
    internal fun typed(command: JsonObject): String? = (command.text("value") ?: command.text("text"))?.take(500)

    /** The same the other way round, so that both PC and an older Harbor for Android can read it. */
    fun kotlinx.serialization.json.JsonObjectBuilder.typed(text: String) { put("value", text); put("text", text) }

    /** A title another device named: only something this one can look up itself, never a file or an address. */
    internal fun title(command: JsonObject, play: Boolean): RemoteOpen.Title? {
        val id = command.text("metaId")?.trim()?.takeIf { it.isNotEmpty() && it.length <= 256 && !LOCAL_ID.containsMatchIn(it) } ?: return null
        val type = command.text("metaType")?.takeIf { it == "movie" || it == "series" || it == "anime" } ?: return null
        fun index(key: String) = (command[key] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it in 0..100_000 }?.toInt()
        val season = index("season")
        val episode = index("episode")
        if (play && (("season" in command) || ("episode" in command)) && (season == null || episode == null)) return null
        val meta = Meta(
            id = id, type = if (type == "movie") "movie" else "series", name = AccountDevices.label(command.text("name"), 300),
            poster = command.text("poster")?.takeIf { it.startsWith("https://") && it.length < 2048 },
        )
        return RemoteOpen.Title(meta, play, season, episode)
    }

    suspend fun handle(body: JsonElement?): JsonElement = withContext(Dispatchers.Main) {
        if (body == null || body is JsonNull) {
            val field = RemoteTyping.current()
            val cast = casting
            return@withContext (player?.now() ?: RemoteNow()).copy(
                typing = field?.text?.invoke(), placeholder = field?.hint.orEmpty(), version = version,
                target = cast?.current()?.name ?: android.os.Build.MODEL.orEmpty(), castId = cast?.current()?.id,
                casts = cast?.found().orEmpty(), searchingCasts = cast?.searching == true,
            ).encode(System.currentTimeMillis())
        }
        // "release" ends a manga remote, which this app doesn't have.
        if (body is JsonPrimitive && body.contentOrNull == "release") return@withContext JsonPrimitive(true)
        val command = body as? JsonObject ?: throw DeviceError("command")
        run(command)
        JsonPrimitive(true)
    }

    private fun show(target: RemoteOpen) {
        wake?.invoke()
        open.value = target
        showPages?.invoke()
    }

    private fun run(command: JsonObject) {
        fun number(key: String) = (command[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
        val now = player
        when (command.text("action") ?: throw DeviceError("command")) {
            "play" -> now?.play()
            "pause" -> now?.pause()
            "togglePlayback" -> now?.toggle()
            "seek" -> number("positionSec")?.let { now?.seek((it.coerceIn(0.0, 1e7) * 1000).toLong()) }
            "setVolume" -> number("volume")?.let { now?.setVolume(it.coerceIn(0.0, 1.0).toFloat()) }
            "setMuted" -> (command["muted"] as? JsonPrimitive)?.booleanOrNull?.let { now?.setMuted(it) }
            "nextEpisode" -> now?.next()
            "prevEpisode" -> now?.previous()
            "toggleSubtitles" -> now?.toggleSubtitles()
            "setSpeed" -> number("speed")?.let { now?.setSpeed(it.coerceIn(0.25, 4.0).toFloat()) }
            "setSleep" -> number("minutes")?.let { now?.setSleep(it.toInt().takeIf { m -> m in 1..1440 }) }
            "nav" -> KEYS[command.text("key")]?.let { press?.invoke(it) }
            "openSearch" -> { RemoteTyping.ask(); show(RemoteOpen.Search) }
            "openService" -> command.text("service")?.takeIf { app.harbor.android.data.StreamingServices.all.any { s -> s.key == it } }?.let { show(RemoteOpen.Service(it)) }
            "setText" -> typed(command)?.let { wake?.invoke(); RemoteTyping.set(it) }
            // PC sends the whole text along with Enter, so its last letters can't be missed.
            "submitText" -> { wake?.invoke(); typed(command)?.let(RemoteTyping::set); RemoteTyping.submit() }
            "blurText" -> RemoteTyping.current()?.done?.invoke()
            "castDiscover" -> casting?.search()
            "castStop" -> casting?.choose(null)
            "setTarget" -> casting?.choose((command["target"] as? JsonObject)?.text("castDeviceId"))
            "goView" -> command.text("view")?.take(40)?.let { show(RemoteOpen.Section(it)) }
            "openMeta" -> show(title(command, play = false) ?: throw DeviceError("media"))
            "playMeta" -> show(title(command, play = true) ?: throw DeviceError("media"))
            // The library and profile stay with this device, as on PC.
            "libraryAction", "setProfile" -> throw DeviceError("denied")
            else -> Unit
        }
    }

    /** A "Play on" command that has already proved who sent it. */
    suspend fun playOn(command: JsonObject): Boolean = withContext(Dispatchers.Main) {
        val target = title(command, play = true) ?: return@withContext false
        show(target)
        true
    }
}
