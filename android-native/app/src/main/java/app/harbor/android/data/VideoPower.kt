package app.harbor.android.data

import android.media.MediaCodecList
import android.os.Build

/** What this device's video chip decodes, as Android lists it. Asked once, the first time it's needed: not on the main thread. */
object VideoPower {
    enum class Codec(val mime: String) { Avc("video/avc"), Hevc("video/hevc"), Av1("video/av01") }

    private val tallest: Map<Codec, Int> by lazy {
        runCatching {
            val chips = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { codec ->
                !codec.isEncoder && if (Build.VERSION.SDK_INT >= 29) codec.isHardwareAccelerated
                else !codec.name.startsWith("OMX.google.", true) && !codec.name.startsWith("c2.android.", true)
            }
            Codec.entries.associateWith { kind ->
                chips.mapNotNull { chip ->
                    val type = chip.supportedTypes.firstOrNull { it.equals(kind.mime, true) } ?: return@mapNotNull null
                    runCatching { chip.getCapabilitiesForType(type).videoCapabilities }.getOrNull()?.let { video ->
                        sizes.firstOrNull { (w, h) -> video.isSizeSupported(w, h) }?.second
                    }
                }.maxOrNull() ?: 0
            }
        }.getOrDefault(emptyMap())
    }

    private val sizes = listOf(3840 to 2160, 2560 to 1440, 1920 to 1080, 1280 to 720)

    /** Null when Android lists no chip at all (an emulator), which says nothing. */
    fun decodes(codec: Codec, height: Int): Boolean? = if (tallest.values.all { it == 0 }) null else tallest.getValue(codec) >= height
}
