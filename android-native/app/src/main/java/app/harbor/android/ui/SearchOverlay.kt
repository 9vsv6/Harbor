package app.harbor.android.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.R
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.items
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject

/** Hands a query from the search panel to the Search page, and keeps Harbor's recent searches. */
object SearchBridge {
    val pending = MutableStateFlow<String?>(null)
    private const val PREFS = "search-history"

    fun history(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("recent", null)
            ?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    fun remember(context: Context, query: String) {
        val q = query.trim().takeIf { it.length >= 2 } ?: return
        val next = (listOf(q) + history(context).filterNot { it.equals(q, ignoreCase = true) }).take(12)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("recent", next.joinToString("\n")).apply()
    }

    fun forget(context: Context, query: String?) {
        val next = if (query == null) emptyList() else history(context).filterNot { it == query }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("recent", next.joinToString("\n")).apply()
    }
}

/** Harbor's top bar search: a wide pill, the placeholder, and its "/" key hint. */
@Composable
fun TopSearchBar(modifier: Modifier = Modifier, onOpen: () -> Unit) {
    Row(
        modifier.statusBarsPadding().padding(top = 10.dp).widthIn(max = 450.dp).fillMaxWidth().height(48.dp)
            .glass(CircleShape, HarborColors.Surface.copy(alpha = 0.902f), HarborColors.EdgeSoft, floats = true)
            .clickable(onClick = onOpen).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val ink = if (HarborGlass.on) HarborColors.Ink else HarborColors.InkSubtle
        Icon(Icons.Rounded.Search, null, tint = ink, modifier = Modifier.size(20.dp))
        Text("Search movies, shows, people...", color = ink, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Box(Modifier.size(24.dp).clip(CircleShape).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
            Text("/", color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The end of PC's top bar on tablets: your notifications and Watch Together, with the room's code while you're in one. */
@Composable
fun TopBarActions(modifier: Modifier = Modifier) {
    val bell by app.harbor.android.data.notifications.NotificationCenter.state.collectAsState()
    val room by app.harbor.android.data.together.Together.client.snapshot.collectAsState()
    val talk by app.harbor.android.data.together.Together.unread.collectAsState()
    Row(modifier.statusBarsPadding().padding(top = 10.dp, end = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // As on PC, there's no bell without a Harbor account.
        if (bell.account != null) Box {
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable { app.harbor.android.data.notifications.NotificationCenter.open = true },
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.set_bell), "Notifications", tint = HarborColors.Ink, modifier = Modifier.size(20.dp)) }
            UnreadBadge(bell.unread, Modifier.align(Alignment.TopEnd))
        }
        Box {
            Row(
                Modifier.height(48.dp).widthIn(min = 48.dp).glass(CircleShape, HarborColors.Elevated.copy(alpha = 0.85f), floats = true)
                    .clickable { app.harbor.android.data.together.Together.sheet.value = true }.padding(horizontal = if (room.inRoom) 16.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
            ) {
                Icon(painterResource(R.drawable.nav_together), "Watch together", tint = if (room.inRoom) HarborColors.Accent else HarborColors.Ink, modifier = Modifier.size(20.dp))
                if (room.inRoom) app.harbor.android.i18n.NameText("${room.room.orEmpty()} · ${room.participants.size}", color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            if (talk) NewDot(Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 3.dp))
        }
    }
}

/** A "Jump to" destination: its label, Harbor's glyph, and where it goes. */
data class JumpTo(val label: String, val glyph: Int, val go: () -> Unit)

/**
 * Harbor's search panel: the field (Esc closes), recent searches with Clear history,
 * Jump to, Try a genre, and Surprise me. Enter searches on the Search page.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchOverlay(jumps: List<JumpTo>, onSearch: (String) -> Unit, onGenre: (String) -> Unit, onOpen: (Meta) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(SearchBridge.history(context)) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun search(q: String) {
        if (q.isBlank()) return
        SearchBridge.remember(context, q)
        onSearch(q.trim())
        onClose()
    }
    // A phone gets the same panel, nearly edge to edge and with smaller type; held sideways too.
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600 || phoneSideways()
    val big = if (narrow) 17.sp else 22.sp
    val side = if (narrow) 18.dp else 28.dp
    // Edge to edge, with the bars and the keyboard kept clear here: sideways on a phone the dialog's own
    // window was shifted right and ran off the screen, and the keyboard hid the results.
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // The dialog's window covers the camera cutout too (sideways it's on the left edge): kept out of it,
        // the window moved right by the cutout's width but stayed full width, so the panel ran off the screen.
        val dialogView = androidx.compose.ui.platform.LocalView.current
        androidx.compose.runtime.SideEffect {
            (dialogView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    w.attributes = w.attributes.apply {
                        layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    }
                }
                w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            }
        }
        Box(Modifier.fillMaxSize().clickable(onClick = onClose).systemBarsPadding().displayCutoutPadding().imePadding().padding(horizontal = if (narrow) 10.dp else 48.dp, vertical = if (narrow) 10.dp else 40.dp), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 1100.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(lerp(HarborColors.Surface, HarborColors.Elevated, 0.78f).copy(alpha = 0.949f))
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(28.dp)).clickable(enabled = false) {},
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = side, vertical = if (narrow) 16.dp else 22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (narrow) 12.dp else 16.dp)) {
                    Icon(Icons.Rounded.Search, null, tint = HarborColors.InkMuted, modifier = Modifier.size(if (narrow) 22.dp else 28.dp))
                    Box(Modifier.weight(1f)) {
                        app.harbor.android.ui.devices.RemoteTypable(true, query, "Search", { query = it }, { search(query) }) { onClose() }
                        if (query.isEmpty()) Text(if (narrow) "Search movies, shows, people..." else "Search movies, shows, people, genres, years...", color = HarborColors.InkSubtle, fontSize = big, maxLines = 1)
                        BasicTextField(
                            query, { query = it },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = big),
                            cursorBrush = SolidColor(HarborColors.Accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { search(query) }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    }
                    // A phone has no Esc key: a close button instead.
                    if (narrow) Icon(Icons.Rounded.Close, "Close", tint = HarborColors.InkMuted,
                        modifier = Modifier.size(32.dp).clip(CircleShape).background(HarborColors.Elevated).clickable(onClick = onClose).padding(7.dp))
                    else Text(
                        "ESC", color = HarborColors.InkMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(HarborColors.Elevated).clickable(onClick = onClose).padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = side, vertical = if (narrow) 18.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(if (narrow) 22.dp else 28.dp)) {
                    if (query.trim().length >= 2) {
                        Pill("Search for \"${query.trim()}\"", icon = { Icon(Icons.Rounded.Search, null, tint = HarborColors.Ink, modifier = Modifier.size(18.dp)) }) { search(query) }
                    }
                    // Titles while you type, as the TV's search suggests them: Cinemeta's search alone,
                    // once you pause, so each key doesn't start a full search of every addon.
                    var live by remember { mutableStateOf<List<Meta>>(emptyList()) }
                    LaunchedEffect(query) {
                        val q = query.trim()
                        if (q.length < 2) { live = emptyList(); return@LaunchedEffect }
                        kotlinx.coroutines.delay(TYPING_PAUSE)
                        live = liveMatches(q)
                    }
                    if (live.isNotEmpty() && query.trim().length >= 2) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Eyebrow("Titles")
                            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(live.size, key = { live[it].type + live[it].id }) { i ->
                                    val m = live[i]
                                    LiveCard(m, if (narrow) 96.dp else 120.dp) { SearchBridge.remember(context, query); history = SearchBridge.history(context); onOpen(m); onClose() }
                                }
                            }
                        }
                    }
                    val shownHistory = if (query.isBlank()) history else history.filter { it.contains(query.trim(), ignoreCase = true) }
                    if (shownHistory.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Eyebrow("Recent searches", Modifier.weight(1f))
                                Text(if (narrow) "CLEAR" else "CLEAR HISTORY", color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp,
                                    modifier = Modifier.clickable { SearchBridge.forget(context, null); history = emptyList() })
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                shownHistory.forEach { h ->
                                    Row(
                                        Modifier.clip(CircleShape).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, CircleShape)
                                            .clickable { search(h) }.padding(start = 18.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(h, color = HarborColors.Ink, fontSize = 15.sp, maxLines = 1)
                                        Icon(Icons.Rounded.Close, "Remove", tint = HarborColors.InkSubtle, modifier = Modifier.size(22.dp).clip(CircleShape).clickable {
                                            SearchBridge.forget(context, h); history = SearchBridge.history(context)
                                        }.padding(3.dp))
                                    }
                                }
                            }
                        }
                    }
                    if (jumps.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Eyebrow("Jump to")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            jumps.forEach { j ->
                                Pill(j.label, bold = true, icon = { Icon(painterResource(j.glyph), null, tint = HarborColors.Ink, modifier = Modifier.size(22.dp)) }) { j.go(); onClose() }
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Eyebrow("Try a genre")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            GENRE_TILES.sorted().forEach { g -> Pill(g) { onGenre(g); onClose() } }
                        }
                    }
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Pill("Surprise me", bold = true, icon = { Icon(Icons.Rounded.Shuffle, null, tint = HarborColors.Ink, modifier = Modifier.size(18.dp)) }) {
                            // A random well-liked film from Cinemeta's top list, as Harbor's Surprise me.
                            scope.launch {
                                val pick = runCatching {
                                    val json = Net.json.parseToJsonElement(Net.get("https://v3-cinemeta.strem.io/catalog/movie/top.json")).jsonObject
                                    (json["metas"] as? JsonArray).orEmpty().mapNotNull { runCatching { Net.json.decodeFromJsonElement(Meta.serializer(), it) }.getOrNull() }.randomOrNull()
                                }.getOrNull()
                                pick?.let { onOpen(it); onClose() }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Eyebrow(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp, modifier = modifier)
}

@Composable
private fun Pill(label: String, bold: Boolean = false, icon: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, CircleShape).clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        icon?.invoke()
        Text(label, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium)
    }
}

private fun JsonArray?.orEmpty() = this ?: emptyList()

/** Harbor's nav glyphs for the panel's Jump to. */
object JumpGlyphs {
    val home = R.drawable.nav_home
    val discover = R.drawable.nav_explore
    val movies = R.drawable.nav_movies
    val shows = R.drawable.nav_tv
    val anime = R.drawable.nav_anime
    val calendar = R.drawable.nav_calendar
    val library = R.drawable.nav_library
    val collections = R.drawable.nav_collections
    val downloads = R.drawable.nav_download
}

/** Cinemeta's movie and series matches for what's typed, alternating, best first. */
private suspend fun liveMatches(q: String): List<Meta> = kotlinx.coroutines.coroutineScope {
    val encoded = java.net.URLEncoder.encode(q, "UTF-8").replace("+", "%20")
    val lists = listOf("movie", "series").map { type ->
        async {
            runCatching {
                val json = Net.json.parseToJsonElement(Net.get("https://v3-cinemeta.strem.io/catalog/$type/top/search=$encoded.json")).jsonObject
                (json["metas"] as? JsonArray).orEmpty().mapNotNull { runCatching { Net.json.decodeFromJsonElement(Meta.serializer(), it) }.getOrNull() }
            }.getOrDefault(emptyList())
        }
    }.awaitAll()
    (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }
        .distinctBy { it.type + it.id }.let { rankSearchResults(it, q) }.take(12)
}

/** A small poster for the live results: its own poster, or its name when there's none. */
@Composable
private fun LiveCard(meta: Meta, width: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Column(Modifier.width(width).clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
            val poster = HarborDisplay.chosenPoster(meta) ?: meta.poster ?: meta.id.takeIf { it.startsWith("tt") }?.let { "https://images.metahub.space/poster/small/$it/img" }
            var failed by remember(poster) { mutableStateOf(poster == null) }
            if (failed) NameText(meta.name, color = HarborColors.InkMuted, fontSize = 12.sp, modifier = Modifier.padding(8.dp), maxLines = 4)
            else coil.compose.AsyncImage(poster, meta.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize(), onError = { failed = true })
        }
        TitleAndLine(
            gap = 2.dp,
            title = { NameText(meta.name, color = HarborColors.InkMuted, fontSize = 12.5.sp, minLines = it, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
            line = { Text(meta.releaseInfo.orEmpty(), color = HarborColors.InkSubtle, fontSize = 11.sp, maxLines = 1) },
        )
    }
}
