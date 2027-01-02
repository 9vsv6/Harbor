package app.harbor.android.data.theme

import app.harbor.android.ui.theme.HarborPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ThemeTest {
    private val tokens = ThemePresets.default.tokens.named().entries.joinToString(",") { (k, v) -> "\"--color-$k\":\"$v\"" }
    private fun json(extra: String = "") = """{"name":"Mine","blurb":"b","swatch":["#000000","#111111","#ffffff"],"tokens":{$tokens}$extra}"""

    @Test fun readsEveryWayAColourIsWritten() {
        assertEquals(0xFFFF0000.toInt(), CssColor.parse("#f00"))
        assertEquals(0x80FF0000.toInt(), CssColor.parse("#ff000080"))
        assertEquals(0xFF0A141E.toInt(), CssColor.parse("rgb(10, 20, 30)"))
        assertEquals(0xFF00FF00.toInt(), CssColor.parse("hsl(120 100% 50%)"))
        assertEquals(0xFFFFFFFF.toInt(), CssColor.parse("oklch(1 0 0)"))
        assertNull(CssColor.parse("nope"))
        assertNull(CssColor.parse(null))
    }

    @Test fun readsGradients() {
        val layers = CssGradient.parse("radial-gradient(circle at 20% 10%, #ff0000, transparent 60%), linear-gradient(to right, #000, #fff)")
        assertEquals(2, layers.size)
        assertEquals(90f, (layers[1] as CssGradient.Linear).angle)
        assertTrue((layers[0] as CssGradient.Radial).circle)
        assertTrue(CssGradient.parse("url(x.png)").isEmpty())
    }

    @Test fun aThemeFileComesBackTheSame() {
        val theme = ThemeFiles.parse(json(""","background":{"image":"linear-gradient(#000,#fff)","dim":0.4},"fontPair":"plex","css":"a{}""""))
        assertTrue(theme.isUser)
        assertTrue(theme.hasCode)
        val again = ThemeFiles.parse(ThemeFiles.export(theme))
        assertEquals(theme.tokens, again.tokens)
        assertEquals(theme.background, again.background)
        assertEquals(theme.backgroundDim, again.backgroundDim)
        assertEquals("plex", again.fontPair)
        assertFalse(again.hasCode)
    }

    @Test fun refusesFilesThatArentThemes() {
        for (bad in listOf("", "hello", "{}", "{", """{"name":"x"}""", """{"name":"x","swatch":["#000000","#111111","#ffffff"],"tokens":{}}""")) {
            try { ThemeFiles.parse(bad); fail("took: $bad") } catch (_: ThemeFileException) {}
        }
    }

    @Test fun readsHarborstyleFiles() {
        val lines = ThemePresets.default.tokens.named().entries.joinToString("\n") { (k, v) -> "$k: $v" }
        val theme = ThemeFiles.parse("name: Night\nblurb: dark\nswatch: #000000, #111111, #ffffff\n@tokens\n$lines\n@css\nbody{}\n")
        assertEquals("Night", theme.name)
        assertEquals(ThemePresets.default.tokens, theme.tokens)
        assertTrue(theme.hasCode)
    }

    @Test fun textCanBeReadOnEveryTheme() {
        for (theme in ThemePresets.own + ThemePresets.featured) {
            val p = HarborPalette.of(theme.tokens)
            fun check(what: String, a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color, least: Double) {
                val c = CssColor.contrast(argb(a), argb(b))
                assertTrue("${theme.id}: $what is only %.2f".format(c), c >= least - 0.05)
            }
            check("text", p.ink, p.canvas, 4.5)
            check("muted text", p.inkMuted, p.canvas, 4.5)
            check("quiet text", p.inkSubtle, p.canvas, 4.5)
            check("accent", p.accent, p.canvas, 3.0)
            check("writing on the accent", p.onAccent, p.accent, 3.0)
        }
    }

    private fun argb(c: androidx.compose.ui.graphics.Color) = (c.value shr 32).toLong().toInt()
}
