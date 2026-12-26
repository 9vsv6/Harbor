package app.harbor.android.data.profilesync

import app.harbor.android.data.Accounts
import app.harbor.android.data.HarborSession
import app.harbor.android.data.Net
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * Mirrors Harbor PC `src/lib/profile-sync/client.ts`.
 *
 * Endpoints hang off the authenticated themes API (`https://harborcommunity.site/themes/api`),
 * matching PC's `socialGet` / `socialPost` (never the anonymous subtitle autosync host).
 */
interface SyncRemote {
    fun accountId(): String
    fun arm(): ProfileSyncClient.SyncArm
    /** With [since], a server that has nothing newer answers without the documents. */
    suspend fun fetchSyncState(since: Long? = null): SyncStateResponse
    suspend fun pushSyncWrites(writes: List<PushWrite>): PushResponse
}

class ProfileSyncClient(private val accounts: Accounts) : SyncRemote, SecretRemote {
    companion object {
        private const val API = "https://harborcommunity.site/themes/api"
        private const val STATE_PATH = "/sync/v1/state"
        private const val PUSH_PATH = "/sync/v1/push"
        private const val SECRETS_PATH = "/identity/api/"
        /** Secrets go to Harbor's own address or nowhere. */
        private val direct by lazy { Net.client.newBuilder().followRedirects(false).followSslRedirects(false).callTimeout(15, java.util.concurrent.TimeUnit.SECONDS).build() }
        private val JSON_TYPE = "application/json".toMediaType()

        fun httpStatusOf(e: Throwable): Int = when (e) {
            is SyncHttpException -> e.status
            is Net.HttpError -> e.code
            else -> 0
        }

        fun isRateLimited(e: Throwable): Boolean = httpStatusOf(e) == 429

        fun isAuthFailure(e: Throwable): Boolean = httpStatusOf(e).let { it == 401 || it == 403 }

        fun isRejection(e: Throwable): Boolean = httpStatusOf(e).let { it == 422 || it == 413 }

        fun rejectedKeyOf(e: Throwable): String = when (e) {
            is SyncHttpException -> e.rejectedKey
            is Net.HttpError -> parseRejectedKey(e.body)
            else -> ""
        }

        private fun parseRejectedKey(body: String): String {
            val obj = runCatching { Net.json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return ""
            return (obj["key"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        }

        fun resultKey(result: PushResult): String {
            val k = result.key
            if (!k.isNullOrEmpty()) return k
            return when (result) {
                is PushResult.Accepted -> ""
                is PushResult.Rejected -> result.current.key
            }
        }
    }

    override fun accountId(): String = accounts.harbor.value?.user?.id.orEmpty()

    override fun arm(): SyncArm = syncArm()

    enum class SyncArm { Ok, SignedOut, NoRefresh }

    class SyncHttpException(
        val status: Int,
        val rejectedKey: String = "",
        message: String,
    ) : IOException(message)

    /**
     * Mirrors PC `syncArm()`: refuses to arm without both access token and refresh token so
     * a device never enters an unrecoverable 401 loop.
     */
    fun syncArm(session: HarborSession? = accounts.harbor.value): SyncArm {
        if (session == null || session.token.isBlank()) return SyncArm.SignedOut
        if (session.refresh.isNullOrBlank()) return SyncArm.NoRefresh
        return SyncArm.Ok
    }

    private fun malformed(what: String): SyncHttpException =
        SyncHttpException(status = 502, message = "sync: malformed $what")

    private fun asDoc(raw: JsonElement?): SyncDoc? {
        val d = raw as? JsonObject ?: return null
        val key = (d["key"] as? JsonPrimitive)?.contentOrNull
        if (key.isNullOrEmpty()) return null
        val rev = (d["rev"] as? JsonPrimitive)?.longOrNull ?: return null
        val at = (d["at"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        return SyncDoc(key = key, rev = rev, at = at, value = d["value"])
    }

    /**
     * A 200 without a `docs` array (captive portal, interstitial, partial deploy) MUST fail
     * rather than coerce to empty, or a cold device would treat the account as empty and
     * re-seed over the household.
     */
    private fun asState(raw: JsonElement?): SyncStateResponse {
        val r = raw as? JsonObject ?: throw malformed("state")
        val docsArray = r["docs"] as? JsonArray ?: throw malformed("state")
        val docs = docsArray.mapNotNull { asDoc(it) }
        return SyncStateResponse(
            rev = (r["rev"] as? JsonPrimitive)?.longOrNull ?: 0L,
            serverTime = (r["serverTime"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            docs = docs,
            unchanged = (r["unchanged"] as? JsonPrimitive)?.booleanOrNull == true,
        )
    }

    private fun asResult(raw: JsonElement?): PushResult? {
        val r = raw as? JsonObject ?: return null
        val key = (r["key"] as? JsonPrimitive)?.contentOrNull
        if ((r["ok"] as? JsonPrimitive)?.booleanOrNull == true) {
            val rev = (r["rev"] as? JsonPrimitive)?.longOrNull ?: return null
            return PushResult.Accepted(key = key, rev = rev)
        }
        val current = asDoc(r["current"]) ?: return null
        return PushResult.Rejected(key = key, current = current)
    }

    private fun asPushResponse(raw: JsonElement?): PushResponse {
        val r = raw as? JsonObject ?: throw malformed("push response")
        val resultsArray = r["results"] as? JsonArray ?: throw malformed("push response")
        val results = resultsArray.mapNotNull { asResult(it) }
        return PushResponse(
            serverTime = (r["serverTime"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            results = results,
        )
    }

    override suspend fun fetchSyncState(since: Long?): SyncStateResponse {
        val text = accounts.withHarbor(renewOn = { (it as? SyncHttpException)?.status == 401 || (it as? Net.HttpError)?.code == 401 }) { session ->
            val request = Request.Builder()
                .url(API + STATE_PATH + if (since != null && since > 0) "?since=$since" else "")
                .header("Authorization", "Bearer ${session.token}")
                .build()
            try {
                Net.call(request)
            } catch (e: Net.HttpError) {
                throw SyncHttpException(e.code, parseRejectedKey(e.body), e.message ?: "HTTP ${e.code}")
            }
        }
        val parsed = runCatching { Net.parseElement(text) }.getOrNull() ?: throw malformed("state")
        return asState(parsed)
    }

    override suspend fun postSecret(store: String, action: String, body: JsonObject, match: Long?): JsonObject = try {
        val text = accounts.withHarbor(renewOn = { (it as? SecretError)?.status == 401 }) { session ->
            val request = Request.Builder().url("$API$SECRETS_PATH$store/$action")
                .header("Authorization", "Bearer ${session.token}").header("User-Agent", Net.USER_AGENT).header("Cache-Control", "no-store")
                .apply { if (match != null) header("If-Match", "\"$match\"") }
                .post(body.toString().toRequestBody(JSON_TYPE)).build()
            with(Net) { direct.newCall(request).await { response -> if (response.isSuccessful) response.body?.string().orEmpty() else throw SecretError(response.code) } }
        }
        Net.json.parseToJsonElement(text) as JsonObject
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: SecretError) { throw e } catch (_: Exception) { throw SecretError(0) }

    override suspend fun pushSyncWrites(writes: List<PushWrite>): PushResponse {
        val payload = buildJsonObject {
            put(
                "writes",
                buildJsonArray {
                    for (w in writes) {
                        add(
                            buildJsonObject {
                                put("key", w.key)
                                put("baseRev", w.baseRev)
                                when (w) {
                                    is PushWrite.SetValue -> put("value", w.value)
                                    is PushWrite.Clear -> put("clear", true)
                                }
                            },
                        )
                    }
                },
            )
        }
        val bodyStr = payload.toString()
        val text = accounts.withHarbor(renewOn = { (it as? SyncHttpException)?.status == 401 || (it as? Net.HttpError)?.code == 401 }) { session ->
            val request = Request.Builder()
                .url(API + PUSH_PATH)
                .header("Authorization", "Bearer ${session.token}")
                .post(bodyStr.toRequestBody(JSON_TYPE))
                .build()
            try {
                Net.call(request)
            } catch (e: Net.HttpError) {
                throw SyncHttpException(e.code, parseRejectedKey(e.body), e.message ?: "HTTP ${e.code}")
            }
        }
        val parsed = runCatching { Net.parseElement(text) }.getOrNull() ?: throw malformed("push response")
        return asPushResponse(parsed)
    }
}
