package app.harbor.android.data.manga

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PageProgressTest {
    private val bytes = ByteArray(100_000) { it.toByte() }
    private val client = OkHttpClient.Builder().addInterceptor(PageProgress).addInterceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(bytes.toResponseBody()).build()
    }.build()

    private fun get(url: String) = client.newCall(Request.Builder().url(url).build()).execute()

    @Test fun tellsHowMuchOfAWatchedPageIsHere() {
        // OkHttp writes the space and the host its own way.
        val url = "https://Pages.test/a b.jpg"
        val progress = PageProgress.watch(url)
        assertNull(progress.value)
        get(url).use { page ->
            val source = page.body!!.source()
            val first = source.readByteArray(50_000)
            val half = progress.value!!
            assertEquals(true, half >= 0.5f && half < 1f)
            assertArrayEquals(bytes, first + source.readByteArray())
        }
        assertEquals(1f, progress.value)
        PageProgress.forget(url)
    }

    @Test fun isForgottenWithItsLastUser() {
        val url = "https://pages.test/1.jpg"
        val first = PageProgress.watch(url)
        assertSame(first, PageProgress.watch(url))
        PageProgress.forget(url)
        assertSame(first, PageProgress.watch(url))
        repeat(2) { PageProgress.forget(url) }
        assertNotSame(first, PageProgress.watch(url))
        PageProgress.forget(url)
    }

    @Test fun leavesOtherPicturesAlone() {
        get("https://pages.test/poster.jpg").use { assertArrayEquals(bytes, it.body!!.bytes()) }
    }
}
