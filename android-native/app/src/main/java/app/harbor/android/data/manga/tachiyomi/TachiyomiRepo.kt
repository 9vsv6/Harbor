// Native Tachiyomi / Mihon extension repository manager (index.min.json).
// Replaces PC src/views/manga/manga-sources-panel/suwayomi/extension-repos.tsx + extensions-manager.tsx.
package app.harbor.android.data.manga.tachiyomi

import android.content.Context
import app.harbor.android.data.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
)

data class AvailableTachiyomiExtension(
    val ext: TachiyomiRepoExtension,
    val repoBaseUrl: String,
    val apkUrl: String,
    val iconUrl: String,
)

object TachiyomiRepoManager {
    private const val FILE_NAME = "tachiyomi_repos.json"
    private lateinit var storeFile: File

    private val _repos = MutableStateFlow<List<TachiyomiRepoConfig>>(emptyList())
    val repos: StateFlow<List<TachiyomiRepoConfig>> = _repos.asStateFlow()

    private val _available = MutableStateFlow<List<AvailableTachiyomiExtension>>(emptyList())
    val available: StateFlow<List<AvailableTachiyomiExtension>> = _available.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun init(context: Context) {
        storeFile = File(context.filesDir, FILE_NAME)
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
            trimmed.endsWith("/index.min.json", ignoreCase = true) -> trimmed
            trimmed.endsWith("/index.json", ignoreCase = true) -> trimmed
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
            val entries = fetchIndex(url)
            require(entries.isNotEmpty()) { "Repository index has no extensions." }
            val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty().removePrefix("www.")
            val repo = TachiyomiRepoConfig(url = url, name = host.ifBlank { url })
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

    private suspend fun fetchIndex(indexUrl: String): List<TachiyomiRepoExtension> {
        val body = Net.get(indexUrl, maxBytes = 16L * 1024 * 1024)
        return Net.json.decodeFromString(ListSerializer(TachiyomiRepoExtension.serializer()), body)
    }

    suspend fun refreshAvailable() = withContext(Dispatchers.IO) {
        val list = _repos.value
        if (list.isEmpty()) {
            _available.value = emptyList()
            _error.value = null
            return@withContext
        }
        _loading.value = true
        _error.value = null
        val out = LinkedHashMap<String, AvailableTachiyomiExtension>()
        var lastError: String? = null
        for (repo in list) {
            runCatching {
                val base = repoBaseUrl(repo.url)
                val entries = fetchIndex(repo.url)
                for (ext in entries) {
                    val apkUrl = if (ext.apk.startsWith("http")) ext.apk else "$base/apk/${ext.apk}"
                    val iconUrl = "$base/icon/${ext.pkg}.png"
                    val existing = out[ext.pkg]
                    if (existing == null || ext.code > existing.ext.code) {
                        out[ext.pkg] = AvailableTachiyomiExtension(ext, base, apkUrl, iconUrl)
                    }
                }
            }.onFailure { lastError = it.message ?: "Failed to fetch ${repo.name}" }
        }
        _available.value = out.values.sortedBy { it.ext.name.lowercase() }
        if (out.isEmpty() && lastError != null) _error.value = lastError
        _loading.value = false
    }
}
