package app.harbor.android.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** PC: account/name-sync-state.ts and account/avatar-sync.ts; durable, scoped explicit edits. */
class ProfileIdentitySync(private val repository: Repository, private val context: Context) {
    @Serializable
    private data class Pending(val profile: Profile, val provider: String, val slot: Int, val nuvioUser: String?, val harborUser: String?, val syncName: Boolean = true, val syncAvatar: Boolean = true, val syncColor: Boolean = true)
    private val store = context.getSharedPreferences("profile-identity-pending", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val _status = MutableStateFlow("idle")
    val status = _status.asStateFlow()
    private fun pendingKey(profileId: String): String = listOf(profileId, repository.accounts.shared.value.provider,
        repository.accounts.nuvio.value.session?.userId.orEmpty(), repository.accounts.nuvioSlot.value.toString(),
        repository.accounts.harbor.value?.user?.id.orEmpty()).joinToString(":")

    internal suspend fun requireNoPendingNuvioTransfer(userId: String, target: Int) = withContext(Dispatchers.IO) {
        val pending = store.all.values.filterIsInstance<String>().mapNotNull {
            runCatching { Net.json.decodeFromString(Pending.serializer(), it) }.getOrNull()
        }
        check(pending.none { it.provider == "nuvio" && it.nuvioUser == userId && it.slot in setOf(1, target) }) {
            "Sync pending identity edits in both profiles before transferring primary."
        }
    }

    suspend fun save(profile: Profile, before: Profile?) {
        val expectedScope = pendingKey(profile.id)
        mutex.withLock {
            check(repository.activeProfile.value?.id == profile.id && pendingKey(profile.id) == expectedScope) { "Profile changed. Save again." }
            val key = pendingKey(profile.id)
            val previous = store.getString(key, null)?.let { runCatching { Net.json.decodeFromString(Pending.serializer(), it) }.getOrNull() }
            val provider = repository.accounts.shared.value.provider
            val slot = repository.accounts.nuvioSlot.value
            val nuvioUser = repository.accounts.nuvio.value.session?.userId
            val harborUser = repository.accounts.harbor.value?.user?.id
            val sameScope = previous?.provider == provider && previous.slot == slot && previous.nuvioUser == nuvioUser && previous.harborUser == harborUser
            val pending = Pending(profile, provider, slot, nuvioUser, harborUser,
                before?.name != profile.name || (sameScope && previous?.syncName == true),
                before?.avatar != profile.avatar || (sameScope && previous?.syncAvatar == true),
                before?.color != profile.color || (sameScope && previous?.syncColor == true))
            withContext(Dispatchers.IO) { check(store.edit().putString(key, Net.json.encodeToString(Pending.serializer(), pending)).commit()) { "Could not save pending identity." } }
        }
        retry()
    }

    suspend fun retry() = mutex.withLock {
        val id = repository.activeProfile.value?.id ?: return@withLock
        val key = pendingKey(id)
        val raw = store.getString(key, null) ?: run { _status.value = "idle"; return@withLock }
        val pending = runCatching { Net.json.decodeFromString(Pending.serializer(), raw) }.getOrNull() ?: return@withLock
        fun guard() {
            check(repository.activeProfile.value?.id == id && repository.accounts.shared.value.provider == pending.provider &&
                repository.accounts.nuvioSlot.value == pending.slot && repository.accounts.nuvio.value.session?.userId == pending.nuvioUser &&
                repository.accounts.harbor.value?.user?.id == pending.harborUser) { "Account changed. Save again to sync this identity." }
        }
        _status.value = "pending"
        try {
            guard()
            val p = pending.profile
            var remoteAvatar = p.avatar
            if (pending.provider == "nuvio" && (pending.syncName || pending.syncAvatar || pending.syncColor)) {
                val cloud = repository.accounts.nuvio.value.profiles.firstOrNull { it.profileIndex == pending.slot } ?: error("Refresh Nuvio profiles first.")
                if (!pending.syncAvatar) remoteAvatar = cloud.avatarUrl
                if (pending.syncAvatar && remoteAvatar != null && !remoteAvatar.startsWith("http")) {
                    val (rawBytes, rawMime) = avatarBytes(context, remoteAvatar)
                    val (bytes, mime) = if (rawMime == "image/gif") gifFrameToWebp(rawBytes) else rawBytes to rawMime
                    remoteAvatar = repository.accounts.uploadNuvioAvatar(pending.slot, bytes, mime)
                }
                guard()
                repository.accounts.saveNuvioProfile(cloud.copy(name = if (pending.syncName) p.name else cloud.name, avatarUrl = remoteAvatar,
                    avatarColorHex = if (pending.syncColor) String.format("#%06X", p.color and 0xFFFFFF) else cloud.avatarColorHex,
                    cloudFields = if (pending.syncAvatar) JsonObject(cloud.cloudFields + ("avatar_id" to kotlinx.serialization.json.JsonNull)) else cloud.cloudFields))
            }
            // PC only publishes the root identity to the Harbor ecosystem.
            if (repository.accounts.isPrimary() && pending.harborUser != null) {
                guard()
                repository.accounts.withHarbor { session ->
                    guard()
                    if (pending.syncName) HarborSocial.call("PATCH", "/social/me/profile", session.token, buildJsonObject { put("alias", p.name.trim().take(32)) })
                    guard()
                    if (!pending.syncAvatar) return@withHarbor
                    val builder = Request.Builder().header("Authorization", "Bearer ${session.token}")
                    if (p.avatar == null) builder.url("https://harborcommunity.site/themes/api/social/profile/avatar/remove")
                        .post(ByteArray(0).toRequestBody(null))
                    else {
                        val (bytes, mime) = avatarBytes(context, p.avatar)
                        builder.url("https://harborcommunity.site/themes/api/social/profile/avatar").post(MultipartBody.Builder().setType(MultipartBody.FORM)
                            .addFormDataPart("avatar", "avatar.${if (mime == "image/gif") "gif" else "webp"}", bytes.toRequestBody(mime.toMediaType())).build())
                    }
                    val response = Net.json.parseToJsonElement(Net.call(builder.build())) as? JsonObject
                    if (p.avatar != null) {
                        remoteAvatar = (response?.get("avatarUrl") as? JsonPrimitive)?.contentOrNull ?: error("Harbor did not return an avatar.")
                    }
                }
            }
            guard()
            if (remoteAvatar != p.avatar && remoteAvatar != null && repository.activeProfile.value == p) repository.saveProfile(p.copy(avatar = remoteAvatar))
            withContext(Dispatchers.IO) { if (store.getString(key, null) == raw) check(store.edit().remove(key).commit()) { "Could not clear pending identity." } }
            _status.value = if (store.contains(key)) "pending" else "synced"
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { _status.value = "error" }
    }
}

/** Bounded reads shared by pack import and cloud uploads. */
internal suspend fun avatarBytes(context: Context, value: String): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
    val bytes = when {
        value.startsWith("data:image/") -> {
            require(value.length <= 12 * 1024 * 1024) { "Image is too large." }
            Base64.decode(value.substringAfter(','), Base64.DEFAULT)
        }
        value.startsWith("file:///android_asset/") -> context.assets.open(value.removePrefix("file:///android_asset/")).use { it.readBytes() }
        value.startsWith("http://") || value.startsWith("https://") -> Net.client.newCall(Request.Builder().url(value).build()).execute().use {
            check(it.isSuccessful) { "Could not load avatar." }
            it.body?.byteStream()?.use { stream -> stream.readBytesBounded(8 * 1024 * 1024) } ?: error("Empty image.")
        }
        else -> context.contentResolver.openInputStream(Uri.parse(value))?.use { it.readBytesBounded(8 * 1024 * 1024) } ?: error("Could not open image.")
    }
    require(bytes.size in 1..(8 * 1024 * 1024)) { "Image is too large." }
    val mime = when {
        bytes.take(3) == listOf(71.toByte(), 73.toByte(), 70.toByte()) -> "image/gif"
        bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 80.toByte() -> "image/png"
        bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
        else -> "image/webp"
    }
    bytes to mime
}

internal fun java.io.InputStream.readBytesBounded(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        require(out.size() + read <= limit) { "File is too large." }
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

/** Nuvio storage accepts PNG/JPEG/WebP only; flatten animated GIFs to a static WebP frame. */
internal suspend fun gifFrameToWebp(bytes: ByteArray): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
    val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Could not decode avatar.")
    try {
        val out = java.io.ByteArrayOutputStream()
        @Suppress("DEPRECATION")
        bmp.compress(android.graphics.Bitmap.CompressFormat.WEBP, 90, out)
        out.toByteArray() to "image/webp"
    } finally {
        bmp.recycle()
    }
}
