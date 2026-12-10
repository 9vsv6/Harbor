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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

object TachiyomiInstaller {
    private const val TAG = "TachiyomiInstaller"
    private const val MAX_APK_BYTES = 128L * 1024 * 1024

    sealed interface InstallState {
        data object Idle : InstallState
        data class Downloading(val pkg: String, val progress: Float) : InstallState
        data class Installing(val pkg: String) : InstallState
        data class Failed(val pkg: String, val message: String) : InstallState
    }

    private val _state = MutableStateFlow<InstallState>(InstallState.Idle)
    val state: StateFlow<InstallState> = _state.asStateFlow()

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

    suspend fun downloadAndInstall(context: Context, ext: AvailableTachiyomiExtension): Result<Unit> =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            if (!canInstall(app)) {
                return@withContext Result.failure(IllegalStateException("Allow Harbor to install unknown apps first."))
            }
            _state.value = InstallState.Downloading(ext.ext.pkg, 0f)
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
                                    _state.value = InstallState.Downloading(ext.ext.pkg, done.toFloat() / total)
                                }
                            }
                        }
                    }
                }
                _state.value = InstallState.Installing(ext.ext.pkg)
                commitSession(app, apkFile, ext.ext.pkg)
                _state.value = InstallState.Idle
            }.onFailure { err ->
                Log.w(TAG, "Extension install failed for ${ext.ext.pkg}", err)
                _state.value = InstallState.Failed(ext.ext.pkg, err.message ?: "Install failed")
            }.also {
                apkFile.delete()
            }
        }

    private fun commitSession(context: Context, apk: File, pkgName: String) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(pkgName)
            setSize(apk.length())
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
                    TachiyomiLoader.reload(context.applicationContext)
                }
                else -> {
                    val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Install failed ($status)"
                    _state.value = InstallState.Failed(pkg, msg)
                }
            }
        }
    }
}
