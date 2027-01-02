package app.harbor.android.ui.profile

import app.harbor.android.ui.theme.DropdownMenu
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import app.harbor.android.data.HarborProfile
import app.harbor.android.data.ProfileAccount
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import coil.compose.AsyncImage
import java.util.Locale
import app.harbor.android.ui.theme.solid

internal const val HeroBadgeBase = "https://harborcommunity.site/themes/api/images/badges"

// Lucide paths from PC profile-hero.tsx; keep the 24px viewport and round 2px strokes.
internal object HeroIcons {
    private fun outline(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString(path).toNodes(), fill = null, stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()
    val ImagePlus = outline("ImagePlus", "M16 5h6 M19 2v6 M21 11v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h6 M21 15l-5-5L5 21 M9 8a1 1 0 1 1-2 0 1 1 0 0 1 2 0")
    val Activity = outline("Activity", "M22 12h-4l-3 9L9 3l-3 9H2")
    val Share = outline("Share2", "M21 5a3 3 0 1 1-6 0 3 3 0 0 1 6 0 M9 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0 M21 19a3 3 0 1 1-6 0 3 3 0 0 1 6 0 M8.59 13.51l6.83 3.98 M15.41 6.51l-6.82 3.98")
    val Settings = outline("Settings2", "M20 7h-9 M14 17H5 M9 7a2 2 0 1 1-4 0 2 2 0 0 1 4 0 M19 17a2 2 0 1 1-4 0 2 2 0 0 1 4 0")
    val Message = outline("MessageCircle", "M21 11.5a8.38 8.38 0 0 1-.9 3.8 8.5 8.5 0 0 1-7.6 4.7 8.38 8.38 0 0 1-3.8-.9L3 21l1.9-5.7a8.38 8.38 0 0 1-.9-3.8 8.5 8.5 0 0 1 4.7-7.6 8.38 8.38 0 0 1 3.8-.9h.5a8.48 8.48 0 0 1 8 8v.5z")
    val Lock = outline("LockKeyhole", "M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z M7 11V7a5 5 0 0 1 10 0v4 M12 15v3")
    val UserPlus = outline("UserPlus", "M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2 M13 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0 M20 8v6 M23 11h-6")
    val UserMinus = outline("UserMinus", "M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2 M13 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0 M22 11h-6")
    val UserCheck = outline("UserCheck", "M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2 M13 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0 M16 11l2 2 4-4")
    val Check = outline("Check", "M20 6 9 17l-5-5")
    val Loader = outline("Loader2", "M12 3a9 9 0 1 0 9 9")
    val Send = outline("Send", "m22 2-7 20-4-9-9-4 20-7z M22 2 11 13")
}

/** Tailwind animate-spin: one complete turn per second at a constant speed. */
@Composable
internal fun HeroSpinner(color: Color, size: Dp = 18.dp) {
    val transition = rememberInfiniteTransition(label = "hero spinner")
    val rotation by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "hero spinner turn")
    Icon(HeroIcons.Loader, null, tint = color, modifier = Modifier.size(size).graphicsLayer { rotationZ = rotation })
}

internal fun heroCompactNumber(value: Int): String = if (value >= 1000)
    String.format(Locale.US, if (value >= 10000) "%.0fk" else "%.1fk", value / 1000.0) else value.toString()

internal fun heroPresenceColor(p: HarborProfile.Summary): Color = when {
    !p.isOwner -> if (p.online) ProfileGreen else HarborColors.InkSubtle
    p.resolvedPresence == "online" -> ProfileGreen
    p.resolvedPresence == "away" -> HarborColors.Accent
    p.resolvedPresence == "dnd" -> ProfileDanger
    else -> HarborColors.InkSubtle
}

/** PC profile-bits.tsx Avatar; confined to the hero to preserve shared/TV avatars. */
@Composable
internal fun HeroAvatar(p: HarborProfile.Summary) {
    var failed by remember(p.avatarUrl) { mutableStateOf(false) }
    Box(Modifier.size(124.dp)) {
        Box(Modifier.fillMaxSize().glass(CircleShape, HarborColors.Elevated)
            .border(2.dp, HarborColors.EdgeSoft, CircleShape), contentAlignment = Alignment.Center) {
            if (!failed && !p.avatarUrl.isNullOrBlank()) AsyncImage(HarborProfile.image(p.avatarUrl), p.alias,
                onError = { failed = true }, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text(p.alias.trim().take(1).uppercase(Locale.getDefault()), color = HarborColors.InkMuted,
                fontSize = 52.sp, fontWeight = FontWeight.Medium, fontFamily = HarborFonts.display(HarborDisplay.fontPair))
        }
        Box(Modifier.align(Alignment.BottomEnd).size(31.28.dp)
            .border(2.dp, HarborColors.Canvas, CircleShape).padding(2.dp).clip(CircleShape).background(heroPresenceColor(p)))
    }
}

@Composable
internal fun HeroBadgeImage(name: String, url: String?) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var expanded by remember { mutableStateOf(false) }
    val opacity by animateFloatAsState(if (expanded || hovered) 1f else 0f, tween(150), label = "hero badge tooltip")
    Box {
        AsyncImage(url, name, contentScale = ContentScale.Fit, modifier = Modifier.size(22.dp)
            .hoverable(interaction).clickable(interactionSource = interaction, indication = null) { expanded = !expanded })
        if (expanded || opacity > 0f) Popup(popupPositionProvider = heroAbovePopup(6.dp, centered = true),
            onDismissRequest = { expanded = false }, properties = PopupProperties(focusable = expanded)) {
            Text(name, color = HarborColors.Ink, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.alpha(opacity).shadow(8.dp, RoundedCornerShape(6.dp)).glassWindow(RoundedCornerShape(6.dp), HarborColors.Elevated, HarborColors.EdgeSoft).padding(horizontal = 8.dp, vertical = 4.dp))
        }
    }
}

/** PC profile-hero.tsx button geometry and 150ms color transitions, including mouse/keyboard input. */
@Composable
internal fun HeroAction(label: String, icon: ImageVector, enabled: Boolean = true, primary: Boolean = false,
    dangerHover: Boolean = false, muted: Boolean = false, compact: Boolean = false, busy: Boolean = false,
    restricted: Boolean = false, semibold: Boolean = false,
    interaction: MutableInteractionSource = remember { MutableInteractionSource() }, onClick: () -> Unit) {
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val active = enabled && (hovered || pressed || focused)
    val background by animateColorAsState(when {
        restricted -> HarborColors.SurfaceSolid.copy(alpha = 0.5f)
        dangerHover && active -> ProfileDanger.copy(alpha = 0.12f)
        primary -> HarborColors.solid(if (active) 0.9f else 1f)
        active -> if (compact) HarborColors.Elevated else HarborColors.Raised
        compact -> HarborColors.ElevatedSolid.copy(alpha = 0.7f)
        else -> HarborColors.Surface
    }, tween(150), label = "hero button background")
    val foreground by animateColorAsState(when {
        restricted -> HarborColors.InkSubtle
        dangerHover && active -> ProfileDanger
        primary -> HarborColors.OnSolid
        muted -> HarborColors.InkMuted
        else -> HarborColors.Ink
    }, tween(150), label = "hero button foreground")
    val shape = RoundedCornerShape(if (compact) 50.dp else 6.dp)
    Row(Modifier.heightIn(min = if (compact) 30.dp else 44.dp).alpha(if (restricted) 0.6f else if (enabled) 1f else 0.7f)
        .solid(shape, background)
        .then(if (!primary) Modifier.border(1.dp, if (dangerHover && active && muted) ProfileDanger.copy(alpha = 0.3f) else if (compact || restricted) HarborColors.EdgeSoft else HeroEdge, shape) else Modifier)
        .hoverable(interaction).clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick)
        .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
        if (busy) HeroSpinner(foreground)
        else Icon(icon, null, tint = foreground, modifier = Modifier.size(if (compact) 14.dp else 18.dp))
        Text(label, color = foreground, fontSize = if (compact) 12.sp else 14.sp,
            fontWeight = if (semibold || primary || dangerHover || muted) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileHeroButtons(p: HarborProfile.Summary, onEdit: () -> Unit, onActivity: () -> Unit,
    onMessage: (() -> Unit)?, busy: Boolean, error: String?, onFriend: () -> Unit, messageRestriction: String?,
    messageBusy: Boolean, messageError: String?) {
    var sharing by remember(p.handle) { mutableStateOf(false) }
    val friendBusy = busy
    val friendInteraction = remember { MutableInteractionSource() }
    val hover by friendInteraction.collectIsHoveredAsState()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (p.isOwner) {
            HeroAction("Activity", HeroIcons.Activity, onClick = onActivity)
            HeroAction("Share", HeroIcons.Share, onClick = { sharing = true })
            HeroEditHint(onEdit)
        } else {
            if (onMessage != null) HeroMessageAction(messageRestriction, messageBusy, messageError, onMessage)
            if (p.friendStatus != "blocked") {
                val label = when (p.friendStatus) {
                    "friends" -> "Friends"
                    "incoming" -> if (friendBusy) "Accepting..." else "Accept request"
                    "outgoing" -> if (friendBusy) "Canceling..." else if (hover) "Cancel request" else "Requested"
                    else -> if (friendBusy) "Sending..." else if (error != null) "Try again" else "Add friend"
                }
                HeroAction(label, when (p.friendStatus) {
                    "friends" -> HeroIcons.UserCheck
                    "incoming" -> HeroIcons.Check
                    "outgoing" -> if (hover) HeroIcons.UserMinus else HeroIcons.Check
                    else -> HeroIcons.UserPlus
                }, enabled = !busy && (p.friendStatus != "incoming" || !p.friendEdgeId.isNullOrBlank()),
                    primary = p.friendStatus == "incoming" || (p.friendStatus !in listOf("friends", "outgoing") && error == null), semibold = true,
                    dangerHover = p.friendStatus in listOf("friends", "outgoing"), muted = p.friendStatus == "outgoing",
                    busy = friendBusy, interaction = friendInteraction, onClick = onFriend)
            }
        }
    }
    if (sharing) HeroShareDialog(p) { sharing = false }
}

/** PC profile-hero.tsx restricted-message tooltip. */
@Composable
private fun HeroMessageAction(restriction: String?, busy: Boolean, error: String?, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    var showReason by remember(restriction) { mutableStateOf(false) }
    Box(Modifier.hoverable(interaction).clickable(enabled = restriction != null) { showReason = !showReason }) {
        HeroAction(if (busy) "Opening..." else "Message", if (restriction != null) HeroIcons.Lock else HeroIcons.Message,
            enabled = !busy && restriction == null, busy = busy, restricted = restriction != null, semibold = true, interaction = interaction, onClick = onClick)
        val note = error ?: restriction
        if (note != null && (error != null || hovered || focused || showReason)) Popup(popupPositionProvider = heroAbovePopup(), onDismissRequest = { showReason = false }) {
            Text(note, color = if (error != null) ProfileDanger else HarborColors.InkMuted, fontSize = 11.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.widthIn(max = 240.dp).glassWindow(RoundedCornerShape(8.dp), HarborColors.Elevated, HarborColors.EdgeSoft).padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }
}

/** PC edit-profile-hint.tsx: persist dismissal and animate the nudge for 380ms. */
@Composable
private fun HeroEditHint(onEdit: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("harbor-profile-onboarding", Context.MODE_PRIVATE) }
    val key = "edit-profile-hint"
    var visible by remember(key) { mutableStateOf(!prefs.getBoolean(key, false)) }
    fun dismiss() { prefs.edit().putBoolean(key, true).apply(); visible = false }
    // The hint sits above the button. Once the button scrolls near the top there is no room for it,
    // and the popup clamped to the window edge, floating over the page header and MY LISTS.
    val density = androidx.compose.ui.platform.LocalDensity.current
    var anchorTop by remember { mutableStateOf(Float.MAX_VALUE) }
    val roomAbove = with(density) { 190.dp.toPx() }
    Box(Modifier.onGloballyPositioned { anchorTop = it.boundsInWindow().top }) {
        HeroAction("Edit profile", HeroIcons.Settings) { dismiss(); onEdit() }
        if (visible && anchorTop > roomAbove) Popup(popupPositionProvider = heroAbovePopup(), properties = PopupProperties(focusable = false, clippingEnabled = false)) {
            var entered by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { entered = true }
            val progress by animateFloatAsState(if (entered) 1f else 0f,
                tween(380, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)), label = "edit profile hint")
            Box(Modifier.width(320.dp).graphicsLayer {
                translationY = -(1f - progress) * 12.dp.toPx(); alpha = progress
            }) {
                Row(Modifier.glassWindow(RoundedCornerShape(16.dp), HarborColors.ElevatedSolid.copy(alpha = 0.95f), HarborColors.EdgeSoft).padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Make it yours", color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("Edit your profile and reorder it your way: pick a font, a background, and drag your cards into the order you like.",
                            color = HarborColors.InkSubtle, fontSize = 12.sp, lineHeight = 16.5.sp)
                    }
                    IconButton(onClick = { dismiss() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.Close, "Dismiss", tint = HarborColors.InkSubtle, modifier = Modifier.size(13.dp))
                    }
                }
                if (!HarborGlass.on) Box(Modifier.align(Alignment.BottomEnd).offset(x = (-40).dp, y = 6.dp).size(12.dp).rotate(45f)
                    .background(HarborColors.ElevatedSolid.copy(alpha = 0.95f)))
            }
        }
    }
}

// PC --color-edge (oklch(0.36 0.004 260 / .55)); Theme currently exposes only EdgeSoft.
private val HeroEdge get() = HarborColors.Edge

internal fun copyHeroText(context: Context, value: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Harbor", value))
}

internal fun shareHeroText(context: Context, value: String) {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, value)
    }, "Share profile"))
}

/** PC context-targets.tsx user menu, opened by touch-and-hold in the phone hero. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HeroContextAnchor(p: HarborProfile.Summary, actor: ProfileAccount, onFriend: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var expanded by remember(p.handle) { mutableStateOf(false) }
    var sendToFriend by remember(p.handle) { mutableStateOf(false) }
    Box(Modifier.combinedClickable(onClick = {}, onLongClick = { expanded = true })) {
        content()
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = HarborColors.Elevated) {
            if (!p.isOwner && p.friendStatus != "blocked") DropdownMenuItem(text = {
                Text(when (p.friendStatus) {
                    "friends" -> "Remove friend..."
                    "outgoing" -> "Cancel request"
                    "incoming" -> "Accept request"
                    else -> "Add friend"
                }, color = if (p.friendStatus == "friends") ProfileDanger else HarborColors.Ink)
            }, onClick = { expanded = false; onFriend() })
            DropdownMenuItem(text = { Text("Send to a friend", color = HarborColors.Ink) },
                onClick = { sendToFriend = true; expanded = false })
            DropdownMenuItem(text = { Text("Copy username", color = HarborColors.Ink) },
                onClick = { copyHeroText(context, p.handle); expanded = false })
            DropdownMenuItem(text = { Text("Copy profile link", color = HarborColors.Ink) },
                onClick = { copyHeroText(context, "https://harborcommunity.site/u/${android.net.Uri.encode(p.handle)}"); expanded = false })
        }
    }
    if (sendToFriend) HeroSendToFriend(p, actor) { sendToFriend = false }
}

@Composable
private fun heroAbovePopup(spacing: Dp = 12.dp, centered: Boolean = false): PopupPositionProvider {
    val gap = with(LocalDensity.current) { spacing.roundToPx() }
    return remember(gap, centered) { object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
            layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
            val x = if (centered) anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2
                else if (layoutDirection == LayoutDirection.Ltr) anchorBounds.right - popupContentSize.width else anchorBounds.left
            return IntOffset(x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                (anchorBounds.top - popupContentSize.height - gap).coerceAtLeast(0))
        }
    } }
}
