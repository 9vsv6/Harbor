@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text

// views/library/shared.tsx: PC dimensions on tablets, three poster columns on typical phones.
@Composable
internal fun libraryGutter() = when {
    LocalConfiguration.current.screenWidthDp >= 1024 -> 48.dp
    LocalConfiguration.current.screenWidthDp >= 720 -> 32.dp
    else -> 20.dp
}

@Composable
internal fun libraryColumns(landscape: Boolean = false): GridCells {
    val tablet = LocalConfiguration.current.screenWidthDp >= 720
    return GridCells.Adaptive((if (landscape) { if (tablet) 260 else 160 } else { if (tablet) 150 else 100 }).dp * HarborDisplay.settings.posterScale)
}

@Composable
internal fun libraryPreferences(repository: Repository): android.content.SharedPreferences {
    val context = LocalContext.current
    val profile by repository.activeProfile.collectAsState()
    return remember(profile?.id) { context.getSharedPreferences("harbor_library_${profile?.id ?: "local"}", Context.MODE_PRIVATE) }
}

internal val LocalLibraryFeatured = compositionLocalOf<(List<Meta>) -> Unit> { {} }
internal val LocalLibraryCardStyle = compositionLocalOf { false }

/** views/library/hydrate-meta.ts: addons first, with TMDB metadata for provider-only IDs. */
internal suspend fun hydrateLibraryMeta(repository: Repository, seed: Meta): Meta? {
    val addon = try { app.harbor.android.data.AddonClient.meta(repository.metaAddons(), seed.type, seed.id) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { null }
    if (addon != null) return addon
    val key = repository.tmdbKey.value ?: return null
    if (!seed.id.startsWith("tt") && !seed.id.startsWith("tmdb:")) return null
    val details = app.harbor.android.data.Tmdb.details(key, seed.id, seed.type) ?: return null
    return seed.copy(name = details.title?.takeIf { it.isNotBlank() } ?: seed.name,
        poster = seed.poster ?: details.posters.firstOrNull(), background = seed.background ?: details.backdrop,
        logo = seed.logo ?: details.logo, description = details.overview ?: seed.description,
        releaseInfo = seed.releaseInfo ?: details.firstAired?.take(4), genres = details.genres,
        runtime = details.runtimeMinutes?.let { "$it min" } ?: seed.runtime,
        imdbRating = details.voteAverage?.takeIf { it > 0 }?.toString() ?: seed.imdbRating)
}

/** Keep the shared poster's language, poster-service and badge pipeline, with watchlist-card.tsx styling. */
@Composable
internal fun LibraryPosterTile(meta: Meta, repository: Repository? = null, onOpen: () -> Unit) {
    var hydrated by remember(meta.id) { mutableStateOf<Meta?>(null) }
    LaunchedEffect(meta, repository, HarborDisplay.textLanguages) {
        if (repository != null && (meta.poster == null || meta.name.isBlank())) {
            try { hydrated = kotlinx.coroutines.withTimeoutOrNull(10_000) { hydrateLibraryMeta(repository, meta) } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { }
        }
    }
    CompositionLocalProvider(LocalLibraryCardStyle provides true) { PosterTile(hydrated ?: meta, onClick = onOpen) }
}

@Composable
internal fun ReportLibraryFeatured(metas: List<Meta>) {
    val report = LocalLibraryFeatured.current
    LaunchedEffect(metas, report) { report(metas) }
    DisposableEffect(report) { onDispose { report(emptyList()) } }
}

@Composable
internal fun LibrarySectionLabel(label: String, count: Int) {
    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(I18n.tr(label).uppercase(), color = HarborColors.InkSubtle, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.64.sp)
        Text("$count", color = HarborColors.InkSubtle.copy(alpha = 0.7f), fontSize = 11.sp)
    }
}

/** FilterBar / FilterPill: a single pill tray, never a row of separate elevated buttons. */
@Composable
internal fun <T> LibrarySegments(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    FlowRow(
        Modifier.clip(CircleShape).background(HarborColors.Elevated.copy(alpha = 0.4f))
            .border(1.dp, HarborColors.EdgeSoft.copy(alpha = 0.6f), CircleShape).padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, label) ->
            val active = selected == value
            val background by androidx.compose.animation.animateColorAsState(if (active) HarborColors.Ink else Color.Transparent, androidx.compose.animation.core.tween(150), label = "library filter")
            Text(label, color = if (active) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(CircleShape).background(background).clickable { onPick(value) }.padding(horizontal = 14.dp, vertical = 6.dp))
        }
    }
}

@Composable
internal fun LibrarySearch(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "Search title…", large: Boolean = false) {
    Row(modifier.fillMaxWidth().height(if (large) 48.dp else 36.dp).clip(CircleShape).background(HarborColors.Elevated.copy(alpha = 0.4f))
        .border(1.dp, HarborColors.EdgeSoft.copy(alpha = 0.6f), CircleShape).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (large) Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(17.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(placeholder, color = HarborColors.InkSubtle, fontSize = if (large) 14.sp else 13.sp, maxLines = 1)
            LibraryTextInput(query, onChange, textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = if (large) 14.sp else 13.sp))
        }
        if (query.isNotEmpty()) Icon(Icons.Rounded.Close, "Clear", tint = HarborColors.InkSubtle,
            modifier = Modifier.size(28.dp).clip(CircleShape).clickable { onChange("") }.padding(6.dp))
    }
}

/** views/library/shared.tsx RefreshButton: a 32 px circle, with the same busy spin. */
@Composable
internal fun LibraryRefreshButton(spinning: Boolean, onClick: () -> Unit) {
    val angle = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(spinning) {
        angle.snapTo(0f)
        if (spinning) angle.animateTo(360f, androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(1000, easing = androidx.compose.animation.core.LinearEasing)))
    }
    Icon(Icons.Rounded.Refresh, "Refresh", tint = HarborColors.InkMuted.copy(alpha = if (spinning) 0.6f else 1f),
        modifier = Modifier.size(32.dp).clip(CircleShape).background(HarborColors.Elevated.copy(alpha = 0.4f))
            .border(1.dp, HarborColors.EdgeSoft.copy(alpha = 0.6f), CircleShape).clickable(enabled = !spinning, onClick = onClick)
            .padding(8.dp).then(Modifier.graphicsLayer { rotationZ = angle.value }))
}

/** Navigation focus stays separate from editing; touch, Enter or controller activation starts input. */
@Composable
internal fun LibraryTextInput(value: String, onChange: (String) -> Unit, singleLine: Boolean = true,
    textStyle: TextStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 14.sp), keyboardOptions: KeyboardOptions = KeyboardOptions.Default) {
    var editing by remember { mutableStateOf(false) }
    var heldFocus by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    BackHandler(enabled = editing) { editing = false; heldFocus = false; manager.clearFocus(); keyboard?.hide() }
    LaunchedEffect(editing) { if (editing) { focus.requestFocus(); keyboard?.show() } }
    Box(Modifier.fillMaxWidth()) {
        BasicTextField(value, onChange, readOnly = !editing, singleLine = singleLine, textStyle = textStyle,
            keyboardOptions = keyboardOptions, cursorBrush = SolidColor(HarborColors.Accent),
            modifier = Modifier.fillMaxWidth().focusRequester(focus).focusProperties { canFocus = editing }.onFocusChanged {
                if (it.hasFocus) heldFocus = true
                else if (heldFocus) { heldFocus = false; editing = false }
            })
        if (!editing) Box(Modifier.matchParentSize().clickable { editing = true })
    }
}

/** shared.tsx empty states: dashed 16 px frame, 64 px vertical space and centred copy. */
@Composable
internal fun LibraryEmpty(title: String, body: String, icon: ImageVector, listStyle: Boolean = false, action: (@Composable () -> Unit)? = null) {
    val edge = HarborColors.EdgeSoft
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).drawBehind {
        drawRoundRect(edge, cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx()),
            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()))))
    }.padding(horizontal = 32.dp, vertical = if (listStyle) 80.dp else 64.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (listStyle) 16.dp else 12.dp)) {
        if (listStyle) Box(Modifier.size(56.dp).clip(CircleShape).background(HarborColors.Elevated.copy(alpha = 0.6f))
            .border(1.dp, HarborColors.EdgeSoft.copy(alpha = 0.6f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(24.dp))
        } else Icon(icon, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(28.dp))
        Text(title, color = HarborColors.Ink, fontSize = if (listStyle) 20.sp else 16.sp, fontWeight = if (listStyle) FontWeight.Medium else FontWeight.SemiBold,
            fontFamily = if (listStyle) HarborFonts.display(HarborDisplay.settings.fontPair) else null, textAlign = TextAlign.Center)
        Text(body, color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 448.dp))
        action?.invoke()
    }
}

/** shared.tsx filtered-empty frame, also used by local-tab.tsx. */
@Composable
internal fun LibraryNoMatches(body: String? = null) {
    val edge = HarborColors.EdgeSoft
    Column(Modifier.fillMaxWidth().drawBehind {
        drawRoundRect(edge, cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx()),
            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()))))
    }.padding(horizontal = 24.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("No matches for these filters.", color = HarborColors.InkMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
        if (body != null) Text(body, color = HarborColors.InkSubtle, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

/** index.css harbor-skel: 1.5 s highlight sweep, rather than an unrelated progress spinner. */
@Composable
internal fun LibrarySkeleton(modifier: Modifier) {
    val sweep = remember { androidx.compose.animation.core.Animatable(-1f) }
    LaunchedEffect(Unit) {
        sweep.animateTo(1f, androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(1500, easing = androidx.compose.animation.core.CubicBezierEasing(0.42f, 0f, 0.58f, 1f))))
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated.copy(alpha = 0.3f)).drawWithContent {
        drawContent()
        val x = sweep.value * size.width
        drawRect(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.07f), Color.Transparent),
            start = androidx.compose.ui.geometry.Offset(x, 0f), end = androidx.compose.ui.geometry.Offset(x + size.width, size.height * 0.17f)))
    })
}

internal fun libraryTime(value: String?): Long = value?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L

// shared.tsx bucketFor: rolling day/week/month windows, followed by calendar years.
internal fun libraryDateBucket(time: Long, now: Long = System.currentTimeMillis()): String {
    if (time <= 0) return "No date"
    val days = (now - time) / 86_400_000.0
    return when {
        days < 1 -> "Today"
        days < 7 -> "This week"
        days < 30 -> "This month"
        else -> java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()).year.toString()
    }
}
