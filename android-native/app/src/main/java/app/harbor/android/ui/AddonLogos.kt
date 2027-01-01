package app.harbor.android.ui

import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import app.harbor.android.i18n.Text
import coil.compose.AsyncImage
import coil.compose.rememberAsyncImagePainter

/**
 * Harbor PC's bundled addon logos (components/addon-logo.tsx): an addon or debrid source with no
 * logo of its own (TorBox's library results, for one) shows its service's mark instead of a letter.
 */
object AddonLogos {
    private val bundled: List<Pair<(String, String) -> Boolean, String>> = listOf(
        { id: String, n: String -> "torrentio" in id || Regex("torrentio", RegexOption.IGNORE_CASE).containsMatchIn(n) } to "torrentio.png",
        { id: String, n: String -> id == "tb-library" || id.startsWith("tb-") || "torbox" in id || Regex("""\btorbox\b""", RegexOption.IGNORE_CASE).containsMatchIn(n) } to "torbox.png",
        { id: String, n: String -> id == "rd-library" || id.startsWith("rd-") || Regex("real.?debrid").containsMatchIn(id) || Regex("real.?debrid", RegexOption.IGNORE_CASE).containsMatchIn(n) } to "realdebrid.png",
        { id: String, n: String -> id == "ad-library" || id.startsWith("ad-") || "alldebrid" in id || Regex("all.?debrid", RegexOption.IGNORE_CASE).containsMatchIn(n) } to "alldebrid.webp",
        { id: String, n: String -> id == "pm-library" || id.startsWith("pm-") || "premiumize" in id || Regex("premiumize", RegexOption.IGNORE_CASE).containsMatchIn(n) } to "premiumize.png",
        { id: String, n: String -> id == "dl-library" || id.startsWith("dl-") || Regex("debrid.?link").containsMatchIn(id) || Regex("debrid.?link", RegexOption.IGNORE_CASE).containsMatchIn(n) } to "debridlink.png",
        { id: String, n: String -> "comet" in id || Regex("""^comet\b""", RegexOption.IGNORE_CASE).containsMatchIn(n) } to "comet.png",
        { id: String, n: String -> "mediafusion" in id || Regex("mediafusion", RegexOption.IGNORE_CASE).containsMatchIn(n) } to "mediafusion.png",
        { id: String, n: String -> "aiostreams" in id || Regex("aio.?streams", RegexOption.IGNORE_CASE).containsMatchIn(n) } to "aiostreams.png",
        { id: String, n: String -> "opensubtitles" in id || Regex("opensubtitles", RegexOption.IGNORE_CASE).containsMatchIn(n) } to "opensubtitles.png",
        { id: String, n: String -> "anime-kitsu" in id || Regex("anime.?kitsu", RegexOption.IGNORE_CASE).containsMatchIn(n) } to "anime-kitsu.png",
        { id: String, n: String -> "streaming-catalogs" in id || Regex("streaming.catalog", RegexOption.IGNORE_CASE).containsMatchIn(n) } to "streaming-catalogs.png",
        { id: String, n: String -> "easynews" in id || Regex("easy.?news", RegexOption.IGNORE_CASE).containsMatchIn(n) } to "easynews.png",
        { id: String, n: String -> id == "org.stremio.local" || Regex("""^local files\b""", RegexOption.IGNORE_CASE).containsMatchIn(n) || Regex("local.?files").containsMatchIn(id) } to "local-files.png",
    )

    /** The bundled logo for an addon, as an asset address, or null. */
    fun bundled(id: String, name: String): String? {
        val lower = id.lowercase()
        return bundled.firstOrNull { (match, _) -> match(lower, name) }?.let { "file:///android_asset/addon-logos/${it.second}" }
    }

    /** What to show first: the addon's own logo, except MediaFusion's (PC prefers its bundled one). */
    fun primary(id: String, name: String, logo: String?): String? {
        val mark = bundled(id, name)
        val preferBundled = mark != null && "mediafusion" in "$id $name".lowercase()
        return if (preferBundled) mark else logo?.takeIf { it.isNotBlank() } ?: mark
    }
}

/** An addon's logo: its own, else Harbor's bundled mark for it, else its initial. */
@Composable
fun AddonIcon(id: String, name: String, logo: String?, size: Dp, modifier: Modifier = Modifier, corner: Dp = size / 4, tile: Boolean = true) {
    val (primary, fallback) = remember(id, name, logo) {
        val first = AddonLogos.primary(id, name, logo)
        first to AddonLogos.bundled(id, name)?.takeIf { it != first }
    }
    Box(
        modifier.size(size).let { if (tile) it.glass(RoundedCornerShape(corner), HarborColors.Elevated) else it.clip(RoundedCornerShape(corner)) },
        contentAlignment = Alignment.Center,
    ) {
        if (primary != null) {
            AsyncImage(
                primary, name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(),
                error = fallback?.let { rememberAsyncImagePainter(it) },
            )
        } else {
            Text(name.take(1).uppercase(), color = HarborColors.InkMuted, fontSize = (size.value / 2.4f).sp, fontWeight = FontWeight.Bold)
        }
    }
}
