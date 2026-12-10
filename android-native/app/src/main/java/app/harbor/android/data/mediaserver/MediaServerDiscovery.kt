package app.harbor.android.data.mediaserver

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import app.harbor.android.data.Net
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Mirrors PC `src/lib/media-server/discovery.ts` and Rust LAN discovery commands:
 * - Android NsdManager mDNS (`_plexmediasvr._tcp.`, `_jellyfin._tcp.`, `_emby._tcp.`)
 * - UDP broadcast discovery for Jellyfin/Emby (port 7359) and Plex GDM (port 32414)
 * - Candidate origin probing and authentication
 */
data class DiscoveredServer(
    val provider: MediaServerProvider,
    val name: String,
    val origin: String,
    val id: String = origin,
)

object MediaServerDiscovery {
    private const val JELLYFIN_UDP_PORT = 7359
    private const val PLEX_GDM_PORT = 32414

    fun candidateServerOrigins(address: String, provider: MediaServerProvider): List<String> {
        val raw = address.trim().removeSuffix("/")
        if (raw.isEmpty()) return emptyList()
        if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            return listOf(raw)
        }
        val defaultPort = if (provider == MediaServerProvider.Plex) 32400 else 8096
        val hasPort = raw.substringAfterLast(':', "").all { it.isDigit() } && ':' in raw
        return buildList {
            if (hasPort) {
                add("http://$raw")
                add("https://$raw")
            } else {
                add("http://$raw:$defaultPort")
                add("https://$raw")
                add("http://$raw")
                add("https://$raw:$defaultPort")
            }
        }.distinct()
    }

    suspend fun discoverAndAuthenticate(
        provider: MediaServerProvider,
        address: String,
        username: String = "",
        password: String = "",
        plexToken: String = "",
    ): Pair<String, AuthResult> {
        val candidates = candidateServerOrigins(address, provider)
        if (candidates.isEmpty()) throw IOException("Enter your server URL.")
        val failures = mutableListOf<String>()
        for (origin in candidates) {
            try {
                val auth = when (provider) {
                    MediaServerProvider.Plex -> PlexAdapter(origin).authenticate(plexToken)
                    MediaServerProvider.Jellyfin, MediaServerProvider.Emby ->
                        JellyfinEmbyAdapter(provider, origin).authenticate(username, password)
                }
                return origin to auth
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += e.message ?: e.javaClass.simpleName
            }
        }
        val best = failures.firstOrNull { it.contains("HTTP 401") || it.contains("HTTP 403") } ?: failures.lastOrNull()
        throw IOException(best ?: "Could not find a media server at that address.")
    }

    /**
     * Scans the local network using mDNS (NsdManager) + UDP broadcast (Jellyfin/Emby 7359, Plex GDM 32414)
     * while holding a WifiManager.MulticastLock.
     */
    suspend fun discoverLanServers(context: Context, timeoutMs: Long = 3_500L): List<DiscoveredServer> = withContext(Dispatchers.IO) {
        val found = ConcurrentHashMap<String, DiscoveredServer>()
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = runCatching {
            wifi?.createMulticastLock("harbor-lan-discovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        try {
            coroutineScope {
                listOf(
                    async { probeJellyfinEmbyUdp(found, timeoutMs) },
                    async { probePlexGdmUdp(found, timeoutMs) },
                    async { probeMdns(context, found, timeoutMs) },
                ).awaitAll()
            }
        } finally {
            runCatching { if (lock?.isHeld == true) lock.release() }
        }

        found.values.sortedWith(compareBy({ it.provider.ordinal }, { it.name.lowercase() }))
    }

    private fun probeJellyfinEmbyUdp(found: ConcurrentHashMap<String, DiscoveredServer>, timeoutMs: Long) {
        val probes = listOf(
            "who is JellyfinServer?" to MediaServerProvider.Jellyfin,
            "who is EmbyServer?" to MediaServerProvider.Emby,
        )
        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 350
                val broadcast = InetAddress.getByName("255.255.255.255")
                for ((message, _) in probes) {
                    val data = message.toByteArray(Charsets.UTF_8)
                    runCatching { socket.send(DatagramPacket(data, data.size, broadcast, JELLYFIN_UDP_PORT)) }
                }
                val deadline = System.currentTimeMillis() + timeoutMs
                val buffer = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val text = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                    val obj = runCatching { Net.json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: continue
                    val address = obj["Address"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: "http://${packet.address.hostAddress}:8096"
                    val origin = normalizeServerOrigin(address)
                    val name = obj["Name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "Media Server"
                    val id = obj["Id"]?.jsonPrimitive?.contentOrNull ?: origin
                    val endpoint = obj["EndpointAddress"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val provider = if (name.contains("emby", ignoreCase = true) || endpoint.contains("emby", ignoreCase = true)) {
                        MediaServerProvider.Emby
                    } else {
                        MediaServerProvider.Jellyfin
                    }
                    found.putIfAbsent(origin, DiscoveredServer(provider = provider, name = name, origin = origin, id = id))
                }
            }
        }
    }

    private fun probePlexGdmUdp(found: ConcurrentHashMap<String, DiscoveredServer>, timeoutMs: Long) {
        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 350
                val payload = "M-SEARCH * HTTP/1.1\r\n\r\n".toByteArray(Charsets.UTF_8)
                for (target in listOf("255.255.255.255", "239.0.0.250")) {
                    runCatching {
                        socket.send(DatagramPacket(payload, payload.size, InetAddress.getByName(target), PLEX_GDM_PORT))
                    }
                }
                val deadline = System.currentTimeMillis() + timeoutMs
                val buffer = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val headers = text.lines()
                        .mapNotNull { line ->
                            val idx = line.indexOf(':')
                            if (idx <= 0) null else line.substring(0, idx).trim().lowercase() to line.substring(idx + 1).trim()
                        }
                        .toMap()
                    val host = packet.address.hostAddress ?: continue
                    val port = headers["port"]?.toIntOrNull() ?: 32400
                    val name = headers["name"]?.takeIf { it.isNotBlank() } ?: "Plex Media Server"
                    val id = headers["resource-identifier"] ?: "$host:$port"
                    val origin = normalizeServerOrigin("http://$host:$port")
                    found.putIfAbsent(origin, DiscoveredServer(provider = MediaServerProvider.Plex, name = name, origin = origin, id = id))
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun probeMdns(
        context: Context,
        found: ConcurrentHashMap<String, DiscoveredServer>,
        timeoutMs: Long,
    ) {
        val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val serviceTypes = listOf(
            "_plexmediasvr._tcp." to MediaServerProvider.Plex,
            "_jellyfin._tcp." to MediaServerProvider.Jellyfin,
            "_emby._tcp." to MediaServerProvider.Emby,
        )
        val listeners = mutableListOf<NsdManager.DiscoveryListener>()
        try {
            for ((serviceType, provider) in serviceTypes) {
                val listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(regType: String) {}
                    override fun onServiceFound(service: NsdServiceInfo) {
                        runCatching {
                            nsd.resolveService(
                                service,
                                object : NsdManager.ResolveListener {
                                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                                        val host = serviceInfo.host?.hostAddress ?: return
                                        val port = serviceInfo.port.takeIf { it > 0 }
                                            ?: if (provider == MediaServerProvider.Plex) 32400 else 8096
                                        val origin = normalizeServerOrigin("http://$host:$port")
                                        val name = serviceInfo.serviceName?.takeIf { it.isNotBlank() } ?: provider.label
                                        found.putIfAbsent(origin, DiscoveredServer(provider = provider, name = name, origin = origin))
                                    }
                                },
                            )
                        }
                    }
                    override fun onServiceLost(service: NsdServiceInfo) {}
                    override fun onDiscoveryStopped(serviceType: String) {}
                    override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                    override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                }
                if (runCatching { nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener) }.isSuccess) {
                    listeners += listener
                }
            }
            delay(timeoutMs)
        } finally {
            listeners.forEach { listener -> runCatching { nsd.stopServiceDiscovery(listener) } }
        }
    }
}
