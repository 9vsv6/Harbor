package app.harbor.android.data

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

    /** The report from the last crash, if Harbor crashed since it was last read. */
    fun pending(context: Context): String? = File(context.filesDir, FILE).takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() }

    fun clear(context: Context) {
        File(context.filesDir, FILE).delete()
    }

    private fun describe(context: Context, thread: Thread, error: Throwable): String {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        val trace = crashStack(error)
        return buildString {
            appendLine("Harbor $version (Android)")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("Language: ${java.util.Locale.getDefault().toLanguageTag()}")
            appendLine("Thread: ${thread.name}")
            appendLine()
            // Long traces are cut, so the report still fits in a message.
            append(trace.take(12_000))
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
