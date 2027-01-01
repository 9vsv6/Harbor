package app.harbor.android.ui.sharedlist

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import app.harbor.android.i18n.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.ProfileAccount
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.Success
import app.harbor.android.ui.profile.HeroShareIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val HeartRed = Color(0xFFE5534B)

/**
 * Mirrors Harbor PC: src/views/profile/list-heart.tsx.
 * Optimistic like toggle with rollback on failure; non-interactive subtle count when signed out or owner.
 */
@Composable
fun SharedListHeart(
    actor: ProfileAccount,
    handle: String,
    listId: String,
    initialCount: Int,
    initialLiked: Boolean,
    interactive: Boolean,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var on by remember(handle, listId, initialLiked) { mutableStateOf(initialLiked) }
    var count by remember(handle, listId, initialCount) { mutableIntStateOf(initialCount) }
    var busy by remember(handle, listId) { mutableStateOf(false) }
    val canInteract = interactive && handle.isNotBlank() && listId.isNotBlank()

    fun toggle() {
        if (busy || !canInteract) return
        val prevOn = on
        val prevCount = count
        val next = !prevOn
        on = next
        count = (prevCount + if (next) 1 else -1).coerceAtLeast(0)
        busy = true
        scope.launch {
            try {
                val res = SharedListsApi.setListLike(actor, handle, listId, next)
                on = res.liked
                count = res.likeCount
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                on = prevOn
                count = prevCount
            } finally {
                busy = false
            }
        }
    }

    if (!canInteract) {
        Row(
            modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (on) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = null,
                tint = if (on) HeartRed else HarborColors.InkSubtle,
                modifier = Modifier.size(13.dp),
            )
            Text("$count", color = HarborColors.InkSubtle, fontSize = 12.sp)
        }
        return
    }

    val fg = if (on) HeartRed else HarborColors.InkMuted
    val bg = if (on) HeartRed.copy(alpha = 0.12f) else HarborColors.Elevated
    val ring = if (on) HeartRed.copy(alpha = 0.25f) else HarborColors.EdgeSoft

    Row(
        modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, ring, CircleShape)
            .clickable(enabled = !busy, onClick = ::toggle)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = if (on) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = if (on) "Unlike list" else "Like list",
            tint = fg,
            modifier = Modifier.size(14.dp),
        )
        Text("$count", color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Mirrors Harbor PC: src/views/profile/list-share-button.tsx.
 * Circular 32dp icon button that opens PC's ShareModal for a list.
 */
@Composable
fun SharedListShareButton(
    handle: String,
    listId: String,
    name: String,
    modifier: Modifier = Modifier,
) {
    if (handle.isBlank() || listId.isBlank()) return
    var sharing by remember { mutableStateOf(false) }

    Box(
        modifier
            .size(32.dp)
            .glass(CircleShape, HarborColors.Elevated, HarborColors.EdgeSoft)
            .clickable { sharing = true },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.Share,
            contentDescription = "Share list",
            tint = HarborColors.InkMuted,
            modifier = Modifier.size(14.dp),
        )
    }

    if (sharing) {
        ListShareDialog(
            handle = handle,
            listId = listId,
            name = name,
            onClose = { sharing = false },
        )
    }
}

/**
 * Mirrors Harbor PC: src/views/profile/save-list-button.tsx.
 */
@Composable
fun SaveListButton(
    repository: Repository,
    actor: ProfileAccount,
    list: SharedListData,
    modifier: Modifier = Modifier,
) {
    if (list.id.isBlank()) return
    var state by remember(list.id) { mutableStateOf("idle") }

    fun onSave() {
        if (state == "saving" || state == "saved") return
        state = "saving"
        state = when (SharedListsApi.saveListToLibrary(repository, actor, list)) {
            SaveListOutcome.Saved, SaveListOutcome.AlreadySaved -> "saved"
            SaveListOutcome.Full -> "full"
            SaveListOutcome.Error -> "error"
        }
    }

    val done = state == "saved"
    val bad = state == "full" || state == "error"
    val fg = when {
        done -> Success
        bad -> HeartRed
        else -> HarborColors.InkMuted
    }
    val bg = when {
        done -> Success.copy(alpha = 0.12f)
        bad -> HeartRed.copy(alpha = 0.12f)
        else -> HarborColors.Elevated
    }
    val ring = when {
        done -> Success.copy(alpha = 0.30f)
        bad -> HeartRed.copy(alpha = 0.30f)
        else -> HarborColors.EdgeSoft
    }

    Row(
        modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, ring, CircleShape)
            .clickable(enabled = state != "saving" && !done, onClick = ::onSave)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when {
            state == "saving" -> CircularProgressIndicator(
                strokeWidth = 1.8.dp,
                color = fg,
                modifier = Modifier.size(13.dp),
            )
            done -> Icon(Icons.Rounded.Check, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            else -> Icon(Icons.Rounded.Add, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
        }
        Text(
            when (state) {
                "saved" -> "Saved"
                "full" -> "List full"
                "error" -> "Try again"
                else -> "Save to my lists"
            },
            color = fg,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * Mirrors Harbor PC: src/views/profile/share-modal.tsx when invoked by ListShareButton.
 * Reuses the exact layout and brand icons of ProfileHeroShare.kt.
 */
@Composable
fun ListShareDialog(
    handle: String,
    listId: String,
    name: String,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val url = SharedListsApi.listShareUrl(handle, listId)
    val card = "$url/card.png"
    val title = name.ifBlank { "Harbor list" }
    val shareText = "$title on Harbor"
    var embed by remember { mutableStateOf(false) }
    var discordCopied by remember { mutableStateOf(false) }
    LaunchedEffect(discordCopied) {
        if (discordCopied) {
            delay(1500)
            discordCopied = false
        }
    }

    fun copyText(value: String) {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Harbor", value))
    }

    fun systemShare(text: String) {
        runCatching {
            context.startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, text),
                    "Share list",
                ),
            )
        }
    }

    fun openTarget(target: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target))
        if (runCatching { context.startActivity(intent) }.isFailure) {
            systemShare("$shareText $url")
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var entered by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { entered = true }
        val entrance by animateFloatAsState(
            targetValue = if (entered) 1f else 0f,
            animationSpec = tween(200, easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)),
            label = "list share modal entrance",
        )
        Surface(
            modifier = Modifier
                .padding(16.dp)
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = entrance
                    scaleX = 0.96f + entrance * 0.04f
                    scaleY = scaleX
                    translationY = (1f - entrance) * 6.dp.toPx()
                }
                .then(if (HarborGlass.on) Modifier.glassWindow(RoundedCornerShape(12.dp), HarborColors.Surface, HarborColors.EdgeSoft) else Modifier),
            color = if (HarborGlass.on) androidx.compose.ui.graphics.Color.Transparent else HarborColors.Surface,
            shape = RoundedCornerShape(12.dp),
            border = if (HarborGlass.on) null else BorderStroke(1.dp, HarborColors.EdgeSoft),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        "Share list",
                        color = HarborColors.Ink,
                        fontSize = 19.sp,
                        fontFamily = HarborFonts.display(HarborDisplay.fontPair),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Outlined.Close, "Close", tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                    }
                }
                HorizontalDivider(color = HarborColors.EdgeSoft)
                Row(
                    Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf("Link and social", "Embed").forEachIndexed { index, label ->
                        val active = embed == (index == 1)
                        Box(
                            Modifier
                                .heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) HarborColors.Elevated else HarborColors.Surface)
                                .then(
                                    if (active) Modifier.border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(6.dp))
                                    else Modifier,
                                )
                                .clickable { embed = index == 1 }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                label,
                                color = if (active) HarborColors.Ink else HarborColors.InkMuted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (embed) {
                        ListCopyRow("Direct image URL", card, onCopy = ::copyText)
                        ListCopyRow("Markdown", "[![$title]($card)]($url)", onCopy = ::copyText)
                        ListCopyRow("BBCode", "[url=$url][img]$card[/img][/url]", onCopy = ::copyText)
                        ListCopyRow(
                            "Embed (iframe)",
                            "<iframe src=\"$url\" width=\"600\" height=\"360\" style=\"border:0;border-radius:14px\" title=\"$title\"></iframe>",
                            onCopy = ::copyText,
                        )
                    } else {
                        ListCopyRow("List link", url, primary = true, onCopy = ::copyText)
                        val links = listOf(
                            "X" to "https://twitter.com/intent/tweet?url=${Uri.encode(url)}&text=${Uri.encode(shareText)}",
                            "Reddit" to "https://www.reddit.com/submit?url=${Uri.encode(url)}&title=${Uri.encode(shareText)}",
                            "Facebook" to "https://www.facebook.com/sharer/sharer.php?u=${Uri.encode(url)}",
                            "WhatsApp" to "https://wa.me/?text=${Uri.encode("$shareText $url")}",
                            "Email" to "mailto:?subject=${Uri.encode(shareText)}&body=${Uri.encode(url)}",
                            (if (discordCopied) "Copied for Discord" else "Copy for Discord") to "",
                        )
                        links.chunked(3).forEach { line ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                line.forEach { (label, target) ->
                                    val interaction = remember { MutableInteractionSource() }
                                    val hovered by interaction.collectIsHoveredAsState()
                                    val pressed by interaction.collectIsPressedAsState()
                                    val active = target.isEmpty() && discordCopied
                                    val background by animateColorAsState(
                                        when {
                                            active -> HarborColors.Accent.copy(alpha = 0.15f)
                                            hovered || pressed -> HarborColors.Raised
                                            else -> HarborColors.Elevated
                                        },
                                        tween(150),
                                        label = "list share target background",
                                    )
                                    val foreground = if (active) HarborColors.Accent else HarborColors.Ink
                                    Column(
                                        Modifier
                                            .weight(1f)
                                            .heightIn(min = 52.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(background)
                                            .border(
                                                1.dp,
                                                if (active) HarborColors.Accent.copy(alpha = 0.4f) else HarborColors.EdgeSoft,
                                                RoundedCornerShape(6.dp),
                                            )
                                            .hoverable(interaction)
                                            .clickable(interactionSource = interaction, indication = null) {
                                                if (target.isEmpty()) {
                                                    copyText(url)
                                                    discordCopied = true
                                                } else {
                                                    openTarget(target)
                                                }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            when {
                                                target.startsWith("mailto") -> Icons.Outlined.Email
                                                target.isEmpty() -> HeroShareIcons.DiscordIcon
                                                label == "X" -> HeroShareIcons.XIcon
                                                label == "Reddit" -> HeroShareIcons.RedditIcon
                                                label == "Facebook" -> HeroShareIcons.FacebookIcon
                                                else -> HeroShareIcons.WhatsappIcon
                                            },
                                            contentDescription = null,
                                            tint = foreground,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            label,
                                            color = foreground,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }

                        // Native Android share sheet shortcut.
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 42.dp)
                                .glass(RoundedCornerShape(6.dp), HarborColors.Elevated, HarborColors.EdgeSoft)
                                .clickable { systemShare("$shareText\n$url") }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Outlined.Share,
                                contentDescription = null,
                                tint = HarborColors.Ink,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                "  Share via...",
                                color = HarborColors.Ink,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListCopyRow(
    label: String,
    value: String,
    primary: Boolean = false,
    onCopy: (String) -> Unit,
) {
    var copied by remember(value) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SelectionContainer(
                Modifier
                    .weight(1f)
                    .heightIn(min = if (primary) 44.dp else 36.dp)
                    .glass(RoundedCornerShape(6.dp), HarborColors.Elevated, HarborColors.EdgeSoft)
                    .padding(12.dp),
            ) {
                Text(
                    value,
                    color = HarborColors.Ink,
                    fontSize = if (primary) 14.sp else 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                Modifier
                    .heightIn(min = if (primary) 44.dp else 36.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (copied) HarborColors.Accent.copy(alpha = 0.15f) else HarborColors.Elevated)
                    .border(
                        1.dp,
                        if (copied) HarborColors.Accent.copy(alpha = 0.4f) else HarborColors.EdgeSoft,
                        RoundedCornerShape(6.dp),
                    )
                    .clickable {
                        onCopy(value)
                        copied = true
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val color = if (copied) HarborColors.Accent else HarborColors.Ink
                Icon(
                    if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(15.dp),
                )
                Text(if (copied) "Copied" else "Copy", color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
