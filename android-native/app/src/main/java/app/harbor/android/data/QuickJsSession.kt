package app.harbor.android.data

import android.content.Context
import android.util.Log
import com.whl.quickjs.android.QuickJSLoader
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.QuickJSContext
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * One run of an extension script in QuickJS, which has the classes and async/await that Rhino lacks.
 * The script registers what it offers with scripts/host.js, then [call] asks for one of its methods.
 */
class QuickJsSession private constructor(private val http: Http) : AutoCloseable {
    /** Sends a script's request and passes [answer] the JSON it reads; what it returns stops the request. */
    fun interface Http {
        fun send(url: String, options: JsonObject, answer: (String) -> Unit): () -> Unit
    }

    private val answers = LinkedBlockingQueue<Pair<String, String>>()
    private val requests = CopyOnWriteArrayList<() -> Unit>()
    private val timers = CopyOnWriteArrayList<ScheduledFuture<*>>()
    private val js: QuickJSContext

    init {
        engine
        js = QuickJSContext.create()
        js.setMemoryLimit(MEMORY_LIMIT)
        js.setMaxStackSize(STACK_LIMIT)
        js.globalObject.setProperty("__hyHttp", JSCallFunction { a ->
            val id = a[0] as String
            requests += http.send(a[1] as String, Net.json.parseToJsonElement(a[2] as String).jsonObject) { answers.put(id to it) }
            null
        })
        js.globalObject.setProperty("__hyWait", JSCallFunction { a ->
            val id = a[0] as String
            timers += clock.schedule({ answers.put(id to "null") }, (a[1] as Number).toLong(), TimeUnit.MILLISECONDS)
            null
        })
    }

    fun evaluate(script: String, name: String): Any? = js.evaluate(escapePairs(script), name)

    /** A script from the app's assets, compiled the first time only: the larger ones take a while to read. */
    fun asset(context: Context, path: String) {
        val code = compiled.getOrPut(path) {
            js.compile(context.assets.open(path).use { it.readBytes().decodeToString() }, path)
        }
        js.execute(code)
    }

    /** What the script's [method] answers to [args] (a JSON array), or throws what went wrong. */
    fun call(method: String, args: String, timeoutMs: Long): JsonElement {
        evaluate("__hyCall(${JsonPrimitive(method)}, $args);", "call.js")
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (true) {
            (js.globalObject.getProperty("__hyResult") as? String)?.let { return result(it) }
            val (id, json) = answers.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
                ?: throw IOException("No answer from the extension")
            js.globalObject.setProperty("__hyIn", escapePairs(json))
            evaluate("__hyAnswer(${JsonPrimitive(id)}, __hyIn);", "answer.js")
        }
    }

    private fun result(json: String): JsonElement {
        val o = Net.json.parseToJsonElement(json).jsonObject
        o["error"]?.jsonPrimitive?.contentOrNull?.let { throw IOException(it) }
        return o["value"] ?: JsonNull
    }

    /** Whatever the script left running ends with the call. */
    override fun close() {
        requests.forEach { it() }
        timers.forEach { it.cancel(false) }
        runCatching { js.destroy() }.onFailure { Log.w("QuickJsSession", "QuickJS did not close cleanly", it) }
    }

    companion object {
        private const val MEMORY_LIMIT = 128 * 1024 * 1024
        private const val STACK_LIMIT = 4 * 1024 * 1024
        private const val THREAD_STACK = 8L * 1024 * 1024
        private const val AT_ONCE = 16

        private val engine by lazy { QuickJSLoader.init() }
        private val compiled = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
        private val clock by lazy {
            Executors.newSingleThreadScheduledExecutor { Thread(it, "script-timers").apply { isDaemon = true } }
        }

        /** Threads with room for a script that walks a deeply nested page. */
        private val threads by lazy {
            Executors.newCachedThreadPool { Thread(null, it, "script", THREAD_STACK).apply { isDaemon = true } }
                .asCoroutineDispatcher().limitedParallelism(AT_ONCE)
        }

        /** One thread from start to end: a QuickJS context belongs to the thread that made it. */
        suspend fun <T> run(http: Http, block: QuickJsSession.() -> T): T =
            runInterruptible(threads) { QuickJsSession(http).use(block) }

        /** Characters past U+FFFF (emoji) don't survive JNI's text format; as escapes they do. */
        internal fun escapePairs(text: String): String {
            if (text.none { it.isSurrogate() }) return text
            return buildString(text.length + 32) { for (c in text) if (c.isSurrogate()) append("\\u%04x".format(c.code)) else append(c) }
        }
    }
}
