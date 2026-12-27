package app.harbor.android.data.manga.tachiyomi

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

/**
 * Who signed an extension. Several stores offer the same ones, each signed with its own key, and Android
 * only updates an app with a copy signed by the same one.
 */
internal object ExtensionSigner {
    private val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES

    /** SHA-256 of the installed copy's key; null when it isn't installed. */
    fun ofInstalled(context: Context, pkg: String): String? =
        runCatching { context.packageManager.getPackageInfo(pkg, flags) }.getOrNull()?.let(::keyOf)

    fun ofFile(context: Context, apk: File): String? =
        runCatching { context.packageManager.getPackageArchiveInfo(apk.path, flags) }.getOrNull()?.let(::keyOf)

    @Suppress("DEPRECATION")
    private fun keyOf(info: PackageInfo): String? {
        val signers = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return signers?.firstOrNull()?.let { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }
    }

    /** Stores write their key with or without colons, in either case. */
    fun plain(key: String?): String? = key?.filter(Char::isLetterOrDigit)?.lowercase()?.takeIf { it.length == 64 }
}
