package app.harbor.android.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal data class RatingWriteProgress(
    val total: Int = 0,
    val local: Int = 0,
    val written: Int = 0,
    val failed: Int = 0,
    val failedTitles: List<String> = emptyList(),
    val note: String? = null,
)

private val BULK_UNAVAILABLE = setOf(404, 405, 501)
private const val BULK_SIZE = 200
private const val BULK_MIN_SIZE = 25
private const val SLOW_DOWN_MS = 6000L
private const val RETRY_MS = 3000L
private const val SINGLE_GAP_MS = 1100L

internal suspend fun readHarborRatingScores(repository: Repository, guard: () -> Unit): Map<String, Int> {
    val response = ratingAccountCall(repository, "GET", "/social/ratings/me", guard)
    return withContext(Net.parseDispatcher) {
        val ratings = response["ratings"] as? JsonArray ?: throw RatingImportProblem("Harbor sent an unreadable ratings list.")
        ratings.mapNotNull { entry ->
            val row = entry as? JsonObject ?: return@mapNotNull null
            val key = row.string("itemKey")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val score = row.transferInt("score")?.takeIf { it in 1..10 } ?: return@mapNotNull null
            key to score
        }.toMap()
    }
}

private suspend fun ratingAccountCall(
    repository: Repository,
    method: String,
    path: String,
    guard: () -> Unit,
    body: JsonObject? = null,
): JsonObject = repository.accounts.withHarbor(renewOn = { (it as? HarborSocial.ApiError)?.status == 401 }) { session ->
    guard()
    HarborSocial.call(method, path, session.token, body) as? JsonObject
        ?: throw RatingImportProblem("Harbor sent an unreadable response.")
}

internal data class RatingChunkResult(val written: Int, val failedTitles: List<String>)

internal fun ratingChunkResult(items: List<MatchedRating>, response: JsonObject): RatingChunkResult {
    val written = response.transferInt("written")?.coerceIn(0, items.size) ?: 0
    val rejected = response.transferArray("failed").mapNotNull { (it as? JsonObject)?.string("itemKey") }.toSet()
    return RatingChunkResult(written, items.filter { it.key in rejected }.take(8).map { it.rating.title })
}

internal suspend fun writeImportedRatings(
    repository: Repository,
    items: List<MatchedRating>,
    guard: () -> Unit,
    stopped: () -> Boolean,
    progress: (RatingWriteProgress) -> Unit,
): RatingWriteProgress {
    if (items.isEmpty() || stopped()) return RatingWriteProgress()
    guard()
    val local = try {
        repository.storeImportedRatings(items)
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }
    var result = RatingWriteProgress(
        total = items.size,
        local = if (local) items.size else 0,
        note = if (local) null else "Couldn't save ratings on this device. Harbor will still try to save them to your account.",
    )
    progress(result)

    fun saved(written: Int, failed: Int, titles: List<String>) {
        result = result.copy(
            written = result.written + written,
            failed = result.failed + failed,
            failedTitles = (result.failedTitles + titles).take(8),
        )
        progress(result)
    }
    fun note(message: String) {
        result = result.copy(note = listOfNotNull(result.note, message).joinToString(" "))
        progress(result)
    }
    fun failRest(from: Int, message: String) {
        note(message)
        saved(0, items.size - from, items.subList(from, minOf(from + 8, items.size)).map { it.rating.title })
    }

    val stoppedMessage = if (local) "The server stopped responding, the rest stayed on this device."
    else "The server stopped responding. The remaining ratings could not be uploaded."
    var index = 0
    var batchSize = BULK_SIZE
    var retries = 0
    var dead = 0
    while (index < items.size && !stopped()) {
        guard()
        val chunk = items.subList(index, minOf(index + batchSize, items.size))
        val body = withContext(Net.parseDispatcher) { buildJsonObject { put("items", JsonArray(chunk.map { it.wire() })) } }
        if (stopped()) return result
        try {
            val response = ratingAccountCall(repository, "POST", "/social/ratings/bulk", guard, body)
            val reply = ratingChunkResult(chunk, response)
            saved(reply.written, chunk.size - reply.written, reply.failedTitles)
            index += chunk.size
            retries = 0
            dead = 0
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val status = (error as? HarborSocial.ApiError)?.status
            when {
                status in BULK_UNAVAILABLE -> break
                status == 401 || status == 403 -> {
                    failRest(index, "Harbor rejected the session. Sign in again and retry.")
                    return result
                }
                status == 413 && batchSize > BULK_MIN_SIZE -> {
                    batchSize = maxOf(BULK_MIN_SIZE, batchSize / 2)
                    retries = 0
                }
                stopped() -> return result
                retries < if (status == 429) 5 else 2 -> {
                    retries++
                    delay(if (status == 429) SLOW_DOWN_MS else RETRY_MS)
                }
                else -> {
                    saved(0, chunk.size, chunk.take(8).map { it.rating.title })
                    index += chunk.size
                    retries = 0
                    dead++
                    if (dead >= 3) {
                        failRest(index, stoppedMessage)
                        return result
                    }
                }
            }
        }
    }
    if (index >= items.size || stopped()) return result

    note("Bulk upload is not live yet, sending one rating per second.")
    dead = 0
    while (index < items.size && !stopped()) {
        guard()
        val item = items[index]
        val body = JsonObject(item.wire() + buildJsonObject { put("spoiler", false) })
        var written = false
        var unreachable = true
        for (attempt in 1..3) {
            if (stopped()) break
            try {
                ratingAccountCall(repository, "POST", "/social/ratings", guard, body)
                written = true
                unreachable = false
                break
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val status = (error as? HarborSocial.ApiError)?.status
                if (status == 401 || status == 403) {
                    failRest(index, "Harbor rejected the session. Sign in again and retry.")
                    return result
                }
                if (status != null && status in 400..499 && status != 429) {
                    unreachable = false
                    break
                }
                if (attempt < 3 && !stopped()) delay(if (status == 429) SLOW_DOWN_MS else RETRY_MS)
            }
        }
        if (stopped() && !written && unreachable) return result
        saved(if (written) 1 else 0, if (written) 0 else 1, if (written) emptyList() else listOf(item.rating.title))
        index++
        dead = if (unreachable) dead + 1 else 0
        if (dead >= 6) {
            failRest(index, stoppedMessage)
            return result
        }
        if (index < items.size && !stopped()) delay(SINGLE_GAP_MS)
    }
    return result
}
