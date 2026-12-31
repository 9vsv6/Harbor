package app.harbor.android.data.manga

import app.harbor.android.data.manga.tachiyomi.ExtensionPages
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

class ExtensionPagesTest {
    /** A client that answers by itself, so nothing goes to the network. */
    private fun answering(code: Int, text: String) = OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("")
            .body((text + chain.request().url.fragment.orEmpty()).toResponseBody()).build()
    }.build()

    private val harbor = answering(200, "scrambled ").let { own ->
        OkHttpClient.Builder().addInterceptor(ExtensionPages).apply { interceptors() += own.interceptors }.build()
    }

    private fun load(url: String) = harbor.newCall(Request.Builder().url(url).build()).execute().use { it.body.string() }

    @Test fun pagesComeThroughTheirExtension() {
        val page = "https://pages.example/1.webp#key"
        assertEquals("scrambled key", load(page))
        ExtensionPages.remember(page, answering(200, "clear "), Request.Builder().url(page).build())
        assertEquals("clear key", load(page))
        assertEquals("scrambled ", load("https://pages.example/2.webp"))
    }

    @Test fun aFailingExtensionLeavesItToHarbor() {
        val page = "https://pages.example/3.webp"
        ExtensionPages.remember(page, answering(403, "no"), Request.Builder().url(page).build())
        assertEquals("scrambled ", load(page))
        val broken = OkHttpClient.Builder().addInterceptor { throw NoClassDefFoundError("missing") }.build()
        ExtensionPages.remember(page, broken, Request.Builder().url(page).build())
        assertEquals("scrambled ", load(page))
    }
}
