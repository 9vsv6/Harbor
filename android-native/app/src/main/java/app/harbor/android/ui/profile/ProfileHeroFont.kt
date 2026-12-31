package app.harbor.android.ui.profile

import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import app.harbor.android.data.HarborProfile
import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import app.harbor.android.data.profileResult
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.ByteArrayOutputStream

/** PC customization/apply.ts useFontLink: Google Fonts name, falling back to the display face. */
@Composable
internal fun heroNameFont(p: HarborProfile.Summary): FontFamily {
    val fallback = HarborFonts.display(HarborDisplay.settings.fontPair)
    val name = p.profileFont.takeIf { (p.customEnabled || p.isOwner) && Regex("[A-Za-z0-9 ]{1,48}").matches(it) }.orEmpty()
    val context = LocalContext.current
    var font by remember(name, fallback) { mutableStateOf(fallback) }
    LaunchedEffect(name, fallback) {
        if (name.isBlank()) return@LaunchedEffect
        // These PC fonts already ship with Harbor, so they need no download.
        val bundled = mapOf("inter" to "inter", "fraunces" to "fraunces", "ibm plex sans" to "plex", "plus jakarta sans" to "plusjakarta")
        val face = bundled[name.lowercase(java.util.Locale.ROOT)]
        if (face != null) { font = HarborFonts.family(face); return@LaunchedEffect }
        profileResult {
            val file = File(context.cacheDir, "profile-fonts/${name.replace(' ', '_')}.ttf")
            withContext(Dispatchers.IO) {
                if (!file.isFile || file.length() == 0L) {
                    val css = Net.get("https://fonts.googleapis.com/css?family=${Uri.encode(name)}:400", maxBytes = 128 * 1024)
                    val url = Regex("url\\((https://fonts\\.gstatic\\.com/[^)]+)\\)").find(css)?.groupValues?.get(1)
                        ?: error("This profile font is unavailable.")
                    Net.client.newCall(Request.Builder().url(url).build()).await { response ->
                        check(response.isSuccessful) { "This profile font is unavailable." }
                        val body = response.body ?: error("Empty profile font")
                        // Google Fonts' legacy CSS endpoint supplies a TTF; keep the transfer bounded.
                        val buffer = ByteArrayOutputStream()
                        val chunk = ByteArray(8192)
                        val input = body.byteStream()
                        while (true) {
                            val count = input.read(chunk)
                            if (count < 0) break
                            check(buffer.size() + count <= 4 * 1024 * 1024) { "Profile font is too large." }
                            buffer.write(chunk, 0, count)
                        }
                        val bytes = buffer.toByteArray()
                        file.parentFile?.mkdirs()
                        file.writeBytes(bytes)
                    }
                }
                HarborFonts.file(file.absolutePath)
            }
        }.onSuccess { font = it }
    }
    return font
}
