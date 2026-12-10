@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui.discovery

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.HarborPeople
import app.harbor.android.data.HarborProfile
import app.harbor.android.data.ProfileAccount
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.Success
import app.harbor.android.ui.profile.settings.settingsCountries
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DiscoveryDanger = Color(0xFFE5534B)
private val CountryLookup by lazy { settingsCountries.toMap() }

/**
 * Mirrors Harbor PC:
 * - src/views/user-discovery/user-card.tsx
 * - src/views/profile/profile-card-panel.tsx
 * - src/components/ratings/mutual-match-badge.tsx
 */
@Composable
fun DiscoveryUserCard(
    repository: Repository,
    user: DiscoveredUser,
    friend: Boolean,
    signedIn: Boolean,
    viewerId: String?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val actor = remember(repository, viewerId, repository.loadedProfileId) { ProfileAccount(repository) }
    val cachedSummary = DiscoveryProfileCache.getSummary(viewerId, user.handle)
    var failed by remember(viewerId, user.handle) { mutableStateOf(false) }

    LaunchedEffect(viewerId, user.handle) {
        failed = false
        try {
            val loaded = DiscoveryProfileCache.loadSummary(viewerId, user.handle, actor)
            if (loaded == null) failed = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }

    val syncedStatus = DiscoveryProfileCache.getFriendStatus(viewerId, user.handle)
    val initialStatus = syncedStatus ?: cachedSummary?.friendStatus ?: if (friend) "friends" else user.friendStatus
    var relationship by remember(viewerId, user.handle, initialStatus) { mutableStateOf(initialStatus) }
    var busy by remember(viewerId, user.handle) { mutableStateOf(false) }
    var error by remember(viewerId, user.handle) { mutableStateOf<String?>(null) }

    fun act() {
        if (busy || !signedIn || relationship == "friends" || relationship == "blocked") return
        busy = true
        error = null
        scope.launch {
            try {
                val next = actor.write { token ->
                    when (relationship) {
                        "outgoing" -> {
                            HarborPeople.removeFriend(user.handle, token)
                            "none"
                        }
                        "incoming" -> {
                            val edgeId = cachedSummary?.friendEdgeId ?: user.friendEdgeId
                                ?: error("Open the profile to accept this request.")
                            HarborPeople.accept(edgeId, token)
                            "friends"
                        }
                        else -> {
                            HarborPeople.requestFriend(user.handle, token)
                            val updated = runCatching { HarborProfile.summary(user.handle, token).friendStatus }.getOrNull()
                            when (updated) {
                                "friends" -> "friends"
                                "incoming" -> "incoming"
                                else -> "outgoing"
                            }
                        }
                    }
                }
                relationship = next
                DiscoveryProfileCache.publishFriendStatus(viewerId, user.handle, next)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Could not update friendship."
            } finally {
                busy = false
            }
        }
    }

    DiscoveryProfileCardPanel(
        user = user,
        summary = cachedSummary,
        loading = cachedSummary == null && !failed,
        failed = failed && cachedSummary == null,
        onOpen = onOpen,
        modifier = modifier,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Rounded.Star,
                        contentDescription = null,
                        tint = HarborColors.InkMuted,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        if (user.ratingCount == 1) "1 rating" else "${user.ratingCount} ratings",
                        color = HarborColors.InkMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val buttonEnabled = signedIn && !busy && relationship != "friends" && relationship != "blocked"
                val buttonBg = if (relationship == "friends") Success.copy(alpha = 0.12f) else HarborColors.Elevated
                val buttonFg = when (relationship) {
                    "friends" -> Success
                    "outgoing" -> HarborColors.InkMuted
                    else -> HarborColors.Ink
                }
                val buttonLabel = when {
                    relationship == "friends" -> "Friends"
                    relationship == "outgoing" -> "Requested"
                    busy -> "Sending..."
                    relationship == "incoming" -> "Accept request"
                    else -> "Add"
                }

                Row(
                    Modifier
                        .height(36.dp)
                        .alpha(if (!signedIn && relationship != "friends") 0.55f else 1f)
                        .clip(CircleShape)
                        .background(buttonBg)
                        .clickable(enabled = buttonEnabled) { act() }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            strokeWidth = 1.8.dp,
                            color = buttonFg,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        Icon(
                            imageVector = when (relationship) {
                                "friends" -> Icons.Rounded.Check
                                "outgoing" -> Icons.Rounded.PersonRemove
                                else -> Icons.Rounded.PersonAdd
                            },
                            contentDescription = null,
                            tint = buttonFg,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Text(buttonLabel, color = buttonFg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            user.match?.takeIf { it.score != null }?.let { match ->
                MutualMatchLabel(match = match)
            }

            if (user.hasCanvas) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Rounded.Palette,
                        contentDescription = null,
                        tint = HarborColors.InkSubtle,
                        modifier = Modifier.size(13.dp),
                    )
                    Text("Custom profile", color = HarborColors.InkSubtle, fontSize = 12.sp)
                }
            }

            error?.let { message ->
                Text(message, color = DiscoveryDanger, fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
    }
}

/**
 * Mirrors Harbor PC: src/views/profile/profile-card-panel.tsx.
 * 88dp banner, overlapping 60dp avatar with presence dot, display name + verified check,
 * @handle, presence + location, bio under hairline, join date, and footer.
 */
@Composable
private fun DiscoveryProfileCardPanel(
    user: DiscoveredUser,
    summary: DiscoveryCardSummary?,
    loading: Boolean,
    failed: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    footer: @Composable () -> Unit,
) {
    val accent = summary?.cardAccent?.let { Color(it) } ?: HarborColors.Accent
    val cardBrush = if (summary?.cardFrom != null && summary.cardTo != null) {
        Brush.linearGradient(listOf(Color(summary.cardFrom), Color(summary.cardTo)))
    } else {
        null
    }
    val nameColor = summary?.cardNameColor?.let { Color(it) } ?: HarborColors.Ink
    val handleColor = summary?.cardHandleColor?.let { Color(it) } ?: HarborColors.InkSubtle
    val bioColor = summary?.cardBioColor?.let { Color(it) } ?: HarborColors.InkMuted

    val alias = summary?.alias ?: user.displayName
    val handle = summary?.handle ?: user.handle
    val avatar = HarborProfile.image(summary?.avatarUrl ?: user.avatarUrl)
    val verified = summary?.verified ?: user.verified
    val presence = summary?.presence ?: "offline"
    val memberSince = summary?.memberSince ?: user.memberSince
    val showJoinDate = summary?.showJoinDate ?: user.showJoinDate
    val bio = remember(summary?.slogan, summary?.description) {
        summary?.slogan?.trim()?.takeIf { it.isNotEmpty() }
            ?: summary?.description
                ?.replace(Regex("<[^>]*>"), " ")
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
    }
    val locationName = summary?.location?.let { code -> CountryLookup[code.uppercase()] ?: code }

    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (cardBrush != null) Modifier.background(cardBrush) else Modifier.background(HarborColors.Elevated))
            .border(1.dp, if (cardBrush != null) Color(0x30FFFFFF) else HarborColors.EdgeSoft, shape),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpen),
        ) {
            // 88dp banner (or radial accent glow when no banner is set).
            Box(Modifier.fillMaxWidth().height(88.dp)) {
                val banner = summary?.bannerUrl
                if (banner != null) {
                    AsyncImage(
                        model = banner,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(accent.copy(alpha = 0.32f), Color.Transparent),
                                    center = Offset.Zero,
                                    radius = 700f,
                                ),
                            ),
                    )
                }
            }

            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                // Avatar pulled up 32dp over the banner (PC -mt-8 mb-3).
                Box(
                    Modifier
                        .pullUp(32.dp)
                        .padding(bottom = 12.dp)
                        .clip(CircleShape)
                        .background(HarborColors.Elevated)
                        .padding(3.dp),
                ) {
                    DiscoveryAvatar(
                        url = avatar,
                        name = alias,
                        size = 60.dp,
                        presence = if (loading) null else presence,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        alias,
                        color = nameColor,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (verified) {
                        Icon(
                            Icons.Rounded.Verified,
                            contentDescription = "Verified",
                            tint = HarborColors.Accent,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                Text(
                    "@$handle",
                    color = handleColor,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )

                if (loading) {
                    val pulse = rememberInfiniteTransition(label = "card-skeleton")
                    val alpha by pulse.animateFloat(
                        initialValue = 0.45f,
                        targetValue = 0.9f,
                        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
                        label = "pulse",
                    )
                    Column(
                        Modifier.padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier
                                .width(96.dp)
                                .height(12.dp)
                                .alpha(alpha)
                                .clip(RoundedCornerShape(4.dp))
                                .background(HarborColors.Raised),
                        )
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(12.dp)
                                .alpha(alpha)
                                .clip(RoundedCornerShape(4.dp))
                                .background(HarborColors.Raised),
                        )
                    }
                } else {
                    FlowRow(
                        modifier = Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(discoveryPresenceColor(presence)),
                            )
                            Text(
                                discoveryPresenceLabel(presence),
                                color = HarborColors.InkMuted,
                                fontSize = 11.5.sp,
                            )
                        }
                        if (!locationName.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("\u00B7", color = HarborColors.InkSubtle, fontSize = 11.5.sp)
                                Text(
                                    locationName,
                                    color = HarborColors.InkMuted,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    if (bio != null) {
                        HorizontalDivider(
                            modifier = Modifier.padding(top = 12.dp, bottom = 12.dp),
                            color = HarborColors.EdgeSoft.copy(alpha = 0.6f),
                        )
                        Text(
                            bio,
                            color = bioColor,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (showJoinDate) {
                        formatJoinedHarbor(memberSince)?.let { joined ->
                            Text(
                                joined,
                                color = HarborColors.InkSubtle,
                                fontSize = 10.5.sp,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                    }

                    if (failed) {
                        Text(
                            "Preview unavailable. Click to open profile.",
                            color = HarborColors.InkSubtle,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = HarborColors.EdgeSoft)
        Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            footer()
        }
    }
}

/**
 * Mirrors Harbor PC: src/components/ratings/mutual-match-badge.tsx (MutualMatchLabel)
 * and src/lib/social/mutual-score.ts (mutualScoreTone).
 */
@Composable
fun MutualMatchLabel(match: MutualMatch, modifier: Modifier = Modifier) {
    val score = match.score ?: return
    val tone = when {
        score < 40 -> Color(0xFFF87171) // red-400
        score < 60 -> Color(0xFFFB923C) // orange-400
        score < 75 -> Color(0xFFFACC15) // yellow-400
        score < 90 -> Color(0xFFA3E635) // lime-400
        else -> Color(0xFF34D399) // emerald-400
    }
    Box(
        modifier
            .clip(CircleShape)
            .background(HarborColors.Canvas.copy(alpha = 0.4f))
            .border(1.dp, tone.copy(alpha = 0.4f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            "$score% match",
            color = tone,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun DiscoveryAvatar(url: String?, name: String, size: Dp, presence: String?) {
    val fallback = painterResource(R.drawable.stremio_default_avatar)
    Box {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(HarborColors.Raised),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = url,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                fallback = fallback,
                error = fallback,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (presence != null) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(size / 3.6f)
                    .clip(CircleShape)
                    .background(HarborColors.Elevated)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(discoveryPresenceColor(presence)),
            )
        }
    }
}

private fun discoveryPresenceColor(presence: String): Color = when (presence) {
    "online" -> Success
    "away" -> Color(0xFFE3B85E)
    "dnd" -> DiscoveryDanger
    else -> Color(0xFF6E7681)
}

private fun discoveryPresenceLabel(presence: String): String = when (presence) {
    "online" -> "Online"
    "away" -> "Away"
    "dnd" -> "Do not disturb"
    else -> "Offline"
}

private fun formatJoinedHarbor(iso: String?): String? =
    iso?.take(10)
        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        ?.let { "Joined Harbor " + it.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())) }

private fun Modifier.pullUp(by: Dp): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val px = by.roundToPx()
    layout(placeable.width, (placeable.height - px).coerceAtLeast(0)) {
        placeable.place(0, -px)
    }
}
