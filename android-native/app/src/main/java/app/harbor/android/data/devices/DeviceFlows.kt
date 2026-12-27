package app.harbor.android.data.devices

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive

/** "Pair device" (PC components/device-center.tsx PairDevice): find or type a device, then type the code it shows. */
class PairFlow(private val network: DeviceNetwork, private val scope: CoroutineScope, private val external: Boolean = false, private val onPaired: () -> Unit) {
    data class State(
        val searching: Boolean = false,
        val nearby: List<NearbyDevice> = emptyList(),
        /** Set while the other device shows its code; the name may be empty for one found by address. */
        val codeFor: NearbyDevice? = null,
        /** Asking the other device, or checking the code. */
        val busy: Boolean = false,
        /** Shown under the list or the code field. */
        val error: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var session: PairSession? = null
    private var search: Job? = null
    private var work: Job? = null

    init { if (!external) search() }

    fun search() {
        search?.cancel()
        search = scope.launch {
            _state.update { it.copy(searching = true, error = null) }
            val found = network.nearby()
            _state.update { it.copy(searching = false, nearby = found) }
        }
    }

    fun byAddress(typed: String) {
        val host = typed.trim().removePrefix("http://").removePrefix("ws://").substringBefore('/').substringBefore(':')
        if (!LanDevices.lanAddress(host)) return _state.update { it.copy(error = "Enter the other device's address on your network, like 192.168.1.20.") }
        begin(NearbyDevice("", "", host, ""))
    }

    fun begin(device: NearbyDevice) = work {
        close()
        val next = network.pairWith(device.host, device.id, external).also { session = it }
        next.open()
        _state.update { it.copy(codeFor = device) }
    }

    fun submit(code: String) = work {
        val open = session ?: throw DeviceError("gone")
        val paired = open.submit(code, System.currentTimeMillis())
        close()
        network.paired(paired)
        withContext(Dispatchers.Main) { onPaired() }
    }

    fun back() {
        work?.cancel()
        close()
        _state.update { it.copy(codeFor = null, busy = false, error = null) }
    }

    /** Leaving the page also takes the code off the other device's screen. */
    fun close() {
        session?.close()
        session = null
    }

    private fun work(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        work = scope.launch(Dispatchers.IO) {
            try {
                block()
                _state.update { it.copy(busy = false) }
            } catch (e: DeviceError) {
                // A wrong code can be typed again; anything else starts over.
                if (e.message != "badCode") close()
                _state.update { it.copy(busy = false, error = PairSession.explain(e.message), codeFor = it.codeFor.takeIf { _ -> e.message == "badCode" }) }
            }
        }
    }
}

/** The remote for one paired device (PC views/mobile/paired-remote.tsx). One at a time; it stays when minimised. */
object RemoteSession {
    data class State(
        val id: String,
        val name: String,
        val visible: Boolean = true,
        val connected: Boolean = false,
        /** The last button press didn't arrive. */
        val failed: Boolean = false,
        val now: RemoteNow = RemoteNow(),
    )

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()
    private val scope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)
    private var polling: Job? = null

    fun open(id: String, name: String) {
        if (_state.value?.id == id) return setVisible(true)
        close()
        touchpad.value = DeviceNetwork.instance?.prefersTouchpad == true
        _state.value = State(id, name)
        poll(id)
    }

    fun setVisible(visible: Boolean) {
        _state.update { it?.copy(visible = visible) }
        _state.value?.let { poll(it.id) }
    }

    fun close() {
        polling?.cancel()
        val id = _state.value?.id
        _state.value = null
        if (id != null) scope.launch { runCatching { DeviceNetwork.instance?.link(id)?.request("remote", JsonPrimitive("release"), 2_000) } }
    }

    /** The round touchpad's other look (PC views/mobile/remote-style.ts). */
    val touchpad = MutableStateFlow(false)

    fun showTouchpad(on: Boolean) {
        touchpad.value = on
        DeviceNetwork.instance?.rememberTouchpad(on)
    }

    /** The title's own name from a page heading such as "Dexter · S1 · E1": the other device saves what it is sent as the name. */
    internal fun ownName(type: String, heading: String) = if (type == "movie") heading else heading.substringBefore(" · ")

    /** While a remote is open, a title picked here plays on that device (PC lib/remote/phone-playback.ts). True when it was sent. */
    fun play(type: String, metaId: String, videoId: String, name: String): Boolean {
        if (_state.value?.connected != true || RemoteControl.isLocal(metaId) || type !in setOf("movie", "series", "anime")) return false
        // "tt0944947:1:2", or "kitsu:7442:5" where the show has a single season.
        val place = videoId.removePrefix(metaId).split(':').mapNotNull { it.toIntOrNull() }
        if (type != "movie" && place.isEmpty()) return false
        send("playMeta") {
            put("metaId", metaId); put("metaType", type); put("name", ownName(type, name))
            if (type != "movie") { put("season", if (place.size > 1) place[place.size - 2] else 1); put("episode", place.last()) }
            put("resume", true)
        }
        setVisible(true)
        return true
    }

    /** The other device answers only when its search is over, so it waits apart: presses don't queue behind it, and a slow search is no failure. */
    fun discoverCasts() {
        val id = _state.value?.takeIf { it.connected }?.id ?: return
        scope.launch {
            runCatching { DeviceNetwork.instance?.link(id)?.request("remote", kotlinx.serialization.json.buildJsonObject { put("action", "castDiscover") }, 30_000) }
            refresh(id)
        }
    }

    private class Press(val id: String, val action: String, val build: JsonObjectBuilder.() -> Unit)

    /** Presses waiting to go out, oldest first: letters and arrows must arrive in the order they were made. */
    private val waiting = ArrayDeque<Press>()
    private var sending = false

    /** Only the newest of these matters; an older one still waiting is dropped. */
    private val LATEST = setOf("setText", "seek", "setVolume", "mangaSetPage")

    fun send(action: String, build: JsonObjectBuilder.() -> Unit = {}) {
        val id = _state.value?.takeIf { it.connected }?.id ?: return
        synchronized(waiting) {
            if (action in LATEST && waiting.lastOrNull()?.let { it.action == action && it.id == id } == true) waiting.removeLast()
            // A held arrow on a slow network would otherwise keep moving after it is let go.
            if (action == "nav" && waiting.count { it.action == "nav" } >= 3) return
            waiting.addLast(Press(id, action, build))
            if (sending) return
            sending = true
        }
        scope.launch {
            while (true) {
                val press = synchronized(waiting) { waiting.removeFirstOrNull().also { if (it == null) sending = false } } ?: break
                if (_state.value?.id != press.id) continue
                val ok = try {
                    DeviceNetwork.instance?.command(press.id, press.action, press.build) == true
                } catch (_: Exception) {
                    false
                }
                _state.update { if (it?.id == press.id) it.copy(failed = !ok) else it }
                if (ok && synchronized(waiting) { waiting.isEmpty() }) refresh(press.id)
            }
        }
    }

    private suspend fun refresh(id: String) {
        val now = DeviceNetwork.instance?.nowPlaying(id)
        _state.update { if (it?.id != id) it else if (now == null) it.copy(connected = false) else it.copy(connected = true, now = now) }
    }

    private fun poll(id: String) {
        polling?.cancel()
        polling = scope.launch {
            while (isActive) {
                refresh(id)
                delay(if (_state.value?.visible == true) 450 else 4_000)
            }
        }
    }
}
