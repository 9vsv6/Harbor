package app.harbor.android.ui.tv

import android.content.Context
import app.harbor.android.data.Addon
import app.harbor.android.data.Meta
import app.harbor.android.data.Tmdb
import app.harbor.android.perf.DeviceTier
import app.harbor.android.perf.Perf
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.LaunchGate
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Precision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

/**
 * What Home needs for the remote to move without waiting, got while the launch screen is up: the
 * posters of the first rows, the first titles' details and backdrops, and the other sections' saved
 * rows. What doesn't arrive within [LIMIT_MS] loads as it always has.
 */
internal object TvWarmup {
    const val LIMIT_MS = 5_000L
    /** Continue watching comes from the library, often a moment after the saved rows. */
    private const val LIBRARY_MS = 1_500L

    private val low get() = Perf.tier == DeviceTier.LOW

    /** The titles whose posters are on the first screens: some of each of the first rows. */
    fun posters(rows: List<TvRow>, rowCount: Int, perRow: Int): List<Meta> =
        rows.filter { it.metas.isNotEmpty() }.take(rowCount).flatMap { it.metas.take(perRow) }.distinctBy { it.id }

    /** The titles the spotlight describes first: where the ring starts, then the cards beside it. */
    fun spotlights(rows: List<TvRow>, count: Int): List<Meta> =
        rows.firstOrNull { it.cw.isNotEmpty() || it.metas.isNotEmpty() }
            ?.let { row -> row.cw.map { it.meta }.ifEmpty { row.metas } }.orEmpty().distinctBy { it.id }.take(count)

    suspend fun run(
        context: Context, rows: () -> List<TvRow>, tmdbKey: String?, metaAddons: suspend () -> List<Addon>, sections: List<suspend () -> Unit>,
    ) {
        withTimeoutOrNull(LIMIT_MS) {
            val first = suspend {
                withTimeoutOrNull(LIBRARY_MS) { while (rows().none { it.cw.isNotEmpty() }) delay(50) }
                all(spotlights(rows(), if (low) 2 else 4).map { suspend { spotlight(context, it, tmdbKey, metaAddons) } }, 2) { }
            }
            val jobs = listOf(first) + sections + posters(rows(), if (low) 3 else 4, 8).map { suspend { poster(context, it, tmdbKey) } }
            all(jobs, if (low) 3 else 6) { done -> LaunchGate.progress(done / jobs.size.toFloat()) }
        }
    }

    /** Runs [jobs], [atOnce] at a time; one that fails counts as done. */
    suspend fun all(jobs: List<suspend () -> Unit>, atOnce: Int, onDone: (Int) -> Unit) = coroutineScope {
        val slots = Semaphore(atOnce)
        val done = AtomicInteger()
        jobs.forEach { job ->
            launch {
                slots.withPermit { try { job() } catch (e: CancellationException) { throw e } catch (_: Exception) { } }
                onDone(done.incrementAndGet())
            }
        }
    }

    private suspend fun spotlight(context: Context, meta: Meta, tmdbKey: String?, metaAddons: suspend () -> List<Addon>) {
        val full = TvEnrich.load(meta, tmdbKey, metaAddons)
        // As TvAmbient and the spotlight's logo ask for them, so they are found in memory.
        full.background?.let { get(context, ambientRequest(context, it)) }
        full.logoUrl?.let { get(context, app.harbor.android.ui.toneLogoRequest(context, it)) }
    }

    private suspend fun poster(context: Context, meta: Meta, tmdbKey: String?) {
        // A poster service's picture needs its own lookups: its cards get theirs when they are drawn.
        if (!HarborDisplay.customPosters.isNullOrBlank() || !HarborDisplay.rpdbKey.isNullOrBlank()) return
        val id = meta.id.takeIf { it.startsWith("tmdb:") } ?: meta.id.substringBefore(':').takeIf { it.startsWith("tt") }
        val own = if (tmdbKey != null && id != null && Tmdb.localizesCards) Tmdb.localized(tmdbKey, id, meta.type).second else null
        (own ?: meta.poster)?.let { get(context, posterRequest(context, it)) }
    }

    private suspend fun get(context: Context, request: ImageRequest) { context.imageLoader.execute(request) }
}

/** A card's poster; asked for the same way ahead of time, it is already in memory when the card is drawn. */
internal fun posterRequest(context: Context, url: String): ImageRequest =
    ImageRequest.Builder(context).data(url).size(Perf.posterWidthPx, (Perf.posterWidthPx * 1.5f).toInt()).build()

internal fun ambientRequest(context: Context, url: String, headers: Map<String, String> = emptyMap(), shade: AmbientShade? = AmbientShade.last): ImageRequest =
    ImageRequest.Builder(context).data(url).size(1280, 720).precision(Precision.INEXACT).apply { headers.forEach { (k, v) -> addHeader(k, v) }; shade?.let { transformations(it.onto) } }.build()
