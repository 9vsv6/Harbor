package app.harbor.android.data

import kotlinx.serialization.Serializable
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/**
 * The place in what plays now, in a small file of its own per profile: the store it belongs in is rewritten
 * whole on every change. It counts only over the very history it was made on ([Checkpoint.base]), so
 * any later save, sync, import or reset of that history puts it out of use by itself.
 */
internal class ResumeCheckpoints(private val dir: File) {
    @Serializable
    data class Checkpoint(val store: String, val base: String, val videoId: String, val resume: Resume)

    private val pending = ConcurrentHashMap<String, Pair<String, Resume>>()

    /** Notes a place for [flush] to write; only the newest one for a store key is kept. */
    fun put(store: String, videoId: String, resume: Resume) {
        pending[store] = videoId to resume
    }

    /** Drops what [flush] has not written yet: the history itself is about to be saved. */
    fun cancel(store: String) {
        pending.remove(store)
    }

    /** Writes the noted place over [history], the store's text as it is on disk. */
    @Synchronized
    fun flush(store: String, history: String?) {
        val (videoId, resume) = pending.remove(store) ?: return
        val text = Net.json.encodeToString(Checkpoint.serializer(), Checkpoint(store, base(history), videoId, resume))
        dir.mkdirs()
        val part = File(dir, "${file(store).name}.part")
        FileOutputStream(part).use { it.write(text.toByteArray()); it.fd.sync() }
        Files.move(part.toPath(), file(store).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    /** The place to lay over [history], if it was made on exactly that. */
    @Synchronized
    fun over(store: String, history: String?): Pair<String, Resume>? =
        read(file(store))?.takeIf { it.store == store && it.base == base(history) }?.let { it.videoId to it.resume }

    /**
     * Before a history holding only [videoIds] is saved. A finished or cleared title can leave the same text
     * as before it was played, which [Checkpoint.base] can't tell apart.
     */
    @Synchronized
    fun keepOnly(store: String, videoIds: Set<String>) {
        val file = file(store)
        if (file.exists() && read(file)?.videoId !in videoIds) file.delete()
    }

    /** The store keys that have a place noted. */
    @Synchronized
    fun stores(): List<String> = dir.listFiles().orEmpty().filter { it.name.endsWith(".json") }.mapNotNull { read(it)?.store }

    @Synchronized
    fun clear() {
        pending.clear()
        dir.listFiles().orEmpty().forEach { it.delete() }
    }

    private fun read(file: File): Checkpoint? =
        runCatching { Net.json.decodeFromString(Checkpoint.serializer(), file.readText()) }.getOrNull()

    private fun file(store: String) = File(dir, store.replace(Regex("[^A-Za-z0-9@_-]"), "_") + ".json")

    /** The store hands out the same String until it changes, and a String keeps its hash, so this is free. */
    private fun base(history: String?): String = if (history == null) "none" else "${history.length}:${history.hashCode()}"
}
