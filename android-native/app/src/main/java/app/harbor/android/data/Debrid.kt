package app.harbor.android.data

import android.net.Uri
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.MultipartBody
import okhttp3.Request

/** Harbor's five debrid services (settings/streaming-sources-panel/debrid-tab.tsx), in its order. */
enum class DebridService(val label: String, val tokenPage: String) {
    RealDebrid("Real-Debrid", "https://real-debrid.com/apitoken"),
    TorBox("TorBox", "https://torbox.app/settings"),
    AllDebrid("AllDebrid", "https://alldebrid.com/apikeys/"),
    Premiumize("Premiumize", "https://www.premiumize.me/account"),
    DebridLink("Debrid-Link", "https://debrid-link.com/webapp/apikey"),
}

data class DebridAccount(val service: DebridService, val apiKey: String)

/**
 * Turns a torrent stream into a direct HTTPS link through the user's debrid account.
 * Only files the service already has cached play; anything else is removed again
 * so it doesn't fill the account's download slots.
 */
object Debrid {
    private val libraryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundFailures)
    private val listings = DebridLibraryCache(libraryScope, ::fetchLibrary)
    private val libraryDetails = DebridLibraryCache(libraryScope, { key: Pair<DebridAccount, LibraryEntry> -> fetchLibraryFiles(key.first, key.second) })

    internal suspend fun listLibrary(account: DebridAccount): List<LibraryEntry> =
        listings.get(account)

    internal suspend fun libraryFiles(account: DebridAccount, entry: LibraryEntry): LibraryEntry = libraryDetails.get(account to entry)

    private suspend fun pmGet(account: DebridAccount, path: String): JsonObject = pmCall(
        Request.Builder().url(PM + path).header("Authorization", "Bearer ${account.apiKey}").build(),
    )

    private suspend fun dlLibrary(account: DebridAccount): List<JsonObject> {
        val all = mutableListOf<JsonObject>()
        for (page in 0 until 5) {
            val body = Net.json.parseToJsonElement(Net.call(dlRequest(account, "/seedbox/list?perPage=50&page=$page").build())).jsonObject
            if (body["success"]?.jsonPrimitive?.booleanOrNull != true) error("Debrid-Link library unavailable")
            val rows = body["value"].arrayOrNull.orEmpty().map { it.jsonObject }
            all += rows
            if (rows.size < 50) break
        }
        return all
    }

    private suspend fun fetchLibrary(account: DebridAccount): List<LibraryEntry> = when (account.service) {
        DebridService.TorBox -> TorboxCloud.list(account.apiKey, refresh = true).map { item ->
            LibraryEntry(item.id.toString(), item.name, item.files.map { LibraryFile(it.id.toString(), it.name, it.size) }, item.hash, item.kind.path)
        }
        DebridService.RealDebrid -> {
            val entries = mutableListOf<LibraryEntry>()
            for (page in 1..5) {
                val rows = Net.json.parseToJsonElement(Net.call(rdRequest(account, "/torrents?limit=100&page=$page").build())).jsonArray
                entries += parseRdLibrary(rows)
                if (rows.size < 100) break
            }
            entries
        }
        DebridService.AllDebrid -> parseAdLibrary(adPost(account, "/v4.1/magnet/status", emptyMap()))
        // Transfer summaries have no hash. The cloud file API also covers manually uploaded files.
        DebridService.Premiumize -> parsePmLibrary(pmGet(account, "/item/listall"))
        DebridService.DebridLink -> parseDlLibrary(dlLibrary(account))
    }

    internal fun parseRdLibrary(rows: JsonArray): List<LibraryEntry> = rows.map { it.jsonObject }
        .filter { it.string("status") == "downloaded" }.mapNotNull { item ->
            item.string("id")?.let { LibraryEntry(it, item.string("filename").orEmpty(), hash = item.string("hash")) }
        }

    internal fun parseAdLibrary(data: JsonObject): List<LibraryEntry> = data["magnets"].arrayOrNull.orEmpty()
        .map { it.jsonObject }.filter { it["statusCode"]?.jsonPrimitive?.intOrNull == 4 }.mapNotNull { item ->
            item.string("id")?.let { LibraryEntry(it, item.string("filename") ?: item.string("filename_original").orEmpty(), hash = item.string("hash")) }
        }

    internal fun parsePmLibrary(data: JsonObject): List<LibraryEntry> = data["files"].arrayOrNull.orEmpty().map { it.jsonObject }
        .groupBy { it.string("path").orEmpty().substringBeforeLast('/', "") }.flatMap { (folder, files) ->
            val parsed = files.mapNotNull { item -> item.string("id")?.let {
                LibraryFile(it, item.string("name").orEmpty(), item["size"]?.jsonPrimitive?.longOrNull ?: 0)
            } }
            if (folder.isNotBlank()) listOf(LibraryEntry(folder, folder.replace('/', ' '), parsed))
            else parsed.map { LibraryEntry(it.id, it.name, listOf(it)) }
        }

    internal fun parseDlLibrary(rows: List<JsonObject>): List<LibraryEntry> = rows.filter {
        it["status"]?.jsonPrimitive?.intOrNull == 6 || it["downloadPercent"]?.jsonPrimitive?.doubleOrNull == 100.0
    }.mapNotNull { item -> item.string("id")?.let { id ->
        LibraryEntry(id, item.string("name").orEmpty(), item["files"].arrayOrNull.orEmpty().mapIndexed { index, f ->
            val file = f.jsonObject
            LibraryFile(file.string("id") ?: index.toString(), file.string("name").orEmpty(), file["size"]?.jsonPrimitive?.longOrNull ?: 0, stableId = file.string("id") != null)
        }, item.string("hashString"))
    } }

    private suspend fun fetchLibraryFiles(account: DebridAccount, entry: LibraryEntry): LibraryEntry = when (account.service) {
        DebridService.RealDebrid -> {
            val info = rdGet(account, "/torrents/info/${Uri.encode(entry.id)}")
            if (info.string("status") != "downloaded") error("Library download is no longer ready")
            entry.copy(files = info["files"].arrayOrNull.orEmpty().map { it.jsonObject }
                .filter { it["selected"]?.jsonPrimitive?.intOrNull == 1 }.mapNotNull { file -> file.string("id")?.let {
                    LibraryFile(it, file.string("path").orEmpty().trimStart('/'), file["bytes"]?.jsonPrimitive?.longOrNull ?: 0)
                } })
        }
        DebridService.AllDebrid -> entry.copy(files = adLibraryFiles(account, entry.id).map { it.first })
        else -> entry
    }

    private suspend fun adLibraryFiles(account: DebridAccount, id: String): List<Pair<LibraryFile, String>> {
        val tree = adPost(account, "/v4/magnet/files", mapOf("id[]" to id))["magnets"].arrayOrNull?.firstOrNull().objectOrNull?.get("files")
        return flattenLibraryFiles(tree)
    }

    internal fun flattenLibraryFiles(tree: kotlinx.serialization.json.JsonElement?): List<Pair<LibraryFile, String>> {
        val flat = mutableListOf<Pair<LibraryFile, String>>()
        fun walk(node: kotlinx.serialization.json.JsonElement?, path: String) {
            node.arrayOrNull.orEmpty().forEach { child ->
                val file = child.objectOrNull ?: return@forEach
                val name = path + file.string("n").orEmpty()
                val link = file.string("l")
                if (link != null) flat += LibraryFile(flat.size.toString(), name, file["s"]?.jsonPrimitive?.longOrNull ?: 0, stableId = false) to link
                else walk(file["e"], "$name/")
            }
        }
        walk(tree, "")
        return flat
    }

    /** Resolve an existing cloud file without adding, selecting or deleting account downloads. */
    suspend fun resolveLibrary(account: DebridAccount, stream: Stream, selection: StreamSelection = StreamSelection()): ResolvedFile {
        val ref = stream.library ?: error("Not a library source")
        require(account.service == ref.service) { "This source needs ${ref.service.label}." }
        val entry = fetchLibrary(account).firstOrNull { it.id == ref.itemId && it.kind == ref.kind }
            ?: throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
        val listing = fetchLibraryFiles(account, entry)
        val wanted = selection.file ?: stream.fileIdentity ?: FileIdentity(stream.infoHash, ref.service,
            ref.fileId.takeIf { listing.files.any { f -> f.id == ref.fileId && f.stableId } }, stream.behaviorHints?.filename)
        val file = listing.files.filter { FileSelection.compare(wanted,
            FileIdentity(listing.hash, ref.service, it.id.takeIf { _ -> it.stableId }, it.name, it.size), listing.files.map { f -> f.name }) == IdentityMatch.Match }.singleOrNull()
            ?: throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
        if (!FileSelection.video(file.name)) throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
        if (selection.series) {
            val selected = FileSelection.pick(listing.files.map { SelectionFile(it.id.takeIf { _ -> it.stableId }, it.name, it.size) },
                listing.files.indexOf(file), file.name, selection, account.service, listing.hash)
            if (selected.path != file.name) throw ResolveFailure("episode-unconfirmed", AttemptStage.Select)
        }
        val identity = FileIdentity(listing.hash, ref.service, file.id.takeIf { file.stableId }, file.name, file.size.takeIf { it > 0 })
        val name = file.name
        fun confirm(id: String?, path: String?, size: Long?, hash: String? = identity.infoHash) {
            val actual = FileIdentity(hash, account.service, id, path, size)
            if (FileSelection.compare(identity, actual, listing.files.map { it.name }) != IdentityMatch.Match) {
                throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
            }
        }
        val url = linkRequest { when (account.service) {
            DebridService.TorBox -> {
                val kind = TorboxCloud.Kind.entries.firstOrNull { it.path == ref.kind } ?: error("Unknown TorBox library kind")
                val item = TorboxCloud.list(account.apiKey).firstOrNull { it.kind == kind && it.id.toString() == ref.itemId }
                    ?: throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
                val file = item.files.singleOrNull { it.id.toString() == ref.fileId && it.name == name }
                    ?: throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
                confirm(file.id.toString(), file.name, file.size, item.hash)
                TorboxCloud.link(account.apiKey, item, file)
            }
            DebridService.RealDebrid -> {
                val info = rdGet(account, "/torrents/info/${Uri.encode(ref.itemId)}")
                if (info.string("status") != "downloaded") error("Library download is no longer ready")
                val selected = info["files"].arrayOrNull.orEmpty().map { it.jsonObject }.filter { it["selected"]?.jsonPrimitive?.intOrNull == 1 }
                val index = selected.indexOfFirst { it.string("id") == ref.fileId && it.string("path")?.trimStart('/') == name }
                val actual = selected.getOrNull(index) ?: throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
                confirm(actual.string("id"), actual.string("path"), actual["bytes"]?.jsonPrimitive?.longOrNull, info.string("hash"))
                val link = info["links"].arrayOrNull?.getOrNull(index)?.jsonPrimitive?.contentOrNull ?: throw ResolveFailure("link-failure", AttemptStage.Link)
                Net.json.parseToJsonElement(rdPost(account, "/unrestrict/link", mapOf("link" to link))).jsonObject.string("download")
            }
            DebridService.AllDebrid -> {
                val file = adLibraryFiles(account, ref.itemId).singleOrNull { it.first.name == name }
                    ?: throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
                confirm(null, file.first.name, file.first.size)
                adGet(account, "/v4/link/unlock?link=${Uri.encode(file.second)}").string("link")
            }
            DebridService.Premiumize -> {
                val file = pmGet(account, "/item/details?id=${Uri.encode(ref.fileId)}")
                confirm(file.string("id"), file.string("name"), file["size"]?.jsonPrimitive?.longOrNull)
                file.string("link")
            }
            DebridService.DebridLink -> {
                val item = dlLibrary(account).firstOrNull { it.string("id") == ref.itemId }
                    ?: throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
                val file = item["files"].arrayOrNull.orEmpty().map { it.jsonObject }.singleOrNull { it.string("name") == name }
                    ?: throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
                if ((file["downloadPercent"]?.jsonPrimitive?.doubleOrNull ?: item["downloadPercent"]?.jsonPrimitive?.doubleOrNull ?: 0.0) < 100 && item["status"]?.jsonPrimitive?.intOrNull != 6) error("Library download is no longer ready")
                confirm(file.string("id"), file.string("name"), file["size"]?.jsonPrimitive?.longOrNull, item.string("hashString"))
                file.string("downloadUrl")
            }
        }
        }
        val playable = url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: throw ResolveFailure("link-failure", AttemptStage.Link)
        return ResolvedFile(playable, identity)
    }

    class NotCached(service: DebridService) :
        Exception("Not cached on ${service.label}. Pick a source marked Cached.")


    /** Checks the key and returns the account's name, for Settings. */
    suspend fun verify(account: DebridAccount): String = when (account.service) {
        DebridService.RealDebrid -> {
            val user = rdGet(account, "/user")
            user.string("username") ?: user.string("email") ?: "Signed in"
        }
        DebridService.TorBox -> {
            val data = tbGet(account, "/user/me")["data"].objectOrNull
            data?.string("email") ?: "Signed in"
        }
        DebridService.AllDebrid -> {
            val data = adGet(account, "/v4/user")
            data["user"].objectOrNull?.string("username") ?: "Signed in"
        }
        DebridService.Premiumize -> {
            val info = pmCall(Request.Builder().url("$PM/account/info?apikey=${Uri.encode(account.apiKey)}").build())
            info.string("customer_id") ?: "Signed in"
        }
        DebridService.DebridLink -> {
            val value = dlCall(dlRequest(account, "/account/infos").build())
            value.string("pseudo") ?: value.string("email") ?: "Signed in"
        }
    }

    suspend fun resolve(account: DebridAccount, stream: Stream, selection: StreamSelection = StreamSelection()): ResolvedFile {
        val hash = stream.infoHash ?: error("Not a torrent")
        return when (account.service) {
            DebridService.RealDebrid -> realDebrid(account, hash.lowercase(), stream, selection)
            DebridService.TorBox -> torBox(account, hash.lowercase(), stream, selection)
            DebridService.AllDebrid -> allDebrid(account, hash.lowercase(), stream, selection)
            DebridService.Premiumize -> premiumize(account, hash.lowercase(), stream, selection)
            DebridService.DebridLink -> debridLink(account, hash.lowercase(), stream, selection)
        }
    }

    private fun magnet(hash: String, stream: Stream): String {
        val trackers = stream.sources.orEmpty().filter { it.startsWith("tracker:") }.take(10)
            .joinToString("") { "&tr=" + Uri.encode(it.removePrefix("tracker:")) }
        return "magnet:?xt=urn:btih:$hash$trackers"
    }

    private data class TorrentFile(val id: Int, val path: String, val bytes: Long, val providerId: String? = id.toString())

    // Mirrors PC src/lib/streams/episode-file.ts; provider indices are not portable.
    private fun pickFile(files: List<TorrentFile>, stream: Stream, account: DebridAccount, selection: StreamSelection, byIndex: (Int) -> TorrentFile?): TorrentFile {
        val index = stream.fileIdx?.let(byIndex)?.let { files.indexOf(it) }
        val chosen = FileSelection.pick(files.map { SelectionFile(it.providerId, it.path, it.bytes) }, index,
            stream.behaviorHints?.filename, selection, account.service, stream.infoHash)
        return files.first { it.providerId == chosen.id && it.path == chosen.path }
    }

    private fun selectedLink(url: String?, account: DebridAccount, hash: String, file: TorrentFile): ResolvedFile {
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) throw ResolveFailure("link-failure", AttemptStage.Link)
        return ResolvedFile(url, FileIdentity(hash, account.service, file.providerId, file.path, file.bytes.takeIf { it > 0 }))
    }

    private suspend fun <T> linkRequest(block: suspend () -> T): T = try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: ResolveFailure) {
        if (e.stage == AttemptStage.Provider) throw ResolveFailure("link-failure", AttemptStage.Link, e.code)
        throw e
    } catch (e: Exception) {
        throw ResolveFailure("link-failure", AttemptStage.Link, providerFailure(e).code)
    }

    // ---- Real-Debrid: https://api.real-debrid.com/ ----

    private const val RD = "https://api.real-debrid.com/rest/1.0"

    private fun rdRequest(account: DebridAccount, path: String) =
        Request.Builder().url(RD + path).header("Authorization", "Bearer ${account.apiKey}")

    private suspend fun rdGet(account: DebridAccount, path: String): JsonObject =
        Net.json.parseToJsonElement(Net.call(rdRequest(account, path).build())).jsonObject

    private suspend fun rdPost(account: DebridAccount, path: String, form: Map<String, String>): String {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        return Net.call(rdRequest(account, path).post(body).build())
    }

    private suspend fun realDebrid(account: DebridAccount, hash: String, stream: Stream, selection: StreamSelection): ResolvedFile {
        val added = Net.json.parseToJsonElement(rdPost(account, "/torrents/addMagnet", mapOf("magnet" to magnet(hash, stream))))
            .jsonObject
        val id = added.string("id") ?: error("Real-Debrid didn't accept the torrent")
        try {
            // Wait for the magnet to turn into a file list.
            var info = rdGet(account, "/torrents/info/$id")
            for (attempt in 0 until 20) {
                if (info.string("status") != "magnet_conversion") break
                delay(1_000)
                info = rdGet(account, "/torrents/info/$id")
            }
            verifyTorrentHash(hash, info.string("hash"))
            val files = info["files"].arrayOrNull.orEmpty().map { it.jsonObject }.map {
                TorrentFile(
                    id = it["id"]?.jsonPrimitive?.intOrNull ?: throw ResolveFailure("exact-file-unavailable", AttemptStage.Select),
                    path = it.string("path").orEmpty(),
                    bytes = it["bytes"]?.jsonPrimitive?.longOrNull ?: 0,
                )
            }
            // Real-Debrid numbers files from 1 in torrent order, so Stremio's fileIdx is id - 1.
            val file = pickFile(files, stream, account, selection) { idx -> files.firstOrNull { it.id == idx + 1 } }
            if (info.string("status") == "waiting_files_selection") {
                rdPost(account, "/torrents/selectFiles/$id", mapOf("files" to file.id.toString()))
            }
            // Cached torrents finish at once; give the status a few seconds to settle.
            for (attempt in 0 until 6) {
                info = rdGet(account, "/torrents/info/$id")
                if (info.string("status") == "downloaded") break
                delay(1_000)
            }
            if (info.string("status") != "downloaded") throw NotCached(DebridService.RealDebrid)
            verifyTorrentHash(hash, info.string("hash"))
            val links = info["links"].arrayOrNull.orEmpty().map { it.jsonPrimitive.contentOrNull }
            // Mirrors PC src/lib/debrid/realdebrid.ts: map the chosen selected entry, never the first link.
            val selected = info["files"].arrayOrNull.orEmpty().map { it.jsonObject }
                .filter { it["selected"]?.jsonPrimitive?.intOrNull == 1 }
            val position = selected.indexOfFirst { it["id"]?.jsonPrimitive?.intOrNull == file.id }
            val listed = selected.getOrNull(position)
            if (listed == null || listed.string("path") != file.path || listed["bytes"]?.jsonPrimitive?.longOrNull?.let { it != file.bytes } == true) {
                throw ResolveFailure("exact-file-unavailable", AttemptStage.Select)
            }
            return linkRequest {
                val link = links.getOrNull(position) ?: throw ResolveFailure("link-failure", AttemptStage.Link)
                val unrestricted = Net.json.parseToJsonElement(rdPost(account, "/unrestrict/link", mapOf("link" to link))).jsonObject
                selectedLink(unrestricted.string("download"), account, hash, file)
            }
        } catch (e: Exception) {
            // Anything that stops here (not cached, an error, leaving the page) leaves no torrent behind.
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                runCatching { Net.call(rdRequest(account, "/torrents/delete/$id").delete().build()) }
            }
            throw e
        }
    }

    // ---- TorBox: https://api.torbox.app/docs ----

    private const val TB = "https://api.torbox.app/v1/api"

    private fun tbRequest(account: DebridAccount, path: String) =
        Request.Builder().url(TB + path).header("Authorization", "Bearer ${account.apiKey}")

    private fun tbResponse(body: String): JsonObject {
        val result = Net.json.parseToJsonElement(body).jsonObject
        if (result["success"]?.jsonPrimitive?.booleanOrNull == false) providerApiFailure(result.string("error") ?: result.string("detail"))
        return result
    }

    private suspend fun tbGet(account: DebridAccount, path: String): JsonObject =
        tbResponse(Net.call(tbRequest(account, path).build()))

    /** TorBox torrent ids Harbor already added or found, per key and hash, so a replay doesn't add it again. */
    private val tbKnownIds = java.util.concurrent.ConcurrentHashMap<String, String>()

    private suspend fun torBox(account: DebridAccount, hash: String, stream: Stream, selection: StreamSelection): ResolvedFile {
        // PC torbox.ts playableUrl: reuse the torrent already in the account (known from an earlier play, or
        // finished in the library) instead of creating a new one on every play.
        val knownKey = account.apiKey + "|" + hash
        var torrentId: String? = null
        var torrent: JsonObject? = null
        val reusable = tbKnownIds[knownKey] ?: try {
            TorboxCloud.list(account.apiKey).firstOrNull { it.kind == TorboxCloud.Kind.Torrents && it.hash.equals(hash, ignoreCase = true) }?.id?.toString()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null // The library is only a shortcut; adding still works without it.
        }
        if (reusable != null) {
            val found = try {
                tbFinished(account, reusable, bailOnMissing = true)
            } catch (e: Net.HttpError) {
                // TorBox answers an id it no longer has (deleted on its site) with an error: add it again.
                // A rejected key, an expired plan or a rate limit is the account's, not this torrent's.
                if (e.code in setOf(401, 402, 403, 429)) throw e
                TbWait.Missing
            } catch (e: ResolveFailure) {
                if (e.code != "provider-failure") throw e
                TbWait.Missing
            }
            when (found) {
                is TbWait.Ready -> if (found.torrent.string("hash")?.equals(hash, ignoreCase = true) != false) {
                    torrent = found.torrent
                    torrentId = reusable
                } else tbKnownIds.remove(knownKey)
                TbWait.Missing -> tbKnownIds.remove(knownKey)
                // Still in the account, only not finished: adding it again wouldn't make it ready (PC).
                TbWait.NotReady -> throw NotCached(DebridService.TorBox)
            }
        }
        if (torrentId == null) {
            val cached = tbGet(account, "/torrents/checkcached?hash=$hash&format=list")["data"]
            if (cached !is JsonArray || cached.isEmpty()) throw NotCached(DebridService.TorBox)

            val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("magnet", magnet(hash, stream)).build()
            val created = tbResponse(Net.call(tbRequest(account, "/torrents/createtorrent").post(form).build()))
            val answer = created["data"].objectOrNull
            val createdId = answer?.get("torrent_id")?.jsonPrimitive?.contentOrNull
                // Queued (too many active downloads): it has no torrent id yet, so there's nothing to wait on.
                ?: if (answer?.get("queued_id")?.jsonPrimitive?.contentOrNull != null) throw NotCached(DebridService.TorBox)
                else error(created.string("detail") ?: "TorBox didn't accept the torrent")
            tbKnownIds[knownKey] = createdId
            torrentId = createdId
            torrent = (tbFinished(account, createdId, bailOnMissing = false) as? TbWait.Ready)?.torrent
        } else {
            tbKnownIds[knownKey] = torrentId
        }
        // Cached torrents finish in seconds; one still downloading after the wait isn't ready to stream.
        if (torrent == null) throw NotCached(DebridService.TorBox)
        val readyId = torrentId ?: throw NotCached(DebridService.TorBox)
        verifyTorrentHash(hash, torrent.string("hash"))
        val files = torrent["files"].arrayOrNull.orEmpty().map { it.jsonObject }.map {
            TorrentFile(
                id = it["id"]?.jsonPrimitive?.intOrNull ?: throw ResolveFailure("exact-file-unavailable", AttemptStage.Select),
                path = it.string("name") ?: it.string("short_name").orEmpty(),
                bytes = it["size"]?.jsonPrimitive?.longOrNull ?: 0,
            )
        }
        // TorBox's file ids aren't promised to follow torrent order, so the filename decides first.
        val file = pickFile(files, stream, account, selection) { idx -> files.getOrNull(idx) }
        return linkRequest {
            val link = tbGet(
                account,
                "/torrents/requestdl?token=${Uri.encode(account.apiKey)}&torrent_id=$readyId&file_id=${file.id}",
            )
            selectedLink(link["data"]?.jsonPrimitive?.contentOrNull, account, hash, file)
        }
    }

    /**
     * Mirrors PC torbox.ts finishResolve: waits up to 30 seconds for the torrent to be ready. Missing
     * (for a reused id) means TorBox no longer has it.
     */
    private suspend fun tbFinished(account: DebridAccount, torrentId: String, bailOnMissing: Boolean): TbWait {
        for (attempt in 0 until 30) {
            val current = tbGet(account, "/torrents/mylist?id=${Uri.encode(torrentId)}&bypass_cache=true")["data"] as? JsonObject
            if (current == null) {
                if (bailOnMissing && attempt >= 1) return TbWait.Missing
            } else {
                if (current["download_finished"]?.jsonPrimitive?.booleanOrNull == true ||
                    current["download_present"]?.jsonPrimitive?.booleanOrNull == true) return TbWait.Ready(current)
                val state = current.string("download_state")
                if (state == "error" || state == "stalled") return TbWait.NotReady
            }
            delay(1_000)
        }
        return TbWait.NotReady
    }

    private sealed interface TbWait {
        class Ready(val torrent: JsonObject) : TbWait
        data object Missing : TbWait
        data object NotReady : TbWait
    }

    // ---- AllDebrid: https://docs.alldebrid.com/ ----
    // Its cache check is gone (Harbor notes the same), so the magnet is added and given a few
    // seconds to turn Ready; anything slower counts as not cached and is removed again.

    private const val AD = "https://api.alldebrid.com"

    private fun adRequest(account: DebridAccount, pathAndQuery: String) =
        Request.Builder().url(AD + pathAndQuery + (if ('?' in pathAndQuery) "&" else "?") + "agent=harbor")
            .header("Authorization", "Bearer ${account.apiKey}")

    /** AllDebrid answers {status, data} or {status: "error", error: {message}}. */
    private suspend fun adGet(account: DebridAccount, pathAndQuery: String): JsonObject =
        adCall(adRequest(account, pathAndQuery).build())

    private suspend fun adPost(account: DebridAccount, path: String, form: Map<String, String>): JsonObject {
        val body = FormBody.Builder().apply { form.forEach { (key, value) -> add(key, value) } }.build()
        return adCall(adRequest(account, path).post(body).build())
    }

    private suspend fun adCall(request: Request): JsonObject {
        val body = Net.json.parseToJsonElement(Net.call(request)).jsonObject
        if (body.string("status") != "success") providerApiFailure(body["error"].objectOrNull?.string("code"))
        return body["data"].objectOrNull ?: JsonObject(emptyMap())
    }

    private suspend fun allDebrid(account: DebridAccount, hash: String, stream: Stream, selection: StreamSelection): ResolvedFile {
        val upload = adGet(account, "/v4/magnet/upload?magnets[]=${Uri.encode(magnet(hash, stream))}")
        val uploaded = upload["magnets"].arrayOrNull?.firstOrNull().objectOrNull
        uploaded?.get("error").objectOrNull?.let { providerApiFailure(it.string("code")) }
        val magnetId = uploaded?.get("id")?.jsonPrimitive?.contentOrNull
            ?: error("AllDebrid didn't accept the torrent")
        try {
            var ready = upload["magnets"].arrayOrNull?.firstOrNull().objectOrNull?.get("ready")?.jsonPrimitive?.booleanOrNull == true
            for (attempt in 0 until 6) {
                if (ready) break
                delay(1_000)
                val status = adGet(account, "/v4.1/magnet/status?id=$magnetId")["magnets"]
                val one = (status as? JsonObject) ?: (status as? JsonArray)?.firstOrNull().objectOrNull
                ready = one?.get("statusCode")?.jsonPrimitive?.intOrNull == 4
            }
            if (!ready) throw NotCached(DebridService.AllDebrid)
            // The files come as a tree: {n: name, s: size, l: link} or {n, e: [children]}.
            val tree = adGet(account, "/v4/magnet/files?id[]=$magnetId")["magnets"].arrayOrNull?.firstOrNull().objectOrNull?.get("files")
            val flat = mutableListOf<Pair<TorrentFile, String>>()
            fun walk(node: kotlinx.serialization.json.JsonElement?, path: String) {
                (node as? JsonArray)?.forEach { child ->
                    val o = child.jsonObject
                    val name = o.string("n").orEmpty()
                    val link = o.string("l")
                    if (link != null) flat += TorrentFile(flat.size, "$path$name", o["s"]?.jsonPrimitive?.longOrNull ?: 0, null) to link
                    else walk(o["e"], "$path$name/")
                }
            }
            walk(tree, "")
            val files = flat.map { it.first }
            val file = pickFile(files, stream, account, selection) { idx -> files.getOrNull(idx) }
            return linkRequest {
                val unlocked = adGet(account, "/v4/link/unlock?link=${Uri.encode(flat[file.id].second)}")
                selectedLink(unlocked.string("link"), account, hash, file)
            }
        } catch (e: Exception) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                runCatching { adGet(account, "/v4/magnet/delete?id=$magnetId") }
            }
            throw e
        }
    }

    // ---- Premiumize: https://www.premiumize.me/api ----
    // directdl answers straight from the cache, without queueing anything.

    private const val PM = "https://www.premiumize.me/api"

    private suspend fun pmCall(request: Request): JsonObject {
        val body = Net.json.parseToJsonElement(Net.call(request)).jsonObject
        if (body.string("status") != "success") providerApiFailure(body.string("message"))
        return body
    }

    private suspend fun premiumize(account: DebridAccount, hash: String, stream: Stream, selection: StreamSelection): ResolvedFile {
        val form = FormBody.Builder().add("apikey", account.apiKey).add("src", magnet(hash, stream)).build()
        val content = pmCall(Request.Builder().url("$PM/transfer/directdl").post(form).build())["content"].arrayOrNull.orEmpty().map { it.jsonObject }
        if (content.isEmpty()) throw NotCached(DebridService.Premiumize)
        val files = content.mapIndexed { i, o -> TorrentFile(i, o.string("path").orEmpty(), o["size"]?.jsonPrimitive?.longOrNull ?: 0, null) }
        val file = pickFile(files, stream, account, selection) { idx -> files.getOrNull(idx) }
        return selectedLink(content[file.id].string("link") ?: content[file.id].string("stream_link"), account, hash, file)
    }

    // ---- Debrid-Link: https://debrid-link.com/api_doc/v2 ----

    private const val DL = "https://debrid-link.com/api/v2"

    private fun dlRequest(account: DebridAccount, path: String) =
        Request.Builder().url(DL + path).header("Authorization", "Bearer ${account.apiKey}")

    /** Debrid-Link answers {success, value} or {success: false, error}. */
    private suspend fun dlCall(request: Request): JsonObject {
        val body = Net.json.parseToJsonElement(Net.call(request)).jsonObject
        if (body["success"]?.jsonPrimitive?.booleanOrNull != true) providerApiFailure(body.string("error"))
        return body["value"].objectOrNull ?: JsonObject(emptyMap())
    }

    /**
     * Done when the files are listed and the seedbox says it's finished, or every file is at 100 %
     * (Debrid-Link sends percentages as decimals, which an integer read turned into "not done").
     */
    internal fun dlComplete(item: JsonObject): Boolean {
        val files = item["files"].arrayOrNull.orEmpty().map { it.jsonObject }
        if (files.isEmpty()) return false
        return item["status"]?.jsonPrimitive?.intOrNull == 6 || item["downloadPercent"]?.jsonPrimitive?.doubleOrNull == 100.0 ||
            files.all { (it["downloadPercent"]?.jsonPrimitive?.doubleOrNull ?: 0.0) >= 100.0 }
    }

    private suspend fun debridLink(account: DebridAccount, hash: String, stream: Stream, selection: StreamSelection): ResolvedFile {
        val form = FormBody.Builder().add("url", magnet(hash, stream)).add("async", "true").build()
        val added = dlCall(dlRequest(account, "/seedbox/add").post(form).build())
        val id = added.string("id") ?: error("Debrid-Link didn't accept the torrent")
        verifyTorrentHash(hash, added.string("hashString"))
        // PC debridlink.ts: an async add answers before the files are listed, so ask for it again
        // (24 times, 0.8 seconds apart) until it's complete. Anything still downloading is removed again.
        var info: JsonObject? = added
        var ready = dlComplete(added)
        try {
            for (attempt in 0 until 24) {
                if (ready) break
                delay(800)
                val listed = Net.json.parseToJsonElement(Net.call(dlRequest(account, "/seedbox/list?ids=${Uri.encode(id)}").build())).jsonObject
                if (listed["success"]?.jsonPrimitive?.booleanOrNull != true) providerApiFailure(listed.string("error"))
                info = listed["value"].arrayOrNull?.firstOrNull().objectOrNull ?: listed["value"].objectOrNull ?: continue
                if (info["status"]?.jsonPrimitive?.intOrNull == 100) break
                ready = dlComplete(info)
            }
        } catch (e: Exception) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { runCatching { Net.call(dlRequest(account, "/seedbox/$id/remove").delete().build()) } }
            throw e
        }
        val raw = info?.get("files").arrayOrNull.orEmpty().map { it.jsonObject }
        if (!ready || raw.isEmpty()) {
            runCatching { Net.call(dlRequest(account, "/seedbox/$id/remove").delete().build()) }
            throw NotCached(DebridService.DebridLink)
        }
        val files = raw.mapIndexed { i, o -> TorrentFile(i, o.string("name").orEmpty(), o["size"]?.jsonPrimitive?.longOrNull ?: 0, o.string("id")) }
        val file = pickFile(files, stream, account, selection) { idx -> files.getOrNull(idx) }
        return selectedLink(raw[file.id].string("downloadUrl"), account, hash, file)
    }
}
