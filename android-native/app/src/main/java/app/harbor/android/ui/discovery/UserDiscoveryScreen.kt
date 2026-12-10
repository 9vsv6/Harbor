package app.harbor.android.ui.discovery

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text
import app.harbor.android.ui.FillDialogWindow
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts

private val ErrorRed = Color(0xFFE5534B)

/**
 * Full-screen Discover people route.
 * Mirrors Harbor PC: src/views/user-discovery.tsx.
 */
@Composable
fun UserDiscoveryScreen(
    repository: Repository,
    onBack: () -> Unit,
    onOpenProfile: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    Box(
        Modifier
            .fillMaxSize()
            .background(HarborColors.Canvas)
            .systemBarsPadding()
            .displayCutoutPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 960.dp)
                .fillMaxSize(),
        ) {
            UserDiscoveryContent(
                repository = repository,
                showHeader = true,
                onClose = onBack,
                onOpenProfile = onOpenProfile,
            )
        }
    }
}

/**
 * Modal overlay wrapper so Profile (which itself runs in a Dialog window) can open
 * Discover people cleanly on top, mirroring src/components/user-discovery-host.tsx.
 */
@Composable
fun UserDiscoveryOverlay(
    repository: Repository,
    onOpenProfile: (String) -> Unit,
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        FillDialogWindow(underSystemBars = true)
        UserDiscoveryScreen(
            repository = repository,
            onBack = onClose,
            onOpenProfile = { handle ->
                onClose()
                onOpenProfile(handle)
            },
        )
    }
}

/**
 * Reusable Discover people content used by both UserDiscoveryScreen and SocialScreen's People tab.
 * Mirrors Harbor PC: src/views/user-discovery.tsx.
 */
@Composable
fun UserDiscoveryContent(
    repository: Repository,
    showHeader: Boolean,
    onClose: (() -> Unit)?,
    onOpenProfile: (String) -> Unit,
) {
    val harbor by repository.accounts.harbor.collectAsState()
    val viewerId = harbor?.user?.id
    val signedIn = harbor != null
    var options by remember { mutableStateOf(DiscoveryOptions()) }
    var seed by remember { mutableStateOf(newDiscoverySeed()) }
    val d = rememberUserDiscovery(repository, options, seed, viewerId)

    fun clearFilters() {
        options = DiscoveryOptions()
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = when {
            maxWidth >= 900.dp -> 3
            maxWidth >= 600.dp -> 2
            else -> 1
        }
        val horizontalPadding = if (showHeader) 24.dp else 16.dp

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                top = if (showHeader) 16.dp else 0.dp,
                bottom = 120.dp,
            ),
        ) {
            if (showHeader) {
                item(key = "header") {
                    Box(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(end = 40.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Groups,
                                    contentDescription = null,
                                    tint = HarborColors.InkSubtle,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    "COMMUNITY",
                                    color = HarborColors.InkSubtle,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 2.2.sp,
                                )
                            }
                            Text(
                                "Discover people",
                                color = HarborColors.Ink,
                                fontSize = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600) 30.sp else 24.sp,
                                fontWeight = FontWeight.Medium,
                                fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            Text(
                                "Explore Harbor profiles, find new friends, and discover what they rate.",
                                color = HarborColors.InkMuted,
                                fontSize = 14.sp,
                                lineHeight = 22.sp,
                                modifier = Modifier.padding(top = 10.dp).widthIn(max = 576.dp),
                            )
                        }
                        if (onClose != null) {
                            IconButton(
                                onClick = onClose,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(32.dp)
                                    .clip(CircleShape),
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Close",
                                    tint = HarborColors.InkMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "controls") {
                DiscoveryControls(
                    options = options,
                    onChange = { options = it },
                    onRefresh = { seed = newDiscoverySeed() },
                    signedIn = signedIn,
                    loading = d.loading,
                )
            }

            when {
                d.shortQuery -> {
                    item(key = "short-query") {
                        Text(
                            "Enter at least 2 characters to search.",
                            color = HarborColors.InkMuted,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 56.dp),
                        )
                    }
                }
                d.loading -> {
                    item(key = "loading") {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 64.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 2.5.dp,
                                color = HarborColors.InkSubtle,
                                modifier = Modifier.size(24.dp),
                            )
                            Text("Finding people...", color = HarborColors.InkSubtle, fontSize = 14.sp)
                        }
                    }
                }
                else -> {
                    if (d.error != null) {
                        item(key = "error") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(ErrorRed.copy(alpha = 0.10f))
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    if (d.error == BACKEND_VERSION_ERROR) d.error
                                    else "Could not load people. Please try again.",
                                    color = ErrorRed,
                                    fontSize = 14.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(HarborColors.Elevated)
                                        .clickable { if (d.users.isNotEmpty()) d.loadMore() else d.reload() }
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                ) {
                                    Text("Try again", color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    } else {
                        item(key = "count") {
                            Text(
                                if (d.total == 1) "1 person" else "${d.total} people",
                                color = HarborColors.InkSubtle,
                                fontSize = 12.sp,
                            )
                        }
                    }

                    if (d.users.isNotEmpty()) {
                        items(
                            items = d.users.chunked(columns),
                            key = { row -> row.joinToString(":") { "${viewerId ?: "anon"}:${it.id}" } },
                        ) { row ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                row.forEach { user ->
                                    Box(Modifier.weight(1f)) {
                                        DiscoveryUserCard(
                                            repository = repository,
                                            user = user,
                                            friend = user.handle.lowercase() in d.friends,
                                            signedIn = signedIn,
                                            viewerId = viewerId,
                                            onOpen = { onOpenProfile(user.handle) },
                                        )
                                    }
                                }
                                repeat(columns - row.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    if (d.error == null && d.users.isEmpty()) {
                        item(key = "empty") {
                            val edgeColor = HarborColors.EdgeSoft
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .drawBehind {
                                        drawRoundRect(
                                            color = edgeColor,
                                            cornerRadius = CornerRadius(16.dp.toPx()),
                                            style = Stroke(
                                                width = 1.dp.toPx(),
                                                pathEffect = PathEffect.dashPathEffect(
                                                    floatArrayOf(6.dp.toPx(), 5.dp.toPx()),
                                                ),
                                            ),
                                        )
                                    }
                                    .padding(vertical = 64.dp, horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Groups,
                                    contentDescription = null,
                                    tint = HarborColors.InkSubtle,
                                    modifier = Modifier.size(30.dp),
                                )
                                Text(
                                    "No people match these filters.",
                                    color = HarborColors.InkMuted,
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    "Clear filters",
                                    color = HarborColors.Accent,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { clearFilters() }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }

                    if (d.hasMore) {
                        item(key = "load-more") {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(
                                    Modifier
                                        .heightIn(min = 44.dp)
                                        .alpha(if (d.loadingMore) 0.6f else 1f)
                                        .clip(CircleShape)
                                        .background(HarborColors.Elevated)
                                        .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                                        .clickable(enabled = !d.loadingMore) { d.loadMore() }
                                        .padding(horizontal = 24.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (d.loadingMore) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            color = HarborColors.Ink,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                    Text(
                                        if (d.loadingMore) "Loading..." else "Load more",
                                        color = HarborColors.Ink,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
