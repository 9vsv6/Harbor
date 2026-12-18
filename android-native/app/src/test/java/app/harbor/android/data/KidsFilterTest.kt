package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KidsFilterTest {
    private val seven = KidConfig(age = 7)
    private fun title(type: String, vararg genres: String, id: String = "tt1") =
        Meta(id = id, type = type, name = "A title", genres = genres.toList().ifEmpty { null })

    @Test fun `a title nobody described is hidden`() = assertFalse(KidsFilter.isAllowed(title("movie"), seven))

    @Test fun `a grown-up title without a warning genre is hidden`() =
        assertFalse(KidsFilter.isAllowed(title("movie", "Adventure", "Sci-Fi"), seven))

    @Test fun `family titles show`() {
        assertTrue(KidsFilter.isAllowed(title("movie", "Comedy", "Family"), seven))
        assertTrue(KidsFilter.isAllowed(title("movie", "Animation", "Comedy"), seven))
    }

    @Test fun `sitcoms and adult cartoons aren't taken for children's series`() {
        assertFalse(KidsFilter.isAllowed(title("series", "Animation", "Comedy"), seven))
        assertFalse(KidsFilter.isAllowed(title("series", "Comedy", "Family"), seven))
        assertTrue(KidsFilter.isAllowed(title("series", "Animation", "Family"), seven))
    }

    @Test fun `the rating decides when there is one`() {
        assertTrue(KidsFilter.isAllowed(title("movie", "Action", "Animation", "Crime"), seven, "PG"))
        assertFalse(KidsFilter.isAllowed(title("movie", "Family"), seven, "PG-13"))
        assertFalse(KidsFilter.isAllowed(title("movie", "Horror", "Family"), seven, "PG"))
    }

    @Test fun `a rating seen on a title's page is used in lists`() {
        KidsFilter.rememberAge("tt-known", "PG")
        assertTrue(KidsFilter.isAllowed(title("movie", id = "tt-known"), seven))
        assertFalse(KidsFilter.isAllowed(title("movie", id = "tt-known"), KidConfig(age = 5)))
    }

    @Test fun `rows ask for what suits the age`() {
        assertEquals("G", KidsFilter.rows(5).first().params["certification.lte"])
        assertEquals("PG", KidsFilter.rows(9).first().params["certification.lte"])
    }

    @Test fun `only children's pages open`() {
        assertTrue(KidsFilter.isOpenRoute("detail/{type}/{id}"))
        listOf("live", "plugins", "manga", "community", "search", "mystuff", "person/{id}").forEach { assertFalse(it, KidsFilter.isOpenRoute(it)) }
    }
}
