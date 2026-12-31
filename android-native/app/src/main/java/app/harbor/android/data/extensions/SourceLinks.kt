package app.harbor.android.data.extensions

import app.harbor.android.data.Net
import app.harbor.android.data.ebook.EbookScripts
import app.harbor.android.data.plugins.Plugins
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URLDecoder

/** What a pasted link can add to Harbor. */
enum class SourceKind { Addon, Plugins, Mihon, HarborManga, MangayomiManga, Novels, LiveTv }

/** Works out what a pasted link is: from the link when that says it, else from the file it leads to. */
object SourceLinks {
    /** [address] is what to add; [kinds] is empty when nothing Harbor knows was there. */
    class Found(val address: String, val kinds: List<SourceKind>, val name: String?)

    private const val MOST_BYTES = 32L * 1024 * 1024
    private val APP_LINK = Regex("^(tachiyomi|mihon)://add-repo/?\\?", RegexOption.IGNORE_CASE)
    /** "example.com/store", typed without its https://. */
    private val BARE = Regex("^[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+(:\\d+)?/")
    private val STARTS = listOf("https://", "http://", "stremio://", "cloudstreamrepo://", "tachiyomi://", "mihon://")
    private val FILE = Regex("\\.[A-Za-z]+$")

    /** The address inside another app's "add this" link, else the link itself. */
    fun address(link: String): String {
        val text = link.trim()
        if (text.startsWith("stremio://", true)) return "https://" + text.substring("stremio://".length)
        if (BARE.containsMatchIn(text)) return "https://$text"
        if (!APP_LINK.containsMatchIn(text)) return text
        val url = text.substringAfter('?').split('&').firstOrNull { it.startsWith("url=") }?.removePrefix("url=") ?: return text
        return runCatching { URLDecoder.decode(url, "UTF-8") }.getOrDefault(url)
    }

    /** What the link says by itself. */
    fun fromLink(link: String): SourceKind? {
        val text = link.trim()
        val path = address(text).substringBefore('?').substringBefore('#').lowercase()
        return when {
            text.startsWith("stremio://", true) -> SourceKind.Addon
            text.startsWith("cloudstreamrepo://", true) || Regex("^https://cs\\.repo/", RegexOption.IGNORE_CASE).containsMatchIn(text) -> SourceKind.Plugins
            APP_LINK.containsMatchIn(text) || path.endsWith("/index.min.json") || path.endsWith("/index.pb") -> SourceKind.Mihon
            path.endsWith("/novel_index.json") || path.endsWith("/plugins.min.json") -> SourceKind.Novels
            // An IPTV provider's own link, or a playlist file.
            path.endsWith(".m3u") || path.endsWith(".m3u8") || path.endsWith("/get.php") && "username=" in text -> SourceKind.LiveTv
            // CloudStream's short codes are a bare word.
            Plugins.isShortCode(text) && STARTS.none { it.startsWith(text, true) } -> SourceKind.Plugins
            else -> null
        }
    }

    /** Whether it is worth looking up yet, while it's being typed. */
    fun complete(link: String): Boolean = address(link).let { text ->
        fromLink(link) != null || Regex("^https?://[^/\\s]+\\.[^\\s]{2,}$", RegexOption.IGNORE_CASE).matches(text) || Regex("^https?://[^/\\s]+(:\\d+)?/\\S*$", RegexOption.IGNORE_CASE).matches(text)
    }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.isBook() = text("type").lowercase() in BOOK || text("mediaType").lowercase() in BOOK
    private val BOOK = setOf("ebook", "novel")

    /** What a store's own file holds. */
    fun fromFile(file: JsonElement): List<SourceKind> {
        val root = file as? JsonObject
        if (root != null) {
            if ("resources" in root && "types" in root) return listOf(SourceKind.Addon)
            if ("pluginLists" in root || "scrapers" in root) return listOf(SourceKind.Plugins)
            // Mihon's repo.json, and the list beside it.
            if ((root["extensionList"] as? JsonObject)?.containsKey("extensions") == true) return listOf(SourceKind.Mihon)
            if ((root["meta"] as? JsonObject)?.containsKey("signingKeyFingerprint") == true || "index_v2" in root) return listOf(SourceKind.Mihon)
        }
        val list = (file as? JsonArray ?: root?.get("plugins") as? JsonArray ?: root?.get("sources") as? JsonArray ?: root?.get("mangayomiSources") as? JsonArray)
            .orEmpty().mapNotNull { it as? JsonObject }
        if (list.any { "internalName" in it || it.text("url").endsWith(".cs3", true) }) return listOf(SourceKind.Plugins)
        if (list.any { it.text("pkg").isNotEmpty() && it.text("apk").isNotEmpty() }) return listOf(SourceKind.Mihon)
        val mangayomi = list.filter { it.text("sourceCodeUrl").isNotEmpty() }
        if (mangayomi.isNotEmpty()) return buildList {
            if (mangayomi.any { it.text("itemType") in setOf("", "0") }) add(SourceKind.MangayomiManga)
            if (mangayomi.any { it.text("itemType") == "2" }) add(SourceKind.Novels)
        }
        if (list.any { it.text("site").isNotEmpty() && it.text("url").isNotEmpty() }) return listOf(SourceKind.Novels)
        val own = list.filter { it.text("entry").isNotEmpty() }
        return buildList {
            if (own.isNotEmpty() && root?.isBook() == true) add(SourceKind.Novels)
            else {
                if (own.any { !it.isBook() }) add(SourceKind.HarborManga)
                if (own.any { it.isBook() }) add(SourceKind.Novels)
            }
        }
    }

    /** The files a link may mean: itself when it names one, else the usual ones in that folder or project. */
    internal fun places(address: String): List<String> {
        val plain = address.substringBefore('#')
        val path = plain.substringBefore('?')
        if (FILE.containsMatchIn(path.substringAfter("://").substringAfter('/', "")) && !path.startsWith("https://github.com/", true)) return listOf(plain)
        val folder = runCatching { Plugins.candidates(plain) }.getOrElse { listOf("manifest.json", "repo.json").map { path.trimEnd('/') + "/" + it } }
        return (folder + if (path.startsWith("https://github.com/", true)) emptyList() else listOf(path.trimEnd('/') + "/index.min.json")).distinct()
    }

    /** Looks the link up; the reason it couldn't be read is thrown when none of its places answered. */
    suspend fun look(link: String): Found {
        val address = address(link)
        fromLink(link)?.let { return Found(if (it == SourceKind.Plugins) link.trim() else address, listOf(it), null) }
        var trouble: Exception? = null
        var answered = false
        for (place in places(address)) {
            val file = try {
                Net.json.parseToJsonElement(Net.get(place, maxBytes = MOST_BYTES))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                trouble = trouble ?: failure
                continue
            }
            answered = true
            var kinds = fromFile(file)
            // Mangayomi keeps its novels in a list beside the manga one.
            if (SourceKind.Novels !in kinds && file is JsonArray) EbookScripts.novelStoreBeside(place, file)?.let { beside ->
                val novels = try {
                    EbookScripts.manifests(Net.json.parseToJsonElement(Net.get(beside, maxBytes = MOST_BYTES)) as JsonArray).isNotEmpty()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    false
                }
                if (novels) kinds = kinds + SourceKind.Novels
            }
            if (kinds.isNotEmpty()) return Found(place, kinds, (file as? JsonObject)?.text("name")?.takeIf { it.isNotBlank() })
        }
        if (!answered) trouble?.let { throw it }
        return Found(address, emptyList(), null)
    }
}
