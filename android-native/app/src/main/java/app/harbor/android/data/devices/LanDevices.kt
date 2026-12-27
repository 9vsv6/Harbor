package app.harbor.android.data.devices

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/** A Harbor found on the network. What it says about itself is only a hint until it proves its pairing. */
data class NearbyDevice(val id: String, val name: String, val host: String, val platform: String)

/** Finds Harbor devices by the service Harbor PC announces (src-tauri/src/harbor_lan.rs), and announces this one. */
class LanDevices(context: Context) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(NsdManager::class.java)
    private var registration: NsdManager.RegistrationListener? = null

    @Synchronized
    fun announce(self: DeviceIdentity, port: Int) {
        if (registration != null || manager == null) return
        val info = NsdServiceInfo().apply {
            serviceName = "${self.name.map { if (it.isLetterOrDigit() && it.code < 128 || it == '-') it else '-' }.joinToString("").trim('-').ifEmpty { "harbor" }.take(48)} ${self.id.take(6)}"
            serviceType = SERVICE
            setPort(port)
            setAttribute("id", self.id)
            setAttribute("name", self.name)
            setAttribute("ver", self.version)
            setAttribute("plat", self.platform)
            setAttribute("cmd", "1")
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) = Unit
        }
        registration = listener.takeIf { runCatching { manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, it) }.isSuccess }
    }

    @Synchronized
    fun stopAnnouncing() {
        registration?.let { runCatching { manager?.unregisterService(it) } }
        registration = null
    }

    /** The other Harbor devices on the network that accept connections. */
    suspend fun find(selfId: String, millis: Long = 5_000): List<NearbyDevice> = coroutineScope {
        val nsd = manager ?: return@coroutineScope emptyList()
        val heard = ConcurrentHashMap<String, String>()
        val lock = app.getSystemService(WifiManager::class.java)?.createMulticastLock("harbor-devices")?.apply { setReferenceCounted(false) }
        runCatching { lock?.acquire() }
        val waiting = Channel<NsdServiceInfo>(32)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, code: Int) { waiting.close() }
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onServiceFound(info: NsdServiceInfo) { waiting.trySend(info) }
        }
        val found = LinkedHashMap<String, NearbyDevice>()
        val listening = launch(Dispatchers.IO) { listen(heard) }
        val started = runCatching { nsd.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, listener) }.isSuccess
        try {
            // Older Android resolves one service at a time.
            if (started) withTimeoutOrNull(millis) {
                for (info in waiting) {
                    var resolved: NsdServiceInfo? = null
                    for (attempt in 0 until 3) {
                        resolved = resolve(nsd, info, heard)
                        if (resolved != null && address(resolved, heard) != null) break
                        delay(250)
                    }
                    resolved?.let { device(it, selfId, heard) }?.let { found[it.id] = it }
                }
            }
        } finally {
            listening.cancel()
            if (started) runCatching { nsd.stopServiceDiscovery(listener) }
            runCatching { lock?.release() }
        }
        found.values.sortedBy { it.name.lowercase() }
    }

    /**
     * PC announces its addresses in separate messages and Android keeps only the last one's, often IPv6 alone.
     * So this asks too, and notes which IPv4 address each announcement came from.
     */
    private suspend fun listen(heard: ConcurrentHashMap<String, String>) = coroutineScope {
        val networks = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { net ->
                net.isUp && !net.isLoopback && net.supportsMulticast() && net.inetAddresses.toList().any { it is Inet4Address && lanAddress(it.hostAddress.orEmpty()) }
            }
        }.getOrDefault(emptyList())
        runCatching {
            MulticastSocket(null as java.net.SocketAddress?).use { socket ->
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(MDNS_PORT))
                socket.soTimeout = 200
                val group = InetSocketAddress(InetAddress.getByAddress(byteArrayOf(224.toByte(), 0, 0, 251.toByte())), MDNS_PORT)
                networks.forEach { runCatching { socket.joinGroup(group, it) } }
                val buffer = ByteArray(9_000)
                var asked = 0L
                while (isActive) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (asked == 0L || now - asked >= 1_000) {
                        asked = now
                        networks.forEach { net -> runCatching { socket.networkInterface = net; socket.send(DatagramPacket(QUERY, QUERY.size, group)) } }
                    }
                    val packet = DatagramPacket(buffer, buffer.size)
                    try { socket.receive(packet) } catch (_: SocketTimeoutException) { continue }
                    val from = (packet.address as? Inet4Address)?.hostAddress?.takeIf(::lanAddress) ?: continue
                    announced(buffer, packet.length).forEach { heard[it] = from }
                }
            }
        }
    }

    private fun address(info: NsdServiceInfo, heard: Map<String, String>): String? = ipv4(info)?.hostAddress ?: heard[info.serviceName]

    @androidx.annotation.RequiresApi(34)
    private suspend fun follow(nsd: NsdManager, info: NsdServiceInfo, heard: Map<String, String>): NsdServiceInfo? {
        val answers = Channel<NsdServiceInfo>(Channel.CONFLATED)
        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(code: Int) { answers.close() }
            override fun onServiceUpdated(info: NsdServiceInfo) { answers.trySend(info) }
            override fun onServiceLost() = Unit
            override fun onServiceInfoCallbackUnregistered() = Unit
        }
        if (runCatching { nsd.registerServiceInfoCallback(info, Runnable::run, callback) }.isFailure) return null
        return try {
            withTimeoutOrNull(1_500) {
                var last: NsdServiceInfo? = null
                while (true) {
                    last = answers.tryReceive().getOrNull() ?: last
                    if (last != null && address(last, heard) != null) break
                    delay(50)
                }
                last
            }
        } finally {
            runCatching { nsd.unregisterServiceInfoCallback(callback) }
        }
    }

    @Suppress("DEPRECATION")
    private fun ipv4(info: NsdServiceInfo): Inet4Address? =
        if (android.os.Build.VERSION.SDK_INT >= 34) info.hostAddresses.firstNotNullOfOrNull { it as? Inet4Address } else info.host as? Inet4Address

    @Suppress("DEPRECATION")
    private suspend fun resolve(nsd: NsdManager, info: NsdServiceInfo, heard: Map<String, String>): NsdServiceInfo? = if (android.os.Build.VERSION.SDK_INT >= 34) follow(nsd, info, heard) else withTimeoutOrNull(2_000) {
        suspendCancellableCoroutine { next ->
            val listener = object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, code: Int) { if (next.isActive) next.resume(null) }
                override fun onServiceResolved(info: NsdServiceInfo) { if (next.isActive) next.resume(info) }
            }
            if (runCatching { nsd.resolveService(info, listener) }.isFailure && next.isActive) next.resume(null)
        }
    }

    private fun device(info: NsdServiceInfo, selfId: String, heard: Map<String, String>): NearbyDevice? {
        val text = info.attributes.orEmpty().entries.associate { (key, value) -> key.lowercase() to value?.let { String(it) }.orEmpty() }
        val host = address(info, heard) ?: return null
        return read(text, host, info.port, selfId)
    }

    companion object {
        const val PORT = 11471
        private const val SERVICE = "_harbor-app._tcp."
        private const val MDNS_PORT = 5353
        private val TYPE = listOf("_harbor-app", "_tcp", "local").fold(byteArrayOf()) { all, part -> all + part.length.toByte() + part.toByteArray() } + 0.toByte()
        private val QUERY = byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0) + TYPE + byteArrayOf(0, 12, 0, 1)

        /** The names in an announcement: "<device> <first six of its id>", written out once in each message. */
        internal fun announced(message: ByteArray, length: Int): List<String> {
            if (length < 12 || message[2].toInt() and 0x80 == 0) return emptyList()
            val text = String(message, 0, length, Charsets.ISO_8859_1)
            if ("_harbor-app" !in text) return emptyList()
            return (12 until length).mapNotNull { at ->
                val size = message[at].toInt() and 0xFF
                if (size !in 8..63 || at + 1 + size > length) null else text.substring(at + 1, at + 1 + size).takeIf { NAME.matches(it) }
            }.distinct()
        }

        private val NAME = Regex("[A-Za-z0-9-]{1,56} [0-9a-f]{6}")

        /** PC discovery.ts nearbyDevices: an LG TV can only connect to others, so it can't be picked here. */
        internal fun read(text: Map<String, String>, host: String, port: Int, selfId: String): NearbyDevice? {
            val id = text["id"].orEmpty()
            val name = AccountDevices.label(text["name"], 128)
            if (id.isEmpty() || id.length > 128 || id == selfId || name.isEmpty()) return null
            if (text["cmd"] != "1" || port != PORT || !lanAddress(host)) return null
            return NearbyDevice(id, name, host, AccountDevices.label(text["plat"], 24))
        }

        private val OCTET = Regex("0|[1-9][0-9]{0,2}")

        fun lanAddress(host: String): Boolean {
            val parts = host.split('.')
            if (parts.size != 4 || !parts.all { OCTET.matches(it) && it.toInt() < 256 }) return false
            val second = parts[1].toInt()
            return parts[0] == "10" || (parts[0] == "192" && second == 168) || (parts[0] == "172" && second in 16..31)
        }
    }
}
