package app.harbor.android.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.CardIds
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.data.TitlePosters
import app.harbor.android.data.Tmdb
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.rememberDefaultPosterUrl
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay

private val TvDefaultScrim = Brush.verticalGradient(0f to Color.Transparent, 0.55f to Color(0x99000000), 1f to Color(0xE6000000))

/** Big Picture poster picker dialog for TvTitleMenu: D-pad navigable grid, separate focus and activation. */
@Composable
internal fun TvPosterPickerDialog(repository: Repository, meta: Meta, onClose: () -> Unit) {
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
    val gridState = rememberLazyGridState()
    val tileFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    val posters = loaded?.posters.orEmpty()
    val hasGrid = hasKey && loaded != null && posters.isNotEmpty()
    val initialIndex = remember(loaded, currentPath) {
        currentPath?.let { path -> posters.indexOfFirst { it.filePath == path }.takeIf { it >= 0 }?.plus(1) } ?: 0
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.82f)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.width(if (hasGrid) u(620f) else u(340f)).heightIn(max = u(450f))
                    .clip(RoundedCornerShape(u(12f))).background(Panel).padding(u(20f)),
                verticalArrangement = Arrangement.spacedBy(u(12f)),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(u(2f))) {
                    Text(
                        "Change poster",
                        color = HarborColors.Ink,
                        fontSize = s(16f),
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.3).sp,
                        fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                        maxLines = 1,
                    )
                    NameText(
                        meta.name,
                        color = HarborColors.InkMuted,
                        fontSize = s(10f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                when {
                    !hasKey -> TvPosterMessage("Add a TMDB key in Settings to change posters.")
                    load == null -> Box(Modifier.fillMaxWidth().padding(vertical = u(28f)), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.5.dp, modifier = Modifier.size(u(24f)))
                    }
                    load is TitlePosters.PosterPickerLoad.NoMatch -> TvPosterMessage("No TMDB match found for this title.")
                    load is TitlePosters.PosterPickerLoad.Error -> TvPosterMessage("Could not load posters from TMDB.")
                    posters.isEmpty() -> TvPosterMessage("No posters available on TMDB.")
                    else -> {
                        val defaultPreview = rememberDefaultPosterUrl(meta)
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(5),
                            state = gridState,
                            contentPadding = PaddingValues(u(8f)),
                            horizontalArrangement = Arrangement.spacedBy(u(10f)),
                            verticalArrangement = Arrangement.spacedBy(u(10f)),
                            modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                        ) {
                            item(key = "default") {
                                TvPosterOptionTile(
                                    imageUrl = defaultPreview,
                                    meta = meta,
                                    selected = currentPath == null,
                                    label = "Default",
                                    focusRequester = if (initialIndex == 0) tileFocus else null,
                                ) {
                                    repository.setTitlePoster(meta.id, null, aliases)
                                    onClose()
                                }
                            }
                            itemsIndexed(posters, key = { _, option -> option.filePath }) { idx, option ->
                                TvPosterOptionTile(
                                    imageUrl = option.previewUrl,
                                    meta = meta,
                                    selected = currentPath == option.filePath,
                                    label = null,
                                    focusRequester = if (initialIndex == idx + 1) tileFocus else null,
                                ) {
                                    repository.setTitlePoster(meta.id, option.filePath, aliases)
                                    onClose()
                                }
                            }
                        }
                    }
                }
                PickerRow(Modifier.focusRequester(closeFocus), "Close", null, picked = false, centered = true, onClick = onClose)
            }
        }
    }

    LaunchedEffect(hasGrid, loaded) {
        if (hasGrid) {
            if (initialIndex > 0) gridState.scrollToItem(initialIndex)
            repeat(15) {
                delay(40)
                if (runCatching { tileFocus.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        } else {
            repeat(15) {
                delay(40)
                if (runCatching { closeFocus.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
    }
}

@Composable
private fun TvPosterMessage(text: String) {
    Text(
        text,
        color = HarborColors.InkMuted,
        fontSize = s(10.5f),
        lineHeight = s(15f),
        modifier = Modifier.fillMaxWidth().padding(vertical = u(10f)),
    )
}

@Composable
private fun TvPosterOptionTile(
    imageUrl: String?,
    meta: Meta,
    selected: Boolean,
    label: String?,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val radius = u(6f)
    val shape = RoundedCornerShape(radius)
    val request = remember(imageUrl) {
        imageUrl?.let {
            ImageRequest.Builder(context)
                .data(it)
                .size(Perf.posterWidthPx, (Perf.posterWidthPx * 1.5f).toInt())
                .build()
        }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(2f / 3f)
            .bpFocus(focused, radius)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clip(shape)
            .background(HarborColors.Elevated)
            .then(if (selected) Modifier.border(2.dp, HarborColors.Accent, shape) else Modifier)
            .semantics { this.selected = selected }
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick),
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
                    modifier = Modifier.size(u(18f)),
                )
            }
        }
        if (label != null) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(TvDefaultScrim)
                    .padding(horizontal = u(5f), vertical = u(5f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = Color.White, fontSize = s(9f), fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        if (selected) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(u(5f)).size(u(16f)).clip(CircleShape)
                    .background(HarborColors.Accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Check, null, tint = HarborColors.Canvas, modifier = Modifier.size(u(11f)))
            }
        }
    }
}
