package app.harbor.android.data

import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Request
import java.io.IOException

/** Optional multilingual Tiny model, downloaded only when the user presses Download model. */
object WhisperModel : SpeechModel(77_691_713L,
    "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21", "ggml-tiny.bin",
    listOf("https://harborcommunity.site/models/ggml-tiny.bin",
        "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.bin"))

/** Silero uses the existing whisper.cpp runtime, including on 32-bit TVs. */
object SileroModel : SpeechModel(885_098L,
    "29940d98d42b91fbd05ce489f3ecf7c72f0a42f027e4875919a28fb4c04ea2cf", "ggml-silero-v5.1.2.bin",
    listOf("https://huggingface.co/ggml-org/whisper-vad/resolve/e5614ed76a5dd4b03fad5068c89efcd2617a9d1e/ggml-silero-v5.1.2.bin"))

open class SpeechModel(val BYTES: Long, val SHA256: String, private val filename: String, private val urls: List<String>) {
    data class State(val installed: Boolean = false, val received: Long = 0, val downloading: Boolean = false,
        val inUse: Boolean = false, val error: String? = null)
    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundFailures)
    private var destination: File? = null
    private var job: Job? = null

    @Synchronized fun init(context: Context) {
        if (destination != null) return
        // Model weights are replaceable and would exceed Android's app-backup quota.
        destination = File(context.applicationContext.noBackupFilesDir, "asr/$filename")
        val stale = destination?.parentFile?.listFiles()?.filter { it.name.startsWith("${filename.substringBeforeLast('.')}.") && it.name.endsWith(".part") }.orEmpty()
        scope.launch { stale.forEach { it.delete() } }
        _state.value = State(installed = destination?.let { it.isFile && it.length() == BYTES } == true)
    }
    @Synchronized fun acquire(): File? {
        if (_state.value.inUse) return null
        val file = destination?.takeIf { it.isFile && it.length() == BYTES }
        if (file == null) {
            _state.value = _state.value.copy(installed = false)
            return null
        }
        _state.value = _state.value.copy(inUse = true)
        return file
    }
    @Synchronized fun release() { _state.value = _state.value.copy(inUse = false) }
    @Synchronized fun remove() {
        if (_state.value.downloading || _state.value.inUse) return
        val removed = destination?.let { !it.exists() || it.delete() } ?: true
        _state.value = _state.value.copy(installed = !removed, received = 0,
            error = if (removed) null else "Couldn't remove the model. Try again.")
    }
    @Synchronized fun cancelDownload() { job?.cancel() }

    @Synchronized fun download(context: Context) {
        init(context)
        if (job?.isCompleted == false || _state.value.installed) return
        val dest = destination ?: return
        _state.value = _state.value.copy(downloading = true, received = 0, error = null)
        val download = scope.launch(start = CoroutineStart.LAZY) {
            val owner = coroutineContext.job
            val part = File(dest.parentFile, "${filename.substringBeforeLast('.')}.${System.nanoTime()}.part")
            var error: String? = null
            try {
                requireModelSpace(dest.parentFile!!, BYTES)
                var failure: IOException? = null
                for (url in urls) {
                    owner.ensureActive()
                    try {
                        val digest = MessageDigest.getInstance("SHA-256")
                        val checksum = object : ModelChecksum {
                            override fun update(bytes: ByteArray, length: Int) = digest.update(bytes, 0, length)

                            override fun matches() = digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) } == SHA256
                        }
                        downloadModelFile(url, part, BYTES, checksum) { received ->
                            synchronized(this@SpeechModel) {
                                if (owner.isActive) _state.value = _state.value.copy(received = received)
                            }
                        }
                        failure = null
                        break
                    } catch (e: IOException) {
                        failure = e
                        part.delete()
                    }
                }
                failure?.let { throw it }
                synchronized(this@SpeechModel) {
                    owner.ensureActive()
                    if (!part.renameTo(dest)) throw ModelDownloadFailure("Couldn't save the speech model.")
                    _state.value = State(installed = true, received = BYTES)
                }
            } catch (e: IOException) {
                error = when {
                    e is ModelDownloadFailure -> e.message
                    dest.parentFile?.usableSpace?.let { it < MODEL_STORAGE_MARGIN } == true -> "Not enough storage for the speech model."
                    else -> "Couldn't download the speech model. Check your connection and try again."
                }
            } finally {
                part.delete()
                synchronized(this@SpeechModel) {
                    if (_state.value.downloading) {
                        _state.value = State(error = error.takeIf { owner.isActive })
                    }
                }
            }
        }
        job = download
        download.invokeOnCompletion {
            synchronized(this) {
                if (job == download && _state.value.downloading) _state.value = State()
            }
        }
        download.start()
    }

    fun size(bytes: Long = BYTES) = String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
}

internal class ModelDownloadFailure(message: String) : IOException(message)

internal const val MODEL_STORAGE_MARGIN = 10_000_000L

internal interface ModelChecksum {
    fun update(bytes: ByteArray, length: Int)
    fun matches(): Boolean
}

internal suspend fun downloadModelFile(
    url: String, part: File, bytes: Long, checksum: ModelChecksum, progress: (Long) -> Unit,
) {
    val job = currentCoroutineContext().job
    val request = Request.Builder().url(url).header("User-Agent", Net.USER_AGENT).build()
    val call = Net.client.newCall(request)
    call.timeout().timeout(10, java.util.concurrent.TimeUnit.MINUTES)
    with(Net) {
        call.await { response ->
            job.ensureActive()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty download")
            val length = body.contentLength()
            if (length >= 0 && length != bytes) throw ModelDownloadFailure("Incorrect model download size.")
            try {
                var received = 0L
                var reported = 0L
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            job.ensureActive()
                            val size = input.read(buffer)
                            if (size < 0) break
                            job.ensureActive()
                            received += size
                            if (received > bytes) throw ModelDownloadFailure("Incorrect model download size.")
                            output.write(buffer, 0, size)
                            checksum.update(buffer, size)
                            if (received - reported >= 256 * 1024 || received == bytes) {
                                progress(received)
                                reported = received
                            }
                        }
                        if (received != bytes || !checksum.matches()) throw ModelDownloadFailure("Model checksum verification failed.")
                        output.fd.sync()
                    }
                }
            } finally {
                if (!job.isActive) part.delete()
            }
        }
    }
}

internal fun requireModelSpace(directory: File, bytes: Long) {
    if (!directory.isDirectory && !directory.mkdirs()) throw ModelDownloadFailure("Couldn't create the speech model folder.")
    if (directory.usableSpace < bytes + MODEL_STORAGE_MARGIN) throw ModelDownloadFailure("Not enough storage for the speech model.")
}
