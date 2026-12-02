package app.harbor.android.ui

import app.harbor.android.data.AppSettings
import app.harbor.android.data.Letterboxd
import app.harbor.android.data.Mal
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import app.harbor.android.data.Simkl
import app.harbor.android.data.SimklFranchises
import app.harbor.android.data.SimklListKind
import app.harbor.android.data.SimklListStatus
import app.harbor.android.data.SimklSchedule
import app.harbor.android.data.TrackerSettings
import app.harbor.android.data.Trakt
import app.harbor.android.data.homeRail
import app.harbor.android.perf.Perf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * The rows the trackers add, as Harbor's: Letterboxd's catalogs on Home and Movies
 * (stremboxd/home-rails.ts), Simkl's lists and Trending Today on Home (simkl/home-rails.ts),
 * and the MyAnimeList list on the Anime page (use-mal-anime-rails.ts).
 */
object TrackerRows {
    private val memory = mutableMapOf<String, List<CatalogRow>>()

    fun key(view: BrowseView, settings: AppSettings, trackers: TrackerSettings) = listOf(
        view.name,
        settings.letterboxd.toString(),
        trackers.letterboxd?.userId,
        trackers.simkl?.accessToken?.takeIf { settings.simklHomeRails },
        settings.simklTrendingRail,
        if (settings.simklHomeRails && settings.simklUpNextRail && view == BrowseView.Home) LocalDate.now() else null,
        settings.hideAnime,
        listOf(settings.simklMoviesPlan, settings.simklShowsWatching, settings.simklShowsPlan, settings.simklAnimeWatching, settings.simklAnimePlan),
        trackers.mal?.accessToken,
        if (view == BrowseView.Home && !Perf.isTv && trackers.trakt?.accessToken != null) {
            trackers.trakt.accessToken.hashCode() to LocalDate.now(ZoneOffset.UTC)
        } else null,
    ).joinToString("|") + if (view == BrowseView.Home && settings.simklHomeRails && trackers.simkl?.accessToken != null) "|simkl-franchises" else ""

    fun cached(key: String): List<CatalogRow>? = memory[key]

    suspend fun load(key: String, view: BrowseView, settings: AppSettings, trackers: TrackerSettings): List<CatalogRow> = coroutineScope {
        val parts = mutableListOf<kotlinx.coroutines.Deferred<List<CatalogRow>>>()
        if ((view == BrowseView.Home || view == BrowseView.Movies) && settings.letterboxd.enabled) parts += async {
            runCatching { Letterboxd.homeRows(settings.letterboxd, trackers.letterboxd) }.getOrDefault(emptyList())
                .map { CatalogRow("letterboxd-${it.id}", it.title, it.metas, "movie") }
        }
        val trakt = trackers.trakt?.takeIf { it.accessToken != null }
        if (view == BrowseView.Home && !Perf.isTv && trakt != null) parts += async {
            val date = LocalDate.now(ZoneOffset.UTC)
            val watchlist = async { traktRail { Trakt.watchlist(trakt) } }
            val upcoming = async { traktRail { Trakt.homeRail(trakt, "/calendars/my/shows/$date/14", "show", wrapped = true) } }
            val movies = async { traktRail { Trakt.homeRail(trakt, "/recommendations/movies?limit=40&ignore_collected=true", "movie", wrapped = false) } }
            val shows = async { traktRail { Trakt.homeRail(trakt, "/recommendations/shows?limit=40&ignore_collected=true", "show", wrapped = false) } }
            fun row(id: String, title: String, metas: List<Meta>) =
                metas.takeIf { it.size >= 4 }?.let { CatalogRow(id, title, it.take(24), it.first().type) }
            listOfNotNull(
                row("trakt-watchlist", "Your Trakt Watchlist", watchlist.await()),
                row("trakt-upcoming", "Up Next on Trakt", upcoming.await()),
                row("trakt-recs-movies", "Trakt Recommends: Movies", movies.await()),
                row("trakt-recs-shows", "Trakt Recommends: Series", shows.await()),
            )
        }
        val simkl = trackers.simkl?.takeIf { it.accessToken != null }
        if (view == BrowseView.Home && simkl != null && settings.simklHomeRails) parts += async {
            listOfNotNull(
                Triple(SimklListKind.Shows, SimklListStatus.Watching, "Watching TV Shows on Simkl").takeIf { settings.simklShowsWatching },
                Triple(SimklListKind.Anime, SimklListStatus.Watching, "Watching Anime on Simkl").takeIf { settings.simklAnimeWatching && !settings.hideAnime },
                Triple(SimklListKind.Movies, SimklListStatus.Plan, "Plan to Watch Movies on Simkl").takeIf { settings.simklMoviesPlan },
                Triple(SimklListKind.Shows, SimklListStatus.Plan, "Plan to Watch TV Shows on Simkl").takeIf { settings.simklShowsPlan },
                Triple(SimklListKind.Anime, SimklListStatus.Plan, "Plan to Watch Anime on Simkl").takeIf { settings.simklAnimePlan && !settings.hideAnime },
            ).groupBy { it.second }.map { (status, rails) ->
                async {
                    val entries = try { Simkl.listEntries(simkl, status) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { return@async emptyList() }
                    val byKind = entries.groupBy { it.section }
                    rails.mapNotNull { (kind, _, title) ->
                        val items = byKind[kind].orEmpty()
                        val metas = if (kind == SimklListKind.Anime) {
                            val groups = withContext(Net.parseDispatcher) { SimklFranchises.group(items) }
                            Simkl.franchiseRail(Simkl.enhanceFranchises(groups), 40)
                        } else items.asSequence().mapNotNull { it.meta() }.take(40).toList()
                        metas.takeIf { it.isNotEmpty() }?.let {
                            CatalogRow("simkl-${status.apiName}-${kind.apiName}", title, it, if (kind == SimklListKind.Movies) "movie" else "series")
                        }
                    }
                }
            }.awaitAll().flatten()
        }
        if (view == BrowseView.Home && simkl != null && settings.simklHomeRails && settings.simklUpNextRail) parts += async {
            val titles = try { SimklSchedule.upNext(simkl, settings.hideAnime) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
            if (titles.isEmpty()) emptyList() else listOf(CatalogRow("simkl-upcoming", "Up Next on Simkl", titles, "series"))
        }
        if (view == BrowseView.Home && settings.simklTrendingRail) parts += async {
            runCatching { Simkl.trending() }.getOrDefault(emptyList()).takeIf { it.isNotEmpty() }
                ?.let { listOf(CatalogRow("simkl-trending", "Trending Today on Simkl", it.take(40), "movie")) }.orEmpty()
        }
        val mal = trackers.mal?.takeIf { it.accessToken != null }
        if (view == BrowseView.Anime && mal != null) parts += async {
            listOf("watching" to "Watching on MyAnimeList", "plan_to_watch" to "Plan to Watch on MyAnimeList").map { (status, title) ->
                async {
                    runCatching { Mal.list(mal, status) }.getOrDefault(emptyList()).takeIf { it.isNotEmpty() }
                        ?.let { CatalogRow("mal-$status", title, it, "series") }
                }
            }.awaitAll().filterNotNull()
        }
        // Nothing back (offline, say) isn't remembered, so the next visit tries again.
        parts.awaitAll().flatten().also { if (it.isNotEmpty()) memory[key] = it }
    }

    private suspend fun traktRail(load: suspend () -> List<Meta>): List<Meta> =
        try { load() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { emptyList() }
}
