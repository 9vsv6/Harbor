package app.harbor.android.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/** PC lib/social/watch-presence.ts. One serialized publisher outlives the player window. */
internal class HarborProfilePresence(private val repository: Repository, scope: CoroutineScope) {
    private data class Sample(val actor: ProfileAccount, val owner: Pair<String, String?>, val payload: JsonObject?)
    private val changes = Channel<Sample>(Channel.CONFLATED)
    private var startedAt = 0L
    private var identity = ""

    init {
        scope.launch {
            var lastKey = ""
            var lastSent = 0L
            var shared = false
            var mayHaveShared = false
            var lastPosition = 0L
            var lastPositionAt = 0L
            var lastPaused = false
            var owner: Pair<String, String?>? = null
            var retry: Sample? = null
            while (true) {
                val incoming = retry?.let { changes.tryReceive().getOrNull() ?: it } ?: changes.receive()
                retry = null
                var sample = incoming
                if (sample.payload != null) {
                    delay(2500)
                    while (true) sample = changes.tryReceive().getOrNull() ?: break
                }
                if (sample.owner != owner) {
                    owner = sample.owner; lastKey = ""; lastSent = 0L; shared = false; mayHaveShared = false
                    lastPosition = 0L; lastPositionAt = 0L; lastPaused = false
                }
                // PC watch-sharing.ts: live status also needs "Share watch activity" on and a public profile.
                val payload = sample.payload?.takeIf { repository.settings.value.shareWatchPresence && sharesActivity(sample) }
                // Position timestamps do not make an otherwise unchanged activity a new status.
                val key = payload?.filterKeys { it !in setOf("positionAt", "positionSec") }.toString()
                val now = System.currentTimeMillis()
                val position = payload?.text("positionSec")?.toLongOrNull() ?: 0
                val positionAt = payload?.text("positionAt")?.toLongOrNull() ?: now
                val expected = lastPosition + if (lastPaused) 0 else (positionAt - lastPositionAt).coerceAtLeast(0) / 1000
                val seeked = payload != null && lastPositionAt > 0 && kotlin.math.abs(position - expected) > 5
                if (key == lastKey && !seeked && (payload != null || !mayHaveShared) && (payload == null || now - lastSent < 240_000)) continue
                if (payload == null && !shared && !mayHaveShared) { lastKey = key; continue }
                // A failed response can still mean the server accepted the update. Clear it on stop.
                if (payload != null) mayHaveShared = true
                profileResult {
                    sample.actor.write { token -> HarborProfileSettings.patch(buildJsonObject { put("watching", payload ?: JsonNull) }, token) }
                }.onSuccess {
                    lastKey = key; lastSent = now; shared = payload != null
                    mayHaveShared = shared
                    lastPosition = position; lastPositionAt = if (payload == null) 0 else positionAt; lastPaused = payload?.flag("paused") == true
                }.onFailure {
                    if (sample.owner == (repository.loadedProfileId to repository.accounts.harbor.value?.user?.id)) {
                        retry = sample
                        delay(5000)
                    }
                }
            }
        }
    }

    /** The signed-in account's own "Share watch activity" and public profile, by Harbor user id. Unknown shares nothing. */
    @Volatile private var ownSharing: Triple<String, Boolean, Long>? = null

    /** What the profile's own settings say now (after a save, or the private switch). */
    fun recordOwnSharing(shareActivity: Boolean, isPrivate: Boolean) {
        val user = repository.accounts.harbor.value?.user?.id ?: return
        ownSharing = Triple(user, shareActivity && !isPrivate, System.currentTimeMillis())
        // No longer shared: take down a status already showing. The player's next update re-checks otherwise.
        if (!shareActivity || isPrivate) update()
    }

    private suspend fun sharesActivity(sample: Sample): Boolean {
        val user = sample.owner.second ?: return false
        ownSharing?.takeIf { it.first == user && System.currentTimeMillis() - it.third < 10 * 60_000 }?.let { return it.second }
        val handle = repository.accounts.harbor.value?.user?.handle ?: return false
        val summary = profileResult { sample.actor.read { HarborProfile.summary(handle, it) } }.getOrNull()
            ?.takeIf { it.isOwner } ?: return false // PC watch-sharing.ts: unknown shares nothing, even after an earlier yes.
        ownSharing = Triple(user, summary.shareActivity && !summary.isPrivate, System.currentTimeMillis())
        return ownSharing!!.second
    }

    @Synchronized
    fun update(title: String? = null, metaId: String = "", metaType: String = "", sub: String = "", poster: String? = null,
        paused: Boolean = false, positionMs: Long = 0, durationMs: Long = 0) {
        val owner = repository.loadedProfileId to repository.accounts.harbor.value?.user?.id
        val active = title != null && repository.settings.value.shareWatchPresence && owner.second != null
        val nextIdentity = if (active) "$owner|$metaId" else ""
        if (identity != nextIdentity) { identity = nextIdentity; startedAt = if (active) System.currentTimeMillis() else 0 }
        val payload = if (!active) null else buildJsonObject {
            put("kind", "watching"); put("title", title!!.take(120)); put("metaId", metaId); put("metaType", metaType)
            if (sub.isNotBlank()) put("sub", sub.take(60))
            if (poster?.startsWith("https://", true) == true) put("posterUrl", poster.take(300))
            if (paused) put("paused", true)
            put("startedAt", startedAt)
            if (durationMs > 0) {
                put("durationSec", durationMs / 1000); put("positionSec", positionMs.coerceAtLeast(0) / 1000)
                put("positionAt", System.currentTimeMillis())
            }
        }
        changes.trySend(Sample(ProfileAccount(repository), owner, payload))
    }
}

/** PC lib/simkl/profile.ts and profile/simkl-card.tsx; reuse Simkl's paced transport. */
internal suspend fun profileSimklSnapshot(repository: Repository): JsonObject? {
    if (repository.trackers.value.simkl?.accessToken == null) return null
    return repository.withSimkl { auth ->
        val raw = Net.parseObject(Simkl.send(Simkl.request(auth, "/users/settings")
            .post("{}".toRequestBody("application/json".toMediaType())).build()))
        val user = raw["user"] as? JsonObject ?: error("Could not reach Simkl.")
        val history = profileResult { Net.parseObject(Simkl.send(Simkl.request(auth, "/sync/all-items/all/completed?extended=full").build())) }.getOrNull()
        withContext(Net.parseDispatcher) {
            val movies = history?.entries("movies").orEmpty().filter { it["movie"] is JsonObject }
            val shows = (history?.entries("shows").orEmpty() + history?.entries("anime").orEmpty()).filter { it["show"] is JsonObject }
            buildJsonObject {
                put("username", auth.user?.let(::JsonPrimitive) ?: JsonNull)
                put("displayName", user.text("name").ifBlank { auth.user.orEmpty() })
                put("avatar", user.text("avatar").let { if (it.startsWith("//")) "https:$it" else it }.takeIf { it.startsWith("https://") }?.let(::JsonPrimitive) ?: JsonNull)
                put("profileUrl", user.text("url").trim().let { if (it.startsWith("//")) "https:$it" else it }.takeIf { it.startsWith("https://", true) }?.let(::JsonPrimitive) ?: JsonNull)
                put("accountType", raw.record("account").text("type").trim().lowercase(java.util.Locale.ROOT).takeIf { it in listOf("free", "vip", "vip_plus") } ?: "unknown")
                put("stats", if (movies.isEmpty() && shows.isEmpty()) JsonNull else buildJsonObject {
                    put("moviesCompleted", movies.size); put("showsCompleted", shows.size); put("totalCompleted", movies.size + shows.size)
                    put("lastWatchedAt", (movies + shows).map { it.text("last_watched_at") }.filter(String::isNotBlank).maxOrNull()?.let(::JsonPrimitive) ?: JsonNull)
                })
            }
        }
    }
}

/** PC profile/letterboxd-card.tsx: counts cover every saved list; only four lists are public. */
internal fun profileLetterboxdSnapshot(settings: LetterboxdSettings, session: LetterboxdSession?): JsonObject? {
    val username = (if (settings.mode == "full") session?.username else settings.username)?.trim().orEmpty()
    if (!settings.enabled || username.isBlank()) return null
    return buildJsonObject {
        put("username", username); put("displayName", session?.takeIf { it.username.equals(username, true) }?.displayName?.let(::JsonPrimitive) ?: JsonNull)
        put("profileUrl", "https://letterboxd.com/${HarborSocial.enc(username)}/")
        put("listCount", settings.listRefs.size); put("filmCount", settings.listRefs.sumOf { it.filmCount ?: 0 })
        put("lists", JsonArray(settings.listRefs.take(4).map { list -> buildJsonObject {
            put("id", list.id); put("name", list.name); list.filmCount?.let { put("filmCount", it) }
        } }))
    }
}
