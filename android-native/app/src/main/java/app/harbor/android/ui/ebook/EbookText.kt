package app.harbor.android.ui.ebook

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import app.harbor.android.data.ebook.EbookContent
import app.harbor.android.data.ebook.EbookPassage
import app.harbor.android.data.ebook.EbookReaderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File

@androidx.annotation.Keep
private class ReaderBridge(
    val progress: (Float) -> Unit,
    val selection: (String, Int, Int) -> Unit,
    val boundary: (Int) -> Unit,
    val sound: () -> Unit,
) {
    @JavascriptInterface fun turnSound() { sound() }
    @JavascriptInterface fun position(value: Float) { if (value.isFinite()) progress(value.coerceIn(0f, 1f)) }
    @JavascriptInterface fun select(text: String, start: Int, end: Int) { selection(text.take(50_000), start, end) }
    @JavascriptInterface fun edge(delta: Int) { if (delta == -1 || delta == 1) boundary(delta) }
}

/** Mirrors PC harbor-reader.tsx. Only escaped text enters this private WebView, never book scripts. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ReaderText(content: EbookContent, prefs: EbookReaderSettings, progress: Float, passages: List<EbookPassage>,
    seekOffset: Int = -1,
    onWeb: (WebView?) -> Unit, onProgress: (Float) -> Unit, onSelection: (ReaderSelection?) -> Unit, onBoundary: (Int) -> Unit,
) {
    val context = LocalContext.current
    val alive = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    val main = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val progressCallback by rememberUpdatedState(onProgress)
    val selectionCallback by rememberUpdatedState(onSelection)
    val boundaryCallback by rememberUpdatedState(onBoundary)
    val latestProgress by rememberUpdatedState(progress)
    val latestSound by rememberUpdatedState(prefs.pageTurnSound)
    val sound = remember {
        android.media.SoundPool.Builder().setMaxStreams(1).setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build()).build()
    }
    var soundId by remember { mutableIntStateOf(0) }
    DisposableEffect(sound) {
        runCatching { context.assets.openFd("ebook/page-turn.mp3").use { soundId = sound.load(it, 1) } }
        onDispose { sound.release() }
    }
    var html by remember { mutableStateOf("") }
    var view by remember { mutableStateOf<WebView?>(null) }
    var appliedSeekOffset by remember { mutableIntStateOf(-1) }
    LaunchedEffect(content, prefs, passages, seekOffset) {
        kotlinx.coroutines.delay(100)
        val requestedOffset = if (seekOffset != appliedSeekOffset) seekOffset else -1
        html = withContext(Dispatchers.IO) { readerHtml(context, content, prefs, passages, latestProgress, requestedOffset) }
        appliedSeekOffset = seekOffset
    }
    DisposableEffect(Unit) { onDispose { alive.set(false); onWeb(null); view?.let { it.removeJavascriptInterface("HarborReader"); it.stopLoading(); it.destroy() }; view = null } }
    AndroidView(factory = {
        WebView(it).apply {
            // AndroidView defaults to WRAP_CONTENT params, and WebView then resolves CSS `vh` to 0, so the
            // 100vh reader viewport collapsed to nothing and every chapter rendered blank.
            layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            view = this
            onWeb(this)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            settings.apply {
                javaScriptEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                blockNetworkLoads = true
                domStorageEnabled = false
                setSupportZoom(false)
            }
            addJavascriptInterface(ReaderBridge(
                { fraction -> main.post { if (alive.get()) progressCallback(fraction) } },
                { text, start, end -> main.post { if (alive.get()) selectionCallback(if (text.isBlank()) null else ReaderSelection(text, start, end)) } },
                { delta -> main.post { if (alive.get()) boundaryCallback(delta) } },
                { main.post { if (alive.get() && latestSound && soundId != 0) sound.play(soundId, .35f, .35f, 1, 0, 1f) } },
            ), "HarborReader")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(webView: WebView, request: WebResourceRequest) = true
                override fun shouldInterceptRequest(webView: WebView, request: WebResourceRequest): WebResourceResponse =
                    WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
            }
        }
    }, update = { web -> if (html.isNotEmpty() && web.tag != html) { web.tag = html; web.loadDataWithBaseURL("https://harbor-reader.invalid/", html, "text/html", "UTF-8", null) } }, modifier = Modifier.fillMaxSize())
}

private fun escapeHtml(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

/** PC harbor-reader.tsx palettes and 240ms book-page dissolve. CSS columns paginate by measured viewport. */
private fun readerHtml(context: android.content.Context, content: EbookContent, prefs: EbookReaderSettings, passages: List<EbookPassage>, progress: Float, seekOffset: Int): String {
    val (page, ink) = when (prefs.background) { "light" -> "#f4eddf" to "#29251f"; "dim" -> "#2d261e" to "#eadbc5"; else -> "#17181b" to "#e9e3d8" }
    val fontFile = if (prefs.font == "custom" && prefs.customFont.isNotBlank()) File(prefs.customFont).takeIf { it.isFile && it.length() <= 32 * 1024 * 1024 } else null
    val fontData = fontFile?.readBytes()
    val fontFace = fontData?.let { bytes ->
        val fmt = app.harbor.android.data.ebook.EbookFonts.formatForPath(prefs.customFont)
        val mime = app.harbor.android.data.ebook.EbookFonts.mimeForFormat(fmt)
        "@font-face{font-family:Reader;src:url(data:$mime;base64,${android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)}) format('$fmt');font-display:swap;}"
    }.orEmpty()
    val font = when { fontData != null -> "Reader,serif"; prefs.font == "system" -> "sans-serif"; prefs.font == "arabic" -> "\"Traditional Arabic\",\"Noto Naskh Arabic\",serif"; prefs.font == "classic" -> "\"Book Antiqua\",Palatino,serif"; else -> "Georgia,\"Times New Roman\",serif" }
    val text = content.text
    val valid = passages.filter { it.start >= 0 && it.end in (it.start + 1)..text.length && text.substring(it.start, it.end) == it.text }.sortedBy { it.start }
    var cursor = 0
    val marked = buildString {
        for (passage in valid) {
            if (passage.start < cursor) continue
            append(escapeHtml(text.substring(cursor, passage.start)))
            val color = passage.color.takeIf { Regex("#[0-9a-fA-F]{6}").matches(it) } ?: "#f2c867"
            val opacity = (passage.density.coerceIn(.08f, 1f) * 255).toInt().toString(16).padStart(2, '0')
            append("<mark style=\"background:${color}$opacity;color:inherit\">")
            append(escapeHtml(text.substring(passage.start, passage.end))); append("</mark>")
            cursor = passage.end
        }
        append(escapeHtml(text.substring(cursor)))
    }
    val book = prefs.mode == "book"
    val layout = if (book) "height:calc(100vh - 40px);column-width:calc(100vw - ${prefs.margin * 2}px);column-gap:${prefs.margin * 2}px;column-fill:auto;" else "max-width:${prefs.width}px;min-height:calc(100vh - 40px);"
    return """
        <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1"><style>
        $fontFace
        *{box-sizing:border-box}html,body{margin:0;padding:0;background:transparent;color:$ink;overflow:hidden}
        #viewport{height:100vh;width:100vw;overflow:${if (book) "hidden" else "auto"};scroll-behavior:auto}
        #flow{$layout padding:20px ${prefs.margin}px;margin:auto;background:${if (prefs.backgroundImage.isBlank()) page else "${page}dd"};font:${prefs.fontSize}px/${prefs.lineHeight} $font;}
        #text{white-space:pre-wrap;overflow-wrap:anywhere;text-align:start;}
        img{max-width:100%;max-height:80vh;object-fit:contain;break-inside:avoid;display:block;margin:20px auto}
        ::selection{background:#ff9f4d66}mark{border-radius:3px}#flow{animation:appear .24s ease-out}@keyframes appear{from{opacity:0}to{opacity:1}}
        ${if (book) "@media(min-width:900px){#flow{column-count:2;column-width:auto;column-gap:${prefs.margin * 2 + prefs.doubleGap}px;}}" else ""}
        @media(prefers-reduced-motion:reduce){#flow{animation:none}}
        </style></head><body><div id="viewport"><article id="flow"><div id="text" dir="${prefs.direction}">$marked</div>${content.images.joinToString("") { image -> "<img src=\"${escapeHtml(image)}\" alt=\"Book illustration\">" }}</article></div>
        <script>
        const viewport=document.getElementById('viewport'),flow=document.getElementById('flow'),text=document.getElementById('text');
        const book=$book; let currentPage=0,lastProgress=0;
        function stride(){return viewport.clientWidth+(book&&viewport.clientWidth>=900?${prefs.doubleGap}:0); }
        function pages(){return Math.max(1,Math.ceil(flow.scrollWidth / stride()));}
        function report(){let value=book?(pages()===1?1:currentPage/(pages()-1)):(viewport.scrollHeight<=viewport.clientHeight?1:viewport.scrollTop/(viewport.scrollHeight-viewport.clientHeight));lastProgress=value;HarborReader.position(value);}
        window.harborSeek=function(value){if(book){currentPage=Math.round(value*(pages()-1));flow.style.transform='translateX('+(-currentPage*stride())+'px)';}else viewport.scrollTop=value*Math.max(0,viewport.scrollHeight-viewport.clientHeight);report();};
        window.harborTurn=function(delta){if(book){let next=currentPage+delta;if(next<0||next>=pages()){HarborReader.edge(delta);return;}HarborReader.turnSound();currentPage=next;flow.style.transform='translateX('+(-currentPage*stride())+'px)';report();}else{let maximum=Math.max(0,viewport.scrollHeight-viewport.clientHeight);if((delta<0&&viewport.scrollTop<=1)||(delta>0&&viewport.scrollTop>=maximum-1)){HarborReader.edge(delta);return;}viewport.scrollTo({top:Math.max(0,Math.min(maximum,viewport.scrollTop+delta*viewport.clientHeight*.9)),behavior:'smooth'});}};
        viewport.addEventListener('scroll',report,{passive:true});
        window.addEventListener('resize',()=>requestAnimationFrame(()=>harborSeek(lastProgress)));
        document.addEventListener('selectionchange',()=>{let s=window.getSelection();if(!s||!s.rangeCount||!text.contains(s.anchorNode)||!text.contains(s.focusNode)){HarborReader.select('',0,0);return;}let r=s.getRangeAt(0),before=r.cloneRange();before.selectNodeContents(text);before.setEnd(r.startContainer,r.startOffset);let start=before.toString().length;HarborReader.select(s.toString(),start,start+s.toString().length);});
        window.harborFind=function(offset){
          let walk=document.createTreeWalker(text,NodeFilter.SHOW_TEXT),node,rest=offset;
          while(node=walk.nextNode()) { if(rest<=node.length){let range=document.createRange();range.setStart(node,Math.min(rest,node.length));range.setEnd(node,Math.min(rest+1,node.length));let rect=range.getBoundingClientRect();if(book){let page=Math.floor((rect.left+currentPage*stride())/stride());harborSeek(page/Math.max(1,pages()-1));}else{viewport.scrollTop+=rect.top-viewport.getBoundingClientRect().top-24;}return;}rest-=node.length; }
        };
        window.harborNarrate=window.harborFind;
        document.addEventListener('keydown',e=>{let direction={ArrowRight:1,PageDown:1,ArrowLeft:-1,PageUp:-1}[e.key];if(direction){e.preventDefault();harborTurn(direction);}});
        Promise.all([document.fonts.ready,...Array.from(document.images).map(i=>i.complete?Promise.resolve():new Promise(r=>{i.onload=r;i.onerror=r;}))]).then(()=>requestAnimationFrame(()=>{harborSeek(${progress.coerceIn(0f, 1f)});${if (seekOffset >= 0) "harborFind($seekOffset);" else ""}}));
        </script></body></html>
    """.trimIndent()
}
