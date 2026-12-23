package app.harbor.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.SideEffect
import coil.compose.AsyncImage
import coil.request.ImageRequest
import app.harbor.android.data.AnimeInfo
import app.harbor.android.data.Meta
import app.harbor.android.data.PosterService
import app.harbor.android.data.Tmdb
import app.harbor.android.perf.Perf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** A poster service's artwork for a card, and whether its ids are still being looked up. */
internal data class ServiceArt(val url: String?, val pending: Boolean)

/**
 * One picture per card: while a better one is being looked up ([pending]) the card loads none, instead of
 * loading the title's own and then another over it. After [limitMs] the title's own shows, and an answer
 * within [graceMs] more still takes its place. One slower than that is [late]: the title's own stays, and
 * the answer, once kept, is used the next time.
 */
internal class ArtWait(val waiting: Boolean, val late: Boolean)

@Composable
internal fun rememberArtWait(key: Any?, pending: Boolean, limitMs: Long = 4_000, graceMs: Long = 4_000): ArtWait {
    var waited by remember(key) { mutableStateOf(false) }
    var late by remember(key) { mutableStateOf(false) }
    if (pending && !late) LaunchedEffect(key) {
        delay(limitMs)
        waited = true
        delay(graceMs)
        late = true
    }
    return ArtWait(pending && !waited, late)
}

/**
 * [url] as an image request that keeps the card's first poster on screen until this one has loaded, when
 * it takes that one's place; null while [url] is the first.
 */
@Composable
internal fun rememberPosterSwap(id: String, url: String?, configure: ImageRequest.Builder.() -> Unit = {}): ImageRequest? {
    val context = LocalContext.current
    val first = remember(id) { arrayOfNulls<String>(1) }
    val before = first[0]
    SideEffect { if (first[0] == null) first[0] = url }
    return remember(url, before != null && before != url) {
        if (url == null || before == null || before == url) null
        else ImageRequest.Builder(context).data(url).placeholderMemoryCacheKey(before).apply(configure).build()
    }
}

/** A card's title and poster in your languages; [pending] while they are still being looked up. */
internal data class LocalCard(val title: String?, val poster: String?, val pending: Boolean)

/**
 * An IMDb or TMDB title (library, history, an addon's catalog) in your title and poster languages, from
 * TMDB, as PC's cards (poster.tsx useLocalizedPoster): only "tt" and "tmdb:" ids. Anime ids keep their
 * addon's poster: mapped to IMDb, an anime season became its whole show (another season's poster, often
 * in another language). With [animeTitles] they still take their name from there.
 */
@Composable
internal fun rememberLocalCard(meta: Meta, animeTitles: Boolean = false): LocalCard {
    val key = HarborDisplay.tmdbKey
    val languages = HarborDisplay.textLanguages
    val prefix = meta.id.substringBefore(':')
    val direct = when {
        prefix.startsWith("tt") -> prefix
        prefix == "tmdb" -> meta.id
        else -> null
    }
    val wanted = key != null && Tmdb.localizesCards && (direct != null || animeTitles)
    var local by remember(meta.id, meta.type, key, languages) {
        mutableStateOf((direct ?: AnimeInfo.cachedImdb(meta.id)?.takeIf { animeTitles })?.let { Tmdb.cachedLocal(it, meta.type) })
    }
    var looking by remember(meta.id, meta.type, key, languages) { mutableStateOf(wanted && direct != null && local == null) }
    if (wanted && local == null) {
        LaunchedEffect(meta.id, meta.type, key, languages) {
            try {
                if (Perf.isTv) delay(200) // A held key passes over cards without looking each one up.
                val id = direct ?: AnimeInfo.imdbFor(meta.id) ?: return@LaunchedEffect
                local = Tmdb.localized(key!!, id, meta.type)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The title keeps its own name and poster.
            } finally {
                looking = false
            }
        }
    }
    val wait = rememberArtWait(Triple(meta.id, key, languages), looking)
    return LocalCard(local?.first, local?.second?.takeIf { direct != null && !wait.late }, wait.waiting)
}

/**
 * The one poster a title shows anywhere: your poster service's, else TMDB's in your poster language, else
 * its English one, else the title's own. Pending while that is being worked out, so nothing is swapped.
 */
@Composable
internal fun rememberTitlePoster(meta: Meta): ServiceArt {
    val service = rememberServiceArtworkState(meta)
    val local = rememberLocalCard(meta)
    val waiting = service.pending || service.url == null && local.pending
    return ServiceArt(if (waiting) null else service.url ?: local.poster ?: meta.poster, waiting)
}

/** [rememberTitlePoster] drawn to fill its place; one that doesn't load gives way to the title's own. */
@Composable
internal fun TitlePoster(meta: Meta, contentDescription: String?, modifier: Modifier = Modifier) {
    val poster = rememberTitlePoster(meta).url
    var failed by remember(poster) { mutableStateOf(false) }
    // Drawn while empty too: a caller's own background and size stay in place until the poster comes.
    AsyncImage(
        rememberPosterSwap(meta.id, if (failed) meta.poster else poster) ?: if (failed) meta.poster else poster, contentDescription,
        contentScale = ContentScale.Crop, onError = { if (poster != null && poster != meta.poster) failed = true }, modifier = modifier,
    )
}

/** TMDB's poster without text for a phone's hero, or null while it is asked for or when there is none. */
@Composable
internal fun rememberTextlessPoster(meta: Meta): ServiceArt {
    val key = HarborDisplay.tmdbKey
    var url by remember(meta.id, key) { mutableStateOf(Tmdb.cachedTextlessPoster(meta)) }
    var looking by remember(meta.id, key) { mutableStateOf(url == null && key != null) }
    if (looking) LaunchedEffect(meta.id, key) {
        try { url = Tmdb.textlessPoster(key!!, meta) } finally { looking = false }
    }
    val wait = rememberArtWait(meta.id to key, looking, limitMs = 1_500, graceMs = 0)
    return ServiceArt(url.takeUnless { wait.late }, wait.waiting)
}

/**
 * Service artwork shared by poster and TV cards, with PC's posterPending: while a poster service waits
 * for the title's IMDb or TMDB id, the card shows no poster instead of the addon's, then the service's.
 * Missing ids or failed images keep the addon's art.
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
    val wait = rememberArtWait(listOf(meta.id, custom, rpdb, key, landscape, language), candidate == null && looking)
    return ServiceArt(candidate.takeUnless { wait.late }, wait.waiting)
}
