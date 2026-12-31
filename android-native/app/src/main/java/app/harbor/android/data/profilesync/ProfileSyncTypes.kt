package app.harbor.android.data.profilesync

import android.content.SharedPreferences
import app.harbor.android.data.Net
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * Mirrors Harbor PC `src/lib/profile-sync/types.ts`, `limits.ts`, and `keys.ts`.
 *
 * `rev` is the ONLY ordering authority (server-assigned, monotonic, per section).
 * `at` is a server-stamped display string and never used for ordering or merging.
 */
object ProfileSyncTypes {
    val PROFILE_SECTIONS: List<String> = listOf(
        "home",
        "anime",
        "nav",
        "catalogs",
        "pinned",
        "collrows",
        "services",
        "manga",
        "detail",
        "lists",
        "page.movies",
        "page.shows",
        "page.kids",
        "page.discover",
        "settings",
        "theme",
        "playerlayout",
        "prefs.shared",
        "prefs.desktop",
        "prefs.phone",
        "prefs.tv",
        "collections",
        "mangalists",
        "mangafav",
        "ebooks",
        "ebookreader",
        "ebookextensions",
        "music",
        "musicprefs",
        "videolists",
        "watchstate",
        "watchqueue",
        "discovery",
        "reminders",
        "livetv",
        "gameprefs",
        "gamenotes",
        "readerprefs",
        "annotations",
        "presets",
    )

    val ACCOUNT_SECTIONS: List<String> = listOf("profiles", "watchedby", "devices")

    const val ACCOUNT_SCOPE = "account"
}

data class SyncDoc(
    val key: String,
    val rev: Long,
    val at: String,
    val value: JsonElement?,
)

data class SyncStateResponse(
    val rev: Long,
    val serverTime: String,
    val docs: List<SyncDoc>,
    /** Nothing was written since the revision asked about, so [docs] is empty. */
    val unchanged: Boolean = false,
)

sealed interface PushWrite {
    val key: String
    val baseRev: Long

    data class SetValue(
        override val key: String,
        override val baseRev: Long,
        val value: JsonElement,
    ) : PushWrite

    data class Clear(
        override val key: String,
        override val baseRev: Long,
    ) : PushWrite
}

sealed interface PushResult {
    val key: String?

    data class Accepted(
        override val key: String?,
        val rev: Long,
    ) : PushResult

    data class Rejected(
        override val key: String?,
        val current: SyncDoc,
    ) : PushResult
}

data class PushResponse(
    val serverTime: String,
    val results: List<PushResult>,
)

/**
 * Mirrors PC `SectionAdapter` (`src/lib/profile-sync/types.ts`).
 *
 * A section without `merge` is replaced whole on pull. `base` is what this device and the account last
 * agreed on, null before that. Returning `false` from `write` withholds the rev so the next pull retries.
 */
data class SectionAdapter(
    val read: (profileId: String) -> JsonElement?,
    val write: (profileId: String, value: JsonElement?) -> Boolean,
    val merge: ((local: JsonElement?, incoming: JsonElement?, base: JsonElement?) -> JsonElement?)? = null,
    /** Set where the first merge also replaces this device's own values: whether it did, so a copy is kept to restore. */
    val replaced: ((before: JsonElement, next: JsonElement) -> Boolean)? = null,
    /** Whether what [read] says may be sent now; it is merged with the account's either way. */
    val canPush: (profileId: String) -> Boolean = { true },
)

enum class SyncPhase {
    Off,
    SignedOut,
    NoRefresh,
    FirstPull,
    FirstPullFailed,
    Idle,
    Pulling,
    Pushing,
}

enum class SyncErrorKind {
    Network,
    Auth,
    RateLimited,
    Server,
}

data class SyncStatus(
    val phase: SyncPhase = SyncPhase.Off,
    val armed: Boolean = false,
    val rosterWired: Boolean = false,
    val everPulled: Boolean = false,
    val queued: Int = 0,
    val queuedSince: Long? = null,
    val lastPullAt: Long = 0L,
    val lastPushAt: Long = 0L,
    val lastError: SyncErrorKind? = null,
    /** The HTTP status behind [lastError]; 0 when Harbor wasn't reached. */
    val lastErrorCode: Int = 0,
)

@Serializable
data class WireKid(
    val age: Int = 7,
    val curfewMinutes: Int? = null,
)

/**
 * Mirrors PC `WireProfile` (`src/lib/profile-sync/types.ts`).
 * Carries no `passwordHash` and no `kid.parentPinHash` by construction.
 */
@Serializable
data class WireProfile(
    val syncId: String,
    val name: String,
    val avatar: String? = null,
    val color: String = "",
    val isPrimary: Boolean = false,
    val kid: WireKid? = null,
    val hideContent: JsonElement? = null,
    val lockedTabs: JsonElement? = null,
    val settingsLinked: Boolean = true,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
)

@Serializable
data class RosterValue(
    val profiles: List<WireProfile> = emptyList(),
)

data class LocalKid(
    val age: Int = 7,
    val curfewMinutes: Int? = null,
    val parentPinHash: String? = null,
)

data class LocalProfileLike(
    val id: String,
    val name: String,
    val avatar: String? = null,
    val color: String = "",
    val isPrimary: Boolean = false,
    val kid: LocalKid? = null,
    val hideContent: JsonElement? = null,
    val lockedTabs: JsonElement? = null,
    val settingsLinked: Boolean = true,
    val createdAt: Long = 0L,
    val bootstrap: Boolean = false,
    /** Local only, never serialized onto the wire. */
    val passwordHash: String? = null,
)

data class RosterApply(
    val replaceWith: List<LocalProfileLike>,
    val dropLocalIds: List<String>,
    val syncIdByLocalId: Map<String, String>,
)

interface RosterStore {
    fun read(): List<LocalProfileLike>
    fun apply(plan: RosterApply)
}

sealed interface RosterPlan {
    data object None : RosterPlan
    data class Seed(val push: List<LocalProfileLike>) : RosterPlan
    data class Adopt(val apply: RosterApply, val push: List<LocalProfileLike>) : RosterPlan
}

/** Mirrors PC `src/lib/profile-sync/limits.ts`. */
object ProfileSyncLimits {
    private const val KB = 1024
    private const val DEFAULT_LIMIT = 96 * KB
    const val RECORD_LIMIT = 4 * 1024 * KB

    private val SECTION_LIMIT: Map<String, Int> = mapOf(
        "settings" to 32 * KB,
        "theme" to 8 * KB,
        "playerlayout" to 16 * KB,
    ) + listOf(
        "lists", "collections", "mangalists", "mangafav", "manga", "ebooks", "ebookreader", "videolists", "watchstate", "watchqueue", "reminders", "livetv", "readerprefs",
    ).associateWith { RECORD_LIMIT }

    const val MAX_WRITES_PER_PUSH = 16
    const val MAX_PUSH_BYTES = 192 * KB

    fun sectionLimit(section: String): Int = SECTION_LIMIT[section] ?: DEFAULT_LIMIT

    fun byteLength(serialized: String): Int = serialized.toByteArray(Charsets.UTF_8).size

    fun isKnownSection(section: String): Boolean =
        section in ProfileSyncTypes.PROFILE_SECTIONS || section in ProfileSyncTypes.ACCOUNT_SECTIONS
}

/** Mirrors PC `src/lib/profile-sync/keys.ts`, backed by SharedPreferences. */
class ProfileSyncStorage(private val prefs: SharedPreferences) {
    companion object {
        const val REVS_KEY = "harbor.sync.revs"
        const val ACCOUNT_KEY = "harbor.sync.account"
        const val QUEUE_KEY = "harbor.sync.queue"
        const val IDMAP_KEY = "harbor.sync.idmap"
        const val SENT_KEY = "harbor.sync.sent"
        const val LAST_PULL_KEY = "harbor.sync.lastPullAt"
        const val PARKED_PREFIX = "harbor.sync.parked."
        const val BASE_PREFIX = "harbor.sync.base."
        const val OFF_KEY = "harbor.sync.off"
        const val TOMBSTONE_KEY = "harbor.sync.tombstones"
        const val KNOWN_ROSTER_KEY = "harbor.sync.roster.known"
        const val WATCHED_BY_KEY = "harbor.watchedby.v1"
        const val SYNC_KEY_PREFIX = "harbor.sync."
    }

    fun getString(key: String): String? = runCatching { prefs.getString(key, null) }.getOrNull()

    fun putString(key: String, value: String) {
        runCatching { prefs.edit().putString(key, value).apply() }
    }

    fun removeKey(key: String) {
        runCatching { prefs.edit().remove(key).apply() }
    }

    /** What this device and the account last agreed on for a document, which a merge needs. */
    fun readBase(key: String): JsonElement? {
        val raw = getString(BASE_PREFIX + key) ?: return null
        parsedBases[key]?.takeIf { it.first == raw }?.let { return it.second }
        return runCatching { Net.json.parseToJsonElement(raw) }.getOrNull()?.also { parsedBases[key] = raw to it }
    }

    /** Every look for changes needs them all, and a library's is big. */
    private val parsedBases = java.util.concurrent.ConcurrentHashMap<String, Pair<String, JsonElement>>()

    fun saveBase(key: String, value: JsonElement?) {
        if (value == null) removeKey(BASE_PREFIX + key) else putString(BASE_PREFIX + key, value.toString())
    }

    fun clearBases() = keysWithPrefix(BASE_PREFIX).forEach(::removeKey)

    fun <T> readJson(key: String, serializer: KSerializer<T>, fallback: T): T {
        val raw = getString(key) ?: return fallback
        if (raw.isEmpty()) return fallback
        return runCatching { Net.json.decodeFromString(serializer, raw) }.getOrDefault(fallback)
    }

    fun <T> writeJson(key: String, serializer: KSerializer<T>, value: T) {
        runCatching { putString(key, Net.json.encodeToString(serializer, value)) }
    }

    fun keysWithPrefix(prefix: String): List<String> =
        runCatching { prefs.all.keys.filter { it.startsWith(prefix) } }.getOrDefault(emptyList())

    fun syncKeys(): List<String> = keysWithPrefix(SYNC_KEY_PREFIX)
}
