package app.harbor.android.ui

import app.harbor.android.data.AppSettings
import app.harbor.android.data.MangaSettings
import app.harbor.android.ui.PhoneSection.*
import org.junit.Assert.assertEquals
import org.junit.Test

class BarSectionsTest {
    private fun settings(order: List<String> = emptyList(), hidden: List<String> = emptyList(), manga: Boolean = true, books: Boolean = true, hideAnime: Boolean = false) =
        AppSettings(hideAnime = hideAnime, mangaGroup = MangaSettings(mangaEnabled = manga, ebooksEnabled = books, navHidden = hidden, navOrder = order))

    @Test
    fun withoutAnOrderTheBarStaysAsItWasAndLibraryIsInTheMenu() {
        val (bar, more) = BarSections.split(BarSections.shown(settings()))
        assertEquals(listOf(Home, Discover, Movies, Shows), bar)
        assertEquals(listOf(Anime, Manga, Ebooks, Plugins, Live), more)
        assertEquals(false, BarSections.libraryInBar(settings()))
    }

    @Test
    fun aSingleLeftoverSitsInTheBar() {
        val shown = BarSections.shown(settings(hidden = listOf("plugins", "live"), manga = false, books = false))
        assertEquals(listOf(Home, Discover, Movies, Shows, Anime) to emptyList<PhoneSection>(), BarSections.split(shown))
    }

    @Test
    fun hiddenSectionsKeepTheirPlaceWhileLibraryMovesInAndOut() {
        val before = settings(hidden = listOf("plugins"), manga = false)
        val arranged = BarSections.shown(before).toMutableList().apply { add(1, Library) }
        val order = BarSections.save(before.navOrder, arranged)
        val after = settings(order, listOf("plugins"), manga = false)
        assertEquals(PhoneSection.entries.size, order.distinct().size)
        assertEquals(arranged, BarSections.shown(after))
        assertEquals(true, BarSections.libraryInBar(after))
        // Manga was in sixth place and is there again once it's back on.
        assertEquals(Manga, BarSections.ordered(order)[5])
        // Back in the menu: Harbor's own order again.
        assertEquals(emptyList<String>(), BarSections.save(order, arranged - Library))
    }

    @Test
    fun unknownAndRepeatedNamesAreIgnored() {
        assertEquals(listOf(Library, Home, Discover), BarSections.ordered(listOf("library", "games", "library", "home")).take(3))
    }

    @Test
    fun theRailFollowsTheOrderAroundItsOwnPages() {
        val rail = listOf("home", "discover", "movies", "calendar", "library", "collections")
        assertEquals(rail, BarSections.rail(rail, emptyList()) { it })
        assertEquals(listOf("library", "home", "discover", "calendar", "movies", "collections"), BarSections.rail(rail, listOf("library", "home")) { it })
    }
}
