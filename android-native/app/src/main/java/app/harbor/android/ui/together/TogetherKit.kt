package app.harbor.android.ui.together

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.R
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.i18n.appFont
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.settingsSwitchColors
import app.harbor.android.ui.tvFieldRing

/** What Watch Together's panels and the relay's pages are built from (PC together-modal.tsx, together-deploy-modal.tsx). */
internal val PanelEdge = Color(0xFF34363B)
private val PanelShape = RoundedCornerShape(20.dp)
internal val BoxShape = RoundedCornerShape(12.dp)
private val DangerInk = Color(0xFFF87171)

/** [locked]: an upload is running, and a tap beside the panel mustn't drop it halfway. */
@Composable
internal fun Panel(
    title: String, onClose: () -> Unit, locked: Boolean = false, width: Dp = 480.dp, outside: Boolean = false,
    action: (@Composable RowScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    val tall = (LocalConfiguration.current.screenHeightDp * 0.88f).dp
    Dialog(onDismissRequest = onClose, properties = DialogProperties(dismissOnBackPress = !locked, dismissOnClickOutside = outside && !locked, usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(horizontal = 16.dp).widthIn(max = width).fillMaxWidth().imePadding().heightIn(max = tall)
                .clip(PanelShape).background(HarborColors.Surface).border(1.dp, PanelEdge, PanelShape),
        ) {
            // The title and the way out stay while the rest scrolls.
            Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                action?.invoke(this)
                if (!locked) Box(Modifier.size(40.dp).clip(CircleShape).tvFieldRing(CircleShape).clickable(role = Role.Button, onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "Close", tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
                }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp), content = content,
            )
        }
    }
}

/** The small capitals over a part of a panel. */
@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier) {
    val latin = !I18n.rtl
    NameText(I18n.tr(text).uppercase(I18n.locale), modifier, color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = if (latin) 0.7.sp else 0.sp)
}

/** A darker box in the panel. */
@Composable
internal fun Card(modifier: Modifier = Modifier, gap: Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(BoxShape).background(HarborColors.Canvas).border(1.dp, HarborColors.EdgeSoft, BoxShape).padding(14.dp), verticalArrangement = Arrangement.spacedBy(gap), content = content)

@Composable
internal fun IconAction(icon: ImageVector, label: String, solid: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.size(44.dp).alpha(if (enabled) 1f else 0.4f).clip(shape).background(if (solid) HarborColors.Ink else HarborColors.Elevated).tvFieldRing(shape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = if (solid) HarborColors.Canvas else HarborColors.InkMuted, modifier = Modifier.size(18.dp)) }
}

/** An option of the room: what it does under its name, a switch at the end. */
@Composable
internal fun SwitchCard(icon: ImageVector, title: String, body: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(BoxShape).border(1.dp, PanelEdge, BoxShape).tvFieldRing(BoxShape).clickable(role = Role.Switch) { onChange(!on) }.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 9.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Icon(icon, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(title, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, lineHeight = 19.sp)
        Text(body, color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 17.sp)
    }
    // The whole row answers; the switch only shows.
    Switch(checked = on, onCheckedChange = null, colors = settingsSwitchColors())
}

/** One of a few, side by side. */
@Composable
internal fun <T> Segments(options: List<Pair<T, String>>, picked: T, enabled: Boolean, onPick: (T) -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (value, label) ->
            val on = value == picked
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp).alpha(if (enabled || on) 1f else 0.5f).clip(shape).background(if (on) HarborColors.Ink else HarborColors.Elevated)
                    .tvFieldRing(shape).clickable(enabled = enabled, role = Role.RadioButton) { onPick(value) }.padding(horizontal = 4.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = if (on) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
    }
}

@Composable
internal fun Problem(text: String) = NameText(
    text, color = DangerInk, fontSize = 14.5.sp, lineHeight = 20.sp,
    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(DangerInk.copy(alpha = 0.13f)).padding(horizontal = 14.dp, vertical = 11.dp),
)

/** A translated sentence whose gaps (Cloudflare's own English names, addresses) stand out in it. */
internal fun told(template: String, vararg gaps: Pair<String, String>): AnnotatedString = buildAnnotatedString {
    val text = I18n.tr(template)
    var at = 0
    Regex("\\{(\\w+)\\}").findAll(text).forEach { gap ->
        append(text.substring(at, gap.range.first))
        val value = gaps.firstOrNull { it.first == gap.groupValues[1] }?.second ?: gap.value
        withStyle(SpanStyle(color = HarborColors.Ink, fontWeight = FontWeight.SemiBold)) { append(if (I18n.rtl) "\u2068$value\u2069" else value) }
        at = gap.range.last + 1
    }
    append(text.substring(at))
}

@Composable
internal fun Told(template: String, vararg gaps: Pair<String, String>) = TextOf(told(template, *gaps), 14.5f, HarborColors.InkMuted)

@Composable
internal fun TextOf(text: AnnotatedString, size: Float, color: Color) = androidx.compose.material3.Text(
    text, color = color, fontSize = size.sp, lineHeight = (size * 1.45f).sp, fontFamily = appFont(),
)

/** A numbered step of a guide. */
@Composable
internal fun GuideStep(n: Int, content: @Composable ColumnScope.() -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Box(Modifier.size(26.dp).clip(CircleShape).background(HarborColors.Raised), contentAlignment = Alignment.Center) {
        NameText("$n", color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
    Column(Modifier.weight(1f).padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

/** PC's guide: how to get the token Harbor needs, with Cloudflare's form as it should look. */
@Composable
internal fun TokenGuide() = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    GuideStep(1) { Told("Click the button below. It opens Cloudflare's token page in your browser. Sign in (free, takes 30 seconds if you don't have an account).") }
    GuideStep(2) { Told("On Cloudflare, click {b1}, then find {b2} and click {b3}.", "b1" to "Create Token", "b2" to "Create Custom Token", "b3" to "Get started") }
    GuideStep(3) {
        Told("Fill the top of the form to look exactly like this:")
        TokenPicture()
        Told("Token name can be anything. The permission row must be exactly {b1} + {b2} + {b3}.", "b1" to "Account", "b2" to "Workers Scripts", "b3" to "Edit")
    }
    GuideStep(4) {
        Told(
            "Leave everything below it alone. Scroll down, click {b1}, then {b2}. Copy the long string it shows you (you only see it once) and bring it back here.",
            "b1" to "Continue to summary", "b2" to "Create Token",
        )
    }
}

/** Cloudflare's token form, filled in. A tap shows it large: on a phone its words are too small in the guide. */
@Composable
internal fun TokenPicture() {
    var large by remember { mutableStateOf(false) }
    val picture = painterResource(R.drawable.cf_token_tutorial)
    val said = I18n.tr("Cloudflare token form filled with name 'Harbor Relay' and one permission row set to Account / Workers Scripts / Edit")
    // The page is English and reads from the left; its right end is empty.
    Image(
        picture, said, contentScale = ContentScale.Crop, alignment = androidx.compose.ui.AbsoluteAlignment.CenterLeft,
        modifier = Modifier.fillMaxWidth().aspectRatio(FORM_WIDTH / FORM_HEIGHT).clip(BoxShape).background(Color.White).border(1.dp, PanelEdge, BoxShape).tvFieldRing(BoxShape).clickable { large = true },
    )
    if (large) Dialog({ large = false }, DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.fillMaxWidth().background(Color.White).clickable { large = false }.horizontalScroll(rememberScrollState())) {
                Image(picture, said, contentScale = ContentScale.FillHeight, modifier = Modifier.height(260.dp).aspectRatio(PICTURE_WIDTH / FORM_HEIGHT, matchHeightConstraintsFirst = true))
            }
        }
    }
}

private const val PICTURE_WIDTH = 1023f
private const val FORM_WIDTH = 940f
private const val FORM_HEIGHT = 306f
