package app.harbor.android.data.profilesync

import android.content.SharedPreferences
import app.harbor.android.data.AppSettings
import app.harbor.android.data.Meta
import app.harbor.android.data.PlayerPrefs
import app.harbor.android.data.UserList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileSyncTest {
    private fun json(text: String) = Json.parseToJsonElement(text)

    /** Harbor's sync service: one revision counter, and a write on an old revision is refused with the current copy. */
    internal class Server {
        var rev = 0L
        val docs = LinkedHashMap<String, SyncDoc>()
        var pushes = 0
        var asked = mutableListOf<Long?>()

        fun put(key: String, value: JsonElement) {
            rev += 1
            docs[key] = SyncDoc(key, rev, "", value)
        }

        fun fields(key: String): JsonObject = docs.getValue(key).value!!.jsonObject["fields"]!!.jsonObject

        fun remote() = object : SyncRemote {
            override fun accountId() = "acc"
            override fun arm() = ProfileSyncClient.SyncArm.Ok
            override suspend fun fetchSyncState(since: Long?): SyncStateResponse {
                asked += since
                return if (since == rev) SyncStateResponse(rev, "", emptyList(), unchanged = true) else SyncStateResponse(rev, "", docs.values.toList())
            }
            override suspend fun pushSyncWrites(writes: List<PushWrite>): PushResponse {
                pushes += 1
                return PushResponse("", writes.map { w ->
                    val current = docs[w.key]
                    if ((current?.rev ?: 0L) != w.baseRev) PushResult.Rejected(w.key, current!!)
                    else {
                        put(w.key, (w as PushWrite.SetValue).value)
                        PushResult.Accepted(w.key, rev)
                    }
                })
            }
        }
    }

    internal class Prefs : SharedPreferences {
        val map = LinkedHashMap<String, Any?>()
        override fun getAll() = map
        override fun getString(key: String?, def: String?) = map[key] as String? ?: def
        override fun getStringSet(key: String?, def: MutableSet<String>?) = def
        override fun getInt(key: String?, def: Int) = def
        override fun getLong(key: String?, def: Long) = def
        override fun getFloat(key: String?, def: Float) = def
        override fun getBoolean(key: String?, def: Boolean) = def
        override fun contains(key: String?) = key in map
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit() = object : SharedPreferences.Editor {
            override fun putString(key: String?, v: String?) = apply { map[key!!] = v }
            override fun putStringSet(key: String?, v: MutableSet<String>?) = this
            override fun putInt(key: String?, v: Int) = this
            override fun putLong(key: String?, v: Long) = this
            override fun putFloat(key: String?, v: Float) = this
            override fun putBoolean(key: String?, v: Boolean) = this
            override fun remove(key: String?) = apply { map.remove(key) }
            override fun clear() = apply { map.clear() }
            override fun commit() = true
            override fun apply() = Unit
        }
    }

    internal class Device(server: Server, platform: String = ProfileSyncPrefs.PHONE) : ProfileSyncHost {
        var settings = AppSettings()
        var player = PlayerPrefs()
        var auto = true
        var lists = emptyList<UserList>()
        var loaded = true
        override var media: MediaSyncHost? = null
        private var profiles = listOf(LocalProfileLike(id = "p1", name = "Sam", isPrimary = true))

        var keys = mapOf("tmdbKey" to "", "fanartKey" to "")
        var primary = "p1"
        private val storage = ProfileSyncStorage(Prefs())
        val syncKeys = ProfileSyncKeys(storage) { this }
        private val sections = ProfileSyncSections()
        private val revs = ProfileSyncRevs(storage)
        private val queue = ProfileSyncQueue(storage)
        val parked = ProfileSyncParked(storage, sections)
        private val idMap = ProfileSyncIdMap(storage).apply { setMapping("p1", "S") }
        private val roster = ProfileSyncRosterSection(storage, idMap, sections)
        val engine = ProfileSyncEngine(storage, sections, revs, queue, parked, idMap, roster, server.remote())

        init {
            ProfileSyncAdapters(sections, platform, { section, p -> idMap.syncIdFor(p)?.let { storage.readBase(sections.docKey(section, it)) } }, syncKeys) { this }.registerAll()
        }

        /** What a pull and the push after it do in the app; true when something was sent. */
        fun sync(quick: Boolean = false): Boolean = runBlocking {
            engine.runPull(quick)
            engine.queueChangedSections()
            var sent = 0
            repeat(3) {
                val outcome = engine.runPush() as ProfileSyncEngine.PushOutcome.Ok
                sent += outcome.accepted
            }
            sent > 0
        }

        override fun readSettings(profileId: String) = settings.takeIf { loaded }
        override fun writeSettings(profileId: String, change: (AppSettings) -> AppSettings) = true.also { settings = change(settings) }
        override fun readPlayerPrefs(profileId: String) = player.takeIf { loaded }
        override fun writePlayerPrefs(profileId: String, change: (PlayerPrefs) -> PlayerPrefs) = true.also { player = change(player) }
        override fun readAutoPlay(profileId: String) = auto.takeIf { loaded }
        override fun writeAutoPlay(profileId: String, enabled: Boolean) = true.also { auto = enabled }
        override fun primaryId() = primary
        override fun readKeys() = keys
        override fun writeKeys(patch: Map<String, String>) { keys = keys + patch }
        override fun readLists(profileId: String) = lists.takeIf { loaded }
        override fun writeLists(profileId: String, lists: List<UserList>) = true.also { this.lists = lists }
    }

    private fun movie(id: String) = Meta(id = id, type = "movie", name = "Film $id")
    private fun list(id: String, vararg titles: String, at: Long = 1) = UserList(id, "List $id", titles.map(::movie), "", at)

    @Test
    fun aSettingChangedOnOneDeviceReachesTheOther() {
        val server = Server()
        val a = Device(server)
        val b = Device(server)
        a.sync(); b.sync()
        a.settings = a.settings.copy(hideSpoilers = true, audioLanguages = listOf("ja", "en"), posterScale = 1.2f)
        a.player = a.player.copy(subLanguage = "ar", subScale = 1.2f)
        assertTrue(a.sync())
        b.sync()
        assertTrue(b.settings.hideSpoilers)
        assertEquals(listOf("ja", "en"), b.settings.audioLanguages)
        assertEquals(1.2f, b.settings.posterScale)
        assertEquals("ar", b.player.subLanguage)
        assertEquals(1.2f, a.player.subScale)
        assertEquals("[\"Japanese\",\"English\"]", server.fields("S:prefs.shared")["preferredAudioLangs"].toString())
    }

    @Test
    fun devicesWithNothingNewStaySilent() {
        val server = Server()
        val a = Device(server)
        val b = Device(server)
        a.settings = a.settings.copy(posterScale = 1.15f, subBoxOpacity = 0.35f)
        a.player = a.player.copy(subScale = 1.23f, subBottom = 0.123f)
        a.lists = listOf(list("one", "tt1"))
        repeat(3) { a.sync(); b.sync() }
        val before = server.pushes
        repeat(3) { assertFalse(a.sync()); assertFalse(b.sync()) }
        assertEquals(before, server.pushes)
    }

    @Test
    fun differentSettingsChangedAtOnceAreBothKept() {
        val server = Server()
        val a = Device(server)
        val b = Device(server)
        a.sync(); b.sync()
        a.settings = a.settings.copy(hideSpoilers = true)
        b.settings = b.settings.copy(blurComments = true)
        a.sync(); b.sync(); a.sync()
        for (d in listOf(a, b)) assertTrue(d.settings.hideSpoilers && d.settings.blurComments)
    }

    @Test
    fun aSettingTurnedBackOffIsNotUndone() {
        val server = Server()
        val a = Device(server)
        val b = Device(server)
        a.settings = a.settings.copy(hideSpoilers = true)
        a.sync(); b.sync()
        assertTrue(b.settings.hideSpoilers)
        b.settings = b.settings.copy(hideSpoilers = false)
        b.sync(); a.sync()
        assertFalse(a.settings.hideSpoilers)
    }

    /** Written by a PC: settings this app doesn't know, keys it shares, and languages by name. */
    @Test
    fun whatPcWroteComesBackAsItWas() {
        val server = Server()
        server.put(
            "S:prefs.shared",
            json("""{"v":1,"fields":{"preferredSubLangs":["Arabic","Portuguese (Brazil)"],"syncApiKeys":true,"tmdbKey":"k1","uiLanguage":"French","mangaEnabled":false,"newThing":{"a":1},"rdKey":"never","hideSpoilers":true}}"""),
        )
        server.put("S:prefs.phone", json("""{"v":1,"fields":{"pickerLayout":"modern","posterScale":1,"theme":{"preset":"nord"}}}"""))
        val a = Device(server)
        a.sync()
        assertEquals("ar", a.player.subLanguage)
        assertEquals(listOf("pt-br"), a.settings.subtitleFallbacks)
        assertTrue(a.settings.hideSpoilers)
        assertTrue(a.settings.mangaEnabled)
        assertEquals("en", a.settings.appLanguage)
        assertEquals("stremio", a.settings.pickerLayout)
        a.settings = a.settings.copy(blurComments = true)
        a.sync()
        val shared = server.fields("S:prefs.shared")
        assertEquals("[\"Arabic\",\"Portuguese (Brazil)\"]", shared["preferredSubLangs"].toString())
        assertEquals(JsonPrimitive("k1"), shared["tmdbKey"])
        assertEquals(JsonPrimitive("French"), shared["uiLanguage"])
        assertEquals(JsonPrimitive(false), shared["mangaEnabled"])
        assertEquals("""{"a":1}""", shared["newThing"].toString())
        assertEquals(JsonPrimitive(true), shared["blurComments"])
        assertNull(shared["rdKey"])
        val phone = server.fields("S:prefs.phone")
        assertEquals(JsonPrimitive("modern"), phone["pickerLayout"])
        assertEquals("""{"preset":"nord"}""", phone["theme"].toString())
    }

    @Test
    fun keysOfThisDeviceAreNeverSent() {
        val server = Server()
        Device(server).apply { settings = settings.copy(seekrApiKey = "secret-seekr") }.sync()
        assertFalse(server.docs.values.any { "secret-seekr" in it.value.toString() })
        val names = ProfileSyncPrefs.FIELDS.map { it.name }
        assertTrue(names.none { it in ProfileSyncPrefs.KEYS })
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun onlyWhatPcSyncsIsSent() {
        val server = Server()
        val a = Device(server).apply {
            settings = settings.copy(accent = 0xFF123456, hideAnime = true, heroAutoRotate = false).withPageLayout("home", app.harbor.android.data.PageLayout(listOf("b")))
        }
        a.sync()
        val names = ProfileSyncPrefs.FIELDS.map { it.name }.toSet()
        assertTrue(names.none { it.startsWith("android") })
        assertTrue(server.docs.filterKeys { "prefs" in it }.keys.all { key -> server.fields(key).keys.all { it in names || it == ProfileSyncKeys.SWITCH } })
        assertFalse(server.docs.values.any { "123456" in it.value.toString() })
    }

    /** PC takes a group of switches as it is received, so the ones this app hasn't got must be in it. */
    @Test
    fun switchesPcHasMoreOfKeepTheOthers() {
        val server = Server()
        server.put("S:prefs.phone", json("""{"v":1,"fields":{"subProvidersEnabled":{"wyzie":true,"opensubtitles":true,"jimaku":true,"addons":true}}}"""))
        val a = Device(server)
        a.sync()
        a.settings = a.settings.copy(openSubtitlesEnabled = false)
        a.sync()
        val sent = server.fields("S:prefs.phone")["subProvidersEnabled"]!!.jsonObject
        assertEquals(JsonPrimitive(true), sent["jimaku"])
        assertEquals(JsonPrimitive(false), sent["opensubtitles"])
        val fresh = Server()
        Device(fresh).sync()
        assertEquals(setOf("wyzie", "opensubtitles", "jimaku", "addons", "subdl", "subsource"), fresh.fields("S:prefs.phone")["subProvidersEnabled"]!!.jsonObject.keys)
        assertEquals(setOf("library", "trakt", "simkl", "local", "publicmetadb"), fresh.fields("S:prefs.shared")["cwSources"]!!.jsonObject.keys)
    }

    @Test
    fun choicesPcNamesDifferentlyTravel() {
        val server = Server()
        val a = Device(server)
        val b = Device(server)
        a.sync(); b.sync()
        a.settings = a.settings.copy(
            defaultFit = "Scope", streamSort = "size-desc", episodeCardSize = 2, watchlistBookmark = false, safetyFilter = "strict", tvScoreSources = setOf("imdb", "trakt"), showSimklBadge = false,
        )
        a.sync(); b.sync()
        val sent = server.fields("S:prefs.phone")
        assertEquals(JsonPrimitive("original"), sent["cropMode"])
        assertEquals(JsonPrimitive("size-desc"), sent["sourceSort"])
        assertEquals(JsonPrimitive("off"), sent["watchlistBadge"])
        assertEquals(a.settings.copy(), b.settings)
        a.settings = a.settings.copy(streamSort = "harbor")
        a.sync(); b.sync()
        assertEquals("harbor", b.settings.streamSort)
        // A corner chosen on PC isn't answered with this app's own.
        val pc = Server()
        pc.put("S:prefs.phone", json("""{"v":1,"fields":{"watchlistBadge":"bottomStart"}}"""))
        Device(pc).apply { sync(); settings = settings.copy(hideSdh = !settings.hideSdh) }.sync()
        assertEquals(JsonPrimitive("bottomStart"), pc.fields("S:prefs.phone")["watchlistBadge"])
    }

    @Test
    fun keySyncSwitchedOffOnPcTakesTheKeysAway() {
        val merged = ProfileSyncPrefs.merge(
            json("""{"v":1,"fields":{"syncApiKeys":true,"tmdbKey":"k"}}"""),
            json("""{"v":1,"fields":{"syncApiKeys":false,"tmdbKey":"k"}}"""),
            json("""{"v":1,"fields":{"syncApiKeys":true,"tmdbKey":"k"}}"""),
        )
        assertNull(ProfileSyncPrefs.fields(merged)!!["tmdbKey"])
    }

    @Test
    fun aPhoneAndATvKeepTheirOwnLook() {
        val server = Server()
        val phone = Device(server)
        val tv = Device(server, ProfileSyncPrefs.TV)
        phone.sync(); tv.sync()
        phone.settings = phone.settings.copy(posterScale = 1.3f, hideSpoilers = true)
        phone.sync(); tv.sync()
        assertEquals(1f, tv.settings.posterScale)
        assertTrue(tv.settings.hideSpoilers)
    }

    @Test
    fun settingsReplacedOnJoiningCanBePutBack() {
        val server = Server()
        val a = Device(server).apply { settings = settings.copy(hideSpoilers = true) }
        a.sync()
        val b = Device(server).apply { settings = settings.copy(blurComments = true) }
        b.sync()
        assertFalse(b.settings.blurComments)
        val kept = b.parked.allParked().single { it.section == "prefs.shared" }
        assertEquals(JsonPrimitive(true), ProfileSyncPrefs.fields(kept.value)!!["blurComments"])
        assertTrue(a.parked.allParked().isEmpty())
    }

    @Test
    fun turningSubtitlesOffHereKeepsTheLanguagesElsewhere() {
        val server = Server()
        val a = Device(server).apply { player = player.copy(subLanguage = "ar") }
        a.sync()
        a.player = a.player.copy(subLanguage = "")
        a.sync()
        assertEquals("[\"Arabic\"]", server.fields("S:prefs.shared")["preferredSubLangs"].toString())
    }

    @Test
    fun listsMergeTitleByTitle() {
        val server = Server()
        val a = Device(server).apply { lists = listOf(list("one", "tt1", "tt2")) }
        val b = Device(server)
        a.sync(); b.sync()
        assertEquals(listOf("tt1", "tt2"), b.lists.single().items.map { it.id })
        a.lists = listOf(list("one", "tt3", "tt1", "tt2", at = 5))
        b.lists = listOf(list("one", "tt1", at = 6))
        a.sync(); b.sync(); a.sync()
        assertEquals(setOf("tt1", "tt3"), a.lists.single().items.map { it.id }.toSet())
        assertEquals(a.lists.single().items.map { it.id }, b.lists.single().items.map { it.id })
    }

    @Test
    fun aDeletedListStaysDeletedEvenTheLast() {
        val server = Server()
        val a = Device(server).apply { lists = listOf(list("one", "tt1")) }
        val b = Device(server)
        a.sync(); b.sync()
        b.lists = emptyList()
        b.sync(); a.sync()
        assertTrue(a.lists.isEmpty())
    }

    @Test
    fun aNewDeviceWithoutListsDeletesNothing() {
        val server = Server()
        val a = Device(server).apply { lists = listOf(list("one", "tt1")) }
        a.sync()
        Device(server).sync()
        a.sync()
        assertEquals("one", a.lists.single().id)
    }

    /** Earlier versions of this app wrote a plain array; PC keeps more about a list than this app shows. */
    @Test
    fun oldArraysAndPcListsAreBothRead() {
        val server = Server()
        server.put("S:lists", json("""[{"id":"old","name":"Old","updatedAt":3,"items":[{"id":"tt9","type":"movie","name":"Nine"}]}]"""))
        val a = Device(server)
        a.sync()
        assertEquals("old", a.lists.single().id)
        assertNotNull(server.docs.getValue("S:lists").value!!.jsonObject["items"])

        val pc = Server()
        pc.put(
            "S:lists",
            json("""{"v":1,"items":{"x":{"id":"x","name":"PC","createdAt":1,"updatedAt":2,"order":4,"bgMode":"auto","items":[{"id":"tt1","type":"series","name":"One","altTitle":"Uno","addedAt":7},{"id":"m::1","type":"manga","name":"M","addedAt":8}]}}}"""),
        )
        val b = Device(pc)
        b.sync()
        assertEquals(listOf("tt1"), b.lists.single().items.map { it.id })
        b.lists = b.lists.map { it.copy(items = it.items + movie("tt2"), updatedAt = 9) }
        b.sync()
        val sent = pc.docs.getValue("S:lists").value.toString()
        for (kept in listOf("Uno", "m::1", "bgMode", "tt2")) assertTrue(kept, kept in sent)
    }

    @Test
    fun aProfileThatIsNotOpenIsLeftAlone() {
        val server = Server()
        Device(server).apply { lists = listOf(list("one", "tt1")) }.sync()
        val b = Device(server).apply { loaded = false; lists = listOf(list("mine", "tt5")) }
        b.sync()
        assertEquals("mine", b.lists.single().id)
        b.loaded = true
        b.sync()
        assertEquals(setOf("one", "mine"), b.lists.map { it.id }.toSet())
    }

    @Test
    fun lookupKeysTravelBothWays() {
        val server = Server()
        val a = Device(server).apply { keys = keys + ("tmdbKey" to "k1") }
        val b = Device(server).apply { keys = keys + ("fanartKey" to "f1") }
        a.sync(); b.sync(); a.sync()
        for (d in listOf(a, b)) assertEquals(mapOf("tmdbKey" to "k1", "fanartKey" to "f1"), d.keys)
        val before = server.pushes
        repeat(2) { a.sync(); b.sync() }
        assertEquals(before, server.pushes)
    }

    @Test
    fun onlyAKeyRemovedByHandIsRemovedElsewhere() {
        val server = Server()
        val a = Device(server).apply { keys = keys + ("tmdbKey" to "k1") }
        val b = Device(server)
        a.sync(); b.sync()
        // Lost, not removed: it comes back from the account's other device.
        b.keys = b.keys + ("tmdbKey" to "")
        b.sync(); a.sync()
        assertEquals("k1", a.keys["tmdbKey"])
        b.keys = b.keys + ("tmdbKey" to "")
        b.syncKeys.noteEdit("tmdbKey", true)
        b.sync(); a.sync()
        assertEquals("", a.keys["tmdbKey"])
    }

    @Test
    fun keySyncSwitchedOffTakesTheKeysOutOfTheAccount() {
        val server = Server()
        val a = Device(server).apply { keys = keys + ("tmdbKey" to "secret-tmdb") }
        val b = Device(server)
        a.sync(); b.sync()
        assertTrue("secret-tmdb" in server.docs.values.map { it.value }.toString())
        a.syncKeys.on = false
        a.sync()
        assertFalse("secret-tmdb" in server.docs.values.map { it.value }.toString())
        b.sync(); a.sync()
        assertFalse(b.syncKeys.on)
        assertFalse("secret-tmdb" in server.docs.values.map { it.value }.toString())
        // Every device keeps the keys it has.
        for (d in listOf(a, b)) assertEquals("secret-tmdb", d.keys["tmdbKey"])
    }

    @Test
    fun aSecondaryProfileCarriesNoKeys() {
        val server = Server()
        Device(server).apply { primary = "other"; keys = keys + ("tmdbKey" to "secret-tmdb") }.sync()
        assertFalse("secret-tmdb" in server.docs.values.map { it.value }.toString())
    }

    /** Nothing is sent before the account was read, and that isn't a sign-in problem. */
    @Test
    fun aChangeBeforeTheFirstPullWaits() {
        val server = Server()
        val outcome = runBlocking { Device(server).engine.runPush() }
        assertEquals(ProfileSyncEngine.PushOutcome.Failed(SyncErrorKind.Network), outcome)
        assertEquals(0, server.pushes)
    }

    @Test
    fun aQuickCheckAsksOnlyForWhatIsNewer() {
        val server = Server()
        val a = Device(server)
        a.sync()
        a.sync(quick = true)
        a.sync(quick = true)
        assertNull(server.asked.first())
        assertEquals(server.rev, server.asked.last())
    }

    @Test
    fun addressesWithAKeyStayHere() {
        assertNull(ProfileSyncMerge.portableImage("https://api.ratingposterdb.com/abc/imdb/poster-default/tt1.jpg"))
        assertNull(ProfileSyncMerge.portableImage("https://img.example.com/a.jpg?key=1"))
        assertNull(ProfileSyncMerge.portableImage("http://192.168.1.4/a.jpg"))
        assertNotNull(ProfileSyncMerge.portableImage("https://image.tmdb.org/t/p/w500/a.jpg"))
    }

    @Test
    fun aListTooLongForTheAccountIsMarkedPartial() {
        val items = (1..50).associate { "l$it" to json("""{"id":"l$it","updatedAt":$it,"name":"${"x".repeat(100)}"}""").jsonObject }
        val fit = ProfileSyncMerge.fit(ProfileSyncMerge.RecordDoc(items), 3_000)
        assertTrue(fit.partial && "l50" in fit.items && "l1" !in fit.items)
        assertTrue(fit.toJson().toString().length <= 3_000)
    }
}
