package app.harbor.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.harbor.android.data.AnimeInfo
import app.harbor.android.data.Meta
import app.harbor.android.data.PosterService
import app.harbor.android.data.Tmdb
import kotlinx.coroutines.CancellationException

/** A poster service's artwork for a card, and whether its ids are still being looked up. */
internal data class ServiceArt(val url: String?, val pending: Boolean)

/** Service artwork shared by poster and TV cards. Missing ids or failed images keep the addon's art. */
@Composable
internal fun rememberServiceArtwork(meta: Meta, landscape: Boolean = false): String? =
    rememberServiceArtworkState(meta, landscape).url

/**
 * As [rememberServiceArtwork], with PC's posterPending: while a poster service waits for the
 * title's IMDb or TMDB id, the card shows no poster instead of the addon's, then the service's.
 */
@Composable
internal fun rememberServiceArtworkState(meta: Meta, landscape: Boolean = false): ServiceArt {
    val custom = HarborDisplay.customPosters
    val rpdb = HarborDisplay.rpdbKey
    val key = HarborDisplay.tmdbKey
    val language = PosterService.language(HarborDisplay.settings)
    if (custom.isNullOrBlank() && rpdb.isNullOrBlank()) return ServiceArt(null, false)
    var id by remember(meta.id) { mutableStateOf(AnimeInfo.cachedImdb(meta.id) ?: meta.id) }
    // Seeded from what TMDB already answered, so a revisited card has its poster at once.
    var alt by remember(meta.id) { mutableStateOf(Tmdb.cachedPosterAltId(meta.copy(id = id))) }
    val candidate = PosterService.poster(meta.copy(id = id), rpdb, custom, landscape, language, alt)
    var looking by remember(meta.id, custom, rpdb, key, landscape, language) {
        mutableStateOf(candidate == null && !(id == meta.id && (id.startsWith("tt") || id.startsWith("tmdb:")) && Tmdb.posterAltIdKnown(meta)))
    }
    LaunchedEffect(meta.id, custom, rpdb, key, landscape, language) {
        if (candidate != null) { looking = false; return@LaunchedEffect }
        if (landscape && custom?.contains("btttr.cc", true) == true) { looking = false; return@LaunchedEffect }
        try {
            if (id != meta.id || !id.startsWith("tt") && !id.startsWith("tmdb:")) {
                id = AnimeInfo.imdbFor(meta.id) ?: id
            }
            val title = meta.copy(id = id)
            if (key != null && PosterService.poster(title, rpdb, custom, landscape, language, alt) == null) {
                alt = Tmdb.posterAltId(key, title)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // An optional id lookup must not hide the catalog's artwork.
        } finally {
            looking = false
        }
    }
    return ServiceArt(candidate, candidate == null && looking)
}
