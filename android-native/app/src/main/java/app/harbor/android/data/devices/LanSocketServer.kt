package app.harbor.android.data.devices

import okio.ByteString.Companion.encodeUtf8
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * The WebSocket other Harbor devices connect to, at the address and port Harbor PC serves
 * (`ws://…:11471/api/remote`). It answers nothing else, and only devices on the local network.
 */
class LanSocketServer(private val port: Int, private val listener: Listener, private val allow: (InetAddress) -> Boolean = ::isLocal) {
    interface Listener {
        fun onOpen(client: Int)
        fun onText(client: Int, text: String)
        fun onClose(client: Int)
        /** Paired devices may send more at once than a device nobody knows yet. */
        fun maxMessage(client: Int): Int
    }

    private class Client(val socket: Socket) {
        val outbox = LinkedBlockingQueue<ByteArray>(MAX_QUEUE)
        val closed = AtomicBoolean(false)
    }

    private val clients = ConcurrentHashMap<Int, Client>()
    private val nextId = AtomicInteger(1)
    private var server: ServerSocket? = null
    val boundPort: Int get() = server?.localPort ?: 0

    /** False when the port is taken. */
    @Synchronized
    fun start(): Boolean {
        if (server != null) return true
        val socket = ServerSocket()
        try {
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(port), 8)
        } catch (_: Exception) {
            runCatching { socket.close() }
            return false
        }
        server = socket
        thread("harbor-devices") { accept(socket) }
        return true
    }

    @Synchronized
    fun stop() {
        server?.let { runCatching { it.close() } }
        server = null
        clients.keys.forEach(::close)
    }

    /** Where a client connects from. */
    fun address(client: Int): String? = clients[client]?.socket?.inetAddress?.hostAddress

    fun send(client: Int, text: String) {
        val target = clients[client] ?: return
        // A device that stopped reading must not hold up the others.
        if (!target.outbox.offer(frame(OP_TEXT, text.toByteArray()))) close(client)
    }

    fun close(client: Int) {
        val gone = clients.remove(client) ?: return
        shut(gone)
        listener.onClose(client)
    }

    private fun shut(client: Client) {
        if (!client.closed.compareAndSet(false, true)) return
        runCatching { client.socket.close() }
        client.outbox.clear()
        client.outbox.offer(END)
    }

    private fun thread(name: String, run: () -> Unit) = Thread(run, name).apply { isDaemon = true }.start()

    private fun accept(socket: ServerSocket) {
        while (!socket.isClosed) {
            val accepted = runCatching { socket.accept() }.getOrNull() ?: continue
            if (clients.size >= MAX_CLIENTS || !allow(accepted.inetAddress)) {
                runCatching { accepted.close() }
                continue
            }
            val id = nextId.getAndIncrement()
            val client = Client(accepted)
            clients[id] = client
            thread("harbor-device-$id") { serve(id, client) }
        }
    }

    private fun serve(id: Int, client: Client) {
        var opened = false
        try {
            client.socket.tcpNoDelay = true
            client.socket.soTimeout = HANDSHAKE_MS
            val input = DataInputStream(BufferedInputStream(client.socket.getInputStream()))
            val key = handshake(input) ?: return refuse(client)
            val out = client.socket.getOutputStream()
            out.write(
                ("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " +
                    (key + GUID).encodeUtf8().sha1().base64() + "\r\n\r\n").toByteArray(),
            )
            out.flush()
            // Long enough for someone to read a code and type it; a paired device asks every few seconds.
            client.socket.soTimeout = IDLE_MS
            thread("harbor-device-$id-out") {
                try {
                    while (true) {
                        val next = client.outbox.take()
                        if (next === END) break
                        out.write(next)
                        out.flush()
                    }
                } catch (_: Exception) {
                    close(id)
                }
            }
            opened = true
            listener.onOpen(id)
            read(id, client, input)
        } catch (_: Exception) {
            // Gone, or not speaking the protocol.
        } finally {
            if (opened) close(id) else { clients.remove(id); shut(client) }
        }
    }

    private fun refuse(client: Client) {
        runCatching { client.socket.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()) }
    }

    /** The client's key, or null when this isn't a WebSocket request Harbor answers. */
    private fun handshake(input: InputStream): String? {
        val head = readHead(input) ?: return null
        val lines = head.split("\r\n")
        val request = lines.first().split(' ')
        if (request.getOrNull(0) != "GET" || request.getOrNull(1)?.substringBefore('?') != PATH) return null
        val headers = lines.drop(1).mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon <= 0) null else line.substring(0, colon).trim().lowercase() to line.substring(colon + 1).trim()
        }.toMap()
        if (!headers["upgrade"].equals("websocket", ignoreCase = true) || headers["sec-websocket-version"] != "13") return null
        if (!allowedOrigin(headers["origin"])) return null
        return headers["sec-websocket-key"]?.takeIf { it.length in 16..64 }
    }

    private fun readHead(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        var last = 0
        while (out.size() < 16 * 1024) {
            val byte = input.read()
            if (byte < 0) return null
            out.write(byte)
            last = (last shl 8) or byte
            if (last == 0x0D0A0D0A) return out.toString("UTF-8").trimEnd()
        }
        return null
    }

    private fun read(id: Int, client: Client, input: DataInputStream) {
        val message = ByteArrayOutputStream()
        var inText = false
        while (!client.closed.get()) {
            val first = input.readUnsignedByte()
            val second = input.readUnsignedByte()
            val fin = first and 0x80 != 0
            val op = first and 0x0F
            if (first and 0x70 != 0 || second and 0x80 == 0) return
            val length = when (val short = second and 0x7F) {
                126 -> input.readUnsignedShort().toLong()
                127 -> input.readLong()
                else -> short.toLong()
            }
            val control = op >= 8
            if (length < 0 || (control && (length > 125 || !fin)) || message.size() + length > listener.maxMessage(id)) return
            val mask = ByteArray(4).also(input::readFully)
            val data = ByteArray(length.toInt()).also(input::readFully)
            for (i in data.indices) data[i] = (data[i].toInt() xor mask[i and 3].toInt()).toByte()
            when (op) {
                OP_TEXT, OP_MORE -> {
                    if ((op == OP_TEXT) == inText) return
                    message.write(data)
                    inText = !fin
                    if (fin) {
                        val text = message.toString("UTF-8")
                        message.reset()
                        listener.onText(id, text)
                    }
                }
                OP_CLOSE -> return
                OP_PING -> client.outbox.offer(frame(OP_PONG, data))
                OP_PONG -> Unit
                else -> return
            }
        }
    }

    companion object {
        const val PATH = "/api/remote"
        private const val GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        private const val MAX_CLIENTS = 16
        private const val MAX_QUEUE = 128
        private const val HANDSHAKE_MS = 8_000
        private const val IDLE_MS = 150_000
        private const val OP_MORE = 0
        private const val OP_TEXT = 1
        private const val OP_CLOSE = 8
        private const val OP_PING = 9
        private const val OP_PONG = 10
        private val END = ByteArray(0)

        internal fun frame(op: Int, data: ByteArray): ByteArray {
            val out = ByteArrayOutputStream(data.size + 10)
            out.write(0x80 or op)
            when {
                data.size < 126 -> out.write(data.size)
                data.size < 65536 -> { out.write(126); out.write(data.size shr 8); out.write(data.size and 0xFF) }
                else -> { out.write(127); for (shift in 56 downTo 0 step 8) out.write((data.size.toLong() shr shift).toInt() and 0xFF) }
            }
            out.write(data)
            return out.toByteArray()
        }

        fun isLocal(address: InetAddress): Boolean = address.isSiteLocalAddress || address.isLoopbackAddress

        /** Harbor's own apps, or no browser at all: a website you visit must not reach this device through your browser. */
        internal fun allowedOrigin(origin: String?): Boolean {
            if (origin.isNullOrEmpty() || origin.startsWith("file:")) return true
            val host = runCatching { java.net.URI(origin).host }.getOrNull() ?: return false
            return host == "tauri.localhost" || host == "localhost" || LanDevices.lanAddress(host)
        }
    }
}
