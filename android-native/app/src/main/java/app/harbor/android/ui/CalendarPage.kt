package app.harbor.android.ui

import app.harbor.android.ui.theme.harborPage
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import app.harbor.android.i18n.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.CalendarItem
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import coil.compose.AsyncImage
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

/**
 * The Calendar on phones and tablets: a month of posters, and under it (beside it where the screen is
 * wide) the chosen day's releases, then the rest of the month's in order.
 */
@Composable
internal fun CalendarPage(
    month: YearMonth, onMonth: (YearMonth) -> Unit, onBack: (() -> Unit)?,
    sources: List<CalendarSource>, source: CalendarSource, onSource: (CalendarSource) -> Unit,
    monday: Boolean, onMonday: (Boolean) -> Unit,
    large: Boolean, onLarge: (Boolean) -> Unit,
    loading: Boolean, notice: CalendarNotice?,
    grouped: Map<LocalDate, List<CalendarItem>>, onOpen: (CalendarItem) -> Unit,
    filters: LazyListScope.() -> Unit,
) {
    val today = LocalDate.now()
    var picked by rememberSaveable(month) { mutableStateOf<LocalDate?>(null) }
    // Today, or in another month its first day with something out.
    val day = picked ?: today.takeIf { YearMonth.from(it) == month } ?: grouped.keys.minOrNull() ?: month.atDay(1)
    var options by remember { mutableStateOf(false) }
    val hasFilters = source in setOf(CalendarSource.All, CalendarSource.Anime, CalendarSource.SimklPremieres, CalendarSource.Custom)
    val tablet = tabletLayout()

    BoxWithConstraints(Modifier.fillMaxSize().harborPage().statusBarsPadding()) {
        val beside = maxWidth >= 700.dp && maxWidth > maxHeight
        val columns = if (!beside && maxWidth >= 640.dp) 2 else 1
        val top: LazyListScope.() -> Unit = {
            item(key = "title") {
                Row(Modifier.padding(top = 8.dp).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.offset(x = (-8).dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.Ink) }
                    Text("Calendar", color = HarborColors.Ink, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
                }
            }
            item(key = "sources") {
                val row = androidx.compose.foundation.lazy.rememberLazyListState()
                // The chosen source scrolls into full view when it sits past the edge.
                androidx.compose.runtime.LaunchedEffect(source, sources) {
                    val index = sources.indexOf(source).takeIf { it >= 0 } ?: return@LaunchedEffect
                    val info = row.layoutInfo
                    val pill = info.visibleItemsInfo.firstOrNull { it.index == index }
                    if (pill == null || pill.offset < 0 || pill.offset + pill.size > info.viewportEndOffset - info.afterContentPadding) row.animateScrollToItem(index)
                }
                LazyRow(Modifier.bleed(16.dp), state = row, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(sources, key = { it.name }) { s -> PagePill(s.label, s == source) { onSource(s) } }
                }
            }
            if (hasFilters) item(key = "filters") {
                LazyRow(Modifier.bleed(16.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = filters)
            }
            item(key = "month") {
                MonthCard(month, onMonth, today, day, { picked = it }, grouped, monday, large, loading) { options = true }
            }
        }
        val list: LazyListScope.() -> Unit = {
            when {
                notice != null -> item(key = "notice") { EmptyShell(notice.heading, notice.body, notice.action, notice.onAction) }
                loading -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp)) }
                }
                else -> {
                    val out = grouped[day].orEmpty()
                    dayHeader(day, today, out.size)
                    if (out.isEmpty()) item(key = "none") { Text("Nothing out on this day.", color = HarborColors.InkMuted, fontSize = 14.sp) }
                    releases(day, out, columns, source, onOpen)
                    grouped.keys.filter { it > day }.sorted().forEach { later ->
                        dayHeader(later, today, grouped.getValue(later).size)
                        releases(later, grouped.getValue(later), columns, source, onOpen)
                    }
                    // Nothing left to come: what already came out, latest first, instead of a blank page.
                    if (picked == null && grouped.keys.none { it >= day }) {
                        item(key = "earlier") { Text("Earlier this month", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp)) }
                        grouped.keys.sortedDescending().forEach { past ->
                            dayHeader(past, today, grouped.getValue(past).size)
                            releases(past, grouped.getValue(past), columns, source, onOpen)
                        }
                    }
                }
            }
        }
        val spacing = Arrangement.spacedBy(12.dp)
        if (beside) Row(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(1.15f).fillMaxHeight(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 110.dp), verticalArrangement = spacing, content = top)
            // On tablets the app's search bar sits over this side's top.
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(start = 8.dp, end = 16.dp, top = if (tablet) 72.dp else 8.dp, bottom = 110.dp), verticalArrangement = spacing, content = list)
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 110.dp), verticalArrangement = spacing) { top(); list() }
    }
    if (options) CalendarOptions(monday, onMonday, large, onLarge) { options = false }
}

private fun LazyListScope.dayHeader(day: LocalDate, today: LocalDate, count: Int) = item(key = "d$day") {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val date = day.format(DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(I18n.locale, "EEEEdMMMM"), I18n.locale))
        val near = when (day) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; else -> null }
        if (near != null) Text(near, color = HarborColors.Accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(date, color = if (near != null) HarborColors.InkMuted else HarborColors.Ink, fontSize = if (near != null) 14.sp else 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (count > 0) Text("$count", color = HarborColors.InkSubtle, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

private fun LazyListScope.releases(day: LocalDate, out: List<CalendarItem>, columns: Int, source: CalendarSource, onOpen: (CalendarItem) -> Unit) =
    // By place, not by id: one title can have several episodes out in a day.
    items(out.chunked(columns).withIndex().toList(), key = { "$day.${it.index}" }) { (_, row) ->
        Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { ReleaseCard(it, source != CalendarSource.Anime, Modifier.weight(1f).fillMaxHeight()) { onOpen(it) } }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }

@Composable
private fun ReleaseCard(item: CalendarItem, tag: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.clip(shape).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, shape).clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.width(56.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
            Text(item.meta.name.take(1).uppercase(), color = HarborColors.InkSubtle, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            TitlePoster(item.meta, null, Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            NameText(item.meta.name, color = HarborColors.Ink, fontSize = 15.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.kind == "episode" || item.kind == "anime") Text(item.label, color = HarborColors.InkMuted, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (tag) TypeTagLabel(item, 9.5f)
                // In the phone's own 12 or 24 hour clock when the exact moment is known.
                (item.atMs?.let { app.harbor.android.ui.live.clockTime(LocalContext.current, it) } ?: item.time)?.let { Text(it + (countdown(item.atMs) ?: ""), color = HarborColors.InkSubtle, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)) }
                if (item.rating > 0) Text("★ ${"%.1f".format(item.rating)}", color = HarborColors.InkMuted, fontSize = 12.5.sp, maxLines = 1)
            }
        }
    }
}

/** The month: its name between the arrows, then its days. A swipe turns the page too. */
@Composable
private fun MonthCard(
    month: YearMonth, onMonth: (YearMonth) -> Unit, today: LocalDate, day: LocalDate, onDay: (LocalDate) -> Unit,
    grouped: Map<LocalDate, List<CalendarItem>>, monday: Boolean, large: Boolean, loading: Boolean, onOptions: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val turn by rememberUpdatedState { forward: Boolean -> onMonth(month.plusMonths(if (forward) 1 else -1)) }
    Column(
        Modifier.fillMaxWidth().clip(shape).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, shape)
            .pointerInput(rtl) {
                var moved = 0f
                detectHorizontalDragGestures(
                    onDragStart = { moved = 0f },
                    onDragEnd = { if (kotlin.math.abs(moved) > 56.dp.toPx()) turn((moved < 0) != rtl) },
                ) { change, x -> change.consume(); moved += x }
            }.padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month") { turn(false) }
            RoundIcon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month") { turn(true) }
            Text(
                "${month.month.getDisplayName(TextStyle.FULL_STANDALONE, I18n.locale).replaceFirstChar { it.titlecase(I18n.locale) }} ${month.year}",
                color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
            )
            if (YearMonth.from(today) != month || day != today) Text(
                "Today", color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(HarborColors.Raised).clickable { onMonth(YearMonth.from(today)); onDay(today) }.padding(horizontal = 14.dp, vertical = 8.dp),
            )
            RoundIcon(Icons.Rounded.Tune, "Calendar options", onOptions)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            weekdays(monday).forEach {
                Text(it.getDisplayName(TextStyle.SHORT, I18n.locale), color = HarborColors.InkSubtle, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.weight(1f).padding(bottom = 2.dp))
            }
        }
        val lead = (month.atDay(1).dayOfWeek.value - (if (monday) DayOfWeek.MONDAY else DayOfWeek.SUNDAY).value + 7) % 7
        val cells = List<LocalDate?>(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        cells.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { date ->
                    val size = Modifier.weight(1f).aspectRatio(if (large) 2f / 3f else 0.9f)
                    if (date == null) Spacer(size) else DayTile(date, date == day, date == today, grouped[date].orEmpty(), loading, size) { onDay(date) }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DayTile(date: LocalDate, chosen: Boolean, today: Boolean, out: List<CalendarItem>, loading: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    val poster = out.firstNotNullOfOrNull { it.meta.poster }
    Box(
        modifier.clip(shape).background(if (out.isNotEmpty()) HarborColors.Raised else HarborColors.Elevated.copy(alpha = if (loading) 0.25f else 0.5f))
            .then(if (chosen) Modifier.border(2.dp, HarborColors.Accent, shape) else Modifier)
            .clickable(onClick = onClick).semantics { contentDescription = "${date.dayOfMonth}" + if (out.isEmpty()) "" else ", ${out.size}" },
    ) {
        // Under the poster, so a title whose poster is missing still shows.
        if (out.isNotEmpty()) Text(out.first().meta.name.take(1).uppercase(), color = HarborColors.InkSubtle, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
        if (poster != null) {
            AsyncImage(poster, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize().padding(if (chosen) 2.dp else 0.dp).clip(shape))
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color(0x59000000), 0.5f to Color.Transparent, 1f to Color(0x59000000))))
        }
        Box(
            Modifier.align(Alignment.TopStart).padding(4.dp).size(22.dp).clip(CircleShape).background(if (today) HarborColors.Accent else if (out.isNotEmpty()) Color(0x99000000) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Text("${date.dayOfMonth}", color = if (today) HarborColors.OnAccent else if (out.isNotEmpty()) Color.White else HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        if (out.size > 1) Text(
            "+${out.size - 1}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xB3000000)).padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit) =
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) { Icon(icon, label, tint = HarborColors.InkMuted, modifier = Modifier.size(23.dp)) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalendarOptions(monday: Boolean, onMonday: (Boolean) -> Unit, large: Boolean, onLarge: (Boolean) -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 22.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Calendar options", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Column(Modifier.clip(RoundedCornerShape(14.dp)).background(HarborColors.Elevated)) {
                OptionRow("Start week on Monday", monday, onMonday)
                Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
                OptionRow("Large posters", large, onLarge)
            }
        }
    }
}

@Composable
private fun OptionRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = HarborColors.Ink, fontSize = 15.5.sp, modifier = Modifier.weight(1f))
        Switch(on, onCheckedChange = null, colors = settingsSwitchColors())
    }
}
