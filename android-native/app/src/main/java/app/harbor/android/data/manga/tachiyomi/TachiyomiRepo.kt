// Native Tachiyomi / Mihon extension repository manager: Mihon 0.20's repo format (repo.json and
// index.json, APKs on any host) and the older index.min.json lists.
// Replaces PC src/views/manga/manga-sources-panel/suwayomi/extension-repos.tsx + extensions-manager.tsx.
package app.harbor.android.data.manga.tachiyomi

import android.content.Context
import app.harbor.android.data.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

@Serializable
data class TachiyomiRepoConfig(
    val url: String,
    val name: String = "",
)

@Serializable
data class TachiyomiRepoSourceEntry(
    val name: String = "",
    val lang: String = "",
    val id: String = "",
    val baseUrl: String = "",
)

@Serializable
data class TachiyomiRepoExtension(
    val name: String,
    val pkg: String,
    val apk: String,
    val lang: String = "all",
    val code: Long = 0,
    val version: String = "1.0",
    val nsfw: Int = 0,
    val sources: List<TachiyomiRepoSourceEntry> = emptyList(),
    /** Mihon 0.20's format: the APK's and icon's full addresses (the old one builds them from [apk]). */
    val apkUrl: String? = null,
    val iconUrl: String? = null,
)

/** One repository's extensions, and its own name when it gives one. */
private class RepoIndex(val name: String?, val signer: String?, val extensions: List<TachiyomiRepoExtension>)

@Serializable
data class AvailableTachiyomiExtension(
    val ext: TachiyomiRepoExtension,
    val repoBaseUrl: String,
    val apkUrl: String,
    val iconUrl: String,
    /** SHA-256 of the key its store signs with, when the store says. */
    val signer: String? = null,
)

object TachiyomiRepoManager {
    private const val FILE_NAME = "tachiyomi_repos.json"
    private lateinit var storeFile: File
    private lateinit var app: Context
    /** The stores' lists as last read: shown at once, and all there is while a store can't be reached. */
    private lateinit var listFile: File
    private val refreshing = kotlinx.coroutines.sync.Mutex()

    private val _repos = MutableStateFlow<List<TachiyomiRepoConfig>>(emptyList())
    val repos: StateFlow<List<TachiyomiRepoConfig>> = _repos.asStateFlow()

    private val _available = MutableStateFlow<List<AvailableTachiyomiExtension>>(emptyList())
    val available: StateFlow<List<AvailableTachiyomiExtension>> = _available.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /** The stores that couldn't be read last time, by name. */
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun init(context: Context) {
        app = context.applicationContext
        storeFile = File(context.filesDir, FILE_NAME)
        listFile = File(context.filesDir, "tachiyomi_extensions.json")
        _repos.value = loadSaved()
    }

    private fun loadSaved(): List<TachiyomiRepoConfig> = runCatching {
        if (!storeFile.exists()) emptyList()
        else Net.json.decodeFromString(ListSerializer(TachiyomiRepoConfig.serializer()), storeFile.readText())
    }.getOrDefault(emptyList())

    private fun save(list: List<TachiyomiRepoConfig>) {
        runCatching {
            storeFile.writeText(Net.json.encodeToString(ListSerializer(TachiyomiRepoConfig.serializer()), list))
        }
    }

    fun normalizeIndexUrl(raw: String): String {
        val trimmed = raw.trim()
        return when {
            // Mihon 0.20's links name repo.json or index.json; the folder is what's kept.
            trimmed.endsWith("/repo.json", ignoreCase = true) -> trimmed.dropLast("repo.json".length) + "index.min.json"
            trimmed.endsWith("/index.min.json", ignoreCase = true) -> trimmed
            trimmed.endsWith("/index.json", ignoreCase = true) -> trimmed
            // Newer repos link their binary index (index.pb) or another file in the folder: the same
            // folder has index.min.json, so use that.
            Regex("""/(index|repo)\.[A-Za-z.]+$""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed) ->
                trimmed.substringBeforeLast('/') + "/index.min.json"
            trimmed.endsWith("/") -> "${trimmed}index.min.json"
            else -> "$trimmed/index.min.json"
        }
    }

    private fun repoBaseUrl(indexUrl: String): String =
        indexUrl.substringBeforeLast('/')

    suspend fun addRepo(rawUrl: String): Result<TachiyomiRepoConfig> = withContext(Dispatchers.IO) {
        runCatching {
            val url = normalizeIndexUrl(rawUrl)
            require(url.startsWith("https://") || url.startsWith("http://")) {
                "Repository URL must start with http:// or https://"
            }
            // Validate by fetching the index.
            val index = fetchIndex(url)
            require(index.extensions.isNotEmpty()) { "Repository index has no extensions." }
            val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty().removePrefix("www.")
            val repo = TachiyomiRepoConfig(url = url, name = index.name?.takeIf { it.isNotBlank() } ?: host.ifBlank { url })
            val updated = (_repos.value.filterNot { it.url == url } + repo)
            _repos.value = updated
            save(updated)
            refreshAvailable()
            repo
        }
    }

    suspend fun removeRepo(url: String) = withContext(Dispatchers.IO) {
        val updated = _repos.value.filterNot { it.url == url }
        _repos.value = updated
        save(updated)
        refreshAvailable()
    }

    /**
     * A repository's extensions. Mihon 0.20 repos (keiyoushi and others) list only two "update your
     * app" placeholders in index.min.json; their real list is index.json (the JSON twin of repo.json's
     * index_v2), with each APK's own address. Older repos keep the plain list.
     */
    private suspend fun fetchIndex(indexUrl: String): RepoIndex {
        val base = repoBaseUrl(indexUrl)
        runCatching { parseV2(Net.get("$base/index.json", maxBytes = 32L * 1024 * 1024)) }.getOrNull()
            ?.takeIf { it.extensions.isNotEmpty() }?.let { return it }
        // Some publish only its binary twin.
        try {
            RepoIndexFile.read(Net.bytes("$base/index.pb", 16L * 1024 * 1024))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }?.let { file -> file.extensions.filterNot { it.pkg in PLACEHOLDERS }.takeIf { it.isNotEmpty() }?.let { return RepoIndex(file.name, ExtensionSigner.plain(file.signingKey), it) } }
        val body = Net.get(indexUrl, maxBytes = 16L * 1024 * 1024)
        val list = Net.json.decodeFromString(ListSerializer(TachiyomiRepoExtension.serializer()), body)
            .filterNot { it.pkg in PLACEHOLDERS }
        val meta = runCatching {
            val root = Net.json.parseToJsonElement(Net.get("$base/repo.json", maxBytes = 1024 * 1024)) as? kotlinx.serialization.json.JsonObject
            root?.get("meta") as? kotlinx.serialization.json.JsonObject
        }.getOrNull()
        fun said(key: String) = (meta?.get(key) as? kotlinx.serialization.json.JsonPrimitive)?.content
        return RepoIndex(said("name"), ExtensionSigner.plain(said("signingKeyFingerprint")), list)
    }

    /** The "update your app" entries a Mihon 0.20 repo shows older apps; never real extensions. */
    private val PLACEHOLDERS = setOf("eu.kanade.tachiyomi.extension.all.keiyoushi", "eu.kanade.tachiyomi.extension.all.mihon")

    /** The language is in the package name (eu.kanade.tachiyomi.extension.<lang>.<name>), as Mihon shows it. */
    internal fun languageOf(pkg: String, sources: List<TachiyomiRepoSourceEntry>): String =
        pkg.removePrefix("eu.kanade.tachiyomi.extension.").substringBefore('.').takeIf { it.isNotBlank() && it != pkg }
            ?: sources.map { it.lang }.distinct().singleOrNull() ?: "all"

    private fun parseV2(body: String): RepoIndex? {
        val root = Net.json.parseToJsonElement(body) as? kotlinx.serialization.json.JsonObject ?: return null
        fun kotlinx.serialization.json.JsonElement?.obj() = this as? kotlinx.serialization.json.JsonObject
        fun kotlinx.serialization.json.JsonObject.str(key: String) = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.content
        val list = (root["extensionList"].obj()?.get("extensions") as? kotlinx.serialization.json.JsonArray) ?: return null
        val extensions = list.mapNotNull { el ->
            val e = el.obj() ?: return@mapNotNull null
            val pkg = e.str("packageName") ?: return@mapNotNull null
            val res = e["resources"].obj()
            val apkUrl = res?.str("apkUrl") ?: return@mapNotNull null
            val sources = (e["sources"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { s ->
                s.obj()?.let { TachiyomiRepoSourceEntry(it.str("name").orEmpty(), it.str("language").orEmpty(), it.str("id").orEmpty(), it.str("homeUrl").orEmpty()) }
            }
            TachiyomiRepoExtension(
                name = e.str("name") ?: pkg,
                pkg = pkg,
                apk = apkUrl.substringAfterLast('/'),
                lang = languageOf(pkg, sources),
                code = e.str("versionCode")?.toLongOrNull() ?: 0,
                version = e.str("versionName") ?: "1.0",
                nsfw = if (e.str("contentWarning") == "CONTENT_WARNING_NSFW" || e.str("contentWarning") == "CONTENT_WARNING_ADULT") 1 else 0,
                sources = sources,
                apkUrl = apkUrl,
                iconUrl = res.str("iconUrl"),
            )
        }.filterNot { it.pkg in PLACEHOLDERS }
        return RepoIndex(root.str("name"), ExtensionSigner.plain(root.str("signingKey")), extensions)
    }

    /** The saved lists at once, then the stores' own when those are older than [maxAgeMs]. */
    suspend fun refreshIfOld(maxAgeMs: Long) = withContext(Dispatchers.IO) {
        if (_available.value.isEmpty() && _repos.value.isNotEmpty()) runCatching {
            val saved = Net.json.decodeFromString(ListSerializer(AvailableTachiyomiExtension.serializer()), listFile.readText())
            val bases = _repos.value.map { repoBaseUrl(it.url) }.toSet()
            if (_available.value.isEmpty()) _available.value = saved.filter { it.repoBaseUrl in bases }
        }
        if (_available.value.isEmpty() || System.currentTimeMillis() - listFile.lastModified() !in 0 until maxAgeMs) refreshAvailable()
    }

    suspend fun refreshAvailable() = withContext(Dispatchers.IO) { refreshing.withLock { readStores() } }

    private suspend fun readStores() {
        val list = _repos.value
        if (list.isEmpty()) {
            _available.value = emptyList()
            _error.value = null
            listFile.delete()
            return
        }
        _loading.value = true
        _error.value = null
        try {
            val known = _available.value.groupBy { it.repoBaseUrl }
            val missed = java.util.Collections.synchronizedList(mutableListOf<String>())
            val read = coroutineScope {
                list.map { repo ->
                    async {
                        val base = repoBaseUrl(repo.url)
                        runCatching {
                            val index = fetchIndex(repo.url)
                            index.extensions.map { ext ->
                                val apkUrl = ext.apkUrl ?: if (ext.apk.startsWith("http")) ext.apk else "$base/apk/${ext.apk}"
                                AvailableTachiyomiExtension(ext, base, apkUrl, ext.iconUrl ?: "$base/icon/${ext.pkg}.png", index.signer)
                            }
                        }.getOrElse {
                            if (it is kotlinx.coroutines.CancellationException) throw it
                            missed += repo.name.ifBlank { base }
                            known[base].orEmpty()
                        }
                    }
                }.awaitAll()
            }
            val next = newestOf(read) { ExtensionSigner.ofInstalled(app, it) }
            _available.value = next
            if (missed.isNotEmpty()) _error.value = missed.joinToString(", ")
            else runCatching { listFile.writeText(Net.json.encodeToString(ListSerializer(AvailableTachiyomiExtension.serializer()), next)) }
        } finally {
            _loading.value = false
        }
    }

    /**
     * One entry per extension: the newest version among the stores, the first store's when they're equal.
     * One that is installed comes from the store that signed it, if that is among them: only its updates install.
     */
    internal fun newestOf(
        stores: List<List<AvailableTachiyomiExtension>>,
        installedSigner: (String) -> String? = { null },
    ): List<AvailableTachiyomiExtension> {
        val out = LinkedHashMap<String, AvailableTachiyomiExtension>()
        val signers = HashMap<String, String?>()
        for (item in stores.flatten()) {
            val existing = out[item.ext.pkg]
            if (existing == null) {
                out[item.ext.pkg] = item
                continue
            }
            val installed = signers.getOrPut(item.ext.pkg) { installedSigner(item.ext.pkg) }
            val fits = installed != null && item.signer == installed
            val existingFits = installed != null && existing.signer == installed
            if (if (fits == existingFits) item.ext.code > existing.ext.code else fits) out[item.ext.pkg] = item
        }
        return out.values.sortedBy { it.ext.name.lowercase() }
    }
}
