package app.harbor.android.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import app.harbor.android.ui.theme.solid

// featured-picks.ts: keep random picks for a tab throughout this process, favouring backdrops.
private val featuredIds = mutableMapOf<String, List<String>>()
private fun featuredPicks(metas: List<Meta>, tab: String): List<Meta> {
    val byId = metas.filter { it.id.isNotBlank() }.distinctBy { it.id }.associateBy { it.id }
    val kept = featuredIds[tab].orEmpty().filter { it in byId }.toMutableList()
    val rest = byId.values.filter { it.id !in kept }
    (rest.filter { it.background != null }.shuffled() + rest.filter { it.background == null }.shuffled()).forEach { if (kept.size < 4) kept += it.id }
    featuredIds[tab] = kept.take(4)
    return kept.take(4).mapNotNull { byId[it] }
}

/** library.tsx LibraryHero / components/hero-carousel.tsx, including its 13 s rotation and 720 ms settle. */
@Composable
internal fun LibraryFeaturedHero(repository: Repository, metas: List<Meta>, tab: String, onOpen: (Meta) -> Unit) {
    val slides = remember(metas, tab) { featuredPicks(metas, tab) }
    if (slides.size < 2) return
    key(tab) {
        val pager = rememberPagerState(pageCount = { slides.size })
        val scope = rememberCoroutineScope()
        var focused by remember { mutableStateOf(false) }
        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) }
        DisposableEffect(lifecycle) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, _ -> resumed = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        val ease = remember { CubicBezierEasing(0.32f, 0.72f, 0.24f, 1f) }
        LaunchedEffect(pager.currentPage, pager.isScrollInProgress, focused, slides.size, resumed) {
            if (focused || pager.isScrollInProgress || !resumed) return@LaunchedEffect
            delay(13_000)
            pager.animateScrollToPage((pager.currentPage + 1) % slides.size, animationSpec = tween(720, easing = ease))
        }
        val configuration = LocalConfiguration.current
        val tablet = configuration.screenWidthDp >= 720
        val gutter = libraryGutter()
        Column(Modifier.padding(start = gutter, end = gutter, top = 28.dp).onFocusChanged { focused = it.hasFocus }, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Box {
            HorizontalPager(pager, pageSpacing = 22.dp, modifier = Modifier.fillMaxWidth().height(if (tablet) 560.dp else minOf(300, (configuration.screenHeightDp * 0.32f).toInt()).dp).clip(RoundedCornerShape(16.dp))) { page ->
                val seed = slides[page]
                var hydrated by remember(seed.id) { mutableStateOf<Meta?>(null) }
                LaunchedEffect(seed.id) {
                    if (seed.background == null) {
                        try { hydrated = kotlinx.coroutines.withTimeoutOrNull(10_000) { hydrateLibraryMeta(repository, seed) } }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { }
                    }
                }
                val meta = hydrated ?: seed
                Box(Modifier.fillMaxSize().background(HarborColors.Surface).clickable { onOpen(meta) }) {
                    AsyncImage(meta.background ?: meta.poster, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(HarborColors.Canvas.copy(alpha = 0.95f), HarborColors.Canvas.copy(alpha = 0.5f), Color.Transparent))))
                    Column(Modifier.align(Alignment.CenterStart).padding(if (tablet) 56.dp else 20.dp).fillMaxWidth(if (tablet) 0.85f else 1f), verticalArrangement = Arrangement.spacedBy(if (tablet) 24.dp else 12.dp)) {
                        val words = app.harbor.android.ui.rememberHeroText(meta)
                        TitleArt(meta, if (tablet) 112 else 54, false, words)
                        if (tablet && !words.description.isNullOrBlank()) Text(words.description, color = if (words.waiting) Color.Transparent else HarborColors.InkMuted, fontSize = 16.sp, lineHeight = 26.sp, maxLines = 3, modifier = Modifier.widthIn(max = 576.dp))
                        MetaLine(meta)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LibraryHeroAction("Play", Icons.Rounded.PlayArrow, primary = true) { onOpen(meta) }
                            val listed = app.harbor.android.data.SavedTitles.has(HarborDisplay.myListIds, meta)
                            LibraryHeroAction(if (listed) "In library" else "Save to library", if (listed) Icons.Rounded.Check else Icons.Rounded.Add) { repository.toggleSaved(meta) }
                        }
                    }
                }
            }
            if (tablet) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous", tint = HarborColors.Ink,
                    modifier = Modifier.align(Alignment.CenterStart).size(56.dp).clickable {
                        scope.launch { pager.animateScrollToPage((pager.currentPage - 1 + slides.size) % slides.size, animationSpec = tween(720, easing = ease)) }
                    }.padding(8.dp))
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next", tint = HarborColors.Ink,
                    modifier = Modifier.align(Alignment.CenterEnd).size(56.dp).clickable {
                        scope.launch { pager.animateScrollToPage((pager.currentPage + 1) % slides.size, animationSpec = tween(720, easing = ease)) }
                    }.padding(8.dp))
            }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                slides.indices.forEach { index ->
                    val width by animateDpAsState(if (pager.currentPage == index) 48.dp else 24.dp, tween(300), label = "library hero dot")
                    Box(Modifier.height(24.dp).width(width).semantics { contentDescription = app.harbor.android.i18n.I18n.tr("Slide ${index + 1}"); selected = pager.currentPage == index }.clickable { scope.launch { pager.animateScrollToPage(index, animationSpec = tween(720, easing = ease)) } }, contentAlignment = Alignment.Center) {
                        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(if (pager.currentPage == index) HarborColors.Ink else HarborColors.InkMuted.copy(alpha = 0.7f)))
                    }
                }
            }
        }
    }
}

/** components/hero.tsx: filled primary Play and canvas secondary membership action. */
@Composable
private fun LibraryHeroAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, primary: Boolean = false, onClick: () -> Unit) {
    val ink = if (primary) HarborColors.OnSolid else HarborColors.Ink
    val tablet = LocalConfiguration.current.screenWidthDp >= 720
    Row(Modifier.height(if (tablet) 48.dp else 40.dp).solid(CircleShape, if (primary) HarborColors.Solid else HarborColors.Canvas.copy(alpha = 0.8f))
        .clickable(onClick = onClick).padding(horizontal = if (tablet) 24.dp else 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(if (tablet) 18.dp else 16.dp))
        Text(label, color = ink, fontSize = if (tablet) 15.sp else 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
