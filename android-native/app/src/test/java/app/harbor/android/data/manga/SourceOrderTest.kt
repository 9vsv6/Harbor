package app.harbor.android.data.manga

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceOrderTest {
    @Test fun everyExtensionIsAskedBeforeAnothersSecondLanguage() {
        val sources = listOf("Plus" to "en", "Plus" to "es", "Plus" to "pt-BR", "Tek" to "ar", "Dex" to "en")
        fun order(language: String) = onePerExtensionFirst(sources, language, { it.first }, { it.second })
        assertEquals(listOf("Plus" to "pt-BR", "Tek" to "ar", "Dex" to "en", "Plus" to "en", "Plus" to "es"), order("pt"))
        assertEquals("Plus" to "en", order("ar").first())
        assertEquals(sources.toSet(), order("fr").toSet())
    }

    @Test fun scriptsRequestsKeepTheirHeadersAndBody() {
        val post = MangayomiRuntime.build("https://site.example/api", buildJsonObject {
            put("method", "POST")
            put("body", "{}")
            putJsonObject("headers") { put("content-type", "application/json"); put("Accept-Encoding", "br"); put("Referer", "https://site.example/") }
        })
        assertEquals("application/json", post.header("Content-Type"))
        assertEquals("https://site.example/", post.header("Referer"))
        assertNull(post.header("Accept-Encoding"))
        assertEquals("{}", Buffer().also { post.body!!.writeTo(it) }.readUtf8())
        assertEquals("GET", MangayomiRuntime.build("https://site.example/", buildJsonObject { }).method)
    }

    @Test fun emojiReachTheScriptAsEscapes() {
        assertEquals("a\\ud83d\\ude00b", app.harbor.android.data.QuickJsSession.escapePairs("a\uD83D\uDE00b"))
        assertEquals("مانجا", app.harbor.android.data.QuickJsSession.escapePairs("مانجا"))
    }
}
