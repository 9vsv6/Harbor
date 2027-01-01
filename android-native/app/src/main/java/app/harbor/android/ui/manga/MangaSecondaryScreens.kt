// Mirrors PC src/views/manga/manga-library.tsx, manga-collections.tsx,
// manga-universes.tsx, manga-downloads.tsx, and manga-individual-pages.tsx.
package app.harbor.android.ui.manga

import app.harbor.android.ui.theme.harborPage
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Star
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.manga.DownloadedChapter
import app.harbor.android.data.manga.MANGA_COLLECTIONS
import app.harbor.android.data.manga.MANGA_UNIVERSES
import app.harbor.android.data.manga.MangaState
import app.harbor.android.data.manga.MangaSummary
import app.harbor.android.data.manga.MangaTitleStatus
import app.harbor.android.data.manga.badgeAssetForCollection
import app.harbor.android.data.manga.collectionCover
import app.harbor.android.data.manga.makePortableMangaId
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.LocalBarInset
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.io.File

@Composable
private fun SubScreenHeader(title: String, onBack: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(HarborColors.Surface)
                .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.Ink, modifier = Modifier.size(18.dp))
        }
        Text(title, color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun MangaLibraryScreen(
    onBack: () -> Unit,
    onOpenManga: (String) -> Unit,
) {
    val favorites by MangaState.favorites.collectAsState()
    val lists by MangaState.lists.collectAsState()
    val bookmarks by MangaState.bookmarks.collectAsState()
    val progress by MangaState.progress.collectAsState()
    val savedPages by MangaState.savedPages.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.harbor.android.data.manga.suwayomi.SuwayomiServers.readHistory() } }
    val completed = remember(progress) { progress.filter { it.titleStatus == MangaTitleStatus.COMPLETED } }
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    val barInset = LocalBarInset.current

    Column(Modifier.fillMaxSize().harborPage()) {
        SubScreenHeader("Manga Library", onBack)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterPill("Favorites (${favorites.size})", tab == 0) { tab = 0 }
            FilterPill("Completed manga (${completed.size})", tab == 5) { tab = 5 }
            FilterPill("Lists (${lists.size})", tab == 1) { tab = 1 }
            FilterPill("Bookmarks (${bookmarks.size})", tab == 2) { tab = 2 }
            FilterPill("History (${progress.size})", tab == 3) { tab = 3 }
            FilterPill("Saved Pages (${savedPages.size})", tab == 4) { tab = 4 }
        }

        when (tab) {
            0 -> {
                if (favorites.isEmpty()) {
                    EmptyLibraryState("No favorite manga yet.")
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(118.dp),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = barInset + 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(favorites, key = { it.id }) { f ->
                            MangaPosterCard(
                                MangaSummary(f.id, f.title, f.altTitle, f.cover, sourceId = f.sourceId),
                                onOpen = onOpenManga,
                            )
                        }
                    }
                }
            }
            1 -> {
                if (lists.isEmpty()) {
                    EmptyLibraryState("No custom manga lists yet. Add titles to lists from any manga detail page.")
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = barInset + 24.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(lists, key = { it.id }) { list ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(HarborColors.Surface)
                                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${list.name} (${list.items.size})", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    Icon(
                                        Icons.Rounded.Delete,
                                        "Delete list",
                                        tint = HarborColors.InkSubtle,
                                        modifier = Modifier.size(18.dp).clickable { MangaState.deleteList(list.id) },
                                    )
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(list.items, key = { it.id }) {
                                        MangaPosterCard(
                                            MangaSummary(it.id, it.title, cover = it.cover),
                                            onOpen = onOpenManga,
                                            modifier = Modifier.width(104.dp),
                                            inRow = true,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                if (bookmarks.isEmpty()) {
                    EmptyLibraryState("No bookmarks yet. Bookmark any page inside the reader.")
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = barInset + 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(bookmarks, key = { it.id }) { bm ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(HarborColors.Surface)
                                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
                                    .clickable { onOpenManga(bm.mangaId) }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(Icons.Rounded.Bookmark, null, tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
                                Column(Modifier.weight(1f)) {
                                    NameText(bm.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text("${bm.title} · ${app.harbor.android.data.manga.mangaPageLabel(bm.page, bm.totalPages)}", color = HarborColors.InkMuted, fontSize = 12.sp)
                                }
                                Icon(
                                    Icons.Rounded.Delete,
                                    "Remove",
                                    tint = HarborColors.InkSubtle,
                                    modifier = Modifier.size(18.dp).clickable { MangaState.removeBookmark(bm.id) },
                                )
                            }
                        }
                    }
                }
            }
            3 -> {
                if (progress.isEmpty()) {
                    EmptyLibraryState("No reading history yet.")
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = barInset + 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(progress, key = { it.id }) { entry ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(HarborColors.Surface)
                                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
                                    .clickable { onOpenManga(entry.id) }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                MangaCoverImage(entry.cover, entry.title, Modifier.width(46.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)))
                                Column(Modifier.weight(1f)) {
                                    NameText(entry.title, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val subtitle = when {
                                        entry.titleStatus == MangaTitleStatus.COMPLETED ->
                                            if (entry.chapterLabel.isNotBlank()) "${entry.chapterLabel} · Completed" else "Completed"
                                        entry.titleStatus == MangaTitleStatus.CAUGHT_UP ->
                                            if (entry.chapterLabel.isNotBlank()) "${entry.chapterLabel} · Caught up" else "Caught up"
                                        entry.upNext ->
                                            "${entry.chapterLabel} · Up Next"
                                        entry.completed ->
                                            if (entry.chapterLabel.isNotBlank()) "${entry.chapterLabel} · Chapter read" else "Chapter read"
                                        entry.chapterLabel.isNotBlank() ->
                                            "${entry.chapterLabel} · ${app.harbor.android.data.manga.mangaPageLabel(entry.page, entry.totalPages)}"
                                        else -> "Reading"
                                    }
                                    val accentSubtitle = entry.titleStatus == MangaTitleStatus.COMPLETED ||
                                        entry.titleStatus == MangaTitleStatus.CAUGHT_UP ||
                                        entry.upNext ||
                                        entry.completed
                                    Text(
                                        subtitle,
                                        color = if (accentSubtitle) HarborColors.Accent else HarborColors.InkMuted,
                                        fontSize = 12.sp,
                                        fontWeight = if (accentSubtitle) FontWeight.Medium else FontWeight.Normal,
                                    )
                                }
                                Icon(
                                    Icons.Rounded.Delete,
                                    "Remove",
                                    tint = HarborColors.InkSubtle,
                                    modifier = Modifier.size(18.dp).clickable { MangaState.removeProgress(entry.id) },
                                )
                            }
                        }
                    }
                }
            }
            5 -> {
                if (completed.isEmpty()) {
                    EmptyLibraryState("No completed manga yet.")
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(118.dp),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = barInset + 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(completed, key = { it.id }) { m ->
                            MangaPosterCard(
                                MangaSummary(m.id, m.title, cover = m.cover, sourceId = m.sourceId),
                                onOpen = onOpenManga,
                            )
                        }
                    }
                }
            }
            else -> {
                if (savedPages.isEmpty()) {
                    EmptyLibraryState("No saved pages yet. Enable page download in Reader Settings to save favorite panels.")
                } else {
                    val scope = androidx.compose.runtime.rememberCoroutineScope()
                    val context = androidx.compose.ui.platform.LocalContext.current
                    val appSettings = app.harbor.android.ui.HarborDisplay.settings
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            UpscaleQualityPickerButton("Upscale all") { q ->
                                savedPages.forEach { pg ->
                                    app.harbor.android.data.manga.upscale.MangaUpscaleQueue.enqueueSavedPage(
                                        pg, q, appSettings.mangaUpscaleAutoDownload, appSettings.mangaKeepUpscaledOnly,
                                    )
                                }
                            }
                            FilterPill("Clean duplicates", active = false) {
                                scope.launch {
                                    val n = app.harbor.android.data.manga.upscale.MangaUpscaleQueue.cleanUpDuplicateOriginals()
                                    app.harbor.android.i18n.I18n.toast(
                                        context,
                                        if (n > 0) "Removed $n duplicate original page(s)" else "No duplicate originals found",
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(140.dp),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = barInset + 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(savedPages, key = { it.id }) { pg ->
                                val f = File(pg.filePath)
                                val qualityTag = when {
                                    f.nameWithoutExtension.endsWith("_Best") -> "MangaJaNai"
                                    f.nameWithoutExtension.endsWith("_Fast") -> "Fast 2x"
                                    else -> "Original"
                                }
                                Column(
                                    Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(HarborColors.Surface)
                                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)),
                                ) {
                                    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
                                        AsyncImage(
                                            model = f,
                                            contentDescription = pg.mangaTitle,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        Box(
                                            Modifier
                                                .align(Alignment.TopStart)
                                                .padding(6.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color(0xBF0B0B0D))
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        ) {
                                            Text(qualityTag, color = if (qualityTag == "Original") HarborColors.InkMuted else HarborColors.Accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                        Box(
                                            Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xB3000000))
                                                .clickable { MangaState.deleteSavedPage(pg.id) },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(Icons.Rounded.Delete, "Delete", tint = Color.White, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    Column(Modifier.padding(8.dp)) {
                                        NameText(pg.mangaTitle, color = HarborColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${pg.chapterLabel} · p${pg.pageNumber}", color = HarborColors.InkSubtle, fontSize = 11.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryState(message: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(message, color = HarborColors.InkSubtle, fontSize = 14.sp)
    }
}

@Composable
fun MangaCollectionsScreen(
    onBack: () -> Unit,
    onOpenManga: (String) -> Unit,
) {
    val barInset = LocalBarInset.current
    Column(Modifier.fillMaxSize().harborPage()) {
        SubScreenHeader("Manga Collections", onBack)
        val coverWidth = if (app.harbor.android.ui.tabletLayout()) 138.dp else 112.dp
        LazyColumn(
            contentPadding = PaddingValues(top = 8.dp, bottom = barInset + 24.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            items(MANGA_COLLECTIONS, key = { it.id }) { col ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AsyncImage(badgeAssetForCollection(col.id), null, Modifier.size(40.dp), contentScale = ContentScale.Fit)
                        Column(Modifier.weight(1f)) {
                            Text(col.name, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
                            Text(col.subtitle, color = HarborColors.InkSubtle, fontSize = 13.sp)
                        }
                        Text("${col.titles.size}", color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(CircleShape).background(HarborColors.Surface).padding(horizontal = 10.dp, vertical = 5.dp))
                    }
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(col.titles, key = { it }) { title ->
                            Column(
                                Modifier.width(coverWidth).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).clickable { onOpenManga(makePortableMangaId(title)) },
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                MangaCoverImage(collectionCover(title), null, Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)))
                                NameText(title, color = HarborColors.Ink, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MangaUniversesScreen(
    onBack: () -> Unit,
    onOpenManga: (String) -> Unit,
) {
    val barInset = LocalBarInset.current
    Column(Modifier.fillMaxSize().harborPage()) {
        SubScreenHeader("Manga Universes", onBack)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(164.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = barInset + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(MANGA_UNIVERSES, key = { it.id }) { u ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(112.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(HarborColors.Surface)
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp))
                        .clickable { onOpenManga(makePortableMangaId(u.query)) },
                ) {
                    AsyncImage(
                        model = u.backdrop,
                        contentDescription = u.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Brush.verticalGradient(listOf(Color(0x33000000), Color(0xD90B0B0D)))),
                    )
                    NameText(
                        u.name,
                        color = HarborColors.Ink,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun MangaDownloadsScreen(
    onBack: () -> Unit,
    onOpenDownloaded: (DownloadedChapter) -> Unit,
) {
    val downloads by MangaState.downloads.collectAsState()
    val active by MangaState.activeDownloads.collectAsState()
    val queueState by app.harbor.android.data.manga.upscale.MangaUpscaleQueue.state.collectAsState()
    val totalMb = remember(downloads) { downloads.sumOf { it.sizeBytes } / (1024.0 * 1024.0) }
    val appSettings = app.harbor.android.ui.HarborDisplay.settings
    val barInset = LocalBarInset.current

    Column(Modifier.fillMaxSize().harborPage()) {
        SubScreenHeader("Manga Downloads", onBack)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "${downloads.size} ${if (downloads.size == 1) "chapter" else "chapters"} · ${String.format("%.1f", totalMb)} MB",
                color = HarborColors.InkSubtle,
                fontSize = 13.sp,
            )
            if (downloads.isNotEmpty()) {
                UpscaleQualityPickerButton("Upscale all") { q ->
                    downloads.forEach { dl ->
                        app.harbor.android.data.manga.upscale.MangaUpscaleQueue.enqueueChapter(
                            mangaId = dl.mangaId,
                            chapterId = dl.chapterId,
                            title = dl.mangaTitle,
                            chapter = dl.chapterNumber,
                            quality = q,
                            autoDownload = appSettings.mangaUpscaleAutoDownload,
                            offlineOnly = true,
                        )
                    }
                }
            }
        }
        if (downloads.isEmpty() && active.isEmpty() && queueState.jobs.isEmpty()) {
            EmptyLibraryState("No downloaded manga chapters yet. Tap the download icon on any chapter to read offline.")
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = barInset + 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (queueState.jobs.isNotEmpty()) {
                    item(key = "upscale_queue_panel") {
                        MangaUpscaleQueuePanel()
                    }
                }
                items(active.values.toList(), key = { "active_${it.chapterId}" }) { task ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(HarborColors.Elevated)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Rounded.Download, null, tint = HarborColors.Accent)
                        Column(Modifier.weight(1f)) {
                            NameText(task.mangaTitle, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("${task.chapterLabel} · ${task.done}/${task.total} pages", color = HarborColors.InkMuted, fontSize = 12.sp)
                        }
                    }
                }
                items(downloads, key = { it.chapterId }) { dl ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(HarborColors.Surface)
                            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
                            .clickable { onOpenDownloaded(dl) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MangaCoverImage(dl.mangaCover, dl.mangaTitle, Modifier.width(44.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)))
                        Column(Modifier.weight(1f)) {
                            NameText(dl.mangaTitle, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${dl.chapterLabel} · ${dl.totalPages} pages · ${String.format("%.1f", dl.sizeBytes / (1024.0 * 1024.0))} MB",
                                color = HarborColors.InkMuted,
                                fontSize = 12.sp,
                            )
                        }
                        Icon(
                            Icons.Rounded.Delete,
                            "Delete",
                            tint = HarborColors.InkSubtle,
                            modifier = Modifier.size(20.dp).clickable { MangaState.deleteDownloadedChapter(dl.chapterId) },
                        )
                    }
                }
            }
        }
    }
}
