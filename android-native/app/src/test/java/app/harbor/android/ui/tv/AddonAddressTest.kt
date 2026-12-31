package app.harbor.android.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddonAddressTest {
    @Test fun fullLinksAreKept() {
        for (link in listOf("https://a.example/manifest.json", "http://10.0.2.2:7311/manifest.json", "stremio://a.example/manifest.json")) assertEquals(link, addonAddress(" $link "))
    }

    @Test fun theSchemeMayBeLeftOut() {
        assertEquals("https://a.example/manifest.json", addonAddress("a.example/manifest.json"))
        assertEquals("https://a.example:8080/x/manifest.json", addonAddress("a.example:8080/x/manifest.json"))
    }

    @Test fun unfinishedOrOtherTextIsNotAnAddress() {
        for (text in listOf("", "https://", "a", "a.example", "a.example/", "ftp://a.example/manifest.json", "two words.example/x")) assertNull(text, addonAddress(text))
    }
}
