package app.harbor.android.data.profilesync

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.util.Collections

/**
 * Mirrors Harbor PC `src/lib/profile-sync/revs.ts`.
 *
 * The hydration gate is in memory and NEVER persisted: a cold device must always pull
 * before it is allowed to push, so an empty local store never overwrites the account.
 */
class ProfileSyncRevs(private val storage: ProfileSyncStorage) {
    private val revMapSerializer = MapSerializer(String.serializer(), Long.serializer())
    private val sentMapSerializer = MapSerializer(String.serializer(), String.serializer())
    private val hydrated = Collections.synchronizedSet(mutableSetOf<String>())

    fun isHydrated(key: String): Boolean = hydrated.contains(key)

    fun markHydrated(key: String) {
        hydrated.add(key)
    }

    fun resetHydration() {
        hydrated.clear()
    }

    fun hydratedCount(): Int = hydrated.size

    fun readRevs(): Map<String, Long> =
        storage.readJson(ProfileSyncStorage.REVS_KEY, revMapSerializer, emptyMap())

    private fun writeRevs(map: Map<String, Long>) {
        storage.writeJson(ProfileSyncStorage.REVS_KEY, revMapSerializer, map)
    }

    fun revOf(key: String): Long = readRevs()[key] ?: 0L

    fun setRev(key: String, rev: Long) {
        val map = readRevs().toMutableMap()
        if (map[key] == rev) return
        map[key] = rev
        writeRevs(map)
    }

    fun forgetRev(key: String) {
        val map = readRevs().toMutableMap()
        if (!map.containsKey(key)) return
        map.remove(key)
        writeRevs(map)
    }

    /** 32-bit FNV-1a over UTF-16 code units, matching PC `revs.ts` `hash()`. */
    private fun hash(input: String): String {
        var h = 0x811c9dc5u
        for (i in input.indices) {
            h = h xor input[i].code.toUInt()
            h *= 0x01000193u
        }
        return h.toLong().toString(36)
    }

    fun sentHash(key: String): String? =
        storage.readJson(ProfileSyncStorage.SENT_KEY, sentMapSerializer, emptyMap())[key]

    fun markSent(key: String, serialized: String) {
        val map = storage.readJson(ProfileSyncStorage.SENT_KEY, sentMapSerializer, emptyMap()).toMutableMap()
        val next = hash(serialized)
        if (map[key] == next) return
        map[key] = next
        storage.writeJson(ProfileSyncStorage.SENT_KEY, sentMapSerializer, map)
    }

    fun matchesSent(key: String, serialized: String): Boolean {
        val known = sentHash(key)
        return known != null && known == hash(serialized)
    }

    fun boundAccount(): String = storage.getString(ProfileSyncStorage.ACCOUNT_KEY).orEmpty()

    fun bindAccount(accountId: String) {
        storage.putString(ProfileSyncStorage.ACCOUNT_KEY, accountId)
    }

    fun lastPullAt(): Long = storage.getString(ProfileSyncStorage.LAST_PULL_KEY)?.toLongOrNull() ?: 0L

    fun markPulledNow() {
        storage.putString(ProfileSyncStorage.LAST_PULL_KEY, System.currentTimeMillis().toString())
    }

    fun clearRevState() {
        resetHydration()
        storage.removeKey(ProfileSyncStorage.REVS_KEY)
        storage.removeKey(ProfileSyncStorage.SENT_KEY)
        storage.removeKey(ProfileSyncStorage.LAST_PULL_KEY)
    }
}

/** Mirrors Harbor PC `src/lib/profile-sync/queue.ts`. */
@Serializable
data class QueueEntry(
    val key: String,
    val clear: Boolean = false,
)

@Serializable
private data class QueueFile(
    val since: Long = 0L,
    val items: List<QueueEntry> = emptyList(),
)

class ProfileSyncQueue(private val storage: ProfileSyncStorage) {
    private val lock = Any()

    private fun read(): QueueFile =
        storage.readJson(ProfileSyncStorage.QUEUE_KEY, QueueFile.serializer(), QueueFile())

    private fun write(file: QueueFile) {
        if (file.items.isEmpty()) {
            storage.removeKey(ProfileSyncStorage.QUEUE_KEY)
            return
        }
        storage.writeJson(ProfileSyncStorage.QUEUE_KEY, QueueFile.serializer(), file)
    }

    /** Coalesced to the last intent per key, never an append-only log. */
    private fun upsert(entry: QueueEntry) = synchronized(lock) {
        val file = read()
        val next = file.items.toMutableList()
        val index = next.indexOfFirst { it.key == entry.key }
        if (index >= 0) next[index] = entry else next.add(entry)
        val since = if (file.since > 0L) file.since else System.currentTimeMillis()
        write(QueueFile(since = since, items = next))
    }

    fun enqueueDirty(key: String) = upsert(QueueEntry(key = key, clear = false))

    fun enqueueClear(key: String) = upsert(QueueEntry(key = key, clear = true))

    fun queueEntries(): List<QueueEntry> = synchronized(lock) { read().items }

    fun queueSize(): Int = synchronized(lock) { read().items.size }

    fun queuedSince(): Long? = synchronized(lock) {
        val file = read()
        if (file.items.isNotEmpty() && file.since > 0L) file.since else null
    }

    fun dropFromQueue(key: String) = synchronized(lock) {
        val file = read()
        val next = file.items.filterNot { it.key == key }
        if (next.size == file.items.size) return@synchronized
        write(QueueFile(since = if (next.isEmpty()) 0L else file.since, items = next))
    }

    fun clearQueue() = synchronized(lock) {
        storage.removeKey(ProfileSyncStorage.QUEUE_KEY)
    }
}

/** Mirrors Harbor PC `src/lib/profile-sync/parked.ts`. */
data class ParkedWrite(
    val key: String,
    val section: String,
    val value: JsonElement,
    val parkedAt: Long,
    val lostToRev: Long,
)

@Serializable
private data class ParkedRecord(
    val value: JsonElement,
    val parkedAt: Long = 0L,
    val lostToRev: Long = 0L,
)

class ProfileSyncParked(
    private val storage: ProfileSyncStorage,
    private val sections: ProfileSyncSections,
) {
    fun park(key: String, value: JsonElement, lostToRev: Long) {
        storage.writeJson(
            ProfileSyncStorage.PARKED_PREFIX + key,
            ParkedRecord.serializer(),
            ParkedRecord(value = if (sections.parseDocKey(key)?.section == ProfileSyncPrefs.SHARED) ProfileSyncKeys.strip(value) else value, parkedAt = System.currentTimeMillis(), lostToRev = lostToRev),
        )
    }

    fun readParked(key: String): ParkedWrite? {
        val parsed = sections.parseDocKey(key) ?: return null
        val raw = storage.getString(ProfileSyncStorage.PARKED_PREFIX + key)?.let { text ->
            runCatching { app.harbor.android.data.Net.json.decodeFromString(ParkedRecord.serializer(), text) }.getOrNull()
        } ?: return null
        return ParkedWrite(
            key = key,
            section = parsed.section,
            value = raw.value,
            parkedAt = raw.parkedAt,
            lostToRev = raw.lostToRev,
        )
    }

    fun clearParked(key: String) {
        storage.removeKey(ProfileSyncStorage.PARKED_PREFIX + key)
    }

    fun parkedForSection(section: String, syncId: String): ParkedWrite? =
        readParked(sections.docKey(section, syncId))

    fun allParked(): List<ParkedWrite> =
        storage.keysWithPrefix(ProfileSyncStorage.PARKED_PREFIX).mapNotNull { fullKey ->
            readParked(fullKey.removePrefix(ProfileSyncStorage.PARKED_PREFIX))
        }

    fun clearAllParked() {
        for (key in storage.keysWithPrefix(ProfileSyncStorage.PARKED_PREFIX)) {
            storage.removeKey(key)
        }
    }
}

/** Mirrors Harbor PC `src/lib/profile-sync/id-map.ts`. */
class ProfileSyncIdMap(private val storage: ProfileSyncStorage) {
    private val mapSerializer = MapSerializer(String.serializer(), String.serializer())
    private val lock = Any()

    fun readIdMap(): Map<String, String> = synchronized(lock) {
        storage.readJson(ProfileSyncStorage.IDMAP_KEY, mapSerializer, emptyMap())
    }

    private fun write(map: Map<String, String>) {
        storage.writeJson(ProfileSyncStorage.IDMAP_KEY, mapSerializer, map)
    }

    fun syncIdFor(localId: String): String? = readIdMap()[localId]

    fun localIdFor(syncId: String): String? =
        readIdMap().entries.firstOrNull { it.value == syncId }?.key

    fun setMapping(localId: String, syncId: String) = synchronized(lock) {
        val map = readIdMap().toMutableMap()
        if (map[localId] == syncId) return@synchronized
        map[localId] = syncId
        write(map)
    }

    fun setMappings(pairs: Map<String, String>) = synchronized(lock) {
        val map = readIdMap().toMutableMap()
        var changed = false
        for ((localId, syncId) in pairs) {
            if (map[localId] == syncId) continue
            map[localId] = syncId
            changed = true
        }
        if (changed) write(map)
    }

    fun dropLocalMapping(localId: String) = synchronized(lock) {
        val map = readIdMap().toMutableMap()
        if (!map.containsKey(localId)) return@synchronized
        map.remove(localId)
        write(map)
    }

    fun knownSyncIds(): List<String> = readIdMap().values.distinct()

    fun clearIdMap() = synchronized(lock) {
        storage.removeKey(ProfileSyncStorage.IDMAP_KEY)
    }
}

/** Mirrors Harbor PC `src/lib/profile-sync/watched-by-merge.ts`. */
@Serializable
data class WatchedByEntry(
    val p: String,
    val t: Long = 0L,
)

object WatchedByMerge {
    const val WATCHED_BY_MAX = 300

    fun normalize(raw: JsonElement?): Map<String, WatchedByEntry> {
        val obj = raw as? JsonObject ?: return emptyMap()
        val out = LinkedHashMap<String, WatchedByEntry>()
        for ((mediaId, value) in obj) {
            when (value) {
                is JsonPrimitive -> {
                    val p = value.contentOrNull
                    if (!p.isNullOrEmpty()) out[mediaId] = WatchedByEntry(p = p, t = 0L)
                }
                is JsonObject -> {
                    val p = (value["p"] as? JsonPrimitive)?.contentOrNull
                    if (p.isNullOrEmpty()) continue
                    val t = (value["t"] as? JsonPrimitive)?.longOrNull ?: 0L
                    out[mediaId] = WatchedByEntry(p = p, t = t)
                }
                else -> Unit
            }
        }
        return out
    }

    fun merge(local: JsonElement?, incoming: JsonElement?): Map<String, WatchedByEntry> {
        val out = normalize(local).toMutableMap()
        for ((mediaId, entry) in normalize(incoming)) {
            val mine = out[mediaId]
            if (mine == null || entry.t > mine.t) out[mediaId] = entry
        }
        return cap(out, WATCHED_BY_MAX)
    }

    fun cap(map: Map<String, WatchedByEntry>, max: Int): Map<String, WatchedByEntry> {
        if (map.size <= max) return map
        return map.entries
            .sortedByDescending { it.value.t }
            .take(max)
            .associate { it.key to it.value }
    }
}

/** Mirrors Harbor PC `src/lib/profile-sync/profile-lock.ts`. */
interface LockableProfile {
    val id: String
    val passwordHash: String?
}

object ProfileLock {
    fun isProfileLocked(profile: LockableProfile?): Boolean =
        !profile?.passwordHash.isNullOrEmpty()

    fun refuseProfileSelect(
        target: LockableProfile?,
        sessionUnlockedIds: Set<String>,
        unlocked: Boolean = false,
    ): Boolean {
        if (target == null) return true
        if (unlocked) return false
        if (!isProfileLocked(target)) return false
        return target.id !in sessionUnlockedIds
    }
}
