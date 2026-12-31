package app.harbor.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseNotesTextTest {
    @Test fun marksAreDropped() = assertEquals(
        "Join us\nHarbor 1\n\nAdded\n\n•  Search: new page",
        releaseNotesText("# Join us\n# Harbor 1\n\n---\n\n## Added\n\n- **Search:** new page\n"),
    )
}
