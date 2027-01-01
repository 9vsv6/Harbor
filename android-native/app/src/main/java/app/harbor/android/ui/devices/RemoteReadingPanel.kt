package app.harbor.android.ui.devices

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.devices.RemoteMusic
import app.harbor.android.data.devices.RemoteReading
import app.harbor.android.data.devices.RemoteSession
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.PillChoice
import coil.compose.AsyncImage
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put

@Composable
private fun Round(icon: ImageVector, label: String, size: Int = 52, enabled: Boolean = true, on: Boolean = false, onClick: () -> Unit) = Box(
    Modifier.size(size.dp).then(
        if (on) Modifier.clip(CircleShape).background(HarborColors.Accent)
        else Modifier.glass(CircleShape, if (HarborGlass.on) HarborColors.Raised else HarborColors.RaisedSolid.copy(alpha = if (enabled) 1f else 0.4f)),
    ).clickable(enabled = enabled, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Icon(icon, label, tint = if (on) HarborColors.Canvas else HarborColors.Ink.copy(alpha = if (enabled) 1f else 0.35f), modifier = Modifier.size((size * 0.46f).dp)) }

/** The remote while a manga is open on the computer (PC views/mobile/manga-remote): pages, chapters, zoom and the reader's options. */
@Composable
internal fun RemoteReadingPanel(reading: RemoteReading, modifier: Modifier = Modifier) {
    var sheet by remember { mutableStateOf<String?>(null) }
    // Pages turn here at once; the computer's answer follows.
    var page by remember(reading.scope) { mutableStateOf<Int?>(null) }
    LaunchedEffect(reading.page) { page = null }
    val shown = (page ?: reading.page).coerceIn(0, (reading.pages - 1).coerceAtLeast(0))
    // A command for a chapter that has just closed is refused there, so it names the one it means.
    fun scoped(action: String, build: JsonObjectBuilder.() -> Unit = {}) = RemoteSession.send(action) { build(); reading.scope?.let { put("scope", it) } }
    fun turn(forward: Boolean) = scoped("mangaTurnPage") { put("dir", if (forward) "next" else "prev") }
    BackHandler(sheet != null) { sheet = null }
    Column(modifier.fillMaxSize().widthIn(max = 560.dp).padding(horizontal = 20.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        when (sheet) {
            null -> {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AsyncImage(reading.cover, null, Modifier.width(48.dp).heightIn(min = 68.dp, max = 68.dp).glass(RoundedCornerShape(8.dp), HarborColors.Raised), contentScale = ContentScale.Crop)
                    Column(Modifier.weight(1f)) {
                        NameText(reading.title, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        NameText(reading.chapterLabel, color = HarborColors.InkMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Round(Icons.Rounded.Close, "Close reader", 44) { scoped("mangaCloseReader") }
                }
                // The page sides stay where the book has them, whatever the menu's language.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(Modifier.fillMaxWidth().weight(1f).heightIn(min = 160.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (right in listOf(false, true)) Box(
                            Modifier.weight(1f).fillMaxSize().glass(RoundedCornerShape(24.dp), if (HarborGlass.on) HarborColors.Raised else HarborColors.RaisedSolid.copy(alpha = 0.6f)).clickable { turn(right != reading.rtl) },
                            contentAlignment = Alignment.Center,
                        ) { Icon(if (right) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft, if (right != reading.rtl) "Next page" else "Previous page", tint = HarborColors.Ink, modifier = Modifier.size(56.dp)) }
                    }
                }
                if (reading.pages > 1) CompositionLocalProvider(LocalLayoutDirection provides if (reading.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Slider(
                            shown.toFloat(), { page = Math.round(it) }, valueRange = 0f..(reading.pages - 1).toFloat(),
                            onValueChangeFinished = { page?.let { to -> scoped("mangaSetPage") { put("page", to) } } },
                            colors = SliderDefaults.colors(thumbColor = HarborColors.Accent, activeTrackColor = HarborColors.Accent, inactiveTrackColor = HarborColors.Raised),
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            NameText("${shown + 1} / ${reading.pages}", color = HarborColors.InkMuted, fontSize = 14.sp)
                        }
                    }
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Round(Icons.Rounded.SkipPrevious, "Previous chapter", enabled = reading.previousChapter != null) { reading.previousChapter?.let { scoped("mangaJumpChapter") { put("index", it) } } }
                        Round(Icons.Rounded.Remove, "Zoom out", enabled = reading.canZoom) { RemoteSession.send("mangaZoomOut") }
                        if (reading.scrolling != null) Round(if (reading.scrolling) Icons.Rounded.Pause else Icons.Rounded.SwapVert, "Auto scroll", on = reading.scrolling) { RemoteSession.send("mangaSetAutoScroll") { put("running", !reading.scrolling) } }
                        Round(Icons.Rounded.Add, "Zoom in", enabled = reading.canZoom) { RemoteSession.send("mangaZoomIn") }
                        Round(Icons.Rounded.SkipNext, "Next chapter", enabled = reading.nextChapter != null) { reading.nextChapter?.let { scoped("mangaJumpChapter") { put("index", it) } } }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    if (reading.chapters.isNotEmpty()) Pill("Chapters") { sheet = "chapters" }
                    Round(Icons.Outlined.BookmarkAdd, "Bookmark this page", 44) { scoped("mangaBookmark") }
                    if (reading.bookmarks.isNotEmpty()) Round(Icons.Outlined.Bookmarks, "Bookmarks", 44) { sheet = "bookmarks" }
                    Round(Icons.Outlined.Settings, "Reader options", 44) { sheet = "options" }
                }
            }
            "chapters" -> Sheet("Chapters", { sheet = null }) {
                val list = rememberLazyListState((reading.chapters.indexOfFirst { it.index == reading.chapterIndex } - 3).coerceAtLeast(0))
                LazyColumn(Modifier.fillMaxWidth(), list) {
                    items(reading.chapters, { it.index }) { chapter ->
                        Line(chapter.label, chapter.index == reading.chapterIndex) { scoped("mangaJumpChapter") { put("index", chapter.index) }; sheet = null }
                    }
                }
            }
            "bookmarks" -> Sheet("Bookmarks", { sheet = null }) {
                LazyColumn(Modifier.fillMaxWidth()) {
                    items(reading.bookmarks, { it.id }) { mark ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { Line("${mark.chapter} · ${mark.page}", false) { scoped("mangaJumpBookmark") { put("id", mark.id) }; sheet = null } }
                            Round(Icons.Rounded.Close, "Remove", 40) { scoped("mangaBookmarkRemove") { put("id", mark.id) } }
                        }
                    }
                }
            }
            else -> Sheet("Reader options", { sheet = null }) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Label("Reading mode")
                    PillChoice(listOf("long" to "Long strip", "long-h" to "Horizontal strip", "paged" to "Single page", "double" to "Double page", "book" to "Book"), reading.mode) { RemoteSession.send("mangaSetMode") { put("mode", it) } }
                    Label("Reading direction")
                    PillChoice(listOf("ltr" to "Left to right", "rtl" to "Right to left"), if (reading.rtl) "rtl" else "ltr") { RemoteSession.send("mangaSetRtl") { put("rtl", it == "rtl") } }
                    Label("Fit")
                    PillChoice(listOf("width" to "Width", "height" to "Height", "original" to "Original"), reading.fit) { RemoteSession.send("mangaSetFit") { put("fit", it) } }
                    Label("Background")
                    PillChoice(listOf("dark" to "Dark", "gray" to "Gray", "light" to "Light"), reading.background) { RemoteSession.send("mangaSetBg") { put("bg", it) } }
                }
            }
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, color = HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium)

@Composable
private fun Line(label: String, on: Boolean, onClick: () -> Unit) = NameText(
    label, color = if (on) HarborColors.Accent else HarborColors.Ink, fontSize = 15.5.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis,
    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 14.dp),
)

@Composable
private fun Sheet(title: String, onClose: () -> Unit, content: @Composable () -> Unit) = Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Round(Icons.Rounded.Close, "Close", 44, onClick = onClose)
    }
    content()
}

/** The computer's music, under its remote (PC manga-remote/music-mini-player.tsx). */
@Composable
internal fun RemoteMusicBar(music: RemoteMusic, modifier: Modifier = Modifier) = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Row(
        modifier.fillMaxWidth().widthIn(max = 560.dp).glass(RoundedCornerShape(18.dp), if (HarborGlass.on) HarborColors.Raised else HarborColors.RaisedSolid.copy(alpha = 0.7f)).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AsyncImage(music.artwork, null, Modifier.size(44.dp).glass(RoundedCornerShape(10.dp), HarborColors.Elevated), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f)) {
            NameText(music.title, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (music.artist.isNotEmpty()) NameText(music.artist, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Round(Icons.Rounded.SkipPrevious, "Previous", 44) { RemoteSession.send("musicPrevious") }
        Round(if (music.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (music.playing) "Pause" else "Play", 44) { RemoteSession.send("musicToggle") }
        Round(Icons.Rounded.SkipNext, "Next", 44) { RemoteSession.send("musicNext") }
    }
}
