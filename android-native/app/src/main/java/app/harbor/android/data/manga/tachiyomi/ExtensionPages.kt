package app.harbor.android.data.manga.tachiyomi

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/**
 * Manga pages come through their extension's own HTTP client, as in Mihon: some sites send scrambled
 * or encrypted pictures that only the extension's interceptors can restore. The reader, downloads,
 * saved pages and the upscaler all load pages with Harbor's client, so this stands in front of it.
 */
internal object ExtensionPages : Interceptor {
    private const val KEPT = 3000

    private class Source(val client: OkHttpClient, val request: Request)

    private val pages = object : LinkedHashMap<String, Source>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Source>?) = size > KEPT
    }

    fun remember(url: String, client: OkHttpClient, request: Request) {
        synchronized(pages) { pages[url] = Source(client, request) }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val source = synchronized(pages) { pages[request.url.toString()] } ?: return chain.proceed(request)
        val answer = try {
            source.client.newCall(source.request).execute()
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }
        if (answer?.isSuccessful == true) return answer
        answer?.close()
        if (chain.call().isCanceled()) throw IOException("Canceled")
        // Harbor's own request, with the headers the page came with.
        return chain.proceed(request)
    }
}
