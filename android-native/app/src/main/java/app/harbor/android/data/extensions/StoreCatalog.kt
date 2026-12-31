package app.harbor.android.data.extensions

import android.content.Context
import app.harbor.android.data.Net
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File

/**
 * What each store offers, by its address: read all at once, kept on the device so the list is there as the
 * page opens, and left as it was for a store that can't be reached.
 */
class StoreCatalog<T : Any>(private val path: String, item: KSerializer<T>, private val read: suspend (String) -> Result<T>) {
    private val serializer = MapSerializer(String.serializer(), item)
    private val lock = Mutex()
    private var file: File? = null

    private val _stores = MutableStateFlow<Map<String, T>>(emptyMap())
    val stores: StateFlow<Map<String, T>> = _stores.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /** The stores that couldn't be read last time. */
    private val _missed = MutableStateFlow<Set<String>>(emptySet())
    val missed: StateFlow<Set<String>> = _missed.asStateFlow()

    fun init(context: Context) { file = File(context.filesDir, path) }

    fun put(url: String, store: T) { _stores.update { it + (url to store) }; _missed.update { it - url } }

    fun remove(url: String) { _stores.update { it - url }; _missed.update { it - url } }

    /** The lists as last saved, without asking the stores. */
    suspend fun load(urls: List<String>) = withContext(Dispatchers.IO) { lock.withLock { readSaved(urls) } }

    private fun readSaved(urls: List<String>) {
        if (_stores.value.isEmpty()) runCatching { Net.json.decodeFromString(serializer, file!!.readText()) }.onSuccess { saved ->
            _stores.update { now -> saved.filterKeys { it in urls } + now }
        }
    }

    /** The saved lists first, then the stores' own when those are older than [maxAgeMs] or a store has none yet. */
    suspend fun refresh(urls: List<String>, maxAgeMs: Long = 0) = withContext(Dispatchers.IO) {
        if (urls.isEmpty()) return@withContext
        lock.withLock {
            readSaved(urls)
            val age = System.currentTimeMillis() - (file?.lastModified() ?: 0L)
            if (age in 0 until maxAgeMs && urls.all { it in _stores.value }) return@withLock
            _loading.value = true
            try {
                val answers = coroutineScope { urls.map { url -> async { url to read(url) } }.awaitAll() }
                answers.forEach { (_, answer) -> (answer.exceptionOrNull() as? CancellationException)?.let { throw it } }
                _stores.update { now -> now + answers.mapNotNull { (url, answer) -> answer.getOrNull()?.let { url to it } } }
                _missed.value = answers.filter { it.second.isFailure }.map { it.first }.toSet()
                if (_missed.value.isEmpty()) runCatching { file!!.apply { parentFile?.mkdirs() }.writeText(Net.json.encodeToString(serializer, _stores.value.filterKeys { it in urls })) }
            } finally {
                _loading.value = false
            }
        }
    }
}
