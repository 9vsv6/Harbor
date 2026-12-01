package app.harbor.android.data

internal const val MAX_BACKUP_BYTES = 16L * 1024 * 1024
internal const val MAX_AVATAR_BYTES = 4 * 1024 * 1024
internal const val MAX_ENCODED_AVATAR = ((MAX_AVATAR_BYTES + 2) / 3) * 4

internal fun isBackupAvatarName(name: String) =
    name != "." && name != ".." && Regex("[A-Za-z0-9._-]{1,80}").matches(name)

internal fun backupAvatarExtension(mediaType: String): String? = when (mediaType) {
    "png", "jpg", "jpeg", "webp", "gif", "avif", "bmp" -> mediaType
    "svg+xml" -> "svg"
    "x-icon", "vnd.microsoft.icon" -> "ico"
    else -> null
}

internal fun nativeBackupPreferenceType(name: String): String? = when {
    // The native exporter only writes strings and booleans. Setup progress is an Int.
    name == "setupStep" -> null
    name.substringBefore('@') == "autoPlay" -> "b"
    else -> "s"
}
