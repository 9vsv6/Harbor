package app.harbor.android.ui

import app.harbor.android.ui.theme.harborPage
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.harbor.android.data.AddonClient
import app.harbor.android.data.KidsFilter
import app.harbor.android.data.Meta
import app.harbor.android.data.plugins.PluginBrowse
import app.harbor.android.data.plugins.Plugins
import app.harbor.android.data.Repository
import app.harbor.android.data.Tmdb
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Spacer
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import app.harbor.android.data.Net
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Everything one search found. */
internal class SearchFound(val titles: List<Meta>, val people: List<Tmdb.PersonHit>)

/**
 * The Search page: the field, chips for the kinds of titles found, the best match on a card of its own,
 * the people, then the other titles. With nothing typed: your recent searches and the genres.
 */
@Composable
fun SearchScreen(
    repository: Repository,
    onOpen: (Meta) -> Unit,
    onPerson: (id: Int, name: String) -> Unit,
    onPlugin: (PluginBrowse.Item) -> Unit,
    onGenre: (type: String, genre: String) -> Unit,
) {
    val addons by repository.addons.collectAsState()
    val builtins by repository.builtins.collectAsState()
    // A search started from Home's bar lands here: taken before the first frame, so the page opens
    // already searching for it instead of empty.
    var handedOver by remember { mutableStateOf(if (SearchBridge.pending.value != null) 1 else 0) }
    var query by rememberSaveable { mutableStateOf(SearchBridge.pending.value?.also { SearchBridge.pending.value = null } ?: "") }
    val pending by SearchBridge.pending.collectAsState()
    LaunchedEffect(pending) { pending?.let { query = it; SearchBridge.pending.value = null; handedOver++ } }
    val context = LocalContext.current
    // Back from a title: the last results show at once, without searching again.
    var found by remember { mutableStateOf(SearchMemory.results(query)) }
    var loading by remember { mutableStateOf(query.trim().length >= 2 && found == null) }
    var history by remember { mutableStateOf(SearchBridge.history(context)) }
    val keyboard = LocalSoftwareKeyboardController.current
    // Search drops the field's focus too, so turning the phone doesn't bring the keyboard back over the results.
    val focusManager = LocalFocusManager.current
    // A search handed over from Home's panel: when that panel closes, Compose hands focus back to this
    // field and the keyboard pops up over the results (and again each time the phone turns). Clearing
    // it doesn't stick, so the field takes no focus after a handover until you touch it.
    var mayFocus by remember { mutableStateOf(handedOver == 0) }
    val field = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val fieldTouch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    LaunchedEffect(fieldTouch) {
        fieldTouch.interactions.collect { if (it is androidx.compose.foundation.interaction.PressInteraction.Press) mayFocus = true }
    }
    // With a keyboard, focus that is only cleared jumps to the first button: it rests here instead.
    val rest = remember { FocusRequester() }
    fun letGo() { focusManager.clearFocus(); runCatching { rest.requestFocus() } }
    LaunchedEffect(handedOver) {
        if (handedOver == 0) return@LaunchedEffect
        mayFocus = false
        letGo()
        keyboard?.hide()
    }

    val grid = rememberLazyGridState()
    LaunchedEffect(query, addons, builtins) {
        val q = query.trim()
        if (q.length < 2) {
            found = null
            loading = false
            return@LaunchedEffect
        }
        SearchMemory.results(q)?.let { found = it; loading = false; return@LaunchedEffect }
        // Wait for typing to pause; a search handed over from Home starts at once.
        if (found != null || !loading) delay(TYPING_PAUSE)
        loading = true
        try {
            coroutineScope {
                // Beside the addons, never after them: people who come in later would push the titles down.
                val people = async { withTimeoutOrNull(4_000) { searchPeople(repository, q) }.orEmpty() }
                val titles = searchCatalogs(repository, q)
                found = SearchFound(titles, people.await()).also { SearchMemory.put(q, it) }
            }
        } finally { loading = false }
        // Titles without a poster go after the ones that have one, unless you are already looking further down.
        val now = found ?: return@LaunchedEffect
        val bare = withTimeoutOrNull(5_000) { withoutPoster(now.titles.drop(1)) }.orEmpty()
        if (bare.isEmpty()) return@LaunchedEffect
        val sorted = SearchFound(now.titles.sortedBy { it.id in bare }, now.people)
        SearchMemory.put(q, sorted)
        if (grid.firstVisibleItemIndex == 0) found = sorted
    }

    // Your plugins' own finds, each as it answers: beside the search, which never waits for them.
    val pluginState by Plugins.state.collectAsState()
    val askPlugins = PluginBrowse.inSearch(pluginState)
    var fromPlugins by remember { mutableStateOf(SearchMemory.plugins(query).orEmpty()) }
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(query, askPlugins) {
        val q = query.trim()
        fromPlugins = if (askPlugins) SearchMemory.plugins(q).orEmpty() else emptyList()
        asking = askPlugins && q.length >= 2 && SearchMemory.plugins(q) == null
        if (!asking) return@LaunchedEffect
        delay(TYPING_PAUSE)
        val all = PluginBrowse.search(context, q) { some -> scope.launch { if (query.trim() == q && asking) fromPlugins = some } }
        SearchMemory.putPlugins(q, all)
        fromPlugins = all
        asking = false
    }
    var grown by remember { mutableStateOf<GridSource?>(null) }

    // A new search starts at its top; coming back from a title keeps your place.
    var kind by rememberSaveable { mutableStateOf(SearchKind.All) }
    var shownFor by rememberSaveable { mutableStateOf("") }
    val shown = found
    LaunchedEffect(shown) {
        val q = query.trim()
        if (shownFor != q) { shownFor = q; kind = SearchKind.All; grid.scrollToItem(0) }
    }
    val kinds = remember(shown, fromPlugins, asking) {
        val own = shown?.let(::searchKinds).orEmpty()
        if (!asking && fromPlugins.isEmpty()) own
        else own.ifEmpty { listOf(SearchKind.All to 0) }.let { list ->
            val more = fromPlugins.sumOf { g -> g.providers.sumOf { it.second.size } }
            list.map { (kind, count) -> kind to if (kind == SearchKind.All) count + more else count } + (SearchKind.Plugins to more)
        }
    }
    val picked = kind.takeIf { k -> kinds.any { it.first == k } } ?: SearchKind.All

    fun open(meta: Meta) { SearchBridge.remember(context, query); onOpen(meta) }
    fun openPlugin(item: PluginBrowse.Item) { SearchBridge.remember(context, query); grown = null; onPlugin(item) }
    fun openPerson(person: Tmdb.PersonHit) { SearchBridge.remember(context, query); onPerson(person.id, person.name) }

    val wide = tabletLayout()
    val side = if (wide) 24.dp else 16.dp
    val full: LazyGridScope.(String, @Composable () -> Unit) -> Unit = { key, content ->
        item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = key) { content() }
    }
    Column(Modifier.fillMaxSize().harborPage().statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.focusRequester(rest).focusable())
        SearchField(
            query, { query = it }, loading = loading && shown != null, source = fieldTouch,
            // Emptied to type something else: the field takes focus again, even after a search handed over.
            onClear = {
                query = ""
                mayFocus = true
                scope.launch { withFrameNanos {}; runCatching { field.requestFocus() }; keyboard?.show() }
            },
            onSearch = { keyboard?.hide(); letGo(); SearchBridge.remember(context, query); history = SearchBridge.history(context) },
            modifier = Modifier.padding(start = side, end = side, top = 12.dp, bottom = 12.dp).widthIn(max = 760.dp).fillMaxWidth(),
            fieldModifier = Modifier.focusRequester(field).focusProperties { canFocus = mayFocus },
        )
        val padding = PaddingValues(start = side, end = side, top = 4.dp, bottom = 32.dp + LocalBarInset.current)
        val posters = GridCells.Adaptive(minSize = 112.dp * HarborDisplay.settings.posterScale)
        when {
            loading && shown == null -> SearchPlaceholder(posters, padding, wide)
            shown == null -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                contentPadding = padding,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (history.isNotEmpty()) full("recent") {
                    RecentSearches(
                        history,
                        onPick = { query = it; letGo(); keyboard?.hide() },
                        onForget = { SearchBridge.forget(context, it); history = SearchBridge.history(context) },
                    )
                }
                full("genres") { SearchHeading("Browse by Genre") }
                items(GENRE_TILES, key = { it }) { genre -> GenreTile(genre, Modifier.fillMaxWidth()) { onGenre("movie", genre) } }
            }
            shown.titles.isEmpty() && shown.people.isEmpty() && fromPlugins.isEmpty() && !asking -> SearchNothing(query.trim())
            else -> LazyVerticalGrid(
                columns = if (picked == SearchKind.People) GridCells.Adaptive(minSize = 100.dp) else posters,
                state = grid,
                contentPadding = padding,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // One kind alone needs no chips.
                if (kinds.size > 2) full("kinds") { SearchKinds(kinds, picked, side, asking) { kind = it } }
                val plugins: LazyGridScope.() -> Unit = {
                    fromPlugins.forEach { group ->
                        full("plugin:${group.pluginId}") {
                            PluginFinds(group, side, ::openPlugin) { api, list ->
                                grown = GridSource("${group.pluginName} · $api", list) { page -> PluginBrowse.searchPage(context, group.pluginId, api, query.trim(), page) }
                            }
                        }
                    }
                    if (asking && (fromPlugins.isEmpty() || picked == SearchKind.Plugins)) full("asking") { Box(Modifier.bleed(side)) { ShelfSkeleton(side, "Plugins") } }
                }
                when (picked) {
                    SearchKind.All -> {
                        val best = shown.titles.firstOrNull()
                        // Someone searched for by name comes before the titles that only mention it.
                        val nameFirst = shown.people.firstOrNull()?.let { sameName(it.name, query) } == true
                        if (nameFirst || best == null && shown.people.isNotEmpty()) full("people") { SearchPeople(shown.people, side, ::openPerson) }
                        if (best != null) full("best") { TopMatchCard(best, repository, wide) { open(best) } }
                        if (!nameFirst && best != null && shown.people.isNotEmpty()) full("people") { SearchPeople(shown.people, side, ::openPerson) }
                        val rest = shown.titles.drop(1)
                        if (rest.isNotEmpty()) {
                            full("rest") { SearchHeading("More results") }
                            items(rest, key = { it.type + it.id }, contentType = { "poster" }) { meta -> SearchPoster(meta, kindShown = true, Modifier.animateItem()) { open(meta) } }
                        }
                        plugins()
                    }
                    SearchKind.Plugins -> plugins()
                    SearchKind.People -> items(shown.people, key = { "person:${it.id}" }, contentType = { "person" }) { p -> PersonTile(p, Modifier.fillMaxWidth()) { openPerson(p) } }
                    else -> items(shown.titles.filter { searchKind(it) == picked }, key = { it.type + it.id }, contentType = { "poster" }) { meta ->
                        SearchPoster(meta, kindShown = false, Modifier.animateItem()) { open(meta) }
                    }
                }
            }
        }
    }
    grown?.let { g -> PluginGrid(g, onOpen = ::openPlugin, onClose = { grown = null }) }
}

/** What one plugin found: its name, then a row for each of its sites. */
@Composable
private fun PluginFinds(group: PluginBrowse.SearchGroup, side: Dp, onOpen: (PluginBrowse.Item) -> Unit, onAll: (String, List<PluginBrowse.Item>) -> Unit) {
    Column(Modifier.bleed(side)) {
        GroupHeader(group.pluginIcon, group.pluginName, "${group.providers.sumOf { it.second.size }} results", side)
        group.providers.forEach { (api, list) -> Shelf(api, null, list, side, onOpen) { onAll(api, list) } }
    }
}

/** The last search's results, kept while the app runs, so coming back from a title shows them again. */
internal object SearchMemory {
    private var last: Pair<String, SearchFound>? = null
    fun results(query: String): SearchFound? = last?.takeIf { it.first == query.trim() && query.trim().length >= 2 }?.second
    fun put(query: String, found: SearchFound) { last = query.trim() to found }

    private var lastPlugins: Pair<String, List<PluginBrowse.SearchGroup>>? = null
    fun plugins(query: String): List<PluginBrowse.SearchGroup>? = lastPlugins?.takeIf { it.first == query.trim() }?.second
    fun putPlugins(query: String, found: List<PluginBrowse.SearchGroup>) { lastPlugins = query.trim() to found }
}

/** Actors, directors and writers by that name, from TMDB. A kids profile gets none. */
private suspend fun searchPeople(repository: Repository, q: String): List<Tmdb.PersonHit> {
    val key = repository.tmdbKey.value?.takeIf { KidsFilter.activeKid == null } ?: return emptyList()
    return runCatching { Tmdb.searchPeople(key, q) }.getOrDefault(emptyList())
}

/** The titles whose poster their source says it doesn't have. A slow or failed answer counts as having one. */
private suspend fun withoutPoster(titles: List<Meta>): Set<String> = coroutineScope {
    val slots = Semaphore(8)
    titles.map { meta ->
        async {
            val url = meta.poster ?: return@async null
            val gone = slots.withPermit {
                runCatching {
                    with(Net) { client.newCall(okhttp3.Request.Builder().url(url).head().build()).await { it.code == 404 || it.code == 410 } }
                }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(false)
            }
            meta.id.takeIf { gone }
        }
    }.awaitAll().filterNotNull().toSet()
}

/** Whether two names are the same but for case, accents and punctuation. */
internal fun sameName(a: String, b: String) = normalizeSearchTitle(a).let { it.isNotEmpty() && it == normalizeSearchTitle(b) }

private val searchMarks = Regex("""\p{M}+""")
private val searchSeparators = Regex("""[^\p{L}\p{N}]+""")

private fun normalizeSearchTitle(title: String) = java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFD)
    .replace(searchMarks, "").lowercase().replace(searchSeparators, " ").trim()

/** "matrix" is how people look for The Matrix. */
private val leadingArticle = Regex("^(the|a|an) (?=.)")

internal fun rankSearchResults(results: List<Meta>, query: String, topMatch: Meta? = null): List<Meta> {
    val q = normalizeSearchTitle(query)
    val top = topMatch?.let { match -> results.firstOrNull { it.id == match.id } ?: match }
    val candidates = if (top == null) results else listOf(top) + results.filterNot { it.id == top.id }
    if (q.isEmpty()) return candidates
    val bare = q.replace(leadingArticle, "")
    val typed = query.trim().lowercase().replace(leadingArticle, "")
    return candidates.map { meta ->
        val full = normalizeSearchTitle(meta.name)
        val name = full.replace(leadingArticle, "")
        val rank = when {
            // "home" is Home before it's Home!, unless TMDB says otherwise.
            full == q || name == bare -> if (meta === top || meta.name.trim().lowercase().replace(leadingArticle, "") == typed) 0 else 1
            full.startsWith(q) || name.startsWith(bare) -> 2
            // Keep TMDB first within its tier, including when it matches by an alias.
            meta === top || full.contains(q) -> 3
            else -> 4
        }
        meta to rank
    }.sortedBy { it.second }.map { it.first }
}

/**
 * Every addon catalog that searches, asked at once: their results interleaved (one addon's long list
 * doesn't bury the others), titles that have what you typed first, and in your title and poster
 * languages when TMDB can say (never holding the results up for long). Phone and TV search share it.
 */
internal suspend fun searchCatalogs(repository: Repository, q: String): List<Meta> {
    val sources = repository.metaAddons()
    val tmdbKey = repository.tmdbKey.value
    val found = coroutineScope {
        // Harbor PC's Top Match: TMDB's best match for the words goes first, asked beside the addons.
        val tmdbTop = if (tmdbKey != null && repository.settings.value.searchTmdbTopMatch) async {
            kotlinx.coroutines.withTimeoutOrNull(4_000) { runCatching { app.harbor.android.data.Tmdb.topMatch(tmdbKey, q) }.getOrNull() }
        } else null
        sources.flatMap { addon -> addon.manifest.catalogs.filter { it.supportsSearch }.map { addon to it } }
            .map { (addon, catalog) ->
                async {
                    runCatching { AddonClient.catalog(addon, catalog, mapOf("search" to q)) }
                        .onFailure { android.util.Log.w("HarborSearch", "Addon search failed (${it.javaClass.simpleName})") }
                        .getOrDefault(emptyList())
                }
            }.awaitAll()
            .let { lists -> (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } } }
            .distinctBy { it.id }
            .let { app.harbor.android.data.KidsFilter.filterMetas(rankSearchResults(it, q, tmdbTop?.await())) }
    }
    val tmdb = repository.tmdbKey.value
    return if (tmdb != null && app.harbor.android.data.Tmdb.localizes) {
        kotlinx.coroutines.withTimeoutOrNull(2_500) {
            runCatching { app.harbor.android.data.Tmdb.localizeSearch(tmdb, q, found) }.getOrNull()
        } ?: found
    } else found
}
