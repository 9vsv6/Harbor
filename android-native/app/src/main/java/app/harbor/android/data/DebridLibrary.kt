package app.harbor.android.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.util.Locale

/** Only cloud identity travels with a source. Keys and expiring download links stay out of it. */
@Serializable
data class LibrarySource(val service: DebridService, val itemId: String, val fileId: String, val kind: String = "torrents", val unverified: Boolean = false)

internal data class LibraryFile(val id: String, val name: String, val size: Long = 0, val stableId: Boolean = true)
internal data class LibraryEntry(val id: String, val name: String, val files: List<LibraryFile> = emptyList(), val hash: String? = null, val kind: String = "torrents")

internal object DebridLibrary {
    /** [aliases]: other names the title is known by (an anime's romaji and English titles), matched exactly like [title]. */
    data class Query(val type: String, val title: String, val year: Int? = null, val season: Int? = null, val episode: Int? = null, val aliases: List<String> = emptyList(), val absolute: Int? = null)
    data class Match(val fileIndex: Int, val unverified: Boolean = false)

    fun query(type: String, id: String, title: String, year: Int?): Query {
        if (type == "movie") return Query(type, title, year)
        val parts = id.split(':').drop(if (id.startsWith("tt")) 1 else 2)
        val season = if (parts.size >= 2) parts[parts.size - 2].toIntOrNull() else null
        return Query(type, title, year, season, parts.lastOrNull()?.toIntOrNull())
    }

    private val episodeCode = Regex("""(?i)(?<![a-z0-9])s(\d{1,2})[ ._-]*e(\d{1,4})|(?<!\d)(\d{1,2})x(\d{1,4})(?!\d)""")
    private val seasonCode = Regex("""(?i)(?<![a-z0-9])(?:s|season[ ._-]*)(\d{1,2})(?!\d)""")
    private val episodeOnly = Regex("""(?i)(?<![a-z0-9])(?:e|ep|episode)[ ._-]*(\d{1,4})(?!\d)""")
    private val absoluteCode = Regex("""(?i)\s-\s(\d{1,4})(?:v\d)?\b""")
    private val yearCode = Regex("""(?<!\d)(?:19|20)\d{2}(?!\d)""")
    private val quality = Regex("""(?i)(?<![a-z0-9])(?:2160p|1080[pi]|720p|480p|576p|1440p|4k|uhd|web[ ._-]?(?:dl|rip)|blu[ ._-]?ray|b[dr]rip|hdtv|remux|hdr10?\+?|dovi|dv|hevc|x26[45]|h[ .]?26[45]|av1|aac|dts|ddp?|ac3|10bit|complete|batch)(?![a-z0-9])""")
    private val video = Regex("""(?i)\.(mkv|mp4|avi|mov|m4v|webm|ts|flv|wmv|m2ts|mpg|mpeg|ogv|3gp)(?:[?#]|$)""")
    /** [titleYear]: a year before any season or episode code, so part of the name ("The.Show.2019.S01E01"). */
    private data class Parsed(val title: String, val year: Int?, val season: Int?, val episode: Int?, val titleYear: Int? = null)

    private val groupInFront = Regex("""^\[[^]]+]\s*""")
    private val extension = Regex("""\.[a-z0-9]{2,4}$""", RegexOption.IGNORE_CASE)
    private val separators = Regex("""[\p{M}\s.\-_()\[\]:;,!?'"‘’“”–—]+""")

    // Every file of a library is compared with each title you open, several times over: what a name says is
    // worked out once. Reading a library again for each title kept a small TV busy for seconds.
    private const val KEPT = 6000
    private val parsedNames = java.util.concurrent.ConcurrentHashMap<String, Parsed>()
    private val titleKeys = java.util.concurrent.ConcurrentHashMap<String, String>()

    private inline fun <V : Any> java.util.concurrent.ConcurrentHashMap<String, V>.kept(key: String, read: () -> V): V =
        this[key] ?: read().also { if (size >= KEPT) clear(); this[key] = it }

    private fun parse(text: String): Parsed = parsedNames.kept(text) { readName(text) }

    private fun readName(text: String): Parsed {
        val name = text.substringAfterLast('/').substringAfterLast('\\').replace(groupInFront, "")
        val code = episodeCode.find(name)
        val season = code?.let { (it.groups[1] ?: it.groups[3])?.value?.toIntOrNull() } ?: seasonCode.find(name)?.groupValues?.get(1)?.toIntOrNull()
        val absolute = absoluteCode.find(name)
        val episode = code?.let { (it.groups[2] ?: it.groups[4])?.value?.toIntOrNull() } ?: episodeOnly.find(name)?.groupValues?.get(1)?.toIntOrNull() ?: absolute?.groupValues?.get(1)?.toIntOrNull()
        // A year at the start can be the movie's title (1917, 2012).
        val year = yearCode.findAll(name).firstOrNull { name.substring(0, it.range.first).any(Char::isLetterOrDigit) }
        val end = listOfNotNull(code?.range?.first, seasonCode.find(name)?.range?.first, episodeOnly.find(name)?.range?.first, absolute?.range?.first, year?.range?.first, quality.find(name)?.range?.first).minOrNull()
        val title = (end?.let { name.take(it) } ?: name.replace(extension, "")).trim(' ', '.', '-', '_', '(', '[', ')', ']')
        val codes = listOfNotNull(code?.range?.first, seasonCode.find(name)?.range?.first, episodeOnly.find(name)?.range?.first, absolute?.range?.first)
        val titleYear = year?.takeIf { y -> codes.all { y.range.first < it } }?.value?.toIntOrNull()
        return Parsed(title, year?.value?.toIntOrNull(), season, episode, titleYear)
    }

    private fun normalize(text: String): String = titleKeys.kept(text) {
        Normalizer.normalize(text.lowercase(Locale.ROOT).replace("&", "and"), Normalizer.Form.NFKD).replace(separators, "")
    }

    /**
     * The whole name must match the title or one of its aliases once case, accents and separators
     * are set aside: "The Office Australia" is another show than "The Office", not a longer name for it.
     */
    private fun sameTitle(query: Query, candidate: String): Boolean {
        val right = normalize(candidate)
        return right.length >= 2 && (listOf(query.title) + query.aliases).any { normalize(it).let { left -> left.length >= 2 && left == right } }
    }

    fun titleMatches(entry: LibraryEntry, query: Query): Boolean =
        (listOf(entry.name) + entry.files.map { it.name }).any { sameTitle(query, parse(it).title) }

    private fun check(text: String, query: Query): Boolean {
        val parsed = parse(text)
        if (!compatible(parsed, query)) return false
        if (query.type != "movie" && (query.season != null || query.episode != null) && parsed.season == null && parsed.episode == null) return false
        return sameTitle(query, parsed.title)
    }

    private fun compatible(parsed: Parsed, query: Query): Boolean {
        if (query.type == "movie" && query.year != null && parsed.year != null && kotlin.math.abs(query.year - parsed.year) > 1) return false
        // A series named with its year (The.Office.2001 vs The.Office.2005) must be the one asked for.
        if (query.type != "movie" && query.year != null && parsed.titleYear != null && kotlin.math.abs(query.year - parsed.titleYear) > 1) return false
        if (query.season != null && parsed.season != null && query.season != parsed.season) return false
        if (query.episode != null && parsed.episode != null && query.episode != parsed.episode) return false
        return true
    }

    /** Physical episode evidence first; container metadata may confirm only an unnumbered single file. */
    fun match(entry: LibraryEntry, query: Query): Match? {
        val vids = entry.files.withIndex().filter { video.containsMatchIn(it.value.name) }
        if (query.type != "movie" && query.season != null && query.episode != null) {
            val expected = EpisodeSpan(query.season, query.episode)
            val titleQuery = query.copy(episode = null)
            val parent = parse(entry.name)
            val confirmed = vids.firstOrNull {
                val parsed = parse(it.value.name)
                EpisodeSpans.match(it.value.name, expected) == IdentityMatch.Match && compatible(parsed, titleQuery) &&
                    (sameTitle(query, parsed.title) || (sameTitle(query, parent.title) && compatible(parent, titleQuery)))
            }
            if (confirmed != null) return Match(confirmed.index)
            // "Show - 133" is S2E75 when the season before it had 58 episodes.
            if (query.absolute != null) vids.firstOrNull {
                val name = it.value.name
                EpisodeSpans.match(name, expected) == IdentityMatch.Unknown && EpisodeSpans.showNumber(name) == query.absolute &&
                    compatible(parse(name).copy(episode = null), titleQuery) && (sameTitle(query, parse(name).title) || sameTitle(query, parent.title))
            }?.let { return Match(it.index) }
            // Mirrors PC episode-file.ts: no position guessing within an episode pack.
            if (vids.any { EpisodeSpans.match(it.value.name, expected) != IdentityMatch.Unknown }) return null
            if (vids.size != 1) return null
        }
        vids.firstOrNull { check(it.value.name, query) }?.let { return Match(it.index) }
        val parent = parse(entry.name)
        if (sameTitle(query, parent.title) && compatible(parent, query) && query.type != "movie") {
            vids.firstOrNull {
                val p = parse(it.value.name)
                p.episode != null && compatible(p, query)
            }?.let { return Match(it.index) }
        }
        if (check(entry.name, query)) {
            // A pack's season alone must not silently select its first episode.
            if (query.type == "movie" || parse(entry.name).episode != null || vids.size == 1) {
                vids.firstOrNull { file ->
                    val p = parse(file.value.name)
                    compatible(p, query)
                }?.let { return Match(it.index, !check(it.value.name, query)) }
            }
        }
        return null
    }

    internal fun naturalCompare(a: String, b: String): Int {
        val chunks = Regex("""\d+|\D+""")
        val left = chunks.findAll(a.lowercase(Locale.ROOT)).map { it.value }.toList()
        val right = chunks.findAll(b.lowercase(Locale.ROOT)).map { it.value }.toList()
        for (i in 0 until minOf(left.size, right.size)) {
            val x = left[i]
            val y = right[i]
            val compared = if (x.first().isDigit() && y.first().isDigit()) {
                val xn = x.trimStart('0').ifEmpty { "0" }
                val yn = y.trimStart('0').ifEmpty { "0" }
                xn.length.compareTo(yn.length).takeIf { it != 0 } ?: xn.compareTo(yn)
            } else x.compareTo(y)
            if (compared != 0) return compared
        }
        return left.size.compareTo(right.size)
    }

    fun stream(service: DebridService, entry: LibraryEntry, match: Match): Stream {
        val file = entry.files[match.fileIndex]
        val slug = slug(service)
        return Stream(
            name = file.name, title = "[${slug.uppercase(Locale.ROOT)}+] ${service.label} Library", infoHash = entry.hash,
            fileIdx = match.fileIndex, behaviorHints = StreamHints(filename = file.name, videoSize = file.size.takeIf { it > 0 }),
            library = LibrarySource(service, entry.id, file.id, entry.kind, match.unverified),
        )
    }

    fun slug(service: DebridService): String = when (service) {
        DebridService.RealDebrid -> "rd"
        DebridService.TorBox -> "tb"
        DebridService.AllDebrid -> "ad"
        DebridService.Premiumize -> "pm"
        DebridService.DebridLink -> "dl"
    }

    suspend fun streams(accounts: List<DebridAccount>, query: Query, onGroup: (suspend (AddonClient.AddonStreams) -> Unit)? = null): List<AddonClient.AddonStreams> = coroutineScope {
        accounts.map { account -> async(Dispatchers.Default) {
            val label = "${account.service.label} Library"
            val addon = Addon("harbor-library://${slug(account.service)}/manifest.json", Manifest("${slug(account.service)}-library", label))
            val group = try {
                withTimeoutOrNull(60_000) {
                    val entries = Debrid.listLibrary(account)
                    val matches = entries.mapNotNull { entry ->
                        val candidate = titleMatches(entry, query)
                        val detailed = if (entry.files.isEmpty() && candidate) Debrid.libraryFiles(account, entry) else entry
                        match(detailed, query)?.let { stream(account.service, detailed, it) }
                    }
                    AddonClient.AddonStreams(addon, matches)
                } ?: AddonClient.AddonStreams(addon, emptyList(), "$label timed out. Try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Provider response bodies can contain private links. Show only a safe, useful message.
                AddonClient.AddonStreams(addon, emptyList(), "Couldn't load $label. Check the account in Streaming services.")
            }
            onGroup?.invoke(group)
            group
        } }.awaitAll()
    }
}
