package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PairedStreamTest {
    private val ticket = "0123456789abcdef0123456789abcdef"
    private val hash = "08ada5a7a6183aae1e09d831df6748d566095a10"

    @Test
    fun `the same file is asked for again after the connection dropped`() {
        assertEquals(TorrentEngine.StreamRef(hash, 9), TorrentEngine.pairedFile("http://192.168.1.5:11471/paired-engine/$ticket/$hash/9"))
        assertEquals(TorrentEngine.StreamRef(hash, 0), TorrentEngine.pairedFile("http://192.168.1.5:11471/paired-engine/$ticket/$hash/0?download=1"))
    }

    @Test
    fun `other addresses are left alone`() {
        assertFalse(TorrentEngine.isPairedUrl(null))
        assertNull(TorrentEngine.pairedFile("http://127.0.0.1:11471/stream/$hash/9"))
        assertNull(TorrentEngine.pairedFile("https://example.com/film.mkv"))
        assertNull(TorrentEngine.pairedFile("http://192.168.1.5:11471/paired-engine/$ticket/settings"))
    }
}
