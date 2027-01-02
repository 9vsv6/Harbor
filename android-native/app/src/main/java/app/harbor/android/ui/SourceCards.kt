package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.manga.languageName
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.manga.ExtensionDetails
import app.harbor.android.ui.manga.ExtensionIcon
import app.harbor.android.ui.manga.ExtensionSheet
import app.harbor.android.ui.manga.GItem
import app.harbor.android.ui.manga.LanguageMark
import app.harbor.android.ui.manga.LanguagePanel
import app.harbor.android.ui.manga.NsfwTag
import app.harbor.android.ui.manga.Pill
import app.harbor.android.ui.manga.StoreInfo
import app.harbor.android.ui.manga.languageChoices
import app.harbor.android.ui.manga.rememberNsfw

/*
 * Extensions on phones and tablets (SourcesHub.kt): the ones you have, and the ones your stores offer, as
 * cards. Every kind (CloudStream, Mihon, Mangayomi, LNReader…) hands over a SourceSet, so all look the same.
 */

/** One kind of extension: what's installed, what its stores offer, and what can be done with each. */
internal class SourceSet(
    val id: String,
    /** As named on its cards ("Mihon"). */
    val name: String,
    val installed: List<GItem>,
    val available: List<GItem>,
    val busy: Set<String> = emptySet(),
    /** How far a download is, when that's known. */
    val progress: Map<String, Float> = emptyMap(),
    val loading: Boolean = false,
    /** Its stores that couldn't be read last time. */
    val missed: List<String> = emptyList(),
    val stores: List<StoreInfo> = emptyList(),
    /** Whether adult ones wait for the NSFW button. */
    val adultFilter: Boolean = true,
    val addLabel: String = "Install",
    /** Installs one, or updates it. */
    val install: suspend (GItem) -> Unit = {},
    val refresh: suspend () -> Unit = {},
    val open: (GItem) -> Unit,
    /** Turns one on or off; null for a kind without that. */
    val toggle: ((GItem) -> Unit)? = null,
    val remove: (GItem) -> Unit,
    /** Reads one again, where that means something (a folder). */
    val reread: ((GItem) -> (() -> Unit)?)? = null,
    /** Its sheet; null for one with nothing to set, which a tap opens. */
    val details: ((GItem) -> ExtensionDetails)? = null,
    val removeStore: suspend (String) -> Unit = {},
    val storeMenu: (StoreInfo) -> List<Pair<String, () -> Unit>> = { emptyList() },
    /** Where the installed ones are. */
    val kept: String = "Kept on this device",
    val keptIcon: ImageVector = Icons.Rounded.Smartphone,
    /** Changes one, where there's something to change but no sheet (a server's address). */
    val edit: ((GItem) -> (() -> Unit)?)? = null,
)

/** One card: an extension with the kind it belongs to. */
private class SourceEntry(val set: SourceSet, val item: GItem) { val id = "${set.id}:${item.key}" }

/** Another way to add something: a row above the extensions on Browse. */
internal class SourceWay(val icon: ImageVector, val title: String, val about: String, val onOpen: () -> Unit)

private val Card = RoundedCornerShape(16.dp)
private val Red = Color(0xFFEF4444)

internal fun langLabel(code: String) = if (code == "all") "Multi" else languageName(code)

@Composable
private fun CardGrid(side: Dp, query: String, least: Dp = 320.dp, top: String = "", content: LazyGridScope.() -> Unit) {
    val grid = rememberLazyGridState()
    // The list holds on to its first card, so what comes back above it when a search is cleared would stay out of sight.
    // So would one that was just added at the top.
    val now = "$top|$query"
    var listed by rememberSaveable { mutableStateOf(now) }
    LaunchedEffect(now) { if (listed != now) { listed = now; grid.scrollToItem(0) } }
    LazyVerticalGrid(
        GridCells.Adaptive(least), Modifier.fillMaxSize(), grid,
        contentPadding = PaddingValues(start = side, end = side, top = 4.dp, bottom = LocalBarInset.current + 28.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
    )
}

private fun LazyGridScope.full(key: String, content: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

/** The ones you have, those with an update first. */
@Composable
internal fun InstalledSources(side: Dp, sets: List<SourceSet>, query: String, notices: List<@Composable () -> Unit>, onUpdate: (List<Pair<SourceSet, GItem>>) -> Unit, onBrowse: () -> Unit) {
    val nsfw = rememberNsfw()
    var detailsOf by rememberSaveable { mutableStateOf<String?>(null) }
    val all = sets.flatMap { set -> set.installed.map { SourceEntry(set, it) } }
    all.firstOrNull { it.id == detailsOf }?.let { e -> e.set.details?.let { ExtensionSheet(it(e.item)) { detailsOf = null } } }
    val adult = all.any { it.set.adultFilter && it.item.nsfw }
    val listed = all.filter { nsfw.value || !it.set.adultFilter || !it.item.nsfw }
    val shown = listed.filter { query.isBlank() || it.item.name.contains(query.trim(), true) }.sortedWith(compareBy({ it.item.newVersion == null }, { it.item.name.lowercase() }))
    val updates = listed.filter { it.item.newVersion != null }
    CardGrid(side, query, 420.dp, top = sets.firstOrNull()?.let { set -> "${set.id}${set.installed.size}" }.orEmpty()) {
        notices.forEachIndexed { i, notice -> full("notice$i") { notice() } }
        if (updates.size > 1) full("updates") {
            Row(
                Modifier.fillMaxWidth().clip(Card).background(HarborColors.Accent.copy(alpha = 0.12f)).padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("${updates.size} updates", color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                CardButton("Update all", filled = true) { onUpdate(updates.map { it.set to it.item }) }
            }
        }
        if (all.isEmpty()) full("none") { PluginsEmpty("Nothing installed yet", "Pick the ones you want from your stores.", "Browse", onBrowse) }
        if (all.isNotEmpty() && shown.isEmpty() && query.isNotBlank()) full("nothing") { Nothing("No extensions match your search.") }
        // By where they are kept: your own, this device's, each server's.
        shown.groupBy { it.set.kept }.toList().sortedBy { (kept, _) -> sets.indexOfFirst { it.kept == kept } }.forEachIndexed { i, (kept, list) ->
        full("where_$kept") {
            Row(Modifier.padding(top = if (i == 0) 0.dp else 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(list.first().set.keptIcon, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(15.dp))
                Text(kept, color = HarborColors.InkSubtle, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                if (adult && i == 0) AdultPill(nsfw.value, nsfw.turn)
            }
        }
        items(list, key = { it.id }) { e ->
            val item = e.item
            val details = e.set.details
            InstalledSource(
                e, onClick = { if (details != null) detailsOf = e.id else e.set.open(item) },
                toggle = e.set.toggle?.let { toggle -> { CompositionLocalProvider(LocalSettingsCards provides true) { Switch(item.enabled, { toggle(item) }, colors = settingsSwitchColors()) } } },
            ) {
                when {
                    item.key in e.set.busy -> Working(e.set.progress[item.key])
                    item.newVersion != null -> CardButton("Update", filled = true) { onUpdate(listOf(e.set to item)) }
                    details != null -> SettingsPill { detailsOf = e.id }
                    else -> {
                        e.set.reread?.invoke(item)?.let { CardIcon(Icons.Rounded.Refresh, "Rescan folder", it) }
                        e.set.edit?.invoke(item)?.let { CardIcon(Icons.Rounded.Edit, "Edit", it) }
                        CardIcon(Icons.Rounded.DeleteOutline, "Remove") { e.set.remove(item) }
                    }
                }
            }
        }
        }
        // All of them hidden: the button that shows them stays.
        if (shown.isEmpty() && adult) full("adult") { Row { AdultPill(nsfw.value, nsfw.turn) } }
    }
}

/** What your stores offer and you don't have yet, by language. */
@Composable
internal fun BrowseSources(
    side: Dp, sets: List<SourceSet>, query: String, notices: List<@Composable () -> Unit>, ways: List<SourceWay>,
    /** The language listed at first ("any" for every one). */
    startLang: String,
    onInstall: (SourceSet, GItem) -> Unit, onStores: () -> Unit, onAdd: () -> Unit,
) {
    val nsfw = rememberNsfw()
    var lang by rememberSaveable { mutableStateOf(startLang) }
    var kind by rememberSaveable { mutableStateOf("any") }
    var picking by remember { mutableStateOf(false) }
    val mine = remember { setOf(java.util.Locale.getDefault().language, "en", "all") }
    val order = compareBy<String>({ it !in mine }, { it != "all" }, { languageName(it) })
    val offered = remember(sets) {
        sets.flatMap { set -> val have = set.installed.map { it.key }.toSet(); set.available.filter { it.key !in have }.map { SourceEntry(set, it) } }
    }
    val kinds = remember(offered) { offered.map { it.set.id to it.set.name }.distinct() }
    val adult = remember(offered) { offered.any { it.set.adultFilter && it.item.nsfw } }
    val langs = remember(offered) { offered.map { it.item.lang }.distinct().sortedWith(compareBy({ it != "all" }, { languageName(it) })) }
    val chosen = lang.takeIf { it in langs } ?: "any"
    val chosenKind = kind.takeIf { k -> kinds.any { it.first == k } } ?: "any"
    val groups = remember(offered, query, chosen, chosenKind, nsfw.value) {
        val q = query.trim()
        offered.filter { (nsfw.value || !it.set.adultFilter || !it.item.nsfw) && (chosenKind == "any" || it.set.id == chosenKind) }
            // A search looks through every language.
            .filter { if (q.isNotEmpty()) it.item.name.contains(q, true) || it.item.about.orEmpty().contains(q, true) else chosen == "any" || it.item.lang == chosen }
            .groupBy { it.item.lang }.toList().sortedWith(compareBy(order) { it.first })
    }
    val stores = sets.flatMap { it.stores }
    CardGrid(side, query) {
        notices.forEachIndexed { i, notice -> full("notice$i") { notice() } }
        if (query.isBlank()) {
            if (stores.isNotEmpty()) item(key = "stores") { WayRow(Icons.Rounded.Storefront, "Extension stores", { NameText(stores.joinToString(", ") { it.name }, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }, onStores) }
            ways.forEach { way -> item(key = "way_${way.title}") { WayRow(way.icon, way.title, { Text(way.about, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }, way.onOpen) } }
        }
        if (offered.isNotEmpty() && (langs.size > 1 || kinds.size > 1 || adult)) full("filters") {
            // Wraps: in a row that scrolls, a Pill's label is given no width.
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (langs.size > 1) Box {
                    val choices = languageChoices(langs)
                    Pill(choices.firstOrNull { it.first == chosen }?.second ?: "All languages", false, { picking = true }, arrow = true) { LanguageMark(chosen, 21.dp) }
                    if (picking) LanguagePanel(choices, setOf(chosen), { picking = false }) { picking = false; lang = it }
                }
                if (adult) AdultPill(nsfw.value, nsfw.turn)
                if (kinds.size > 1) (listOf("any" to "All") + kinds).forEach { (id, name) -> Pill(name, id == chosenKind, { kind = id }) }
            }
        }
        if (stores.isEmpty()) full("nostore") { PluginsEmpty("No stores yet", "Add a store's link to see the extensions it offers.", "Add", onAdd) }
        else if (groups.isEmpty()) full("nothing") {
            if (offered.isEmpty() && sets.any { it.loading }) Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = HarborColors.Accent) }
            else Nothing(if (query.isNotBlank()) "No extensions match your search." else if (offered.isEmpty()) "You have everything your stores offer." else "Nothing here with these filters.")
        }
        groups.forEach { (code, list) ->
            if (groups.size > 1) full("h_$code") {
                Row(Modifier.padding(top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LanguageMark(code)
                    Text(langLabel(code), color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    NameText("${list.size}", color = HarborColors.InkSubtle, fontSize = 13.sp)
                }
            }
            items(list, key = { it.id }) { e ->
                val item = e.item
                SourceCard(e, listOfNotNull(item.kind ?: e.set.name, item.store, if (item.installable) null else "Turned off by its store")) {
                    if (item.key in e.set.busy) Working(e.set.progress[item.key])
                    else if (item.installable) CardButton(e.set.addLabel, filled = true) { onInstall(e.set, item) }
                }
            }
        }
    }
}

@Composable
private fun Nothing(text: String) = Text(text, color = HarborColors.InkMuted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp))

@Composable
private fun AdultPill(on: Boolean, turn: (Boolean) -> Unit) =
    Pill("NSFW", on, { turn(!on) }, mark = if (!on) null else ({ Icon(Icons.Rounded.Check, null, tint = HarborColors.Canvas, modifier = Modifier.size(16.dp)) }))

@Composable
internal fun WayRow(icon: ImageVector, title: String, about: @Composable () -> Unit, onOpen: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(Card).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, Card).clickable(onClick = onOpen).padding(horizontal = 14.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    Icon(icon, null, tint = HarborColors.Accent, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).padding(11.dp))
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        about()
    }
    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
}

/** One you have, as the Addons page's cards: its name, version and switch, then what it is and its settings. */
@Composable
private fun InstalledSource(entry: SourceEntry, onClick: () -> Unit, toggle: (@Composable () -> Unit)?, actions: @Composable () -> Unit) {
    val e = entry.item
    val shape = RoundedCornerShape(18.dp)
    val dim = if (e.enabled) 1f else 0.5f
    Column(
        Modifier.fillMaxWidth().clip(shape).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, shape).clickable(onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.alpha(dim)) { SourceIcon(e) }
            Column(Modifier.weight(1f).alpha(dim), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NameText(e.name, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val line = listOfNotNull(versionOf(e), if (e.enabled) e.about?.takeIf { it.isNotBlank() && !it.trim().equals(e.name, true) } else I18n.tr("Off"))
                if (line.isNotEmpty()) NameText(line.joinToString("  ·  "), color = HarborColors.InkSubtle, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            toggle?.invoke()
        }
        e.error?.let { Text(it, color = Red, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOfNotNull(e.kind ?: entry.set.name, e.lang.takeIf { it.isNotEmpty() }?.let(::langLabel)).forEach { InstallTag(it, HarborColors.InkMuted) }
                if (e.nsfw) NsfwTag()
            }
            actions()
        }
    }
}

/** The Addons page's Configure button, for an extension's sheet. */
@Composable
private fun SettingsPill(onClick: () -> Unit) = Row(
    Modifier.height(34.dp).clip(RoundedCornerShape(50)).background(HarborColors.Elevated).clickable(onClick = onClick).padding(horizontal = 13.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    Icon(Icons.Rounded.Tune, null, tint = HarborColors.Ink, modifier = Modifier.size(15.dp))
    Text("Settings", color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

/** An installed app's own icon; else its store's. */
@Composable
private fun SourceIcon(e: GItem) {
    val context = LocalContext.current
    val own = remember(e.pkg) { e.pkg?.let { runCatching { context.packageManager.getApplicationIcon(it) }.getOrNull() } }
    if (e.glyph != null) Icon(e.glyph, null, tint = HarborColors.Accent, modifier = Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).padding(12.dp))
    else ExtensionIcon(own ?: e.iconUrl, 46.dp)
}

/** The version keeps its direction: in Arabic "3 → 4" turned into "4 → 3". */
private fun versionOf(e: GItem): String? = e.version.removePrefix("v").takeIf { it.isNotBlank() }
    ?.let { v -> "\u2066" + (if (e.newVersion != null) "$v \u2192 ${e.newVersion.removePrefix("v")}" else "v$v") + "\u2069" }

@Composable
private fun SourceCard(entry: SourceEntry, facts: List<String>, end: @Composable () -> Unit) {
    val e = entry.item
    Row(
        Modifier.fillMaxWidth().heightIn(min = 76.dp).clip(Card).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, Card)
            .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            SourceIcon(e)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NameText(e.name, color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                e.about?.takeIf { it.isNotBlank() && !it.trim().equals(e.name, true) }?.let { Text(it, color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NameText((facts.map { I18n.tr(it) } + listOfNotNull(versionOf(e))).joinToString(" \u00b7 "), color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (e.nsfw) NsfwTag()
                }
                e.error?.let { Text(it, color = Red, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        }
        end()
    }
}

@Composable
private fun Working(progress: Float?) =
    if (progress != null && progress > 0f) CircularProgressIndicator({ progress }, Modifier.size(24.dp), color = HarborColors.Accent, trackColor = HarborColors.Raised, strokeWidth = 2.5.dp)
    else CircularProgressIndicator(Modifier.size(24.dp), color = HarborColors.Accent, strokeWidth = 2.dp)

@Composable
private fun CardIcon(icon: ImageVector, label: String, onClick: () -> Unit) =
    Icon(icon, label, tint = HarborColors.InkMuted, modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick).padding(9.dp))

@Composable
private fun CardButton(label: String, filled: Boolean, onClick: () -> Unit) = Text(
    label, color = if (filled) HarborColors.Canvas else HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (filled) HarborColors.Ink else HarborColors.Raised).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
)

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
