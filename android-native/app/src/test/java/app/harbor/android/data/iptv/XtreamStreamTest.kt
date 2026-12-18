package app.harbor.android.data.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class XtreamStreamTest {
    private fun names(text: String): List<String> {
        val out = ArrayList<String>()
        Xtream.eachObject(text.byteInputStream()) { out += it["name"].toString().trim('"') }
        return out
    }

    @Test fun `reads rows one at a time, past a byte order mark and odd rows`() =
        assertEquals(listOf("One", "Two"), names("\uFEFF \n[{\"name\":\"One\"}, null, 3, {\"name\":\"Two\"}]"))

    @Test fun `an empty answer is no channels`() {
        assertEquals(emptyList<String>(), names("[]"))
        assertEquals(emptyList<String>(), names("{}"))
    }

    @Test fun `a web page or a cut-off list says so`() {
        assertThrows(XtreamAuthError::class.java) { names("<html>expired</html>") }
        assertThrows(IOException::class.java) { names("[{\"name\":\"One\"},{\"na") }
    }
}
