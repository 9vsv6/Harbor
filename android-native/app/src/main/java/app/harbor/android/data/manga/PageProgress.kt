package app.harbor.android.data.manga

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer

/** How much of a manga page has arrived, for the circle the reader shows meanwhile, as in Mihon. */
object PageProgress : Interceptor {
    private class Watched(val flow: MutableStateFlow<Float?> = MutableStateFlow(null), var users: Int = 0)

    private val pages = HashMap<String, Watched>()

    /** From 0 to 1, or null while the size isn't known. Call [forget] when done. */
    fun watch(url: String): StateFlow<Float?> = synchronized(pages) { pages.getOrPut(key(url)) { Watched() }.also { it.users++ }.flow }

    fun forget(url: String) = synchronized(pages) {
        val page = pages[key(url)] ?: return@synchronized
        if (--page.users == 0) pages.remove(key(url))
    }

    /** As OkHttp spells the address. */
    private fun key(url: String) = url.toHttpUrlOrNull()?.toString() ?: url

    override fun intercept(chain: Interceptor.Chain): Response {
        val asked = chain.request().url.toString()
        val response = chain.proceed(chain.request())
        val body = response.body ?: return response
        if (synchronized(pages) { asked !in pages }) return response
        return response.newBuilder().body(Counted(body) { read, total ->
            if (total > 0) synchronized(pages) { pages[asked] }?.flow?.value = (read.toFloat() / total).coerceIn(0f, 1f)
        }).build()
    }

    private class Counted(private val body: ResponseBody, private val onRead: (Long, Long) -> Unit) : ResponseBody() {
        private var read = 0L
        private val counted = object : ForwardingSource(body.source()) {
            override fun read(sink: Buffer, byteCount: Long): Long = super.read(sink, byteCount).also {
                if (it > 0) { read += it; onRead(read, body.contentLength()) }
            }
        }.buffer()

        override fun contentType(): MediaType? = body.contentType()
        override fun contentLength(): Long = body.contentLength()
        override fun source(): BufferedSource = counted
    }
}
