package app.harbor.android.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FontHasArabicTest {
    private fun asset(path: String) = listOf("src/main/assets/$path", "app/src/main/assets/$path").map(::File).first { it.exists() }

    @Test
    fun findsArabicLettersOnlyWhereThereAreSome() {
        assertTrue(fontHasArabic(asset("subfonts/NotoSansArabic-Regular.ttf")))
        assertFalse(fontHasArabic(asset("fonts/fraunces.ttf")))
        assertFalse(fontHasArabic(asset("subfonts/OFL.txt")))
        assertFalse(fontHasArabic(File("missing.ttf")))
    }
}
