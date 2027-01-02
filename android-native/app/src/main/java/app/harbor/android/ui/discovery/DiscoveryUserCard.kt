@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui.discovery

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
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
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.Success
import app.harbor.android.ui.profile.settings.settingsCountries
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import app.harbor.android.ui.theme.solid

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

    PersonCard(
        user = user,
        summary = cachedSummary,
        loading = cachedSummary == null && !failed,
        failed = failed && cachedSummary == null,
        error = error,
        onOpen = onOpen,
        modifier = modifier,
    ) { FriendButton(relationship, busy, signedIn, ::act) }
}

/** Add, Requested, Accept or Friends. */
@Composable
private fun FriendButton(relationship: String, busy: Boolean, signedIn: Boolean, onClick: () -> Unit) {
    if (relationship == "blocked") return
    val friends = relationship == "friends"
    val ink = when (relationship) {
        "friends" -> Success
        "outgoing" -> HarborColors.InkMuted
        else -> HarborColors.OnSolid
    }
    Row(
        Modifier.height(34.dp).alpha(if (!signedIn && !friends) 0.45f else 1f).solid(CircleShape, if (friends) Success.copy(alpha = 0.16f) else if (relationship == "outgoing") HarborColors.Tint.copy(alpha = 0.141f) else HarborColors.Solid)
            .clickable(enabled = signedIn && !busy && !friends, onClick = onClick).padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (busy) CircularProgressIndicator(strokeWidth = 1.8.dp, color = ink, modifier = Modifier.size(14.dp))
        else Icon(
            when (relationship) { "friends" -> Icons.Rounded.Check; "outgoing" -> Icons.Rounded.PersonRemove; else -> Icons.Rounded.PersonAdd },
            null, tint = ink, modifier = Modifier.size(15.dp),
        )
        Text(
            when (relationship) { "friends" -> "Friends"; "outgoing" -> "Requested"; "incoming" -> "Accept"; else -> "Add" },
            color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        )
    }
}

/**
 * PC's profile card (profile-card-panel.tsx) in a list's size: their picture, name and place beside
 * the friend button, their line, then their numbers. It keeps the owner's card colours, and their
 * banner lies behind it, darkened so the words stay readable.
 */
@Composable
private fun PersonCard(
    user: DiscoveredUser,
    summary: DiscoveryCardSummary?,
    loading: Boolean,
    failed: Boolean,
    error: String?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit,
) {
    val theme = if (summary?.cardFrom != null && summary.cardTo != null) Brush.linearGradient(listOf(Color(summary.cardFrom), Color(summary.cardTo))) else null
    val banner = summary?.bannerUrl
    val painted = theme != null || banner != null
    val muted = if (painted) Color(0xCCFFFFFF) else HarborColors.InkMuted
    val nameColor = summary?.cardNameColor?.let { Color(it) } ?: if (painted) Color.White else HarborColors.Ink
    val handleColor = summary?.cardHandleColor?.let { Color(it) } ?: muted
    val bioColor = summary?.cardBioColor?.let { Color(it) } ?: muted
    val name = summary?.alias ?: user.displayName
    val bio = remember(summary?.slogan, summary?.description) {
        summary?.slogan?.trim()?.takeIf { it.isNotEmpty() }
            ?: summary?.description?.let(::plainBio)
    }
    val country = summary?.location?.let { code -> CountryLookup[code.uppercase()]?.let { app.harbor.android.i18n.I18n.country(code.uppercase(), it) } ?: code }?.takeIf { it.isNotBlank() }
    // Offline is most people, and the grey dot says it.
    val place = listOfNotNull(presenceLabel(summary?.presence), country).joinToString(" \u00B7 ") { I18n.tr(it) }.takeIf { it.isNotEmpty() }
    val joined = if (summary?.showJoinDate ?: user.showJoinDate) joinedMonth(summary?.memberSince ?: user.memberSince) else null
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier.fillMaxWidth().clip(shape).then(if (theme != null) Modifier.background(theme) else Modifier.background(HarborColors.Surface))
            .border(1.dp, if (painted) Color(0x26FFFFFF) else HarborColors.EdgeSoft, shape).clickable(onClick = onOpen),
    ) {
        if (banner != null) AsyncImage(banner, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        if (painted) Box(Modifier.matchParentSize().background(Brush.verticalGradient(if (banner != null) listOf(Color(0x80000000), Color(0xCC000000)) else listOf(Color(0x40000000), Color(0x73000000)))))
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DiscoveryAvatar(HarborProfile.image(summary?.avatarUrl ?: user.avatarUrl), name, 52.dp, if (loading) null else summary?.presence ?: "offline")
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(AnnotatedString(name), color = nameColor, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (summary?.verified ?: user.verified) Icon(Icons.Rounded.Verified, "Verified", tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
                    }
                    Text(AnnotatedString("@" + (summary?.handle ?: user.handle)), color = handleColor, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (place != null) Text(place, color = muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                action()
            }
            when {
                loading -> Box(Modifier.fillMaxWidth(0.7f).height(11.dp).glass(CircleShape, HarborColors.Raised))
                bio != null -> Text(AnnotatedString(bio), color = bioColor, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                failed -> Text("Preview unavailable. Click to open profile.", color = HarborColors.InkSubtle, fontSize = 12.sp)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                user.match?.takeIf { it.score != null }?.let { MutualMatchLabel(it) }
                Fact(Icons.Rounded.Star, if (user.ratingCount == 1) "1 rating" else "${user.ratingCount} ratings", muted)
                if (user.hasCanvas) Fact(Icons.Rounded.Palette, "Custom profile", muted)
                if (joined != null) Fact(Icons.Rounded.CalendarMonth, joined, muted)
            }
            error?.let { Text(it, color = DiscoveryDanger, fontSize = 12.sp, lineHeight = 16.sp) }
        }
    }
}

@Composable
private fun Fact(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, null, tint = color, modifier = Modifier.size(13.dp))
        Text(text, color = color, fontSize = 12.sp, maxLines = 1)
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
            .glass(CircleShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.4f))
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
                .glass(CircleShape, HarborColors.Raised),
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
                    .glass(CircleShape, HarborColors.Elevated)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(discoveryPresenceColor(presence)),
            )
        }
    }
}

private fun presenceLabel(presence: String?): String? = when (presence) {
    "online" -> "Online"
    "away" -> "Away"
    "dnd" -> "Do not disturb"
    else -> null
}

private val pictures = Regex("""\[(img|video|youtube)[^\]]*].*?\[/\1]""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val markup = Regex("""<[^>]*>|\[/?[a-zA-Z*]+(=[^\]]*)?]""")

/** A profile's description as one plain line: without its HTML or BBCode, or the addresses of its pictures. */
internal fun plainBio(text: String): String? =
    text.replace(pictures, " ").replace(markup, " ").replace(Regex("\\s+"), " ").trim().takeIf { it.isNotEmpty() }

private fun discoveryPresenceColor(presence: String): Color = when (presence) {
    "online" -> Success
    "away" -> Color(0xFFE3B85E)
    "dnd" -> DiscoveryDanger
    else -> Color(0xFF6E7681)
}

private fun joinedMonth(iso: String?): String? =
    iso?.take(10)
        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        ?.let { it.format(DateTimeFormatter.ofPattern("MMM yyyy", app.harbor.android.i18n.I18n.locale)) }
