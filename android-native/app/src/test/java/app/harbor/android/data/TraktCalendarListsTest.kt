package app.harbor.android.data

import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class TraktCalendarListsTest {
    @Test fun parsesStableListIdsAndKeepsListsWithTheSameName() {
        val rows = array("""
            [{"ids":{"trakt":10,"slug":"private"},"name":" My list ","privacy":"private"},
             {"ids":{"trakt":20},"name":"My list"}, {"ids":{"trakt":10},"name":"Duplicate"}, {"name":"No ID"}]
        """)
        assertEquals(listOf(TraktCalendarLists.PersonalList(10, "My list"), TraktCalendarLists.PersonalList(20, "My list")),
            TraktCalendarLists.parseLists(rows))
    }

    @Test fun listScopesSelectOnlyTheirOwnShowsSeasonsAndEpisodes() {
        val selection = TraktCalendarLists.parseItems(array("""
            [{"type":"show","show":{"ids":{"trakt":10}}},
             {"type":"season","season":{"number":2},"show":{"ids":{"trakt":20}}},
             {"type":"episode","episode":{"season":3,"number":4},"show":{"ids":{"trakt":30}}},
             {"type":"episode","episode":{"season":3,"number":0},"show":{"ids":{"trakt":40}}},
             {"type":"person","person":{"ids":{"trakt":50}}}]
        """))
        assertTrue(selection.includes(10, 5, 10))
        assertTrue(selection.includes(20, 2, 101))
        assertTrue(selection.includes(30, 3, 4))
        assertFalse(selection.includes(20, 1, 101))
        assertFalse(selection.includes(30, 3, 5))
        assertFalse(selection.includes(40, 3, 1))
        assertFalse(selection.includes(50, 1, 1))
    }

    @Test fun combinesAndDeduplicatesMoviesAndOnlyIncludesReleasesInMonth() {
        val selected = TraktCalendarLists.parseItems(array("""
            [{"type":"movie","movie":{"title":"Film","released":"2026-11-10","ids":{"trakt":100,"imdb":"tt1234567"}}},
             {"type":"movie","movie":{"title":"Next month","released":"2026-12-10","ids":{"trakt":101,"imdb":"tt2345678"}}},
             {"type":"show","show":{"ids":{"trakt":10}}}]
        """))
        val combined = with(TraktCalendarLists) { selected.plus(selected) }
        assertEquals(2, combined.movies.size)
        val airings = array("""
            [{"first_aired":"2026-11-12","show":{"title":"Show","ids":{"trakt":10,"tmdb":222}},"episode":{"season":2,"number":3,"title":"A New Day"}},
             {"first_aired":"2026-11-12","show":{"title":"Show","ids":{"trakt":10,"tmdb":222}},"episode":{"season":2,"number":3,"title":"A New Day"}},
             {"first_aired":"2026-11-12","show":{"title":"Other","ids":{"trakt":20,"imdb":"tt9876543"}},"episode":{"season":2,"number":3}},
             {"first_aired":"2026-12-12","show":{"title":"Show","ids":{"trakt":10,"tmdb":222}},"episode":{"season":2,"number":4}}]
        """)
        val releases = Discover.traktListReleases(combined, airings, YearMonth.of(2026, 11))
        assertEquals(listOf("tt1234567", "tmdb:tv:222"), releases.map { it.meta.id })
        assertEquals(listOf(LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 12)), releases.map { it.date })
        assertEquals("tmdb:tv:222:2:3", releases.last().videoId)
        assertEquals("S02E03: A New Day", releases.last().label)
    }

    @Test fun airingsQueryIncludesUtcRolloverDaysAndStaysWithinMaxWindow() {
        assertEquals("/calendars/all/shows/2026-10-31/32", TraktCalendarLists.airingsPath(YearMonth.of(2026, 11)))
        assertEquals("/calendars/all/shows/2026-11-30/33", TraktCalendarLists.airingsPath(YearMonth.of(2026, 12)))
    }

    private fun array(json: String) = Net.json.parseToJsonElement(json.trimIndent()) as JsonArray
}
