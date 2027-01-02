package app.harbor.android.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/* Stremio addon protocol types: https://github.com/Stremio/stremio-addon-sdk/tree/master/docs/api */

@Serializable
data class Manifest(
    val id: String,
    val name: String = "",
    val version: String = "",
    val description: String? = null,
    val logo: String? = null,
    val background: String? = null,
    val types: List<String> = emptyList(),
    val catalogs: List<CatalogDef> = emptyList(),
    /** Each entry is a resource name, or an object with its own types and idPrefixes. */
    val resources: List<JsonElement> = emptyList(),
    val idPrefixes: List<String>? = null,
    val behaviorHints: JsonObject? = null,
) {
    /** "stream", "catalog", "meta", "subtitles"… */
    val resourceNames: List<String>
        get() = resources.mapNotNull { (it as? JsonPrimitive)?.contentOrNull ?: (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }.distinct()

    val configurable: Boolean get() = behaviorHints?.get("configurable")?.jsonPrimitive?.contentOrNull == "true"
    val configurationRequired: Boolean get() = behaviorHints?.get("configurationRequired")?.jsonPrimitive?.contentOrNull == "true"

    /** Whether this addon answers `resource` requests for an item of `type` with `id`. */
    fun supports(resource: String, type: String, id: String? = null): Boolean = !AdultContent.blocks(this) && resources.any { entry ->
        when (entry) {
            is JsonPrimitive -> entry.contentOrNull == resource &&
                type in types &&
                (id == null || idPrefixes == null || idPrefixes.any { id.startsWith(it) })
            is JsonObject -> {
                val name = entry["name"]?.jsonPrimitive?.contentOrNull
                val entryTypes = entry["types"].arrayOrNull?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: types
                val prefixes = entry["idPrefixes"].arrayOrNull?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: idPrefixes
                name == resource && type in entryTypes &&
                    (id == null || prefixes == null || prefixes.any { id.startsWith(it) })
            }
            else -> false
        }
    }
}

@Serializable
data class CatalogDef(
    val type: String,
    val id: String,
    val name: String? = null,
    val extra: List<ExtraDef> = emptyList(),
    val extraRequired: List<String> = emptyList(),
    val extraSupported: List<String> = emptyList(),
) {
    val requiresExtra: Boolean get() = extra.any { it.isRequired } || extraRequired.isNotEmpty()
    val supportsSearch: Boolean get() = extra.any { it.name == "search" } || "search" in extraSupported
}

@Serializable
data class ExtraDef(val name: String, val isRequired: Boolean = false, val options: List<String>? = null)

/**
 * Reads an addon link the way Stremio does. Torrentio and similar addons put their settings in
 * the path with a bare "|", which java.net.URI rejects, so characters a URI can't hold are
 * percent-encoded first ("|" becomes "%7C"); the addon reads both the same.
 */
fun parseAddonUri(url: String): java.net.URI {
    val legal = "-._~:/?#[]@!$&'()*+,;=%"
    val safe = buildString {
        for (b in url.trim().toByteArray(Charsets.UTF_8)) {
            val c = (b.toInt() and 0xFF).toChar()
            if (b >= 0 && (c.isLetterOrDigit() || c in legal)) append(c) else append('%').append("%02X".format(b.toInt() and 0xFF))
        }
    }
    return java.net.URI(safe)
}

@Serializable
data class Addon(val transportUrl: String, val manifest: Manifest) {
    val baseUrl: String
        get() {
            val url = parseAddonUri(transportUrl)
            val path = url.rawPath.replace(Regex("/manifest\\.json/?$", RegexOption.IGNORE_CASE), "").trimEnd('/')
            return "${url.scheme}://${url.rawAuthority}$path" + (url.rawQuery?.let { "?$it" } ?: "")
        }

    /** Resource paths belong before the manifest's configuration query. */
    fun resourceUrl(path: String): String = baseUrl.substringBefore('?') + "/" + path.trimStart('/') +
        baseUrl.substringAfter('?', "").let { if (it.isEmpty()) "" else "?$it" }
}

/**
 * A title's links as Harbor uses them: only the ones to an anime's other cours ([AnimeCours]). Cinemeta gives every
 * title about ten, for its site and its genres, and Home's rows kept some 16,000 of them in memory.
 */
internal object UsedLinks : kotlinx.serialization.json.JsonTransformingSerializer<JsonElement>(JsonElement.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        kotlinx.serialization.json.JsonArray((element as? kotlinx.serialization.json.JsonArray).orEmpty().filter { (it as? JsonObject)?.string("category").equals("franchise", true) })
}

/** A title's trailers as Harbor uses them: the first one ([Meta.trailerYouTube]). */
internal object UsedTrailer : kotlinx.serialization.json.JsonTransformingSerializer<JsonElement>(JsonElement.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        kotlinx.serialization.json.JsonArray(listOfNotNull(firstTrailer(element)))
}

private fun firstTrailer(trailers: JsonElement?): JsonObject? = (trailers as? kotlinx.serialization.json.JsonArray)
    ?.mapNotNull { it as? JsonObject }?.firstOrNull { it.string("type") == null || it.string("type") == "Trailer" }

@Serializable
data class Meta(
    val id: String,
    val type: String,
    val name: String = "",
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val imdbRating: String? = null,
    val runtime: String? = null,
    val genres: List<String>? = null,
    val videos: List<Video>? = null,
    @Serializable(with = UsedLinks::class) val links: JsonElement? = null,
    // Cinemeta's extras; loosely typed, since other addons send them in other shapes.
    val cast: JsonElement? = null,
    val director: JsonElement? = null,
    val writer: JsonElement? = null,
    val country: JsonElement? = null,
    @Serializable(with = UsedTrailer::class) val trailers: JsonElement? = null,
    /** Cinemeta's awards line ("Won 16 Primetime Emmys. 172 wins & 269 nominations total"). */
    val awards: String? = null,
    val status: String? = null,
    val released: String? = null,
    /** Harbor's "In cinema" badge: a movie TMDB lists as now playing. */
    val inTheaters: Boolean = false,
    val originalLanguage: String? = null,
    /** Full release date ("2026-10-02"), for Harbor's re-run check. */
    val releaseDate: String? = null,
) {
    val castNames: List<String> get() = names(cast)
    val directors: List<String> get() = names(director)
    val writers: List<String> get() = names(writer)
    val countryName: String? get() = names(country).joinToString(", ").ifBlank { null }

    /** The first YouTube trailer, as Cinemeta lists them. */
    val trailerYouTube: String?
        get() = firstTrailer(trailers)?.string("source")

    /** The title's logo, falling back to metahub's for IMDb titles, as Harbor's hero does. */
    val logoUrl: String?
        get() = logo ?: id.takeIf { it.startsWith("tt") }?.let { "https://images.metahub.space/logo/medium/${it.substringBefore(':')}/img" }

    val year: String? get() = releaseInfo?.take(4)?.takeIf { it.all(Char::isDigit) }

    /** Out within the last half year, so a film is still new when it leaves the cinema (PC card-badges.ts). */
    fun isNew(today: java.time.LocalDate = java.time.LocalDate.now()): Boolean {
        val out = (releaseDate?.takeIf { it.isNotBlank() } ?: released)?.take(10)?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
        if (out != null) return java.time.temporal.ChronoUnit.DAYS.between(out, today) in 0..180
        // Only a year: this one, and until the end of February the last one, or December would drop out overnight.
        return year == today.year.toString() || today.monthValue <= 2 && releaseInfo == (today.year - 1).toString()
    }
}

@Serializable
data class Video(
    val id: String,
    val title: String? = null,
    val name: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val released: String? = null,
    val thumbnail: String? = null,
    val overview: String? = null,
    /** Cinemeta's IMDb rating for the episode ("7.7"). */
    val rating: String? = null,
    /** The Kitsu addon's IMDb mapping of an anime episode: the show, and where Trakt numbers it. */
    @kotlinx.serialization.SerialName("imdb_id") val imdbId: String? = null,
    val imdbSeason: Int? = null,
    val imdbEpisode: Int? = null,
    /** The episode's number counted through every season, as the Kitsu addon gives it. */
    val absoluteEpisode: Int? = null,
) {
    val label: String get() = title ?: name ?: "Episode ${episode ?: ""}"
}

@Serializable
data class Stream(
    val url: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val ytId: String? = null,
    val externalUrl: String? = null,
    val name: String? = null,
    val title: String? = null,
    val description: String? = null,
    val behaviorHints: StreamHints? = null,
    val size: Long? = null,
    /** Torrent peers and trackers as "tracker:<url>" / "dht:<hash>". */
    val sources: List<String>? = null,
    val library: LibrarySource? = null,
    val fileIdentity: FileIdentity? = null,
) {
    /** A direct HTTP(S) stream: plays without any help. */
    val direct: Boolean get() = url != null && (url.startsWith("http://") || url.startsWith("https://"))

    /** Direct streams always play; torrents play with a debrid account or the local P2P torrent engine. */
    fun playable(debrid: Boolean, localTorrent: Boolean = false): Boolean =
        direct || !ytId.isNullOrBlank() || (debrid && (infoHash != null || library != null)) || (localTorrent && infoHash != null && library == null)
    val p2p: Boolean get() = infoHash != null && !direct && library == null
    /** What its text was read to say; see [StreamNotes]. */
    @kotlinx.serialization.Transient internal val notes = StreamNotes()
    val text: String get() = listOfNotNull(title, description).joinToString("\n").ifBlank { name ?: "Stream" }
}

@Serializable
data class StreamHints(
    val notWebReady: Boolean? = null,
    val bingeGroup: String? = null,
    val filename: String? = null,
    val videoSize: Long? = null,
    val videoHash: String? = null,
    val proxyHeaders: ProxyHeaders? = null,
    /** Some addons spell [filename] this way. */
    val fileName: String? = null,
)

@Serializable
data class ProxyHeaders(val request: Map<String, String>? = null)

@Serializable
data class Subtitle(
    val id: String? = null,
    val url: String,
    val lang: String = "und",
    /** The addon's own name for it (SubSense: "OpenSubtitles · [SRT] · The.Film.srt"). */
    @kotlinx.serialization.Transient val label: String? = null,
    /** The release it was made for (the addons' "m"). */
    @kotlinx.serialization.Transient val release: String? = null,
    /** "srt", "vtt", "ass" when the source says. */
    @kotlinx.serialization.Transient val format: String? = null,
    /** The addon or Harbor source it came from ("OpenSubtitles v3", "SubDL"). */
    @kotlinx.serialization.Transient val from: String? = null,
    /** The site behind an addon that relays others ("SubDL", "Subsource"). */
    @kotlinx.serialization.Transient val upstream: String? = null,
    /** Its number among its source's subtitles in its language, from 1. */
    @kotlinx.serialization.Transient val number: Int = 0,
    @kotlinx.serialization.Transient val downloads: Int = 0,
    @kotlinx.serialization.Transient val hearingImpaired: Boolean = false,
    @kotlinx.serialization.Transient val forced: Boolean = false,
    @kotlinx.serialization.Transient val searchSeason: Int? = null,
    @kotlinx.serialization.Transient val searchEpisode: Int? = null,
)

@Serializable
data class LibraryState(
    val watched: String? = null,
    val timeOffset: Long = 0,
    val duration: Long = 0,
    @SerialName("video_id") val videoId: String? = null,
    val lastWatched: String? = null,
    val flaggedWatched: Int = 0,
    val timesWatched: Int = 0,
    val season: Int? = null,
    val episode: Int? = null,
)

@Serializable
data class LibraryItem(
    @SerialName("_id") val id: String,
    val type: String,
    val name: String = "",
    val poster: String? = null,
    val background: String? = null,
    val removed: Boolean = false,
    val temp: Boolean = false,
    @SerialName("_mtime") val mtime: String? = null,
    val state: LibraryState? = null,
) {
    fun toMeta() = Meta(id = id, type = type, name = name, poster = poster, background = background)
}

/** Reads `key` as a string from a loosely-typed JSON object. */
internal fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

internal fun JsonElement.objectOrNull(): JsonObject? = this as? JsonObject ?: runCatching { jsonObject }.getOrNull()

/** A string, or a list of strings, as names. */
internal fun names(element: JsonElement?): List<String> = when (element) {
    null -> emptyList()
    is JsonPrimitive -> listOfNotNull(element.contentOrNull?.takeIf { it.isNotBlank() })
    is kotlinx.serialization.json.JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
    else -> emptyList()
}

/** A list of your own (Harbor's "Add to list"). */
@Serializable
data class UserList(
    val id: String,
    val name: String,
    val items: List<Meta> = emptyList(),
    val description: String = "",
    val updatedAt: Long = 0,
)

/** Harbor's hero actions, per profile: favourites, your lists, ratings out of 10 and films marked watched. */
@Serializable
data class Shelves(
    val favorites: List<Meta> = emptyList(),
    val lists: List<UserList> = emptyList(),
    val ratings: Map<String, Int> = emptyMap(),
    val watched: Set<String> = emptySet(),
)
