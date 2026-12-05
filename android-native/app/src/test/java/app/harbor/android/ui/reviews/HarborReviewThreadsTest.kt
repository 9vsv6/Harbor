package app.harbor.android.ui.reviews

import app.harbor.android.data.HarborSocial
import org.junit.Assert.*
import org.junit.Test

class HarborReviewThreadsTest {
    private fun comment(id: String, parent: String? = null) = HarborSocial.Comment(id, parent, "Message", "", false, null)

    @Test fun threadsKeepOrphansAndBreakCyclesWithoutDroppingComments() {
        val input = listOf(comment("reply", "root"), comment("root"), comment("orphan", "missing"), comment("a", "b"), comment("b", "a"))
        val rows = HarborReviewThreads.rows(input + input.first())
        assertEquals(5, rows.size)
        assertEquals(setOf("reply", "root", "orphan", "a", "b"), rows.map { it.first.id }.toSet())
        assertEquals(0, rows.first().second)
        assertEquals("root", rows.first().first.id)
        assertEquals("reply", rows[1].first.id)
        assertEquals(1, rows[1].second)
    }

    @Test fun commentsUsePcLimitAndRejectLinksAndRepeatedSpam() {
        assertNull(HarborReviewThreads.commentIssue("I liked this episode."))
        assertNotNull(HarborReviewThreads.commentIssue("Read https://example.com"))
        assertNotNull(HarborReviewThreads.commentIssue("a".repeat(281)))
        assertNotNull(HarborReviewThreads.commentIssue("hello!!!!!!!"))
        assertNull(HarborReviewThreads.commentIssue("x ".repeat(140)))
    }
}
