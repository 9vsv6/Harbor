package app.harbor.android.perf

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.TimeUnit

/**
 * Android compiles an app with its profile when the device is idle for long, which a TV box seldom is: it
 * sleeps or it plays. Until then Harbor runs interpreted, and on a slow TV that is most of its work (28 s of
 * processor time for a walk around Home, against 11 s compiled). So once after each install, Harbor asks
 * Android to compile it, the way its nightly job would, when you leave it for something else: the job
 * takes the whole processor for about a minute. Android 14 and later refuse; they compile at install.
 */
object TvCompile {
    private const val TAG = "TvCompile"
    /** The profile reaches Android in Harbor's first seconds. */
    private const val PROFILE_READY_MS = 45_000L
    private const val AWAY_MS = 3_000L
    private const val MAX_TRIES = 3

    /** Whether to ask now: [done] and [tries] belong to the install stamped [stamp]. */
    internal fun due(tv: Boolean, sdk: Int, stamp: Long, done: Long, tried: Long, tries: Int, runningMs: Long): Boolean =
        tv && sdk <= Build.VERSION_CODES.TIRAMISU && runningMs >= PROFILE_READY_MS &&
            done != stamp && (tried != stamp || tries < MAX_TRIES)

    fun follow(app: Application) {
        if (!Perf.isTv || Build.VERSION.SDK_INT > Build.VERSION_CODES.TIRAMISU) return
        val started = SystemClock.elapsedRealtime()
        val main = Handler(Looper.getMainLooper())
        val ask = Runnable { ask(app, SystemClock.elapsedRealtime() - started) }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var open = 0
            override fun onActivityStarted(activity: Activity) { open++; main.removeCallbacks(ask) }
            // The player opens over Home, so only the last page leaving the screen counts.
            override fun onActivityStopped(activity: Activity) { open--; if (open <= 0) main.postDelayed(ask, AWAY_MS) }
            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private fun ask(app: Application, runningMs: Long) {
        Thread({
            runCatching {
                val prefs = app.getSharedPreferences("tv_compile", 0)
                val stamp = app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
                val tried = prefs.getLong("tried", 0)
                val tries = prefs.getInt("tries", 0)
                if (!due(Perf.isTv, Build.VERSION.SDK_INT, stamp, prefs.getLong("done", 0), tried, tries, runningMs)) return@Thread
                prefs.edit().putLong("tried", stamp).putInt("tries", if (tried == stamp) tries + 1 else 1).commit()
                val job = ProcessBuilder("cmd", "package", "compile", "-m", "speed-profile", "-f", app.packageName)
                    .redirectErrorStream(true).start()
                job.outputStream.close()
                val answer = job.inputStream.bufferedReader().readText().trim()
                job.waitFor(1, TimeUnit.SECONDS)
                Log.i(TAG, "compile: ${answer.take(120)}")
                if (answer.startsWith("Success")) prefs.edit().putLong("done", stamp).commit()
            }.onFailure { Log.w(TAG, "compile not available: ${it.message}") }
        }, "tv-compile").start()
    }
}
