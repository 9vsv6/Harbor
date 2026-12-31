package app.harbor.android.player

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener

/**
 * Dolby Vision profile 7 (Blu-ray copies) carries a complete HDR10 picture that any HEVC decoder plays,
 * skipping the Dolby parts. Media3 falls back to it for profile 8 but not for 7: it opened a Dolby decoder
 * that had already said no, and a Realtek TV's video chip then hung for every player.
 */
@OptIn(UnstableApi::class)
internal object BaseLayer {
    fun isProfile7(format: Format): Boolean = format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION && profile7(format.codecs)

    /** "dvhe.07.06", "dvh1.07.06": profile 7 is always HEVC with an HDR10 base. */
    fun profile7(codecs: String?): Boolean = codecs != null && (codecs.startsWith("dvhe.07") || codecs.startsWith("dvh1.07"))

    /**
     * Realtek's Dolby Vision decoders are listed even on a TV whose screen has no Dolby Vision. Opening one
     * there fails and leaves the video chip stuck for every app until the TV restarts, so they're never tried.
     */
    fun hangsWithoutDolbyScreen(decoder: String): Boolean =
        decoder.startsWith("OMX.realtek.video.dvhe", true) || decoder.startsWith("OMX.realtek.video.dvav", true)

    @Suppress("DEPRECATION")
    fun screenShowsDolbyVision(context: Context): Boolean = runCatching {
        context.getSystemService(android.hardware.display.DisplayManager::class.java)
            .getDisplay(android.view.Display.DEFAULT_DISPLAY).hdrCapabilities
            ?.supportedHdrTypes?.contains(android.view.Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) ?: false
    }.getOrDefault(false)

    fun of(format: Format): Format = format.buildUpon()
        .setSampleMimeType(MimeTypes.VIDEO_H265)
        .setCodecs(null)
        // A file that leaves its colours out is still HDR10.
        .setColorInfo(format.colorInfo?.takeIf { it.colorTransfer != Format.NO_VALUE } ?: HDR10)
        .build()

    private val HDR10 = ColorInfo.Builder()
        .setColorSpace(C.COLOR_SPACE_BT2020)
        .setColorRange(C.COLOR_RANGE_LIMITED)
        .setColorTransfer(C.COLOR_TRANSFER_ST2084)
        .build()
}

@OptIn(UnstableApi::class)
internal class BaseLayerVideoRenderer(
    context: Context,
    adapters: MediaCodecAdapter.Factory,
    private val selector: MediaCodecSelector,
    decoderFallback: Boolean,
    handler: Handler,
    listener: VideoRendererEventListener,
    joiningTimeMs: Long,
) : MediaCodecVideoRenderer(
    Builder(context)
        .setCodecAdapterFactory(adapters)
        .setMediaCodecSelector(selector)
        .setAllowedJoiningTimeMs(joiningTimeMs)
        .setEnableDecoderFallback(decoderFallback)
        .setEventHandler(handler)
        .setEventListener(listener)
        .setMaxDroppedFramesToNotify(DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY),
) {
    override fun supportsFormat(mediaCodecSelector: MediaCodecSelector, format: Format): Int =
        super.supportsFormat(mediaCodecSelector, playable(format))

    override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
        formatHolder.format = formatHolder.format?.let(::playable)
        return super.onInputFormatChanged(formatHolder)
    }

    /** The format itself, or its HDR10 picture when no decoder here really plays its Dolby Vision. */
    private fun playable(format: Format): Format {
        if (!BaseLayer.isProfile7(format)) return format
        val dolby = runCatching {
            selector.getDecoderInfos(MimeTypes.VIDEO_DOLBY_VISION, false, false).any { it.isFormatSupported(format) }
        }.getOrDefault(false)
        return if (dolby) format else BaseLayer.of(format)
    }
}
