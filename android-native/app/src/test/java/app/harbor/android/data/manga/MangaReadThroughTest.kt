package app.harbor.android.data.manga

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MangaReadThroughTest {
    private fun ch(id: String, n: String?, lang: String = "en") = MangaChapter(id = id, chapter = n, language = lang)

    // Newest first, as sources list them.
    private val list = listOf(
        ch("c4", "4"), ch("c3b", "3"), ch("c3a", "3"), ch("c2", "2"), ch("es2", "2", "es"), ch("c1", "1"),
    )

    @Test fun marksEverythingUpToTheTargetIncludingOtherGroups() {
        val plan = readThroughPlan(list, list[1])!!
        assertEquals(setOf("c3b", "c3a", "c2", "c1"), plan.ids.toSet())
        assertEquals("c4", plan.next?.id)
    }

    @Test fun staysInTheTargetsLanguage() {
        val plan = readThroughPlan(list, list[4])!!
        assertEquals(listOf("es2"), plan.ids)
        assertNull(plan.next)
    }

    @Test fun lastChapterHasNoNext() {
        val plan = readThroughPlan(list, list[0])!!
        assertEquals(5, plan.ids.size)
        assertNull(plan.next)
    }

    @Test fun unknownTargetGivesNoPlan() {
        assertNull(readThroughPlan(list, ch("zz", "9")))
    }

    @Test fun staysInTheTargetsSource() {
        val mixed = listOf(ch("s1::c2", "2"), ch("s2::c1", "1"), ch("s1::c1", "1"))
        assertEquals(setOf("s1::c2", "s1::c1"), readThroughPlan(mixed, mixed[0])!!.ids.toSet())
    }
}
