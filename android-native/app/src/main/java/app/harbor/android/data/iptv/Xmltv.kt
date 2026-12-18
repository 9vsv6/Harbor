// Mirrors PC src/lib/iptv/xmltv.ts using a streaming SAX parser (JVM + Android) with DTD/XXE disabled.
package app.harbor.android.data.iptv

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.StringReader
import java.util.Calendar
import java.util.TimeZone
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

    private val XMLTV_TIME_RE = Regex("^(\\d{4})(\\d{2})(\\d{2})(\\d{2})(\\d{2})(\\d{2})?\\s*([+-]\\d{4})?")

    fun parseXmltvTime(s: String): Long? {
        val m = XMLTV_TIME_RE.find(s.trim()) ?: return null
        val y = m.groupValues[1].toIntOrNull() ?: return null
        val mo = m.groupValues[2].toIntOrNull() ?: return null
        val d = m.groupValues[3].toIntOrNull() ?: return null
        val h = m.groupValues[4].toIntOrNull() ?: return null
        val mi = m.groupValues[5].toIntOrNull() ?: return null
        val sec = m.groupValues[6].ifEmpty { "0" }.toIntOrNull() ?: return null
        val tz = m.groupValues[7]
        var offsetMin = 0
        if (tz.isNotEmpty()) {
            val sign = if (tz[0] == '-') -1 else 1
            val hh = tz.substring(1, 3).toIntOrNull() ?: 0
            val mm = tz.substring(3, 5).toIntOrNull() ?: 0
            offsetMin = sign * (hh * 60 + mm)
        }
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(y, mo - 1, d, h, mi, sec)
        }
        return cal.timeInMillis - offsetMin * 60_000L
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

        val parser = newSecureSaxFactory().newSAXParser()
        val reader = parser.xmlReader
        reader.entityResolver = org.xml.sax.EntityResolver { _, _ -> InputSource(StringReader("")) }

        val handler = object : DefaultHandler() {
            private var inChannel = false
            private var channelId: String? = null
            private var channelDisplayName: String? = null
            private var channelIcon: String? = null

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
                        inProgramme = true
                        progChannel = attrs.getValue("channel")?.takeIf { it.isNotEmpty() }
                        progStartMs = attrs.getValue("start")?.let(::parseXmltvTime)
                        progEndMs = attrs.getValue("stop")?.let(::parseXmltvTime)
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
                        if (ch != null && s != null && e != null && e > s) {
                            val inWindow = (windowStart == null || e > windowStart) &&
                                (windowEnd == null || s < windowEnd)
                            if (inWindow) {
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

    suspend fun fetchAndParse(url: String, nowMs: Long = System.currentTimeMillis()): XmltvParseResult {
        return BoundedResponse.fetchStream(
            url = url,
            userAgent = USER_AGENT,
            accept = ACCEPT,
            maxBytes = BoundedResponse.EPG_MAX_BYTES,
            idleMs = STALL_TIMEOUT_MS,
            httpError = { code, msg -> "EPG fetch failed: $code $msg" },
            sizeError = { "EPG exceeds 200MB limit" },
        ) { stream, checkCancelled ->
            parseStream(stream, windowNowMs = nowMs, maxBytes = BoundedResponse.EPG_MAX_BYTES, checkCancelled = checkCancelled)
        }
    }
}
