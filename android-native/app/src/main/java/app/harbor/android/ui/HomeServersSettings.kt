@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.MAIN_PROFILE
import app.harbor.android.data.Repository
import app.harbor.android.data.mediaserver.DiscoveredServer
import app.harbor.android.data.mediaserver.MediaServerConnection
import app.harbor.android.data.mediaserver.MediaServerDiscovery
import app.harbor.android.data.mediaserver.MediaServerHealth
import app.harbor.android.data.mediaserver.MediaServerHealthStatus
import app.harbor.android.data.mediaserver.MediaServerProvider
import app.harbor.android.data.mediaserver.MediaServerQuality
import app.harbor.android.data.mediaserver.MediaServerRefreshInterval
import app.harbor.android.data.mediaserver.MediaServerStore
import app.harbor.android.data.mediaserver.MediaServerSync
import app.harbor.android.i18n.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Mirrors PC `src/views/settings/streaming-sources-panel/home-servers-tab.tsx`:
 * Settings -> Streaming Sources -> Home servers.
 */
@Composable
internal fun HomeServersSettingsSection(repository: Repository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val profile by repository.activeProfile.collectAsState()
    val profileId = profile?.id ?: MAIN_PROFILE
    val connections by remember(context, profileId) { MediaServerStore.observeConnections(context, profileId) }.collectAsState()
    val health by MediaServerHealth.health.collectAsState()

    var addOpen by remember { mutableStateOf(false) }
    var prefillServer by remember { mutableStateOf<DiscoveredServer?>(null) }
    var syncingIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var scanning by remember { mutableStateOf(false) }
    var discovered by remember { mutableStateOf<List<DiscoveredServer>>(emptyList()) }
    var removeTarget by remember { mutableStateOf<MediaServerConnection?>(null) }

    LaunchedEffect(profileId, connections.map { it.id to it.enabled }) {
        MediaServerHealth.probeAll(context, profileId)
    }

    fun syncServer(conn: MediaServerConnection) {
        if (conn.id in syncingIds) return
        syncingIds = syncingIds + conn.id
        scope.launch {
            try {
                MediaServerSync.synchronize(context, conn)
                MediaServerHealth.probe(context, conn)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                MediaServerHealth.markInactive(conn.id)
                Toast.makeText(context, e.message ?: "Sync failed.", Toast.LENGTH_SHORT).show()
            } finally {
                syncingIds = syncingIds - conn.id
            }
        }
    }

    if (addOpen) {
        ManageMediaServersDialog(
            profileId = profileId,
            connections = connections,
            startAdding = true,
            initialDiscovered = prefillServer,
            onDismiss = { addOpen = false; prefillServer = null },
            onSyncConnection = ::syncServer,
        )
    }

    removeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("Remove ${target.name}?") },
            text = { Text("This disconnects ${target.name} and clears its cached index on this device.") },
            confirmButton = {
                TextButton(onClick = {
                    MediaServerStore.removeConnection(context, profileId, target.id)
                    removeTarget = null
                }) { Text("Remove", color = Color(0xFFFCA5A5)) }
            },
            dismissButton = {
                TextButton(onClick = { removeTarget = null }) { Text("Cancel") }
            },
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!LocalSettingsCards.current) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Home servers", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Connect Jellyfin, Emby, and Plex libraries on this device. Each server keeps its own refresh schedule, and cached titles stay available while a server is offline.",
                color = HarborColors.InkMuted,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
            )
        }

        connections.forEach { conn ->
            val status = if (!conn.enabled) MediaServerHealthStatus.Inactive else (health[conn.id] ?: MediaServerHealthStatus.Checking)
            val statusColor = when (status) {
                MediaServerHealthStatus.Active -> Color(0xFF34D399)
                MediaServerHealthStatus.Checking -> Color(0xFFFBBF24)
                MediaServerHealthStatus.Inactive -> HarborColors.InkSubtle
            }
            val statusLabel = when (status) {
                MediaServerHealthStatus.Active -> "Active"
                MediaServerHealthStatus.Checking -> "Checking…"
                MediaServerHealthStatus.Inactive -> "Not active"
            }
            val isSyncing = conn.id in syncingIds

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(HarborColors.Elevated.copy(alpha = 0.55f))
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(homeServerProviderColor(conn.provider)))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(conn.name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(
                                Modifier.clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.6f)).padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(statusColor))
                                Text(statusLabel, color = HarborColors.InkMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                        Text("${conn.provider.label} · ${conn.origin}", color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Switch(
                        checked = conn.enabled,
                        onCheckedChange = { enabled ->
                            MediaServerStore.updateConnection(context, profileId, conn.id) { it.copy(enabled = enabled) }
                        },
                    )
                }

                conn.lastSyncMessage?.let { msg ->
                    Text(msg, color = if (conn.lastSyncOk) HarborColors.InkMuted else Color(0xFFFCA5A5), fontSize = 12.sp)
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ServerFilterDropdown(
                        value = conn.preferredQuality.id,
                        options = MediaServerQuality.entries.map { it.id to it.label },
                        onSelect = { qid ->
                            val q = MediaServerQuality.entries.firstOrNull { it.id == qid } ?: MediaServerQuality.Original
                            MediaServerStore.updateConnection(context, profileId, conn.id) { it.copy(preferredQuality = q) }
                        },
                    )
                    ServerFilterDropdown(
                        value = conn.refreshInterval.name,
                        options = MediaServerRefreshInterval.entries.map { it.name to it.label },
                        onSelect = { rname ->
                            val r = MediaServerRefreshInterval.entries.firstOrNull { it.name == rname } ?: MediaServerRefreshInterval.Daily
                            MediaServerStore.updateConnection(context, profileId, conn.id) { it.copy(refreshInterval = r) }
                        },
                    )
                }

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Sync watch progress back to server", color = HarborColors.InkMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = conn.writeProgress,
                        onCheckedChange = { v -> MediaServerStore.updateConnection(context, profileId, conn.id) { it.copy(writeProgress = v) } },
                    )
                }

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Direct Play (with transcode fallback)", color = HarborColors.InkMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = conn.directPlay,
                        onCheckedChange = { v -> MediaServerStore.updateConnection(context, profileId, conn.id) { it.copy(directPlay = v) } },
                    )
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier
                            .height(36.dp)
                            .clip(CircleShape)
                            .background(HarborColors.Raised)
                            .clickable(enabled = !isSyncing) { syncServer(conn) }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(Modifier.size(13.dp), color = HarborColors.InkMuted, strokeWidth = 1.8.dp)
                        } else {
                            Icon(Icons.Rounded.Refresh, null, tint = HarborColors.InkMuted, modifier = Modifier.size(14.dp))
                        }
                        Text(if (isSyncing) "Syncing…" else "Sync now", color = HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Row(
                        Modifier
                            .height(36.dp)
                            .clip(CircleShape)
                            .background(Color(0x26EF4444))
                            .clickable { removeTarget = conn }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFFCA5A5), modifier = Modifier.size(14.dp))
                        Text("Remove", color = Color(0xFFFCA5A5), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        if (discovered.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("FOUND ON YOUR NETWORK", color = HarborColors.InkSubtle, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                discovered.forEach { server ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(HarborColors.Surface)
                            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
                            .clickable { prefillServer = server; addOpen = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(homeServerProviderColor(server.provider)))
                        Column(Modifier.weight(1f)) {
                            Text(server.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("${server.provider.label} · ${server.origin}", color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("Connect", color = HarborColors.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier
                    .height(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(HarborColors.Ink)
                    .clickable { prefillServer = null; addOpen = true }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.Add, null, tint = HarborColors.Canvas, modifier = Modifier.size(16.dp))
                Text("Add home server", color = HarborColors.Canvas, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(
                Modifier
                    .height(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(HarborColors.Elevated)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                    .clickable(enabled = !scanning) {
                        scanning = true
                        scope.launch {
                            try {
                                val found = MediaServerDiscovery.discoverLanServers(context)
                                discovered = found
                                if (found.isEmpty()) {
                                    Toast.makeText(context, "No Plex, Jellyfin, or Emby servers found on this Wi-Fi network.", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } finally {
                                scanning = false
                            }
                        }
                    }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (scanning) {
                    CircularProgressIndicator(Modifier.size(14.dp), color = HarborColors.InkMuted, strokeWidth = 1.8.dp)
                } else {
                    Icon(Icons.Rounded.WifiFind, null, tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp))
                }
                Text(if (scanning) "Scanning LAN…" else "Scan local network", color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

private fun homeServerProviderColor(provider: MediaServerProvider): Color = when (provider) {
    MediaServerProvider.Jellyfin -> Color(0xFFAA5CC3)
    MediaServerProvider.Emby -> Color(0xFF52B54B)
    MediaServerProvider.Plex -> Color(0xFFE5A00D)
}
