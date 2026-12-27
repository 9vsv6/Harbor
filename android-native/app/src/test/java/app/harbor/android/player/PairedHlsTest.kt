package app.harbor.android.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PairedHlsTest {
    @Test fun announcesTheLongestPiece() {
        val list = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:6\n#EXTINF:2.002000,\nseg00000.ts\n#EXTINF:1.001000,\nseg00001.ts\n"
        val paced = PairedHls.paced(list)
        assertTrue("#EXT-X-TARGETDURATION:3\n" in paced)
        assertEquals(list.replace("DURATION:6", "DURATION:3"), paced)
    }

    @Test fun aListWithoutPiecesIsAskedForAgainSoon() {
        assertTrue("#EXT-X-TARGETDURATION:1" in PairedHls.paced("#EXTM3U\n#EXT-X-TARGETDURATION:6\n"))
    }
}
