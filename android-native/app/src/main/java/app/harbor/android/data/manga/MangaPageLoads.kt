package app.harbor.android.data.manga

import android.content.Context
import android.graphics.drawable.ColorDrawable
import coil.annotation.ExperimentalCoilApi
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.imageLoader
import coil.intercept.Interceptor
import coil.request.CachePolicy
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * How the reader's pages share the connection, as in Mihon: the page on screen goes first, the next
 * ones follow two at a time, and a page wanted twice (on screen, ahead, by the upscaler) is
 * downloaded once and read from Coil's disk cache after that.
 */
object MangaPageLoads : Interceptor {
    /** What a page is loaded for. */
    enum class Use { SHOWN, NEXT, AHEAD }

    private const val USE = "harbor-manga-page"
    private const val AT_ONCE = 2
    private const val LONGEST_WAIT_MS = 5_000L

    private class Line(val lock: Mutex = Mutex(), var users: Int = 0)

    private val lines = HashMap<String, Line>()
    private val ahead = Semaphore(AT_ONCE)
    private val shownLoading = MutableStateFlow(0)

    fun ImageRequest.Builder.mangaPage(page: MangaPage, use: Use): ImageRequest.Builder = apply {
        data(page.url)
        page.headers?.forEach { (name, value) -> setHeader(name, value) }
        forManga(use)
        // Only the file is wanted: a later page would take memory from the ones being read.
        if (use == Use.AHEAD) {
            memoryCachePolicy(CachePolicy.DISABLED)
            decoderFactory { _, _, _ -> Decoder { DecodeResult(ColorDrawable(), isSampled = false) } }
        }
    }

    fun ImageRequest.Builder.forManga(use: Use): ImageRequest.Builder = setParameter(USE, use, memoryCacheKey = null)

    fun useOf(request: ImageRequest): Use? = request.parameters.value(USE)

    fun useOf(options: coil.request.Options): Use? = options.parameters.value(USE)

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val use = useOf(request) ?: return chain.proceed(request)
        val url = (request.data as? String)?.takeIf { it.startsWith("http") } ?: return chain.proceed(request)
        if (use == Use.SHOWN) {
            shownLoading.update { it + 1 }
            try {
                return alone(url) { chain.proceed(request) }
            } finally {
                shownLoading.update { it - 1 }
            }
        }
        return ahead.withPermit {
            afterShown()
            alone(url) { chain.proceed(request) }
        }
    }

    /**
     * Waits for the pages on screen to load. One that its site never answers for must not hold back
     * the others for good.
     */
    suspend fun afterShown() {
        withTimeoutOrNull(LONGEST_WAIT_MS) { shownLoading.first { it == 0 } }
    }

    /** One load at a time for each address. */
    private suspend fun <T> alone(url: String, load: suspend () -> T): T {
        val line = synchronized(lines) { lines.getOrPut(url) { Line() }.also { it.users++ } }
        try {
            return line.lock.withLock { load() }
        } finally {
            synchronized(lines) { if (--line.users == 0) lines.remove(url) }
        }
    }

    /** Lets go of a page that came out wrong, so the next load asks its site again. */
    @OptIn(ExperimentalCoilApi::class)
    suspend fun forget(context: Context, page: MangaPage) = withContext(Dispatchers.IO) {
        val loader = context.imageLoader
        loader.diskCache?.remove(page.url)
        loader.memoryCache?.let { kept -> kept.keys.filter { it.key == page.url }.forEach(kept::remove) }
    }

    /** Reads the file of an online page with [read], downloading it only when it isn't kept yet. */
    @OptIn(ExperimentalCoilApi::class)
    suspend fun <T> withFile(context: Context, page: MangaPage, read: (File) -> T): T? {
        val loader = context.imageLoader
        val result = loader.execute(ImageRequest.Builder(context).mangaPage(page, Use.AHEAD).build())
        if (result is ErrorResult) throw result.throwable
        val key = (result as? SuccessResult)?.diskCacheKey ?: page.url
        return loader.diskCache?.openSnapshot(key)?.use { read(it.data.toFile()) }
    }
}
