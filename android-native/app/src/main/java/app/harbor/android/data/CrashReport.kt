package app.harbor.android.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import app.harbor.android.data.manga.tachiyomi.ExtensionFailures
import java.io.File

/**
 * When Harbor crashes, what went wrong is kept on the device (nothing is sent anywhere), so the
 * next launch can offer it to copy or share: a crash on a device we can't test on can then be fixed.
 */
object CrashReport {
    private const val FILE = "last-crash-v2.txt"
    private const val SEEN_EXIT = "last-exit-seen"

    fun install(context: Context) {
        val app = context.applicationContext
        File(app.filesDir, "last-crash.txt").delete()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Work a manga extension started by itself: it fails alone. The main thread can't go on after an error.
            val alone = thread !== app.mainLooper.thread && error !is OutOfMemoryError &&
                runCatching { ExtensionFailures.caused(error) }.getOrDefault(false)
            if (alone) {
                Log.w("TachiyomiLoader", "An extension's background work failed", error)
                return@setDefaultUncaughtExceptionHandler
            }
            runCatching { File(app.filesDir, FILE).writeText(describe(app, thread, error)) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** The report from the last crash, if Harbor crashed since it was last read. Reads files: not on the main thread. */
    fun pending(context: Context): String? {
        val native = runCatching { nativeCrash(context) }.getOrNull()
        return File(context.filesDir, FILE).takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() } ?: native
    }

    /**
     * A crash in native code ends the app before the handler above can run, so Android is asked for it.
     * Each is offered once, and only those from after the first time this looked.
     */
    private fun nativeCrash(context: Context): String? {
        if (Build.VERSION.SDK_INT < 30) return null
        val manager = context.getSystemService(ActivityManager::class.java) ?: return null
        val exits = manager.getHistoricalProcessExitReasons(context.packageName, 0, 16).filter { it.processName == context.packageName }
        val seenFile = File(context.filesDir, SEEN_EXIT)
        val seen = runCatching { seenFile.readText().toLong() }.getOrNull()
        exits.maxOfOrNull { it.timestamp }?.let { newest -> if (newest != seen) seenFile.writeText(newest.toString()) }
        if (seen == null) {
            if (exits.isEmpty()) seenFile.writeText("0")
            return null
        }
        val crash = exits.firstOrNull { it.timestamp > seen && it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE } ?: return null
        val frames = if (Build.VERSION.SDK_INT >= 31) {
            runCatching { crash.traceInputStream?.use { NativeTrace.summary(it.readBytes()) } }.getOrNull()
        } else null
        return header(context, "native") + (frames ?: "Native crash, signal ${crash.status}")
    }

    fun clear(context: Context) {
        File(context.filesDir, FILE).delete()
    }

    // Long traces are cut, so the report still fits in a message.
    private fun describe(context: Context, thread: Thread, error: Throwable): String =
        header(context, thread.name) + crashStack(error).take(12_000)

    private fun header(context: Context, thread: String): String {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        return buildString {
            appendLine("Harbor $version (Android)")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("Language: ${java.util.Locale.getDefault().toLanguageTag()}")
            appendLine("Thread: $thread")
            appendLine()
        }
    }
}

/** Exception messages may contain URLs, request bodies and tokens. Keep types and frames. */
internal fun crashStack(error: Throwable): String = buildString {
    val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
    var next: Throwable? = error
    while (true) {
        val cause = next ?: break
        if (seen.size >= 8 || !seen.add(cause)) break
        if (seen.size > 1) append("Caused by: ")
        appendLine(cause.javaClass.name)
        for (frame in cause.stackTrace.take(32)) appendLine("    at $frame")
        next = cause.cause
    }
}
