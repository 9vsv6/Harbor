@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui.discovery

import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlin.math.roundToInt

/**
 * Mirrors Harbor PC: src/views/user-discovery/discovery-controls.tsx.
 * Filter panel: search bar, multi-select sort dropdown + review direction toggle,
 * match presets (75% / 50% / 25%), Custom profile chip, expandable custom sliders,
 * clear filters, and bottom Refresh shuffle action.
 */
@Composable
fun DiscoveryControls(
    options: DiscoveryOptions,
    onChange: (DiscoveryOptions) -> Unit,
    onRefresh: () -> Unit,
    signedIn: Boolean,
    loading: Boolean,
    modifier: Modifier = Modifier,
) {
    var custom by rememberSaveable { mutableStateOf(false) }
    val reviewsOnly = options.reviewsOnly
    val ascending = options.reviewDirection == "asc"

    fun clear() {
        onChange(DiscoveryOptions())
        custom = false
    }

    fun toggleOrder(order: DiscoveryOrder) {
        val next = when {
            order in options.orders -> options.orders.filterNot { it == order }
            order == DiscoveryOrder.Newest || order == DiscoveryOrder.Oldest -> listOf(order)
            else -> options.orders.filterNot { it == DiscoveryOrder.Newest || it == DiscoveryOrder.Oldest } + order
        }
        onChange(options.copy(orders = next))
    }

    val panelShape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(panelShape)
            .background(HarborColors.Surface)
            .border(1.dp, HarborColors.EdgeSoft, panelShape)
            .padding(16.dp),
    ) {
        // Search + Sort row (stacked on narrow screens, side-by-side on >= 600dp).
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 560.dp
            if (wide) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DiscoverySearchInput(
                        query = options.query,
                        onQueryChange = { onChange(options.copy(query = it)) },
                        modifier = Modifier.weight(1f),
                    )
                    DiscoverySortBar(
                        options = options,
                        reviewsOnly = reviewsOnly,
                        ascending = ascending,
                        onToggleReviewDirection = {
                            onChange(options.copy(reviewDirection = if (ascending) "desc" else "asc"))
                        },
                        onToggleOrder = ::toggleOrder,
                        modifier = Modifier.width(268.dp),
                    )
                }
            } else {
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    DiscoverySearchInput(
                        query = options.query,
                        onQueryChange = { onChange(options.copy(query = it)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    DiscoverySortBar(
                        options = options,
                        reviewsOnly = reviewsOnly,
                        ascending = ascending,
                        onToggleReviewDirection = {
                            onChange(options.copy(reviewDirection = if (ascending) "desc" else "asc"))
                        },
                        onToggleOrder = ::toggleOrder,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        // Match presets + Custom profile + Customize button + Clear filters.
        FlowRow(
            modifier = Modifier.padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                75 to Color(0xFF34D399), // emerald-400
                50 to Color(0xFFFDE047), // yellow-300
                25 to Color(0xFFFB923C), // orange-400
            ).forEach { (score, tint) ->
                val selected = options.minMatch == score
                Box(
                    Modifier
                        .heightIn(min = 36.dp)
                        .alpha(if (signedIn) 1f else 0.4f)
                        .clip(CircleShape)
                        .background(tint.copy(alpha = if (selected) 0.20f else 0.10f))
                        .border(1.dp, tint.copy(alpha = if (selected) 1f else 0.35f), CircleShape)
                        .clickable(enabled = signedIn) {
                            onChange(options.copy(minMatch = if (selected) null else score))
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "$score% Match & above",
                        color = tint,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            // Custom profile filter toggle.
            Box(
                Modifier
                    .heightIn(min = 36.dp)
                    .clip(CircleShape)
                    .background(if (options.canvas) HarborColors.Accent.copy(alpha = 0.15f) else HarborColors.Canvas)
                    .border(
                        1.dp,
                        if (options.canvas) HarborColors.Accent.copy(alpha = 0.40f) else HarborColors.EdgeSoft,
                        CircleShape,
                    )
                    .clickable { onChange(options.copy(canvas = !options.canvas)) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Custom profile",
                    color = if (options.canvas) HarborColors.Accent else HarborColors.InkMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            // Customize filters icon button (SlidersHorizontal).
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (custom) HarborColors.Accent.copy(alpha = 0.15f) else HarborColors.Canvas)
                    .border(
                        1.dp,
                        if (custom) HarborColors.Accent.copy(alpha = 0.40f) else HarborColors.EdgeSoft,
                        CircleShape,
                    )
                    .clickable { custom = !custom },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Tune,
                    contentDescription = "Customize filters",
                    tint = if (custom) HarborColors.Accent else HarborColors.InkMuted,
                    modifier = Modifier.size(15.dp),
                )
            }

            if (options.hasActiveFilters) {
                Box(
                    Modifier
                        .heightIn(min = 36.dp)
                        .clip(CircleShape)
                        .clickable { clear() }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Clear filters", color = HarborColors.InkSubtle, fontSize = 12.sp)
                }
            }
        }

        // Expandable custom sliders panel (PC discovery-controls.tsx lines 183-224).
        if (custom) {
            Column(
                Modifier
                    .padding(top = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(HarborColors.Canvas.copy(alpha = 0.5f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .alpha(if (signedIn) 1f else 0.4f)
                        .clickable(enabled = signedIn) {
                            onChange(options.copy(minMatch = if (options.minMatch != null) null else 50))
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(
                        checked = options.minMatch != null,
                        onCheckedChange = if (signedIn) {
                            { checked -> onChange(options.copy(minMatch = if (checked) 50 else null)) }
                        } else null,
                        enabled = signedIn,
                        colors = CheckboxDefaults.colors(
                            checkedColor = HarborColors.Accent,
                            uncheckedColor = HarborColors.InkSubtle,
                            checkmarkColor = HarborColors.Canvas,
                        ),
                        modifier = Modifier.size(20.dp),
                    )
                    Text("Filter by match score", color = HarborColors.InkMuted, fontSize = 12.sp)
                }

                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val twoCols = maxWidth >= 460.dp
                    val matchDisabled = !signedIn || options.minMatch == null
                    if (twoCols) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                DiscoverySlider(
                                    label = "Minimum match",
                                    value = options.minMatch ?: 50,
                                    range = 0..100,
                                    suffix = "%",
                                    disabled = matchDisabled,
                                    onChange = { onChange(options.copy(minMatch = it)) },
                                    modifier = Modifier.weight(1f),
                                )
                                DiscoverySlider(
                                    label = "Minimum shared titles",
                                    value = options.minShared,
                                    range = 1..500,
                                    disabled = matchDisabled,
                                    onChange = { onChange(options.copy(minShared = it)) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                DiscoverySlider(
                                    label = "Minimum ratings",
                                    value = options.minRatings,
                                    range = 0..1000,
                                    onChange = { onChange(options.copy(minRatings = it)) },
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "Match filters use titles you both rated. A minimum of 0 total ratings includes all accounts.",
                                    color = HarborColors.InkSubtle,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            DiscoverySlider(
                                label = "Minimum match",
                                value = options.minMatch ?: 50,
                                range = 0..100,
                                suffix = "%",
                                disabled = matchDisabled,
                                onChange = { onChange(options.copy(minMatch = it)) },
                            )
                            DiscoverySlider(
                                label = "Minimum shared titles",
                                value = options.minShared,
                                range = 1..500,
                                disabled = matchDisabled,
                                onChange = { onChange(options.copy(minShared = it)) },
                            )
                            DiscoverySlider(
                                label = "Minimum ratings",
                                value = options.minRatings,
                                range = 0..1000,
                                onChange = { onChange(options.copy(minRatings = it)) },
                            )
                            Text(
                                "Match filters use titles you both rated. A minimum of 0 total ratings includes all accounts.",
                                color = HarborColors.InkSubtle,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                            )
                        }
                    }
                }
            }
        }

        // Bottom bar: multi-sort hint + Refresh shuffle button.
        HorizontalDivider(
            modifier = Modifier.padding(top = 16.dp, bottom = 12.dp),
            color = HarborColors.EdgeSoft,
        )
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            if (options.orders.size > 1) {
                Text(
                    "Sorts apply in selection order.",
                    color = HarborColors.InkSubtle,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f),
                )
            }
            val spinTransition = rememberInfiniteTransition(label = "refresh-spin")
            val spinAngle by spinTransition.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(900, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "refresh-angle",
            )
            Row(
                Modifier
                    .heightIn(min = 32.dp)
                    .alpha(if (loading) 0.5f else 1f)
                    .clip(CircleShape)
                    .clickable(enabled = !loading, onClick = onRefresh)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = HarborColors.InkMuted,
                    modifier = Modifier
                        .size(14.dp)
                        .rotate(if (loading) spinAngle else 0f),
                )
                Text("Refresh", color = HarborColors.InkMuted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun DiscoverySearchInput(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(HarborColors.Canvas)
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            Icons.Rounded.Search,
            contentDescription = null,
            tint = HarborColors.InkSubtle,
            modifier = Modifier.size(17.dp),
        )
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    "Search by name or @handle",
                    color = HarborColors.InkSubtle,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 14.sp),
                cursorBrush = SolidColor(HarborColors.Accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun DiscoverySortBar(
    options: DiscoveryOptions,
    reviewsOnly: Boolean,
    ascending: Boolean,
    onToggleReviewDirection: () -> Unit,
    onToggleOrder: (DiscoveryOrder) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectionLabel = if (options.orders.isNotEmpty()) {
        options.orders.joinToString(" \u00B7 ") { it.label }
    } else {
        "Sort by"
    }

    Row(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(HarborColors.Canvas)
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Review direction toggle button (active only when Written reviews is the sole sort).
        Box(
            Modifier
                .size(32.dp)
                .alpha(if (reviewsOnly) 1f else 0.4f)
                .clip(CircleShape)
                .clickable(enabled = reviewsOnly, onClick = onToggleReviewDirection),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = when {
                    !reviewsOnly -> Icons.Rounded.SwapVert
                    ascending -> Icons.Rounded.ArrowUpward
                    else -> Icons.Rounded.ArrowDownward
                },
                contentDescription = when {
                    !reviewsOnly -> "Select only Written reviews to change order"
                    ascending -> "Show most written reviews first"
                    else -> "Show least written reviews first"
                },
                tint = HarborColors.InkMuted,
                modifier = Modifier.size(16.dp),
            )
        }

        Box(Modifier.weight(1f)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = true }
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    selectionLabel,
                    color = if (options.orders.isNotEmpty()) HarborColors.Ink else HarborColors.InkMuted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Sort people",
                    tint = HarborColors.InkSubtle,
                    modifier = Modifier.size(18.dp),
                )
            }

            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                containerColor = HarborColors.Elevated,
            ) {
                DiscoveryOrder.entries.forEach { order ->
                    val selected = order in options.orders
                    DropdownMenuItem(
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    order.label,
                                    color = if (selected) HarborColors.Accent else HarborColors.Ink,
                                    fontSize = 13.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f),
                                )
                                if (selected) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = HarborColors.Accent,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        },
                        onClick = { onToggleOrder(order) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoverySlider(
    label: String,
    value: Int,
    range: IntRange,
    suffix: String = "",
    disabled: Boolean = false,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .alpha(if (disabled) 0.4f else 1f),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = HarborColors.InkMuted, fontSize = 12.sp)
            Text("$value$suffix", color = HarborColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        Slider(
            value = value.toFloat().coerceIn(range.first.toFloat(), range.last.toFloat()),
            onValueChange = { onChange(it.roundToInt().coerceIn(range.first, range.last)) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            enabled = !disabled,
            colors = SliderDefaults.colors(
                thumbColor = HarborColors.Accent,
                activeTrackColor = HarborColors.Accent,
                inactiveTrackColor = HarborColors.Raised,
                disabledThumbColor = HarborColors.InkSubtle,
                disabledActiveTrackColor = HarborColors.InkSubtle,
                disabledInactiveTrackColor = HarborColors.Raised,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp),
        )
    }
}
