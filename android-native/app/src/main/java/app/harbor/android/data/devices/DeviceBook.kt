package app.harbor.android.data.devices

import app.harbor.android.data.Net
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

/** This device's choices on the Your Devices page (PC lib/devices/network.ts Options). Never synced. */
@Serializable
data class DeviceOptions(
    /** "Connect with other devices": others may find, pair with and reach this one. */
    val connect: Boolean = false,
    /** "Allow paired devices to control Harbor". */
    val remote: Boolean = true,
    /** Pair with the other devices on the Harbor account. */
    val syncPairings: Boolean = true,
    /** "auto" uses a paired device for P2P only when this one can't; empty prefers the chosen ones. */
    val engine: String = "",
    /** The devices this one connects to by itself. */
    val peers: List<String> = emptyList(),
    val p2pPeers: List<String> = emptyList(),
    /** Computers chosen to adjust the picture before it is sent here. They serve P2P as well. */
    val processingPeers: List<String> = emptyList(),
    /** Video goes through the first of [processingPeers] that is connected. */
    val process: Boolean = false,
    /** The processed picture, as chosen in the player. */
    val picture: ProcessedPicture = ProcessedPicture(),
    /** "Let paired devices edit settings". */
    val manage: Boolean = false,
    /** A Stremio streaming server on another machine; empty when there is none. */
    val serverUrl: String = "",
    val useServer: Boolean = true,
    /** Never play a torrent on this device while the server is away. */
    val serverOnly: Boolean = false,
) {
    /** PC configureDevices: only devices this one connects to can have a role, and a processor also serves P2P. */
    fun settled(): DeviceOptions {
        val processing = processingPeers.filter { it in peers }.distinct()
        return copy(processingPeers = processing, p2pPeers = (processing + p2pPeers.filter { it in peers }).distinct(), process = process && processing.isNotEmpty())
    }

    /** PC legacyServerPinned: a device chosen for P2P or processing goes before the Stremio server. */
    val serverPinned: Boolean get() = (process && processingPeers.isNotEmpty()) || (engine != "auto" && p2pPeers.isNotEmpty())
}

/** What a processor does to the picture (PC processing.ts receiverPicture). */
@Serializable
data class ProcessedPicture(
    val contrast: Int = 0, val saturation: Int = 0, val brightness: Int = 0, val gamma: Int = 0, val hue: Int = 0,
    /** Anime4K mode (A, B, C, AA, BB, CA), or empty. */
    val anime4k: String = "",
    val anime4kHq: Boolean = false,
    /** Send HDR10 when the screen can show it. */
    val hdr: Boolean = false,
    /** Turn ordinary video into HDR. */
    val boost: Boolean = false,
    val tone: String = "auto",
    /** Nvidia's upscaler and HDR, on computers that have them. */
    val rtxVsr: Boolean = false,
    val rtxHdr: Boolean = false,
)

/** A device this one connects to, with the token they share (PC lan-trust.ts). */
@Serializable
data class PairedDevice(
    val peerId: String,
    val token: String,
    val name: String = "",
    val platform: String = "",
    val version: String = "",
    val host: String = "",
    val pairedAt: Long = 0,
    /** Came from the Harbor account instead of a code. */
    val synced: Boolean = false,
    /** Answers with a challenge, so the token itself is never sent to it. */
    val proofs: Boolean = false,
    /** An "external streaming server": it plays video for this device, with no remote or settings. */
    val streamingOnly: Boolean = false,
)

/** A device that may connect to this one (PC lan-trust-host.ts). Only the token's hash is kept. */
@Serializable
data class TrustedDevice(
    val peerId: String,
    val tokenHash: String,
    val name: String = "",
    val platform: String = "",
    val version: String = "",
    val pairedAt: Long = 0,
    val synced: Boolean = false,
)

@Serializable
data class DeviceRecords(
    val options: DeviceOptions = DeviceOptions(),
    val paired: List<PairedDevice> = emptyList(),
    val trusted: List<TrustedDevice> = emptyList(),
    /** Unpaired here by hand: the account must not pair them again. */
    val unpaired: List<String> = emptyList(),
    /** Forgotten on every device of the account, and since when. */
    val removed: Map<String, Long> = emptyMap(),
) {
    fun paired(id: String) = paired.firstOrNull { it.peerId == id }
    fun trusted(id: String) = trusted.firstOrNull { it.peerId == id }

    fun remember(device: PairedDevice): DeviceRecords {
        val next = copy(paired = paired.filterNot { it.peerId == device.peerId } + device)
        return if (device.synced) next else next.pairedByHand(device.peerId)
    }

    fun trust(device: TrustedDevice): DeviceRecords {
        val next = copy(trusted = trusted.filterNot { it.peerId == device.peerId } + device)
        return if (device.synced) next else next.pairedByHand(device.peerId)
    }

    /** Pairing by hand undoes an earlier unpairing. */
    private fun pairedByHand(id: String) = copy(unpaired = unpaired - id, removed = removed - id)

    fun drop(id: String) = copy(paired = paired.filterNot { it.peerId == id }, trusted = trusted.filterNot { it.peerId == id })

    fun connectTo(ids: Collection<String>) = copy(options = options.copy(peers = (options.peers + ids).distinct()))

    /** "Forget": here, or with [everywhere] on all devices of the account (PC device-cards.ts forgetDevice). */
    fun forget(id: String, everywhere: Boolean, now: Long): DeviceRecords = drop(id).copy(
        unpaired = (unpaired - id + id).takeLast(MAX_NOTES),
        removed = if (!everywhere) removed else (removed + (id to now)).entries.sortedBy { it.value }.takeLast(MAX_NOTES).associate { it.toPair() },
        options = options.copy(peers = options.peers - id, p2pPeers = options.p2pPeers - id, processingPeers = options.processingPeers - id).settled(),
    )

    companion object {
        private const val MAX_NOTES = 64
    }
}

/** Keeps [DeviceRecords]; every change is saved before anyone sees it. */
class DeviceBook(private val read: () -> String?, private val write: (String) -> Unit) {
    private val state = MutableStateFlow(
        runCatching { read()?.let { Net.json.decodeFromString(DeviceRecords.serializer(), it) } }.getOrNull() ?: DeviceRecords(),
    )
    val records: StateFlow<DeviceRecords> = state.asStateFlow()
    val now: DeviceRecords get() = state.value

    @Synchronized
    fun update(change: (DeviceRecords) -> DeviceRecords): DeviceRecords {
        val next = change(state.value)
        if (next != state.value) {
            write(Net.json.encodeToString(DeviceRecords.serializer(), next))
            state.value = next
        }
        return next
    }
}
