package app.harbor.android.ui.tv

import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.PlayArrow
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.CwItem
import app.harbor.android.data.Meta
import app.harbor.android.data.Tmdb
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.perf.Perf
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.ImdbBadge
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Harbor PC's Big Picture (src/views/big-picture: bp-home, bp-spotlight, bp-rail, bp-row, bp-tile,
// bp-cw-row, bp-service-row, bp-hint-bar, bp-ambient-layers), drawn for a 960 x 540 dp television
// and scaled with the screen's height.

/** One row of the Big Picture home: Continue Watching cards, service tiles, or posters. */
class TvRow(
    val key: String,
    val title: String,
    val metas: List<Meta> = emptyList(),
    val cw: List<CwItem> = emptyList(),
    val services: List<TvService> = emptyList(),
    /** The header's link while the row holds focus ("Your library ›", "All movies ›"). */
    val action: String? = null,
    val onAction: (() -> Unit)? = null,
)

/** Which cards a row holds: Continue watching, services or posters. */
private val TvRow.kind: Int get() = when { cw.isNotEmpty() -> 0; services.isNotEmpty() -> 1; else -> 2 }

class TvService(val key: String, val name: String, val logo: String, val tint: Color, val onOpen: () -> Unit)

internal fun posterOccurrenceKeys(metas: List<Meta>): List<String> {
    val occurrences = HashMap<String, Int>()
    return metas.map { meta ->
        val occurrence = occurrences.getOrDefault(meta.id, 0)
        occurrences[meta.id] = occurrence + 1
        "${meta.id}:$occurrence"
    }
}

internal fun posterFocusIndex(keys: List<String>, focusedKey: String?, previousIndex: Int): Int {
    if (focusedKey == null || keys.getOrNull(previousIndex) == focusedKey) return previousIndex
    // A retained poster can move without emitting a new focus event.
    return keys.indexOf(focusedKey).takeIf { it >= 0 } ?: previousIndex
}

/** The brand tints of Harbor PC's lib/providers/streaming.ts. */
val TvServiceTints: Map<String, Color> = mapOf(
    "netflix" to 0xFFE50914, "disney" to 0xFF0E47A1, "hulu" to 0xFF1CE783, "prime" to 0xFF00A8E1,
    "apple" to 0xFFFFFFFF, "max" to 0xFF9B6CFF, "paramount" to 0xFF0064FF, "peacock" to 0xFFFF7112,
    "crunchyroll" to 0xFFF47521, "amcplus" to 0xFF0A9BD8, "starz" to 0xFFFFFFFF, "shudder" to 0xFFE4181C,
    "tubi" to 0xFF7C3AED, "plutotv" to 0xFF2B2D7C, "roku" to 0xFF662D91, "fubo" to 0xFFFA4616,
    "mgmplus" to 0xFFC6A15B, "philo" to 0xFFE5177E, "britbox" to 0xFF163BD6, "acorntv" to 0xFF6E9F4B,
    "mubi" to 0xFF2563C9, "curiositystream" to 0xFF0089CF, "kanopy" to 0xFFE4552A, "hoopla" to 0xFF0077C8,
    "pbs" to 0xFF2638C4, "cw" to 0xFF2BA84A, "hidive" to 0xFF00AEEF,
).mapValues { Color(it.value) }

// --bp-void: the canvas a step darker, behind the focus ring and under the scrims.
internal val Void get() = HarborColors.Rail
internal val FocusStroke get() = HarborColors.Ink.copy(alpha = 0.86f)
internal val Panel get() = androidx.compose.ui.graphics.lerp(HarborColors.Canvas, HarborColors.Surface, 0.6f)
private val PanelPainter get() = androidx.compose.ui.graphics.painter.ColorPainter(Panel)
internal val Edge2 get() = HarborColors.Ink.copy(alpha = 0.18f)

/** One unit of the 540 dp design height, so a 720 dp television draws the same picture larger. */
internal val LocalUnit = staticCompositionLocalOf { 1f }

@Composable internal fun u(v: Float): Dp = (v * LocalUnit.current).dp
@Composable internal fun s(v: Float): TextUnit = (v * LocalUnit.current).sp

/** Whole details for the spotlight, fetched once per title (TMDB in your languages, else the addon's meta). */
internal object TvEnrich {
    // Spotlight metadata survives navigation, but stays bounded on a small heap.
    private val cache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Meta>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Meta>?): Boolean =
                size > if (Perf.tier == app.harbor.android.perf.DeviceTier.LOW) 32 else 128
        }
    )

    /** Per language: after a language change the spotlight fetches the new text. */
    private fun key(id: String) = "$id|${Tmdb.languageKey}"

    fun cached(id: String): Meta? = cache[key(id)]

    fun clearCache() = cache.clear()

    suspend fun load(meta: Meta, tmdbKey: String?, metaAddons: suspend () -> List<app.harbor.android.data.Addon>): Meta = coroutineScope {
        val cacheKey = key(meta.id)
        cache[cacheKey]?.let { return@coroutineScope it }
        // Library items can carry blank art ("" from Stremio): blank is missing, so it gets looked up.
        var out = meta.copy(background = meta.background?.takeIf { it.isNotBlank() }, logo = meta.logo?.takeIf { it.isNotBlank() })
        val imdb = meta.id.substringBefore(':').takeIf { it.startsWith("tt") }
        val ofTmdb = meta.id.startsWith("tmdb:")
        // An answer that never came isn't kept: the title would stay in the wrong language for the session.
        var failed = false
        suspend fun <T> ask(block: suspend () -> T?): T? = try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { failed = true; null }
        // All at once: the spotlight's words wait for the slowest.
        val missing = out.description.isNullOrBlank() || out.background == null || out.genres.isNullOrEmpty() || !ofTmdb && out.logoUrl == null
        val addon = if (!missing) null else async { ask { app.harbor.android.data.AddonClient.meta(metaAddons(), meta.type, imdb ?: meta.id) } }
        // Anime in another language: TMDB's text through the anime id map's IMDb id.
        val details = if (tmdbKey == null || imdb == null && !(Tmdb.localizes && app.harbor.android.data.AnimeInfo.isAnimeId(meta.id))) null else async {
            ask {
                val id = imdb ?: (app.harbor.android.data.AnimeInfo.cardIds(meta.id) ?: error("The anime id map didn't answer")).imdb?.takeIf { it.startsWith("tt") }
                id?.let { Tmdb.details(tmdbKey, it, meta.type) }
            }
        }
        // TMDB's rows come translated, but without their logos.
        val logo = if (tmdbKey == null || !ofTmdb || out.logo != null) null else async { ask { Tmdb.logo(tmdbKey, meta) } }
        addon?.await()?.let { full ->
            out = out.copy(
                description = out.description?.takeIf { it.isNotBlank() } ?: full.description,
                background = out.background ?: full.background?.takeIf { it.isNotBlank() },
                logo = out.logo ?: full.logo?.takeIf { it.isNotBlank() },
                genres = out.genres?.takeIf { it.isNotEmpty() } ?: full.genres,
                runtime = out.runtime ?: full.runtime,
                imdbRating = out.imdbRating ?: full.imdbRating,
                releaseInfo = out.releaseInfo ?: full.releaseInfo,
            )
        }
        details?.await()?.let { d ->
            out = out.copy(
                name = d.title?.takeIf { it.isNotBlank() } ?: out.name,
                description = d.overview?.takeIf { it.isNotBlank() } ?: out.description,
                background = d.backdrop ?: out.background,
                logo = d.logo ?: out.logo,
                genres = d.genres.takeIf { it.isNotEmpty() } ?: out.genres,
                runtime = d.runtimeMinutes?.let { "$it min" } ?: out.runtime,
            )
        }
        logo?.await()?.let { out = out.copy(logo = it) }
        if (!failed) cache[cacheKey] = out
        out
    }
}

/**
 * Big Picture's Home: the spotlight describes whichever card holds focus over that title's
 * backdrop, and the rail slides so the focused row always sits right under it (rows above fade
 * out of the way, as in bp-rail). Left, right, up and down move the ring; OK opens.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvBigPictureHome(
    rows: List<TvRow>,
    tmdbKey: String?,
    metaAddons: suspend () -> List<app.harbor.android.data.Addon>,
    onOpen: (Meta) -> Unit,
    onResume: (CwItem) -> Unit,
    /** Which section this is (Home, Movies, Shows, Anime): a new one starts its spotlight over. */
    viewKey: Any? = null,
) {
    val shown = remember(rows) { rows.filter { it.metas.isNotEmpty() || it.cw.isNotEmpty() || it.services.isNotEmpty() } }
    if (shown.isEmpty()) return
    // The spotlight's subject: the focused card's title, seeded with the first card of the first row.
    val seed = shown.first().let { it.cw.firstOrNull()?.meta ?: it.metas.firstOrNull() }
    val subject = remember(viewKey) { mutableStateOf(seed) }
    // On the streaming row the spotlight names the service instead (bp-section's band identity).
    val band = remember(viewKey) { mutableStateOf<TvService?>(null) }
    // By key, not position: rows that arrive above (Continue watching, trackers) shift the positions.
    var activeKey by remember(viewKey) { mutableStateOf<String?>(null) }
    // The row you opened a title from. Its card can be in several rows, so Back returns to the row, which knows its card.
    var leftKey by androidx.compose.runtime.saveable.rememberSaveable(viewKey?.toString()) { mutableStateOf<String?>(null) }
    val returning = remember(viewKey) { leftKey?.takeIf { key -> TvReturnFocus.target != null && shown.any { it.key == key } } }
    val activeRow = remember(shown, viewKey) {
        derivedStateOf(structuralEqualityPolicy()) {
            val key = activeKey
            shown.indexOfFirst { it.key == key }.coerceAtLeast(0)
        }
    }
    // Up asks the row above for the ring by hand: it has scrolled out of the rail, so the focus search
    // would pass over it.
    var focusRowAbove by remember { mutableStateOf<String?>(null) }
    val onFocusMeta: (Meta) -> Unit = remember(subject, band) { { subject.value = it; band.value = null } }
    val onFocusService: (TvService) -> Unit = remember(band) { { band.value = it } }
    val firstFocus = remember { FocusRequester() }
    // Set once Home has put the ring on its first card, until the remote is used.
    var untouched by remember(viewKey) { mutableStateOf(false) }
    val firstKey = shown.first().key
    val firstCard = shown.first().let { it.cw.firstOrNull()?.meta?.id ?: it.services.firstOrNull()?.key ?: it.metas.firstOrNull()?.id }
    // Jump back in can arrive, or arrive in a new order, after that card took the ring, which then left
    // the screen with it: until you move, the ring goes to whichever card is first.
    LaunchedEffect(firstKey, firstCard) {
        if (!untouched || activeKey == null) return@LaunchedEffect
        // Until the rail is laid out again, its first card is still the old one.
        repeat(2) { withFrameNanos { } }
        if (!untouched) return@LaunchedEffect
        activeKey = firstKey
        focusRowAbove = firstKey
    }

    // No page colour here: the backdrop below paints it inside its own layer.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val unit = (maxHeight.value / 540f).coerceIn(0.8f, 2.2f)
        CompositionLocalProvider(LocalUnit provides unit) {
            val railTop = u(214f)
            TvHomeSpotlight(subject, band, seed, tmdbKey, metaAddons, railTop)
            // The rail: rows below the spotlight, scrolled by the remote alone. Each section has its own, so one opens at its top.
            val listState = androidx.compose.runtime.saveable.rememberSaveable(viewKey?.toString(), saver = LazyListState.Saver) { LazyListState() }
            FollowActiveRow(activeRow, listState)
            val drawn = rememberRowsIn(shown, viewKey?.toString())
            CompositionLocalProvider(LocalBringIntoViewSpec provides NoScroll, LocalHomeFocusRestore provides (LocalHomeFocusRestore.current && returning == null)) {
                LazyColumn(
                    state = listState,
                    userScrollEnabled = false,
                    verticalArrangement = Arrangement.spacedBy(u(22f)),
                    contentPadding = PaddingValues(bottom = maxHeight),
                    modifier = Modifier.fillMaxSize().padding(top = railTop).onPreviewKeyEvent { untouched = false; false },
                ) {
                    // By kind, so a row scrolled away is reused only for a row of the same cards.
                    itemsIndexed(drawn, key = { _, row -> row.key }, contentType = { _, row -> row.kind }) { index, row ->
                        val position by remember(index, activeRow) {
                            derivedStateOf(structuralEqualityPolicy()) { index.compareTo(activeRow.value) }
                        }
                        val takeFocus by remember(row.key) {
                            derivedStateOf(structuralEqualityPolicy()) { focusRowAbove == row.key }
                        }
                        // Rows above step out of the way; rows below wait, dimmed, until the ring reaches them.
                        val shade = when (position) {
                            -1 -> 0f
                            1 -> 0.42f
                            else -> 1f
                        }
                        // Read while drawing: read here, each frame of the fade composed the row again.
                        val alpha = if (Perf.motion) animateFloatAsState(shade, tween(160), label = "rowfade") else null
                        // ModulateAlpha fades each drawing as it's made: no offscreen copy of the dimmed rows every frame.
                        Box(
                            Modifier.graphicsLayer { this.alpha = alpha?.value ?: shade; compositingStrategy = CompositingStrategy.ModulateAlpha }
                                .onFocusChanged { if (it.hasFocus) { activeKey = row.key; leftKey = row.key } }
                                .onPreviewKeyEvent { e ->
                                    if (index > 0 && e.type == KeyEventType.KeyDown && e.key.nativeKeyCode == KeyEvent.KEYCODE_DPAD_UP) {
                                        activeKey = shown[index - 1].key
                                        focusRowAbove = shown[index - 1].key
                                        true
                                    } else false
                                },
                        ) {
                            TvRailRow(
                                row, active = position == 0,
                                takeFocus = takeFocus,
                                onFocusTaken = { focusRowAbove = null },
                                firstFocus = if (index == 0) firstFocus else null,
                                onFocusMeta = onFocusMeta,
                                onFocusService = onFocusService,
                                onOpen = onOpen, onResume = onResume,
                            )
                        }
                    }
                }
            }
            // The hint bar sits on a fade of its own, so the rows under it never fight its text.
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(u(64f))
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.55f to Void.copy(alpha = 0.78f), 1f to Void.copy(alpha = 0.92f))),
            )
            HintBar(Modifier.align(Alignment.BottomEnd))
        }
    }
    // A row drawn anew takes the ring with it (its titles changed, or it moved): back to where it was.
    val nav = LocalTvNav.current
    LaunchedEffect(nav?.stray) {
        while (nav?.stray == true) {
            delay(250)
            if (nav.stray) activeKey?.let { focusRowAbove = it }
        }
    }
    // Home opens on the first card (bp-home's seed), unless a title opened from here takes it back. So does
    // each section: with its rows already in memory it opens within this same page.
    LaunchedEffect(viewKey) {
        // Back from a title opened elsewhere (a "More like this" pick): no card here claims it, so the
        // first card takes focus after all rather than leaving Home with no ring.
        val pending = TvReturnFocus.target
        if (returning != null) {
            TvReturnFocus.clearIf(pending)
            activeKey = returning
            focusRowAbove = returning
            return@LaunchedEffect
        }
        if (pending != null) {
            delay(400)
            if (TvReturnFocus.target != pending) return@LaunchedEffect
            TvReturnFocus.clearIf(pending)
        }
        repeat(20) {
            if (runCatching { firstFocus.requestFocus() }.isSuccess) { untouched = true; return@LaunchedEffect }
            withFrameNanos { }
        }
    }
}

@Composable
private fun TvHomeSpotlight(
    subject: MutableState<Meta?>,
    band: State<TvService?>,
    seed: Meta?,
    tmdbKey: String?,
    metaAddons: suspend () -> List<app.harbor.android.data.Addon>,
    railTop: Dp,
) {
    val requested = subject.value ?: seed
    val requestedService = band.value
    val low = Perf.tier == app.harbor.android.perf.DeviceTier.LOW
    var settled by remember { mutableStateOf(requested to requestedService) }
    // When the subject last changed. A press after a pause shows its title at once; a held key or quick
    // presses settle first, so the logo, the story and the backdrop are laid out once for the card you
    // stop on instead of once for every card the ring passes.
    val lastMove = remember { longArrayOf(0L) }
    LaunchedEffect(requested, requestedService) {
        // Let the ring move immediately; settle all spotlight content together.
        val now = android.os.SystemClock.uptimeMillis()
        val scrubbing = now - lastMove[0] < SPOTLIGHT_SCRUB_MS
        lastMove[0] = now
        if (low) delay(200) else if (scrubbing) delay(SPOTLIGHT_SETTLE_MS)
        settled = requested to requestedService
    }
    val (current, service) = settled
    if (subject.value == null && seed != null) {
        SideEffect { if (subject.value == null) subject.value = seed }
    }
    val enriched = rememberEnriched(current, tmdbKey, metaAddons)
    if (service != null) ServiceAmbient(service) else TvAmbient(enriched.first, waiting = enriched.second)
    // The title and its words stay inside the safe edge, however tall the logo.
    val spotlight = Modifier.fillMaxWidth().height(railTop - u(22f)).padding(top = TvInsets.SafeY)
    if (service != null) ServiceSpotlight(service, spotlight)
    else Spotlight(enriched.first, spotlight, waiting = enriched.second)
}

/** Presses closer together than this count as passing over cards rather than stopping on one. */
private const val SPOTLIGHT_SCRUB_MS = 400L

/** How long the ring rests on a card, while passing over cards, before the spotlight describes it. */
private const val SPOTLIGHT_SETTLE_MS = 160L

@Composable
private fun FollowActiveRow(activeRow: State<Int>, listState: LazyListState) {
    val index = activeRow.value
    LaunchedEffect(index) {
        if (Perf.motion) listState.animateScrollToItem(index) else listState.scrollToItem(index)
    }
}

@Composable
private fun rememberEnriched(meta: Meta?, tmdbKey: String?, metaAddons: suspend () -> List<app.harbor.android.data.Addon>): Pair<Meta?, Boolean> {
    var out by remember { mutableStateOf(meta) }
    var looking by remember(meta?.id, HarborDisplay.textLanguages) { mutableStateOf(meta != null && TvEnrich.cached(meta.id) == null) }
    LaunchedEffect(meta?.id, HarborDisplay.textLanguages) {
        if (meta == null) { out = null; return@LaunchedEffect }
        // The copy changes on the frame focus lands; the details catch up a moment later.
        val cached = TvEnrich.cached(meta.id)
        out = cached ?: meta
        if (cached != null) return@LaunchedEffect
        if (Perf.motion) delay(180) // LOW already settled the subject above.
        try { out = TvEnrich.load(meta, tmdbKey, metaAddons) } finally { looking = false }
    }
    // The backdrop, logo and words wait for the details; ones that come too late leave the title's own up.
    val wait = app.harbor.android.ui.rememberArtWait(meta?.id to HarborDisplay.textLanguages, looking)
    val shown = if (wait.late && meta != null) remember(out, meta) {
        out?.copy(
            name = meta.name, logo = meta.logoUrl,
            background = meta.background?.takeIf { it.isNotBlank() } ?: out?.background,
            description = meta.description?.takeIf { it.isNotBlank() } ?: out?.description,
        )
    } else out
    return shown to wait.waiting
}

// ---- Ambient backdrop (bp-ambient-layers) ----

@Composable
internal fun TvAmbient(meta: Meta?, headers: Map<String, String> = emptyMap(), waiting: Boolean = false) {
    val context = LocalContext.current
    // The backdrop settles: scrubbing a row doesn't decode one image per card.
    // [waiting]: which backdrop it will be isn't known yet, so the one on screen stays.
    var art by remember { mutableStateOf(meta?.background?.takeUnless { waiting }) }
    LaunchedEffect(meta?.background, waiting) {
        if (waiting) return@LaunchedEffect
        val next = meta?.background
        if (next == art) return@LaunchedEffect
        delay(if (art == null) 0 else 260)
        art = next
    }
    // The page colour is the window's own (nothing paints it again), the art is drawn straight onto
    // it, and all of the shading is a single layer the GPU keeps: the art changes with every focus
    // move, but the shading never does, so each frame puts it on screen in one pass instead of six.
    Box(Modifier.fillMaxSize()) {
        // The art takes the right 76 % of the screen.
        Box(Modifier.fillMaxHeight().fillMaxWidth(0.76f).align(Alignment.TopEnd)) {
            val layer: @Composable (String, Modifier, () -> Unit) -> Unit = { url, modifier, onLoaded ->
                val request = remember(url) { ImageRequest.Builder(context).data(url).size(1280, 720).precision(Precision.INEXACT).apply { headers.forEach { (k, v) -> addHeader(k, v) } }.build() }
                AsyncImage(request, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, onSuccess = { onLoaded() }, modifier = modifier.fillMaxSize())
            }
            if (Perf.motion) AmbientFade(art, layer) else art?.let { androidx.compose.runtime.key(it) { layer(it, Modifier) {} } }
        }
        // The art fading in from its left edge (ENVELOPE), scrim-side, the page fade at the bottom, the
        // top fade and the void behind the copy.
        Box(
            Modifier.fillMaxSize().then(LowTierLayer).drawWithCache {
                val artLeft = size.width * 0.24f
                val envelope = Brush.horizontalGradient(
                    0f to HarborColors.Canvas, 0.17f to HarborColors.Canvas.copy(alpha = 0.5f), 0.38f to Color.Transparent,
                    startX = artLeft, endX = size.width,
                )
                val side = Brush.horizontalGradient(
                    0f to Void.copy(alpha = 0.82f), 0.3f to Void.copy(alpha = 0.52f), 0.52f to Void.copy(alpha = 0.16f), 0.7f to Color.Transparent,
                    endX = size.width,
                )
                val floor = Brush.verticalGradient(
                    0.42f to Color.Transparent, 0.62f to HarborColors.Canvas.copy(alpha = 0.55f), 0.8f to HarborColors.Canvas.copy(alpha = 0.92f), 1f to HarborColors.Canvas,
                    endY = size.height,
                )
                val top = Brush.verticalGradient(0f to Void.copy(alpha = 0.8f), 0.26f to Color.Transparent, endY = size.height)
                val left = Brush.radialGradient(
                    0f to Void, 0.38f to Void.copy(alpha = 0.55f), 0.7f to Color.Transparent,
                    center = Offset(size.width * 0.08f, size.height * 0.38f), radius = size.width * 0.75f,
                )
                val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
                shading("ambient") {
                    // The art and the words swap sides in Arabic, so the shading between them does too.
                    scale(if (rtl) -1f else 1f, 1f) {
                        drawRect(envelope, topLeft = Offset(artLeft, 0f), size = Size(size.width - artLeft, size.height))
                        drawRect(side)
                        drawRect(left)
                    }
                    drawRect(floor)
                    drawRect(top)
                }
            },
        )
    }
}

/**
 * The next backdrop fading in over the one on screen, once it has loaded (never through an empty frame).
 * Crossfade faded each picture through its layer's alpha, which put both near full-screen pictures
 * through offscreen buffers on every frame of the fade; here only the new one fades, by drawing itself
 * at that alpha (ModulateAlpha), and the old one stays opaque under it.
 */
@Composable
private fun AmbientFade(art: String?, layer: @Composable (String, Modifier, () -> Unit) -> Unit) {
    var under by remember { mutableStateOf(art) }
    var over by remember { mutableStateOf<String?>(null) }
    val fade = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(art) {
        when {
            art == under -> over = null
            art == null -> { under = null; over = null }
            else -> {
                // A fade more than half done is kept: the next one starts from it.
                if (over != null && fade.value >= 0.5f) under = over
                fade.snapTo(0f)
                over = art
            }
        }
    }
    val fading = Modifier.graphicsLayer { alpha = fade.value; compositingStrategy = CompositingStrategy.ModulateAlpha }
    // By address, so the picture that finishes fading in keeps its image as it becomes the one under.
    for (url in listOfNotNull(under, over).distinct()) androidx.compose.runtime.key(url) {
        layer(url, if (url == over) fading else Modifier) {
            if (url == over) scope.launch {
                // Interrupted by a newer backdrop (snapTo above), which then fades in from this one.
                fade.animateTo(1f, tween(520))
                if (over == url) { under = url; over = null }
            }
        }
    }
}

// ---- Spotlight (bp-spotlight) ----

@Composable
private fun Spotlight(meta: Meta?, modifier: Modifier, waiting: Boolean) {
    Box(modifier) {
        // Nothing until the logo and the story in your language are known: no name or English text first.
        if (meta == null || waiting) return@Box
        Column(
            Modifier.align(Alignment.BottomStart).padding(horizontal = TvInsets.Gutter),
            verticalArrangement = Arrangement.Bottom,
        ) {
            // Measured last, in whatever height the facts and description leave.
            Box(Modifier.weight(1f, fill = false)) { SpotlightTitle(meta) }
            Spacer(Modifier.height(u(9f)))
            Row(horizontalArrangement = Arrangement.spacedBy(u(9f)), verticalAlignment = Alignment.CenterVertically) {
                meta.imdbRating?.takeIf { it.isNotBlank() && !meta.id.startsWith("kitsu:") && !meta.id.startsWith("mal:") }?.let { ImdbBadge(it) }
                val facts = listOfNotNull(meta.year, meta.runtime?.takeIf { it.isNotBlank() }, meta.genres?.take(3)?.takeIf { it.isNotEmpty() }?.joinToString(", "))
                facts.forEach { Text(it, color = HarborColors.InkSubtle, fontSize = s(9f), fontWeight = FontWeight.SemiBold, maxLines = 1, style = androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Content)) }
            }
            meta.description?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(u(10f)))
                Text(
                    it,
                    color = HarborColors.InkMuted,
                    fontSize = s(11f),
                    lineHeight = s(17.5f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                    modifier = Modifier.widthIn(max = u(300f)),
                )
            }
        }
    }
}

@Composable
private fun SpotlightTitle(meta: Meta) {
    var failed by remember(meta.id, meta.logoUrl) { mutableStateOf(false) }
    val logo = meta.logoUrl
    if (logo != null && !failed) {
        val tone = app.harbor.android.ui.rememberToneLogo(logo)
        AsyncImage(
            tone.request, meta.name,
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomStart,
            colorFilter = tone.filter,
            onSuccess = tone.onSuccess,
            onError = { failed = true },
            modifier = Modifier.heightIn(max = u(88f)).widthIn(max = u(215f)),
        )
    } else {
        NameText(
            meta.name,
            color = HarborColors.Ink,
            fontSize = s(27f),
            lineHeight = s(30f),
            letterSpacing = (-0.5).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = u(235f)),
        )
    }
}

// ---- Rail rows (bp-row, bp-cw-row, bp-service-row) ----

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvRailRow(
    row: TvRow,
    active: Boolean,
    takeFocus: Boolean,
    onFocusTaken: () -> Unit,
    firstFocus: FocusRequester?,
    onFocusMeta: (Meta) -> Unit,
    onFocusService: (TvService) -> Unit,
    onOpen: (Meta) -> Unit,
    onResume: (CwItem) -> Unit,
) {
    val seeAll = remember { FocusRequester() }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    // The header's link takes focus only from Right at the row's end, never from Up out of the next row.
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) { if (armed) runCatching { seeAll.requestFocus() } }
    val count = row.cw.size.takeIf { it > 0 } ?: row.services.size.takeIf { it > 0 } ?: row.metas.size
    val posterKeys = remember(row.metas) { posterOccurrenceKeys(row.metas) }
    // Kept while the row is out of the rail, so coming back up lands on the card you left.
    var focusedIndex by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(-1) }
    var focusedPosterKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    fun lastFocusedIndex() = posterFocusIndex(posterKeys, focusedPosterKey, focusedIndex)
    val cardFocus = remember { mutableMapOf<Int, FocusRequester>() }
    fun cardRequester(i: Int) = if (i == 0 && firstFocus != null) firstFocus else cardFocus.getOrPut(i) { FocusRequester() }
    val rowState = rememberLazyListState()
    if (takeFocus) LaunchedEffect(Unit) {
        val restoreIndex = lastFocusedIndex().coerceIn(0, (count - 1).coerceAtLeast(0))
        // A requester cannot focus a card outside the lazy window.
        if (rowState.layoutInfo.visibleItemsInfo.none { it.index == restoreIndex }) {
            rowState.scrollToItem(restoreIndex)
        }
        // The row may still be coming back into the rail: try for a few frames.
        repeat(20) {
            // The row can be shorter now (a finished title left Continue watching): the nearest card.
            val target = lastFocusedIndex().coerceIn(0, (count - 1).coerceAtLeast(0))
            if (runCatching { cardRequester(target).requestFocus() }.isSuccess) { focusedIndex = target; onFocusTaken(); return@LaunchedEffect }
            delay(16)
        }
        onFocusTaken()
    }
    Column {
        RowHeader(row, active, seeAll, armed) { armed = it }
        val gutterPx = with(LocalDensity.current) { TvInsets.Gutter.toPx() }
    // Jump back in reorders as you watch: the newest goes first, so the row starts over at it
    // instead of opening part-way along where it was left.
    val firstCw = row.cw.firstOrNull()?.meta?.id
    var seenFirst by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(firstCw) {
        if (firstCw != null && firstCw != seenFirst) {
            if (seenFirst != null) rowState.scrollToItem(0)
            seenFirst = firstCw
        }
    }
    // Any reorder while you're elsewhere (back from a title): the row keeps its place by card, so the
    // old first card stayed at the edge with the new first one cut off before it. Start over instead.
    var rowFocused by remember { mutableStateOf(false) }
    val cwIds = row.cw.map { it.meta.id }
    LaunchedEffect(cwIds) {
        if (cwIds.isNotEmpty() && !rowFocused && !takeFocus && rowState.firstVisibleItemIndex + rowState.firstVisibleItemScrollOffset > 0) rowState.scrollToItem(0)
    }
        // The focused card keeps to the gutter as the row moves under it.
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember(gutterPx) { startAligned(gutterPx) }) {
            LazyRow(
                state = rowState,
                contentPadding = PaddingValues(start = TvInsets.Gutter, end = TvInsets.Gutter, top = u(6f), bottom = u(12f)),
                horizontalArrangement = Arrangement.spacedBy(u(when { row.services.isNotEmpty() -> 10f; row.cw.isNotEmpty() -> 23f; else -> 21f })),
                modifier = Modifier.onFocusChanged { rowFocused = it.hasFocus }.onPreviewKeyEvent { e ->
                    // Right from the last card reaches the header's link (bp-row-header's see-all).
                    if (e.type == KeyEventType.KeyDown && e.key.nativeKeyCode == (if (rtl) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT) &&
                        row.onAction != null && lastFocusedIndex() == count - 1
                    ) { armed = true; true } else false
                },
            ) {
                when {
                    row.cw.isNotEmpty() -> itemsIndexed(row.cw, key = { _, it -> it.meta.id }) { i, item ->
                        CwTile(item, cardRequester(i), { focusedIndex = i; focusedPosterKey = null; onFocusMeta(item.meta) }) { onResume(item) }
                    }
                    row.services.isNotEmpty() -> itemsIndexed(row.services, key = { _, it -> it.key }) { i, service ->
                        ServiceTile(service, cardRequester(i)) { focusedIndex = i; focusedPosterKey = null; onFocusService(service) }
                    }
                    else -> itemsIndexed(row.metas, key = { i, _ -> posterKeys[i] }) { i, meta ->
                        PosterTile(meta, cardRequester(i), {
                            focusedIndex = i
                            focusedPosterKey = posterKeys[i]
                            onFocusMeta(meta)
                        }) { onOpen(meta) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowHeader(row: TvRow, active: Boolean, seeAll: FocusRequester, armed: Boolean, onArmed: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = TvInsets.Gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            row.title, color = HarborColors.Ink, fontSize = s(17f), fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        val action = row.action
        val onAction = row.onAction
        if (action != null && onAction != null) {
            val source = remember { MutableInteractionSource() }
            val focused by source.collectIsFocusedAsState()
            // Printed while the row holds the ring, so where it leads is taught rather than hidden.
            Row(
                Modifier.graphicsLayer { alpha = if (active || focused) 1f else 0f }
                    .clip(RoundedCornerShape(50))
                    // Its own dark ground: over a bright backdrop the words alone could not be read.
                    .background(if (focused) HarborColors.Ink else HarborColors.Canvas.copy(alpha = 0.72f))
                    .focusRequester(seeAll)
                    .focusProperties { canFocus = armed }
                    .onFocusChanged { if (!it.isFocused && armed && !it.hasFocus) onArmed(false) }
                    .clickable(interactionSource = source, indication = null, onClick = onAction)
                    .padding(horizontal = u(9f), vertical = u(3f)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val tint = if (focused) HarborColors.Canvas else HarborColors.Ink.copy(alpha = 0.86f)
                Text(action, color = tint, fontSize = s(13f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = tint, modifier = Modifier.size(u(13f)))
            }
        }
    }
}

/** The card coming forward on focus: a 3 % lift, a 2 dp gap in the void and a 2 dp light ring (bp-tokens). */
private const val FOCUSED_TILE_SCALE = 1.03f

@Composable
internal fun Modifier.bpFocus(focused: Boolean, radius: Dp): Modifier {
    val targetScale = if (focused) FOCUSED_TILE_SCALE else 1f
    // Read while drawing, not here: here, every frame of the lift composed the whole card again.
    val lift = if (Perf.motion) animateFloatAsState(targetScale, tween(190), label = "lift") else null
    val density = LocalDensity.current
    val r = with(density) { radius.toPx() }
    val gap = with(density) { 2.dp.toPx() }
    return this
        .graphicsLayer { val scale = lift?.value ?: targetScale; scaleX = scale; scaleY = scale; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f) }
        .drawBehind {
            if (!focused) return@drawBehind
            drawRoundRect(FocusStroke, Offset(-2 * gap, -2 * gap), Size(size.width + 4 * gap, size.height + 4 * gap), CornerRadius(r + 2 * gap))
            drawRoundRect(Void, Offset(-gap, -gap), Size(size.width + 2 * gap, size.height + 2 * gap), CornerRadius(r + gap))
        }
}

@Composable
internal fun TvTileBox(
    width: Dp,
    ratio: Float,
    radius: Dp,
    focus: FocusRequester?,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    background: Color = Panel,
    content: @Composable androidx.compose.foundation.layout.BoxScope.(focused: Boolean) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(radius)
    Box(
        Modifier.width(width).aspectRatio(ratio)
            .bpFocus(focused, radius)
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clip(shape)
            .background(background)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
    ) { content(focused) }
}

@Composable
internal fun PosterTile(meta: Meta, focus: FocusRequester?, onFocused: () -> Unit, width: Dp? = null, onClick: () -> Unit) {
    val context = LocalContext.current
    val restore = LocalHomeFocusRestore.current
    val requester = focus ?: remember { FocusRequester() }
    val local = app.harbor.android.ui.rememberLocalCard(meta, animeTitles = true)
    val ownPoster = local.poster ?: meta.poster
    val service = app.harbor.android.ui.rememberServiceArtworkState(meta)
    var serviceFailed by remember(service.url) { mutableStateOf(false) }
    // No picture until it is known which one: the title's own first, then another over it, loaded two.
    val waiting = service.pending || (service.url == null || serviceFailed) && local.pending
    val poster = if (waiting) null else if (serviceFailed) ownPoster else service.url ?: ownPoster
    val title = local.title ?: meta.name
    // The card's grey shows only until its poster arrives: under a loaded poster it would be one more
    // full-card pass for the TV's GPU on every frame.
    TvTileBox(
        width ?: u(121f), 2f / 3f, u(5f), requester, onFocused, onClick = { TvReturnFocus.mark(meta.id); onClick() },
        background = if (poster == null) Panel else Color.Transparent,
    ) { focused ->
        val request = remember(poster) { poster?.let { ImageRequest.Builder(context).data(it).size(Perf.posterWidthPx, (Perf.posterWidthPx * 1.5f).toInt()).build() } }
        val swap = app.harbor.android.ui.rememberPosterSwap(meta.id, poster) { size(Perf.posterWidthPx, (Perf.posterWidthPx * 1.5f).toInt()) }
        if (request != null) AsyncImage(
            swap ?: request, title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            onError = { serviceFailed = true },
            placeholder = if (swap == null) PanelPainter else null, error = PanelPainter, fallback = PanelPainter,
        )
        CardTag(meta, Modifier.align(Alignment.TopStart))
        // The title shows on the focused card (or a card with no art), over a fade (bp-tile).
        val titled = poster == null && !waiting || focused && !HarborDisplay.settings.hidePosterTitles
        if (titled) Box(Modifier.fillMaxSize().background(PosterTitleFade))
        // The title sits on the score badges by layout. Measuring the badges into a state and padding the
        // title by it composed each card twice as it scrolled in, and again as each score arrived.
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = u(5f))) {
            if (titled) NameText(
                title, color = HarborColors.Ink, fontSize = s(9f), fontWeight = FontWeight.Bold, lineHeight = s(11f),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = u(6f), end = u(6f), top = u(5f)),
            )
            TvScoreBadges(meta, Modifier.align(Alignment.End).padding(horizontal = u(5f)))
        }
    }
    if (restore) LaunchedEffect(meta.id) { if (TvReturnFocus.consume(meta.id)) runCatching { requester.requestFocus() } }
}

/** The fade under a card's title, made once rather than on every recomposition of a card. */
private val PosterTitleFade get() = Brush.verticalGradient(0.5f to Color.Transparent, 1f to Void)

@Composable
internal fun CwTile(item: CwItem, focus: FocusRequester?, onFocused: () -> Unit, onClick: () -> Unit) {
    val context = LocalContext.current
    val restore = LocalHomeFocusRestore.current
    val requester = focus ?: remember { FocusRequester() }
    val progress = item.fraction ?: if (item.durationMs > 0) (item.positionMs.toFloat() / item.durationMs).coerceIn(0f, 1f) else 0f
    val episode = if (item.episode != null && (item.season != null || app.harbor.android.data.plugins.PluginHistory.isPlugin(item))) {
        if (item.meta.id.startsWith("kitsu:") || item.season == null) "Ep ${item.episode}" else "S${item.season} E${item.episode}"
    } else null
    val left = when {
        // As on phones and PC: a countdown on an anime episode that hasn't aired yet, else "Up next".
        item.caughtUp -> "Caught up"
        item.upNext -> item.airsAt?.let { app.harbor.android.ui.countdown(it) } ?: "Up next"
        item.source != null -> "Paused on ${item.source}"
        // A duration over 12 hours is bad library data (a "73h left" episode); show no estimate then.
        item.durationMs in 1..43_200_000 -> leftLabel(item.durationMs - item.positionMs)
        else -> null
    }
    // The card's art: the title's backdrop once the details know it.
    val artwork = app.harbor.android.ui.rememberContinueWatchingArtwork(item)
    val title = app.harbor.android.ui.rememberContinueWatchingTitle(item.meta)
    val service = app.harbor.android.ui.rememberServiceArtworkState(artwork.meta, landscape = true)
    var serviceFailed by remember(service.url) { mutableStateOf(false) }
    val art = if (artwork.still || serviceFailed) artwork.image else if (service.pending) null else service.url ?: artwork.image
    val width = u(221f)
    // Allow for the focus lift so the same decode serves both focused and unfocused cards.
    val decodeWidth = with(LocalDensity.current) { (width * FOCUSED_TILE_SCALE).roundToPx() }.coerceIn(1, 640)
    val decodeHeight = with(LocalDensity.current) { (width * FOCUSED_TILE_SCALE * (9f / 16f)).roundToPx() }.coerceIn(1, 360)
    TvTileBox(width, 16f / 9f, u(4f), requester, onFocused, onClick = { TvReturnFocus.mark(item.meta.id); onClick() }) {
        val request = remember(context, art, decodeWidth, decodeHeight) {
            art?.let { ImageRequest.Builder(context).data(it).size(decodeWidth, decodeHeight).precision(Precision.INEXACT).build() }
        }
        if (request != null) AsyncImage(request, null, contentScale = ContentScale.Crop, onError = {
            if (!artwork.still && art == service.url) serviceFailed = true else artwork.onError(it.result.request.data as? String)
        }, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Void.copy(alpha = 0.92f))))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(u(9f)), verticalArrangement = Arrangement.spacedBy(u(4f))) {
            val logo = artwork.meta.logoUrl
            var badLogo by remember(logo) { mutableStateOf(false) }
            if (logo != null && !badLogo) {
                val tone = app.harbor.android.ui.rememberToneLogo(logo)
                AsyncImage(
                    tone.request, title, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                    colorFilter = tone.filter, onSuccess = tone.onSuccess, onError = { badLogo = true },
                    modifier = Modifier.heightIn(max = u(24f)).fillMaxWidth(0.76f),
                )
            } else {
                NameText(title, color = HarborColors.Ink, fontSize = s(11.5f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(
                Modifier.clip(RoundedCornerShape(u(4f))).background(Void.copy(alpha = 0.702f)).padding(horizontal = u(6f), vertical = u(2.5f)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(u(5f)),
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = HarborColors.Ink, modifier = Modifier.size(u(11f)))
                episode?.let { Text(it, color = HarborColors.Ink, fontSize = s(9f), fontWeight = FontWeight.Bold) }
                if (episode != null && left != null) Text("·", color = HarborColors.InkMuted, fontSize = s(9f))
                left?.let { Text(it, color = HarborColors.Ink, fontSize = s(9f), fontWeight = FontWeight.SemiBold) }
            }
            Box(Modifier.padding(top = u(2f)).fillMaxWidth().height(u(1.5f)).clip(RoundedCornerShape(50)).background(Edge2)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(HarborColors.Accent))
            }
        }
    }
    if (restore) LaunchedEffect(item.meta.id) { if (TvReturnFocus.consume(item.meta.id)) runCatching { requester.requestFocus() } }
}

@Composable
private fun ServiceTile(service: TvService, focus: FocusRequester?, onFocused: () -> Unit) {
    // White brands sit at 18 %, colours at 62 %; focus deepens the fill (bp-service-row's FILL).
    val white = service.tint == Color.White
    TvTileBox(u(119f), 1.2f, u(8f), focus, onFocused, onClick = service.onOpen, background = Color.Transparent) { focused ->
        val alpha = (if (white) 0.18f else 0.62f) + if (focused) 0.18f else 0f
        Box(
            Modifier.fillMaxSize().background(lerpColor(Panel, service.tint, alpha))
                .background(Brush.verticalGradient(0f to HarborColors.Ink.copy(alpha = 0.12f), 0.46f to Color.Transparent, 1f to Void.copy(alpha = 0.55f)))
                .border(1.dp, HarborColors.Ink.copy(alpha = 0.11f), RoundedCornerShape(u(8f))),
        )
        AsyncImage(
            "file:///android_asset/${service.logo}", service.name, contentScale = ContentScale.Fit,
            // The mark in white over the brand colour, as Big Picture's tiles draw it.
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White),
            modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.66f).fillMaxHeight(0.4f),
        )
    }
}

private fun lerpColor(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t, green = a.green + (b.green - a.green) * t, blue = a.blue + (b.blue - a.blue) * t, alpha = 1f,
)

private fun leftLabel(ms: Long): String {
    // Rounded up: the last seconds read "1m left", never "0m left".
    val minutes = ((ms + 59_999) / 60_000).coerceAtLeast(1)
    if (minutes < 60) return "${minutes}m left"
    val hours = minutes / 60
    val rest = minutes % 60
    return if (rest == 0L) "${hours}h left" else "${hours}h ${rest}m left"
}

// ---- Hint bar (bp-hint-bar) ----

@Composable
internal fun HintBar(modifier: Modifier, hints: List<Pair<String, String>> = listOf("OK" to "Select", "Back" to "Menu")) {
    Row(
        modifier.padding(end = TvInsets.Gutter, bottom = u(12f)),
        horizontalArrangement = Arrangement.spacedBy(u(14f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        hints.forEach { (key, label) ->
            Row(horizontalArrangement = Arrangement.spacedBy(u(5f)), verticalAlignment = Alignment.CenterVertically) {
                // OK is the name on the remote's button.
                NameText(
                    if (key == "OK") key else app.harbor.android.i18n.I18n.tr(key), color = HarborColors.Ink, fontSize = s(10f), fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(u(3f))).background(Edge2).padding(horizontal = u(5f), vertical = u(1.5f)),
                )
                Text(label, color = HarborColors.InkMuted, fontSize = s(10f), fontWeight = FontWeight.Medium)
            }
        }
    }
}

// ---- Scrolling ----

/** The rail moves only when the focused row changes; focus alone never scrolls it. */
@OptIn(ExperimentalFoundationApi::class)
internal val NoScroll = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * A page that scrolls by itself (the title page): it moves only when the focused item would sit
 * under the hint bar, instead of Android TV's default of pinning focus 30 % down.
 */
@OptIn(ExperimentalFoundationApi::class)
internal fun tvPageScroll(topPx: Float, bottomPx: Float) = object : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> get() = tvScrollSpec
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val end = offset + size
        return when {
            offset >= topPx && end <= containerSize - bottomPx -> 0f
            offset < topPx || size > containerSize - topPx - bottomPx -> offset - topPx
            else -> end - (containerSize - bottomPx)
        }
    }
}

/**
 * How a TV list follows the ring: a quick glide, or at once where motion is off (a slow TV, where
 * Compose's default spring trails the remote by several frames).
 */
internal val tvScrollSpec: AnimationSpec<Float>
    get() = if (Perf.motion) tween(160, easing = FastOutSlowInEasing) else snap()

/** Every other TV list scrolls just enough to show the focused item, at [tvScrollSpec]. */
@OptIn(ExperimentalFoundationApi::class)
internal val TvDefaultScroll = object : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> get() = tvScrollSpec
}

/**
 * Big Picture's centerScroll (bp-focus-core.ts): the focused card goes to the middle of the row, and the
 * row stops at its start and end. Keeping it at the gutter instead cut the card before it in half
 * (Jump back in after coming back from a title).
 */
@OptIn(ExperimentalFoundationApi::class)
internal fun startAligned(@Suppress("UNUSED_PARAMETER") leadPx: Float) = object : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> get() = tvScrollSpec
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - (containerSize - size) / 2f
}

// ---- Card marks (bp-card-state-marks: the top-start ribbon) ----

/** "In cinema" for a movie now playing (not a re-run), "New" for the last half year's titles: a white tag at the top-start. */
@Composable
private fun CardTag(meta: Meta, modifier: Modifier) {
    if (!app.harbor.android.ui.HarborDisplay.settings.showCardBadges) return
    val label = remember(meta.id, meta.releaseDate, meta.released, meta.releaseInfo, meta.inTheaters) {
        val rerun = meta.releaseDate?.let { runCatching { java.time.LocalDate.parse(it.take(10)) }.getOrNull() }
            ?.let { java.time.temporal.ChronoUnit.DAYS.between(it, java.time.LocalDate.now()) > 274 } ?: false
        when {
            meta.type == "movie" && meta.inTheaters && !rerun -> "IN CINEMA"
            meta.isNew() -> "NEW"
            else -> null
        }
    } ?: return
    Text(
        label, color = Color(0xFF121316), fontSize = s(6.5f), fontWeight = FontWeight.ExtraBold, letterSpacing = 0.4.sp,
        modifier = modifier.padding(u(5f)).clip(RoundedCornerShape(u(3f))).background(Color(0xF2F4F5F7)).padding(horizontal = u(4f), vertical = u(1f)),
    )
}

// ---- The streaming band (bp-section's band identity, bp-service-row) ----

/** The spotlight while the streaming row holds the ring: STREAMING, the service's mark, and why it's here. */
@Composable
private fun ServiceSpotlight(service: TvService, modifier: Modifier) {
    Box(modifier) {
        Column(Modifier.align(Alignment.BottomStart).padding(start = TvInsets.Gutter, bottom = u(8f)), verticalArrangement = Arrangement.spacedBy(u(6f))) {
            Text("STREAMING", color = HarborColors.InkSubtle, fontSize = s(6.5f), fontWeight = FontWeight.Bold, letterSpacing = 2.2.sp)
            Box(Modifier.width(u(39f)).height(1.dp).background(HarborColors.Ink.copy(alpha = 0.4f)))
            AsyncImage(
                "file:///android_asset/${service.logo}", service.name, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(HarborColors.Tint),
                modifier = Modifier.padding(top = u(4f)).height(u(48f)).widthIn(max = u(175f)),
            )
            Text("Straight into the apps you already pay for.", color = HarborColors.InkMuted, fontSize = s(9f), fontWeight = FontWeight.Medium)
        }
    }
}

/**
 * An offscreen layer for the page's gradients, except where [shading] draws them from a small picture:
 * no blend modes here, so it only cost a full-screen 1080p buffer (about 8 MB) there.
 */
internal val LowTierLayer: Modifier
    get() = if (smallShading) Modifier
    else Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }

/** Every TV but the strongest: a 2 GB box with a newer Android has the same GPU as an older one. */
private val smallShading get() = app.harbor.android.perf.Perf.tier != app.harbor.android.perf.DeviceTier.HIGH

/**
 * Draws a page's gradients. On most TVs they're painted once into a quarter-size picture that
 * each frame stretches over the screen: one textured pass instead of a full-screen pass per
 * gradient, which its GPU couldn't keep up with (40 ms frames on a Realtek box while scrolling).
 * Smooth gradients lose nothing at that size.
 */
internal fun androidx.compose.ui.draw.CacheDrawScope.shading(name: String, draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit): androidx.compose.ui.draw.DrawResult {
    if (!smallShading || size.width < 4f || size.height < 4f) return onDrawBehind(draw)
    val picture = smallPicture(name, draw)
    return onDrawBehind { drawSmall(picture) }
}

// Painting one costs a weak processor several frames, and a page's shading never changes: each is kept
// (half a megabyte at 1080p) by what it shows, its size, its direction and the theme's colours.
private val pictures = object : LinkedHashMap<List<Any>, androidx.compose.ui.graphics.ImageBitmap>(8, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<Any>, androidx.compose.ui.graphics.ImageBitmap>) = size > 8
}

/** [draw], made for the page's size, painted into a picture a quarter as wide and high; [name] says which one it is. */
internal fun androidx.compose.ui.draw.CacheDrawScope.smallPicture(name: String, draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit): androidx.compose.ui.graphics.ImageBitmap {
    val w = (size.width / 4f).toInt().coerceAtLeast(1)
    val h = (size.height / 4f).toInt().coerceAtLeast(1)
    val key = listOf(name, w, h, layoutDirection, HarborColors.Canvas, HarborColors.Elevated)
    pictures[key]?.let { return it }
    val picture = androidx.compose.ui.graphics.ImageBitmap(w, h)
    val full = size
    androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(picture), Size(w.toFloat(), h.toFloat())) {
        scale(w / full.width, h / full.height, pivot = Offset.Zero) {
            // Inside, size is the picture's: the gradients were built for the page's size.
            drawContext.size = full
            draw()
        }
    }
    pictures[key] = picture
    return picture
}

/** A [smallPicture] stretched back over the page. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSmall(picture: androidx.compose.ui.graphics.ImageBitmap, tint: Color? = null) = drawImage(
    picture, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()),
    colorFilter = tint?.let { androidx.compose.ui.graphics.ColorFilter.tint(it) }, filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
)

/** The page behind the streaming band: the service's colour washing in from the right, over the void. */
@Composable
private fun ServiceAmbient(service: TvService) {
    Box(
        Modifier.fillMaxSize().background(Void).drawWithCache {
            val wash = Brush.radialGradient(
                0f to Color.White.copy(alpha = 0.32f), 0.26f to Color.White.copy(alpha = 0.18f), 0.46f to Color.White.copy(alpha = 0.06f), 0.62f to Color.Transparent,
                center = Offset(size.width * 0.82f, size.height * 0.3f), radius = size.width * 0.7f,
            )
            val floor = Brush.verticalGradient(0.5f to Color.Transparent, 1f to HarborColors.Canvas, endY = size.height)
            // The wash is white, tinted as it's drawn, so every service shares one picture.
            val tinted = smallPicture("service wash") { drawRect(wash) }
            val still = smallPicture("service floor") {
                drawRect(floor)
            }
            onDrawBehind { drawSmall(tinted, service.tint); drawSmall(still) }
        },
    )
}
