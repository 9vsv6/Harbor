package app.harbor.android.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The library as Stremio sent it, with the mark ([[id, mtime], ...]) it was sent for. With the next
 * mark it tells which titles to ask for again, so one title played doesn't bring all of them down.
 *
 * Stremio doesn't document the order it sends titles in. The copy is only built on while the last
 * full answer came in its mark's order; the next full answer is then taken to come in its own mark's
 * order. Otherwise every change is a full download.
 */
internal class StremioLibrary(val mark: JsonElement, val items: List<LibraryItem>) {
    /** The ids to ask for to get from here to [next]; null when everything has to be downloaded. */
    fun changedIn(next: JsonElement): List<String>? {
        val before = rows(mark) ?: return null
        val after = rows(next) ?: return null
        val order = before.keys.iterator()
        for (item in items) {
            do { if (!order.hasNext()) return null } while (order.next() != item.id)
        }
        val changed = after.filter { (id, row) -> before[id] != row }.keys.toList()
        // Past half, little is saved, and a full answer also puts right whatever the copy may have wrong.
        return changed.takeIf { it.size * 2 <= after.size }
    }

    /** What a full answer for [next] would hold, given the [answer] for the [asked] ids; null when it isn't exactly those. */
    fun with(next: JsonElement, asked: List<String>, answer: List<JsonObject>): List<LibraryItem>? {
        val fresh = answer.associateBy { (it["_id"] as? JsonPrimitive)?.content }
        if (answer.size != asked.size || !fresh.keys.containsAll(asked)) return null
        val held = items.associateBy { it.id }
        return rows(next)?.keys?.mapNotNull { id -> fresh[id]?.let(StremioApi::decodeLibraryItem) ?: held[id].takeUnless { id in fresh } }
    }

    /** Every row by its id, in order; null when a row can't be read or an id is there twice. */
    private fun rows(mark: JsonElement): Map<String, JsonElement>? {
        val rows = mark as? JsonArray ?: return null
        val byId = LinkedHashMap<String, JsonElement>(rows.size * 2)
        for (row in rows) {
            val id = (row as? JsonArray)?.getOrNull(0) as? JsonPrimitive ?: return null
            if (row.getOrNull(1).let { it !is JsonPrimitive || it is JsonNull }) return null
            if (byId.put(id.content, row) != null) return null
        }
        return byId
    }
}

/** Keeps the last [StremioLibrary] of one account: as Stremio has it, without what was changed here. */
internal class LibraryCopy {
    @Volatile private var held: Pair<String, StremioLibrary>? = null

    /** [StremioApi.libraryIfChanged], asking only for what changed since the last read where it can. */
    suspend fun read(authKey: String, seen: JsonElement?): Pair<JsonElement, List<LibraryItem>?> {
        val answer = StremioApi.libraryIfChanged(authKey, seen, held = held?.takeIf { it.first == authKey }?.second)
        answer.second?.let { held = authKey to StremioLibrary(answer.first, it) }
        return answer
    }

    fun clear() { held = null }
}
