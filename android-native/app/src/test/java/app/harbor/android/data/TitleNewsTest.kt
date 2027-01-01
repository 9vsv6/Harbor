package app.harbor.android.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TitleNewsTest {
    private val today = LocalDate.of(2027, 1, 1)
    private fun meta(info: String? = null, date: String? = null, released: String? = null) =
        Meta(id = "tt1", type = "movie", releaseInfo = info, releaseDate = date, released = released)

    @Test fun `new for half a year from its day`() {
        assertTrue(meta("2026", "2026-12-20").isNew(today))
        assertTrue(meta("2026", "2026-07-05").isNew(today))
        assertFalse(meta("2026", "2026-07-04").isNew(today))
        assertTrue(meta("2026–", released = "2026-11-01T00:00:00.000Z").isNew(today))
    }

    @Test fun `not new before it is out`() = assertFalse(meta("2027", "2027-01-02").isNew(today))

    @Test fun `by year alone, December stays through February`() {
        assertTrue(meta("2027").isNew(today))
        assertTrue(meta("2026").isNew(today))
        assertFalse(meta("2026").isNew(LocalDate.of(2027, 3, 1)))
        assertFalse(meta("2019–2026").isNew(today))
        assertFalse(meta().isNew(today))
    }
}
