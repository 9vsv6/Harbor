package app.harbor.android.ui.profile.settings

import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import java.util.Locale

/** PC: profile-settings.tsx ShowcaseCard grid. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileShowcaseGrid(snapshot: JsonObject, minecraftName: String, enabled: Boolean, onPick: (String) -> Unit) {
    val cards = buildList {
        add(Triple("Featured lists", "Show up to 6 of your lists on your profile", listOf("lists" to "Manage")))
        add(Triple("Favourites", "Show your favourite games, books and music on your profile", listOf("game" to "Games", "book" to "Books", "music" to "Music")))
        if (snapshot.record("counts").text("badges").toIntOrNull()?.let { it > 0 } == true || snapshot.flag("verified") || snapshot.flag("hideVerified"))
            add(Triple("Shown badges", "Choose which badges appear by your name, and their order", listOf("badges" to "Choose")))
        add(Triple("Hero stats", "Choose which stats show in the row at the top of your profile", listOf("stats" to "Choose")))
        add(Triple("Profile cards", "Pick which cards show on your profile, and the order they appear in", listOf("cards" to "Choose")))
        add(Triple("Minecraft", if (minecraftName.isBlank()) "Show a Minecraft card with your username" else "Showing $minecraftName", listOf("minecraft" to "Choose")))
    }
    BoxWithConstraints {
        val columns = if (maxWidth >= 560.dp) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            cards.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (title, desc, buttons) ->
                        Column(Modifier.weight(1f)) {
                            SettingsCard(title, desc) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    buttons.forEach { (id, label) -> SettingsButton(label, enabled) { onPick(id) } }
                                }
                            }
                        }
                    }
                    if (row.size < columns) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

private val profileCards = linkedMapOf("about" to "About", "ratings" to "Ratings", "canvas" to "Custom", "showcase" to "Showcase", "lists" to "Lists", "favgames" to "Games", "favbooks" to "Books", "favmusic" to "Music", "badges" to "Badges", "activity" to "Recent activity", "comments" to "Comments")
private val profileStats = linkedMapOf("watchTime" to "Watch Time", "episodes" to "Episodes", "movies" to "Movies", "read" to "Read", "friends" to "Friends", "badges" to "Badges")
private fun badgeKey(name: String) = name.trim().lowercase(Locale.ROOT)
private fun <T> List<T>.moved(index: Int, delta: Int): List<T> = toMutableList().also { list ->
    val next = index + delta
    if (index in list.indices && next in list.indices) { val entry = list[index]; list[index] = list[next]; list[next] = entry }
}

/** PC: favorites-picker.tsx, my-lists-picker.tsx, shown-badges-picker.tsx,
 * hero-stats-picker.tsx and profile-cards-picker.tsx. Never save over an unread snapshot.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileShowcasePicker(kind: String, repository: Repository, actor: ProfileAccount, snapshot: JsonObject,
    onClose: () -> Unit, onApplied: (JsonObject) -> Unit) {
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var options by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var hidden by remember { mutableStateOf<List<String>>(emptyList()) }
    var order by remember { mutableStateOf<List<String>>(emptyList()) }
    var verified by remember { mutableStateOf(false) }
    var hasVerified by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var searchState by remember { mutableStateOf("idle") }
    var searchRetry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val favorite = kind in listOf("game", "book", "music")
    val cap = if (favorite) 12 else 6
    val title = when (kind) { "game" -> "Favourite games"; "book" -> "Favourite books"; "music" -> "Favourite music"; "lists" -> "Featured lists"; "badges" -> "Shown badges"; "cards" -> "Profile cards"; else -> "Hero stats" }
    val shelves by repository.shelves.collectAsState()
    LaunchedEffect(kind, retry) {
        loaded = false; error = null
        profileResult {
            val fresh = actor.read { HarborProfileSettings.read(snapshot.text("handle"), it) }
            when {
                favorite -> selected = fresh.record("favorites").entries(kind).take(12)
                kind == "lists" -> {
                    selected = fresh.entries("featuredLists").take(6)
                    val savedByName = selected.associateBy { it.text("name").trim() }
                    val local = shelves.lists.map { list -> buildJsonObject {
                        put("id", savedByName[list.name.trim()]?.get("id") ?: JsonPrimitive("")); put("name", list.name.replace(Regex("[<>]"), "").replace(Regex("\\s+"), " ").trim().take(40)); put("description", list.description)
                        put("items", JsonArray(list.items.take(24).map { meta -> buildJsonObject {
                            put("id", meta.id); put("name", meta.name); put("poster", meta.poster.orEmpty()); put("type", meta.type)
                        } }))
                    } }
                    val trackers = trackerFeaturedLists(repository)
                    actor.assertCurrent()
                    options = (local + trackers + selected).distinctBy { it.text("name").trim() }
                    selected = selected.map { saved -> options.firstOrNull { it.text("name").trim() == saved.text("name").trim() } ?: saved }
                }
                kind == "badges" -> {
                    val badges = actor.read { HarborProfile.badges(snapshot.text("handle"), it) }
                    hasVerified = badges.any { badgeKey(it.name) == "verified" } || fresh.flag("verified") || fresh.flag("hideVerified")
                    verified = !fresh.flag("hideVerified")
                    options = badges.filter { badgeKey(it.name) != "verified" && Regex("[a-z0-9_-]{1,40}").matches(badgeKey(it.name)) }.distinctBy { badgeKey(it.name) }.map {
                        buildJsonObject { put("id", badgeKey(it.name)); put("name", it.name); put("image", it.iconUrl.orEmpty()) }
                    }
                    selected = fresh.strings("shownBadges").mapNotNull { key -> options.firstOrNull { it.text("id") == badgeKey(key) } }.distinctBy { it.text("id") }.take(6)
                }
                kind == "cards" -> {
                    val layout = fresh.record("cardLayout")
                    order = (layout.strings("order").filter { it in profileCards } + profileCards.keys).distinct()
                    val comments = order.indexOf("comments")
                    val lastFavorite = listOf("favgames", "favbooks", "favmusic").maxOf { order.indexOf(it) }
                    if (comments < lastFavorite) order = order.filter { it != "comments" }.toMutableList().also { it.add(lastFavorite, "comments") }
                    hidden = layout.strings("hidden").filter { it in profileCards }
                }
                else -> {
                    order = profileStats.keys.toList()
                    hidden = if (fresh.record("statLayout")["hidden"] is JsonArray) fresh.record("statLayout").strings("hidden").filter { it in profileStats }.distinct() else listOf("friends", "badges")
                    if (hidden.size >= order.size) hidden = hidden - "watchTime"
                }
            }
            loaded = true
        }.onFailure { error = it.message ?: "We couldn't load your saved selections. Saving now could overwrite them." }
    }
    LaunchedEffect(query, kind, searchRetry) {
        if (!favorite) return@LaunchedEffect
        results = emptyList()
        if (query.trim().length < 2) { searchState = "idle"; return@LaunchedEffect }
        searchState = "searching"; delay(app.harbor.android.ui.TYPING_PAUSE)
        profileResult { HarborProfileFavorites.search(kind, query) }
            .onSuccess { results = it; searchState = if (it.isEmpty()) "empty" else "ok" }
            .onFailure { searchState = "failed" }
    }
    fun toggle(entry: JsonObject) {
        val key = if (kind == "lists") "name" else "id"
        val found = selected.any { it.text(key) == entry.text(key) }
        selected = if (found) selected.filter { it.text(key) != entry.text(key) } else if (selected.size < cap) selected + entry else selected
    }
    fun save() {
        if (!loaded || busy) return
        busy = true; error = null
        scope.launch {
            profileResult {
                val fresh = actor.read { HarborProfileSettings.read(snapshot.text("handle"), it) }
                check(fresh.flag("isOwner")) { "The active profile changed." }
                val body = buildJsonObject {
                    when {
                        favorite -> {
                            val favorites = fresh.record("favorites").changed(kind, JsonArray(selected))
                            put("favorites", favorites)
                            if (listOf("game", "book", "music").sumOf { favorites.entries(it).size } == 0) put("clearFavorites", true)
                        }
                        kind == "lists" -> {
                            val served = fresh.entries("featuredLists").associateBy { it.text("name").trim() }
                            put("featuredLists", JsonArray(selected.map { entry ->
                                val previous = served[entry.text("name").trim()]
                                JsonObject(previous.orEmpty() + entry).changed("id", previous?.text("id").orEmpty())
                            })); put("clearFeaturedLists", true)
                        }
                        kind == "badges" -> { put("shownBadges", stringArray(selected.map { it.text("id") })); if (hasVerified) put("hideVerified", !verified) }
                        kind == "cards" -> put("cardLayout", buildJsonObject { put("order", stringArray(order)); put("hidden", stringArray(hidden)) })
                        else -> put("statLayout", buildJsonObject { put("hidden", stringArray(hidden)) })
                    }
                }
                val next = actor.write { if (kind == "badges") HarborProfileSettings.customize(body, it) else HarborProfileSettings.patch(body, it) }
                if (favorite) check(next.record("favorites").entries(kind).map { it.text("id") } == selected.map { it.text("id") }) {
                    "The server did not save the requested profile items."
                }
                onApplied(next)
            }.onFailure { error = it.message ?: "Could not save. Try again." }
            busy = false
        }
    }
    SettingsModal(title, busy, error, onClose, if (loaded) ({ save() }) else null, maxWidth = if (favorite) 672.dp else 512.dp,
        footer = if (kind == "cards" || kind == "stats") "${order.size - hidden.size} of ${order.size} showing" else "${selected.size}/$cap selected") {
        if (!loaded) {
            if (error == null) CircularProgressIndicator(Modifier.size(24.dp), color = HarborColors.Accent)
            else SettingsButton("Retry") { retry++ }
        } else if (kind == "cards" || kind == "stats") {
            Text(if (kind == "cards") "These cards run down your public profile. Set the order they appear in, and hide any you would rather keep to yourself." else "Pick the stats that show in the row at the top of your public profile. At least one has to stay visible.", color = HarborColors.InkMuted, fontSize = 13.sp)
            if (kind == "stats") {
                order.chunked(3).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { key ->
                        val visible = key !in hidden
                        Column(Modifier.weight(1f).border(1.dp, if (visible) HarborColors.InkSubtle else HarborColors.EdgeSoft, RoundedCornerShape(8.dp))
                            .background(if (visible) HarborColors.Elevated else HarborColors.Surface, RoundedCornerShape(8.dp))
                            .clickable(enabled = !busy && (!visible || order.size - hidden.size > 1)) { hidden = if (visible) hidden + key else hidden - key }
                            .padding(horizontal = 8.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(profileStatValue(snapshot.record("counts"), key), color = HarborColors.Ink.copy(alpha = if (visible) 1f else .45f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text(profileStats[key].orEmpty().uppercase(Locale.ROOT), color = HarborColors.InkSubtle, fontSize = 11.sp)
                            if (visible) SettingsIcon("Check", size = 12.dp, tint = HarborColors.Accent)
                        }
                    }
                } }
            } else order.forEachIndexed { index, key ->
                Row(Modifier.fillMaxWidth().border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}  ${if (kind == "cards") profileCards[key] else profileStats[key]}", Modifier.weight(1f), color = if (key in hidden) HarborColors.InkSubtle else HarborColors.Ink, fontSize = 14.sp)
                    if (kind == "cards") MoveButtons(index, order.size, !busy) { delta -> order = order.moved(index, delta) }
                    Checkbox(key !in hidden, enabled = !busy && (kind == "cards" || key in hidden || order.size - hidden.size > 1), onCheckedChange = { visible -> hidden = if (visible) hidden - key else hidden + key })
                }
            }
        } else {
            Text(when { favorite -> "Pick up to 12 ${when (kind) { "game" -> "games"; "book" -> "books"; else -> "artists" }} to show on your profile."; kind == "lists" -> "Pick up to 6 lists to show on your public profile."; else -> "Pick up to 6 badges to show by your name. Tap in the order you want them to appear." }, color = HarborColors.InkMuted, fontSize = 13.sp)
            if (kind == "badges" && hasVerified) SettingsToggle("Verified", "Show your verified badge by your name", verified, !busy) { verified = it }
            if (selected.isNotEmpty()) Text(if (kind == "lists") "Featured order" else "Shown order", color = HarborColors.InkSubtle, fontSize = 11.sp)
            if (kind != "badges") selected.forEachIndexed { index, entry ->
                Row(Modifier.fillMaxWidth().background(HarborColors.Elevated, RoundedCornerShape(6.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MoveButtons(index, selected.size, !busy) { delta -> selected = selected.moved(index, delta) }
                    Text("${index + 1}", color = HarborColors.InkSubtle, fontSize = 13.sp)
                    if (favorite) FavoriteCover(entry, kind, Modifier.size(if (kind == "music") 40.dp else 36.dp, if (kind == "music") 40.dp else 54.dp))
                    else if (entry.text("image").isNotBlank()) AsyncImage(HarborProfile.image(entry.text("image")), null, Modifier.size(36.dp, 48.dp), contentScale = ContentScale.Fit)
                    Column(Modifier.weight(1f)) {
                        Text(entry.text("name"), color = HarborColors.Ink, fontSize = 14.sp)
                        if (entry.text("sub").isNotBlank()) Text(entry.text("sub"), color = HarborColors.InkSubtle, fontSize = 12.sp)
                    }
                    IconButton(enabled = !busy, onClick = { toggle(entry) }) { Icon(Icons.Rounded.Close, "Remove", tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp)) }
                }
            }
            if (favorite) {
                SettingsField("Search", query, 200, placeholder = when (kind) { "game" -> "Search games"; "book" -> "Search books"; else -> "Search artists" }, enabled = !busy) { query = it }
                when (searchState) {
                    "idle" -> PickerMessage(when (kind) { "game" -> "Search for a game"; "book" -> "Search for a book"; else -> "Search for an artist" }, if (kind == "music") "Type a name to find their photo." else "Type a title to find its cover art.")
                    "searching" -> CircularProgressIndicator(Modifier.size(20.dp), color = HarborColors.Accent)
                    "empty" -> PickerMessage("No ${when (kind) { "game" -> "games"; "book" -> "books"; else -> "artists" }} match that search", "Check the spelling or try a shorter search.")
                    "failed" -> { PickerMessage("Could not reach the ${when (kind) { "game" -> "game"; "book" -> "book"; else -> "music" }} database", "Something went wrong on the way there."); SettingsButton("Retry") { searchRetry++ } }
                }
                if (selected.size == cap) Text("That's 12 ${when (kind) { "game" -> "games"; "book" -> "books"; else -> "artists" }}. Remove one to add another.", color = HarborColors.InkSubtle, fontSize = 12.sp)
            }
            val choices = if (favorite) results else options
            if (!favorite && choices.isEmpty()) Text(if (kind == "lists") "You have no lists yet. Create lists in your library to feature them here" else "No badges to show yet. Earn badges and they will appear here to feature", color = HarborColors.InkSubtle, fontSize = 13.sp)
            BoxWithConstraints {
            val columns = if (favorite || kind == "badges") { if (maxWidth >= 560.dp) 4 else 3 } else 2
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            choices.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { entry ->
                        val key = if (kind == "lists") "name" else "id"
                        val position = selected.indexOfFirst { it.text(key) == entry.text(key) }
                        Column(Modifier.weight(1f).border(1.dp, if (position >= 0) HarborColors.Ink else HarborColors.EdgeSoft, RoundedCornerShape(8.dp))
                            .clickable(enabled = !busy && (position >= 0 || selected.size < cap)) { toggle(entry) }.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (favorite) FavoriteCover(entry, kind, if (kind == "music") Modifier.align(Alignment.CenterHorizontally).size(88.dp) else Modifier.fillMaxWidth().aspectRatio(.67f))
                            else if (entry.text("image").isNotBlank()) AsyncImage(HarborProfile.image(entry.text("image")), null, Modifier.fillMaxWidth().height(56.dp), contentScale = ContentScale.Fit)
                            Text((if (position >= 0) "${position + 1}. " else "") + entry.text("name"), color = HarborColors.Ink, fontSize = 12.5.sp)
                            if (kind == "lists") Text("${entry.entries("items").size} titles", color = HarborColors.InkSubtle, fontSize = 12.sp)
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            }
            }
        }
    }
}

/** PC: my-lists-picker.tsx anilistPickable / malPickable; private AniList items never leave the device. */
private suspend fun trackerFeaturedLists(repository: Repository): List<JsonObject> {
    fun list(name: String, entries: List<ListEntry>) = buildJsonObject {
        put("name", name.replace(Regex("[<>]"), "").replace(Regex("\\s+"), " ").trim().take(40))
        put("items", JsonArray(entries.take(24).map { entry -> buildJsonObject {
            put("id", entry.meta.id); put("name", entry.meta.name); put("poster", entry.meta.poster.orEmpty()); put("type", entry.meta.type)
        } }))
    }
    val out = mutableListOf<JsonObject>()
    repository.trackers.value.anilist?.takeIf { it.accessToken != null }?.let { auth ->
        profileResult { AniListLibrary.entries(auth) }.onSuccess { all ->
            val visibleEntries = all.filterNot { it.isPrivate }
            listOf("Watching" to listOf("CURRENT", "REPEATING"), "Plan to Watch" to listOf("PLANNING"), "Completed" to listOf("COMPLETED"), "On Hold" to listOf("PAUSED"), "Dropped" to listOf("DROPPED"), "Rewatching" to listOf("REPEATING")).forEach { (title, statuses) ->
                visibleEntries.filter { it.status in statuses }.takeIf { it.isNotEmpty() }?.let { out += list("AniList · $title", it) }
            }
            visibleEntries.flatMap { it.customLists }.distinct().forEach { name -> out += list("AniList · $name", visibleEntries.filter { name in it.customLists }) }
        }
    }
    if (repository.trackers.value.mal?.accessToken != null) profileResult { repository.withMal { MalLibrary.entries(it) } }.onSuccess { entries ->
        MalLibrary.statuses.forEach { (status, title) -> entries.filter { it.status == status }.takeIf { it.isNotEmpty() }?.let { out += list("MyAnimeList · $title", it) } }
    }
    return out
}

@Composable
private fun MoveButtons(index: Int, total: Int, enabled: Boolean, onMove: (Int) -> Unit) {
    Column {
        IconButton(enabled = enabled && index > 0, onClick = { onMove(-1) }, modifier = Modifier.size(28.dp, 24.dp)) { SettingsIcon("Up", "Move up", tint = HarborColors.InkMuted) }
        IconButton(enabled = enabled && index < total - 1, onClick = { onMove(1) }, modifier = Modifier.size(28.dp, 24.dp)) { SettingsIcon("Down", "Move down", tint = HarborColors.InkMuted) }
    }
}

@Composable
private fun FavoriteCover(entry: JsonObject, kind: String, modifier: Modifier) {
    var fallback by remember(entry) { mutableStateOf(false) }
    Box(modifier.glass(if (kind == "music") CircleShape else RoundedCornerShape(6.dp), HarborColors.Elevated), contentAlignment = Alignment.Center) {
        Text(entry.text("name").take(1), color = HarborColors.InkSubtle, fontSize = 20.sp)
        AsyncImage(HarborProfile.image(entry.text(if (fallback) "imageFallback" else "image")), null, Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop, onError = { if (!fallback) fallback = true })
    }
}

@Composable
private fun PickerMessage(title: String, body: String) {
    Column(Modifier.fillMaxWidth().border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(6.dp)).padding(horizontal = 24.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = HarborColors.InkMuted, fontSize = 14.sp)
        Text(body, color = HarborColors.InkSubtle, fontSize = 12.sp)
    }
}

internal fun profileStatValue(counts: JsonObject, key: String): String {
    fun number(field: String) = counts.text(field).toLongOrNull()?.coerceAtLeast(0) ?: 0L
    if (key == "watchTime") {
        val tracked = maxOf(number("minutesWatched"), number("hoursWatched") * 60)
        val minutes = tracked.takeIf { it > 0 } ?: (number("moviesWatched") * 120 + number("episodesWatched") * 45)
        return listOf(minutes / 1440 to "d", minutes / 60 % 24 to "h", minutes % 60 to "m").filter { it.first > 0 }.take(2).joinToString(" ") { "${it.first}${it.second}" }.ifEmpty { "0m" }
    }
    val value = number(when (key) { "episodes" -> "episodesWatched"; "movies" -> "moviesWatched"; "read" -> "mangaRead"; else -> key })
    return if (value >= 1000) String.format(Locale.ROOT, "%.1fk", value / 1000.0).replace(".0k", "k") else value.toString()
}
