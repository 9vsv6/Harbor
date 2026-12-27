package app.harbor.android.player

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistTracker
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.ParsingLoadable
import kotlin.math.ceil

/**
 * The stream a paired computer renders for this screen. It stays only a few seconds ahead of what is
 * shown, in pieces of a second or two, but its playlist announces 6 s. Media3 waits that long between
 * looks at the playlist, so it kept running dry; here it looks again after each piece, as mpv does on PC.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal object PairedHls {
    private val PIECE = Regex("""#EXTINF:\s*(\d+(?:\.\d+)?)""")
    private val TARGET = Regex("""#EXT-X-TARGETDURATION:\s*\d+""")

    fun matches(uri: Uri?): Boolean = uri?.scheme == "http" && uri.path.orEmpty().let { it.startsWith("/cast/hls/") && it.endsWith(".m3u8") }

    /** [playlist] with its announced length brought down to that of its longest piece. */
    fun paced(playlist: String): String {
        val longest = PIECE.findAll(playlist).mapNotNull { it.groupValues[1].toDoubleOrNull() }.maxOrNull() ?: 1.0
        return TARGET.replace(playlist, "#EXT-X-TARGETDURATION:${ceil(longest).toInt().coerceAtLeast(1)}")
    }

    fun factory(data: DataSource.Factory, errors: LoadErrorHandlingPolicy): HlsMediaSource.Factory = HlsMediaSource.Factory(data)
        .setLoadErrorHandlingPolicy(errors)
        .setPlaylistParserFactory(Parsers)
        // The computer rests while enough is ready or this screen is paused: no new pieces is not a dead stream.
        .setPlaylistTrackerFactory(HlsPlaylistTracker.Factory { source, policy, parsers, cmcd, executor ->
            DefaultHlsPlaylistTracker(source, policy, parsers, cmcd, NEVER_STUCK, executor)
        })

    private const val NEVER_STUCK = 100_000.0

    private object Parsers : HlsPlaylistParserFactory {
        private val plain = DefaultHlsPlaylistParserFactory()
        override fun createPlaylistParser() = paced(plain.createPlaylistParser())
        override fun createPlaylistParser(multivariantPlaylist: HlsMultivariantPlaylist, previousMediaPlaylist: HlsMediaPlaylist?) =
            paced(plain.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist))

        private fun paced(parser: ParsingLoadable.Parser<HlsPlaylist>) = ParsingLoadable.Parser { uri, input ->
            parser.parse(uri, paced(input.readBytes().decodeToString()).byteInputStream())
        }
    }
}
