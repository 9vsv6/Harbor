package app.harbor.android.data

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * YouTube (googlevideo) throttles open-ended requests to a crawl (tens of KB/s), so a trailer
 * stalls a few seconds in; requests for a bounded byte range come at full speed. This reads a
 * googlevideo file as a run of bounded requests. Other URLs, and files whose size isn't in the
 * URL (`clen`), pass straight through.
 */
@OptIn(UnstableApi::class)
class YoutubeChunkedDataSource(private val inner: DataSource) : DataSource {
    class Factory(private val upstream: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = YoutubeChunkedDataSource(upstream.createDataSource())
    }

    private var spec: DataSpec? = null
    private var position = 0L
    private var left = 0L
    private var chunked = false

    override fun addTransferListener(transferListener: TransferListener) = inner.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val total = dataSpec.uri.takeIf { it.host.orEmpty().endsWith("googlevideo.com") }
            ?.getQueryParameter("clen")?.toLongOrNull()
        chunked = total != null && dataSpec.position < total
        if (!chunked) return inner.open(dataSpec)
        spec = dataSpec
        position = dataSpec.position
        left = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else total!! - dataSpec.position
        openChunk()
        return left
    }

    private fun openChunk() {
        val base = spec!!
        inner.open(base.subrange(position - base.position, minOf(CHUNK, left)))
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!chunked) return inner.read(buffer, offset, length)
        if (left <= 0) return C.RESULT_END_OF_INPUT
        var n = inner.read(buffer, offset, minOf(length.toLong(), left).toInt())
        if (n == C.RESULT_END_OF_INPUT) {
            inner.close()
            openChunk()
            n = inner.read(buffer, offset, minOf(length.toLong(), left).toInt())
            if (n == C.RESULT_END_OF_INPUT) return n
        }
        position += n
        left -= n
        return n
    }

    override fun getUri(): Uri? = inner.uri

    override fun getResponseHeaders(): Map<String, List<String>> = inner.responseHeaders

    override fun close() {
        spec = null
        inner.close()
    }

    private companion object {
        const val CHUNK = 4L * 1024 * 1024
    }
}
