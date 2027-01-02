package app.harbor.android.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AppSettings
import app.harbor.android.data.theme.HarborTheme
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HGhostButton
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.HarborHeading
import app.harbor.android.ui.HarborSelect
import app.harbor.android.ui.MidwinterHome
import app.harbor.android.ui.RowText
import app.harbor.android.ui.SettingsFlow
import app.harbor.android.ui.SpooktoberHome
import app.harbor.android.ui.TickSlider
import app.harbor.android.ui.FlowNote
import app.harbor.android.ui.rememberFontPicker

internal typealias SetSettings = ((AppSettings) -> AppSettings) -> Unit

/** Typography: the typeface pairs, and fonts you upload. A theme with a pair of its own shows only that one (theme-panel.tsx). */
@Composable
internal fun TypographyTab(settings: AppSettings, set: SetSettings) = SettingsFlow {
    val fixed = HarborLook.theme.fontPair
    HarborHeading(
        "Typography",
        if (fixed == null) "Pick a display and body pairing, or upload your own font to use across Harbor."
        else "This theme brings its own pairing. You can still use a font of your own.",
    )
    FontPairGrid(if (fixed != null && !settings.fontPair.startsWith("file:")) fixed else settings.fontPair, settings.customFonts, fixed) { v ->
        // Tapping the theme's own pair lets go of your font.
        set { it.copy(fontPair = if (v == fixed) "sentient-switzer" else v) }
    }
    FontUploadButton { path -> set { it.copy(customFonts = (it.customFonts + path).distinct(), fontPair = "file:$path") } }
}

/** Interface (display-section.tsx), what of it a phone, tablet or TV has. */
@Composable
internal fun InterfaceTab(settings: AppSettings, set: SetSettings) = SettingsFlow {
    val spooktoberSeason = app.harbor.android.data.Spooktober.inSeason()
    val midwinterSeason = app.harbor.android.data.Midwinter.inSeason()
    if (spooktoberSeason || midwinterSeason) {
        HarborHeading("Seasonal events", "Temporary settings for the current season.")
        if (spooktoberSeason) {
            RowText("Spooktober banner", "Hide the banner, keep it small in the top-right corner of the hero, or show the full banner below the hero.")
            HarborSelect(
                listOf("disabled" to "Disabled", "small" to "Small - Top Right", "below-hero" to "Below hero"),
                settings.spooktoberBanner ?: "small",
            ) { v ->
                SpooktoberHome.closed = false
                set { it.copy(spooktoberBanner = v) }
            }
        }
        if (midwinterSeason) {
            RowText(
                "Christmas banner",
                "Hide the banner, keep it small at the top of Home, or show the full banner below the hero. Hiding the banner also hides the Christmas Picks row on Home.",
            )
            HarborSelect(
                listOf("disabled" to "Disabled", "small" to "Small", "below-hero" to "Below hero"),
                settings.christmasBanner ?: "small",
            ) { v ->
                MidwinterHome.closed = false
                set { it.copy(seasonalGroup = it.seasonalGroup.copy(christmasBanner = v)) }
            }
        }
    }
    HarborHeading("Poster card style")
    RowText("Poster size", "How large every poster card is drawn across Home and search.")
    TickSlider(settings.posterScale, listOf(0.8f, 0.85f, 0.9f, 1f, 1.1f, 1.15f, 1.25f), { "${(it * 100).toInt()}%" }, 1f) { v -> set { it.copy(posterScale = v) } }
    RowText("Corner radius", "How rounded the corners of every poster card are.")
    TickSlider(settings.posterRadius.toFloat(), listOf(0f, 2f, 4f, 6f, 8f, 10f, 12f, 14f, 18f), { "${it.toInt()}px" }, 8f) { v -> set { it.copy(posterRadius = v.toInt()) } }

    HarborHeading("Title text", "Resize row headings, titles under poster cards, and the player title independently.")
    SizeRow("Row titles", "Headings above every row on Home.", settings.rowTitleScale) { v -> set { s -> s.withTheme { it.copy(rowTitleScale = v) } } }
    SizeRow("Card title size", "Movie and TV show titles beneath poster cards.", settings.cardTitleScale) { v -> set { it.copy(cardTitleScale = v) } }
    // Harbor's preview card: a long title at the chosen size.
    Box(Modifier.widthIn(max = 180.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp)).background(HarborColors.Canvas).padding(12.dp)) {
        Text(
            "The Lord of the Rings: The Fellowship of the Ring",
            color = HarborColors.Ink, fontSize = 13.sp * settings.cardTitleScale, lineHeight = 17.sp * settings.cardTitleScale,
            fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
    SizeRow("Player title", "The title shown at the top of the player.", settings.playerTitleScale) { v -> set { s -> s.withTheme { it.copy(playerTitleScale = v) } } }

    HarborHeading("Accessibility", "Make everything bigger and easier to read: the side bar, menus, popups, every page.")
    SizeRow("Interface scale", "The whole interface follows when you let go.", settings.uiScale, InterfaceSizes, live = false) { v -> set { s -> s.withTheme { it.copy(uiScale = v) } } }
}

private val TitleSizes = (0..16).map { 0.8f + it * 0.05f }
private val InterfaceSizes = listOf(0.8f, 0.85f, 0.9f, 0.95f, 1f, 1.05f, 1.1f, 1.15f, 1.2f, 1.25f, 1.3f)

@Composable
private fun SizeRow(title: String, body: String, value: Float, steps: List<Float> = TitleSizes, live: Boolean = true, onChange: (Float) -> Unit) {
    RowText(title, body)
    TickSlider(value, steps, { "${kotlin.math.round(it * 100).toInt()}%" }, 1f, live, onChange)
}

/** Harbor's font grid: each pair's name, a heading sample in its display face and a line in its body face. */
@Composable
internal fun FontPairGrid(selected: String, custom: List<String>, fixed: String?, onPick: (String) -> Unit) {
    val options = HarborFonts.pairs.filter { fixed == null || it.id == fixed }.map { Triple(it.id, it.name, it.id) } + custom.map { Triple("file:$it", java.io.File(it).nameWithoutExtension, "file:$it") }
    // A pair id the grid no longer has (Android's old "inter") shows as the default it falls back to.
    val selected = if (selected.startsWith("file:")) selected else HarborFonts.pair(selected).id
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 760.dp) 3 else if (maxWidth >= 480.dp) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            options.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (id, name, faceId) ->
                        val on = id == selected
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(HarborColors.Elevated)
                                .border(1.dp, if (on) HarborColors.Ink else HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                                .clickable { onPick(id) }.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(name, color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
                                if (on) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(18.dp))
                            }
                            Text("Harbor", color = HarborColors.Ink, fontSize = 26.sp, fontFamily = HarborFonts.display(faceId), fontWeight = FontWeight.SemiBold)
                            Text("The quick brown fox jumps over the lazy dog", color = HarborColors.InkMuted, fontSize = 15.5.sp, fontFamily = HarborFonts.sans(faceId))
                        }
                    }
                    repeat(columns - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** "Upload a font": picks a TTF or OTF and copies it into the app. */
@Composable
internal fun FontUploadButton(onAdded: (String) -> Unit) {
    val pick = rememberFontPicker { path -> path?.let(onAdded) }
    HGhostButton(onClick = pick) {
        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
        Text("Upload a font")
    }
}
