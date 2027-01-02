package app.harbor.android.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.solid

/** Setup's two choices about sources, shared by phones, tablets and TV: what Play does, and how the sources look. */
@Composable
internal fun SetupPlaybackChoices(repository: Repository) {
    val settings by repository.settings.collectAsState()
    val instant by repository.autoPlay.collectAsState()
    val condensed = settings.pickerLayout == "condensed"
    fun layout(id: String) = repository.updateSettings { it.copy(pickerLayout = id) }
    val play: @Composable (Modifier) -> Unit = { modifier ->
        ChoicePair("When you press Play", modifier, {
            PictureChoice("Instant", "Harbor picks the best source and plays it.", instant, it, { repository.setAutoPlay(true) }) { PlayPicture() }
        }, {
            PictureChoice("Pick a source", "You choose from the sources every time.", !instant, it, { repository.setAutoPlay(false) }) { PickPicture() }
        })
    }
    val look: @Composable (Modifier) -> Unit = { modifier ->
        ChoicePair("How sources look", modifier, {
            PictureChoice("Condensed", "The best source first, the others below it.", condensed, it, { layout("condensed") }) { CondensedPicture() }
        }, {
            // The same name each device's own settings give it.
            PictureChoice(if (Perf.isTv) "List" else "Stremio", "Every source in one long list.", !condensed, it, { layout("stremio") }) { ListPicture() }
        })
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 620.dp) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) { play(Modifier.weight(1f)); look(Modifier.weight(1f)) }
        else Column(verticalArrangement = Arrangement.spacedBy(24.dp)) { play(Modifier.fillMaxWidth()); look(Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun ChoicePair(title: String, modifier: Modifier, first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            first(Modifier.weight(1f).fillMaxHeight())
            second(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/** One choice: a small picture of it, its name and one line. OK or a tap picks it; the ring alone doesn't. */
@Composable
private fun PictureChoice(title: String, body: String, on: Boolean, modifier: Modifier, onClick: () -> Unit, picture: @Composable BoxScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.glass(shape, if (on) HarborColors.Raised else if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f))
            .border(
                if (focused) 3.dp else if (on) 2.dp else 1.dp,
                when { focused -> HarborColors.Ink; on -> HarborColors.Accent; HarborGlass.on -> Color.Transparent; else -> HarborColors.EdgeSoft }, shape,
            )
            .semantics { selected = on }
            .clickable(interactionSource = source, indication = LocalIndication.current, role = Role.RadioButton, onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(if (Perf.isTv) 54.dp else 84.dp).glass(RoundedCornerShape(9.dp), HarborColors.Canvas), contentAlignment = Alignment.Center, content = picture)
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = HarborColors.Ink, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (on) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(17.dp))
        }
        Text(body, color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 17.sp)
    }
}

private val Art = Brush.verticalGradient(listOf(Color(0xFF3A4A5C), Color(0xFF1C2230)))

@Composable
private fun Bar(modifier: Modifier, height: Dp, alpha: Float) {
    Box(modifier.height(height).clip(RoundedCornerShape(50)).background(HarborColors.Ink.copy(alpha = alpha)))
}

@Composable
private fun PlayDot(size: Dp) {
    Box(Modifier.size(size).solid(CircleShape, HarborColors.Solid), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.PlayArrow, null, tint = HarborColors.OnSolid, modifier = Modifier.size(size * 0.62f))
    }
}

/** The film, already playing. */
@Composable
private fun BoxScope.PlayPicture() {
    Box(Modifier.fillMaxSize().background(Art))
    PlayDot(32.dp)
    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(9.dp)) {
        Box(Modifier.weight(0.3f).height(3.dp).background(HarborColors.Accent))
        Box(Modifier.weight(0.7f).height(3.dp).background(HarborColors.Ink.copy(alpha = 0.25f)))
    }
}

/** The film stays behind; a few sources to choose from. */
@Composable
private fun BoxScope.PickPicture() {
    Box(Modifier.fillMaxSize().background(Art))
    Column(
        Modifier.fillMaxWidth(0.72f).glass(RoundedCornerShape(7.dp), HarborColors.Canvas).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        repeat(3) { i ->
            Box(
                Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(4.dp)).background(HarborColors.Ink.copy(alpha = if (i == 1) 0.9f else 0.12f)).padding(horizontal = 5.dp),
                contentAlignment = Alignment.CenterStart,
            ) { Box(Modifier.fillMaxWidth(0.6f).height(3.dp).clip(RoundedCornerShape(50)).background(if (i == 1) HarborColors.Canvas else HarborColors.Ink.copy(alpha = 0.4f))) }
        }
    }
}

/** The film's picture and one big Play, then the rest. */
@Composable
private fun BoxScope.CondensedPicture() {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(34.dp).background(Art))
        Column(Modifier.padding(horizontal = 9.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.fillMaxWidth().height(13.dp).solid(RoundedCornerShape(50), HarborColors.Solid), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, tint = HarborColors.OnSolid, modifier = Modifier.size(11.dp))
            }
            Bar(Modifier.fillMaxWidth(0.8f), 4.dp, 0.3f)
            Bar(Modifier.fillMaxWidth(0.65f), 4.dp, 0.3f)
        }
    }
}

/** Card after card, each with its own Play. */
@Composable
private fun BoxScope.ListPicture() {
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(3) {
            Row(
                Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(5.dp)).background(HarborColors.Ink.copy(alpha = 0.1f)).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.size(11.dp).clip(RoundedCornerShape(3.dp)).background(HarborColors.Ink.copy(alpha = 0.3f)))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Bar(Modifier.fillMaxWidth(0.75f), 3.dp, 0.55f)
                    Bar(Modifier.fillMaxWidth(0.5f), 3.dp, 0.25f)
                }
                PlayDot(11.dp)
            }
        }
    }
}
