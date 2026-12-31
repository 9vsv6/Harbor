package app.harbor.android.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.Video
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text

/** "Breaking Bad · Season 1 · Episode 02", in the display language; [show] is left out where its logo stands above. */
internal fun episodePlace(show: String?, episode: Video): String = listOfNotNull(
    show,
    episode.season?.let { I18n.tr("Season {n}").replace("{n}", "$it") },
    episode.episode?.let { I18n.tr("Episode") + " " + it.toString().padStart(2, '0') },
).joinToString(" · ")

/** What is about to play, as the release's play-picker/picker-header.tsx: the place, the episode's name, what happens in it. */
@Composable
internal fun SourcesEpisodeHeader(show: String?, episode: Video, titleSize: Float, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val place = episodePlace(show, episode)
        if (place.isNotEmpty()) NameText(
            place.uppercase(), color = HarborColors.InkSubtle, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            // Spaced letters would pull Arabic's joined ones apart.
            letterSpacing = if (I18n.rtl) TextUnit.Unspecified else 1.8.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        val name = episodeTitle(episode)
        val size = fitTitleSize(name, titleSize)
        NameText(
            name, color = HarborColors.Ink, fontSize = size.sp, lineHeight = (size * 1.05f).sp, fontWeight = FontWeight.Medium,
            fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair), letterSpacing = (-0.5).sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
        episode.overview?.takeIf { it.isNotBlank() }?.let { FoldedText(it) }
    }
}

/** Two lines, with "Show more" when there are others. */
@Composable
private fun FoldedText(text: String) {
    var open by rememberSaveable(text) { mutableStateOf(false) }
    var cut by remember(text) { mutableStateOf(false) }
    Column(Modifier.padding(top = 4.dp).widthIn(max = 672.dp).animateContentSize()) {
        NameText(
            text, color = HarborColors.InkMuted, fontSize = 14.5.sp, lineHeight = 23.5.sp,
            maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!open) cut = it.hasVisualOverflow },
        )
        if (cut || open) Row(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable { open = !open }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(if (open) "Show less" else "Show more", color = HarborColors.InkSubtle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp).rotate(if (open) 180f else 0f))
        }
    }
}
