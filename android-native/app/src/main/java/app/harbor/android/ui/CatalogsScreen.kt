package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import app.harbor.android.ui.theme.DropdownMenu
import app.harbor.android.ui.theme.HarborGlass
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.AddonCatalogs
import app.harbor.android.data.HomeSettings
import app.harbor.android.data.KidsFilter
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.data.canPage
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.harborPage
import kotlinx.coroutines.launch
import app.harbor.android.ui.theme.solid

/*
 * Harbor's Catalogs page (src/views/catalogs.tsx): every catalog of your addons as a shelf of posters, with a
 * picker, a search and filters, and Customize, where each one is pinned, hidden or put on another page.
 */

/** What the page shows of [all] catalogs; apart from the drawing so it can be tested (PC's use-catalog-list.ts). */
internal class CatalogList(all: List<AddonCatalogs.Entry>, query: String, type: String?, addon: String?, pinned: List<String>, hidden: Collection<String>) {
    val types = all.map { it.catalog.type }.distinct()
    val addons = all.map { it.addonName }.distinct()
    val filtered = query.trim().let { q ->
        all.filter {
            (type == null || type !in types || it.catalog.type == type) && (addon == null || addon !in addons || it.addonName == addon) &&
                (q.isEmpty() || "${it.name} ${it.addonName}".contains(q, ignoreCase = true))
        }
    }
    val pins = pinned.mapNotNull { key -> filtered.firstOrNull { it.key == key } }
    /** By addon, without the pinned ones; the page also leaves the hidden ones out. */
    val rest = filtered.filter { it.key !in pinned }.groupBy { it.addonName }
    val groups = rest.mapValues { (_, list) -> list.filter { it.key !in hidden } }.filterValues { it.isNotEmpty() }
}

/** A shelf's titles so far, kept while Harbor runs so coming back from a title finds the page as it was. */
private class ShelfState(val entry: AddonCatalogs.Entry) {
    var metas by mutableStateOf<List<Meta>?>(null)
    var failed by mutableStateOf(false)
    private var fetched = 0
    private var busy = false
    private var done = false

    suspend fun start(again: Boolean = false) {
        if (metas != null || busy) return
        busy = true
        failed = false
        try {
            val first = AddonCatalogs.first(entry, again)
            if (first == null) failed = true
            else {
                fetched = first.size
                done = first.isEmpty() || !entry.catalog.canPage
                metas = KidsFilter.filterMetas(first).distinctBy { it.type + it.id }
            }
        } finally { busy = false }
    }

    suspend fun more() {
        val now = metas ?: return
        if (busy || done) return
        busy = true
        try {
            val next = AddonCatalogs.page(entry, skip = fetched)
            fetched += next.size
            val fresh = KidsFilter.filterMetas(next).filter { m -> now.none { it.id == m.id && it.type == m.type } }.distinctBy { it.type + it.id }
            if (fresh.isEmpty()) done = true else metas = now + fresh
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { done = true
        } finally { busy = false }
    }
}

private object Shelves {
    private val states = object : LinkedHashMap<String, ShelfState>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ShelfState>?) = size > 60
    }

    fun of(entry: AddonCatalogs.Entry): ShelfState = states.getOrPut("${entry.addon.transportUrl}|${entry.key}") { ShelfState(entry) }
}

@Composable
fun CatalogsScreen(repository: Repository, nav: BrowseNav, onBack: (() -> Unit)?, onAddons: () -> Unit, topInset: Dp = 0.dp) {
    val addons by repository.addons.collectAsState()
    val loading by repository.builtins.collectAsState().let { b -> remember { derivedStateOf { addons.isEmpty() && b.value.isEmpty() } } }
    val settings = HarborDisplay.settings
    val home = settings.homeGroup
    val all = remember(addons, settings.adultContent) { AddonCatalogs.list(addons) }
    var query by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    var addon by rememberSaveable { mutableStateOf<String?>(null) }
    var customize by rememberSaveable { mutableStateOf(false) }
    val shown = remember(all, query, type, addon, home.catalogsPinned, home.catalogsHidden) { CatalogList(all, query, type, addon, home.catalogsPinned, home.catalogsHidden) }
    fun update(change: (HomeSettings) -> HomeSettings) = repository.updateSettings { it.copy(homeGroup = change(it.homeGroup)) }
    fun viewAll(entry: AddonCatalogs.Entry, genre: String? = null) =
        nav.openCatalog(AddonCatalogs.Row(entry, null, if (genre == null) entry.name else "${entry.name} · $genre").toRow().let { if (genre == null) it else it.copy(genre = genre) })

    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    val side = if (wide) 24.dp else 16.dp
    LazyColumn(Modifier.fillMaxSize().harborPage().statusBarsPadding(), state = rememberLazyListState(), contentPadding = PaddingValues(top = topInset, bottom = 32.dp + LocalBarInset.current)) {
        item(key = "head") {
            Row(Modifier.fillMaxWidth().padding(horizontal = side, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (onBack != null) app.harbor.android.ui.manga.HeaderIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Catalogs", color = HarborColors.Ink, fontSize = if (wide) 32.sp else 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp)
                    Text(
                        if (customize) "Choose what shows, what stays hidden, and what sits up top." else "Everything your addons offer, shown as posters. Scroll, search, or filter to what you want.",
                        color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp,
                    )
                }
            }
        }
        if (all.isEmpty()) {
            item(key = "empty") { if (loading) ShelfSkeleton(side, null) else NoCatalogs(side, onAddons) }
            return@LazyColumn
        }
        if (!customize) item(key = "browser") { CatalogBrowser(all, Modifier.padding(horizontal = side, vertical = 8.dp)) { entry, genre -> viewAll(entry, genre) } }
        item(key = "filters") {
            Column(Modifier.padding(top = 10.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Customize is here and not beside the title, where a tablet's bell and friends float.
                Row(Modifier.padding(horizontal = side), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PluginSearchBox(query, { query = it }, Modifier.weight(1f, fill = false).widthIn(max = 560.dp), onSubmit = {}, onClear = { query = "" }, hint = "Search catalogs")
                    CustomizeToggle(customize) { customize = !customize }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = side), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TypeChip("All", type == null || type !in shown.types) { type = null }
                    shown.types.forEach { t -> TypeChip(AddonCatalogs.typeName(t), type == t) { type = t } }
                    if (shown.addons.size > 1) {
                        val logos = remember(all) { all.associate { it.addonName to it.addon.manifest.logo } }
                        PillSelect(
                            "Addon", addon?.takeIf { it in shown.addons } ?: I18n.tr("All"), null,
                            listOf(PillOption("", I18n.tr("All"))) + shown.addons.map { PillOption(it, it, logo = logos[it], hasLogo = true) },
                        ) { addon = it.ifEmpty { null } }
                    }
                }
            }
        }
        if (customize) {
            item(key = "about") {
                Text(
                    "Pin the catalogs you want up top, hide the ones you never open, and reorder your pinned rails. Show in puts a catalog on Home, Movies, Shows or Anime too.",
                    color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = side, vertical = 8.dp).fillMaxWidth().glass(RoundedCornerShape(16.dp), HarborColors.ElevatedSolid.copy(alpha = 0.25f), HarborColors.EdgeSoft).padding(horizontal = 18.dp, vertical = 14.dp),
                )
            }
            fun row(entry: AddonCatalogs.Entry) = item(key = "m:${entry.key}") {
                ManageRow(entry, home, wide, Modifier.animateItem().padding(horizontal = side, vertical = 3.dp), ::update)
            }
            if (shown.pins.isNotEmpty()) {
                item(key = "pins") { ManageHeading("Pinned to top", null, side) }
                shown.pins.forEach { row(it) }
            }
            shown.rest.forEach { (name, list) ->
                item(key = "mg:$name") { ManageHeading(name, list.first(), side) }
                list.forEach { row(it) }
            }
            if (shown.filtered.isEmpty()) item(key = "nomatch") { CatalogNote("No catalogs match your search.", side) }
            return@LazyColumn
        }
        if (shown.pins.isEmpty() && shown.groups.isEmpty()) {
            val gone = shown.filtered.size
            item(key = "nomatch") {
                if (gone == 0) CatalogNote("No catalogs match your search.", side)
                else CatalogNote(if (gone == 1) "You've hidden the one catalog that matched." else "You've hidden every catalog that matched.", side, "Customize") { customize = true }
            }
        }
        if (shown.pins.isNotEmpty()) {
            item(key = "pins") {
                Row(Modifier.padding(start = side, end = side, top = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.PushPin, null, tint = HarborColors.Accent, modifier = Modifier.size(18.dp))
                    Text("Pinned", color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text("${shown.pins.size}", color = HarborColors.InkSubtle, fontSize = 12.sp)
                }
            }
            items(shown.pins, key = { "c:${it.key}" }, contentType = { "shelf" }) { CatalogShelf(it, side, nav::openMeta) { viewAll(it) } }
        }
        shown.groups.forEach { (name, list) ->
            item(key = "g:$name") { GroupHeader(list.first().addon.manifest.logo, name, "${list.size}", side) }
            items(list, key = { "c:${it.key}" }, contentType = { "shelf" }) { entry -> CatalogShelf(entry, side, nav::openMeta) { viewAll(entry) } }
        }
    }
}

@Composable
private fun CustomizeToggle(on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.then(
            if (on) Modifier.solid(CircleShape, HarborColors.Solid)
            else Modifier.glass(CircleShape, HarborColors.ElevatedSolid.copy(alpha = 0.4f), HarborColors.EdgeSoft),
        ).clickable(onClick = onClick).heightIn(min = 42.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val ink = if (on) HarborColors.OnSolid else HarborColors.InkMuted
        if (on) Icon(Icons.Rounded.Check, null, tint = ink, modifier = Modifier.size(17.dp))
        else Icon(painterResource(R.drawable.set_pencil_outline), null, tint = ink, modifier = Modifier.size(14.dp))
        Text(if (on) "Done" else "Customize", color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun TypeChip(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.then(
            if (on) Modifier.solid(CircleShape, HarborColors.Solid)
            else Modifier.glass(CircleShape, HarborColors.ElevatedSolid.copy(alpha = 0.4f)),
        ).clickable(onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (on) HarborColors.OnSolid else HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

private class PillOption(val value: String, val label: String, val sub: String? = null, val logo: String? = null, val hasLogo: Boolean = false)

/** A pill with a small name and its value, opening a list; a long list can be searched. */
@Composable
private fun PillSelect(name: String, value: String, logoOf: AddonCatalogs.Entry?, options: List<PillOption>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var find by remember(open) { mutableStateOf("") }
    Box {
        Row(
            Modifier.glass(CircleShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.5f), if (open) HarborColors.Edge else HarborColors.EdgeSoft)
                .clickable { open = true }.heightIn(min = 42.dp).padding(start = 14.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(name, color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (logoOf != null) PluginIcon(logoOf.addon.manifest.logo, logoOf.addonName, 19.dp)
            Text(value, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 190.dp))
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(open, { open = false }, containerColor = HarborColors.Elevated, shape = RoundedCornerShape(16.dp), modifier = Modifier.widthIn(min = 220.dp, max = 320.dp).heightIn(max = 380.dp)) {
            if (options.size > 8) PluginSearchBox(find, { find = it }, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), onSubmit = {}, onClear = { find = "" }, hint = "Search")
            val matching = options.filter { find.isBlank() || "${it.label} ${it.sub.orEmpty()}".contains(find.trim(), ignoreCase = true) }
            if (matching.isEmpty()) Text("No matches", color = HarborColors.InkSubtle, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
            matching.forEach { o ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(o.label, color = if (o.label == value) HarborColors.Ink else HarborColors.InkMuted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            o.sub?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    },
                    leadingIcon = if (o.hasLogo) ({ PluginIcon(o.logo, o.sub ?: o.label, 22.dp) }) else null,
                    trailingIcon = if (o.label == value) ({ Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(18.dp)) }) else null,
                    onClick = { open = false; onPick(o.value) },
                )
            }
        }
    }
}

/** PC's "Browse your catalogs": type, catalog and genre, then the whole catalog as a grid. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogBrowser(all: List<AddonCatalogs.Entry>, modifier: Modifier, onBrowse: (AddonCatalogs.Entry, String?) -> Unit) {
    val types = remember(all) { all.map { it.catalog.type }.distinct() }
    var pickedType by rememberSaveable { mutableStateOf("") }
    var pickedKey by rememberSaveable { mutableStateOf("") }
    var pickedGenre by rememberSaveable { mutableStateOf("") }
    val type = pickedType.takeIf { it in types } ?: types.first()
    val ofType = remember(all, type) { all.filter { it.catalog.type == type } }
    val selected = ofType.firstOrNull { it.key == pickedKey } ?: ofType.first()
    val genre = pickedGenre.takeIf { it in selected.genres }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Browse your catalogs", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        FlowRow(
            Modifier.glass(RoundedCornerShape(20.dp), HarborColors.ElevatedSolid.copy(alpha = 0.3f), HarborColors.edgeSoft(0.5f)).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PillSelect("Type", I18n.tr(AddonCatalogs.typeName(type)), null, types.map { PillOption(it, I18n.tr(AddonCatalogs.typeName(it))) }) { pickedType = it; pickedKey = ""; pickedGenre = "" }
            PillSelect("Catalog", selected.name, selected, ofType.map { PillOption(it.key, it.name, it.addonName, it.addon.manifest.logo, true) }) { pickedKey = it; pickedGenre = "" }
            if (selected.genres.isNotEmpty()) PillSelect("Genre", genre ?: I18n.tr("All genres"), null, listOf(PillOption("", I18n.tr("All genres"))) + selected.genres.distinct().map { PillOption(it, it) }) { pickedGenre = it }
            Box(
                Modifier.solid(CircleShape, HarborColors.Solid).clickable { onBrowse(selected, genre) }.heightIn(min = 42.dp).padding(horizontal = 22.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Browse", color = HarborColors.OnSolid, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

/** One catalog: its name and kind, View all, and its posters, more of them as the row scrolls. */
@Composable
private fun CatalogShelf(entry: AddonCatalogs.Entry, side: Dp, onOpen: (Meta) -> Unit, onAll: () -> Unit) {
    val state = remember(entry) { Shelves.of(entry) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(state) { state.start() }
    val settings = HarborDisplay.settings
    val metas = remember(state.metas, settings.hideAnime) {
        state.metas?.let { list -> if (settings.hideAnime && entry.catalog.type == "anime") emptyList() else list }
    }
    // An empty catalog takes no room.
    if (metas != null && metas.isEmpty()) return
    Column(Modifier.padding(top = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = side), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(entry.name, color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(AddonCatalogs.typeName(entry.catalog.type), color = HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 1)
            }
            Row(Modifier.clip(CircleShape).clickable(onClick = onAll).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("View all", color = HarborColors.InkSubtle, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
            }
        }
        val width = 124.dp * settings.posterScale
        when {
            metas != null -> {
                val row = rememberLazyListState()
                val nearEnd by remember(row, metas.size) { derivedStateOf { (row.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= metas.size - 6 } }
                LaunchedEffect(nearEnd, metas.size) { if (nearEnd) state.more() }
                LazyRow(state = row, contentPadding = PaddingValues(horizontal = side, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(metas, key = { it.type + it.id }, contentType = { "poster" }) { meta -> PosterTile(meta, Modifier.width(width), inRow = true) { onOpen(meta) } }
                }
            }
            state.failed -> Row(
                Modifier.padding(horizontal = side, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp)).padding(start = 18.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("This catalog didn't answer.", color = HarborColors.InkMuted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                HGhostButton(onClick = { scope.launch { state.start(again = true) } }) { Text("Retry") }
            }
            // As tall as the posters with their titles, so the page doesn't jump when they arrive.
            else -> Row(Modifier.padding(horizontal = side, vertical = 8.dp).height(width * 1.5f + 46.dp).clip(RoundedCornerShape(0.dp)), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(12) { Box(Modifier.requiredWidth(width).height(width * 1.5f).glass(RoundedCornerShape(12.dp), if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.35f))) }
            }
        }
    }
}

@Composable
private fun ManageHeading(title: String, entry: AddonCatalogs.Entry?, side: Dp) {
    Row(Modifier.padding(start = side, end = side, top = 20.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (entry == null) Icon(Icons.Rounded.PushPin, null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
        else PluginIcon(entry.addon.manifest.logo, entry.addonName, 18.dp)
        Text(title, color = HarborColors.InkSubtle, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** One catalog in Customize: where it shows, whether it is hidden, and its place on top. */
@Composable
private fun ManageRow(entry: AddonCatalogs.Entry, home: HomeSettings, wide: Boolean, modifier: Modifier, update: ((HomeSettings) -> HomeSettings) -> Unit) {
    val at = home.catalogsPinned.indexOf(entry.key)
    val hidden = entry.key in home.catalogsHidden
    fun step(by: Int) = update { h ->
        val from = h.catalogsPinned.indexOf(entry.key)
        if (from < 0 || from + by !in h.catalogsPinned.indices) h else h.copy(catalogsPinned = h.catalogsPinned.toMutableList().apply { add(from + by, removeAt(from)) })
    }
    val shape = RoundedCornerShape(14.dp)
    val buttons = @Composable {
        if (at >= 0) {
            ManageButton(Icons.Rounded.KeyboardArrowUp, "Move up", enabled = at > 0) { step(-1) }
            ManageButton(Icons.Rounded.KeyboardArrowDown, "Move down", enabled = at < home.catalogsPinned.lastIndex) { step(1) }
        }
        ManageButton(if (hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (hidden) "Show this catalog" else "Hide this catalog", on = hidden) {
            update { it.copy(catalogsHidden = if (hidden) it.catalogsHidden - entry.key else it.catalogsHidden + entry.key) }
        }
        ManageButton(if (at >= 0) Icons.Rounded.PushPin else Icons.Outlined.PushPin, if (at >= 0) "Unpin" else "Pin to top", on = at >= 0) {
            update { it.copy(catalogsPinned = if (at >= 0) it.catalogsPinned - entry.key else it.catalogsPinned + entry.key) }
        }
    }
    Column(
        modifier.fillMaxWidth().glass(shape, HarborColors.ElevatedSolid.copy(alpha = 0.25f), HarborColors.EdgeSoft).padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).alpha(if (hidden) 0.45f else 1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PluginIcon(entry.addon.manifest.logo, entry.addonName, 32.dp)
                Column {
                    Text(entry.name, color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${entry.addonName} · ${I18n.tr(AddonCatalogs.typeName(entry.catalog.type))}", color = HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (wide) { ShowIn(entry, home, update); buttons() }
        }
        if (!wide) Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { ShowIn(entry, home, update) }
            buttons()
        }
    }
}

@Composable
private fun ManageButton(icon: ImageVector, label: String, enabled: Boolean = true, on: Boolean = false, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(44.dp).alpha(if (enabled) 1f else 0.25f)) {
        Icon(icon, label, tint = if (on) HarborColors.Accent else HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
    }
}

/** PC's "Show in" (catalog-section-picker.tsx): the pages this catalog is a row on, besides this one. */
@Composable
private fun ShowIn(entry: AddonCatalogs.Entry, home: HomeSettings, update: ((HomeSettings) -> HomeSettings) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf(false) }
    val labels = listOf("home" to "Home", "movies" to "Movies", "shows" to "Shows", "anime" to "Anime")
    val sections = AddonCatalogs.sections(home.pinnedCatalogs, entry.key)
    Column(horizontalAlignment = Alignment.Start) {
        Box {
            Row(
                Modifier.glass(RoundedCornerShape(10.dp), if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.5f), HarborColors.EdgeSoft)
                    .clickable { open = true }.heightIn(min = 40.dp).padding(start = 12.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val words = labels.filter { it.first in sections }.joinToString(", ") { I18n.tr(it.second) }.ifEmpty { I18n.tr("Catalogs only") }
                Text(words, color = if (sections.isEmpty()) HarborColors.InkMuted else HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 170.dp))
                Icon(Icons.Rounded.KeyboardArrowDown, "Show in", tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(open, { open = false }, containerColor = HarborColors.Elevated, shape = RoundedCornerShape(16.dp), modifier = Modifier.widthIn(min = 200.dp)) {
                Text("Show in", color = HarborColors.InkSubtle, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                labels.forEach { (id, label) ->
                    DropdownMenuItem(
                        text = { Text(label, color = if (id in sections) HarborColors.Ink else HarborColors.InkMuted, fontSize = 15.sp) },
                        trailingIcon = { if (id in sections) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(20.dp)) },
                        // Stays open: a catalog can be on several pages.
                        onClick = {
                            val next = AddonCatalogs.toggle(home.pinnedCatalogs, entry, id)
                            full = next == null
                            if (next != null) update { it.copy(pinnedCatalogs = next) }
                        },
                    )
                }
                if (full) Text(
                    I18n.tr("You can add up to {count} catalogs. Remove one first.").replace("{count}", "${AddonCatalogs.PIN_CAP}"),
                    color = HarborColors.Danger, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.widthIn(max = 220.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun CatalogNote(text: String, side: Dp, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        Modifier.padding(horizontal = side, vertical = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)).padding(horizontal = 20.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(text, color = HarborColors.InkMuted, fontSize = 14.sp, textAlign = TextAlign.Center)
        action?.let { HGhostButton(onClick = onAction) { Text(it) } }
    }
}

@Composable
private fun NoCatalogs(side: Dp, onAddons: () -> Unit) {
    Column(
        Modifier.padding(horizontal = side, vertical = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)).padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(R.drawable.set_puzzle), null, tint = HarborColors.InkSubtle, modifier = Modifier.size(32.dp))
        Text("No catalogs yet", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text("Install a Stremio addon and its catalogs show up here as poster rails, ready to browse.", color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 420.dp))
        HButton(onClick = onAddons) { Text("Browse addons") }
    }
}
