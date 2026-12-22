@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.harbor.android.ui.discovery

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.PagePill
import app.harbor.android.ui.bleed
import app.harbor.android.ui.settingsSwitchColors
import kotlin.math.roundToInt

/*
 * PC's src/views/user-discovery/discovery-controls.tsx on a phone or tablet: a search box with the
 * Filters button, the quick filters in one row under it, and every option in a sheet.
 */

/** The match presets, each with its score's colour (mutual-score.ts). */
private val matchPresets = listOf(75 to Color(0xFF34D399), 50 to Color(0xFFFDE047), 25 to Color(0xFFFB923C))

/** How many of the sheet's filters are on: the number on the Filters button. */
private val DiscoveryOptions.filterCount: Int
    get() = listOf(minMatch != null, minRatings > 0, canvas, orders.isNotEmpty()).count { it }

private fun DiscoveryOptions.toggled(order: DiscoveryOrder) = copy(
    orders = when {
        order in orders -> orders - order
        // The join date sorts everyone by itself, so it can't be combined.
        order == DiscoveryOrder.Newest || order == DiscoveryOrder.Oldest -> listOf(order)
        else -> orders.filterNot { it == DiscoveryOrder.Newest || it == DiscoveryOrder.Oldest } + order
    },
)

private fun matchLabel(score: Int) = I18n.tr("Match") + " $score%+"

@Composable
internal fun DiscoverySearch(options: DiscoveryOptions, onChange: (DiscoveryOptions) -> Unit, onFilters: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(14.dp)).background(HarborColors.Surface)
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp)).padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(19.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (options.query.isEmpty()) Text("Search by name or @handle", color = HarborColors.InkSubtle, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    options.query, { onChange(options.copy(query = it)) }, singleLine = true,
                    textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 14.5.sp),
                    cursorBrush = SolidColor(HarborColors.Accent), modifier = Modifier.fillMaxWidth(),
                )
            }
            if (options.query.isNotEmpty()) Box(Modifier.size(36.dp).clip(CircleShape).clickable { onChange(options.copy(query = "")) }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, "Clear", tint = HarborColors.InkMuted, modifier = Modifier.size(17.dp))
            }
        }
        val count = options.filterCount
        Box {
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(HarborColors.Surface)
                    .border(1.dp, if (count > 0) HarborColors.Accent.copy(alpha = 0.5f) else HarborColors.EdgeSoft, RoundedCornerShape(14.dp)).clickable(onClick = onFilters),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Tune, "Customize filters", tint = if (count > 0) HarborColors.Accent else HarborColors.InkMuted, modifier = Modifier.size(21.dp)) }
            if (count > 0) Box(
                Modifier.align(Alignment.TopEnd).offset(x = 5.dp, y = (-5).dp).size(19.dp).clip(CircleShape).background(HarborColors.Accent),
                contentAlignment = Alignment.Center,
            ) { Text("$count", color = HarborColors.Canvas, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/** The filters used most, one tap away; the sheet has them all. */
@Composable
internal fun DiscoveryQuickFilters(options: DiscoveryOptions, onChange: (DiscoveryOptions) -> Unit, signedIn: Boolean, side: Dp, onSort: () -> Unit) {
    LazyRow(Modifier.bleed(side), contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            QuickPill(
                options.orders.firstOrNull()?.let { first -> I18n.tr(first.label) + if (options.orders.size > 1) " +${options.orders.size - 1}" else "" } ?: "Sort by",
                options.orders.isNotEmpty(), icon = Icons.Rounded.SwapVert, onClick = onSort,
            )
        }
        // Your ratings are what a match compares, so these need your account.
        if (signedIn) matchPresets.forEach { (score, tint) ->
            item {
                val on = options.minMatch == score
                QuickPill(matchLabel(score), on, dot = tint) { onChange(options.copy(minMatch = if (on) null else score)) }
            }
        }
        item { QuickPill("Custom profile", options.canvas) { onChange(options.copy(canvas = !options.canvas)) } }
    }
}

@Composable
private fun QuickPill(label: String, on: Boolean, icon: ImageVector? = null, dot: Color? = null, onClick: () -> Unit) {
    val ink = if (on) HarborColors.Canvas else HarborColors.InkMuted
    Row(
        Modifier.clip(CircleShape).background(if (on) HarborColors.Ink else HarborColors.Surface)
            .border(1.dp, if (on) Color.Transparent else HarborColors.EdgeSoft, CircleShape).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        icon?.let { Icon(it, null, tint = ink, modifier = Modifier.size(16.dp)) }
        dot?.let { Box(Modifier.size(8.dp).clip(CircleShape).background(it)) }
        Text(label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
internal fun DiscoveryFilterSheet(options: DiscoveryOptions, onChange: (DiscoveryOptions) -> Unit, signedIn: Boolean, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 22.dp).padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Filters", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (options.filterCount > 0) Text(
                    "Clear filters", color = HarborColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).clickable { onChange(DiscoveryOptions(query = options.query)) }.padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                Section("Sort by") {
                    Pills {
                        DiscoveryOrder.entries.forEach { order ->
                            // With several, each shows its place: the first sorts first.
                            val place = options.orders.indexOf(order) + 1
                            PagePill(order.label, place > 0, place.takeIf { it > 0 && options.orders.size > 1 }) { onChange(options.toggled(order)) }
                        }
                    }
                    if (options.orders.size > 1) Note("Sorts apply in selection order.")
                    if (options.reviewsOnly) Pills {
                        PagePill("Show most written reviews first", options.reviewDirection != "asc") { onChange(options.copy(reviewDirection = "desc")) }
                        PagePill("Show least written reviews first", options.reviewDirection == "asc") { onChange(options.copy(reviewDirection = "asc")) }
                    }
                }
                Section("Filter by match score") {
                    if (!signedIn) Note("Sign in to compare your ratings.")
                    else {
                        Pills {
                            PagePill("Any", options.minMatch == null) { onChange(options.copy(minMatch = null)) }
                            matchPresets.reversed().forEach { (score, _) -> PagePill("$score%+", options.minMatch == score) { onChange(options.copy(minMatch = score)) } }
                        }
                        options.minMatch?.let { match ->
                            FilterSlider("Minimum match", match, 0..100, "%") { onChange(options.copy(minMatch = it)) }
                            FilterSlider("Minimum shared titles", options.minShared, 1..500) { onChange(options.copy(minShared = it)) }
                        }
                    }
                }
                Section("Ratings") {
                    FilterSlider("Minimum ratings", options.minRatings, 0..1000) { onChange(options.copy(minRatings = it)) }
                    Note("Match filters use titles you both rated. A minimum of 0 total ratings includes all accounts.")
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(HarborColors.Elevated)
                        .toggleable(options.canvas, role = Role.Switch) { onChange(options.copy(canvas = it)) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Custom profile", color = HarborColors.Ink, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Switch(options.canvas, onCheckedChange = null, colors = settingsSwitchColors())
                }
            }
            Box(
                Modifier.padding(top = 18.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp)).background(HarborColors.Ink).clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) { Text("Done", color = HarborColors.Canvas, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun Pills(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun Note(text: String) = Text(text, color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 17.sp)

@Composable
private fun FilterSlider(label: String, value: Int, range: IntRange, suffix: String = "", onChange: (Int) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = HarborColors.InkMuted, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
            Text("$value$suffix", color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value.coerceIn(range).toFloat(), onValueChange = { onChange(it.roundToInt().coerceIn(range)) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            colors = SliderDefaults.colors(thumbColor = HarborColors.Accent, activeTrackColor = HarborColors.Accent, inactiveTrackColor = HarborColors.Raised),
            modifier = Modifier.fillMaxWidth().height(36.dp),
        )
    }
}
