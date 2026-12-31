package app.harbor.android.data.profilesync

import app.harbor.android.data.Net
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.util.UUID

/**
 * Mirrors Harbor PC `src/lib/profile-sync/roster.ts`, `roster-store.ts`, and `roster-section.ts`.
 */
object ProfileSyncRoster {
    private const val ANDROID_ASSET_PREFIX = "file:///android_asset"

    fun newLocalId(): String {
        val ts = System.currentTimeMillis().toString(36)
        val rand = UUID.randomUUID().toString().replace("-", "").take(6)
        return "p_${ts}_$rand"
    }

    fun newSyncId(): String = "s_${UUID.randomUUID()}"

    /**
     * `/avatars/<id>.webp` and `/kids/avatars/kid-N.webp` are portable identifiers.
     * On Android, bundled avatars are stored as `file:///android_asset/avatars/...`; translate
     * to wire-relative paths so PC and Android interoperate seamlessly.
     */
    fun portableAvatar(avatar: String?): String? {
        if (avatar.isNullOrEmpty()) return null
        val normalized = if (avatar.startsWith(ANDROID_ASSET_PREFIX)) {
            avatar.removePrefix(ANDROID_ASSET_PREFIX)
        } else {
            avatar
        }
        if (normalized.startsWith("/avatars/")) return normalized
        if (normalized.startsWith("/kids/avatars/")) return normalized
        return null
    }

    /** Translates a portable wire avatar path back to an Android asset URI for Coil. */
    fun toLocalAvatar(wireAvatar: String?): String? {
        val portable = portableAvatar(wireAvatar) ?: return null
        return ANDROID_ASSET_PREFIX + portable
    }

    /** Formats an Android ARGB Long color (`0xFFF0A35E`) to PC hex (`"#f0a35e"`). */
    fun colorLongToHex(color: Long): String = "#%06x".format(color and 0xFFFFFFL)

    /** Parses a PC hex color (`"#f0a35e"`) to an Android ARGB Long (`0xFFF0A35E`). */
    fun hexToColorLong(hex: String?, fallback: Long): Long {
        val digits = hex?.trim()?.removePrefix("#") ?: return fallback
        if (digits.length != 6) return fallback
        return digits.toLongOrNull(16)?.let { 0xFF000000L or it } ?: fallback
    }

    fun isBootstrapProfile(p: LocalProfileLike): Boolean = p.bootstrap

    fun toWire(local: LocalProfileLike, syncId: String, updatedAt: Long): WireProfile =
        WireProfile(
            syncId = syncId,
            name = local.name,
            avatar = portableAvatar(local.avatar),
            color = local.color,
            isPrimary = local.isPrimary,
            kid = local.kid?.let { WireKid(age = it.age, curfewMinutes = it.curfewMinutes) },
            hideContent = local.hideContent,
            lockedTabs = local.lockedTabs,
            settingsLinked = local.settingsLinked,
            createdAt = local.createdAt,
            updatedAt = updatedAt,
            deletedAt = null,
        )

    fun fromWire(
        wire: WireProfile,
        localId: String,
        existing: LocalProfileLike? = null,
    ): LocalProfileLike = LocalProfileLike(
        id = localId,
        name = wire.name,
        avatar = toLocalAvatar(wire.avatar) ?: existing?.avatar,
        color = wire.color.ifEmpty { existing?.color.orEmpty() },
        isPrimary = wire.isPrimary,
        kid = wire.kid?.let {
            LocalKid(
                age = it.age,
                curfewMinutes = it.curfewMinutes,
                parentPinHash = existing?.kid?.parentPinHash,
            )
        },
        hideContent = wire.hideContent,
        lockedTabs = wire.lockedTabs,
        settingsLinked = wire.settingsLinked,
        createdAt = wire.createdAt,
        bootstrap = false,
        passwordHash = existing?.passwordHash,
    )

    fun parseRoster(value: JsonElement?): List<WireProfile> {
        val list = (value as? JsonObject)?.get("profiles") as? JsonArray ?: return emptyList()
        val out = mutableListOf<WireProfile>()
        for (raw in list) {
            val w = raw as? JsonObject ?: continue
            val syncId = (w["syncId"] as? JsonPrimitive)?.contentOrNull
            val name = (w["name"] as? JsonPrimitive)?.contentOrNull
            if (syncId.isNullOrEmpty() || name == null) continue
            out += WireProfile(
                syncId = syncId,
                name = name,
                avatar = portableAvatar((w["avatar"] as? JsonPrimitive)?.contentOrNull),
                color = (w["color"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                isPrimary = (w["isPrimary"] as? JsonPrimitive)?.booleanOrNull == true,
                kid = parseKid(w["kid"]),
                hideContent = w["hideContent"],
                lockedTabs = w["lockedTabs"],
                settingsLinked = (w["settingsLinked"] as? JsonPrimitive)?.booleanOrNull != false,
                createdAt = (w["createdAt"] as? JsonPrimitive)?.longOrNull ?: 0L,
                updatedAt = (w["updatedAt"] as? JsonPrimitive)?.longOrNull ?: 0L,
                deletedAt = (w["deletedAt"] as? JsonPrimitive)?.longOrNull,
            )
        }
        return out
    }

    private fun parseKid(raw: JsonElement?): WireKid? {
        val k = raw as? JsonObject ?: return null
        return WireKid(
            age = (k["age"] as? JsonPrimitive)?.intOrNull ?: 7,
            curfewMinutes = (k["curfewMinutes"] as? JsonPrimitive)?.intOrNull,
        )
    }

    private fun sameWire(a: WireProfile, b: WireProfile): Boolean =
        a.name == b.name &&
            a.avatar == b.avatar &&
            a.color == b.color &&
            a.isPrimary == b.isPrimary &&
            a.settingsLinked == b.settingsLinked &&
            a.createdAt == b.createdAt &&
            a.deletedAt == b.deletedAt &&
            a.kid == b.kid &&
            a.hideContent == b.hideContent &&
            a.lockedTabs == b.lockedTabs

    /**
     * `known` keeps `updatedAt` stable for unchanged profiles so the engine's sent-hash
     * suppresses phantom re-push loops.
     */
    fun buildRosterValue(
        locals: List<LocalProfileLike>,
        syncIdByLocalId: Map<String, String>,
        tombstones: List<WireProfile>,
        known: List<WireProfile> = emptyList(),
    ): RosterValue {
        val now = System.currentTimeMillis()
        val prev = known.associateBy { it.syncId }
        val live = mutableListOf<WireProfile>()
        for (p in locals) {
            val syncId = syncIdByLocalId[p.id] ?: continue
            val wire = toWire(p, syncId, now)
            val before = prev[syncId]
            live += if (before != null && sameWire(before, wire)) wire.copy(updatedAt = before.updatedAt) else wire
        }
        val liveIds = live.map { it.syncId }.toSet()
        val kept = tombstones.filter { it.deletedAt != null && it.syncId !in liveIds }
        return RosterValue(profiles = live + kept)
    }

    /**
     * A5. ADOPT, NEVER MERGE, ON FIRST PULL. Deletion requires a tombstone.
     */
    fun planRoster(
        local: List<LocalProfileLike>,
        server: List<WireProfile>,
        firstPull: Boolean,
        mapping: Map<String, String>,
    ): RosterPlan {
        val live = server.filter { it.deletedAt == null }
        val deleted = server.filter { it.deletedAt != null }.map { it.syncId }.toSet()

        if (live.isEmpty() && deleted.isEmpty()) {
            return if (local.isNotEmpty()) RosterPlan.Seed(push = local) else RosterPlan.None
        }

        val localBySyncId = mutableMapOf<String, LocalProfileLike>()
        for (p in local) {
            val sid = mapping[p.id]
            if (sid != null) localBySyncId[sid] = p
        }

        val bootstrapPrimaryId = if (firstPull && local.size == 1 && isBootstrapProfile(local.first())) {
            local.first().id
        } else {
            null
        }
        val primaryWireSyncId = live.firstOrNull { it.isPrimary }?.syncId ?: live.firstOrNull()?.syncId

        val replaceWith = mutableListOf<LocalProfileLike>()
        val syncIdByLocalId = mutableMapOf<String, String>()
        for (wire in live) {
            val existing = localBySyncId[wire.syncId]
            val localId = existing?.id
                ?: if (bootstrapPrimaryId != null && wire.syncId == primaryWireSyncId) bootstrapPrimaryId else newLocalId()
            replaceWith += fromWire(wire, localId, existing)
            syncIdByLocalId[localId] = wire.syncId
        }

        val kept = replaceWith.map { it.id }.toSet()
        val push = mutableListOf<LocalProfileLike>()
        val dropLocalIds = mutableListOf<String>()
        for (p in local) {
            if (p.id in kept) continue
            val sid = mapping[p.id]
            if (sid != null && sid in deleted) {
                dropLocalIds += p.id
                continue
            }
            if (sid != null) {
                replaceWith += p
                syncIdByLocalId[p.id] = sid
                push += p
                continue
            }
            if (firstPull && isBootstrapProfile(p)) {
                dropLocalIds += p.id
                continue
            }
            // Server roster already names a primary.
            replaceWith += p.copy(isPrimary = false)
            push += p
        }

        return RosterPlan.Adopt(
            apply = RosterApply(
                replaceWith = replaceWith,
                dropLocalIds = dropLocalIds,
                syncIdByLocalId = syncIdByLocalId,
            ),
            push = push,
        )
    }
}

/** Mirrors Harbor PC `src/lib/profile-sync/roster-store.ts` and `roster-section.ts`. */
class ProfileSyncRosterSection(
    private val storage: ProfileSyncStorage,
    private val idMap: ProfileSyncIdMap,
    private val sections: ProfileSyncSections,
) {
    private val wireListSerializer = ListSerializer(WireProfile.serializer())

    @Volatile
    private var store: RosterStore? = null

    @Volatile
    private var firstPullPending: Boolean = true

    fun configureRosterStore(next: RosterStore?) {
        store = next
    }

    fun rosterWired(): Boolean = store != null

    fun readLocalRoster(): List<LocalProfileLike> = store?.read().orEmpty()

    private fun applyRoster(apply: RosterApply): Boolean {
        val current = store ?: return false
        current.apply(apply)
        return true
    }

    private fun knownRoster(): List<WireProfile> =
        storage.readJson(ProfileSyncStorage.KNOWN_ROSTER_KEY, wireListSerializer, emptyList())

    private fun rememberRoster(list: List<WireProfile>) {
        val next = Net.json.encodeToString(wireListSerializer, list)
        val prev = storage.getString(ProfileSyncStorage.KNOWN_ROSTER_KEY)
        if (next == prev) return
        storage.putString(ProfileSyncStorage.KNOWN_ROSTER_KEY, next)
    }

    internal fun tombstones(): List<WireProfile> =
        storage.readJson(ProfileSyncStorage.TOMBSTONE_KEY, wireListSerializer, emptyList())
            .filter { it.deletedAt != null }

    private fun writeTombstones(list: List<WireProfile>) {
        if (list.isEmpty()) {
            storage.removeKey(ProfileSyncStorage.TOMBSTONE_KEY)
            return
        }
        storage.writeJson(ProfileSyncStorage.TOMBSTONE_KEY, wireListSerializer, list.takeLast(64))
    }

    /**
     * Call from `deleteProfile` BEFORE purging local state, while the id map still resolves.
     */
    fun noteProfileDeleted(localId: String) {
        val syncId = idMap.readIdMap()[localId]
        idMap.dropLocalMapping(localId)
        if (syncId == null) return
        val existing = tombstones().filterNot { it.syncId == syncId }
        val local = readLocalRoster().firstOrNull { it.id == localId }
        val now = System.currentTimeMillis()
        val stone = if (local != null) {
            ProfileSyncRoster.toWire(local, syncId, now).copy(deletedAt = now)
        } else {
            WireProfile(
                syncId = syncId,
                name = "",
                updatedAt = now,
                deletedAt = now,
            )
        }
        writeTombstones(existing + stone)
    }

    fun clearRosterSectionState() {
        storage.removeKey(ProfileSyncStorage.TOMBSTONE_KEY)
        storage.removeKey(ProfileSyncStorage.KNOWN_ROSTER_KEY)
        idMap.clearIdMap()
    }

    fun setRosterFirstPull(pending: Boolean) {
        firstPullPending = pending
    }

    private fun readRosterValue(): JsonElement {
        val locals = readLocalRoster()
        if (!firstPullPending) mintMissingSyncIds(locals.map { it.id })
        val value = ProfileSyncRoster.buildRosterValue(
            locals = locals,
            syncIdByLocalId = idMap.readIdMap(),
            tombstones = tombstones(),
            known = knownRoster(),
        )
        rememberRoster(value.profiles)
        return Net.json.encodeToJsonElement(RosterValue.serializer(), value)
    }

    fun ensureProfileSyncId(localId: String) {
        if (firstPullPending || localId.isBlank()) return
        mintMissingSyncIds(listOf(localId))
    }

    fun seedRosterFromLocal() {
        val plan = ProfileSyncRoster.planRoster(
            local = readLocalRoster(),
            server = emptyList(),
            firstPull = firstPullPending,
            mapping = idMap.readIdMap(),
        )
        if (plan !is RosterPlan.Seed) return
        mintMissingSyncIds(plan.push.map { it.id })
    }

    private fun mintMissingSyncIds(localIds: List<String>) {
        val mapping = idMap.readIdMap()
        val minted = mutableMapOf<String, String>()
        for (id in localIds) {
            if (!mapping.containsKey(id)) minted[id] = ProfileSyncRoster.newSyncId()
        }
        if (minted.isNotEmpty()) idMap.setMappings(minted)
    }

    private fun writeRosterValue(value: JsonElement?): Boolean {
        val server = ProfileSyncRoster.parseRoster(value)
        writeTombstones(server.filter { it.deletedAt != null })
        rememberRoster(server)
        val plan = ProfileSyncRoster.planRoster(
            local = readLocalRoster(),
            server = server,
            firstPull = firstPullPending,
            mapping = idMap.readIdMap(),
        )
        when (plan) {
            is RosterPlan.None -> return true
            is RosterPlan.Seed -> {
                mintMissingSyncIds(plan.push.map { it.id })
                return true
            }
            is RosterPlan.Adopt -> {
                if (!rosterWired()) return false
                val existing = idMap.readIdMap()
                val withNew = plan.apply.syncIdByLocalId.toMutableMap()
                for (p in plan.push) {
                    if (!withNew.containsKey(p.id)) {
                        withNew[p.id] = existing[p.id] ?: ProfileSyncRoster.newSyncId()
                    }
                }
                val applied = applyRoster(plan.apply.copy(syncIdByLocalId = withNew))
                if (!applied) return false
                idMap.setMappings(withNew)
                firstPullPending = false
                return true
            }
        }
    }

    fun registerRosterSection() {
        sections.registerSection(
            "profiles",
            SectionAdapter(
                read = { readRosterValue() },
                write = { _, value -> writeRosterValue(value) },
            ),
        )
    }
}
