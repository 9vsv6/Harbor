package app.harbor.android.data.ebook

import android.content.Context
import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Mirrors PC src/lib/ebook/translation.ts, using the same instruction asset and an account-free disk cache. */
object EbookTranslation {
    suspend fun translate(context: Context, owner: String, source: String, title: String, prefs: EbookReaderSettings): String = withContext(Dispatchers.IO) {
        require(prefs.translationApiKey.isNotBlank()) { "Add a DeepSeek API key in Reading settings first" }
        val instructions = context.assets.open("ebook/translation-instructions.txt").bufferedReader().use { it.readText() }
        val hash = MessageDigest.getInstance("SHA-256").digest((owner + prefs.translationModel + prefs.translationLanguage + instructions + title + source).toByteArray()).joinToString("") { "%02x".format(it) }
        val dir = File(context.filesDir, "ebooks/translations").apply { mkdirs() }
        val cached = File(dir, "$hash.txt")
        if (cached.isFile) return@withContext cached.readText()
        val language = Locale.forLanguageTag(prefs.translationLanguage).getDisplayLanguage(Locale.ENGLISH)
        val body = buildJsonObject {
            put("model", prefs.translationModel.ifBlank { "deepseek-v4-flash" })
            put("thinking", buildJsonObject { put("type", "disabled") })
            put("temperature", 0); put("stream", false)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", instructions) })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", "target_language: $language\nsource_language: detect\nquality_mode: standard\ntranslation_style: faithful\noutput_formats: plain text\ncustom_instructions: Translate both the chapter title and chapter body. Preserve the two XML tags exactly and return nothing outside them.\n\n<source_document>\n<chapter_title>$title</chapter_title>\n<chapter_body>$source</chapter_body>\n</source_document>")
                })
            })
        }
        val request = Request.Builder().url("https://api.deepseek.com/chat/completions")
            .header("Authorization", "Bearer ${prefs.translationApiKey.trim()}")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        val response = Net.client.newBuilder().readTimeout(180, TimeUnit.SECONDS).build().newCall(request).await { result ->
            check(result.isSuccessful) { "Translation failed: HTTP ${result.code}" }
            result.body?.string() ?: error("Empty translation")
        }
        val choice = Net.json.parseToJsonElement(response).jsonObject["choices"]?.jsonArray?.firstOrNull()?.jsonObject ?: error("DeepSeek returned no translation")
        check(choice.str("finish_reason") != "length") { "DeepSeek translation was truncated" }
        val output = choice["message"]?.jsonObject?.str("content").orEmpty()
        val translated = Regex("<chapter_body>([\\s\\S]*?)</chapter_body>", RegexOption.IGNORE_CASE).find(output)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotBlank() } ?: error("DeepSeek returned an incomplete chapter translation")
        val temp = File.createTempFile("translation-", ".tmp", dir)
        try { temp.writeText(translated); check(temp.renameTo(cached)) { "Could not save translation" } } finally { temp.delete() }
        translated
    }
}
