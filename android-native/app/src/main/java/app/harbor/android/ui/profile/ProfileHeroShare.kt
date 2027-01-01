package app.harbor.android.ui.profile

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.HarborProfile
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import kotlinx.coroutines.delay

/** Mirrors PC profile/share-modal.tsx and share-modal/share-targets.ts. */
@Composable
internal fun HeroShareDialog(p: HarborProfile.Summary, onClose: () -> Unit) {
    val context = LocalContext.current
    val url = "https://harborcommunity.site/u/${p.customUrl.ifBlank { p.handle }}"
    val card = "$url/card.png"
    val name = "${p.alias} on Harbor"
    var embed by remember { mutableStateOf(false) }
    var discordCopied by remember { mutableStateOf(false) }
    LaunchedEffect(discordCopied) { if (discordCopied) { delay(1500); discordCopied = false } }
    fun open(target: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target))
        if (intent.resolveActivity(context.packageManager) != null) context.startActivity(intent)
        else shareHeroText(context, "$name $url")
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var entered by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { entered = true }
        val entrance by animateFloatAsState(if (entered) 1f else 0f,
            tween(200, easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)), label = "share modal entrance")
        Surface(Modifier.padding(16.dp).widthIn(max = 440.dp).fillMaxWidth().graphicsLayer {
            alpha = entrance; scaleX = 0.96f + entrance * 0.04f; scaleY = scaleX
            translationY = (1f - entrance) * 6.dp.toPx()
        }.then(if (HarborGlass.on) Modifier.glassWindow(RoundedCornerShape(12.dp), HarborColors.Surface, HarborColors.EdgeSoft) else Modifier),
            color = if (HarborGlass.on) androidx.compose.ui.graphics.Color.Transparent else HarborColors.Surface,
            shape = RoundedCornerShape(12.dp), border = if (HarborGlass.on) null else androidx.compose.foundation.BorderStroke(1.dp, HarborColors.EdgeSoft)) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Share profile", color = HarborColors.Ink, fontSize = 19.sp,
                        fontFamily = HarborFonts.display(HarborDisplay.fontPair), modifier = Modifier.weight(1f))
                    IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Outlined.Close, "Close", tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                    }
                }
                HorizontalDivider(color = HarborColors.EdgeSoft)
                Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("Link and social", "Embed").forEachIndexed { index, label ->
                        val active = embed == (index == 1)
                        Box(Modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(6.dp))
                            .background(if (active) HarborColors.Elevated else HarborColors.Surface)
                            .then(if (active) Modifier.border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(6.dp)) else Modifier)
                            .clickable { embed = index == 1 }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(label, color = if (active) HarborColors.Ink else HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (embed) {
                        HeroCopyRow("Direct image URL", card)
                        HeroCopyRow("Markdown", "[![$name]($card)]($url)")
                        HeroCopyRow("BBCode", "[url=$url][img]$card[/img][/url]")
                        HeroCopyRow("Embed (iframe)", "<iframe src=\"$url\" width=\"600\" height=\"360\" style=\"border:0;border-radius:14px\" title=\"$name\"></iframe>")
                    } else {
                        HeroCopyRow("Profile link", url, primary = true)
                        val links = listOf(
                            "X" to "https://twitter.com/intent/tweet?url=${Uri.encode(url)}&text=${Uri.encode(name)}",
                            "Reddit" to "https://www.reddit.com/submit?url=${Uri.encode(url)}&title=${Uri.encode(name)}",
                            "Facebook" to "https://www.facebook.com/sharer/sharer.php?u=${Uri.encode(url)}",
                            "WhatsApp" to "https://wa.me/?text=${Uri.encode("$name $url")}",
                            "Email" to "mailto:?subject=${Uri.encode(name)}&body=${Uri.encode(url)}",
                            (if (discordCopied) "Copied for Discord" else "Copy for Discord") to ""
                        )
                        links.chunked(3).forEach { line ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                line.forEach { (label, target) ->
                                    val interaction = remember { MutableInteractionSource() }
                                    val hovered by interaction.collectIsHoveredAsState()
                                    val pressed by interaction.collectIsPressedAsState()
                                    val active = target.isEmpty() && discordCopied
                                    val background by animateColorAsState(when {
                                        active -> HarborColors.Accent.copy(alpha = 0.15f)
                                        hovered || pressed -> HarborColors.Raised
                                        else -> HarborColors.Elevated
                                    }, tween(150), label = "share target background")
                                    val foreground = if (active) HarborColors.Accent else HarborColors.Ink
                                    Column(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(6.dp))
                                        .background(background)
                                        .border(1.dp, if (active) HarborColors.Accent.copy(alpha = 0.4f) else HarborColors.EdgeSoft, RoundedCornerShape(6.dp))
                                        .hoverable(interaction).clickable(interactionSource = interaction, indication = null) { if (target.isEmpty()) { copyHeroText(context, url); discordCopied = true } else open(target) }
                                        .padding(horizontal = 8.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Icon(when {
                                            target.startsWith("mailto") -> Icons.Outlined.Email
                                            target.isEmpty() -> HeroShareIcons.DiscordIcon
                                            label == "X" -> HeroShareIcons.XIcon
                                            label == "Reddit" -> HeroShareIcons.RedditIcon
                                            label == "Facebook" -> HeroShareIcons.FacebookIcon
                                            else -> HeroShareIcons.WhatsappIcon
                                        },
                                            null, tint = foreground, modifier = Modifier.size(18.dp))
                                        Text(label, color = foreground, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                                    }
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
private fun HeroCopyRow(label: String, value: String, primary: Boolean = false) {
    val context = LocalContext.current
    var copied by remember(value) { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SelectionContainer(Modifier.weight(1f).heightIn(min = if (primary) 44.dp else 36.dp)
                .glass(RoundedCornerShape(6.dp), HarborColors.Elevated, HarborColors.EdgeSoft).padding(12.dp)) {
                Text(value, color = HarborColors.Ink, fontSize = if (primary) 14.sp else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.heightIn(min = if (primary) 44.dp else 36.dp).clip(RoundedCornerShape(6.dp))
                .background(if (copied) HarborColors.Accent.copy(alpha = 0.15f) else HarborColors.Elevated)
                .border(1.dp, if (copied) HarborColors.Accent.copy(alpha = 0.4f) else HarborColors.EdgeSoft, RoundedCornerShape(6.dp)).clickable { copyHeroText(context, value); copied = true }
                .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val color = if (copied) HarborColors.Accent else HarborColors.Ink
                Icon(if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy, null, tint = color, modifier = Modifier.size(15.dp))
                Text(if (copied) "Copied" else "Copy", color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
