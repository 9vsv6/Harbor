package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.manga.languageName
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.manga.ExtensionDetails
import app.harbor.android.ui.manga.ExtensionIcon
import app.harbor.android.ui.manga.ExtensionSheet
import app.harbor.android.ui.manga.GItem
import app.harbor.android.ui.manga.LanguageMark
import app.harbor.android.ui.manga.NsfwTag
import app.harbor.android.ui.manga.SourceLine

/*
 * Plugin settings on phones and tablets: the plugins you have with a switch each, and the ones your
 * stores offer, as cards. Two across where there's room.
 */

private val Card = RoundedCornerShape(16.dp)

internal fun langLabel(code: String) = if (code == "all") "Multi" else languageName(code)

@Composable
private fun CardGrid(side: Dp, content: LazyGridScope.() -> Unit) = LazyVerticalGrid(
    GridCells.Adaptive(300.dp), Modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = side, end = side, top = 12.dp, bottom = LocalBarInset.current + 28.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
)

private fun LazyGridScope.full(key: String, content: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

/** The plugins you have: a tap opens one's details, the switch turns it on or off. */
@Composable
internal fun InstalledPlugins(
    side: Dp, installed: List<GItem>, busy: Set<String>, notices: List<@Composable () -> Unit>,
    onUpdate: (List<GItem>) -> Unit, onOpen: (GItem) -> Unit, onToggle: (GItem) -> Unit, onUninstall: (GItem) -> Unit, onCheck: (GItem) -> Unit, onBrowse: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var detailsOf by rememberSaveable { mutableStateOf<String?>(null) }
    installed.firstOrNull { it.key == detailsOf }?.let { e ->
        ExtensionSheet(
            ExtensionDetails(
                name = e.name, icon = e.iconUrl, version = e.version, lang = e.lang, nsfw = e.nsfw, store = e.store, error = e.error, newVersion = e.newVersion,
                enabled = e.enabled, onOpen = { onOpen(e) }, onUpdate = { onUpdate(listOf(e)) }, onToggle = { onToggle(e) },
                more = listOf("Check it works" to { onCheck(e) }), onUninstall = { onUninstall(e) },
                sources = e.sites.map { (name, lang, site) -> SourceLine(name, lang, { onOpen(e) }, null, site) },
            ),
        ) { detailsOf = null }
    }
    val shown = installed.filter { query.isBlank() || it.name.contains(query.trim(), true) }.sortedWith(compareBy({ it.newVersion == null }, { it.name.lowercase() }))
    val updates = installed.filter { it.newVersion != null }
    CardGrid(side) {
        notices.forEachIndexed { i, notice -> full("notice$i") { notice() } }
        if (installed.isEmpty()) full("none") {
            PluginsEmpty("No plugins yet", "Pick the ones you want from your stores.", "Browse plugins", onBrowse)
        }
        // A few are found at a glance.
        if (installed.size > 6) full("search") { PluginSearchBox(query, { query = it }, Modifier, onSubmit = {}, onClear = { query = "" }, hint = "Search plugins...") }
        if (updates.size > 1) full("updates") {
            Row(
                Modifier.fillMaxWidth().clip(Card).background(HarborColors.Accent.copy(alpha = 0.12f)).padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("${updates.size} updates", color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                CardButton("Update all", filled = true) { onUpdate(updates) }
            }
        }
        items(shown, key = { it.key }) { e ->
            PluginCard(e, listOfNotNull(langLabel(e.lang), if (e.enabled) null else "Off"), dim = !e.enabled, onClick = { detailsOf = e.key }) {
                when {
                    e.key in busy -> CircularProgressIndicator(Modifier.size(24.dp), color = HarborColors.Accent, strokeWidth = 2.dp)
                    e.newVersion != null -> CardButton("Update", filled = true) { onUpdate(listOf(e)) }
                }
                androidx.compose.runtime.CompositionLocalProvider(LocalSettingsCards provides true) { Switch(e.enabled, { onToggle(e) }, colors = settingsSwitchColors()) }
            }
        }
    }
}

/** What your stores offer and you don't have yet, by language. */
@Composable
internal fun BrowsePlugins(
    side: Dp, stores: List<String>, available: List<GItem>, installed: Set<String>, busy: Set<String>, notices: List<@Composable () -> Unit>,
    onInstall: (GItem) -> Unit, onStores: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var lang by rememberSaveable { mutableStateOf("any") }
    val mine = remember { setOf(java.util.Locale.getDefault().language, "en", "all") }
    val offered = remember(available, installed) { available.filter { it.key !in installed } }
    val order = compareBy<String>({ it !in mine }, { it != "all" }, { languageName(it) })
    val langs = remember(offered) { offered.map { it.lang }.distinct().sortedWith(order) }
    val chosen = lang.takeIf { it in langs } ?: "any"
    val groups = remember(offered, query, chosen) {
        val q = query.trim()
        offered.filter { if (q.isNotEmpty()) it.name.contains(q, true) || it.about.orEmpty().contains(q, true) else chosen == "any" || it.lang == chosen }
            .groupBy { it.lang }.toList().sortedWith(compareBy(order) { it.first })
    }
    CardGrid(side) {
        notices.forEachIndexed { i, notice -> full("notice$i") { notice() } }
        if (stores.isEmpty()) {
            full("nostore") { PluginsEmpty("No plugins yet", "Add a store, then install the providers you want.", "Add a store", onStores) }
            return@CardGrid
        }
        full("stores") {
            Row(
                Modifier.fillMaxWidth().clip(Card).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, Card).clickable(onClick = onStores).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(Icons.Rounded.Storefront, null, tint = HarborColors.Accent, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).padding(11.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Plugin stores", color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                    NameText(stores.joinToString(", "), color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
            }
        }
        if (offered.isNotEmpty()) full("search") { PluginSearchBox(query, { query = it }, Modifier, onSubmit = {}, onClear = { query = "" }, hint = "Search plugins...") }
        if (langs.size > 1 && query.isBlank()) full("langs") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("any") + langs, key = { it }) { code -> LangChip(code, code == chosen) { lang = code } }
            }
        }
        if (groups.isEmpty()) full("nothing") {
            Text(if (query.isNotBlank()) "No plugins match your search." else "You have every plugin your stores offer.", color = HarborColors.InkMuted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp))
        }
        groups.forEach { (code, list) ->
            if (groups.size > 1) full("h_$code") {
                Row(Modifier.padding(top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LanguageMark(code)
                    Text(langLabel(code), color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    NameText("${list.size}", color = HarborColors.InkSubtle, fontSize = 13.sp)
                }
            }
            items(list, key = { it.key }) { e ->
                PluginCard(e, listOfNotNull(e.store, if (e.installable) null else "Turned off by its store"), about = e.about, onClick = null) {
                    if (e.key in busy) CircularProgressIndicator(Modifier.size(24.dp), color = HarborColors.Accent, strokeWidth = 2.dp)
                    else if (e.installable) CardButton("Install", filled = false) { onInstall(e) }
                }
            }
        }
    }
}

@Composable
private fun PluginCard(e: GItem, facts: List<String>, about: String? = null, dim: Boolean = false, onClick: (() -> Unit)?, end: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 76.dp).clip(Card).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, Card)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.weight(1f).alpha(if (dim) 0.5f else 1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ExtensionIcon(e.iconUrl, 48.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NameText(e.name, color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                about?.takeIf { it.isNotBlank() && !it.trim().equals(e.name, true) }?.let { NameText(it, color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val version = "\u200E" + e.version.removePrefix("v").let { v -> if (e.newVersion != null) "$v \u2192 ${e.newVersion.removePrefix("v")}" else "v$v" }
                    NameText((listOf(version) + facts.map { app.harbor.android.i18n.I18n.tr(it) }).joinToString(" \u00b7 "), color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (e.nsfw) NsfwTag()
                }
                e.error?.let { Text(it, color = Color(0xFFEF4444), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        }
        end()
    }
}

@Composable
private fun CardButton(label: String, filled: Boolean, onClick: () -> Unit) = Text(
    label, color = if (filled) HarborColors.Canvas else HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (filled) HarborColors.Ink else HarborColors.Raised).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
)

@Composable
private fun LangChip(code: String, on: Boolean, onClick: () -> Unit) = Row(
    Modifier.height(38.dp).clip(RoundedCornerShape(50)).background(if (on) HarborColors.Ink else HarborColors.Surface)
        .border(1.dp, if (on) Color.Transparent else HarborColors.EdgeSoft, RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
) { Text(if (code == "any") "All languages" else langLabel(code), color = if (on) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1) }

@Composable
internal fun PluginsEmpty(title: String, text: String, action: String, onAction: () -> Unit) = Column(
    Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    ExtensionIcon(null, 64.dp)
    Spacer(Modifier.height(4.dp))
    Text(title, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    Text(text, color = HarborColors.InkMuted, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    Spacer(Modifier.height(4.dp))
    CardButton(action, filled = true, onClick = onAction)
}
