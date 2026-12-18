package app.harbor.android.data.radio

import android.content.Context
import android.util.AtomicFile
import app.harbor.android.data.Net
import app.harbor.android.data.iptv.IptvChannel
import app.harbor.android.data.iptv.IptvLogic
import app.harbor.android.data.iptv.M3u
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** A radio station. [url] may hold a sign-in when it comes from a playlist: never log it. */
@Serializable
data class RadioStation(
    val id: String,
    val name: String,
    val url: String,
    val logo: String? = null,
    /** Where it's from and what it plays, under its name. */
    val about: String? = null,
    val headers: Map<String, String> = emptyMap(),
)

/** The stations you keep in Live TV's Radio, and reading the addresses you add. */
object Radio {
    private const val MAX_IMPORT = 1_000
    private const val MAX_TEXT = 2_000_000L
    private val AUDIO_FILE = Regex("""\.(mp3|aac|ogg|oga|opus|flac|m4a)(\?|$)""", RegexOption.IGNORE_CASE)
    private val RADIO_GROUP = Regex("""\bradios?\b|راديو|إذاع""", RegexOption.IGNORE_CASE)
    private val HTTP = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)

    private lateinit var scope: CoroutineScope
    private lateinit var file: AtomicFile
    private val writing = Mutex()
    private val listSer = ListSerializer(RadioStation.serializer())

    private val _mine = MutableStateFlow<List<RadioStation>>(emptyList())
    /** Your stations, the last added first. */
    val mine: StateFlow<List<RadioStation>> = _mine.asStateFlow()

    private val client by lazy { Net.client.newBuilder().readTimeout(15, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS).build() }

    fun init(context: Context, scope: CoroutineScope) {
        this.scope = scope
        file = AtomicFile(File(context.filesDir, "radio.json"))
        scope.launch(Dispatchers.IO) {
            writing.withLock {
                val saved = runCatching { Net.json.decodeFromString(listSer, file.readFully().decodeToString()) }.getOrNull().orEmpty()
                // One added before this was read stays.
                _mine.update { now -> (saved + now).distinctBy { it.id } }
            }
        }
    }

    private fun change(by: (List<RadioStation>) -> List<RadioStation>) {
        _mine.update(by)
        scope.launch(Dispatchers.IO) {
            writing.withLock {
                val out = runCatching { file.startWrite() }.getOrNull() ?: return@withLock
                runCatching { out.write(Net.json.encodeToString(listSer, _mine.value).toByteArray()) }
                    .onSuccess { file.finishWrite(out) }.onFailure { file.failWrite(out) }
            }
        }
    }

    fun toggle(station: RadioStation) = change { all -> if (all.any { it.id == station.id }) all.filterNot { it.id == station.id } else listOf(station) + all }
    fun remove(id: String) = change { all -> all.filterNot { it.id == id } }
    fun removeAll(ids: Set<String>) = change { all -> all.filterNot { it.id in ids } }
    fun addAll(stations: List<RadioStation>) = change { (stations + it).distinctBy { s -> s.id } }
    fun replace(id: String, station: RadioStation) = change { all -> all.map { if (it.id == id) station else it }.distinctBy { it.id } }

    fun validAddress(url: String) = HTTP.matches(url.trim())

    /** A playlist's entry that has only sound, by the playlist's own word or its file. */
    fun isRadio(ch: IptvChannel): Boolean = marked(ch) || AUDIO_FILE.containsMatchIn(ch.url.substringBefore('#'))

    private fun marked(ch: IptvChannel) = ch.attrs["radio"].equals("true", ignoreCase = true)

    /** The stations of an IPTV playlist: marked as radio, or in a category named for it. */
    fun inPlaylist(channels: List<IptvChannel>): List<RadioStation> {
        val groups = HashMap<String, Boolean>()
        return channels.filter { ch ->
            ch.url.isNotBlank() && (isRadio(ch) || ch.group?.let { g -> groups.getOrPut(g) { RADIO_GROUP.containsMatchIn(g) } } == true)
        }.map(::station)
    }

    fun station(ch: IptvChannel) = RadioStation(ch.id, ch.name, ch.url, ch.logo, ch.group, IptvLogic.headers(ch))

    private fun own(name: String, url: String, logo: String?, about: String? = null, headers: Map<String, String> = emptyMap()) =
        RadioStation("my:" + url.hashCode().toUInt().toString(16) + ":" + url.length, name, url, logo, about, headers)

    /**
     * The station at an address you typed, or all the stations of a list (.m3u, .pls) there.
     * Throws with a message fit to show.
     */
    suspend fun read(name: String, address: String, logo: String): List<RadioStation> = withContext(Dispatchers.IO) {
        val url = address.trim()
        val picture = logo.trim().ifEmpty { null }
        val fallback = url.toHttpUrlOrNull()?.host?.removePrefix("www.") ?: throw IOException("Enter an address that starts with http:// or https://")
        val request = Request.Builder().url(url).header("User-Agent", Net.USER_AGENT).build()
        var stationName: String? = null
        val text = try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("This address didn't answer with a station")
                stationName = response.header("icy-name")?.trim()?.ifEmpty { null }
                val type = response.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                val list = "mpegurl" in type || "scpls" in type
                val sound = type.startsWith("audio/") || type.startsWith("application/ogg") || response.header("icy-br") != null
                // A stream never ends: only what can be a list is read.
                if (sound && !list) return@use null
                val source = response.body?.source() ?: return@use ""
                source.request(512)
                // Sound sent without saying so.
                if (source.buffer.snapshot(minOf(source.buffer.size, 512L).toInt()).toByteArray().any { it in 0..8 }) return@use null
                source.request(MAX_TEXT)
                source.buffer.snapshot(minOf(source.buffer.size, MAX_TEXT).toInt()).utf8()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: java.net.ProtocolException) {
            // An old Shoutcast server's own greeting in place of HTTP's: a station.
            null
        } catch (e: IOException) {
            throw if (e.message == "This address didn't answer with a station") e else IOException("Couldn't reach this address")
        }
        if (text == null || "#EXT-X-" in text) return@withContext listOf(own(name.trim().ifEmpty { stationName ?: fallback }, url, picture))
        val found = parseList(text)
        if (found.isEmpty()) throw IOException(if (text.trimStart().startsWith("<")) "That's a web page, not a station's address" else "This address didn't answer with a station")
        if (found.size == 1) listOf(own(name.trim().ifEmpty { found[0].name.ifEmpty { fallback } }, found[0].url, picture ?: found[0].logo, headers = found[0].headers))
        else found.map { it.copy(name = it.name.ifEmpty { fallback }) }
    }

    /** The stations of a .pls or .m3u. Addresses without names are one station's spare servers: the first is enough. */
    internal fun parseList(text: String): List<RadioStation> {
        if (text.trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith("[playlist]", ignoreCase = true)) {
            val values = text.lineSequence().mapNotNull { line -> line.indexOf('=').takeIf { it > 0 }?.let { line.substring(0, it).trim().lowercase(Locale.ROOT) to line.substring(it + 1).trim() } }.toMap()
            val all = values.keys.filter { it.startsWith("file") }.mapNotNull { it.removePrefix("file").toIntOrNull() }.sorted()
                .mapNotNull { n -> values["file$n"]?.takeIf(HTTP::matches)?.let { own(values["title$n"].orEmpty(), it, null) } }
            // "(#1 - 35/2000) Name" or "Name (#1): …": the same station's servers again.
            val names = all.map { it.name.replace(Regex("""\s*\(#\d+[^)]*\)"""), "").trim() }
            return all.mapIndexed { i, s -> s.copy(name = names[i]) }.distinctBy { it.name.ifEmpty { "" } }.take(MAX_IMPORT)
        }
        val named = "#EXTINF" in text
        val channels = M3u.parseM3u(text, "radio").filter { HTTP.matches(it.url) }
        val marked = channels.filter(::marked)
        val picked = if (marked.isNotEmpty() && marked.size < channels.size) marked else channels
        // One name throughout is one station's servers too.
        val several = named && picked.distinctBy { it.name }.size > 1
        return (if (several) picked else picked.take(1)).take(MAX_IMPORT)
            .map { own(if (named && it.name != it.url) it.name else "", it.url, it.logo, it.group, IptvLogic.headers(it)) }.distinctBy { it.id }
    }
}

/** A shelf of the station directory: the most played, your country's, or one kind. */
data class RadioTopic(val key: String, val label: String, val tag: String? = null, val country: String? = null)

/** Radio Browser (radio-browser.info), the free community list of stations. It needs no account. */
object RadioDirectory {
    private val HOSTS = listOf("all", "de1", "de2", "fi1")
    private const val KEEP_MS = 15 * 60_000L
    const val LIMIT = 100

    private class Kept(val at: Long, val stations: List<RadioStation>)
    private val kept = ConcurrentHashMap<String, Kept>()
    @Volatile private var host = 0

    /** Tags that say how a station is sent, not what it plays. */
    private val NOT_KINDS = setOf("aac", "aac+", "mp3", "ogg", "flac", "hls", "radio", "fm", "am", "dab", "dab+", "stream", "online", "internet radio", "webradio", "live")
    private val KINDS = listOf(
        "News" to "news", "Pop" to "pop", "Rock" to "rock", "Hip-hop" to "hiphop", "Dance" to "dance", "Jazz" to "jazz", "Classical" to "classical",
        "Talk" to "talk", "Sports" to "sports", "Quran" to "quran", "Oldies" to "oldies", "Chill" to "chillout", "Country music" to "country", "Kids" to "children",
    )

    fun topics(region: String): List<RadioTopic> = buildList {
        add(RadioTopic("popular", "Popular"))
        Locale("", region).getDisplayCountry(app.harbor.android.i18n.I18n.locale).takeIf { it.isNotBlank() && it != region }?.let { add(RadioTopic("country", it, country = region)) }
        KINDS.forEach { (label, tag) -> add(RadioTopic("tag:$tag", label, tag = tag)) }
    }

    /** What's kept for [topic] or [query], so going back to it shows at once. */
    fun ready(topic: RadioTopic, query: String): List<RadioStation>? = kept[key(topic, query)]?.takeIf { System.currentTimeMillis() - it.at < KEEP_MS }?.stations
    private fun key(topic: RadioTopic, query: String) = query.trim().lowercase(Locale.ROOT).ifEmpty { "\u0000" + topic.key + topic.country.orEmpty() }

    suspend fun find(topic: RadioTopic, query: String): List<RadioStation> {
        ready(topic, query)?.let { return it }
        val text = query.trim()
        var last: Throwable? = null
        for (i in HOSTS.indices) {
            val at = (host + i) % HOSTS.size
            val url = "https://${HOSTS[at]}.api.radio-browser.info/json/stations/search".toHttpUrlOrNull()!!.newBuilder()
                .addQueryParameter("limit", LIMIT.toString()).addQueryParameter("hidebroken", "true").addQueryParameter("order", "clickcount").addQueryParameter("reverse", "true")
                .apply {
                    if (text.isNotEmpty()) addQueryParameter("name", text) else {
                        topic.tag?.let { addQueryParameter("tag", it) }
                        topic.country?.let { addQueryParameter("countrycode", it) }
                    }
                }.build()
            try {
                val found = parse(Net.parseElement(Net.get(url.toString(), maxBytes = 4_000_000)))
                host = at
                if (kept.size > 40) kept.clear()
                kept[key(topic, query)] = Kept(System.currentTimeMillis(), found)
                return found
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                last = e
            }
        }
        throw IOException("Couldn't reach the station list", last)
    }

    internal fun parse(json: JsonElement): List<RadioStation> = (json as? JsonArray).orEmpty().mapNotNull { row ->
        val o = row as? JsonObject ?: return@mapNotNull null
        fun text(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null }
        val url = (text("url_resolved") ?: text("url"))?.takeIf(Radio::validAddress) ?: return@mapNotNull null
        val code = text("countrycode")
        val place = code?.let { Locale("", it).getDisplayCountry(app.harbor.android.i18n.I18n.locale) }?.ifBlank { null } ?: text("country")
        val kind = text("tags")?.split(',')?.map { it.trim() }?.firstOrNull { it.isNotEmpty() && it.lowercase(Locale.ROOT) !in NOT_KINDS && it.none(Char::isDigit) }?.replaceFirstChar { it.uppercase() }
        RadioStation(text("stationuuid") ?: return@mapNotNull null, text("name") ?: return@mapNotNull null, url, text("favicon"), listOfNotNull(place, kind).joinToString(" · ").ifEmpty { null })
    }.distinctBy { it.url }
}
