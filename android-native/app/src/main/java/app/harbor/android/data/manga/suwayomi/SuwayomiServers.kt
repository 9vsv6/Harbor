package app.harbor.android.data.manga.suwayomi

import android.content.Context
import app.harbor.android.data.AdultContent
import app.harbor.android.data.Net
import app.harbor.android.data.manga.MangaProvider
import app.harbor.android.data.manga.MangaSources
import app.harbor.android.data.manga.MangaState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.Credentials
import okhttp3.Interceptor
import okhttp3.Response

/** Your Suwayomi servers, kept on this device with their passwords (PC servers-store.ts, progress-bridge.ts). */
object SuwayomiServers : Interceptor {
    private const val LIST = "servers"
    private const val PASSWORD = "password."
    private const val SOURCES = "sources."
    /** Between a server and what's listed of it, in the source picked. */
    const val SHELF = "/"
    private const val SETTLE_MS = 1_500L

    private class Link(val server: SuwayomiServer, val auth: String?) {
        val client = SuwayomiClient(server.baseUrl, auth)
        val provider = SuwayomiProvider(server, client, { MangaSources.langFilter.value }, { AdultContent.hidden })
    }

    private lateinit var app: Context
    private val prefs by lazy { app.getSharedPreferences("harbor_suwayomi", Context.MODE_PRIVATE) }
    private val _servers = MutableStateFlow<List<SuwayomiServer>>(emptyList())
    private val _sources = MutableStateFlow<Map<String, List<SuwayomiSource>>>(emptyMap())
    /** What each server's extensions read, as it last said: kept, so they can be picked before it answers. */
    val sources: StateFlow<Map<String, List<SuwayomiSource>>> = _sources.asStateFlow()
    private val _libraryChanges = MutableStateFlow(0)
    /** Counts what was added to or taken out of a server's library from here. */
    val libraryChanges: StateFlow<Int> = _libraryChanges.asStateFlow()
    val servers: StateFlow<List<SuwayomiServer>> = _servers.asStateFlow()
    @Volatile private var links: List<Link> = emptyList()

    fun init(context: Context) {
        app = context.applicationContext
        show(prefs.getString(LIST, null)?.let { runCatching { Net.json.decodeFromString(ListSerializer(SuwayomiServer.serializer()), it) }.getOrNull() }.orEmpty())
    }

    /** Asks each server for its sources again; one that doesn't answer keeps those it had. */
    suspend fun readSources() = coroutineScope {
        links.forEach { link ->
            launch {
                val now = try { link.client.sources() } catch (e: CancellationException) { throw e } catch (_: Exception) { return@launch }
                val id = link.server.id
                if (_sources.value[id] == now || _servers.value.none { it.id == id }) return@launch
                _sources.update { it + (id to now) }
                prefs.edit().putString(SOURCES + id, Net.json.encodeToString(ListSerializer(SuwayomiSource.serializer()), now)).apply()
            }
        }
    }

    private val readingHistory = Mutex()

    /** Brings what you read on your servers, in any app, into Harbor's history. A server that doesn't answer is left out. */
    suspend fun readHistory() {
        if (links.isEmpty() || !readingHistory.tryLock()) return
        try {
            coroutineScope {
                links.forEach { link ->
                    launch {
                        val reads = try { link.provider.history() } catch (e: CancellationException) { throw e } catch (_: Exception) { return@launch }
                        // Taken off this device meanwhile.
                        if (_servers.value.any { it.id == link.server.id }) MangaState.addServerHistory(reads)
                    }
                }
            }
        } finally {
            readingHistory.unlock()
        }
    }

    /** What to call a server: the name you gave it, or what it is when that's only its address. */
    fun label(id: String): String? {
        val list = _servers.value
        val server = list.firstOrNull { it.id == id } ?: return null
        return if (server.named || list.count { !it.named } > 1) server.name else "Suwayomi"
    }

    private val SuwayomiServer.named get() = name != baseUrl.substringAfter("://")

    private fun show(list: List<SuwayomiServer>) {
        _sources.value = list.associate { server ->
            server.id to (_sources.value[server.id] ?: prefs.getString(SOURCES + server.id, null)?.let { runCatching { Net.json.decodeFromString(ListSerializer(SuwayomiSource.serializer()), it) }.getOrNull() }.orEmpty())
        }
        links = list.map { server -> Link(server, server.username?.let { Credentials.basic(it, password(server.id), Charsets.UTF_8) }) }
        _servers.value = list
    }

    private fun password(id: String) = prefs.getString(PASSWORD + id, null).orEmpty()

    fun hasPassword(id: String) = password(id).isNotEmpty()

    /** A client for what's typed in the form; a blank [password] means the one saved for [id]. Null when it's no address. */
    fun clientFor(address: String, username: String, password: String, id: String? = null): SuwayomiClient? {
        val (base, user, pass) = typed(address, username, password, id) ?: return null
        return SuwayomiClient(base, user?.let { Credentials.basic(it, pass, Charsets.UTF_8) })
    }

    private fun typed(address: String, username: String, password: String, id: String?): Triple<String, String?, String>? {
        val (base, inUser, inPass) = SuwayomiIds.splitCredentials(address)
        if (base == null) return null
        val user = username.trim().ifEmpty { inUser.orEmpty() }.ifEmpty { null }
        // Only for the address it was saved with: another one mustn't be sent it.
        val saved = id?.takeIf { _servers.value.any { s -> s.id == it && s.baseUrl == base } }?.let(::password).orEmpty()
        return Triple(base, user, password.ifEmpty { inPass.orEmpty() }.ifEmpty { saved })
    }

    /** Adds one, or changes the one with [id]; null when it's no address. */
    fun save(name: String, address: String, username: String, password: String, id: String? = null): SuwayomiServer? {
        val (base, user, pass) = typed(address, username, password, id) ?: return null
        // Its id stays when its address changes: your library names it.
        val server = SuwayomiServer(id ?: SuwayomiIds.serverId(base), name.trim().ifEmpty { base.substringAfter("://") }, base, user)
        val list = _servers.value
        val next = if (list.any { it.id == server.id }) list.map { if (it.id == server.id) server else it } else list + server
        prefs.edit().putString(LIST, Net.json.encodeToString(ListSerializer(SuwayomiServer.serializer()), next))
            .apply { if (user != null) putString(PASSWORD + server.id, pass) else remove(PASSWORD + server.id) }.apply()
        show(next)
        MangaSources.bump()
        return server
    }

    fun remove(id: String) {
        val next = _servers.value.filterNot { it.id == id }
        prefs.edit().putString(LIST, Net.json.encodeToString(ListSerializer(SuwayomiServer.serializer()), next)).remove(PASSWORD + id).remove(SOURCES + id).apply()
        show(next)
        if (MangaSources.activeSourceId.value.substringBefore(SHELF) == id) MangaSources.setActiveSource(MangaSources.ALL_SOURCE_ID)
        MangaSources.bump()
    }

    fun providers(): List<MangaProvider> = links.map { it.provider }

    fun client(id: String): SuwayomiClient? = links.firstOrNull { it.server.id == id }?.client

    /** Covers and pages of a server with a password, wherever Harbor shows one. */
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header("Authorization") != null) return chain.proceed(request)
        val url = request.url.toString()
        val auth = links.filter { it.auth != null && (url.startsWith(it.server.baseUrl + "/")) }.maxByOrNull { it.server.baseUrl.length }?.auth
            ?: return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("Authorization", auth).build())
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val waiting = HashMap<String, Job>()
    private val saving = Mutex()

    /** Puts a manga of a server in its library, or takes it out, as starring it in Harbor does (PC manga-favorites.tsx). [mangaId] is Harbor's. */
    fun inLibrary(mangaId: String, on: Boolean) {
        val client = client(mangaId.substringBefore("::", "")) ?: return
        val raw = SuwayomiIds.decodeMangaId(mangaId.substringAfter("::"))?.mangaId ?: return
        scope.launch {
            // One at a time: a star tapped twice ends as it was left.
            saving.withLock {
                try {
                    client.setInLibrary(raw, on)
                    _libraryChanges.update { it + 1 }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    MangaState.emitToast(if (on) "Saved in Harbor, but your Suwayomi server couldn't be told." else "Removed from Harbor, but your Suwayomi server couldn't be told.")
                }
            }
        }
    }

    /** Tells the server how far you read, once you've stayed on a page. [page] counts from 0, and [chapterId] is Harbor's. */
    fun reading(chapterId: String, page: Int, finished: Boolean) {
        val id = chapterId.substringBefore("::", "")
        val client = client(id) ?: return
        val chapter = SuwayomiIds.decodeChapterId(chapterId.substringAfter("::")) ?: return
        synchronized(waiting) {
            waiting.remove(chapterId)?.cancel()
            waiting[chapterId] = scope.launch {
                if (!finished) delay(SETTLE_MS)
                try {
                    client.pushProgress(chapter.mangaId, chapter.key, page, finished)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // It stays in Harbor, and the next page tells the server again.
                }
            }
        }
    }
}
