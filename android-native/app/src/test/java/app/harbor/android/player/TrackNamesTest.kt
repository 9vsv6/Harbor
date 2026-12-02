package app.harbor.android.player

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackNamesTest {
    private fun t(key: String, label: String, detail: String?, title: String? = null, commentary: Boolean = false) =
        EngineTrack(key, label, detail, false, "en", commentary = commentary, title = title)

    @Test fun uniqueTracksAreUnchanged() {
        val rows = TrackNames.rows(listOf(t("1", "English", "DD+ · 5.1"), t("2", "German", "DD+ · 5.1")))
        assertEquals(listOf("DD+ · 5.1", "DD+ · 5.1"), rows.map { it.detail })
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
            listOf("DD+ · 5.1 · Original", "DD+ · 5.1 · Audio description", "DD+ · 5.1 · Track 3", "DD+ · 5.1 · Track 4", "DD+ · 5.1 · Commentary", "DD+ · 5.1 · Track 6"),
            rows.map { it.detail },
        )
    }
}
