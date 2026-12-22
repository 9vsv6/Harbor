package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.harbor.android.R
import coil.compose.AsyncImage

/** The services Harbor works with, by name, each with its own logo (PC assets/service-logos, ai-logos and addon-logos). */
internal object ServiceLogos {
    private fun asset(path: String) = "file:///android_asset/$path"
    private fun provider(file: String) = asset("provider-logos/$file")

    private val logos: Map<String, Any> = mapOf(
        "TheIntroDB" to provider("theintrodb.png"),
        "IntroDB" to provider("introdb.png"),
        "SkipDB" to provider("skipdb.png"),
        "AniSkip" to provider("aniskip.png"),
        "OpenSubtitles" to provider("opensubtitles.png"),
        "SUBDL" to provider("subdl.png"),
        "Subsource" to provider("subsource.png"),
        "Wyzie" to provider("wyzie.png"),
        "OpenRouter" to provider("openrouter.png"),
        "Groq" to provider("groq.png"),
        "Jina" to provider("jina.png"),
        "Plex" to provider("plex.png"),
        "Jellyfin" to provider("jellyfin.png"),
        "Emby" to provider("emby.png"),
        "ElfHosted" to provider("elfhosted.svg"),
        "stremio-addons.net" to provider("stremio-addons.png"),
        "mpv and libmpv-android" to provider("mpv.png"),
        "FFmpeg" to provider("ffmpeg.png"),
        "Jellyfin Media3 FFmpeg decoder" to provider("jellyfin.png"),
        "The Movie Database" to provider("tmdb.png"),
        "TheTVDB" to provider("tvdb.svg"),
        "Fanart.tv" to provider("fanarttv.svg"),
        "OMDb" to provider("omdb.png"),
        "RPDB" to provider("rpdb.png"),
        "MDBList" to asset("metadata-logos/mdblist.png"),
        "Kitsu" to asset("addon-logos/anime-kitsu.png"),
        "Trakt" to R.drawable.logo_trakt,
        "Simkl" to R.drawable.logo_simkl,
        "AniList" to R.drawable.logo_anilist,
        "MyAnimeList" to R.drawable.logo_mal,
        "Letterboxd" to R.drawable.logo_letterboxd,
        "Stremio" to R.drawable.logo_stremio,
        "Real-Debrid" to asset("addon-logos/realdebrid.png"),
        "Premiumize" to asset("addon-logos/premiumize.png"),
        "AllDebrid" to asset("addon-logos/alldebrid.webp"),
        "TorBox" to asset("addon-logos/torbox.png"),
        "Debrid-Link" to asset("addon-logos/debridlink.png"),
    )

    /** Marks drawn for a light page: they get a white tile, as on PC. */
    private val onWhite = setOf("IntroDB", "Jina", "OpenRouter", "OpenSubtitles", "Debrid-Link")

    fun of(name: String): Any? = logos[name]
    fun needsWhite(name: String) = name in onWhite
}

/** [name]'s logo in a rounded square; nothing for a service without one. */
@Composable
internal fun ServiceLogo(name: String, size: Dp, modifier: Modifier = Modifier) {
    val logo = ServiceLogos.of(name) ?: return
    val white = ServiceLogos.needsWhite(name)
    Box(
        modifier.size(size).clip(RoundedCornerShape(size / 4)).then(if (white) Modifier.background(Color.White).padding(size / 9) else Modifier),
        contentAlignment = Alignment.Center,
    ) { AsyncImage(logo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
}
