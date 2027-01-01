@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FavoriteBorder
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AnimeCharacter
import app.harbor.android.data.CharacterFavorites
import app.harbor.android.data.MAIN_PROFILE
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text
import kotlinx.coroutines.launch

internal data class LibraryTitle(val meta: Meta, val date: Long = 0)

/** views/library/watchlist-tab.tsx + shared.tsx: filters, shared sort and dated groups. */
@Composable
internal fun LibraryCollectionTab(repository: Repository, entries: List<LibraryTitle>, mode: String, onOpen: (Meta) -> Unit) {
    val prefs = libraryPreferences(repository)
    var type by rememberSaveable(mode) { mutableStateOf("all") }
    var query by rememberSaveable(mode) { mutableStateOf("") }
    var sort by remember(prefs) { mutableStateOf(prefs.getString("sort", "recent") ?: "recent") }
    var flat by remember(prefs, mode) { mutableStateOf(prefs.getBoolean("$mode.flat", false)) }
    val visible = remember(entries, type, query, sort) {
        entries.filter { (type == "all" || if (type == "movie") it.meta.type == "movie" else it.meta.type != "movie") && it.meta.name.contains(query.trim(), true) }
            .let { rows -> when (sort) {
                "title" -> rows.sortedBy { it.meta.name.lowercase() }
                "year" -> rows.sortedByDescending { it.meta.year?.toIntOrNull() ?: 0 }
                else -> rows.sortedByDescending { it.date }
            } }
    }
    ReportLibraryFeatured(visible.map { it.meta })
    val groups = when {
        sort == "title" -> mapOf("A to Z" to visible)
        sort == "year" -> mapOf("By year" to visible)
        flat -> mapOf("Everything" to visible)
        else -> visible.groupBy { libraryDateBucket(it.date) }
    }
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    var refreshError by remember { mutableStateOf(false) }
    val gutter = libraryGutter()
    LazyVerticalGrid(columns = libraryColumns(), contentPadding = PaddingValues(start = gutter, end = gutter, top = 28.dp, bottom = 56.dp + LocalBarInset.current),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
        if (entries.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LibraryFilterBar(entries.map { it.meta }, type, { type = it }, query, { query = it })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LibrarySegments(listOf("recent" to "Recent", "title" to "A-Z", "year" to "Year"), sort) { sort = it; prefs.edit().putString("sort", it).apply() }
                    if (sort == "recent") LibrarySegments(listOf(false to "Grouped", true to "One list"), flat) { flat = it; prefs.edit().putBoolean("$mode.flat", it).apply() }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    // What's showing, after the Movies/Shows and search filters (it said 149 with Shows 94 picked).
                    Text("${visible.size} ${if (visible.size == 1) "item" else "items"}", color = HarborColors.InkMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    LibraryRefreshButton(refreshing) {
                        refreshing = true
                        scope.launch {
                            try { repository.refresh(); refreshError = false }
                            catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (_: Exception) { refreshError = true }
                            finally { refreshing = false }
                        }
                    }
                }
                if (refreshError) Text("Couldn't refresh your library. Try again.", color = HarborColors.InkMuted, fontSize = 13.sp)
            }
        }
        when {
            entries.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                LibraryEmpty(if (mode == "watchlist") "Your watchlist is empty" else "Your library is empty",
                    "Save a title to your library on its detail page to add it here. Connect Trakt in Settings to sync this list across devices.", Icons.Rounded.BookmarkBorder)
            }
            visible.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) { LibraryNoMatches() }
            else -> groups.forEach { (label, titles) ->
                item(span = { GridItemSpan(maxLineSpan) }) { LibrarySectionLabel(label, titles.size) }
                items(titles, key = { "$label:${it.meta.type}:${it.meta.id}" }) { row -> LibraryCollectionPoster(repository, row.meta, onOpen) }
            }
        }
    }
}

@Composable
private fun LibraryCollectionPoster(repository: Repository, meta: Meta, onOpen: (Meta) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Box {
        LibraryPosterTile(meta, repository) { onOpen(meta) }
        if (app.harbor.android.data.SavedTitles.has(app.harbor.android.ui.HarborDisplay.myListIds, meta)) {
            Icon(Icons.Rounded.Close, "Remove from library", tint = HarborColors.Ink,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(28.dp).clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.85f)).clickable { confirm = true }.padding(7.dp))
            app.harbor.android.ui.theme.DropdownMenu(confirm, { confirm = false }, containerColor = HarborColors.Elevated) {
                androidx.compose.material3.DropdownMenuItem(text = { Text("Confirm remove") }, onClick = { if (repository.isSaved(meta)) repository.toggleSaved(meta); confirm = false })
            }
        }
    }
}

@Composable
internal fun LibraryFilterBar(metas: List<Meta>, type: String, onType: (String) -> Unit, query: String, onQuery: (String) -> Unit) {
    val movies = metas.count { it.type == "movie" }
    // shared.tsx FilterBar wraps only when the pill tray and 220 px search cannot fit.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LibrarySegments(listOf("all" to "All ${metas.size}", "movie" to "Movies $movies", "series" to "Shows ${metas.size - movies}"), type, onType)
        LibrarySearch(query, onQuery, Modifier.widthIn(min = 220.dp, max = 448.dp).weight(1f))
    }
}

/** views/library/favorites-tab.tsx: favorites are sections, independent of library filters and watched state. */
@Composable
internal fun LibraryFavoritesTab(repository: Repository, onOpen: (Meta) -> Unit) {
    val context = LocalContext.current
    val shelves by repository.shelves.collectAsState()
    val activeProfile by repository.activeProfile.collectAsState()
    val profileId = activeProfile?.id ?: MAIN_PROFILE
    val characterMap by remember(context, profileId) { CharacterFavorites.observe(context, profileId) }.collectAsState()
    val characters = remember(characterMap) {
        characterMap.values
            .sortedByDescending { it.addedAt }
            .map { AnimeCharacter(id = it.id.toIntOrNull() ?: it.id.hashCode(), name = it.name, native = null, image = it.image, role = null, favourites = null) }
    }
    val animeIds = setOf("kitsu", "mal", "anilist", "anidb", "simkl")
    val sections = listOf(
        "Favorite Anime" to shelves.favorites.filter { it.id.substringBefore(':') in animeIds },
        "Favorite Movies" to shelves.favorites.filter { it.id.substringBefore(':') !in animeIds && it.type == "movie" },
        "Favorite Shows" to shelves.favorites.filter { it.id.substringBefore(':') !in animeIds && it.type != "movie" },
    )
    ReportLibraryFeatured(emptyList())
    val gutter = libraryGutter()
    LazyVerticalGrid(columns = libraryColumns(), contentPadding = PaddingValues(start = gutter, end = gutter, top = 28.dp, bottom = 56.dp + LocalBarInset.current),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (characters.isEmpty() && shelves.favorites.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            LibraryEmpty("No favorites yet", "Tap the heart on any movie, show, or character to save it here. Manga lives in the manga Library.", Icons.Rounded.FavoriteBorder)
        }
        if (characters.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { LibrarySectionLabel("Favorite Characters", characters.size) }
            items(characters, key = { "character:${it.id}" }) { character ->
                AnimeCharacterCard(character, repository)
            }
        }
        sections.filter { it.second.isNotEmpty() }.forEach { (title, metas) ->
            item(span = { GridItemSpan(maxLineSpan) }) { LibrarySectionLabel(title, metas.size) }
            items(metas, key = { "$title:${it.id}" }) { meta -> LibraryPosterTile(meta, repository) { onOpen(meta) } }
        }
    }
}
