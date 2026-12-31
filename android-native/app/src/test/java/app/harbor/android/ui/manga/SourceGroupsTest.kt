package app.harbor.android.ui.manga

import app.harbor.android.data.manga.MangaSource
import app.harbor.android.data.manga.MangaSourceKind
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceGroupsTest {
    private fun source(name: String, lang: String, kind: MangaSourceKind = MangaSourceKind.TACHIYOMI) = MangaSource("$kind$name$lang", name, kind = kind, lang = lang)

    @Test fun anExtensionIsOneEntryWithItsLanguages() {
        val sources = listOf(source("Plus", "en"), source("Plus", "es"), source("Dex", "ar", MangaSourceKind.PLUGIN), source("Plus", "fr"), source("Dex", "ar"))
        assertEquals(listOf("Plus" to 3, "Dex" to 1, "Dex" to 1), sourceGroups(sources, "").map { it.name to it.sources.size })
        assertEquals(listOf("Plus"), sourceGroups(sources, " plu ").map { it.name })
        // By language, the extension still offers all of its own.
        assertEquals(listOf(3), sourceGroups(sources, "spanish").map { it.sources.size })
        assertEquals(listOf("Plus"), sourceGroups(sources, "français") { if (it == "French") "Français" else it }.map { it.name })
        assertEquals(emptyList<SourceGroup>(), sourceGroups(sources, "zzz"))
    }
}
