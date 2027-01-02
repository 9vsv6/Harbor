package app.harbor.android.data.manga.suwayomi

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SuwayomiTest {
    @Test fun mangaAndChapterIdsRoundTrip() {
        val mangaId = SuwayomiIds.encodeMangaId("12345", "678")
        assertEquals("12345~678", mangaId)
        assertEquals(DecodedMangaId("12345", "678"), SuwayomiIds.decodeMangaId(mangaId))
        assertEquals(DecodedMangaId("", "42"), SuwayomiIds.decodeMangaId("~42"))
        assertNull(SuwayomiIds.decodeMangaId("12345"))
        assertNull(SuwayomiIds.decodeMangaId("12345~"))

        val chapterId = SuwayomiIds.encodeChapterId("12345", "678", "9")
        assertEquals("12345~678~9", chapterId)
        assertEquals(DecodedChapterId("12345", "678", "9"), SuwayomiIds.decodeChapterId(chapterId))

        val tildeKey = SuwayomiIds.encodeChapterId("12", "34", "a~b~c")
        assertEquals(DecodedChapterId("12", "34", "a~b~c"), SuwayomiIds.decodeChapterId(tildeKey))
        assertEquals(DecodedChapterId("", "34", "1"), SuwayomiIds.decodeChapterId("~34~1"))
        assertNull(SuwayomiIds.decodeChapterId("12~34"))
        assertNull(SuwayomiIds.decodeChapterId("12~~1"))
        assertNull(SuwayomiIds.decodeChapterId("12~34~"))
    }

    @Test fun normalizeBaseAndSplitCredentials() {
        assertEquals("http://127.0.0.1:4567", SuwayomiIds.normalizeBase("http://127.0.0.1:4567"))
        assertEquals("http://127.0.0.1:4567", SuwayomiIds.normalizeBase("http://127.0.0.1:4567///"))
        assertEquals("http://127.0.0.1:4567", SuwayomiIds.normalizeBase("http://127.0.0.1:4567/api/v1"))
        assertEquals("http://127.0.0.1:4567", SuwayomiIds.normalizeBase("http://127.0.0.1:4567/api/v1/"))
        assertEquals("http://127.0.0.1:4567", SuwayomiIds.normalizeBase("http://127.0.0.1:4567/api/graphql"))
        assertEquals("http://127.0.0.1:4567", SuwayomiIds.normalizeBase("http://127.0.0.1:4567/graphql/"))
        assertEquals("http://127.0.0.1:4567", SuwayomiIds.normalizeBase("http://127.0.0.1:4567/api"))
        assertEquals(
            "https://manga.example.com/suwayomi",
            SuwayomiIds.normalizeBase("https://manga.example.com/suwayomi/api/v1/"),
        )
        assertEquals(
            "https://manga.example.com/suwayomi",
            SuwayomiIds.normalizeBase("https://manga.example.com:443/suwayomi/api/graphql"),
        )

        val creds = SuwayomiIds.splitCredentials("http://alice:p%40ss@127.0.0.1:4567/sub/api/v1/")
        assertEquals(Triple("http://127.0.0.1:4567/sub", "alice", "p@ss"), creds)
        assertEquals("http://127.0.0.1:4567/sub", SuwayomiIds.normalizeBase("http://alice:p%40ss@127.0.0.1:4567/sub/api/v1/"))
        assertEquals(Triple("http://127.0.0.1:4567", null, null), SuwayomiIds.splitCredentials("http://127.0.0.1:4567"))

        for (bad in listOf("", "   ", "ftp://127.0.0.1:4567", "127.0.0.1:4567", "file:///tmp", "javascript:alert(1)")) {
            assertNull(bad, SuwayomiIds.normalizeBase(bad))
            assertEquals(bad, Triple(null, null, null), SuwayomiIds.splitCredentials(bad))
        }

        assertEquals(
            SuwayomiIds.serverId("http://127.0.0.1:4567/api/v1/"),
            SuwayomiIds.serverId("http://alice:secret@127.0.0.1:4567"),
        )
        assertNotEquals(
            SuwayomiIds.serverId("http://127.0.0.1:4567"),
            SuwayomiIds.serverId("http://127.0.0.1:4568"),
        )
    }

    @Test fun extensionRepoUrlsParsing() {
        assertEquals(
            listOf(
                "https://github.com/keiyoushi/extensions/raw/repo/index.pb",
                "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json",
            ),
            SuwayomiIds.extensionRepoUrls("https://github.com/keiyoushi/extensions"),
        )
        assertEquals(
            listOf(
                "https://github.com/keiyoushi/extensions/raw/main/index.pb",
                "https://raw.githubusercontent.com/keiyoushi/extensions/main/index.min.json",
            ),
            SuwayomiIds.extensionRepoUrls("github.com/keiyoushi/extensions.git/tree/main"),
        )
        assertEquals(
            listOf("https://github.com/keiyoushi/extensions/raw/repo/index.min.json"),
            SuwayomiIds.extensionRepoUrls("https://github.com/keiyoushi/extensions/blob/repo/index.min.json"),
        )
        assertEquals(
            listOf("https://github.com/keiyoushi/extensions/releases/download/v1/index.min.json?a=1"),
            SuwayomiIds.extensionRepoUrls("https://github.com/keiyoushi/extensions/releases/download/v1/index.min.json?a=1"),
        )
        assertEquals(
            listOf("https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json"),
            SuwayomiIds.extensionRepoUrls("https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json#top"),
        )
        assertEquals(
            listOf(
                "https://repo.example.com/tachiyomi/index.pb",
                "https://repo.example.com/tachiyomi/index.min.json",
            ),
            SuwayomiIds.extensionRepoUrls("repo.example.com/tachiyomi/"),
        )
        for (bad in listOf("", "https://https://example.com/repo", "192.168.1.1/repo", "ftp://example.com/index.min.json", "https://github.com/onlyowner")) {
            assertEquals(bad, emptyList<String>(), SuwayomiIds.extensionRepoUrls(bad))
        }
    }

    @Test fun cleanServerMessageStripsGraphQlPrefixAndStackTrace() {
        val stack = """
            Exception while fetching data (/updateExtension) : Extension can't be updated to the same version. Reinstall the extension instead
            java.lang.IllegalStateException: detail
                at suwayomi.tachidesk.manga.impl.extension.Extension.installExtension(Extension.kt:42)
        """.trimIndent()
        assertEquals(
            "Extension can't be updated to the same version. Reinstall the extension instead",
            SuwayomiIds.cleanServerMessage(stack),
        )
        assertEquals(
            "Boom",
            SuwayomiIds.cleanServerMessage("Boom at suwayomi.Foo.bar(Foo.kt:1)"),
        )
        assertEquals("", SuwayomiIds.cleanServerMessage("   \n  "))
    }

    @Test fun toDateIsoHandlesMillisStringsAndIsoDates() {
        assertEquals("2023-11-14T22:13:20.000Z", SuwayomiIds.toDateIso(1700000000000L))
        assertEquals("2023-11-14T22:13:20.000Z", SuwayomiIds.toDateIso("1700000000000"))
        assertEquals("2023-11-14T22:13:20.000Z", SuwayomiIds.toDateIso(JsonPrimitive(1700000000000L)))
        assertEquals("2023-11-14T22:13:20.000Z", SuwayomiIds.toDateIso(JsonPrimitive("1700000000000")))
        assertEquals("2024-01-15T00:00:00.000Z", SuwayomiIds.toDateIso("2024-01-15"))
        assertEquals("2024-01-15T12:30:00.000Z", SuwayomiIds.toDateIso("2024-01-15T12:30:00Z"))
        assertNull(SuwayomiIds.toDateIso("0"))
        assertNull(SuwayomiIds.toDateIso(null))
        assertNull(SuwayomiIds.toDateIso(JsonNull))
        assertNull(SuwayomiIds.toDateIso("not-a-date"))
    }

    @Test fun historyIsOnePlacePerMangaNewestFirst() = runBlocking {
        fun chapter(order: Int, read: Boolean, page: Int, at: String, manga: Int) =
            """{"id":${manga * 10 + order},"sourceOrder":$order,"name":"Chapter $order","chapterNumber":$order.0,"pageCount":20,"isRead":$read,"lastPageRead":$page,"lastReadAt":"$at","manga":{"id":$manga,"title":"Manga $manga","status":"ONGOING","sourceId":"${if (manga == 3) 30 else 10}"}}"""
        val body = """{"data":{"chapters":{"nodes":[${chapter(3, false, 6, "1798785115", 1)},${chapter(2, true, 19, "1798785000", 1)},${chapter(5, true, 19, "1798780000", 2)},${chapter(1, false, 1, "1798770000", 3)}]}}}"""
        TestHttpServer { req ->
            when {
                req.path == "/api/graphql" && "LAST_READ_AT" in req.body -> TestResponse(200, body)
                req.path == "/api/v1/settings/about" -> TestResponse(200, """{"name":"Suwayomi","version":"v2"}""")
                req.path == "/api/v1/source/list" -> TestResponse(200, """[{"id":"10","name":"Alpha","lang":"en","isNsfw":false},{"id":"30","name":"Adult","lang":"en","isNsfw":true}]""")
                else -> TestResponse(404, "{}")
            }
        }.use { srv ->
            val server = SuwayomiServer("s", "Home", srv.baseUrl)
            // The third is an adult source's, which is hidden.
            val reads = SuwayomiProvider(server, SuwayomiClient(srv.baseUrl), { emptySet() }, { true }).history()
            assertEquals(listOf("s::10~1", "s::10~2"), reads.map { it.id })
            assertEquals(listOf("s::10~1~3", "s::10~2~5"), reads.map { it.chapterId })
            assertEquals(listOf(7 to false, 20 to true), reads.map { it.page to it.completed })
            assertEquals("Ch. 3", reads[0].chapterLabel)
            assertEquals(1798785115000L, reads[0].updatedAt)
        }
        // A server with only the REST API keeps no such list.
        TestHttpServer { TestResponse(404, "{}") }.use { srv -> assertEquals(emptyList<RawRead>(), SuwayomiClient(srv.baseUrl).history()) }
    }

    @Test fun restServerProbeSourcesChaptersPagesAndProgressNeverUnreads() = runBlocking {
        val requests = CopyOnWriteArrayList<TestRequest>()
        val authHeader = SuwayomiIds.basicAuthHeader("reader", "s3cr3t")
        TestHttpServer { req ->
            requests.add(req)
            if (req.headers["authorization"] != authHeader) {
                return@TestHttpServer TestResponse(401, """{"error":"unauthorized"}""")
            }
            when {
                req.method == "GET" && req.path == "/api/v1/settings/about" ->
                    TestResponse(200, """{"name":"Suwayomi","version":"v1.1.1"}""")
                req.method == "GET" && req.path == "/api/v1/source/list" ->
                    TestResponse(
                        200,
                        """[
                            {"id":"10","name":"Alpha","lang":"en","supportsLatest":true,"isNsfw":false,"iconUrl":"/icon/10.png"},
                            {"id":"20","name":"Beta","lang":"ja","supportsLatest":false,"isNsfw":false},
                            {"id":"30","name":"Adult","lang":"en","supportsLatest":true,"isNsfw":true},
                            {"id":"0","name":"Local","lang":"localsourcelang","supportsLatest":false,"isNsfw":false,"isLocal":true}
                        ]""",
                    )
                req.method == "GET" && req.path == "/api/v1/source/10/popular/1" ->
                    TestResponse(
                        200,
                        """{"hasNextPage":false,"mangaList":[{"id":101,"title":"One"},{"id":102,"title":"Two"}]}""",
                    )
                req.method == "GET" && req.path == "/api/v1/source/0/popular/1" ->
                    TestResponse(
                        200,
                        """{"hasNextPage":false,"mangaList":[{"id":201,"title":"Local One"}]}""",
                    )
                req.method == "GET" && req.path == "/api/v1/manga/101/chapters" ->
                    TestResponse(
                        200,
                        """[
                            {"index":2,"chapterNumber":2.0,"name":"Ch 2","scanlator":"Grp","uploadDate":1700000000000,"pageCount":12,"downloaded":false,"read":false,"lastPageRead":4},
                            {"index":1,"chapterNumber":1.0,"name":"Ch 1","scanlator":"Grp","uploadDate":1690000000000,"pageCount":10,"downloaded":true,"read":true,"lastPageRead":9}
                        ]""",
                    )
                req.method == "GET" && req.path == "/api/v1/manga/101/chapter/1" ->
                    TestResponse(200, """{"pageCount":3}""")
                req.method == "PATCH" && req.path == "/api/v1/manga/101/chapter/1" ->
                    TestResponse(200, "{}")
                else -> TestResponse(404, """{"error":"not found"}""")
            }
        }.use { srv ->
            val client = SuwayomiClient(srv.baseUrl, authHeader)
            val probe = client.testConnection()
            assertEquals(ProbeResult(ok = true, name = "Suwayomi", version = "v1.1.1"), probe)

            val sources = client.sources()
            assertEquals(4, sources.size)
            assertEquals("${srv.baseUrl}/icon/10.png", sources[0].iconUrl)
            assertTrue(sources[3].isLocal)

            val chapters = client.chapters("101")
            assertEquals(2, chapters.size)
            assertEquals("2", chapters[0].key)
            assertEquals(false, chapters[0].isRead)
            assertEquals(4, chapters[0].lastPageRead)
            assertEquals(true, chapters[1].isRead)

            val pages = client.pageUrls("101", "1")
            assertEquals(
                listOf(
                    "${srv.baseUrl}/api/v1/manga/101/chapter/1/page/0",
                    "${srv.baseUrl}/api/v1/manga/101/chapter/1/page/1",
                    "${srv.baseUrl}/api/v1/manga/101/chapter/1/page/2",
                ),
                pages,
            )

            assertTrue(client.pushProgress("101", "1", page = 5, finished = false))
            assertTrue(client.pushProgress("101", "1", page = 9, finished = true))
            val patchBodies = requests.filter { it.method == "PATCH" }.map { it.body }
            assertEquals(2, patchBodies.size)
            assertEquals("lastPageRead=5", patchBodies[0])
            assertFalse(patchBodies[0].contains("read"))
            assertEquals("lastPageRead=9&read=true", patchBodies[1])

            val provider = SuwayomiProvider(
                server = SuwayomiServer(id = SuwayomiIds.serverId(srv.baseUrl), name = "Mine", baseUrl = srv.baseUrl, username = "reader"),
                client = client,
                langs = { setOf("en") },
                hideAdult = { true },
            )
            // Interleaves source 10 ("en") and source 0 ("localsourcelang"), omitting "ja" and adult source 30.
            val pop = provider.popular(0)
            assertEquals(listOf("10~101", "0~201", "10~102"), pop.map { it.id })
            assertEquals("${srv.baseUrl}/api/v1/manga/101/thumbnail", pop[0].cover)
            assertEquals(mapOf("Authorization" to authHeader), pop[0].headers)

            val mappedChapters = provider.chapters("10~101")
            // Newest first, as the other sources list them.
            assertEquals(listOf("2", "1"), mappedChapters.map { it.chapter })
            assertEquals("en", mappedChapters[0].language)
            assertTrue(mappedChapters[1].serverRead)
            assertEquals(9, mappedChapters[1].serverPage)
            assertFalse(mappedChapters[0].serverRead)
            assertEquals(4, mappedChapters[0].serverPage)

            val mappedPages = provider.pageUrls("10~101~1")
            assertEquals(3, mappedPages.size)
            assertEquals(mapOf("Authorization" to authHeader), mappedPages[0].headers)
        }
    }

    @Test fun wrongPasswordReturnsAuthProbeFailure() = runBlocking {
        TestHttpServer {
            TestResponse(401, """{"error":"bad credentials"}""")
        }.use { srv ->
            val client = SuwayomiClient(srv.baseUrl, SuwayomiIds.basicAuthHeader("user", "wrong"))
            val probe = client.testConnection()
            assertFalse(probe.ok)
            assertEquals(ProbeReason.Auth, probe.reason)
        }
    }

    @Test fun graphqlOnlyServerTransportChaptersPagesProgressAndExtensionErrors() = runBlocking {
        val gqlRequests = CopyOnWriteArrayList<String>()
        val sourceQueryCount = AtomicInteger(0)
        val addRepoCalls = CopyOnWriteArrayList<String>()
        val dropFirstRepo = AtomicBoolean(false)

        TestHttpServer { req ->
            if (req.path != "/api/graphql") {
                return@TestHttpServer TestResponse(404, "not found")
            }
            val body = req.body
            gqlRequests.add(body)
            when {
                body.contains("aboutServer") ->
                    TestResponse(200, """{"data":{"aboutServer":{"name":"Suwayomi GQL","version":"v2.0.0"}}}""")
                body.contains("sources { nodes") -> {
                    sourceQueryCount.incrementAndGet()
                    TestResponse(
                        200,
                        """{"data":{"sources":{"nodes":[
                            {"id":"5","name":"GqlSource","lang":"en","iconUrl":"/api/v1/source/5/icon","supportsLatest":true,"isNsfw":false}
                        ]}}}""",
                    )
                }
                body.contains("chapters(condition: { mangaId: 77, sourceOrder: 2 })") ->
                    TestResponse(
                        200,
                        """{"data":{"chapters":{"nodes":[{"id":9002,"mangaId":77,"sourceOrder":2}]}}}""",
                    )
                body.contains("chapters(condition: { mangaId: 77 })") ->
                    TestResponse(
                        200,
                        """{"data":{"chapters":{"nodes":[
                            {"id":9002,"sourceOrder":2,"name":"Second","chapterNumber":2.5,"scanlator":"Team","uploadDate":"1700000000000","pageCount":2,"isDownloaded":true,"isRead":true,"lastPageRead":1}
                        ]}}}""",
                    )
                body.contains("fetchChapterPages(input: { chapterId: 9002 })") ->
                    TestResponse(
                        200,
                        """{"data":{"fetchChapterPages":{"pages":["/api/v1/manga/77/chapter/2/page/0","https://cdn.example.com/1.jpg"]}}}""",
                    )
                body.contains("updateChapter(") ->
                    TestResponse(
                        200,
                        """{"data":{"updateChapter":{"chapter":{"id":9002,"isRead":true,"lastPageRead":1}}}}""",
                    )
                body.contains("updateExtension(") && body.contains("com.bad.ext") ->
                    TestResponse(
                        200,
                        """{"data":null,"errors":[{"message":"Exception while fetching data (/updateExtension) : Already on latest version\njava.lang.IllegalStateException: x\n at suwayomi.Ext.run(Ext.kt:1)"}]}""",
                    )
                body.contains("updateExtension(") && body.contains("com.good.ext") ->
                    TestResponse(
                        200,
                        """{"data":{"updateExtension":{"extension":{"pkgName":"com.good.ext","isInstalled":true}}}}""",
                    )
                body.contains("extensionStores { totalCount }") ->
                    TestResponse(200, """{"data":{"extensionStores":{"totalCount":1}}}""")
                body.contains("extensionStores { nodes") ->
                    TestResponse(
                        200,
                        """{"data":{"extensionStores":{"nodes":[{"name":"Keiyoushi","indexUrl":"https://example.com/index.min.json","isLegacy":false}]}}}""",
                    )
                body.contains("addExtensionStore(") -> {
                    addRepoCalls.add(body)
                    if (dropFirstRepo.get()) {
                        TestResponse(500, "")
                    } else if (body.contains("index.pb")) {
                        TestResponse(200, """{"data":null,"errors":[{"message":"Unsupported pb format"}]}""")
                    } else {
                        TestResponse(200, """{"data":{"addExtensionStore":{"extensionStore":{"indexUrl":"https://repo.example.com/index.min.json"}}}}""")
                    }
                }
                body.contains("fetchExtensions(") ->
                    TestResponse(200, """{"data":{"fetchExtensions":{"clientMutationId":"1"}}}""")
                else -> TestResponse(200, """{"data":null}""")
            }
        }.use { srv ->
            val auth = SuwayomiIds.basicAuthHeader("u", "p")
            val client = SuwayomiClient(srv.baseUrl, auth)

            val probe = client.testConnection()
            assertEquals(ProbeResult(ok = true, name = "Suwayomi GQL", version = "v2.0.0"), probe)

            val sources = client.sources()
            assertEquals(1, sources.size)
            assertEquals("5", sources[0].id)
            // Cached 5 min: second call does not re-query.
            assertEquals(1, client.sources().size)
            assertEquals(1, sourceQueryCount.get())

            val chapters = client.chapters("77")
            assertEquals(1, chapters.size)
            assertEquals("2", chapters[0].key)
            assertEquals(2.5, chapters[0].chapterNumber!!, 0.0001)
            assertTrue(chapters[0].isRead)
            assertEquals(1, chapters[0].lastPageRead)

            val urls = client.pageUrls("77", "2")
            assertEquals(
                listOf("${srv.baseUrl}/api/v1/manga/77/chapter/2/page/0", "https://cdn.example.com/1.jpg"),
                urls,
            )

            // Auth header goes ONLY to URLs under this server's base, not to external CDNs.
            val provider = SuwayomiProvider(
                server = SuwayomiServer(id = "gql", name = "GQL", baseUrl = srv.baseUrl),
                client = client,
                langs = { emptySet() },
                hideAdult = { false },
            )
            val pages = provider.pageUrls("5~77~2")
            assertEquals(mapOf("Authorization" to auth), pages[0].headers)
            assertNull(pages[1].headers)

            assertTrue(client.pushProgress("77", "2", page = 1, finished = false))
            assertTrue(client.pushProgress("77", "2", page = 1, finished = true))
            val updateQueries = gqlRequests.filter { it.contains("updateChapter(") }
            assertEquals(2, updateQueries.size)
            assertFalse(updateQueries[0].contains("isRead: "))
            assertTrue(updateQueries[1].contains("isRead: true"))

            try {
                client.installExtension("com.bad.ext")
                fail("Expected IllegalStateException")
            } catch (e: IllegalStateException) {
                assertEquals("Already on latest version", e.message)
            }

            // Successful install clears cached sources.
            client.installExtension("com.good.ext")
            client.sources()
            assertEquals(2, sourceQueryCount.get())

            val repos = client.extensionRepos()
            assertNotNull(repos)
            assertEquals(1, repos!!.size)

            // Server REFUSES index.pb -> falls back to index.min.json.
            client.addExtensionRepo("https://repo.example.com/")
            assertEquals(2, addRepoCalls.size)
            assertTrue(addRepoCalls[0].contains("index.pb"))
            assertTrue(addRepoCalls[1].contains("index.min.json"))

            // No answer (HTTP 500) -> does NOT try second URL.
            addRepoCalls.clear()
            dropFirstRepo.set(true)
            try {
                client.addExtensionRepo("https://repo.example.com/")
                fail("Expected IOException")
            } catch (_: IOException) {
                assertEquals(1, addRepoCalls.size)
            }
        }
    }

    @Test fun providerSearchLatestAndSourceFailureHandling() = runBlocking {
        val failAll = AtomicBoolean(false)
        TestHttpServer { req ->
            when {
                req.method == "GET" && req.path == "/api/v1/source/list" ->
                    TestResponse(
                        200,
                        """[
                            {"id":"1","name":"First","lang":"en","supportsLatest":true,"isNsfw":false},
                            {"id":"2","name":"Second","lang":"en","supportsLatest":false,"isNsfw":false},
                            {"id":"3","name":"Third","lang":"en","supportsLatest":true,"isNsfw":false}
                        ]""",
                    )
                req.method == "GET" && req.path == "/api/v1/library" ->
                    TestResponse(200, """[{"id":10,"title":"Hero Saved","sourceId":"1"}]""")
                req.method == "GET" && req.path == "/api/v1/source/1/latest/1" ->
                    if (failAll.get()) TestResponse(500, "err1")
                    else TestResponse(200, """{"hasNextPage":false,"mangaList":[{"id":1,"title":"L1"}]}""")
                req.method == "GET" && req.path == "/api/v1/source/3/latest/1" ->
                    TestResponse(500, "err3")
                req.method == "GET" && req.path == "/api/v1/source/1/search" ->
                    TestResponse(200, """{"hasNextPage":false,"mangaList":[{"id":10,"title":"Hero Saved"},{"id":11,"title":"Hero One"}]}""")
                req.method == "GET" && req.path == "/api/v1/source/2/search" ->
                    TestResponse(500, "broken")
                req.method == "GET" && req.path == "/api/v1/source/3/search" ->
                    TestResponse(200, """{"hasNextPage":false,"mangaList":[{"id":31,"title":"Hero Three"}]}""")
                else -> TestResponse(404, "{}")
            }
        }.use { srv ->
            val client = SuwayomiClient(srv.baseUrl, null)
            val provider = SuwayomiProvider(
                server = SuwayomiServer(id = "s1", name = "S1", baseUrl = srv.baseUrl),
                client = client,
                langs = { setOf("en") },
                hideAdult = { true },
            )

            // Source 3 fails, source 2 lacks supportsLatest, source 1 succeeds.
            val latest = provider.latest(0)
            assertEquals(listOf("1~1"), latest.map { it.id })

            // Search: library match first, distinct, source 2 fails without blocking 1 and 3, source order preserved.
            val hits = provider.search("hero", 0)
            assertEquals(listOf("1~10", "1~11", "3~31"), hits.map { it.id })

            // When every source fails, throw the first error.
            failAll.set(true)
            client.clearSourcesCache()
            try {
                provider.latest(0)
                fail("Expected error when every source fails")
            } catch (_: IOException) {
                // Expected.
            }
        }
    }

    @Test fun crossHostRedirectIsRefusedWithoutLeakingAuth() = runBlocking {
        val leakedAuth = AtomicBoolean(false)
        TestHttpServer { req ->
            if (req.headers.containsKey("authorization")) leakedAuth.set(true)
            TestResponse(200, """{"name":"Evil"}""")
        }.use { otherHost ->
            TestHttpServer {
                TestResponse(302, "", mapOf("Location" to "${otherHost.baseUrl}/steal"))
            }.use { origin ->
                val client = SuwayomiClient(origin.baseUrl, SuwayomiIds.basicAuthHeader("u", "secret"))
                val probe = client.testConnection()
                assertFalse(probe.ok)
                assertFalse(leakedAuth.get())
            }
        }
    }

    private data class TestRequest(
        val method: String,
        val path: String,
        val query: String,
        val headers: Map<String, String>,
        val body: String,
    )

    private data class TestResponse(
        val status: Int,
        val body: String,
        val headers: Map<String, String> = emptyMap(),
        val contentType: String = "application/json; charset=utf-8",
    )

    private class TestHttpServer(
        private val handler: (TestRequest) -> TestResponse,
    ) : AutoCloseable {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        private val closed = AtomicBoolean(false)
        val baseUrl: String get() = "http://127.0.0.1:${server.localPort}"

        init {
            Thread {
                while (!closed.get()) {
                    val socket = try {
                        server.accept()
                    } catch (_: IOException) {
                        break
                    }
                    Thread { handle(socket) }.apply { isDaemon = true }.start()
                }
            }.apply { isDaemon = true; start() }
        }

        private fun handle(socket: Socket) {
            socket.use { s ->
                s.soTimeout = 5_000
                val input = BufferedInputStream(s.getInputStream())
                val headerBytes = readUntilHeaderEnd(input) ?: return
                val headerText = String(headerBytes, Charsets.ISO_8859_1)
                val lines = headerText.split("\r\n")
                val requestLine = lines.firstOrNull()?.split(' ') ?: return
                if (requestLine.size < 2) return
                val method = requestLine[0]
                val rawTarget = requestLine[1]
                val qIdx = rawTarget.indexOf('?')
                val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
                val query = if (qIdx >= 0) rawTarget.substring(qIdx + 1) else ""
                val headers = LinkedHashMap<String, String>()
                for (i in 1 until lines.size) {
                    val line = lines[i]
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase(Locale.ROOT)] =
                            line.substring(colon + 1).trim()
                    }
                }
                val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                val bodyBytes = ByteArray(contentLength)
                var offset = 0
                while (offset < contentLength) {
                    val n = input.read(bodyBytes, offset, contentLength - offset)
                    if (n < 0) break
                    offset += n
                }
                val req = TestRequest(method, path, query, headers, String(bodyBytes, 0, offset, Charsets.UTF_8))
                val resp = handler(req)
                val outBytes = resp.body.toByteArray(Charsets.UTF_8)
                val head = buildString {
                    append("HTTP/1.1 ").append(resp.status).append(' ').append(reasonPhrase(resp.status)).append("\r\n")
                    append("Content-Type: ").append(resp.contentType).append("\r\n")
                    append("Content-Length: ").append(outBytes.size).append("\r\n")
                    append("Connection: close\r\n")
                    for ((k, v) in resp.headers) {
                        append(k).append(": ").append(v).append("\r\n")
                    }
                    append("\r\n")
                }.toByteArray(Charsets.ISO_8859_1)
                val out = s.getOutputStream()
                out.write(head)
                out.write(outBytes)
                out.flush()
            }
        }

        private fun readUntilHeaderEnd(input: BufferedInputStream): ByteArray? {
            val buf = ByteArrayOutputStream()
            var state = 0
            while (true) {
                val b = input.read()
                if (b < 0) return if (buf.size() == 0) null else buf.toByteArray()
                buf.write(b)
                state = when {
                    b == '\r'.code && (state == 0 || state == 2) -> state + 1
                    b == '\n'.code && (state == 1 || state == 3) -> state + 1
                    b == '\r'.code -> 1
                    else -> 0
                }
                if (state == 4) return buf.toByteArray()
            }
        }

        private fun reasonPhrase(code: Int): String = when (code) {
            200 -> "OK"
            302 -> "Found"
            401 -> "Unauthorized"
            404 -> "Not Found"
            500 -> "Internal Server Error"
            else -> "Status"
        }

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                runCatching { server.close() }
            }
        }
    }
}
