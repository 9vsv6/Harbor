package app.harbor.android.data.devices

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

private fun JsonObject.number(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }
private fun JsonObject.whole(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.on(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull == true
private fun web(url: String?) = url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

/** The manga reader open on a paired computer (the parts of PC's RemoteMangaState its remote needs). */
data class RemoteReading(
    val scope: String?,
    val title: String,
    val cover: String?,
    val chapterLabel: String,
    val chapterIndex: Int,
    /** From 0. */
    val page: Int,
    val pages: Int,
    val zoom: Double,
    val canZoom: Boolean,
    val rtl: Boolean,
    val mode: String,
    val fit: String,
    val background: String,
    val previousChapter: Int?,
    val nextChapter: Int?,
    /** Null when that reader can't scroll by itself. */
    val scrolling: Boolean?,
    val chapters: List<Chapter>,
    val bookmarks: List<Bookmark>,
) {
    data class Chapter(val index: Int, val label: String)
    /** [page] counts from 1, as PC keeps it. */
    data class Bookmark(val id: String, val chapter: String, val page: Int)

    companion object {
        fun read(o: JsonObject?): RemoteReading? {
            if (o == null || !o.on("open")) return null
            val scroll = o["autoScroll"] as? JsonObject
            val index = o.whole("chapterIndex") ?: 0
            return RemoteReading(
                scope = o.text("scope"), title = o.text("title").orEmpty(), cover = web(o.text("cover")),
                chapterLabel = o.text("chapterLabel").orEmpty(), chapterIndex = index,
                page = (o.whole("pageIndex") ?: 0).coerceAtLeast(0), pages = (o.whole("pageCount") ?: 0).coerceIn(0, 10_000),
                zoom = o.number("zoom") ?: 1.0, canZoom = o.on("canZoom"), rtl = o.on("rtl"),
                mode = o.text("mode").orEmpty(), fit = o.text("fit").orEmpty(), background = o.text("bg").orEmpty(),
                previousChapter = if (o.on("hasPrev")) o.whole("prevChapterIndex") ?: (index - 1) else null,
                nextChapter = if (o.on("hasNext")) o.whole("nextChapterIndex") ?: (index + 1) else null,
                scrolling = scroll?.takeIf { it.on("available") }?.on("running"),
                chapters = (o["chapters"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().take(5_000).mapNotNull {
                    Chapter(it.whole("index") ?: return@mapNotNull null, listOfNotNull(it.text("label"), it.text("title")).distinct().joinToString(" · "))
                }.distinctBy { it.index },
                bookmarks = (o["bookmarks"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().take(500).mapNotNull {
                    Bookmark(it.text("id") ?: return@mapNotNull null, it.text("chapterLabel").orEmpty(), it.whole("page") ?: 0)
                }.distinctBy { it.id },
            )
        }
    }
}

/** The music a paired computer plays (PC RemoteMusicState). */
data class RemoteMusic(val id: String, val title: String, val artist: String, val artwork: String?, val playing: Boolean, val positionSec: Double, val durationSec: Double) {
    companion object {
        fun read(o: JsonObject?): RemoteMusic? = o?.text("id")?.let { id ->
            RemoteMusic(
                id, o.text("title").orEmpty(), o.text("artist").orEmpty(), web(o.text("artwork")), o.text("phase") in setOf("playing", "resolving"),
                o.number("positionSec") ?: 0.0, o.number("durationSec") ?: 0.0,
            )
        }
    }
}
