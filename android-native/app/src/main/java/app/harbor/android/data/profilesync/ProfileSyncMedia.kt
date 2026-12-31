package app.harbor.android.data.profilesync

import app.harbor.android.data.CharacterFavoriteEntry
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import app.harbor.android.data.PlayQueue
import app.harbor.android.data.Resume
import app.harbor.android.data.UserList
import app.harbor.android.data.ebook.Ebook
import app.harbor.android.data.ebook.EbookPosition
import app.harbor.android.data.ebook.EbookReaderSettings
import app.harbor.android.data.ebook.EbookState
import app.harbor.android.data.iptv.GroupPrefs
import app.harbor.android.data.iptv.PlaylistSource
import app.harbor.android.data.iptv.StoredFavorite
import app.harbor.android.data.manga.MangaBookmark
import app.harbor.android.data.manga.MangaCustomList
import app.harbor.android.data.manga.MangaCustomListItem
import app.harbor.android.data.manga.MangaFavorite
import app.harbor.android.data.manga.MangaProgressEntry
import app.harbor.android.data.manga.ReaderPrefs
import app.harbor.android.data.notifications.Reminder
import app.harbor.android.data.profilesync.ProfileSyncMerge.number
import app.harbor.android.data.profilesync.ProfileSyncMerge.portableImage
import app.harbor.android.data.profilesync.ProfileSyncMerge.text
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/*
 * The libraries and progress Harbor PC keeps in the account (src/lib/layout-sync/{video,portable-stores,
 * ebooks,stores}.ts), in its documents. Two rules hold for all of them:
 *
 *  - What this app has no place for (another kind of record, a field it doesn't know) is handed back as it
 *    came. Only a record this app can hold and no longer has counts as deleted here.
 *  - A record both have keeps the account's wording (name, picture, date added). Two devices that know a title
 *    by different pictures would otherwise correct each other for ever.
 */

data class QueueState(val items: List<PlayQueue.Item> = emptyList(), val resumeId: String? = null)

data class LiveTvState(
    val sources: List<PlaylistSource> = emptyList(),
    val favorites: Map<String, StoredFavorite> = emptyMap(),
    val pins: List<String> = emptyList(),
    val groups: Map<String, GroupPrefs> = emptyMap(),
    val countries: Map<String, List<String>> = emptyMap(),
    val guide: Map<String, String> = emptyMap(),
)

data class MangaReading(val progress: List<MangaProgressEntry> = emptyList(), val read: Map<String, Set<String>> = emptyMap())
data class MangaMarks(val favorites: List<MangaFavorite> = emptyList(), val bookmarks: List<MangaBookmark> = emptyList())
data class ReaderChoices(val manga: ReaderPrefs = ReaderPrefs(), val books: EbookReaderSettings = EbookReaderSettings())

/** [owner] is PC's mark of the Stremio account this belongs to. */
data class WatchState(
    val owner: String,
    val list: List<Meta> = emptyList(),
    val resume: Map<String, Resume> = emptyMap(),
    val watched: Set<String> = emptySet(),
)

sealed class MediaStore<T> {
    data object Favorites : MediaStore<List<Meta>>()
    data object Characters : MediaStore<List<CharacterFavoriteEntry>>()
    data object Queue : MediaStore<QueueState>()
    data object Reminders : MediaStore<List<Reminder>>()
    data object LiveTv : MediaStore<LiveTvState>()
    data object Watch : MediaStore<WatchState>()
    data object Manga : MediaStore<MangaReading>()
    data object MangaMarked : MediaStore<MangaMarks>()
    data object MangaLists : MediaStore<List<MangaCustomList>>()
    data object Books : MediaStore<EbookState>()
    data object Reader : MediaStore<ReaderChoices>()
}

/** The stores behind the sections here. */
interface MediaSyncHost {
    /** Null while [profileId]'s aren't loaded, or don't belong in its documents: then nothing is said and nothing changed. */
    fun <T> read(store: MediaStore<T>, profileId: String): T?
    fun <T> update(store: MediaStore<T>, profileId: String, change: (T) -> T): Boolean

    /** Live TV sources the account has choices for and this device had no playlist for when they came. */
    var waitingTv: Set<String>
}

/** Reads a section from its store and the account's last copy, and puts a merged one back. */
class MediaSection<T>(
    val name: String,
    val store: MediaStore<T>,
    val merge: (base: JsonObject?, mine: JsonObject, theirs: JsonObject) -> JsonObject,
    val read: (value: T, base: JsonElement?, host: MediaSyncHost) -> JsonObject?,
    val apply: (value: T, doc: JsonObject, host: MediaSyncHost) -> T,
)

object ProfileSyncMedia {
    // ---- Documents ----

    private fun str(value: String) = JsonPrimitive(value)
    private fun num(value: Number) = JsonPrimitive(value)
    private fun obj(vararg pairs: Pair<String, JsonElement?>) = JsonObject(pairs.mapNotNull { (k, v) -> v?.let { k to it } }.toMap())
    private fun image(value: String?) = portableImage(value)?.let(::str)
    private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
    private fun JsonObject.real(key: String) = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
    private fun JsonElement?.strings() = (this as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
    private operator fun JsonElement?.plus(more: JsonObject): JsonObject = JsonObject((this as? JsonObject).orEmpty() + more)

    /** The same until midnight, so a record that waits to be sent doesn't look changed at every look. */
    private fun today() = System.currentTimeMillis().let { it - it % 86_400_000L }

    private val badId = Regex("[/\\\\?#@]|%[a-f0-9]{2}|^(?:local|file|content|playback-private|rom|custom):", RegexOption.IGNORE_CASE)

    /** Names every object has in JavaScript: PC refuses them as ids. */
    private val scriptNames = setOf(
        "constructor", "hasOwnProperty", "isPrototypeOf", "propertyIsEnumerable", "toLocaleString", "toString", "valueOf",
        "__proto__", "__defineGetter__", "__defineSetter__", "__lookupGetter__", "__lookupSetter__",
    )

    /** storage-groups.ts id(): an id that names the same thing on every device and holds no address. */
    fun portableId(value: String?): Boolean =
        !value.isNullOrEmpty() && value !in scriptNames && value.length <= 250 && value.none { it.isISOControl() } && !badId.containsMatchIn(value)

    /** feed/daily-rows-types.ts hashStr (FNV-1a over UTF-16). */
    fun hash(value: String): String {
        var h = -2128831035
        for (c in value) h = (h xor c.code) * 16777619
        return (h.toLong() and 0xFFFFFFFFL).toString()
    }

    /** One store within a section: this device's rows, and which of the account's it could hold. */
    private class Kind(val name: String, val own: Map<String, (JsonElement?) -> JsonElement>, val holds: (String, JsonElement) -> Boolean)

    private fun rows(doc: JsonElement?, kind: String): JsonObject =
        (((doc as? JsonObject)?.get("items") as? JsonObject)?.get(kind) as? JsonObject)?.get("rows") as? JsonObject ?: JsonObject(emptyMap())

    private fun held(own: Map<String, (JsonElement?) -> JsonElement>, was: Map<String, JsonElement>, holds: (String, JsonElement) -> Boolean): JsonObject =
        JsonObject(was.filter { (key, row) -> key !in own && !holds(key, row) } + own.mapValues { (key, row) -> row(was[key]) })

    /** Null when neither this device nor the account ever had anything: that is nothing to say, not "nothing left". */
    private fun groups(base: JsonElement?, vararg kinds: Kind): JsonObject? {
        val known = ProfileSyncMerge.recordDoc(base)
        val next = kinds.associate { kind -> kind.name to obj("kind" to str(kind.name), "rows" to held(kind.own, rows(base, kind.name), kind.holds)) }
        if (known == null && next.values.all { (it["rows"] as JsonObject).isEmpty() }) return null
        return ProfileSyncMerge.RecordDoc(known?.items.orEmpty() + next, known?.partial == true).toJson()
    }

    private fun flat(base: JsonElement?, own: Map<String, (JsonElement?) -> JsonElement>, holds: (String, JsonElement) -> Boolean): JsonObject? {
        val known = ProfileSyncMerge.recordDoc(base)
        if (known == null && own.isEmpty()) return null
        return JsonObject((base as? JsonObject).orEmpty() + mapOf("v" to num(1), "items" to held(own, known?.items.orEmpty(), holds)))
    }

    /** Row by row within a store; where both changed one, [resolve] says which stays (the account's, unless told otherwise). */
    private fun groupMerge(resolve: (mine: JsonElement, theirs: JsonElement) -> JsonElement = { _, theirs -> theirs }) =
        fun(base: JsonObject?, mine: JsonObject, theirs: JsonObject): JsonObject {
            val was = base?.get("rows") as? JsonObject
            val a = mine["rows"] as? JsonObject ?: return theirs
            val b = theirs["rows"] as? JsonObject ?: return mine
            val out = LinkedHashMap<String, JsonElement>()
            for (key in b.keys + a.keys) {
                val x = a[key]
                val y = b[key]
                val before = was?.get(key)
                val kept = when {
                    x != null && y != null -> when {
                        ProfileSyncMerge.same(x, y) || (before != null && ProfileSyncMerge.same(x, before)) -> y
                        before != null && ProfileSyncMerge.same(y, before) -> x
                        else -> resolve(x, y)
                    }
                    x != null -> x.takeIf { before == null || !ProfileSyncMerge.same(x, before) }
                    else -> y.takeIf { before == null || !ProfileSyncMerge.same(y, before) }
                }
                if (kept != null) out[key] = kept
            }
            return JsonObject(theirs + ("rows" to JsonObject(out)))
        }

    /** What is held here stays where it is; what is new goes in front (newest first) or at the end. */
    private fun <T> arrange(own: List<T>, next: Map<String, T>, inFront: Boolean, idOf: (T) -> String): List<T> {
        val here = own.mapTo(hashSetOf(), idOf)
        val stay = own.mapNotNull { next[idOf(it)] }
        val fresh = next.filterKeys { it !in here }.values
        return if (inFront) fresh + stay else stay + fresh
    }

    // ---- Titles ----

    private fun type(value: String?) = if (value == "series") "series" else "movie"
    private fun titled(row: JsonElement?) = (row as? JsonObject)?.let { portableId(it.text("id")) && it.text("name") != null } == true
    private fun meta(row: JsonObject) = Meta(id = row.text("id")!!, type = type(row.text("type")), name = row.text("name").orEmpty(), poster = row.text("poster"), background = row.text("background"))

    private fun titleRow(meta: Meta, vararg more: Pair<String, JsonElement?>) =
        obj("id" to str(meta.id), "type" to str(type(meta.type)), "name" to str(meta.name), "poster" to image(meta.poster), *more)

    private fun titles(list: List<Meta>): Map<String, (JsonElement?) -> JsonElement> = list.filter { portableId(it.id) }.associate { meta ->
        meta.id to { was: JsonElement? -> was ?: titleRow(meta, "addedAt" to num(today()), "imdbId" to meta.id.takeIf { it.startsWith("tt") }?.let(::str)) }
    }

    private val holdsTitle = { key: String, row: JsonElement -> titled(row) && (row as JsonObject).text("id") == key }

    private fun applyTitles(own: List<Meta>, rows: JsonObject): List<Meta> {
        val mine = own.associateBy { it.id }
        val next = rows.filter { (k, v) -> holdsTitle(k, v) }.entries.sortedByDescending { (it.value as JsonObject).number("addedAt") ?: 0L }
            .associate { (id, row) -> id to (mine[id] ?: meta(row as JsonObject)) }
        return arrange(own, next + own.filterNot { portableId(it.id) }.associateBy { it.id }, inFront = true) { it.id }
    }

    val favorites = MediaSection(
        "videolists", MediaStore.Favorites, groupMerge(),
        read = { list, base, _ -> groups(base, Kind("favorites", titles(list), holdsTitle)) },
        apply = { list, doc, _ -> applyTitles(list, rows(doc, "favorites")) },
    )

    /** The other half of PC's `videolists`, joined with [favorites] by [ProfileSyncAdapters]. */
    val characters = MediaSection(
        "videolists", MediaStore.Characters, groupMerge(),
        read = { list, base, _ ->
            groups(base, Kind("characters", list.filter { portableId(it.id) }.associate { c ->
                c.id to { was -> was ?: obj("id" to str(c.id), "name" to str(c.name), "addedAt" to num(c.addedAt), "image" to image(c.image)) }
            }, holdsTitle))
        },
        apply = { list, doc, _ ->
            val mine = list.associateBy { it.id }
            val next = rows(doc, "characters").filter { (k, v) -> holdsTitle(k, v) }.mapValues { (id, row) ->
                row as JsonObject
                mine[id] ?: CharacterFavoriteEntry(id, row.text("name").orEmpty(), row.text("image"), row.number("addedAt") ?: 0L)
            }
            arrange(list, next + list.filterNot { portableId(it.id) }.associateBy { it.id }, inFront = false) { it.id }
        },
    )

    // ---- Queue ----

    private fun queued(row: JsonElement?): PlayQueue.Item? {
        val r = row as? JsonObject ?: return null
        val title = (r["meta"] as? JsonObject)?.takeIf(::titled) ?: return null
        val episode = r["episode"] as? JsonObject
        return PlayQueue.Item(
            r.text("id")?.takeIf(::portableId) ?: return null, meta(title),
            episode?.number("season")?.toInt(), episode?.number("episode")?.toInt(), episode?.let { it.text("videoId") ?: videoId(title.text("id")!!, it.number("season"), it.number("episode")) },
            r.number("addedAt") ?: 0L,
        )
    }

    val queue = MediaSection(
        "watchqueue", MediaStore.Queue, groupMerge(),
        read = { state, base, _ ->
            val own = state.items.filter { portableId(it.id) && portableId(it.meta.id) }
            val resume = state.resumeId?.takeIf { id -> own.any { it.id == id } }
            groups(
                base,
                Kind("items", own.associate { item ->
                    item.id to { was ->
                        was ?: obj(
                            "id" to str(item.id), "addedAt" to num(item.addedAt), "meta" to titleRow(item.meta),
                            "episode" to if (item.season != null && item.episode != null)
                                obj("season" to num(item.season), "episode" to num(item.episode), "videoId" to item.videoId?.takeIf(::portableId)?.let(::str)) else null,
                        )
                    }
                }) { key, row -> queued(row)?.id == key },
                Kind(
                    "resume",
                    if (resume != null) mapOf("resumeItemId" to { was: JsonElement? -> if ((was as? JsonPrimitive)?.contentOrNull == resume) was else str(resume) }) else emptyMap(),
                ) { key, row -> key == "resumeItemId" && row !is JsonNull && rows(base, "items").containsKey((row as? JsonPrimitive)?.contentOrNull) },
            )
        },
        apply = { state, doc, _ ->
            val mine = state.items.associateBy { it.id }
            val next = rows(doc, "items").mapNotNull { (id, row) -> queued(row)?.takeIf { it.id == id }?.let { id to (mine[id] ?: it) } }.toMap()
            val items = arrange(state.items, next + state.items.filterNot { portableId(it.id) && portableId(it.meta.id) }.associateBy { it.id }, inFront = false) { it.id }
            val resume = (rows(doc, "resume")["resumeItemId"] as? JsonPrimitive)?.contentOrNull
            // One that can't travel was never in the document; any other was taken out of it on purpose.
            val own = state.resumeId?.takeIf { id -> state.items.any { it.id == id && !(portableId(it.id) && portableId(it.meta.id)) } }
            QueueState(items, listOf(resume, own).firstOrNull { id -> id != null && items.any { it.id == id } })
        },
    )

    // ---- Reminders ----

    val reminders = MediaSection(
        "reminders", MediaStore.Reminders, groupMerge(),
        read = { list, base, _ ->
            groups(base, Kind("titles", list.filter { portableId(it.id) }.associate { r ->
                r.id to { was ->
                    (was ?: obj(
                        "id" to str(r.id), "name" to str(r.name), "type" to str("series"), "poster" to image(r.poster),
                        "createdAt" to num(r.createdAt), "lastNotifiedAt" to num(r.createdAt), "seenKeys" to JsonArray(emptyList()),
                    )) + obj("episodes" to JsonPrimitive(r.episodes), "seasons" to JsonPrimitive(r.seasons), "tone" to str(r.tone))
                }
            }) { key, row -> holdsTitle(key, row) && (row as JsonObject).text("type") == "series" })
        },
        apply = { list, doc, _ ->
            val mine = list.associateBy { it.id }
            val next = rows(doc, "titles").filter { (k, v) -> holdsTitle(k, v) && (v as JsonObject).text("type") == "series" }.mapValues { (id, row) ->
                row as JsonObject
                (mine[id] ?: Reminder(id, row.text("name").orEmpty(), row.text("poster"), createdAt = maxOf(row.number("createdAt") ?: 0L, row.number("lastNotifiedAt") ?: 0L)))
                    .copy(episodes = row.bool("episodes") ?: true, seasons = row.bool("seasons") ?: true, tone = row.text("tone") ?: "chime")
            }
            arrange(list, next + list.filterNot { portableId(it.id) }.associateBy { it.id }, inFront = true) { it.id }
        },
    )

    // ---- Live TV ----

    /** Playlist ids are made up on each device: a source with a name of its own is known by that instead. */
    fun tvAliases(sources: List<PlaylistSource>): Map<String, String> = sources
        .filter { portableId(it.id) && it.name.isNotBlank() }
        .groupBy { "tv-" + hash(it.kind.name.lowercase() + "|" + it.name.trim().lowercase()) }
        .mapNotNull { (alias, same) -> same.singleOrNull()?.let { it.id to alias } }.toMap()

    private fun source(key: String) = key.substringBefore("::")
    private fun renamed(key: String, names: Map<String, String>) = source(key).let { (names[it] ?: it) + key.removePrefix(it) }

    private fun <V> tvRows(own: Map<String, V>, aliases: Map<String, String>, row: (String, V, JsonElement?) -> JsonElement): Map<String, (JsonElement?) -> JsonElement> =
        own.entries.map { (key, value) -> renamed(key, aliases) to value }.filter { portableId(it.first) }
            .associate { (key, value) -> key to { was: JsonElement? -> row(key, value, was) } }

    private fun sent(groups: GroupPrefs) = (groups.pinned + groups.hidden).any(::portableId)

    val liveTv = MediaSection(
        "livetv", MediaStore.LiveTv, groupMerge(),
        read = { tv, base, host ->
            val aliases = tvAliases(tv.sources)
            val local = aliases.values + tv.sources.map { it.id }
            val waiting = host.waitingTv
            // A choice for a playlist that isn't here, or came after the choice did, wasn't dropped here.
            val holds = { key: String, _: JsonElement -> source(key) in local && source(key) !in waiting }
            groups(
                base,
                Kind("favorites", tvRows(tv.favorites, aliases) { key, f, was ->
                    was ?: obj("id" to str(key), "sourceId" to str(source(key)), "name" to str(f.name), "group" to f.group?.let(::str), "tvgId" to f.tvgId?.let(::str), "logo" to (image(f.logo) ?: JsonNull))
                }, holds),
                Kind("pins", tvRows(tv.pins.associateWith { }, aliases) { key, _, was -> was ?: str(key) }, holds),
                Kind("guide", tvRows(tv.guide.filterValues(::portableId), aliases) { _, id, _ -> str(id) }, holds),
                Kind("groups", tvRows(tv.groups.filter { (key, g) -> sent(g) || renamed(key, aliases) in rows(base, "groups") }, aliases) { _, g, was ->
                    val pinned = g.pinned.filter(::portableId)
                    val hidden = g.hidden.filter(::portableId)
                    if (was is JsonObject && was["pinned"].strings() == pinned && was["hidden"].strings() == hidden) was
                    else obj("pinned" to JsonArray(pinned.map(::str)), "hidden" to JsonArray(hidden.map(::str)))
                }, holds),
                Kind("countries", tvRows(tv.countries.filter { (key, codes) -> codes.isNotEmpty() || renamed(key, aliases) in rows(base, "countries") }, aliases) { _, codes, _ -> obj("selected" to JsonArray(codes.map(::str))) }, holds),
            )
        },
        apply = { tv, doc, host ->
            val aliases = tvAliases(tv.sources)
            val names = aliases.entries.associate { (id, alias) -> alias to id }
            val here = tv.sources.mapTo(hashSetOf()) { it.id }
            val kinds = listOf("favorites", "pins", "guide", "groups", "countries").associateWith { rows(doc, it).mapKeys { (k, _) -> renamed(k, names) } }
            host.waitingTv = kinds.values.flatMap { it.keys }.map(::source).filterTo(hashSetOf()) { it !in here }
            /** [left] is what stays here of a choice the document doesn't have: the part that never could be in it. */
            fun <V : Any> put(own: Map<String, V>, kind: String, left: (V) -> V? = { null }, row: (String, JsonElement) -> V?): Map<String, V> {
                val theirs = kinds.getValue(kind).filterKeys { source(it) in here }
                val kept = own.mapNotNull { (key, v) ->
                    val r = theirs[key]
                    val value = if (r != null) row(key, r) ?: v else if (source(key) !in here || !portableId(renamed(key, aliases))) v else left(v)
                    value?.let { key to it }
                }.toMap()
                return kept + theirs.filterKeys { it !in own }.mapNotNull { (key, r) -> row(key, r)?.let { key to it } }
            }
            tv.copy(
                favorites = put(tv.favorites, "favorites") { key, r ->
                    tv.favorites[key] ?: (r as? JsonObject)?.let { StoredFavorite(key, source(key), it.text("name") ?: return@let null, it.text("logo"), it.text("group"), tvgId = it.text("tvgId")) }
                },
                pins = put(tv.pins.associateWith { }, "pins") { _, _ -> }.keys.toList(),
                guide = put(tv.guide, "guide", { v -> v.takeIf { !portableId(it) } }) { _, r -> (r as? JsonPrimitive)?.contentOrNull },
                // A group whose name can't travel keeps what was chosen for it here.
                groups = put(tv.groups, "groups", { g ->
                    GroupPrefs(g.pinned.filterNot(::portableId), g.hidden.filterNot(::portableId)).takeIf { it.pinned.isNotEmpty() || it.hidden.isNotEmpty() }
                }) { key, r ->
                    val own = tv.groups[key] ?: GroupPrefs()
                    GroupPrefs((r as? JsonObject)?.get("pinned").strings() + own.pinned.filterNot(::portableId), (r as? JsonObject)?.get("hidden").strings() + own.hidden.filterNot(::portableId))
                },
                countries = put(tv.countries, "countries") { _, r -> (r as? JsonObject)?.get("selected").strings() },
            )
        },
    )

    // ---- My List, places and watched marks ----

    private val animeId = Regex("^(?:kitsu|mal|anilist|anidb):\\d+$")
    private val animeEpisode = Regex("^((?:kitsu|mal|anilist|anidb):\\d+):(\\d+)$")
    private val seriesEpisode = Regex("^(tt\\d+|tmdb:(?:tv:|series:)?\\d+):(\\d+):(\\d+)$")

    data class Place(val id: String, val season: Int, val episode: Int)

    /** The title, season and episode an episode's id names; an anime cour counts from episode 1 of season 1, as on PC. */
    fun place(videoId: String): Place? =
        seriesEpisode.find(videoId)?.destructured?.let { (id, s, e) -> Place(id, s.toIntOrNull() ?: return null, e.toIntOrNull() ?: return null) }
            ?: animeEpisode.find(videoId)?.destructured?.let { (id, e) -> Place(id, 1, e.toIntOrNull() ?: return null) }

    fun videoId(id: String, season: Number?, episode: Number?): String = when {
        season == null || episode == null -> id
        animeId.matches(id) -> "$id:${episode.toLong()}"
        else -> "$id:${season.toLong()}:${episode.toLong()}"
    }

    private fun positionKey(id: String, season: Int?, episode: Int?) = if (season != null && episode != null) "$id|s${season}e$episode" else id
    private val position = Regex("^(.+)\\|s(\\d+)e(\\d+)$")
    private val override = Regex("^(.+)\\|(\\d+)\\|(\\d+)$")

    private fun placeOf(videoId: String, r: Resume): String {
        val named = place(videoId)
        if (r.metaId == null) return named?.let { positionKey(it.id, it.season, it.episode) } ?: videoId
        return if (r.type == "series" && r.episode != null) positionKey(r.metaId, r.season ?: 1, r.episode) else r.metaId
    }

    private fun watchingEpisode(row: JsonObject): String? {
        val id = row.text("id") ?: return null
        return if (row.text("type") == "series") positionKey(id, row.number("season")?.toInt() ?: 1, row.number("episode")?.toInt() ?: return null) else id
    }

    /** An account's place as one here. Without the title it belongs to it still resumes, but makes no card. */
    private fun resume(key: String, row: JsonObject, watching: JsonObject): Pair<String, Resume>? {
        val ms = row.number("ms")?.takeIf { it > 0 } ?: return null
        val at = position.find(key)
        if (at == null && '|' in key) return null
        val id = at?.groupValues?.get(1) ?: key
        val season = at?.groupValues?.get(2)?.toIntOrNull()
        val episode = at?.groupValues?.get(3)?.toIntOrNull()
        val card = (watching[id] as? JsonObject)?.takeIf { titled(it) && watchingEpisode(it) == key }
        val video = card?.text("videoId")?.takeIf(::portableId) ?: videoId(id, season, episode)
        val share = row.real("pct")?.takeIf { it > 0 && it <= 1 }
        val length = card?.number("durationMs")?.takeIf { it > 0 } ?: share?.let { (ms / it).toLong() } ?: 0L
        val found = Resume(
            ms, length, row.number("t") ?: 0L, card?.text("id"), card?.let { type(it.text("type")) }, card?.text("name"),
            card?.text("poster"), card?.text("background"), season.takeIf { card != null }, episode.takeIf { card != null },
        )
        // Only what comes back under the same key can be kept here: any other would look deleted.
        return (video to found).takeIf { placeOf(video, found) == key }
    }

    private fun marked(key: String, row: JsonElement): String? {
        val (id, s, e) = override.find(key)?.destructured ?: return null
        if ((row as? JsonObject)?.bool("watched") != true) return null
        return videoId(id, s.toIntOrNull() ?: return null, e.toIntOrNull() ?: return null).takeIf { place(it)?.let { p -> "${p.id}|${p.season}|${p.episode}" } == key }
    }

    private fun date(row: JsonElement): Long = (row as? JsonObject)?.let { r ->
        r.number("at") ?: r.number("t") ?: ((r["actual"] as? JsonObject)?.number("playedAt"))
    } ?: (row as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.toLong() ?: 0L

    /** A card whose place was here and is gone. One without a place (PC's next episode) is PC's to keep. */
    private fun dropped(base: JsonElement?, places: Set<String>, cards: JsonObject, row: JsonElement): Boolean {
        val key = (row as? JsonObject)?.let(::watchingEpisode) ?: return false
        return key !in places && (rows(base, "positions")[key] as? JsonObject)?.let { resume(key, it, cards) } != null
    }

    /** An episode watched to its end leaves its card finished, from which PC goes on to the next one. */
    private fun finishedHere(base: JsonElement?, places: Set<String>, cards: JsonObject, watched: Set<String>): Map<String, (JsonElement?) -> JsonElement> =
        cards.filter { (_, row) ->
            dropped(base, places, cards, row) && (row as JsonObject).text("type") == "series" && (row.number("durationMs") ?: 0L) > 0 &&
                videoId(row.text("id")!!, row.number("season") ?: 1, row.number("episode")).let { it in watched || row.text("videoId") in watched }
        }.mapValues { { was: JsonElement? -> was + obj("positionMs" to (was as JsonObject)["durationMs"]) } }

    val watch = MediaSection(
        "watchstate", MediaStore.Watch, groupMerge { mine, theirs -> if (date(mine) > date(theirs)) mine else theirs },
        read = { state, base, _ ->
            val cards = rows(base, "watching")
            val places = state.resume.entries.map { (video, r) -> Triple(placeOf(video, r), video, r) }.filter { portableId(it.first) }.sortedBy { it.third.updatedAt }.associateBy { it.first }
            val latest = places.values.filter { it.third.metaId != null && !it.third.name.isNullOrBlank() }.groupBy { it.third.metaId!! }.mapValues { (_, all) -> all.maxBy { it.third.updatedAt } }
            val flags = rows(base, "flags")
            val films = rows(base, "movies")
            val movies = state.watched.filter { portableId(it) && place(it) == null }
            val episodes = state.watched.mapNotNull(::place)
            groups(
                base,
                Kind("owner-" + state.owner, emptyMap()) { _, _ -> false },
                Kind("list", titles(state.list), holdsTitle),
                Kind("positions", places.mapValues { (_, it) ->
                    { was ->
                        val r = it.third
                        if (was is JsonObject && was.number("t") == r.updatedAt) was
                        else was + obj("ms" to num(r.positionMs), "t" to num(r.updatedAt), "pct" to r.durationMs.takeIf { d -> d > 0 }?.let { d -> num((r.positionMs.toDouble() / d).coerceIn(0.0, 1.0)) })
                    }
                }) { key, row -> (row as? JsonObject)?.let { resume(key, it, cards) } != null },
                Kind("watching", finishedHere(base, places.keys, cards, state.watched) + latest.mapValues { (id, it) ->
                    { was: JsonElement? ->
                        val (_, video, r) = it
                        if (was is JsonObject && (was.number("t") ?: 0L) >= r.updatedAt) was
                        else was + obj(
                            "id" to str(id), "type" to str(type(r.type)), "name" to str(r.name.orEmpty()), "poster" to ((was as? JsonObject)?.get("poster") ?: image(r.poster)),
                            "background" to ((was as? JsonObject)?.get("background") ?: image(r.background)), "source" to str("library"),
                            "season" to r.season?.let(::num), "episode" to r.episode?.let(::num), "videoId" to video.takeIf(::portableId)?.let(::str),
                            "positionMs" to num(r.positionMs), "durationMs" to num(r.durationMs), "t" to num(r.updatedAt),
                        )
                    }
                }) { _, row -> dropped(base, places.keys, cards, row) },
                Kind("movies", movies.filter { it in films || it !in flags }.associateWith { id -> { was: JsonElement? -> was ?: str(id) } }) { key, _ -> portableId(key) && place(key) == null },
                Kind("flags", movies.filter { it in flags }.associateWith { id -> { was: JsonElement? -> was ?: str(id) } }) { key, _ -> portableId(key) && place(key) == null },
                Kind("overrides", episodes.associate { p ->
                    "${p.id}|${p.season}|${p.episode}" to { was ->
                        if ((was as? JsonObject)?.bool("watched") == true) was
                        else obj("watched" to JsonPrimitive(true), "at" to num(maxOf(today(), ((was as? JsonObject)?.number("at") ?: 0L) + 1)))
                    }
                }) { key, row -> marked(key, row) != null },
            )
        },
        apply = { state, doc, _ ->
            val cards = rows(doc, "watching")
            val mine = state.resume.entries.associateBy { (video, r) -> placeOf(video, r) }
            val theirs = rows(doc, "positions").mapNotNull { (key, row) ->
                row as? JsonObject ?: return@mapNotNull null
                val own = mine[key]
                val here = own?.takeIf { it.value.updatedAt == row.number("t") }?.toPair()
                val incoming = resume(key, row, cards)
                (here ?: if (own != null && incoming != null && incoming.second.metaId == null) own.key to own.value.copy(positionMs = incoming.second.positionMs, updatedAt = incoming.second.updatedAt)
                else incoming)?.let { key to it }
            }.toMap()
            val marks = (rows(doc, "movies").keys + rows(doc, "flags").keys).filter { portableId(it) && place(it) == null } + rows(doc, "overrides").mapNotNull { (k, v) -> marked(k, v) }
            state.copy(
                list = applyTitles(state.list, rows(doc, "list")),
                resume = state.resume.filter { (video, r) -> !portableId(placeOf(video, r)) } + theirs.values,
                watched = state.watched.filter { !portableId(it) }.toSet() + marks,
            )
        },
    )

    /** Films and shows of another Stremio account must not mix with this one's, so the document names whose it is. */
    fun foreign(doc: JsonElement?, owner: String): Boolean =
        ProfileSyncMerge.recordDoc(doc)?.items.orEmpty().keys.any { it.startsWith("owner-") && it != "owner-$owner" }

    // ---- Manga ----

    private val full = Json(Net.json) { encodeDefaults = true }
    private fun <T> wire(serializer: KSerializer<T>, value: T): JsonObject {
        val all = full.encodeToJsonElement(serializer, value) as JsonObject
        return JsonObject(all.filterKeys { it != "cover" } + obj("cover" to image(all.text("cover"))))
    }
    private fun <T> local(serializer: KSerializer<T>, value: JsonElement?): T? = (value as? JsonObject)?.let { runCatching { Net.json.decodeFromJsonElement(serializer, it) }.getOrNull() }

    private fun progress(row: JsonElement?, id: String) = local(MangaProgressEntry.serializer(), (row as? JsonObject)?.get("p"))?.takeIf { it.id == id && it.title.isNotBlank() }

    /** Which sources PC has installed rides along in `sources`; it runs others' code, so it is handed on and not acted on. */
    val manga = MediaSection(
        "manga", MediaStore.Manga,
        merge = { base, mine, theirs ->
            val a = mine["p"] as? JsonObject
            val b = theirs["p"] as? JsonObject
            val p = if ((a?.number("updatedAt") ?: 0L) > (b?.number("updatedAt") ?: 0L)) a else b ?: a
            val r = ProfileSyncMerge.byId(base?.get("r")?.strings(), theirs["r"].strings(), mine["r"].strings()) { it }
            obj("p" to p, "r" to r.takeIf { it.isNotEmpty() }?.let { JsonArray(it.map(::str)) })
        },
        read = { state, base, _ ->
            val places = state.progress.associateBy { it.id }
            flat(base, (places.keys + state.read.keys).associateWith { id ->
                { was ->
                    was as JsonObject?
                    val own = places[id]
                    val before = was?.get("p") as? JsonObject
                    val chapters = was?.get("r").strings()
                    val read = state.read[id].orEmpty()
                    obj(
                        "p" to if (own == null) before.takeIf { progress(was, id) == null } else if (before?.number("updatedAt") == own.updatedAt) before
                        else JsonObject(before.orEmpty() - "scroll" + wire(MangaProgressEntry.serializer(), own).let { if (before != null && own.cover == null) it - "cover" else it }),
                        "r" to (if (chapters.size == read.size && chapters.toSet() == read) was?.get("r") else JsonArray((chapters.filter { it in read } + (read - chapters.toSet())).map(::str)))?.takeIf { read.isNotEmpty() },
                    )
                }
            }) { id, row -> progress(row, id) != null || ((row as? JsonObject)?.get("p") == null) }
        },
        apply = { state, doc, _ ->
            val places = state.progress.associateBy { it.id }
            val items = ProfileSyncMerge.recordDoc(doc)?.items.orEmpty()
            val next = items.mapNotNull { (id, row) ->
                val held = places[id]
                val theirs = progress(row, id) ?: return@mapNotNull null
                if (held?.updatedAt == theirs.updatedAt) held else theirs.copy(cover = theirs.cover ?: held?.cover)
            }
            MangaReading(next.sortedByDescending { it.updatedAt }, items.mapValues { (_, row) -> row["r"].strings().toSet() }.filterValues { it.isNotEmpty() })
        },
    )

    private fun favorite(key: String, row: JsonElement?) = local(MangaFavorite.serializer(), (row as? JsonObject)?.get("f"))?.takeIf { key == "f:${it.id}" }
    private fun bookmark(key: String, row: JsonElement?) = local(MangaBookmark.serializer(), (row as? JsonObject)?.get("b"))?.takeIf { key == "b:${it.id}" }

    val mangaMarks = MediaSection(
        "mangafav", MediaStore.MangaMarked, merge = { _, _, theirs -> theirs },
        read = { state, base, _ ->
            flat(
                base,
                state.favorites.associate { f -> "f:${f.id}" to { was: JsonElement? -> was ?: obj("f" to wire(MangaFavorite.serializer(), f)) } } +
                    state.bookmarks.associate { b ->
                        "b:${b.id}" to { was: JsonElement? ->
                            val held = bookmark("b:${b.id}", was)
                            if (held != null && held.name == b.name && held.page == b.page && held.chapterId == b.chapterId) was!! else obj("b" to wire(MangaBookmark.serializer(), b))
                        }
                    },
            ) { key, row -> favorite(key, row) != null || bookmark(key, row) != null }
        },
        apply = { state, doc, _ ->
            val items = ProfileSyncMerge.recordDoc(doc)?.items.orEmpty()
            val favorites = state.favorites.associateBy { it.id }
            val bookmarks = state.bookmarks.associateBy { it.id }
            MangaMarks(
                arrange(state.favorites, items.mapNotNull { (k, v) -> favorite(k, v) }.associate { it.id to (favorites[it.id] ?: it) }, inFront = true) { it.id },
                items.mapNotNull { (k, v) -> bookmark(k, v) }.map { it.copy(cover = it.cover ?: bookmarks[it.id]?.cover) }.sortedByDescending { it.createdAt },
            )
        },
    )

    val mangaLists = MediaSection(
        "mangalists", MediaStore.MangaLists, ProfileSyncMerge::container,
        read = { lists, base, _ ->
            SyncedLists.read(lists.map { l -> UserList(l.id, l.name, l.items.map { Meta(id = it.id, type = "manga", name = it.title, poster = it.cover) }, updatedAt = maxOf(l.updatedAt, l.createdAt)) }, base, manga = true)
        },
        apply = { lists, doc, _ ->
            val mine = lists.associateBy { it.id }
            val before = lists.map { l -> UserList(l.id, l.name, l.items.map { Meta(id = it.id, type = "manga", name = it.title, poster = it.cover) }, updatedAt = maxOf(l.updatedAt, l.createdAt)) }
            SyncedLists.apply(before, ProfileSyncMerge.recordDoc(doc)!!, manga = true).map { l ->
                val held = mine[l.id]
                val items = held?.items.orEmpty().associateBy { it.id }
                MangaCustomList(l.id, l.name, l.items.map { items[it.id] ?: MangaCustomListItem(it.id, it.name, it.poster, l.updatedAt) }, held?.createdAt ?: l.updatedAt, l.updatedAt)
            }
        },
    )

    // ---- eBooks ----

    private val catalogBook = Regex("^(anilist|wikidata|openlibrary|googlebooks):([\\w.-]+)$")
    private val sourceBook = Regex("^source:([^:]+):(.+)$")
    private val ownSourceBook = Regex("^((?:html|plugin):.+):([^:]+)$")
    private val badPublicId = Regex("[\\\\?#@]|://|file:|^local:|^[a-z]:/|^//|^/(?:home|users|storage|sdcard|mnt|var|data)/|%[a-f0-9]{2}", RegexOption.IGNORE_CASE)

    private fun publicId(value: String) = value.isNotEmpty() && value.length <= 1024 &&
        if (value.startsWith("https:", ignoreCase = true)) portableImage(value) != null && '#' !in value else !badPublicId.containsMatchIn(value)

    private fun decode(value: String) = runCatching { java.net.URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrNull()

    /** encodeURIComponent, which is what Uri.encode does too. */
    private fun encode(value: String) = buildString {
        for (b in value.toByteArray()) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-_.!~*'()") append(c) else append('%').append("%02X".format(c.code))
        }
    }

    /** This app's id of a book as PC writes it, or null for one that only this device can open. */
    fun bookToWire(id: String): String? {
        catalogBook.find(id)?.let { m -> return id.takeIf { id.length <= 235 && (m.groupValues[1] != "anilist" || m.groupValues[2].all(Char::isDigit)) } }
        val (provider, item) = ownSourceBook.find(id)?.destructured ?: return null
        val plain = decode(item) ?: return null
        if (!Regex("[\\w:.-]+").matches(provider) || !publicId(provider) || !publicId(plain)) return null
        return "source:${encode(provider)}:${encode(plain)}".takeIf { it.length <= 235 && bookFromWire(it) == id }
    }

    fun bookFromWire(id: String): String? {
        catalogBook.find(id)?.let { return id }
        val (provider, item) = sourceBook.find(id)?.destructured ?: return null
        val source = decode(provider)?.takeIf { it.startsWith("html:") || it.startsWith("plugin:") } ?: return null
        return "$source:${encode(decode(item) ?: return null)}"
    }

    private fun bookRow(book: Ebook, wire: String): JsonObject {
        val catalog = catalogBook.find(wire)?.destructured
        return obj(
            "id" to str(wire), "source" to str(wire.substringBefore(':')),
            *when (catalog?.component1()) {
                null -> arrayOf("providerId" to str(book.id.substringBeforeLast(':')), "sourceItemId" to str(decode(book.id.substringAfterLast(':')).orEmpty()))
                "anilist" -> arrayOf("anilistId" to num(catalog.component2().toLong()))
                "googlebooks" -> arrayOf("googleBooksId" to str(catalog.component2()))
                "openlibrary" -> arrayOf("openLibraryId" to str(catalog.component2()))
                else -> arrayOf("wikidataId" to str(catalog.component2()))
            },
            "title" to str(book.title), "authors" to JsonArray(book.authors.map(::str)), "cover" to image(book.cover),
            "description" to str(""), "genres" to JsonArray(emptyList()), "year" to book.year?.let(::num),
        )
    }

    private fun book(row: JsonElement?): Ebook? {
        val r = row as? JsonObject ?: return null
        val wire = r.text("id") ?: return null
        val id = bookFromWire(wire)?.takeIf { bookToWire(it) == wire } ?: return null
        val catalog = catalogBook.find(wire)?.destructured
        val item = catalog?.component2() ?: decode(id.substringAfterLast(':')).orEmpty()
        val shop = catalog?.component1()
        return Ebook(
            id, r.text("title")?.takeIf { it.isNotBlank() } ?: return null, r["authors"].strings(), r.text("cover"), year = r.number("year")?.toInt(),
            providerId = shop ?: id.substringBeforeLast(':'), sourceItemId = item, anilistId = item.toIntOrNull().takeIf { shop == "anilist" },
            googleBooksId = item.takeIf { shop == "googlebooks" }, openLibraryId = item.takeIf { shop == "openlibrary" }, wikidataId = item.takeIf { shop == "wikidata" },
        )
    }

    private fun shelves(state: EbookState) = listOf(state.library, state.favorites, state.readLater)
    private fun shelf(key: String) = key.substringBefore(':').toIntOrNull()?.takeIf { it in 0..2 }

    val books = MediaSection(
        "ebooks", MediaStore.Books, merge = { _, _, theirs -> theirs },
        read = { state, base, _ ->
            val byId = state.books.associateBy { it.id }
            flat(base, shelves(state).flatMapIndexed { i, ids ->
                ids.mapNotNull { id ->
                    val own = byId[id] ?: return@mapNotNull null
                    val wire = bookToWire(id) ?: return@mapNotNull null
                    "$i:$wire" to { was: JsonElement? -> was ?: bookRow(own, wire) }
                }
            }.toMap()) { key, row -> shelf(key) != null && book(row) != null && (row as JsonObject).text("id") == key.substringAfter(':') }
        },
        apply = { state, doc, _ ->
            val items = ProfileSyncMerge.recordDoc(doc)?.items.orEmpty()
            val found = items.mapNotNull { (key, row) -> book(row)?.takeIf { row.text("id") == key.substringAfter(':') }?.let { (shelf(key) ?: return@mapNotNull null) to it } }
            val next = shelves(state).mapIndexed { i, own ->
                val theirs = found.filter { it.first == i }.map { it.second.id }
                val known = state.books.mapTo(hashSetOf()) { it.id }
                own.filterTo(linkedSetOf()) { it in theirs || bookToWire(it) == null || it !in known } + theirs
            }
            val here = state.books.mapTo(hashSetOf()) { it.id }
            state.copy(
                library = next[0], favorites = next[1], readLater = next[2],
                books = state.books + found.map { it.second }.distinctBy { it.id }.filter { it.id !in here },
            )
        },
    )

    private fun place(row: JsonElement?): JsonObject? = ((row as? JsonObject)?.get("resume") as? JsonObject)?.takeIf { it.text("chapterId")?.let(::publicId) == true && (it.number("updatedAt") ?: 0L) > 0 }

    /** Bookmarks count lines of PC's own page layout, so they are carried and not shown. */
    val reading = MediaSection(
        "ebookreader", MediaStore.Books,
        merge = { base, mine, theirs ->
            val later = if ((place(mine)?.number("updatedAt") ?: 0L) > (place(theirs)?.number("updatedAt") ?: 0L)) mine else theirs
            fun marks(row: JsonObject?) = (row?.get("bookmarks") as? JsonArray)?.filterIsInstance<JsonObject>()
            later + obj("bookmarks" to JsonArray(ProfileSyncMerge.byId(marks(base), marks(theirs).orEmpty(), marks(mine).orEmpty()) { it.text("id").orEmpty() }))
        },
        read = { state, base, _ ->
            flat(base, state.positions.entries.mapNotNull { (id, at) ->
                val wire = bookToWire(id)?.takeIf { at.updatedAt > 0 && publicId(at.chapterId) } ?: return@mapNotNull null
                wire to { was: JsonElement? ->
                    val before = place(was)
                    if (was != null && before?.number("updatedAt") == at.updatedAt) was
                    else JsonObject((was as? JsonObject).orEmpty() - "line") + obj(
                        "resume" to obj(
                            "chapterId" to str(at.chapterId), "chapterTitle" to (before?.get("chapterTitle")?.takeIf { before.text("chapterId") == at.chapterId } ?: str("")),
                            "updatedAt" to num(at.updatedAt), "chapterProgress" to num((at.progress * 100).toInt()), "chapterIndex" to num(at.chapter), "totalChapters" to before?.get("totalChapters"),
                        ),
                        "line" to num(0), "bookmarks" to ((was as? JsonObject)?.get("bookmarks") ?: JsonArray(emptyList())),
                    )
                }
            }.toMap()) { key, row -> bookFromWire(key)?.let(::bookToWire) == key && place(row) != null && ((row as JsonObject)["bookmarks"] as? JsonArray).isNullOrEmpty() }
        },
        apply = { state, doc, _ ->
            val items = ProfileSyncMerge.recordDoc(doc)?.items.orEmpty()
            val theirs = items.mapNotNull { (key, row) ->
                val id = bookFromWire(key)?.takeIf { bookToWire(it) == key } ?: return@mapNotNull null
                val at = place(row) ?: return@mapNotNull null
                val held = state.positions[id]
                val when_ = at.number("updatedAt")!!
                id to if (held?.updatedAt == when_) held
                else EbookPosition(at.number("chapterIndex")?.toInt() ?: held?.chapter ?: 0, ((at.real("chapterProgress") ?: 0.0) / 100).toFloat().coerceIn(0f, 1f), when_, held?.finished == true, at.text("chapterId")!!)
            }.toMap()
            state.copy(positions = state.positions.filter { (id, at) -> id in theirs || bookToWire(id)?.takeIf { at.updatedAt > 0 && publicId(at.chapterId) } == null } + theirs)
        },
    )

    // ---- Reader settings ----

    /** Its value here, its value in a fresh reader, and how an account's is taken over (null: not one this app has). */
    private class Pref(val value: JsonPrimitive, val plain: JsonPrimitive, val put: (ReaderChoices, JsonPrimitive) -> ReaderChoices?)

    private fun mangaPrefs(all: ReaderChoices): Map<String, Pref> {
        val m = all.manga
        val d = ReaderPrefs()
        fun words(value: String, plain: String, known: List<String>, put: (ReaderPrefs, String) -> ReaderPrefs) =
            Pref(str(value), str(plain)) { c, v -> v.contentOrNull?.takeIf { v.isString && it in known }?.let { c.copy(manga = put(c.manga, it)) } }
        fun flag(value: Boolean, plain: Boolean, put: (ReaderPrefs, Boolean) -> ReaderPrefs) =
            Pref(JsonPrimitive(value), JsonPrimitive(plain)) { c, v -> v.booleanOrNull?.takeIf { !v.isString }?.let { c.copy(manga = put(c.manga, it)) } }
        return mapOf(
            "mode" to words(m.mode, d.mode, app.harbor.android.data.manga.ReaderMode.entries.map { it.id }) { p, v -> p.copy(mode = v) },
            "fit" to words(m.fit, d.fit, app.harbor.android.data.manga.ReaderFit.entries.map { it.id }) { p, v -> p.copy(fit = v) },
            "bg" to words(m.bg, d.bg, app.harbor.android.data.manga.ReaderBg.entries.map { it.id }) { p, v -> p.copy(bg = v) },
            "doubleGap" to Pref(num(m.doubleGap), num(d.doubleGap)) { c, v -> v.doubleOrNull?.takeIf { !v.isString }?.let { c.copy(manga = c.manga.copy(doubleGap = it.toInt().coerceIn(0, 200))) } },
            "rtl" to flag(m.rtl, d.rtl) { p, v -> p.copy(rtl = v) },
            "autoNextChapter" to flag(m.autoNextChapter, d.autoNextChapter) { p, v -> p.copy(autoNextChapter = v) },
            "smartSpreads" to flag(m.smartSpreads, d.smartSpreads) { p, v -> p.copy(smartSpreads = v) },
            "singleCover" to flag(m.singleCover, d.singleCover) { p, v -> p.copy(singleCover = v) },
            "flipSound" to flag(m.flipSound, d.flipSound) { p, v -> p.copy(flipSound = v) },
            "focusMode" to flag(m.focusMode, d.focusMode) { p, v -> p.copy(focusMode = v) },
            "cropBorders" to flag(m.cropBorders, d.cropBorders) { p, v -> p.copy(cropBorders = v) },
            "hideChapterEndHint" to flag(m.hideChapterEndHint, d.hideChapterEndHint) { p, v -> p.copy(hideChapterEndHint = v) },
            "enablePageDownload" to flag(m.enablePageDownload, d.enablePageDownload) { p, v -> p.copy(enablePageDownload = v) },
        )
    }

    private fun bookPrefs(all: ReaderChoices): Map<String, Pref> {
        val b = all.books
        val d = EbookReaderSettings()
        fun words(value: String, plain: String, known: List<String>, put: (EbookReaderSettings, String) -> EbookReaderSettings) =
            Pref(str(value), str(plain)) { c, v -> v.contentOrNull?.takeIf { v.isString && it in known }?.let { c.copy(books = put(c.books, it)) } }
        fun flag(value: Boolean, plain: Boolean, put: (EbookReaderSettings, Boolean) -> EbookReaderSettings) =
            Pref(JsonPrimitive(value), JsonPrimitive(plain)) { c, v -> v.booleanOrNull?.takeIf { !v.isString }?.let { c.copy(books = put(c.books, it)) } }
        fun count(value: Int, plain: Int, range: IntRange, put: (EbookReaderSettings, Int) -> EbookReaderSettings) =
            Pref(num(value), num(plain)) { c, v -> v.doubleOrNull?.takeIf { !v.isString }?.toInt()?.takeIf { it in range }?.let { c.copy(books = put(c.books, it)) } }
        return mapOf(
            "direction" to words(b.direction, d.direction, listOf("auto", "ltr", "rtl")) { p, v -> p.copy(direction = v) },
            "background" to words(b.background, d.background, listOf("dark", "dim", "light")) { p, v -> p.copy(background = v) },
            "font" to words(b.font, d.font, listOf("literary", "arabic", "classic", "system")) { p, v -> p.copy(font = v) },
            "fontSize" to count(b.fontSize, d.fontSize, 8..72) { p, v -> p.copy(fontSize = v) },
            "brightness" to count(b.brightness, d.brightness, 10..200) { p, v -> p.copy(brightness = v) },
            "focusMode" to flag(b.focusMode, d.focusMode) { p, v -> p.copy(focusMode = v) },
            "pageTurnSound" to flag(b.pageTurnSound, d.pageTurnSound) { p, v -> p.copy(pageTurnSound = v) },
        )
    }

    /** A choice this app doesn't have ("custom" fonts, a mode of PC's) stays as the account has it. */
    private fun prefRows(all: ReaderChoices, prefs: Map<String, Pref>, was: JsonObject, prefsOf: (ReaderChoices) -> Map<String, Pref>): Map<String, (JsonElement?) -> JsonElement> =
        prefs.filter { (key, pref) ->
            val theirs = was[key] as? JsonPrimitive
            val usable = pref.put(all, pref.value) != null
            if (theirs == null) usable && pref.value != pref.plain
            else usable && pref.put(all, theirs)?.let { prefsOf(it).getValue(key).value != pref.value } == true
        }.mapValues { (_, pref) -> { _: JsonElement? -> pref.value } }

    val reader = MediaSection(
        "readerprefs", MediaStore.Reader, groupMerge(),
        read = { all, base, _ ->
            groups(
                base,
                Kind("manga", prefRows(all, mangaPrefs(all), rows(base, "manga"), ::mangaPrefs)) { _, _ -> false },
                Kind("ebooks", prefRows(all, bookPrefs(all), rows(base, "ebooks"), ::bookPrefs)) { _, _ -> false },
            )
        },
        apply = { all, doc, _ ->
            var next = all
            for ((kind, prefs) in listOf("manga" to mangaPrefs(all), "ebooks" to bookPrefs(all))) {
                val rows = rows(doc, kind)
                for ((key, pref) in prefs) (rows[key] as? JsonPrimitive)?.let { value -> pref.put(next, value)?.let { next = it } }
            }
            next
        },
    )

    val everywhere: List<List<MediaSection<*>>> = listOf(listOf(favorites, characters), listOf(watch), listOf(queue), listOf(reminders), listOf(liveTv))

    /** Manga and eBooks are for phones and tablets. */
    val handheld: List<List<MediaSection<*>>> = listOf(listOf(mangaLists), listOf(manga), listOf(mangaMarks), listOf(books), listOf(reading), listOf(reader))

    /** One adapter for the stores that share a document. */
    fun adapter(parts: List<MediaSection<*>>, host: () -> MediaSyncHost?, baseOf: (section: String, profileId: String) -> JsonElement?): SectionAdapter {
        fun <T> read(part: MediaSection<T>, profileId: String, base: JsonElement?, media: MediaSyncHost): Pair<Boolean, JsonObject?> {
            val value = media.read(part.store, profileId) ?: return false to null
            if (value is WatchState && foreign(base, value.owner)) return false to null
            return true to part.read(value, base, media)
        }
        fun <T> write(part: MediaSection<T>, profileId: String, doc: JsonObject, media: MediaSyncHost): Boolean {
            val before = media.read(part.store, profileId) ?: return false
            if (before is WatchState && foreign(doc, before.owner)) return false
            // Worked out again on what is there when it is written, so a change made meanwhile isn't undone.
            return part.apply(before, doc, media) == before || media.update(part.store, profileId) { part.apply(it, doc, media) }
        }
        val section = parts.first().name
        return SectionAdapter(
            read = read@{ profileId ->
                val media = host() ?: return@read null
                val base = baseOf(section, profileId)
                var doc: JsonElement? = base
                for (part in parts) {
                    val (loaded, next) = read(part, profileId, doc, media)
                    if (!loaded) return@read null
                    if (next != null) doc = next
                }
                doc
            },
            // The first copy names the Stremio account for good. Before signing in there is none to name, and
            // a document marked "guest" would shut out the account signed in to a minute later.
            canPush = { profileId ->
                section != "watchstate" || baseOf(section, profileId) != null || (host()?.read(MediaStore.Watch, profileId)?.owner ?: "guest") != "guest"
            },
            write = write@{ profileId, value ->
                val media = host() ?: return@write false
                if (ProfileSyncMerge.recordDoc(value) == null) return@write false
                parts.all { write(it, profileId, value as? JsonObject ?: return@write false, media) }
            },
            merge = { local, incoming, base ->
                val theirs = ProfileSyncMerge.recordDoc(incoming)
                val mine = ProfileSyncMerge.recordDoc(local)
                if (theirs == null) local
                else if (mine == null) incoming
                else {
                    val merged = ProfileSyncMerge.recordDocs(ProfileSyncMerge.recordDoc(base), mine, theirs, parts.first().merge).toJson()
                    // What a document holds beside its records ("sources") is only ever PC's to change.
                    JsonObject((incoming as? JsonObject).orEmpty() - "partial" + merged)
                }
            },
        )
    }
}
