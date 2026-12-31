package app.harbor.android.data.devices

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/** A video a paired computer is adjusting for this device (PC lib/devices/processing.ts). */
class ProcessedStream(
    val device: DeviceConnection,
    val id: String,
    /** Where in the title the stream begins, in seconds. */
    val start: Double,
    val info: Info,
    /** Dolby Vision was turned into HDR10. */
    val converted: Boolean,
) {
    data class Audio(val index: Int, val title: String?, val language: String?, val codec: String, val channels: Int)
    data class Subtitle(val index: Int, val codec: String, val language: String?, val image: Boolean)
    data class Info(
        val duration: Double, val hdr: Boolean, val encoder: String, val renderer: String?,
        /** The picture, sound and subtitles can change without starting over. */
        val live: Boolean,
        val audio: List<Audio>, val audioIndex: Int?, val subtitles: List<Subtitle>,
    )

    val url: String get() = "http://${device.link.host}:${LanDevices.PORT}/cast/hls/$id/variant.m3u8"
}

/** Asks a paired computer to adjust the video before it is sent here. */
object VideoProcessing {
    /** What this screen can show. */
    data class Screen(val width: Int, val height: Int, val hdr: Boolean)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = ConcurrentHashMap<String, DeviceLink>()
    private val ID = Regex("^[0-9a-f-]{16,64}$")

    /** The videos [link] is adjusting now; its ping names them, or it stops. */
    fun sessions(link: DeviceLink): List<String> = running.filterValues { it === link }.keys.take(2)

    /** PC processorEligible: a plain file on the web. The computer opens it itself, so it can't need this device or special headers. */
    fun eligible(url: String, headers: Map<String, String>): Boolean {
        val address = url.lowercase()
        val path = address.substringBefore('?')
        if (!address.startsWith("http://") && !address.startsWith("https://")) return false
        if (address.contains("m3u8") || address.contains("/playlist/") || path.endsWith(".ts") || path.endsWith(".mpd")) return false
        val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
        return host.isNotEmpty() && host != "localhost" && !host.startsWith("127.") && headers.keys.none { !it.equals("User-Agent", true) }
    }

    /** The computer that would adjust this video, or null when it plays as it is. */
    fun device(url: String, headers: Map<String, String>): DeviceConnection? {
        val network = DeviceNetwork.instance ?: return null
        return network.processor()?.takeIf { eligible(url, headers) && network.canProcess(it, url) }
    }

    /** PC anime4k-modes.ts chainFiles. */
    internal fun anime4k(mode: String, hq: Boolean): List<String> {
        val big = if (hq) "VL" else "M"
        val restore = "Anime4K_Restore_CNN_$big"
        val soft = "Anime4K_Restore_CNN_Soft_$big"
        val upscale = "Anime4K_Upscale_CNN_x2_$big"
        val denoise = "Anime4K_Upscale_Denoise_CNN_x2_$big"
        val middle = listOf("Anime4K_AutoDownscalePre_x2", "Anime4K_AutoDownscalePre_x4")
        // The second passes are the lighter kernels, as in Anime4K's own presets.
        val last = if (hq) "Anime4K_Upscale_CNN_x2_M" else "Anime4K_Upscale_CNN_x2_S"
        val files = when (mode) {
            "A" -> listOf(restore, upscale) + middle + last
            "B" -> listOf(soft, upscale) + middle + last
            "C" -> listOf(denoise) + middle + last
            "AA" -> listOf(restore, upscale, "Anime4K_Restore_CNN_S") + middle + last
            "BB" -> listOf(soft, upscale) + middle + listOf("Anime4K_Restore_CNN_Soft_S", last)
            "CA" -> listOf(denoise) + middle + listOf("Anime4K_Restore_CNN_S", last)
            else -> return emptyList()
        }
        return (listOf("Anime4K_Clamp_Highlights") + files).map { "anime4k/$it.glsl" }
    }

    internal fun picture(p: ProcessedPicture, screen: Screen, converted: Boolean): JsonObject = buildJsonObject {
        val shaders = anime4k(p.anime4k, p.anime4kHq)
        val hdr = p.hdr && screen.hdr
        if ((p.rtxVsr || shaders.isNotEmpty()) && screen.width > 0 && screen.height > 0) { put("width", screen.width); put("height", screen.height) }
        put("hdr", hdr)
        put("forceSdr", !p.hdr)
        if (p.rtxHdr && hdr) put("rtxHdr", true)
        if (p.rtxVsr) put("rtxVsr", true)
        put("boost", hdr && p.boost)
        put("allowDolbyConversion", converted)
        for ((name, value) in listOf("contrast" to p.contrast, "saturation" to p.saturation, "brightness" to p.brightness, "gamma" to p.gamma, "hue" to p.hue)) put(name, value.coerceIn(-100, 100))
        put("tone", p.tone)
        put("shaders", JsonArray(shaders.map(::JsonPrimitive)))
    }

    private fun caption(index: Int?, delay: Double): JsonElement =
        if (index == null) JsonNull else buildJsonObject { put("embeddedIndex", index); put("offset", delay.coerceIn(-600.0, 600.0)); put("ratio", 1.0) }

    internal fun info(raw: JsonObject): ProcessedStream.Info {
        fun number(o: JsonObject, key: String) = o[key] as? JsonPrimitive
        fun list(key: String) = (raw[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val images = (raw["bitmapSubtitleIndices"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.intOrNull }.toSet()
        return ProcessedStream.Info(
            duration = number(raw, "duration")?.doubleOrNull?.takeIf { it.isFinite() && it > 0 } ?: 0.0,
            hdr = number(raw, "hdr")?.booleanOrNull == true, encoder = raw.text("encoder").orEmpty(), renderer = raw.text("renderer"),
            live = number(raw, "liveControls")?.booleanOrNull == true,
            audio = list("audio").mapNotNull { a ->
                ProcessedStream.Audio(number(a, "index")?.intOrNull ?: return@mapNotNull null, a.text("title"), a.text("language"), a.text("codec").orEmpty(), number(a, "channels")?.intOrNull ?: 0)
            },
            audioIndex = number(raw, "audioIndex")?.intOrNull,
            subtitles = list("subtitles").mapNotNull { s ->
                val index = number(s, "index")?.intOrNull ?: return@mapNotNull null
                ProcessedStream.Subtitle(index, s.text("codec").orEmpty(), s.text("language"), index in images)
            },
        )
    }

    /** Starts the video at [start] seconds. Throws [DeviceError] with the computer's short reason. */
    suspend fun start(
        device: DeviceConnection, url: String, start: Double, screen: Screen, audioIndex: Int? = null, subtitle: Int? = null, subtitleDelay: Double = 0.0, converted: Boolean = false,
    ): ProcessedStream {
        val picture = DeviceNetwork.instance?.records?.value?.options?.picture ?: ProcessedPicture()
        suspend fun ask(converted: Boolean): ProcessedStream {
            val reply = try {
                device.link.request(
                    "start",
                    buildJsonObject {
                        put("url", url)
                        put("position", start.coerceAtLeast(0.0))
                        if (device.abilities.bufferSize) put("bufferSize", "auto")
                        if (audioIndex != null && device.abilities.audioTracks) put("audioIndex", audioIndex)
                        put("picture", picture(picture, screen, converted))
                        if (subtitle != null) put("caption", caption(subtitle, subtitleDelay))
                    },
                    65_000,
                ) as? JsonObject
            } catch (_: TimeoutCancellationException) {
                throw DeviceError("offline")
            }
            val id = reply?.text("id")?.takeIf(ID::matches) ?: throw DeviceError("failed")
            running[id] = device.link
            return ProcessedStream(device, id, start.coerceAtLeast(0.0), info(reply["info"] as? JsonObject ?: JsonObject(emptyMap())), converted)
        }
        return try {
            ask(converted)
        } catch (e: DeviceError) {
            // Dolby Vision can't be adjusted as it is; HDR10 can.
            if (e.message == "dolby-vision" && !converted && picture.hdr && screen.hdr) ask(true) else throw e
        }
    }

    /** Changes the running video. False when it has to start over. */
    suspend fun update(stream: ProcessedStream, screen: Screen, audioIndex: Int?, subtitle: Int?, subtitleDelay: Double): Boolean {
        if (!stream.info.live) return false
        val picture = DeviceNetwork.instance?.records?.value?.options?.picture ?: ProcessedPicture()
        val reply = try {
            stream.device.link.request(
                "update",
                buildJsonObject {
                    put("id", stream.id)
                    if (audioIndex != null && stream.info.audio.any { it.index == audioIndex }) put("audioIndex", audioIndex)
                    put("picture", picture(picture, screen, stream.converted))
                    if (subtitle != null) put("caption", caption(subtitle, subtitleDelay))
                },
                30_000,
            )
        } catch (_: TimeoutCancellationException) {
            return false
        }
        return (reply as? JsonPrimitive)?.booleanOrNull == true
    }

    /** Tells the computer how far this screen is, so it renders just ahead of it. */
    suspend fun progress(stream: ProcessedStream, seconds: Double, buffering: Boolean) {
        if (!stream.info.live) return
        try {
            stream.device.link.request("progress", buildJsonObject { put("id", stream.id); put("seconds", seconds.coerceAtLeast(0.0)); put("buffering", buffering) }, 3_000)
        } catch (_: TimeoutCancellationException) {
        } catch (_: DeviceError) {
        }
    }

    fun stop(stream: ProcessedStream?) {
        val link = running.remove(stream?.id ?: return) ?: return
        scope.launch { runCatching { link.request("stop", buildJsonObject { put("id", stream.id) }) } }
    }

    /** PC's words for why it didn't work. */
    fun explain(reason: String?): String = when (reason) {
        "offline" -> "Processor offline"
        "busy" -> "The computer is already processing other videos."
        "rtx" -> "That computer can't use RTX video. Turn it off in Video processing."
        else -> "Video processing failed"
    }
}
