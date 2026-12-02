package app.harbor.android.player

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackNamesTest {
    private fun t(key: String, label: String, detail: String?, title: String? = null, commentary: Boolean = false) =
        EngineTrack(key, label, detail, false, "en", commentary = commentary, title = title)

    @Test fun uniqueTracksAreUnchanged() {
        val rows = TrackNames.rows(listOf(t("1", "English", "DD+ · 5.1"), t("2", "German", "DD+ · 5.1")))
        assertEquals(listOf("English", "German"), rows.map { it.label })
    }

    @Test fun twinsGetTheirTitleOrTheirPlace() {
        val rows = TrackNames.rows(listOf(
            t("1", "English", "DD+ · 5.1", title = "Original"),
            t("2", "English", "DD+ · 5.1", title = "Audio description"),
            t("3", "German", "DD+ · 5.1"),
            t("4", "German", "DD+ · 5.1"),
            t("5", "Spanish", "DD+ · 5.1", commentary = true),
            t("6", "Spanish", "DD+ · 5.1"),
        ))
        assertEquals(
            listOf("English · Original", "English · Audio description", "German · Track 3", "German · Track 4", "Spanish · Commentary", "Spanish · Track 6"),
            rows.map { it.label },
        )
    }
}
