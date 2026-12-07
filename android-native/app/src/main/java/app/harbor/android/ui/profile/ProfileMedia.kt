package app.harbor.android.ui.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayOutputStream

/** PC profile-audio-card.tsx; reuse Android's existing YouTube resolver and media3 player. */
@Composable
internal fun ProfileAudioCard(url: String, youtube: String) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val preferences = remember { context.getSharedPreferences("harbor.profileAudio", Context.MODE_PRIVATE) }
    var auto by remember { mutableStateOf(preferences.getBoolean("autoplay", true)) }
    var volume by remember { mutableFloatStateOf(preferences.getFloat("volume", 70f).coerceIn(0f, 100f)) }
    var muted by remember(url) { mutableStateOf(false) }
    var volumeOpen by remember { mutableStateOf(false) }
    var started by remember(url) { mutableStateOf(auto) }
    var playing by remember(url) { mutableStateOf(false) }
    var loading by remember(url) { mutableStateOf(false) }
    var failed by remember(url) { mutableStateOf(false) }
    var retry by remember(url) { mutableIntStateOf(0) }
    var title by remember(url) { mutableStateOf("Now playing") }
    var author by remember(url) { mutableStateOf("YouTube") }
    val player = remember(url) { androidx.media3.exoplayer.ExoPlayer.Builder(context).build() }
    DisposableEffect(player, lifecycle) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying; if (isPlaying) { loading = false; failed = false } }
            override fun onPlaybackStateChanged(state: Int) { loading = state == androidx.media3.common.Player.STATE_BUFFERING }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { failed = true; loading = false; playing = false }
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event -> if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) player.pause() }
        lifecycle.lifecycle.addObserver(observer); player.addListener(listener)
        onDispose { lifecycle.lifecycle.removeObserver(observer); player.removeListener(listener); player.release() }
    }
    LaunchedEffect(youtube) {
        app.harbor.android.data.profileResult {
            withTimeout(12000) { app.harbor.android.data.Net.parseObject(app.harbor.android.data.Net.get("https://www.youtube.com/oembed?url=${app.harbor.android.data.HarborSocial.enc("https://youtu.be/$youtube")}&format=json")) }
        }.onSuccess { title = it.profileText("title").ifBlank { "Now playing" }; author = it.profileText("author_name").ifBlank { "YouTube" } }
    }
    val audioUri = remember(url) { Uri.parse(url) }
    val start = remember(url) { profileAudioSeconds(audioUri.getQueryParameter("start") ?: audioUri.getQueryParameter("t")) ?: 0L }
    val end = remember(url) { profileAudioSeconds(audioUri.getQueryParameter("end")) }
    LaunchedEffect(started, retry, url) {
        if (!started) { player.stop(); return@LaunchedEffect }
        loading = true; failed = false
        app.harbor.android.data.profileResult {
            withTimeout(20000) { app.harbor.android.data.Trailers.playable(youtube, 144) ?: error("This stream could not be played.") }
        }.onSuccess { stream ->
            val item = androidx.media3.common.MediaItem.Builder().setUri(stream.audio ?: stream.video)
                .setMimeType(if (stream.audio != null) stream.audioMime else stream.videoMime).build()
            player.setMediaItem(item); player.prepare(); player.seekTo(start * 1000); player.play()
        }.onFailure { failed = true; loading = false }
    }
    LaunchedEffect(player, volume, muted) { player.volume = if (muted) 0f else volume / 100f }
    LaunchedEffect(player, end) {
        if (end != null) while (true) { if (player.currentPosition >= end * 1000) player.pause(); delay(200) }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(HarborColors.Surface)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(HarborColors.Elevated).clickable(enabled = !loading) {
                when {
                    failed -> { app.harbor.android.data.Trailers.invalidate(youtube, 144); started = true; retry++ }
                    !started -> started = true
                    player.isPlaying -> player.pause()
                    else -> { if (player.playbackState == androidx.media3.common.Player.STATE_ENDED || (end != null && player.currentPosition >= end * 1000)) player.seekTo(start * 1000); player.play() }
                }
            }, contentAlignment = Alignment.Center) {
                AsyncImage("https://i.ytimg.com/vi/$youtube/hqdefault.jpg", null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(HarborColors.Canvas.copy(alpha = 0.55f)))
                if (loading) CircularProgressIndicator(Modifier.size(16.dp), color = HarborColors.Ink, strokeWidth = 2.dp)
                else Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", tint = HarborColors.Ink, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f).clickable { runCatching { uri.openUri("https://youtu.be/$youtube") } }) {
                Text(title, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(author, color = HarborColors.InkSubtle, fontSize = 11.5.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            IconButton(onClick = { muted = !muted; volumeOpen = true }, modifier = Modifier.size(36.dp)) {
                Icon(if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, if (muted) "Unmute" else "Mute", tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
            }
        }
        androidx.compose.animation.AnimatedVisibility(volumeOpen, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150)), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150))) {
            Slider(value = if (muted) 0f else volume, onValueChange = { volume = it; muted = it == 0f; preferences.edit().putFloat("volume", it).apply() },
                valueRange = 0f..100f, modifier = Modifier.padding(horizontal = 12.dp))
        }
        if (failed) Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("This stream could not be played.", color = HarborColors.InkSubtle, fontSize = 11.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { app.harbor.android.data.Trailers.invalidate(youtube, 144); started = true; retry++ }) { Text("Try again", fontSize = 11.sp) }
        }
        TextButton(onClick = { auto = !auto; preferences.edit().putBoolean("autoplay", auto).apply(); started = auto; volumeOpen = false }, modifier = Modifier.fillMaxWidth()) {
            Text(if (auto) "Mute all profile songs" else "Autoplay profile songs", color = HarborColors.InkSubtle, fontSize = 11.sp)
        }
    }
}

private fun profileAudioSeconds(value: String?): Long? {
    if (value == null) return null
    value.toLongOrNull()?.let { return it.coerceAtLeast(0) }
    Regex("(\\d+):([0-5]?\\d)").matchEntire(value)?.let { return it.groupValues[1].toLong() * 60 + it.groupValues[2].toLong() }
    Regex("(?:(\\d+)m)?(?:(\\d+)s)?", RegexOption.IGNORE_CASE).matchEntire(value)?.let {
        if (it.groupValues[1].isNotBlank() || it.groupValues[2].isNotBlank()) return (it.groupValues[1].toLongOrNull() ?: 0) * 60 + (it.groupValues[2].toLongOrNull() ?: 0)
    }
    return null
}

/** PC customization/canvas-frame.tsx; use the same sandbox document as the settings preview. */
@Composable
internal fun ProfileCanvas(raw: JsonObject, hiddenFromVisitors: Boolean, hideTitle: Boolean) {
    val html = raw.profileText("customHtml")
    val css = raw.profileText("customCss")
    val document = remember(html, css) { app.harbor.android.ui.profile.settings.canvasDocument(html, css) }
    val height = ((raw["canvasHeight"] as? JsonPrimitive)?.intOrNull ?: 520).coerceIn(200, 1400)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HarborColors.Surface).padding(8.dp)) {
        if (!hideTitle || hiddenFromVisitors) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (hideTitle) "" else "Custom", color = HarborColors.InkMuted, fontSize = 13.sp)
            if (hiddenFromVisitors) Text("Hidden from visitors", color = HarborColors.InkSubtle, fontSize = 12.sp)
        }
        androidx.compose.ui.viewinterop.AndroidView(modifier = Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(14.dp)),
            factory = { context -> android.webkit.WebView(context).apply {
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportMultipleWindows(false)
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                webViewClient = object : android.webkit.WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: android.webkit.WebView?, request: android.webkit.WebResourceRequest?): Boolean = true
                }
            } }, update = { if (it.tag != document) { it.tag = document; it.loadDataWithBaseURL(null, document, "text/html", "utf-8", null) } },
            onRelease = { it.stopLoading(); it.destroy() })
    }
}

/** PC about-card.tsx / lib/social/bbcode.ts. Media is bounded to eight embeds per card. */
@Composable
internal fun ProfileAboutContent(description: String, onOpenProfile: (String) -> Unit, onOpenMeta: ((app.harbor.android.data.Meta) -> Unit)? = null) {
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    var error by remember(description) { mutableStateOf<String?>(null) }
    fun open(url: String) { profileLink(url)?.let { runCatching { uri.openUri(it) }.onFailure { error = "Could not open link" } } }
    val source = remember(description) { description.take(20000) }
    val embeds = remember(source) {
        Regex("""\[(img|youtube|spotify|video|media)\]([\s\S]*?)\[/\1\]""", RegexOption.IGNORE_CASE).findAll(source).take(8).toList()
    }
    Column(Modifier.fillMaxWidth()) {
        @Composable fun copy(text: String) {
            if (text.isNotEmpty()) {
                val annotated = remember(text, HarborColors.Accent) { profileBbcode(text) }
                SelectionContainer {
                    @Suppress("DEPRECATION")
                    ClickableText(annotated, style = LocalTextStyle.current.copy(color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 22.sp), onClick = { offset ->
                        annotated.getStringAnnotations("url", offset, offset).firstOrNull()?.let { open(it.item) }
                        annotated.getStringAnnotations("mention", offset, offset).firstOrNull()?.let { onOpenProfile(it.item) }
                    })
                }
            }
        }
        var previous = 0
        embeds.forEach { embed ->
            copy(source.substring(previous, embed.range.first))
            val value = embed.groupValues[2].trim()
            when (embed.groupValues[1].lowercase()) {
                "img" -> if (profileLink(value)?.startsWith("https://") == true) AsyncImage(value, null,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.FillWidth)
                    else copy(value)
                "youtube" -> {
                    val id = profileYoutubeId(value)
                    if (id == null) copy(value) else Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp)).background(androidx.compose.ui.graphics.Color.Black).clickable {
                            app.harbor.android.ui.TrailerActivity.open(context, listOf(id), "YouTube", null)
                        }, contentAlignment = Alignment.Center) {
                        AsyncImage("https://i.ytimg.com/vi/$id/hqdefault.jpg", null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        Box(Modifier.size(68.dp, 48.dp).clip(RoundedCornerShape(12.dp)).background(androidx.compose.ui.graphics.Color.Red), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.PlayArrow, "Watch on YouTube", tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(32.dp))
                        }
                    }
                }
                "spotify" -> {
                    val parts = Regex("(?:spotify:|open\\.spotify\\.com/(?:intl-[^/]+/)?)(track|album|playlist|artist|episode|show)[:/]([A-Za-z0-9]+)").find(value)
                    if (parts == null) copy(value) else ProfileEmbed("https://open.spotify.com/embed/${parts.groupValues[1]}/${parts.groupValues[2]}", 152)
                }
                "video" -> if (profileLink(value)?.startsWith("https://") == true) {
                    ProfileAction("Play video") { open(value) }
                } else copy(value)
                "media" -> {
                    val parts = value.split('|')
                    if (parts.size < 3) copy(value) else Row(Modifier.padding(vertical = 8.dp).widthIn(max = 340.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).clickable(enabled = onOpenMeta != null) {
                            onOpenMeta?.invoke(app.harbor.android.data.Meta(parts[0], parts[1].ifBlank { "movie" }, parts[2], parts.getOrNull(3)))
                        }.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AsyncImage(parts.getOrNull(3)?.let(::profileLink), null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(44.dp, 66.dp).clip(RoundedCornerShape(8.dp)).background(HarborColors.Raised))
                        Column(Modifier.weight(1f).align(Alignment.CenterVertically)) {
                            Text(parts[1].uppercase(), color = HarborColors.InkSubtle, fontSize = 11.sp)
                            Text(parts[2], color = HarborColors.Ink, fontSize = 14.sp)
                        }
                    }
                }
            }
            previous = embed.range.last + 1
        }
        copy(source.substring(previous))
        ProfileError(error)
    }
}

/** Only fixed provider embeds are loaded; profile HTML is never passed to WebView. */
@Composable
internal fun ProfileEmbed(url: String, height: Int) {
    val uri = LocalUriHandler.current
    androidx.compose.ui.viewinterop.AndroidView(modifier = Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(12.dp)),
        factory = { context -> android.webkit.WebView(context).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = object : android.webkit.WebViewClient() {
                override fun shouldOverrideUrlLoading(view: android.webkit.WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                    if (request?.isForMainFrame == true) {
                        profileLink(request.url.toString())?.let { runCatching { uri.openUri(it) } }
                        return true
                    }
                    return false
                }
            }
            loadUrl(url)
        } }, onRelease = { it.stopLoading(); it.destroy() })
}

internal fun profileYoutubeId(value: String): String? {
    if (Regex("[A-Za-z0-9_-]{11}").matches(value)) return value
    val uri = Uri.parse(value)
    val host = uri.host?.removePrefix("www.")?.removePrefix("m.")
    val id = when (host) {
        "youtu.be" -> uri.pathSegments.firstOrNull()
        "youtube.com", "youtube-nocookie.com" -> uri.getQueryParameter("v") ?: uri.pathSegments.let { if (it.firstOrNull() in listOf("embed", "shorts", "v")) it.getOrNull(1) else null }
        else -> null
    }
    return id?.takeIf { Regex("[A-Za-z0-9_-]{11}").matches(it) }
}

/** Bound decoding before cropping: camera photos must not exhaust the UI process. */
internal suspend fun profileWebp(context: Context, uri: Uri, banner: Boolean): ByteArray = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    fun stream() = resolver.openInputStream(uri) ?: error("That image could not be read.")
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    stream().use { BitmapFactory.decodeStream(it, null, bounds) }
    check(bounds.outWidth > 0 && bounds.outHeight > 0) { "That image could not be read." }
    val options = BitmapFactory.Options()
    options.inSampleSize = 1
    while (bounds.outWidth / options.inSampleSize > 4096 || bounds.outHeight / options.inSampleSize > 4096) options.inSampleSize *= 2
    val decoded = stream().use { BitmapFactory.decodeStream(it, null, options) } ?: error("That image could not be read.")
    var image = decoded
    try {
        val orientation = runCatching { stream().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) } }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix().apply { when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
        } }
        if (!matrix.isIdentity) image = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        val width = if (banner) 1500 else 512
        val height = if (banner) 500 else 512
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val scale = maxOf(width.toFloat() / image.width, height.toFloat() / image.height)
            val w = image.width * scale
            val h = image.height * scale
            Canvas(output).drawBitmap(image, null, RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            ByteArrayOutputStream().use { bytes ->
                @Suppress("DEPRECATION")
                val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
                check(output.compress(format, 90, bytes)) { "Could not process image." }
                bytes.toByteArray()
            }
        } finally { output.recycle() }
    } finally {
        if (image !== decoded) image.recycle()
        decoded.recycle()
    }
}
