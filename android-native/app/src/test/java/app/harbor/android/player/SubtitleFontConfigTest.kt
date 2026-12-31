package app.harbor.android.player

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleFontConfigTest {
    @Test fun namesARealTextFaceForEveryStyleAndSkipsClockFonts() {
        val xml = SubtitleFontConfig.xml(File("/data/a&b/fonts"), File("/data/cache"))
        val factory = DocumentBuilderFactory.newInstance().apply { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        val root = factory.newDocumentBuilder().parse(xml.byteInputStream()).documentElement
        val matches = root.getElementsByTagName("match")
        val first = (0 until matches.length).associate { i ->
            val strings = (matches.item(i) as org.w3c.dom.Element).getElementsByTagName("string")
            strings.item(0).textContent to strings.item(1).textContent
        }
        assertEquals("Roboto", first["sans-serif"])
        assertEquals("Noto Serif", first["serif"])
        assertEquals(setOf("sans-serif", "serif", "monospace", "sans-serif-condensed"), first.keys)
        assertTrue(root.getElementsByTagName("dir").item(0).textContent.contains("a&b"))
        assertEquals("*Clock*", root.getElementsByTagName("glob").item(0).textContent)
    }
}
