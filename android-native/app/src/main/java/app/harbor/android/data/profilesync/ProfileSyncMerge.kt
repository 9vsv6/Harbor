package app.harbor.android.data.profilesync

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Merging what this device and the account each changed since they last agreed. Mirrors Harbor PC
 * `src/lib/profile-sync/{merge3,record-doc}.ts` and `src/lib/layout-sync/portable-image.ts`.
 */
object ProfileSyncMerge {
    /**
     * One spelling per value: keys sorted, and 1 the same as 1.0. Devices write the same document with
     * other key orders, and comparing the plain text would have them correct each other forever.
     */
    fun canonical(value: JsonElement?): String = buildString { write(value ?: JsonNull) }

    private fun StringBuilder.write(value: JsonElement) {
        when (value) {
            is JsonObject -> {
                append('{')
                value.entries.sortedBy { it.key }.forEachIndexed { i, (k, v) ->
                    if (i > 0) append(',')
                    append(JsonPrimitive(k)).append(':')
                    write(v)
                }
                append('}')
            }
            is JsonArray -> {
                append('[')
                value.forEachIndexed { i, v ->
                    if (i > 0) append(',')
                    write(v)
                }
                append(']')
            }
            is JsonPrimitive -> {
                val number = if (value.isString || value is JsonNull) null else value.content.toBigDecimalOrNull()
                append(number?.stripTrailingZeros()?.toPlainString() ?: value.toString())
            }
        }
    }

    fun same(a: JsonElement?, b: JsonElement?): Boolean = a == b || (a != null && b != null && canonical(a) == canonical(b))

    /**
     * Two edits of one record, key by key, against the version both started from. A key only this device
     * changed keeps this device's value; everything else takes the account's. Without [base] there is no
     * telling who changed what, so the account wins and this device only adds the keys it lacks.
     */
    fun records(base: Map<String, JsonElement>?, mine: Map<String, JsonElement>, theirs: Map<String, JsonElement>): Map<String, JsonElement> {
        if (base == null) return mine + theirs
        val out = LinkedHashMap(theirs)
        for (key in base.keys + mine.keys) {
            if (same(mine[key], base[key])) continue
            val value = mine[key]
            if (value != null) out[key] = value else out.remove(key)
        }
        return out
    }

    /** Lists travel as records by id. [partial] marks a copy that left some out to fit, so a missing one isn't deleted. */
    data class RecordDoc(val items: Map<String, JsonObject>, val partial: Boolean = false) {
        fun toJson(): JsonObject = JsonObject(
            buildMap {
                put("v", JsonPrimitive(1))
                put("items", JsonObject(items))
                if (partial) put("partial", JsonPrimitive(true))
            },
        )
    }

    /** Also reads the plain array earlier Android versions wrote. */
    fun recordDoc(raw: JsonElement?): RecordDoc? = when (raw) {
        is JsonArray -> RecordDoc(raw.filterIsInstance<JsonObject>().mapNotNull { r -> r.text("id")?.let { it to r } }.toMap())
        is JsonObject -> (raw["items"] as? JsonObject)?.let { items ->
            RecordDoc(
                items.mapNotNull { (id, r) -> (r as? JsonObject)?.let { id to it } }.toMap(),
                (raw["partial"] as? JsonPrimitive)?.contentOrNull == "true",
            )
        }
        else -> null
    }

    fun recordDocs(
        base: RecordDoc?,
        mine: RecordDoc?,
        theirs: RecordDoc,
        mergeItem: (base: JsonObject?, mine: JsonObject, theirs: JsonObject) -> JsonObject,
    ): RecordDoc {
        if (mine == null) return theirs
        val items = LinkedHashMap<String, JsonObject>()
        for (id in theirs.items.keys + mine.items.keys) {
            val was = base?.items?.get(id)
            val a = mine.items[id]
            val b = theirs.items[id]
            when {
                a != null && b != null -> items[id] = when {
                    same(a, b) || (was != null && same(a, was)) -> b
                    was != null && same(b, was) -> a
                    else -> mergeItem(was, a, b)
                }
                // Deleted elsewhere, unless it was edited here since or that copy is known to be partial.
                a != null -> if (was == null || theirs.partial || !same(a, was)) items[id] = a
                b != null -> if (was == null || mine.partial || !same(b, was)) items[id] = b
            }
        }
        return RecordDoc(items, mine.partial || theirs.partial)
    }

    /** Two orders of the same kind of thing: what either side added or removed stays so. */
    fun <T> byId(base: List<T>?, newer: List<T>, older: List<T>, idOf: (T) -> String): List<T> {
        val was = base.orEmpty().mapTo(hashSetOf(), idOf)
        val inNewer = newer.mapTo(hashSetOf(), idOf)
        val inOlder = older.mapTo(hashSetOf(), idOf)
        return newer.filter { idOf(it) in inOlder || idOf(it) !in was } + older.filter { idOf(it) !in inNewer && idOf(it) !in was }
    }

    /** A list and its titles: the later edit names it, and titles added or removed on either side stay so. */
    fun container(base: JsonObject?, mine: JsonObject, theirs: JsonObject): JsonObject {
        val mineNewer = (mine.number("updatedAt") ?: 0L) > (theirs.number("updatedAt") ?: 0L)
        val (newer, older) = if (mineNewer) mine to theirs else theirs to mine
        return JsonObject(newer + ("items" to JsonArray(byId(base?.let(::itemsOf), itemsOf(newer), itemsOf(older)) { it.text("id").orEmpty() })))
    }

    fun itemsOf(container: JsonObject): List<JsonObject> =
        (container["items"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().filter { !it.text("id").isNullOrBlank() }

    /** Drops the oldest records until the document fits. */
    fun fit(doc: RecordDoc, maxBytes: Int): RecordDoc {
        fun size(value: JsonElement) = ProfileSyncLimits.byteLength(value.toString())
        var size = size(doc.toJson())
        if (size <= maxBytes) return doc
        val items = LinkedHashMap(doc.items)
        for ((id, item) in doc.items.entries.sortedBy { it.value.number("updatedAt") ?: 0L }) {
            if (size <= maxBytes - 24) break
            size -= size(item) + size(JsonPrimitive(id)) + 2
            items.remove(id)
        }
        return RecordDoc(items, partial = true)
    }

    /**
     * An image address another device can use and the account may hold. Poster services put the user's
     * key in the address and a home server's address means nothing elsewhere, so those stay here.
     */
    fun portableImage(value: String?): String? {
        if (value == null || value.length > 600) return null
        val uri = runCatching { java.net.URI(value) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        if (uri.scheme != "https" || uri.rawUserInfo != null || uri.rawQuery != null) return null
        if (Regex("ratingposterdb|top-?posters|openposterdb", RegexOption.IGNORE_CASE).containsMatchIn(host)) return null
        if (!Regex("\\.[a-z]{2,}$", RegexOption.IGNORE_CASE).containsMatchIn(host)) return null
        if (Regex("\\.(local|lan|home|internal)$", RegexOption.IGNORE_CASE).containsMatchIn(host)) return null
        return value
    }

    fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    fun JsonObject.number(key: String): Long? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.let { it.longOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toLong() }
}
