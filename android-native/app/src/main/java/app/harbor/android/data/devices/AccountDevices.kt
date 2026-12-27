package app.harbor.android.data.devices

import app.harbor.android.data.Net
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class DeviceIdentity(val id: String, val name: String, val platform: String, val version: String)

/** What the account knows of a device: its name and public key, never a pairing token or address. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class AccountDevice(
    val name: String,
    val platform: String,
    val pub: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val unpaired: List<String> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val removed: Map<String, Long> = emptyMap(),
    /** When the device last checked in, refreshed weekly. */
    val at: Long,
)

/** Pairs the devices of one Harbor account with each other (PC lib/devices/account-pairing.ts). */
object AccountDevices {
    const val REFRESH_MS = 7 * 24 * 60 * 60_000L
    private const val EXPIRE_MS = 90 * 24 * 60 * 60_000L
    /** A pairing made by hand this recently outranks an unpairing the account may still be holding. */
    private const val FRESH_PAIR_MS = 60 * 60_000L
    private const val MAX_DEVICES = 32
    private const val MAX_NAME = 80
    /** Platforms that accept a connection; an LG TV or a browser can only make one. */
    private val REACHABLE = setOf("windows", "macos", "linux", "android", "ios")

    // Control and text-direction characters could make one device pass for another.
    private val HIDDEN = Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]")

    fun label(value: String?, max: Int): String = value.orEmpty().replace(HIDDEN, "").trim().take(max)

    fun items(doc: JsonElement?): JsonObject = (doc as? JsonObject)?.get("items") as? JsonObject ?: JsonObject(emptyMap())

    fun document(items: Map<String, JsonElement>): JsonObject = buildJsonObject { put("v", 1); put("items", JsonObject(items)) }

    private fun at(raw: JsonElement?): Double? = ((raw as? JsonObject)?.get("at") as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

    /** Without the devices that stopped checking in, which nobody pairs with any more. */
    fun current(items: JsonObject, now: Long): Map<String, JsonElement> = items.filterValues { raw -> at(raw)?.let { it >= now - EXPIRE_MS } ?: true }

    /** The account's list is written by other devices, so nothing in it is taken as it comes. */
    fun read(id: String, raw: JsonElement): AccountDevice? {
        if (id.isEmpty() || id.length > 128 || raw !is JsonObject) return null
        val pub = raw.text("pub")?.takeIf(DeviceCrypto::isPublicKey) ?: return null
        val checked = at(raw)?.takeIf { it.isFinite() } ?: return null
        return AccountDevice(
            name = label(raw.text("name"), MAX_NAME).ifEmpty { "Harbor" },
            platform = label(raw.text("platform"), 24),
            pub = pub,
            unpaired = (raw["unpaired"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull }.orEmpty(),
            removed = (raw["removed"] as? JsonObject)?.entries?.mapNotNull { (key, value) ->
                (value as? JsonPrimitive)?.takeIf { !it.isString }?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }?.takeIf { it > 0 }?.let { key to it }
            }.orEmpty().toMap(),
            at = checked.toLong(),
        )
    }

    /** Exactly what is uploaded about this device. [checkedIn] is the check-in it last wrote. */
    fun own(self: DeviceIdentity, publicKey: String, records: DeviceRecords, known: JsonObject, checkedIn: Long, now: Long): AccountDevice {
        // A clock that ran ahead must not keep the device from checking in again.
        val last = minOf(maxOf(at(known[self.id])?.toLong() ?: 0L, checkedIn), now)
        return AccountDevice(
            name = label(self.name, MAX_NAME).ifEmpty { "Harbor" },
            platform = self.platform,
            pub = publicKey,
            unpaired = records.unpaired,
            removed = records.removed,
            at = if (now - last >= REFRESH_MS) now else last,
        )
    }

    fun encode(device: AccountDevice): JsonElement = Net.json.encodeToJsonElement(AccountDevice.serializer(), device)

    /** A device writes only its own record, so the others are always taken as the account has them. */
    fun merge(selfId: String, local: JsonElement?, incoming: JsonElement?, now: Long): JsonElement? {
        if ((incoming as? JsonObject)?.get("items") !is JsonObject) return local
        val mine = items(local)[selfId]
        val next = current(items(incoming), now) - selfId
        return document(if (mine == null) next else next + (selfId to mine))
    }

    data class Outcome(val records: DeviceRecords, val pairedNames: List<String>)

    /** Off, or signed out: only the pairings made by hand stay. */
    fun withoutAccount(records: DeviceRecords): DeviceRecords = keepOnly(records, emptySet())

    private fun keepOnly(records: DeviceRecords, keep: Set<String>): DeviceRecords {
        val gone = (records.paired.filter { it.synced }.map { it.peerId } + records.trusted.filter { it.synced }.map { it.peerId }).toSet() - keep
        if (gone.isEmpty()) return records
        return records.copy(
            paired = records.paired.filterNot { it.synced && it.peerId in gone },
            trusted = records.trusted.filterNot { it.synced && it.peerId in gone },
            options = records.options.copy(peers = records.options.peers - gone, p2pPeers = records.options.p2pPeers - gone),
        )
    }

    /** Ends pairings older than [since]. One made by hand afterwards was made knowing that. */
    private fun DeviceRecords.dropBefore(id: String, since: Long) = copy(
        paired = paired.filterNot { it.peerId == id && (it.synced || it.pairedAt < since) },
        trusted = trusted.filterNot { it.peerId == id && (it.synced || it.pairedAt < since) },
    )

    /** Brings this device's pairings in line with the account's devices. Pairings made by hand stay. */
    fun apply(selfId: String, records: DeviceRecords, known: JsonObject, now: Long, token: (peerId: String, publicKey: String) -> String?): Outcome {
        var next = records
        val keep = mutableSetOf<String>()
        val added = mutableListOf<String>()
        val names = mutableListOf<String>()
        val devices = current(known, now).mapNotNull { (id, raw) -> read(id, raw)?.let { id to it } }.sortedByDescending { it.second.at }.take(MAX_DEVICES)
        val removed = HashMap<String, Long>()
        for (list in listOf(records.removed) + devices.map { it.second.removed }) for ((id, at) in list) removed.merge(id, at, ::maxOf)
        for ((id, at) in removed) if (id != selfId) next = next.dropBefore(id, at)
        val selfRemoved = removed[selfId]
        for ((id, device) in devices) {
            if (id == selfId) continue
            if (selfRemoved != null) next = next.dropBefore(id, selfRemoved)
            if (selfRemoved != null || id in removed || id in records.unpaired) continue
            val paired = next.paired(id)
            val trusted = next.trusted(id)
            if (selfId in device.unpaired) {
                val fresh = listOfNotNull(paired?.takeIf { !it.synced }?.pairedAt, trusted?.takeIf { !it.synced }?.pairedAt).any { now - it < FRESH_PAIR_MS }
                if (!fresh) next = next.drop(id)
                continue
            }
            // A pairing made by hand has its own token on both sides; replacing one side would break it.
            if (paired?.synced == false || trusted?.synced == false) continue
            val shared = token(id, device.pub) ?: continue
            keep += id
            if (paired?.token == shared && paired.name == device.name && trusted != null) continue
            val hash = DeviceCrypto.sha256(shared)
            // Also when a known device comes with another key: that one was not here before.
            if (trusted?.tokenHash != hash) names += device.name
            next = next.trust(TrustedDevice(id, hash, device.name, device.platform, "", trusted?.pairedAt?.takeIf { it > 0 } ?: now, synced = true))
            if (device.platform !in REACHABLE) continue
            next = next.remember(
                PairedDevice(id, shared, device.name, device.platform, "", paired?.host.orEmpty(), paired?.pairedAt?.takeIf { it > 0 } ?: now, synced = true),
            )
            if (paired == null) added += id
        }
        return Outcome(keepOnly(next, keep).connectTo(added), names)
    }
}
