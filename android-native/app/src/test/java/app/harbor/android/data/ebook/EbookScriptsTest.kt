package app.harbor.android.data.ebook

import app.harbor.android.ui.ebook.matchingExtensions
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EbookScriptsTest {
    private fun store(text: String) = Json.parseToJsonElement(text).jsonArray

    @Test
    fun lnReaderStoreBecomesManifests() {
        val found = EbookScripts.manifests(store("""[{"id":"arnovel","name":"ArNovel","site":"https://a.test/","lang":"‎العربية","version":"2.5.0","url":"https://r.test/ArNovel[madara].js","iconUrl":"https://r.test/icon.png"},{"id":"broken"}]"""))
        val item = found.single()
        assertEquals("lnreader-arnovel", item.str("id"))
        assertEquals("ar", item.str("lang"))
        assertEquals("lnreader", item.str("format"))
        assertEquals("https://r.test/ArNovel%5Bmadara%5D.js", item.str("entry"))
        assertEquals("https://r.test/icon.png", item.str("icon"))
    }

    @Test
    fun mangayomiStoreKeepsJavaScriptNovelsOnly() {
        fun item(id: Int, type: Int, code: Int) = """{"id":$id,"name":"S$id","lang":"en","version":"1","baseUrl":"https://b.test","itemType":$type,"sourceCodeLanguage":$code,"sourceCodeUrl":"https://r.test/$id.js"}"""
        val all = store("[${item(1, 2, 1)},${item(2, 2, 0)},${item(3, 0, 1)}]")
        assertEquals(listOf("mangayomi-1"), EbookScripts.manifests(all).map { it.str("id") })
        assertEquals("https://r.test/main/novel_index.json", EbookScripts.novelStoreBeside("https://r.test/main/index.json", all))
        assertNull(EbookScripts.novelStoreBeside("https://r.test/main/novel_index.json", all))
    }

    @Test
    fun chaptersStartAtTheFirst() {
        fun chapters(vararg numbers: Int?) = numbers.map { n -> buildJsonObject { put("id", "$n"); n?.let { put("chapter", it) } } }
        fun order(list: List<kotlinx.serialization.json.JsonObject>) = list.map { it.str("id") }
        assertEquals(listOf("1", "2", "3"), order(EbookScripts.oldestFirst(chapters(3, 2, 1), "mangayomi")))
        assertEquals(listOf("1", "2", "3"), order(EbookScripts.oldestFirst(chapters(1, 2, 3), "mangayomi")))
        assertEquals(listOf("3", "2", "1"), order(EbookScripts.oldestFirst(chapters(3, 2, 1), "lnreader")))
        // Without numbers or dates of their own, the numbers in the titles decide.
        val titled = listOf("1. Morning", "2. Noon", "3. Night", "News").map { t -> buildJsonObject { put("id", t); put("title", t) } }
        assertEquals(titled, EbookScripts.oldestFirst(titled, "mangayomi"))
    }

    @Test
    fun chapterTextKeepsParagraphsAndPictures() {
        val read = EbookScripts.readable(
            """<div><script>x()</script><p>One <b>bold</b>&nbsp;word</p><p style="display: none">hidden</p><p>Two<br>lines</p><img src="/a.png"><img data-src="b.jpg" src="data:image/svg+xml,x"></div>""",
            "https://s.test/n/1",
        )
        assertEquals("One bold\u00a0word\n\nTwo\nlines", read.text)
        assertEquals(listOf("https://s.test/a.png", "https://s.test/n/b.jpg"), read.images)
        assertEquals("A\n\nB", EbookScripts.readable("A<br>B", "").text)
    }

    @Test
    fun longStoresListTheAppsLanguageFirst() {
        fun item(name: String, lang: String) = buildJsonObject { put("id", name); put("name", name); put("lang", lang) }
        val items = listOf(item("Fr", "fr"), item("Beta", "en"), item("Alpha", "en"), item("Ar", "ar"))
        assertEquals(listOf("Ar", "Alpha", "Beta", "Fr"), matchingExtensions(items, "", "any", "ar").map { it.str("name") })
        assertEquals(listOf("Fr"), matchingExtensions(items, "french", "any", "ar").map { it.str("name") })
        assertEquals(listOf("Alpha"), matchingExtensions(items, "alp", "en", "ar").map { it.str("name") })
    }
}
