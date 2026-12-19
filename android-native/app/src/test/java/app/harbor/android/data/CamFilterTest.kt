package app.harbor.android.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors PC src/lib/streams/parser/parser-source.ts: a bare "TS" needs a resolution after it or a year before it. */
class CamFilterTest {
    private fun cam(title: String) = Ranking.traits(Stream(title = title)).cam

    @Test fun theatricalCapturesAreCam() {
        listOf(
            "Movie.2024.HDCAM.x264",
            "Movie 2024 CAMRip",
            "Movie.2024.HDTS.x264",
            "Movie.2024.HD-TS",
            "Movie.2024.TELESYNC",
            "Movie.2024.TS.1080p",
            "Movie 2024 TS",
            "Movie.TS-720p",
            "Movie.2024.TSRip",
        ).forEach { assertTrue(it, cam(it)) }
    }

    @Test fun bareTsElsewhereIsNotCam() {
        listOf(
            "Show.S01E01.1080p.WEB-DL.ts",
            "Movie.2160p.Remux-TS",
            "Torrentio TS 4k",
            "Camera.Obscura.2024.1080p.BluRay",
            "Movie.2024.1080p.WEB-DL",
        ).forEach { assertFalse(it, cam(it)) }
    }
}
