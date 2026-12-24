package app.harbor.android.i18n

import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class AwardWordsTest {
    private val words = Json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), File("src/main/assets/i18n/de.json").readText())
    private val phrases = Phrases(words)
    private fun word(text: String): String = words[text.lowercase()] ?: text
    private fun tr(text: String): String = words[text.lowercase()] ?: phrases.find(text, ::word) ?: text

    @Test fun everySpellingOfACategoryFindsItsTranslation() {
        assertEquals(tr("Best Adapted Screenplay"), AwardWords.category("Best Writing, Adapted Screenplay", ::tr))
        assertEquals("Beste Kamera", AwardWords.category("Best Cinematography, Black-and-White", ::tr))
        assertEquals(tr("Best Supporting Actress"), AwardWords.category("Best Actress in a Supporting Role", ::tr))
        assertEquals("Nebendarsteller in einer Dramaserie", AwardWords.category("Outstanding Supporting Actor in a Drama Series", ::tr))
        assertEquals("${tr("Best Actor")} – Filmdrama", AwardWords.category("Best Actor – Motion Picture Drama", ::tr))
    }

    @Test fun aCategoryWithoutATranslationStaysWhole() {
        assertEquals("Best Actor – Puppet Theatre", AwardWords.category("Best Actor – Puppet Theatre", ::tr))
        assertEquals("Prix Odyssée", AwardWords.category("Prix Odyssée", ::tr))
    }

    @Test fun theAwardsLineIsPutIntoWords() {
        assertEquals("6 Oscars · ${tr("177 wins")} · ${tr("299 nominations")}", AwardWords.summary("Won 6 Oscars. 177 wins & 299 nominations total", ::tr))
        assertEquals("${tr("3 Oscar nominations")} · ${tr("12 wins")}", AwardWords.summary("Nominated for 3 Oscars. 12 wins total", ::tr))
        assertEquals("${tr("1 nominations")}", AwardWords.summary("1 nomination", ::tr))
        assertEquals("Something else", AwardWords.summary("Something else", ::tr))
    }
}
