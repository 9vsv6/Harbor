package app.harbor.android.i18n

import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TranslationTablesTest {
    private val serializer = MapSerializer(String.serializer(), String.serializer())
    private val gap = Regex("""\{(?:[1-9nhmse]|=?[a-d])\}""")
    private fun table(code: String) = Json.decodeFromString(serializer, File("src/main/assets/i18n/$code.json").readText())
    private fun Phrases.find(text: String) = find(text) { words[it.lowercase()] ?: it }

    @Test fun everyLanguageHasATableWithTheSameTexts() {
        val tables = UiLanguages.all.map { it.code }.filter { it != "en" }.associateWith(::table)
        // Texts of this app that every language must have, whatever Harbor PC's own tables hold.
        val needed = listOf("top match", "more results", "check the spelling, or try fewer words.", "recent searches", "{=a} movies", "search {=a}", "series (one)", "history (watched)", "light (colour)",
            "auto-skip", "save video clip", "clip saved without sound to {path}", "couldn't download this subtitle", "looping {a} – {b}", "save the last {n} seconds", "ends {time}")
        tables.forEach { (code, words) -> needed.forEach { assertTrue("$code: $it", !words[it].isNullOrBlank()) } }
    }

    @Test fun translationsKeepTheGapsOfTheirText() {
        UiLanguages.all.map { it.code }.filter { it != "en" }.forEach { code ->
            table(code).forEach { (key, shown) ->
                assertEquals("$code: $key", key, key.lowercase())
                val asked = gap.findAll(key).map { it.value }.toSet()
                // Arabic says "one season" without the number.
                if (code == "ar" && (key == "{n} season" || key == "{n} episode")) return@forEach
                assertEquals("$code: $key", asked, gap.findAll(shown).map { it.value }.toSet())
            }
        }
    }

    /** Labels in capitals are made from capitals in the app; a table that shouts would shout everywhere. */
    @Test fun noTableShouts() {
        val meant = setOf("baftas", "ep {1}", "avg ★ {1}", "in pmdb", "10 gb", "50 gb", "sub", "they/them", "{1} mb of {2} mb", "{1} mb of {2} gb", "{1} gb of {2} gb")
        UiLanguages.all.map { it.code }.filter { it != "en" }.forEach { code ->
            val loud = table(code).filter { (key, shown) ->
                key !in meant && shown.length > 3 && shown.any { it.isLetter() } && shown.all { !it.isLetter() || it.isUpperCase() } && shown.lowercase() != key
            }
            assertEquals(code, emptyMap<String, String>(), loud)
        }
    }

    @Test fun wordsInAPhraseAreTranslatedAndTitlesAreLeftAlone() {
        val german = Phrases(mapOf("{=a} movies" to "{=a}: Filme", "action" to "Action-Genre", "remove {a}?" to "{a} entfernen?", "{1} winners" to "{1} Gewinner"))
        assertEquals("Action-Genre: Filme", german.find("Action Movies"))
        assertEquals("Dune entfernen?", german.find("Remove Dune?"))
        assertEquals("12 Gewinner", german.find("12 winners"))
        assertNull(german.find("Scary Movies"))
    }

    @Test fun lengthsAndAwardsThatArriveAsDataAreTranslated() {
        val words = table("ar"); val arabic = Phrases(words)
        assertEquals("131 دقيقة", arabic.find("131 min") { words[it.lowercase()] ?: it })
        assertEquals("2س 11د", arabic.find("2h 11m") { words[it.lowercase()] ?: it })
        assertEquals("منذ 1929", arabic.find("since 1929") { words[it.lowercase()] ?: it })
    }
}
