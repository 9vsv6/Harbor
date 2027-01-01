package app.harbor.android.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import app.harbor.android.data.Repository
import app.harbor.android.data.Simkl
import app.harbor.android.data.SimklFranchises
import app.harbor.android.data.SimklListKind
import app.harbor.android.data.SimklListStatus
import app.harbor.android.data.watched
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

// Harbor PC's Big Picture Search (bp-search.tsx, bp-keyboard.tsx), Library (bp-library.tsx) and
// Collections (bp-collections.tsx), for a television.

@Composable
internal fun withUnit(content: @Composable () -> Unit) {
    val unit = (LocalConfiguration.current.screenHeightDp / 540f).coerceIn(0.8f, 2.2f)
    CompositionLocalProvider(LocalUnit provides unit, content = content)
}

/** A Big Picture chip: ringed at rest, white when focused, the --bp-on plate when it's the choice. */
@Composable
internal fun TvPill(label: String, on: Boolean, count: Int? = null, icon: ImageVector? = null, focus: FocusRequester? = null, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ink = if (focused) HarborColors.Canvas else if (on) HarborColors.Ink else HarborColors.InkMuted
    Row(
        Modifier.height(u(22f)).then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .clip(RoundedCornerShape(50)).background(if (focused) HarborColors.Ink else if (on) lerp(HarborColors.RaisedSolid, HarborColors.InkSubtle, 0.16f) else Color.Transparent)
            .then(if (!focused && !on) Modifier.border(1.dp, HarborColors.Ink.copy(alpha = 0.12f), RoundedCornerShape(50)) else Modifier)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = u(10f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(u(4f)),
    ) {
        icon?.let { Icon(it, null, tint = ink, modifier = Modifier.size(u(9f))) }
        Text(label, color = ink, fontSize = s(8f), fontWeight = FontWeight.SemiBold, maxLines = 1)
        count?.let { Text("$it", color = ink.copy(alpha = 0.55f), fontSize = s(6.5f), fontWeight = FontWeight.SemiBold) }
    }
}

/** A wide card: the title's backdrop with its name over a fade (bp-result-card). */
@Composable
internal fun TvWideCard(meta: Meta, width: Dp, focus: FocusRequester? = null, showLogo: Boolean = false, onClick: () -> Unit) {
    val service = app.harbor.android.ui.rememberServiceArtworkState(meta, landscape = true)
    var serviceFailed by remember(service.url) { mutableStateOf(false) }
    val artwork = if (serviceFailed) meta.background ?: meta.poster else if (service.pending) null else service.url ?: meta.background ?: meta.poster
    // Back from the title it opened, the ring comes back to this card (as on Home) instead of the top of the page.
    val requester = focus ?: remember { FocusRequester() }
    LaunchedEffect(meta.id) {
        if (TvReturnFocus.target != meta.id) return@LaunchedEffect
        delay(60)
        if (TvReturnFocus.consume(meta.id)) runCatching { requester.requestFocus() }
    }
    // Search's cards wear the title's logo; under the ring the name takes its place (bp-result-card.tsx).
    val logo = if (showLogo) meta.logoUrl else null
    var badLogo by remember(logo) { mutableStateOf(false) }
    TvTileBox(width, 16f / 9f, u(6f), requester, onFocused = {}, onClick = { TvReturnFocus.mark(meta.id); onClick() }) { ring ->
        val focused by ring
        artwork?.let { AsyncImage(it, meta.name, contentScale = ContentScale.Crop, onError = { serviceFailed = true }, modifier = Modifier.fillMaxSize()) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Void.copy(alpha = 0.9f))))
        if (logo != null && !badLogo && !focused) {
            val tone = app.harbor.android.ui.rememberToneLogo(logo)
            AsyncImage(
                tone.request, meta.name, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, colorFilter = tone.filter, onSuccess = tone.onSuccess, onError = { badLogo = true },
                modifier = Modifier.align(Alignment.BottomStart).padding(u(8f)).heightIn(max = u(18.4f)).widthIn(max = width * 0.76f),
            )
        } else NameText(
            meta.name, color = HarborColors.Ink, fontSize = s(9.5f), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            fontFamily = HarborFonts.display(HarborDisplay.fontPair),
            modifier = Modifier.align(Alignment.BottomStart).padding(u(7f)),
        )
    }
}

@Composable
private fun SectionTitle(text: String, count: Int? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(5f))) {
        Text(text, color = HarborColors.Ink, fontSize = s(10.5f), fontWeight = FontWeight.Bold)
        count?.let { Text("$it", color = HarborColors.InkSubtle, fontSize = s(7f), fontWeight = FontWeight.SemiBold) }
    }
}

// ---------------- Search ----------------

private object RecentSearches {
    private const val KEY = "tv_recent_searches"
    fun read(context: android.content.Context): List<String> =
        context.getSharedPreferences("harbor_tv", 0).getString(KEY, null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
    fun add(context: android.content.Context, q: String) {
        val next = (listOf(q.trim()) + read(context).filterNot { it.equals(q.trim(), true) }).take(8)
        context.getSharedPreferences("harbor_tv", 0).edit().putString(KEY, next.joinToString("\n")).apply()
    }
    fun clear(context: android.content.Context) = context.getSharedPreferences("harbor_tv", 0).edit().remove(KEY).apply()
}

private enum class SearchKind(val label: String) { All("All"), Movies("Movies"), Series("Series") }

/**
 * Big Picture's Search: the field, Harbor's own keyboard for the remote (no phone keyboard over the
 * TV), recent searches and suggestions while it's empty, then a top match and the results by kind.
 */
private val tvSuggestions = app.harbor.android.data.SharedRequests<List<Any?>, List<Meta>>(
    max = 4, ttlMs = 15 * 60_000L,
)

/** The last TV search and its results, for coming back to it from a title. */
private object TvSearchMemory {
    var key: String? = null
    var results: List<Meta>? = null
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TvSearch(repository: Repository, onOpen: (Meta) -> Unit) = withUnit {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var typing by rememberSaveable { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf(SearchKind.All) }
    // Kept across a trip to a title and back, so Back doesn't search all over again.
    var results by remember { mutableStateOf(TvSearchMemory.results.takeIf { TvSearchMemory.key != null }) }
    var loading by remember { mutableStateOf(false) }
    // A TV searches only when you press Search (or pick a suggestion): a full search on every key
    // was too heavy for a TV and never finished while you typed.
    var submitted by rememberSaveable { mutableStateOf("") }
    // Each press of Search counts, so the same words can be searched again (after a network error, say).
    var runs by rememberSaveable { mutableStateOf(0) }
    var searchFailed by remember { mutableStateOf(false) }
    var hints by remember { mutableStateOf<List<String>>(emptyList()) }
    var recent by remember { mutableStateOf(RecentSearches.read(context)) }
    val suggestionAddons by repository.addons.collectAsState()
    val suggestionBuiltins by repository.builtins.collectAsState()
    val sources = remember(suggestionAddons, suggestionBuiltins) { repository.metaAddons() }
    val suggestionKey = listOf(repository, repository.activeProfile.value?.id, sources, app.harbor.android.data.Tmdb.languageKey)
    var suggested by remember(suggestionKey) { mutableStateOf(tvSuggestions.cached(suggestionKey).orEmpty()) }
    val field = remember { FocusRequester() }
    var onField by remember { mutableStateOf(false) }
    var phone by remember { mutableStateOf(false) }
    LaunchedEffect(suggestionKey) {
        // Suggestions: what's popular now, from the first catalog that needs nothing typed.
        suggested = tvSuggestions.get(suggestionKey) {
            sources.firstNotNullOfOrNull { a -> a.manifest.catalogs.firstOrNull { !it.requiresExtra && it.type == "movie" }?.let { a to it } }
                ?.let { (a, c) -> app.harbor.android.data.AddonClient.catalog(a, c) }
                ?.take(24)?.takeIf { it.isNotEmpty() }
        }.orEmpty()
    }
    LaunchedEffect(submitted, runs) {
        val q = submitted.trim()
        if (TvSearchMemory.key == "$q|$runs" && TvSearchMemory.results != null) { results = TvSearchMemory.results; return@LaunchedEffect }
        searchFailed = false
        if (q.isEmpty()) { results = null; return@LaunchedEffect }
        loading = true
        results = emptyList()
        try {
            val found = runCatching { app.harbor.android.ui.searchCatalogs(repository, q) }
            // A newer search replaced this one: it mustn't report "failed" over the new one.
            (found.exceptionOrNull() as? kotlinx.coroutines.CancellationException)?.let { throw it }
            searchFailed = found.isFailure
            results = found.getOrDefault(emptyList())
            if (found.isSuccess) { TvSearchMemory.key = "$q|$runs"; TvSearchMemory.results = results }
        } finally {
            // Cancelled by a newer search: that one owns the spinner now.
            if (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive != false) loading = false
        }
    }
    // While typing: text-only suggestions, your recent searches first, then title names (one light
    // Cinemeta lookup once you pause, no posters).
    LaunchedEffect(query, typing) {
        val q = query.trim()
        val mine = recent.filter { q.isEmpty() || it.contains(q, ignoreCase = true) }.take(3)
        hints = mine
        if (!typing || q.length < 2) return@LaunchedEffect
        delay(600)
        // Five at most: they sit above the keyboard.
        hints = (mine + runCatching { titleHints(repository, q) }.getOrDefault(emptyList()))
            .distinctBy { it.lowercase() }.take(5)
    }
    fun submit(text: String) {
        val q = text.trim()
        query = q
        typing = false
        submitted = q
        runs++
        if (q.isNotEmpty()) { RecentSearches.add(context, q); recent = RecentSearches.read(context) }
    }
    fun open(meta: Meta) {
        if (query.isNotBlank()) { RecentSearches.add(context, query); recent = RecentSearches.read(context) }
        onOpen(meta)
    }
    BackHandler(enabled = typing) { typing = false }
    app.harbor.android.ui.devices.RemoteTypable(typing, query, "Search", { query = it }, { submit(query) }) { typing = false }
    val asked by app.harbor.android.data.devices.RemoteTyping.asked.collectAsState()
    LaunchedEffect(asked) { if (asked) typing = true }
    // Closing the keyboard puts the ring back on the field, not the side bar.
    // (Unless a result is getting the ring back after Back.)
    LaunchedEffect(typing) {
        if (typing) return@LaunchedEffect
        val pending = TvReturnFocus.target
        if (pending != null) {
            delay(500)
            if (TvReturnFocus.target != pending) return@LaunchedEffect
            TvReturnFocus.clearIf(pending)
        }
        runCatching { field.requestFocus() }
    }

    // The ring's card stops above the hints, clear of the fade under them.
    val topPx = with(LocalDensity.current) { u(24f).toPx() }
    val bottomPx = with(LocalDensity.current) { u(56f).toPx() }
    val follow = remember(topPx, bottomPx) { tvPageScroll(topPx, bottomPx) }
    if (phone) PhoneTyping { phone = false }
    Box(Modifier.fillMaxSize()) {
        SearchMosaic(suggested)
        CompositionLocalProvider(LocalBringIntoViewSpec provides follow) { Column(Modifier.fillMaxSize().padding(top = u(6f))) {
            BigSearchField(query, typing, field, onType = { typing = !typing }, onFocus = { onField = it }) { phone = true }
            val shown = results
            if (typing) {
                // Lined up with the keyboard under it.
                Column(Modifier.padding(top = u(8f)).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(u(2f))) {
                    if (hints.isEmpty()) Text(
                        if (query.isBlank()) "Type a title, then press Search." else "Press Search to find “${query.trim()}”.",
                        color = HarborColors.InkSubtle, fontSize = s(9f),
                    )
                    hints.forEach { h -> HintRow(h) { submit(h) } }
                }
            } else if (shown == null) {
                // One measurement for the whole page, not a measuring pass for every row as it scrolls in.
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Four across whatever the menu leaves: set widths cut the fourth one short beside the side menu.
                val card = (maxWidth - u(10f) * 3) / 4
                val suggestedRows = remember(suggested) { suggested.chunked(4) }
                LazyColumn(contentPadding = PaddingValues(top = u(12f), bottom = u(60f)), verticalArrangement = Arrangement.spacedBy(u(10f))) {
                    if (recent.isNotEmpty()) item(key = "recent") {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(6f))) {
                            Text("RECENT", color = HarborColors.InkSubtle, fontSize = s(6.5f), fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(u(5f))) {
                                items(recent, key = { it }) { r -> TvPill(r, false) { submit(r) } }
                                item(key = "clear") { TvPill("Clear recent searches", false, icon = Icons.Rounded.Delete) { runCatching { field.requestFocus() }; RecentSearches.clear(context); recent = emptyList() } }
                            }
                        }
                    }
                    if (suggested.isNotEmpty()) {
                        item(key = "suggested") { Text("SUGGESTED", color = HarborColors.InkSubtle, fontSize = s(6.5f), fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp) }
                        itemsIndexed(suggestedRows, key = { i, row -> "s-$i-${row.first().id}" }, contentType = { _, _ -> "suggested-row" }) { _, row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(u(10f))) { row.forEach { m -> TvWideCard(m, card, showLogo = true) { open(m) } } }
                        }
                    }
                }
                }
            } else {
                // Split once per search, so the rows keep the same lists while you move through them.
                val movies = remember(shown) { shown.filter { it.type == "movie" } }
                val series = remember(shown) { shown.filter { it.type != "movie" } }
                Row(Modifier.padding(top = u(10f), bottom = u(8f)), horizontalArrangement = Arrangement.spacedBy(u(5f)), verticalAlignment = Alignment.CenterVertically) {
                    TvPill("All", kind == SearchKind.All, shown.size) { kind = SearchKind.All }
                    TvPill("Movies", kind == SearchKind.Movies, movies.size) { kind = SearchKind.Movies }
                    TvPill("Series", kind == SearchKind.Series, series.size) { kind = SearchKind.Series }
                    Spacer(Modifier.weight(1f))
                    Text(if (loading) "SEARCHING" else "${shown.size} RESULTS", color = HarborColors.InkSubtle, fontSize = s(6.5f), fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                }
                LazyColumn(contentPadding = PaddingValues(bottom = u(60f)), verticalArrangement = Arrangement.spacedBy(u(12f))) {
                    if (shown.isEmpty() && !loading) item(key = "empty") {
                        Text(
                            if (searchFailed) "Couldn't search right now. Check the connection, then press Search again."
                            else "Nothing found for “${submitted.trim()}”.",
                            color = HarborColors.InkMuted, fontSize = s(10f),
                        )
                    }
                    val top = when (kind) { SearchKind.All -> shown; SearchKind.Movies -> movies; SearchKind.Series -> series }.firstOrNull()
                    if (top != null) item(key = "top") {
                        Column(verticalArrangement = Arrangement.spacedBy(u(6f))) {
                            SectionTitle("Top match")
                            TvWideCard(top, u(200f), showLogo = true) { open(top) }
                        }
                    }
                    // Keyed, so switching All, Movies and Series never hands one row's place in the list to the other.
                    if (kind != SearchKind.Series && movies.isNotEmpty()) item(key = "movies") { ResultRow("Movies", movies, ::open) }
                    if (kind != SearchKind.Movies && series.isNotEmpty()) item(key = "series") { ResultRow("Series", series, ::open) }
                }
            }
        } }
        if (typing) TvKeyboard(
            Modifier.align(Alignment.BottomCenter).padding(bottom = u(26f)),
            onKey = { query += it },
            onBackspace = { query = query.dropLast(1) },
            onClear = { query = ""; submitted = "" },
            onDone = { submit(query) },
        )
        // A fade to the page colour under the hints, so a card's title never runs into them.
        else Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(u(64f))
                .background(Brush.verticalGradient(0f to HarborColors.Canvas.copy(alpha = 0f), 0.55f to HarborColors.Canvas.copy(alpha = 0.85f), 1f to HarborColors.Canvas)),
        )
        HintBar(Modifier.align(Alignment.BottomEnd), if (typing || onField) TypingHints else BrowsingHints)
    }
}

/** "Type" on its own is the kind of a title in the tables, so pressing keys has an entry of its own. */
private val typeKeys: String get() = app.harbor.android.i18n.I18n.tr("Type (keys)").takeIf { it != "Type (keys)" } ?: "Type"
private val TypingHints get() = listOf("OK" to typeKeys, "Back" to "Back")
private val BrowsingHints = listOf("OK" to "Select", "Back" to "Back")

/** One text suggestion while typing: OK searches for it. */
@Composable
private fun HintRow(text: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(u(5f))).background(if (focused) HarborColors.Ink else Color.Transparent)
            .clickable(interactionSource = source, indication = null, onClick = onClick).padding(horizontal = u(8f), vertical = u(4f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(u(7f)),
    ) {
        Icon(Icons.Rounded.Search, null, tint = if (focused) HarborColors.Canvas else HarborColors.InkSubtle, modifier = Modifier.size(u(9f)))
        Text(text, color = if (focused) HarborColors.Canvas else HarborColors.Ink, fontSize = s(9.5f), fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Title names for what's typed, from Cinemeta's search alone: light enough for a TV while typing. */
private suspend fun titleHints(repository: Repository, q: String): List<String> {
    val cinemeta = repository.metaAddons().firstOrNull { it.manifest.id == app.harbor.android.data.AddonClient.CINEMETA_ID } ?: return emptyList()
    val lists = kotlinx.coroutines.coroutineScope {
        cinemeta.manifest.catalogs.filter { it.supportsSearch }.take(2).map { c ->
            async { runCatching { app.harbor.android.data.AddonClient.catalog(cinemeta, c, mapOf("search" to q)) }.getOrDefault(emptyList()) }
        }.awaitAll()
    }
    val names = (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i)?.name } }
    // Names that start with what's typed come first.
    return names.filter { it.isNotBlank() }.sortedBy { if (it.startsWith(q, ignoreCase = true)) 0 else 1 }.take(8)
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ResultRow(title: String, metas: List<Meta>, open: (Meta) -> Unit) {
    val shown = remember(metas) { metas.take(30) }
    Column(verticalArrangement = Arrangement.spacedBy(u(6f))) {
        SectionTitle(title, metas.size)
        CompositionLocalProvider(LocalBringIntoViewSpec provides TvDefaultScroll) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(u(10f)), contentPadding = PaddingValues(vertical = u(4f))) {
                items(shown, key = { it.id }) { m -> TvWideCard(m, u(160f), showLogo = true) { open(m) } }
            }
        }
    }
}

@Composable
internal fun SearchField(query: String, typing: Boolean, focus: FocusRequester, hint: String = "Search Harbor", onType: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(7f))
    Row(
        Modifier.fillMaxWidth().height(u(28f)).focusRequester(focus).clip(shape).background(Panel)
            .border(1.dp, if (focused || typing) HarborColors.Ink.copy(alpha = 0.6f) else HarborColors.Ink.copy(alpha = 0.12f), shape)
            .clickable(interactionSource = source, indication = null, onClick = onType)
            .padding(horizontal = u(10f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(u(7f)),
    ) {
        Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(u(11f)))
        Text(
            query.ifEmpty { app.harbor.android.i18n.I18n.tr(hint) } + if (typing) "|" else "",
            color = if (query.isEmpty()) HarborColors.InkSubtle else HarborColors.Ink, fontSize = s(10f), fontWeight = FontWeight.Medium,
            maxLines = 1, modifier = Modifier.weight(1f),
        )
        Row(
            Modifier.clip(RoundedCornerShape(u(4f))).background(if (typing) lerp(HarborColors.RaisedSolid, HarborColors.InkSubtle, 0.16f) else Color.Transparent).padding(horizontal = u(6f), vertical = u(2f)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(3f)),
        ) {
            Icon(Icons.Rounded.Keyboard, null, tint = HarborColors.InkMuted, modifier = Modifier.size(u(9f)))
            Text(typeKeys, color = HarborColors.InkMuted, fontSize = s(7.5f), fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Search's own field (bp-search.tsx): large, with Type and Phone at its end. */
@Composable
private fun BigSearchField(query: String, typing: Boolean, focus: FocusRequester, onType: () -> Unit, onFocus: (Boolean) -> Unit, onPhone: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    LaunchedEffect(focused) { onFocus(focused) }
    val shape = RoundedCornerShape(u(8f))
    Row(
        Modifier.fillMaxWidth().height(u(37f)).clip(shape).background(Panel).border(if (focused) 2.dp else 1.dp, if (focused || typing) FocusStroke else Edge2, shape).padding(end = u(6f)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(5f)),
    ) {
        Row(
            Modifier.weight(1f).fillMaxHeight().focusRequester(focus).clickable(interactionSource = source, indication = null, onClick = onType).padding(start = u(13f)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(9f)),
        ) {
            Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(u(14.5f)))
            Text(
                query.ifEmpty { app.harbor.android.i18n.I18n.tr("Search Harbor") } + if (typing) "|" else "",
                color = if (query.isEmpty()) HarborColors.InkSubtle else HarborColors.Ink, fontSize = s(13f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        FieldChip(typeKeys, Icons.Rounded.Keyboard, typing, onType)
        FieldChip("Phone", Icons.Rounded.Smartphone, false, onPhone)
    }
}

@Composable
private fun FieldChip(label: String, icon: ImageVector, on: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ink = if (focused) HarborColors.Canvas else HarborColors.Ink
    val shape = RoundedCornerShape(u(5f))
    Row(
        Modifier.height(u(25f)).clip(shape).background(if (focused) HarborColors.Ink else if (on) SetupOn else Color.Transparent)
            .border(1.dp, if (focused || on) Color.Transparent else Edge2, shape).clickable(interactionSource = source, indication = null, onClick = onClick).padding(horizontal = u(9f)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(4.5f)),
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(u(11f)))
        Text(label, color = ink, fontSize = s(9f), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** The suggestions' posters, far back behind the page. */
@Composable
private fun SearchMosaic(metas: List<Meta>) {
    val posters = remember(metas) { metas.mapNotNull { it.poster }.take(16) }
    if (posters.size < 8) return
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = 0.07f; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }, verticalArrangement = Arrangement.spacedBy(u(8f))) {
            posters.chunked(8).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(u(8f))) {
                    row.forEach { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).aspectRatio(2f / 3f).clip(RoundedCornerShape(u(5f)))) }
                }
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.7f to HarborColors.Canvas)))
    }
}

/** How to type here from a phone: Your Devices' remote, which this field answers to. */
@Composable
private fun PhoneTyping(onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.78f)), contentAlignment = Alignment.Center) {
            Column(Modifier.width(u(310f)).clip(RoundedCornerShape(u(12f))).background(Panel).padding(u(23f)), verticalArrangement = Arrangement.spacedBy(u(9f))) {
                Text("Type with your phone", color = HarborColors.Ink, fontSize = s(17f), fontWeight = FontWeight.SemiBold, fontFamily = HarborFonts.display(HarborDisplay.fontPair))
                Text(
                    "Open Harbor on your phone, go to Your Devices, choose this TV and open its remote. What you type there shows up in this search.",
                    color = HarborColors.InkMuted, fontSize = s(9.5f), lineHeight = s(14.5f), modifier = Modifier.padding(bottom = u(5f)),
                )
                PickerRow(Modifier.focusRequester(first), "Close", null, picked = false, centered = true, onClick = onClose)
            }
        }
        LaunchedEffect(Unit) { repeat(15) { delay(40); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
    }
}

/** Big Picture's keyboard (bp-keyboard.tsx): numbers, letters, symbols, space, delete, clear and Done. */
@Composable
internal fun TvKeyboard(modifier: Modifier, onKey: (String) -> Unit, onBackspace: () -> Unit, onClear: () -> Unit, onDone: () -> Unit, done: String = "Search", address: Boolean = false) {
    var symbols by remember { mutableStateOf(false) }
    // Sign-ins and addresses: capitals, and the ends of an address whole.
    var capitals by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val rows = if (symbols) listOf("1234567890", "!?&@#:;()/", "+=*%\"_~<>'", "$€£,.-[]{}")
    else listOf("1234567890", "qwertyuiop", "asdfghjkl'", "zxcvbnm,.-")
    // Latin keys keep their places in Arabic and Hebrew too.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) { Column(
        // Across the screen, keys big enough to read from the sofa.
        modifier.fillMaxWidth().clip(RoundedCornerShape(u(12f))).background(lerp(HarborColors.Canvas, HarborColors.SurfaceSolid, 0.25f).copy(alpha = 0.949f)).padding(u(12f)),
        verticalArrangement = Arrangement.spacedBy(u(6f)),
    ) {
        rows.forEachIndexed { r, keys ->
            Row(horizontalArrangement = Arrangement.spacedBy(u(6f))) {
                keys.forEachIndexed { i, c ->
                    val text = if (capitals) c.uppercase() else c.toString()
                    Key(text, Modifier.weight(1f), if (r == 0 && i == 0) first else null) { onKey(text) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(u(6f))) {
            Key(if (symbols) "abc" else "?#+", Modifier.weight(1.4f)) { symbols = !symbols }
            if (address) {
                Key("shift", Modifier.weight(1.4f), label = if (capitals) "ABC" else "Abc", accent = capitals) { capitals = !capitals }
                listOf("http://", "https://", ".com", ".m3u", ":", "/").forEach { part -> Key(part, Modifier.weight(if (part.length > 1) 1.5f else 0.8f), label = part) { onKey(part) } }
            } else Key("space", Modifier.weight(4f), label = "␣") { onKey(" ") }
            Key("delete", Modifier.weight(1.4f), icon = Icons.AutoMirrored.Rounded.Backspace) { onBackspace() }
            Key("clear", Modifier.weight(1.4f), icon = Icons.Rounded.Close) { onClear() }
        }
        Key("Search", Modifier.fillMaxWidth(), label = "↵  " + app.harbor.android.i18n.I18n.tr(done), accent = true) { onDone() }
    } }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** Edits [value] a key at a time. Two presses can land before the screen is drawn again, and neither may be lost. */
@Composable
internal fun rememberTyped(value: String, onChange: (String) -> Unit): ((String) -> String) -> Unit {
    val typed = remember { arrayOf(value) }
    androidx.compose.runtime.SideEffect { typed[0] = value }
    return { edit -> typed[0] = edit(typed[0]); onChange(typed[0]) }
}

@Composable
private fun Key(text: String, modifier: Modifier, focus: FocusRequester? = null, label: String? = null, icon: ImageVector? = null, accent: Boolean = false, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Box(
        modifier.height(u(32f)).then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .clip(RoundedCornerShape(u(6f)))
            .background(
                when {
                    focused -> HarborColors.Ink
                    accent -> HarborColors.Accent
                    else -> lerp(HarborColors.ElevatedSolid, HarborColors.RaisedSolid, 0.077f)
                },
            )
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val ink = if (focused) HarborColors.Canvas else if (accent) HarborColors.OnAccent else HarborColors.Ink
        if (icon != null) Icon(icon, text, tint = ink, modifier = Modifier.size(u(17f)))
        else Text(label ?: text, color = ink, fontSize = s(15f), fontWeight = FontWeight.SemiBold)
    }
}

// ---------------- Library ----------------

private enum class LibTab(val label: String, val id: String) {
    Saved("Saved", "library"), Watchlist("Watchlist", "watchlist"), History("History", "history"), Favorites("Favorites", "favorites"),
    // Big Picture's service tabs (bp-library.tsx), each only while that service is connected.
    Trakt("Trakt", "trakt"), Simkl("Simkl", "simkl"), AniList("AniList", "anilist"), Mal("MyAnimeList", "mal"),
    PublicMetaDb("PMDB", "publicmetadb"),
    ;
    val remote: Boolean get() = ordinal >= Trakt.ordinal
}
private enum class LibSort(val label: String) { Recent("Recent"), Az("A-Z"), Year("Year") }

/** A service tab's lists ("Watchlist", "Watched"), or why they couldn't load. */
private class RemoteSections(val sections: List<Pair<String, List<Meta>>>, val error: String? = null)

// Retain only successful service tabs; Refresh and expiry leave failures retryable.
private object RemoteTabCache {
    private val entries = LinkedHashMap<List<Any?>, Pair<Long, RemoteSections>>(4, 0.75f, true)
    @Synchronized fun get(key: List<Any?>): RemoteSections? {
        val entry = entries[key] ?: return null
        if (android.os.SystemClock.elapsedRealtime() - entry.first < 5 * 60_000L) return entry.second
        entries.remove(key)
        return null
    }
    @Synchronized fun put(key: List<Any?>, value: RemoteSections) {
        if (value.error != null) return
        entries[key] = android.os.SystemClock.elapsedRealtime() to value
        while (entries.size > 2) entries.remove(entries.keys.first())
    }
    @Synchronized fun remove(key: List<Any?>) { entries.remove(key) }
}

/** The phone Library's calls for each service tab (LibraryScreen.kt), read-only on a TV. */
private suspend fun loadRemoteTab(
    repository: Repository, tab: LibTab, trackers: app.harbor.android.data.TrackerSettings, settings: app.harbor.android.data.AppSettings,
    pmdb: app.harbor.android.data.PmdbSession?, pmdbListId: String?,
): List<Pair<String, List<Meta>>> = when (tab) {
    LibTab.Trakt -> if (trackers.trakt?.accessToken == null) emptyList() else app.harbor.android.ui.loadAll(listOf(
        "Watchlist" to { repository.withTrakt { app.harbor.android.data.Trakt.watchlist(it) } },
        "Watched" to { repository.withTrakt { app.harbor.android.data.Trakt.watched(it) } },
    ))
    LibTab.Simkl -> if (trackers.simkl?.accessToken == null) emptyList() else {
        val entries = repository.withSimkl { Simkl.listEntries(it) }
        val groups = kotlinx.coroutines.withContext(Net.parseDispatcher) { SimklFranchises.group(entries) }
        val anime = Simkl.enhanceFranchises(groups).mapNotNull { group -> group.card()?.let { group.statuses to it.meta } }
        val shows = entries.filter { it.section == SimklListKind.Shows }
        val movies = entries.filter { it.section == SimklListKind.Movies }
        listOf(SimklListStatus.Watching, SimklListStatus.Plan, SimklListStatus.Completed).map { status ->
            status.label to (shows.filter { it.status == status }.mapNotNull { it.meta() } +
                anime.filter { status in it.first }.map { it.second } +
                movies.filter { it.status == status }.mapNotNull { it.meta() })
        }
    }
    LibTab.AniList -> trackers.anilist?.let { entrySections(app.harbor.android.data.AniListLibrary.entries(it), app.harbor.android.data.AniListLibrary.statuses) }.orEmpty()
    LibTab.Mal -> trackers.mal?.let { entrySections(app.harbor.android.data.MalLibrary.entries(it), app.harbor.android.data.MalLibrary.statuses) }.orEmpty()
    LibTab.PublicMetaDb -> pmdb?.let { session ->
        app.harbor.android.data.PublicMetaDb.resolveList(session, pmdbListId)?.let { list ->
            listOf(list.name to app.harbor.android.data.PublicMetaDb.listItems(session, list.id).map(app.harbor.android.data.PublicMetaDb::toMeta))
        }
    }.orEmpty()
    else -> emptyList()
}

/** An anime list by status, then each custom list under its own name (anilist-tab.tsx). */
private fun entrySections(entries: List<app.harbor.android.data.ListEntry>, statuses: List<Pair<String, String>>): List<Pair<String, List<Meta>>> =
    statuses.map { (status, title) -> title to entries.filter { it.status == status }.map { it.meta } } +
        entries.flatMap { it.customLists }.distinct().map { name -> name to entries.filter { name in it.customLists }.map { it.meta } }

/**
 * Big Picture's Library: Saved, Watchlist, History and Favorites as chips, then a chip for each
 * connected service (Trakt, Simkl, AniList, MyAnimeList, PMDB), the sort and Refresh,
 * and the titles as a poster grid grouped by when you added or watched them (or by the service's lists).
 */
@Composable
fun TvLibrary(repository: Repository, onOpen: (Meta) -> Unit) = withUnit {
    val library by repository.library.collectAsState()
    val myList by repository.myList.collectAsState()
    val shelves by repository.shelves.collectAsState()
    val nuvioLibrary by repository.accounts.nuvioLibrary.collectAsState()
    val continuing by repository.continueWatching.collectAsState()
    val settings by repository.settings.collectAsState()
    val trackers by repository.trackers.collectAsState()
    val pmdb by repository.accounts.pmdb.collectAsState()
    val pmdbListId by repository.accounts.pmdbListId.collectAsState()
    val traktWatchlist by repository.traktWatchlist.collectAsState()
    app.harbor.android.ui.FollowStremioLibrary(repository)
    var tab by rememberSaveable { mutableStateOf(LibTab.Saved) }
    val available = app.harbor.android.data.LibraryTabs.available(trackers, settings, pmdb != null).map { it.first }
    val tabs = LibTab.entries.filter { !it.remote || it.id in available }
    if (tab !in tabs) tab = LibTab.Saved
    var reload by remember { mutableStateOf(0) }
    // Who is signed in to the open tab's service: a new sign-in loads it again, a refreshed token doesn't.
    val remoteKey: Any? = when (tab) {
        LibTab.Trakt -> trackers.trakt?.let { it.user to (it.accessToken != null) }
        LibTab.Simkl -> trackers.simkl?.let { it.user to (it.accessToken != null) }
        LibTab.AniList -> trackers.anilist?.let { it.user to (it.accessToken != null) }
        LibTab.Mal -> trackers.mal?.let { it.user to (it.accessToken != null) }
        LibTab.PublicMetaDb -> pmdb to pmdbListId
        else -> null
    }
    val remoteCacheKey = listOf(repository, repository.activeProfile.value?.id, tab, remoteKey, trackers, settings)
    var remote by remember(remoteCacheKey) { mutableStateOf(RemoteTabCache.get(remoteCacheKey)) }
    LaunchedEffect(remoteCacheKey, reload) {
        remote = RemoteTabCache.get(remoteCacheKey)
        if (!tab.remote || remote != null) return@LaunchedEffect
        remote = try { RemoteSections(loadRemoteTab(repository, tab, trackers, settings, pmdb, pmdbListId)) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { RemoteSections(emptyList(), e.message ?: e.javaClass.simpleName) }
        remote?.let { RemoteTabCache.put(remoteCacheKey, it) }
    }
    var showTabs by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(LibSort.Recent) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    fun time(s: String?) = s?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
    val watched = HarborDisplay.watchedIds
    val entries: List<Pair<Meta, Long>> = remember(tab, library, myList, nuvioLibrary, traktWatchlist, continuing, shelves, watched, HarborDisplay.settings.libraryBookmarkedOnly, HarborDisplay.myListIds) {
        val saved = (library.filter { !repository.accounts.nuvioActive && app.harbor.android.data.SavedTitles.listed(it, HarborDisplay.settings.libraryBookmarkedOnly) }.map { it.toMeta() to maxOf(time(it.state?.lastWatched), time(it.mtime)) } +
            (if (repository.accounts.nuvioActive) nuvioLibrary else myList).map { it to 0L } + traktWatchlist.map { it to 0L }).distinctBy { app.harbor.android.data.CardIds.knownImdb(it.first) ?: it.first.id }
        when (tab) {
            LibTab.Saved -> saved
            LibTab.Watchlist -> saved.filter { it.first.id !in watched && (HarborDisplay.settings.libraryBookmarkedOnly || repository.isSaved(it.first)) }
            // What you've played: watched library titles and everything in Continue Watching.
            LibTab.History -> (continuing.map { it.meta to it.updatedAt } +
                library.filter { (it.state?.timesWatched ?: 0) > 0 || (it.state?.flaggedWatched ?: 0) > 0 }
                    .map { it.toMeta() to time(it.state?.lastWatched ?: it.mtime) }).distinctBy { it.first.id }
            LibTab.Favorites -> shelves.favorites.map { it to 0L }
            else -> emptyList()
        }
    }
    val sorted = remember(entries, sort) { when (sort) {
        LibSort.Recent -> entries.sortedByDescending { it.second }
        LibSort.Az -> entries.sortedBy { it.first.name.lowercase() }
        LibSort.Year -> entries.sortedByDescending { it.first.year ?: "" }
    } }
    // Groups as Big Picture's: TODAY, then each year (by when you added it, or the title's year for A-Z and Year).
    // A service tab: its own lists in its order, each sorted as chosen.
    val today = java.time.LocalDate.now()
    val loaded = remote
    val groups: List<Pair<String, List<Meta>>> = remember(tab, loaded, sorted, sort, today) { if (tab.remote) loaded?.sections.orEmpty().map { (title, metas) ->
        title.uppercase() to metas.distinctBy { it.id }.let { list ->
            when (sort) {
                LibSort.Recent -> list
                LibSort.Az -> list.sortedBy { it.name.lowercase() }
                LibSort.Year -> list.sortedByDescending { it.year ?: "" }
            }
        }
    }.filter { it.second.isNotEmpty() } else sorted.groupBy { (meta, at) ->
        if (sort == LibSort.Recent && at > 0) {
            val day = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            if (day == today) "TODAY" else day.year.toString()
        } else if (sort == LibSort.Year) meta.year ?: "UNDATED" else if (sort == LibSort.Az) meta.name.firstOrNull()?.uppercaseChar()?.toString() ?: "#" else "EARLIER"
    }.map { (label, list) -> label to list.map { it.first } } }
    val chunks = remember(groups) { groups.map { it.second.chunked(8) } }
    val count = groups.sumOf { it.second.size }
    Column(Modifier.fillMaxSize().padding(top = u(6f))) {
        Row(horizontalArrangement = Arrangement.spacedBy(u(5f)), verticalAlignment = Alignment.CenterVertically) {
            tabs.filter { app.harbor.android.data.LibraryTabs.shown(it.id, settings.libraryHiddenTabs, tab.id) }.forEachIndexed { i, t ->
                TvPill(app.harbor.android.i18n.I18n.sense(t.label, "watched"), tab == t, focus = if (i == 0) first else null) { tab = t }
            }
            TvPill("Tabs", showTabs) { showTabs = !showTabs }
            Spacer(Modifier.weight(1f))
            Text("$count TITLES", color = HarborColors.InkSubtle, fontSize = s(6.5f), fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
        }
        if (showTabs) Row(Modifier.padding(top = u(6f)), horizontalArrangement = Arrangement.spacedBy(u(5f)), verticalAlignment = Alignment.CenterVertically) {
            Text("Show tabs", color = HarborColors.InkMuted, fontSize = s(7f))
            tabs.filter { it != LibTab.Saved }.forEach { t ->
                TvPill(app.harbor.android.i18n.I18n.sense(t.label, "watched"), t.id !in settings.libraryHiddenTabs) {
                    repository.updateSettings { it.copy(libraryHiddenTabs = app.harbor.android.data.LibraryTabs.toggle(it.libraryHiddenTabs, t.id)) }
                    if (tab == t && t.id !in settings.libraryHiddenTabs) tab = LibTab.Saved
                }
            }
        }
        Row(Modifier.padding(top = u(6f), bottom = u(8f)), horizontalArrangement = Arrangement.spacedBy(u(5f))) {
            TvPill(app.harbor.android.i18n.I18n.tr("All") + " · " + app.harbor.android.i18n.I18n.tr(sort.label), true, icon = Icons.Rounded.Sort) { sort = LibSort.entries[(sort.ordinal + 1) % LibSort.entries.size] }
            TvPill("Refresh", false, icon = Icons.Rounded.Refresh) { RemoteTabCache.remove(remoteCacheKey); reload++; scope.launch { repository.refresh() } }
        }
        if (groups.isEmpty()) Text(
            when {
                !tab.remote -> "Nothing here yet."
                loaded == null -> "Loading your ${tab.label} list…"
                // The service's own words, as on phones: so a lapsed sign-in reads as one.
                loaded.error != null -> "Couldn't reach ${tab.label}: ${loaded.error.take(160)}"
                else -> "Your list on this service is empty."
            },
            color = HarborColors.InkMuted, fontSize = s(10f), modifier = Modifier.padding(top = u(20f)),
        )
        BoxWithConstraints {
            // Eight in a row, whatever the side bar leaves.
            val poster = minOf(u(97f), (maxWidth - u(10f) * 7) / 8)
            LazyColumn(contentPadding = PaddingValues(bottom = u(50f)), verticalArrangement = Arrangement.spacedBy(u(8f))) {
                groups.forEachIndexed { g, (label, list) ->
                    item(key = "h-$g-$label", contentType = "library-heading") {
                        Row(horizontalArrangement = Arrangement.spacedBy(u(4f)), verticalAlignment = Alignment.CenterVertically) {
                            Text(label, color = HarborColors.InkSubtle, fontSize = s(6.5f), fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                            Text("${list.size}", color = HarborColors.InkSubtle.copy(alpha = 0.6f), fontSize = s(6.5f), fontWeight = FontWeight.Bold)
                        }
                    }
                    itemsIndexed(chunks[g], key = { i, _ -> "r-$g-$label-$i" }, contentType = { _, _ -> "library-row" }) { _, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(u(10f)), modifier = Modifier.padding(vertical = u(3f))) {
                            // Back from a title, its poster takes the ring again (as on Home).
                            CompositionLocalProvider(LocalHomeFocusRestore provides true) {
                                row.forEach { m -> PosterTile(m, null, {}, width = poster, onClick = { onOpen(m) }) }
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        // A poster scrolled out of view can't take it back: then the first chip after all.
        val pending = TvReturnFocus.target
        if (pending != null) {
            delay(500)
            if (TvReturnFocus.target != pending) return@LaunchedEffect
            TvReturnFocus.clearIf(pending)
        }
        runCatching { first.requestFocus() }
    }
}

// ---------------- Collections ----------------

/**
 * Big Picture's Collections: All and each category as chips, then the franchises as wide cards
 * with how many films each holds. OK opens the collection.
 */
@Composable
fun TvCollections(repository: Repository) = withUnit {
    val tmdbKey by repository.tmdbKey.collectAsState()
    val open = app.harbor.android.ui.LocalOpenPage.current
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    // Filtered and split into rows once per category, not on every pass.
    val rows = remember(category) { app.harbor.android.data.Discover.collections.filter { it.id > 0 && (category == null || category in it.cats) }.chunked(5) }
    Column(Modifier.fillMaxSize().padding(top = u(6f))) {
        if (tmdbKey == null) {
            app.harbor.android.ui.EmptyState("Collections need a TMDB key", "Add your free TMDB key in Settings > Metadata providers to browse franchises.")
            return@Column
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(u(5f)), modifier = Modifier.padding(bottom = u(10f))) {
            item { TvPill("All", category == null, focus = first) { category = null } }
            items(app.harbor.android.data.Discover.collectionCategories, key = { it }) { c -> TvPill(c, category == c) { category = c } }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = u(50f)), verticalArrangement = Arrangement.spacedBy(u(10f))) {
            items(rows, key = { it.first().id }, contentType = { "collection-row" }) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(u(10f))) {
                    row.forEach { c -> CollectionTile(c, tmdbKey) { open("collection/${c.id}") } }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
internal fun CollectionTile(c: app.harbor.android.data.CatalogCollection, tmdbKey: String?, focus: FocusRequester? = null, onFocused: () -> Unit = {}, onClick: () -> Unit) {
    var data by remember(c.id) { mutableStateOf<app.harbor.android.data.Tmdb.Collection?>(null) }
    if (tmdbKey != null) LaunchedEffect(c.id, tmdbKey) { data = runCatching { app.harbor.android.data.Tmdb.collection(tmdbKey, c.id) }.getOrNull() }
    TvTileBox(u(162f), 16f / 9f, u(6f), focus, onFocused, onClick = onClick) { _ ->
        // A tile is a fifth of the screen: TMDB's w780 backdrop is plenty, and a slow TV decodes it far faster than w1280.
        data?.backdrop?.let { AsyncImage(it.replace("/w1280/", "/w780/"), c.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Void.copy(alpha = 0.92f))))
        Column(Modifier.align(Alignment.BottomStart).padding(u(7f))) {
            data?.parts?.size?.takeIf { it > 0 }?.let {
                Text("$it FILMS", color = HarborColors.InkMuted, fontSize = s(6f), fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            }
            Text(c.name, color = HarborColors.Ink, fontSize = s(9f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
