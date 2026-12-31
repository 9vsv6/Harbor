package app.harbor.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.time.Instant

class SimklFranchisesTest {
    private fun json(value: String) = Json.parseToJsonElement(value).jsonObject

    private val sample = json(
        """{
            "anime": [
                {"status":"completed","added_to_watchlist_at":"2022-01-01T00:00:00Z",
                 "show":{"title":"Blue Harbor","year":2018,"poster":"root","ids":{"simkl":101,"imdb":"tt4300","kitsu":201}}},
                {"status":"watching","added_to_watchlist_at":"2025-04-03T00:00:00Z",
                 "anime":{"title":"Blue Harbor 2nd Season","year":2020,"ids":{"simkl":"102","mal":"202","imdb":"tt4300"}}},
                {"status":"watching","added_to_watchlist_at":"2025-04-02T00:00:00Z",
                 "show":{"title":"Blue Harbor S2 Cour 2: Open Water","year":"2021","ids":{"simkl":103,"kitsu":"203"}}},
                {"status":"hold","anime":{"title":"Blue Harbor (Special)","year":2022,"ids":{"simkl":105,"anidb":205}}},
                {"status":"plantowatch","added_to_watchlist_at":"2025-04-05T00:00:00Z",
                 "show":{"title":"Signals from the Deep","year":2024,"ids":{"simkl":106}}},
                {"status":"plantowatch","anime":{"title":"Blue Harbor: After the Storm","year":2024,"ids":{"simkl":107}}},
                {"status":"plantowatch","anime":{"title":"Blue Harbor City","year":2025,"ids":{"simkl":108}}},
                {"status":"completed","show":{"title":"Blueharbor","year":2006,"ids":{"simkl":109}}},
                {"status":"plantowatch","anime":{"title":"蒼い鳥","year":2025,"ids":{"kitsu":"210"}}}
            ],
            "movies": [
                {"status":"plantowatch","movie":{"title":"Letters Beyond the Sea","year":2023,"poster":"movie",
                 "ids":{"simkl":104,"mal":204,"tmdb":"33"}}},
                {"status":"plantowatch","movie":{"title":"Blue Harbor","year":2019,"ids":{"simkl":110,"tmdb":34}}}
            ],
            "shows": [
                {"status":"dropped","show":{"title":"Blue Harbor","ids":{"simkl":111,"imdb":"tt4311"}}}
            ]
        }""",
    )

    @Test fun groupsSeasonsCoursAndSpecialsByTitleWithoutMergingSimilarNames() {
        val groups = SimklFranchises.group(SimklFranchises.readList(sample))
        val root = groups.single { it.name == "Blue Harbor" }
        assertEquals(listOf(101L, 102L, 103L, 105L), root.entries.map { it.ids.simkl })
        assertEquals(
            setOf("Blue Harbor", "Blue Harbor: After the Storm", "Blue Harbor City", "Blueharbor",
                "Letters Beyond the Sea", "Signals from the Deep", "蒼い鳥"),
            groups.map { it.name }.toSet(),
        )
    }

    @Test fun directRelationsJoinMovieAndAlternateTitlesTransitively() {
        val groups = SimklFranchises.group(SimklFranchises.readList(sample))
        val first = SimklFranchises.directRelations(json("""{"relations":[
            {"is_direct":true,"ids":{"simkl_id":"104"}},
            {"is_direct":false,"ids":{"simkl_id":107}},
            {"ids":{"simkl_id":999}},
            null, {"ids":[]}
        ]}"""))
        val second = SimklFranchises.directRelations(json("""{"relations":[{"ids":{"simkl_id":106}}]}"""))
        assertEquals(setOf(104L, 999L), first)
        val merged = SimklFranchises.merge(groups, mapOf(101L to first, 104L to second))
        val root = merged.single { it.name == "Blue Harbor" }
        assertEquals(listOf(101L, 102L, 103L, 105L, 104L, 106L), root.entries.map { it.ids.simkl })
        assertEquals(setOf(SimklListStatus.Watching, SimklListStatus.Plan, SimklListStatus.Completed, SimklListStatus.Hold), root.statuses)
        assertNotNull(merged.singleOrNull { it.name == "Blue Harbor: After the Storm" })
    }

    @Test fun libraryKeepsTheMostRecentlyAddedWatchingEntryAndUsesTheWholeFranchisesDateAndYears() {
        val groups = SimklFranchises.group(SimklFranchises.readList(sample))
        val root = SimklFranchises.merge(groups, mapOf(101L to setOf(104L, 106L))).single { it.name == "Blue Harbor" }
        val card = checkNotNull(root.card())
        assertEquals("simkl:102", card.meta.id)
        assertEquals("2018-2024", card.meta.releaseInfo)
        assertEquals(simklPoster("root"), card.meta.poster)
        assertEquals(Instant.parse("2025-04-05T00:00:00Z"), card.at)
    }

    @Test fun homeGroupsWithinEachStatusWithEarliestYearAndTheCorrectMovieType() {
        val all = SimklFranchises.readList(sample)
        val watching = SimklFranchises.group(all.filter { it.status == SimklListStatus.Watching }).single()
        assertEquals("simkl:102", watching.card(home = true)?.meta?.id)
        assertEquals("2020", watching.card(home = true)?.meta?.releaseInfo)
        val planning = SimklFranchises.group(all.filter { it.status == SimklListStatus.Plan })
        val merged = SimklFranchises.merge(planning, mapOf(104L to setOf(106L)))
        val franchise = merged.single { group -> group.entries.any { it.ids.simkl == 104L } }
        assertEquals("Signals from the Deep", franchise.name)
        val movie = franchise.card(home = true)?.meta
        assertEquals("simkl:104", movie?.id)
        assertEquals("movie", movie?.type)
        assertEquals("2023", movie?.releaseInfo)
    }

    @Test fun keepsProviderIdsAndClassifiesAnimeMoviesWithoutAffectingLiveActionLists() {
        val entries = SimklFranchises.readList(sample)
        assertEquals("tmdb:movie:34", entries.single { it.section == SimklListKind.Movies }.meta()?.id)
        assertEquals("tt4311", entries.single { it.section == SimklListKind.Shows }.meta()?.id)
        assertEquals("kitsu:210", entries.single { it.title == "蒼い鳥" }.meta()?.id)
        val movie = entries.single { it.ids.simkl == 104L }
        assertEquals(SimklListKind.Anime, movie.section)
        assertEquals(SimklListKind.Movies, movie.kind)
        assertEquals("mal:204", movie.ids.playableId(movie.movie, movie.isAnime))
        val special = entries.single { it.ids.simkl == 105L }
        assertEquals("simkl:105", special.meta()?.id)
    }

    @Test fun handlesMissingStatusAndMalformedOrRepeatedEntriesInStatusResponses() {
        val entries = SimklFranchises.readList(json("""{
            "anime":[null,{"anime":[]},{"show":{"title":"Horizon","ids":{"simkl_id":"980","imdb":[]}}},
                     {"show":{"title":"Horizon","ids":{"simkl":980}}},
                     {"status":"completed","anime":{"title":"Horizon II","ids":{"simkl":981}}}],
            "movies":null
        }"""), SimklListStatus.Watching)
        val entry = entries.single()
        assertEquals(980L, entry.ids.simkl)
        assertEquals(SimklListStatus.Watching, entry.status)
        assertEquals("simkl:980", entry.meta()?.id)
        assertEquals(null, SimklFranchises.group(entries).single().card()?.meta?.releaseInfo)
    }
}
