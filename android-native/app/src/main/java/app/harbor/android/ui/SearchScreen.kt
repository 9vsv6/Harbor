package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AddonClient
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import androidx.compose.ui.focus.focusProperties
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

@Composable
fun SearchScreen(repository: Repository, onOpen: (Meta) -> Unit, onGenre: (type: String, genre: String) -> Unit) {
    val addons by repository.addons.collectAsState()
    val builtins by repository.builtins.collectAsState()
    // A search started from Home's bar lands here: taken before the first frame, so the page opens
    // already searching for it instead of empty.
    var handedOver by remember { mutableStateOf(if (SearchBridge.pending.value != null) 1 else 0) }
    var query by rememberSaveable { mutableStateOf(SearchBridge.pending.value?.also { SearchBridge.pending.value = null } ?: "") }
    val pending by SearchBridge.pending.collectAsState()
    LaunchedEffect(pending) { pending?.let { query = it; SearchBridge.pending.value = null; handedOver++ } }
    val searchContext = androidx.compose.ui.platform.LocalContext.current
    // Back from a title: the last results show at once, without searching again.
    var results by remember { mutableStateOf(SearchMemory.results(query)) }
    var loading by remember { mutableStateOf(query.trim().length >= 2 && results == null) }
    val keyboard = LocalSoftwareKeyboardController.current
    // Search drops the field's focus too, so turning the phone doesn't bring the keyboard back over the results.
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // A search handed over from Home's panel: when that panel closes, Compose hands focus back to this
    // field and the keyboard pops up over the results (and again each time the phone turns). Clearing
    // it doesn't stick, so the field takes no focus after a handover until you touch it.
    var mayFocus by remember { mutableStateOf(handedOver == 0) }
    val fieldTouch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    LaunchedEffect(fieldTouch) {
        fieldTouch.interactions.collect { if (it is androidx.compose.foundation.interaction.PressInteraction.Press) mayFocus = true }
    }
    LaunchedEffect(handedOver) {
        if (handedOver == 0) return@LaunchedEffect
        mayFocus = false
        focusManager.clearFocus()
        keyboard?.hide()
    }

    // Harbor's AI search: on, a question goes to your model on Search (not on every keystroke).
    val settings by repository.settings.collectAsState()
    val keys by repository.providerKeys.collectAsState()
    var aiMode by rememberSaveable { mutableStateOf(false) }
    var aiAsk by remember { mutableStateOf(0) }
    var aiResults by remember { mutableStateOf<List<app.harbor.android.data.AiSearch.Result>?>(null) }
    var aiError by remember { mutableStateOf<String?>(null) }
    val groq = settings.aiProvider == "groq"
    val aiKey = keys[if (groq) app.harbor.android.data.ProviderKey.GROQ else app.harbor.android.data.ProviderKey.OPENROUTER]
    LaunchedEffect(aiAsk) {
        if (aiAsk == 0) return@LaunchedEffect
        val q = query.trim()
        val key = aiKey ?: run { aiError = "Add an OpenRouter or Groq key in Settings › Sources & library › Search."; return@LaunchedEffect }
        loading = true
        aiError = null
        aiResults = null
        val outcome = runCatching {
            val context = if (settings.aiWebContext) app.harbor.android.data.AiSearch.webContext(q, keys[app.harbor.android.data.ProviderKey.JINA]) else null
            val suggestions = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                app.harbor.android.data.AiSearch.suggest(key, settings.aiModel, groq, q, context)
            }
            app.harbor.android.data.AiSearch.resolve(suggestions, repository.metaAddons())
        }
        aiResults = outcome.getOrNull()
        aiError = outcome.exceptionOrNull()?.message
        loading = false
    }

    LaunchedEffect(query, addons, builtins, aiMode) {
        val q = query.trim()
        if (q.length < 2 || aiMode) {
            results = null
            loading = false
            if (q.length < 2) aiResults = null
            return@LaunchedEffect
        }
        SearchMemory.results(q)?.let { results = it; loading = false; return@LaunchedEffect }
        // Wait for typing to pause; a search handed over from Home starts at once.
        if (results != null || !loading) delay(350)
        loading = true
        try { results = searchCatalogs(repository, q).also { SearchMemory.put(q, it) } } finally { loading = false }
    }

    Column(Modifier.fillMaxSize().background(HarborColors.Canvas).statusBarsPadding()) {
        OutlinedTextField(
            value = query,
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = app.harbor.android.i18n.appFont(), textAlign = androidx.compose.ui.text.style.TextAlign.Start, textDirection = androidx.compose.ui.text.style.TextDirection.Content),
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(16.dp).focusProperties { canFocus = mayFocus },
            interactionSource = fieldTouch,
            placeholder = { Text(if (aiMode) "Describe what you want to watch" else "Movies, shows, anime") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            // Harbor's AI button: a sparkle pill that switches the field to AI search.
            trailingIcon = {
                Text(
                    "✦ AI",
                    color = if (aiMode) HarborColors.Canvas else HarborColors.InkMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(end = 8.dp).clip(RoundedCornerShape(50))
                        .background(if (aiMode) HarborColors.Accent else HarborColors.Elevated)
                        .clickable { aiMode = !aiMode; aiResults = null; aiError = null }.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); focusManager.clearFocus(); SearchBridge.remember(searchContext, query); if (aiMode && query.trim().length >= 3) aiAsk++ }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = HarborColors.Accent,
                unfocusedBorderColor = HarborColors.Elevated,
                focusedContainerColor = HarborColors.Surface,
                unfocusedContainerColor = HarborColors.Surface,
            ),
        )
        val current = results
        val ai = aiResults
        when {
            aiMode && loading -> Loading()
            aiMode && aiError != null -> EmptyState("AI search didn't work", aiError.orEmpty())
            aiMode && ai != null && ai.isEmpty() -> EmptyState("Nothing matched", "Try describing it another way, or pick another model in Settings.")
            aiMode && ai != null -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 112.dp * HarborDisplay.settings.posterScale),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp + LocalBarInset.current),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(ai, key = { it.meta.type + it.meta.id }) { r ->
                    Column {
                        PosterTile(r.meta) { onOpen(r.meta) }
                        // The episode it pointed at, as Harbor's AI results.
                        if (r.season != null && r.episode != null) {
                            Text(
                                "S${r.season} · E${r.episode}" + (r.episodeTitle?.let { " · $it" } ?: ""),
                                color = HarborColors.Accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
            aiMode -> EmptyState(
                "Ask for anything",
                "\"A cozy mystery set in Japan\", \"the Seinfeld one about the puffy shirt\", \"films like Arrival\". Press search to ask " +
                    (if (groq) "Groq" else "OpenRouter") + ".",
            )
            loading && current == null -> Loading()
            current == null -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp + LocalBarInset.current),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("Browse by Genre", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }
                items(GENRE_TILES, key = { it }) { genre -> GenreTile(genre, Modifier.fillMaxWidth()) { onGenre("movie", genre) } }
            }
            current.isEmpty() -> if (rememberOffline()) EmptyState(OFFLINE_TITLE, OFFLINE_TEXT) else EmptyState("No results", "None of your addons found \"${query.trim()}\".")
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 112.dp * HarborDisplay.settings.posterScale),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp + LocalBarInset.current),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(current, key = { it.type + it.id }) { meta -> PosterTile(meta) { SearchBridge.remember(searchContext, query); onOpen(meta) } }
            }
        }
    }
}

/** The last search's results, kept while the app runs, so coming back from a title shows them again. */
internal object SearchMemory {
    private var last: Pair<String, List<Meta>>? = null
    fun results(query: String): List<Meta>? = last?.takeIf { it.first == query.trim() && query.trim().length >= 2 }?.second
    fun put(query: String, metas: List<Meta>) { last = query.trim() to metas }
}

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
    return candidates.map { meta ->
        val full = normalizeSearchTitle(meta.name)
        val name = full.replace(leadingArticle, "")
        val rank = when {
            full == q || name == bare -> 0
            full.startsWith(q) || name.startsWith(bare) -> 1
            // Keep TMDB first within its tier, including when it matches by an alias.
            meta === top || full.contains(q) -> 2
            else -> 3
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
