package app.harbor.android.data.profilesync

import app.harbor.android.data.CharacterFavoriteEntry
import app.harbor.android.data.Meta
import app.harbor.android.data.PlayQueue
import app.harbor.android.data.Resume
import app.harbor.android.data.ebook.Ebook
import app.harbor.android.data.ebook.EbookPosition
import app.harbor.android.data.ebook.EbookState
import app.harbor.android.data.iptv.GroupPrefs
import app.harbor.android.data.iptv.PlaylistKind
import app.harbor.android.data.iptv.PlaylistSource
import app.harbor.android.data.iptv.StoredFavorite
import app.harbor.android.data.manga.MangaBookmark
import app.harbor.android.data.manga.MangaCustomList
import app.harbor.android.data.manga.MangaCustomListItem
import app.harbor.android.data.manga.MangaFavorite
import app.harbor.android.data.manga.MangaProgressEntry
import app.harbor.android.data.manga.ReaderPrefs
import app.harbor.android.data.notifications.Reminder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The libraries in Harbor PC's documents (src/lib/layout-sync). */
class ProfileSyncMediaTest {
    private fun json(text: String) = Json.parseToJsonElement(text)

    private class Library : MediaSyncHost {
        val values = mutableMapOf<MediaStore<*>, Any?>(
            MediaStore.Favorites to emptyList<Meta>(), MediaStore.Characters to emptyList<CharacterFavoriteEntry>(), MediaStore.Queue to QueueState(),
            MediaStore.Reminders to emptyList<Reminder>(), MediaStore.LiveTv to LiveTvState(), MediaStore.Watch to WatchState("7"), MediaStore.Manga to MangaReading(),
            MediaStore.MangaMarked to MangaMarks(), MediaStore.MangaLists to emptyList<MangaCustomList>(), MediaStore.Books to EbookState(), MediaStore.Reader to ReaderChoices(),
        )
        var loaded = true
        override var waitingTv: Set<String> = emptySet()

        @Suppress("UNCHECKED_CAST")
        override fun <T> read(store: MediaStore<T>, profileId: String): T? = if (loaded) values[store] as T? else null
        override fun <T> update(store: MediaStore<T>, profileId: String, change: (T) -> T): Boolean {
            values[store] = change(read(store, profileId) ?: return false)
            return true
        }

        operator fun <T> get(store: MediaStore<T>): T = read(store, "")!!
        fun <T> set(store: MediaStore<T>, change: (T) -> T) { update(store, "", change) }
    }

    private class Both(val server: ProfileSyncTest.Server = ProfileSyncTest.Server()) {
        fun device() = Library().let { lib -> lib to ProfileSyncTest.Device(server).apply { media = lib } }
        fun rows(section: String, kind: String): JsonObject = server.docs.getValue("S:$section").value!!.jsonObject["items"]!!.jsonObject[kind]!!.jsonObject["rows"]!!.jsonObject
        fun items(section: String): JsonObject = server.docs.getValue("S:$section").value!!.jsonObject["items"]!!.jsonObject
    }

    private fun movie(id: String) = Meta(id = id, type = "movie", name = "Film $id")
    private fun place(ms: Long, at: Long, id: String = "tt1", season: Int? = null, episode: Int? = null) =
        Resume(ms, 1000, at, id, if (season == null) "movie" else "series", "Title $id", null, null, season, episode)

    private val pcDocs = mapOf(
        "videolists" to """{"v":1,"items":{"favorites":{"kind":"favorites","rows":{"tt9":{"id":"tt9","name":"Nine","type":"movie","poster":"https://image.tmdb.org/t/p/w342/a.jpg","addedAt":5,"imdbId":"tt9"}}},
            "characters":{"kind":"characters","rows":{"12":{"id":"12","name":"Rei","addedAt":3}}}}}""",
        "watchqueue" to """{"v":1,"items":{"items":{"kind":"items","rows":{"q1":{"id":"q1","addedAt":4,"meta":{"id":"tt5","name":"Five","type":"series"},"episode":{"season":2,"episode":3,"name":"X","imdbId":"tt5"}}}},
            "following":{"kind":"following","rows":{"f1":{"id":"f1","enabledAt":1,"meta":{"id":"tt6","name":"Six","type":"series"},"handled":["a"]}}},"resume":{"kind":"resume","rows":{"resumeItemId":"q1"}}}}""",
        "reminders" to """{"v":1,"items":{"titles":{"kind":"titles","rows":{"tt5":{"id":"tt5","name":"Five","type":"series","episodes":true,"seasons":false,"tone":"pulse","lastNotifiedAt":9,"createdAt":2,"seenKeys":["1:2"]},
            "tt8":{"id":"tt8","name":"Eight","type":"movie","episodes":true,"seasons":true,"tone":"chime","lastNotifiedAt":0,"createdAt":1,"seenKeys":[]}}},"teams":{"kind":"teams","rows":{"nba:1":{"id":"1","leagueKey":"nba","name":"T","logo":""}}}}}""",
        "watchstate" to """{"v":1,"items":{"owner-7":{"kind":"owner-7","rows":{}},"list":{"kind":"list","rows":{"tt9":{"id":"tt9","name":"Nine","type":"movie","addedAt":5}}},
            "positions":{"kind":"positions","rows":{"tt9":{"ms":600,"t":50,"pct":0.6},"tt5|s2e3":{"ms":300,"t":60,"s":2,"pct":0.3},"tt4|s1e1":{"ms":10,"t":5},"kitsu:3|s1e7":{"ms":20,"t":6},"odd|key":{"ms":1,"t":1}}},
            "watching":{"kind":"watching","rows":{"tt9":{"id":"tt9","name":"Nine","type":"movie","positionMs":600,"durationMs":1000,"t":50,"source":"library"},
              "tt5":{"id":"tt5","name":"Five","type":"series","season":2,"episode":3,"positionMs":300,"durationMs":1000,"t":60},"tt77":{"id":"tt77","name":"Next","type":"series","season":1,"episode":4,"positionMs":0,"durationMs":0,"t":70}}},
            "movies":{"kind":"movies","rows":{"tt11":"tt11"}},"flags":{"kind":"flags","rows":{"tt11":"tt11","tt12":"tt12"}},
            "overrides":{"kind":"overrides","rows":{"tt5|1|1":{"watched":true,"at":30},"tt5|1|2":{"watched":false,"at":31},"kitsu:3|1|2":{"watched":true,"at":0}}},
            "history":{"kind":"history","rows":{"h":{"actual":{"id":"h","playedAt":3}}}},"hidden":{"kind":"hidden","rows":{"tt5:1:9":"tt5:1:9"}}}}""",
        "manga" to """{"v":1,"items":{"src::m1":{"p":{"id":"src::m1","title":"One","chapterId":"c3","chapterNumber":null,"chapterLabel":"Ch 3","page":4,"totalPages":20,"scroll":0.5,"updatedAt":70},"r":["c1","c2"]},"src::m2":{"r":["x"]}},
            "sources":{"v":1,"items":{"mihon:en.x":{"kind":"mihon","id":"en.x"}}}}""",
        "mangafav" to """{"v":1,"items":{"f:src::m1":{"f":{"id":"src::m1","title":"One","addedAt":5}},"b:b1":{"b":{"id":"b1","mangaId":"src::m1","title":"One","chapterId":"c1","chapterNumber":"1","chapterLabel":"Ch 1","page":2,"totalPages":9,"name":"Here","createdAt":8}}}}""",
        "mangalists" to """{"v":1,"items":{"l1":{"id":"l1","name":"Read","description":"d","createdAt":1,"updatedAt":2,"items":[{"id":"src::m1","type":"manga","name":"One","altTitle":"Uno","addedAt":3}]}}}""",
        "ebooks" to """{"v":1,"items":{"0:anilist:5":{"id":"anilist:5","source":"anilist","anilistId":5,"title":"Novel","authors":["A"],"description":"","genres":[]},
            "1:source:html%3Aab1:n%2Fbook-1":{"id":"source:html%3Aab1:n%2Fbook-1","source":"source","providerId":"html:ab1","sourceItemId":"n/book-1","title":"Web","authors":[],"description":"","genres":[]},
            "0:source:gutendex:7":{"id":"source:gutendex:7","source":"source","providerId":"gutendex","sourceItemId":"7","title":"Old","authors":[],"description":"","genres":[]}}}""",
        "ebookreader" to """{"v":1,"items":{"anilist:5":{"resume":{"chapterId":"/c/4","chapterTitle":"Four","updatedAt":90,"chapterProgress":25,"bookProgress":10,"chapterIndex":3,"totalChapters":40},"line":12,
            "bookmarks":[{"id":"bm1","bookId":"anilist:5","chapterId":"/c/1","chapterTitle":"One","line":3,"createdAt":4,"preview":""}]}}}""",
        "livetv" to """{"v":1,"items":{"favorites":{"kind":"favorites","rows":{"tv-${ProfileSyncMedia.hash("m3u|home")}::bbc":{"id":"tv-${ProfileSyncMedia.hash("m3u|home")}::bbc","sourceId":"tv-${ProfileSyncMedia.hash("m3u|home")}","name":"BBC","logo":null}}},
            "pins":{"kind":"pins","rows":{"tv-${ProfileSyncMedia.hash("m3u|home")}::cnn":"tv-${ProfileSyncMedia.hash("m3u|home")}::cnn"}},"groups":{"kind":"groups","rows":{"tv-${ProfileSyncMedia.hash("m3u|home")}":{"pinned":["News"],"hidden":["Shop"]}}},
            "countries":{"kind":"countries","rows":{"tv-${ProfileSyncMedia.hash("m3u|home")}":{"selected":["GB"]}}},"guide":{"kind":"guide","rows":{}}}}""",
        "readerprefs" to """{"v":1,"items":{"manga":{"kind":"manga","rows":{"mode":"paged","zoom":1.5,"navPos":"left","rtl":true}},"ebooks":{"kind":"ebooks","rows":{"mode":"spread","fontSize":24,"font":"comic"}},"tracking":{"kind":"tracking","rows":{"anilist:5":{"status":"CURRENT"}}}}}""",
    )

    private val home = PlaylistSource(id = "p-1", name = "Home", url = "http://host/list", kind = PlaylistKind.M3u)

    @Test
    fun whatPcWroteComesBackAsItWas() {
        val both = Both()
        pcDocs.forEach { (section, text) -> both.server.put("S:$section", json(text)) }
        val (lib, device) = both.device()
        lib.set(MediaStore.LiveTv) { it.copy(sources = listOf(home)) }
        repeat(3) { device.sync() }
        for ((section, text) in pcDocs) assertEquals(section, ProfileSyncMerge.canonical(json(text)), ProfileSyncMerge.canonical(both.server.docs.getValue("S:$section").value))

        assertEquals(listOf("tt9"), lib[MediaStore.Favorites].map { it.id })
        assertEquals("Rei", lib[MediaStore.Characters].single().name)
        assertEquals("tt5:2:3", lib[MediaStore.Queue].items.single().videoId)
        assertEquals("q1", lib[MediaStore.Queue].resumeId)
        assertEquals("pulse" to false, lib[MediaStore.Reminders].single().let { it.tone to it.seasons })
        val watch = lib[MediaStore.Watch]
        assertEquals(listOf("tt9"), watch.list.map { it.id })
        assertEquals(setOf("tt9", "tt5:2:3", "tt4:1:1", "kitsu:3:7"), watch.resume.keys)
        assertEquals(1000L to "Five", watch.resume.getValue("tt5:2:3").let { it.durationMs to it.name })
        assertNull("a place without its title makes no card", watch.resume.getValue("tt4:1:1").metaId)
        assertEquals(setOf("tt11", "tt12", "tt5:1:1", "kitsu:3:2"), watch.watched)
        assertEquals(setOf("c1", "c2"), lib[MediaStore.Manga].read["src::m1"])
        assertEquals("c3", lib[MediaStore.Manga].progress.single().chapterId)
        assertEquals("Here", lib[MediaStore.MangaMarked].bookmarks.single().name)
        assertEquals("One", lib[MediaStore.MangaLists].single().items.single().title)
        val books = lib[MediaStore.Books]
        assertEquals(setOf("anilist:5"), books.library)
        assertEquals(setOf("html:ab1:n%2Fbook-1"), books.favorites)
        assertEquals("n/book-1", books.books.first { it.providerId == "html:ab1" }.sourceItemId)
        assertEquals(3 to .25f, books.positions.getValue("anilist:5").let { it.chapter to it.progress })
        val tv = lib[MediaStore.LiveTv]
        assertEquals("p-1::bbc", tv.favorites.values.single().id)
        assertEquals(listOf("p-1::cnn"), tv.pins)
        assertEquals(GroupPrefs(listOf("News"), listOf("Shop")), tv.groups["p-1"])
        assertEquals("paged", lib[MediaStore.Reader].manga.mode)
        assertEquals(24 to "harbor", lib[MediaStore.Reader].books.let { it.fontSize to it.mode })
        assertFalse(device.sync())
    }

    private fun fill(lib: Library) {
        lib.set(MediaStore.Favorites) { listOf(movie("tt1"), movie("local:x")) }
        lib.set(MediaStore.Characters) { listOf(CharacterFavoriteEntry("4", "Four", null, 2)) }
        lib.set(MediaStore.Queue) { QueueState(listOf(PlayQueue.Item("a", movie("tt1"), addedAt = 1), PlayQueue.Item("b", movie("tt2"), addedAt = 2)), "b") }
        lib.set(MediaStore.Reminders) { listOf(Reminder("tt3", "Three", createdAt = 5)) }
        lib.set(MediaStore.Watch) { it.copy(list = listOf(movie("tt1")), resume = mapOf("tt1" to place(100, 10), "tt2:1:4" to place(200, 20, "tt2", 1, 4)), watched = setOf("tt7", "tt2:1:3")) }
        lib.set(MediaStore.Manga) { MangaReading(listOf(MangaProgressEntry("s::1", "One", chapterId = "c1", chapterLabel = "Ch 1", page = 1, totalPages = 3, updatedAt = 4)), mapOf("s::1" to setOf("c0"))) }
        lib.set(MediaStore.MangaMarked) { MangaMarks(listOf(MangaFavorite("s::1", "One", addedAt = 1)), listOf(MangaBookmark("b", "s::1", "One", chapterId = "c1", chapterLabel = "Ch 1", page = 1, totalPages = 3, name = "N", createdAt = 1))) }
        lib.set(MediaStore.MangaLists) { listOf(MangaCustomList("l", "List", listOf(MangaCustomListItem("s::1", "One", addedAt = 1)), 1, 2)) }
        lib.set(MediaStore.Books) {
            EbookState(books = listOf(Ebook("plugin:x:%2Fb%201", "Book", providerId = "plugin:x"), Ebook("gutenberg:3", "Old")), library = setOf("plugin:x:%2Fb%201", "gutenberg:3"),
                positions = mapOf("plugin:x:%2Fb%201" to EbookPosition(2, .5f, 30, chapterId = "/b/2"), "gutenberg:3" to EbookPosition(1, .1f, 5, chapterId = "z")))
        }
        lib.set(MediaStore.LiveTv) { LiveTvState(listOf(home), mapOf("p-1::a" to StoredFavorite("p-1::a", "p-1", "A", url = "http://host/a")), listOf("p-1::a"), mapOf("p-1" to GroupPrefs(listOf("News", "A/B"))), mapOf("p-1" to listOf("GB"))) }
        lib.set(MediaStore.Reader) { it.copy(manga = ReaderPrefs(mode = "book")) }
    }

    private fun MediaSyncHost.all() = (this as Library).values.toMap()

    @Test
    fun aSecondDeviceGetsEverythingAndNothingRunsInCircles() {
        val both = Both()
        val (a, phone) = both.device()
        fill(a)
        val before = a.all()
        phone.sync(); phone.sync()
        assertEquals("nothing here changes by sending it", before, a.all())
        assertFalse("an address of a playlist", both.server.docs.values.any { "http://host" in it.value.toString() })

        val (b, tablet) = both.device()
        b.set(MediaStore.LiveTv) { it.copy(sources = listOf(home.copy(id = "p-2"))) }
        tablet.sync()
        assertEquals(listOf("tt1"), b[MediaStore.Favorites].map { it.id })
        assertEquals(listOf("a", "b") to "b", b[MediaStore.Queue].let { q -> q.items.map { it.id } to q.resumeId })
        assertEquals(a[MediaStore.Watch].resume.mapValues { it.value.positionMs to it.value.name }, b[MediaStore.Watch].resume.mapValues { it.value.positionMs to it.value.name })
        assertEquals(a[MediaStore.Watch].watched, b[MediaStore.Watch].watched)
        assertEquals(a[MediaStore.Manga], b[MediaStore.Manga])
        assertEquals(a[MediaStore.MangaMarked], b[MediaStore.MangaMarked])
        assertEquals(setOf("plugin:x:%2Fb%201"), b[MediaStore.Books].library)
        assertEquals("/b/2", b[MediaStore.Books].positions.getValue("plugin:x:%2Fb%201").chapterId)
        assertEquals(setOf("p-2::a"), b[MediaStore.LiveTv].favorites.keys)
        assertEquals("book", b[MediaStore.Reader].manga.mode)
        repeat(2) { tablet.sync(); phone.sync() }
        assertFalse(tablet.sync())
        assertFalse(phone.sync())
        assertEquals(before, a.all())
    }

    @Test
    fun anEmptyDeviceEmptiesNothing() {
        val both = Both()
        pcDocs.forEach { (section, text) -> both.server.put("S:$section", json(text)) }
        val (lib, device) = both.device()
        lib.loaded = false
        device.sync()
        for ((section, text) in pcDocs) assertEquals(section, json(text), both.server.docs.getValue("S:$section").value)
        lib.loaded = true
        device.sync()
        assertEquals(1, lib[MediaStore.Favorites].size)
        val other = Both()
        other.device().second.sync()
        assertEquals("a device with nothing has nothing to say", emptySet<String>(), other.server.docs.keys.filter { it.removePrefix("S:") in pcDocs }.toSet())
    }

    @Test
    fun whatIsRemovedHereIsRemovedThere() {
        val both = Both()
        val (a, phone) = both.device()
        fill(a)
        phone.sync()
        val (b, tablet) = both.device()
        b.set(MediaStore.LiveTv) { it.copy(sources = listOf(home)) }
        tablet.sync()
        b.set(MediaStore.Favorites) { emptyList() }
        b.set(MediaStore.Characters) { emptyList() }
        b.set(MediaStore.Queue) { QueueState(it.items.take(1), "a") }
        b.set(MediaStore.Reminders) { emptyList() }
        b.set(MediaStore.Watch) { it.copy(list = emptyList(), resume = it.resume - "tt1", watched = setOf("tt7")) }
        b.set(MediaStore.Manga) { MangaReading() }
        b.set(MediaStore.MangaMarked) { MangaMarks() }
        b.set(MediaStore.MangaLists) { emptyList() }
        b.set(MediaStore.Books) { it.copy(library = emptySet(), positions = emptyMap()) }
        b.set(MediaStore.LiveTv) { it.copy(favorites = emptyMap(), pins = emptyList(), groups = emptyMap(), countries = emptyMap()) }
        tablet.sync()
        phone.sync()
        assertEquals("one that can't travel stays", listOf("local:x"), a[MediaStore.Favorites].map { it.id })
        assertTrue(a[MediaStore.Characters].isEmpty() && a[MediaStore.Reminders].isEmpty() && a[MediaStore.MangaLists].isEmpty())
        assertEquals(listOf("a") to "a", a[MediaStore.Queue].let { q -> q.items.map { it.id } to q.resumeId })
        val watch = a[MediaStore.Watch]
        assertEquals(Triple(0, setOf("tt2:1:4"), setOf("tt7")), Triple(watch.list.size, watch.resume.keys, watch.watched))
        assertFalse("tt1" in both.rows("watchstate", "watching"))
        assertEquals(MangaReading() to MangaMarks(), a[MediaStore.Manga] to a[MediaStore.MangaMarked])
        assertEquals(setOf("gutenberg:3") to setOf("gutenberg:3"), a[MediaStore.Books].let { it.library to it.positions.keys })
        val tv = a[MediaStore.LiveTv]
        assertTrue(tv.favorites.isEmpty() && tv.pins.isEmpty() && tv.countries.isEmpty())
    }

    @Test
    fun theLaterPlaceWins() {
        val both = Both()
        val (a, phone) = both.device()
        val (b, tablet) = both.device()
        a.set(MediaStore.Watch) { it.copy(resume = mapOf("tt1" to place(100, 10))) }
        phone.sync(); tablet.sync()
        b.set(MediaStore.Watch) { it.copy(resume = mapOf("tt1" to place(500, 50))) }
        a.set(MediaStore.Watch) { it.copy(resume = mapOf("tt1" to place(300, 30))) }
        tablet.sync(); phone.sync(); tablet.sync()
        assertEquals(500L, a[MediaStore.Watch].resume.getValue("tt1").positionMs)
        assertEquals(500L, b[MediaStore.Watch].resume.getValue("tt1").positionMs)
    }

    @Test
    fun anEpisodeWatchedToItsEndLeavesPcsCardFinished() {
        val both = Both()
        both.server.put("S:watchstate", json(pcDocs.getValue("watchstate")))
        val (lib, device) = both.device()
        device.sync()
        lib.set(MediaStore.Watch) { it.copy(resume = it.resume - "tt5:2:3", watched = it.watched + "tt5:2:3") }
        device.sync()
        assertFalse("tt5|s2e3" in both.rows("watchstate", "positions"))
        assertEquals("1000", both.rows("watchstate", "watching")["tt5"]!!.jsonObject["positionMs"].toString())
        assertTrue("PC's next episode", "tt77" in both.rows("watchstate", "watching"))
        val sent: JsonElement? = both.server.docs.getValue("S:watchstate").value
        assertFalse(device.sync())
        assertEquals(sent, both.server.docs.getValue("S:watchstate").value)
    }

    @Test
    fun anotherStremioAccountsPlacesStayApart() {
        val both = Both()
        val (a, phone) = both.device()
        fill(a)
        phone.sync()
        val (b, tablet) = both.device()
        b.set(MediaStore.Watch) { WatchState("8", listOf(movie("tt50"))) }
        tablet.sync()
        assertEquals(listOf("tt50"), b[MediaStore.Watch].list.map { it.id })
        assertFalse("tt50" in both.rows("watchstate", "list"))
    }

    @Test
    fun withoutAStremioAccountTheFirstCopyWaits() {
        val both = Both()
        val (a, phone) = both.device()
        a.set(MediaStore.Watch) { WatchState("guest", listOf(movie("tt1"))) }
        phone.sync()
        assertFalse("S:watchstate" in both.server.docs)
        a.set(MediaStore.Watch) { it.copy(owner = "7") }
        phone.sync()
        assertTrue("tt1" in both.rows("watchstate", "list"))
        // Where PC already keeps one without an account, it is shared.
        val other = Both()
        other.server.put("S:watchstate", json("""{"v":1,"items":{"owner-guest":{"kind":"owner-guest","rows":{}},"list":{"kind":"list","rows":{"tt2":{"id":"tt2","name":"Two","type":"movie","addedAt":1}}}}}"""))
        val (b, tablet) = other.device()
        b.set(MediaStore.Watch) { WatchState("guest", listOf(movie("tt1"))) }
        tablet.sync()
        assertEquals(setOf("tt1", "tt2"), b[MediaStore.Watch].list.map { it.id }.toSet())
        assertEquals(setOf("tt1", "tt2"), other.rows("watchstate", "list").keys)
    }

    @Test
    fun choicesThatCantTravelStayHere() {
        val both = Both()
        val (lib, device) = both.device()
        val own = LiveTvState(listOf(home), guide = mapOf("p-1::x" to "epg/bbc"), groups = mapOf("p-1" to GroupPrefs(listOf("News/World"))))
        lib.set(MediaStore.LiveTv) { own }
        both.server.put("S:livetv", json("""{"v":1,"items":{"pins":{"kind":"pins","rows":{"tv-9::a":"tv-9::a"}}}}"""))
        repeat(2) { device.sync() }
        assertEquals(own, lib[MediaStore.LiveTv])
        // A name that travels is dropped elsewhere: only that one goes.
        lib.set(MediaStore.LiveTv) { it.copy(groups = mapOf("p-1" to GroupPrefs(listOf("News/World", "Sport")))) }
        device.sync()
        both.server.put("S:livetv", json("""{"v":1,"items":{"groups":{"kind":"groups","rows":{}}}}"""))
        device.sync()
        assertEquals(listOf("News/World"), lib[MediaStore.LiveTv].groups.getValue("p-1").pinned)
    }

    @Test
    fun aQueueStoppedElsewhereStaysStopped() {
        val both = Both()
        val (a, phone) = both.device()
        fill(a)
        phone.sync()
        val doc = both.server.docs.getValue("S:watchqueue").value.toString()
        both.server.put("S:watchqueue", json(doc.replace(""""resumeItemId":"b"""", """"resumeItemId":null""")))
        phone.sync()
        assertNull(a[MediaStore.Queue].resumeId)
        assertEquals("null", both.rows("watchqueue", "resume")["resumeItemId"].toString())
    }

    @Test
    fun aPlaceWithoutATimeIsLeftAlone() {
        val both = Both()
        val text = """{"v":1,"items":{"anilist:5":{"resume":{"chapterId":"/c/1","chapterTitle":"One","updatedAt":0,"chapterProgress":50,"chapterIndex":0},"line":0,"bookmarks":[]}}}"""
        both.server.put("S:ebookreader", json(text))
        val (_, phone) = both.device()
        repeat(2) { phone.sync() }
        assertEquals(json(text), both.server.docs.getValue("S:ebookreader").value)
    }

    @Test
    fun aChannelWaitsForItsPlaylist() {
        val both = Both()
        both.server.put("S:livetv", json(pcDocs.getValue("livetv")))
        val (lib, device) = both.device()
        device.sync()
        assertTrue(lib[MediaStore.LiveTv].favorites.isEmpty())
        lib.set(MediaStore.LiveTv) { it.copy(sources = listOf(home)) }
        device.sync()
        assertEquals(setOf("p-1::bbc"), lib[MediaStore.LiveTv].favorites.keys)
        device.sync()
        assertEquals(1, both.rows("livetv", "favorites").size)
        // Removing the playlist here takes nothing from the other devices.
        lib.set(MediaStore.LiveTv) { LiveTvState() }
        device.sync()
        assertEquals(1, both.rows("livetv", "favorites").size)
    }

    @Test
    fun pcsHashAndIdsAreMatched() {
        assertEquals("2166136261", ProfileSyncMedia.hash(""))
        assertEquals("3826002220", ProfileSyncMedia.hash("a"))
        assertEquals("source:plugin%3Ax:%2Fb%201", ProfileSyncMedia.bookToWire("plugin:x:%2Fb%201"))
        assertEquals("plugin:x:%2Fb%201", ProfileSyncMedia.bookFromWire("source:plugin%3Ax:%2Fb%201"))
        for (own in listOf("gutenberg:3", "local:abc", "plugin:x:https%3A%2F%2Fa.example%2F%3Ftoken%3D1", "anilist:x")) assertNull(own, ProfileSyncMedia.bookToWire(own))
        assertFalse(ProfileSyncMedia.portableId("p::http://a/b"))
    }
}
