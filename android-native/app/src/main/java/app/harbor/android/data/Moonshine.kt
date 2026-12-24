package app.harbor.android.data

import ai.moonshine.voice.Transcriber
import ai.moonshine.voice.TranscriberOption
import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.util.Base64

/*
 * Moonshine speech recognition for subtitle Auto sync, as Harbor PC 1.0.4
 * (src/lib/subtitles/autosync/moonshine-models.ts and src-tauri/src/subsync/moonshine*): one
 * small "tiny streaming" model per language, with word timestamps, downloaded only when the user
 * asks. PC runs it through a Python worker; here the Moonshine Voice Android library (MIT, as are
 * all streaming models) runs it in-process. Whisper Tiny stays for every other language.
 */
object Moonshine {
    /** The languages PC offers, in PC's order. */
    val LANGUAGES = listOf(
        "en" to "English", "ar" to "Arabic", "de" to "German", "es" to "Spanish",
        "ja" to "Japanese", "zh" to "Mandarin", "tl" to "Tagalog", "vi" to "Vietnamese",
    )
    private val codes = LANGUAGES.map { it.first }.toSet()

    fun isSupported(code: String?) = code != null && code in codes
    fun name(code: String) = LANGUAGES.firstOrNull { it.first == code }?.second ?: code

    /** Moonshine's "tiny streaming" architecture, the one PC downloads (MOONSHINE_MODEL_ARCH_TINY_STREAMING). */
    const val ARCH = 2

    /** The native runtime loads on this device (its libraries ship for arm64, armeabi-v7a and x86_64). */
    val available: Boolean by lazy {
        runCatching { Class.forName("ai.moonshine.voice.JNI", true, Moonshine::class.java.classLoader) }.isSuccess
    }

    private val titlePrefix = Regex(
        """^(English|Arabic|German|Spanish|Japanese|Mandarin|Chinese|Tagalog|Filipino|Vietnamese)(?:\s*\([^)]{1,40}\))?\s*(?::|[-|]|$)""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * The model language for a video, as PC's resolveMoonshineLanguage: an explicit choice wins;
     * then the selected audio track's language tag; only with no usable tag, a track title that
     * starts with the language's name ("English : DTS-HD 5.1"). Never the subtitles or the title.
     */
    fun resolve(preference: String?, audioTrackLanguage: String?, audioTrackTitle: String? = null): String? {
        if (!preference.isNullOrBlank() && preference != "auto") return preference.substringBefore('-').lowercase().takeIf(::isSupported)
        val tagged = audioTrackLanguage?.let { LanguageCodes.code(it) }?.substringBefore('-')?.lowercase().orEmpty()
        if (tagged.isNotEmpty() && tagged !in setOf("und", "mul", "zxx", "mis")) return twoLetter(tagged).takeIf(::isSupported)
        val name = titlePrefix.find(audioTrackTitle?.trim().orEmpty())?.groupValues?.get(1)?.lowercase() ?: return null
        return when (name) {
            "chinese" -> "zh"
            "filipino" -> "tl"
            else -> LANGUAGES.firstOrNull { it.second.lowercase() == name }?.first
        }
    }

    /** ISO 639-2 (what mpv and MKV tracks carry: "eng", "jpn", "ger") to 639-1, as PC's normalizeLang. */
    private val threeToTwo: Map<String, String> by lazy {
        java.util.Locale.getISOLanguages().associateBy { runCatching { java.util.Locale(it).isO3Language }.getOrDefault("") } +
            mapOf("ger" to "de", "chi" to "zh", "cmn" to "zh", "fil" to "tl", "fre" to "fr", "dut" to "nl", "per" to "fa", "cze" to "cs", "gre" to "el", "rum" to "ro", "slo" to "sk", "arm" to "hy", "baq" to "eu", "bur" to "my", "geo" to "ka", "ice" to "is", "mac" to "mk", "mao" to "mi", "may" to "ms", "tib" to "bo", "wel" to "cy", "alb" to "sq")
    }

    private fun twoLetter(code: String) = if (code.length == 3) threeToTwo[code] ?: code else code

    /** The message that offers a language's model in the player, as PC's wording. */
    fun missingModelMessage(language: String) =
        "The ${name(language)} Moonshine model is not installed. No model was downloaded. Silero remains available."

    /** The language named in [missingModelMessage], if this is one. */
    fun missingModelLanguage(message: String): String? =
        LANGUAGES.firstOrNull { (_, label) -> message.startsWith("The $label Moonshine model is not installed") }?.first
}

/** Installed Moonshine models (one folder per language) and the one download at a time. */
object MoonshineModels {
    data class State(
        val installed: Set<String> = emptySet(),
        val checking: Set<String> = emptySet(),
        /** The language downloading now. */
        val downloading: String? = null,
        val file: Int = 0,
        val files: Int = 0,
        val received: Long = 0,
        val total: Long = -1,
        /** A language whose model Auto sync is using. */
        val inUse: String? = null,
        val error: Pair<String, String>? = null,
    )

    private data class Asset(val name: String, val url: String, val size: Long, val crc32c: Int)

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundFailures)
    private var job: Job? = null
    private var root: File? = null
    private const val MARKER = "harbor-moonshine.json"

    private fun dir(context: Context, language: String) = File(File(context.filesDir, "moonshine"), language)

    @Synchronized fun init(context: Context) {
        if (root != null) return
        val base = File(context.filesDir, "moonshine").also { root = it }
        val existing = Moonshine.LANGUAGES.map { it.first }.filter { File(File(base, it), MARKER).isFile }
        val stale = base.listFiles().orEmpty().filter { it.name.startsWith(".download-") }
        _state.value = _state.value.copy(checking = existing.toSet())
        scope.launch {
            stale.forEach { it.deleteRecursively() }
            for (language in existing) {
                val folder = File(base, language)
                val valid = runCatching {
                    val assets = assets(language)
                    assets.all { asset ->
                        val file = File(folder, asset.name)
                        if (!file.isFile || file.length() != asset.size) return@all false
                        val crc = MoonshineCrc32c(asset.crc32c)
                        file.inputStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                crc.update(buffer, read)
                            }
                        }
                        crc.matches()
                    }
                }.getOrDefault(false)
                synchronized(this@MoonshineModels) {
                    val state = _state.value
                    _state.value = state.copy(
                        checking = state.checking - language,
                        installed = if (valid) state.installed + language else state.installed,
                        error = if (!valid) language to "The installed Moonshine model couldn't be verified. Download it again." else state.error,
                    )
                }
            }
        }
    }

    fun installed(language: String) = language in _state.value.installed

    /** The language's model folder, held until [release]. */
    @Synchronized fun acquire(language: String): File? {
        val base = root ?: return null
        if (!installed(language) || _state.value.inUse != null) return null
        val folder = File(base, language)
        if (!File(folder, MARKER).isFile) {
            _state.value = _state.value.copy(installed = _state.value.installed - language)
            return null
        }
        _state.value = _state.value.copy(inUse = language)
        return folder
    }

    @Synchronized fun release() { _state.value = _state.value.copy(inUse = null) }

    @Synchronized fun remove(context: Context, language: String) {
        if (!Moonshine.isSupported(language)) return
        val state = _state.value
        if (state.downloading == language || state.inUse == language || language in state.checking) return
        val removed = dir(context, language).deleteRecursively()
        _state.value = state.copy(installed = state.installed - language,
            error = if (removed) null else language to "Couldn't remove the Moonshine model. Try again.")
    }

    @Synchronized fun cancelDownload() { job?.cancel() }

    /** Downloads the bundled runtime's Tiny Streaming model for one language. */
    @Synchronized fun download(context: Context, language: String) {
        init(context)
        val state = _state.value
        if (!Moonshine.isSupported(language) || job?.isCompleted == false ||
            language in state.installed || language in state.checking) return
        val target = dir(context.applicationContext, language)
        _state.value = state.copy(downloading = language, file = 0, files = 0, received = 0, total = -1, error = null)
        val download = scope.launch(start = CoroutineStart.LAZY) {
            val owner = coroutineContext.job
            var staging: File? = null
            var error: String? = null
            try {
                val assets = assets(language)
                val total = assets.sumOf { it.size }
                val parent = target.parentFile!!
                // A previous failed/legacy install has already failed verification.
                if (!target.deleteRecursively()) throw ModelDownloadFailure("Couldn't replace the old Moonshine model.")
                requireModelSpace(parent, total)
                val folder = java.nio.file.Files.createTempDirectory(parent.toPath(), ".download-").toFile()
                staging = folder
                var completed = 0L
                for ((index, asset) in assets.withIndex()) {
                    owner.ensureActive()
                    _state.update { it.copy(file = index + 1, files = assets.size, received = completed, total = total) }
                    downloadModelFile(asset.url, File(folder, asset.name), asset.size, MoonshineCrc32c(asset.crc32c)) { received ->
                        synchronized(this@MoonshineModels) {
                            if (owner.isActive) _state.update { it.copy(received = completed + received) }
                        }
                    }
                    completed += asset.size
                }
                File(folder, MARKER).writeText("""{"language":"$language","arch":${Moonshine.ARCH}}""")
                synchronized(this@MoonshineModels) {
                    owner.ensureActive()
                    if (!folder.renameTo(target)) throw ModelDownloadFailure("Couldn't save the Moonshine model.")
                    _state.update { it.copy(installed = it.installed + language) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: LinkageError) {
                error = "Moonshine isn't available on this device."
            } catch (e: Exception) {
                error = when {
                    e is ModelDownloadFailure -> e.message
                    target.parentFile?.usableSpace?.let { it in 1 until MODEL_STORAGE_MARGIN } == true ->
                        "Not enough storage for the speech model."
                    else -> "Couldn't download the Moonshine model. Check your connection and try again."
                }
            } finally {
                staging?.deleteRecursively()
                synchronized(this@MoonshineModels) {
                    _state.update { it.copy(downloading = null, error = error.takeIf { owner.isActive }?.let { language to it }) }
                }
            }
        }
        job = download
        download.invokeOnCompletion {
            synchronized(this) {
                if (job == download && _state.value.downloading == language) _state.update { it.copy(downloading = null) }
            }
        }
        download.start()
    }

    private fun assets(language: String): List<Asset> {
        if (!Moonshine.available) throw ModelDownloadFailure("Moonshine isn't available on this device.")
        val options = listOf(TranscriberOption("model_arch", Moonshine.ARCH.toString()), TranscriberOption("word_timestamps", "true"))
        val groups = JSONObject(Transcriber.getSttDependencies(language, options)).getJSONArray("groups")
        val assets = buildList {
            for (groupIndex in 0 until groups.length()) {
                val group = groups.getJSONObject(groupIndex)
                val files = group.getJSONArray("files")
                for (fileIndex in 0 until files.length()) {
                    val file = files.getJSONObject(fileIndex)
                    val name = file.getString("name")
                    val url = file.optString("url", "${group.getString("base_url")}/$name")
                    val size = file.getLong("size")
                    val checksum = Base64.getDecoder().decode(file.getString("checksum"))
                    if (name == "." || name == ".." || name == MARKER || name.isEmpty() || File(name).name != name ||
                        !url.startsWith("https://") || size <= 0 || file.optString("checksum_type") != "crc32c" || checksum.size != Int.SIZE_BYTES) {
                        throw ModelDownloadFailure("The Moonshine model manifest couldn't be verified.")
                    }
                    add(Asset(name, url, size, ByteBuffer.wrap(checksum).int))
                }
            }
        }
        if (assets.isEmpty() || assets.distinctBy { it.name }.size != assets.size) {
            throw ModelDownloadFailure("The Moonshine model manifest is incomplete.")
        }
        return assets
    }

    /** The size of what's on disk for a language, for the settings row. */
    fun sizeOnDisk(context: Context, language: String): Long =
        dir(context, language).walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

/** Moonshine's manifest stores CRC-32C as four big-endian bytes. Android's API starts at 34. */
internal class MoonshineCrc32c(private val expected: Int) : ModelChecksum {
    private var crc = -1

    override fun update(bytes: ByteArray, length: Int) {
        var value = crc
        for (i in 0 until length) value = table[(value xor bytes[i].toInt()) and 255] xor (value ushr 8)
        crc = value
    }

    override fun matches() = crc.inv() == expected

    private companion object {
        val table = IntArray(256) { index ->
            var value = index
            repeat(8) { value = (value ushr 1) xor if (value and 1 == 0) 0 else 0x82f63b78.toInt() }
            value
        }
    }
}
