package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AppSettings
import app.harbor.android.data.TorrentEngine
import app.harbor.android.i18n.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/*
 * Harbor's Torrent engine settings page, mirroring PC's:
 * - `src/views/settings/p2p-panel.tsx`
 * - `src/views/settings/player-panel/local-engine-section.tsx`
 * - `src/views/settings/player-panel/p2p-advanced-section.tsx`
 */

private val StatusSuccess = Color(0xFF34D399)
private val StatusDanger = Color(0xFFE57373)

private val RETENTIONS: List<Pair<Int, String>> = listOf(
    0 to "Off",
    12 to "12 hours",
    24 to "1 day",
    72 to "3 days",
    168 to "1 week",
    876000 to "Forever",
)

private val CACHE_LIMITS: List<Pair<Int, String>> = listOf(
    2 to "2 GB",
    5 to "5 GB",
    10 to "10 GB",
    20 to "20 GB",
    50 to "50 GB",
    0 to "Unlimited",
)

private val UPLOAD_LIMITS: List<Pair<Int, String>> = listOf(
    128 to "128 KB/s",
    256 to "256 KB/s",
    512 to "512 KB/s",
    1024 to "1 MB/s",
    2048 to "2 MB/s",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TorrentEnginePage(
    settings: AppSettings,
    set: ((AppSettings) -> AppSettings) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<TorrentEngine.EngineStatus?>(null) }
    var restarting by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val busy = restarting || clearing

    LaunchedEffect(Unit) {
        while (isActive) {
            status = TorrentEngine.status()
            delay(3_000L)
        }
    }

    fun applySetting(restart: Boolean = false, transform: (AppSettings) -> AppSettings) {
        val next = transform(settings)
        set(transform)
        scope.launch {
            TorrentEngine.syncSettings(next, restart = restart)?.let { status = it }
        }
    }

    val stateLabel = when {
        !TorrentEngine.available -> "Unavailable"
        status?.lastError != null -> "Error"
        status?.ready == true -> "Running"
        else -> "Stopped"
    }
    val stateColor = when (stateLabel) {
        "Running" -> StatusSuccess
        "Error" -> StatusDanger
        else -> HarborColors.InkSubtle
    }

    SettingsSection(
        title = "Torrent engine",
        subtitle = "Built-in peer-to-peer streaming, served locally on this device so torrent sources play without debrid.",
    ) {
        // ---- Status ----
        SettingsGroup {
            SettingsLabel("Status")
            RowRule()
            Column(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RowText(
                    "Engine status",
                    "Live state of Harbor's built-in P2P engine on this device.",
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(HarborColors.Elevated)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(stateColor))
                        Text(stateLabel, color = stateColor, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    EngineStat("Port", status?.port?.toString() ?: "n/a")
                    EngineStat("Active transfers", (status?.activeTorrents ?: 0).toString())
                    if ((status?.dhtTier ?: 0) > 0) {
                        val nodes = status?.dhtNodes ?: 0
                        EngineStat(
                            "DHT",
                            "$nodes nodes",
                            tone = if (nodes > 0) HarborColors.Accent else StatusDanger,
                        )
                    }
                }
                status?.lastError?.let { err ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(HarborColors.Elevated)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(err, color = StatusDanger, fontSize = 14.5.sp, lineHeight = 20.sp)
                        Text(
                            "If streams stop loading, use Clear & restart below to wipe the engine cache and start fresh.",
                            color = HarborColors.InkMuted,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                        )
                    }
                }
            }
        }

        // ---- P2P Policy & Behaviour ----
        SettingsGroup {
            SettingsLabel("Behaviour")
            ToggleRow(
                title = "Local P2P streaming",
                body = "Stream torrents locally on this device when no debrid service is connected.",
                checked = settings.directTorrentStream && !settings.torrentsDisabled,
            ) { enabled ->
                applySetting(restart = enabled && !settings.deferTorrentEngine) {
                    it.copy(
                        torrentGroup = it.torrentGroup.copy(directTorrentStream = enabled),
                        torrentsDisabled = if (enabled) false else it.torrentsDisabled,
                    )
                }
            }
            ToggleRow(
                title = "Disable P2P completely",
                body = "Hide and block all peer-to-peer torrent sources. Only debrid and direct links will play.",
                checked = settings.torrentsDisabled,
            ) { disabled ->
                applySetting(restart = !disabled && settings.directTorrentStream && !settings.deferTorrentEngine) {
                    it.copy(torrentsDisabled = disabled)
                }
            }
            ToggleRow(
                title = "Show P2P status chip",
                body = "Show peers, download speed and progress on the player while a local torrent plays.",
                checked = settings.playerP2pChip,
            ) { show ->
                set { it.copy(torrentGroup = it.torrentGroup.copy(playerP2pChip = show)) }
            }
            ToggleRow(
                title = "Keep downloading after you leave",
                body = "When off, a torrent pauses immediately when playback ends so seeding and background traffic stay off.",
                checked = settings.keepStreamDownloadsInBackground,
            ) { keep ->
                set { it.copy(torrentGroup = it.torrentGroup.copy(keepStreamDownloadsInBackground = keep)) }
            }
            ToggleRow(
                title = "Only start the P2P engine when needed",
                body = "Wait until you play a torrent before starting DHT and the local server. Saves battery and data on metered connections.",
                checked = settings.deferTorrentEngine,
            ) { defer ->
                set { it.copy(torrentGroup = it.torrentGroup.copy(deferTorrentEngine = defer)) }
            }
            ToggleRow(
                title = "Disable uploading (leech-only)",
                body = "Prevents uploading pieces to peers while streaming. Takes effect after restarting the engine.",
                checked = settings.torrentDisableUpload,
            ) { noUpload ->
                applySetting(restart = true) { it.copy(torrentGroup = it.torrentGroup.copy(torrentDisableUpload = noUpload)) }
            }
            if (!settings.torrentDisableUpload) {
                RowRule()
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RowText(
                        "Upload speed cap",
                        "Caps upload bandwidth during streaming so Wi-Fi airtime stays free for playback.",
                    )
                    OptionScale(
                        options = UPLOAD_LIMITS,
                        isSelected = { it == settings.torrentUploadLimitKbps },
                        onPick = { cap -> applySetting(restart = true) { it.copy(torrentGroup = it.torrentGroup.copy(torrentUploadLimitKbps = cap)) } },
                    )
                }
            }
        }

        // ---- Stream Cache ----
        SettingsGroup {
            SettingsLabel("Stream cache")
            RowRule()
            Column(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RowText(
                    "Keep cached files for",
                    "Reopening a title within this window resumes from cache. Off deletes files as soon as you leave the player.",
                )
                OptionScale(
                    options = RETENTIONS,
                    isSelected = { it == settings.streamCacheRetentionHours },
                    onPick = { hours -> applySetting { it.copy(torrentGroup = it.torrentGroup.copy(streamCacheRetentionHours = hours)) } },
                )
            }
            RowRule()
            Column(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RowText(
                    "Cache size limit",
                    "Oldest unused cached files are removed automatically when the cache passes this size.",
                )
                OptionScale(
                    options = CACHE_LIMITS,
                    isSelected = { it == settings.streamCacheMaxGb },
                    onPick = { gb -> applySetting { it.copy(torrentGroup = it.torrentGroup.copy(streamCacheMaxGb = gb)) } },
                )
            }
        }

        // ---- Maintenance ----
        SettingsGroup {
            SettingsLabel("Maintenance")
            RowRule()
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RowText(
                    "Restart engine",
                    "Stops and restarts the local torrent engine. Cached stream files are kept.",
                    Modifier.weight(1f),
                )
                HGhostButton(
                    enabled = !busy && TorrentEngine.available,
                    onClick = {
                        restarting = true
                        confirmClear = false
                        scope.launch {
                            try {
                                TorrentEngine.restart()?.let { status = it }
                            } finally {
                                restarting = false
                            }
                        }
                    },
                ) {
                    Text(if (restarting) "Restarting…" else "Restart", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            RowRule()
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RowText(
                    "Clear & restart",
                    if (confirmClear) "Tap again to delete all cached stream files and DHT data."
                    else "Wipes cached stream files and DHT cache, then starts fresh on a new port.",
                    Modifier.weight(1f),
                )
                HGhostButton(
                    enabled = !busy && TorrentEngine.available,
                    onClick = {
                        if (!confirmClear) {
                            confirmClear = true
                            return@HGhostButton
                        }
                        confirmClear = false
                        clearing = true
                        scope.launch {
                            try {
                                TorrentEngine.hardReset()?.let { status = it }
                            } finally {
                                clearing = false
                            }
                        }
                    },
                ) {
                    Text(
                        if (clearing) "Clearing…" else if (confirmClear) "Confirm clear" else "Clear & restart",
                        color = StatusDanger,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun EngineStat(label: String, value: String, tone: Color = HarborColors.Accent) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, color = HarborColors.InkMuted, fontSize = 14.5.sp)
        Text(value, color = tone, fontSize = 14.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
    }
}
