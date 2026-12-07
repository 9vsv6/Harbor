package app.harbor.android.ui.profile.settings

import android.text.TextUtils
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.viewinterop.AndroidView
import app.harbor.android.data.*
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.profile.profileBbcode
import app.harbor.android.ui.profile.profileLink
import kotlinx.serialization.json.JsonObject
import java.util.Locale

internal fun previewEscape(value: String): String = TextUtils.htmlEncode(value)
private fun Color.css() = String.format(Locale.ROOT, "#%06x", toArgb() and 0xffffff)

/** PC: customize-preview.tsx. Web fonts and CSS colours use the browser's own renderer.
 * The user canvas stays in its own sandbox; no native JavaScript bridge is installed.
 */
@Composable
internal fun ProfileSettingsPreview(snapshot: JsonObject, form: JsonObject) {
    val accent = HarborColors.Accent.css()
    val doc = remember(snapshot, form, accent) { profilePreviewDocument(snapshot, form, accent) }
    SettingsHtmlPreview(doc, Modifier.fillMaxSize(), openLinks = true)
}

@Composable
internal fun SettingsHtmlPreview(document: String, modifier: Modifier, openLinks: Boolean = false) {
    val links = LocalUriHandler.current
    AndroidView(modifier = modifier, factory = { context -> WebView(context).apply {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                if (request?.hasGesture() == true) {
                    if (openLinks) profileLink(request.url.toString())?.let { runCatching { links.openUri(it) } }
                    return true
                }
                return request?.isForMainFrame != false
            }
        }
    } }, update = { if (it.tag != document) { it.tag = document; it.loadDataWithBaseURL("https://harborcommunity.site/", document, "text/html", "utf-8", null) } },
        onRelease = { it.stopLoading(); it.destroy() })
}

internal fun aboutPreviewDocument(value: String): String = previewHead() +
    "<style>body{margin:0;color:#a3a4a7;font:14px/1.6 sans-serif;overflow-wrap:anywhere}img,video{max-width:100%;border-radius:8px}iframe{width:100%;border:0;border-radius:12px}a{color:inherit}blockquote{border-left:2px solid #505257;padding-left:12px}pre{white-space:pre-wrap}</style></head><body>" + settingsAboutHtml(value) + "</body></html>"

private fun previewHead() = "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><meta name=\"referrer\" content=\"no-referrer\">" +
    "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; script-src 'none'; style-src 'unsafe-inline' https://fonts.googleapis.com; img-src https: data:; font-src https: data:; media-src https:; frame-src about: https://www.youtube-nocookie.com https://open.spotify.com; base-uri 'none'; form-action 'none'\">"

/** Keep the native BBCode styles and URL validation shared with the public profile. */
internal fun settingsAboutHtml(value: String): String {
    fun textHtml(text: String): String {
        val annotated = profileBbcode(text)
        val boundaries = (listOf(0, annotated.length) + annotated.spanStyles.flatMap { listOf(it.start, it.end) }).distinct().sorted()
        return boundaries.zipWithNext().joinToString("") { (start, end) ->
            val css = buildString {
                annotated.spanStyles.filter { it.start <= start && it.end >= end }.forEach { span ->
                    val style = span.item
                    if (style.color != Color.Unspecified) append("color:${style.color.css()};")
                    if (style.fontWeight == FontWeight.Bold || style.fontWeight == FontWeight.SemiBold) append("font-weight:700;")
                    if (style.fontStyle == FontStyle.Italic) append("font-style:italic;")
                    style.textDecoration?.let {
                        if (it.contains(TextDecoration.Underline)) append("text-decoration:underline;")
                        if (it.contains(TextDecoration.LineThrough)) append("text-decoration:line-through;")
                    }
                }
            }
            "<span style=\"$css\">${previewEscape(annotated.text.substring(start, end)).replace("\n", "<br>")}</span>"
        }
    }
    val embed = Regex("\\[(img|youtube|spotify|video)]([\\s\\S]*?)\\[/\\1]", RegexOption.IGNORE_CASE)
    var previous = 0
    var count = 0
    return buildString {
        embed.findAll(value.take(20000)).forEach { match ->
            append(textHtml(value.substring(previous, match.range.first)))
            val raw = match.groupValues[2].trim()
            val safe = profileLink(raw)?.takeIf { it.startsWith("https://") }
            if (++count <= 8) when (match.groupValues[1].lowercase(Locale.ROOT)) {
                "img" -> if (safe != null) append("<img src=\"${previewEscape(safe)}\" alt=\"\">")
                "video" -> if (safe != null) append("<video controls src=\"${previewEscape(safe)}\"></video>")
                "youtube" -> youtubeId(raw)?.let { append("<iframe height=\"240\" sandbox=\"allow-scripts allow-same-origin allow-presentation\" src=\"https://www.youtube-nocookie.com/embed/$it\" allowfullscreen></iframe>") }
                "spotify" -> if (safe != null) {
                    val uri = android.net.Uri.parse(safe)
                    if (uri.host == "open.spotify.com") Regex("/(track|album|playlist|episode|artist)/([A-Za-z0-9]+)").find(uri.path.orEmpty())?.let {
                        append("<iframe height=\"152\" sandbox=\"allow-scripts allow-same-origin\" src=\"https://open.spotify.com/embed${it.value}?theme=0\"></iframe>")
                    }
                }
            }
            previous = match.range.last + 1
        }
        append(textHtml(value.drop(previous)))
    }
}

private fun profilePreviewDocument(snapshot: JsonObject, form: JsonObject, accent: String): String {
    val theme = previewPalette(snapshot, accent)
    val look = HarborProfileSettings.theme(snapshot.text("customCss"))
    val font = form.text("profileFont").trim().takeIf { Regex("[A-Za-z0-9 ]{1,48}").matches(it) }.orEmpty()
    val color = form.text("pageBgColor").trim().takeIf { Regex("#[0-9a-fA-F]{3,8}|(?:rgb|rgba|hsl|hsla)\\([0-9.,%\\s]{1,60}\\)").matches(it) } ?: theme.text("canvas")
    val image = form.text("pageBgImage").trim().takeIf { Regex("https://[^\\s\"'<>\\\\]{1,2048}").matches(it) }
    val banner = HarborProfile.image(snapshot.record("profileCard").text("bgUrl").ifBlank { snapshot.text("bannerUrl") }).orEmpty()
    val avatar = HarborProfile.image(snapshot.text("avatarUrl")).orEmpty()
    val alias = snapshot.text("alias").ifBlank { snapshot.text("handle") }
    val hidden = snapshot.record("statLayout").strings("hidden").takeIf { snapshot.record("statLayout")["hidden"] != null } ?: listOf("friends", "badges")
    val stats = linkedMapOf("watchTime" to "Watch Time", "episodes" to "Episodes", "movies" to "Movies", "read" to "Read", "friends" to "Friends", "badges" to "Badges")
    return buildString {
        append(previewHead())
        if (font.isNotEmpty()) append("<link rel=\"stylesheet\" href=\"https://fonts.googleapis.com/css2?family=${HarborSocial.enc(font)}:wght@400;500;600;700&amp;display=swap\">")
        append("<style>:root{--canvas:${theme.text("canvas")};--surface:${theme.text("surface")};--ink:${theme.text("ink")};--accent:${theme.text("accent")}}*{box-sizing:border-box}body{margin:0;color:var(--ink);font:14px/1.6 ${if (font.isEmpty()) "sans-serif" else "'$font',sans-serif"};background:$color")
        if (image != null) append(";background-image:linear-gradient(color-mix(in oklab,var(--canvas) 62%,transparent),color-mix(in oklab,var(--canvas) 62%,transparent)),url('${previewEscape(image)}');background-position:center;background-size:cover;background-attachment:fixed")
        append("}.banner{height:240px;background:linear-gradient(135deg,var(--surface),var(--canvas));position:relative}.banner img{width:100%;height:100%;object-fit:cover}.banner:after{content:'';position:absolute;inset:0;background:linear-gradient(transparent 28%,var(--canvas))}.wrap{max-width:1152px;margin:auto;padding:0 24px 112px}.hero{position:relative;margin-top:-80px;display:flex;align-items:end;gap:24px}.avatar{width:124px;height:124px;border-radius:50%;object-fit:cover;background:var(--surface)}h1{font-size:30px;line-height:1.2;font-weight:400;margin:0}.meta{font-size:13px;opacity:.7}.stats{display:grid;grid-template-columns:repeat(${(stats.size - hidden.size).coerceAtLeast(1)},1fr);gap:12px;margin:24px 0}.stat{text-align:center;background:var(--surface);border:1px solid #ffffff1f;border-radius:12px;padding:14px 8px}.stat b{font-size:20px}.stat span{display:block;font-size:11px;text-transform:uppercase;opacity:.6}.card{background:var(--surface);border:1px solid #ffffff1f;border-radius:16px;padding:20px;margin-top:24px;overflow-wrap:anywhere}.title{font-size:13px;opacity:.7;margin-bottom:8px}iframe{width:100%;border:0;border-radius:14px;display:block}img,video{max-width:100%}@media(max-width:600px){.banner{height:192px}.hero{align-items:start;flex-direction:column;gap:20px}.stats{grid-template-columns:repeat(3,1fr)}}</style></head><body>")
        append("<div class=\"banner\"${if (form.flag("hideTopBanner")) " style=\"background:transparent\"" else ""}>")
        if (!form.flag("hideTopBanner") && banner.isNotBlank()) append("<img src=\"${previewEscape(banner)}\" alt=\"\">")
        append("</div><main class=\"wrap\"><div class=\"hero\">")
        if (avatar.isNotBlank()) append("<img class=\"avatar\" src=\"${previewEscape(avatar)}\" alt=\"\">") else append("<div class=\"avatar\" style=\"display:grid;place-items:center;font-size:40px\">${previewEscape(alias.take(1))}</div>")
        append("<div><h1>${previewEscape(alias)}</h1><div class=\"meta\">@${previewEscape(snapshot.text("handle"))} &nbsp; ${previewEscape(snapshot.text("pronouns"))} &nbsp; ${if (snapshot.flag("online")) "Online now" else "Offline"}</div>")
        if (snapshot.text("location").isNotBlank()) append("<div class=\"meta\">${previewEscape(settingsCountries.firstOrNull { it.first == snapshot.text("location") }?.second ?: snapshot.text("location"))}</div>")
        if (snapshot.flag("showJoinDate", true)) runCatching {
            java.time.Instant.parse(snapshot.text("memberSince")).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.getDefault()))
        }.getOrNull()?.let { append("<div class=\"meta\" style=\"font-size:11.5px\">Joined ${previewEscape(it)}</div>") }
        if (snapshot.text("slogan").isNotBlank()) append("<div class=\"meta\" style=\"margin-top:8px;padding:8px 12px;border-radius:16px;background:var(--surface)\">${previewEscape(snapshot.text("slogan"))}</div>")
        append("</div></div><div class=\"stats\">")
        stats.filterKeys { it !in hidden }.forEach { (key, label) -> append("<div class=\"stat\"><b>${profileStatValue(snapshot.record("counts"), key)}</b><span>$label</span></div>") }
        append("</div>")
        if (snapshot.text("description").isNotBlank()) {
            append("<section class=\"card\">")
            if (!form.flag("hideCardTitles")) append("<div class=\"title\">About</div>")
            append(settingsAboutHtml(snapshot.text("description"))); append("</section>")
        }
        if (form.text("customHtml").isNotBlank() || form.text("customCss").isNotBlank()) {
            append("<section class=\"card\" style=\"padding:8px\"><div class=\"title\">${if (form.flag("hideCardTitles")) "" else "Custom"}${if (form.flag("customEnabled")) "" else " &nbsp; Hidden from visitors"}</div>")
            append("<iframe title=\"Custom profile\" sandbox=\"\" referrerpolicy=\"no-referrer\" style=\"height:${(form.text("canvasHeight").toIntOrNull() ?: 520).coerceIn(200, 1400)}px\" srcdoc=\"${previewEscape(canvasDocument(form.text("customHtml"), form.text("customCss")))}\"></iframe></section>")
        }
        append("</main></body></html>")
    }.replace("</style>", buildString {
        if (look.flag("glass")) append(".card,.stat{background:color-mix(in oklab,var(--surface) 62%,transparent);backdrop-filter:blur(16px)}")
        if (look.flag("gradient") && image == null && form.text("pageBgColor").isBlank()) append("body{background-image:radial-gradient(130% 100% at 15% 0%,color-mix(in oklab,var(--accent) 26%,transparent) 0%,transparent 58%),radial-gradient(90% 70% at 90% 8%,color-mix(in oklab,var(--accent) 14%,transparent) 0%,transparent 62%)}")
        if (form.flag("hideTopBanner")) append(".banner:after{display:none}")
        append("html{color-scheme:${if (look.text("palette") == "paper") "light" else "dark"}}</style>")
    })
}
