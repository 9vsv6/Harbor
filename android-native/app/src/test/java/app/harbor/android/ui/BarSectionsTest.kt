package app.harbor.android.ui

import app.harbor.android.data.AppSettings
import app.harbor.android.data.MangaSettings
import app.harbor.android.ui.PhoneSection.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BarSectionsTest {
    private fun settings(order: List<String> = emptyList(), hidden: List<String> = emptyList(), manga: Boolean = true, books: Boolean = true, hideAnime: Boolean = false) =
        AppSettings(hideAnime = hideAnime, mangaGroup = MangaSettings(mangaEnabled = manga, ebooksEnabled = books, navHidden = hidden, navOrder = order))

    @Test
    fun withoutAnOrderTheBarAndTheMenuAreHarborsOwn() {
        val (bar, more) = BarSections.split(BarSections.shown(settings()))
        assertEquals(listOf(Home, Discover, Movies, Shows), bar)
        assertEquals(listOf(Anime, Manga, Ebooks, Catalogs, Plugins, Live), more)
        assertEquals(listOf(Library, Calendar, Collections, Downloads, Devices), BarSections.menu(settings()))
    }

    @Test
    fun aSingleLeftoverSitsInTheBar() {
        val shown = BarSections.shown(settings(hidden = listOf("catalogs", "plugins", "live"), manga = false, books = false))
        assertEquals(listOf(Home, Discover, Movies, Shows, Anime) to emptyList<PhoneSection>(), BarSections.split(shown))
    }

    @Test
    fun aSideRailHasRoomForMoreOnATallerScreen() {
        assertEquals(listOf(4, 5, 7, 7), listOf(480, 600, 800, 1200).map(BarSections::railPlaces))
        val all = BarSections.arranged(emptyList()).let { (bar, menu) -> bar + menu }
        val (rail, more) = BarSections.split(all, 7)
        assertEquals(listOf(Home, Discover, Movies, Shows, Anime, Manga, Ebooks), rail)
        assertEquals(all, rail + more)
    }

    @Test
    fun anOrderFromBeforeTheMenuHadOneStillHolds() {
        val old = settings(listOf("home", "library", "discover", "movies", "shows", "anime", "manga", "ebook", "plugins", "live"))
        assertEquals(listOf(Home, Library, Discover), BarSections.shown(old).take(3))
        assertEquals(listOf(Calendar, Collections, Downloads, Devices), BarSections.menu(old))
    }

    @Test
    fun whatIsSavedComesBackAndHiddenOnesKeepTheirPlace() {
        val (bar, menu) = BarSections.arranged(emptyList())
        val newBar = bar.toMutableList().apply { remove(Live); add(1, Calendar) }
        val newMenu = listOf(Live) + (menu - Calendar)
        val order = BarSections.save(newBar, newMenu)
        assertEquals(newBar to newMenu, BarSections.arranged(order))
        val hidden = BarSections.show(settings(order), Calendar, false)
        assertTrue(Calendar !in BarSections.shown(hidden))
        assertEquals(newBar, BarSections.shown(BarSections.show(hidden, Calendar, true)))
        // Back where everything was: Harbor's own order again.
        assertEquals(emptyList<String>(), BarSections.save(bar, menu))
    }

    @Test
    fun everySectionButHomeCanBeHiddenAndShownAgain() {
        PhoneSection.entries.forEach { s ->
            val off = BarSections.show(settings(), s, false)
            assertEquals(s == Home, BarSections.visible(off, s))
            assertEquals(settings(), BarSections.show(off, s, true))
        }
        assertTrue(Home in BarSections.shown(settings(listOf("movies", "menu", "home"))))
    }

    @Test
    fun unknownAndRepeatedNamesAreIgnored() {
        assertEquals(listOf(Library, Home, Discover), BarSections.arranged(listOf("library", "games", "library", "home")).first.take(3))
    }

    @Test
    fun theRailIsTheListTopToBottom() {
        val rail = listOf("home", "discover", "plugins", "movies", "calendar", "library", "collections")
        assertEquals(listOf("home", "discover", "movies", "plugins", "library", "calendar", "collections"), BarSections.rail(rail, settings()) { it })
        val own = settings(listOf("collections", "home", "menu", "calendar", "movies"), hidden = listOf("discover"))
        assertEquals(listOf("collections", "home", "plugins", "calendar", "movies", "library"), BarSections.rail(rail, own) { it })
    }

    @Test
    fun inTheSideBarAStepAlwaysPassesANeighbour() {
        fun Placing.order() = bar + menu
        val start = Placing(listOf(Home, Movies, Live), listOf(Library, Calendar), emptySet(), side = true)
        // Down past the end of the bar's sections, one line at a time, and back up again.
        val once = start.moved(Live, 1)!!
        assertEquals(listOf(Home, Movies, Library, Live, Calendar), once.order())
        assertEquals(listOf(Home, Movies, Library, Calendar, Live), once.moved(Live, 1)!!.order())
        assertEquals(start.order(), once.moved(Live, -1)!!.order())
        assertEquals(listOf(Home, Movies, Library, Live, Calendar), start.moved(Library, -1)!!.order())
        assertEquals(null, start.moved(Calendar, 1))
        assertEquals(null, start.moved(Home, -1))
        // Home stays one of the bar's, yet moves all the same.
        val home = Placing(listOf(Movies, Home), listOf(Library), emptySet(), side = true).moved(Home, 1)!!
        assertEquals(listOf(Movies, Library, Home), home.order())
        assertEquals(listOf(Movies, Library, Home), home.bar)
        // Every section can walk from top to bottom, and each step moves it down a row.
        var at = start.moved(Movies, -1)!!
        repeat(4) { val next = at.moved(Movies, 1)!!; assertTrue(next.top(Movies) > at.top(Movies)); at = next }
        assertEquals(Movies, at.order().last())
    }

    @Test fun whatShowsUnderMangaMovesOnlyTheOnesBelowIt() {
        val (bar, menu) = BarSections.arranged(emptyList())
        val list = Placing(bar, menu, emptySet())
        assertEquals(list.top(PhoneSection.Manga), list.top(PhoneSection.Manga, 70f), 0f)
        assertEquals(list.top(PhoneSection.Ebooks) + 70f, list.top(PhoneSection.Ebooks, 70f), 0f)
    }
}
