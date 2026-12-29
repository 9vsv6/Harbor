package app.harbor.android.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Gif
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.AppSettings
import app.harbor.android.data.PlayerPrefs
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.delay

/** What the "More" menu can do with the stream itself. */
enum class StreamAction { CopyLink, OpenInPlayer, OpenInBrowser, CopyMagnet, SaveSubtitle }

private val Raised = Color(0xFF323337)
private val Faint = Color(0x99FFFFFF)
private val Line = Color(0x14FFFFFF)

// ---- The buttons ----

/** Whether [tool] can do something for this video, on this device and with this engine. */
@Composable
private fun available(tool: PlayerTool, state: PlayerState, canCast: Boolean): Boolean = when (tool) {
    PlayerTool.Chapters -> state.chapters.isNotEmpty()
    PlayerTool.Shaders -> state.anime4kAvailable
    PlayerTool.Processing -> processorChosen()
    PlayerTool.Cast -> canCast
    PlayerTool.Previous -> state.previous != null
    PlayerTool.Loop, PlayerTool.Jump -> state.durationMs > 0
    PlayerTool.Dials -> state.pictureDials
    else -> true
}

/** The tools of one bar, in order. */
@Composable
internal fun ToolButtons(place: ToolPlace, state: PlayerState, prefs: PlayerPrefs, actions: PlayerActions, canCast: Boolean, onTouch: () -> Unit) {
    for (tool in ToolLayout.at(place, state.settings)) {
        if (!available(tool, state, canCast)) continue
        val press = { onTouch(); use(tool, state, actions) }
        val open = tool.panel != null && state.panel == tool.panel || tool == PlayerTool.Queue && state.queueOpen || tool == PlayerTool.Subtitles && state.panel == Panel.SubStyle
        if (tool == PlayerTool.Shaders) {
            if (state.settings.smartPicture) Text("Smart picture", color = Color.White, fontSize = 12.sp,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = press).padding(8.dp))
            else Anime4KPill(prefs, open, press)
        } else ToolIcon(painter(tool, state), nameOf(tool, state), open, dot = marked(tool, state, prefs), onClick = press)
    }
}

/** Does what a tool's button does: opens its menu, or acts at once. */
private fun use(tool: PlayerTool, state: PlayerState, actions: PlayerActions) {
    val panel = tool.panel
    if (panel != null) {
        toggle(state, panel)
        if (tool == PlayerTool.Sources) actions.loadSources()
        return
    }
    state.panel = null
    when (tool) {
        PlayerTool.Queue -> state.queueOpen = true
        PlayerTool.Stats -> actions.toggleStats()
        PlayerTool.Screenshot -> actions.takeScreenshot()
        PlayerTool.Gif -> actions.toggleGif()
        PlayerTool.Pip -> actions.enterPip()
        PlayerTool.Previous -> actions.playPrevious()
        PlayerTool.Reload -> actions.reloadSource()
        PlayerTool.Lock -> state.locked = true
        else -> Unit
    }
}

private val PlayerTool.panel: Panel? get() = when (this) {
    PlayerTool.Clip -> Panel.Clip
    PlayerTool.Sources -> Panel.Sources
    PlayerTool.Audio -> Panel.Audio
    PlayerTool.Subtitles -> Panel.Subtitles
    PlayerTool.Chapters -> Panel.Chapters
    PlayerTool.Shaders -> Panel.Anime4K
    PlayerTool.Volume -> Panel.Volume
    PlayerTool.AutoSkip -> Panel.AutoSkip
    PlayerTool.Speed -> Panel.Speed
    PlayerTool.Shape -> Panel.Picture
    PlayerTool.Processing -> Panel.Processing
    PlayerTool.Cast -> Panel.Cast
    PlayerTool.Loop -> Panel.Loop
    PlayerTool.Jump -> Panel.Jump
    PlayerTool.Sleep -> Panel.Sleep
    PlayerTool.Dials -> Panel.Dials
    else -> null
}

/** The green dot: this tool is changing something now. */
private fun marked(tool: PlayerTool, state: PlayerState, prefs: PlayerPrefs): Boolean = when (tool) {
    PlayerTool.Subtitles -> state.settings.subIndicatorDot && state.subChoice != SubChoice.Off
    PlayerTool.Speed -> state.speed != 1f
    PlayerTool.Shape -> state.fit != Fit.Fit
    PlayerTool.Stats -> state.showStats
    PlayerTool.Gif -> state.capture is CaptureStatus.Recording
    PlayerTool.AutoSkip -> autoSkips(state.settings, prefs) > 0
    PlayerTool.Loop -> state.loop.active
    PlayerTool.Sleep -> state.sleepAt != null
    PlayerTool.Dials -> state.settings.run { picBrightness != 0 || picContrast != 0 || picSaturation != 0 || picGamma != 0 }
    else -> false
}

private fun nameOf(tool: PlayerTool, state: PlayerState): String = if (tool == PlayerTool.Shaders && state.settings.smartPicture) "Smart picture" else tool.label

@Composable
private fun painter(tool: PlayerTool, state: PlayerState): Painter =
    if (tool == PlayerTool.Chapters) painterResource(R.drawable.pl_list_tree) else rememberVectorPainter(icon(tool, state))

private fun icon(tool: PlayerTool, state: PlayerState): ImageVector = when (tool) {
    PlayerTool.Stats -> Icons.Rounded.QueryStats
    PlayerTool.Screenshot -> Icons.Rounded.PhotoCamera
    PlayerTool.Gif -> Icons.Rounded.Gif
    PlayerTool.Clip -> Icons.Rounded.ContentCut
    PlayerTool.Lock -> Icons.Rounded.Lock
    PlayerTool.Queue -> Icons.AutoMirrored.Rounded.PlaylistPlay
    PlayerTool.Sources -> Icons.Rounded.SwapHoriz
    PlayerTool.Audio -> Icons.Outlined.Translate
    PlayerTool.Subtitles, PlayerTool.Chapters -> Icons.Outlined.ClosedCaption
    PlayerTool.Shaders -> Icons.Rounded.HighQuality
    PlayerTool.Volume -> if (state.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp
    PlayerTool.AutoSkip -> Icons.Rounded.FastForward
    PlayerTool.Speed -> Icons.Outlined.Speed
    PlayerTool.Shape -> Icons.Outlined.AspectRatio
    PlayerTool.Processing -> Icons.Outlined.Devices
    PlayerTool.Pip -> Icons.Outlined.PictureInPictureAlt
    PlayerTool.Cast -> Icons.Rounded.Cast
    PlayerTool.Previous -> Icons.Rounded.SkipPrevious
    PlayerTool.Loop -> Icons.Rounded.Repeat
    PlayerTool.Jump -> Icons.Rounded.Update
    PlayerTool.Sleep -> Icons.Rounded.Bedtime
    PlayerTool.Dials -> Icons.Rounded.Tune
    PlayerTool.Reload -> Icons.Rounded.Refresh
}

/** The button that is always there: everything not on a bar, the stream's own actions, and the layout. */
@Composable
internal fun MoreButton(state: PlayerState, onTouch: () -> Unit) =
    ToolIcon(Icons.Rounded.MoreHoriz, "More", state.panel == Panel.More || state.panel == Panel.Layout) { onTouch(); toggle(state, Panel.More) }

/** "4K HDR", measured from the picture; the source's own word for it until that is known, if you asked to see it. */
@Composable
internal fun QualityBadge(state: PlayerState) {
    val measured = state.measuredQuality.takeIf { state.settings.playerQualityBadge }
    val quality = listOfNotNull(measured, state.videoRange.takeIf { measured != null }).joinToString(" ").ifEmpty { state.quality.takeIf { state.settings.qualityInPlayer } ?: return }
    Box(Modifier.padding(start = 10.dp, end = 6.dp).size(width = 2.dp, height = 13.dp).background(HarborColors.Accent))
    androidx.compose.material3.Text(quality, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}

/** The time now and when the video ends at this speed, for the line under the title. */
@Composable
internal fun ClockLine(state: PlayerState) {
    if (!state.settings.playerClock) return
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(10_000); tick++ } }
    val format = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
    // Read when the clock ticks or playback starts and stops, not on every step of the position.
    val line = remember(tick, state.playing, state.speed, state.durationMs) {
        val now = System.currentTimeMillis()
        val left = state.durationMs - androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { state.positionMs }
        val ends = if (state.durationMs > 0) I18n.tr("Ends {time}").replace("{time}", format.format(now + (left / state.speed.coerceAtLeast(0.1f)).toLong())) else null
        listOfNotNull(format.format(now), ends).joinToString("  \u00B7  ")
    }
    androidx.compose.material3.Text(line, color = Faint, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
}

// ---- Over the video ----

/** What stays on screen with the controls hidden: the recording pill, and the stats. */
@Composable
internal fun BoxScope.PlayerToolOverlays(state: PlayerState, actions: PlayerActions) {
    if (state.showStats) StatsPanel(state, actions, Modifier.align(Alignment.TopEnd).padding(top = if (state.controlsVisible) 66.dp else 16.dp, end = 16.dp, bottom = 16.dp))
    val capture = state.capture
    Column(Modifier.align(Alignment.TopCenter).padding(top = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (capture != null) Pill {
            when (capture) {
                is CaptureStatus.Recording -> {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFFEF4444)))
                    androidx.compose.material3.Text(clock(capture.seconds * 1000L), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    PillButton("Stop") { actions.toggleGif() }
                    PillButton("Discard") { actions.discardGif() }
                }
                CaptureStatus.SavingGif -> Text("Saving GIF…", color = Color.White, fontSize = 13.sp)
                CaptureStatus.SavingClip -> Text("Saving clip…", color = Color.White, fontSize = 13.sp)
            }
        }
        if (state.loop.active && state.controlsVisible && !state.locked) Pill {
            Icon(Icons.Rounded.Repeat, null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
            androidx.compose.material3.Text(loopText(state.loop), color = Color.White, fontSize = 13.sp)
            PillButton("Clear") { state.loop = AbLoop() }
        }
    }
}

private fun loopText(loop: AbLoop) = I18n.tr("Looping {a} – {b}").replace("{a}", clock(loop.a ?: 0)).replace("{b}", clock(loop.b ?: 0))

@Composable
private fun Pill(content: @Composable () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(Color(0xD9000000)).border(1.dp, Line, CircleShape).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) { content() }
}

@Composable
private fun PillButton(label: String, onClick: () -> Unit) = Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
    modifier = Modifier.clip(CircleShape).background(Color(0x24FFFFFF)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp))

/** stats-overlay.tsx: what the engine is doing, once a second. A tap closes it. */
@Composable
private fun StatsPanel(state: PlayerState, actions: PlayerActions, modifier: Modifier) {
    Column(
        modifier.widthIn(max = 340.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Canvas.copy(alpha = 0.9f))
            .clickable { actions.toggleStats() }.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text("Playback stats", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 3.dp))
        StatRow("Engine", state.engineName)
        state.statsRows.forEach { (label, value) -> StatRow(label, value) }
        state.audioTracks.firstOrNull { it.selected }?.let { StatRow("Audio track", it.label) }
        when (val choice = state.subChoice) {
            is SubChoice.Embedded -> state.embeddedSubs.firstOrNull { it.key == choice.key }?.label
            is SubChoice.Addon -> app.harbor.android.data.SubtitleNames.title(choice.subtitle)
            SubChoice.Off -> null
        }?.let { StatRow("Subtitle track", it) }
        state.smartPlan?.let { plan ->
            StatRow("Smart picture", plan.summary())
            plan.upscaler?.let { StatRow("Upscaler", it) }
        }
        if (state.smartShaderNames.isNotEmpty()) StatRow("Shaders", state.smartShaderNames.joinToString(" · "))
        if (state.speed != 1f) StatRow("Speed", "${state.speed}×")
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, color = Faint, fontSize = 11.sp, lineHeight = 14.sp, modifier = Modifier.width(112.dp))
        androidx.compose.material3.Text(value, color = Color.White, fontSize = 11.sp, lineHeight = 14.sp)
    }
}

// ---- The menus ----

/** Everything that isn't on a bar, then what the release's "•••" does with the stream. */
@Composable
internal fun ColumnScope.MoreMenu(state: PlayerState, prefs: PlayerPrefs, actions: PlayerActions, canCast: Boolean) = PopoverFrame("More", null, onClose = { state.panel = null }) {
    val streamActions = remember(state.currentUrl, state.subChoice) { actions.streamActions() }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(8.dp)) {
        for (tool in ToolLayout.at(ToolPlace.More, state.settings)) {
            if (available(tool, state, canCast)) MenuRow(painter(tool, state), nameOf(tool, state), marked(tool, state, prefs)) { use(tool, state, actions) }
        }
        if (streamActions.isNotEmpty()) Divider()
        for (action in streamActions) {
            val (icon, label) = when (action) {
                StreamAction.CopyLink -> Icons.Rounded.ContentCopy to "Copy stream link"
                StreamAction.OpenInPlayer -> Icons.AutoMirrored.Rounded.OpenInNew to "Open in another player"
                StreamAction.OpenInBrowser -> Icons.Rounded.Public to "Open stream in browser"
                StreamAction.CopyMagnet -> Icons.Rounded.Link to "Copy magnet link"
                StreamAction.SaveSubtitle -> Icons.Rounded.Download to "Download subtitle"
            }
            MenuRow(rememberVectorPainter(icon), label, false) { state.panel = null; actions.useStream(action) }
        }
        Divider()
        MenuRow(rememberVectorPainter(Icons.Rounded.DashboardCustomize), "Edit player layout", false) { state.panel = Panel.Layout }
    }
}

@Composable
private fun Divider() = Box(Modifier.padding(horizontal = 10.dp, vertical = 5.dp).fillMaxWidth().height(1.dp).background(Line))

@Composable
private fun MenuRow(icon: Painter, label: String, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = Color(0xD9FFFFFF), modifier = Modifier.size(19.dp))
        Text(label, color = Color(0xE6FFFFFF), fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (on) Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF22C55E)))
    }
}

/** Where each button goes, and the small lines you can turn on. */
@Composable
internal fun ColumnScope.LayoutEditor(state: PlayerState, actions: PlayerActions) = PopoverFrame(
    "Edit player layout", null, onBack = { state.panel = Panel.More }, onClose = { state.panel = null },
    actions = {
        Text("Reset", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { actions.updateSettings(ToolLayout::reset) }.padding(horizontal = 10.dp, vertical = 7.dp))
    },
) {
    val settings = state.settings
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp)) {
        SwitchRow("Video quality", settings.playerQualityBadge) { on -> actions.updateSettings { s -> s.withPlayerTools { it.copy(playerQualityBadge = on) } } }
        SwitchRow("Local time", settings.playerClock) { on -> actions.updateSettings { s -> s.withPlayerTools { it.copy(playerClock = on) } } }
        SwitchRow("Show remaining time", settings.playerTimeLeft) { on -> actions.updateSettings { s -> s.withPlayerTools { it.copy(playerTimeLeft = on) } } }
        Divider()
        for (tool in PlayerTool.entries) {
            val here = ToolLayout.placeOf(tool, settings)
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(painter(tool, state), null, tint = Color(0xD9FFFFFF), modifier = Modifier.size(18.dp))
                Text(nameOf(tool, state), color = Color(0xE6FFFFFF), fontSize = 13.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Row(Modifier.clip(RoundedCornerShape(8.dp)).background(Raised).padding(2.dp)) {
                    ToolPlace.entries.forEach { place ->
                        val on = place == here
                        Text(place.label, color = if (on) Color(0xFF121316) else Faint, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(if (on) Color.White else Color.Transparent)
                                .clickable { actions.updateSettings { ToolLayout.moved(tool, place, it) } }.padding(horizontal = 9.dp, vertical = 7.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (on) Raised else Color.Transparent).clickable { onChange(!on) }.padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = if (on) Color.White else Color(0xCCFFFFFF), fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
        Box(
            Modifier.size(19.dp).clip(RoundedCornerShape(5.dp)).background(if (on) HarborColors.Accent else Color.Transparent)
                .then(if (on) Modifier else Modifier.border(1.5.dp, Color(0x59FFFFFF), RoundedCornerShape(5.dp))),
            contentAlignment = Alignment.Center,
        ) { if (on) Icon(Icons.Rounded.Check, null, tint = Color(0xFF121316), modifier = Modifier.size(13.dp)) }
    }
}

/** How many kinds of segment skip by themselves; ads only count while Harbor looks for them. */
internal fun autoSkips(settings: AppSettings, prefs: PlayerPrefs): Int =
    listOf(prefs.autoSkipIntro, settings.autoSkipRecap, settings.autoSkipOutro, settings.autoSkipAd && settings.adSkipEnabled).count { it }

@Composable
internal fun ColumnScope.AutoSkipMenu(state: PlayerState, prefs: PlayerPrefs, actions: PlayerActions) = PopoverFrame("Auto-skip", null, onClose = { state.panel = null }) {
    val settings = state.settings
    val ads = settings.adSkipEnabled
    val all = autoSkips(settings, prefs) == if (ads) 4 else 3
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SwitchRow("All", all) { on ->
            actions.updatePrefs { it.copy(autoSkipIntro = on) }
            // Ads are left alone while Harbor isn't looking for them: the switch for them isn't shown.
            actions.updateSettings { it.copy(autoSkipRecap = on, autoSkipOutro = on, autoSkipAd = if (it.adSkipEnabled) on else it.autoSkipAd) }
        }
        Divider()
        SwitchRow("Intros", prefs.autoSkipIntro) { on -> actions.updatePrefs { it.copy(autoSkipIntro = on) } }
        SwitchRow("Recaps", settings.autoSkipRecap) { on -> actions.updateSettings { it.copy(autoSkipRecap = on) } }
        SwitchRow("Credits", settings.autoSkipOutro) { on -> actions.updateSettings { it.copy(autoSkipOutro = on) } }
        if (ads) SwitchRow("Injected ads", settings.autoSkipAd) { on -> actions.updateSettings { it.copy(autoSkipAd = on) } }
    }
}

/** volume-popover: an upright slider that goes past 100% where the engine can, and mute under it. */
@Composable
internal fun VolumeMenu(state: PlayerState, actions: PlayerActions) {
    val max = remember { actions.maxVolume().coerceAtLeast(1f) }
    var level by remember { mutableFloatStateOf(actions.playerVolume()) }
    var touched by remember { mutableIntStateOf(0) }
    LaunchedEffect(touched) { delay(2_500); if (state.panel == Panel.Volume) state.panel = null }
    fun set(to: Float) { touched++; level = snappedVolume(to.coerceIn(0f, max)); actions.setPlayerVolume(level) }
    val shown = if (state.muted) 0f else level
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.Text("${Math.round(shown * 100)}%", color = if (shown > 1f) HarborColors.Accent else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Box(
            Modifier.width(48.dp).height(150.dp).pointerInput(max) {
                awaitEachGesture {
                    fun at(y: Float) = (1f - y / size.height) * max
                    val down = awaitFirstDown()
                    down.consume()
                    set(at(down.position.y))
                    drag(down.id) { it.consume(); set(at(it.position.y)) }
                }
            },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(Modifier.width(8.dp).fillMaxHeight().clip(CircleShape).background(Color(0x26FFFFFF)))
            Box(Modifier.width(8.dp).fillMaxHeight((shown / max).coerceIn(0f, 1f)).clip(CircleShape).background(if (shown > 1f) HarborColors.Accent else Color.White))
            // Where full volume ends and the boost begins.
            if (max > 1f) Box(Modifier.fillMaxHeight(1f / max), contentAlignment = Alignment.TopCenter) { Box(Modifier.size(width = 18.dp, height = 2.dp).background(Color(0x99FFFFFF))) }
        }
        Box(Modifier.size(42.dp).clip(CircleShape).background(if (state.muted) Raised else Color.Transparent).clickable {
            // Unmuting something turned all the way down would change nothing you can hear.
            if (!state.muted && level <= 0f) set(1f) else { touched++; actions.toggleMute() }
        }, contentAlignment = Alignment.Center) {
            Icon(if (state.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, if (state.muted) "Unmute" else "Mute", tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
internal fun ColumnScope.LoopMenu(state: PlayerState) = PopoverFrame("A-B loop", null, onClose = { state.panel = null }) {
    val loop = state.loop
    Column(Modifier.padding(8.dp)) {
        LoopRow("Set loop start (A)", loop.a) { state.loop = loop.from(state.positionMs) }
        LoopRow("Set loop end (B)", loop.b, enabled = loop.a != null) { state.loop = loop.to(state.positionMs, state.durationMs) }
        if (loop.a != null) LoopRow("Clear", null) { state.loop = AbLoop() }
    }
}

@Composable
private fun LoopRow(label: String, at: Long?, enabled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = if (enabled) Color(0xE6FFFFFF) else Color(0x59FFFFFF), fontSize = 14.sp, modifier = Modifier.weight(1f))
        at?.let { androidx.compose.material3.Text(clock(it), color = HarborColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.JumpMenu(state: PlayerState, actions: PlayerActions) = PopoverFrame("Jump to", null, onClose = { state.panel = null }) {
    fun go(ms: Long) { state.panel = null; actions.seekTo(ms) }
    val targets = jumpTargets(state.durationMs)
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(8.dp)) {
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = 3, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            targets.filter { it.first in 1..99 }.forEach { (percent, ms) ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Raised).clickable { go(ms) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.material3.Text("$percent%", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    androidx.compose.material3.Text(clock(ms), color = Faint, fontSize = 11.sp)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        LoopRow("Jump to start", null) { go(0) }
        LoopRow("Jump to end", null) { targets.lastOrNull()?.let { go(it.second) } }
    }
}

/** clip-chooser.tsx: how much of what just played to keep. */
@Composable
internal fun ColumnScope.ClipMenu(state: PlayerState, actions: PlayerActions) = PopoverFrame("Save video clip", null, onClose = { state.panel = null }) {
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(8.dp)) {
        for (seconds in listOf(10, 20, 30, 60, 120)) {
            LoopRow(I18n.tr("Save the last {n} seconds").replace("{n}", "$seconds"), null) { state.panel = null; actions.saveClip(seconds) }
        }
    }
}

/** picture-bar.ts: the Picture settings, seen as you move them. */
@Composable
internal fun ColumnScope.PictureDials(state: PlayerState, actions: PlayerActions) = PopoverFrame(
    "Picture adjustments", null, onClose = { state.panel = null },
    actions = {
        Text("Reset", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { actions.setPicture(0, 0, 0, 0) }.padding(horizontal = 10.dp, vertical = 7.dp))
    },
) {
    val s = state.settings
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Dial("Brightness", s.picBrightness) { actions.setPicture(it, s.picContrast, s.picSaturation, s.picGamma) }
        Dial("Contrast", s.picContrast) { actions.setPicture(s.picBrightness, it, s.picSaturation, s.picGamma) }
        Dial("Saturation", s.picSaturation) { actions.setPicture(s.picBrightness, s.picContrast, it, s.picGamma) }
        Dial("Gamma", s.picGamma) { actions.setPicture(s.picBrightness, s.picContrast, s.picSaturation, it) }
    }
}

@Composable
private fun Dial(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color(0xE6FFFFFF), fontSize = 13.sp, modifier = Modifier.weight(1f))
        androidx.compose.material3.Text(if (value > 0) "+$value" else "$value", color = Faint, fontSize = 12.sp)
    }
    Slider(
        value.toFloat(), { v -> Math.round(v).let { if (it != value) onChange(it) } }, valueRange = -100f..100f,
        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = HarborColors.Accent, inactiveTrackColor = Color(0x26FFFFFF)),
        modifier = Modifier.fillMaxWidth().height(36.dp),
    )
}
