package app.harbor.android.data

import android.content.Context
import android.net.Uri
import app.harbor.android.data.Net.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** PC: profile-settings.tsx, customization editors and lib/social/profile-card-appearance.ts.
 * Keep the complete server snapshot so editing a theme cannot erase newer customization fields.
 */
internal object HarborProfileSettings {
    suspend fun read(handle: String, token: String?): JsonObject =
        HarborSocial.call("GET", "/social/u/${HarborSocial.enc(handle)}", token) as? JsonObject
            ?: error("Your profile could not be loaded. Try again.")

    suspend fun patch(body: JsonObject, token: String): JsonObject =
        HarborSocial.call("PATCH", "/social/me/profile", token, body) as? JsonObject
            ?: error("Your profile update could not be confirmed. Try again.")

    suspend fun customize(body: JsonObject, token: String): JsonObject =
        HarborSocial.call("POST", "/social/profile/customization", token, body) as? JsonObject
            ?: error("Your customization update could not be confirmed. Try again.")

    suspend fun upload(context: Context, uri: Uri, kind: String, token: String): JsonObject {
        require(kind == "card" || kind == "favicon")
        var bytes = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    check(out.size() + count <= 8 * 1024 * 1024) { "That file is too large. Use something under 8 MB." }
                    out.write(buffer, 0, count)
                }
                out.toByteArray()
            } ?: error("That image could not be read.")
        }
        val mime = context.contentResolver.getType(uri).orEmpty()
        require(mime in listOf("image/png", "image/jpeg", "image/webp", "image/gif")) { "Use PNG, JPEG, WebP or GIF." }
        // PC: lib/social/favicon.ts fileToFaviconWebp (64px centre crop).
        if (kind == "favicon") bytes = withContext(Dispatchers.IO) {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            check(bounds.outWidth > 0 && bounds.outHeight > 0) { "That image could not be read." }
            val options = android.graphics.BitmapFactory.Options().apply {
                inSampleSize = 1
                while (bounds.outWidth / inSampleSize > 1024 || bounds.outHeight / inSampleSize > 1024) inSampleSize *= 2
            }
            val image = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: error("That image could not be read.")
            val output = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
            try {
                val scale = maxOf(64f / image.width, 64f / image.height)
                val width = image.width * scale
                val height = image.height * scale
                android.graphics.Canvas(output).drawBitmap(image, null, android.graphics.RectF((64 - width) / 2, (64 - height) / 2, (64 + width) / 2, (64 + height) / 2), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                java.io.ByteArrayOutputStream().use {
                    @Suppress("DEPRECATION")
                    val format = if (android.os.Build.VERSION.SDK_INT >= 30) android.graphics.Bitmap.CompressFormat.WEBP_LOSSY else android.graphics.Bitmap.CompressFormat.WEBP
                    check(output.compress(format, 90, it)) { "Could not process image." }
                    it.toByteArray()
                }
            } finally { output.recycle(); image.recycle() }
        }
        val uploadMime = if (kind == "favicon") "image/webp" else mime
        val path = if (kind == "card") "card-background" else "favicon"
        val request = Request.Builder().url("https://harborcommunity.site/themes/api/social/profile/$path")
            .header("Authorization", "Bearer $token").header("Accept", "application/json")
            .post(MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart(kind, "$kind.${uploadMime.substringAfter('/')}", bytes.toRequestBody(uploadMime.toMediaType())).build()).build()
        return Net.client.newCall(request).await { response ->
            val body = runCatching { Net.json.parseToJsonElement(response.body?.string().orEmpty()) as? JsonObject }.getOrNull()
            if (!response.isSuccessful) {
                val message = if (kind == "card") when (body?.text("error")) {
                    "too_large" -> "That file is too large. Use something under 8 MB."
                    "too_small" -> "That image is too small for a card background."
                    "too_many_frames" -> "That GIF has too many frames."
                    "unsupported_format" -> "Cards accept PNG, JPEG, WebP or GIF."
                    "no_image" -> "No image was sent."
                    else -> "That file could not be used as a card background."
                } else body?.text("error") ?: "Could not upload favicon."
                throw HarborSocial.ApiError(response.code, message)
            }
            body ?: error("The image update could not be confirmed.")
        }
    }

    suspend fun removeBackground(token: String) {
        HarborSocial.call("POST", "/social/profile/card-background/remove", token)
        HarborProfile.media("banner", null, token)
    }

    val generalKeys = listOf("alias", "slogan", "pronouns", "location", "customUrl", "description", "audioUrl", "minecraftName", "minecraftBg", "shareActivity", "friendsVisibility", "private", "showJoinDate", "socials")
    val customKeys = listOf("profileFont", "profileFavicon", "pageBgColor", "pageBgImage", "customHtml", "customCss", "canvasHeight", "customEnabled", "hideTopBanner", "hideCardTitles")
    val themeMarker = Regex("/\\*\\s*harbor-profile-theme:([^*]*)\\*/")
    fun theme(css: String): JsonObject = runCatching {
        Net.json.parseToJsonElement(themeMarker.find(css)?.groupValues?.get(1).orEmpty()).jsonObject
    }.getOrDefault(buildJsonObject { put("palette", "auto"); put("glass", false); put("gradient", false) })
    fun stripTheme(css: String) = css.replace(themeMarker, "").trimStart()
    fun withTheme(css: String, theme: JsonObject) = "/*harbor-profile-theme:$theme*/\n${stripTheme(css)}"
    fun customization(snapshot: JsonObject) = buildJsonObject {
        customKeys.forEach { key -> put(key, snapshot[key] ?: when (key) {
            "canvasHeight" -> JsonPrimitive(520)
            "customEnabled", "hideTopBanner", "hideCardTitles" -> JsonPrimitive(false)
            else -> JsonPrimitive("")
        }) }
    }
}

internal fun JsonObject.text(key: String, default: String = "") = (this[key] as? JsonPrimitive)?.contentOrNull ?: default
internal fun JsonObject.flag(key: String, default: Boolean = false) = (this[key] as? JsonPrimitive)?.booleanOrNull ?: default
internal fun JsonObject.record(key: String) = this[key] as? JsonObject ?: JsonObject(emptyMap())
internal fun JsonObject.entries(key: String) = (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
internal fun JsonObject.strings(key: String) = (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
internal fun JsonObject.changed(key: String, value: JsonElement) = JsonObject(this + (key to value))
internal fun JsonObject.changed(key: String, value: String) = changed(key, JsonPrimitive(value))
internal fun JsonObject.changed(key: String, value: Boolean) = changed(key, JsonPrimitive(value))
internal fun stringArray(values: List<String>) = JsonArray(values.map(::JsonPrimitive))
