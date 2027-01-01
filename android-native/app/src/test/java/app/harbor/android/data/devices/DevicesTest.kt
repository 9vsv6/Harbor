package app.harbor.android.data.devices

import app.harbor.android.data.Net
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The expected values were made with the same Web Crypto steps as Harbor PC's key-agreement.ts, device-key.ts and channel.ts. */
class DevicesTest {
    private val privateA = DeviceCrypto.unhex("308187020100301306072a8648ce3d020106082a8648ce3d030107046d306b02010104201111111111111111111111111111111111111111111111111111111111111111a144034200040217e617f0b6443928278f96999e69a23a4f2c152bdf6d6cdf66e5b80282d4ed194a7debcb97712d2dda3ca85aa8765a56f45fc758599652f2897c65306e5794")
    private val publicA = "040217e617f0b6443928278f96999e69a23a4f2c152bdf6d6cdf66e5b80282d4ed194a7debcb97712d2dda3ca85aa8765a56f45fc758599652f2897c65306e5794"
    private val publicB = "04d65a93977caa3d1b081852ff57a79e465f1660577304baead505dd3a48589cf350185e895372df6221ea3a137557e473fddb6755f05bd507c3c533fce9c91285"
    private val account = "1c28e7c91f9d79bb818178ecd4b8fdaa8691817959ca772f"
    private val accountHash = "082ff8c8e8b2e7ecd9a531acdfe7b2cb35bb461708b5cc33430522a5ce35a02f"

    @Test fun keysAgreeAsOnPc() {
        val secret = DeviceCrypto.agree(privateA, publicB, DeviceCrypto.PAIR_CODE)!!
        assertEquals("7917f10293c1a7f4c32e5521b09293344923d7c46e96a309952fca412601aa5f", secret)
        assertEquals("b3ee5898a55d69be2535eb8758ee5bd4e5bd0bd2ed4a6cfdf09bd0e922ea1692", DeviceCrypto.codeProof(secret, "ABCD2345"))
        assertEquals("8913001672f4ae8fbaa88a0e9615a887e85ad26dd7a27934", DeviceCrypto.codeToken(secret, "ABCD2345"))
        // The order of the two ids doesn't matter.
        assertEquals(account, DeviceCrypto.accountToken(privateA, "bbb", "aaa", publicB))
        assertEquals(accountHash, DeviceCrypto.sha256(account))
        assertEquals("25075d00c79706870c837f5d8f735bebde80bb0ba488533486abd18f172d34c3", DeviceCrypto.playOnProof(accountHash, "a".repeat(32), "7", """{"action":"playMeta"}"""))
    }

    @Test fun newKeysAgreeBothWaysAndBadOnesAreRefused() {
        repeat(20) {
            val a = DeviceCrypto.newPair()
            val b = DeviceCrypto.newPair()
            assertTrue(DeviceCrypto.isPublicKey(a.publicKey))
            assertEquals(DeviceCrypto.agree(a.privateKey, b.publicKey, "x"), DeviceCrypto.agree(b.privateKey, a.publicKey, "x"))
        }
        // Not a point of the curve.
        assertNull(DeviceCrypto.agree(privateA, "04" + "1".repeat(128), "x"))
        assertNull(DeviceCrypto.agree(privateA, "02" + publicA.drop(2), "x"))
    }

    private class Ends(scope: CoroutineScope, answer: suspend (String, JsonElement?) -> JsonElement?) {
        lateinit var host: DeviceLink
        lateinit var client: DeviceLink
        val sent = java.util.Collections.synchronizedList(mutableListOf<JsonObject>())
        init {
            val hash = DeviceCrypto.sha256("t".repeat(48))
            host = DeviceLink("c", "Client", "", hash, "ctx", true, scope, { client.receive(it) }, answer) {}
            client = DeviceLink("h", "Host", "10.0.0.1", hash, "ctx", false, scope, { sent += it; host.receive(it) }, { _, _ -> null }) {}
        }
    }

    @Test fun linkCarriesRequestsAndRefusesReplays() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val ends = Ends(scope) { command, body -> if (command == "ping") body else throw DeviceError("denied") }
        assertEquals(JsonPrimitive("hi"), ends.client.request("ping", JsonPrimitive("hi")))
        val refused = runCatching { ends.client.request("set") }.exceptionOrNull()
        assertEquals("denied", refused?.message)
        assertFalse(ends.sent.toString().contains("ping"))
        ends.host.receive(ends.sent.first())
        assertTrue(ends.host.closed)
        scope.cancel()
    }

    @Test fun linkReadsWhatPcSends() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val got = CompletableDeferred<String>()
        val link = DeviceLink("h", "PC", "10.0.0.1", accountHash, "0".repeat(32) + "f".repeat(32), false, scope, {}, { command, _ -> got.complete(command); null }) {}
        link.receive(buildJsonObject { put("sequence", 1); put("iv", "BwcHBwcHBwcHBwcH"); put("data", "NDQfLp6z8bgeD+61d0zDAUjnSXsqUm09e4UXsaiTDK1PHydnM6wu/C7AATUz6V2xHG/DnXc=") })
        assertEquals("ping", withTimeout(2_000) { got.await() })
        assertFalse(link.closed)
        scope.cancel()
    }

    private val peer = DeviceIdentity("p", "Phone", "android", "1")

    @Test fun pairingCodeHasLimits() {
        var now = 0L
        val saved = mutableListOf<String>()
        val host = HostPairing({ now }, { "ABCD2345" }) { _, token, _ -> saved += token }
        assertTrue(host.begin(1, peer, null) is HostPairing.Begin.Ok)
        // One pairing at a time, and only its own socket may answer.
        assertEquals("busy", (host.begin(2, peer, null) as HostPairing.Begin.No).code)
        assertEquals("busy", (host.submit(2, "ABCD2345", null, null) as HostPairing.Answer.No).code)
        repeat(4) { assertEquals("badCode", (host.submit(1, "00000000", null, null) as HostPairing.Answer.No).code) }
        assertEquals("expired", (host.submit(1, "00000000", null, null) as HostPairing.Answer.No).code)
        assertNull(host.pending.value)
        assertTrue(host.begin(1, peer, null) is HostPairing.Begin.Ok)
        now += HostPairing.TTL_MS
        assertEquals("expired", (host.submit(1, "ABCD2345", null, null) as HostPairing.Answer.No).code)
        // The fifth wrong code counts as well: ten more shut pairing for ten minutes.
        repeat(2) { assertTrue(host.begin(1, peer, null) is HostPairing.Begin.Ok); repeat(5) { host.submit(1, "1", null, null) } }
        now += 60_000
        assertEquals("busy", (host.begin(1, peer, null) as HostPairing.Begin.No).code)
        now += 10 * 60_000
        assertTrue(host.begin(1, peer, null) is HostPairing.Begin.Ok)
        assertTrue(host.submit(1, "abcd-2345", null, null) is HostPairing.Answer.Ok)
        assertEquals(1, saved.size)
    }

    @Test fun keysPairedByCodeNeverSendTheCodeOrToken() = runBlocking {
        val saved = CompletableDeferred<String>()
        val host = HostPairing(newCode = { "ABCD2345" }) { _, token, _ -> saved.complete(token) }
        val heard = java.util.Collections.synchronizedList(mutableListOf<String>())
        lateinit var server: LanSocketServer
        server = LanSocketServer(0, object : LanSocketServer.Listener {
            override fun onOpen(client: Int) = server.send(client, """{"t":"hello","proto":1,"server":"harbor-remote","trust":"1","challenge":"${"a".repeat(32)}"}""")
            override fun onClose(client: Int) = host.release(client)
            override fun maxMessage(client: Int) = 64 * 1024
            override fun onText(client: Int, text: String) {
                heard += text
                val frame = Net.json.parseToJsonElement(text) as JsonObject
                if (frame.text("t") != "pair") return
                val id = frame.text("id")!!
                if (frame.text("step") == "begin") {
                    val begun = host.begin(client, readIdentity(frame["peer"] as JsonObject), frame.text("pub")) as HostPairing.Begin.Ok
                    server.send(client, """{"t":"ack","id":"$id","ok":true,"len":8,"pub":"${begun.publicKey}"}""")
                } else when (val answer = host.submit(client, frame.text("code"), frame.text("token"), frame.text("proof"))) {
                    is HostPairing.Answer.No -> server.send(client, """{"t":"ack","id":"$id","ok":false,"code":"${answer.code}"}""")
                    is HostPairing.Answer.Ok -> server.send(client, """{"t":"ack","id":"$id","ok":true,"adopted":${answer.token == null},"peer":{"id":"pc","name":"PC","platform":"windows","version":"1"}}""")
                }
            }
        })
        assertTrue(server.start())
        val session = PairSession(peer, "127.0.0.1", "pc", server.boundPort)
        try {
            session.open()
            assertEquals("badCode", runCatching { session.submit("1111-1111", 5) }.exceptionOrNull()?.message)
            val paired = session.submit("abcd-2345", 5)
            assertEquals(withTimeout(2_000) { saved.await() }, paired.token)
            assertEquals("PC", paired.name)
            assertTrue(paired.proofs)
            assertTrue(heard.none { paired.token in it || "ABCD2345" in it || "2345" in it.replace(Regex("[0-9a-f]{40,}"), "") })
        } finally {
            session.close()
            server.stop()
        }
    }

    @Test fun serverKeepsWebsitesOut() {
        for (ok in listOf(null, "file://", "http://tauri.localhost", "http://localhost:1420", "http://192.168.1.5:11471")) assertTrue("$ok", LanSocketServer.allowedOrigin(ok))
        for (bad in listOf("null", "https://example.com", "http://192.168.1.5.example.com", "http://8.8.8.8")) assertFalse(bad, LanSocketServer.allowedOrigin(bad))
        assertTrue(LanDevices.lanAddress("172.31.0.1"))
        for (bad in listOf("172.32.0.1", "8.8.8.8", "10.0.0", "010.0.0.1", "10.0.0.256", "evil.com")) assertFalse(bad, LanDevices.lanAddress(bad))
    }

    private val self = DeviceIdentity("self", "S24", "android", "1")
    private val day = 24 * 60 * 60_000L
    private val now = 200 * day
    private fun account(vararg devices: Pair<String, AccountDevice>) = JsonObject(devices.associate { (id, device) -> id to AccountDevices.encode(device) })
    private fun device(name: String, at: Long = now, unpaired: List<String> = emptyList(), removed: Map<String, Long> = emptyMap(), platform: String = "windows") =
        AccountDevice(name, platform, publicB, unpaired, removed, at)
    private fun apply(records: DeviceRecords, known: JsonObject) = AccountDevices.apply("self", records, known, now) { id, _ -> (id + "0".repeat(48)).take(48) }

    @Test fun accountPairsItsDevices() {
        val first = apply(DeviceRecords(), account("self" to device("S24"), "pc" to device("PC"), "tv" to device("LG", platform = "tv"), "old" to device("Old", at = now - 91 * day)))
        assertEquals(setOf("PC", "LG"), first.pairedNames.toSet())
        assertEquals(listOf("pc"), first.records.paired.map { it.peerId })
        assertEquals(setOf("pc", "tv"), first.records.trusted.map { it.peerId }.toSet())
        assertEquals(listOf("pc"), first.records.options.peers)
        // Nothing new the second time, and gone once the account no longer lists it.
        val again = apply(first.records, account("pc" to device("PC"), "tv" to device("LG", platform = "tv")))
        assertEquals(first.records, again.records)
        assertTrue(again.pairedNames.isEmpty())
        assertEquals(DeviceRecords(), apply(first.records, account()).records)
        assertEquals(DeviceRecords(), AccountDevices.withoutAccount(first.records))
    }

    @Test fun forgettingAndPairingByHandAreRespected() {
        val paired = apply(DeviceRecords(), account("pc" to device("PC"))).records
        val forgotten = paired.forget("pc", everywhere = false, now)
        assertTrue(apply(forgotten, account("pc" to device("PC"))).records.paired.isEmpty())
        // By hand again: its own token stays, whatever the account says.
        val byHand = forgotten.remember(PairedDevice("pc", "h".repeat(48), "PC", "windows", pairedAt = now))
        assertTrue(byHand.unpaired.isEmpty())
        assertEquals("h".repeat(48), apply(byHand, account("pc" to device("PC", unpaired = listOf("self")))).records.paired("pc")?.token)
        // Two hours later the other device's unpairing counts.
        val older = byHand.copy(paired = byHand.paired.map { it.copy(pairedAt = now - 2 * 60 * 60_000L) })
        assertNull(apply(older, account("pc" to device("PC", unpaired = listOf("self")))).records.paired("pc"))
        // Forgotten on all devices: every other one drops it, unless paired by hand since.
        val everywhere = account("tab" to device("Tab", removed = mapOf("pc" to now - 1000)), "pc" to device("PC"))
        assertNull(apply(paired, everywhere).records.paired("pc"))
        assertNotNull(apply(byHand, everywhere).records.paired("pc"))
    }

    @Test fun eachDeviceWritesOnlyItsOwnRecord() {
        val mine = AccountDevices.encode(device("S24"))
        val local = AccountDevices.document(mapOf("self" to mine, "pc" to AccountDevices.encode(device("Wrong"))))
        val incoming = AccountDevices.document(mapOf("pc" to AccountDevices.encode(device("PC")), "self" to AccountDevices.encode(device("Older"))))
        val merged = AccountDevices.items(AccountDevices.merge("self", local, incoming, now))
        assertEquals("S24", AccountDevices.read("self", merged["self"]!!)?.name)
        assertEquals("PC", AccountDevices.read("pc", merged["pc"]!!)?.name)
        // The uploaded shape leaves out what is empty, and a week passes between check-ins.
        assertEquals(setOf("name", "platform", "pub", "at"), (mine as JsonObject).keys)
        val known = AccountDevices.items(local)
        assertEquals(now, AccountDevices.own(self, publicA, DeviceRecords(), known, 0, now + day).at)
        assertEquals(now + 8 * day, AccountDevices.own(self, publicA, DeviceRecords(), known, 0, now + 8 * day).at)
        assertNull(AccountDevices.read("x", buildJsonObject { put("name", "x"); put("pub", "nope"); put("at", 1) }))
    }

    @Test fun remoteOnlyOpensTitles() {
        fun title(id: String, play: Boolean = false, extra: Map<String, JsonElement> = emptyMap()) =
            RemoteControl.title(JsonObject(mapOf<String, JsonElement>("metaId" to JsonPrimitive(id), "metaType" to JsonPrimitive("series"), "name" to JsonPrimitive("X")) + extra), play)
        assertEquals("tt1", title("tt1")?.meta?.id)
        for (bad in listOf("", "file:///etc/hosts", "magnet:?x", "http://a", "iptv:1", "plugin:x")) assertNull(bad, title(bad))
        assertEquals(3, title("tt1", true, mapOf("season" to JsonPrimitive(1), "episode" to JsonPrimitive(3)))?.episode)
        assertNull(title("tt1", true, mapOf("season" to JsonPrimitive(1))))
        val now = RemoteNow("A", mediaId = "tt1", season = 1, episode = 2, durationSec = 10.0, playing = true, hasNext = true)
        assertEquals(now, RemoteNow.read(now.encode(1)))
        assertTrue(RemoteNow.read(RemoteNow().encode(1))!!.idle)
    }

    @Test fun p2pStaysWithTheChosenDevice() {
        val records = DeviceRecords(DeviceOptions(peers = listOf("a", "b"), p2pPeers = listOf("a", "b")), paired = listOf(PairedDevice("a", "t", "PC")))
        assertEquals(P2pEngine.Device("u"), DeviceNetwork.engine(records, mapOf("b" to "u"), true))
        assertEquals(P2pEngine.Away("PC"), DeviceNetwork.engine(records, emptyMap(), true))
        val auto = records.copy(options = records.options.copy(engine = "auto"))
        assertEquals(P2pEngine.Local, DeviceNetwork.engine(auto, mapOf("b" to "u"), true))
        assertEquals(P2pEngine.Device("u"), DeviceNetwork.engine(auto, mapOf("b" to "u"), false))
        assertEquals(P2pEngine.Local, DeviceNetwork.engine(DeviceRecords(), mapOf("b" to "u"), true))
    }

    @Test fun announcementNamesTheDeviceItCameFrom() {
        fun label(text: String) = byteArrayOf(text.length.toByte()) + text.toByteArray()
        val header = byteArrayOf(0, 0, 0x84.toByte(), 0, 0, 0, 0, 1, 0, 0, 0, 0)
        val body = label("_harbor-app") + label("_tcp") + label("local") + byteArrayOf(0) + label("DESKTOP-QOATK0U 855924")
        val message = header + body
        assertEquals(listOf("DESKTOP-QOATK0U 855924"), LanDevices.announced(message, message.size))
        val question = message.copyOf().also { it[2] = 0 }
        assertEquals(emptyList<String>(), LanDevices.announced(question, question.size))
        val other = header + label("_airplay") + label("DESKTOP-QOATK0U 855924")
        assertEquals(emptyList<String>(), LanDevices.announced(other, other.size))
        assertEquals(emptyList<String>(), LanDevices.announced(message, 30))
    }

    private fun state() = app.harbor.android.data.profilesync.SyncPrefs(app.harbor.android.data.AppSettings(), app.harbor.android.data.PlayerPrefs(), true)

    @Test fun pairedDevicesSeeOnlyReviewedSettings() {
        val sent = DeviceSettings.read(state())
        assertTrue(sent.size > 60)
        for ((key, value) in sent) assertTrue(key, DeviceSettings.valid(key, value))
        for (key in sent.keys) assertFalse(key, Regex("key$|token|secret|password|url", RegexOption.IGNORE_CASE).containsMatchIn(key))
        assertNull(DeviceSettings.changed(state(), "tmdbKey", JsonPrimitive("x")))
        assertNull(DeviceSettings.changed(state(), "subFontSize", JsonPrimitive(4000)))
        assertNull(DeviceSettings.changed(state(), "autoSkipRecap", JsonPrimitive("true")))
        val before = state()
        val on = !before.settings.autoSkipRecap
        assertEquals(on, DeviceSettings.changed(before, "autoSkipRecap", JsonPrimitive(on))!!.settings.autoSkipRecap)
        // PC takes only values on its own steps.
        assertEquals("1.15", DeviceSettings.stepped("episodeCardScale", 1.149)!!.content)
        assertEquals("30", DeviceSettings.stepped("skipButtonHideSec", 31.0)!!.content)
    }

    @Test fun editorSendsOneChangeAtATimeAndKeepsTheNewest() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val values = java.util.concurrent.ConcurrentHashMap<String, JsonElement>(mapOf("subFontSize" to JsonPrimitive(46), "subBold" to JsonPrimitive(false)))
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val ends = Ends(scope) { command, body ->
            if (command == "set") { body as JsonObject; asked += body.text("key")!!; kotlinx.coroutines.delay(60); values[body.text("key")!!] = body["value"]!! }
            JsonObject(values.toMap() + ("tmdbKey" to JsonPrimitive("never")))
        }
        // The one thread the editor is used from, as the main thread is in the app.
        val main = Dispatchers.Default.limitedParallelism(1)
        val editor = DeviceEditor("h", CoroutineScope(SupervisorJob() + main)) { ends.client }
        withTimeout(4_000) { while (editor.state.value.values == null) kotlinx.coroutines.delay(10) }
        assertFalse("tmdbKey" in editor.state.value.values!!)
        kotlinx.coroutines.withContext(main) { for (size in 50..60) editor.set("subFontSize", JsonPrimitive(size)) }
        assertEquals(JsonPrimitive(60), editor.state.value.values!!["subFontSize"])
        withTimeout(4_000) { while (editor.state.value.saving || values["subFontSize"] != JsonPrimitive(60)) kotlinx.coroutines.delay(10) }
        assertTrue(asked.size <= 3)
        scope.cancel()
    }

    @Test fun processingServesP2pAndServerStepsAside() {
        val records = DeviceRecords(options = DeviceOptions(peers = listOf("a", "b"), processingPeers = listOf("a", "gone"), process = true, serverUrl = "http://10.0.0.9:11470").settled())
        assertEquals(listOf("a"), records.options.processingPeers)
        assertEquals(listOf("a"), records.options.p2pPeers)
        assertEquals(P2pEngine.Device("http://a"), DeviceNetwork.engine(records, mapOf("a" to "http://a", "b" to "http://b"), true))
        assertTrue(DeviceNetwork.engine(records, emptyMap(), true) is P2pEngine.Away)
        val plain = DeviceRecords(options = DeviceOptions(serverUrl = "http://10.0.0.9:11470"))
        assertEquals(P2pEngine.Server("http://10.0.0.9:11470", false), DeviceNetwork.engine(plain, emptyMap(), true))
        // With no engine here, there is nothing to fall back to.
        assertEquals(P2pEngine.Server("http://10.0.0.9:11470", true), DeviceNetwork.engine(plain, emptyMap(), false))
        assertEquals(P2pEngine.Local, DeviceNetwork.engine(DeviceRecords(options = plain.options.copy(useServer = false)), emptyMap(), true))
    }

    @Test fun serverAddresses() {
        assertEquals("http://192.168.1.50:11470", StreamServer.normalize(" 192.168.1.50:11470/ "))
        assertEquals("192.168.1.50:11470", StreamServer.host("http://192.168.1.50:11470"))
        for (good in listOf("192.168.1.50:11470", "https://home.example/x", "http://nas:11470")) assertTrue(good, StreamServer.valid(good))
        for (bad in listOf("", "ftp://nas", "http:///x", "a b", "/x", "http://me:pw@nas")) assertFalse(bad, StreamServer.valid(bad))
    }

    @Test fun onlyPlainWebFilesAreProcessed() {
        assertTrue(VideoProcessing.eligible("https://host.example/film.mkv?x=1", mapOf("User-Agent" to "x")))
        for (bad in listOf("http://127.0.0.1:1/a.mkv", "http://localhost/a.mkv", "https://h.example/a.m3u8", "https://h.example/a.ts?x", "content://a", "file:///a.mkv")) assertFalse(bad, VideoProcessing.eligible(bad, emptyMap()))
        assertFalse(VideoProcessing.eligible("https://h.example/a.mkv", mapOf("Referer" to "x")))
        assertEquals("anime4k/Anime4K_Clamp_Highlights.glsl", VideoProcessing.anime4k("A", false).first())
        assertEquals(7, VideoProcessing.anime4k("AA", true).size)
        assertTrue(VideoProcessing.anime4k("", true).isEmpty())
    }

    @Test fun remoteStateSurvivesTheTrip() {
        val now = RemoteNow(title = "Film", typing = "", placeholder = "Search", target = "Pad", casts = listOf(RemoteNow.Cast("c", "TV", "chromecast")), castId = "c", version = "1.0")
        val read = RemoteNow.read(now.encode(1))!!
        assertEquals("", read.typing)
        assertEquals(now.casts, read.casts)
        assertEquals("c", read.castId)
        assertEquals("Pad", read.target)
        assertNull(RemoteNow.read(RemoteNow(target = "Pad").encode(1))!!.typing)
    }

    @Test fun textFromARemoteWaitsForTheSearchPageToOpen() {
        val typed = ArrayList<String>()
        val field = app.harbor.android.data.devices.RemoteTyping.Field("Search", { "" }, { typed += it }, { typed += "sent" }, {})
        val typing = app.harbor.android.data.devices.RemoteTyping
        typing.set("nobody asked")
        typing.ask()
        org.junit.Assert.assertTrue(typing.asked.value)
        typing.set("kla")
        typing.set("klaus")
        typing.submit()
        typing.add(field)
        org.junit.Assert.assertFalse(typing.asked.value)
        org.junit.Assert.assertEquals(listOf("klaus", "sent"), typed)
        typing.set("elf")
        typing.remove(field)
        typing.add(field)
        typing.remove(field)
        org.junit.Assert.assertEquals(listOf("klaus", "sent", "elf"), typed)
    }

    @Test
    fun `a title sent to another device carries only its own name`() {
        org.junit.Assert.assertEquals("Dexter: Resurrection", RemoteSession.ownName("series", "Dexter: Resurrection · S1 · E1"))
        org.junit.Assert.assertEquals("Dexter: Resurrection", RemoteSession.ownName("series", "Dexter: Resurrection"))
        org.junit.Assert.assertEquals("Movie · Part 2", RemoteSession.ownName("movie", "Movie · Part 2"))
    }

    @Test fun `text typed on PC's remote arrives, and what this app types reaches PC and older versions`() {
        val pc = kotlinx.serialization.json.buildJsonObject { put("action", kotlinx.serialization.json.JsonPrimitive("setText")); put("value", kotlinx.serialization.json.JsonPrimitive("dune")) }
        assertEquals("dune", RemoteControl.typed(pc))
        val sent = kotlinx.serialization.json.buildJsonObject { with(RemoteControl) { typed("dune") } }
        assertEquals(setOf("value", "text"), sent.keys)
        assertEquals("dune", RemoteControl.typed(kotlinx.serialization.json.JsonObject(sent - "value")))
        assertEquals(null, RemoteControl.typed(kotlinx.serialization.json.JsonObject(emptyMap())))
    }
}
