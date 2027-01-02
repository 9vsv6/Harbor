package app.harbor.android.player

import app.harbor.android.ui.theme.glassWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.layout.IntrinsicSize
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
import app.harbor.android.ui.theme.solid

/** What the "More" menu can do with the stream itself. */
enum class StreamAction { CopyLink, OpenInPlayer, OpenInBrowser, CopyMagnet, SaveSubtitle }

private val Raised get() = PlayerMenuColors.raised(HarborColors.Raised)
private val Faint get() = HarborColors.Tint.copy(alpha = 0.6f)
private val Line get() = PlayerMenuColors.Line

// ---- The buttons ----

/** Whether [tool] can do something for this video, on this device and with this engine. */
@Composable
internal fun available(tool: PlayerTool, state: PlayerState, canCast: Boolean): Boolean = when (tool) {
    PlayerTool.Chapters -> state.chapters.isNotEmpty()
    PlayerTool.Shaders -> state.anime4kAvailable
    PlayerTool.Processing -> processorChosen()
    PlayerTool.Cast -> canCast
    PlayerTool.Loop, PlayerTool.Jump -> state.durationMs > 0
    PlayerTool.Dials -> state.pictureDials
    else -> true
}

/** How many of [tools] have a button right now. */
@Composable
internal fun shownTools(tools: List<PlayerTool>, state: PlayerState, canCast: Boolean): Int {
    var shown = 0
    for (tool in tools) if (available(tool, state, canCast)) shown++
    return shown
}

/** [tools] as buttons, each [modifier] wide. */
@Composable
internal fun ToolButtons(tools: List<PlayerTool>, state: PlayerState, prefs: PlayerPrefs, actions: PlayerActions, canCast: Boolean, modifier: Modifier = Modifier, onTouch: () -> Unit) {
    for (tool in tools) {
        if (!available(tool, state, canCast)) continue
        val press = { onTouch(); use(tool, state, actions) }
        val open = tool.panel != null && state.panel == tool.panel || tool == PlayerTool.Queue && state.queueOpen || tool == PlayerTool.Edit && state.panel == Panel.Layout || tool == PlayerTool.Subtitles && state.panel == Panel.SubStyle
        ToolIcon(painterResource(icon(tool, state)), nameOf(tool, state), open || lit(tool, state, prefs), modifier,
            dot = tool == PlayerTool.Subtitles && marked(tool, state, prefs), note = note(tool, state, prefs), iconSize = if (tool == PlayerTool.Volume) 26.dp else 22.dp, onClick = press)
    }
}

/** What stands beside the icon while a tool is changing something, as on the release's own buttons. */
private fun note(tool: PlayerTool, state: PlayerState, prefs: PlayerPrefs): String? = when (tool) {
    PlayerTool.Speed -> if (state.speed != 1f) state.speed.toString().removeSuffix(".0") + "×" else null
    PlayerTool.AutoSkip -> autoSkips(state.settings, prefs).takeIf { it > 0 }?.toString()
    PlayerTool.Shaders -> if (state.settings.smartPicture) null else Anime4K.Mode.entries.firstOrNull { it.name == prefs.anime4kMode }?.label?.removePrefix("Mode ")
    else -> null
}

/** Lit without its menu being open: the tool is on. */
internal fun lit(tool: PlayerTool, state: PlayerState, prefs: PlayerPrefs): Boolean = when (tool) {
    PlayerTool.Subtitles -> false
    PlayerTool.Shaders -> state.settings.smartPicture || prefs.anime4kMode.isNotEmpty()
    else -> marked(tool, state, prefs)
}

/** Does what a tool's button does: opens its menu, or acts at once. */
internal fun use(tool: PlayerTool, state: PlayerState, actions: PlayerActions) {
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
        PlayerTool.Reload -> actions.reloadSource()
        PlayerTool.Lock -> state.locked = true
        PlayerTool.Edit -> state.panel = Panel.Layout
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

internal fun nameOf(tool: PlayerTool, state: PlayerState): String = if (tool == PlayerTool.Shaders && state.settings.smartPicture) "Smart picture" else tool.label

@Composable
internal fun painter(tool: PlayerTool, state: PlayerState): Painter = painterResource(icon(tool, state))

/** The release's own icons (public/player-icons), and the lucide ones where it draws those. */
private fun icon(tool: PlayerTool, state: PlayerState): Int = when (tool) {
    PlayerTool.Edit -> R.drawable.player_layout
    PlayerTool.Stats -> R.drawable.player_stats
    PlayerTool.Screenshot -> R.drawable.player_screenshot
    PlayerTool.Gif -> R.drawable.player_gif
    PlayerTool.Clip -> R.drawable.player_clip
    PlayerTool.Lock -> R.drawable.player_lock
    PlayerTool.Queue -> R.drawable.player_queue
    PlayerTool.Sources -> R.drawable.player_sources
    PlayerTool.Audio -> R.drawable.player_audio
    PlayerTool.Subtitles -> R.drawable.player_subtitles
    PlayerTool.Chapters -> R.drawable.pl_list_tree
    PlayerTool.Shaders -> R.drawable.player_shader
    // The release has one button for both; ours stand side by side when mpv can run shaders too.
    PlayerTool.Processing -> if (state.anime4kAvailable) R.drawable.player_layers else R.drawable.player_shader
    PlayerTool.AutoSkip -> R.drawable.player_auto_skip
    PlayerTool.Speed -> R.drawable.player_speed
    PlayerTool.Shape -> R.drawable.player_picture
    PlayerTool.Volume -> if (state.muted) R.drawable.player_volume_off else R.drawable.player_volume
    PlayerTool.Pip -> R.drawable.player_pip
    PlayerTool.Cast -> if (state.castingTo != null) R.drawable.player_cast_on else R.drawable.player_cast
    PlayerTool.Loop -> R.drawable.player_loop
    PlayerTool.Jump -> R.drawable.player_jump
    PlayerTool.Sleep -> R.drawable.player_sleep
    PlayerTool.Dials -> R.drawable.player_dials
    PlayerTool.Reload -> R.drawable.player_reload
}

/** The last button of the bar, always there: it opens the panel with every tool that isn't on a bar. */
@Composable
internal fun ToolsButton(state: PlayerState, modifier: Modifier = Modifier, onTouch: () -> Unit) =
    ToolIcon(painterResource(R.drawable.player_tools), "Player tools", state.panel == Panel.Tools, modifier) { onTouch(); toggle(state, Panel.Tools) }

/** "4K HDR", measured from the picture; the source's own word for it until that is known, if you asked to see it. */
@Composable
internal fun QualityBadge(state: PlayerState) {
    val measured = state.measuredQuality.takeIf { state.settings.playerQualityBadge }
    val labels = listOfNotNull(measured, state.videoRange.takeIf { measured != null }).ifEmpty { listOf(state.quality.takeIf { state.settings.qualityInPlayer } ?: return) }
    Row(Modifier.padding(start = 8.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.width(2.5.dp).fillMaxHeight().clip(CircleShape).background(HarborColors.Accent))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            for (label in labels) androidx.compose.material3.Text(label.uppercase(), color = if (label.startsWith("HDR") || label == "DV") Color(0xFFFCD34D) else Color(0xE6FFFFFF),
                fontSize = 12.5.sp, lineHeight = 14.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** The time now and when the video ends at this speed, beside the top tools. */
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
    androidx.compose.material3.Text(line, color = Color(0x99FFFFFF), fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp))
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
            Icon(painterResource(R.drawable.player_loop), null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
            androidx.compose.material3.Text(loopText(state.loop), color = Color.White, fontSize = 13.sp)
            PillButton("Clear") { state.loop = AbLoop() }
        }
    }
}

private fun loopText(loop: AbLoop) = I18n.tr("Looping {a} – {b}").replace("{a}", clock(loop.a ?: 0)).replace("{b}", clock(loop.b ?: 0))

@Composable
private fun Pill(content: @Composable () -> Unit) {
    Row(
        Modifier.glassWindow(CircleShape, Color(0xD9000000), Color(0x66505154)).padding(horizontal = 14.dp, vertical = 6.dp),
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
        modifier.widthIn(max = 340.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xE6000000))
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
        Text(label, color = Color(0x99FFFFFF), fontSize = 11.sp, lineHeight = 14.sp, modifier = Modifier.width(112.dp))
        androidx.compose.material3.Text(value, color = Color.White, fontSize = 11.sp, lineHeight = 14.sp)
    }
}

// ---- The menus ----

/**
 * The release's "•••" menu (context-menu/player-actions.tsx): the title's own actions, saving and syncing,
 * then the stream's links.
 */
@Composable
internal fun ColumnScope.MoreMenu(state: PlayerState, actions: PlayerActions) {
    val streamActions = remember(state.currentUrl, state.subChoice) { actions.streamActions() }
    val repository = (androidx.compose.ui.platform.LocalContext.current.applicationContext as app.harbor.android.HarborApp).repository
    val shelves by repository.shelves.collectAsState()
    var listing by remember { mutableStateOf(false) }
    val meta = state.meta
    fun act(action: StreamAction) { state.panel = null; actions.useStream(action) }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(5.dp)) {
        if (meta != null) {
            val favourite = shelves.favorites.any { it.id == meta.id }
            MenuRow(painterResource(if (favourite) R.drawable.ui_unfavorite else R.drawable.ui_favorite), if (favourite) "Remove from favorites" else "Add to favorites", false) { repository.toggleFavorite(meta) }
            MenuRow(painterResource(R.drawable.ui_list), "Add to list", false) { listing = true }
            Divider()
        }
        if (meta != null && !state.currentUrl.startsWith("file:")) MenuRow(painterResource(R.drawable.player_save), "Download Video", false) { state.panel = null; actions.downloadPlaying() }
        if (StreamAction.SaveSubtitle in streamActions) MenuRow(painterResource(R.drawable.player_save), "Download Subtitle", false) { act(StreamAction.SaveSubtitle) }
        MenuRow(painterResource(R.drawable.player_live), "Live sync", false, enabled = state.subChoice != SubChoice.Off) { state.panel = null; actions.startLiveSync() }
        val links = listOf(
            Triple(StreamAction.OpenInPlayer, R.drawable.player_open, "Open in another player"), Triple(StreamAction.CopyLink, R.drawable.player_link, "Copy stream link"),
            Triple(StreamAction.OpenInBrowser, R.drawable.player_open, "Open stream in browser"), Triple(StreamAction.CopyMagnet, R.drawable.player_magnet, "Copy magnet link"),
        ).filter { it.first in streamActions }
        if (links.isNotEmpty()) Divider()
        for ((action, icon, label) in links) MenuRow(painterResource(icon), label, false) { act(action) }
    }
    if (listing && meta != null) app.harbor.android.ui.AddToListDialog(repository, meta) { listing = false }
}

@Composable
private fun Divider() = Box(Modifier.padding(horizontal = 10.dp, vertical = 5.dp).fillMaxWidth().height(1.dp).background(Line))

@Composable
private fun MenuRow(icon: Painter, label: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val fade = if (enabled) 1f else 0.4f
    Row(
        Modifier.fillMaxWidth().heightIn(min = 38.dp).clip(RoundedCornerShape(9.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 11.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Icon(icon, null, tint = PlayerMenuColors.InkMuted.copy(alpha = fade), modifier = Modifier.size(16.dp))
        Text(label, color = PlayerMenuColors.Ink.copy(alpha = fade), fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f))
        if (on) Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF22C55E)))
    }
}

/** Where each button goes, and the small lines you can turn on. */
@Composable
internal fun ColumnScope.LayoutEditor(state: PlayerState, actions: PlayerActions) = PopoverFrame(
    "Edit player layout", null, onClose = { state.panel = null },
    actions = {
        Text("Reset", color = HarborColors.Tint, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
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
                Icon(painter(tool, state), null, tint = HarborColors.Tint.copy(alpha = 0.851f), modifier = Modifier.size(18.dp))
                Text(nameOf(tool, state), color = HarborColors.Tint.copy(alpha = 0.902f), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Row(Modifier.clip(RoundedCornerShape(8.dp)).background(Raised).padding(2.dp)) {
                    ToolPlace.entries.forEach { place ->
                        val on = place == here
                        Text(place.label, color = if (on) HarborColors.OnSolid else Faint, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            modifier = Modifier.solid(RoundedCornerShape(6.dp), if (on) HarborColors.Solid else Color.Transparent)
                                .clickable { actions.updateSettings { ToolLayout.moved(tool, place, it) } }.padding(horizontal = 6.dp, vertical = 7.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 38.dp).clip(RoundedCornerShape(10.dp)).clickable { onChange(!on) }.padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = if (on) PlayerMenuColors.Ink else PlayerMenuColors.InkMuted, fontSize = 13.5.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal, modifier = Modifier.weight(1f))
        MenuSwitch(on)
    }
}

/** The small spaced capitals over a short menu, in place of a title bar. */
@Composable
private fun MenuLabel(label: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 11.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Text(
            I18n.tr(label).uppercase(), color = PlayerMenuColors.InkSubtle, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            letterSpacing = if (I18n.rtl) androidx.compose.ui.unit.TextUnit.Unspecified else 1.6.sp, modifier = Modifier.weight(1f),
        )
        action?.invoke()
    }
}

/** A short menu's frame: its label over a body that scrolls. */
@Composable
private fun ColumnScope.ShortMenu(label: String, action: (@Composable () -> Unit)? = null, body: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(6.dp)) { MenuLabel(label, action); body() }

@Composable
private fun PickRow(label: String, on: Boolean, hint: String? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 36.dp).clip(shape).then(if (on) Modifier.background(PlayerMenuColors.Raised).border(1.dp, PlayerMenuColors.Edge, shape) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = if (on) PlayerMenuColors.Ink else PlayerMenuColors.InkMuted, fontSize = 13.5.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        hint?.let { Text(it, color = PlayerMenuColors.InkSubtle, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    }
}

/** speed-menu.tsx: the speeds, and the sleep timer beside them. */
@Composable
internal fun ColumnScope.SpeedMenu(state: PlayerState, actions: PlayerActions) {
    val settings = state.settings
    fun sleep(minutes: Int?) { state.panel = null; actions.setSleep(minutes) }
    Row(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).height(IntrinsicSize.Min)) {
        Column(Modifier.weight(1f).padding(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MenuLabel("Speed")
            SpeedStepper(state.speed) { actions.setSpeed(it); state.panel = Panel.Speed }
            // As it was on opening, so the rows don't move while you press the steps.
            val opened = remember { state.speed }
            (settings.playbackSpeeds + settings.slowSpeed + 1f + opened).distinct().sorted().forEach { speed ->
                PickRow(if (speed == 1f) "Normal" else speedText(speed), state.speed == speed, hint = "Default".takeIf { speed == state.defaultSpeed }) { state.panel = null; actions.setSpeed(speed) }
            }
            val saved = state.savedSpeed
            if (saved != null || state.speed != state.defaultSpeed) Divider()
            if (saved != null) {
                Text(I18n.tr("Saved for this title: {speed}").replace("{speed}", speedText(saved)), color = PlayerMenuColors.InkMuted, fontSize = 11.5.sp, modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp))
                PickRow("Use default", false) { actions.forgetSpeed() }
            }
            if (state.speed != state.defaultSpeed) PickRow("Set as default speed", false) { actions.makeDefaultSpeed(state.speed) }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(PlayerMenuColors.Line))
        Column(Modifier.weight(1f).padding(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MenuLabel("Sleep timer")
            val at = state.sleepAt
            PickRow("Off", at == null) { sleep(null) }
            settings.sleepMinutes.forEach { minutes -> PickRow(I18n.tr("{n} min").replace("{n}", "$minutes"), false) { sleep(minutes) } }
            PickRow(if (state.isSeries) "End of this episode" else "End of this video", at == -1L) { sleep(0) }
            if (at != null && at > 0) Text("Pauses at ${java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(at)}.", color = HarborColors.Accent, fontSize = 11.5.sp, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
        }
    }
}

/** A twentieth slower or faster, and the speed between them. */
@Composable
private fun SpeedStepper(speed: Float, onSpeed: (Float) -> Unit) {
    @Composable
    fun Step(sign: String, label: String, to: Float) = Box(
        Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)).clickable(enabled = to != speed, onClickLabel = I18n.tr(label)) { onSpeed(to) }, contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Text(sign, color = PlayerMenuColors.InkMuted.copy(alpha = if (to != speed) 1f else 0.4f), fontSize = 19.sp, fontWeight = FontWeight.Medium) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(PlayerMenuColors.Sunk), verticalAlignment = Alignment.CenterVertically) {
        Step("−", "Speed down", steppedSpeed(speed, -1))
        androidx.compose.material3.Text(speedText(steppedSpeed(speed, 0)), color = PlayerMenuColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f))
        Step("+", "Speed up", steppedSpeed(speed, 1))
    }
}

/** "1.5×", kept in that order between Arabic words too. */
private fun speedText(speed: Float) = "\u2066" + speed.toString().removeSuffix(".0") + "×\u2069"

/** [steps] twentieths away from [speed], within what the engines play well. */
internal fun steppedSpeed(speed: Float, steps: Int): Float = (Math.round(speed * 100) + steps * 5).coerceIn(25, 400) / 100f

/** aspect-menu.tsx: the picture's dials where the engine has them, then its shape. */
@Composable
internal fun ColumnScope.PictureMenu(state: PlayerState, actions: PlayerActions) = Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(6.dp)) {
    if (state.pictureDials) {
        MenuLabel("Picture") { ResetDials(state, actions) }
        Dials(state, actions, Modifier.padding(horizontal = 11.dp))
        Divider()
    }
    MenuLabel("Aspect ratio")
    Fit.entries.forEach { fit -> PickRow(fit.label, state.fit == fit) { actions.setFit(fit); state.panel = null } }
    if (state.engineName != "mpv") Text("Fixed shapes need the mpv engine. Pinch the video to fill or fit.", color = PlayerMenuColors.InkSubtle, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
}

@Composable
private fun ResetDials(state: PlayerState, actions: PlayerActions) {
    if (state.settings.run { picBrightness == 0 && picContrast == 0 && picSaturation == 0 && picGamma == 0 }) return
    Text("Reset", color = PlayerMenuColors.InkMuted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { actions.setPicture(0, 0, 0, 0) }.padding(horizontal = 8.dp, vertical = 3.dp))
}

@Composable
private fun Dials(state: PlayerState, actions: PlayerActions, modifier: Modifier) = Column(modifier) {
    val s = state.settings
    Dial("Brightness", s.picBrightness) { actions.setPicture(it, s.picContrast, s.picSaturation, s.picGamma) }
    Dial("Contrast", s.picContrast) { actions.setPicture(s.picBrightness, it, s.picSaturation, s.picGamma) }
    Dial("Saturation", s.picSaturation) { actions.setPicture(s.picBrightness, s.picContrast, it, s.picGamma) }
    Dial("Gamma", s.picGamma) { actions.setPicture(s.picBrightness, s.picContrast, s.picSaturation, it) }
}

/** How many kinds of segment skip by themselves; ads only count while Harbor looks for them. */
internal fun autoSkips(settings: AppSettings, prefs: PlayerPrefs): Int =
    listOf(prefs.autoSkipIntro, settings.autoSkipRecap, settings.autoSkipOutro, settings.autoSkipAd && settings.adSkipEnabled).count { it }

@Composable
internal fun ColumnScope.AutoSkipMenu(state: PlayerState, prefs: PlayerPrefs, actions: PlayerActions) = ShortMenu("Auto-skip") {
    val settings = state.settings
    val ads = settings.adSkipEnabled
    val all = autoSkips(settings, prefs) == if (ads) 4 else 3
    Column {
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
        androidx.compose.material3.Text("${Math.round(shown * 100)}%", color = if (shown > 1f) HarborColors.Accent else HarborColors.Tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
            Box(Modifier.width(8.dp).fillMaxHeight().clip(CircleShape).background(HarborColors.Tint.copy(alpha = 0.149f)))
            Box(Modifier.width(8.dp).fillMaxHeight((shown / max).coerceIn(0f, 1f)).clip(CircleShape).background(if (shown > 1f) HarborColors.Accent else HarborColors.Tint))
            // Where full volume ends and the boost begins.
            if (max > 1f) Box(Modifier.fillMaxHeight(1f / max), contentAlignment = Alignment.TopCenter) { Box(Modifier.size(width = 18.dp, height = 2.dp).background(HarborColors.Tint.copy(alpha = 0.6f))) }
        }
        Box(Modifier.size(42.dp).clip(CircleShape).background(if (state.muted) Raised else Color.Transparent).clickable {
            // Unmuting something turned all the way down would change nothing you can hear.
            if (!state.muted && level <= 0f) set(1f) else { touched++; actions.toggleMute() }
        }, contentAlignment = Alignment.Center) {
            Icon(painterResource(if (state.muted) R.drawable.player_volume_off else R.drawable.player_volume), if (state.muted) "Unmute" else "Mute", tint = HarborColors.Tint, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
internal fun ColumnScope.LoopMenu(state: PlayerState) = ShortMenu("A-B loop") {
    val loop = state.loop
    Column {
        LoopRow("Set loop start (A)", loop.a) { state.loop = loop.from(state.positionMs) }
        LoopRow("Set loop end (B)", loop.b, enabled = loop.a != null) { state.loop = loop.to(state.positionMs, state.durationMs) }
        if (loop.a != null) LoopRow("Clear", null) { state.loop = AbLoop() }
    }
}

@Composable
private fun LoopRow(label: String, at: Long?, enabled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick).heightIn(min = 38.dp).padding(horizontal = 11.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = if (enabled) HarborColors.Tint.copy(alpha = 0.902f) else HarborColors.Tint.copy(alpha = 0.349f), fontSize = 13.5.sp, modifier = Modifier.weight(1f))
        at?.let { androidx.compose.material3.Text(clock(it), color = HarborColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.JumpMenu(state: PlayerState, actions: PlayerActions) = ShortMenu("Jump to") {
    fun go(ms: Long) { state.panel = null; actions.seekTo(ms) }
    val targets = jumpTargets(state.durationMs)
    Column {
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = 3, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            targets.filter { it.first in 1..99 }.forEach { (percent, ms) ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Raised).clickable { go(ms) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.material3.Text("$percent%", color = HarborColors.Tint, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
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
internal fun ColumnScope.ClipMenu(state: PlayerState, actions: PlayerActions) = ShortMenu("Save video clip") {
    Column {
        for (seconds in listOf(10, 20, 30, 60, 120)) {
            LoopRow(I18n.tr("Save the last {n} seconds").replace("{n}", "$seconds"), null) { state.panel = null; actions.saveClip(seconds) }
        }
    }
}

/** picture-bar.ts: the Picture settings, seen as you move them. */
@Composable
internal fun ColumnScope.PictureDials(state: PlayerState, actions: PlayerActions) =
    ShortMenu("Picture adjustments", action = { ResetDials(state, actions) }) { Dials(state, actions, Modifier.padding(horizontal = 11.dp)) }

@Composable
private fun Dial(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = HarborColors.Tint.copy(alpha = 0.902f), fontSize = 13.sp, modifier = Modifier.weight(1f))
        androidx.compose.material3.Text(if (value > 0) "+$value" else "$value", color = Faint, fontSize = 12.sp)
    }
    Slider(
        value.toFloat(), { v -> Math.round(v).let { if (it != value) onChange(it) } }, valueRange = -100f..100f,
        colors = SliderDefaults.colors(thumbColor = HarborColors.Tint, activeTrackColor = HarborColors.Accent, inactiveTrackColor = HarborColors.Tint.copy(alpha = 0.149f)),
        modifier = Modifier.fillMaxWidth().height(28.dp),
    )
}
