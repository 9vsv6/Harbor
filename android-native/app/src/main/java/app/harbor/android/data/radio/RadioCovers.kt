package app.harbor.android.data.radio

import app.harbor.android.data.Net
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.text.Normalizer
import java.util.Collections
import java.util.Locale

/**
 * The cover of the song a station says it's playing. Stations that send a picture are believed;
 * for the rest, "Artist - Title" is looked up in Apple's public song search, which needs no account.
 * Only a result with that artist and title counts: a wrong cover is worse than the station's logo.
 */
object RadioCovers {
    private const val KEEP = 200
    private val IMAGE = Regex("""^https?://[^\s?]+\.(jpe?g|png|webp)(\?\S*)?$""", RegexOption.IGNORE_CASE)
    private val DASH = Regex("""\s+[-–—]\s+""")
    private val ASIDE = Regex("""\(.*?\)|\[.*?]""")
    private val GUEST = Regex("""\s+(feat|ft|featuring|vs)\.?\s.*$""", RegexOption.IGNORE_CASE)
    private val SEVERAL = Regex("""\s*[,&;/]\s*|\s+x\s+""", RegexOption.IGNORE_CASE)
    private val EDIT = Regex("""( (radio edit|radio version|single version|album version|original mix|original version|remaster(ed)?|edit|\d{4}))+$""")
    private val MARKS = Regex("""\p{M}+""")
    private val OTHER = Regex("""[^\p{L}\p{N}]+""")

    /** What was looked up, "" where there's no cover. */
    private val kept: MutableMap<String, String> = Collections.synchronizedMap(object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > KEEP
    })

    /** A picture's address as the station sent it with the song. */
    fun sent(url: String?): String? = url?.trim()?.takeIf(IMAGE::matches)

    suspend fun find(song: String): String? {
        val (one, two) = parts(song) ?: return null
        val key = plain("$one $two")
        kept[key]?.let { return it.ifEmpty { null } }
        val url = "https://itunes.apple.com/search".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("media", "music").addQueryParameter("entity", "song").addQueryParameter("limit", "8").addQueryParameter("term", "$one $two").build()
        return try {
            pick(Net.parseElement(Net.get(url.toString(), maxBytes = 500_000)), one, two).also { kept[key] = it.orEmpty() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** The artist and the title, or null for a show, an ad or a slogan. */
    internal fun parts(song: String): Pair<String, String>? {
        val halves = song.split(DASH, limit = 2).map { it.replace(ASIDE, " ").replace(GUEST, "").trim() }
        if (halves.size < 2 || halves.any { plain(it).length < 2 }) return null
        return halves[0] to halves[1]
    }

    internal fun pick(json: JsonElement, one: String, two: String): String? =
        ((json as? JsonObject)?.get("results") as? JsonArray).orEmpty().firstNotNullOfOrNull { row ->
            val o = row as? JsonObject ?: return@firstNotNullOfOrNull null
            fun text(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val artist = text("artistName")
            val title = text("trackName").replace(ASIDE, " ").replace(GUEST, "")
            // Some stations write the title first.
            val fits = byArtist(one, artist) && sameTitle(two, title) || byArtist(two, artist) && sameTitle(one, title)
            text("artworkUrl100").takeIf { fits && it.startsWith("https://") }?.replace("100x100bb", "600x600bb")
        }

    private fun byArtist(said: String, found: String): Boolean {
        val first = words(said.split(SEVERAL).first())
        return first.isNotBlank() && first in words(found)
    }

    private fun sameTitle(said: String, found: String): Boolean {
        val a = song(said)
        return a.isNotEmpty() && a == song(found)
    }

    /** A title without which edit of the song it is. */
    private fun song(title: String) = plain(title).replace(EDIT, "").ifEmpty { plain(title) }

    /** Whole words, with a space at each end, so "Cher" isn't found in "Cherub". */
    private fun words(text: String) = plain(text).let { if (it.isEmpty()) "" else " $it " }
    private fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT).replace(OTHER, " ").trim()
}
