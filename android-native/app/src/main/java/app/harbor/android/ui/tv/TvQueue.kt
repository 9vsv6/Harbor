package app.harbor.android.ui.tv

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.R
import app.harbor.android.data.DiscoveryQueue
import app.harbor.android.data.HeroTrackerActions
import app.harbor.android.data.Meta
import app.harbor.android.data.QueueEntry
import app.harbor.android.data.Repository
import app.harbor.android.data.TasteStore
import app.harbor.android.data.Tmdb
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import app.harbor.android.ui.AddToListDialog
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.heroSummary
import app.harbor.android.ui.rememberSaved
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Big Picture's Discovery Queue (big-picture/queue): its card at the top of Discover, and the page it opens, one
// title at a time over the whole screen.

/** A title whose page should start it as soon as it knows what to play (requestBpPlay). */
internal object TvPlayRequest {
    private var wanted: String? = null
    fun ask(meta: Meta) { wanted = meta.id }
    fun take(id: String): Boolean = (wanted == id).also { wanted = null }
}

internal enum class QueueState { Loading, NoKey, Unreachable, Empty, Ready }

/** The day's picks still to go through, for the card on Discover. */
@Composable
internal fun rememberQueue(repository: Repository): Pair<QueueState, List<QueueEntry>> {
    val context = LocalContext.current
    val key by repository.tmdbKey.collectAsState()
    val queue by produceState(QueueState.Loading to emptyList<QueueEntry>(), key) {
        value = QueueState.Loading to emptyList()
        value = loadQueue(repository, context, key)
    }
    return queue
}

private suspend fun loadQueue(repository: Repository, context: android.content.Context, key: String?): Pair<QueueState, List<QueueEntry>> {
    if (key == null) return QueueState.NoKey to emptyList()
    val pool = DiscoveryQueue.pool(key)
    val line = DiscoveryQueue.line(pool, TasteStore(context, repository.profileKey("taste")).load())
    return (if (pool.isEmpty()) QueueState.Unreachable else if (line.isEmpty()) QueueState.Empty else QueueState.Ready) to line
}

internal fun queueBand(state: QueueState, line: List<QueueEntry>, onOpen: () -> Unit) = TvBand(
    "queue", "Discover", "Discovery Queue", "One pick at a time, full screen, until something lands.", listOf("queue"),
) { _, focus, onFocused -> QueueCard(state, line, focus, onFocused, onOpen) }

@Composable
private fun QueueCard(state: QueueState, line: List<QueueEntry>, focus: FocusRequester, onFocused: () -> Unit, onOpen: () -> Unit) {
    // The page's width, between the side bar and the gutter.
    val width = LocalConfiguration.current.screenWidthDp.dp - TvInsets.RailEdge - 20.dp - TvInsets.Gutter
    val height = u(108f)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    TvTileBox(width, width / height, u(12f), focus, onFocused, onOpen) { _ ->
        line.firstOrNull { it.meta.background != null }?.meta?.background?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, alpha = 0.8f, modifier = Modifier.fillMaxSize()) }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(sideStops(rtl, 0.94f, 0.55f, 0.1f))))
        Box(Modifier.fillMaxSize().border(1.dp, HarborColors.Ink.copy(alpha = 0.11f), RoundedCornerShape(u(12f))))
        Column(Modifier.align(Alignment.CenterStart).padding(start = u(19f)), verticalArrangement = Arrangement.spacedBy(u(4.5f))) {
            Text("Discovery Queue", color = HarborColors.Ink, fontSize = s(16.2f), fontWeight = FontWeight.SemiBold, fontFamily = HarborFonts.display(HarborDisplay.fontPair), maxLines = 1)
            val say = when (state) {
                QueueState.Loading -> I18n.tr("Building tonight's queue…")
                QueueState.NoKey -> I18n.tr("Add a TMDB key in Settings to unlock the full discovery feed.")
                QueueState.Unreachable -> I18n.tr("No picks loaded. TMDB might be unreachable.")
                QueueState.Empty -> I18n.tr("Nothing left in today's picks")
                QueueState.Ready -> (I18n.tr("Open the queue") + "  •  " + I18n.tr("{n} waiting").replace("{n}", "${line.size}")).uppercase(I18n.locale)
            }
            NameText(say, color = HarborColors.InkMuted, fontSize = s(7.6f), fontWeight = FontWeight.Bold, letterSpacing = if (state == QueueState.Ready && !rtl) s(1.1f) else s(0f), maxLines = 1)
        }
        val posters = line.mapNotNull { it.meta.poster }.take(4)
        Box(Modifier.align(Alignment.CenterEnd).padding(end = u(15f)).fillMaxHeight()) {
            posters.indices.reversed().forEach { i ->
                AsyncImage(
                    posters[i], null, contentScale = ContentScale.Crop, alpha = listOf(1f, 0.82f, 0.6f, 0.38f)[i],
                    modifier = Modifier.align(Alignment.CenterEnd).offset(x = -(u(82f) * 0.3141f * (posters.size - 1 - i))).height(u(82f)).aspectRatio(2f / 3f)
                        .graphicsLayer { rotationZ = if (rtl) 4f else -4f }.clip(RoundedCornerShape(u(5f))),
                )
            }
        }
    }
}

/** A scrim from the reading side, whichever side that is. */
private fun sideStops(rtl: Boolean, start: Float, middle: Float, end: Float): List<Color> =
    listOf(start, middle, end).map { Void.copy(alpha = it) }.let { if (rtl) it.reversed() else it }

private const val MORE_AT = 6

/** The page: Left and Right go through the picks, OK plays, Down reaches what else can be done with one. */
@Composable
internal fun TvQueue(repository: Repository, onOpen: (Meta) -> Unit, onSettings: () -> Unit, onBack: () -> Unit) = withUnit {
    val context = LocalContext.current
    val key by repository.tmdbKey.collectAsState()
    val store = remember { TasteStore(context, repository.profileKey("taste")) }
    var state by remember { mutableStateOf(QueueState.Loading) }
    var line by remember { mutableStateOf<List<QueueEntry>>(emptyList()) }
    var index by remember { mutableIntStateOf(0) }
    // Back from a title, the queue is where it was left.
    var at by rememberSaveable { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(1) }
    var onRail by remember { mutableStateOf(false) }
    var refused by remember { mutableIntStateOf(0) }
    var forward by remember { mutableStateOf(true) }
    var confirming by remember { mutableStateOf(false) }
    var listing by remember { mutableStateOf(false) }
    val deck = remember { FocusRequester() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    LaunchedEffect(key) {
        state = QueueState.Loading
        val (was, picks) = loadQueue(repository, context, key)
        line = picks
        index = picks.indexOfFirst { it.meta.id == at }.coerceAtLeast(0)
        state = was
    }
    val entry = line.getOrNull(index).takeIf { state == QueueState.Ready }
    LaunchedEffect(entry?.meta?.id) { entry?.let { at = it.meta.id } }
    // The list grows before it runs out.
    LaunchedEffect(state, line.size - index <= MORE_AT, page) {
        val k = key ?: return@LaunchedEffect
        if (state != QueueState.Ready || line.size - index > MORE_AT || page > 12) return@LaunchedEffect
        val more = DiscoveryQueue.line(DiscoveryQueue.more(k, page + 1), store.load())
        line = (line + more).distinctBy { it.meta.id }
        page++
    }
    LaunchedEffect(state == QueueState.Ready) { onRail = false; delay(30); runCatching { deck.requestFocus() } }

    fun step(by: Int): Boolean {
        if (index + by !in line.indices) { refused++; return false }
        forward = by > 0
        index += by
        return true
    }
    /** The one on screen leaves the queue; the next takes its place. */
    fun drop() {
        val gone = entry ?: return
        line = line.filterNot { it.meta.id == gone.meta.id }
        forward = true
        index = index.coerceIn(0, line.lastIndex.coerceAtLeast(0))
        if (line.isEmpty()) state = QueueState.Empty
        else runCatching { deck.requestFocus() }
    }
    fun play(meta: Meta) { TvPlayRequest.ask(meta); onOpen(meta) }

    Box(Modifier.fillMaxSize().background(Void)) {
        QueueArt(entry?.meta, forward, rtl)
        if (onRail && entry != null) Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.22f)))

        // The deck: the whole screen above the row is one place for the ring, drawn as the lit chevrons.
        val source = remember { MutableInteractionSource() }
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(0.8f).focusRequester(deck).onFocusChanged { if (it.isFocused) onRail = false }
                .onPreviewKeyEvent { e ->
                    if (entry == null || e.key != Key.DirectionLeft && e.key != Key.DirectionRight) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyDown) step(if ((e.key == Key.DirectionRight) != rtl) 1 else -1)
                    true
                }
                .semantics { contentDescription = entry?.meta?.name ?: I18n.tr("Discovery Queue") }
                .clickable(source, null, enabled = entry != null) { entry?.let { play(it.meta) } },
        )
        if (entry != null) {
            Chevron(false, !onRail, index <= 0, refused, Modifier.align(Alignment.TopStart).padding(start = u(17f)))
            Chevron(true, !onRail, index >= line.lastIndex, refused, Modifier.align(Alignment.TopEnd).padding(end = u(17f)))
        }

        Column(Modifier.align(Alignment.BottomStart).padding(start = TvInsets.Gutter + u(14f), end = TvInsets.Gutter, bottom = u(42f)), verticalArrangement = Arrangement.spacedBy(u(13f))) {
            if (entry != null) {
                QueueCopy(repository, entry, index, line.size)
                QueueRail(
                    repository, entry.meta, onFocus = { onRail = true }, onPlay = { play(entry.meta) }, onDetails = { onOpen(entry.meta) },
                    onList = { listing = true }, onSkip = { store.update { it.snooze(entry.meta.id, System.currentTimeMillis()) }; drop() }, onBlock = { confirming = true },
                )
            } else QueueNotice(state, onSettings, onBack)
        }
        if (entry != null) Box(Modifier.align(Alignment.BottomStart).padding(horizontal = TvInsets.Gutter).padding(bottom = u(34f)).fillMaxWidth().height(u(2.2f)).clip(RoundedCornerShape(50)).background(HarborColors.Ink.copy(alpha = 0.12f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((index + 1f) / line.size).background(HarborColors.Ink.copy(alpha = 0.7f)))
        }
        HintBar(Modifier.align(Alignment.BottomEnd), if (entry == null || onRail) listOf("OK" to "Select", "Back" to "Back") else listOf("◀ ▶" to "Browse", "OK" to "Play", "▼" to "More", "Back" to "Back"))
    }
    if (listing && entry != null) AddToListDialog(repository, entry.meta) { listing = false }
    if (confirming && entry != null) BlockDialog(entry.meta.name, { confirming = false }) {
        confirming = false
        store.update { it.block(entry.meta.id) }
        drop()
    }
}

@Composable
private fun QueueArt(meta: Meta?, forward: Boolean, rtl: Boolean) {
    AnimatedContent(
        meta, contentKey = { it?.id }, label = "queue",
        transitionSpec = {
            if (!Perf.motion) EnterTransition.None togetherWith ExitTransition.None else fadeIn(tween(420)) togetherWith fadeOut(tween(420))
        },
    ) { shown ->
        Box(Modifier.fillMaxSize()) {
            if (shown?.background != null) AsyncImage(shown.background.replace("/w780/", "/w1280/"), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else shown?.poster?.let { poster ->
                // Only a poster: it stands at the far side, over itself blurred.
                AsyncImage(poster, null, contentScale = ContentScale.Crop, alpha = 0.45f, modifier = Modifier.fillMaxSize().blur(u(18f)))
                AsyncImage(poster, null, contentScale = ContentScale.Crop, modifier = Modifier.align(Alignment.CenterEnd).padding(end = u(134f)).height(u(320f)).aspectRatio(2f / 3f).clip(RoundedCornerShape(u(8f))))
            }
        }
    }
    Box(Modifier.fillMaxSize().drawWithCache {
        shading("queue") {
            drawRect(Brush.horizontalGradient(sideStops(rtl, 0.88f, 0.4f, 0f)))
            drawRect(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Void.copy(alpha = 0.94f)))
        }
    })
}

@Composable
private fun Chevron(next: Boolean, lit: Boolean, end: Boolean, refused: Int, modifier: Modifier) {
    val seen = remember { intArrayOf(refused) }
    val nudge = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(refused) {
        if (refused == seen[0]) return@LaunchedEffect
        seen[0] = refused
        if (end && Perf.motion) { nudge.animateTo(1f, tween(80)); nudge.animateTo(0f, tween(160)) }
    }
    val alpha = if (end) 0.12f else if (lit) 1f else 0.35f
    Box(
        modifier.offset(y = u(248f)).graphicsLayer { this.alpha = alpha; translationX = nudge.value * size.width * 0.18f * if (next) 1 else -1 }
            .size(u(33.5f)).clip(RoundedCornerShape(50)).background(Void.copy(alpha = 0.6f)).border(1.dp, Edge2, RoundedCornerShape(50)),
        contentAlignment = Alignment.Center,
    ) { Icon(if (next) Icons.AutoMirrored.Rounded.KeyboardArrowRight else Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, tint = HarborColors.Ink, modifier = Modifier.size(u(20f))) }
}

@Composable
private fun QueueCopy(repository: Repository, entry: QueueEntry, index: Int, total: Int) {
    val key by repository.tmdbKey.collectAsState()
    val meta = entry.meta
    val display = HarborFonts.display(HarborDisplay.fontPair)
    Column(verticalArrangement = Arrangement.spacedBy(u(6f))) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(u(6f))) {
            val digits = "$total".length
            NameText("${index + 1}".padStart(maxOf(2, digits), '0'), color = HarborColors.Ink, fontSize = s(24f), lineHeight = s(25f), fontWeight = FontWeight.SemiBold, fontFamily = display)
            NameText("/ $total", color = HarborColors.InkSubtle, fontSize = s(10.3f), lineHeight = s(17f), fontWeight = FontWeight.SemiBold)
            NameText("•  " + I18n.tr(entry.tag).uppercase(I18n.locale), color = HarborColors.InkMuted, fontSize = s(7.6f), lineHeight = s(15.5f), fontWeight = FontWeight.Bold, letterSpacing = if (I18n.rtl) s(0f) else s(1.1f))
        }
        // The logo is asked for per title; its name stands in until it is here, and where there is none.
        val logo by produceState(meta.logo, meta.id, key) {
            value = meta.logo
            if (value == null) value = key?.let { k -> try { Tmdb.logo(k, meta) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } }
        }
        var broken by remember(logo) { mutableStateOf(false) }
        val url = logo
        if (url != null && !broken) {
            val tone = app.harbor.android.ui.rememberToneLogo(url)
            AsyncImage(
                tone.request, meta.name, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, colorFilter = tone.filter, onSuccess = tone.onSuccess, onError = { broken = true },
                modifier = Modifier.heightIn(max = u(59.5f)).widthIn(max = u(300f)),
            )
        } else NameText(meta.name, color = HarborColors.Ink, fontSize = s(27f), lineHeight = s(28f), fontWeight = FontWeight.SemiBold, fontFamily = display, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = u(440f)))
        val facts = listOfNotNull(meta.releaseInfo?.take(4)?.takeIf { it.isNotBlank() }, meta.runtime?.takeIf { it.isNotBlank() }, meta.imdbRating?.takeIf { it.isNotBlank() }?.let { "★ $it" }) + meta.genres.orEmpty().take(2).map(I18n::tr)
        if (facts.isNotEmpty()) NameText(facts.joinToString("  •  "), color = HarborColors.InkMuted, fontSize = s(9.2f), fontWeight = FontWeight.SemiBold, maxLines = 1)
        meta.description?.takeIf { it.isNotBlank() }?.let { NameText(it, color = HarborColors.InkMuted, fontSize = s(9.7f), lineHeight = s(14.6f), maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = u(384f))) }
    }
}

@Composable
private fun QueueRail(
    repository: Repository, meta: Meta, onFocus: () -> Unit, onPlay: () -> Unit, onDetails: () -> Unit, onList: () -> Unit, onSkip: () -> Unit, onBlock: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by repository.settings.collectAsState()
    val saved = rememberSaved(repository, meta)
    var saving by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    Column(Modifier.onFocusChanged { if (it.hasFocus) onFocus() else hint = null }, verticalArrangement = Arrangement.spacedBy(u(5f))) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(7.7f))) {
            QueueButton("Play now", painterResource(R.drawable.ui_play_filled), wide = true, onFocus = { hint = null }, onClick = onPlay)
            QueueButton(if (saved) "Saved" else "Save", painterResource(if (saved) R.drawable.tv_check else R.drawable.tv_plus), on = saved, onFocus = { hint = if (saved) "Saved" else "Save" }) {
                if (!saving) {
                    saving = true
                    scope.launch {
                        try { I18n.toast(context, heroSummary(HeroTrackerActions.membership(repository, meta, !saved, if (saved) "library" else app.harbor.android.data.libraryScope(settings.libraryAddScope))), android.widget.Toast.LENGTH_LONG).show() }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { I18n.toast(context, I18n.tr("The action could not be completed."), android.widget.Toast.LENGTH_LONG).show() }
                        finally { saving = false }
                    }
                }
            }
            QueueButton("Details", rememberVectorPainter(Icons.Outlined.Info), onFocus = { hint = "Details" }, onClick = onDetails)
            QueueButton("Add to list", painterResource(R.drawable.tv_layers), onFocus = { hint = "Add to list" }, onClick = onList)
            QueueButton("Skip", rememberVectorPainter(Icons.Rounded.SkipNext), onFocus = { hint = I18n.tr("Skip") + "  ·  " + I18n.tr("Back in two weeks") }, onClick = onSkip)
            QueueButton("Not interested", rememberVectorPainter(Icons.Rounded.Block), onFocus = { hint = I18n.tr("Not interested") + "  ·  " + I18n.tr("Never shown again") }, onClick = onBlock)
        }
        Text(hint ?: " ", color = HarborColors.InkSubtle, fontSize = s(8.7f), lineHeight = s(12f), fontWeight = FontWeight.SemiBold, letterSpacing = s(0.3f), maxLines = 1)
    }
}

@Composable
private fun QueueButton(label: String, icon: Painter, wide: Boolean = false, on: Boolean = false, focus: FocusRequester? = null, onFocus: () -> Unit = {}, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ink = if (focused) HarborColors.Canvas else HarborColors.Ink
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.height(u(35.6f)).then(if (wide) Modifier else Modifier.width(u(35.6f))).then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .onFocusChanged { if (it.isFocused) onFocus() }.graphicsLayer { if (focused) { scaleX = 1.03f; scaleY = 1.03f } }
            .clip(shape).background(if (focused) HarborColors.Ink else if (wide || on) SetupOn else Void.copy(alpha = 0.35f))
            .border(1.dp, if (focused || wide || on) Color.Transparent else Edge2, shape)
            .semantics { contentDescription = I18n.tr(label) }.clickable(source, null, onClick = onClick).padding(horizontal = if (wide) u(22f) else 0.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(7f), Alignment.CenterHorizontally),
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(u(if (wide) 13f else 16f)))
        if (wide) Text(label, color = ink, fontSize = s(12f), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** No picks: why, and where to go. */
@Composable
private fun QueueNotice(state: QueueState, onSettings: () -> Unit, onBack: () -> Unit) {
    val first = remember { FocusRequester() }
    Text(
        if (state == QueueState.Empty) "Nothing left in today's picks" else "Discovery Queue", color = HarborColors.Ink, fontSize = s(27f), lineHeight = s(29f), fontWeight = FontWeight.SemiBold,
        fontFamily = HarborFonts.display(HarborDisplay.fontPair),
    )
    Text(
        when (state) {
            QueueState.NoKey -> "Add a TMDB key in Settings to unlock the full discovery feed."
            QueueState.Unreachable -> "No picks loaded. TMDB might be unreachable."
            QueueState.Empty -> "Come back tomorrow for new picks."
            else -> "Loading…"
        },
        color = HarborColors.InkMuted, fontSize = s(9.7f), lineHeight = s(14.6f), modifier = Modifier.widthIn(max = u(384f)),
    )
    if (state == QueueState.Loading) return
    Row(horizontalArrangement = Arrangement.spacedBy(u(8f))) {
        if (state == QueueState.NoKey) QueueButton("Open Settings", rememberVectorPainter(Icons.Outlined.Settings), wide = true, focus = first, onClick = onSettings)
        QueueButton("Back to Discover", rememberVectorPainter(Icons.AutoMirrored.Rounded.ArrowBack), wide = true, focus = if (state == QueueState.NoKey) null else first, onClick = onBack)
    }
    LaunchedEffect(state) { delay(80); runCatching { first.requestFocus() } }
}

@Composable
private fun BlockDialog(title: String, onKeep: () -> Unit, onBlock: () -> Unit) {
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onKeep, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.78f)), contentAlignment = Alignment.Center) {
            Column(Modifier.width(u(300f)).clip(RoundedCornerShape(u(12f))).background(Panel).padding(u(23f)), verticalArrangement = Arrangement.spacedBy(u(7f))) {
                Text("Hide this permanently?", color = HarborColors.Ink, fontSize = s(17f), lineHeight = s(20f), fontWeight = FontWeight.SemiBold, fontFamily = HarborFonts.display(HarborDisplay.fontPair))
                NameText(I18n.tr("{title} will not come back in the Discovery Queue.").replace("{title}", title), color = HarborColors.InkMuted, fontSize = s(9.5f), lineHeight = s(14.5f), modifier = Modifier.padding(bottom = u(5f)))
                PickerRow(Modifier.focusRequester(first), "Keep", null, picked = false, centered = true, onClick = onKeep)
                PickerRow(Modifier, "Not interested", null, picked = false, centered = true, onClick = onBlock)
            }
        }
        LaunchedEffect(Unit) { repeat(15) { delay(40); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
    }
}
