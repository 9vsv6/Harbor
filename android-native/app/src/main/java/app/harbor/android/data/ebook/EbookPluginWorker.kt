package app.harbor.android.data.ebook

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import app.harbor.android.data.Net
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@androidx.annotation.Keep
private class PluginBridge(private val receive: (String) -> Unit) {
    @JavascriptInterface fun message(value: String) { if (value.length <= 8 * 1024 * 1024) receive(value) }
}

/** PC worker-host.ts / host-parse.ts with the unchanged PC sandbox.ts runtime in a dedicated Web Worker. */
object EbookPluginWorker {
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun call(context: Context, source: EbookSource, method: String, arguments: JsonArray): JsonElement {
        val config = Net.json.parseToJsonElement(source.config).jsonObject
        val (runtime, plugin) = withContext(Dispatchers.IO) {
            val directory = File(context.filesDir, "ebooks/extensions").canonicalFile
            val file = File(config.str("sourceFile")).canonicalFile
            require(file.parentFile == directory && file.isFile && file.length() <= 2 * 1024 * 1024) { "Extension file is missing; reinstall the extension" }
            val code = file.readText()
            val hash = MessageDigest.getInstance("SHA-256").digest(code.toByteArray()).joinToString("") { "%02x".format(it) }
            require(hash == config.str("hash")) { "Extension file changed; reinstall it from its repository" }
            val sandbox = if (config.str("format").isNotEmpty()) "" else context.assets.open("ebook/plugin-sandbox.js").bufferedReader().use { it.readText() }
            sandbox to code
        }
        if (config.str("format").isNotEmpty()) return EbookScripts.call(context, source, config, plugin, method, arguments)
        return withTimeout(180_000) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { continuation ->
                    val main = Handler(Looper.getMainLooper())
                    val work = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
                    val view = WebView(context)
                    var closed = false
                    fun dispose() {
                        if (closed) return
                        closed = true
                        work.cancel()
                        view.removeJavascriptInterface("EbookPluginBridge")
                        view.stopLoading(); view.destroy()
                    }
                    fun finish(value: JsonElement?, failure: Throwable? = null) {
                        if (continuation.isActive) {
                            if (failure != null) continuation.resumeWithException(failure) else continuation.resume(value ?: JsonNull)
                        }
                        dispose()
                    }
                    fun send(value: JsonObject) { if (!closed) view.evaluateJavascript("window.harborWorker?.postMessage($value)", null) }
                    fun reply(id: String, value: JsonElement? = null, error: String? = null) = send(buildJsonObject {
                        put("type", "bridgeResult"); put("id", id); put("ok", error == null)
                        if (error == null) put("value", value ?: JsonNull) else put("error", error)
                    })
                    continuation.invokeOnCancellation { main.post { dispose() } }
                    view.settings.apply {
                        javaScriptEnabled = true; allowFileAccess = false; allowContentAccess = false
                        blockNetworkLoads = true; domStorageEnabled = false; loadsImagesAutomatically = false
                    }
                    view.addJavascriptInterface(PluginBridge { raw -> work.launch {
                        try {
                            val message = Net.json.parseToJsonElement(raw).jsonObject
                            val id = message.str("id")
                            val payload = message["payload"] as? JsonObject ?: JsonObject(emptyMap())
                            when (message.str("type")) {
                                "ready" -> {
                                    if (method == "meta") finish(message["meta"] ?: buildJsonObject { })
                                    else send(buildJsonObject { put("type", "call"); put("id", "call"); put("method", method); put("args", arguments) })
                                }
                                "result" -> if (id == "call") finish(message["value"])
                                "error", "initError" -> finish(null, IllegalStateException(message.str("error").ifBlank { "Extension failed" }))
                                "http" -> {
                                    try { reply(id, EbookExtensions.request(payload.str("url"), payload["opts"] as? JsonObject ?: JsonObject(emptyMap()))) }
                                    catch (cancel: CancellationException) { throw cancel }
                                    catch (failure: Exception) { reply(id, error = failure.message ?: "Extension request failed") }
                                }
                                "parse" -> {
                                    val html = payload.str("html")
                                    require(html.length <= 6 * 1024 * 1024) { "Extension HTML exceeds 6 MB" }
                                    view.evaluateJavascript("JSON.stringify(($serializer)(${JsonPrimitive(html)}))") { result ->
                                        runCatching { Net.json.parseToJsonElement(Net.json.parseToJsonElement(result).jsonPrimitive.content) }
                                            .onSuccess { reply(id, it) }.onFailure { reply(id, error = "Could not parse source HTML") }
                                    }
                                }
                                "grpc" -> {
                                    try {
                                        val res = EbookGrpc.call(
                                            payload.str("url"),
                                            payload.str("requestBase64").ifBlank { payload.str("body") },
                                            payload["opts"] as? JsonObject ?: JsonObject(emptyMap()),
                                        )
                                        reply(id, res)
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (failure: Exception) {
                                        reply(id, error = failure.message ?: "Extension gRPC request failed")
                                    }
                                }
                            }
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (failure: Exception) { finish(null, failure) }
                    } }, "EbookPluginBridge")
                    view.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(webView: WebView, request: WebResourceRequest) = true
                        override fun shouldInterceptRequest(webView: WebView, request: WebResourceRequest) = WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                        override fun onPageFinished(webView: WebView, url: String?) {
                            val init = buildJsonObject { put("type", "init"); put("source", plugin); put("config", config["settings"] ?: buildJsonObject { }) }
                            webView.evaluateJavascript("""
                                window.harborWorker = new Worker(URL.createObjectURL(new Blob([${JsonPrimitive(runtime)}],{type:'text/javascript'})));
                                harborWorker.onmessage = e => EbookPluginBridge.message(JSON.stringify(e.data));
                                harborWorker.onerror = () => EbookPluginBridge.message(JSON.stringify({type:'error',error:'Extension worker failed'}));
                                harborWorker.postMessage($init);
                            """.trimIndent(), null)
                        }
                    }
                    view.loadDataWithBaseURL("https://harbor-ebook.invalid/", "<html><body></body></html>", "text/html", "UTF-8", null)
                }
            }
        }
    }

    private val serializer = """
        function(html){
          const doc=new DOMParser().parseFromString(html,'text/html'),hidden=new Set(),drop=new Set(['script','style','noscript','template','iframe','object','embed','link','meta']);let budget=0;
          for(const style of doc.querySelectorAll('style'))for(const match of style.textContent.matchAll(/([^{}]+)\{([^{}]*)\}/g)){
            if(/display\s*:\s*none|visibility\s*:\s*hidden|content-visibility\s*:\s*hidden|text-indent\s*:\s*-\d{3,}|(?:top|right|bottom|left)\s*:\s*-\d{3,}px/i.test(match[2]))for(const selector of match[1].split(','))try{doc.querySelectorAll(selector.trim()).forEach(e=>hidden.add(e));}catch(e){}
          }
          function visit(el,depth){const a={},c=[];for(const attr of el.attributes)a[attr.name]=attr.value;
            if(depth<200)for(const node of el.childNodes){if(budget>=60000)break;if(node.nodeType===1&&!drop.has(node.tagName.toLowerCase())&&!hidden.has(node)){budget++;c.push(visit(node,depth+1));}else if(node.nodeType===3&&node.nodeValue.trim()){budget++;c.push({x:node.nodeValue});}}
            return {t:el.tagName.toLowerCase(),a:a,x:'',c:c};
          }return visit(doc.body,0);
        }
    """.trimIndent()
}
