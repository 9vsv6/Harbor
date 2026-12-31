package app.harbor.android.data.iptv

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Base64

/** Mirrors PC tests/xtream-batches.test.ts and tests/xtream-names.test.ts. */
class XtreamEngineTest {

    // ---- xtream-batches.test.ts ----

    @Test
    fun publishesMappedRowsInOrderAndYieldsBetweenBatches() = runBlocking {
        val events = mutableListOf<String>()
        val published = mutableListOf<List<Int>>()

        val result = Xtream.processInBatches(
            values = listOf(1, 2, 3, 4, 5),
            batchSize = 2,
            map = { v, _ -> v * 10 },
            onBatch = { batch, progress ->
                published.add(batch.toList())
                events.add("publish:${progress.processed}/${progress.total}")
                true
            },
            yieldControl = { events.add("yield") },
        )

        assertEquals(listOf(10, 20, 30, 40, 50), result)
        assertEquals(listOf(listOf(10, 20), listOf(30, 40), listOf(50)), published)
        assertEquals(listOf("publish:2/5", "yield", "publish:4/5", "yield", "publish:5/5"), events)
    }

    @Test
    fun skipsRejectedRowsWithoutLosingProgress() = runBlocking {
        val progress = mutableListOf<String>()
        val result = Xtream.processInBatches(
            values = listOf(1, 2, 3, 4),
            batchSize = 2,
            map = { v, _ -> if (v % 2 == 0) v else null },
            onBatch = { _, state ->
                progress.add("${state.processed}/${state.total}")
                true
            },
            yieldControl = {},
        )
        assertEquals(listOf(2, 4), result)
        assertEquals(listOf("2/4", "4/4"), progress)
    }

    @Test
    fun stopsProcessingWhenPublisherRejectsStaleRequest() = runBlocking {
        var yields = 0
        val result = Xtream.processInBatches(
            values = listOf(1, 2, 3, 4, 5, 6),
            batchSize = 2,
            map = { v, _ -> v },
            onBatch = { _, progress -> progress.processed < 4 },
            yieldControl = { yields += 1 },
        )
        assertEquals(listOf(1, 2, 3, 4), result)
        assertEquals(1, yields)
    }

    @Test
    fun processesLarge16113ItemCatalogWithoutImplicitCap() = runBlocking {
        val rows = List(16_113) { it }
        var batches = 0
        val result = Xtream.processInBatches(
            values = rows,
            batchSize = 256,
            map = { v, _ -> v },
            onBatch = { _, _ ->
                batches += 1
                true
            },
            yieldControl = {},
        )
        assertEquals(16_113, result.size)
        assertEquals(63, batches)
    }

    // ---- xtream-names.test.ts ----

    @Test
    fun providerNamesDecodeValidUtf8WhilePlainMalformedAndControlNamesSurvive() {
        for (title in listOf("Café cinéma", "الأخبار", "Movie Night")) {
            val encoded = Base64.getEncoder().encodeToString(title.toByteArray(Charsets.UTF_8))
            assertEquals(title, Xtream.decodeBase64(encoded))
        }
        for (title in listOf("News", "BBC One", "////", "AAA=", "not-base64")) {
            assertEquals(title, Xtream.decodeBase64(title))
        }
        assertEquals("", Xtream.decodeBase64(null))
    }

    @Test
    fun liveChannelsDecodeBase64NamesAndAttachCatchupMetadata() {
        val encoded = Base64.getEncoder().encodeToString("Café cinéma".toByteArray(Charsets.UTF_8))
        val cats = Json.parseToJsonElement("""[{"category_id":"10","category_name":"FR | Cinema"}]""")
        val streams = Json.parseToJsonElement(
            """
            [
              {"stream_id":1,"name":"$encoded","category_id":"10","tv_archive":1,"tv_archive_duration":7},
              {"stream_id":2,"name":"BBC One","epg_channel_id":"bbc1.uk"}
            ]
            """.trimIndent(),
        )
        val creds = XtreamCreds("https://provider.example.com", "demo", "secret")
        val channels = Xtream.parseLiveChannelsFromJson(creds, "names", cats, streams)
        assertEquals(listOf("Café cinéma", "BBC One"), channels.map { it.name })
        assertEquals("FR | Cinema", channels[0].group)
        assertEquals("xtream", channels[0].attrs["catchup"])
        assertEquals("7", channels[0].attrs["catchup-days"])
        assertEquals("https://provider.example.com/live/demo/secret/1.ts", channels[0].url)
        assertEquals("bbc1.uk", channels[1].tvgId)
    }
}
