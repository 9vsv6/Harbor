package app.harbor.android.ui

import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.CardIds
import app.harbor.android.data.Meta
import app.harbor.android.data.PosterService
import app.harbor.android.data.Repository
import app.harbor.android.data.TitlePosters
import app.harbor.android.data.Tmdb
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import coil.compose.AsyncImage
import coil.request.ImageRequest

private val DefaultLabelScrim = Brush.verticalGradient(0f to Color.Transparent, 0.55f to Color(0x99000000), 1f to Color(0xE6000000))

/** The normal automatic poster URL for [meta], ignoring any user-chosen poster override. */
@Composable
internal fun rememberDefaultPosterUrl(meta: Meta): String? {
    val local = rememberLocalCard(meta)
    val alt = CardIds.knownImdb(meta) ?: Tmdb.cachedPosterAltId(meta)
    val service = PosterService.poster(
        meta,
        HarborDisplay.rpdbKey,
        HarborDisplay.customPosters,
        landscape = false,
        language = PosterService.language(HarborDisplay.settings),
        altId = alt,
    )
    return service ?: local.poster ?: meta.poster
        ?: meta.id.substringBefore(':').takeIf { it.startsWith("tt") }
            ?.let { "https://images.metahub.space/poster/medium/$it/img" }
}

/** Phone and tablet poster picker dialog (PC context-menu/poster-picker.tsx). */
@Composable
internal fun PosterPickerDialog(repository: Repository, meta: Meta, onClose: () -> Unit) {
    if (repository.activeKidConfig() != null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val tmdbKey by repository.tmdbKey.collectAsState()
    val settings by repository.settings.collectAsState()
    val titlePosters by repository.titlePosters.collectAsState()
    val knownAlt = CardIds.knownImdb(meta) ?: Tmdb.cachedPosterAltId(meta)
    var load by remember(meta.id, tmdbKey) { mutableStateOf<TitlePosters.PosterPickerLoad?>(null) }
    val hasKey = !tmdbKey.isNullOrBlank()
    LaunchedEffect(meta.id, tmdbKey, settings.imageLanguage, settings.metadataLanguage, settings.appLanguage) {
        val key = tmdbKey?.takeIf { it.isNotBlank() } ?: run { load = null; return@LaunchedEffect }
        load = null
        val saved = TitlePosters.resolvePath(repository.titlePosters.value, meta.id, knownAlt)
        load = Tmdb.pickerPosters(key, meta, settings, currentPath = saved)
    }
    val loaded = load as? TitlePosters.PosterPickerLoad.Loaded
    val aliases = loaded?.aliases.orEmpty()
    val currentPath = TitlePosters.resolvePath(titlePosters, meta.id, aliases.firstOrNull() ?: knownAlt)
    val screenH = LocalConfiguration.current.screenHeightDp.dp

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.widthIn(max = 620.dp).fillMaxWidth().heightIn(max = screenH * 0.85f)
                    .glassWindow(RoundedCornerShape(24.dp), HarborColors.Surface, HarborColors.EdgeSoft)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Change poster", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        NameText(meta.name, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(
                        Modifier.size(36.dp).glass(CircleShape, HarborColors.Elevated)
                            .clickable(onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, "Close", tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                    }
                }
                HorizontalDivider(color = HarborColors.EdgeSoft)
                when {
                    !hasKey -> PosterMessage("Add a TMDB key in Settings to change posters.")
                    load == null -> Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.5.dp)
                    }
                    load is TitlePosters.PosterPickerLoad.NoMatch -> PosterMessage("No TMDB match found for this title.")
                    load is TitlePosters.PosterPickerLoad.Error -> PosterMessage("Could not load posters from TMDB.")
                    loaded != null && loaded.posters.isEmpty() -> PosterMessage("No posters available on TMDB.")
                    loaded != null -> {
                        val defaultPreview = rememberDefaultPosterUrl(meta)
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 104.dp),
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            item(key = "default") {
                                PosterGridTile(
                                    imageUrl = defaultPreview,
                                    meta = meta,
                                    selected = currentPath == null,
                                    label = "Default",
                                ) {
                                    repository.setTitlePoster(meta.id, null, aliases)
                                    onClose()
                                }
                            }
                            items(loaded.posters, key = { it.filePath }) { option ->
                                PosterGridTile(
                                    imageUrl = option.previewUrl,
                                    meta = meta,
                                    selected = currentPath == option.filePath,
                                    label = null,
                                ) {
                                    repository.setTitlePoster(meta.id, option.filePath, aliases)
                                    onClose()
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
private fun PosterMessage(text: String) {
    Text(
        text,
        color = HarborColors.InkMuted,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
    )
}

@Composable
private fun PosterGridTile(
    imageUrl: String?,
    meta: Meta,
    selected: Boolean,
    label: String?,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(12.dp)
    val request = remember(imageUrl) {
        imageUrl?.let {
            ImageRequest.Builder(context)
                .data(it)
                .size(Perf.posterWidthPx, (Perf.posterWidthPx * 1.5f).toInt())
                .build()
        }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(2f / 3f).glass(shape, HarborColors.Elevated)
            .then(
                if (selected) Modifier.border(2.dp, HarborColors.Accent, shape)
                else Modifier.border(1.dp, HarborColors.EdgeSoft, shape),
            )
            .semantics { this.selected = selected }
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = label ?: meta.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    if (meta.type == "movie") Icons.Outlined.Movie else Icons.Outlined.Tv,
                    null,
                    tint = HarborColors.InkSubtle,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        if (label != null) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(DefaultLabelScrim)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        if (selected) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(7.dp).size(24.dp).clip(CircleShape)
                    .background(HarborColors.Accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Check, null, tint = HarborColors.OnAccent, modifier = Modifier.size(15.dp))
            }
        }
    }
}
