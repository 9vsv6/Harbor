package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Test

class TrailerFormatTest {
    private fun best(list: List<Trailers.Format>, height: Int, vararg chips: String) =
        list.sortedWith(Trailers.lightest(height, { it in chips }) { it }).first()

    private val av1 = Trailers.Format(720, 30, "av01.0.05M.08")
    private val vp9 = Trailers.Format(720, 30, "vp9")
    private val avc = Trailers.Format(720, 30, "avc1.4d401f")

    @Test fun h264ComesFirstAtTheSameHeight() =
        assertEquals(avc, best(listOf(av1, vp9, avc), 720, "video/avc", "video/x-vnd.on2.vp9", "video/av01"))

    @Test fun softwareDecodingIsTheLastResort() {
        val smaller = Trailers.Format(480, 30, "avc1.4d401e")
        assertEquals(smaller, best(listOf(av1, smaller), 720, "video/avc"))
        assertEquals(av1, best(listOf(av1), 720, "video/avc"))
    }

    @Test fun thirtyFramesBeforeSixty() =
        assertEquals(avc, best(listOf(Trailers.Format(720, 60, "avc1.4d4020"), avc), 720, "video/avc"))
}
