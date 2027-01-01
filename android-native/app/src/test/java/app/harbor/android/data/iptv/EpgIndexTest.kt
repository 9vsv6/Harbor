package app.harbor.android.data.iptv

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import kotlin.random.Random

/** The guide keeps its own id and name indexes: same answers as the caches keyed by the whole guide, without hashing it. */
class EpgIndexTest {
    private fun ch(id: String, name: String, tvgId: String? = null, attrs: Map<String, String> = emptyMap()) =
        IptvChannel(id, tvgId, name, url = "http://x/$id", attrs = attrs)
    private fun show(id: String, title: String, start: Long = 0, end: Long = 10) = EpgProgram(id, title, startMs = start, endMs = end)

    private val names = listOf(
        "Sky News", "SKY NEWS HD", "Sky-News", "BBC One", "BBC 1", "", "HD", "12345", "A1", "TV", "Canal+ Série", "Россия 1",
        "الجزيرة", "الجزيره", "الْجَزِيرَة", "قناة أبوظبي ١", "قناة ابوظبي 1", "MBC مصر", "\u200Fالعربية",
    )
    private val ids = listOf(
        "SkyNews.uk", "Sky.News.HD.uk", "sky-news-uk", "BBCOne.uk", "BBC.One.FHD.uk", "bbc1", "", "12345", "a.b", "الجزيرة", "الجزيرة.نت", "x", "MBC.Masr.eg",
    )

    private fun <T> Random.of(list: List<T>) = list[nextInt(list.size)]

    private fun guide(r: Random): EpgIndex {
        val byChannel = LinkedHashMap<String, List<EpgProgram>>()
        repeat(r.nextInt(12)) {
            val id = if (r.nextInt(4) == 0) r.of(names) else r.of(ids)
            byChannel[id] = List(r.nextInt(6)) { n -> r.nextLong(50).let { s -> show(id, "p$n", s, s + r.nextLong(-2, 20)) } }
        }
        val meta = LinkedHashMap<String, EpgChannelMeta>()
        repeat(r.nextInt(12)) { meta[r.of(ids)] = EpgChannelMeta(if (r.nextInt(5) == 0) null else r.of(names)) }
        return EpgIndex(byChannel, meta, r.nextLong(1_000))
    }

    private fun channels(r: Random) = List(25) {
        ch(
            "c$it", r.of(names), if (r.nextInt(3) == 0) null else r.of(ids),
            if (r.nextInt(4) == 0) mapOf("tvg-shift" to r.of(listOf("1", "-2.5", "x", ""))) else emptyMap(),
        )
    }

    @Test fun sameProgrammesAsBefore() {
        val r = Random(7)
        var found = 0
        repeat(3_000) {
            val epg = guide(r)
            val channels = channels(r)
            val counts = EpgResolver.tvgCounts(channels)
            val overrides = if (r.nextBoolean()) emptyMap() else mapOf("c0" to r.of(ids), "c1" to "", "c2" to "gone")
            if (r.nextBoolean()) epg.warm()
            for (c in channels) {
                val expected = OldResolver.programs(c, epg, counts, overrides)
                assertEquals(expected, EpgResolver.programs(c, epg, counts, overrides))
                if (expected.isNotEmpty()) found++
            }
        }
        assertTrue("$found", found > 5_000)
    }

    @Test fun emptyGuide() {
        val epg = EpgIndex()
        epg.warm()
        assertTrue(epg.idIndex.isEmpty() && epg.nameIndex.isEmpty())
        assertTrue(EpgResolver.programs(ch("1", "Sky News", "SkyNews.uk"), epg, emptyMap(), emptyMap()).isEmpty())
        assertTrue(EpgResolver.programs(ch("1", "Sky News"), null, emptyMap(), emptyMap()).isEmpty())
    }

    @Test fun firstOfDuplicateNamesWins() {
        val epg = EpgIndex(
            linkedMapOf("z.1" to listOf(show("z.1", "z")), "a.1" to listOf(show("a.1", "a")), "skynews" to listOf(show("skynews", "id"))),
            linkedMapOf("z.1" to EpgChannelMeta("Sky News"), "a.1" to EpgChannelMeta("SKY-NEWS")),
        )
        assertEquals("z", EpgResolver.programs(ch("1", "sky news"), epg, emptyMap(), emptyMap()).single().title)
    }

    @Test fun arabicNames() {
        val epg = EpgIndex(mapOf("jz" to listOf(show("jz", "news"))), mapOf("jz" to EpgChannelMeta("الْجَزِيرَة")))
        assertEquals("news", EpgResolver.programs(ch("1", "الجزيره"), epg, emptyMap(), emptyMap()).single().title)
    }

    /** What made a lookup slow: it must never hash or compare the programmes. */
    @Test fun neverHashesTheProgrammes() {
        class Untouchable(val of: List<EpgProgram>) : AbstractList<EpgProgram>() {
            override val size get() = of.size
            override fun get(index: Int) = of[index]
            override fun hashCode(): Int = throw AssertionError("hashed")
            override fun equals(other: Any?): Boolean = throw AssertionError("compared")
        }
        val epg = EpgIndex(mapOf("Sky.News.HD.uk" to Untouchable(listOf(show("s", "news")))), mapOf("Sky.News.HD.uk" to EpgChannelMeta("Sky News")))
        repeat(3) {
            assertEquals(1, EpgResolver.programs(ch("1", "Sky News"), epg, emptyMap(), emptyMap()).size)
            assertEquals(1, EpgResolver.programs(ch("2", "Other", "SkyNews.uk"), epg, emptyMap(), emptyMap()).size)
        }
    }

    @Test fun indexesStayOutOfEqualityCopyAndTheFile() {
        val epg = EpgIndex(mapOf("Sky.News.HD.uk" to listOf(show("s", "news"))), mapOf("Sky.News.HD.uk" to EpgChannelMeta("قناة")), 5)
        val cold = epg.copy()
        val coldJson = Json.encodeToString(EpgIndex.serializer(), epg)
        epg.warm()
        assertEquals(cold, epg)
        assertEquals(cold.hashCode(), epg.hashCode())
        assertEquals(coldJson, Json.encodeToString(EpgIndex.serializer(), epg))
        assertEquals(setOf("byChannel", "channelMeta", "fetchedAt"), Json.parseToJsonElement(coldJson).jsonObject.keys)

        val read = Json.decodeFromString(EpgIndex.serializer(), coldJson)
        assertEquals(epg, read)
        assertEquals(epg.idIndex, read.idIndex)
        assertEquals(epg.nameIndex, read.nameIndex)
        assertTrue(Json.decodeFromString(EpgIndex.serializer(), "{}").nameIndex.isEmpty())

        val other = epg.copy(byChannel = mapOf("BBCOne.uk" to emptyList()), channelMeta = emptyMap())
        assertEquals(mapOf("bbconeuk" to "BBCOne.uk"), other.idIndex)
        assertEquals(mapOf("bbconeuk" to "BBCOne.uk"), other.nameIndex)
    }

    @Test fun lookupsFromManyThreads() {
        val pool = Executors.newFixedThreadPool(8)
        try {
            val r = Random(11)
            repeat(200) {
                val epg = guide(r)
                val channels = channels(r)
                val counts = EpgResolver.tvgCounts(channels)
                val expected = channels.map { OldResolver.programs(it, epg, counts, emptyMap()) }
                val start = CyclicBarrier(8)
                val got = List(8) { n ->
                    pool.submit(Callable {
                        start.await()
                        if (n == 0) epg.warm()
                        Triple(channels.map { EpgResolver.programs(it, epg, counts, emptyMap()) }, epg.idIndex, epg.nameIndex)
                    })
                }.map { it.get() }
                for ((programs, byId, byName) in got) {
                    assertEquals(expected, programs)
                    assertSame(epg.idIndex, byId)
                    assertSame(epg.nameIndex, byName)
                }
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun oldGuidesAreLetGo() {
        fun used(): WeakReference<EpgIndex> {
            val epg = guide(Random(3))
            epg.warm()
            EpgResolver.programs(ch("1", "Sky News", "nothing.like.it"), epg, emptyMap(), emptyMap())
            return WeakReference(epg)
        }
        val ref = used()
        for (i in 0 until 50) {
            if (ref.get() == null) break
            System.gc()
            Thread.sleep(20)
        }
        assertNull(ref.get())
    }
}

/** EpgResolver as it was, with its caches keyed by the guide. */
private object OldResolver {
    private val NOISE_WORDS = setOf(
        "hd", "fhd", "uhd", "4k", "sd", "raw", "alt", "backup",
        "channel", "channels", "network", "tv", "the", "and", "of", "for",
        "us", "usa", "uk", "ca", "mx", "br", "am", "fm",
    )

    private val NON_ALNUM_SPACE = Regex("[^a-z0-9\\s]")
    private val NON_ALNUM = Regex("[^a-z0-9]")
    private val DIGITS_ONLY = Regex("^\\d+$")
    private val TVG_DELIM = Regex("[._\\-:]+")
    private val CAMEL_1 = Regex("([a-z])([A-Z])")
    private val CAMEL_2 = Regex("([A-Z]+)([A-Z][a-z])")
    private val WS = Regex("\\s+")

    private val QUALITY = Regex("(?<=[A-Za-z0-9._ -])[FU]?HD(?=[._ -]|$)")
    private val idIndexCache = WeakHashMap<EpgIndex, Map<String, String>>()
    private val nameIndexCache = WeakHashMap<EpgIndex, Map<String, String>>()

    private fun tokenize(name: String): List<String> =
        name.lowercase(Locale.ROOT)
            .replace(NON_ALNUM_SPACE, " ")
            .split(WS)
            .filter { (it.length >= 2 || DIGITS_ONLY.matches(it)) && it !in NOISE_WORDS }

    private fun normalizeTvgId(tvgId: String): String =
        tvgId
            .replace(TVG_DELIM, " ")
            .replace(CAMEL_1, "$1 $2")
            .replace(CAMEL_2, "$1 $2")

    private fun alnum(s: String): String = s.lowercase(Locale.ROOT).replace(NON_ALNUM, "")

    /** An id without its punctuation and quality, since playlists and guides write one channel both "SkyNews.uk" and "Sky.News.HD.uk". Null for one that isn't plain letters. */
    fun idKey(id: String): String? =
        if (id.any { it.code > 127 }) null else alnum(id.replace(QUALITY, "")).takeIf { it.length >= 4 && !DIGITS_ONLY.matches(it) }

    private fun idIndexFor(epg: EpgIndex): Map<String, String> {
        synchronized(idIndexCache) { idIndexCache[epg]?.let { return it } }
        val map = HashMap<String, String>()
        for (id in epg.byChannel.keys) idKey(id)?.let { map.putIfAbsent(it, id) }
        synchronized(idIndexCache) { idIndexCache[epg] = map }
        return map
    }

    private fun nameKey(s: String): String =
        if (Rtl.hasArabic(s)) Rtl.normalizeArabic(s).replace(WS, "")
        else s.lowercase(Locale.ROOT).replace(NON_ALNUM, "")

    private fun nameIndexFor(epg: EpgIndex): Map<String, String> {
        synchronized(nameIndexCache) {
            nameIndexCache[epg]?.let { return it }
        }
        val map = HashMap<String, String>()
        for ((tvgId, meta) in epg.channelMeta) {
            val name = meta.displayName ?: continue
            val key = nameKey(name)
            if (key.isNotEmpty() && !map.containsKey(key)) map[key] = tvgId
        }
        for (tvgId in epg.byChannel.keys) {
            val key = nameKey(tvgId)
            if (key.isNotEmpty() && !map.containsKey(key)) map[key] = tvgId
        }
        synchronized(nameIndexCache) {
            nameIndexCache[epg] = map
        }
        return map
    }

    private fun shiftHours(channel: IptvChannel, global: Double = 0.0): Double {
        val raw = channel.attrs["tvg-shift"]
        if (raw.isNullOrEmpty()) return global
        val n = raw.toDoubleOrNull()
        return (if (n != null && n.isFinite()) n else 0.0) + global
    }

    private fun sanitize(programs: List<EpgProgram>): List<EpgProgram> {
        val sorted = programs
            .filter { it.endMs > it.startMs }
            .sortedWith(compareBy<EpgProgram> { it.startMs }.thenByDescending { it.endMs })
        val out = ArrayList<EpgProgram>(sorted.size)
        for (p in sorted) {
            val last = out.lastOrNull()
            if (last == null || p.startMs >= last.endMs) {
                out.add(p)
            } else if (p.endMs - p.startMs > last.endMs - last.startMs) {
                out[out.lastIndex] = p
            }
        }
        return out
    }

    private fun applyShift(programs: List<EpgProgram>, hours: Double): List<EpgProgram> {
        if (hours == 0.0) return sanitize(programs)
        val ms = (hours * 3_600_000.0).toLong()
        return sanitize(programs.map { it.copy(startMs = it.startMs + ms, endMs = it.endMs + ms) })
    }

    fun programs(
        channel: IptvChannel,
        epg: EpgIndex?,
        counts: Map<String, Int>,
        overrides: Map<String, String>,
        offsetHours: Double = 0.0,
    ): List<EpgProgram> {
        if (epg == null) return emptyList()
        val shift = shiftHours(channel, offsetHours)
        val override = overrides[channel.id]
        if (!override.isNullOrEmpty()) {
            val ov = epg.byChannel[override]
            return if (ov != null) applyShift(ov, shift) else emptyList()
        }
        val tvgId = channel.tvgId
        if (tvgId.isNullOrEmpty()) return nameFallback(channel, epg, shift)
        val programs = epg.byChannel[tvgId]?.takeIf { it.isNotEmpty() } ?: idKey(tvgId)?.let { idIndexFor(epg)[it] }?.let { epg.byChannel[it] }
        if (programs.isNullOrEmpty()) return nameFallback(channel, epg, shift)
        val count = counts[tvgId] ?: 0
        if (count <= 1) return applyShift(programs, shift)

        val idTokens = tokenize(normalizeTvgId(tvgId))
        if (idTokens.isEmpty()) return emptyList()
        val chTokens = tokenize(channel.name).toHashSet()
        val chAlnum = alnum(channel.name)

        for (t in idTokens) {
            if (t in chTokens) continue
            if (t.length >= 4 && chAlnum.contains(t)) continue
            return emptyList()
        }
        return applyShift(programs, shift)
    }

    private fun nameFallback(
        channel: IptvChannel,
        epg: EpgIndex,
        shift: Double,
    ): List<EpgProgram> {
        val key = nameKey(channel.name)
        if (key.length < 3) return emptyList()
        val tvgId = nameIndexFor(epg)[key] ?: return emptyList()
        val programs = epg.byChannel[tvgId]
        if (programs.isNullOrEmpty()) return emptyList()
        return applyShift(programs, shift)
    }
}
