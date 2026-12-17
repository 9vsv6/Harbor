// Mirrors PC src/lib/manga/upscale/queue-core.ts, queue.ts, chapter.ts, download-policy.ts,
// individual-page-upscale.ts, individual-page-retention.ts, prepared-chapters.ts, and adaptive-preload.ts.
// Runs persistent upscaling jobs via WorkManager so the queue survives the app closing.
package app.harbor.android.data.manga.upscale

import android.app.ActivityManager
import android.content.Context
import android.graphics.BitmapFactory
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.harbor.android.data.Net
import app.harbor.android.data.manga.MangaApi
import app.harbor.android.data.manga.MangaState
import app.harbor.android.data.manga.SavedIndividualPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// ---- Adaptive Preload (mirrors src/lib/manga/adaptive-preload.ts) ----

data class PreloadSignals(
    val secondsPerPage: Double?,
    val secondsPerFetch: Double?,
    val deviceMemoryGiB: Double? = null,
    val averageImageBytes: Long = 1024L * 1024L,
)

data class AdaptivePreloadPlan(
    val pages: Int,
    val leadPages: Int,
    val maxBytes: Long,
)

object AdaptivePreload {
    fun deviceMemoryGiB(context: Context): Double {
        val am = context.getSystemService(ActivityManager::class.java) ?: return 4.0
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return info.totalMem.toDouble() / (1024.0 * 1024.0 * 1024.0)
    }

    fun plan(s: PreloadSignals): AdaptivePreloadPlan {
        val speed = (s.secondsPerPage ?: 8.0).coerceIn(0.4, 60.0)
        val fetch = (s.secondsPerFetch ?: 1.5).coerceIn(0.1, 30.0)
        val constrained = s.deviceMemoryGiB != null && s.deviceMemoryGiB <= 4.0
        val maxPages = when {
            constrained -> 3
            s.deviceMemoryGiB != null && s.deviceMemoryGiB <= 8.0 -> 6
            else -> 12
        }
        val maxBytes = (if (constrained) 12L else 32L) * 1024L * 1024L
        val byteCap = max(1, floor(maxBytes.toDouble() / max(1L, s.averageImageBytes).toDouble()).toInt())
        val pages = max(
            1,
            min(maxPages, min(byteCap, max(3, max(ceil(24.0 / speed).toInt(), ceil((fetch * 3.0) / speed).toInt())))),
        )
        val leadPages = max(3, min(20, ceil((fetch * pages + 4.0) / speed).toInt() + 2))
        return AdaptivePreloadPlan(pages = pages, leadPages = leadPages, maxBytes = maxBytes)
    }
}

class ReadingPace {
    private var lastPage: Int? = null
    private var lastAt: Long = 0L
    var averageSecondsPerPage: Double? = null
        private set

    fun sample(page: Int, nowMs: Long = System.currentTimeMillis()): Double? {
        val prev = lastPage
        val prevAt = lastAt
        lastPage = page
        lastAt = nowMs
        if (prev == null) return averageSecondsPerPage
        val distance = page - prev
        val elapsed = (nowMs - prevAt) / 1000.0
        if (distance in 1..2 && elapsed in 0.15..60.0) {
            val sec = elapsed / distance
            averageSecondsPerPage = averageSecondsPerPage?.let { it * 0.7 + sec * 0.3 } ?: sec
        }
        return averageSecondsPerPage
    }

    fun reset() {
        lastPage = null
    }
}

// ---- Prepared Chapters (mirrors src/lib/manga/prepared-chapters.ts) ----

class PreparedChapters<T>(
    private val ttlMs: Long = 90_000L,
    private val capacity: Int = 4,
) {
    private data class Entry<T>(val value: T, val expiresAt: Long)
    private val map = LinkedHashMap<String, Entry<T>>()

    @Synchronized
    fun put(key: String, value: T) {
        map.remove(key)
        map[key] = Entry(value, System.currentTimeMillis() + ttlMs)
        while (map.size > capacity) {
            val oldest = map.keys.firstOrNull() ?: break
            map.remove(oldest)
        }
    }

    @Synchronized
    fun take(key: String): T? {
        val e = map.remove(key) ?: return null
        return if (e.expiresAt > System.currentTimeMillis()) e.value else null
    }

    @Synchronized
    fun discard(key: String) {
        map.remove(key)
    }
}

// ---- Persistent Upscaling Queue Models (mirrors src/lib/manga/upscale/queue-core.ts) ----

@Serializable
data class UpscaleModelCounts(
    val fast: Int = 0,
    val best: Int = 0,
)

@Serializable
data class IndividualPageJobRef(
    val savedPageId: String,
    val filePath: String,
    val pageNumber: Int,
)

@Serializable
data class UpscaleJob(
    val id: String,
    val mangaId: String,
    val chapterId: String,
    val title: String? = null,
    val chapter: String? = null,
    val quality: String = "adaptive", // "adaptive", "fast", "best"
    val autoDownload: Boolean = true,
    val offlineOnly: Boolean = false,
    val keepUpscaledOnly: Boolean = false,
    val individualPage: IndividualPageJobRef? = null,
    val status: String = "queued", // "queued", "running", "paused", "failed", "done"
    val done: Int = 0,
    val total: Int = 0,
    val error: String? = null,
    val modelCounts: UpscaleModelCounts = UpscaleModelCounts(),
    val currentModel: String? = null,
) {
    val requestedQuality: RequestedUpscaleQuality
        get() = RequestedUpscaleQuality.entries.firstOrNull { it.id == quality } ?: RequestedUpscaleQuality.ADAPTIVE
}

@Serializable
data class UpscaleQueueState(
    val paused: Boolean = false,
    val jobs: List<UpscaleJob> = emptyList(),
)

object MangaUpscaleQueue {
    private const val WORK_NAME = "harbor_manga_upscale_queue"
    private lateinit var appContext: Context
    private lateinit var storeFile: File

    private val _state = MutableStateFlow(UpscaleQueueState())
    val state: StateFlow<UpscaleQueueState> = _state.asStateFlow()

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        storeFile = File(appContext.filesDir, "manga_state/upscale_queue.json").apply { parentFile?.mkdirs() }
        val restored = load()
        // Any job left "running" before app death returns to "queued" so WorkManager resumes it.
        val normalized = restored.copy(
            jobs = restored.jobs.map { if (it.status == "running") it.copy(status = "queued", currentModel = null) else it },
        )
        _state.value = normalized
        save(normalized)
        if (!normalized.paused && normalized.jobs.any { it.status == "queued" }) {
            scheduleWorker()
        }
    }

    private fun load(): UpscaleQueueState = runCatching {
        if (!storeFile.exists()) UpscaleQueueState()
        else Net.json.decodeFromString(UpscaleQueueState.serializer(), storeFile.readText())
    }.getOrDefault(UpscaleQueueState())

    @Synchronized
    private fun commit(next: UpscaleQueueState) {
        _state.value = next
        save(next)
    }

    private fun save(state: UpscaleQueueState) {
        runCatching {
            storeFile.writeText(Net.json.encodeToString(UpscaleQueueState.serializer(), state))
        }
    }

    private fun scheduleWorker() {
        if (!::appContext.isInitialized) return
        val req = OneTimeWorkRequestBuilder<MangaUpscaleWorker>().build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, req)
    }

    fun enqueueChapter(
        mangaId: String,
        chapterId: String,
        title: String,
        chapter: String?,
        quality: RequestedUpscaleQuality,
        autoDownload: Boolean,
        offlineOnly: Boolean = false,
    ) {
        val id = "ch::$mangaId::$chapterId::${quality.id}"
        enqueueInternal(
            UpscaleJob(
                id = id,
                mangaId = mangaId,
                chapterId = chapterId,
                title = title,
                chapter = chapter,
                quality = quality.id,
                autoDownload = autoDownload,
                offlineOnly = offlineOnly,
            ),
        )
    }

    fun enqueueSavedPage(
        page: SavedIndividualPage,
        quality: RequestedUpscaleQuality,
        autoDownload: Boolean,
        keepUpscaledOnly: Boolean,
    ) {
        val id = "pg::${page.id}::${quality.id}"
        enqueueInternal(
            UpscaleJob(
                id = id,
                mangaId = page.mangaId,
                chapterId = page.chapterLabel,
                title = page.mangaTitle,
                chapter = page.chapterLabel,
                quality = quality.id,
                autoDownload = autoDownload,
                offlineOnly = true,
                keepUpscaledOnly = keepUpscaledOnly,
                individualPage = IndividualPageJobRef(page.id, page.filePath, page.pageNumber),
            ),
        )
    }

    @Synchronized
    private fun enqueueInternal(job: UpscaleJob) {
        val existing = _state.value.jobs.firstOrNull { it.id == job.id }
        if (existing != null && existing.status in setOf("queued", "running", "paused")) return
        val without = _state.value.jobs.filterNot { it.id == job.id }
        // Trim oldest completed jobs beyond 100
        val completed = without.filter { it.status == "done" }
        val trimIds = completed.take(max(0, completed.size - 100)).map { it.id }.toSet()
        val next = _state.value.copy(jobs = without.filterNot { it.id in trimIds } + job)
        commit(next)
        if (!next.paused) scheduleWorker()
    }

    fun pauseAll(paused: Boolean) {
        val next = _state.value.copy(paused = paused)
        commit(next)
        if (!paused && next.jobs.any { it.status == "queued" }) scheduleWorker()
    }

    fun pauseJob(id: String) {
        val next = _state.value.copy(
            jobs = _state.value.jobs.map { if (it.id == id && it.status in setOf("queued", "running")) it.copy(status = "paused", currentModel = null) else it },
        )
        commit(next)
    }

    fun resumeJob(id: String) {
        val next = _state.value.copy(
            jobs = _state.value.jobs.map { if (it.id == id && it.status in setOf("paused", "failed")) it.copy(status = "queued", error = null) else it },
        )
        commit(next)
        if (!next.paused) scheduleWorker()
    }

    fun removeJob(id: String) {
        commit(_state.value.copy(jobs = _state.value.jobs.filterNot { it.id == id }))
    }

    fun clearCompleted() {
        commit(_state.value.copy(jobs = _state.value.jobs.filterNot { it.status == "done" }))
    }

    @Synchronized
    internal fun updateJob(id: String, transform: (UpscaleJob) -> UpscaleJob) {
        commit(_state.value.copy(jobs = _state.value.jobs.map { if (it.id == id) transform(it) else it }))
    }

    internal fun nextQueuedJob(): UpscaleJob? {
        val s = _state.value
        if (s.paused) return null
        return s.jobs.firstOrNull { it.status == "queued" }
    }

    internal fun isJobActive(id: String): Boolean {
        val s = _state.value
        if (s.paused) return false
        return s.jobs.firstOrNull { it.id == id }?.status == "running"
    }

    // ---- Enhanced-Only Retention & Duplicate Cleanup (mirrors individual-page-retention.ts) ----

    fun verifyEnhancedReplacesOriginal(original: File, enhanced: File): Boolean {
        if (!original.exists() || !enhanced.exists()) return false
        val srcOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val dstOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(original.absolutePath, srcOpts)
        BitmapFactory.decodeFile(enhanced.absolutePath, dstOpts)
        if (srcOpts.outWidth <= 0 || srcOpts.outHeight <= 0 || dstOpts.outWidth <= 0 || dstOpts.outHeight <= 0) return false
        if (dstOpts.outWidth < srcOpts.outWidth || dstOpts.outHeight < srcOpts.outHeight) return false
        if (dstOpts.outWidth == srcOpts.outWidth && dstOpts.outHeight == srcOpts.outHeight) return false
        val srcRatio = srcOpts.outWidth.toDouble() / srcOpts.outHeight.toDouble()
        val dstRatio = dstOpts.outWidth.toDouble() / dstOpts.outHeight.toDouble()
        return abs(dstRatio / srcRatio - 1.0) <= 0.02
    }

    /** Removes original saved pages that already have a verified _Fast or _Best enhanced copy. */
    suspend fun cleanUpDuplicateOriginals(): Int = withContext(Dispatchers.IO) {
        val pages = MangaState.savedPages.value
        var removed = 0
        for (pg in pages) {
            val file = File(pg.filePath)
            if (!file.exists()) continue
            val stem = file.nameWithoutExtension
            if (stem.endsWith("_Fast") || stem.endsWith("_Best")) continue
            val parent = file.parentFile ?: continue
            val best = File(parent, "${stem}_Best.png")
            val fast = File(parent, "${stem}_Fast.png")
            val enhanced = when {
                best.exists() && verifyEnhancedReplacesOriginal(file, best) -> best
                fast.exists() && verifyEnhancedReplacesOriginal(file, fast) -> fast
                else -> null
            }
            if (enhanced != null && file.delete()) {
                MangaState.replaceSavedPageFile(pg.id, enhanced.absolutePath)
                removed++
            }
        }
        removed
    }
}

/** WorkManager CoroutineWorker that drains the persistent manga upscaling queue even after app close. */
class MangaUpscaleWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        // Ensure stores are initialized if WorkManager restarted the process cleanly.
        if (!app.harbor.android.perf.Perf.isTv) {
            runCatching { MangaState.init(applicationContext) }
            runCatching { MangaUpscaleEngine.init(applicationContext) }
            runCatching { MangaUpscaleQueue.init(applicationContext) }
        } else {
            return Result.success()
        }

        while (true) {
            // Yield while the reader is actively upscaling foreground pages.
            while (MangaUpscaleEngine.readerForegroundActive) {
                delay(400L)
            }
            val job = MangaUpscaleQueue.nextQueuedJob() ?: break
            MangaUpscaleQueue.updateJob(job.id) { it.copy(status = "running", error = null) }

            val outcome = runCatching {
                if (job.individualPage != null) {
                    runIndividualPageJob(job, job.individualPage)
                } else {
                    runChapterJob(job)
                }
            }

            outcome.onSuccess {
                if (MangaUpscaleQueue.isJobActive(job.id)) {
                    MangaUpscaleQueue.updateJob(job.id) { it.copy(status = "done", currentModel = null) }
                }
            }.onFailure { err ->
                if (MangaUpscaleQueue.isJobActive(job.id)) {
                    MangaUpscaleQueue.updateJob(job.id) {
                        it.copy(
                            status = "failed",
                            currentModel = null,
                            error = err.message ?: "Upscaling failed",
                        )
                    }
                }
            }
        }
        return Result.success()
    }

    private suspend fun runChapterJob(job: UpscaleJob) {
        val localPages = MangaState.downloadedPages(job.chapterId)
        if (job.offlineOnly && localPages.isEmpty()) {
            throw IllegalStateException("Downloaded chapter is no longer available")
        }
        val pages = localPages.ifEmpty { MangaApi.pageUrls(job.chapterId) }
        if (pages.isEmpty()) throw IllegalStateException("No chapter pages are available")

        MangaUpscaleQueue.updateJob(job.id) { it.copy(done = 0, total = pages.size) }
        var fastCount = 0
        var bestCount = 0

        for (index in pages.indices) {
            if (!MangaUpscaleQueue.isJobActive(job.id)) return
            while (MangaUpscaleEngine.readerForegroundActive) {
                delay(400L)
                if (!MangaUpscaleQueue.isJobActive(job.id)) return
            }
            val page = pages[index]
            val res = yieldingToReader(job) { valid ->
                MangaUpscaleEngine.enhancePage(
                    key = "${job.mangaId}:${job.chapterId}:$index",
                    url = page.url,
                    headers = page.headers,
                    quality = job.requestedQuality,
                    autoDownload = job.autoDownload,
                    onModel = { m ->
                        MangaUpscaleQueue.updateJob(job.id) { it.copy(currentModel = m.id) }
                    },
                    isValid = valid,
                )
            } ?: return
            if (res.quality == UpscaleQuality.BEST) bestCount++ else fastCount++
            MangaUpscaleQueue.updateJob(job.id) {
                it.copy(
                    done = index + 1,
                    total = pages.size,
                    modelCounts = UpscaleModelCounts(fast = fastCount, best = bestCount),
                )
            }
        }
    }

    /**
     * PC 20bd6c6f (visible pages first): a queued page stops between tiles when the reader needs the
     * model for the page on screen, waits for it, then starts that page again. Null when the job ends.
     */
    private suspend fun <T> yieldingToReader(job: UpscaleJob, run: suspend (isValid: () -> Boolean) -> T): T? {
        while (true) {
            while (MangaUpscaleEngine.readerForegroundActive) {
                delay(400L)
                if (!MangaUpscaleQueue.isJobActive(job.id)) return null
            }
            try {
                return run { MangaUpscaleQueue.isJobActive(job.id) && !MangaUpscaleEngine.readerForegroundActive }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (!MangaUpscaleQueue.isJobActive(job.id)) return null
                if (!MangaUpscaleEngine.readerForegroundActive) throw e
            }
        }
    }

    private suspend fun runIndividualPageJob(job: UpscaleJob, ref: IndividualPageJobRef) {
        val original = File(ref.filePath)
        if (!original.exists()) throw IllegalStateException("Original page is no longer available")
        MangaUpscaleQueue.updateJob(job.id) { it.copy(done = 0, total = 1) }

        val res = MangaUpscaleEngine.enhancePage(
            key = "saved::${ref.savedPageId}",
            url = original.absolutePath,
            quality = job.requestedQuality,
            autoDownload = job.autoDownload,
            onModel = { m -> MangaUpscaleQueue.updateJob(job.id) { it.copy(currentModel = m.id) } },
            isValid = { MangaUpscaleQueue.isJobActive(job.id) },
        )

        val suffix = if (res.quality == UpscaleQuality.BEST) "Best" else "Fast"
        val outFile = File(original.parentFile, "${original.nameWithoutExtension}_$suffix.png")
        res.file.copyTo(outFile, overwrite = true)

        if (job.keepUpscaledOnly && MangaUpscaleQueue.verifyEnhancedReplacesOriginal(original, outFile)) {
            if (original.delete()) {
                MangaState.replaceSavedPageFile(ref.savedPageId, outFile.absolutePath)
            }
        }
        MangaUpscaleQueue.updateJob(job.id) {
            it.copy(
                done = 1,
                total = 1,
                modelCounts = if (res.quality == UpscaleQuality.BEST) UpscaleModelCounts(best = 1) else UpscaleModelCounts(fast = 1),
            )
        }
    }
}
