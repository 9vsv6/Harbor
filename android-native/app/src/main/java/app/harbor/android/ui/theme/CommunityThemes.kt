package app.harbor.android.ui.theme

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.theme.CssColor
import app.harbor.android.data.theme.HarborTheme
import app.harbor.android.data.theme.StoreTheme
import app.harbor.android.data.theme.ThemeComment
import app.harbor.android.data.theme.ThemeLibrary
import app.harbor.android.data.theme.ThemeStore
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.i18n.appFont
import app.harbor.android.ui.FillDialogWindow
import app.harbor.android.ui.HButton
import app.harbor.android.ui.HGhostButton
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.rememberTvTyping
import app.harbor.android.ui.tvFieldRing
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

private const val DESKTOP_CODE_NOTE =
    "Made for Harbor on a computer. Its colours, font, background and logo work here; its page layout and animations don't."

private val CardShape = RoundedCornerShape(10.dp)
private val SwatchShape = RoundedCornerShape(8.dp)

// Kept in memory across settings visits so returning to the store doesn't re-fetch unless retried.
private var cachedStoreThemes: List<StoreTheme>? = null

private enum class StoreTab { Discover, Themes }

private enum class StoreSort(val id: String, val label: String) {
    Top("top", "Top rated"),
    Downloads("downloads", "Most downloaded"),
    New("new", "Newest"),
}

private enum class ThemeMood(val title: String, val blurb: String, val icon: ImageVector) {
    Dark("Dark & moody", "Deep, cinematic, easy on the eyes", Icons.Rounded.DarkMode),
    Vibrant("Bold & vibrant", "Saturated, loud, unmissable", Icons.Rounded.Bolt),
    Warm("Warm & cozy", "Ambers, reds, sunset tones", Icons.Rounded.Whatshot),
    Cool("Cool & calm", "Blues, teals, quiet focus", Icons.Rounded.AcUnit),
    Muted("Muted & minimal", "Restrained, understated palettes", Icons.Rounded.Remove),
    Light("Bright & airy", "Clean, luminous, high-key", Icons.Rounded.WbSunny),
}

private enum class ThemeBehavior(val id: String, val label: String) {
    Sidebar("sidebar", "Sidebar"),
    TopDock("topdock", "Top dock"),
    Rail("rail", "Side rail"),
    Stremio("stremio", "Stremio rail"),
    MinUi("minui", "Floating dock"),
    Cinematic("cinematic", "Cinematic"),
    Custom("custom", "Custom"),
}

private val LayoutAliases = mapOf(
    "dracula" to ThemeBehavior.Sidebar,
    "nord" to ThemeBehavior.Sidebar,
    "forest" to ThemeBehavior.Sidebar,
    "royal" to ThemeBehavior.TopDock,
)

private data class Hsl(val h: Double, val s: Double, val l: Double)

private data class MoodRailData(val mood: ThemeMood, val items: List<StoreTheme>)

private data class AuthorStat(
    val author: String,
    val handle: String?,
    val count: Int,
    val downloads: Int,
    val avatar: String?,
)

private data class StoreData(
    val all: List<StoreTheme>,
    val hero: StoreTheme?,
    val topRated: List<StoreTheme>,
    val popular: List<StoreTheme>,
    val fresh: List<StoreTheme>,
    val moodRails: List<MoodRailData>,
    val authors: List<AuthorStat>,
)

/**
 * Community theme store (PC community-store.tsx): Discover hero, mood chips, rails and top authors,
 * plus searchable/sortable Browse grid and in-place theme detail. Designed to live inside a
 * vertically scrolling settings page (no vertical scroll containers inside).
 */
@Composable
fun CommunityThemes(activeId: String, onUse: (HarborTheme) -> Unit) {
    val context = LocalContext.current
    remember(context) { ThemeStore.init(context) }

    val scope = rememberCoroutineScope()
    var themes by remember { mutableStateOf(cachedStoreThemes) }
    var loading by remember { mutableStateOf(cachedStoreThemes == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }

    var tab by remember { mutableStateOf(StoreTab.Discover) }
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(StoreSort.Top) }
    var mood by remember { mutableStateOf<ThemeMood?>(null) }
    var behavior by remember { mutableStateOf<ThemeBehavior?>(null) }
    var selected by remember { mutableStateOf<StoreTheme?>(null) }

    val downloading = remember { mutableStateMapOf<String, Boolean>() }
    val downloadErrors = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(reloadTick) {
        if (themes == null) loading = true
        error = null
        try {
            val loaded = ThemeStore.browse(sort = "top", query = "")
            cachedStoreThemes = loaded
            themes = loaded
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "Could not reach the theme library."
        } finally {
            loading = false
        }
    }

    val savedThemes = ThemeLibrary.themes
    val savedByStoreId = remember(savedThemes) {
        savedThemes.mapNotNull { t -> t.storeId?.let { it to t } }.toMap()
    }
    val updatableIds = remember(savedThemes, themes) {
        ThemeStore.updatesFor(savedThemes, themes.orEmpty()).mapTo(HashSet()) { it.id }
    }
    val storeData = remember(themes) { themes?.let(::buildStoreData) }

    fun acquire(theme: StoreTheme) {
        if (downloading[theme.id] == true) return
        downloading[theme.id] = true
        downloadErrors.remove(theme.id)
        scope.launch {
            try {
                ThemeStore.download(theme, context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                downloadErrors[theme.id] = (e as? app.harbor.android.data.theme.ThemeFileException)?.message ?: "Download failed."
            } finally {
                downloading.remove(theme.id)
            }
        }
    }

    BackHandler(enabled = selected != null) { selected = null }

    val openTheme = selected
    if (openTheme != null) {
        ThemeDetailView(
            initial = openTheme,
            activeId = activeId,
            saved = savedByStoreId[openTheme.id],
            hasUpdate = openTheme.id in updatableIds,
            isDownloading = downloading[openTheme.id] == true,
            downloadError = downloadErrors[openTheme.id],
            onBack = { selected = null },
            onDownload = { acquire(it) },
            onUse = onUse,
        )
        return
    }

    val ready = storeData != null && !loading && error == null
    val interactive = ready && storeData!!.all.isNotEmpty()

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        StoreTopBar(
            tab = tab,
            query = query,
            interactive = interactive,
            onTab = { next ->
                tab = next
                if (next == StoreTab.Discover) {
                    query = ""
                    mood = null
                    behavior = null
                }
            },
            onQuery = { next ->
                query = next
                if (next.isNotEmpty() && tab == StoreTab.Discover) tab = StoreTab.Themes
            },
        )

        when {
            loading -> StoreSkeleton()
            error != null -> StoreErrorState(
                message = error!!,
                onRetry = {
                    cachedStoreThemes = null
                    themes = null
                    reloadTick++
                },
            )
            storeData == null || storeData.all.isEmpty() -> StoreEmptyState()
            tab == StoreTab.Discover -> StoreDiscoverView(
                data = storeData,
                activeId = activeId,
                savedByStoreId = savedByStoreId,
                updatableIds = updatableIds,
                downloading = downloading,
                downloadErrors = downloadErrors,
                onOpen = { selected = it },
                onDownload = ::acquire,
                onUse = onUse,
                onPickMood = { picked ->
                    mood = picked
                    query = ""
                    tab = StoreTab.Themes
                },
                onAuthor = { author ->
                    mood = null
                    behavior = null
                    query = author
                    tab = StoreTab.Themes
                },
                onBrowseAll = {
                    mood = null
                    tab = StoreTab.Themes
                },
            )
            else -> StoreBrowseView(
                themes = storeData.all,
                query = query,
                sort = sort,
                mood = mood,
                behavior = behavior,
                activeId = activeId,
                savedByStoreId = savedByStoreId,
                updatableIds = updatableIds,
                downloading = downloading,
                downloadErrors = downloadErrors,
                onSort = { sort = it },
                onClearMood = { mood = null },
                onBehavior = { behavior = it },
                onClearAllFilters = {
                    query = ""
                    mood = null
                    behavior = null
                },
                onOpen = { selected = it },
                onDownload = ::acquire,
                onUse = onUse,
            )
        }
    }
}

@Composable
private fun StoreTopBar(
    tab: StoreTab,
    query: String,
    interactive: Boolean,
    onTab: (StoreTab) -> Unit,
    onQuery: (String) -> Unit,
) {
    val tabs: @Composable () -> Unit = {
        Row(
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(HarborColors.Elevated)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StoreTabButton(
                label = "Discover",
                icon = Icons.Rounded.Explore,
                selected = tab == StoreTab.Discover,
                onClick = { onTab(StoreTab.Discover) },
            )
            StoreTabButton(
                label = "Themes",
                icon = Icons.Rounded.Palette,
                selected = tab == StoreTab.Themes,
                onClick = { onTab(StoreTab.Themes) },
            )
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 560.dp) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                tabs()
                Spacer(Modifier.weight(1f))
                StoreSearchField(
                    query = query,
                    enabled = interactive,
                    onQuery = onQuery,
                    modifier = Modifier.widthIn(min = 220.dp, max = 340.dp),
                )
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                tabs()
                StoreSearchField(
                    query = query,
                    enabled = interactive,
                    onQuery = onQuery,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun StoreTabButton(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val contentColor = if (selected) HarborColors.Canvas else HarborColors.InkMuted
    Row(
        Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) HarborColors.Ink else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(icon, null, tint = contentColor, modifier = Modifier.size(17.dp))
        Text(label, color = contentColor, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun StoreSearchField(
    query: String,
    enabled: Boolean,
    onQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val typing = rememberTvTyping()
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.45f)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(HarborColors.Elevated)
            .tvFieldRing(RoundedCornerShape(10.dp))
            .padding(start = 14.dp, end = if (query.isEmpty()) 14.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text("Search themes", color = HarborColors.InkSubtle, fontSize = 15.5.sp, maxLines = 1)
            }
            BasicTextField(
                value = query,
                onValueChange = { if (enabled) onQuery(it) },
                enabled = enabled,
                singleLine = true,
                readOnly = !typing.active,
                textStyle = TextStyle(
                    fontFamily = appFont(),
                    color = HarborColors.Ink,
                    fontSize = 15.5.sp,
                    textAlign = TextAlign.Start,
                    textDirection = TextDirection.Content,
                ),
                cursorBrush = SolidColor(HarborColors.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { typing.done() }),
                modifier = Modifier.fillMaxWidth().then(typing.modifier),
            )
        }
        if (query.isNotEmpty()) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onQuery("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, "Clear", tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
            }
        }
    }
}

// ---------------- Discover ----------------

@Composable
private fun StoreDiscoverView(
    data: StoreData,
    activeId: String,
    savedByStoreId: Map<String, HarborTheme>,
    updatableIds: Set<String>,
    downloading: Map<String, Boolean>,
    downloadErrors: Map<String, String>,
    onOpen: (StoreTheme) -> Unit,
    onDownload: (StoreTheme) -> Unit,
    onUse: (HarborTheme) -> Unit,
    onPickMood: (ThemeMood) -> Unit,
    onAuthor: (String) -> Unit,
    onBrowseAll: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(28.dp)) {
        data.hero?.let { hero ->
            FeaturedHero(
                theme = hero,
                tag = heroTag(data),
                activeId = activeId,
                saved = savedByStoreId[hero.id],
                hasUpdate = hero.id in updatableIds,
                isDownloading = downloading[hero.id] == true,
                downloadError = downloadErrors[hero.id],
                onOpen = { onOpen(hero) },
                onDownload = { onDownload(hero) },
                onUse = onUse,
            )
        }

        if (data.moodRails.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(data.moodRails, key = { it.mood.name }) { rail ->
                    MoodChip(
                        label = rail.mood.title,
                        lead = rail.items.firstOrNull(),
                        onClick = { onPickMood(rail.mood) },
                    )
                }
            }
        }

        ThemeRail(
            icon = Icons.Rounded.AutoAwesome,
            title = "You might like",
            subtitle = "Highly rated by the community",
            themes = data.topRated.take(20),
            activeId = activeId,
            savedByStoreId = savedByStoreId,
            updatableIds = updatableIds,
            downloading = downloading,
            downloadErrors = downloadErrors,
            onOpen = onOpen,
            onDownload = onDownload,
            onUse = onUse,
            onViewAll = onBrowseAll,
        )

        ThemeRail(
            icon = Icons.Rounded.Schedule,
            title = "New this week",
            subtitle = "Fresh from the community",
            themes = data.fresh.take(20),
            activeId = activeId,
            savedByStoreId = savedByStoreId,
            updatableIds = updatableIds,
            downloading = downloading,
            downloadErrors = downloadErrors,
            onOpen = onOpen,
            onDownload = onDownload,
            onUse = onUse,
            onViewAll = onBrowseAll,
        )

        data.moodRails.forEach { rail ->
            ThemeRail(
                icon = rail.mood.icon,
                title = rail.mood.title,
                subtitle = rail.mood.blurb,
                themes = rail.items.take(16),
                activeId = activeId,
                savedByStoreId = savedByStoreId,
                updatableIds = updatableIds,
                downloading = downloading,
                downloadErrors = downloadErrors,
                onOpen = onOpen,
                onDownload = onDownload,
                onUse = onUse,
                onViewAll = onBrowseAll,
            )
        }

        if (data.authors.size >= 3) {
            TopAuthorsSection(authors = data.authors.take(8), onSelect = onAuthor)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeaturedHero(
    theme: StoreTheme,
    tag: String?,
    activeId: String,
    saved: HarborTheme?,
    hasUpdate: Boolean,
    isDownloading: Boolean,
    downloadError: String?,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onUse: (HarborTheme) -> Unit,
) {
    val coverUrl = theme.cover ?: theme.screenshots.firstOrNull()
    val authorName = theme.author.ifBlank { I18n.tr("Anonymous") }

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(HarborColors.Surface)
            .border(1.dp, HarborColors.EdgeSoft, CardShape),
    ) {
        val wide = maxWidth >= 680.dp
        val infoContent: @Composable (Modifier) -> Unit = { mod ->
            Column(
                mod.padding(if (wide) 28.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HeroChip("Featured theme", accent = true)
                    if (tag != null) HeroChip(tag, accent = false)
                }

                NameText(
                    theme.name,
                    color = HarborColors.Ink,
                    fontFamily = HarborFonts.display(HarborDisplay.fontPair),
                    fontSize = if (wide) 32.sp else 26.sp,
                    lineHeight = if (wide) 36.sp else 30.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (theme.ratingCount > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Rounded.Star, null, tint = HarborColors.Accent, modifier = Modifier.size(16.dp))
                            NameText(formatRating(theme.ratingAvg), color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                            NameText("(${theme.ratingCount})", color = HarborColors.InkSubtle, fontSize = 14.5.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(Icons.Rounded.Download, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(15.dp))
                        NameText(
                            I18n.tr("{count} downloads").replace("{count}", fmtCount(theme.downloads)),
                            color = HarborColors.InkSubtle,
                            fontSize = 14.5.sp,
                        )
                    }
                    NameText(byAuthorText(authorName), color = HarborColors.InkSubtle, fontSize = 14.5.sp)
                }

                if (theme.blurb.isNotBlank()) {
                    NameText(
                        theme.blurb,
                        color = HarborColors.InkMuted,
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                PaletteSeam(swatch = theme.swatch, labeled = true)

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ThemeActionButton(
                        saved = saved,
                        activeId = activeId,
                        hasUpdate = hasUpdate,
                        isDownloading = isDownloading,
                        getLabel = "Get theme",
                        onDownload = onDownload,
                        onUse = onUse,
                    )
                    HGhostButton(onClick = onOpen) {
                        Text("View details")
                    }
                }

                if (downloadError != null) {
                    NameText(downloadError, color = HarborColors.Danger, fontSize = 13.5.sp, lineHeight = 19.sp)
                }
            }
        }

        val artContent: @Composable (Modifier) -> Unit = { mod ->
            Box(
                mod
                    .clickable(role = Role.Button, onClick = onOpen)
                    .background(HarborColors.Elevated),
            ) {
                ThemeArt(cover = coverUrl, swatch = theme.swatch, modifier = Modifier.fillMaxSize())
            }
        }

        if (wide) {
            Row(Modifier.fillMaxWidth().heightIn(min = 320.dp), verticalAlignment = Alignment.CenterVertically) {
                infoContent(Modifier.weight(0.46f))
                artContent(Modifier.weight(0.54f).aspectRatio(16f / 10f))
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                artContent(Modifier.fillMaxWidth().aspectRatio(16f / 10f))
                infoContent(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun HeroChip(text: String, accent: Boolean) {
    val label = I18n.tr(text).uppercase(I18n.locale)
    Box(
        Modifier
            .clip(CircleShape)
            .background(if (accent) HarborColors.Accent.copy(alpha = 0.16f) else HarborColors.Elevated)
            .border(1.dp, if (accent) HarborColors.Accent.copy(alpha = 0.3f) else HarborColors.EdgeSoft, CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        NameText(
            label,
            color = if (accent) HarborColors.Accent else HarborColors.InkMuted,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = if (I18n.rtl) 0.sp else 0.7.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun MoodChip(label: String, lead: StoreTheme?, onClick: () -> Unit) {
    val a = lead?.swatch?.getOrNull(0)?.let(::parseColorOrNull) ?: HarborColors.Elevated
    val b = lead?.swatch?.getOrNull(1)?.let(::parseColorOrNull) ?: a
    Row(
        Modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(HarborColors.Surface)
            .border(1.dp, HarborColors.EdgeSoft, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 7.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(a, b)))
                .border(1.dp, HarborColors.EdgeSoft, CircleShape),
        )
        Text(label, color = HarborColors.InkMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun ThemeRail(
    icon: ImageVector,
    title: String,
    subtitle: String,
    themes: List<StoreTheme>,
    activeId: String,
    savedByStoreId: Map<String, HarborTheme>,
    updatableIds: Set<String>,
    downloading: Map<String, Boolean>,
    downloadErrors: Map<String, String>,
    onOpen: (StoreTheme) -> Unit,
    onDownload: (StoreTheme) -> Unit,
    onUse: (HarborTheme) -> Unit,
    onViewAll: () -> Unit,
) {
    if (themes.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(icon, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                    Text(title, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(subtitle, color = HarborColors.InkSubtle, fontSize = 14.5.sp, lineHeight = 20.sp)
            }
            Row(
                Modifier
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onViewAll)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text("View all", color = HarborColors.InkMuted, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
            }
        }

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(themes, key = { it.id }) { theme ->
                ThemeCard(
                    theme = theme,
                    activeId = activeId,
                    saved = savedByStoreId[theme.id],
                    hasUpdate = theme.id in updatableIds,
                    isDownloading = downloading[theme.id] == true,
                    downloadError = downloadErrors[theme.id],
                    onOpen = { onOpen(theme) },
                    onDownload = { onDownload(theme) },
                    onUse = onUse,
                    modifier = Modifier.width(264.dp),
                )
            }
        }
    }
}

@Composable
private fun TopAuthorsSection(authors: List<AuthorStat>, onSelect: (String) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Top authors", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("The most-downloaded creators in the community.", color = HarborColors.InkSubtle, fontSize = 14.5.sp, lineHeight = 20.sp)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cols = gridColumns(maxWidth)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                authors.chunked(cols).forEachIndexed { rowIndex, rowItems ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowItems.forEachIndexed { colIndex, author ->
                            val rank = rowIndex * cols + colIndex + 1
                            AuthorCard(
                                rank = rank,
                                author = author,
                                onClick = { onSelect(author.author) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(cols - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthorCard(rank: Int, author: AuthorStat, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shownName = if (author.author == "Anonymous") I18n.tr("Anonymous") else author.author
    Row(
        modifier
            .heightIn(min = 68.dp)
            .clip(CardShape)
            .background(HarborColors.Surface)
            .border(1.dp, HarborColors.EdgeSoft, CardShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NameText(
            "$rank",
            color = HarborColors.InkSubtle,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(20.dp),
        )
        AuthorAvatar(avatar = author.avatar, name = shownName, size = 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NameText(
                    shownName,
                    color = HarborColors.Ink,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                author.handle?.let { h ->
                    NameText("@$h", color = HarborColors.InkSubtle, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NameText(
                    "${author.count} ${I18n.tr(if (author.count == 1) "theme" else "themes")}",
                    color = HarborColors.InkSubtle,
                    fontSize = 13.5.sp,
                    maxLines = 1,
                )
                NameText("·", color = HarborColors.InkSubtle, fontSize = 13.5.sp)
                Icon(Icons.Rounded.Download, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(13.dp))
                NameText(fmtCount(author.downloads), color = HarborColors.InkSubtle, fontSize = 13.5.sp, maxLines = 1)
            }
        }
    }
}

// ---------------- Browse ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StoreBrowseView(
    themes: List<StoreTheme>,
    query: String,
    sort: StoreSort,
    mood: ThemeMood?,
    behavior: ThemeBehavior?,
    activeId: String,
    savedByStoreId: Map<String, HarborTheme>,
    updatableIds: Set<String>,
    downloading: Map<String, Boolean>,
    downloadErrors: Map<String, String>,
    onSort: (StoreSort) -> Unit,
    onClearMood: () -> Unit,
    onBehavior: (ThemeBehavior?) -> Unit,
    onClearAllFilters: () -> Unit,
    onOpen: (StoreTheme) -> Unit,
    onDownload: (StoreTheme) -> Unit,
    onUse: (HarborTheme) -> Unit,
) {
    var filterExpanded by remember { mutableStateOf(false) }
    val trimmedQuery = query.trim().lowercase(Locale.ROOT)

    val shown = remember(themes, trimmedQuery, sort, mood, behavior) {
        val filtered = themes.filter { theme ->
            val moodOk = mood == null || themeMoods(theme).contains(mood)
            val behaviorOk = matchesBehavior(theme.layout, behavior)
            val queryOk = trimmedQuery.isEmpty() ||
                "${theme.name} ${theme.author} ${theme.blurb}".lowercase(Locale.ROOT).contains(trimmedQuery)
            moodOk && behaviorOk && queryOk
        }
        when (sort) {
            StoreSort.Downloads -> filtered.sortedByDescending { it.downloads }
            StoreSort.New -> filtered.sortedByDescending { it.createdAt }
            StoreSort.Top -> filtered.sortedWith(
                compareByDescending<StoreTheme> { it.ratingAvg }
                    .thenByDescending { it.ratingCount }
                    .thenByDescending { it.downloads },
            )
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StoreSort.entries.forEach { option ->
                val active = option == sort
                Box(
                    Modifier
                        .heightIn(min = 44.dp)
                        .clip(CircleShape)
                        .background(if (active) HarborColors.Ink else HarborColors.Surface)
                        .then(if (active) Modifier else Modifier.border(1.dp, HarborColors.EdgeSoft, CircleShape))
                        .clickable(role = Role.RadioButton) { onSort(option) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        option.label,
                        color = if (active) HarborColors.Canvas else HarborColors.InkMuted,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (mood != null) {
                Row(
                    Modifier
                        .heightIn(min = 44.dp)
                        .clip(CircleShape)
                        .background(HarborColors.Accent.copy(alpha = 0.16f))
                        .border(1.dp, HarborColors.Accent.copy(alpha = 0.3f), CircleShape)
                        .clickable(role = Role.Button, onClick = onClearMood)
                        .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(mood.title, color = HarborColors.Accent, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Icon(Icons.Rounded.Close, "Clear", tint = HarborColors.Accent, modifier = Modifier.size(16.dp))
                }
            }

            Row(
                Modifier
                    .heightIn(min = 44.dp)
                    .clip(CircleShape)
                    .background(if (behavior != null) HarborColors.Accent.copy(alpha = 0.16f) else HarborColors.Surface)
                    .border(
                        1.dp,
                        if (behavior != null) HarborColors.Accent.copy(alpha = 0.3f) else HarborColors.EdgeSoft,
                        CircleShape,
                    )
                    .clickable(role = Role.Button) { filterExpanded = !filterExpanded }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Rounded.FilterList,
                    null,
                    tint = if (behavior != null) HarborColors.Accent else HarborColors.InkMuted,
                    modifier = Modifier.size(17.dp),
                )
                Text(
                    behavior?.label ?: "Filter",
                    color = if (behavior != null) HarborColors.Accent else HarborColors.InkMuted,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Box(
                Modifier.heightIn(min = 44.dp).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                NameText(
                    "${shown.size} ${I18n.tr(if (shown.size == 1) "theme" else "themes")}",
                    color = HarborColors.InkSubtle,
                    fontSize = 14.5.sp,
                )
            }
        }

        if (filterExpanded) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CardShape)
                    .background(HarborColors.Surface)
                    .border(1.dp, HarborColors.EdgeSoft, CardShape)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemeBehavior.entries.forEach { option ->
                    val active = option == behavior
                    Row(
                        Modifier
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) HarborColors.Accent.copy(alpha = 0.16f) else HarborColors.Elevated)
                            .border(
                                1.dp,
                                if (active) HarborColors.Accent.copy(alpha = 0.35f) else HarborColors.EdgeSoft,
                                RoundedCornerShape(8.dp),
                            )
                            .clickable(role = Role.RadioButton) {
                                onBehavior(if (active) null else option)
                                filterExpanded = false
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            option.label,
                            color = if (active) HarborColors.Accent else HarborColors.InkMuted,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        if (active) {
                            Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                if (behavior != null) {
                    HGhostButton(onClick = { onBehavior(null); filterExpanded = false }) {
                        Text("Clear filter")
                    }
                }
            }
        }

        if (shown.isEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(CardShape)
                    .background(HarborColors.Surface)
                    .border(1.dp, HarborColors.Edge, CardShape)
                    .padding(horizontal = 24.dp, vertical = 44.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (trimmedQuery.isNotEmpty() || mood != null || behavior != null) "No themes match your search."
                    else "No community themes yet.",
                    color = HarborColors.InkSubtle,
                    fontSize = 15.5.sp,
                    textAlign = TextAlign.Center,
                )
                if (trimmedQuery.isNotEmpty() || mood != null || behavior != null) {
                    HGhostButton(onClick = onClearAllFilters) { Text("Clear filter") }
                }
            }
        } else {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cols = gridColumns(maxWidth)
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    shown.chunked(cols).forEach { rowItems ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            rowItems.forEach { theme ->
                                ThemeCard(
                                    theme = theme,
                                    activeId = activeId,
                                    saved = savedByStoreId[theme.id],
                                    hasUpdate = theme.id in updatableIds,
                                    isDownloading = downloading[theme.id] == true,
                                    downloadError = downloadErrors[theme.id],
                                    onOpen = { onOpen(theme) },
                                    onDownload = { onDownload(theme) },
                                    onUse = onUse,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(cols - rowItems.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- Theme Card ----------------

@Composable
private fun ThemeCard(
    theme: StoreTheme,
    activeId: String,
    saved: HarborTheme?,
    hasUpdate: Boolean,
    isDownloading: Boolean,
    downloadError: String?,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onUse: (HarborTheme) -> Unit,
    modifier: Modifier = Modifier,
) {
    val coverUrl = theme.cover ?: theme.screenshots.firstOrNull()
    val authorName = theme.author.ifBlank { I18n.tr("Anonymous") }

    Column(
        modifier
            .clip(CardShape)
            .background(HarborColors.Elevated)
            .border(1.dp, HarborColors.EdgeSoft, CardShape)
            .clickable(role = Role.Button, onClick = onOpen),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .background(HarborColors.Surface),
        ) {
            ThemeArt(cover = coverUrl, swatch = theme.swatch, modifier = Modifier.fillMaxSize())
            if (theme.ratingCount > 0) {
                Row(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        // Over artwork: dark scrim + white rating stays readable over any cover.
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.Star, null, tint = HarborColors.Accent, modifier = Modifier.size(14.dp))
                    NameText(formatRating(theme.ratingAvg), color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                PaletteSeam(swatch = theme.swatch, labeled = false)
            }
        }

        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            NameText(
                theme.name,
                color = HarborColors.Ink,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                NameText(
                    authorName,
                    color = HarborColors.InkMuted,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                NameText("·", color = HarborColors.InkSubtle, fontSize = 14.sp)
                Icon(Icons.Rounded.Download, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(14.dp))
                NameText(fmtCount(theme.downloads), color = HarborColors.InkSubtle, fontSize = 14.sp, maxLines = 1)
            }

            NameText(
                theme.blurb,
                color = HarborColors.InkMuted,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(Modifier.height(2.dp))

            ThemeActionButton(
                saved = saved,
                activeId = activeId,
                hasUpdate = hasUpdate,
                isDownloading = isDownloading,
                getLabel = "Get",
                onDownload = onDownload,
                onUse = onUse,
                modifier = Modifier.fillMaxWidth(),
            )

            if (downloadError != null) {
                NameText(
                    downloadError,
                    color = HarborColors.Danger,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ThemeActionButton(
    saved: HarborTheme?,
    activeId: String,
    hasUpdate: Boolean,
    isDownloading: Boolean,
    getLabel: String,
    onDownload: () -> Unit,
    onUse: (HarborTheme) -> Unit,
    modifier: Modifier = Modifier,
) {
    val inUse = saved != null && saved.id == activeId
    when {
        isDownloading -> HGhostButton(onClick = {}, enabled = false, modifier = modifier) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = HarborColors.InkMuted,
            )
            Text("Downloading…", maxLines = 1)
        }
        hasUpdate -> HButton(onClick = onDownload, modifier = modifier) {
            Icon(Icons.Rounded.Update, null, modifier = Modifier.size(17.dp))
            Text("Update", maxLines = 1)
        }
        inUse -> HGhostButton(onClick = {}, enabled = false, modifier = modifier) {
            Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(17.dp))
            Text("In use", maxLines = 1)
        }
        saved != null -> HButton(onClick = { onUse(saved) }, modifier = modifier) {
            Icon(Icons.Rounded.Check, null, modifier = Modifier.size(17.dp))
            Text("Use", maxLines = 1)
        }
        else -> HButton(onClick = onDownload, modifier = modifier) {
            Icon(Icons.Rounded.Download, null, modifier = Modifier.size(17.dp))
            Text(getLabel, maxLines = 1)
        }
    }
}

// ---------------- Theme Detail (in place) ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeDetailView(
    initial: StoreTheme,
    activeId: String,
    saved: HarborTheme?,
    hasUpdate: Boolean,
    isDownloading: Boolean,
    downloadError: String?,
    onBack: () -> Unit,
    onDownload: (StoreTheme) -> Unit,
    onUse: (HarborTheme) -> Unit,
) {
    var detail by remember(initial.id) { mutableStateOf(initial) }
    var comments by remember(initial.id) { mutableStateOf<List<ThemeComment>>(emptyList()) }
    var commentsLoading by remember(initial.id) { mutableStateOf(true) }
    var commentsError by remember(initial.id) { mutableStateOf<String?>(null) }
    var commentsTick by remember(initial.id) { mutableIntStateOf(0) }
    var lightbox by remember(initial.id) { mutableStateOf<Pair<List<String>, Int>?>(null) }

    LaunchedEffect(initial.id) {
        try {
            detail = ThemeStore.theme(initial.id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep the theme metadata already loaded from browse.
        }
    }

    LaunchedEffect(initial.id, commentsTick) {
        commentsLoading = true
        commentsError = null
        try {
            comments = ThemeStore.comments(initial.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            commentsError = "Could not load comments."
        } finally {
            commentsLoading = false
        }
    }

    val coverUrl = detail.cover ?: detail.screenshots.firstOrNull()
    val authorName = detail.author.ifBlank { I18n.tr("Anonymous") }
    val createdDate = remember(detail.createdAt, I18n.code) { formatDate(detail.createdAt) }
    val updatedDate = remember(detail.updatedAt, I18n.code) { detail.updatedAt?.let(::formatDate) }

    Column(Modifier.fromTheTop(initial.id).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(
            Modifier
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClick = onBack)
                .padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
            Text("Back", color = HarborColors.InkMuted, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
        }

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 680.dp
            val coverBlock: @Composable (Modifier) -> Unit = { mod ->
                Box(
                    mod
                        .aspectRatio(16f / 10f)
                        .clip(CardShape)
                        .background(HarborColors.Elevated)
                        .border(1.dp, HarborColors.EdgeSoft, CardShape)
                        .then(
                            if (!coverUrl.isNullOrBlank()) {
                                Modifier.clickable(role = Role.Button) { lightbox = listOf(coverUrl) to 0 }
                            } else Modifier,
                        ),
                ) {
                    ThemeArt(cover = coverUrl, swatch = detail.swatch, modifier = Modifier.fillMaxSize())
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                        PaletteSeam(swatch = detail.swatch, labeled = false)
                    }
                }
            }

            val infoBlock: @Composable (Modifier) -> Unit = { mod ->
                Column(mod, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    NameText(
                        detail.name,
                        color = HarborColors.Ink,
                        fontFamily = HarborFonts.display(HarborDisplay.fontPair),
                        fontSize = 28.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.Medium,
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AuthorAvatar(avatar = detail.authorAvatar, name = authorName, size = 36.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            NameText(authorName, color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                            detail.authorHandle?.let { h ->
                                NameText("@$h", color = HarborColors.InkSubtle, fontSize = 13.5.sp)
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Rounded.Star, null, tint = HarborColors.Accent, modifier = Modifier.size(16.dp))
                            if (detail.ratingCount > 0) {
                                NameText(formatRating(detail.ratingAvg), color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                                NameText("(${detail.ratingCount})", color = HarborColors.InkSubtle, fontSize = 14.5.sp)
                            } else {
                                Text("No ratings yet", color = HarborColors.InkSubtle, fontSize = 14.5.sp)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Rounded.Download, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(15.dp))
                            NameText(
                                I18n.tr("{count} downloads").replace("{count}", fmtCount(detail.downloads)),
                                color = HarborColors.InkSubtle,
                                fontSize = 14.5.sp,
                            )
                        }
                    }

                    if (createdDate != null || updatedDate != null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            createdDate?.let { d ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text("Published", color = HarborColors.InkSubtle, fontSize = 13.5.sp)
                                    NameText(d, color = HarborColors.InkMuted, fontSize = 13.5.sp)
                                }
                            }
                            updatedDate?.let { d ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text("Updated", color = HarborColors.InkSubtle, fontSize = 13.5.sp)
                                    NameText(d, color = HarborColors.InkMuted, fontSize = 13.5.sp)
                                }
                            }
                        }
                    }

                    if (detail.blurb.isNotBlank()) {
                        NameText(
                            detail.blurb,
                            color = HarborColors.InkMuted,
                            fontSize = 15.5.sp,
                            lineHeight = 22.sp,
                        )
                    }

                    PaletteSeam(swatch = detail.swatch, labeled = true)

                    ThemeActionButton(
                        saved = saved,
                        activeId = activeId,
                        hasUpdate = hasUpdate,
                        isDownloading = isDownloading,
                        getLabel = "Get theme",
                        onDownload = { onDownload(detail) },
                        onUse = onUse,
                    )

                    if (downloadError != null) {
                        NameText(
                            downloadError,
                            color = HarborColors.Danger,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(HarborColors.Danger.copy(alpha = 0.13f))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
            }

            if (wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    coverBlock(Modifier.weight(1.15f))
                    infoBlock(Modifier.weight(1f))
                }
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    coverBlock(Modifier.fillMaxWidth())
                    infoBlock(Modifier.fillMaxWidth())
                }
            }
        }

        if (saved != null && saved.hasCode) {
            DesktopCodeNotice(softer = false)
        } else if (saved == null && detail.layout == "custom") {
            DesktopCodeNotice(softer = true)
        }

        if (detail.hasPendingUpdate) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(CardShape)
                    .background(HarborColors.Surface)
                    .border(1.dp, HarborColors.EdgeSoft, CardShape)
                    .padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Refresh, null, tint = HarborColors.InkSubtle, modifier = Modifier.padding(top = 2.dp).size(18.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Update queued.", color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "The author submitted a new version that's in review. You're seeing the current published version until it's approved.",
                        color = HarborColors.InkMuted,
                        fontSize = 14.5.sp,
                        lineHeight = 20.sp,
                    )
                }
            }
        }

        if (detail.screenshots.isNotEmpty()) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Screenshots", color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold)
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(detail.screenshots, key = { i, url -> "$i:$url" }) { index, url ->
                        AsyncImage(
                            model = url,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .width(260.dp)
                                .aspectRatio(16f / 10f)
                                .clip(CardShape)
                                .background(HarborColors.Elevated)
                                .border(1.dp, HarborColors.EdgeSoft, CardShape)
                                .clickable(role = Role.Button) { lightbox = detail.screenshots to index },
                        )
                    }
                }
            }
        }

        Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))

        CommentsBlock(
            comments = comments,
            loading = commentsLoading,
            error = commentsError,
            onRetry = { commentsTick++ },
        )
    }

    val openLightbox = lightbox
    if (openLightbox != null && openLightbox.first.isNotEmpty()) {
        ScreenshotLightbox(
            images = openLightbox.first,
            startIndex = openLightbox.second.coerceIn(0, openLightbox.first.lastIndex),
            onDismiss = { lightbox = null },
        )
    }
}

@Composable
private fun DesktopCodeNotice(softer: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(if (softer) HarborColors.Surface else HarborColors.Accent.copy(alpha = 0.12f))
            .border(
                1.dp,
                if (softer) HarborColors.EdgeSoft else HarborColors.Accent.copy(alpha = 0.35f),
                CardShape,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            Icons.Rounded.Info,
            null,
            tint = if (softer) HarborColors.InkSubtle else HarborColors.Accent,
            modifier = Modifier.padding(top = 2.dp).size(18.dp),
        )
        Text(
            DESKTOP_CODE_NOTE,
            color = if (softer) HarborColors.InkMuted else HarborColors.Ink,
            fontSize = 14.5.sp,
            lineHeight = 20.sp,
        )
    }
}

@Composable
private fun ScreenshotLightbox(images: List<String>, startIndex: Int, onDismiss: () -> Unit) {
    var index by remember(images, startIndex) { mutableIntStateOf(startIndex) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        FillDialogWindow(underSystemBars = true)
        Box(
            Modifier
                .fillMaxSize()
                // Full-screen picture viewer backdrop.
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss)
                .systemBarsPadding()
                .displayCutoutPadding()
                .padding(16.dp),
        ) {
            AsyncImage(
                model = images[index],
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxSize()
                    .padding(vertical = 52.dp),
            )

            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f))
                    .clickable(role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, "Close", tint = Color.White, modifier = Modifier.size(22.dp))
            }

            if (images.size > 1) {
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(enabled = index > 0, role = Role.Button) { index-- },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            "Previous",
                            tint = Color.White.copy(alpha = if (index > 0) 1f else 0.35f),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    NameText("${index + 1} / ${images.size}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(enabled = index < images.lastIndex, role = Role.Button) { index++ },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            "Next",
                            tint = Color.White.copy(alpha = if (index < images.lastIndex) 1f else 0.35f),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }
}

// ---------------- Read-only Comments ----------------

@Composable
private fun CommentsBlock(
    comments: List<ThemeComment>,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
) {
    val ids = remember(comments) { comments.mapTo(HashSet()) { it.id } }
    val roots = remember(comments, ids) {
        comments.filter { it.parentId == null || it.parentId !in ids }
    }
    val repliesByParent = remember(comments, ids) {
        val grouped = HashMap<String, MutableList<ThemeComment>>()
        for (c in comments) {
            val pid = c.parentId ?: continue
            if (pid !in ids) continue
            grouped.getOrPut(pid) { mutableListOf() }.add(c)
        }
        grouped.values.forEach { list -> list.sortBy { it.createdAt } }
        grouped
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.ChatBubbleOutline, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
            Text("Comments", color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold)
            if (comments.isNotEmpty()) {
                NameText("${comments.size}", color = HarborColors.InkSubtle, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
            }
        }

        when {
            loading -> Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = HarborColors.Accent)
            }
            error != null -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NameText(error, color = HarborColors.Danger, fontSize = 14.5.sp)
                HGhostButton(onClick = onRetry) { Text("Try again") }
            }
            comments.isEmpty() -> Text("No comments yet.", color = HarborColors.InkSubtle, fontSize = 15.sp)
            else -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                roots.forEach { root ->
                    CommentThread(comment = root, replies = repliesByParent[root.id].orEmpty())
                }
            }
        }
    }
}

@Composable
private fun CommentThread(comment: ThemeComment, replies: List<ThemeComment>) {
    var showReplies by remember(comment.id) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CommentRow(comment)
        if (replies.isNotEmpty()) {
            Column(Modifier.padding(start = 48.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { showReplies = !showReplies }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        if (showReplies) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        null,
                        tint = HarborColors.InkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                    val label = when {
                        showReplies -> I18n.tr("Hide replies")
                        replies.size == 1 -> I18n.tr("Show 1 reply")
                        else -> I18n.tr("Show {count} replies").replace("{count}", replies.size.toString())
                    }
                    NameText(label, color = HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
                if (showReplies) {
                    val edgeColor = HarborColors.EdgeSoft
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .drawBehind {
                                val stroke = 1.dp.toPx()
                                val x = if (layoutDirection == LayoutDirection.Rtl) size.width - stroke / 2f else stroke / 2f
                                drawLine(edgeColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke)
                            }
                            .padding(start = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        replies.forEach { reply -> CommentRow(reply) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommentRow(comment: ThemeComment) {
    val displayName = comment.author.ifBlank { I18n.tr("Anonymous") }
    val ago = remember(comment.createdAt, I18n.code) { timeAgo(comment.createdAt) }
    val body = remember(comment.body) { cleanCommentBody(comment.body) }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AuthorAvatar(avatar = comment.authorAvatar, name = displayName, size = 36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                NameText(displayName, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                comment.authorHandle?.let { h ->
                    NameText("@$h", color = HarborColors.InkSubtle, fontSize = 14.sp)
                }
                if (ago.isNotEmpty()) {
                    NameText(ago, color = HarborColors.InkSubtle, fontSize = 14.sp)
                }
            }
            NameText(body, color = HarborColors.Ink, fontSize = 15.sp, lineHeight = 21.sp)
        }
    }
}

// ---------------- Shared Visual Bits ----------------

@Composable
private fun ThemeArt(cover: String?, swatch: List<String>, modifier: Modifier = Modifier) {
    val canvas = swatch.getOrNull(0)?.let(::parseColorOrNull) ?: HarborColors.Canvas
    val surface = swatch.getOrNull(1)?.let(::parseColorOrNull) ?: HarborColors.Surface
    val accent = swatch.getOrNull(2)?.let(::parseColorOrNull) ?: HarborColors.Accent
    Box(
        modifier.background(
            Brush.linearGradient(
                colors = listOf(surface, canvas, accent.copy(alpha = 0.45f)),
                start = Offset.Zero,
                end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
            ),
        ),
    ) {
        if (!cover.isNullOrBlank()) {
            AsyncImage(
                model = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun PaletteSeam(swatch: List<String>, labeled: Boolean) {
    val colors = remember(swatch) { swatch.mapNotNull(::parseColorOrNull) }
    if (!labeled) {
        if (colors.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(6.dp).background(HarborColors.Elevated))
            return
        }
        Row(Modifier.fillMaxWidth().height(6.dp)) {
            colors.forEach { color ->
                Box(Modifier.weight(1f).fillMaxHeight().background(color))
            }
        }
        return
    }

    val canvas = colors.getOrNull(0) ?: HarborColors.Canvas
    val surface = colors.getOrNull(1) ?: canvas
    val elevated = remember(surface, HarborColors.Elevated) {
        Color(
            red = surface.red * 0.84f + HarborColors.Elevated.red * 0.16f,
            green = surface.green * 0.84f + HarborColors.Elevated.green * 0.16f,
            blue = surface.blue * 0.84f + HarborColors.Elevated.blue * 0.16f,
            alpha = 1f,
        )
    }
    val accent = colors.getOrNull(2) ?: colors.getOrNull(1) ?: canvas
    val ramp = listOf(
        "Canvas" to canvas,
        "Surface" to surface,
        "Elevated" to elevated,
        "Accent" to accent,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ramp.forEach { (name, color) ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .clip(SwatchShape)
                        .background(color)
                        .border(1.dp, HarborColors.EdgeSoft, SwatchShape),
                )
                Text(
                    name,
                    color = HarborColors.InkSubtle,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AuthorAvatar(avatar: String?, name: String, size: Dp) {
    if (!avatar.isNullOrBlank()) {
        AsyncImage(
            model = avatar,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(HarborColors.Raised)
                .border(1.dp, HarborColors.EdgeSoft, CircleShape),
        )
    } else {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(HarborColors.Raised)
                .border(1.dp, HarborColors.EdgeSoft, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            NameText(
                initialsOf(name),
                color = HarborColors.Ink,
                fontSize = (size.value * 0.36f).sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

// ---------------- Skeleton, Error, Empty ----------------

@Composable
private fun StoreSkeleton() {
    val pulse by rememberInfiniteTransition(label = "skel").animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "alpha",
    )
    Column(Modifier.fillMaxWidth().alpha(pulse), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Box(Modifier.fillMaxWidth().height(260.dp).clip(CardShape).background(HarborColors.Elevated))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(5) {
                Box(Modifier.width(128.dp).height(44.dp).clip(CircleShape).background(HarborColors.Elevated))
            }
        }

        repeat(2) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.width(160.dp).height(16.dp).clip(RoundedCornerShape(6.dp)).background(HarborColors.Elevated))
                    Box(Modifier.width(220.dp).height(14.dp).clip(RoundedCornerShape(6.dp)).background(HarborColors.Elevated))
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(4) {
                        Column(Modifier.width(252.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(CardShape).background(HarborColors.Elevated))
                            Box(Modifier.width(150.dp).height(14.dp).clip(RoundedCornerShape(4.dp)).background(HarborColors.Elevated))
                            Box(Modifier.width(100.dp).height(12.dp).clip(RoundedCornerShape(4.dp)).background(HarborColors.Elevated))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoreErrorState(message: String, onRetry: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(HarborColors.Surface)
            .border(1.dp, HarborColors.EdgeSoft, CardShape)
            .padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(HarborColors.Danger.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.ErrorOutline, null, tint = HarborColors.Danger, modifier = Modifier.size(24.dp))
        }
        Text(message, color = HarborColors.InkMuted, fontSize = 15.5.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
        HButton(onClick = onRetry) {
            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(17.dp))
            Text("Try again")
        }
    }
}

@Composable
private fun StoreEmptyState() {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(HarborColors.Surface)
            .border(1.dp, HarborColors.Edge, CardShape)
            .padding(horizontal = 24.dp, vertical = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(HarborColors.Accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = HarborColors.Accent, modifier = Modifier.size(26.dp))
        }
        Text("No community themes yet", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(
            "Themes shared by the community will show up here.",
            color = HarborColors.InkMuted,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            textAlign = TextAlign.Center,
        )
    }
}

// ---------------- Data & Formatting Helpers ----------------

private fun gridColumns(width: Dp): Int = when {
    width < 520.dp -> 1
    width < 860.dp -> 2
    else -> 3
}

private fun parseColorOrNull(hex: String): Color? = CssColor.parse(hex)?.let(::Color)

private fun themeScore(t: StoreTheme): Double = t.ratingAvg * log10(10.0 + t.ratingCount)

private fun buildStoreData(all: List<StoreTheme>): StoreData {
    val topRated = all.sortedByDescending(::themeScore)
    val popular = all.sortedByDescending { it.downloads }
    val fresh = all.sortedByDescending { it.createdAt }
    val hero = topRated.firstOrNull { !it.cover.isNullOrBlank() } ?: topRated.firstOrNull()

    val scoresByTheme = all.associate { it.id to moodScores(it) }
    val usedLeads = HashSet<String>()
    val moodRails = ThemeMood.entries.mapNotNull { mood ->
        val matching = all
            .filter { (scoresByTheme[it.id]?.get(mood) ?: 0.0) >= MOOD_MIN }
            .sortedWith(
                compareByDescending<StoreTheme> { scoresByTheme[it.id]?.get(mood) ?: 0.0 }
                    .thenByDescending { it.downloads },
            )
        if (matching.size < 3) return@mapNotNull null
        val ordered = matching.filter { it.id !in usedLeads } + matching.filter { it.id in usedLeads }
        ordered.firstOrNull()?.let { usedLeads.add(it.id) }
        MoodRailData(mood, ordered)
    }

    val byAuthor = LinkedHashMap<String, MutableList<StoreTheme>>()
    for (t in all) {
        val key = t.author.ifBlank { "Anonymous" }.trim()
        byAuthor.getOrPut(key) { mutableListOf() }.add(t)
    }
    val authors = byAuthor.entries.map { (author, list) ->
        AuthorStat(
            author = author,
            handle = list.firstNotNullOfOrNull { it.authorHandle },
            count = list.size,
            downloads = list.sumOf { it.downloads },
            avatar = list.firstNotNullOfOrNull { it.authorAvatar },
        )
    }.sortedWith(compareByDescending<AuthorStat> { it.downloads }.thenByDescending { it.count })

    return StoreData(all, hero, topRated, popular, fresh, moodRails, authors)
}

private fun heroTag(data: StoreData): String? {
    val hero = data.hero ?: return null
    if (data.popular.firstOrNull()?.id == hero.id) return "#1 this week"
    val createdMs = parseIsoMillis(hero.createdAt)
    if (createdMs != null && System.currentTimeMillis() - createdMs < 14L * 86_400_000L) return "New"
    return "Staff pick"
}

private const val MOOD_MIN = 0.12

private fun hexToHsl(hex: String): Hsl? {
    val raw = hex.removePrefix("#")
    val full = when (raw.length) {
        3 -> raw.map { "$it$it" }.joinToString("")
        6 -> raw
        else -> return null
    }
    val r = full.substring(0, 2).toIntOrNull(16)?.div(255.0) ?: return null
    val g = full.substring(2, 4).toIntOrNull(16)?.div(255.0) ?: return null
    val b = full.substring(4, 6).toIntOrNull(16)?.div(255.0) ?: return null
    val mx = max(r, max(g, b))
    val mn = min(r, min(g, b))
    val d = mx - mn
    val l = (mx + mn) / 2.0
    var h = 0.0
    var s = 0.0
    if (d != 0.0) {
        s = d / (1.0 - abs(2.0 * l - 1.0))
        h = when (mx) {
            r -> 60.0 * (((g - b) / d) % 6.0)
            g -> 60.0 * ((b - r) / d + 2.0)
            else -> 60.0 * ((r - g) / d + 4.0)
        }
        if (h < 0.0) h += 360.0
    }
    return Hsl(h, s, l)
}

private fun moodScores(theme: StoreTheme): Map<ThemeMood, Double> {
    val hsl = theme.swatch.mapNotNull(::hexToHsl)
    if (hsl.isEmpty()) return emptyMap()
    val avgL = hsl.map { it.l }.average()
    val avgS = hsl.map { it.s }.average()
    val sat = hsl.filter { it.s > 0.18 }
    val warmN = sat.count { it.h < 60.0 || it.h > 300.0 }
    val coolN = sat.count { it.h in 150.0..280.0 }
    val denom = max(1, sat.size).toDouble()
    val commit = (avgS / 0.4).coerceIn(0.0, 1.0)
    return mapOf(
        ThemeMood.Dark to ((0.4 - avgL) / 0.4).coerceIn(0.0, 1.0),
        ThemeMood.Light to ((avgL - 0.62) / 0.38).coerceIn(0.0, 1.0),
        ThemeMood.Vibrant to ((avgS - 0.4) / 0.5).coerceIn(0.0, 1.0),
        ThemeMood.Muted to ((0.28 - avgS) / 0.28).coerceIn(0.0, 1.0),
        ThemeMood.Warm to (((warmN - coolN) / denom).coerceIn(0.0, 1.0) * commit),
        ThemeMood.Cool to (((coolN - warmN) / denom).coerceIn(0.0, 1.0) * commit),
    )
}

private fun themeMoods(theme: StoreTheme): Set<ThemeMood> =
    moodScores(theme).filterValues { it >= MOOD_MIN }.keys

private fun themeBehavior(layout: String?): ThemeBehavior? {
    if (layout.isNullOrBlank()) return ThemeBehavior.Sidebar
    LayoutAliases[layout]?.let { return it }
    return ThemeBehavior.entries.firstOrNull { it.id == layout }
}

private fun matchesBehavior(layout: String?, selected: ThemeBehavior?): Boolean =
    selected == null || themeBehavior(layout) == selected

private fun fmtCount(n: Int): String = when {
    n >= 1_000_000 -> "%.1f".format(Locale.US, n / 1_000_000.0).removeSuffix(".0") + "M"
    n >= 1_000 -> "%.1f".format(Locale.US, n / 1_000.0).removeSuffix(".0") + "k"
    else -> n.toString()
}

private fun formatRating(avg: Double): String = "%.1f".format(Locale.US, avg)

private fun byAuthorText(name: String): String {
    val safe = if (I18n.rtl) "\u2068$name\u2069" else name
    return I18n.tr("by {author}").replace("{author}", safe)
}

private fun initialsOf(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(2).uppercase(Locale.ROOT)
        else -> "${parts.first().first()}${parts.last().first()}".uppercase(Locale.ROOT)
    }
}

private fun parseIsoMillis(iso: String): Long? =
    iso.takeIf { it.isNotBlank() }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

private fun formatDate(iso: String): String? {
    val ms = parseIsoMillis(iso) ?: return null
    return runCatching { DateFormat.getDateInstance(DateFormat.MEDIUM, I18n.locale).format(Date(ms)) }.getOrNull()
}

private fun timeAgo(iso: String): String {
    val then = parseIsoMillis(iso) ?: return ""
    val s = max(0L, (System.currentTimeMillis() - then) / 1000L)
    if (s < 60) return I18n.tr("just now")
    val m = s / 60
    if (m < 60) return I18n.tr("{count}m ago").replace("{count}", m.toString())
    val h = m / 60
    if (h < 24) return I18n.tr("{count}h ago").replace("{count}", h.toString())
    val d = h / 24
    if (d < 7) return I18n.tr("{count}d ago").replace("{count}", d.toString())
    val w = d / 7
    if (w < 5) return I18n.tr("{count}w ago").replace("{count}", w.toString())
    val mo = d / 30
    if (mo < 12) return I18n.tr("{count}mo ago").replace("{count}", mo.toString())
    return I18n.tr("{count}y ago").replace("{count}", (d / 365).toString())
}

private val bbUrl = Regex("""\[url=([^\]]+)](.*?)\[/url]""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val bbTag = Regex("""\[/?(?:b|i|u|s|code|quote|url|img)]""", RegexOption.IGNORE_CASE)

/** Strips PC BBCode markup so read-only comments stay clean plain text. */
private fun cleanCommentBody(raw: String): String =
    raw.replace(bbUrl) { m -> m.groupValues[2].ifBlank { m.groupValues[1] } }
        .replace(bbTag, "")
        .trim()
