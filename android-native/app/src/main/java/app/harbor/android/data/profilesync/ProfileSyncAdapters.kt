package app.harbor.android.data.profilesync

import app.harbor.android.data.AppSettings
import app.harbor.android.data.Meta
import app.harbor.android.data.PlayerPrefs
import app.harbor.android.data.UserList
import app.harbor.android.data.profilesync.ProfileSyncMerge.number
import app.harbor.android.data.profilesync.ProfileSyncMerge.text
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Bridge between `ProfileSyncAdapters` and `Repository`'s per-profile stores.
 * Mirrors PC's `LayoutStore` (`src/lib/layout-sync/store.ts`) extended for Android's
 * `AppSettings`, `PlayerPrefs`, `autoPlay`, and `Shelves.lists`. A profile that isn't
 * loaded reads as null, and then nothing of it is changed until it is opened.
 */
interface ProfileSyncHost {
    fun readSettings(profileId: String): AppSettings?
    fun writeSettings(profileId: String, change: (AppSettings) -> AppSettings): Boolean
    fun readPlayerPrefs(profileId: String): PlayerPrefs?
    fun writePlayerPrefs(profileId: String, change: (PlayerPrefs) -> PlayerPrefs): Boolean
    fun readAutoPlay(profileId: String): Boolean?
    fun writeAutoPlay(profileId: String, enabled: Boolean): Boolean
    fun readLists(profileId: String): List<UserList>?
    fun writeLists(profileId: String, lists: List<UserList>): Boolean
    fun primaryId(): String
    /** The lookup keys this app has a use for, under PC's names, "" where there is none. One set for all profiles. */
    fun readKeys(): Map<String, String>
    fun writeKeys(patch: Map<String, String>)
}

/**
 * The profile sections this app syncs, in the documents Harbor PC reads and writes: its lists
 * (`src/lib/layout-sync/stores.ts`) and its settings ([ProfileSyncPrefs]).
 *
 * The one-document-per-page sections of earlier versions (`home`, `nav`, `theme`, `settings`, …) are no
 * longer sent, as on PC. Left to PC because this app has nothing like them: pinned catalogs, collections
 * and their rows.
 */
class ProfileSyncAdapters(
    private val sections: ProfileSyncSections,
    /** `prefs.phone` or `prefs.tv`. */
    val platform: String,
    /** What the account last held of a profile's section. */
    private val baseOf: (section: String, profileId: String) -> JsonElement?,
    private val keys: ProfileSyncKeys? = null,
    private val hostProvider: () -> ProfileSyncHost?,
) {
    fun registerAll() {
        sections.registerSection(ProfileSyncPrefs.SHARED, prefsAdapter(ProfileSyncPrefs.SHARED, shared = true))
        sections.registerSection(platform, prefsAdapter(platform, shared = false))
        sections.registerSection("lists", listsAdapter())
    }

    // ---- Settings (PC settings-sync/prefs-sections.ts) ----

    private fun ProfileSyncHost.state(profileId: String): SyncPrefs? {
        return SyncPrefs(readSettings(profileId) ?: return null, readPlayerPrefs(profileId) ?: return null, readAutoPlay(profileId) ?: return null)
    }

    private fun prefsAdapter(section: String, shared: Boolean) = SectionAdapter(
        read = { profileId -> 
            hostProvider()?.state(profileId)?.let { state ->
                val base = baseOf(section, profileId)
                val doc = ProfileSyncPrefs.read(state, shared, base)
                if (shared && keys != null) keys.outgoing(profileId, doc, base) else doc
            }
        },
        write = write@{ profileId, value ->
            val host = hostProvider() ?: return@write false
            if (ProfileSyncPrefs.fields(value) == null) return@write false
            val before = host.state(profileId) ?: return@write false
            val after = ProfileSyncPrefs.apply(before, value, shared)
            if (shared && value != null) keys?.apply(profileId, value)
            // Applied to what is current when it is written, so a change made meanwhile isn't undone.
            (after.settings == before.settings || host.writeSettings(profileId) { ProfileSyncPrefs.apply(before.copy(settings = it), value, shared).settings }) &&
                (after.player == before.player || host.writePlayerPrefs(profileId) { ProfileSyncPrefs.apply(before.copy(player = it), value, shared).player }) &&
                (after.autoPlay == before.autoPlay || host.writeAutoPlay(profileId, after.autoPlay))
        },
        merge = ProfileSyncPrefs::merge,
        replaced = ProfileSyncPrefs::replaced,
    )

    // ---- Lists (PC layout-sync/stores.ts containerSection, src/lib/custom-lists.ts) ----

    private fun listsAdapter() = SectionAdapter(
        read = { profileId -> hostProvider()?.readLists(profileId)?.let { SyncedLists.read(it, baseOf("lists", profileId)) } },
        write = write@{ profileId, value ->
            val host = hostProvider() ?: return@write false
            val doc = ProfileSyncMerge.recordDoc(value) ?: return@write false
            val before = host.readLists(profileId) ?: return@write false
            val after = SyncedLists.apply(before, doc)
            after == before || host.writeLists(profileId, after)
        },
        merge = { local, incoming, base ->
            val theirs = ProfileSyncMerge.recordDoc(incoming)
            if (theirs == null) local
            else ProfileSyncMerge.recordDocs(ProfileSyncMerge.recordDoc(base), ProfileSyncMerge.recordDoc(local), theirs, ProfileSyncMerge::container).toJson()
        },
    )
}

/** A profile's own lists, to and from PC's records. */
object SyncedLists {
    /** PC keeps manga in lists of their own; an old one among these is handed back but not shown. */
    private fun shown(item: JsonObject) = item.text("type") != "manga"

    private fun list(id: String, raw: JsonObject): UserList? {
        val name = raw.text("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return UserList(
            id = id,
            name = name.take(60),
            description = raw.text("description").orEmpty().take(240),
            updatedAt = raw.number("updatedAt") ?: raw.number("createdAt") ?: 0L,
            items = ProfileSyncMerge.itemsOf(raw).filter(::shown).map { item ->
                Meta(
                    id = item.text("id")!!,
                    type = if (item.text("type") == "series") "series" else "movie",
                    name = item.text("name").orEmpty(),
                    poster = item.text("poster"),
                )
            }.distinctBy { it.id },
        )
    }

    private fun sameList(a: UserList, b: UserList) =
        a.name == b.name && a.description == b.description && a.items.map { it.id } == b.items.map { it.id }

    /** Null when there never was a list here or in the account: that is nothing to say, not "no lists". */
    fun read(lists: List<UserList>, base: JsonElement?): JsonObject? {
        val known = ProfileSyncMerge.recordDoc(base)
        if (lists.isEmpty() && known == null) return null
        val items = LinkedHashMap<String, JsonObject>()
        // One this app can't show isn't one that was deleted here.
        known?.items?.forEach { (id, raw) -> if (list(id, raw) == null) items[id] = raw }
        lists.forEachIndexed { index, own ->
            val raw = known?.items?.get(own.id)
            items[own.id] = if (raw != null && list(own.id, raw)?.let { sameList(it, own) } == true) raw else record(own, raw, index)
        }
        return ProfileSyncMerge.fit(ProfileSyncMerge.RecordDoc(items), ProfileSyncLimits.RECORD_LIMIT).toJson()
    }

    private fun record(own: UserList, raw: JsonObject?, index: Int): JsonObject {
        val held = raw?.let(ProfileSyncMerge::itemsOf).orEmpty()
        val byId = held.associateBy { it.text("id") }
        val out = LinkedHashMap<String, JsonElement>(raw.orEmpty())
        out["id"] = JsonPrimitive(own.id)
        out["name"] = JsonPrimitive(own.name)
        out["description"] = JsonPrimitive(own.description)
        out.getOrPut("createdAt") { JsonPrimitive(own.updatedAt) }
        out["updatedAt"] = JsonPrimitive(own.updatedAt)
        out.getOrPut("order") { JsonPrimitive(index) }
        out["items"] = JsonArray(own.items.map { byId[it.id] ?: item(it, own.updatedAt) } + held.filterNot(::shown))
        return JsonObject(out)
    }

    private fun item(meta: Meta, addedAt: Long) = JsonObject(
        buildMap {
            put("id", JsonPrimitive(meta.id))
            put("type", JsonPrimitive(if (meta.type == "series") "series" else "movie"))
            put("name", JsonPrimitive(meta.name))
            ProfileSyncMerge.portableImage(meta.poster)?.let { put("poster", JsonPrimitive(it)) }
            put("addedAt", JsonPrimitive(addedAt))
        },
    )

    /** The account's lists as this device's, keeping what it already knows about a title. */
    fun apply(own: List<UserList>, doc: ProfileSyncMerge.RecordDoc): List<UserList> {
        val mine = own.associateBy { it.id }
        val next = doc.items.entries.sortedBy { it.value.number("order") ?: Long.MAX_VALUE }.mapNotNull { (id, raw) ->
            val list = list(id, raw) ?: return@mapNotNull null
            val held = mine[id] ?: return@mapNotNull list
            if (sameList(held, list)) return@mapNotNull held
            val titles = held.items.associateBy { it.id }
            list.copy(items = list.items.map { titles[it.id] ?: it })
        }
        return if (doc.partial) next + own.filter { it.id !in doc.items } else next
    }
}
