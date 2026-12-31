package app.harbor.android

import app.harbor.android.data.Net
import app.harbor.android.data.extensions.SourceKind
import app.harbor.android.data.extensions.SourceKind.*
import app.harbor.android.data.extensions.SourceLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceLinksTest {
    @Test fun `a playlist's link goes to Live TV`() {
        assertEquals(LiveTv, SourceLinks.fromLink("https://example.com/list.m3u"))
        assertEquals(LiveTv, SourceLinks.fromLink("http://example.com:8080/get.php?username=a&password=b&type=m3u_plus"))
        assertEquals(null, SourceLinks.fromLink("https://example.com/get.php?id=1"))
    }

    private fun file(json: String): List<SourceKind> = SourceLinks.fromFile(Net.json.parseToJsonElement(json))

    @Test fun `a link that says what it is needs no look`() {
        assertEquals(Addon, SourceLinks.fromLink("stremio://example.com/manifest.json"))
        assertEquals(Plugins, SourceLinks.fromLink("cloudstreamrepo://raw.example.com/repo.json"))
        assertEquals(Plugins, SourceLinks.fromLink("https://cs.repo/?https://example.com/repo.json"))
        assertEquals(Plugins, SourceLinks.fromLink("megarepo"))
        assertEquals(Mihon, SourceLinks.fromLink("https://example.com/repo/index.min.json"))
        assertEquals(Mihon, SourceLinks.fromLink("tachiyomi://add-repo?url=https%3A%2F%2Fexample.com%2Frepo.json"))
        assertEquals(Novels, SourceLinks.fromLink("https://example.com/novel_index.json"))
        assertEquals(Novels, SourceLinks.fromLink("https://example.com/.dist/plugins.min.json?x=1"))
        assertNull(SourceLinks.fromLink("https://example.com/manifest.json"))
    }

    @Test fun `the address comes out of another app's link`() {
        assertEquals("https://example.com/a/manifest.json", SourceLinks.address(" stremio://example.com/a/manifest.json "))
        assertEquals("https://example.com/repo.json", SourceLinks.address("mihon://add-repo?url=https%3A%2F%2Fexample.com%2Frepo.json"))
        assertEquals("https://example.com/repo.json", SourceLinks.address("example.com/repo.json"))
    }

    @Test fun `half a link isn't looked up`() {
        listOf("", "h", "https", "https://", "https://exa", "stremio", "cloudstreamrepo").forEach { assertFalse(it, SourceLinks.complete(it)) }
        listOf("https://example.com", "http://10.1.1.2:7000/manifest.json", "example.com/x", "megarepo").forEach { assertTrue(it, SourceLinks.complete(it)) }
    }

    @Test fun `a file tells the kind`() {
        assertEquals(listOf(Addon), file("""{"id":"a","resources":["stream"],"types":["movie"]}"""))
        assertEquals(listOf(Plugins), file("""{"name":"r","pluginLists":["https://example.com/plugins.json"]}"""))
        assertEquals(listOf(Plugins), file("""[{"internalName":"A","url":"https://example.com/A.cs3"}]"""))
        assertEquals(listOf(Mihon), file("""[{"name":"A","pkg":"x.y","apk":"a.apk"}]"""))
        assertEquals(listOf(Mihon), file("""{"meta":{"name":"r","signingKeyFingerprint":"00"}}"""))
        assertEquals(listOf(Mihon), file("""{"name":"r","extensionList":{"extensions":[]}}"""))
        assertEquals(listOf(MangayomiManga), file("""[{"id":1,"sourceCodeUrl":"a.js","itemType":0}]"""))
        assertEquals(listOf(Novels), file("""[{"id":1,"sourceCodeUrl":"a.js","itemType":2}]"""))
        assertEquals(listOf(MangayomiManga, Novels), file("""[{"sourceCodeUrl":"a.js","itemType":0},{"sourceCodeUrl":"b.js","itemType":2}]"""))
        // Anime sources alone are nothing Harbor can add.
        assertEquals(emptyList<SourceKind>(), file("""[{"sourceCodeUrl":"a.js","itemType":1}]"""))
        assertEquals(listOf(Novels), file("""[{"id":"a","site":"https://example.com","url":"https://example.com/a.js"}]"""))
        assertEquals(listOf(HarborManga), file("""{"name":"r","plugins":[{"id":"a","name":"A","entry":"a.js"}]}"""))
        assertEquals(listOf(Novels), file("""{"type":"ebook","plugins":[{"id":"a","name":"A","entry":"a.js"}]}"""))
        assertEquals(emptyList<SourceKind>(), file("""{"hello":"there"}"""))
        assertEquals(emptyList<SourceKind>(), file("[]"))
    }

    @Test fun `a folder or project is looked at in its usual files`() {
        assertEquals(listOf("https://example.com/manifest.json"), SourceLinks.places("https://example.com/manifest.json"))
        assertEquals("https://example.com/abc/manifest.json", SourceLinks.places("https://example.com/abc").first())
        assertTrue("https://example.com/abc/index.min.json" in SourceLinks.places("https://example.com/abc/"))
        assertEquals("https://raw.githubusercontent.com/me/repo/main/manifest.json", SourceLinks.places("https://github.com/me/repo").first())
        // Addons may be on plain http, which plugin repositories may not.
        assertEquals("http://10.1.1.2:7000/manifest.json", SourceLinks.places("http://10.1.1.2:7000").first())
    }
}
