package app.harbor.android.ui.manga

import app.harbor.android.data.manga.MangaSource
import app.harbor.android.data.manga.MangaSourceKind
import app.harbor.android.data.manga.suwayomi.SuwayomiSource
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

    @Test fun aServersExtensionsStandInItsPlace() {
        fun its(id: String, name: String, lang: String, nsfw: Boolean = false) = SuwayomiSource(id, name, lang, isNsfw = nsfw)
        val listed = listOf(source("Plus", "en"), MangaSource("a", "Suwayomi", kind = MangaSourceKind.SUWAYOMI, lang = "all"), MangaSource("b", "Attic", kind = MangaSourceKind.SUWAYOMI, lang = "all"))
        val servers = mapOf("a" to listOf(its("0", "Local source", "localsourcelang"), its("7", "Plus", "en"), its("8", "Plus", "ar"), its("9", "Late", "en", nsfw = true)))
        val all = withServerSources(listed, servers, hideAdult = true)
        // One that never answered is still there to pick.
        assertEquals(listOf(listed[0].id, "a/8", "a/7", "a/0", "b"), all.map { it.id })
        assertEquals(listOf(null, "Suwayomi", "Suwayomi", "Suwayomi", null), all.map { it.via })
        assertEquals(5, withServerSources(listed, servers, hideAdult = false).count { it.via != null } + 1)
        // The same extension here and there are two entries, and the server's name finds its own.
        assertEquals(listOf("Plus" to 1, "Plus" to 2, "Local source" to 1, "Attic" to 1), sourceGroups(all, "").map { it.name to it.sources.size })
        assertEquals(listOf("Plus", "Local source"), sourceGroups(all, "suwayomi").map { it.name })
    }
}
