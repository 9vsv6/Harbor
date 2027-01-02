package app.harbor.android.ui

import app.harbor.android.data.CalendarItem
import app.harbor.android.data.LibraryItem
import app.harbor.android.data.Meta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

class CalendarWatchlistTest {
    // How "Watchlist only" worked before, making both patterns again for every title.
    private fun normalizeName(s: String) = s.lowercase().replace(Regex("[’‘“”'\"`]"), "").replace(Regex("[^a-z0-9]+"), " ").trim()
    private fun oldSaved(library: List<LibraryItem>, myList: List<Meta>) =
        (library.filter { !it.removed || it.temp }.map { it.name to it.type } + myList.map { it.name to it.type })
            .map { (name, type) -> "${normalizeName(name)}::${if (type == "series") "tv" else "movie"}" }.toSet()
    private fun oldFilter(all: List<CalendarItem>, filter: CalendarFilter, watchlistOnly: Boolean, savedNames: Set<String>) = all.filter { item ->
        filter.keeps(item) && item.kind != "anime" &&
            (!watchlistOnly || "${normalizeName(item.meta.name)}::${if (item.kind == "movie") "movie" else "tv"}" in savedNames)
    }

    private val pieces = listOf(
        "Grey’s", "Greys", "Grey's", "“Quoted”", "‘One’", "`tick`", "\"Two\"", "The", "THE", "Office", "مسلسل", "الهيبة", "İstanbul", "Straße",
        "Amélie", "東京", "S.W.A.T.", "9-1-1", "  ", "\t", "&", "—", "🎬", "K", "\$1", "\\", "::tv", "",
    )
    private fun name(random: Random) = List(random.nextInt(4)) { pieces.random(random) }.joinToString(if (random.nextBoolean()) " " else "")
    private fun type(random: Random) = listOf("series", "movie", "channel", "").random(random)
    private fun library(random: Random, size: Int) =
        List(size) { LibraryItem("tt$it", type(random), name(random), removed = random.nextInt(3) == 0, temp = random.nextInt(3) == 0) }
    private fun myList(random: Random, size: Int) = List(size) { Meta("tt$it", type(random), name(random)) }
    private fun releases(random: Random, size: Int) = List(size) {
        CalendarItem(LocalDate.of(2026, 1, 1 + random.nextInt(28)), Meta("r$it", "movie", name(random)), "", listOf("movie", "episode", "anime", "tv").random(random))
    }

    @Test fun sameReleasesAsBefore() {
        val random = Random(2)
        var kept = 0
        repeat(600) {
            val library = library(random, random.nextInt(60))
            val list = myList(random, random.nextInt(20))
            val items = releases(random, random.nextInt(80))
            val saved = oldSaved(library, list)
            assertEquals(saved.toList(), savedReleaseKeys(library, list).toList())
            for (filter in CalendarFilter.entries) {
                assertEquals(oldFilter(items, filter, false, saved), upcomingReleases(items, filter, null))
                val now = upcomingReleases(items, filter, lazy { savedReleaseKeys(library, list) })
                assertEquals(oldFilter(items, filter, true, saved), now)
                kept += now.size
            }
        }
        assertTrue(kept > 0)
    }

    @Test fun quotesDoNotMatterAndKindsDo() {
        val saved = lazy { savedReleaseKeys(listOf(LibraryItem("tt1", "series", "Grey’s Anatomy")), emptyList()) }
        fun release(kind: String) = listOf(CalendarItem(LocalDate.of(2026, 1, 1), Meta("r", "series", "GREY'S  anatomy"), "", kind))
        assertEquals(1, upcomingReleases(release("episode"), CalendarFilter.All, saved).size)
        assertEquals(0, upcomingReleases(release("movie"), CalendarFilter.All, saved).size)
    }

    @Test fun emptyLibrary() {
        assertTrue(savedReleaseKeys(emptyList(), emptyList()).isEmpty())
        assertTrue(upcomingReleases(releases(Random(3), 50), CalendarFilter.All, lazy { emptySet() }).isEmpty())
    }

    @Test fun theLibraryIsNotReadBeforeAReleaseNeedsIt() {
        val saved = lazy { savedReleaseKeys(emptyList(), emptyList()) }
        upcomingReleases(emptyList(), CalendarFilter.All, saved)
        assertFalse(saved.isInitialized())
        upcomingReleases(releases(Random(4), 50), CalendarFilter.All, saved)
        assertTrue(saved.isInitialized())
    }
}
