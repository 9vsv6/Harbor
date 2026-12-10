// Mirrors PC src/views/manga/manga-sources-panel.tsx, suwayomi/extensions-manager.tsx,
// suwayomi/extension-repos.tsx, extensions-section.tsx, extensions/mangayomi-import.tsx,
// custom-source.tsx, and local-tutorial.tsx.
package app.harbor.android.ui.manga

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.documentfile.provider.DocumentFile
import app.harbor.android.data.manga.HarborPluginRepo
import app.harbor.android.data.manga.MangaPluginStore
import app.harbor.android.data.manga.MangaSources
import app.harbor.android.data.manga.MangayomiIndexEntry
import app.harbor.android.data.manga.languageFlag
import app.harbor.android.data.manga.parseHtmlSourceConfig
import app.harbor.android.data.manga.tachiyomi.TachiyomiInstaller
import app.harbor.android.data.manga.tachiyomi.TachiyomiLoader
import app.harbor.android.data.manga.tachiyomi.TachiyomiRepoManager
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.LocalBarInset
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

@Composable
fun MangaSourcesScreen(
    onBack: () -> Unit,
    onBrowseSource: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    val barInset = LocalBarInset.current

    Column(Modifier.fillMaxSize().background(HarborColors.Canvas)) {
        // Header
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(HarborColors.Surface)
                    .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.Ink, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("Manga Sources & Extensions", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Tachiyomi APKs, Harbor plugins, Mangayomi JS & Local CBZ", color = HarborColors.InkSubtle, fontSize = 12.sp)
            }
        }

        // Tabs
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterPill("Tachiyomi / Mihon", tab == 0) { tab = 0 }
            FilterPill("Harbor Plugins", tab == 1) { tab = 1 }
            FilterPill("Mangayomi JS", tab == 2) { tab = 2 }
            FilterPill("Local & HTML", tab == 3) { tab = 3 }
        }

        when (tab) {
            0 -> TachiyomiTab(barInset, onBrowseSource)
            1 -> HarborPluginsTab(barInset, onBrowseSource)
            2 -> MangayomiTab(barInset, onBrowseSource)
            else -> LocalAndHtmlTab(barInset, onBrowseSource)
        }
    }
}

@Composable
private fun TachiyomiTab(
    barInset: androidx.compose.ui.unit.Dp,
    onBrowseSource: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repos by TachiyomiRepoManager.repos.collectAsState()
    val available by TachiyomiRepoManager.available.collectAsState()
    val loading by TachiyomiRepoManager.loading.collectAsState()
    val error by TachiyomiRepoManager.error.collectAsState()
    val installed by TachiyomiLoader.installed.collectAsState()
    val installState by TachiyomiInstaller.state.collectAsState()

    var repoInput by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                TachiyomiLoader.reload(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(repos.size) {
        TachiyomiLoader.reload(context)
        if (repos.isNotEmpty() && available.isEmpty()) TachiyomiRepoManager.refreshAvailable()
    }

    val installedByPkg = remember(installed) { installed.associateBy { it.pkgName } }
    val filteredAvailable = remember(available, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) available.take(80)
        else available.filter { it.ext.name.lowercase().contains(q) || it.ext.lang.lowercase().contains(q) }.take(80)
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = barInset + 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Add Repo box
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(HarborColors.Surface)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Extension Repositories (index.min.json)", color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Icon(
                        Icons.Rounded.Refresh,
                        "Refresh",
                        tint = HarborColors.InkMuted,
                        modifier = Modifier.size(20.dp).clickable {
                            TachiyomiLoader.reload(context)
                            scope.launch { TachiyomiRepoManager.refreshAvailable() }
                        },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = { repoInput = it },
                        placeholder = { Text("https://…/index.min.json", fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(HarborColors.Accent)
                            .clickable(enabled = !adding && repoInput.isNotBlank()) {
                                adding = true
                                scope.launch {
                                    TachiyomiRepoManager.addRepo(repoInput)
                                        .onSuccess {
                                            repoInput = ""
                                            Toast.makeText(context, "Added ${it.name}", Toast.LENGTH_SHORT).show()
                                        }
                                        .onFailure {
                                            Toast.makeText(context, it.message ?: "Failed to add repo", Toast.LENGTH_LONG).show()
                                        }
                                    adding = false
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (adding) CircularProgressIndicator(color = Color(0xFF1A1206), strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        else Icon(Icons.Rounded.Add, "Add repo", tint = Color(0xFF1A1206))
                    }
                }
                repos.forEach { repo ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(HarborColors.Elevated)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(repo.name, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(repo.url, color = HarborColors.InkSubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(
                            Icons.Rounded.Delete,
                            "Remove repo",
                            tint = HarborColors.InkSubtle,
                            modifier = Modifier.size(18.dp).clickable { scope.launch { TachiyomiRepoManager.removeRepo(repo.url) } },
                        )
                    }
                }
            }
        }

        // Installed Extensions
        if (installed.isNotEmpty()) {
            item {
                Text("Installed Extensions (${installed.size})", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            items(installed, key = { "inst_${it.pkgName}" }) { ext ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(HarborColors.Surface)
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Extension, null, tint = HarborColors.Accent, modifier = Modifier.size(22.dp))
                        Column(Modifier.weight(1f)) {
                            Text(ext.name, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${languageFlag(ext.lang)} ${ext.lang.uppercase()} · v${ext.versionName} · ${ext.sources.size} source(s)" +
                                    (if (ext.isNsfw) " · 18+" else ""),
                                color = HarborColors.InkMuted,
                                fontSize = 12.sp,
                            )
                            ext.error?.let { err ->
                                Text(err, color = Color(0xFFEF4444), fontSize = 11.5.sp)
                            }
                        }
                        if (ext.sources.isNotEmpty()) {
                            Text(
                                "Browse",
                                color = HarborColors.Accent,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(HarborColors.Accent.copy(alpha = 0.14f))
                                    .clickable { onBrowseSource("tachi_${ext.sources.first().id}") }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        Icon(
                            Icons.Rounded.Delete,
                            "Uninstall",
                            tint = HarborColors.InkSubtle,
                            modifier = Modifier.size(20.dp).clickable { TachiyomiInstaller.uninstall(context, ext.pkgName) },
                        )
                    }
                }
            }
        }

        // Available Extensions from repos
        if (repos.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Available Extensions (${available.size})", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Filter extensions by name or language…", fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (loading) {
                item { Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = HarborColors.Accent) } }
            }
            if (error != null) {
                item { Text(error!!, color = Color(0xFFEF4444), fontSize = 13.sp) }
            }
            items(filteredAvailable, key = { "avail_${it.ext.pkg}" }) { avail ->
                val inst = installedByPkg[avail.ext.pkg]
                val hasUpdate = inst != null && avail.ext.code > inst.versionCode
                val busy = (installState as? TachiyomiInstaller.InstallState.Downloading)?.pkg == avail.ext.pkg ||
                    (installState as? TachiyomiInstaller.InstallState.Installing)?.pkg == avail.ext.pkg
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(HarborColors.Surface)
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AsyncImage(
                        model = avail.iconUrl,
                        contentDescription = avail.ext.name,
                        modifier = Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(HarborColors.Elevated),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(avail.ext.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${languageFlag(avail.ext.lang)} ${avail.ext.lang.uppercase()} · v${avail.ext.version}" +
                                (if (avail.ext.nsfw == 1) " · 18+" else ""),
                            color = HarborColors.InkMuted,
                            fontSize = 12.sp,
                        )
                    }
                    when {
                        busy -> CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                        inst == null || hasUpdate -> {
                            Text(
                                if (hasUpdate) "Update" else "Install",
                                color = Color(0xFF1A1206),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(HarborColors.Accent)
                                    .clickable {
                                        scope.launch {
                                            TachiyomiInstaller.downloadAndInstall(context, avail).onFailure {
                                                Toast.makeText(context, it.message ?: "Install failed", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                        else -> Text("Installed", color = HarborColors.InkSubtle, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun HarborPluginsTab(
    barInset: androidx.compose.ui.unit.Dp,
    onBrowseSource: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repoUrls by MangaPluginStore.pluginRepos.collectAsState()
    val installed by MangaPluginStore.plugins.collectAsState()
    var repoInput by remember { mutableStateOf("") }
    var browsedRepo by remember { mutableStateOf<HarborPluginRepo?>(null) }
    var busy by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = barInset + 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(HarborColors.Surface)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Harbor Manga Plugin Repos", color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = { repoInput = it },
                        placeholder = { Text("https://…/repo.json", fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(HarborColors.Accent)
                            .clickable(enabled = !busy && repoInput.isNotBlank()) {
                                busy = true
                                scope.launch {
                                    MangaPluginStore.addPluginRepo(repoInput)
                                        .onSuccess { repo ->
                                            browsedRepo = repo
                                            repoInput = ""
                                            Toast.makeText(context, "Loaded ${repo.name} (${repo.plugins.size})", Toast.LENGTH_SHORT).show()
                                        }
                                        .onFailure { Toast.makeText(context, it.message ?: "Failed", Toast.LENGTH_LONG).show() }
                                    busy = false
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (busy) CircularProgressIndicator(color = Color(0xFF1A1206), strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        else Icon(Icons.Rounded.Add, "Add", tint = Color(0xFF1A1206))
                    }
                }
                repoUrls.forEach { url ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(HarborColors.Elevated)
                            .clickable {
                                scope.launch {
                                    MangaPluginStore.fetchPluginRepo(url).onSuccess { browsedRepo = it }
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(url, color = HarborColors.Ink, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Icon(
                            Icons.Rounded.Delete,
                            "Remove",
                            tint = HarborColors.InkSubtle,
                            modifier = Modifier.size(18.dp).clickable { MangaPluginStore.removePluginRepo(url); MangaSources.bump() },
                        )
                    }
                }
            }
        }

        browsedRepo?.let { repo ->
            item { Text("${repo.name} (${repo.plugins.size})", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            items(repo.plugins, key = { "rp_${it.id}" }) { m ->
                val already = installed.any { it.id == m.id }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(HarborColors.Surface)
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(m.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("${languageFlag(m.lang)} ${m.lang.uppercase()} · v${m.version}", color = HarborColors.InkMuted, fontSize = 12.sp)
                    }
                    Text(
                        if (already) "Installed" else "Install",
                        color = if (already) HarborColors.InkSubtle else Color(0xFF1A1206),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (already) HarborColors.Elevated else HarborColors.Accent)
                            .clickable(enabled = !already) {
                                scope.launch {
                                    MangaPluginStore.installPlugin(m, repo.url)
                                        .onSuccess { MangaSources.bump(); Toast.makeText(context, "Installed ${m.name}", Toast.LENGTH_SHORT).show() }
                                        .onFailure { Toast.makeText(context, it.message ?: "Install failed", Toast.LENGTH_LONG).show() }
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }

        if (installed.isNotEmpty()) {
            item { Text("Installed Harbor Plugins (${installed.size})", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            items(installed, key = { "ip_${it.id}" }) { p ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(HarborColors.Surface)
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f).clickable { onBrowseSource(p.id) }) {
                        Text(p.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("${languageFlag(p.lang)} ${p.lang.uppercase()} · v${p.version}", color = HarborColors.InkMuted, fontSize = 12.sp)
                    }
                    Switch(
                        checked = p.enabled,
                        onCheckedChange = { MangaPluginStore.togglePlugin(p.id, it); MangaSources.bump() },
                        colors = SwitchDefaults.colors(checkedTrackColor = HarborColors.Accent, checkedThumbColor = Color(0xFF1A1206)),
                    )
                    Icon(
                        Icons.Rounded.Delete,
                        "Uninstall",
                        tint = HarborColors.InkSubtle,
                        modifier = Modifier.size(20.dp).clickable { MangaPluginStore.uninstallPlugin(p.id); MangaSources.bump() },
                    )
                }
            }
        }
    }
}

@Composable
private fun MangayomiTab(
    barInset: androidx.compose.ui.unit.Dp,
    onBrowseSource: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installed by MangaPluginStore.mangayomiSources.collectAsState()
    var indexUrl by remember { mutableStateOf("") }
    var fetched by remember { mutableStateOf<List<MangayomiIndexEntry>>(emptyList()) }
    var loadedRepoUrl by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = barInset + 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(HarborColors.Surface)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Import Mangayomi JS Repository", color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = indexUrl,
                        onValueChange = { indexUrl = it },
                        placeholder = { Text("https://…/index.json", fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(HarborColors.Accent)
                            .clickable(enabled = !busy && indexUrl.isNotBlank()) {
                                busy = true
                                val target = indexUrl.trim()
                                scope.launch {
                                    MangaPluginStore.fetchMangayomiIndex(target)
                                        .onSuccess { list ->
                                            fetched = list
                                            loadedRepoUrl = target
                                            Toast.makeText(context, "Found ${list.size} JS sources", Toast.LENGTH_SHORT).show()
                                        }
                                        .onFailure { Toast.makeText(context, it.message ?: "Failed to load index", Toast.LENGTH_LONG).show() }
                                    busy = false
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (busy) CircularProgressIndicator(color = Color(0xFF1A1206), strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        else Icon(Icons.Rounded.Download, "Fetch", tint = Color(0xFF1A1206))
                    }
                }
            }
        }

        if (fetched.isNotEmpty()) {
            item { Text("Available Mangayomi JS (${fetched.size})", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            items(fetched.take(60), key = { "mya_${it.id}" }) { e ->
                val already = installed.any { it.id == e.id }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(HarborColors.Surface)
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(e.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("${languageFlag(e.lang)} ${e.lang.uppercase()} · v${e.version}", color = HarborColors.InkMuted, fontSize = 12.sp)
                    }
                    Text(
                        if (already) "Installed" else "Install",
                        color = if (already) HarborColors.InkSubtle else Color(0xFF1A1206),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (already) HarborColors.Elevated else HarborColors.Accent)
                            .clickable(enabled = !already) {
                                scope.launch {
                                    MangaPluginStore.installMangayomi(e, loadedRepoUrl)
                                        .onSuccess { MangaSources.bump(); Toast.makeText(context, "Installed ${e.name}", Toast.LENGTH_SHORT).show() }
                                        .onFailure { Toast.makeText(context, it.message ?: "Failed", Toast.LENGTH_LONG).show() }
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }

        if (installed.isNotEmpty()) {
            item { Text("Installed Mangayomi JS (${installed.size})", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            items(installed, key = { "myi_${it.id}" }) { s ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(HarborColors.Surface)
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f).clickable { onBrowseSource(s.id) }) {
                        Text(s.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("${languageFlag(s.lang)} ${s.lang.uppercase()} · v${s.version}", color = HarborColors.InkMuted, fontSize = 12.sp)
                    }
                    Switch(
                        checked = s.enabled,
                        onCheckedChange = { MangaPluginStore.toggleMangayomi(s.id, it); MangaSources.bump() },
                        colors = SwitchDefaults.colors(checkedTrackColor = HarborColors.Accent, checkedThumbColor = Color(0xFF1A1206)),
                    )
                    Icon(
                        Icons.Rounded.Delete,
                        "Remove",
                        tint = HarborColors.InkSubtle,
                        modifier = Modifier.size(20.dp).clickable { MangaPluginStore.removeMangayomi(s.id); MangaSources.bump() },
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalAndHtmlTab(
    barInset: androidx.compose.ui.unit.Dp,
    onBrowseSource: (String) -> Unit,
) {
    val context = LocalContext.current
    val locals by MangaSources.localConfigs.collectAsState()
    val htmls by MangaSources.htmlConfigs.collectAsState()
    var htmlJson by remember { mutableStateOf("") }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val name = DocumentFile.fromTreeUri(context, uri)?.name ?: "Local Manga"
            MangaSources.addLocalSource(name, uri.toString())
            Toast.makeText(context, "Added local folder: $name", Toast.LENGTH_SHORT).show()
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = barInset + 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Local folder / CBZ
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(HarborColors.Surface)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Local Folders & CBZ Archives", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Pick a folder containing manga subfolders or .cbz/.zip archives. Harbor reads covers and chapters directly from device storage.",
                    color = HarborColors.InkMuted,
                    fontSize = 12.5.sp,
                )
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(HarborColors.Accent)
                        .clickable { folderPicker.launch(null) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.FolderOpen, null, tint = Color(0xFF1A1206), modifier = Modifier.size(18.dp))
                    Text("Add Local Folder", color = Color(0xFF1A1206), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                }
                locals.forEach { cfg ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(HarborColors.Elevated)
                            .clickable { onBrowseSource(cfg.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(cfg.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Local folder / CBZ", color = HarborColors.InkSubtle, fontSize = 11.5.sp)
                        }
                        Icon(
                            Icons.Rounded.Delete,
                            "Remove",
                            tint = HarborColors.InkSubtle,
                            modifier = Modifier.size(18.dp).clickable { MangaSources.removeLocalSource(cfg.id) },
                        )
                    }
                }
            }
        }

        // Custom HTML CSS-selector source
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(HarborColors.Surface)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Code, null, tint = HarborColors.Accent, modifier = Modifier.size(18.dp))
                    Text("Custom HTML Source (JSON)", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                OutlinedTextField(
                    value = htmlJson,
                    onValueChange = { htmlJson = it },
                    placeholder = { Text("""{"name":"My Site","baseUrl":"https://...","popularPath":"/page/{page}","list":{"item":".card","link":"a"},"chapters":{"item":".ch","link":"a"},"pages":{"image":".page img"}}""", fontSize = 12.sp) },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(HarborColors.Elevated)
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50))
                        .clickable {
                            val parsed = parseHtmlSourceConfig(htmlJson)
                            if (parsed != null) {
                                MangaSources.addHtmlSource(parsed)
                                htmlJson = ""
                                Toast.makeText(context, "Added HTML source: ${parsed.name}", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Invalid HTML source JSON config.", Toast.LENGTH_LONG).show()
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text("Add HTML Source", color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                htmls.forEach { cfg ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(HarborColors.Elevated)
                            .clickable { onBrowseSource(cfg.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(cfg.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(cfg.baseUrl, color = HarborColors.InkSubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(
                            Icons.Rounded.Delete,
                            "Remove",
                            tint = HarborColors.InkSubtle,
                            modifier = Modifier.size(18.dp).clickable { MangaSources.removeHtmlSource(cfg.id) },
                        )
                    }
                }
            }
        }
    }
}
