package app.harbor.android.data.profilesync

import app.harbor.android.data.AniList
import app.harbor.android.data.Mal
import app.harbor.android.data.Net
import app.harbor.android.data.Simkl
import app.harbor.android.data.StremioException
import app.harbor.android.data.Trakt
import app.harbor.android.data.TrackerAuth
import app.harbor.android.data.profilesync.ProfileSyncMerge.number
import app.harbor.android.data.profilesync.ProfileSyncMerge.text
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Base64

/** Devices signed in to one Harbor account, with a stand-in for its store of sign-ins and for the services. */
class SecretSyncTest {
    private class Row(val value: JsonObject, val revision: Long)

    private class Server : SecretRemote {
        var rev = 10L
        var signIns = true
        var paid = false
        var down = false
        var missing = false
        val stremio = LinkedHashMap<String, Row>()
        val trackers = LinkedHashMap<Pair<String, String>, Row>()
        val keys = LinkedHashMap<String, LinkedHashMap<String, Row>>()
        val leases = HashMap<Pair<String, String>, String>()
        var saves = 0
        val everything = StringBuilder()

        private fun on(value: Boolean, name: String, rows: List<JsonObject>) = JsonObject(mapOf("on" to JsonPrimitive(value), name to JsonArray(rows)))

        override suspend fun postSecret(store: String, action: String, body: JsonObject, match: Long?): JsonObject {
            if (down) throw SecretError(0)
            if (missing) throw SecretError(404)
            everything.append(body)
            val profile = body.text("profile").orEmpty()
            val tracker = profile to body.text("service").orEmpty()
            return when ("$store/$action") {
                "stremio/sessions/switch" -> { signIns = body.flag(); if (!signIns) { stremio.clear(); trackers.clear() }; buildJsonObject { put("on", signIns) } }
                "paid-keys/switch" -> { paid = body.flag(); if (!paid) keys.clear(); buildJsonObject { put("on", paid) } }
                "stremio/sessions/read" -> on(signIns, "sessions", stremio.map { (p, r) -> JsonObject(r.value + mapOf("profile" to JsonPrimitive(p), "savedAt" to JsonPrimitive(r.revision))) })
                "stremio/sessions/save" -> {
                    val key = body.text("authKey")!!
                    val held = stremio[profile]
                    if (held == null || body["onlyIfEmpty"] == JsonPrimitive(false)) stremio[profile] = Row(buildJsonObject { put("authKey", key); put("userId", owner(key)?.id ?: throw SecretError(422)) }, ++rev)
                    saves++
                    buildJsonObject { put("revision", stremio.getValue(profile).revision) }
                }
                "stremio/sessions/remove" -> { if (match == null || stremio[profile]?.revision == match) stremio.remove(profile); JsonObject(emptyMap()) }
                "trackers/read" -> on(signIns, "sessions", trackers.map { (k, r) -> buildJsonObject { put("profile", k.first); put("service", k.second); put("session", r.value); put("revision", r.revision) } })
                "trackers/save" -> {
                    val wanted = body.number("revision")
                    if (body["revision"] !is JsonNull && (trackers[tracker]?.revision ?: 0L) != wanted) throw SecretError(412)
                    trackers[tracker] = Row(body["session"] as JsonObject, ++rev)
                    saves++
                    buildJsonObject { put("revision", rev) }
                }
                "trackers/remove" -> { if (match == null || trackers[tracker]?.revision == match) trackers.remove(tracker); JsonObject(emptyMap()) }
                "trackers/claim" -> {
                    if (trackers[tracker]?.revision != body.number("revision")) throw SecretError(412)
                    if (tracker in leases) throw SecretError(409)
                    leases[tracker] = "lease${++rev}"
                    buildJsonObject { put("lease", leases[tracker]) }
                }
                "trackers/release" -> { if (leases[tracker] == body.text("lease")) leases.remove(tracker); JsonObject(emptyMap()) }
                "paid-keys/read" -> on(paid, "profiles", keys.map { (p, f) ->
                    JsonObject(mapOf("profile" to JsonPrimitive(p), "fields" to JsonObject(f.mapValues { (_, r) -> JsonObject(r.value + ("revision" to JsonPrimitive(r.revision))) })))
                })
                "paid-keys/save" -> {
                    rev++
                    val mine = keys.getOrPut(profile) { LinkedHashMap() }
                    (body["fields"] as JsonObject).forEach { (name, v) -> mine[name] = Row(buildJsonObject { put("value", (v as JsonObject).text("value")) }, rev) }
                    saves++
                    buildJsonObject { put("revision", rev) }
                }
                else -> error("$store/$action")
            }
        }

        private fun JsonObject.flag() = (this["on"] as JsonPrimitive).booleanOrNull!!
    }

    private class Device(val server: Server, private val syncIds: Map<String, String> = mapOf("p1" to "S")) : SecretHost {
        var here: SecretProfile? = SecretProfile("p1", primary = true, sharesStremio = false, account = "acc", primaryAccount = "acc")
        var session: StremioSignIn? = null
        val auths = HashMap<SignInService, TrackerAuth>()
        var debrid = mapOf("rdKey" to "", "tbKey" to "")
        val removed = hashSetOf<String>()
        var on = true
        val storage = ProfileSyncStorage(ProfileSyncTest.Prefs())
        val sync = SecretSync(storage, server, { on }, { "acc" }, { syncIds[it] }, { removed }, { this }, {}, { NOW }, 1)

        fun run() = runBlocking { sync.run() }
        fun signIn(service: SignInService, auth: TrackerAuth) { auths[service] = auth; sync.trackerEdited(service, true) }
        fun signOut(service: SignInService) { auths.remove(service); sync.trackerEdited(service, false) }
        fun signInStremio(key: String) { session = StremioSignIn(key, owner(key)!!.email); sync.stremioEdited(true) }
        fun type(name: String, value: String) { debrid = debrid + (name to value); sync.paidEdited(mapOf(name to value)) }

        override fun profile() = here
        override fun stremio() = session
        override suspend fun stremioOwner(authKey: String) = owner(authKey) ?: throw StremioException("Session does not exist")
        override suspend fun installStremio(profileId: String, session: StremioSignIn) = true.also { this.session = session }
        override fun tracker(service: SignInService) = auths[service]
        override fun installTracker(profileId: String, service: SignInService, was: TrackerAuth?, next: TrackerAuth): Boolean {
            if (here?.id != profileId || auths[service]?.accessToken != was?.accessToken) return false
            auths[service] = next
            return true
        }
        override fun paidKeys() = debrid
        override fun writePaidKeys(patch: Map<String, String>) { debrid = debrid + patch }
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        /** "ended…" is a session Stremio no longer accepts. */
        fun owner(key: String) = if (key.startsWith("ended")) null else StremioOwner("u-" + key.substringBefore('-'), key.substringBefore('-') + "@x")
    }

    private fun trakt(n: Int, user: String = "sam") = TrackerAuth(Trakt.HARBOR_CLIENT, accessToken = "at$n", refreshToken = "rt$n", expiresAt = NOW + 86_400_000, user = user)
    private fun jwt() = "h." + Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sub":"77","exp":1900000000}""".toByteArray()) + ".s"

    @Test
    fun everySignInReachesANewDevice() {
        val server = Server()
        val a = Device(server)
        a.signInStremio("sam-1")
        a.signIn(SignInService.Trakt, trakt(1))
        a.signIn(SignInService.Mal, TrackerAuth(Mal.HARBOR_CLIENT, accessToken = "m", refreshToken = "mr", expiresAt = NOW + 9_000_000, user = "sam"))
        a.signIn(SignInService.AniList, TrackerAuth(AniList.HARBOR_CLIENT, accessToken = jwt(), user = "sam"))
        a.signIn(SignInService.Simkl, TrackerAuth(Simkl.HARBOR_CLIENT, accessToken = "s"))
        assertTrue(a.run())
        assertEquals(77L, (server.trackers.getValue("S" to "anilist").value).number("userId"))
        val b = Device(server)
        assertTrue(b.run())
        assertEquals("sam-1", b.session?.authKey)
        assertTrue(b.sync.stremioRestored())
        assertFalse(a.sync.stremioRestored())
        for (service in SignInService.entries) {
            assertEquals(service.wire, a.auths[service]?.accessToken, b.auths[service]?.accessToken)
            assertEquals(service.wire, a.auths[service]?.refreshToken, b.auths[service]?.refreshToken)
            assertEquals(service.wire, a.auths[service]?.user, b.auths[service]?.user)
        }
        assertEquals(NOW + 86_400_000, b.auths[SignInService.Trakt]?.expiresAt)
        val saves = server.saves
        repeat(3) { a.run(); b.run() }
        assertEquals(saves, server.saves)
    }

    @Test
    fun signingOutHereSignsOutNobodyElse() {
        val server = Server()
        val a = Device(server).apply { signIn(SignInService.Trakt, trakt(1)); run() }
        val b = Device(server).apply { run() }
        b.signOut(SignInService.Trakt)
        b.run(); a.run(); b.run()
        assertNull(b.auths[SignInService.Trakt])
        assertEquals("at1", a.auths[SignInService.Trakt]?.accessToken)
        assertEquals(1, server.trackers.size)
    }

    @Test
    fun aNewSignInByHandReplacesTheAccounts() {
        val server = Server()
        Device(server).apply { signIn(SignInService.Trakt, trakt(1)); run() }
        Device(server).apply { run(); signIn(SignInService.Trakt, trakt(5, "alex")); run() }
        assertEquals("at5", server.trackers.getValue("S" to "trakt").value.text("accessToken"))
    }

    /** Two devices already signed in on their own: neither loses its sign-in. */
    @Test
    fun signInsFromBeforeStayWhereTheyAre() {
        val server = Server()
        val a = Device(server).apply { auths[SignInService.Trakt] = trakt(1); session = StremioSignIn("sam-1", "sam@x") }
        val b = Device(server).apply { auths[SignInService.Trakt] = trakt(2); session = StremioSignIn("alex-1", "alex@x") }
        repeat(2) { a.run(); b.run() }
        assertEquals("at1", a.auths[SignInService.Trakt]?.accessToken)
        assertEquals("at2", b.auths[SignInService.Trakt]?.accessToken)
        assertEquals("sam-1", a.session?.authKey)
        assertEquals("alex-1", b.session?.authKey)
        assertEquals(2, server.saves)
    }

    @Test
    fun oneDeviceRenewsAndTheOtherTakesItsSignIn() = runBlocking {
        val server = Server()
        val a = Device(server).apply { signIn(SignInService.Trakt, trakt(1)); run() }
        val b = Device(server).apply { run() }
        var spent = 0
        val exchange: suspend () -> TrackerAuth = { spent++; kotlinx.coroutines.delay(2); trakt(2) }
        val got = listOf(a, b).map { d -> async { runCatching { d.sync.renew(SignInService.Trakt, d.auths.getValue(SignInService.Trakt), exchange) } } }.awaitAll()
        assertEquals(1, spent)
        assertTrue(got.any { it.getOrNull()?.accessToken == "at2" })
        for (d in listOf(a, b)) if (d.auths[SignInService.Trakt]?.accessToken == "at1") d.sync.renew(SignInService.Trakt, trakt(1), exchange)
        assertEquals(1, spent)
        for (d in listOf(a, b)) assertEquals("rt2", d.auths[SignInService.Trakt]?.refreshToken)
        assertTrue(server.leases.isEmpty())
    }

    @Test
    fun aRenewalWithoutHarborWaitsUntilTheSignInHasEnded() = runBlocking {
        val server = Server()
        val a = Device(server).apply { signIn(SignInService.Trakt, trakt(1)); run() }
        server.down = true
        var spent = 0
        val early = runCatching { a.sync.renew(SignInService.Trakt, trakt(1)) { spent++; trakt(2) } }.exceptionOrNull()
        assertTrue(early is IOException && early !is Net.HttpError)
        assertEquals(0, spent)
        val ended = trakt(1).copy(expiresAt = NOW - 1)
        a.auths[SignInService.Trakt] = ended
        assertEquals("at2", a.sync.renew(SignInService.Trakt, ended) { spent++; trakt(2) }.accessToken)
        assertEquals("at2", a.auths[SignInService.Trakt]?.accessToken)
        // Saved to the account once it answers.
        server.down = false
        a.run()
        assertEquals("at2", server.trackers.getValue("S" to "trakt").value.text("accessToken"))
    }

    @Test
    fun aRenewedSignInIsNotLostWhenTheProfileChanges() = runBlocking {
        val server = Server()
        val a = Device(server).apply { signIn(SignInService.Trakt, trakt(1)); run() }
        val here = a.here
        a.sync.renew(SignInService.Trakt, trakt(1)) { a.here = null; trakt(2) }
        a.here = here
        assertEquals("at1", a.auths[SignInService.Trakt]?.accessToken)
        a.sync.run()
        assertEquals("at2", a.auths[SignInService.Trakt]?.accessToken)
        assertEquals("at2", server.trackers.getValue("S" to "trakt").value.text("accessToken"))
    }

    @Test
    fun aRefusedRenewalIsNotBroughtBack() = runBlocking {
        val server = Server()
        val a = Device(server).apply { signIn(SignInService.Trakt, trakt(1)); run() }
        val refusal = runCatching { a.sync.renew(SignInService.Trakt, trakt(1)) { throw Net.HttpError(401, "{}") } }.exceptionOrNull()
        assertTrue(refusal is Net.HttpError)
        a.auths.remove(SignInService.Trakt)
        a.run()
        assertNull(a.auths[SignInService.Trakt])
        assertTrue(server.trackers.isEmpty())
    }

    @Test
    fun anEndedStremioSessionIsReplacedOnlyBySamePersons() {
        val server = Server()
        Device(server).apply { signInStremio("sam-2"); run() }
        val same = Device(server).apply { session = StremioSignIn("ended-1", "sam@x"); run() }
        assertEquals("sam-2", same.session?.authKey)
        val other = Device(server).apply { session = StremioSignIn("ended-1", "alex@x"); run() }
        assertEquals("ended-1", other.session?.authKey)
    }

    @Test
    fun switchedOffTakesTheSignInsOutOfTheAccountOnly() {
        val server = Server()
        val a = Device(server).apply { signInStremio("sam-1"); signIn(SignInService.Trakt, trakt(1)); run() }
        a.sync.setSignIns(false)
        a.run(); a.run()
        assertEquals(false, a.sync.switches.value.signIns)
        assertTrue(server.stremio.isEmpty() && server.trackers.isEmpty())
        assertEquals("sam-1", a.session?.authKey)
        assertEquals("at1", a.auths[SignInService.Trakt]?.accessToken)
    }

    @Test
    fun debridKeysGoOnlyOnceSwitchedOn() {
        val server = Server()
        val a = Device(server).apply { type("rdKey", "debrid-secret"); run(); run() }
        assertFalse("debrid-secret" in server.everything)
        assertEquals(false, a.sync.switches.value.paid)
        a.sync.setPaid(true)
        a.run()
        val b = Device(server).apply { type("tbKey", "other"); run(); run() }
        assertEquals("debrid-secret", b.debrid["rdKey"])
        a.run()
        assertEquals("other", a.debrid["tbKey"])
        b.type("rdKey", "")
        b.run(); a.run()
        assertEquals("", a.debrid["rdKey"])
        a.sync.setPaid(false)
        a.run(); b.run()
        assertTrue(server.keys.isEmpty())
        assertEquals("other", b.debrid["tbKey"])
    }

    @Test
    fun aProfileWithItsOwnAccountKeepsEverything() {
        val server = Server()
        val a = Device(server, mapOf("p2" to "S2"))
        a.here = SecretProfile("p2", primary = false, sharesStremio = false, account = "acc", primaryAccount = "someone else")
        a.signInStremio("sam-1")
        a.signIn(SignInService.AniList, TrackerAuth(AniList.HARBOR_CLIENT, accessToken = jwt(), user = "sam"))
        a.run()
        assertEquals("", server.everything.toString())
        // On the primary's account it sends its own, but not the home's Trakt or the debrid keys.
        a.here = a.here!!.copy(primaryAccount = "acc")
        a.signIn(SignInService.Trakt, trakt(1))
        server.paid = true
        a.type("rdKey", "debrid-secret")
        a.run()
        assertEquals(setOf("S2"), server.stremio.keys)
        assertEquals(setOf("S2" to "anilist"), server.trackers.keys)
        assertTrue(server.keys.isEmpty())
    }

    @Test
    fun ownAppKeysAndOldServersAreLeftAlone() {
        val server = Server()
        val a = Device(server).apply { signIn(SignInService.Trakt, trakt(1).copy(clientId = "mine", clientSecret = "x")); run() }
        assertTrue(server.trackers.isEmpty())
        server.missing = true
        assertTrue(a.run())
        assertEquals(SecretSwitches(), a.sync.switches.value)
        assertEquals("at1", a.auths[SignInService.Trakt]?.accessToken)
    }

    @Test
    fun switchedOffOnThisDeviceSendsNothing() {
        val server = Server()
        Device(server).apply { on = false; signInStremio("sam-1"); run() }
        assertEquals("", server.everything.toString())
    }

    @Test
    fun aRemovedProfilesSignInsLeaveTheAccount() {
        val server = Server()
        Device(server).apply { signInStremio("sam-1"); signIn(SignInService.Trakt, trakt(1)); run() }
        Device(server, mapOf("p1" to "S9")).apply { removed += "S"; run() }
        assertTrue(server.stremio.isEmpty() && server.trackers.isEmpty())
    }
}
