package app.harbor.android.i18n

import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Watch Together's and the relay page's own tables, read on top of the app's. */
class TogetherTablesTest {
    private val gap = Regex("""\{\w+\}""")
    private fun table(folder: String, code: String): Map<String, String> =
        Json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), File("src/main/assets/$folder/$code.json").readText())
    private val codes = UiLanguages.all.map { it.code }.filter { it != "en" }

    @Test fun everyLanguageHasEveryText() {
        val asked = codes.flatMap { table("i18n-together", it).keys }.toSet()
        codes.forEach { code -> assertEquals(code, emptySet<String>(), asked - table("i18n-together", code).keys - table("i18n", code).keys) }
    }

    @Test fun translationsKeepTheirGaps() = codes.forEach { code ->
        table("i18n-together", code).forEach { (key, shown) ->
            assertEquals("$code: $key", key, key.lowercase())
            assertTrue("$code: $key", shown.isNotBlank())
            assertEquals("$code: $key", gap.findAll(key).map { it.value }.toSet(), gap.findAll(shown).map { it.value }.toSet())
        }
    }
}
