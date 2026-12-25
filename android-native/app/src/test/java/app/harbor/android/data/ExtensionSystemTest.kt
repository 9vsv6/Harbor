package app.harbor.android.data

import app.harbor.android.data.extensions.ExtensionNet
import app.harbor.android.data.extensions.ExtensionSetting
import app.harbor.android.data.extensions.ExtensionSetting.Kind
import app.harbor.android.data.extensions.ScriptSettings
import app.harbor.android.data.extensions.siteSetting
import app.harbor.android.data.manga.cloudflare.MangaCloudflare
import app.harbor.android.data.manga.isNewerVersion
import app.harbor.android.data.manga.whyFailed
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionSystemTest {
    @After fun reset() { ExtensionNet.setLink("https://old.example", null); ExtensionNet.setUserAgent("") }

    @Test fun aTypedAddressIsMadeWhole() {
        assertEquals("https://new.example", ExtensionNet.addressOf(" new.example/some/page?x=1 "))
        assertEquals("http://192.168.1.5:8080", ExtensionNet.addressOf("http://192.168.1.5:8080/"))
        for (bad in listOf("", "hello", "two words.com", "ftp://a.b")) assertNull(bad, ExtensionNet.addressOf(bad))
    }

    @Test fun aMovedSiteTakesItsRequestsAlong() {
        ExtensionNet.setLink("https://www.old.example/", "new.example")
        assertEquals("https://new.example/title/1?p=2", ExtensionNet.moved("https://old.example/title/1?p=2"))
        assertEquals("https://new.example", ExtensionNet.moved("https://www.old.example"))
        assertEquals("https://cdn.old.example/a.png", ExtensionNet.moved("https://cdn.old.example/a.png"))
        assertEquals("https://api.new.example/v1", ExtensionNet.besideMoved("https://api.old.example/v1".toHttpUrl()).toString())
        assertNull(ExtensionNet.besideMoved("https://api.other.example/v1".toHttpUrl()))
        assertEquals("not a link", ExtensionNet.moved("not a link"))
        ExtensionNet.setLink("https://old.example", "https://old.example/")
        assertNull(ExtensionNet.linkFor("https://old.example"))
    }

    @Test fun anAgentThatCannotBeSentIsRefused() {
        assertTrue(ExtensionNet.usableAgent("Mozilla/5.0 (X11)"))
        assertFalse(ExtensionNet.usableAgent("Mozilla/5.0\nCookie: a=b"))
        assertFalse(ExtensionNet.usableAgent("متصفح جديد جدا"))
    }

    private fun row(key: String, kind: Kind, title: String, text: String = "", options: List<Pair<String, String>> = emptyList()) = ExtensionSetting(key, kind, title, text = text, options = options)

    @Test fun anExtensionsOwnAddressSettingIsFound() {
        val mirrors = row("pref_3", Kind.Choice, "Which one", options = listOf("0" to "https://a.example", "1" to "https://b.example/"))
        assertEquals(mirrors, siteSetting(listOf(row("q", Kind.Choice, "Quality", options = listOf("1" to "High", "2" to "Low")), mirrors)))
        val typed = row("overrideBaseUrl_v1.4", Kind.Text, "Edit source URL")
        assertEquals(typed, siteSetting(listOf(row("user", Kind.Text, "User name"), typed)))
        assertNull(siteSetting(listOf(row("user", Kind.Text, "User name"), row("domain_note", Kind.Toggle, "Domain"))))
    }

    @Test fun scriptSettingsStartAtTheirDefaults() {
        val schema = Net.json.parseToJsonElement("""[{"key":"hd","type":"toggle","defaultValue":true},{"key":"site","type":"select","options":[{"value":"a","label":"A"}]},{"key":"kinds","type":"multi","defaultValue":["x"],"options":[{"value":"x","label":"X"},{"value":"y","label":"Y"}]}]""").jsonArray
        var values = ScriptSettings.withDefaults(schema, mapOf("hd" to JsonPrimitive(false)))
        assertEquals(JsonPrimitive(false), values["hd"])
        assertEquals(JsonPrimitive("a"), values["site"])
        val rows = ScriptSettings.rows(schema, values) { key, value -> values = values + (key to value) }
        assertEquals(setOf("x"), rows[2].chosen)
        assertNull(rows[2].reset)
        rows[2].change(setOf("x", "y"))
        assertEquals(2, (values["kinds"] as JsonArray).size)
    }

    @Test fun versionsCompareByNumber() {
        assertTrue(isNewerVersion("0.10.0", "0.9.9"))
        assertFalse(isNewerVersion("1.0", "1.0"))
        assertFalse(isNewerVersion("0.2.1", "0.2.10"))
    }

    @Test fun failuresSayWhatHappened() {
        assertTrue(whyFailed(java.net.UnknownHostException("x")).contains("can't be found"))
        assertTrue(whyFailed(IllegalStateException("HTTP error 403")).contains("blocking"))
        assertTrue(whyFailed(java.io.IOException("a.example needs a Cloudflare check")).contains("blocking"))
        assertTrue(whyFailed(RuntimeException(java.net.SocketTimeoutException())).contains("too long"))
        assertNotNull(whyFailed(NoClassDefFoundError("a/B")))
    }

    @Test fun onlyRealChecksCountAsCloudflare() {
        assertTrue(MangaCloudflare.isChallenge(200, mapOf("cf-mitigated" to "challenge"), ""))
        assertTrue(MangaCloudflare.isChallenge(403, mapOf("server" to "cloudflare"), "<title>Just a moment...</title>"))
        assertFalse(MangaCloudflare.isChallenge(403, mapOf("server" to "nginx"), "Just a moment..."))
        assertFalse(MangaCloudflare.isChallenge(200, mapOf("server" to "cloudflare"), "Just a moment..."))
    }
}
