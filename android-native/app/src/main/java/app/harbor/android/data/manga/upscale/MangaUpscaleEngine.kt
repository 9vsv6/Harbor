// Mirrors PC src/lib/manga/upscale/model.ts, best.ts, eligibility.ts, chapter-model-plan.ts,
// worker-engine.ts, page-cache.ts, export-page.ts, events.ts, and index.ts.
// Runs Waifu2x Fast 2x and MangaJaNai V1 ONNX models via ONNX Runtime for Android on the CPU.
package app.harbor.android.data.manga.upscale

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import app.harbor.android.data.Net
import app.harbor.android.data.manga.MangaPage
import app.harbor.android.data.manga.MangaPageLoads
import app.harbor.android.data.Net.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class UpscaleQuality(val id: String, val label: String) {
    FAST("fast", "Fast"),
    BEST("best", "MangaJaNai"),
}

enum class RequestedUpscaleQuality(val id: String, val label: String) {
    ADAPTIVE("adaptive", "Adaptive"),
    FAST("fast", "Fast"),
    BEST("best", "Best"),
}

data class EnhancedPageResult(
    val file: File,
    val quality: UpscaleQuality,
)

/** Mirrors PC src/lib/manga/upscale/model.ts */
object MangaUpscaleModels {
    const val FAST_ID = "waifu2x-upconv7-2x"
    const val FAST_NAME = "Fast 2x"
    const val FAST_URL = "https://huggingface.co/lookx2/waifu2x_upconv7/resolve/main/waifu2x_upconv7_anime_noise1_2x.onnx"
    const val FAST_BYTES = 2_212_306L
    const val FAST_SHA256 = "17194ab8e06454fab7271fd29700023bb56252643dbfe6879178c22fd0ebe8fc"

    const val BEST_MODEL_BYTES = 67_191_396L
    val BEST_EPOCHS: Map<Int, Int> = mapOf(
        1200 to 70,
        1300 to 75,
        1400 to 70,
        1500 to 90,
        1600 to 90,
        1920 to 70,
        2048 to 95,
    )
    val BEST_HEIGHTS: List<Int> = BEST_EPOCHS.keys.sorted()

    fun bestModelUrl(height: Int): String {
        val h = nearestBestHeight(height)
        val epoch = BEST_EPOCHS[h] ?: 90
        return "https://huggingface.co/haesslerian/MangaJaNai_V1_ONNX/resolve/main/2x_MangaJaNai_${h}p_V1_ESRGAN_${epoch}k.onnx"
    }

    fun nearestBestHeight(height: Int): Int {
        var best = BEST_HEIGHTS.first()
        for (candidate in BEST_HEIGHTS) {
            if (abs(candidate - height) < abs(best - height)) best = candidate
        }
        return best
    }
}

/** Mirrors PC src/lib/manga/upscale/eligibility.ts */
object UpscaleEligibility {
    const val MAX_PAGE_PIXELS = 1_200_000L
    const val MAX_GPU_PAGE_PIXELS = 9_000_000L
    /** Android refuses to draw a picture over 100 MB. Height is no limit: tall pages are drawn in slices. */
    private const val MAX_DRAWN_PIXELS = 25_000_000L

    /** Whether the page still fits what Android can draw once it is twice the size. */
    fun fitsWhenDoubled(width: Int, height: Int): Boolean = width.toLong() * height * 4 <= MAX_DRAWN_PIXELS

    const val MIN_STRETCH = 1.05f
    const val MIN_PAGE_WIDTH = 200

    fun shouldUpscale(
        naturalWidth: Int,
        naturalHeight: Int,
        renderedWidth: Int,
        density: Float,
        maxPixels: Long = MAX_GPU_PAGE_PIXELS,
    ): Boolean {
        if (naturalWidth < MIN_PAGE_WIDTH || naturalHeight <= 0 || renderedWidth <= 0) return false
        if (naturalWidth.toLong() * naturalHeight.toLong() > maxPixels) return false
        return naturalWidth * MIN_STRETCH <= renderedWidth * min(density, 2f)
    }
}

/** Mirrors PC src/lib/manga/upscale/chapter-model-plan.ts */
class ChapterModelPlans {
    private val plans = LinkedHashMap<String, Int>()
    private var active: String? = null
    private var fallback: Int? = null

    @Synchronized
    fun activate(key: String) {
        active = key
        fallback = null
    }

    @Synchronized
    fun remember(key: String, height: Int): Int {
        val chosen = plans[key] ?: height
        plans.remove(key)
        plans[key] = chosen
        while (plans.size > 32) {
            val oldest = plans.keys.firstOrNull() ?: break
            plans.remove(oldest)
        }
        return chosen
    }

    @Synchronized
    fun height(pageHeight: Int, key: String? = active): Int {
        val h = MangaUpscaleModels.nearestBestHeight(pageHeight)
        if (key != null) return remember(key, h)
        val cur = fallback ?: h
        fallback = cur
        return cur
    }

    @Synchronized
    fun preferred(): Int? = if (active == null) fallback else plans[active]
}

data class ModelDownloadProgress(
    val key: String, // "fast" or "best:<height>"
    val progress: Float,
)

data class UpscaleModelStatus(
    val fastInstalled: Boolean = false,
    val bestHeights: List<Int> = emptyList(),
    val providerLabel: String = "ONNX Runtime",
    val pageCacheBytes: Long = 0L,
) {
    val bestBytes: Long get() = bestHeights.size * MangaUpscaleModels.BEST_MODEL_BYTES
}

object MangaUpscaleEngine {
    private const val TAG = "MangaUpscaleEngine"

    private lateinit var appContext: Context
    private lateinit var modelsDir: File
    private lateinit var fastPagesDir: File
    private lateinit var bestPagesDir: File

    private val inferenceMutex = Mutex()
    private val chapterPlans = ChapterModelPlans()

    private var ortEnv: OrtEnvironment? = null
    private var activeSession: OrtSession? = null
    private var activeModelKey: String? = null
    private const val PROVIDER = "CPU"

    private val readersAtWork = java.util.concurrent.atomic.AtomicInteger()
    val readerForegroundActive: Boolean get() = readersAtWork.get() > 0

    /** Counted, since turning a page starts the next work before the last has quite ended. */
    suspend fun <T> whileReading(work: suspend () -> T): T {
        readersAtWork.incrementAndGet()
        try {
            return work()
        } finally {
            readersAtWork.decrementAndGet()
        }
    }

    @Volatile
    var lastPageHeight: Int = 0
        private set

    private val _status = MutableStateFlow(UpscaleModelStatus())
    val status: StateFlow<UpscaleModelStatus> = _status.asStateFlow()

    private val _downloads = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloads: StateFlow<Map<String, Float>> = _downloads.asStateFlow()

    private val _pageCached = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val pageCached: SharedFlow<String> = _pageCached.asSharedFlow()

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        modelsDir = File(appContext.filesDir, "manga_upscale_models").apply { mkdirs() }
        fastPagesDir = File(appContext.filesDir, "manga_upscale_pages/fast").apply { mkdirs() }
        bestPagesDir = File(appContext.filesDir, "manga_upscale_pages/best").apply { mkdirs() }
        refreshStatus()
    }

    fun noteMangaPageHeight(height: Int) {
        if (height > 0) lastPageHeight = height
    }

    fun preferredBestHeight(): Int =
        chapterPlans.preferred() ?: MangaUpscaleModels.nearestBestHeight(if (lastPageHeight > 0) lastPageHeight else 1600)

    fun activateChapter(chapterKey: String) = chapterPlans.activate(chapterKey)

    fun chapterBestHeight(pageHeight: Int, pageKey: String? = null): Int {
        val split = pageKey?.lastIndexOf(':') ?: -1
        val chapterKey = if (split > 0) pageKey!!.substring(0, split) else null
        return chapterPlans.height(pageHeight, chapterKey)
    }

    private fun fastModelFile(): File = File(modelsDir, "waifu2x_upconv7_2x.onnx")
    private fun bestModelFile(height: Int): File = File(modelsDir, "mangajanai_${MangaUpscaleModels.nearestBestHeight(height)}p.onnx")

    fun isFastInstalled(): Boolean = ::modelsDir.isInitialized && fastModelFile().let { it.exists() && it.length() > 100_000L }
    fun isBestInstalled(height: Int): Boolean = ::modelsDir.isInitialized && bestModelFile(height).let { it.exists() && it.length() > 1_000_000L }

    fun refreshStatus() {
        if (!::modelsDir.isInitialized) return
        val heights = MangaUpscaleModels.BEST_HEIGHTS.filter { isBestInstalled(it) }
        val cacheBytes = dirSize(fastPagesDir) + dirSize(bestPagesDir)
        _status.value = UpscaleModelStatus(
            fastInstalled = isFastInstalled(),
            bestHeights = heights,
            providerLabel = PROVIDER,
            pageCacheBytes = cacheBytes,
        )
    }

    private fun dirSize(d: File): Long = d.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L

    // ---- Model downloads (on-demand into app storage, never bundled in APK) ----

    suspend fun downloadFastModel(): Result<Unit> = downloadModel(
        dlKey = "fast",
        url = MangaUpscaleModels.FAST_URL,
        target = fastModelFile(),
        expectedBytes = MangaUpscaleModels.FAST_BYTES,
        expectedSha256 = MangaUpscaleModels.FAST_SHA256,
    )

    suspend fun downloadBestModel(height: Int): Result<Unit> {
        val h = MangaUpscaleModels.nearestBestHeight(height)
        return downloadModel(
            dlKey = "best:$h",
            url = MangaUpscaleModels.bestModelUrl(h),
            target = bestModelFile(h),
            expectedBytes = MangaUpscaleModels.BEST_MODEL_BYTES,
            expectedSha256 = null,
        )
    }

    private suspend fun downloadModel(
        dlKey: String,
        url: String,
        target: File,
        expectedBytes: Long,
        expectedSha256: String?,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (_downloads.value.containsKey(dlKey)) return@withContext Result.success(Unit)
        _downloads.value = _downloads.value + (dlKey to 0f)
        val tmp = File(target.parentFile, "${target.name}.part")
        runCatching {
            val req = Request.Builder().url(url).header("User-Agent", Net.USER_AGENT).build()
            Net.client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw java.io.IOException("Model download failed (HTTP ${resp.code})")
                val body = resp.body ?: throw java.io.IOException("Empty model response")
                val total = body.contentLength().takeIf { it > 0L } ?: expectedBytes
                val digest = if (expectedSha256 != null) MessageDigest.getInstance("SHA-256") else null
                body.byteStream().use { input ->
                    tmp.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastShown = 0f
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            output.write(buf, 0, read)
                            digest?.update(buf, 0, read)
                            done += read
                            val frac = (done.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                            if (frac - lastShown >= 0.02f) {
                                lastShown = frac
                                _downloads.value = _downloads.value + (dlKey to frac)
                            }
                        }
                        if (expectedBytes > 0L && done != expectedBytes) {
                            throw java.io.IOException("Model download incomplete ($done/$expectedBytes bytes)")
                        }
                    }
                }
                if (digest != null && expectedSha256 != null) {
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actual.equals(expectedSha256, ignoreCase = true)) {
                        throw java.io.IOException("Model SHA-256 mismatch")
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) throw java.io.IOException("Could not save model file")
            refreshStatus()
        }.onFailure {
            tmp.delete()
            Log.w(TAG, "Model download failed ($dlKey): ${it.message}")
        }.also {
            _downloads.value = _downloads.value - dlKey
        }
    }

    fun removeFastModel() {
        releaseSessionIf("fast")
        fastModelFile().delete()
        refreshStatus()
    }

    fun removeBestModel(height: Int) {
        val h = MangaUpscaleModels.nearestBestHeight(height)
        releaseSessionIf("best:$h")
        bestModelFile(h).delete()
        refreshStatus()
    }

    fun removeAllBestModels() {
        releaseSession()
        MangaUpscaleModels.BEST_HEIGHTS.forEach { bestModelFile(it).delete() }
        refreshStatus()
    }

    // ---- Disk Page Cache (stable key: mangaId:chapterId:pageIndex) ----

    private fun pageFile(quality: UpscaleQuality, key: String): File {
        val dir = if (quality == UpscaleQuality.BEST) bestPagesDir else fastPagesDir
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(32)
        return File(dir, "$hash.png")
    }

    fun cachedPageFile(key: String, preferred: UpscaleQuality): File? {
        if (!::fastPagesDir.isInitialized) return null
        if (preferred == UpscaleQuality.BEST) {
            pageFile(UpscaleQuality.BEST, key).takeIf { it.exists() && it.length() > 0L }?.let { return it }
        }
        return pageFile(UpscaleQuality.FAST, key).takeIf { it.exists() && it.length() > 0L }
    }

    fun cachedPageExact(key: String, quality: UpscaleQuality): File? {
        if (!::fastPagesDir.isInitialized) return null
        return pageFile(quality, key).takeIf { it.exists() && it.length() > 0L }
    }

    fun clearPageCache() {
        if (!::fastPagesDir.isInitialized) return
        fastPagesDir.listFiles()?.forEach { it.delete() }
        bestPagesDir.listFiles()?.forEach { it.delete() }
        refreshStatus()
    }

    // ---- Page type (PC page-color.ts): only black and white screentone pages use MangaJaNai ----

    fun isColorBitmap(bitmap: Bitmap): Boolean {
        if (bitmap.width <= 0 || bitmap.height <= 0) return false
        val sample = Bitmap.createScaledBitmap(bitmap, 128, 128, true)
        val px = IntArray(128 * 128)
        sample.getPixels(px, 0, 128, 0, 0, 128, 128)
        if (sample !== bitmap) sample.recycle()
        return MangaPageTone.hasPageChroma(px)
    }

    /** Color, smooth gray shading (Fast keeps it smooth), or screentone black and white (Best). */
    fun classifyPage(bitmap: Bitmap): MangaPageType {
        if (isColorBitmap(bitmap)) return MangaPageType.COLOR
        val tile = MangaPageTone.TILE
        val grid = MangaPageTone.GRID
        if (bitmap.width < tile || bitmap.height < tile) return MangaPageType.MONO
        val size = tile * grid
        val px = IntArray(size * size)
        val patch = IntArray(tile * tile)
        for (gy in 0 until grid) for (gx in 0 until grid) {
            val sx = Math.round((bitmap.width - tile) * gx / (grid - 1f))
            val sy = Math.round((bitmap.height - tile) * gy / (grid - 1f))
            bitmap.getPixels(patch, 0, tile, sx, sy, tile, tile)
            for (row in 0 until tile) System.arraycopy(patch, row * tile, px, (gy * tile + row) * size + gx * tile, tile)
        }
        return if (MangaPageTone.hasSmoothMonochromeShading(px, size, size)) MangaPageType.SMOOTH else MangaPageType.MONO
    }

    // ---- ONNX Session lifecycle ----

    private fun releaseSessionIf(key: String) {
        if (activeModelKey == key) releaseSession()
    }

    fun releaseSession() {
        runCatching { activeSession?.close() }
        activeSession = null
        activeModelKey = null
    }

    private fun ensureSession(modelFile: File, key: String): Pair<OrtEnvironment, OrtSession> {
        val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
        val existing = activeSession
        if (existing != null && activeModelKey == key) return env to existing
        releaseSession()

        // Not NNAPI: it can't take these models (their input size is open), and Android has retired it.
        val opts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(max(2, Runtime.getRuntime().availableProcessors() / 2))
            // Tiles differ in size, and ONNX would hold on to memory for each size it has seen.
            setCPUArenaAllocator(false)
            setMemoryPatternOptimization(false)
            // Arm's SME code has crashed on chips with only part of SME.
            addConfigEntry("mlas.disable_kleidiai", "1")
        }
        val session = env.createSession(modelFile.absolutePath, opts)
        activeSession = session
        activeModelKey = key
        refreshStatus()
        return env to session
    }

    // ---- Tiled ONNX 2x Upscaling (mirrors PC worker-engine.ts) ----

    private fun upscaleTiled(
        source: Bitmap,
        quality: UpscaleQuality,
        modelFile: File,
        modelKey: String,
        isValid: () -> Boolean,
    ): Bitmap {
        val (env, session) = ensureSession(modelFile, modelKey)
        val inputName = session.inputNames.first()
        // Fast at half of PC's 512: the same picture, with about a fifth of the memory.
        val tile = if (quality == UpscaleQuality.FAST) 256 else 384
        val overlap = if (quality == UpscaleQuality.FAST) 24 else 48
        val scale = 2

        val width = source.width
        val height = source.height
        val output = Bitmap.createBitmap(width * scale, height * scale, Bitmap.Config.ARGB_8888)
        val outCanvas = Canvas(output)

        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                if (!isValid()) {
                    output.recycle()
                    throw IllegalStateException("Upscale cancelled")
                }
                val left = max(0, x - overlap)
                val top = max(0, y - overlap)
                val right = min(width, x + tile + overlap)
                val bottom = min(height, y + tile + overlap)
                val tileW = right - left
                val tileH = bottom - top
                val padW = (scale - (tileW % scale)) % scale
                val padH = (scale - (tileH % scale)) % scale
                val paddedW = tileW + padW
                val paddedH = tileH + padH

                val tileBmp = Bitmap.createBitmap(paddedW, paddedH, Bitmap.Config.ARGB_8888)
                val tileCanvas = Canvas(tileBmp)
                tileCanvas.drawBitmap(source, Rect(left, top, right, bottom), Rect(0, 0, tileW, tileH), null)
                if (padW > 0) {
                    tileCanvas.drawBitmap(tileBmp, Rect(tileW - 1, 0, tileW, tileH), Rect(tileW, 0, paddedW, tileH), null)
                }
                if (padH > 0) {
                    tileCanvas.drawBitmap(tileBmp, Rect(0, tileH - 1, paddedW, tileH), Rect(0, tileH, paddedW, paddedH), null)
                }

                val plane = paddedW * paddedH
                val px = IntArray(plane)
                tileBmp.getPixels(px, 0, paddedW, 0, 0, paddedW, paddedH)
                tileBmp.recycle()

                val inputArr = FloatArray(3 * plane)
                for (i in 0 until plane) {
                    val c = px[i]
                    inputArr[i] = Color.red(c) / 255f
                    inputArr[plane + i] = Color.green(c) / 255f
                    inputArr[2 * plane + i] = Color.blue(c) / 255f
                }

                val outTileBmp = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(inputArr),
                    longArrayOf(1L, 3L, paddedH.toLong(), paddedW.toLong()),
                ).use { tensor ->
                    session.run(mapOf(inputName to tensor)).use { results ->
                        val outTensor = results.get(0) as OnnxTensor
                        val outVals = outTensor.floatBuffer
                        val outW = paddedW * scale
                        val outH = paddedH * scale
                        val outPlane = outW * outH
                        val outPx = IntArray(outPlane)
                        for (i in 0 until outPlane) {
                            val r = (outVals.get(i) * 255f).toInt().coerceIn(0, 255)
                            val g = (outVals.get(outPlane + i) * 255f).toInt().coerceIn(0, 255)
                            val b = (outVals.get(2 * outPlane + i) * 255f).toInt().coerceIn(0, 255)
                            outPx[i] = Color.rgb(r, g, b)
                        }
                        if (quality == UpscaleQuality.BEST) MangaPageTone.preserveBestTone(px, outPx, paddedW, paddedH)
                        Bitmap.createBitmap(outPx, outW, outH, Bitmap.Config.ARGB_8888)
                    }
                }

                val cropX = (x - left) * scale
                val cropY = (y - top) * scale
                val cropW = min(tile, width - x) * scale
                val cropH = min(tile, height - y) * scale
                outCanvas.drawBitmap(
                    outTileBmp,
                    Rect(cropX, cropY, cropX + cropW, cropY + cropH),
                    Rect(x * scale, y * scale, x * scale + cropW, y * scale + cropH),
                    null,
                )
                outTileBmp.recycle()
                x += tile
            }
            y += tile
        }
        return output
    }

    // ---- High-level Page Enhancement (mirrors PC export-page.ts) ----

    suspend fun loadSourceBitmap(url: String, headers: Map<String, String>? = null): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                when {
                    url.startsWith("file://") -> {
                        val path = Uri.parse(url).path ?: return@runCatching null
                        BitmapFactory.decodeFile(path)
                    }
                    url.startsWith("content://") -> {
                        appContext.contentResolver.openInputStream(Uri.parse(url))?.use { BitmapFactory.decodeStream(it) }
                    }
                    File(url).exists() -> BitmapFactory.decodeFile(url)
                    else -> {
                        val page = MangaPage(url, mapOf("User-Agent" to Net.USER_AGENT) + headers.orEmpty())
                        MangaPageLoads.withFile(appContext, page) { BitmapFactory.decodeFile(it.path) }
                    }
                }
            }.getOrNull()
        }

    /** Under its own name only once it is whole: a page cut short by the app closing would stay broken. */
    private fun savePage(page: Bitmap, file: File) {
        val part = File(file.path + ".part")
        try {
            part.outputStream().use { check(page.compress(Bitmap.CompressFormat.PNG, 100, it)) { "The page could not be saved" } }
            check(part.renameTo(file)) { "The page could not be saved" }
        } finally {
            page.recycle()
            part.delete()
        }
    }

    suspend fun enhancePage(
        key: String,
        url: String,
        headers: Map<String, String>? = null,
        quality: RequestedUpscaleQuality,
        autoDownload: Boolean,
        onModel: ((UpscaleQuality) -> Unit)? = null,
        isValid: () -> Boolean = { true },
    ): EnhancedPageResult = withContext(Dispatchers.IO) {
        check(isValid()) { "Page is no longer available" }
        if (quality != RequestedUpscaleQuality.FAST) {
            cachedPageExact(key, UpscaleQuality.BEST)?.let {
                onModel?.invoke(UpscaleQuality.BEST)
                return@withContext EnhancedPageResult(it, UpscaleQuality.BEST)
            }
        } else {
            cachedPageExact(key, UpscaleQuality.FAST)?.let {
                onModel?.invoke(UpscaleQuality.FAST)
                return@withContext EnhancedPageResult(it, UpscaleQuality.FAST)
            }
        }

        val bitmap = loadSourceBitmap(url, headers) ?: throw IllegalStateException("Original page is no longer available")
        try {
            if (!UpscaleEligibility.fitsWhenDoubled(bitmap.width, bitmap.height)) {
                throw IllegalStateException("Page is too large to upscale")
            }
            // Color and smooth gray shading go to Fast: MangaJaNai flattens color and adds tone to gradients.
            val color = classifyPage(bitmap) != MangaPageType.MONO
            if (!color) noteMangaPageHeight(bitmap.height)

            val useBest = quality != RequestedUpscaleQuality.FAST && !color
            if (useBest) {
                val h = chapterBestHeight(bitmap.height, key)
                val installed = isBestInstalled(h)
                if (quality == RequestedUpscaleQuality.BEST || installed) {
                    onModel?.invoke(UpscaleQuality.BEST)
                    if (!installed) {
                        if (!autoDownload) throw IllegalStateException("Install the manga upscale model first")
                        downloadBestModel(h).getOrThrow()
                    }
                    val outFile = pageFile(UpscaleQuality.BEST, key)
                    inferenceMutex.withLock {
                        // Finished meanwhile by an earlier ask for the same page.
                        cachedPageExact(key, UpscaleQuality.BEST)?.let { return@withContext EnhancedPageResult(it, UpscaleQuality.BEST) }
                        savePage(upscaleTiled(bitmap, UpscaleQuality.BEST, bestModelFile(h), "best:$h", isValid), outFile)
                    }
                    refreshStatus()
                    _pageCached.tryEmit(key)
                    return@withContext EnhancedPageResult(outFile, UpscaleQuality.BEST)
                }
            }

            onModel?.invoke(UpscaleQuality.FAST)
            cachedPageExact(key, UpscaleQuality.FAST)?.let {
                return@withContext EnhancedPageResult(it, UpscaleQuality.FAST)
            }
            if (!isFastInstalled()) {
                if (!autoDownload) throw IllegalStateException("Install the manga upscale model first")
                downloadFastModel().getOrThrow()
            }
            val outFile = pageFile(UpscaleQuality.FAST, key)
            inferenceMutex.withLock {
                // Finished meanwhile by an earlier ask for the same page.
                cachedPageExact(key, UpscaleQuality.FAST)?.let { return@withContext EnhancedPageResult(it, UpscaleQuality.FAST) }
                savePage(upscaleTiled(bitmap, UpscaleQuality.FAST, fastModelFile(), "fast", isValid), outFile)
            }
            refreshStatus()
            _pageCached.tryEmit(key)
            EnhancedPageResult(outFile, UpscaleQuality.FAST)
        } finally {
            bitmap.recycle()
        }
    }
}
