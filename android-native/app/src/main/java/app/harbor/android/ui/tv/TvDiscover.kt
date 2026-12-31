package app.harbor.android.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AwardHistory
import app.harbor.android.data.Curated
import app.harbor.android.data.CuratedList
import app.harbor.android.data.Discover
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.data.Shelf
import app.harbor.android.data.Tmdb
import app.harbor.android.data.TopPeople
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.AWARD_TILES
import app.harbor.android.ui.CuratedListFace
import app.harbor.android.ui.GENRE_PALETTE
import app.harbor.android.ui.GENRE_TILES
import app.harbor.android.ui.GenreTileFace
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.LocalOpenList
import app.harbor.android.ui.LocalOpenPage
import app.harbor.android.ui.PeopleRoutes
import app.harbor.android.ui.RankChip
import app.harbor.android.ui.rememberDiscoverShelves
import coil.compose.AsyncImage

/** The award marks bundled from PC's public/awards; the rest show the trophy. */
internal val AWARD_MARKS = setOf("annie", "baeksang", "berlin", "bifa", "blue_dragon", "cesar", "goya", "saturn", "spirit", "venice")

/**
 * Big Picture's Discover (bp-discover.tsx): the Discovery Queue, awards, genres, collections and top people, then the
 * day's shelves with Harbor's special rows (the TV 100, languages, the canon) between them.
 */
@Composable
fun TvDiscover(
    repository: Repository,
    onOpen: (Meta) -> Unit,
    onTmdbRow: (Tmdb.RowSpec, String) -> Unit,
    onGenre: (type: String, genre: String?) -> Unit,
) = withUnit {
    val context = LocalContext.current
    val open = LocalOpenPage.current
    val openList = LocalOpenList.current
    val tmdbKey by repository.tmdbKey.collectAsState()
    val (shelves, loaded) = rememberDiscoverShelves(repository)
    val awards by produceState<Map<String, AwardHistory.Summary>>(emptyMap()) { value = runCatching { AwardHistory.summaries() }.getOrDefault(emptyMap()) }
    // A person's page needs the TMDB key.
    val people by produceState<List<TopPeople.Person>>(emptyList(), tmdbKey) { if (tmdbKey != null) value = TopPeople.load(context) }
    val nyt = remember { Curated.list("nyt-tv-100") }
    val registry = remember { Curated.list("national-film-registry-latest") }
    val canon = remember { Curated.shelf() }
    // Shelves join in order as they load, so a late one never pushes in above the ring.
    val ready = shelves.takeWhile { loaded[it.id] != null }

    val queue = rememberQueue(repository)
    val bands = remember(tmdbKey, awards, people, ready, queue) {
        buildList {
            add(queueBand(queue.first, queue.second) { open("queue") })
            add(awardsBand(awards) { open(PeopleRoutes.award(it)) })
            add(genresBand { onGenre("movie", it) })
            tmdbKey?.let { key -> add(collectionsBand(key, { open("collection/$it") }) { open("collections") }) }
            if (people.isNotEmpty()) add(peopleBand(people) { open(PeopleRoutes.person(it.id, it.name)) })
            ready.forEachIndexed { i, shelf ->
                val metas = loaded[shelf.id].orEmpty().distinctBy { it.type + it.id }.take(20)
                if (metas.isNotEmpty()) add(shelfBand(shelf, metas, onOpen) {
                    val spec = shelf.spec
                    if (spec != null) onTmdbRow(spec, shelf.title) else shelf.cinemeta?.let { (type, genre) -> onGenre(type, genre) }
                })
                when (i) {
                    2 -> {
                        nyt?.let { add(listBand(it, onOpen) { openList(it.id) }) }
                        if (tmdbKey != null) add(languagesBand { code, label -> onTmdbRow(Discover.language(code).copy(title = label), label) })
                    }
                    4 -> if (canon.isNotEmpty()) add(canonBand(canon) { openList(it) })
                    5 -> registry?.let { add(listBand(it, onOpen) { openList(it.id) }) }
                }
            }
        }
    }
    TvBandPage(bands)
}

private fun awardsBand(summaries: Map<String, AwardHistory.Summary>, onAward: (String) -> Unit): TvBand {
    val tints = AWARD_TILES.map { Color(AwardHistory.tint(it.first)) }
    val blurb = if (summaries.isEmpty()) "Every winner Harbor ships, browsable offline by year and category."
    else listOf(
        app.harbor.android.i18n.I18n.tr("${summaries.size} awards"),
        app.harbor.android.i18n.I18n.tr("%,d winners".format(summaries.values.sumOf { it.wins })),
        "${summaries.values.minOf { it.first }} - ${summaries.values.maxOf { it.last }}",
    ).joinToString("  •  ")
    return TvBand("awards", "Discover", "Awards", blurb, AWARD_TILES.map { it.first } + "lead", tint = { tints.getOrElse(it) { tints.first() } }) { i, focus, onFocused ->
        val award = AWARD_TILES.getOrNull(i)
        if (award == null) TvLeadTile("Open the Oscars", "Awards", u(144f), 5f / 4f, focus, tints.first(), onFocused) { onAward("oscar") }
        else {
            val line = summaries[award.first]?.let { app.harbor.android.i18n.I18n.tr("${it.wins} winners") + "  •  ${it.first} - ${it.last}" } ?: award.second.second
            AwardCell(award.first, award.second.first, line, tints[i], focus, onFocused) { onAward(award.first) }
        }
    }
}

@Composable
private fun AwardCell(key: String, title: String, line: String, tint: Color, focus: FocusRequester, onFocused: () -> Unit, onClick: () -> Unit) {
    TvTileBox(u(144f), 5f / 4f, u(6f), focus, onFocused, onClick) { _ ->
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(0f to tint.copy(alpha = 0.22f), 0.62f to Color.Transparent)))
        Box(Modifier.align(Alignment.TopCenter).padding(top = u(8f)).width(u(68f)).height(u(57f)), contentAlignment = Alignment.TopCenter) {
            AsyncImage("file:///android_asset/awards/laurel.svg", null, contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(tint), modifier = Modifier.fillMaxSize())
            AsyncImage(
                "file:///android_asset/awards/${if (key in AWARD_MARKS) key else "trophy"}.webp", null, contentScale = ContentScale.Fit,
                modifier = Modifier.padding(top = u(6f)).fillMaxWidth(0.46f).fillMaxHeight(0.72f),
            )
        }
        Column(Modifier.align(Alignment.BottomStart).padding(u(9f)), verticalArrangement = Arrangement.spacedBy(u(1.5f))) {
            Text(
                title, color = HarborColors.Ink, fontSize = s(12f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
            )
            Text(line, color = HarborColors.InkSubtle, fontSize = s(7.5f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun genresBand(onGenre: (String) -> Unit) = TvBand(
    "genres", "Discover", "Genres", "${GENRE_TILES.size} shelves, one press into any of them", GENRE_TILES + "lead",
    tint = { i -> GENRE_TILES.getOrNull(i)?.let { GENRE_PALETTE[it] }?.let { Color(it.from) } },
) { i, focus, onFocused ->
    val genre = GENRE_TILES.getOrNull(i)
    if (genre == null) TvLeadTile("Surprise me", "Genres", u(144f), 5f / 4f, focus, null, onFocused) { onGenre(GENRE_TILES.random()) }
    else TvTileBox(u(144f), 5f / 4f, u(6f), focus, onFocused, { onGenre(genre) }) { _ -> GenreTileFace(genre, s(14f), u(9f)) }
}

private fun collectionsBand(tmdbKey: String, onCollection: (Int) -> Unit, onAll: () -> Unit): TvBand {
    val sagas = Discover.collections.filter { it.id > 0 && "Sagas" in it.cats }.take(16)
    return TvBand(
        "collections", "Discover", "Collections", "Sagas and series, gathered in the order they were meant to be watched.",
        sagas.map { "${it.id}" } + "lead",
    ) { i, focus, onFocused ->
        val c = sagas.getOrNull(i)
        if (c == null) TvLeadTile("View all", "Collections", u(162f), 16f / 9f, focus, null, onFocused, onAll)
        else CollectionTile(c, tmdbKey, focus, onFocused) { onCollection(c.id) }
    }
}

/** The portrait at 2:3 with two lines of text under it. */
private const val PERSON_RATIO = 100f / 184f

private fun peopleBand(people: List<TopPeople.Person>, onPerson: (TopPeople.Person) -> Unit) = TvBand(
    "people", "Discover", "Top People", "Top ${people.size}, ranked by the work they left behind", people.map { "${it.id}" } + "lead",
) { i, focus, onFocused ->
    val person = people.getOrNull(i)
    if (person == null) TvLeadTile("Start at number one", "Top People", u(100f), PERSON_RATIO, focus, null, onFocused) { onPerson(people.first()) }
    else PersonCell(person, focus, onFocused) { onPerson(person) }
}

@Composable
private fun PersonCell(person: TopPeople.Person, focus: FocusRequester, onFocused: () -> Unit, onClick: () -> Unit) {
    TvTileBox(u(100f), PERSON_RATIO, u(6f), focus, onFocused, onClick) { _ ->
        person.profilePath?.let { AsyncImage("https://image.tmdb.org/t/p/w342$it", person.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(u(150f))) }
        Text(
            "${person.rank}", color = HarborColors.Ink, fontSize = s(8f), fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(u(5f)).clip(RoundedCornerShape(50)).background(Void.copy(alpha = 0.85f)).padding(horizontal = u(5f), vertical = u(1.5f)),
        )
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(u(34f)).padding(horizontal = u(7f)), verticalArrangement = Arrangement.Center) {
            NameText(person.name, color = HarborColors.Ink, fontSize = s(9f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = if (person.majorAwardWins > 0) "${person.majorAwardWins} award wins" else person.topTitles.firstOrNull()?.title.orEmpty()
            Text(line, color = HarborColors.InkSubtle, fontSize = s(7.5f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun shelfBand(shelf: Shelf, metas: List<Meta>, onOpen: (Meta) -> Unit, onAll: () -> Unit) = TvBand(
    shelf.id, "Picked for you", shelf.title, shelf.kicker ?: "${metas.size} picks, refreshed daily", metas.map { it.type + it.id } + "lead", spacing = 21f,
) { i, focus, onFocused ->
    val meta = metas.getOrNull(i)
    if (meta == null) TvLeadTile("View all", shelf.title, u(121f), 2f / 3f, focus, null, onFocused, onAll)
    else PosterTile(meta, focus, onFocused) { onOpen(meta) }
}

/** A curator's list as a row: its first titles, each with its place (or spine, or year) on the poster. */
private fun listBand(list: CuratedList, onOpen: (Meta) -> Unit, onAll: () -> Unit): TvBand {
    val items = list.head.take(list.rowCount.coerceAtMost(40)).distinctBy { it.imdb }
    val metas = items.map { Curated.meta(list, it) }
    return TvBand("list:${list.id}", list.curator, list.title, list.blurb, items.map { it.imdb } + "lead", spacing = 21f) { i, focus, onFocused ->
        val meta = metas.getOrNull(i)
        if (meta == null) TvLeadTile("View all", list.title, u(121f), 2f / 3f, focus, null, onFocused, onAll)
        else Box {
            PosterTile(meta, focus, onFocused) { onOpen(meta) }
            Curated.badge(list, items[i])?.let { RankChip(it, Modifier.align(Alignment.TopEnd).padding(u(5f))) }
        }
    }
}

private fun canonBand(lists: List<CuratedList>, onList: (String) -> Unit) = TvBand(
    "canon", "Discover", "The canon", "${lists.size} lists kept by critics, festivals and archives", lists.map { it.id },
) { i, focus, onFocused ->
    TvTileBox(u(144f), 5f / 4f, u(6f), focus, onFocused, { onList(lists[i].id) }) { _ -> CuratedListFace(lists[i], LocalUnit.current * 0.6f) }
}

private fun languagesBand(onLanguage: (String, String) -> Unit) = TvBand(
    "languages", "Discover", "Languages", "The best rated films from around the world", Discover.languages.map { it.first },
) { i, focus, onFocused ->
    val (code, label) = Discover.languages[i]
    TvTileBox(u(120f), 5f / 4f, u(6f), focus, onFocused, { onLanguage(code, label) }) { _ ->
        Text(code.uppercase(), color = HarborColors.Accent, fontSize = s(22f), fontWeight = FontWeight.Black, letterSpacing = 1.sp, modifier = Modifier.align(Alignment.TopStart).padding(u(9f)))
        Text(label, color = HarborColors.Ink, fontSize = s(11f), lineHeight = s(13f), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).padding(u(9f)))
    }
}
