// Mirrors PC src/lib/iptv/xmltv.ts using a streaming SAX parser (JVM + Android) with DTD/XXE disabled.
package app.harbor.android.data.iptv

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory

internal data class XmltvParseResult(
    val programs: List<EpgProgram>,
    val channelMeta: Map<String, EpgChannelMeta>,
)

internal object Xmltv {
    /** How much of a guide is kept around now. A low-memory TV keeps less (LiveTv.init): a provider's guide can hold half a million programmes. */
    @Volatile internal var pastMs: Long = 12L * 60 * 60 * 1000
    @Volatile internal var futureMs: Long = 36L * 60 * 60 * 1000
    private const val USER_AGENT = "VLC/3.0.20 LibVLC/3.0.20"
    private const val ACCEPT = "application/xml, text/xml, application/octet-stream, */*"
    /** Longer than any screen shows; a guide holds tens of thousands of these in memory. */
    private const val MAX_DESCRIPTION = 500
    private const val STALL_TIMEOUT_MS = 25_000L

    /** "20260101183000 +0100". By hand: a guide holds a hundred thousand of these, and a TV's processor is slow. */
    fun parseXmltvTime(s: String): Long? {
        var i = 0
        while (i < s.length && s[i].isWhitespace()) i++
        fun number(at: Int, digits: Int): Int {
            if (at + digits > s.length) return -1
            var n = 0
            for (k in at until at + digits) { val c = s[k]; if (c !in '0'..'9') return -1; n = n * 10 + (c - '0') }
            return n
        }
        val y = number(i, 4); val mo = number(i + 4, 2); val d = number(i + 6, 2); val h = number(i + 8, 2); val mi = number(i + 10, 2)
        if (y < 0 || mo < 0 || d < 0 || h < 0 || mi < 0) return null
        i += 12
        var sec = number(i, 2)
        if (sec >= 0) i += 2 else sec = 0
        while (i < s.length && s[i].isWhitespace()) i++
        var offsetMin = 0
        if (i < s.length && (s[i] == '+' || s[i] == '-')) {
            val hh = number(i + 1, 2); val mm = number(i + 3, 2)
            if (hh >= 0 && mm >= 0) offsetMin = (if (s[i] == '-') -1 else 1) * (hh * 60 + mm)
        }
        // Days since 1970 for a date (Howard Hinnant's civil calendar formula).
        val yy = if (mo <= 2) y - 1 else y
        val era = yy / 400
        val yoe = yy - era * 400
        val doy = (153 * (if (mo > 2) mo - 3 else mo + 9) + 2) / 5 + d - 1
        val days = era * 146_097L + (yoe * 365 + yoe / 4 - yoe / 100 + doy) - 719_468L
        return (days * 86_400L + h * 3_600L + mi * 60L + sec - offsetMin * 60L) * 1_000L
    }

    private fun newSecureSaxFactory(): SAXParserFactory {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isValidating = false
        runCatching { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        runCatching { factory.isXIncludeAware = false }
        return factory
    }

    fun parseStream(
        input: InputStream,
        windowNowMs: Long? = System.currentTimeMillis(),
        maxBytes: Long = BoundedResponse.EPG_MAX_BYTES,
        checkCancelled: () -> Unit = {},
        wanted: ((id: String, name: String?) -> Boolean)? = null,
    ): XmltvParseResult {
        val wrapped = BoundedResponse.wrapStream(
            input = input,
            maxBytes = maxBytes,
            sizeError = { "EPG exceeds 200MB limit" },
        )
        val programs = ArrayList<EpgProgram>()
        val channelMeta = LinkedHashMap<String, EpgChannelMeta>()
        val windowStart = windowNowMs?.let { it - pastMs }
        val windowEnd = windowNowMs?.let { it + futureMs }
        val keep = HashMap<String, Boolean>()

        val parser = newSecureSaxFactory().newSAXParser()
        val reader = parser.xmlReader
        reader.entityResolver = org.xml.sax.EntityResolver { _, _ -> InputSource(StringReader("")) }

        val handler = object : DefaultHandler() {
            private var inChannel = false
            private var channelId: String? = null
            private var channelDisplayName: String? = null
            private var channelIcon: String? = null

            /** Only a programme that will be kept has its text read. */
            private var inProgramme = false
            private var progChannel: String? = null
            private var progStartMs: Long? = null
            private var progEndMs: Long? = null
            private var progTitle: String? = null
            private var progDesc: String? = null
            private var progCategory: String? = null
            private var progIcon: String? = null

            private var captureTag: String? = null
            private val textBuf = StringBuilder()
            private var seenNodes = 0

            override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                seenNodes += 1
                if (seenNodes and 1023 == 0) checkCancelled()
                when (qName) {
                    "channel" -> {
                        inChannel = true
                        channelId = attrs.getValue("id")?.takeIf { it.isNotEmpty() }
                        channelDisplayName = null
                        channelIcon = null
                    }
                    "programme" -> {
                        val ch = attrs.getValue("channel")?.takeIf { it.isNotEmpty() }
                        val kept = ch != null && (wanted == null || keep.getOrPut(ch) { wanted(ch, channelMeta[ch]?.displayName) })
                        val from = if (kept) attrs.getValue("start")?.let(::parseXmltvTime) else null
                        val to = if (from != null) attrs.getValue("stop")?.let(::parseXmltvTime) else null
                        inProgramme = from != null && to != null && to > from && (windowStart == null || to > windowStart) && (windowEnd == null || from < windowEnd)
                        progChannel = ch
                        progStartMs = from
                        progEndMs = to
                        progTitle = null
                        progDesc = null
                        progCategory = null
                        progIcon = null
                    }
                    "display-name" -> if (inChannel && channelDisplayName == null) {
                        captureTag = "display-name"
                        textBuf.setLength(0)
                    }
                    "title" -> if (inProgramme && progTitle == null) {
                        captureTag = "title"
                        textBuf.setLength(0)
                    }
                    "desc" -> if (inProgramme && progDesc == null) {
                        captureTag = "desc"
                        textBuf.setLength(0)
                    }
                    "category" -> if (inProgramme && progCategory == null) {
                        captureTag = "category"
                        textBuf.setLength(0)
                    }
                    "icon" -> {
                        val src = attrs.getValue("src")?.takeIf { it.isNotEmpty() }
                        if (inChannel && channelIcon == null) channelIcon = src
                        else if (inProgramme && progIcon == null) progIcon = src
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (captureTag != null) {
                    textBuf.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                if (captureTag != null && qName == captureTag) {
                    val value = textBuf.toString().trim().ifEmpty { null }
                    when (captureTag) {
                        "display-name" -> channelDisplayName = value
                        "title" -> progTitle = value
                        "desc" -> progDesc = value?.take(MAX_DESCRIPTION)
                        "category" -> progCategory = value
                    }
                    captureTag = null
                    textBuf.setLength(0)
                }
                when (qName) {
                    "channel" -> {
                        val id = channelId
                        if (id != null && (!channelMeta.containsKey(id) || channelDisplayName != null || channelIcon != null)) {
                            channelMeta[id] = EpgChannelMeta(channelDisplayName, channelIcon)
                        }
                        inChannel = false
                        channelId = null
                    }
                    "programme" -> {
                        val ch = progChannel
                        val s = progStartMs
                        val e = progEndMs
                        if (inProgramme && ch != null && s != null && e != null) {
                            programs.add(
                                EpgProgram(
                                    channelTvgId = ch,
                                    title = progTitle ?: "Untitled",
                                    description = progDesc,
                                    startMs = s,
                                    endMs = e,
                                    category = progCategory,
                                    iconUrl = progIcon,
                                ),
                            )
                        }
                        inProgramme = false
                        progChannel = null
                    }
                }
            }
        }

        reader.contentHandler = handler
        reader.parse(InputSource(wrapped))
        checkCancelled()
        return XmltvParseResult(programs, channelMeta)
    }

    fun parseXmltv(text: String, windowNowMs: Long? = null): XmltvParseResult =
        parseStream(text.byteInputStream(Charsets.UTF_8), windowNowMs = windowNowMs)

    fun indexProgramsByChannel(programs: List<EpgProgram>): Map<String, List<EpgProgram>> {
        val map = LinkedHashMap<String, MutableList<EpgProgram>>()
        for (p in programs) {
            map.getOrPut(p.channelTvgId) { mutableListOf() }.add(p)
        }
        for (list in map.values) {
            list.sortBy { it.startMs }
        }
        return map
    }

    /** [wanted] says which of the guide's channels to keep programmes for; every channel's name is kept. */
    suspend fun fetchAndParse(
        url: String, nowMs: Long = System.currentTimeMillis(), wanted: ((id: String, name: String?) -> Boolean)? = null,
    ): XmltvParseResult {
        return BoundedResponse.fetchStream(
            url = url,
            userAgent = USER_AGENT,
            accept = ACCEPT,
            maxBytes = BoundedResponse.EPG_MAX_BYTES,
            idleMs = STALL_TIMEOUT_MS,
            httpError = { code, msg -> "EPG fetch failed: $code $msg" },
            sizeError = { "EPG exceeds 200MB limit" },
        ) { stream, checkCancelled ->
            parseStream(stream, windowNowMs = nowMs, maxBytes = BoundedResponse.EPG_MAX_BYTES, checkCancelled = checkCancelled, wanted = wanted)
        }
    }
}
