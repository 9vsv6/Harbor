package app.harbor.android.ui.tv

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.outlined.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.harbor.android.R
import app.harbor.android.data.AnimeDetect
import app.harbor.android.data.AwardEntry
import app.harbor.android.data.AwardHistory
import app.harbor.android.data.AwardType
import app.harbor.android.data.HeroTrackerActions
import app.harbor.android.data.Mal
import app.harbor.android.data.MalLibrary
import app.harbor.android.data.Meta
import app.harbor.android.data.PlayQueue
import app.harbor.android.data.Repository
import app.harbor.android.data.TmdbDetails
import app.harbor.android.data.Trakt
import app.harbor.android.data.markWatched
import app.harbor.android.data.notifications.Reminder
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.AddToListDialog
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.LocalOpenPage
import app.harbor.android.ui.PeopleRoutes
import app.harbor.android.ui.RatingDialog
import app.harbor.android.ui.heroSummary
import app.harbor.android.ui.rememberSaved
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Big Picture's title page: its action row (bp-detail-actions.tsx, use-bp-detail-actions.ts), the awards in the
// hero's corner (meta-awards-corner.tsx) and their row (detail/bp-awards-row.tsx).

/** The control that opens the whole story, once it is longer than the hero shows. */
class TvReadMore(val open: Boolean, val toggle: () -> Unit)

private class TitleAction(
    val label: String, val icon: Int = 0, val active: Boolean = false, val badge: String? = null, val logo: Int? = null,
    val painter: Painter? = null, val requester: FocusRequester? = null, val onFocus: ((Boolean) -> Unit)? = null, val onPress: () -> Unit,
)

/**
 * A solid Play and, beside it, an icon for everything else: the line underneath names the one under the ring.
 * What only this app has (change poster, play queue) sits behind the last, More.
 */
@Composable
internal fun TvHeroActions(
    repository: Repository,
    meta: Meta,
    details: TmdbDetails?,
    isSeries: Boolean,
    playLabel: String,
    progress: Float,
    play: () -> Unit,
    /** The list of sources, without starting the best one. */
    sources: () -> Unit,
    trailer: (() -> Unit)?,
    playFocus: FocusRequester? = null,
    trailerOpen: Boolean = false,
    /** Looks the trailer up while its button has the ring. */
    prepareTrailer: suspend () -> Unit = {},
    readMore: TvReadMore? = null,
) {
    val shelves by repository.shelves.collectAsState()
    val queue by PlayQueue.items.collectAsState()
    val reminders by repository.reminders.collectAsState()
    val settings by repository.settings.collectAsState()
    val autoPlay by repository.autoPlay.collectAsState()
    val trackers by repository.trackers.collectAsState()
    val listed = rememberSaved(repository, meta)
    val favourite = shelves.favorites.any { it.id == meta.id }
    val watched = meta.id in shelves.watched
    val rating = shelves.ratings[meta.id]
    val reminded = reminders.any { it.id == meta.id }
    val kids = repository.activeKidConfig() != null
    var window by remember(meta.id) { mutableStateOf<String?>(null) }
    var trackerVersion by remember { mutableIntStateOf(0) }
    val marks = rememberTrackerMarks(repository, meta, trackerVersion)
    val opened = remember { mutableStateOf<FocusRequester?>(null) }
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requester(key: String) = requesters.getOrPut(key) { FocusRequester() }
    fun open(name: String, from: String) { opened.value = requester(from); window = name }
    val context = LocalContext.current
    val coroutine = rememberCoroutineScope()
    var saving by remember(meta.id) { mutableStateOf(false) }
    val poster = HarborDisplay.posterFor(meta) ?: details?.posters?.firstOrNull()
    fun attempt(action: suspend () -> String?) {
        if (saving) return
        saving = true
        coroutine.launch {
            try { action()?.let { I18n.toast(context, it, Toast.LENGTH_LONG).show() } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { I18n.toast(context, I18n.tr("The action could not be completed."), Toast.LENGTH_LONG).show() }
            finally { saving = false }
        }
    }
    var onTrailer by remember(meta.id) { mutableStateOf(false) }
    LaunchedEffect(onTrailer) { if (onTrailer) { delay(350); prepareTrailer() } }

    val actions = buildList {
        if (!isSeries && autoPlay) add(TitleAction("Sources", R.drawable.tv_sources, onPress = sources))
        // Saving goes through the library action (and your trackers, as chosen); once saved, OK opens the library
        // menu, with the removals.
        add(TitleAction(if (listed) "In library" else "Save to library", if (listed) R.drawable.tv_check else R.drawable.tv_plus, active = listed, requester = requester("library")) {
            if (listed) open("library", "library")
            else attempt { heroSummary(HeroTrackerActions.membership(repository, meta, true, app.harbor.android.data.libraryScope(settings.libraryAddScope))) }
        })
        marks.forEach { mark ->
            add(TitleAction(
                if (mark.status != null) "${mark.name} · ${I18n.tr(mark.status)}" else I18n.with("Add to {name}", mark.name),
                logo = mark.logo, active = mark.status != null, requester = requester(mark.name),
            ) { open("library", mark.name) })
        }
        if (!isSeries && trackers.trakt?.accessToken != null && HeroTrackerActions.ids(meta.id)?.containsKey("imdb") == true)
            add(TitleAction("Mark watched on Trakt", logo = R.drawable.logo_trakt) {
                attempt { repository.withTrakt { Trakt.markWatched(it, meta.id, meta.type) }; I18n.tr("Marked watched") }
            })
        add(TitleAction(if (favourite) "Favorited" else "Add to favorites", if (favourite) R.drawable.tv_heart_fill else R.drawable.tv_heart, active = favourite) { repository.toggleFavorite(meta) })
        if (isSeries && !kids) add(TitleAction(if (reminded) "Reminder on" else "Remind me", if (reminded) R.drawable.tv_bell_fill else R.drawable.tv_bell, active = reminded) {
            if (reminded) repository.removeReminder(meta.id)
            else repository.setReminder(Reminder(meta.id, meta.name, poster, createdAt = System.currentTimeMillis()))
        })
        add(TitleAction(if (rating != null) I18n.tr("Your rating {n}/10").replace("{n}", "$rating") else "Rate this", R.drawable.tv_star, active = rating != null, badge = rating?.toString(), requester = requester("rate")) { open("rate", "rate") })
        add(TitleAction("Add to list", R.drawable.tv_layers, requester = requester("lists")) { open("lists", "lists") })
        if (!isSeries) add(TitleAction(if (watched) "Marked watched" else "Mark watched", R.drawable.tv_check, active = watched) { repository.toggleWatched(meta) })
        trailer?.let { watch -> add(TitleAction("Watch trailer", R.drawable.tv_film, requester = requester("trailer"), onFocus = { onTrailer = it }) { opened.value = requester("trailer"); watch() }) }
        if (!isSeries) add(TitleAction("Download for offline", R.drawable.tv_download, onPress = sources))
        readMore?.let { add(TitleAction(if (it.open) "Show less" else "Read more", R.drawable.tv_text, active = it.open, onPress = it.toggle)) }
        add(TitleAction("More", painter = rememberVectorPainter(Icons.Rounded.MoreHoriz), requester = requester("more")) { open("more", "more") })
    }
    // The line names the icon under the ring, and goes out with it.
    var hinted by remember(meta.id) { mutableStateOf<Int?>(null) }
    Column {
        // Room around the row for the ring and the lift.
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(vertical = u(3f)),
            horizontalArrangement = Arrangement.spacedBy(u(6f)), verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayAction(playLabel, progress, playFocus, play)
            actions.forEachIndexed { i, action -> IconAction(action) { on -> if (on) hinted = i else if (hinted == i) hinted = null } }
        }
        Text(hinted?.let { actions.getOrNull(it)?.label } ?: " ", color = HarborColors.InkSubtle, fontSize = s(9.4f), lineHeight = s(13f), fontWeight = FontWeight.SemiBold, letterSpacing = s(0.35f), maxLines = 1, modifier = Modifier.padding(top = u(4.5f)))
    }
    // A window that closes leaves the ring nowhere on some TVs: it goes back to the button that opened it.
    val anyOpen = trailerOpen || window != null
    var had by remember(meta.id) { mutableStateOf(false) }
    LaunchedEffect(anyOpen) {
        if (anyOpen) had = true
        else if (had) { had = false; withFrameNanos { }; runCatching { opened.value?.requestFocus() } }
    }
    fun close() { window = null }
    when (window) {
        "rate" -> RatingDialog(meta.name, poster, rating, onClose = ::close) { value -> repository.rate(meta, value); close() }
        "lists" -> AddToListDialog(repository, meta, ::close)
        "library" -> TvMoreActionsDialog(repository, meta) { trackerVersion++; close() }
        "poster" -> if (!kids) TvPosterPickerDialog(repository, meta, ::close)
        "more" -> TvTitleMenu(
            meta.name,
            buildList {
                if (!kids) add(TvMenuItem("Change poster", icon = Icons.Outlined.Image) { window = "poster" })
                add(TvMenuItem("Play queue", R.drawable.set_list_video, picked = queue.any { it.meta.id == meta.id && it.season == null }) { PlayQueue.toggle(meta) })
                add(TvMenuItem("Library and trackers", R.drawable.set_library) { window = "library" })
            },
            ::close,
        )
    }
}

@Composable
private fun PlayAction(label: String, progress: Float, requester: FocusRequester?, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ink = if (focused) HarborColors.Canvas else HarborColors.Ink
    Box(
        Modifier.height(u(35f)).lift(focused).then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .clip(ActionShape()).background(if (focused) HarborColors.Ink else SetupOn).clickable(source, null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.padding(horizontal = u(12.8f)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(5.3f))) {
            Icon(painterResource(R.drawable.ui_play_filled), null, tint = ink, modifier = Modifier.size(u(10.5f)))
            Text(label, color = ink, fontSize = s(10f), fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        if (progress > 0.01f && progress < 0.97f) Box(
            Modifier.align(Alignment.BottomStart).matchParentSize().padding(start = u(12.8f), end = u(12.8f), bottom = u(5f)), contentAlignment = Alignment.BottomStart,
        ) {
            Box(Modifier.fillMaxWidth().height(u(2.2f)).clip(RoundedCornerShape(50)).background(Void.copy(alpha = 0.45f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(HarborColors.Accent))
            }
        }
    }
}

@Composable
private fun ActionShape() = RoundedCornerShape(u(6f))

private fun Modifier.lift(focused: Boolean) = graphicsLayer { if (focused) { scaleX = 1.03f; scaleY = 1.03f } }

@Composable
private fun IconAction(action: TitleAction, onHint: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    LaunchedEffect(focused) { onHint(focused); action.onFocus?.invoke(focused) }
    val ink = if (focused) HarborColors.Canvas else HarborColors.Ink
    val shape = ActionShape()
    Box(
        Modifier.size(u(33f)).lift(focused).then(if (action.requester != null) Modifier.focusRequester(action.requester) else Modifier)
            .clip(shape).background(if (focused) HarborColors.Ink else if (action.active) SetupOn else Color.Transparent)
            .border(1.dp, if (focused || action.active) Color.Transparent else Edge2, shape)
            .semantics { contentDescription = I18n.tr(action.label) }.clickable(source, null, onClick = action.onPress),
        contentAlignment = Alignment.Center,
    ) {
        when {
            action.badge != null -> NameText(action.badge, color = ink, fontSize = s(10f), fontWeight = FontWeight.Bold)
            action.logo != null -> Icon(painterResource(action.logo), null, tint = Color.Unspecified, modifier = Modifier.size(u(15f)).clip(RoundedCornerShape(u(3f))))
            else -> Icon(action.painter ?: painterResource(action.icon), null, tint = ink, modifier = Modifier.size(u(15f)))
        }
    }
}

private class TrackerMark(val name: String, val logo: Int, val status: String?)

/** Simkl, and for anime AniList and MyAnimeList: each once it has said where this title stands (use-bp-trackers.ts). */
@Composable
private fun rememberTrackerMarks(repository: Repository, meta: Meta, version: Int): List<TrackerMark> {
    val trackers by repository.trackers.collectAsState()
    val changes by repository.trackerStatusVersion.collectAsState()
    val marks = remember(meta.id, trackers) { mutableStateListOf<TrackerMark>() }
    LaunchedEffect(meta.id, trackers, version, changes) {
        val anime = meta.type == "anime" || AnimeDetect.isAnime(meta)
        suspend fun ask(name: String, logo: Int, labels: List<Pair<String, String>>, state: suspend () -> String?) {
            val status = try { state() } catch (e: CancellationException) { throw e } catch (_: Exception) { return }
            val mark = TrackerMark(name, logo, status?.let { s -> labels.firstOrNull { it.first == s }?.second ?: s })
            val at = marks.indexOfFirst { it.name == name }
            if (at >= 0) marks[at] = mark else marks.add(mark)
        }
        trackers.simkl?.takeIf { it.accessToken != null }?.let {
            ask("Simkl", R.drawable.logo_simkl, HeroTrackerActions.simklStatuses) { repository.withSimkl { auth -> HeroTrackerActions.simklState(auth, meta).status } }
        }
        if (anime) {
            trackers.anilist?.takeIf { it.accessToken != null }?.let { auth ->
                ask("AniList", R.drawable.logo_anilist, HeroTrackerActions.anilistStatuses) { HeroTrackerActions.anilistState(auth, HeroTrackerActions.anilistId(meta.id) ?: error("No AniList id")).status }
            }
            trackers.mal?.takeIf { it.accessToken != null }?.let {
                ask("MyAnimeList", R.drawable.logo_mal, MalLibrary.statuses) { val id = Mal.malId(meta.id) ?: error("No MAL id"); repository.withMal { auth -> HeroTrackerActions.malState(auth, id).status } }
            }
        }
    }
    return marks
}

// ---- Awards ----

internal val TITLE_AWARDS = listOf(
    AwardType.Oscar, AwardType.Emmy, AwardType.GoldenGlobe, AwardType.Bafta, AwardType.BaftaTv, AwardType.Cannes,
    AwardType.Venice, AwardType.Berlin, AwardType.Sag, AwardType.CriticsChoice, AwardType.Spirit, AwardType.Annie,
    AwardType.Cesar, AwardType.Goya, AwardType.BlueDragon, AwardType.Baeksang, AwardType.Bifa, AwardType.Saturn,
)

/** An award's own mark in its laurel. */
@Composable
internal fun TvAwardMark(key: String, modifier: Modifier) = Box(modifier, contentAlignment = Alignment.TopCenter) {
    AsyncImage("file:///android_asset/awards/laurel.svg", null, contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(Color(AwardHistory.tint(key))), modifier = Modifier.fillMaxSize())
    AsyncImage(
        "file:///android_asset/awards/${if (key in AWARD_MARKS) key else "trophy"}.webp", null, contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize().padding(horizontal = u(12f)).padding(top = u(5f), bottom = u(12f)),
    )
}

/** The biggest award in the hero's corner, with the count of the first two (hero-awards.tsx). */
@Composable
internal fun TvAwardsCorner(awards: List<AwardEntry>, modifier: Modifier) {
    val byType = remember(awards) { awards.groupBy { it.type } }
    val ranked = TITLE_AWARDS.filter { byType.containsKey(it) }
    val top = ranked.firstOrNull { type -> byType[type].orEmpty().any { it.won } } ?: ranked.firstOrNull() ?: return
    val won = byType[top].orEmpty().any { it.won }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(9f), Alignment.End)) {
        Column(Modifier.weight(1f, fill = false), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(u(1.5f))) {
            Text(
                I18n.with(if (won) "{name} winner" else "{name} nominee", I18n.tr(top.title)).uppercase(I18n.locale), color = HarborColors.Ink.copy(alpha = 0.9f),
                fontSize = s(7.9f), fontWeight = FontWeight.Bold, letterSpacing = s(1.4f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            (listOf(top) + ranked.filter { it != top }).take(2).forEach { type ->
                val list = byType[type].orEmpty()
                val wins = list.count { it.won }
                Text(
                    if (wins > 0) "$wins ${I18n.tr(if (wins == 1) type.single else type.plural)}" else "${list.size} ${type.single} ${if (list.size == 1) "nomination" else "nominations"}",
                    color = HarborColors.Ink.copy(alpha = 0.9f), fontSize = s(9.8f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (won) TvAwardMark(AwardHistory.keyOf(top) ?: "trophy", Modifier.size(u(51f)))
        else AsyncImage("file:///android_asset/awards/trophy.webp", null, contentScale = ContentScale.Fit, alpha = 0.85f, modifier = Modifier.size(u(36f)))
    }
}

/** "Awards & Recognition": one tile per award body; OK opens its page. */
@Composable
internal fun TvAwardsRow(awards: List<AwardEntry>) {
    val groups = remember(awards) { awards.groupBy { it.type }.let { all -> TITLE_AWARDS.mapNotNull { type -> all[type]?.let { type to it } } } }
    if (groups.isEmpty()) return
    val openPage = LocalOpenPage.current
    Column(verticalArrangement = Arrangement.spacedBy(u(6f))) {
        TvSectionTitle("Awards & Recognition")
        GutterRow {
            LazyRow(contentPadding = PaddingValues(horizontal = TvInsets.Gutter, vertical = u(8f)), horizontalArrangement = Arrangement.spacedBy(u(9.6f))) {
                items(groups, key = { it.first.name }) { (type, list) ->
                    val source = remember { MutableInteractionSource() }
                    val focused by source.collectIsFocusedAsState()
                    val wins = list.count { it.won }
                    val key = AwardHistory.keyOf(type)
                    Column(
                        Modifier.width(u(120f)).bpFocus(focused, u(8f)).clip(RoundedCornerShape(u(8f)))
                            .clickable(source, null) { key?.let { openPage(PeopleRoutes.award(it)) } }.padding(horizontal = u(9.6f), vertical = u(9f)),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(u(5f)),
                    ) {
                        TvAwardMark(key ?: "trophy", Modifier.size(u(42f)))
                        Text(type.title, color = HarborColors.Ink, fontSize = s(8.6f), lineHeight = s(10.8f), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, minLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (wins > 0) (if (wins == 1) "1 win" else "$wins wins") else if (list.size == 1) "1 nomination" else "${list.size} nominations",
                            color = HarborColors.InkSubtle, fontSize = s(7.5f), fontWeight = FontWeight.Medium, maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
