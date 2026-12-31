package app.harbor.android.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.SystemClock
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.buffer
import okio.source

/** Sends an AES-GCM authenticated Harbor backup between a phone and a TV on the LAN. */
object PhoneSetup {
    const val PORT = 11471
    private const val SERVICE_TYPE = "_harbor-tv._tcp."
    private const val TTL_MS = 10 * 60 * 1000L
    private const val MAX_BODY = 12 * 1024 * 1024
    private const val MAX_REPLY = 8 * 1024L
    private const val REQUEST_MS = 30_000L
    private const val IDLE_MS = 5_000L
    private val sendClient by lazy {
        Net.client.newBuilder().proxy(Proxy.NO_PROXY).followRedirects(false)
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).callTimeout(90, TimeUnit.SECONDS).build()
    }

    data class Offer(
        val host: String?,
        val code: String,
        val expiresAt: Long,
        val received: Boolean = false,
        val from: String? = null,
        val lockedOut: Boolean = false,
        val expired: Boolean = false,
        val applyFailed: Boolean = false,
    ) {
        val link: String? get() = host?.let { "harbor://send-to-tv?h=$it&p=$PORT" }
    }

    private class Session(
        val server: ServerSocket,
        val code: String,
        val attempts: PhoneSetupAttempts,
        val apply: suspend (String) -> Unit,
    ) {
        var client: Socket? = null
        var expiry: ScheduledFuture<*>? = null
    }

    private val _offer = MutableStateFlow<Offer?>(null)
    val offer: StateFlow<Offer?> = _offer.asStateFlow()
    private var session: Session? = null
    private val timer by lazy {
        ScheduledThreadPoolExecutor(1) { task -> Thread(task, "harbor-tv-setup-expiry").apply { isDaemon = true } }
            .apply { removeOnCancelPolicy = true }
    }
    private var nsd: NsdManager? = null
    private var registration: NsdManager.RegistrationListener? = null

    @Synchronized
    fun startReceiving(context: Context, onSetup: suspend (String) -> Unit) {
        if (session != null) return
        app.harbor.android.data.devices.DeviceNetwork.instance?.lendPort(true)
        val code = PhoneSetupProtocol.mintCode()
        val host = lanAddress()
        val server = host?.let {
            val socket = ServerSocket()
            runCatching {
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(it, PORT), 4)
                socket
            }.getOrElse { runCatching { socket.close() }; null }
        }
        _offer.value = Offer(host.takeIf { server != null }, code.chunked(4).joinToString(" "), System.currentTimeMillis() + TTL_MS)
        if (server != null) {
            val created = Session(server, code, PhoneSetupAttempts(SystemClock.elapsedRealtime() + TTL_MS), onSetup)
            session = created
            created.expiry = timer.schedule({ expire(created) }, TTL_MS, TimeUnit.MILLISECONDS)
            Thread({ serve(created) }, "harbor-tv-setup").apply { isDaemon = true }.start()
            announce(context)
        }
    }

    @Synchronized
    fun stopReceiving() {
        session?.let {
            closeListener(it)
            runCatching { it.client?.close() }
        }
        session = null
        _offer.value = null
        app.harbor.android.data.devices.DeviceNetwork.instance?.lendPort(false)
    }

    private fun closeListener(current: Session) {
        runCatching { registration?.let { nsd?.unregisterService(it) } }
        registration = null
        nsd = null
        current.expiry?.cancel(false)
        runCatching { current.server.close() }
    }

    @Synchronized
    private fun expire(current: Session) {
        if (session !== current || current.server.isClosed) return
        closeListener(current)
        runCatching { current.client?.close() }
        _offer.value = _offer.value?.copy(host = null, expired = true)
    }

    /** Lets phones on the network find this TV by name, so nobody has to type an address. */
    private fun announce(context: Context) {
        val manager = context.getSystemService(NsdManager::class.java) ?: return
        nsd = manager
        val info = NsdServiceInfo().apply {
            serviceName = "Harbor on ${android.os.Build.MODEL}".take(60)
            serviceType = SERVICE_TYPE
            port = PORT
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {}
        }
        registration = listener
        runCatching { manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    private fun serve(current: Session) {
        while (!current.server.isClosed) {
            val client = runCatching { current.server.accept() }.getOrNull() ?: break
            client.use {
                val accepted = synchronized(this) {
                    if (session !== current || current.server.isClosed) false
                    else { current.client = client; true }
                }
                if (accepted) {
                    try {
                        handle(current, client)
                    } catch (_: java.io.IOException) {
                        // A disconnected, truncated or stalled request can be retried.
                    } finally {
                        synchronized(this) { current.client = null }
                    }
                }
            }
        }
    }

    private fun handle(current: Session, client: Socket) {
        val deadline = SystemClock.elapsedRealtime() + REQUEST_MS
        val input = BufferedInputStream(object : FilterInputStream(client.getInputStream()) {
            private fun setTimeout() {
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0) throw java.net.SocketTimeoutException()
                client.soTimeout = minOf(IDLE_MS, remaining).toInt()
            }

            override fun read(): Int {
                setTimeout()
                return super.read()
            }

            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                setTimeout()
                return super.read(bytes, offset, length)
            }
        })
        val head = readHead(input) ?: return
        val lines = head.split("\r\n")
        val request = lines.first().split(' ')
        val method = request.getOrNull(0)
        val path = request.getOrNull(1)?.substringBefore('?')
        val headers = lines.drop(1).mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon <= 0) null else line.substring(0, colon).trim().lowercase() to line.substring(colon + 1).trim()
        }
        val out = client.getOutputStream()
        fun reply(status: String, json: String) {
            val bytes = json.toByteArray()
            out.write("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(bytes)
            out.flush()
        }

        if (method == "GET" && path == "/harbor-tv") return reply("200 OK", """{"app":"harbor","name":${quote(android.os.Build.MODEL)}}""")
        if (method != "POST" || path != "/harbor-tv/setup") return reply("404 Not Found", """{"ok":false}""")
        val types = headers.filter { it.first == "content-type" }
        if (!types.singleOrNull()?.second?.substringBefore(';').equals("application/json", ignoreCase = true)) {
            return reply("415 Unsupported Media Type", """{"ok":false}""")
        }
        val lengths = headers.filter { it.first == "content-length" }
        if (lengths.size > 1 || headers.any { it.first == "transfer-encoding" }) return reply("400 Bad Request", """{"ok":false}""")
        val length = lengths.singleOrNull()?.second?.toIntOrNull() ?: return reply("411 Length Required", """{"ok":false}""")
        if (length !in 1..MAX_BODY) return reply("413 Payload Too Large", """{"ok":false,"reason":"tooLarge"}""")
        val address = client.inetAddress?.hostAddress.orEmpty()
        if (!canAttempt(current)) return
        if (addressLockedOut(current, address)) return reply("403 Forbidden", """{"ok":false,"reason":"lockedOut"}""")
        val body = input.source().buffer().readUtf8(length.toLong())
        // Paced: a wrong code from anyone holds the next check for a moment (the request waits).
        waitForPace(current)
        val (status, json) = accept(current, body, address)
        reply(status, json)
    }

    @Synchronized
    private fun canAttempt(current: Session): Boolean =
        session === current && current.attempts.canAttempt(SystemClock.elapsedRealtime())

    @Synchronized
    private fun addressLockedOut(current: Session, address: String): Boolean = current.attempts.addressLockedOut(address)

    private fun waitForPace(current: Session) {
        val wait = synchronized(this) { current.attempts.nextCheckAt - SystemClock.elapsedRealtime() }
        if (wait > 0) Thread.sleep(minOf(wait, PhoneSetupAttempts.PACE_MS))
    }

    @Synchronized
    private fun badCode(current: Session, address: String) {
        if (!canAttempt(current)) return
        current.attempts.recordFailure(address, SystemClock.elapsedRealtime())
        if (current.attempts.lockedOut) {
            closeListener(current)
            _offer.value = _offer.value?.copy(host = null, lockedOut = true)
        }
    }

    @Synchronized
    private fun claim(current: Session): Boolean {
        if (session !== current || !current.attempts.claim(SystemClock.elapsedRealtime())) return false
        closeListener(current)
        return true
    }

    private fun accept(current: Session, body: String, address: String): Pair<String, String> {
        val badPayload = "400 Bad Request" to """{"ok":false,"reason":"badPayload"}"""
        val closed = "403 Forbidden" to """{"ok":false,"reason":"closed"}"""
        if (!canAttempt(current)) return closed
        val envelope = runCatching {
            requireJsonLimits(body, maxDepth = 2, maxSeparators = 16)
            PhoneSetupProtocol.Envelope.parse(Net.json.parseToJsonElement(body) as JsonObject)
        }.getOrNull() ?: return badPayload
        val plain = runCatching { envelope.open(current.code) }.getOrNull() ?: run {
            badCode(current, address)
            val reason = if (synchronized(this) { current.attempts.addressLockedOut(address) }) "lockedOut" else "badCode"
            return "403 Forbidden" to """{"ok":false,"reason":"$reason"}"""
        }
        val inner = runCatching {
            requireJsonLimits(plain, maxDepth = 2, maxSeparators = 8)
            Net.json.parseToJsonElement(plain) as JsonObject
        }.getOrNull() ?: return badPayload
        val backup = (inner["backup"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return badPayload
        val from = (inner["from"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.take(60)
        if (!claim(current)) return closed

        val applied = runCatching { runBlocking { current.apply(backup) } }.isSuccess
        synchronized(this) {
            if (session === current) _offer.value = _offer.value?.copy(host = null, received = applied, from = from, applyFailed = !applied)
        }
        return if (applied) "200 OK" to """{"ok":true}"""
        else "200 OK" to """{"ok":false,"reason":"applyFailed"}"""
    }

    // ---------------- The phone: sending ----------------

    data class Tv(val name: String, val host: String, val port: Int)

    /** Looks for Harbor TVs on the network for [millis], calling [found] for each. */
    fun discover(context: Context, found: (Tv) -> Unit): () -> Unit {
        val manager = context.getSystemService(NsdManager::class.java) ?: return {}
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) {}
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
            override fun onServiceLost(info: NsdServiceInfo) {}
            override fun onServiceFound(info: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                runCatching {
                    manager.resolveService(info, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, code: Int) {}
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress?.takeIf(PhoneSetupProtocol::isPrivateAddress) ?: return
                            if (info.port != PORT) return
                            found(Tv(info.serviceName, host, info.port))
                        }
                    })
                }
            }
        }
        runCatching { manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
        return { runCatching { manager.stopServiceDiscovery(listener) } }
    }

    /** Sends [backup] to the TV at [host], sealed with the [code] the TV shows. Throws with what went wrong. */
    suspend fun send(host: String, port: Int, code: String, backup: String) = withContext(Dispatchers.IO) {
        val clean = PhoneSetupProtocol.normalize(code)
        require(PhoneSetupProtocol.validCode(clean)) { "The code on the TV has 12 letters and numbers" }
        require(port == PORT) { "Use the Harbor setup port on the TV." }
        val address = resolveTvAddress(host) ?: error("Use the TV's local network address.")
        val inner = buildJsonObject {
            put("backup", backup)
            put("from", android.os.Build.MODEL)
        }.toString()
        require(inner.length <= MAX_BODY * 3 / 4) { "This setup is too large to send." }
        val plain = inner.toByteArray()
        require(plain.size <= MAX_BODY * 3 / 4 - 256) { "This setup is too large to send." }
        val body = PhoneSetupProtocol.seal(plain, clean).toString().toByteArray()
        val url = HttpUrl.Builder().scheme("http").host(address).port(port).addPathSegments("harbor-tv/setup").build()
        val request = Request.Builder().url(url).post(body.toRequestBody("application/json".toMediaType())).build()
        val (status, text) = try {
            with(Net) {
                sendClient.newCall(request).await { response ->
                    response.code to response.body?.byteStream()?.readBoundedText(MAX_REPLY, "Invalid TV response").orEmpty()
                }
            }
        } catch (_: java.io.IOException) {
            error("Couldn't reach the TV. Check that both are on the same Wi-Fi and the TV's Setup page is open.")
        }
        val reply = runCatching {
            requireJsonLimits(text, maxDepth = 4, maxSeparators = 32)
            Net.json.parseToJsonElement(text) as JsonObject
        }.getOrNull()
        fun value(key: String) = (reply?.get(key) as? JsonPrimitive)?.contentOrNull
        if (status == 200 && value("ok") == "true") return@withContext
        error(
            when (value("reason")) {
                "badCode" -> "That code isn't the one on the TV."
                "lockedOut" -> "Too many wrong codes. Open Setup on the TV again for a new one."
                "expired", "closed" -> "The TV's code has run out. Open Setup on the TV again."
                "done" -> "That TV already has a setup from this code."
                "applyFailed" -> "The TV couldn't use it. Open Setup on the TV again to retry."
                "tooLarge" -> "This setup is too large to send."
                else -> "The TV didn't take it ($status)."
            },
        )
    }

    private fun resolveTvAddress(host: String): String? {
        if (PhoneSetupProtocol.isPrivateAddress(host)) return host
        if (host.length > 253 || !Regex("[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*").matches(host) || host.none { it.isLetter() }) return null
        return runCatching {
            InetAddress.getAllByName(host).firstNotNullOfOrNull { it.hostAddress?.takeIf(PhoneSetupProtocol::isPrivateAddress) }
        }.getOrNull()
    }

    private fun readHead(input: BufferedInputStream): String? {
        val buf = ByteArrayOutputStream()
        var last4 = 0
        while (buf.size() < 16 * 1024) {
            val b = input.read()
            if (b < 0) return null
            buf.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) return buf.toString(Charsets.UTF_8.name()).trimEnd()
        }
        return null
    }

    private fun quote(s: String) = Net.json.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(s))

    /** The TV's address on the home network (Wi-Fi or Ethernet). */
    private fun lanAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()
}
