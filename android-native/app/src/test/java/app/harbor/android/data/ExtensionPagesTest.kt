package app.harbor.android.data

import app.harbor.android.data.manga.tachiyomi.ExtensionPages
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class ExtensionPagesTest {
    /** Answers with the address it was asked for, without a network. */
    private val site = OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(chain.request().url.encodedPath.toResponseBody()).build()
    }.build()
    private val harbor = OkHttpClient.Builder().addInterceptor(ExtensionPages).eventListener(ExtensionPages.cancelling).build()

    private fun load(url: String) = harbor.newCall(Request.Builder().url(url).build()).execute().use { it.body!!.string() }

    @Test fun `a page's picture is looked up when the page is loaded, once`() {
        var asked = 0
        val urls = (1..3).map { n ->
            ExtensionPages.later("source|chapter|$n", site) { asked++; Request.Builder().url("https://site.test/$n.jpg").build() }
        }
        assertEquals(0, asked)
        assertEquals(3, urls.toSet().size)
        assertEquals("/2.jpg", load(urls[1]))
        assertEquals("/2.jpg", load(urls[1]))
        assertEquals(1, asked)
    }

    @Test fun `an address that ran out is looked up again`() {
        var asked = 0
        val expiring = OkHttpClient.Builder().addInterceptor { chain ->
            val gone = chain.request().url.encodedPath == "/1"
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (gone) 403 else 200).message("")
                .body("page".toResponseBody()).build()
        }.build()
        val url = ExtensionPages.later("source|chapter|expiring", expiring) { asked++; Request.Builder().url("https://site.test/$asked").build() }
        assertThrows(IOException::class.java) { load(url) }
        assertEquals("page", load(url))
        assertEquals(2, asked)
    }

    @Test fun `cancelling a page ends the extension's request too`() {
        val started = java.util.concurrent.CountDownLatch(1)
        val ended = java.util.concurrent.CountDownLatch(1)
        val slow = OkHttpClient.Builder().addInterceptor { chain ->
            started.countDown()
            repeat(200) { if (chain.call().isCanceled()) { ended.countDown(); throw IOException("Canceled") }; Thread.sleep(10) }
            throw IOException("never cancelled")
        }.build()
        val url = ExtensionPages.later("source|chapter|slow", slow) { Request.Builder().url("https://site.test/slow").build() }
        val call = harbor.newCall(Request.Builder().url(url).build())
        val loading = Thread { runCatching { call.execute() } }.apply { start() }
        started.await()
        call.cancel()
        assertEquals(true, ended.await(2, java.util.concurrent.TimeUnit.SECONDS))
        loading.join()
    }

    @Test fun `a page keeps its address between launches`() {
        val again = { ExtensionPages.later("source|chapter|9", site) { error("not asked") } }
        assertEquals(again(), again())
    }

    @Test fun `a page without a picture fails, and is looked up again next time`() {
        var found = false
        val url = ExtensionPages.later("source|chapter|lost", site) {
            if (!found) throw IOException("no picture")
            Request.Builder().url("https://site.test/found.jpg").build()
        }
        assertThrows(IOException::class.java) { load(url) }
        found = true
        assertEquals("/found.jpg", load(url))
    }
}
