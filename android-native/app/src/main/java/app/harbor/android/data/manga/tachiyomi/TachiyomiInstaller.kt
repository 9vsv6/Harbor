// Native Android APK installer/uninstaller for Tachiyomi / Mihon extensions via PackageInstaller.
package app.harbor.android.data.manga.tachiyomi

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import app.harbor.android.data.Net
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object TachiyomiInstaller {
    private const val TAG = "TachiyomiInstaller"
    private const val ANSWER_MS = 120_000L
    private const val MAX_APK_BYTES = 128L * 1024 * 1024

    sealed interface InstallState {
        data class Downloading(val progress: Float) : InstallState
        data object Installing : InstallState
    }

    /** What each extension being installed is at, by package. */
    private val _active = MutableStateFlow<Map<String, InstallState>>(emptyMap())
    val active: StateFlow<Map<String, InstallState>> = _active.asStateFlow()

    /** Android's answer to each install, for the one waiting on it. */
    private val answers = ConcurrentHashMap<String, CompletableDeferred<Result<Unit>>>()
    /** One of Android's questions at a time: several over each other lost all but the last. */
    private val asking = Mutex()

    /** You said no to Android's question: nothing to report. */
    class Declined : Exception("Install cancelled")

    /** The installed copy was signed by another store: Android only takes this one once that is removed. */
    class OtherSigner : Exception("Installed from another store")

    fun canInstall(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()) {
            return true
        }
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        return false
    }

    /**
     * Downloads and installs an extension or its update, and answers once Android has. With [replace], a copy
     * from another store is removed first; without it, that one is left alone and the answer is [OtherSigner].
     */
    suspend fun downloadAndInstall(context: Context, ext: AvailableTachiyomiExtension, replace: Boolean = false): Result<Unit> =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            if (!canInstall(app)) {
                return@withContext Result.failure(IllegalStateException("Allow Harbor to install unknown apps first."))
            }
            val pkg = ext.ext.pkg
            if (pkg in _active.value) return@withContext Result.failure(Declined())
            _active.update { it + (pkg to InstallState.Downloading(0f)) }
            val dir = File(app.cacheDir, "tachiyomi_apks").apply { mkdirs() }
            val apkFile = File(dir, "${ext.ext.pkg.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.apk")
            runCatching {
                val req = Request.Builder().url(ext.apkUrl).header("User-Agent", Net.USER_AGENT).build()
                Net.client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
                    val body = resp.body ?: throw java.io.IOException("Empty APK response")
                    val total = body.contentLength()
                    check(total <= MAX_APK_BYTES) { "Extension APK exceeds size limit" }
                    body.byteStream().use { input ->
                        apkFile.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val read = input.read(buf)
                                if (read < 0) break
                                done += read
                                check(done <= MAX_APK_BYTES) { "Extension APK exceeds size limit" }
                                output.write(buf, 0, read)
                                if (total > 0) {
                                    val progress = InstallState.Downloading(done.toFloat() / total)
                                    _active.update { it + (pkg to progress) }
                                }
                            }
                        }
                    }
                }
                val installed = ExtensionSigner.ofInstalled(app, pkg)
                val offered = ExtensionSigner.ofFile(app, apkFile)
                val otherSigner = installed != null && offered != null && installed != offered
                if (otherSigner && !replace) throw OtherSigner()
                _active.update { it + (pkg to InstallState.Installing) }
                asking.withLock {
                    if (otherSigner) answerTo(pkg) { removeForAnother(app, pkg) }
                    answerTo(pkg) { commitSession(app, apkFile, pkg) }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                if (err !is Declined && err !is OtherSigner) Log.w(TAG, "Extension install failed for $pkg", err)
            }.also {
                answers.remove(pkg)
                _active.update { it - pkg }
                apkFile.delete()
            }
        }

    private suspend fun answerTo(pkg: String, ask: () -> Unit) {
        val answer = CompletableDeferred<Result<Unit>>()
        answers[pkg] = answer
        ask()
        // A question left unanswered must not hold the next one back for good.
        (withTimeoutOrNull(ANSWER_MS) { answer.await() } ?: Result.failure(Declined())).getOrThrow()
    }

    private fun removeForAnother(context: Context, pkgName: String) {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val intent = Intent(context, InstallReceiver::class.java).setAction("remove").putExtra("pkg", pkgName)
        val callback = PendingIntent.getBroadcast(context, pkgName.hashCode(), intent, flags)
        context.packageManager.packageInstaller.uninstall(pkgName, callback.intentSender)
    }

    private fun commitSession(context: Context, apk: File, pkgName: String) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(pkgName)
            setSize(apk.length())
            // An update to an extension Harbor installed needs no second yes; Android still asks when it wants one.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("extension.apk", 0, apk.length()).use { output ->
                        input.copyTo(output)
                        session.fsync(output)
                    }
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val intent = Intent(context, InstallReceiver::class.java).putExtra("pkg", pkgName)
                val callback = PendingIntent.getBroadcast(context, sessionId, intent, flags)
                session.commit(callback.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            throw e
        }
    }

    fun uninstall(context: Context, pkgName: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkgName"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.onFailure { Log.w(TAG, "Uninstall launch failed for $pkgName", it) }
    }

    class InstallReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            val pkg = intent.getStringExtra("pkg").orEmpty()
            when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val confirm = if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_INTENT)
                    }
                    confirm?.let {
                        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(it) }
                    }
                }
                PackageInstaller.STATUS_SUCCESS -> {
                    TachiyomiLoader.reloadSoon(context)
                    answers[pkg]?.complete(Result.success(Unit))
                }
                PackageInstaller.STATUS_FAILURE_ABORTED -> answers[pkg]?.complete(Result.failure(Declined()))
                else -> {
                    val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Install failed ($status)"
                    answers[pkg]?.complete(Result.failure(IllegalStateException(msg)))
                }
            }
        }
    }
}
